package io.oea.app.continuum;

import io.oea.app.catalog.CatalogCursors;
import io.oea.app.entity.ContinuumNotices;
import io.oea.app.entity.Issue;
import io.oea.app.metamodel.ContinuumModels;
import io.oea.app.metamodel.ContinuumModels.Part;
import io.oea.app.metamodel.PropertyAccess;
import io.oea.app.security.OeaPrincipal;
import io.oea.core.catalog.CatalogQueryStore.KeyType;
import io.oea.core.continuum.ContinuumAnalysisStore;
import io.oea.core.continuum.ContinuumAnalysisStore.Abb;
import io.oea.core.continuum.ContinuumAnalysisStore.Counts;
import io.oea.core.continuum.ContinuumAnalysisStore.Listed;
import io.oea.core.continuum.ContinuumAnalysisStore.Member;
import io.oea.core.continuum.ContinuumAnalysisStore.Sbb;
import io.oea.core.continuum.ContinuumAnalysisStore.Use;
import io.oea.core.metamodel.MetatypeStore;
import io.oea.core.solution.PlateauContentStore;
import io.oea.core.solution.PlateauContentStore.PlannedValue;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The conformance analysis of the Enterprise Continuum (design D1 to D7 of us-118-abb-coverage; US-118, US-119 AC1):
 * the coverage of the approved ABBs, its detail and the standards drift, in the whole repository or in the scope of
 * a plateau or solution. Every read computes the result from the entities and connections; nothing is stored or
 * audited, and no value is read through an override role (D7). The permissions are checked from the contract.
 */
@Service
public class ContinuumAnalysis {

	/** The longest name part of a filter. */
	public static final int MAX_NAME_FILTER = 100;

	/** The default and the largest page. */
	public static final int DEFAULT_PAGE = 50;

	/** The largest page of a list. */
	public static final int MAX_PAGE = 200;

	/** At most this many entries per list of the detail. */
	public static final int LISTED_DETAIL = 200;

	/** At most this many implementing SBBs per row of the coverage, and SBBs per entity of the detail ({@code via}). */
	public static final int LISTED_SBBS = 5;

	/** At most this many products per entity of the drift. */
	public static final int LISTED_PRODUCTS = ContinuumNotices.NAMED_PRODUCTS;

	/** The values of the filter {@code coverage}. */
	static final List<String> COVERAGES = List.of("all", "covered", "uncovered");

	/** The values of the sort of the coverage. */
	static final List<String> SORTS = List.of("name", "gaps");

	/** The values of the filter {@code status} of the drift. */
	static final List<String> STATUSES = List.of("prohibited", "deprecated");

	private static final UUID NIL = new UUID(0L, 0L);

	private final ContinuumModels models;

	private final ContinuumAnalysisStore store;

	private final MetatypeStore metatypes;

	private final PropertyAccess access;

	private final AnalysisScopes scopes;

	private final PlateauContentStore content;

	private final CatalogCursors cursors;

	ContinuumAnalysis(ContinuumModels models, ContinuumAnalysisStore store, MetatypeStore metatypes,
			PropertyAccess access, AnalysisScopes scopes, PlateauContentStore content, CatalogCursors cursors) {
		this.models = models;
		this.store = store;
		this.metatypes = metatypes;
		this.access = access;
		this.scopes = scopes;
		this.content = content;
		this.cursors = cursors;
	}

	/** The request of the coverage; {@code coverage} and {@code sort} may be {@code null} for the default. */
	public record CoverageQuery(UUID plateauId, UUID solutionId, String coverage, String q, String sort,
			Integer pageSize, String cursor) {
	}

	/** An entity named by ID and name. */
	public record Ref(int entityId, String name) {
	}

	/** A continuum level of a building block. */
	public record Level(UUID id, String value) {
	}

	/** An ABB of the coverage with its counts. */
	public record Row(Ref abb, UUID metatypeId, String metatypeName, String metatypeAbbreviation, Level level,
			boolean levelRestricted, int conformingCount, int viaSbbCount, List<Ref> implementingSbbs,
			int implementingSbbCount, boolean covered) {
	}

	/** The scope of an answer. */
	public record ScopeView(String kind, UUID id, String name) {
	}

	/** The coverage: the summary over all approved ABBs of the scope and one page of rows. */
	public record Coverage(ScopeView scope, List<String> missingParts, int abbCount, int approvedAbbCount,
			int uncoveredAbbCount, Double gapRate, List<Row> items, String nextCursor) {
	}

	/** An implementing SBB of the detail. */
	public record SbbView(int entityId, String name, String governanceStatus, boolean governanceStatusRestricted,
			int instanceCount) {
	}

	/** A conforming entity or an entity via SBB of the detail. */
	public record EntityView(int entityId, String name, UUID metatypeId, String metatypeName,
			String metatypeAbbreviation, List<Ref> via, int viaCount) {
	}

	/** The coverage detail of an ABB. */
	public record Detail(Ref abb, UUID metatypeId, String metatypeName, String metatypeAbbreviation, Level level,
			boolean levelRestricted, String approval, boolean covered, ScopeView scope, List<String> missingParts,
			List<SbbView> implementingSbbs, int implementingSbbCount, List<EntityView> conformingEntities,
			int conformingCount, List<EntityView> instances, int viaSbbCount) {
	}

	/** The request of the drift. */
	public record DriftQuery(UUID plateauId, UUID solutionId, String status, String q, Integer pageSize,
			String cursor) {
	}

	/** A prohibited or deprecated product of an entity. */
	public record Product(int entityId, String name, String status) {
	}

	/** An entity that uses prohibited or deprecated products. */
	public record DriftEntry(int entityId, String name, UUID metatypeId, String metatypeName,
			String metatypeAbbreviation, List<Product> products, int productCount) {
	}

	/** The standards drift: the counts over the whole scope and one page of entities. */
	public record Drift(ScopeView scope, List<String> missingParts, int prohibitedEntityCount,
			int deprecatedEntityCount, List<DriftEntry> items, String nextCursor) {
	}

	/** A plateau to choose as scope. */
	public record AnalysisPlateau(UUID id, String name, String status) {
	}

	// ---------------------------------------------------------------------------------------------------------

	/**
	 * The plateaus to choose as scope: the baseline, the target and the transition plateaus, in the order of the
	 * plateau overview.
	 */
	@Transactional(readOnly = true)
	public List<AnalysisPlateau> plateaus() {
		return this.scopes.choosable()
			.stream()
			.map((plateau) -> new AnalysisPlateau(plateau.id(), plateau.name(), plateau.status()))
			.toList();
	}

	/**
	 * The coverage of the approved ABBs (design D1, D3).
	 *
	 * @throws ContinuumException for a value outside the parameters or a cursor of another query (400), for a
	 *     scope that cannot be analysed (422)
	 */
	@Transactional(readOnly = true)
	public Coverage coverage(OeaPrincipal principal, CoverageQuery query) {
		String coverage = (query.coverage() != null) ? query.coverage() : "all";
		String sort = (query.sort() != null) ? query.sort() : "name";
		String q = (query.q() != null) ? query.q() : "";
		int pageSize = pageSize(query.pageSize());
		require(COVERAGES.contains(coverage), "coverage", "The coverage must be all, covered or uncovered.");
		require(SORTS.contains(sort), "sort", "The sort must be name or gaps.");
		requireName(q);
		String fingerprint = CatalogCursors.fingerprint(List.of("coverage", String.valueOf(query.plateauId()),
				String.valueOf(query.solutionId()), coverage, q.toLowerCase(Locale.ROOT), sort));
		boolean gaps = "gaps".equals(sort);
		List<Object> after = decode(query.cursor(), fingerprint, gaps ? GAPS_KEY : NAME_KEY);
		AnalysisScopes.Scope scope = this.scopes.resolve(query.plateauId(), query.solutionId());
		ContinuumModels.Parts parts = this.models.get().parts();
		List<String> missing = missing(parts, Part.ABB, Part.IMPLEMENTS, Part.INSTANCE_OF, Part.CONFORMS_TO,
				Part.ARCHITECTURE_GOVERNANCE_STATUS, Part.APPROVED_STATUS);
		if (parts.abb() == null) {
			return new Coverage(view(scope), missing, 0, 0, 0, null, List.of(), null);
		}
		Map<UUID, UUID> bases = this.metatypes.bases();
		Evaluated evaluated = evaluate(principal, scope, parts, bases);
		List<Row> approved = new ArrayList<>();
		int uncovered = 0;
		for (Candidate candidate : evaluated.approved()) {
			Counts counts = evaluated.counts().getOrDefault(candidate.abb().id(), Counts.NONE);
			boolean covered = counts.conforming() + counts.viaSbb() > 0;
			if (!covered) {
				uncovered++;
			}
			approved.add(new Row(new Ref(candidate.abb().id(), candidate.abb().name()), candidate.abb().metatypeId(),
					candidate.abb().metatypeName(), candidate.abb().abbreviation(), null, false, counts.conforming(),
					counts.viaSbb(), List.of(), counts.implementing(), covered));
		}
		Double gapRate = approved.isEmpty() ? null
				: BigDecimal.valueOf(uncovered).multiply(BigDecimal.valueOf(100))
					.divide(BigDecimal.valueOf(approved.size()), 1, RoundingMode.HALF_UP)
					.doubleValue();
		String needle = q.toLowerCase(Locale.ROOT);
		Comparator<Row> order = gaps ? GAPS_ORDER : NAME_ORDER;
		List<Row> filtered = approved.stream()
			.filter((row) -> !"covered".equals(coverage) || row.covered())
			.filter((row) -> !"uncovered".equals(coverage) || !row.covered())
			.filter((row) -> needle.isEmpty() || row.abb().name().toLowerCase(Locale.ROOT).contains(needle))
			.sorted(order)
			.toList();
		int start = 0;
		if (after != null) {
			while (start < filtered.size() && compare(filtered.get(start), after, gaps) <= 0) {
				start++;
			}
		}
		boolean more = filtered.size() - start > pageSize;
		List<Row> page = filtered.subList(start, Math.min(filtered.size(), start + pageSize));
		Map<Integer, List<ContinuumAnalysisStore.Ref>> sbbs = this.store.implementing(
				page.stream().map((row) -> row.abb().entityId()).toList(),
				ContinuumNotices.family(parts.implementsType(), bases), scope.retired(), LISTED_SBBS);
		PropertyAccess.Snapshot snapshot = evaluated.snapshot();
		List<Row> items = new ArrayList<>();
		for (Row row : page) {
			Abb abb = evaluated.abbs().get(row.abb().entityId());
			boolean readable = parts.continuumLevel() != null && readable(snapshot, parts.continuumLevel(), abb.id());
			Level level = (readable && abb.level() != null && abb.levelId() != null)
					? new Level(abb.levelId(), abb.level()) : null;
			items.add(new Row(row.abb(), row.metatypeId(), row.metatypeName(), row.metatypeAbbreviation(), level,
					parts.continuumLevel() != null && !readable, row.conformingCount(), row.viaSbbCount(),
					sbbs.getOrDefault(row.abb().entityId(), List.of())
						.stream()
						.map((ref) -> new Ref(ref.entityId(), ref.name()))
						.toList(),
					row.implementingSbbCount(), row.covered()));
		}
		String next = null;
		if (more) {
			next = this.cursors.encode(fingerprint, 0, key(page.get(page.size() - 1), gaps));
		}
		return new Coverage(view(scope), missing, evaluated.abbs().size(), approved.size(), uncovered, gapRate,
				List.copyOf(items), next);
	}

	/**
	 * The coverage detail of an ABB (design D3).
	 *
	 * @throws NoSuchElementException for an unknown, deleted or non-ABB entity, an ABB retired in the scope and
	 *     while the {@code abb} part is unset (404)
	 * @throws ContinuumException for an ID below 1 or both scopes (400), for a scope that cannot be analysed (422)
	 */
	@Transactional(readOnly = true)
	public Detail coverageDetail(OeaPrincipal principal, int id, UUID plateauId, UUID solutionId) {
		require(id >= 1, "id", "The entity ID must be 1 or more.");
		AnalysisScopes.Scope scope = this.scopes.resolve(plateauId, solutionId);
		ContinuumModels.Parts parts = this.models.get().parts();
		if (parts.abb() == null) {
			throw new NoSuchElementException("abb " + id);
		}
		Map<UUID, UUID> bases = this.metatypes.bases();
		UUID level = parts.continuumLevel();
		UUID architecture = parts.architectureGovernanceStatus();
		UUID governance = parts.governanceStatus();
		Abb abb = this.store
			.abb(id, ContinuumNotices.family(parts.abb(), bases), scope.retired(), (level != null) ? level : NIL,
					(architecture != null) ? architecture : NIL)
			.orElseThrow(() -> new NoSuchElementException("abb " + id));
		Set<UUID> properties = new HashSet<>();
		if (architecture != null) {
			properties.add(architecture);
		}
		if (governance != null) {
			properties.add(governance);
		}
		Map<UUID, Map<Integer, String>> planned = planned(scope, properties);
		String approvedText = (architecture != null && parts.approvedStatus() != null)
				? this.store.enumValues(List.of(parts.approvedStatus())).get(parts.approvedStatus()) : null;
		PropertyAccess.Snapshot snapshot = this.access.of(principal);
		if (architecture != null && snapshot.restricted(architecture) || level != null && snapshot.restricted(level)
				|| governance != null && snapshot.restricted(governance)) {
			snapshot.prefetch(List.of(id));
		}
		String approval = "unknown";
		if (approvedText != null && readable(snapshot, architecture, id)) {
			String status = value(planned, architecture, id, abb.status());
			approval = approvedText.equals(status) ? "approved" : "not-approved";
		}
		Set<UUID> implementsTypes = ContinuumNotices.family(parts.implementsType(), bases);
		Set<UUID> instanceOfTypes = ContinuumNotices.family(parts.instanceOf(), bases);
		Set<UUID> conformsTypes = ContinuumNotices.family(parts.conformsTo(), bases);
		Listed<Sbb> sbbs = this.store.implementingDetail(id, implementsTypes, instanceOfTypes,
				(governance != null) ? governance : NIL, scope.retired(), LISTED_DETAIL);
		Listed<Member> conforming = this.store.conformingDetail(id, conformsTypes, scope.retired(), LISTED_DETAIL);
		Listed<Member> instances = this.store.instancesDetail(id, implementsTypes, instanceOfTypes, scope.retired(),
				LISTED_DETAIL, LISTED_SBBS);
		if (governance != null && snapshot.restricted(governance)) {
			snapshot.prefetch(sbbs.items().stream().map(Sbb::id).toList());
		}
		List<SbbView> sbbViews = new ArrayList<>();
		for (Sbb sbb : sbbs.items()) {
			boolean readable = governance != null && readable(snapshot, governance, sbb.id());
			String status = readable ? value(planned, governance, sbb.id(), sbb.status()) : null;
			sbbViews.add(new SbbView(sbb.id(), sbb.name(), status, governance != null && !readable,
					sbb.instanceCount()));
		}
		boolean levelReadable = level != null && readable(snapshot, level, id);
		return new Detail(new Ref(abb.id(), abb.name()), abb.metatypeId(), abb.metatypeName(), abb.abbreviation(),
				(levelReadable && abb.level() != null && abb.levelId() != null) ? new Level(abb.levelId(), abb.level())
						: null,
				level != null && !levelReadable, approval, conforming.count() + instances.count() > 0, view(scope),
				missing(parts, Part.ABB, Part.IMPLEMENTS, Part.INSTANCE_OF, Part.CONFORMS_TO,
						Part.ARCHITECTURE_GOVERNANCE_STATUS, Part.APPROVED_STATUS),
				List.copyOf(sbbViews), sbbs.count(), members(conforming.items()), conforming.count(),
				members(instances.items()), instances.count());
	}

	/**
	 * The entities that use prohibited or deprecated products (design D4).
	 *
	 * @throws ContinuumException for a value outside the parameters or a cursor of another query (400), for a
	 *     scope that cannot be analysed (422)
	 */
	@Transactional(readOnly = true)
	public Drift drift(OeaPrincipal principal, DriftQuery query) {
		String q = (query.q() != null) ? query.q() : "";
		int pageSize = pageSize(query.pageSize());
		require(query.status() == null || STATUSES.contains(query.status()), "status",
				"The status must be prohibited or deprecated.");
		requireName(q);
		String fingerprint = CatalogCursors.fingerprint(List.of("drift", String.valueOf(query.plateauId()),
				String.valueOf(query.solutionId()), String.valueOf(query.status()), q.toLowerCase(Locale.ROOT)));
		List<Object> after = decode(query.cursor(), fingerprint, NAME_KEY);
		AnalysisScopes.Scope scope = this.scopes.resolve(query.plateauId(), query.solutionId());
		ContinuumModels.Parts parts = this.models.get().parts();
		List<String> missing = missing(parts, Part.INSTANCE_OF, Part.GOVERNANCE_STATUS, Part.PROHIBITED_STATUS,
				Part.DEPRECATED_STATUS);
		if (parts.instanceOf() == null || parts.governanceStatus() == null
				|| (parts.prohibitedStatus() == null && parts.deprecatedStatus() == null)) {
			return new Drift(view(scope), missing, 0, 0, List.of(), null);
		}
		UUID property = parts.governanceStatus();
		List<UUID> valueIds = new ArrayList<>();
		if (parts.prohibitedStatus() != null) {
			valueIds.add(parts.prohibitedStatus());
		}
		if (parts.deprecatedStatus() != null) {
			valueIds.add(parts.deprecatedStatus());
		}
		Map<UUID, String> texts = this.store.enumValues(valueIds);
		String prohibited = texts.get(parts.prohibitedStatus());
		String deprecated = texts.get(parts.deprecatedStatus());
		Map<UUID, Map<Integer, String>> planned = planned(scope, Set.of(property));
		Map<Integer, String> plannedStatuses = planned.getOrDefault(property, Map.of());
		List<String> stored = new ArrayList<>();
		if (prohibited != null) {
			stored.add(prohibited);
		}
		if (deprecated != null) {
			stored.add(deprecated);
		}
		List<Use> uses = this.store.uses(ContinuumNotices.family(parts.instanceOf(), this.metatypes.bases()),
				scope.retired(), property, stored, plannedStatuses.keySet());
		PropertyAccess.Snapshot snapshot = this.access.of(principal);
		if (snapshot.restricted(property)) {
			snapshot.prefetch(uses.stream().map(Use::productId).distinct().toList());
		}
		Map<Integer, Group> groups = new LinkedHashMap<>();
		for (Use use : uses) {
			String value = plannedStatuses.containsKey(use.productId()) ? plannedStatuses.get(use.productId())
					: use.value();
			String status = (value == null) ? null
					: value.equals(prohibited) ? "prohibited" : value.equals(deprecated) ? "deprecated" : null;
			// a status read through an override role is not counted and not audited (D7)
			if (status == null || !readable(snapshot, property, use.productId())) {
				continue;
			}
			Group group = groups.computeIfAbsent(use.sourceId(), (key) -> new Group(use));
			group.products.put(use.productId(), new Product(use.productId(), use.productName(), status));
		}
		int prohibitedCount = 0;
		int deprecatedCount = 0;
		List<Group> listed = new ArrayList<>();
		String needle = q.toLowerCase(Locale.ROOT);
		for (Group group : groups.values()) {
			boolean hasProhibited = group.products.values().stream().anyMatch((p) -> "prohibited".equals(p.status()));
			boolean hasDeprecated = group.products.values().stream().anyMatch((p) -> "deprecated".equals(p.status()));
			prohibitedCount += hasProhibited ? 1 : 0;
			deprecatedCount += hasDeprecated ? 1 : 0;
			boolean wanted = query.status() == null || ("prohibited".equals(query.status()) ? hasProhibited
					: hasDeprecated);
			if (wanted && (needle.isEmpty() || group.use.sourceName().toLowerCase(Locale.ROOT).contains(needle))) {
				listed.add(group);
			}
		}
		listed.sort(Comparator.comparing((Group group) -> group.use.sourceName().toLowerCase(Locale.ROOT))
			.thenComparingInt((group) -> group.use.sourceId()));
		int start = 0;
		if (after != null) {
			while (start < listed.size() && compareName(listed.get(start).use.sourceName(),
					listed.get(start).use.sourceId(), after) <= 0) {
				start++;
			}
		}
		boolean more = listed.size() - start > pageSize;
		List<Group> page = listed.subList(start, Math.min(listed.size(), start + pageSize));
		List<DriftEntry> items = new ArrayList<>();
		for (Group group : page) {
			List<Product> products = group.products.values()
				.stream()
				.filter((product) -> query.status() == null || query.status().equals(product.status()))
				.sorted(Comparator.comparing((Product product) -> "prohibited".equals(product.status()) ? 0 : 1)
					.thenComparing((product) -> product.name().toLowerCase(Locale.ROOT))
					.thenComparingInt(Product::entityId))
				.toList();
			items.add(new DriftEntry(group.use.sourceId(), group.use.sourceName(), group.use.sourceMetatypeId(),
					group.use.sourceMetatypeName(), group.use.sourceAbbreviation(),
					List.copyOf(products.subList(0, Math.min(products.size(), LISTED_PRODUCTS))), products.size()));
		}
		String next = null;
		if (more) {
			DriftEntry last = items.get(items.size() - 1);
			next = this.cursors.encode(fingerprint, 0, List.of(last.name().toLowerCase(Locale.ROOT), last.entityId()));
		}
		return new Drift(view(scope), missing, prohibitedCount, deprecatedCount, List.copyOf(items), next);
	}

	// ---------------------------------------------------------------------------------------------------------

	private static final List<KeyType> NAME_KEY = List.of(KeyType.TEXT, KeyType.INTEGER);

	private static final List<KeyType> GAPS_KEY = List.of(KeyType.INTEGER, KeyType.INTEGER, KeyType.TEXT,
			KeyType.INTEGER);

	private static final Comparator<Row> NAME_ORDER = Comparator
		.comparing((Row row) -> row.abb().name().toLowerCase(Locale.ROOT))
		.thenComparingInt((row) -> row.abb().entityId());

	private static final Comparator<Row> GAPS_ORDER = Comparator.comparingInt((Row row) -> row.covered() ? 1 : 0)
		.thenComparingInt((row) -> row.conformingCount() + row.viaSbbCount())
		.thenComparing(NAME_ORDER);

	/** An approved ABB with the ID of its row. */
	private record Candidate(Abb abb) {
	}

	/** The result of reading the ABBs of a scope. */
	private record Evaluated(Map<Integer, Abb> abbs, List<Candidate> approved, Map<Integer, Counts> counts,
			PropertyAccess.Snapshot snapshot) {
	}

	private static final class Group {

		private final Use use;

		private final Map<Integer, Product> products = new LinkedHashMap<>();

		private Group(Use use) {
			this.use = use;
		}

	}

	/** Reads the ABBs of the scope, decides which are approved for the reader and counts them. */
	private Evaluated evaluate(OeaPrincipal principal, AnalysisScopes.Scope scope, ContinuumModels.Parts parts,
			Map<UUID, UUID> bases) {
		UUID level = parts.continuumLevel();
		UUID architecture = parts.architectureGovernanceStatus();
		String approvedText = (architecture != null && parts.approvedStatus() != null)
				? this.store.enumValues(List.of(parts.approvedStatus())).get(parts.approvedStatus()) : null;
		Map<UUID, Map<Integer, String>> planned = (architecture != null) ? planned(scope, Set.of(architecture))
				: Map.of();
		List<Abb> abbs = this.store.abbs(ContinuumNotices.family(parts.abb(), bases), scope.retired(),
				(level != null) ? level : NIL, (architecture != null) ? architecture : NIL);
		PropertyAccess.Snapshot snapshot = this.access.of(principal);
		if (architecture != null && snapshot.restricted(architecture) || level != null && snapshot.restricted(level)) {
			snapshot.prefetch(abbs.stream().map(Abb::id).toList());
		}
		Map<Integer, Abb> byId = new LinkedHashMap<>();
		List<Candidate> approved = new ArrayList<>();
		for (Abb abb : abbs) {
			byId.put(abb.id(), abb);
			// an approval read through an override role does not count and is not audited (D7)
			if (approvedText != null && readable(snapshot, architecture, abb.id())
					&& approvedText.equals(value(planned, architecture, abb.id(), abb.status()))) {
				approved.add(new Candidate(abb));
			}
		}
		Map<Integer, Counts> counts = this.store.counts(approved.stream().map((c) -> c.abb().id()).toList(),
				ContinuumNotices.family(parts.conformsTo(), bases), ContinuumNotices.family(parts.implementsType(), bases),
				ContinuumNotices.family(parts.instanceOf(), bases), scope.retired());
		return new Evaluated(byId, approved, counts, snapshot);
	}

	/** The planned values of the properties in the scope by property and entity; empty for the repository. */
	private Map<UUID, Map<Integer, String>> planned(AnalysisScopes.Scope scope, java.util.Collection<UUID> properties) {
		Map<UUID, Map<Integer, String>> planned = new HashMap<>();
		if (!scope.planned()) {
			return planned;
		}
		for (PlannedValue value : this.content.plannedValues(scope.layers(), scope.ownSolutionId(), properties)) {
			planned.computeIfAbsent(value.propertyDefId(), (key) -> new HashMap<>())
				.put(value.entityId(), value.value());
		}
		return planned;
	}

	/** The planned value of the entity, or the stored one where the scope does not change it; a removed value is none. */
	private static String value(Map<UUID, Map<Integer, String>> planned, UUID property, int entityId, String stored) {
		Map<Integer, String> values = planned.get(property);
		return (values != null && values.containsKey(entityId)) ? values.get(entityId) : stored;
	}

	/** Whether the reader reads the property of the entity without an override role (D7). */
	private static boolean readable(PropertyAccess.Snapshot snapshot, UUID property, int entityId) {
		return snapshot.readableFor(property, entityId) && !snapshot.throughOverrideFor(property, entityId);
	}

	private static List<String> missing(ContinuumModels.Parts parts, Part... needed) {
		List<Part> wanted = List.of(needed);
		List<String> missing = new ArrayList<>();
		for (Part part : Part.values()) {
			if (wanted.contains(part) && part.of(parts) == null) {
				missing.add(part.field());
			}
		}
		return List.copyOf(missing);
	}

	private static ScopeView view(AnalysisScopes.Scope scope) {
		return new ScopeView(scope.kind(), scope.id(), scope.name());
	}

	private static List<EntityView> members(List<Member> members) {
		return members.stream()
			.map((member) -> new EntityView(member.id(), member.name(), member.metatypeId(), member.metatypeName(),
					member.abbreviation(),
					member.via().stream().map((ref) -> new Ref(ref.entityId(), ref.name())).toList(),
					member.viaCount()))
			.toList();
	}

	private static int pageSize(Integer requested) {
		int size = (requested != null) ? requested : DEFAULT_PAGE;
		require(size >= 1 && size <= MAX_PAGE, "pageSize", "The page size must be between 1 and " + MAX_PAGE + ".");
		return size;
	}

	private static void requireName(String q) {
		require(q.length() <= MAX_NAME_FILTER, "q", "The name filter has at most " + MAX_NAME_FILTER + " characters.");
	}

	private static void require(boolean valid, String field, String message) {
		if (!valid) {
			throw new ContinuumException(ContinuumException.Reason.INVALID_REQUEST, message,
					List.of(new Issue(field, "INVALID_VALUE", message)));
		}
	}

	private List<Object> decode(String cursor, String fingerprint, List<KeyType> types) {
		if (cursor == null) {
			return null;
		}
		Optional<List<Object>> keys = this.cursors.decode(cursor, fingerprint, 0, types);
		if (keys.isEmpty()) {
			String message = "The cursor belongs to another query; repeat the query without it.";
			throw new ContinuumException(ContinuumException.Reason.INVALID_REQUEST, message,
					List.of(new Issue("cursor", "INVALID_VALUE", "The cursor belongs to another query.")));
		}
		return keys.get();
	}

	private static List<Object> key(Row row, boolean gaps) {
		String name = row.abb().name().toLowerCase(Locale.ROOT);
		return gaps ? List.of(row.covered() ? 1 : 0, row.conformingCount() + row.viaSbbCount(), name,
				row.abb().entityId()) : List.of(name, row.abb().entityId());
	}

	/** Compares a row with the position of a cursor: negative while the row sorts before it. */
	private static int compare(Row row, List<Object> position, boolean gaps) {
		if (!gaps) {
			return compareName(row.abb().name(), row.abb().entityId(), position);
		}
		int result = Integer.compare(row.covered() ? 1 : 0, (Integer) position.get(0));
		if (result == 0) {
			result = Integer.compare(row.conformingCount() + row.viaSbbCount(), (Integer) position.get(1));
		}
		if (result == 0) {
			result = row.abb().name().toLowerCase(Locale.ROOT).compareTo((String) position.get(2));
		}
		return (result != 0) ? result : Integer.compare(row.abb().entityId(), (Integer) position.get(3));
	}

	private static int compareName(String name, int id, List<Object> position) {
		int result = name.toLowerCase(Locale.ROOT).compareTo((String) position.get(0));
		return (result != 0) ? result : Integer.compare(id, (Integer) position.get(1));
	}

}
