package io.oea.app.continuum;

import io.oea.app.entity.AtomicBatchFailedException;
import io.oea.app.entity.EntityBatch;
import io.oea.app.entity.ContinuumNotices;
import io.oea.app.entity.EntityInput;
import io.oea.app.entity.ImportedEntities;
import io.oea.app.entity.Issue;
import io.oea.app.metamodel.ContinuumModels;
import io.oea.app.metamodel.OverrideAccessAudit;
import io.oea.app.metamodel.PropertyAccess;
import io.oea.app.metamodel.PropertyVisibility;
import io.oea.app.security.OeaPrincipal;
import io.oea.audit.AuditEvent;
import io.oea.core.continuum.ContinuumStore;
import io.oea.core.entity.EntityStore;
import io.oea.core.entity.MetatypeRuleStore;
import io.oea.core.metamodel.ContinuumModelStore;
import io.oea.core.metamodel.MetatypeStore;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The building block library of the Enterprise Continuum (design D5 and D9 of
 * us-107-continuum-building-blocks, D6 of us-109-patterns-reference-architectures): lists the active ABBs,
 * SBBs, patterns and reference architectures of the continuum model with their refinements,
 * implementations, related patterns and compositions, and creates one with its connections through
 * {@link EntityBatch#createWithConnections}. Permissions are checked from the contract.
 */
@Service
public class ContinuumLibrary {

	/** The channel of an audited read through an override role. */
	static final String CHANNEL = "continuum-library";

	/** The longest name part of a filter. */
	public static final int MAX_NAME_FILTER = 100;

	/** At most this many implemented or refined ABBs are listed per building block. */
	static final int LISTED_IMPLEMENTED = 20;

	/** An ABB refines at most this many ABBs (the technical limit of the form, design D8 of us-108-sbb-governance-protection). */
	public static final int MAX_REFINED = 50;

	/** A pattern is related to at most this many patterns (design D6 of us-109-patterns-reference-architectures). */
	public static final int MAX_RELATED = 50;

	/** A reference architecture is composed of at most this many ABBs and patterns (design D6, a limit against oversized requests). */
	public static final int MAX_COMPOSED = 100;

	/** The kinds of the library, in the order of the building block kinds of the continuum model. */
	static final List<String> KINDS = List.of("abb", "sbb", "pattern", "referenceArchitecture");

	private static final UUID NIL = new UUID(0L, 0L);

	private static final Pattern PROPERTY_INDEX = Pattern.compile("^properties\\[(\\d+)]\\.(?:propertyDefId|value)$");

	private static final Pattern MANDATORY = Pattern.compile("^The mandatory property (.+) has no value\\.$");

	private static final Pattern PROPERTY_NAME = Pattern.compile("^properties\\[(.+)]$");

	private static final Pattern CONNECTION_INDEX = Pattern.compile("^connections\\[(\\d+)]\\..*$");

	private final ContinuumModelStore model;

	private final ContinuumStore store;

	private final MetatypeStore metatypes;

	private final MetatypeRuleStore ruleStore;

	private final EntityStore entities;

	private final PropertyAccess propertyAccess;

	private final OverrideAccessAudit overrideAudit;

	private final EntityBatch batch;

	private final PropertyVisibility visibility;

	private final ImportedEntities imported;

	private final ContinuumNotices notices;

	public ContinuumLibrary(ContinuumModelStore model, ContinuumStore store, MetatypeStore metatypes,
			MetatypeRuleStore ruleStore, EntityStore entities, PropertyAccess propertyAccess,
			OverrideAccessAudit overrideAudit, EntityBatch batch, PropertyVisibility visibility,
			ImportedEntities imported, ContinuumNotices notices) {
		this.imported = imported;
		this.notices = notices;
		this.visibility = visibility;
		this.model = model;
		this.store = store;
		this.metatypes = metatypes;
		this.ruleStore = ruleStore;
		this.entities = entities;
		this.propertyAccess = propertyAccess;
		this.overrideAudit = overrideAudit;
		this.batch = batch;
	}

	/**
	 * A page request; {@code kind} is one of the four kinds or {@code null}, {@code level} an enum value ID, {@code none}
	 * or {@code null}, {@code approved} keeps the building blocks with the approved architecture governance status.
	 */
	public record Query(String kind, String level, String q, int pageSize, String cursor, boolean approved) {

		public Query(String kind, String level, String q, int pageSize, String cursor) {
			this(kind, level, q, pageSize, cursor, false);
		}

	}

	/** The continuum level of a building block. */
	public record Level(UUID id, String value) {
	}

	/** An entity named by ID and name. */
	public record Ref(int entityId, String name) {
	}

	/** One card of the library. */
	public record Item(int entityId, String name, UUID metatypeId, String metatypeName, String metatypeAbbreviation,
			String kind, Level level, boolean levelRestricted, String governanceStatus,
			boolean governanceStatusRestricted, List<Ref> refines, int refinesCount, List<Ref> implementsList,
			int implementsCount, List<Ref> related, int relatedCount, List<Ref> composedOfAbbs, int composedOfAbbCount,
			List<Ref> composedOfPatterns, int composedOfPatternCount, io.oea.app.entity.SourcePackage sourcePackage,
			boolean withoutAbbReference, boolean withoutComposition) {
	}

	/** A page of the library. */
	public record Page(List<Item> items, String nextCursor) {
	}

	/**
	 * One page of the library as the principal may read it.
	 *
	 * @throws ContinuumException for a level that is no value of the continuum level (422, {@code level}) and
	 *     for a cursor of another query (400, {@code cursor})
	 */
	@Transactional(readOnly = true)
	public Page list(OeaPrincipal principal, Query query) {
		if (query.kind() != null && !KINDS.contains(query.kind())) {
			String message = "The kind must be abb, sbb, pattern or referenceArchitecture.";
			throw new ContinuumException(ContinuumException.Reason.INVALID_REQUEST, message,
					List.of(new Issue("kind", "INVALID_VALUE", message)));
		}
		ContinuumModelStore.Row row = this.model.get();
		ContinuumModelStore.Parts parts = row.parts();
		Map<UUID, UUID> bases = this.metatypes.bases();
		Set<UUID> abbTypes = family(parts.abb(), bases);
		Set<UUID> sbbTypes = family(parts.sbb(), bases);
		Set<UUID> patternTypes = family(parts.pattern(), bases);
		Set<UUID> referenceTypes = family(parts.referenceArchitecture(), bases);
		UUID levelProperty = parts.continuumLevel();
		String levelValue = null;
		boolean none = "none".equals(query.level());
		if (query.level() != null && !none) {
			levelValue = levelValueOf(levelProperty, query.level());
		}
		UUID architectureProperty = parts.architectureGovernanceStatus();
		String approvedValue = null;
		if (query.approved()) {
			if (architectureProperty != null && parts.approvedStatus() != null) {
				approvedValue = this.store.enumValueText(architectureProperty, parts.approvedStatus());
			}
			if (approvedValue == null) {
				String message = "The approved filter needs the architecture governance status and its approved value in the continuum model.";
				throw new ContinuumException(ContinuumException.Reason.INVALID, message,
						List.of(new Issue("approved", "CONTINUUM_MODEL_INCOMPLETE", message)));
			}
		}
		PropertyAccess.Snapshot access = this.propertyAccess.of(principal);
		boolean levelReadable = levelProperty != null && readable(access, levelProperty);
		UUID governanceProperty = parts.governanceStatus();
		boolean governanceReadable = governanceProperty != null && readable(access, governanceProperty);
		boolean architectureReadable = architectureProperty != null && readable(access, architectureProperty);
		String fingerprint = fingerprint(query);
		String afterName = null;
		Integer afterId = null;
		if (query.cursor() != null) {
			String[] position = decode(query.cursor(), fingerprint);
			afterName = position[0];
			afterId = Integer.parseInt(position[1]);
		}
		if (approvedValue != null && !access.readableCompletely(architectureProperty)) {
			// an approval the reader may read only through an override role does not count and is not audited (D10)
			return new Page(List.of(), null);
		}
		List<String> wanted = (query.kind() == null) ? KINDS : List.of(query.kind());
		List<ContinuumStore.Block> blocks = this.store.blocks(
				new ContinuumStore.Filter(abbTypes, sbbTypes, patternTypes, referenceTypes, wanted,
						(levelProperty != null) ? levelProperty : NIL, levelReadable, levelValue, none, query.q(),
						afterName, afterId, approvedValue),
				(governanceProperty != null) ? governanceProperty : NIL,
				(architectureProperty != null) ? architectureProperty : NIL, query.pageSize() + 1);
		boolean more = blocks.size() > query.pageSize();
		List<ContinuumStore.Block> page = more ? blocks.subList(0, query.pageSize()) : blocks;
		List<Integer> abbIds = idsOf(page, "abb");
		List<Integer> sbbIds = idsOf(page, "sbb");
		List<Integer> patternIds = idsOf(page, "pattern");
		List<Integer> referenceIds = idsOf(page, "referenceArchitecture");
		Map<Integer, ContinuumStore.Related> refined = this.store.related(abbIds,
				family(parts.refines(), bases), LISTED_IMPLEMENTED);
		Map<Integer, ContinuumStore.Related> implemented = this.store.related(sbbIds,
				family(parts.implementsType(), bases), LISTED_IMPLEMENTED);
		Map<Integer, ContinuumStore.Related> related = this.store.related(patternIds,
				family(parts.relatedTo(), bases), patternTypes, true, LISTED_IMPLEMENTED);
		Map<Integer, ContinuumStore.Related> composedAbbs = this.store.related(referenceIds,
				family(parts.composedOf(), bases), abbTypes, false, LISTED_IMPLEMENTED);
		Map<Integer, ContinuumStore.Related> composedPatterns = this.store.related(referenceIds,
				family(parts.composedOf(), bases), patternTypes, false, LISTED_IMPLEMENTED);
		List<Integer> pageIds = page.stream().map(ContinuumStore.Block::id).toList();
		Map<Integer, io.oea.app.entity.SourcePackage> origins = this.imported.sourcePackages(pageIds);
		Set<Integer> withoutAbb = this.notices.withoutAbbReference(sbbIds);
		Set<Integer> withoutComposition = this.notices.withoutComposition(referenceIds);
		List<Item> items = new ArrayList<>();
		Map<UUID, Set<Integer>> overridden = new LinkedHashMap<>();
		for (ContinuumStore.Block block : page) {
			Level level = (levelReadable && block.level() != null && block.levelId() != null)
					? new Level(block.levelId(), block.level()) : null;
			boolean levelRestricted = levelProperty != null && !levelReadable;
			boolean sbb = "sbb".equals(block.kind());
			boolean hasArchitectureStatus = "abb".equals(block.kind()) || "referenceArchitecture".equals(block.kind());
			UUID statusProperty = sbb ? governanceProperty : architectureProperty;
			boolean statusReadable = sbb ? governanceReadable : architectureReadable;
			String stored = sbb ? block.governanceStatus() : block.architectureStatus();
			String status = ((sbb || hasArchitectureStatus) && statusReadable) ? stored : null;
			boolean statusRestricted = (sbb || hasArchitectureStatus) && statusProperty != null && !statusReadable;
			items.add(new Item(block.id(), block.name(), block.metatypeId(), block.metatypeName(), block.abbreviation(),
					block.kind(), level, levelRestricted, status, statusRestricted, refs(refined.get(block.id())),
					count(refined.get(block.id())), refs(implemented.get(block.id())),
					count(implemented.get(block.id())), refs(related.get(block.id())), count(related.get(block.id())),
					refs(composedAbbs.get(block.id())), count(composedAbbs.get(block.id())),
					refs(composedPatterns.get(block.id())), count(composedPatterns.get(block.id())),
					origins.get(block.id()), withoutAbb.contains(block.id()),
					withoutComposition.contains(block.id())));
			if (level != null && access.throughOverride(levelProperty)) {
				overridden.computeIfAbsent(levelProperty, (key) -> new LinkedHashSet<>()).add(block.id());
			}
			if (status != null && access.throughOverride(statusProperty)) {
				overridden.computeIfAbsent(statusProperty, (key) -> new LinkedHashSet<>()).add(block.id());
			}
		}
		if (!overridden.isEmpty()) {
			Map<UUID, String> names = new HashMap<>();
			if (levelProperty != null) {
				names.put(levelProperty, row.names().continuumLevel());
			}
			if (governanceProperty != null) {
				names.put(governanceProperty, row.names().governanceStatus());
			}
			if (architectureProperty != null) {
				names.put(architectureProperty, row.names().architectureGovernanceStatus());
			}
			this.overrideAudit.append(principal, CHANNEL, 0, "continuum-library", "building-blocks", names, overridden);
		}
		String next = null;
		if (more) {
			ContinuumStore.Block last = page.get(page.size() - 1);
			next = encode(fingerprint, last.name(), last.id());
		}
		return new Page(List.copyOf(items), next);
	}

	private static List<Integer> idsOf(List<ContinuumStore.Block> page, String kind) {
		return page.stream().filter((b) -> kind.equals(b.kind())).map(ContinuumStore.Block::id).toList();
	}

	private static List<Ref> refs(ContinuumStore.Related related) {
		return (related != null) ? related.items().stream().map(ContinuumLibrary::ref).toList() : List.of();
	}

	private static int count(ContinuumStore.Related related) {
		return (related != null) ? related.count() : 0;
	}

	private static Ref ref(ContinuumStore.Ref ref) {
		return new Ref(ref.entityId(), ref.name());
	}

	/** Whether the reader reads the property of every entity: a public one, a restricted one with a read role, or through an override role. */
	private static boolean readable(PropertyAccess.Snapshot access, UUID property) {
		return access.override() || access.readableCompletely(property);
	}

	private String levelValueOf(UUID levelProperty, String level) {
		UUID id = null;
		try {
			id = UUID.fromString(level);
		}
		catch (IllegalArgumentException ex) {
			// named below
		}
		String value = (levelProperty != null && id != null) ? this.store.enumValueText(levelProperty, id) : null;
		if (value == null) {
			throw new ContinuumException(ContinuumException.Reason.INVALID,
					"The level must be a value of the continuum level or none.",
					List.of(new Issue("level", "INVALID_VALUE", "The level is no value of the continuum level.")));
		}
		return value;
	}

	private static Set<UUID> family(UUID base, Map<UUID, UUID> bases) {
		Set<UUID> family = new HashSet<>();
		if (base == null) {
			return family;
		}
		family.add(base);
		for (UUID id : bases.keySet()) {
			UUID next = id;
			int guard = 0;
			while (next != null && guard++ < 64) {
				if (next.equals(base)) {
					family.add(id);
					break;
				}
				next = bases.get(next);
			}
		}
		return family;
	}

	private static String fingerprint(Query query) {
		return (query.kind() + "|" + query.level() + "|" + query.q() + "|" + query.approved()).hashCode() + "";
	}

	private static String encode(String fingerprint, String name, int id) {
		return Base64.getUrlEncoder()
			.withoutPadding()
			.encodeToString((fingerprint + "\n" + id + "\n" + name).getBytes(StandardCharsets.UTF_8));
	}

	/** The name and the ID of the position, or a 400 for a cursor of another query. */
	private static String[] decode(String cursor, String fingerprint) {
		try {
			String[] parts = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8).split("\n", 3);
			if (parts.length == 3 && parts[0].equals(fingerprint)) {
				Integer.parseInt(parts[1]);
				return new String[] { parts[2], parts[1] };
			}
		}
		catch (IllegalArgumentException ex) {
			// invalid below
		}
		throw new ContinuumException(ContinuumException.Reason.INVALID_REQUEST,
				"The cursor belongs to another query; repeat the query without it.",
				List.of(new Issue("cursor", "INVALID_VALUE", "The cursor belongs to another query.")));
	}

	/** The request to create a building block. */
	public record Create(String kind, String name, String description, List<EntityInput.PropertyInput> properties,
			List<Integer> refinesIds, List<Integer> implementsIds, List<Integer> relatedIds,
			List<Integer> composedOfIds, AuditEvent.Agent agent) {

		public Create(String kind, String name, String description, List<EntityInput.PropertyInput> properties,
				List<Integer> refinesIds, List<Integer> implementsIds, AuditEvent.Agent agent) {
			this(kind, name, description, properties, refinesIds, implementsIds, null, null, agent);
		}

	}

	/** The created building block with the IDs of its connections. */
	public record Created(int entityId, int version, List<Integer> connectionIds) {
	}

	/** One list of connections of a kind: its field, its connection metatype and what its targets must be. */
	private record Targets(String field, UUID connectionType, Set<UUID> allowed, String what, String connection) {
	}

	/**
	 * Creates the building block with its connections in one transaction.
	 *
	 * @throws AtomicBatchFailedException with the fields {@code kind}, {@code name}, {@code description},
	 *     {@code properties[<id>]}, a list ({@code refinesIds}, {@code implementsIds}, {@code relatedIds},
	 *     {@code composedOfIds}) and {@code <list>[i]} (422)
	 * @throws ContinuumException for a duplicate or a list above its limit (400)
	 * @throws io.oea.app.security.PermissionDeniedException for a restricted property the principal may not write (403)
	 */
	@Transactional
	public Created create(OeaPrincipal principal, Create request) {
		ContinuumModelStore.Parts parts = this.model.get().parts();
		String kind = request.kind();
		UUID metatype = switch (kind) {
			case "abb" -> parts.abb();
			case "sbb" -> parts.sbb();
			case "pattern" -> parts.pattern();
			default -> parts.referenceArchitecture();
		};
		List<Issue> errors = new ArrayList<>();
		List<Integer> refinesIds = orEmpty(request.refinesIds());
		List<Integer> implementsIds = orEmpty(request.implementsIds());
		List<Integer> relatedIds = orEmpty(request.relatedIds());
		List<Integer> composedOfIds = orEmpty(request.composedOfIds());
		distinct("implementsIds", implementsIds, "The implemented ABBs must be distinct.", "An ABB is listed twice.");
		limited("refinesIds", refinesIds, MAX_REFINED, "An ABB refines at most " + MAX_REFINED + " ABBs.",
				"At most " + MAX_REFINED + " ABBs can be refined.");
		distinct("refinesIds", refinesIds, "The refined ABBs must be distinct.", "An ABB is listed twice.");
		limited("relatedIds", relatedIds, MAX_RELATED, "A pattern is related to at most " + MAX_RELATED + " patterns.",
				"At most " + MAX_RELATED + " patterns can be related.");
		distinct("relatedIds", relatedIds, "The related patterns must be distinct.", "A pattern is listed twice.");
		limited("composedOfIds", composedOfIds, MAX_COMPOSED,
				"A reference architecture is composed of at most " + MAX_COMPOSED + " ABBs and patterns.",
				"At most " + MAX_COMPOSED + " ABBs and patterns can be composed.");
		distinct("composedOfIds", composedOfIds, "The composed building blocks must be distinct.",
				"A building block is listed twice.");
		if (metatype == null) {
			throw new AtomicBatchFailedException(List.of(new Issue("kind", "KIND_NOT_CONFIGURED",
					"The continuum model names no metatype for this kind.")));
		}
		Map<UUID, UUID> bases = this.metatypes.bases();
		Set<UUID> abbTypes = family(parts.abb(), bases);
		Set<UUID> patternTypes = family(parts.pattern(), bases);
		Set<UUID> abbOrPattern = new HashSet<>(abbTypes);
		abbOrPattern.addAll(patternTypes);
		Targets refines = new Targets("refinesIds", parts.refines(), abbTypes, "ABB", "refines");
		Targets implementsTargets = new Targets("implementsIds", parts.implementsType(), abbTypes, "ABB", "implements");
		Targets related = new Targets("relatedIds", parts.relatedTo(), patternTypes, "pattern", "related-to");
		Targets composed = new Targets("composedOfIds", parts.composedOf(), abbOrPattern, "ABB or pattern",
				"composed-of");
		// a list belongs to one kind only
		record Lists(Targets targets, List<Integer> ids, String owner, String ownerText) {
		}
		List<Lists> lists = List.of(new Lists(refines, refinesIds, "abb", "Only an ABB refines ABBs."),
				new Lists(implementsTargets, implementsIds, "sbb", "Only an SBB implements ABBs."),
				new Lists(related, relatedIds, "pattern", "Only a pattern is related to patterns."),
				new Lists(composed, composedOfIds, "referenceArchitecture",
						"Only a reference architecture is composed of ABBs and patterns."));
		for (Lists list : lists) {
			if (!list.ids().isEmpty() && !list.owner().equals(kind)) {
				errors.add(new Issue(list.targets().field(), "NOT_ALLOWED", list.ownerText()));
			}
			else if (!list.ids().isEmpty() && list.targets().connectionType() == null) {
				errors.add(new Issue(list.targets().field(), "CONNECTION_NOT_CONFIGURED",
						"The continuum model names no metatype for " + list.targets().connection() + "."));
			}
		}
		if (!errors.isEmpty()) {
			throw new AtomicBatchFailedException(errors);
		}
		List<EntityBatch.NewConnection> connections = new ArrayList<>();
		for (Lists list : lists) {
			if (!list.owner().equals(kind)) {
				continue;
			}
			for (int i = 0; i < list.ids().size(); i++) {
				targetIssue(list.ids().get(i), list.targets(), list.targets().field() + "[" + i + "]", errors);
				connections.add(new EntityBatch.NewConnection(list.targets().connectionType(), list.ids().get(i)));
			}
		}
		if (!errors.isEmpty()) {
			throw new AtomicBatchFailedException(errors);
		}
		if (!connections.isEmpty()) {
			// a connection of a scoping type needs visibility-scope:assign, as in the batch (REQ-161)
			this.visibility.requireScopeAssignment(principal,
					connections.stream().map(EntityBatch.NewConnection::metatypeId).distinct().toList());
		}
		EntityInput input = new EntityInput(request.name(), metatype, null, request.description(), null, null, null,
				(request.properties() != null) ? request.properties() : List.of());
		try {
			EntityBatch.CreatedWithConnections created = this.batch.createWithConnections(principal, input,
					connections, request.agent());
			return new Created(created.entityId(), created.version(), created.connectionIds());
		}
		catch (AtomicBatchFailedException ex) {
			throw new AtomicBatchFailedException(mapFields(ex.getErrors(), request, kind));
		}
	}

	private static List<Integer> orEmpty(List<Integer> ids) {
		return (ids != null) ? ids : List.of();
	}

	private static void distinct(String field, List<Integer> ids, String message, String detail) {
		if (new HashSet<>(ids).size() != ids.size()) {
			throw new ContinuumException(ContinuumException.Reason.INVALID_REQUEST, message,
					List.of(new Issue(field, "DUPLICATE", detail)));
		}
	}

	private static void limited(String field, List<Integer> ids, int max, String message, String detail) {
		if (ids.size() > max) {
			throw new ContinuumException(ContinuumException.Reason.INVALID_REQUEST, message,
					List.of(new Issue(field, "TOO_MANY", detail)));
		}
	}

	private void targetIssue(int id, Targets targets, String field, List<Issue> errors) {
		EntityStore.Endpoint target = this.entities.endpoint(id).filter((found) -> !found.deleted()).orElse(null);
		if (target == null) {
			errors.add(new Issue(field, "TARGET_NOT_FOUND", "No active " + targets.what() + " has this ID."));
		}
		else if (!targets.allowed().contains(target.metatypeId())) {
			errors.add(new Issue(field, "TARGET_NOT_ALLOWED", "The entity is not an " + targets.what() + "."));
		}
	}

	/** Names the fields as the form knows them (design D9). */
	private List<Issue> mapFields(List<Issue> errors, Create request, String kind) {
		Map<String, UUID> definitions = new HashMap<>();
		this.ruleStore.definitions().forEach((id, definition) -> definitions.put(definition.name(), id));
		List<EntityInput.PropertyInput> properties = (request.properties() != null) ? request.properties() : List.of();
		List<Issue> mapped = new ArrayList<>();
		Set<String> seen = new HashSet<>();
		for (Issue issue : errors) {
			String field = issue.field();
			Matcher property = PROPERTY_INDEX.matcher(field);
			Matcher connection = CONNECTION_INDEX.matcher(field);
			if (property.matches()) {
				field = "properties[" + properties.get(Integer.parseInt(property.group(1))).propertyDefId() + "]";
			}
			else if ("properties".equals(field)) {
				Matcher name = MANDATORY.matcher(issue.message());
				UUID id = name.matches() ? definitions.get(name.group(1)) : null;
				if (id != null) {
					field = "properties[" + id + "]";
				}
			}
			else if (PROPERTY_NAME.matcher(field).matches() && definitions.containsKey(
					PROPERTY_NAME.matcher(field).replaceFirst("$1"))) {
				field = "properties[" + definitions.get(PROPERTY_NAME.matcher(field).replaceFirst("$1")) + "]";
			}
			else if (connection.matches()) {
				int index = Integer.parseInt(connection.group(1));
				// a building block has the connections of its one list, in the order of the request
				field = switch (kind) {
					case "abb" -> "refinesIds[";
					case "sbb" -> "implementsIds[";
					case "pattern" -> "relatedIds[";
					default -> "composedOfIds[";
				} + index + "]";
			}
			if (seen.add(field + "|" + issue.code())) {
				mapped.add(new Issue(field, issue.code(), issue.message()));
			}
		}
		return mapped;
	}

}
