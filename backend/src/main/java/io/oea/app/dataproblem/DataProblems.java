package io.oea.app.dataproblem;

import io.oea.app.access.LanguagePreferences;
import io.oea.app.catalog.Catalogs;
import io.oea.app.entity.EntityBlocks;
import io.oea.app.entity.MandatoryConnections;
import io.oea.app.entity.MetatypeRules;
import io.oea.app.metamodel.MetamodelLabels;
import io.oea.app.metamodel.PropertyAccess;
import io.oea.app.security.OeaPrincipal;
import io.oea.audit.AuditHead;
import io.oea.core.dataproblem.DataProblemStore;
import io.oea.core.diagram.DiagramStore;
import io.oea.core.entity.MetatypeRuleStore;
import io.oea.core.solution.OpenIssueStore;
import io.oea.core.solution.OpenIssueStore.IssueRow;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * The data problems of the repository for the message log (US-172, REQ-222; design D1 to D3 of
 * us-172-message-log): the missing mandatory and recommended values of active entities, connections and entities
 * that an open solution proposes, and the open issues that still hold. The list is computed once per state of the
 * repository and instance, keyed by the head of the audit chain and the date, and each read filters it for its
 * caller: visibility, filters, order, number and page happen in memory.
 */
@Service
public class DataProblems {

	/** The kinds of a problem. */
	public static final String MANDATORY_MISSING = EntityBlocks.MANDATORY_MISSING;

	public static final String RECOMMENDED_MISSING = "recommended-missing";

	public static final String MANDATORY_CONNECTION_MISSING = "mandatory-connection-missing";

	public static final String ERROR = "error";

	public static final String WARNING = "warning";

	private final DataProblemStore store;

	private final OpenIssueStore issues;

	private final EntityBlocks blocks;

	private final MetatypeRuleStore ruleStore;

	private final PropertyAccess access;

	private final MetamodelLabels labels;

	private final LanguagePreferences languages;

	private final AuditHead head;

	private final Catalogs catalogs;

	private final DiagramStore diagrams;

	private final Clock clock;

	private final MandatoryConnections mandatory;

	private final Object computing = new Object();

	private volatile Shared shared;

	public DataProblems(DataProblemStore store, OpenIssueStore issues, EntityBlocks blocks, MetatypeRuleStore ruleStore,
			PropertyAccess access, MetamodelLabels labels, LanguagePreferences languages, AuditHead head,
			Catalogs catalogs, DiagramStore diagrams, Clock clock, MandatoryConnections mandatory) {
		this.mandatory = mandatory;
		this.store = store;
		this.issues = issues;
		this.blocks = blocks;
		this.ruleStore = ruleStore;
		this.access = access;
		this.labels = labels;
		this.languages = languages;
		this.head = head;
		this.catalogs = catalogs;
		this.diagrams = diagrams;
		this.clock = clock;
	}

	/** A problem of the shared list, without labels and visibility. */
	record Problem(String severity, String kind, Integer entityId, UUID deltaId, String entityName, UUID metatypeId,
			String metatypeName, UUID propertyDefId, String field, String label, UUID solutionId, String solutionName, UUID issueId) {
	}

	/** The list with the state it was computed for. */
	private record Shared(long head, LocalDate date, List<Problem> problems) {
	}

	/** The read: the optional filters and the page; the contract checks the page limits. */
	public record Query(String severity, UUID metatypeId, UUID diagramId, UUID solutionId, UUID catalogId, Integer entityId,
			int page, int pageSize) {
	}

	/** A solution of a problem. */
	public record SolutionRef(UUID id, String name) {
	}

	/** A problem as the caller reads it. */
	public record Row(String severity, String kind, Integer entityId, UUID deltaId, String entityName, UUID metatypeId,
			String metatypeName, String field, String label, SolutionRef solution, UUID issueId) {
	}

	/** One page with the total number. */
	public record Page(List<Row> items, int page, int pageSize, long totalElements, int totalPages) {
	}

	/**
	 * One page of the problems the caller may read.
	 *
	 * @throws InvalidDataProblemQueryException for two views at once (400)
	 * @throws NoSuchElementException for a view that does not exist or may not be seen (404)
	 */
	public Page list(OeaPrincipal principal, Query query) {
		if (query.severity() != null && !ERROR.equals(query.severity()) && !WARNING.equals(query.severity())) {
			throw new InvalidDataProblemQueryException("The parameter 'severity' is invalid.", List.of("severity"));
		}
		List<String> views = new ArrayList<>();
		if (query.diagramId() != null) {
			views.add("diagramId");
		}
		if (query.solutionId() != null) {
			views.add("solutionId");
		}
		if (query.catalogId() != null) {
			views.add("catalogId");
		}
		if (query.entityId() != null) {
			views.add("entityId");
		}
		if (views.size() > 1) {
			throw new InvalidDataProblemQueryException("At most one of " + String.join(", ", views) + " may be set.", views);
		}
		UUID metatype = query.metatypeId();
		Set<Integer> entities = null;
		UUID solution = null;
		if (query.diagramId() != null) {
			if (!this.diagrams.existsActive(query.diagramId())) {
				throw new NoSuchElementException("diagram " + query.diagramId());
			}
			entities = this.store.entitiesOfDiagram(query.diagramId());
		}
		else if (query.solutionId() != null) {
			if (!this.store.solutionExists(query.solutionId())) {
				throw new NoSuchElementException("solution " + query.solutionId());
			}
			solution = query.solutionId();
			entities = this.store.entitiesOfSolution(solution);
		}
		else if (query.catalogId() != null) {
			UUID primary = this.catalogs.get(principal, query.catalogId()).primaryMetatypeId();
			if (metatype != null && !metatype.equals(primary)) {
				return empty(query);
			}
			metatype = primary;
		}
		else if (query.entityId() != null) {
			if (!this.store.entityExists(query.entityId())) {
				throw new NoSuchElementException("entity " + query.entityId());
			}
			entities = Set.of(query.entityId());
		}
		List<Problem> shared = shared();
		PropertyAccess.Snapshot readable = this.access.of(principal);
		List<Problem> filtered = new ArrayList<>();
		for (Problem problem : shared) {
			if (query.severity() != null && !query.severity().equals(problem.severity())) {
				continue;
			}
			if (metatype != null && !metatype.equals(problem.metatypeId())) {
				continue;
			}
			if (entities != null || solution != null) {
				boolean inView = (problem.entityId() != null && entities != null && entities.contains(problem.entityId()))
						|| (solution != null && solution.equals(problem.solutionId()));
				if (!inView) {
					continue;
				}
			}
			filtered.add(problem);
		}
		List<Problem> visible = visible(readable, filtered);
		String language = this.languages.language(principal);
		Set<UUID> properties = new HashSet<>();
		visible.stream().map(Problem::propertyDefId).filter(Objects::nonNull).forEach(properties::add);
		Map<UUID, String> propertyLabels = this.labels.propertyLabels(language, properties);
		List<Row> rows = new ArrayList<>(visible.size());
		for (Problem problem : visible) {
			rows.add(row(problem, propertyLabels));
		}
		rows.sort(ORDER);
		long total = rows.size();
		long from = (long) query.page() * query.pageSize();
		List<Row> items = (from >= total) ? List.of()
				: List.copyOf(rows.subList((int) from, (int) Math.min(total, from + query.pageSize())));
		return new Page(items, query.page(), query.pageSize(), total,
				(int) ((total + query.pageSize() - 1) / query.pageSize()));
	}

	/** Forgets the shared list (tests). */
	void clear() {
		this.shared = null;
	}

	private static Page empty(Query query) {
		return new Page(List.of(), query.page(), query.pageSize(), 0, 0);
	}

	private static final Comparator<Row> ORDER = Comparator
		.comparingInt((Row row) -> ERROR.equals(row.severity()) ? 0 : 1)
		.thenComparing(Row::entityName, String.CASE_INSENSITIVE_ORDER)
		.thenComparing(Row::entityName)
		.thenComparing((Row row) -> (row.entityId() != null) ? row.entityId() : Integer.MAX_VALUE)
		.thenComparing((Row row) -> Objects.toString(row.deltaId(), ""))
		.thenComparing(Row::label, String.CASE_INSENSITIVE_ORDER)
		.thenComparing(Row::field)
		.thenComparing((Row row) -> Objects.toString((row.solution() != null) ? row.solution().id() : null, ""))
		.thenComparing(Row::kind);

	private Row row(Problem problem, Map<UUID, String> propertyLabels) {
		String label = (problem.propertyDefId() != null)
				? propertyLabels.getOrDefault(problem.propertyDefId(), problem.field())
				: (problem.label() != null) ? problem.label() : systemLabel(problem.field());
		SolutionRef solution = (problem.solutionId() != null) ? new SolutionRef(problem.solutionId(), problem.solutionName())
				: null;
		return new Row(problem.severity(), problem.kind(), problem.entityId(), problem.deltaId(), problem.entityName(),
				problem.metatypeId(), problem.metatypeName(), problem.field(), label, solution, problem.issueId());
	}

	private static String systemLabel(String field) {
		return switch (field) {
			case "name" -> "Name";
			case "description" -> "Description";
			default -> field;
		};
	}

	/**
	 * The problems of a property the caller may read: readable for the entity without the override role, and for a
	 * proposal (no entity can be in a scope) only a public property or one with a read role. The scope of all
	 * entities in question is asked first, one query per scoping type.
	 */
	private static List<Problem> visible(PropertyAccess.Snapshot readable, List<Problem> problems) {
		Set<Integer> scoped = new HashSet<>();
		for (Problem problem : problems) {
			if (problem.entityId() != null && problem.propertyDefId() != null
					&& readable.connectionScoped(problem.propertyDefId())) {
				scoped.add(problem.entityId());
			}
		}
		readable.prefetch(scoped);
		List<Problem> visible = new ArrayList<>(problems.size());
		for (Problem problem : problems) {
			UUID property = problem.propertyDefId();
			boolean allowed = property == null || ((problem.entityId() != null)
					? readable.readableForWithoutOverride(property, problem.entityId())
					: readable.readableCompletely(property));
			if (allowed) {
				visible.add(problem);
			}
		}
		return visible;
	}

	/** The list for the current state, computed once per state (design D3). */
	private List<Problem> shared() {
		LocalDate today = LocalDate.now(this.clock);
		long state = this.head.sequence();
		Shared current = this.shared;
		if (current != null && current.head() >= state && current.date().equals(today)) {
			return current.problems();
		}
		synchronized (this.computing) {
			current = this.shared;
			if (current != null && current.head() >= state && current.date().equals(today)) {
				return current.problems();
			}
			// the head first: the data can only be newer than its key, never older
			long key = this.head.sequence();
			Shared computed = new Shared(key, today, compute(today));
			this.shared = computed;
			return computed.problems();
		}
	}

	private List<Problem> compute(LocalDate today) {
		MetatypeRules rules = MetatypeRules.load(this.ruleStore, today);
		List<IssueRow> unresolved = this.issues.unresolvedAll();
		Set<UUID> holding = this.blocks.holding(unresolved);
		List<IssueRow> open = unresolved.stream().filter((row) -> holding.contains(row.id())).toList();
		Map<Integer, UUID> metatypes = this.store
			.metatypesOf(open.stream().map(IssueRow::entityId).collect(java.util.stream.Collectors.toSet()));
		List<Problem> problems = new ArrayList<>();
		Set<String> issued = new HashSet<>();
		for (IssueRow row : open) {
			UUID metatype = metatypes.get(row.entityId());
			if (metatype == null) {
				continue;
			}
			if (EntityBlocks.MANDATORY_MISSING.equals(row.kind()) && row.propertyDefId() != null) {
				issued.add(row.entityId() + "/" + row.propertyDefId());
			}
			problems.add(new Problem(ERROR, row.kind(), row.entityId(), null, row.entityName(), metatype,
					metatypeName(rules, metatype), row.propertyDefId(), row.field(), null, row.solutionId(), row.solutionName(),
					row.id()));
		}
		DataProblemStore.Rules ruled = rules(rules);
		for (DataProblemStore.Missing missing : this.store.missing(ruled)) {
			if (issued.contains(missing.entityId() + "/" + missing.propertyDefId())) {
				continue;
			}
			boolean mandatory = "mandatory".equals(missing.necessity());
			problems.add(new Problem(mandatory ? ERROR : WARNING, mandatory ? MANDATORY_MISSING : RECOMMENDED_MISSING,
					missing.entityId(), null, missing.entityName(), missing.metatypeId(),
					metatypeName(rules, missing.metatypeId()), missing.propertyDefId(), missing.propertyDefId().toString(),
					null, null, null, null));
		}
		// a proposed entity is left out: a solution holds no connections (design D6 of us-189-mandatory-connections)
		for (MandatoryConnections.Gap gap : this.mandatory.all()) {
			problems.add(new Problem(ERROR, MANDATORY_CONNECTION_MISSING, gap.entityId(), null, gap.entityName(),
					gap.metatypeId(), metatypeName(rules, gap.metatypeId()), null, gap.ruleId().toString(), gap.label(),
					null, null, null));
		}
		for (DataProblemStore.MissingProposed missing : this.store.missingProposed(ruled)) {
			boolean mandatory = "mandatory".equals(missing.necessity());
			problems.add(new Problem(mandatory ? ERROR : WARNING, mandatory ? MANDATORY_MISSING : RECOMMENDED_MISSING, null,
					missing.deltaId(), missing.name(), missing.metatypeId(), metatypeName(rules, missing.metatypeId()),
					missing.propertyDefId(), missing.propertyDefId().toString(), null, missing.solutionId(),
					missing.solutionName(), null));
		}
		return List.copyOf(problems);
	}

	private static String metatypeName(MetatypeRules rules, UUID metatype) {
		MetatypeRules.Metatype found = rules.metatype(metatype);
		return (found != null) ? found.name() : "";
	}

	/** The mandatory and recommended mappings of every metatype of the instance configuration, inheritance resolved. */
	private static DataProblemStore.Rules rules(MetatypeRules rules) {
		List<UUID> metatypes = new ArrayList<>();
		List<UUID> properties = new ArrayList<>();
		List<String> necessities = new ArrayList<>();
		for (UUID id : rules.metatypeIds()) {
			MetatypeRules.Metatype metatype = rules.metatype(id);
			for (Map.Entry<UUID, MetatypeRules.Mapping> mapping : metatype.mappings().entrySet()) {
				String necessity = mapping.getValue().necessity();
				if ("mandatory".equals(necessity) || "warning".equals(necessity)) {
					metatypes.add(id);
					properties.add(mapping.getKey());
					necessities.add(necessity);
				}
			}
		}
		return new DataProblemStore.Rules(metatypes, properties, necessities);
	}

}
