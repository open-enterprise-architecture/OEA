package io.oea.app.continuum;

import io.oea.app.deletion.EntityDeletions;
import io.oea.app.entity.AtomicBatchFailedException;
import io.oea.app.entity.ConnectionInput;
import io.oea.app.entity.ContinuumNotices;
import io.oea.app.entity.EntityBatch;
import io.oea.app.entity.EntityBlocks;
import io.oea.app.entity.EntityInput;
import io.oea.app.entity.ImportedEntities;
import io.oea.app.entity.ImportedReadOnlyException;
import io.oea.app.entity.Issue;
import io.oea.app.entity.MandatoryConnectionException;
import io.oea.app.entity.MandatoryConnections;
import io.oea.app.entity.MetatypeRules;
import io.oea.app.entity.TrmRules;
import io.oea.app.hierarchy.EntityHierarchy;
import io.oea.app.history.PreconditionRequiredException;
import io.oea.app.history.StaleEntityVersionException;
import io.oea.app.metamodel.ContinuumModels;
import io.oea.app.metamodel.PropertyAccess;
import io.oea.app.metamodel.PropertyVisibility;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.PermissionDeniedException;
import io.oea.app.security.PermissionResolver;
import io.oea.audit.AuditEvent;
import io.oea.core.continuum.TrmCategoryStore;
import io.oea.core.continuum.TrmCategoryStore.Assignment;
import io.oea.core.entity.EntityHierarchyStore;
import io.oea.core.entity.EntityStore;
import io.oea.core.entity.EntityStore.StoredEntity;
import io.oea.core.entity.MetatypeRuleStore;
import io.oea.core.metamodel.ContinuumModelStore;
import io.oea.core.metamodel.MetatypeStore;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The technical reference model (design D4, D9 of us-115-trm-categories; US-115, US-116, US-117): the tree of the TRM
 * categories with their standards and review dates, one category with its assignments, and creating and editing a
 * category with its three SBB lists in one transaction through {@link EntityBatch}. A category is an entity of the
 * {@code trmCategory} metatype of the continuum model, its hierarchy the parent of the entity, its assignments
 * connections of the preferred-standard, accepted-alternative and deprecated-option metatypes. The permissions
 * come from the contract; the conditional ones ({@code entity:delete} for a removed assignment) are checked here,
 * after the existence of the category.
 */
@Service
public class TrmCategories {

	/** The tree lists at most this many categories. */
	public static final int MAX_NODES = 5000;

	/** At most this many accepted alternatives and deprecated options are listed per category. */
	public static final int MAX_LISTED = 100;

	/** The default age after which a category counts as stale, in months. */
	public static final int DEFAULT_STALE_MONTHS = 12;

	/** The code of a write that needs a part of the continuum model that is unset. */
	public static final String INCOMPLETE = "CONTINUUM_MODEL_INCOMPLETE";

	private final ContinuumModelStore model;

	private final MetatypeStore metatypes;

	private final TrmCategoryStore store;

	private final EntityStore entities;

	private final EntityHierarchyStore hierarchyStore;

	private final EntityHierarchy hierarchy;

	private final PropertyAccess propertyAccess;

	private final ImportedEntities imported;

	private final EntityBatch batch;

	private final EntityDeletions deletions;

	private final EntityBlocks blocks;

	private final PropertyVisibility visibility;

	private final PermissionResolver permissions;

	private final MetatypeRuleStore ruleStore;

	private final Clock clock;

	private final MandatoryConnections mandatory;

	public TrmCategories(ContinuumModelStore model, MetatypeStore metatypes, TrmCategoryStore store,
			EntityStore entities, EntityHierarchyStore hierarchyStore, EntityHierarchy hierarchy,
			PropertyAccess propertyAccess, ImportedEntities imported, EntityBatch batch, EntityDeletions deletions,
			EntityBlocks blocks, PropertyVisibility visibility, PermissionResolver permissions,
			MetatypeRuleStore ruleStore, Clock clock, MandatoryConnections mandatory) {
		this.mandatory = mandatory;
		this.model = model;
		this.metatypes = metatypes;
		this.store = store;
		this.entities = entities;
		this.hierarchyStore = hierarchyStore;
		this.hierarchy = hierarchy;
		this.propertyAccess = propertyAccess;
		this.imported = imported;
		this.batch = batch;
		this.deletions = deletions;
		this.blocks = blocks;
		this.visibility = visibility;
		this.permissions = permissions;
		this.ruleStore = ruleStore;
		this.clock = clock;
	}

	/** An SBB assigned to a category. */
	public record SbbRef(int entityId, String name, String governanceStatus, boolean governanceStatusRestricted,
			boolean imported) {
	}

	/** A node of the tree. */
	public record Node(int entityId, String name, Integer parentEntityId, int level,
			io.oea.app.entity.SourcePackage sourcePackage, SbbRef preferredStandard, int acceptedAlternativeCount,
			int deprecatedOptionCount, int classifiedEntityCount, LocalDate lastReviewed, boolean lastReviewedRestricted,
			boolean stale) {
	}

	/** The tree: the categories in tree order and the parts of the continuum model it misses. */
	public record Tree(List<Node> items, boolean truncated, List<String> missingParts) {
	}

	/** A category with its description and assignments. */
	public record Category(Node node, String description, String evaluationCriteria,
			boolean evaluationCriteriaRestricted, List<SbbRef> acceptedAlternatives, List<SbbRef> deprecatedOptions,
			int version, List<String> missingParts) {
	}

	/** The request to create a category. */
	public record Create(String name, String description, Integer parentEntityId, String evaluationCriteria) {
	}

	/** The whole content of the form; an empty text or list removes the value. */
	public record Update(String name, String description, String evaluationCriteria, Integer preferredStandardId,
			List<Integer> acceptedAlternativeIds, List<Integer> deprecatedOptionIds) {
	}

	/** The parts and the metatype families of the TRM as they are now. */
	private record Setup(ContinuumModelStore.Parts parts, ContinuumModelStore.Names names,
			TrmCategoryStore.Types types, Set<UUID> preferred, Set<UUID> sbbs) {
	}

	private Setup setup() {
		ContinuumModelStore.Row row = this.model.get();
		ContinuumModelStore.Parts parts = row.parts();
		Map<UUID, UUID> bases = this.metatypes.bases();
		return new Setup(parts, row.names(),
				new TrmCategoryStore.Types(ContinuumNotices.family(parts.trmCategory(), bases),
						ContinuumNotices.family(parts.classifiedIn(), bases),
						ContinuumNotices.family(parts.acceptedAlternative(), bases),
						ContinuumNotices.family(parts.deprecatedOption(), bases)),
				ContinuumNotices.family(parts.preferredStandard(), bases),
				ContinuumNotices.family(parts.sbb(), bases));
	}

	/** The parts of the continuum model the reads need that are unset, in the order of the parts. */
	private static List<String> missingForReads(ContinuumModelStore.Parts parts, boolean withCriteria) {
		List<String> missing = new ArrayList<>();
		if (parts.trmCategory() == null) {
			missing.add(ContinuumModels.Part.TRM_CATEGORY.field());
		}
		if (parts.classifiedIn() == null) {
			missing.add(ContinuumModels.Part.CLASSIFIED_IN.field());
		}
		if (parts.preferredStandard() == null) {
			missing.add(ContinuumModels.Part.PREFERRED_STANDARD.field());
		}
		if (parts.acceptedAlternative() == null) {
			missing.add(ContinuumModels.Part.ACCEPTED_ALTERNATIVE.field());
		}
		if (parts.deprecatedOption() == null) {
			missing.add(ContinuumModels.Part.DEPRECATED_OPTION.field());
		}
		if (withCriteria && parts.evaluationCriteria() == null) {
			missing.add(ContinuumModels.Part.EVALUATION_CRITERIA.field());
		}
		if (parts.lastReviewed() == null) {
			missing.add(ContinuumModels.Part.LAST_REVIEWED.field());
		}
		return missing;
	}

	/**
	 * All active categories in tree order with the review state of {@code staleMonths}; an unset part leaves its
	 * field empty and is named in {@code missingParts}; without the category part the tree is empty.
	 */
	@Transactional(readOnly = true)
	public Tree list(OeaPrincipal principal, int staleMonths) {
		Setup setup = setup();
		List<String> missing = missingForReads(setup.parts(), false);
		if (setup.parts().trmCategory() == null) {
			return new Tree(List.of(), false, missing);
		}
		List<TrmCategoryStore.Node> stored = this.store.tree(setup.types(), MAX_NODES + 1);
		boolean truncated = stored.size() > MAX_NODES;
		List<TrmCategoryStore.Node> page = truncated ? stored.subList(0, MAX_NODES) : stored;
		return new Tree(nodes(principal, setup, page, staleMonths), truncated, missing);
	}

	/**
	 * One category with its assignments.
	 *
	 * @throws NoSuchElementException for an unknown, deleted or non-category entity, and while the category part is
	 *     unset (404)
	 */
	@Transactional(readOnly = true)
	public Category get(OeaPrincipal principal, int id) {
		return read(principal, id);
	}

	private Category read(OeaPrincipal principal, int id) {
		Setup setup = setup();
		if (setup.parts().trmCategory() == null) {
			throw new NoSuchElementException("no TRM category " + id);
		}
		int level = this.hierarchyStore.ancestry(id, null).level();
		TrmCategoryStore.Node stored = this.store.node(id, setup.types(), level)
			.orElseThrow(() -> new NoSuchElementException("no TRM category " + id));
		Node node = nodes(principal, setup, List.of(stored), DEFAULT_STALE_MONTHS).get(0);
		PropertyAccess.Snapshot access = this.propertyAccess.of(principal);
		UUID criteria = setup.parts().evaluationCriteria();
		boolean criteriaReadable = criteria != null && access.readableCompletely(criteria);
		String criteriaText = criteriaReadable ? this.store.texts(criteria, List.of(id)).get(id) : null;
		Set<UUID> listed = new LinkedHashSet<>(setup.types().accepted());
		listed.addAll(setup.types().deprecated());
		List<Assignment> assignments = this.store.assignments(List.of(id), listed);
		Map<Integer, String> statuses = statuses(access, setup, assignments.stream().map(Assignment::sbbId).toList());
		Map<Integer, io.oea.core.entity.EntityStore.Origin> origins = this.imported
			.origins(assignments.stream().map(Assignment::connectionId).toList());
		List<SbbRef> accepted = new ArrayList<>();
		List<SbbRef> deprecated = new ArrayList<>();
		for (Assignment assignment : assignments) {
			SbbRef ref = ref(setup, access, assignment, statuses, origins.containsKey(assignment.connectionId()));
			List<SbbRef> list = setup.types().accepted().contains(assignment.metatypeId()) ? accepted : deprecated;
			if (list.size() < MAX_LISTED) {
				list.add(ref);
			}
		}
		return new Category(node, stored.description(), criteriaText,
				criteria != null && !criteriaReadable, List.copyOf(accepted), List.copyOf(deprecated),
				stored.version(), missingForReads(setup.parts(), true));
	}

	private List<Node> nodes(OeaPrincipal principal, Setup setup, List<TrmCategoryStore.Node> page,
			int staleMonths) {
		List<Integer> ids = page.stream().map(TrmCategoryStore.Node::id).toList();
		PropertyAccess.Snapshot access = this.propertyAccess.of(principal);
		Map<Integer, io.oea.app.entity.SourcePackage> origins = this.imported.sourcePackages(ids);
		Map<Integer, Assignment> preferred = new HashMap<>();
		List<Assignment> preferredAll = (setup.parts().preferredStandard() == null) ? List.of()
				: this.store.assignments(ids, setup.preferred());
		preferredAll.forEach((assignment) -> preferred.putIfAbsent(assignment.categoryId(), assignment));
		Map<Integer, String> statuses = statuses(access, setup, preferred.values().stream().map(Assignment::sbbId).toList());
		Map<Integer, io.oea.core.entity.EntityStore.Origin> connectionOrigins = this.imported
			.origins(preferred.values().stream().map(Assignment::connectionId).toList());
		UUID reviewed = setup.parts().lastReviewed();
		boolean reviewedReadable = reviewed != null && access.readableCompletely(reviewed);
		Map<Integer, LocalDate> dates = reviewedReadable ? this.store.dates(reviewed, ids) : Map.of();
		LocalDate cutoff = today().minusMonths(staleMonths);
		List<Node> nodes = new ArrayList<>();
		for (TrmCategoryStore.Node node : page) {
			Assignment standard = preferred.get(node.id());
			LocalDate date = dates.get(node.id());
			nodes.add(new Node(node.id(), node.name(), node.parentId(), node.level(), origins.get(node.id()),
					(standard != null) ? ref(setup, access, standard, statuses,
							connectionOrigins.containsKey(standard.connectionId())) : null,
					node.acceptedCount(), node.deprecatedCount(), node.classifiedCount(), date,
					reviewed != null && !reviewedReadable, date == null || date.isBefore(cutoff)));
		}
		return nodes;
	}

	private Map<Integer, String> statuses(PropertyAccess.Snapshot access, Setup setup, List<Integer> sbbIds) {
		UUID status = setup.parts().governanceStatus();
		return (status != null && access.readableCompletely(status)) ? this.store.enums(status, sbbIds) : Map.of();
	}

	private static SbbRef ref(Setup setup, PropertyAccess.Snapshot access, Assignment assignment,
			Map<Integer, String> statuses, boolean importedConnection) {
		UUID status = setup.parts().governanceStatus();
		return new SbbRef(assignment.sbbId(), assignment.sbbName(), statuses.get(assignment.sbbId()),
				status != null && !access.readableCompletely(status), importedConnection);
	}

	private LocalDate today() {
		return LocalDate.ofInstant(this.clock.instant(), ZoneOffset.UTC);
	}

	/**
	 * Creates a category at the top level or under a parent, with "Last Reviewed" today (UTC), in one transaction.
	 *
	 * @throws ContinuumException with {@code CONTINUUM_MODEL_INCOMPLETE} for a part that is unset (422)
	 * @throws io.oea.app.hierarchy.InvalidHierarchyException naming {@code parentEntityId} (422)
	 * @throws AtomicBatchFailedException for an invalid name, description or value (422)
	 * @throws PermissionDeniedException for a restricted property the principal may not write (403)
	 */
	@Transactional
	public Category create(OeaPrincipal principal, Create request) {
		Setup setup = setup();
		boolean criteria = request.evaluationCriteria() != null && !request.evaluationCriteria().isEmpty();
		List<String> missing = new ArrayList<>();
		if (setup.parts().trmCategory() == null) {
			missing.add(ContinuumModels.Part.TRM_CATEGORY.field());
		}
		if (setup.parts().lastReviewed() == null) {
			missing.add(ContinuumModels.Part.LAST_REVIEWED.field());
		}
		if (criteria && setup.parts().evaluationCriteria() == null) {
			missing.add(ContinuumModels.Part.EVALUATION_CRITERIA.field());
		}
		requireComplete(missing);
		List<EntityInput.PropertyInput> properties = new ArrayList<>();
		properties.add(new EntityInput.PropertyInput(setup.parts().lastReviewed(), today().toString()));
		if (criteria) {
			properties.add(new EntityInput.PropertyInput(setup.parts().evaluationCriteria(), request.evaluationCriteria()));
		}
		Integer parent = request.parentEntityId();
		if (parent != null) {
			this.hierarchy.checkNewParent(setup.parts().trmCategory(), parent);
		}
		EntityBatch.CreatedWithConnections created = this.batch.createWithConnections(principal,
				new EntityInput(request.name(), setup.parts().trmCategory(), null,
						(request.description() != null) ? request.description() : "", null, null, null, properties),
				List.of(), AuditEvent.Agent.NONE);
		if (parent != null) {
			this.hierarchy.placeNew(created.entityId(), parent);
		}
		return read(principal, created.entityId());
	}

	private static void requireComplete(List<String> missing) {
		if (!missing.isEmpty()) {
			String message = "The continuum model needs the parts " + String.join(", ", missing) + ".";
			throw new ContinuumException(ContinuumException.Reason.INVALID, message, missing.stream()
				.map((part) -> new Issue(part, INCOMPLETE, "The part " + part + " of the continuum model is unset."))
				.toList());
		}
	}

	/** A desired assignment: the list it belongs to, its connection metatype and its SBB. */
	private record Desired(String field, UUID metatypeId, int sbbId) {
	}

	/**
	 * Writes the category and its three SBB lists in one transaction and sets "Last Reviewed" to today (UTC), also when
	 * nothing else changes. The surplus assignments are deleted before the missing ones are created, so that a changed
	 * preferred standard passes the rules.
	 *
	 * @throws NoSuchElementException for an unknown, deleted or non-category entity (404)
	 * @throws PermissionDeniedException for a removed assignment without {@code entity:delete}, a connection of a
	 *     scoping type without {@code visibility-scope:assign} or a restricted property the principal may not write (403)
	 * @throws PreconditionRequiredException without the version (428)
	 * @throws StaleEntityVersionException when the category is at another version (412)
	 * @throws ImportedReadOnlyException for a changed name or description of an imported category and for a removed
	 *     imported assignment (422)
	 * @throws io.oea.app.entity.EntityBlockedException while the category has open issues of a solution (409)
	 * @throws ContinuumException with {@code CONTINUUM_MODEL_INCOMPLETE} for a part that is unset (422)
	 * @throws AtomicBatchFailedException for an ID that is no active SBB, an SBB in two lists and the rules of the
	 *     assignments (422)
	 */
	@Transactional
	public Category update(OeaPrincipal principal, int id, Long expectedVersion, Update request) {
		Setup setup = setup();
		ContinuumModelStore.Parts parts = setup.parts();
		this.hierarchyStore.lock();
		StoredEntity entity = (parts.trmCategory() == null) ? null : this.entities.lock(id)
			.filter((stored) -> !stored.deleted() && setup.types().categories().contains(stored.metatypeId()))
			.orElse(null);
		if (entity == null) {
			throw new NoSuchElementException("no TRM category " + id);
		}
		List<Integer> accepted = (request.acceptedAlternativeIds() != null) ? request.acceptedAlternativeIds() : List.of();
		List<Integer> deprecated = (request.deprecatedOptionIds() != null) ? request.deprecatedOptionIds() : List.of();
		List<Desired> desired = new ArrayList<>();
		if (request.preferredStandardId() != null && parts.preferredStandard() != null) {
			desired.add(new Desired("preferredStandardId", parts.preferredStandard(), request.preferredStandardId()));
		}
		if (parts.acceptedAlternative() != null) {
			accepted.forEach((sbb) -> desired.add(new Desired("acceptedAlternativeIds", parts.acceptedAlternative(), sbb)));
		}
		if (parts.deprecatedOption() != null) {
			deprecated.forEach((sbb) -> desired.add(new Desired("deprecatedOptionIds", parts.deprecatedOption(), sbb)));
		}
		Set<UUID> assignmentTypes = new LinkedHashSet<>(setup.preferred());
		assignmentTypes.addAll(setup.types().accepted());
		assignmentTypes.addAll(setup.types().deprecated());
		List<Assignment> current = this.store.assignments(List.of(id), assignmentTypes);
		List<Assignment> removals = new ArrayList<>();
		Set<String> kept = new HashSet<>();
		for (Assignment assignment : current) {
			String key = key(setup, assignment.metatypeId(), assignment.sbbId());
			if (desired.stream().anyMatch((want) -> key(setup, want.metatypeId(), want.sbbId()).equals(key))
					&& kept.add(key)) {
				continue;
			}
			removals.add(assignment);
		}
		List<Desired> additions = desired.stream().filter((want) -> !kept.contains(key(setup, want.metatypeId(), want.sbbId()))).toList();
		if (!removals.isEmpty() && !this.permissions.permissions(principal).contains("entity:delete")) {
			throw new PermissionDeniedException();
		}
		List<UUID> touched = new ArrayList<>();
		removals.forEach((assignment) -> touched.add(assignment.metatypeId()));
		additions.forEach((want) -> touched.add(want.metatypeId()));
		this.visibility.requireScopeAssignment(principal, touched);
		if (expectedVersion == null) {
			throw new PreconditionRequiredException("The write requires If-Match with the current version of the entity.");
		}
		if (expectedVersion != entity.version()) {
			throw new StaleEntityVersionException(entity.version());
		}
		rejectImported(setup, entity, request, removals);
		this.blocks.check(principal, List.of(id));
		boolean criteria = request.evaluationCriteria() != null && !request.evaluationCriteria().isEmpty();
		List<String> missing = new ArrayList<>();
		if (parts.lastReviewed() == null) {
			missing.add(ContinuumModels.Part.LAST_REVIEWED.field());
		}
		if (criteria && parts.evaluationCriteria() == null) {
			missing.add(ContinuumModels.Part.EVALUATION_CRITERIA.field());
		}
		if (parts.preferredStandard() == null) {
			missing.add(ContinuumModels.Part.PREFERRED_STANDARD.field());
		}
		if (parts.acceptedAlternative() == null) {
			missing.add(ContinuumModels.Part.ACCEPTED_ALTERNATIVE.field());
		}
		if (parts.deprecatedOption() == null) {
			missing.add(ContinuumModels.Part.DEPRECATED_OPTION.field());
		}
		requireComplete(missing);
		checkLists(setup, request, accepted, deprecated);
		List<EntityInput.PropertyInput> properties = new ArrayList<>();
		properties.add(new EntityInput.PropertyInput(parts.lastReviewed(), today().toString()));
		if (parts.evaluationCriteria() != null) {
			String stored = this.store.texts(parts.evaluationCriteria(), List.of(id)).getOrDefault(id, "");
			String wanted = (request.evaluationCriteria() != null) ? request.evaluationCriteria() : "";
			if (!stored.equals(wanted)) {
				properties.add(new EntityInput.PropertyInput(parts.evaluationCriteria(), wanted));
			}
		}
		this.batch.updateInTransaction(principal, List.of(new EntityBatch.EntityUpdate(id, entity.version(),
				request.name(), (request.description() != null) ? request.description() : "", properties)),
				AuditEvent.Agent.NONE);
		MandatoryConnections.Watch watch = this.mandatory
			.watch(removals.stream().map((removal) -> removal.connectionId()).toList());
		if (!removals.isEmpty()) {
			List<EntityDeletions.Removal> list = new ArrayList<>();
			for (int i = 0; i < removals.size(); i++) {
				list.add(new EntityDeletions.Removal(removals.get(i).connectionId(),
						removals.get(i).connectionVersion(), "removed[" + i + "]"));
			}
			this.deletions.deleteConnections(principal, list);
		}
		if (!additions.isEmpty()) {
			List<ConnectionInput> inputs = additions.stream()
				.map((want) -> new ConnectionInput(new EntityInput(null, want.metatypeId(), null, null, null, null, null,
						List.of()), id, null, want.sbbId(), null))
				.toList();
			try {
				this.batch.createConnectionsInTransaction(principal, inputs, AuditEvent.Agent.NONE);
			}
			catch (AtomicBatchFailedException ex) {
				throw new AtomicBatchFailedException(mapFields(ex.getErrors(), additions));
			}
		}
		// after removing and adding, so that an assignment can be replaced (design D5 of us-189-mandatory-connections)
		this.batch.requireMandatoryConnections(Map.of(id, "connections"));
		MandatoryConnections.Gap opened = this.mandatory.opened(watch);
		if (opened != null) {
			throw new MandatoryConnectionException("connections", opened);
		}
		return read(principal, id);
	}

	/** The assignment as "part:sbb", the part named by the family of its metatype. */
	private static String key(Setup setup, UUID metatypeId, int sbbId) {
		String part = setup.preferred().contains(metatypeId) ? "preferred"
				: setup.types().accepted().contains(metatypeId) ? "accepted" : "deprecated";
		return part + ":" + sbbId;
	}

	private void rejectImported(Setup setup, StoredEntity entity, Update request, List<Assignment> removals) {
		var origin = this.imported.origins(List.of(entity.id())).get(entity.id());
		if (origin != null) {
			MetatypeRules rules = MetatypeRules.load(this.ruleStore, today());
			List<ImportedEntities.Locked> locked = this.imported.lockedChanges(entity, request.name(),
					(request.description() != null) ? request.description() : "", Map.of(), Map.of(), rules);
			if (!locked.isEmpty()) {
				throw new ImportedReadOnlyException(locked.get(0).field(), entity.id(),
						this.imported.message(entity.id(), origin, locked));
			}
		}
		Map<Integer, io.oea.core.entity.EntityStore.Origin> origins = this.imported
			.origins(removals.stream().map(Assignment::connectionId).toList());
		for (Assignment assignment : removals) {
			var connectionOrigin = origins.get(assignment.connectionId());
			if (connectionOrigin != null) {
				String field = setup.preferred().contains(assignment.metatypeId()) ? "preferredStandardId"
						: setup.types().accepted().contains(assignment.metatypeId()) ? "acceptedAlternativeIds"
								: "deprecatedOptionIds";
				throw new ImportedReadOnlyException(field, assignment.connectionId(),
						this.imported.message(assignment.connectionId(), connectionOrigin, List.of()));
			}
		}
	}

	/** An ID must be an active SBB, and an SBB belongs to one list only (naming the later list). */
	private void checkLists(Setup setup, Update request, List<Integer> accepted, List<Integer> deprecated) {
		List<Issue> errors = new ArrayList<>();
		Map<String, List<Integer>> lists = new LinkedHashMap<>();
		lists.put("preferredStandardId", (request.preferredStandardId() != null)
				? List.of(request.preferredStandardId()) : List.of());
		lists.put("acceptedAlternativeIds", accepted);
		lists.put("deprecatedOptionIds", deprecated);
		Set<Integer> seen = new HashSet<>();
		lists.forEach((field, ids) -> {
			boolean invalid = false;
			boolean duplicate = false;
			for (int sbb : ids) {
				EntityStore.Endpoint target = this.entities.endpoint(sbb).filter((found) -> !found.deleted()).orElse(null);
				if (target == null || !setup.sbbs().contains(target.metatypeId())) {
					invalid = true;
				}
				else if (!seen.add(sbb)) {
					duplicate = true;
				}
			}
			if (invalid) {
				errors.add(new Issue(field, "TARGET_NOT_ALLOWED", "An ID is no active SBB."));
			}
			if (duplicate) {
				errors.add(new Issue(field, TrmRules.SBB_NOT_EXCLUSIVE,
						"An SBB belongs to one of the preferred standard, accepted alternatives and deprecated options."));
			}
		});
		if (!errors.isEmpty()) {
			throw new AtomicBatchFailedException(errors);
		}
	}

	private static List<Issue> mapFields(List<Issue> errors, List<Desired> additions) {
		java.util.regex.Pattern index = java.util.regex.Pattern.compile("^connections\\[(\\d+)]\\..*$");
		List<Issue> mapped = new ArrayList<>();
		Set<String> seen = new HashSet<>();
		for (Issue issue : errors) {
			var matcher = index.matcher(issue.field());
			String field = matcher.matches() ? additions.get(Integer.parseInt(matcher.group(1))).field() : issue.field();
			if (seen.add(field + "|" + issue.code())) {
				mapped.add(new Issue(field, issue.code(), issue.message()));
			}
		}
		return mapped;
	}

}
