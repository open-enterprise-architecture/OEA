package io.oea.app.continuum;

import io.oea.app.shared.ContinuumPackageReader;
import io.oea.app.shared.ContinuumPackageRejectedException;
import io.oea.app.continuum.ContinuumContent.Connection;
import io.oea.app.continuum.ContinuumContent.ConnectionPart;
import io.oea.app.continuum.ContinuumContent.Content;
import io.oea.app.continuum.ContinuumContent.Element;
import io.oea.app.continuum.ContinuumContent.ElementPart;
import io.oea.app.continuum.ContinuumContentParser.Errors;
import io.oea.app.shared.ContinuumPackageReader.Parsed;
import io.oea.app.entity.ContinuumRules;
import io.oea.app.entity.EntityInput;
import io.oea.app.entity.EntityValidator;
import io.oea.app.entity.Issue;
import io.oea.app.entity.MetatypeRules;
import io.oea.app.entity.PropertyWriteAccess;
import io.oea.app.entity.TrmRules;
import io.oea.app.metamodel.ContinuumModels;
import io.oea.app.metamodel.PropertyAccess;
import io.oea.app.security.OeaPrincipal;
import io.oea.core.entity.MetatypeRuleStore;
import io.oea.core.metamodel.ContinuumModelStore;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Stage A of the validation of a content package (design D3 of us-112-continuum-content-import): the schema and the
 * consistency of the package, the parts of the continuum model it uses, then the static checks of the write path
 * ({@link EntityValidator}, {@link MetatypeRules#allows}, {@link TrmRules#checkParent}) and the rules over the package
 * graph that the write path reads from the repository (refinement cycle, preferred standard, SBB exclusivity). No rule
 * of {@link EntityValidator} is copied; the errors name the line and the JSON pointer of the file.
 */
@Component
public class ContinuumPackageValidator {

	/** The code of a used part of the continuum model that is unset. */
	public static final String INCOMPLETE = "CONTINUUM_MODEL_INCOMPLETE";

	private static final Pattern PROPERTY_INDEX = Pattern.compile("properties\\[(\\d+)]");

	private final ContinuumModelStore model;

	private final MetatypeRuleStore ruleStore;

	private final PropertyAccess propertyAccess;

	private final TrmRules trm;

	private final Clock clock;

	public ContinuumPackageValidator(ContinuumModelStore model, MetatypeRuleStore ruleStore,
			PropertyAccess propertyAccess, TrmRules trm, Clock clock) {
		this.model = model;
		this.ruleStore = ruleStore;
		this.propertyAccess = propertyAccess;
		this.trm = trm;
		this.clock = clock;
	}

	/** An element after stage A: its input to the write path and the key of each property of it. */
	public record CheckedElement(Element element, UUID metatypeId, EntityInput input, List<String> keys) {
	}

	/** A connection after stage A: its input to the write path and the key of each property of it. */
	public record CheckedConnection(Connection connection, UUID metatypeId, EntityInput input, List<String> keys) {
	}

	/** A package that passed stage A with everything the import writes it with. */
	public record Validated(Parsed parsed, Content content, ContinuumModelStore.Parts parts, MetatypeRules rules,
			List<CheckedElement> elements, List<CheckedConnection> connections) {

		/** The element with this ID of the package. */
		public CheckedElement element(String id) {
			return this.elements.stream().filter((checked) -> checked.element().id().equals(id)).findFirst().orElse(null);
		}

	}

	/**
	 * Checks the package.
	 *
	 * @throws ContinuumPackageRejectedException with the errors of the first stage that failed
	 */
	public Validated validate(OeaPrincipal principal, Parsed parsed) {
		Errors errors = new Errors(parsed);
		Content content = ContinuumContentParser.parse(parsed, errors);
		if (!errors.isEmpty() || content == null) {
			throw errors.exception().forPackage(packageId(parsed));
		}
		ContinuumModelStore.Parts parts = this.model.get().parts();
		incomplete(content, parts, errors);
		if (!errors.isEmpty()) {
			throw errors.exception().forPackage(content.packageId());
		}
		MetatypeRules rules = MetatypeRules.load(this.ruleStore, LocalDate.now(this.clock))
			.forWriter(PropertyWriteAccess.writer(this.propertyAccess.of(principal)));
		Map<String, CheckedElement> byId = new LinkedHashMap<>();
		List<CheckedElement> elements = new ArrayList<>();
		for (Element element : content.elements()) {
			CheckedElement checked = checkElement(element, parts, rules, errors);
			elements.add(checked);
			byId.put(element.id(), checked);
		}
		List<CheckedConnection> connections = new ArrayList<>();
		for (Connection connection : content.connections()) {
			connections.add(checkConnection(connection, parts, rules, byId, errors));
		}
		trmTree(content, byId, rules, errors);
		graphRules(content, byId, errors);
		if (!errors.isEmpty()) {
			throw errors.exception().forPackage(content.packageId());
		}
		return new Validated(parsed, content, parts, rules, List.copyOf(elements), List.copyOf(connections));
	}

	private static String packageId(Parsed parsed) {
		ContinuumPackageReader.Node id = (parsed.root() != null) ? parsed.root().get("packageId") : null;
		return (id != null && id.scalar() != null && ContinuumContentParser.PACKAGE_ID.matcher(id.scalar()).matches())
				? id.scalar() : null;
	}

	/** One error per part of the continuum model the package uses and that is unset, at the first use. */
	private static void incomplete(Content content, ContinuumModelStore.Parts parts, Errors errors) {
		Set<String> reported = new HashSet<>();
		for (Element element : content.elements()) {
			unset(element.part().part(), parts, "/elements/" + element.index() + "/part", reported, errors);
			element.values().keySet().forEach((key) -> {
				ContinuumModels.Part value = ContinuumContent.VALUE_PARTS.get(key);
				if (value != null) {
					unset(value, parts, "/elements/" + element.index() + "/values/" + key, reported, errors);
				}
			});
		}
		for (Connection connection : content.connections()) {
			unset(connection.part().part(), parts, "/connections/" + connection.index() + "/part", reported, errors);
			connection.values().keySet().forEach((key) -> {
				ContinuumModels.Part value = ContinuumContent.VALUE_PARTS.get(key);
				if (value != null) {
					unset(value, parts, "/connections/" + connection.index() + "/values/" + key, reported, errors);
				}
			});
		}
	}

	private static void unset(ContinuumModels.Part part, ContinuumModelStore.Parts parts, String pointer,
			Set<String> reported, Errors errors) {
		if (ContinuumContent.id(part, parts) == null && reported.add(part.field())) {
			errors.add(pointer, INCOMPLETE, "The part " + part.field() + " of the continuum model is unset.");
		}
	}

	private CheckedElement checkElement(Element element, ContinuumModelStore.Parts parts, MetatypeRules rules,
			Errors errors) {
		String base = "/elements/" + element.index();
		UUID metatype = ContinuumContent.id(element.part().part(), parts);
		List<String> keys = new ArrayList<>();
		List<EntityInput.PropertyInput> properties = properties(element.values(), parts, base, keys, errors);
		EntityInput input = new EntityInput(element.name(), metatype, element.id(), element.description(), null, null,
				null, properties);
		EntityValidator.Checked checked = EntityValidator.check(input, rules, null, Map.of(), (id, type) -> false, false,
				EntityValidator.Necessity.WARN);
		issues(checked.errors(), base, keys, errors);
		packageMandatory(checked, rules, base, errors);
		return new CheckedElement(element, metatype, input, List.copyOf(keys));
	}

	private CheckedConnection checkConnection(Connection connection, ContinuumModelStore.Parts parts,
			MetatypeRules rules, Map<String, CheckedElement> byId, Errors errors) {
		String base = "/connections/" + connection.index();
		UUID metatype = ContinuumContent.id(connection.part().part(), parts);
		CheckedElement source = byId.get(connection.sourceId());
		CheckedElement target = byId.get(connection.targetId());
		MetatypeRules.Metatype type = rules.metatype(metatype);
		if (type != null && type.connection()) {
			if (!rules.allows(type, true, source.metatypeId())) {
				errors.add(base + "/sourceId", "SOURCE_NOT_ALLOWED", "The connection type does not allow this source.");
			}
			if (!rules.allows(type, false, target.metatypeId())) {
				errors.add(base + "/targetId", "TARGET_NOT_ALLOWED", "The connection type does not allow this target.");
			}
		}
		List<String> keys = new ArrayList<>();
		List<EntityInput.PropertyInput> properties = properties(connection.values(), parts, base, keys, errors);
		String name = source.element().name() + " → " + target.element().name();
		if (name.length() > ContinuumContentParser.MAX_NAME) {
			name = name.substring(0, ContinuumContentParser.MAX_NAME);
		}
		EntityInput input = new EntityInput(name, metatype, connection.id(), connection.description(), null, null, null,
				properties);
		EntityValidator.Checked checked = EntityValidator.check(input, rules, null, Map.of(), (id, kind) -> false, true,
				EntityValidator.Necessity.WARN);
		issues(checked.errors(), base, keys, errors);
		packageMandatory(checked, rules, base, errors);
		return new CheckedConnection(connection, metatype, input, List.copyOf(keys));
	}

	private static List<EntityInput.PropertyInput> properties(Map<String, String> values,
			ContinuumModelStore.Parts parts, String base, List<String> keys, Errors errors) {
		List<EntityInput.PropertyInput> properties = new ArrayList<>();
		values.forEach((key, value) -> {
			ContinuumModels.Part part = ContinuumContent.VALUE_PARTS.get(key);
			UUID definition = (part != null) ? ContinuumContent.id(part, parts) : null;
			if (part == null) {
				try {
					definition = UUID.fromString(key);
				}
				catch (IllegalArgumentException ex) {
					String reason = "lastReviewed".equals(key)
							? "The last review is the organization's: it is not set by a package."
							: "A value names a value part of the continuum model or a property definition ID.";
					errors.add(base + "/values/" + key.replace("~", "~0").replace("/", "~1"),
							"lastReviewed".equals(key) ? "VALUE_NOT_OFFERED" : "UNKNOWN_VALUE_KEY", reason);
					return;
				}
			}
			keys.add(key);
			properties.add(new EntityInput.PropertyInput(definition, value));
		});
		return properties;
	}

	/** Maps the errors of the write path to the pointer of the element or connection. */
	private static void issues(List<Issue> issues, String base, List<String> keys, Errors errors) {
		for (Issue issue : issues) {
			String field = issue.field();
			String pointer = base;
			if ("name".equals(field) || "description".equals(field)) {
				pointer = base + "/" + field;
			}
			else if (field.startsWith("properties")) {
				Matcher matcher = PROPERTY_INDEX.matcher(field);
				if (matcher.find() && Integer.parseInt(matcher.group(1)) < keys.size()) {
					pointer = base + "/values/" + keys.get(Integer.parseInt(matcher.group(1)));
				}
				else if (!keys.isEmpty()) {
					pointer = base + "/values";
				}
			}
			errors.add(pointer, issue.code(), issue.message());
		}
	}

	/** A property that the mapping of the package makes mandatory and that has no value is an error, not a warning. */
	private static void packageMandatory(EntityValidator.Checked checked, MetatypeRules rules, String base,
			Errors errors) {
		if (checked.metatype() == null || checked.fields() == null) {
			return;
		}
		UUID problem = (rules.problemRule() != null && rules.isA(checked.metatype().id(), rules.problemRule().pattern())
				&& !checked.metatype().connection()) ? rules.problemRule().problem() : null;
		for (MetatypeRules.Mapping mapping : checked.metatype().mappings().values()) {
			UUID id = mapping.definition().id();
			if ("mandatory".equals(mapping.necessity()) && !checked.values().containsKey(id)
					&& rules.packageProperty(checked.metatype().id(), id) && rules.writable(mapping.definition(), null)
					&& !id.equals(problem)) {
				errors.add(base, "MANDATORY_MISSING",
						"The mandatory property " + mapping.definition().name() + " has no value.");
			}
		}
	}

	/** The TRM rules of the parent on the tree of the package: the levels start at 1 on the top level. */
	private void trmTree(Content content, Map<String, CheckedElement> byId, MetatypeRules rules, Errors errors) {
		Map<String, Integer> levels = new HashMap<>();
		for (Element element : content.elements()) {
			if (element.parentId() == null) {
				continue;
			}
			int parentLevel = level(element.parentId(), byId, levels);
			CheckedElement parent = byId.get(element.parentId());
			CheckedElement child = byId.get(element.id());
			this.trm.checkParent(rules, child.metatypeId(), parent.metatypeId(), parentLevel, 1)
				.ifPresent((violation) -> errors.add("/elements/" + element.index() + "/parentId", violation.code(),
						violation.message()));
		}
	}

	private static int level(String id, Map<String, CheckedElement> byId, Map<String, Integer> levels) {
		Integer known = levels.get(id);
		if (known != null) {
			return known;
		}
		Element element = byId.get(id).element();
		int level = (element.parentId() == null) ? 1 : level(element.parentId(), byId, levels) + 1;
		levels.put(id, level);
		return level;
	}

	/** The rules that the write path checks against the repository, computed over the package graph. */
	private void graphRules(Content content, Map<String, CheckedElement> byId, Errors errors) {
		refinementCycles(content, byId, errors);
		Map<String, String> preferred = new HashMap<>();
		Map<String, Set<String>> assigned = new HashMap<>();
		for (Connection connection : content.connections()) {
			ConnectionPart part = connection.part();
			if (part != ConnectionPart.PREFERRED_STANDARD && part != ConnectionPart.ACCEPTED_ALTERNATIVE
					&& part != ConnectionPart.DEPRECATED_OPTION) {
				continue;
			}
			String pointer = "/connections/" + connection.index() + "/targetId";
			if (part == ConnectionPart.PREFERRED_STANDARD
					&& preferred.putIfAbsent(connection.sourceId(), connection.id()) != null) {
				errors.add(pointer, TrmRules.PREFERRED_NOT_UNIQUE, "The category already has a preferred standard.");
				continue;
			}
			if (!assigned.computeIfAbsent(connection.sourceId(), (key) -> new HashSet<>()).add(connection.targetId())) {
				errors.add(pointer, TrmRules.SBB_NOT_EXCLUSIVE,
						"The SBB is already assigned to the category as preferred standard, accepted alternative or "
								+ "deprecated option.");
			}
		}
	}

	/**
	 * A cycle of the {@code refines} connections of the package, one error per connection that closes a cycle, in the
	 * order of the file; the message names the entities of the cycle from the source of its first connection, as
	 * {@link ContinuumRules} does ("Cycle detected: A → B → C → A"), the field is that connection.
	 */
	private void refinementCycles(Content content, Map<String, CheckedElement> byId, Errors errors) {
		Map<String, List<Connection>> outgoing = new HashMap<>();
		for (Connection connection : content.connections()) {
			if (connection.part() != ConnectionPart.REFINES) {
				continue;
			}
			List<Connection> path = path(outgoing, connection.targetId(), connection.sourceId());
			if (path == null) {
				outgoing.computeIfAbsent(connection.sourceId(), (key) -> new ArrayList<>()).add(connection);
				continue;
			}
			List<Connection> cycle = new ArrayList<>();
			cycle.add(connection);
			cycle.addAll(path);
			int first = 0;
			for (int i = 1; i < cycle.size(); i++) {
				if (cycle.get(i).index() < cycle.get(first).index()) {
					first = i;
				}
			}
			Collections.rotate(cycle, -first);
			List<String> names = new ArrayList<>();
			cycle.forEach((step) -> names.add(byId.get(step.sourceId()).element().name()));
			names.add(names.get(0));
			errors.add("/connections/" + cycle.get(0).index() + "/targetId", ContinuumRules.CYCLE,
					"Cycle detected: " + String.join(" → ", names));
		}
	}

	/** The connections of a path from {@code from} to {@code to} along the refinements so far, or {@code null}. */
	private static List<Connection> path(Map<String, List<Connection>> outgoing, String from, String to) {
		if (from.equals(to)) {
			return new ArrayList<>();
		}
		Map<String, Connection> via = new HashMap<>();
		Set<String> visited = new HashSet<>();
		visited.add(from);
		Deque<String> queue = new ArrayDeque<>();
		queue.add(from);
		while (!queue.isEmpty()) {
			String current = queue.poll();
			for (Connection next : outgoing.getOrDefault(current, List.of())) {
				if (!visited.add(next.targetId())) {
					continue;
				}
				via.put(next.targetId(), next);
				if (next.targetId().equals(to)) {
					List<Connection> chain = new ArrayList<>();
					for (String at = to; !at.equals(from); at = via.get(at).sourceId()) {
						chain.add(0, via.get(at));
					}
					return chain;
				}
				queue.add(next.targetId());
			}
		}
		return null;
	}

}
