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
import io.oea.core.continuum.ContinuumAnalysisStore.TrmUse;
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
	static final List<String> STATUSES = List.of("prohibited", "deprecated", "trm-deviation",
			"classified-without-product");

	/** The values of the filter {@code view} of the diversity. */
	static final List<String> VIEWS = List.of("all", "potential", "missing-standards");

	/** The values of the filter {@code missingStandards} of the diversity. */
	static final List<String> MISSING_STANDARDS = List.of("in-use", "all");

	/** At most this many categories in a diversity answer (the limit of the TRM tree). */
	public static final int MAX_CATEGORIES = 5000;

	/** At most this many SBBs in the diversity detail. */
	public static final int DETAIL_SBBS = 50;

	/** The smallest number of SBBs in use that gives a leaf category standardization potential. */
	public static final int POTENTIAL_SBBS = 2;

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

	/**
	 * An entity of the drift: with prohibited or deprecated products, a TRM deviation or without product; the flags
	 * name the kinds, {@code trmCategories} the deviating or classifying categories.
	 */
	public record DriftEntry(int entityId, String name, UUID metatypeId, String metatypeName,
			String metatypeAbbreviation, List<Product> products, int productCount, List<Ref> trmCategories,
			int trmCategoryCount, boolean prohibited, boolean deprecated, boolean trmDeviation,
			boolean classifiedWithoutProduct) {
	}

	/** The standards drift: the counts over the whole scope and one page of entities. */
	public record Drift(ScopeView scope, List<String> missingParts, int prohibitedEntityCount,
			int deprecatedEntityCount, int trmDeviationEntityCount, int classifiedWithoutProductEntityCount,
			List<DriftEntry> items, String nextCursor) {
	}

	/** The request of the technology diversity. */
	public record DiversityQuery(UUID plateauId, UUID solutionId, String view, String missingStandards, String q) {
	}

	/** A TRM category with its diversity, the counts of its subtree. */
	public record DiversityCategory(int entityId, String name, Integer parentEntityId, int level, boolean leaf,
			int sbbCount, int classifiedEntityCount, Ref preferredStandard, boolean standardizationPotential,
			boolean missingStandard) {
	}

	/** The technology diversity: the summary over all categories and the categories of the view. */
	public record Diversity(ScopeView scope, List<String> missingParts, int categoryCount, int potentialCount,
			int missingStandardInUseCount, int missingStandardCount, List<DiversityCategory> categories,
			boolean truncated) {
	}

	/** A classified entity of the diversity detail with the categories of the subtree it is classified in. */
	public record DiversityEntityView(int entityId, String name, UUID metatypeId, String metatypeName,
			String metatypeAbbreviation, List<Ref> categories, int categoryCount) {
	}

	/** An SBB in use in a category with its role there and its entities. */
	public record DiversitySbbView(int entityId, String name, String governanceStatus,
			boolean governanceStatusRestricted, String role, List<DiversityEntityView> entities, int entityCount) {
	}

	/** The diversity detail of a category. */
	public record DiversityDetail(Ref category, ScopeView scope, List<String> missingParts,
			List<DiversitySbbView> sbbs, int sbbCount, List<DiversityEntityView> withoutProduct,
			int withoutProductCount) {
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
		Double gapRate = gapRate(uncovered, approved.size());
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
		List<Row> items = detailed(page, evaluated, parts, bases, scope);
		String next = null;
		if (more) {
			next = this.cursors.encode(fingerprint, 0, key(page.get(page.size() - 1), gaps));
		}
		return new Coverage(view(scope), missing, evaluated.abbs().size(), approved.size(), uncovered, gapRate,
				items, next);
	}

	/** The whole coverage of the scope, unfiltered, at most {@code limit} approved ABBs by name, for the export. */
	@Transactional(readOnly = true)
	public Coverage coverageAll(OeaPrincipal principal, UUID plateauId, UUID solutionId, int limit) {
		AnalysisScopes.Scope scope = this.scopes.resolve(plateauId, solutionId);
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
			uncovered += covered ? 0 : 1;
			approved.add(new Row(new Ref(candidate.abb().id(), candidate.abb().name()), candidate.abb().metatypeId(),
					candidate.abb().metatypeName(), candidate.abb().abbreviation(), null, false, counts.conforming(),
					counts.viaSbb(), List.of(), counts.implementing(), covered));
		}
		Double gapRate = gapRate(uncovered, approved.size());
		List<Row> page = approved.stream().sorted(NAME_ORDER).limit(limit).toList();
		return new Coverage(view(scope), missing, evaluated.abbs().size(), approved.size(), uncovered, gapRate,
				detailed(page, evaluated, parts, bases, scope), null);
	}

	private static Double gapRate(int uncovered, int approved) {
		return (approved == 0) ? null
				: BigDecimal.valueOf(uncovered).multiply(BigDecimal.valueOf(100))
					.divide(BigDecimal.valueOf(approved), 1, RoundingMode.HALF_UP)
					.doubleValue();
	}

	/** The rows of a page with their implementing SBBs and the level the reader may read. */
	private List<Row> detailed(List<Row> page, Evaluated evaluated, ContinuumModels.Parts parts, Map<UUID, UUID> bases,
			AnalysisScopes.Scope scope) {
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
		return List.copyOf(items);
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
	 * The entities of the standards drift (design D4 of us-118-abb-coverage, D3 of us-120-technology-diversity):
	 * prohibited or deprecated products, a TRM deviation, classified without product.
	 *
	 * @throws ContinuumException for a value outside the parameters or a cursor of another query (400), for a
	 *     scope that cannot be analysed (422)
	 */
	@Transactional(readOnly = true)
	public Drift drift(OeaPrincipal principal, DriftQuery query) {
		String q = (query.q() != null) ? query.q() : "";
		int pageSize = pageSize(query.pageSize());
		require(query.status() == null || STATUSES.contains(query.status()), "status",
				"The status must be prohibited, deprecated, trm-deviation or classified-without-product.");
		requireName(q);
		String fingerprint = CatalogCursors.fingerprint(List.of("drift", String.valueOf(query.plateauId()),
				String.valueOf(query.solutionId()), String.valueOf(query.status()), q.toLowerCase(Locale.ROOT)));
		List<Object> after = decode(query.cursor(), fingerprint, NAME_KEY);
		AnalysisScopes.Scope scope = this.scopes.resolve(query.plateauId(), query.solutionId());
		DriftData data = driftData(principal, scope, query.status(), q);
		List<DriftEntry> listed = data.listed();
		int start = 0;
		if (after != null) {
			while (start < listed.size()
					&& compareName(listed.get(start).name(), listed.get(start).entityId(), after) <= 0) {
				start++;
			}
		}
		boolean more = listed.size() - start > pageSize;
		List<DriftEntry> items = listed.subList(start, Math.min(listed.size(), start + pageSize));
		String next = null;
		if (more) {
			DriftEntry last = items.get(items.size() - 1);
			next = this.cursors.encode(fingerprint, 0, List.of(last.name().toLowerCase(Locale.ROOT), last.entityId()));
		}
		return new Drift(view(scope), data.missing(), data.prohibited(), data.deprecated(), data.deviation(),
				data.withoutProduct(), List.copyOf(items), next);
	}

	/** The whole drift of the scope, unfiltered, for the export (design D4 of us-120-technology-diversity). */
	@Transactional(readOnly = true)
	public Drift driftAll(OeaPrincipal principal, UUID plateauId, UUID solutionId) {
		AnalysisScopes.Scope scope = this.scopes.resolve(plateauId, solutionId);
		DriftData data = driftData(principal, scope, null, "");
		return new Drift(view(scope), data.missing(), data.prohibited(), data.deprecated(), data.deviation(),
				data.withoutProduct(), data.listed(), null);
	}

	/** The result of reading the drift of a scope: the counts and the entities that match the filters, in order. */
	private record DriftData(List<String> missing, int prohibited, int deprecated, int deviation, int withoutProduct,
			List<DriftEntry> listed) {
	}

	private DriftData driftData(OeaPrincipal principal, AnalysisScopes.Scope scope, String status, String q) {
		ContinuumModels.Parts parts = this.models.get().parts();
		List<String> missing = missing(parts, Part.INSTANCE_OF, Part.GOVERNANCE_STATUS, Part.PROHIBITED_STATUS,
				Part.DEPRECATED_STATUS, Part.TRM_CATEGORY, Part.CLASSIFIED_IN, Part.PREFERRED_STANDARD,
				Part.ACCEPTED_ALTERNATIVE);
		Map<UUID, UUID> bases = this.metatypes.bases();
		Map<Integer, Group> groups = new LinkedHashMap<>();
		boolean governance = parts.instanceOf() != null && parts.governanceStatus() != null
				&& (parts.prohibitedStatus() != null || parts.deprecatedStatus() != null);
		String prohibited = null;
		String deprecated = null;
		if (governance) {
			UUID property = parts.governanceStatus();
			List<UUID> valueIds = new ArrayList<>();
			if (parts.prohibitedStatus() != null) {
				valueIds.add(parts.prohibitedStatus());
			}
			if (parts.deprecatedStatus() != null) {
				valueIds.add(parts.deprecatedStatus());
			}
			Map<UUID, String> texts = this.store.enumValues(valueIds);
			prohibited = texts.get(parts.prohibitedStatus());
			deprecated = texts.get(parts.deprecatedStatus());
			Map<UUID, Map<Integer, String>> planned = planned(scope, Set.of(property));
			Map<Integer, String> plannedStatuses = planned.getOrDefault(property, Map.of());
			List<String> stored = new ArrayList<>();
			if (prohibited != null) {
				stored.add(prohibited);
			}
			if (deprecated != null) {
				stored.add(deprecated);
			}
			List<Use> uses = this.store.uses(ContinuumNotices.family(parts.instanceOf(), bases), scope.retired(),
					property, stored, plannedStatuses.keySet());
			PropertyAccess.Snapshot snapshot = this.access.of(principal);
			if (snapshot.restricted(property)) {
				snapshot.prefetch(uses.stream().map(Use::productId).distinct().toList());
			}
			for (Use use : uses) {
				String value = plannedStatuses.containsKey(use.productId()) ? plannedStatuses.get(use.productId())
						: use.value();
				String kind = (value == null) ? null
						: value.equals(prohibited) ? "prohibited" : value.equals(deprecated) ? "deprecated" : null;
				// a status read through an override role is not counted and not audited (D7)
				if (kind == null || !readable(snapshot, property, use.productId())) {
					continue;
				}
				Group group = groups.computeIfAbsent(use.sourceId(), (key) -> new Group(use.sourceId(),
						use.sourceName(), use.sourceMetatypeId(), use.sourceMetatypeName(), use.sourceAbbreviation()));
				group.products.put(use.productId(), new Product(use.productId(), use.productName(), kind));
			}
		}
		boolean classified = parts.trmCategory() != null && parts.classifiedIn() != null && parts.instanceOf() != null;
		if (classified) {
			Set<UUID> classifiedIn = ContinuumNotices.family(parts.classifiedIn(), bases);
			Set<UUID> instanceOf = ContinuumNotices.family(parts.instanceOf(), bases);
			Set<UUID> standards = new HashSet<>(ContinuumNotices.family(parts.preferredStandard(), bases));
			standards.addAll(ContinuumNotices.family(parts.acceptedAlternative(), bases));
			for (TrmUse use : this.store.trmDeviations(classifiedIn, instanceOf, standards, scope.retired())) {
				group(groups, use).deviation.add(new Ref(use.categoryId(), use.categoryName()));
			}
			for (TrmUse use : this.store.classifiedWithoutProduct(
					ContinuumNotices.family(parts.trmCategory(), bases), classifiedIn, instanceOf,
					excludedTypes(parts, bases), scope.retired())) {
				group(groups, use).withoutProduct.add(new Ref(use.categoryId(), use.categoryName()));
			}
		}
		int prohibitedCount = 0;
		int deprecatedCount = 0;
		int deviationCount = 0;
		int withoutProductCount = 0;
		List<Group> matching = new ArrayList<>();
		String needle = q.toLowerCase(Locale.ROOT);
		for (Group group : groups.values()) {
			boolean hasProhibited = group.products.values().stream().anyMatch((p) -> "prohibited".equals(p.status()));
			boolean hasDeprecated = group.products.values().stream().anyMatch((p) -> "deprecated".equals(p.status()));
			boolean hasDeviation = !group.deviation.isEmpty();
			boolean hasWithoutProduct = !group.withoutProduct.isEmpty();
			prohibitedCount += hasProhibited ? 1 : 0;
			deprecatedCount += hasDeprecated ? 1 : 0;
			deviationCount += hasDeviation ? 1 : 0;
			withoutProductCount += hasWithoutProduct ? 1 : 0;
			group.flags(hasProhibited, hasDeprecated, hasDeviation, hasWithoutProduct);
			boolean wanted = status == null || switch (status) {
				case "prohibited" -> hasProhibited;
				case "deprecated" -> hasDeprecated;
				case "trm-deviation" -> hasDeviation;
				default -> hasWithoutProduct;
			};
			if (wanted && (needle.isEmpty() || group.name.toLowerCase(Locale.ROOT).contains(needle))) {
				matching.add(group);
			}
		}
		matching.sort(Comparator.comparing((Group group) -> group.name.toLowerCase(Locale.ROOT))
			.thenComparingInt((group) -> group.entityId));
		List<DriftEntry> listed = new ArrayList<>();
		for (Group group : matching) {
			listed.add(group.entry(status));
		}
		return new DriftData(missing, prohibitedCount, deprecatedCount, deviationCount, withoutProductCount,
				List.copyOf(listed));
	}

	private static Group group(Map<Integer, Group> groups, TrmUse use) {
		return groups.computeIfAbsent(use.sourceId(), (key) -> new Group(use.sourceId(), use.sourceName(),
				use.sourceMetatypeId(), use.sourceMetatypeName(), use.sourceAbbreviation()));
	}

	/** The metatypes whose entities are never counted as classified: the categories and the building blocks. */
	private static Set<UUID> excludedTypes(ContinuumModels.Parts parts, Map<UUID, UUID> bases) {
		Set<UUID> excluded = new HashSet<>();
		for (UUID part : java.util.Arrays.asList(parts.trmCategory(), parts.sbb(), parts.abb(), parts.pattern(),
				parts.referenceArchitecture())) {
			excluded.addAll(ContinuumNotices.family(part, bases));
		}
		return excluded;
	}

	// ---------------------------------------------------------------------------------------------------------
	// Technology diversity (change us-120-technology-diversity, D1, D2)

	/**
	 * The technology diversity per TRM category in the scope (design D1, D2).
	 *
	 * @throws ContinuumException for a value outside the parameters (400), for a scope that cannot be analysed (422)
	 */
	@Transactional(readOnly = true)
	public Diversity diversity(DiversityQuery query) {
		String view = (query.view() != null) ? query.view() : "all";
		String missingStandards = (query.missingStandards() != null) ? query.missingStandards() : "in-use";
		String q = (query.q() != null) ? query.q() : "";
		require(VIEWS.contains(view), "view", "The view must be all, potential or missing-standards.");
		require(MISSING_STANDARDS.contains(missingStandards), "missingStandards",
				"The missing standards filter must be in-use or all.");
		requireName(q);
		AnalysisScopes.Scope scope = this.scopes.resolve(query.plateauId(), query.solutionId());
		DiversityData data = diversityData(scope);
		String needle = q.toLowerCase(Locale.ROOT);
		List<DiversityCategory> view1 = data.categories()
			.stream()
			.filter((category) -> switch (view) {
				case "potential" -> category.standardizationPotential();
				case "missing-standards" -> category.missingStandard()
						&& ("all".equals(missingStandards) || category.classifiedEntityCount() > 0);
				default -> true;
			})
			.filter((category) -> needle.isEmpty() || category.name().toLowerCase(Locale.ROOT).contains(needle))
			.toList();
		boolean truncated = view1.size() > MAX_CATEGORIES;
		return new Diversity(view(scope), data.missing(), data.categories().size(), data.potentialCount(),
				data.missingInUseCount(), data.missingCount(),
				truncated ? List.copyOf(view1.subList(0, MAX_CATEGORIES)) : view1, truncated);
	}

	/** The whole diversity of the scope, unfiltered and not truncated, for the export. */
	@Transactional(readOnly = true)
	public Diversity diversityAll(UUID plateauId, UUID solutionId) {
		AnalysisScopes.Scope scope = this.scopes.resolve(plateauId, solutionId);
		DiversityData data = diversityData(scope);
		return new Diversity(view(scope), data.missing(), data.categories().size(), data.potentialCount(),
				data.missingInUseCount(), data.missingCount(), data.categories(), false);
	}

	private record DiversityData(List<String> missing, List<DiversityCategory> categories, int potentialCount,
			int missingInUseCount, int missingCount) {
	}

	private DiversityData diversityData(AnalysisScopes.Scope scope) {
		ContinuumModels.Parts parts = this.models.get().parts();
		List<String> missing = missing(parts, Part.TRM_CATEGORY, Part.CLASSIFIED_IN, Part.INSTANCE_OF,
				Part.PREFERRED_STANDARD);
		if (parts.trmCategory() == null || parts.classifiedIn() == null) {
			return new DiversityData(missing, List.of(), 0, 0, 0);
		}
		List<ContinuumAnalysisStore.CategoryRow> rows = this.store.diversity(types(parts), scope.retired());
		List<DiversityCategory> categories = new ArrayList<>();
		int potential = 0;
		int missingInUse = 0;
		int missingTotal = 0;
		for (ContinuumAnalysisStore.CategoryRow row : rows) {
			boolean standardizationPotential = row.leaf() && row.sbbCount() >= POTENTIAL_SBBS;
			boolean missingStandard = row.preferredId() == null;
			potential += standardizationPotential ? 1 : 0;
			missingTotal += missingStandard ? 1 : 0;
			missingInUse += (missingStandard && row.entityCount() > 0) ? 1 : 0;
			categories.add(new DiversityCategory(row.id(), row.name(), row.parentId(), row.level(), row.leaf(),
					row.sbbCount(), row.entityCount(),
					(row.preferredId() != null) ? new Ref(row.preferredId(), row.preferredName()) : null,
					standardizationPotential, missingStandard));
		}
		return new DiversityData(missing, List.copyOf(categories), potential, missingInUse, missingTotal);
	}

	private ContinuumAnalysisStore.DiversityTypes types(ContinuumModels.Parts parts) {
		Map<UUID, UUID> bases = this.metatypes.bases();
		return new ContinuumAnalysisStore.DiversityTypes(ContinuumNotices.family(parts.trmCategory(), bases),
				ContinuumNotices.family(parts.classifiedIn(), bases), ContinuumNotices.family(parts.instanceOf(), bases),
				ContinuumNotices.family(parts.preferredStandard(), bases), excludedTypes(parts, bases));
	}

	/**
	 * The SBBs in use in a TRM category and its subcategories, grouped by SBB, and the classified entities without
	 * product (design D2).
	 *
	 * @throws NoSuchElementException for an unknown, deleted or non-category entity, a category retired in the scope
	 *     and while the {@code trmCategory} part is unset (404)
	 * @throws ContinuumException for an ID below 1 (400), for a scope that cannot be analysed (422)
	 */
	@Transactional(readOnly = true)
	public DiversityDetail diversityDetail(OeaPrincipal principal, int id, UUID plateauId, UUID solutionId) {
		require(id >= 1, "id", "The entity ID must be 1 or more.");
		AnalysisScopes.Scope scope = this.scopes.resolve(plateauId, solutionId);
		ContinuumModels.Parts parts = this.models.get().parts();
		if (parts.trmCategory() == null) {
			throw new NoSuchElementException("category " + id);
		}
		ContinuumAnalysisStore.DiversityTypes types = types(parts);
		String name = this.store.category(id, types.categories(), scope.retired())
			.orElseThrow(() -> new NoSuchElementException("category " + id));
		Map<UUID, String> roles = new HashMap<>();
		Map<UUID, UUID> bases = this.metatypes.bases();
		ContinuumNotices.family(parts.deprecatedOption(), bases).forEach((type) -> roles.put(type, "deprecated"));
		ContinuumNotices.family(parts.acceptedAlternative(), bases).forEach((type) -> roles.put(type, "accepted"));
		ContinuumNotices.family(parts.preferredStandard(), bases).forEach((type) -> roles.put(type, "preferred"));
		UUID governance = parts.governanceStatus();
		Map<UUID, Map<Integer, String>> planned = (governance != null) ? planned(scope, Set.of(governance)) : Map.of();
		Listed<ContinuumAnalysisStore.DiversitySbb> sbbs = this.store.diversitySbbs(id, types, roles,
				(governance != null) ? governance : NIL, scope.retired(), DETAIL_SBBS, LISTED_DETAIL, LISTED_SBBS);
		PropertyAccess.Snapshot snapshot = this.access.of(principal);
		if (governance != null && snapshot.restricted(governance)) {
			snapshot.prefetch(sbbs.items().stream().map(ContinuumAnalysisStore.DiversitySbb::id).toList());
		}
		List<DiversitySbbView> views = new ArrayList<>();
		for (ContinuumAnalysisStore.DiversitySbb sbb : sbbs.items()) {
			boolean readable = governance != null && readable(snapshot, governance, sbb.id());
			String status = readable ? value(planned, governance, sbb.id(), sbb.status()) : null;
			views.add(new DiversitySbbView(sbb.id(), sbb.name(), status, governance != null && !readable, sbb.role(),
					sbb.entities().stream().map(ContinuumAnalysis::diversityEntity).toList(), sbb.entityCount()));
		}
		Listed<ContinuumAnalysisStore.DiversityEntity> without = this.store.withoutProductIn(id, types,
				scope.retired(), LISTED_DETAIL, LISTED_SBBS);
		return new DiversityDetail(new Ref(id, name), view(scope),
				missing(parts, Part.TRM_CATEGORY, Part.CLASSIFIED_IN, Part.INSTANCE_OF, Part.PREFERRED_STANDARD),
				List.copyOf(views), sbbs.count(),
				without.items().stream().map(ContinuumAnalysis::diversityEntity).toList(), without.count());
	}

	private static DiversityEntityView diversityEntity(ContinuumAnalysisStore.DiversityEntity entity) {
		return new DiversityEntityView(entity.id(), entity.name(), entity.metatypeId(), entity.metatypeName(),
				entity.abbreviation(),
				entity.categories().stream().map((ref) -> new Ref(ref.entityId(), ref.name())).toList(),
				entity.categoryCount());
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

	/** An entity of the drift while it is collected: its products and TRM categories. */
	private static final class Group {

		private final int entityId;

		private final String name;

		private final UUID metatypeId;

		private final String metatypeName;

		private final String abbreviation;

		private final Map<Integer, Product> products = new LinkedHashMap<>();

		private final List<Ref> deviation = new ArrayList<>();

		private final List<Ref> withoutProduct = new ArrayList<>();

		private boolean prohibited;

		private boolean deprecated;

		private boolean trmDeviation;

		private boolean classifiedWithoutProduct;

		private Group(int entityId, String name, UUID metatypeId, String metatypeName, String abbreviation) {
			this.entityId = entityId;
			this.name = name;
			this.metatypeId = metatypeId;
			this.metatypeName = metatypeName;
			this.abbreviation = abbreviation;
		}

		private void flags(boolean prohibited, boolean deprecated, boolean trmDeviation,
				boolean classifiedWithoutProduct) {
			this.prohibited = prohibited;
			this.deprecated = deprecated;
			this.trmDeviation = trmDeviation;
			this.classifiedWithoutProduct = classifiedWithoutProduct;
		}

		/** The entry; {@code status} keeps the products of that status for the governance statuses. */
		private DriftEntry entry(String status) {
			boolean governanceStatus = "prohibited".equals(status) || "deprecated".equals(status);
			List<Product> listedProducts = this.products.values()
				.stream()
				.filter((product) -> !governanceStatus || status.equals(product.status()))
				.sorted(Comparator.comparing((Product product) -> "prohibited".equals(product.status()) ? 0 : 1)
					.thenComparing((product) -> product.name().toLowerCase(Locale.ROOT))
					.thenComparingInt(Product::entityId))
				.toList();
			Map<Integer, Ref> categories = new LinkedHashMap<>();
			this.deviation.forEach((ref) -> categories.putIfAbsent(ref.entityId(), ref));
			this.withoutProduct.forEach((ref) -> categories.putIfAbsent(ref.entityId(), ref));
			List<Ref> listedCategories = categories.values()
				.stream()
				.sorted(Comparator.comparing((Ref ref) -> ref.name().toLowerCase(Locale.ROOT))
					.thenComparingInt(Ref::entityId))
				.toList();
			return new DriftEntry(this.entityId, this.name, this.metatypeId, this.metatypeName, this.abbreviation,
					List.copyOf(listedProducts.subList(0, Math.min(listedProducts.size(), LISTED_PRODUCTS))),
					listedProducts.size(),
					List.copyOf(listedCategories.subList(0, Math.min(listedCategories.size(), LISTED_PRODUCTS))),
					listedCategories.size(), this.prohibited, this.deprecated, this.trmDeviation,
					this.classifiedWithoutProduct);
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
