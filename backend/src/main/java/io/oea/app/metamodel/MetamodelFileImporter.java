package io.oea.app.metamodel;

import io.oea.app.metamodel.MetamodelFilePlanner.AdditionOp;
import io.oea.app.metamodel.MetamodelFilePlanner.CategoryOp;
import io.oea.app.metamodel.MetamodelFilePlanner.ChapterWrite;
import io.oea.app.metamodel.MetamodelFilePlanner.CollectionOp;
import io.oea.app.metamodel.MetamodelFilePlanner.EnumWrite;
import io.oea.app.metamodel.MetamodelFilePlanner.LabelWrite;
import io.oea.app.metamodel.MetamodelFilePlanner.LabelsOp;
import io.oea.app.metamodel.MetamodelFilePlanner.LayerOp;
import io.oea.app.metamodel.MetamodelFilePlanner.MandatoryConnectionOp;
import io.oea.app.metamodel.MetamodelFilePlanner.MappingWrite;
import io.oea.app.metamodel.MetamodelFilePlanner.MetatypeOp;
import io.oea.app.metamodel.MetamodelFilePlanner.ModelOp;
import io.oea.app.metamodel.MetamodelFilePlanner.PackageOp;
import io.oea.app.metamodel.MetamodelFilePlanner.PropertyOp;
import io.oea.app.metamodel.MetamodelFilePlanner.ViewpointOp;
import io.oea.app.metamodel.MetamodelFilePlan.Entry;
import io.oea.app.shared.ContinuumPackageRejectedException.PackageError;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.PermissionDeniedException;
import io.oea.app.security.Sessions;
import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import io.oea.core.metamodel.ArchitectureLayerStore;
import io.oea.core.metamodel.CompositionStore;
import io.oea.core.metamodel.ConnectionConstraintStore;
import io.oea.core.metamodel.DocumentCollectionStore;
import io.oea.core.metamodel.MandatoryConnectionRuleStore;
import io.oea.core.metamodel.MetamodelConfigurationStore;
import io.oea.core.metamodel.MetamodelFileStore;
import io.oea.core.metamodel.MetamodelLabelStore;
import io.oea.core.metamodel.MetatypeStore;
import io.oea.core.metamodel.PropertyDefinitionStore;
import io.oea.core.metamodel.PropertyMappingStore;
import io.oea.core.metamodel.ViewpointStore;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Previews and imports a metamodel file (change us-033-metamodel-file-import, design D3, D4, D7, D9). The preview is a
 * read-only comparison; the import runs in one transaction under the lock of the metamodel, plans again, compares the
 * fingerprint, writes the chosen entries in the order of their dependencies and audits once for the file and once for
 * every own metatype. A rejection rolls the transaction back and is audited afterwards in its own transaction.
 */
@Service
public class MetamodelFileImporter {

	private final MetamodelFilePlanner planner;

	private final PackageImporter packageImporter;

	private final MetamodelEffects effects;

	private final MetamodelFileStore fileStore;

	private final MetatypeStore metatypeStore;

	private final PropertyDefinitionStore definitionStore;

	private final PropertyMappingStore mappingStore;

	private final ConnectionConstraintStore constraintStore;

	private final ArchitectureLayerStore layerStore;

	private final ViewpointStore viewpointStore;

	private final DocumentCollectionStore collectionStore;

	private final MetamodelLabelStore labelStore;

	private final MetamodelVersions versions;

	private final MetamodelConfigurationStore configurationStore;

	private final OrganizationModels organizationModels;

	private final LineageModels lineageModels;

	private final ContinuumModels continuumModels;

	private final CompositionStore composition;

	private final AuditWriter audit;

	private final Clock clock;

	private final MandatoryConnectionRules mandatory;

	private final MandatoryConnectionRuleStore mandatoryStore;

	private final TransactionTemplate readOnly;

	private final TransactionTemplate write;

	MetamodelFileImporter(MetamodelFilePlanner planner, PackageImporter packageImporter, MetamodelEffects effects,
			MetamodelFileStore fileStore, MetatypeStore metatypeStore, PropertyDefinitionStore definitionStore,
			PropertyMappingStore mappingStore, ConnectionConstraintStore constraintStore,
			ArchitectureLayerStore layerStore, ViewpointStore viewpointStore, DocumentCollectionStore collectionStore,
			MetamodelLabelStore labelStore, MetamodelVersions versions, MetamodelConfigurationStore configurationStore,
			OrganizationModels organizationModels, LineageModels lineageModels, ContinuumModels continuumModels,
			CompositionStore composition, AuditWriter audit, Clock clock, PlatformTransactionManager transactions,
			MandatoryConnectionRules mandatory, MandatoryConnectionRuleStore mandatoryStore) {
		this.mandatory = mandatory;
		this.mandatoryStore = mandatoryStore;
		this.planner = planner;
		this.packageImporter = packageImporter;
		this.effects = effects;
		this.fileStore = fileStore;
		this.metatypeStore = metatypeStore;
		this.definitionStore = definitionStore;
		this.mappingStore = mappingStore;
		this.constraintStore = constraintStore;
		this.layerStore = layerStore;
		this.viewpointStore = viewpointStore;
		this.collectionStore = collectionStore;
		this.labelStore = labelStore;
		this.versions = versions;
		this.configurationStore = configurationStore;
		this.organizationModels = organizationModels;
		this.lineageModels = lineageModels;
		this.continuumModels = continuumModels;
		this.composition = composition;
		this.audit = audit;
		this.clock = clock;
		this.readOnly = new TransactionTemplate(transactions);
		this.readOnly.setReadOnly(true);
		this.readOnly.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
		this.write = new TransactionTemplate(transactions);
	}

	/** What the import did, per kind and for the data it deleted. */
	public record Result(UUID batchId, Map<String, int[]> counts, int entitiesWithRemovedValues, int entitiesMarked,
			int viewpointsDeleted, int diagramsDeleted) {
	}

	/** The comparison of the file with the instance; writes nothing and no audit event. */
	public MetamodelFilePlan preview(OeaPrincipal principal, MetamodelFile file) {
		return this.readOnly.execute((status) -> this.planner.plan(principal, file));
	}

	/**
	 * Imports the chosen entries.
	 *
	 * @param chosen the keys of the entries to import
	 * @param fingerprint the fingerprint of the preview the choice was made on
	 * @throws PermissionDeniedException for a principal without a person (403)
	 * @throws MetamodelFileRejectedException for a choice that is not complete, an entry that the checks reject or a
	 *             preview that is outdated; nothing is stored and the rejection is audited
	 */
	public Result importFile(OeaPrincipal principal, MetamodelFile file, List<String> chosen, String fingerprint) {
		requirePerson(principal);
		try {
			return this.write.execute((status) -> execute(principal, file, chosen, fingerprint));
		}
		catch (MetamodelFileRejectedException ex) {
			rejected(principal, ex.getReason(), ex.getErrors().size());
			throw ex;
		}
		catch (DuplicateKeyException ex) {
			// a write that does not take the lock of the metamodel, such as a viewpoint, took a name meanwhile
			rejected(principal, MetamodelFileRejectedException.Reason.PREVIEW_OUTDATED, 1);
			throw outdated();
		}
	}

	/** Audits a file that could not be read (reason {@code invalid-file}), after the request was rejected. */
	public void rejected(OeaPrincipal principal, MetamodelFileRejectedException.Reason reason, int errors) {
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("reason", reason.text());
		details.put("errors", errors);
		this.audit.appendIndependently(new AuditEvent("metamodel.file-rejected", AuditEvent.Category.CHANGE,
				AuditEvent.Severity.WARNING, AuditEvent.Outcome.FAILURE, AuditEvent.Source.API,
				Sessions.actor(principal), "metamodel", "instance", details));
	}

	/** A principal without a person cannot be recorded as the author of the changes (403). */
	public void requirePerson(OeaPrincipal principal) {
		if (principal.personId() == null) {
			throw new PermissionDeniedException();
		}
	}

	// ── execution ─────────────────────────────────────────────────────────────

	private Result execute(OeaPrincipal principal, MetamodelFile file, List<String> chosen, String fingerprint) {
		this.effects.lock();
		MetamodelFilePlan plan = this.planner.plan(principal, file);
		if (!plan.fingerprint().equals(fingerprint)) {
			throw outdated();
		}
		Set<String> keys = checkChoice(plan, chosen);
		Instant now = this.clock.instant();
		UUID batchId = UUID.randomUUID();
		long person = principal.personId();
		Map<String, int[]> counts = new LinkedHashMap<>();
		for (String kind : MetamodelFilePlan.KINDS) {
			counts.put(kind, new int[2]);
		}
		int removedValues = 0;
		int marked = 0;
		int viewpointsDeleted = 0;
		int diagramsDeleted = 0;

		// packages
		List<PackageDefinition> packages = new ArrayList<>();
		for (Entry entry : plan.entries()) {
			if ("package".equals(entry.kind()) && keys.contains(entry.key())) {
				packages.add(((PackageOp) plan.operations().get(entry.key())).definition());
			}
		}
		Map<UUID, Boolean> together = new HashMap<>();
		packages.forEach((definition) -> definition.metatypes()
			.forEach((metatype) -> together.put(metatype.id(), metatype.connection())));
		for (PackageDefinition definition : packages) {
			try {
				this.packageImporter.check(definition, together);
			}
			catch (PackageConflictException | InvalidPackageException ex) {
				throw entryRejected("package:" + definition.packageId(), ex.getMessage());
			}
		}
		for (PackageDefinition definition : packages) {
			PackageImporter.Outcome outcome;
			try {
				outcome = this.packageImporter.install(principal, definition, batchId);
			}
			catch (InvalidPackageException ex) {
				throw entryRejected("package:" + definition.packageId(), ex.getMessage());
			}
			String key = "package:" + definition.packageId();
			Entry entry = plan.entry(key);
			counts.get("package")["new".equals(entry.status()) ? 0 : 1]++;
			removedValues += outcome.entitiesWithRemovedValues();
			marked += outcome.entitiesMarked();
			viewpointsDeleted += outcome.viewpointsDeleted();
			diagramsDeleted += outcome.diagramsDeleted();
		}

		// own content
		MetamodelEffects.Snapshot before = this.effects.snapshot();
		Writes writes = new Writes(principal, now, batchId, plan, keys, counts);
		writes.run();
		checkResult(before, writes.written);
		this.mandatory.firstRefusal().ifPresent((message) -> {
			throw entryRejected("mandatoryConnection", message);
		});
		if (this.mandatoryStore.mostOfOneMetatype() > MandatoryConnectionRules.MAXIMUM_RULES) {
			throw entryRejected("mandatoryConnection", "A metatype has at most " + MandatoryConnectionRules.MAXIMUM_RULES
					+ " mandatory connections.");
		}
		MetamodelEffects.Effects effects = this.effects.apply(before, principal);
		removedValues += sum(effects.removed());
		marked += sum(effects.marked());
		if (this.layerStore.count() > ArchitectureLayers.MAXIMUM_LAYERS) {
			throw entryRejected("architectureLayer", "An instance has at most " + ArchitectureLayers.MAXIMUM_LAYERS
					+ " architecture layers.");
		}
		if (this.fileStore.collectionCount() > DocumentCollections.MAXIMUM_COLLECTIONS) {
			throw entryRejected("documentCollection", "An instance has at most "
					+ DocumentCollections.MAXIMUM_COLLECTIONS + " collections, archived ones included.");
		}
		this.layerStore.renumber();
		this.effects.removeOrphanLabels();
		this.configurationStore.touch(PackageImporter.INSTANCE_CONFIGURATION, now, principal.personId(),
				principal.systemAdminAccountId());

		Map<String, Object> details = new LinkedHashMap<>();
		details.put("batchId", batchId.toString());
		details.put("kind", file.kind());
		details.put("sourceInstance", (file.export() != null) ? file.export().sourceInstance() : null);
		details.put("name", details.get("sourceInstance"));
		details.put("content", (file.export() != null) ? file.export().content() : null);
		Map<String, Object> numbers = new LinkedHashMap<>();
		counts.forEach((kind, count) -> numbers.put(kind, Map.of("created", count[0], "updated", count[1])));
		details.put("counts", numbers);
		details.put("entitiesWithRemovedValues", removedValues);
		details.put("entitiesMarked", marked);
		details.put("viewpointsDeleted", viewpointsDeleted);
		details.put("diagramsDeleted", diagramsDeleted);
		this.audit.append(new AuditEvent("metamodel.file-imported", AuditEvent.Category.CHANGE,
				AuditEvent.Severity.INFO, AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API, Sessions.actor(principal),
				"metamodel", "instance", details));
		for (Map.Entry<UUID, String> metatype : writes.metatypeActions.entrySet()) {
			this.audit.append(new AuditEvent("metamodel.metatype-imported", AuditEvent.Category.CHANGE,
					AuditEvent.Severity.INFO, AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API,
					Sessions.actor(principal), "metatype", metatype.getKey().toString(),
					Map.of("batchId", batchId.toString(), "action", metatype.getValue())));
		}
		return new Result(batchId, counts, removedValues, marked, viewpointsDeleted, diagramsDeleted);
	}

	private static MetamodelFileRejectedException outdated() {
		return MetamodelFileRejectedException.of(MetamodelFileRejectedException.Reason.PREVIEW_OUTDATED, "fingerprint",
				"PREVIEW_OUTDATED", "The metamodel changed since the preview. Preview the file again.");
	}

	/**
	 * The checks over the result (design D7): the preview compares with the whole file, a choice can hold a part of it.
	 * No cycle of base types, no property mapped twice in a chain, and no property taken from a type: own content
	 * never deletes values (owner decision of 2026-12-29).
	 */
	private void checkResult(MetamodelEffects.Snapshot before, Map<UUID, String> written) {
		Map<UUID, UUID> bases = this.effects.bases();
		written.forEach((id, key) -> {
			Set<UUID> chain = new HashSet<>();
			for (UUID type = id; type != null; type = bases.get(type)) {
				if (!chain.add(type)) {
					throw entryRejected(key, "The base type would form a cycle.");
				}
			}
			Set<UUID> related = new HashSet<>(chain);
			related.addAll(MetamodelEffects.subtree(id, bases));
			if (this.mappingStore.sharesPropertyWith(id, related)) {
				throw entryRejected(key, "A property would be mapped twice in the base type chain.");
			}
		});
		for (SolutionImpact.Lost lost : this.effects.lost(before)) {
			String key = MetamodelEffects.chain(lost.metatypeId(), bases)
				.stream()
				.map(written::get)
				.filter(Objects::nonNull)
				.findFirst()
				.orElse("metatype:" + lost.metatypeId());
			throw entryRejected(key, "The chosen entries would take a property from a type and delete its values. "
					+ "Choose the changed base types as well, or change the type on the screen.");
		}
	}

	private static int sum(Map<UUID, Integer> numbers) {
		return numbers.values().stream().mapToInt(Integer::intValue).sum();
	}

	/** The choice must name existing, importable entries once each and every entry they need (design D4). */
	private Set<String> checkChoice(MetamodelFilePlan plan, List<String> chosen) {
		Set<String> keys = new HashSet<>();
		List<PackageError> errors = new ArrayList<>();
		for (String key : chosen) {
			Entry entry = plan.entry(key);
			if (!keys.add(key)) {
				errors.add(error("entries", "The entry " + key + " is chosen more than once."));
			}
			else if (entry == null) {
				errors.add(error("entries", "The entry " + key + " is not in the file."));
			}
			else if (!entry.choosable()) {
				errors.add(error("entries", "The entry " + key + " cannot be imported (" + entry.status() + ")."));
			}
		}
		for (String key : keys) {
			Entry entry = plan.entry(key);
			if (entry == null) {
				continue;
			}
			for (String needed : entry.requires()) {
				if (!keys.contains(needed)) {
					errors.add(error("entries", "The entry " + key + " needs " + needed + ", which is not chosen."));
				}
			}
		}
		if (!errors.isEmpty()) {
			throw MetamodelFileRejectedException.of(MetamodelFileRejectedException.Reason.INVALID_CHOICE, errors);
		}
		return keys;
	}

	private static PackageError error(String field, String message) {
		return new PackageError(null, field, "INVALID_CHOICE", message);
	}

	private static MetamodelFileRejectedException entryRejected(String key, String message) {
		return MetamodelFileRejectedException.of(MetamodelFileRejectedException.Reason.INVALID_ENTRY, "entries",
				"INVALID_ENTRY", "The entry " + key + " is rejected: " + message);
	}

	/** The writes of the own content of the file. */
	private final class Writes {

		final OeaPrincipal principal;

		final Instant now;

		final UUID batchId;

		final MetamodelFilePlan plan;

		final Set<String> keys;

		final Map<String, int[]> counts;

		final long person;

		final LocalDate today;

		final Map<UUID, String> metatypeActions = new LinkedHashMap<>();

		/** The metatypes whose base type or mappings were written, with the key of their entry. */
		final Map<UUID, String> written = new LinkedHashMap<>();

		Writes(OeaPrincipal principal, Instant now, UUID batchId, MetamodelFilePlan plan, Set<String> keys,
				Map<String, int[]> counts) {
			this.principal = principal;
			this.now = now;
			this.batchId = batchId;
			this.plan = plan;
			this.keys = keys;
			this.counts = counts;
			this.person = principal.personId();
			this.today = LocalDate.now(MetamodelFileImporter.this.clock);
		}

		<T> List<T> ops(String kind, Class<T> type) {
			List<T> result = new ArrayList<>();
			for (Entry entry : this.plan.entries()) {
				if (kind.equals(entry.kind()) && this.keys.contains(entry.key())) {
					result.add(type.cast(this.plan.operations().get(entry.key())));
				}
			}
			return result;
		}

		void count(String kind, boolean created) {
			this.counts.get(kind)[created ? 0 : 1]++;
		}

		void run() {
			List<LayerOp> layers = ops("architectureLayer", LayerOp.class);
			List<CategoryOp> categories = ops("propertyCategory", CategoryOp.class);
			List<PropertyOp> properties = ops("propertyDefinition", PropertyOp.class);
			List<MetatypeOp> metatypes = ops("metatype", MetatypeOp.class);
			// names are released first, so that renames and swaps meet no unique index
			release("architectureLayer", layers.stream().map(LayerOp::targetId).toList());
			release("propertyCategory", categories.stream().map(CategoryOp::targetId).toList());
			release("propertyDefinition", properties.stream().map(PropertyOp::targetId).toList());
			release("metatype", metatypes.stream().map(MetatypeOp::targetId).toList());
			release("viewpoint", ops("viewpoint", ViewpointOp.class).stream().map(ViewpointOp::targetId).toList());
			release("documentCollection",
					ops("documentCollection", CollectionOp.class).stream().map(CollectionOp::targetId).toList());
			List<LabelWrite> labels = new ArrayList<>();
			layers(layers, labels);
			categories(categories, labels);
			properties(properties, labels);
			metatypes(metatypes, labels);
			additions();
			mandatoryConnections();
			viewpoints();
			collections(labels);
			models();
			for (LabelsOp op : ops("packageLabels", LabelsOp.class)) {
				labels.addAll(op.writes());
				count("packageLabels", false);
			}
			labels(labels);
		}

		void release(String kind, List<UUID> ids) {
			List<UUID> existing = ids.stream().filter(Objects::nonNull).toList();
			if (!existing.isEmpty()) {
				MetamodelFileImporter.this.fileStore.releaseNames(kind, existing);
			}
		}

		void layers(List<LayerOp> layers, List<LabelWrite> labels) {
			for (LayerOp op : layers) {
				if (op.targetId() == null) {
					MetamodelFileImporter.this.fileStore.insertLayer(op.fileId(), op.name(), op.sortOrder(), this.person,
							this.now);
				}
				else {
					MetamodelFileImporter.this.fileStore.updateLayer(op.targetId(), op.name(), op.sortOrder(),
							this.person, this.now);
				}
				count("architectureLayer", op.targetId() == null);
				labels.addAll(op.labels());
			}
		}

		void categories(List<CategoryOp> categories, List<LabelWrite> labels) {
			for (CategoryOp op : categories) {
				if (op.targetId() == null) {
					MetamodelFileImporter.this.definitionStore.insertCategory(op.fileId(), op.name(), op.sortOrder(),
							op.description());
				}
				else {
					MetamodelFileImporter.this.definitionStore.updateCategory(op.targetId(), op.name(), op.sortOrder(),
							op.description());
					MetamodelFileImporter.this.versions.increment(MetamodelVersions.Element.CATEGORY, op.targetId());
				}
				count("propertyCategory", op.targetId() == null);
				labels.addAll(op.labels());
			}
		}

		void properties(List<PropertyOp> properties, List<LabelWrite> labels) {
			for (PropertyOp op : properties) {
				PropertyDefinitionStore.Fields fields = new PropertyDefinitionStore.Fields(op.name(), op.dataType(),
						op.categoryId(), op.maxLength(), op.minValue(), op.maxValue(), op.pattern());
				UUID id = (op.targetId() != null) ? op.targetId() : op.fileId();
				if (op.targetId() == null) {
					String column = StorageNames.forNewProperty(op.name(),
							MetamodelFileImporter.this.definitionStore::columnNameTaken);
					MetamodelFileImporter.this.definitionStore.insert(id, fields, column, this.person);
				}
				else {
					MetamodelFileImporter.this.definitionStore.update(id, fields);
					MetamodelFileImporter.this.versions.increment(MetamodelVersions.Element.PROPERTY_DEFINITION, id);
				}
				for (EnumWrite value : op.enumValues()) {
					if (value.exists()) {
						MetamodelFileImporter.this.fileStore.updateEnumValueOrder(value.id(), value.sortOrder());
					}
					else {
						MetamodelFileImporter.this.definitionStore.insertEnumValue(value.id(), id, value.text(),
								value.sortOrder());
					}
				}
				count("propertyDefinition", op.targetId() == null);
				labels.addAll(op.labels());
			}
		}

		void metatypes(List<MetatypeOp> metatypes, List<LabelWrite> labels) {
			// the unique mark of the composition moves: unmark first
			UUID marked = MetamodelFileImporter.this.composition.marked().orElse(null);
			for (MetatypeOp op : metatypes) {
				if (marked != null && marked.equals(op.targetId()) && !op.composition()) {
					MetamodelFileImporter.this.fileStore.setComposition(marked, false);
				}
			}
			for (MetatypeOp op : metatypes) {
				UUID id = (op.targetId() != null) ? op.targetId() : op.fileId();
				if (op.targetId() == null) {
					MetamodelFileImporter.this.metatypeStore.insert(id, PackageImporter.INSTANCE_CONFIGURATION,
							op.name(), op.abbreviation(), op.connection(), op.layerId(), op.sortOrder(), this.person,
							null, op.composition());
				}
				else {
					UUID base = MetamodelFileImporter.this.metatypeStore.stored(id).map((row) -> row.baseMetatypeId())
						.orElse(null);
					MetamodelFileImporter.this.metatypeStore.update(id, op.name(), op.abbreviation(), op.layerId(),
							op.sortOrder(), base, op.composition());
					MetamodelFileImporter.this.versions.increment(MetamodelVersions.Element.METATYPE, id);
				}
				this.metatypeActions.put(id, (op.targetId() == null) ? "created" : "updated");
				this.written.put(id, "metatype:" + op.fileId());
				count("metatype", op.targetId() == null);
				labels.addAll(op.labels());
			}
			for (MetatypeOp op : metatypes) {
				UUID id = (op.targetId() != null) ? op.targetId() : op.fileId();
				if (op.baseId() != null) {
					MetamodelFileImporter.this.metatypeStore.setBase(id, op.baseId());
				}
				MetamodelFileImporter.this.metatypeStore.setMentionableBeforeGoLive(id, op.mentionable());
				if (op.connection()) {
					MetamodelFileImporter.this.constraintStore.replace(id, op.sources(), op.targets());
				}
				mappings(id, op.mappings());
			}
		}

		void additions() {
			for (AdditionOp op : ops("packageAddition", AdditionOp.class)) {
				mappings(op.metatypeId(), op.mappings());
				MetamodelFileImporter.this.versions.increment(MetamodelVersions.Element.METATYPE, op.metatypeId());
				this.metatypeActions.putIfAbsent(op.metatypeId(), "updated");
				this.written.put(op.metatypeId(), "packageAddition:" + op.metatypeId());
				count("packageAddition", false);
			}
		}

		void mandatoryConnections() {
			for (MandatoryConnectionOp op : ops("mandatoryConnection", MandatoryConnectionOp.class)) {
				MetamodelFileImporter.this.mandatoryStore.insert(op.id(), op.metatypeId(), op.connectionMetatypeId(),
						op.direction(), op.otherMetatypeId(), this.person);
				MetamodelFileImporter.this.versions.increment(MetamodelVersions.Element.METATYPE, op.metatypeId());
				this.metatypeActions.putIfAbsent(op.metatypeId(), "updated");
				count("mandatoryConnection", true);
			}
		}

		void mappings(UUID metatypeId, List<MappingWrite> writes) {
			for (MappingWrite write : writes) {
				if (write.exists()) {
					MetamodelFileImporter.this.fileStore.updateMapping(write.id(), write.necessity(), write.sortOrder(),
							write.defaultValue(), write.defaultValue() != null);
				}
				else {
					Instant applied = write.validFrom().isAfter(this.today) ? null : this.now;
					MetamodelFileImporter.this.mappingStore.insert(write.id(), metatypeId, write.propertyId(),
							write.necessity(), write.validFrom(), write.sortOrder(), write.defaultValue(), this.person,
							applied);
				}
			}
		}

		void viewpoints() {
			for (ViewpointOp op : ops("viewpoint", ViewpointOp.class)) {
				if (op.targetId() == null) {
					if (!MetamodelFileImporter.this.viewpointStore.insert(op.fileId(), op.fields(), this.person,
							this.now)) {
						throw entryRejected("viewpoint:" + op.fileId(), "The name is taken.");
					}
				}
				else {
					MetamodelFileImporter.this.viewpointStore.update(op.targetId(), op.fields(), this.person, this.now);
				}
				count("viewpoint", op.targetId() == null);
			}
		}

		void collections(List<LabelWrite> labels) {
			DocumentCollectionStore store = MetamodelFileImporter.this.collectionStore;
			for (CollectionOp op : ops("documentCollection", CollectionOp.class)) {
				UUID id = (op.targetId() != null) ? op.targetId() : op.fileId();
				if (op.targetId() == null) {
					if (!store.insert(id, op.name(), op.description(), op.baseLocale(), this.person, this.now)) {
						throw entryRejected("documentCollection:" + op.fileId(), "The name is taken.");
					}
				}
				else {
					store.update(id, op.name(), op.description(), this.person, this.now);
					MetamodelFileImporter.this.fileStore.updateBaseLocale(id, op.baseLocale());
				}
				store.setArchived(id, op.archived(), this.person, this.now);
				store.assign(id, op.metatypeIds());
				// the unique position is deferred: it is checked when the transaction ends
				for (ChapterWrite chapter : op.chapters()) {
					if (chapter.exists()) {
						store.updateTemplate(chapter.templateId(), chapter.title(), chapter.prompt(), chapter.position());
					}
					else {
						store.insertTemplate(chapter.templateId(), id, chapter.chapterId(), chapter.title(),
								chapter.prompt(), chapter.position());
					}
				}
				for (LabelWrite label : op.translations()) {
					store.setLabel(label.entityType(), label.entityId(), label.locale(), label.field(), label.value(),
							this.now);
				}
				count("documentCollection", op.targetId() == null);
			}
		}

		void models() {
			for (ModelOp op : ops("organizationModel", ModelOp.class)) {
				model("organizationModel", () -> MetamodelFileImporter.this.organizationModels.setByImport(this.principal,
						(OrganizationModels.Parts) op.parts(), this.batchId));
			}
			for (ModelOp op : ops("lineageModel", ModelOp.class)) {
				model("lineageModel", () -> MetamodelFileImporter.this.lineageModels.setByImport(this.principal,
						(LineageModels.Parts) op.parts(), this.batchId));
			}
			for (ModelOp op : ops("continuumModel", ModelOp.class)) {
				model("continuumModel", () -> MetamodelFileImporter.this.continuumModels.setByImport(this.principal,
						(ContinuumModels.Parts) op.parts(), this.batchId));
			}
		}

		/** Sets a model; parts that violate a rule of the model reject the entry. */
		void model(String kind, Runnable write) {
			try {
				write.run();
			}
			catch (MetamodelChangeException ex) {
				throw entryRejected(kind, ex.getMessage());
			}
			changed(kind);
		}

		/** A model entry counts as created while no part of the model was set, otherwise as updated. */
		void changed(String kind) {
			count(kind, "new".equals(this.plan.entry(kind).status()));
		}

		void labels(List<LabelWrite> labels) {
			for (LabelWrite label : labels) {
				if (DocumentCollectionStore.COLLECTION_LABELS.equals(label.entityType())
						|| DocumentCollectionStore.CHAPTER_LABELS.equals(label.entityType())) {
					continue;
				}
				MetamodelFileImporter.this.labelStore.upsertOrganization(label.entityType(), label.entityId(),
						label.locale(), label.field(), label.value(), this.now);
			}
		}

	}

}
