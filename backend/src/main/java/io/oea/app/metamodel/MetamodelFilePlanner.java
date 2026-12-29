package io.oea.app.metamodel;

import io.oea.app.diagram.Diagrams;
import io.oea.app.metamodel.MetamodelExporter.Addition;
import io.oea.app.metamodel.MetamodelExporter.Category;
import io.oea.app.metamodel.MetamodelExporter.Chapter;
import io.oea.app.metamodel.MetamodelExporter.CollectionTranslation;
import io.oea.app.metamodel.MetamodelExporter.DocumentCollection;
import io.oea.app.metamodel.MetamodelExporter.EnumValue;
import io.oea.app.metamodel.MetamodelExporter.Export;
import io.oea.app.metamodel.MetamodelExporter.Layer;
import io.oea.app.metamodel.MetamodelExporter.Mapping;
import io.oea.app.metamodel.MetamodelExporter.Metatype;
import io.oea.app.metamodel.MetamodelExporter.Origin;
import io.oea.app.metamodel.MetamodelExporter.PackageRef;
import io.oea.app.metamodel.MetamodelExporter.Property;
import io.oea.app.metamodel.MetamodelExporter.Viewpoint;
import io.oea.app.metamodel.MetamodelFilePlan.Entry;
import io.oea.app.metamodel.MetamodelFilePlan.Losses;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.PermissionResolver;
import io.oea.core.entity.PropertyValueStore;
import io.oea.core.metamodel.ArchitectureLayerStore;
import io.oea.core.metamodel.MetamodelFileStore;
import io.oea.core.metamodel.PackageImportStore;
import io.oea.core.metamodel.PropertyMappingStore;
import io.oea.core.metamodel.ViewpointStore;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Optional;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Compares a metamodel file with the instance and plans its import (change us-033-metamodel-file-import, design D2 to
 * D6): every own element, addition, model assignment and package becomes an entry with its status, the reason it is not
 * importable, the fields an overwrite changes and the entries it needs. The plan of the preview and the plan of the
 * import are made by the same code, so that the numbers agree. The planner writes nothing and writes no audit event.
 */
@Component
public class MetamodelFilePlanner {

	/** The most entries a file has (design D1). */
	public static final int MAXIMUM_ENTRIES = 10_000;

	private static final String ORGANIZATION = "organization";

	private static final String IMPORTED = "imported";

	private static final String BUILT_IN = "built-in";

	private static final Set<String> DATA_TYPES = PropertyDefinitions.DATA_TYPES;

	private final MetamodelExporter exporter;

	private final PackageImportStore imports;

	private final MetamodelFileStore fileStore;

	private final PackageImporter packageImporter;

	private final PermissionResolver permissions;

	private final PropertyValueStore values;

	private final Diagrams diagrams;

	private final ArchitectureLayerStore layerStore;

	private final ReimportPolicies policies;

	private final NotationCatalog catalog;

	private final MetamodelEffects effects;

	private final OrganizationModels organizationModels;

	private final LineageModels lineageModels;

	private final ContinuumModels continuumModels;

	private final io.oea.core.metamodel.MetatypeStore metatypeStore;

	private final io.oea.core.metamodel.DocumentCollectionStore collectionStore;

	MetamodelFilePlanner(MetamodelExporter exporter, PackageImportStore imports, MetamodelFileStore fileStore,
			PackageImporter packageImporter, PermissionResolver permissions, PropertyValueStore values,
			Diagrams diagrams, ArchitectureLayerStore layerStore, ReimportPolicies policies, NotationCatalog catalog,
			MetamodelEffects effects, OrganizationModels organizationModels, LineageModels lineageModels,
			ContinuumModels continuumModels, io.oea.core.metamodel.MetatypeStore metatypeStore,
			io.oea.core.metamodel.DocumentCollectionStore collectionStore) {
		this.collectionStore = collectionStore;
		this.exporter = exporter;
		this.imports = imports;
		this.fileStore = fileStore;
		this.packageImporter = packageImporter;
		this.permissions = permissions;
		this.values = values;
		this.diagrams = diagrams;
		this.layerStore = layerStore;
		this.policies = policies;
		this.catalog = catalog;
		this.effects = effects;
		this.organizationModels = organizationModels;
		this.lineageModels = lineageModels;
		this.continuumModels = continuumModels;
		this.metatypeStore = metatypeStore;
	}

	// ── what the import writes per entry ──────────────────────────────────────

	/** A label of the organization to set. */
	record LabelWrite(String entityType, UUID entityId, String locale, String field, String value) {
	}

	record LayerOp(UUID fileId, UUID targetId, String name, int sortOrder, List<LabelWrite> labels) {
	}

	record CategoryOp(UUID fileId, UUID targetId, String name, String description, int sortOrder,
			List<LabelWrite> labels) {
	}

	/** An enumeration value; {@code exists} when the instance has it already. */
	record EnumWrite(UUID id, boolean exists, String text, int sortOrder) {
	}

	record PropertyOp(UUID fileId, UUID targetId, String name, String dataType, UUID categoryId, Integer maxLength,
			BigDecimal minValue, BigDecimal maxValue, String pattern, List<EnumWrite> enumValues,
			List<LabelWrite> labels) {
	}

	/** An entry of the mappings; {@code exists} when the metatype has an entry for the property and date. */
	record MappingWrite(UUID id, boolean exists, UUID propertyId, String necessity, LocalDate validFrom, int sortOrder,
			PropertyMappingStore.DefaultValue defaultValue) {
	}

	record MetatypeOp(UUID fileId, UUID targetId, String name, String abbreviation, boolean connection, UUID layerId,
			UUID baseId, int sortOrder, boolean composition, boolean mentionable, List<UUID> sources,
			List<UUID> targets, List<MappingWrite> mappings, List<LabelWrite> labels) {
	}

	record AdditionOp(UUID metatypeId, List<MappingWrite> mappings) {
	}

	record ViewpointOp(UUID fileId, UUID targetId, ViewpointStore.Fields fields) {
	}

	record ChapterWrite(UUID templateId, boolean exists, String chapterId, String title, String prompt, int position) {
	}

	record CollectionOp(UUID fileId, UUID targetId, String name, String description, String baseLocale,
			boolean archived, List<UUID> metatypeIds, List<ChapterWrite> chapters, List<LabelWrite> translations) {
	}

	record ModelOp(Object parts) {
	}

	record LabelsOp(List<LabelWrite> writes) {
	}

	record PackageOp(PackageDefinition definition) {
	}

	// ── the plan ──────────────────────────────────────────────────────────────

	/**
	 * Plans the import of the file against the current state of the instance. Called in a read-only transaction by the
	 * preview and under the lock of the metamodel by the import.
	 *
	 * @throws MetamodelFileRejectedException for a file with more than {@value #MAXIMUM_ENTRIES} entries
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public MetamodelFilePlan plan(OeaPrincipal principal, MetamodelFile file) {
		Run run = new Run(principal, file);
		run.plan();
		return run.result();
	}

	/** A mutable entry while the plan is made. */
	private static final class E {

		String key;

		String kind;

		UUID id;

		String name;

		String status = "new";

		String reason;

		String message;

		final Set<String> changed = new LinkedHashSet<>();

		final Set<String> requires = new TreeSet<>();

		boolean selected;

		String version;

		String installedVersion;

		Losses losses;

		UUID matchId;

		String matchVersion;

		/** What the instance holds of the entry now: another edit after the preview changes the fingerprint. */
		final StringBuilder state = new StringBuilder();

		Object operation;

		/** An entry that is blocked takes no operation. */
		void block(String reason, String message) {
			if (this.reason == null) {
				this.status = "blocked";
				this.reason = reason;
				this.message = message;
			}
		}

		boolean blocked() {
			return "blocked".equals(this.status);
		}

		boolean choosable() {
			return "new".equals(this.status) || "changed".equals(this.status);
		}

	}

	/** A reference of an entry to an element of the file, resolved against the instance. */
	private record Ref(UUID id, String requires, String missing) {

		static Ref target(UUID id) {
			return new Ref(id, null, null);
		}

		static Ref entry(UUID id, String key) {
			return new Ref(id, key, null);
		}

		static Ref missing(String message) {
			return new Ref(null, null, message);
		}

	}

	/** The match of an element of the file with the instance. */
	private record Match<F, T>(F file, T target, String reason, String message) {
	}

	private final class Run {

		final OeaPrincipal principal;

		final MetamodelFile file;

		final Export f;

		final Export t;

		final boolean viewpointManage;

		final List<E> entries = new ArrayList<>();

		final Map<String, E> byKey = new LinkedHashMap<>();

		final Map<UUID, String> ownKey = new HashMap<>();

		/** File ID to ID in the instance, for the matched own elements. */
		final Map<UUID, UUID> matched = new HashMap<>();

		/** The new own elements, which keep their ID. */
		final Set<UUID> created = new HashSet<>();

		final Map<UUID, Origin> fileOrigins = new HashMap<>();

		final Map<UUID, Origin> targetOrigins = new HashMap<>();

		final Map<UUID, UUID> fileEnumProperty = new HashMap<>();

		final Map<UUID, Metatype> fileMetatype = new HashMap<>();

		final Map<UUID, Metatype> targetMetatype = new HashMap<>();

		final Map<UUID, Property> targetProperty = new HashMap<>();

		final Map<UUID, Property> fileProperty = new HashMap<>();

		final Map<UUID, UUID> targetEnumProperty = new HashMap<>();

		final Set<UUID> targetIds = new HashSet<>();

		final Map<String, Long> versions;

		final Map<String, String> installed;

		final Map<String, PackageRef> filePackages = new LinkedHashMap<>();

		final Map<UUID, UUID> enumTranslation = new HashMap<>();

		final Map<UUID, UUID> mergedBases = new HashMap<>();

		final Set<UUID> retiredIds = new HashSet<>();

		final Set<String> retiredNames = new HashSet<>();

		final Set<UUID> extensionIds = new HashSet<>();

		final Set<String> extensionNames = new HashSet<>();

		final Map<UUID, Set<UUID>> mergedProperties = new HashMap<>();

		final List<LabelEntry> fileLabels = new ArrayList<>();

		Run(OeaPrincipal principal, MetamodelFile file) {
			this.principal = principal;
			this.file = file;
			this.f = file.export();
			this.t = MetamodelFilePlanner.this.exporter.snapshot();
			this.viewpointManage = MetamodelFilePlanner.this.permissions.permissions(principal)
				.contains("viewpoint:manage");
			this.versions = MetamodelFilePlanner.this.fileStore.versions();
			this.installed = MetamodelFilePlanner.this.imports.importedVersions();
		}

		// ── indices ───────────────────────────────────────────────────────────

		void index() {
			for (Layer layer : this.t.layers()) {
				this.targetOrigins.put(layer.id(), layer.origin());
				this.targetIds.add(layer.id());
			}
			for (Category category : this.t.categories()) {
				this.targetOrigins.put(category.id(), category.origin());
				this.targetIds.add(category.id());
			}
			for (Property property : this.t.properties()) {
				this.targetOrigins.put(property.id(), property.origin());
				this.targetIds.add(property.id());
				this.targetProperty.put(property.id(), property);
				for (EnumValue value : property.enumValues()) {
					this.targetIds.add(value.id());
					this.targetEnumProperty.put(value.id(), property.id());
					this.targetOrigins.put(value.id(), property.origin());
				}
			}
			for (Metatype metatype : this.t.metatypes()) {
				this.targetOrigins.put(metatype.id(), metatype.origin());
				this.targetIds.add(metatype.id());
				this.targetMetatype.put(metatype.id(), metatype);
			}
			for (Viewpoint viewpoint : this.t.viewpoints()) {
				this.targetIds.add(viewpoint.id());
			}
			for (MetamodelFileStore.Named retired : MetamodelFilePlanner.this.fileStore.retiredProperties()) {
				this.retiredIds.add(retired.id());
				this.retiredNames.add(lower(retired.name()));
			}
			for (MetamodelFileStore.Named extension : MetamodelFilePlanner.this.fileStore.extensionMetatypes()) {
				this.extensionIds.add(extension.id());
				this.extensionNames.add(lower(extension.name()));
			}
			if (this.f == null) {
				return;
			}
			for (PackageRef ref : this.f.packages()) {
				this.filePackages.put(ref.packageId(), ref);
			}
			for (Layer layer : this.f.layers()) {
				this.fileOrigins.put(layer.id(), layer.origin());
			}
			for (Category category : this.f.categories()) {
				this.fileOrigins.put(category.id(), category.origin());
			}
			for (Property property : this.f.properties()) {
				this.fileOrigins.put(property.id(), property.origin());
				this.fileProperty.put(property.id(), property);
				for (EnumValue value : property.enumValues()) {
					this.fileEnumProperty.put(value.id(), property.id());
					this.fileOrigins.put(value.id(), property.origin());
				}
			}
			for (Metatype metatype : this.f.metatypes()) {
				this.fileOrigins.put(metatype.id(), metatype.origin());
				this.fileMetatype.put(metatype.id(), metatype);
			}
			labelsOf(this.f.organizationLabels());
		}

		/** A label of the organization in the file: locale, element and text. */
		record LabelEntry(String locale, LabelKey key, String text) {
		}

		void labelsOf(Map<String, Map<String, String>> bundles) {
			if (bundles == null) {
				return;
			}
			bundles.forEach((locale, bundle) -> bundle.forEach((key, text) -> LabelKey.parse(key)
				.ifPresent((parsed) -> this.fileLabels.add(new LabelEntry(locale, parsed, text)))));
		}

		// ── the plan ──────────────────────────────────────────────────────────

		void plan() {
			if (this.f != null) {
				uniqueIds();
			}
			index();
			if (MetamodelFile.PACKAGE.equals(this.file.kind())) {
				packageFile();
			}
			else {
				if (this.f.content().equals(MetamodelExporter.ALL)) {
					packages();
				}
				ownContent();
			}
			if (this.entries.size() > MAXIMUM_ENTRIES) {
				throw MetamodelFileRejectedException.of(MetamodelFileRejectedException.Reason.INVALID_FILE, "/",
						"TOO_MANY_ENTRIES", "The file has more than " + MAXIMUM_ENTRIES + " entries.");
			}
			propagateBlocks();
			finish();
		}

		/** Every element, addition and package occurs once in the file; an export never repeats one. */
		void uniqueIds() {
			unique("architectureLayers", this.f.layers(), Layer::id);
			unique("propertyCategories", this.f.categories(), Category::id);
			unique("propertyDefinitions", this.f.properties(), Property::id);
			unique("propertyDefinitions/enumValues",
					this.f.properties().stream().flatMap((property) -> property.enumValues().stream()).toList(),
					EnumValue::id);
			unique("metatypes", this.f.metatypes(), Metatype::id);
			unique("metatypes/propertyMappings",
					java.util.stream.Stream
						.concat(this.f.metatypes().stream().flatMap((metatype) -> metatype.mappings().stream()),
								this.f.additions().stream().flatMap((addition) -> addition.mappings().stream()))
						.toList(),
					Mapping::id);
			unique("viewpoints", this.f.viewpoints(), Viewpoint::id);
			unique("documentCollections", this.f.documentCollections(), DocumentCollection::id);
			unique("packageAdditions", this.f.additions(), Addition::metatypeId);
			unique("packages", this.f.packages(), PackageRef::packageId);
		}

		private <F> void unique(String list, List<F> elements, Function<F, Object> id) {
			Set<Object> seen = new HashSet<>();
			for (F element : elements) {
				if (!seen.add(id.apply(element))) {
					throw MetamodelFileRejectedException.of(MetamodelFileRejectedException.Reason.INVALID_FILE,
							"/" + list, "DUPLICATE_ID", "The ID " + id.apply(element) + " occurs twice in " + list + ".");
				}
			}
		}

		void add(E entry) {
			this.entries.add(entry);
			this.byKey.put(entry.key, entry);
		}

		E entry(String kind, String key, UUID id, String name) {
			E entry = new E();
			entry.kind = kind;
			entry.key = key;
			entry.id = id;
			entry.name = name;
			return entry;
		}

		// ── references ────────────────────────────────────────────────────────

		/** The ID of the element in the instance after the import, or what is missing. */
		Ref ref(UUID fileId) {
			if (fileId == null) {
				return Ref.target(null);
			}
			String own = this.ownKey.get(fileId);
			if (own != null) {
				UUID matchedId = this.matched.get(fileId);
				if (matchedId != null) {
					return Ref.target(matchedId);
				}
				return Ref.entry(fileId, own);
			}
			UUID translated = this.enumTranslation.get(fileId);
			if (translated != null) {
				UUID property = this.fileEnumProperty.get(fileId);
				String key = (property != null) ? this.ownKey.get(property) : null;
				return (key != null && this.created.contains(property)) ? Ref.entry(translated, key)
						: Ref.target(translated);
			}
			Origin origin = this.fileOrigins.get(fileId);
			if (origin != null && IMPORTED.equals(origin.scope())) {
				if (this.targetIds.contains(fileId)) {
					return Ref.target(fileId);
				}
				if (this.byKey.containsKey("package:" + origin.packageId())) {
					return Ref.entry(fileId, "package:" + origin.packageId());
				}
				PackageRef ref = this.filePackages.get(origin.packageId());
				return Ref.missing("The package " + origin.packageId()
						+ ((ref != null) ? " " + ref.version() : "") + " is not in the instance.");
			}
			if (this.targetIds.contains(fileId)) {
				return Ref.target(fileId);
			}
			return Ref.missing("The element " + fileId + " is neither in the instance nor in the file." + lackingPackages());
		}

		/** The packages the file refers to and the instance lacks or has in another version; a file of own content names no owner of an ID. */
		String lackingPackages() {
			List<String> lacking = this.filePackages.values()
				.stream()
				.filter((ref) -> !ref.version().equals(this.installed.get(ref.packageId())))
				.map((ref) -> ref.packageId() + " " + ref.version())
				.toList();
			return lacking.isEmpty() ? "" : " The file refers to packages the instance does not have in this version: "
					+ String.join(", ", lacking) + ".";
		}

		/** Resolves the reference for the entry: records what it needs or blocks it. */
		UUID use(E entry, UUID fileId) {
			Ref ref = ref(fileId);
			if (ref.missing() != null) {
				entry.block("missing-reference", ref.missing());
				return fileId;
			}
			if (ref.requires() != null && !ref.requires().equals(entry.key)) {
				entry.requires.add(ref.requires());
			}
			return ref.id();
		}

		// ── matching ──────────────────────────────────────────────────────────

		/** Matches the own elements of the file with those of the instance by ID, then by name. */
		<F, T> Map<UUID, Match<F, T>> match(List<F> all, List<F> own, Function<F, UUID> fileId, Function<F, String> fileName,
				List<T> targets, Function<T, UUID> targetId, Function<T, String> targetName,
				Function<T, String> targetScope, Function<F, String[]> blocker, Map<UUID, Set<UUID>> dependencies) {
			Map<String, Integer> nameCounts = new HashMap<>();
			all.forEach((element) -> nameCounts.merge(lower(fileName.apply(element)), 1, Integer::sum));
			Map<UUID, T> byId = new HashMap<>();
			Map<String, T> byName = new HashMap<>();
			for (T target : targets) {
				byId.put(targetId.apply(target), target);
				byName.put(lower(targetName.apply(target)), target);
			}
			Set<UUID> claimed = new HashSet<>();
			for (F element : own) {
				T hit = byId.get(fileId.apply(element));
				if (hit != null) {
					claimed.add(targetId.apply(hit));
				}
			}
			Map<UUID, T> matchedTarget = new HashMap<>();
			Set<UUID> renamed = new HashSet<>();
			for (F element : own) {
				T hit = byId.get(fileId.apply(element));
				if (hit == null) {
					T named = byName.get(lower(fileName.apply(element)));
					if (named != null && !claimed.contains(targetId.apply(named))) {
						hit = named;
					}
				}
				if (hit != null) {
					matchedTarget.put(fileId.apply(element), hit);
					if (!lower(fileName.apply(element)).equals(lower(targetName.apply(hit)))) {
						renamed.add(targetId.apply(hit));
					}
				}
			}
			Map<UUID, F> byMatched = new HashMap<>();
			for (F element : own) {
				T hit = matchedTarget.get(fileId.apply(element));
				if (hit != null) {
					byMatched.put(targetId.apply(hit), element);
				}
			}
			Map<UUID, Match<F, T>> result = new LinkedHashMap<>();
			for (F element : own) {
				T target = matchedTarget.get(fileId.apply(element));
				String reason = null;
				String message = null;
				if (target != null) {
					String scope = targetScope.apply(target);
					if (BUILT_IN.equals(scope)) {
						reason = "built-in";
						message = "'" + targetName.apply(target) + "' is a built-in element.";
					}
					else if (IMPORTED.equals(scope)) {
						reason = "other-package";
						message = "'" + targetName.apply(target) + "' belongs to an installed package.";
					}
				}
				else {
					String[] blocked = blocker.apply(element);
					if (blocked != null) {
						reason = blocked[0];
						message = blocked[1];
					}
				}
				if (reason == null && nameCounts.get(lower(fileName.apply(element))) > 1) {
					reason = "name-taken";
					message = "The name '" + fileName.apply(element) + "' occurs twice in the file.";
				}
				T holder = byName.get(lower(fileName.apply(element)));
				if (reason == null && holder != null && holder != target) {
					F other = byMatched.get(targetId.apply(holder));
					if (other != null && other != element && renamed.contains(targetId.apply(holder))) {
						dependencies.computeIfAbsent(fileId.apply(element), (key) -> new HashSet<>())
							.add(fileId.apply(other));
					}
					else if (BUILT_IN.equals(targetScope.apply(holder)) && target == null) {
						reason = "built-in";
						message = "The name '" + fileName.apply(element) + "' belongs to a built-in element.";
					}
					else if (IMPORTED.equals(targetScope.apply(holder)) && target == null) {
						reason = "other-package";
						message = "The name '" + fileName.apply(element) + "' belongs to an installed package.";
					}
					else {
						reason = "name-taken";
						message = "The name '" + fileName.apply(element) + "' is taken by another element.";
					}
				}
				result.put(fileId.apply(element), new Match<>(element, target, reason, message));
			}
			return result;
		}

		/** Records the matches: IDs, version, and the requirement of elements that swap names. */
		<F, T> void register(Map<UUID, Match<F, T>> matches, Function<T, UUID> targetId, String kind) {
			matches.forEach((fileId, match) -> {
				this.ownKey.put(fileId, kind + ":" + fileId);
				if (match.target() != null && match.reason() == null) {
					this.matched.put(fileId, targetId.apply(match.target()));
				}
				else if (match.target() == null && match.reason() == null) {
					this.created.add(fileId);
				}
			});
		}

		// ── own content ───────────────────────────────────────────────────────

		final Map<UUID, Set<UUID>> dependencies = new HashMap<>();

		void ownContent() {
			Map<UUID, Match<Layer, Layer>> layers = match(this.f.layers(), own(this.f.layers(), (l) -> l.origin()), Layer::id,
					Layer::name, this.t.layers(), Layer::id, Layer::name, (l) -> l.origin().scope(), (l) -> null,
					this.dependencies);
			Map<UUID, Match<Category, Category>> categories = match(this.f.categories(), own(this.f.categories(), (c) -> c.origin()),
					Category::id, Category::name, this.t.categories(), Category::id, Category::name,
					(c) -> c.origin().scope(), (c) -> null, this.dependencies);
			Map<UUID, Match<Property, Property>> properties = match(this.f.properties(), own(this.f.properties(), (p) -> p.origin()),
					Property::id, Property::name, this.t.properties(), Property::id, Property::name,
					(p) -> p.origin().scope(), this::propertyBlocker, this.dependencies);
			Map<UUID, Match<Metatype, Metatype>> metatypes = match(this.f.metatypes(), own(this.f.metatypes(), (m) -> m.origin()),
					Metatype::id, Metatype::name, this.t.metatypes(), Metatype::id, Metatype::name,
					(m) -> m.origin().scope(), this::metatypeBlocker, this.dependencies);
			Map<UUID, Match<Viewpoint, Viewpoint>> viewpoints = match(this.f.viewpoints(), own(this.f.viewpoints(), (v) -> v.origin()),
					Viewpoint::id, Viewpoint::name, this.t.viewpoints(), Viewpoint::id, Viewpoint::name,
					(v) -> v.origin().scope(), (v) -> null, this.dependencies);
			Map<UUID, Match<DocumentCollection, DocumentCollection>> collections = match(this.f.documentCollections(), this.f.documentCollections(),
					DocumentCollection::id, DocumentCollection::name, this.t.documentCollections(),
					DocumentCollection::id, DocumentCollection::name, (c) -> ORGANIZATION, (c) -> null,
					this.dependencies);
			register(layers, Layer::id, "architectureLayer");
			register(categories, Category::id, "propertyCategory");
			register(properties, Property::id, "propertyDefinition");
			register(metatypes, Metatype::id, "metatype");
			register(viewpoints, Viewpoint::id, "viewpoint");
			register(collections, DocumentCollection::id, "documentCollection");
			for (Property property : this.f.properties()) {
				if (ORGANIZATION.equals(property.origin().scope())) {
					enumValues(property, properties.get(property.id()));
				}
			}
			for (Metatype metatype : this.f.metatypes()) {
				if (ORGANIZATION.equals(metatype.origin().scope())) {
					this.mergedBases.put(this.matched.getOrDefault(metatype.id(), metatype.id()),
							(metatype.baseId() != null) ? translated(metatype.baseId()) : targetBase(metatype));
				}
			}
			layers(layers);
			categories(categories);
			properties(properties);
			metatypes(metatypes);
			additions();
			viewpoints(viewpoints);
			collections(collections);
			models();
			packageLabels();
			swaps();
		}

		<T> List<T> own(List<T> elements, Function<T, Origin> origin) {
			return elements.stream().filter((element) -> ORGANIZATION.equals(origin.apply(element).scope())).toList();
		}

		String[] propertyBlocker(Property property) {
			if (this.retiredIds.contains(property.id()) || this.retiredNames.contains(lower(property.name()))) {
				return new String[] { "retired", "The property definition '" + property.name() + "' was deleted and is retired." };
			}
			return null;
		}

		String[] metatypeBlocker(Metatype metatype) {
			if (this.extensionIds.contains(metatype.id()) || this.extensionNames.contains(lower(metatype.name()))) {
				return new String[] { "extension", "The metatype '" + metatype.name() + "' belongs to a solution extension." };
			}
			return null;
		}

		/** The ID in the instance of an element the file refers to; before the entries are known. */
		UUID translated(UUID fileId) {
			UUID matchedId = this.matched.get(fileId);
			return (matchedId != null) ? matchedId : fileId;
		}

		UUID targetBase(Metatype metatype) {
			Metatype target = (this.matched.get(metatype.id()) != null) ? this.targetMetatype.get(this.matched.get(metatype.id()))
					: null;
			return (target != null) ? target.baseId() : null;
		}

		/** The enumeration values of an own property: matched by text; a value with a taken ID gets a new one. */
		void enumValues(Property property, Match<Property, Property> match) {
			if (match == null) {
				return;
			}
			Property target = (match.reason() == null) ? match.target() : null;
			Map<String, EnumValue> byText = new HashMap<>();
			if (target != null) {
				target.enumValues().forEach((value) -> byText.put(value.value(), value));
			}
			Set<UUID> candidates = new HashSet<>();
			property.enumValues().forEach((value) -> candidates.add(value.id()));
			Set<UUID> taken = MetamodelFilePlanner.this.fileStore.existing(MetamodelFileStore.Table.ENUM_VALUES,
					candidates);
			for (EnumValue value : property.enumValues()) {
				EnumValue existing = byText.get(value.value());
				if (existing != null) {
					this.enumTranslation.put(value.id(), existing.id());
				}
				else if (taken.contains(value.id())) {
					this.enumTranslation.put(value.id(), UUID.randomUUID());
				}
				else {
					this.enumTranslation.put(value.id(), value.id());
				}
			}
		}

		// ── comparison helpers ────────────────────────────────────────────────

		void version(E entry, String kind, UUID targetId, Object target) {
			entry.matchId = targetId;
			entry.state.append(target);
			Long version = (targetId != null) ? this.versions.get(kind + ":" + targetId) : null;
			entry.matchVersion = (version != null) ? version.toString() : null;
		}

		void diff(E entry, String field, Object before, Object after) {
			if (!Objects.equals(before, after)) {
				entry.changed.add(field);
			}
		}

		/** Sets new, changed or unchanged for a matched element. */
		void classify(E entry, boolean matchedElement) {
			if (entry.blocked()) {
				return;
			}
			if (!matchedElement) {
				entry.status = "new";
			}
			else {
				entry.status = entry.changed.isEmpty() ? "unchanged" : "changed";
			}
		}

		/** The labels of the organization the file has for the elements, translated to the IDs of the instance. */
		List<LabelWrite> labelsFor(Collection<UUID> elementIds, Function<UUID, UUID> translate) {
			List<LabelWrite> writes = new ArrayList<>();
			for (LabelEntry label : this.fileLabels) {
				if (elementIds.contains(label.key().id())) {
					UUID id = translate.apply(label.key().id());
					writes.add(new LabelWrite(label.key().element().column(), id, label.locale(),
							label.key().element().field(), label.text()));
				}
			}
			return writes;
		}

		boolean labelsDiffer(E entry, List<LabelWrite> writes) {
			boolean differ = false;
			for (LabelWrite write : writes) {
				Map<String, String> bundle = this.t.organizationLabels().get(write.locale());
				String key = new LabelKey(LabelKey.Element.ofColumn(write.entityType()), write.entityId()).toString();
				String current = (bundle != null) ? bundle.get(key) : null;
				entry.state.append('|').append(current);
				differ |= !Objects.equals(current, write.value());
			}
			return differ;
		}

		// ── layers ────────────────────────────────────────────────────────────

		void layers(Map<UUID, Match<Layer, Layer>> matches) {
			layersImported(matches);
			int count = this.t.layers().size();
			for (E entry : this.entries) {
				if ("architectureLayer".equals(entry.kind) && "new".equals(entry.status) && ++count > ArchitectureLayers.MAXIMUM_LAYERS) {
					entry.block("invalid", "An instance has at most " + ArchitectureLayers.MAXIMUM_LAYERS
							+ " architecture layers.");
				}
			}
		}

		void layersImported(Map<UUID, Match<Layer, Layer>> matches) {
			for (Match<Layer, Layer> match : matches.values()) {
				Layer file = match.file();
				E entry = entry("architectureLayer", "architectureLayer:" + file.id(), file.id(), file.name());
				entry.requires.addAll(dependencyKeys(file.id()));
				add(entry);
				if (match.reason() != null) {
					entry.block(match.reason(), match.message());
					continue;
				}
				Layer target = match.target();
				UUID targetId = (target != null) ? target.id() : file.id();
				version(entry, "architectureLayer", (target != null) ? target.id() : null, target);
				List<LabelWrite> labels = labelsFor(Set.of(file.id()), this::translated);
				if (target != null) {
					diff(entry, "name", target.name(), file.name().strip());
					diff(entry, "sortOrder", target.sortOrder(), file.sortOrder());
				}
				if (labelsDiffer(entry, labels)) {
					entry.changed.add("labels");
				}
				entry.operation = new LayerOp(file.id(), (target != null) ? target.id() : null, file.name().strip(),
						file.sortOrder(), labels);
				classify(entry, target != null);
			}
		}

		Set<String> dependencyKeys(UUID fileId) {
			Set<String> keys = new TreeSet<>();
			for (UUID other : this.dependencies.getOrDefault(fileId, Set.of())) {
				String key = this.ownKey.get(other);
				if (key != null) {
					keys.add(key);
				}
			}
			return keys;
		}

		// ── categories ────────────────────────────────────────────────────────

		void categories(Map<UUID, Match<Category, Category>> matches) {
			for (Match<Category, Category> match : matches.values()) {
				Category file = match.file();
				E entry = entry("propertyCategory", "propertyCategory:" + file.id(), file.id(), file.name());
				entry.requires.addAll(dependencyKeys(file.id()));
				add(entry);
				if (match.reason() != null) {
					entry.block(match.reason(), match.message());
					continue;
				}
				Category target = match.target();
				version(entry, "propertyCategory", (target != null) ? target.id() : null, target);
				String description = (file.description() != null) ? file.description()
						: (target != null) ? target.description() : null;
				List<LabelWrite> labels = labelsFor(Set.of(file.id()), this::translated);
				if (target != null) {
					diff(entry, "name", target.name(), file.name().strip());
					diff(entry, "description", target.description(), description);
					diff(entry, "sortOrder", target.sortOrder(), file.sortOrder());
				}
				if (labelsDiffer(entry, labels)) {
					entry.changed.add("labels");
				}
				entry.operation = new CategoryOp(file.id(), (target != null) ? target.id() : null, file.name().strip(),
						description, file.sortOrder(), labels);
				classify(entry, target != null);
			}
		}

		// ── property definitions ──────────────────────────────────────────────

		void properties(Map<UUID, Match<Property, Property>> matches) {
			for (Match<Property, Property> match : matches.values()) {
				Property file = match.file();
				E entry = entry("propertyDefinition", "propertyDefinition:" + file.id(), file.id(), file.name());
				entry.requires.addAll(dependencyKeys(file.id()));
				add(entry);
				if (match.reason() != null) {
					entry.block(match.reason(), match.message());
					continue;
				}
				Property target = match.target();
				version(entry, "propertyDefinition", (target != null) ? target.id() : null, target);
				String dataType = file.dataType();
				if (!DATA_TYPES.contains(dataType)) {
					entry.block("invalid", "Reference properties are not supported for own content.");
					continue;
				}
				UUID category = (file.categoryId() != null) ? use(entry, file.categoryId())
						: (target != null) ? target.categoryId() : null;
				Integer maxLength = (file.maxLength() != null) ? file.maxLength()
						: (target != null) ? target.maxLength() : null;
				BigDecimal min = (file.minValue() != null) ? file.minValue() : (target != null) ? target.minValue() : null;
				BigDecimal max = (file.maxValue() != null) ? file.maxValue() : (target != null) ? target.maxValue() : null;
				String pattern = (file.pattern() != null) ? file.pattern() : (target != null) ? target.pattern() : null;
				String problem = propertyProblem(file.name().strip(), dataType, maxLength, min, max, pattern,
						file.enumValues());
				if (problem != null) {
					entry.block("invalid", problem);
					continue;
				}
				if (target != null && !target.dataType().equals(dataType)) {
					if ("enum".equals(target.dataType())) {
						entry.block("would-delete",
								"The data type changes away from enum, which deletes its values. Change it on the screen.");
						continue;
					}
					if (MetamodelFilePlanner.this.values.hasValues(target.id(), true)) {
						entry.block("data-type-in-use", "The data type cannot change while entity values exist.");
						continue;
					}
				}
				List<EnumWrite> enums = new ArrayList<>();
				Set<String> texts = new HashSet<>();
				Map<String, EnumValue> existing = new HashMap<>();
				if (target != null) {
					target.enumValues().forEach((value) -> existing.put(value.value(), value));
				}
				for (EnumValue value : file.enumValues()) {
					EnumValue found = existing.get(value.value());
					UUID id = this.enumTranslation.getOrDefault(value.id(), value.id());
					enums.add(new EnumWrite(id, found != null, value.value(), value.sortOrder()));
					texts.add(value.value());
					if (found == null) {
						entry.changed.add("enumValues");
					}
					else if (found.sortOrder() != value.sortOrder()) {
						entry.changed.add("enumValues");
					}
				}
				Set<UUID> labelled = new HashSet<>();
				labelled.add(file.id());
				file.enumValues().forEach((value) -> labelled.add(value.id()));
				List<LabelWrite> labels = labelsFor(labelled, this::translatedWithEnums);
				if (target != null) {
					diff(entry, "name", target.name(), file.name().strip());
					diff(entry, "dataType", target.dataType(), dataType);
					diff(entry, "categoryId", target.categoryId(), category);
					diff(entry, "maxLength", target.maxLength(), maxLength);
					diff(entry, "minValue", number(target.minValue()), number(min));
					diff(entry, "maxValue", number(target.maxValue()), number(max));
					diff(entry, "pattern", target.pattern(), pattern);
				}
				if (labelsDiffer(entry, labels)) {
					entry.changed.add("labels");
				}
				entry.operation = new PropertyOp(file.id(), (target != null) ? target.id() : null, file.name().strip(),
						dataType, category, maxLength, min, max, pattern, enums, labels);
				classify(entry, target != null);
			}
		}

		UUID translatedWithEnums(UUID fileId) {
			UUID value = this.enumTranslation.get(fileId);
			return (value != null) ? value : translated(fileId);
		}

		private String propertyProblem(String name, String dataType, Integer maxLength, BigDecimal min, BigDecimal max,
				String pattern, List<EnumValue> values) {
			if (name.isEmpty() || name.length() > PropertyDefinitions.NAME_MAX_LENGTH) {
				return "The name must have 1 to 100 characters.";
			}
			if (maxLength != null && (!Set.of("string", "text", "url").contains(dataType) || maxLength < 1)) {
				return "A positive maximum length applies to string, text and url.";
			}
			if ((min != null || max != null) && !"integer".equals(dataType)) {
				return "A range applies to integer properties.";
			}
			if (min != null && max != null && min.compareTo(max) > 0) {
				return "The minimum is greater than the maximum.";
			}
			if (pattern != null) {
				if (!"string".equals(dataType)) {
					return "A pattern applies to string properties.";
				}
				try {
					Pattern.compile(pattern);
				}
				catch (PatternSyntaxException ex) {
					return "The pattern is not a valid regular expression.";
				}
			}
			if (!"enum".equals(dataType) && !values.isEmpty()) {
				return "Only enum properties have values.";
			}
			Set<String> texts = new HashSet<>();
			for (EnumValue value : values) {
				if (value.value().strip().isEmpty() || value.value().length() > PropertyDefinitions.NAME_MAX_LENGTH
						|| !texts.add(value.value())) {
					return "An enumeration value is empty, longer than 100 characters or twice in the property.";
				}
			}
			return null;
		}

		// ── metatypes ─────────────────────────────────────────────────────────

		void metatypes(Map<UUID, Match<Metatype, Metatype>> matches) {
			Map<UUID, UUID> targetBases = new HashMap<>();
			this.t.metatypes().forEach((metatype) -> {
				if (metatype.baseId() != null) {
					targetBases.put(metatype.id(), metatype.baseId());
				}
			});
			Map<UUID, Map<UUID, String>> before = activeMappings(this.t);
			Map<UUID, Map<UUID, String>> after = new HashMap<>();
			before.forEach((metatype, mappings) -> after.put(metatype, new LinkedHashMap<>(mappings)));
			// also the types that only the instance has, and its additions to package types
			this.t.metatypes().forEach((metatype) -> metatype.mappings()
				.forEach((mapping) -> mapped(metatype.id()).add(mapping.propertyId())));
			this.t.additions().forEach((addition) -> addition.mappings()
				.forEach((mapping) -> mapped(addition.metatypeId()).add(mapping.propertyId())));
			Map<UUID, E> toCheck = new LinkedHashMap<>();
			Map<UUID, MetatypeOp> operations = new HashMap<>();
			LocalDate today = MetamodelFilePlanner.this.effects.today();
			for (Match<Metatype, Metatype> match : matches.values()) {
				Metatype file = match.file();
				E entry = entry("metatype", "metatype:" + file.id(), file.id(), file.name());
				entry.requires.addAll(dependencyKeys(file.id()));
				add(entry);
				if (match.reason() != null) {
					entry.block(match.reason(), match.message());
					continue;
				}
				Metatype target = match.target();
				version(entry, "metatype", (target != null) ? target.id() : null, target);
				String name = file.name().strip();
				if (target != null && target.connection() != file.connection()) {
					entry.block("other-kind", "Whether a metatype is a connection cannot change.");
					continue;
				}
				String abbreviation = (file.abbreviation() != null && !file.abbreviation().isBlank())
						? file.abbreviation().strip() : (target != null) ? target.abbreviation() : null;
				UUID layer = (file.layerId() != null) ? use(entry, file.layerId())
						: (target != null) ? target.layerId() : null;
				UUID base = (file.baseId() != null) ? use(entry, file.baseId())
						: (target != null) ? target.baseId() : null;
				if (name.isEmpty() || name.length() > MetatypeEditing.NAME_MAX_LENGTH) {
					entry.block("invalid", "The name must have 1 to 100 characters.");
					continue;
				}
				if (abbreviation != null && abbreviation.length() > MetatypeEditing.ABBREVIATION_MAX_LENGTH) {
					entry.block("invalid", "The abbreviation has more than 10 characters.");
					continue;
				}
				if (io.oea.core.metamodel.BuiltInMetatypes.STRUCTURING_AID.equals(base)) {
					entry.block("invalid", "The structuring aid cannot be a base type.");
					continue;
				}
				if (file.composition()) {
					if (!file.connection()) {
						entry.block("invalid", "Only a connection metatype can be the composition.");
						continue;
					}
					boolean otherMarked = this.t.metatypes().stream()
						.anyMatch((other) -> other.composition() && (target == null || !other.id().equals(target.id())));
					boolean markedTwice = this.f.metatypes().stream().filter(Metatype::composition).count() > 1;
					if (otherMarked || markedTwice) {
						entry.block("composition-taken", "Another connection metatype "
								+ (otherMarked ? "of the instance" : "of the file") + " is the composition.");
						continue;
					}
				}
				if (file.mentionableBeforeGoLive() && file.connection()) {
					entry.block("invalid", "Only element metatypes can be mentioned before the go-live.");
					continue;
				}
				if (!file.connection() && !file.constraints().isEmpty()) {
					entry.block("invalid", "Only connection metatypes have allowed sources and targets.");
					continue;
				}
				// the kind of the base type
				if (base != null) {
					Boolean baseConnection = connectionOf(file.baseId(), base);
					if (baseConnection != null && baseConnection != file.connection()) {
						entry.block("invalid", "The base type is not of the same kind (connection or element).");
						continue;
					}
				}
				List<UUID> sources = new ArrayList<>();
				List<UUID> targets = new ArrayList<>();
				for (MetamodelExporter.Constraint constraint : file.constraints()) {
					UUID allowed = use(entry, constraint.allowedMetatypeId());
					("source".equals(constraint.direction()) ? sources : targets).add(allowed);
				}
				// an empty direction allows any metatype, so it stays empty when either side is empty
				List<UUID> mergedSources = unite(target, "source", sources);
				List<UUID> mergedTargets = unite(target, "target", targets);
				List<MappingWrite> mappings = new ArrayList<>();
				if (!mappings(entry, file.mappings(), (target != null) ? target.mappings() : List.of(),
						(target != null) ? target.id() : file.id(), true, mappings, after, today)) {
					continue;
				}
				UUID metatypeId = (target != null) ? target.id() : file.id();
				mappings.forEach((write) -> mapped(metatypeId).add(write.propertyId()));
				List<LabelWrite> labels = labelsFor(Set.of(file.id()), this::translated);
				if (target != null) {
					diff(entry, "name", target.name(), name);
					diff(entry, "abbreviation", target.abbreviation(), abbreviation);
					diff(entry, "architectureLayerId", target.layerId(), layer);
					diff(entry, "baseMetatypeId", target.baseId(), base);
					diff(entry, "sortOrder", target.sortOrder(), file.sortOrder());
					diff(entry, "isComposition", target.composition(), file.composition());
					diff(entry, "mentionableBeforeGoLive", target.mentionableBeforeGoLive(),
							file.mentionableBeforeGoLive());
					diff(entry, "allowedSourceMetatypeIds", new TreeSet<>(directionOf(target, "source")),
							new TreeSet<>(mergedSources));
					diff(entry, "allowedTargetMetatypeIds", new TreeSet<>(directionOf(target, "target")),
							new TreeSet<>(mergedTargets));
				}
				if (mappings.stream().anyMatch((write) -> !write.exists() || mappingChanged(target, write))) {
					entry.changed.add("propertyMappings");
				}
				if (labelsDiffer(entry, labels)) {
					entry.changed.add("labels");
				}
				operations.put(file.id(), new MetatypeOp(file.id(), (target != null) ? target.id() : null, name,
						abbreviation, file.connection(), layer, base, file.sortOrder(), file.composition(),
						file.mentionableBeforeGoLive(), mergedSources, mergedTargets, mappings, labels));
				entry.operation = operations.get(file.id());
				classify(entry, target != null);
				toCheck.put(file.id(), entry);
			}
			chainChecks(toCheck, operations, targetBases, before, after);
		}

		/** The properties a metatype maps after the import of every entry. */
		Set<UUID> mapped(UUID metatypeId) {
			return this.mergedProperties.computeIfAbsent(metatypeId, (key) -> new HashSet<>());
		}

		/** Whether the metatype of the reference is a connection, as far as the instance and the file know. */
		Boolean connectionOf(UUID fileId, UUID id) {
			Metatype file = this.fileMetatype.get(fileId);
			if (file != null) {
				return file.connection();
			}
			Metatype target = this.targetMetatype.get(id);
			return (target != null) ? target.connection() : null;
		}

		List<UUID> directionOf(Metatype metatype, String direction) {
			return metatype.constraints()
				.stream()
				.filter((constraint) -> direction.equals(constraint.direction()))
				.map(MetamodelExporter.Constraint::allowedMetatypeId)
				.toList();
		}

		List<UUID> unite(Metatype target, String direction, List<UUID> fromFile) {
			if (target == null) {
				return List.copyOf(new LinkedHashSet<>(fromFile));
			}
			List<UUID> existing = directionOf(target, direction);
			if (existing.isEmpty() || fromFile.isEmpty()) {
				return List.of();
			}
			Set<UUID> united = new LinkedHashSet<>(existing);
			united.addAll(fromFile);
			return List.copyOf(united);
		}

		boolean mappingChanged(Metatype target, MappingWrite write) {
			if (target == null) {
				return true;
			}
			for (Mapping existing : target.mappings()) {
				if (existing.id().equals(write.id())) {
					return !existing.necessity().equals(write.necessity()) || existing.sortOrder() != write.sortOrder()
							|| (write.defaultValue() != null
									&& !Objects.equals(defaultText(write.defaultValue()), existing.defaultValue()));
				}
			}
			return true;
		}

		/**
		 * The mappings the file has for a metatype, matched with the entries the metatype has by property and date.
		 * Returns false when the entry is blocked.
		 */
		boolean mappings(E entry, List<Mapping> fromFile, List<Mapping> existing, UUID metatypeId,
				boolean ownType, List<MappingWrite> out, Map<UUID, Map<UUID, String>> after, LocalDate today) {
			Set<String> keys = new HashSet<>();
			for (Mapping mapping : fromFile) {
				UUID property = use(entry, mapping.propertyId());
				if (entry.blocked()) {
					return false;
				}
				if (!keys.add(property + "|" + mapping.validFrom())) {
					entry.block("invalid", "A property has two entries with the same date.");
					return false;
				}
				if (ownType && !isOrganizationProperty(mapping.propertyId())) {
					entry.block("invalid", "A new mapping of an own metatype names a property definition of the organization.");
					return false;
				}
				Mapping found = null;
				for (Mapping candidate : existing) {
					if (translated(candidate.propertyId()).equals(property)
							&& candidate.validFrom().equals(mapping.validFrom())) {
						found = candidate;
					}
				}
				PropertyMappingStore.DefaultValue value = defaultValue(mapping.defaultValue(), mapping.propertyId());
				if (mapping.defaultValue() != null && value == null) {
					entry.block("invalid", "The default value does not match the data type.");
					return false;
				}
				UUID id = (found != null) ? found.id() : mapping.id();
				if (found == null && MetamodelFilePlanner.this.fileStore
					.existing(MetamodelFileStore.Table.MAPPINGS, Set.of(id))
					.contains(id)) {
					id = UUID.randomUUID();
				}
				out.add(new MappingWrite(id, found != null, property, mapping.necessity(), mapping.validFrom(),
						mapping.sortOrder(), value));
				if (!mapping.validFrom().isAfter(today)) {
					after.computeIfAbsent(metatypeId, (key) -> new LinkedHashMap<>()).put(property, mapping.necessity());
				}
			}
			return true;
		}

		boolean isOrganizationProperty(UUID fileId) {
			Origin origin = this.fileOrigins.get(fileId);
			if (origin != null) {
				return ORGANIZATION.equals(origin.scope());
			}
			Origin target = this.targetOrigins.get(fileId);
			return target != null && ORGANIZATION.equals(target.scope());
		}

		PropertyMappingStore.DefaultValue defaultValue(String text, UUID fileProperty) {
			if (text == null) {
				return null;
			}
			Property property = this.fileProperty.get(fileProperty);
			if (property == null) {
				property = this.targetProperty.get(fileProperty);
			}
			if (property == null) {
				return null;
			}
			try {
				return switch (property.dataType()) {
					case "string", "text", "url" -> new PropertyMappingStore.DefaultValue(text, null, null, null, null);
					case "integer" -> new PropertyMappingStore.DefaultValue(null, Long.parseLong(text), null, null, null);
					case "boolean" -> {
						if (!"true".equals(text) && !"false".equals(text)) {
							yield null;
						}
						yield new PropertyMappingStore.DefaultValue(null, null, Boolean.parseBoolean(text), null, null);
					}
					case "date" -> new PropertyMappingStore.DefaultValue(null, null, null, LocalDate.parse(text), null);
					case "enum" -> new PropertyMappingStore.DefaultValue(null, null, null, null, text);
					default -> null;
				};
			}
			catch (RuntimeException ex) {
				return null;
			}
		}

		String defaultText(PropertyMappingStore.DefaultValue value) {
			if (value.text() != null) {
				return value.text();
			}
			if (value.integer() != null) {
				return value.integer().toString();
			}
			if (value.bool() != null) {
				return value.bool().toString();
			}
			if (value.date() != null) {
				return value.date().toString();
			}
			return value.enumValue();
		}

		/** The checks over the merged base types and mappings: cycles, a property mapped twice, lost properties. */
		void chainChecks(Map<UUID, E> toCheck, Map<UUID, MetatypeOp> operations, Map<UUID, UUID> targetBases,
				Map<UUID, Map<UUID, String>> before, Map<UUID, Map<UUID, String>> after) {
			Map<UUID, UUID> bases = new HashMap<>(targetBases);
			for (MetatypeOp op : operations.values()) {
				UUID id = (op.targetId() != null) ? op.targetId() : op.fileId();
				if (op.baseId() != null) {
					bases.put(id, op.baseId());
				}
			}
			Set<UUID> ids = new HashSet<>(this.targetMetatype.keySet());
			operations.values().forEach((op) -> ids.add((op.targetId() != null) ? op.targetId() : op.fileId()));
			MetamodelEffects.Snapshot effectiveBefore = MetamodelEffects.effective(before, targetBases, ids);
			MetamodelEffects.Snapshot effectiveAfter = MetamodelEffects.effective(after, bases, ids);
			for (Map.Entry<UUID, E> each : toCheck.entrySet()) {
				E entry = each.getValue();
				if (entry.blocked()) {
					continue;
				}
				MetatypeOp op = operations.get(each.getKey());
				UUID id = (op.targetId() != null) ? op.targetId() : op.fileId();
				if (cyclic(id, bases)) {
					entry.block("invalid", "The base type would form a cycle.");
					continue;
				}
				Set<UUID> related = new HashSet<>(MetamodelEffects.chain(id, bases));
				related.addAll(MetamodelEffects.subtree(id, bases));
				related.remove(id);
				boolean twice = false;
				for (UUID property : mapped(id)) {
					twice |= related.stream().anyMatch((other) -> mapped(other).contains(property));
				}
				if (twice) {
					entry.block("invalid", "A property would be mapped twice in the base type chain.");
					continue;
				}
				if (op.targetId() != null && !Objects.equals(op.baseId(), targetBases.get(id))) {
					Set<UUID> subtree = MetamodelEffects.subtree(id, bases);
					boolean lost = false;
					for (UUID type : subtree) {
						Map<UUID, String> was = effectiveBefore.mappings().getOrDefault(type, Map.of());
						Map<UUID, String> will = effectiveAfter.mappings().getOrDefault(type, Map.of());
						if (!will.keySet().containsAll(was.keySet())) {
							lost = true;
						}
					}
					if (lost) {
						entry.block("would-delete",
								"The new base type takes properties from the type. Change it on the screen, which asks for the decisions of the solutions.");
					}
					// the check above holds with the base types as the file changes them, so they are imported together
					for (UUID type : MetamodelEffects.chain(id, bases)) {
						toCheck.forEach((fileId, other) -> {
							MetatypeOp changed = operations.get(fileId);
							if (type.equals(changed.targetId()) && !type.equals(id) && "changed".equals(other.status)) {
								entry.requires.add(other.key);
							}
						});
					}
				}
			}
		}

		boolean cyclic(UUID id, Map<UUID, UUID> bases) {
			Set<UUID> seen = new HashSet<>();
			for (UUID type = id; type != null; type = bases.get(type)) {
				if (!seen.add(type)) {
					return true;
				}
			}
			return false;
		}

		// ── additions ─────────────────────────────────────────────────────────

		void additions() {
			Map<UUID, List<Mapping>> existing = new HashMap<>();
			this.t.additions().forEach((addition) -> existing.put(addition.metatypeId(), addition.mappings()));
			LocalDate today = MetamodelFilePlanner.this.effects.today();
			for (Addition addition : this.f.additions()) {
				E entry = entry("packageAddition", "packageAddition:" + addition.metatypeId(), addition.metatypeId(),
						nameOfType(addition.metatypeId()));
				add(entry);
				UUID metatype = use(entry, addition.metatypeId());
				if (entry.blocked()) {
					continue;
				}
				List<Mapping> current = existing.getOrDefault(metatype, List.of());
				entry.state.append(current);
				List<MappingWrite> writes = new ArrayList<>();
				if (!mappings(entry, addition.mappings(), current, metatype, false, writes, new HashMap<>(), today)) {
					continue;
				}
				// an entry of the package on the same date cannot be overwritten by one of the organization
				Metatype type = this.targetMetatype.get(metatype);
				boolean clash = false;
				for (MappingWrite write : writes) {
					if (!write.exists() && type != null) {
						for (Mapping own : type.mappings()) {
							if (translated(own.propertyId()).equals(write.propertyId())
									&& own.validFrom().equals(write.validFrom())) {
								clash = true;
							}
						}
					}
				}
				Map<UUID, UUID> bases = new HashMap<>();
				this.t.metatypes().stream().filter((each) -> each.baseId() != null).forEach((each) -> bases.put(each.id(), each.baseId()));
				this.mergedBases.forEach((each, base) -> {
					if (base != null) {
						bases.put(each, base);
					}
				});
				Set<UUID> related = new HashSet<>(MetamodelEffects.chain(metatype, bases));
				related.addAll(MetamodelEffects.subtree(metatype, bases));
				related.remove(metatype);
				if (writes.stream()
					.anyMatch((write) -> related.stream().anyMatch((other) -> mapped(other).contains(write.propertyId())))) {
					entry.block("invalid", "A property would be mapped twice in the base type chain.");
					continue;
				}
				writes.forEach((write) -> mapped(metatype).add(write.propertyId()));
				if (clash) {
					entry.block("invalid", "An entry of the package has the same property and date.");
					continue;
				}
				version(entry, "metatype", metatype, this.targetMetatype.get(metatype));
				entry.operation = new AdditionOp(metatype, writes);
				boolean anyChange = false;
				for (MappingWrite write : writes) {
					anyChange |= !write.exists() || mappingChangedIn(current, write);
				}
				if (anyChange) {
					entry.changed.add("propertyMappings");
				}
				entry.status = current.isEmpty() ? "new" : entry.changed.isEmpty() ? "unchanged" : "changed";
			}
		}

		boolean mappingChangedIn(List<Mapping> current, MappingWrite write) {
			for (Mapping existing : current) {
				if (existing.id().equals(write.id())) {
					return !existing.necessity().equals(write.necessity()) || existing.sortOrder() != write.sortOrder()
							|| (write.defaultValue() != null
									&& !Objects.equals(defaultText(write.defaultValue()), existing.defaultValue()));
				}
			}
			return true;
		}

		String nameOfType(UUID id) {
			Metatype file = this.fileMetatype.get(id);
			if (file != null) {
				return file.name();
			}
			Metatype target = this.targetMetatype.get(id);
			return (target != null) ? target.name() : id.toString();
		}

		// ── viewpoints ────────────────────────────────────────────────────────

		void viewpoints(Map<UUID, Match<Viewpoint, Viewpoint>> matches) {
			for (Match<Viewpoint, Viewpoint> match : matches.values()) {
				Viewpoint file = match.file();
				E entry = entry("viewpoint", "viewpoint:" + file.id(), file.id(), file.name());
				entry.requires.addAll(dependencyKeys(file.id()));
				add(entry);
				if (match.reason() != null) {
					entry.block(match.reason(), match.message());
					continue;
				}
				if (!this.viewpointManage) {
					entry.block("permission", "Viewpoints are changed by persons with the permission viewpoint:manage.");
					continue;
				}
				Viewpoint target = match.target();
				version(entry, "viewpoint", (target != null) ? target.id() : null, target);
				LinkedHashSet<UUID> metatypeIds = new LinkedHashSet<>();
				LinkedHashSet<UUID> connectionIds = new LinkedHashSet<>();
				Map<UUID, ViewpointStore.MappingRow> mappings = new LinkedHashMap<>();
				Map<UUID, ViewpointStore.SizeRow> sizes = new LinkedHashMap<>();
				if (target != null) {
					metatypeIds.addAll(target.metatypeIds());
					connectionIds.addAll(target.connectionTypeIds());
					target.mappings().forEach((m) -> mappings.put(m.metatypeId(),
							new ViewpointStore.MappingRow(m.metatypeId(), m.notationElement(), m.visualHint())));
					target.sizes().forEach((s) -> sizes.put(s.metatypeId(),
							new ViewpointStore.SizeRow(s.metatypeId(), s.width(), s.height(), s.length())));
				}
				file.metatypeIds().forEach((id) -> metatypeIds.add(use(entry, id)));
				file.connectionTypeIds().forEach((id) -> connectionIds.add(use(entry, id)));
				file.mappings().forEach((m) -> mappings.put(use(entry, m.metatypeId()),
						new ViewpointStore.MappingRow(use(entry, m.metatypeId()), m.notationElement(), m.visualHint())));
				file.sizes().forEach((s) -> sizes.put(use(entry, s.metatypeId()), new ViewpointStore.SizeRow(
						use(entry, s.metatypeId()), s.width(), s.height(), s.length())));
				if (entry.blocked()) {
					continue;
				}
				String problem = viewpointProblem(file, metatypeIds, connectionIds, mappings.values(), sizes.values());
				if (problem != null) {
					entry.block("invalid", problem);
					continue;
				}
				String description = (file.description() != null && !file.description().isBlank()) ? file.description()
						: (target != null) ? target.description() : null;
				Boolean ask = (file.askNewParent() != null) ? file.askNewParent()
						: (target != null) ? target.askNewParent() : null;
				ViewpointStore.Fields fields = new ViewpointStore.Fields(file.name().strip(), description,
						file.notation(), List.copyOf(metatypeIds), List.copyOf(connectionIds),
						List.copyOf(mappings.values()), List.copyOf(sizes.values()), ask, file.defaultRouting());
				if (target != null) {
					diff(entry, "name", target.name(), fields.name());
					diff(entry, "description", target.description(), description);
					diff(entry, "notation", target.notation(), fields.notation());
					diff(entry, "metatypeIds", new TreeSet<>(target.metatypeIds()), new TreeSet<>(metatypeIds));
					diff(entry, "connectionTypeIds", new TreeSet<>(target.connectionTypeIds()),
							new TreeSet<>(connectionIds));
					diff(entry, "mappings", mappingSet(target), new LinkedHashSet<>(fields.mappings()));
					diff(entry, "sizes", sizeSet(target), new LinkedHashSet<>(fields.sizes()));
					diff(entry, "askNewParent", target.askNewParent(), ask);
					diff(entry, "defaultRouting", target.defaultRouting(), fields.defaultRouting());
				}
				entry.operation = new ViewpointOp(file.id(), (target != null) ? target.id() : null, fields);
				classify(entry, target != null);
			}
		}

		Set<ViewpointStore.MappingRow> mappingSet(Viewpoint viewpoint) {
			Set<ViewpointStore.MappingRow> rows = new LinkedHashSet<>();
			viewpoint.mappings().forEach((m) -> rows.add(new ViewpointStore.MappingRow(m.metatypeId(),
					m.notationElement(), m.visualHint())));
			return rows;
		}

		Set<ViewpointStore.SizeRow> sizeSet(Viewpoint viewpoint) {
			Set<ViewpointStore.SizeRow> rows = new LinkedHashSet<>();
			viewpoint.sizes().forEach((s) -> rows.add(new ViewpointStore.SizeRow(s.metatypeId(), s.width(), s.height(),
					s.length())));
			return rows;
		}

		String viewpointProblem(Viewpoint file, Set<UUID> metatypes, Set<UUID> connections,
				Collection<ViewpointStore.MappingRow> mappings, Collection<ViewpointStore.SizeRow> sizes) {
			String name = file.name().strip();
			if (name.isEmpty() || name.length() > 255) {
				return "The name must have 1 to 255 characters.";
			}
			if (metatypes.isEmpty()) {
				return "A viewpoint needs at least one metatype.";
			}
			if (metatypes.size() > 500 || connections.size() > 500) {
				return "A viewpoint allows at most 500 element types and 500 connection types.";
			}
			if (mappings.size() > 1000 || sizes.size() > 1000) {
				return "A viewpoint has at most 1000 mappings and 1000 sizes.";
			}
			for (UUID id : metatypes) {
				Boolean connection = connectionOfId(id);
				if (connection == null || connection) {
					return "The metatype " + id + " is not an element metatype of the instance.";
				}
			}
			for (UUID id : connections) {
				Boolean connection = connectionOfId(id);
				if (connection == null || !connection) {
					return "The metatype " + id + " is not a connection metatype of the instance.";
				}
			}
			String notation = file.notation();
			return ViewpointMappings
				.problem(MetamodelFilePlanner.this.catalog, notation, metatypes, connections, List.copyOf(mappings))
				.or(() -> ViewpointSizes.problem(metatypes, connections, List.copyOf(sizes)))
				.orElse(null);
		}

		/** The kind of a metatype by its ID in the instance after the import; null if unknown. */
		Boolean connectionOfId(UUID id) {
			Metatype target = this.targetMetatype.get(id);
			if (target != null) {
				return target.connection();
			}
			Metatype file = this.fileMetatype.get(id);
			return (file != null) ? file.connection() : null;
		}

		// ── document collections ──────────────────────────────────────────────

		void collections(Map<UUID, Match<DocumentCollection, DocumentCollection>> matches) {
			int existingCount = this.t.documentCollections().size();
			int created = 0;
			for (Match<DocumentCollection, DocumentCollection> match : matches.values()) {
				DocumentCollection file = match.file();
				E entry = entry("documentCollection", "documentCollection:" + file.id(), file.id(), file.name());
				entry.requires.addAll(dependencyKeys(file.id()));
				add(entry);
				if (match.reason() != null) {
					entry.block(match.reason(), match.message());
					continue;
				}
				DocumentCollection target = match.target();
				version(entry, "documentCollection", (target != null) ? target.id() : null, target);
				if (target == null) {
					created++;
				}
				LinkedHashSet<UUID> types = new LinkedHashSet<>();
				if (target != null) {
					types.addAll(target.metatypeIds());
				}
				file.metatypeIds().forEach((id) -> types.add(use(entry, id)));
				if (entry.blocked()) {
					continue;
				}
				String name = file.name().strip();
				if (name.isEmpty() || name.length() > DocumentCollections.NAME_MAX_LENGTH) {
					entry.block("invalid", "The name must have 1 to 200 characters.");
					continue;
				}
				if (types.size() > DocumentCollections.MAXIMUM_METATYPES) {
					entry.block("invalid", "A collection is assigned to at most " + DocumentCollections.MAXIMUM_METATYPES
							+ " metatypes.");
					continue;
				}
				for (UUID id : types) {
					Boolean connection = connectionOfId(id);
					if (connection == null || connection) {
						entry.block("invalid", "A collection is assigned to element metatypes only.");
						break;
					}
				}
				if (entry.blocked()) {
					continue;
				}
				List<ChapterWrite> chapters = new ArrayList<>();
				chapters(entry, file, target, chapters);
				if (entry.blocked()) {
					continue;
				}
				List<LabelWrite> translations = translations(file, chapters);
				UUID collectionId = (target != null) ? target.id() : file.id();
				if (target != null) {
					diff(entry, "name", target.name(), name);
					diff(entry, "description", target.description(), file.description());
					diff(entry, "baseLocale", target.baseLocale(), file.baseLocale());
					diff(entry, "archived", target.archived(), file.archived());
					diff(entry, "metatypeIds", new TreeSet<>(target.metatypeIds()), new TreeSet<>(types));
					boolean chaptersChanged = false;
					Map<String, Chapter> byId = new HashMap<>();
					target.chapters().forEach((chapter) -> byId.put(chapter.chapterId(), chapter));
					for (ChapterWrite write : chapters) {
						Chapter was = byId.get(write.chapterId());
						chaptersChanged |= was == null || !was.title().equals(write.title())
								|| !was.prompt().equals(write.prompt()) || was.position() != write.position();
					}
					if (chaptersChanged) {
						entry.changed.add("chapters");
					}
					if (translationsDiffer(target, file)) {
						entry.changed.add("translations");
					}
				}
				entry.operation = new CollectionOp(file.id(), (target != null) ? target.id() : null, name,
						file.description(), file.baseLocale(), file.archived(), List.copyOf(types), chapters,
						translations);
				classify(entry, target != null);
			}
			int count = existingCount;
			for (E entry : this.entries) {
				if ("documentCollection".equals(entry.kind) && "new".equals(entry.status)
						&& ++count > DocumentCollections.MAXIMUM_COLLECTIONS) {
					entry.block("invalid", "The instance has at most " + DocumentCollections.MAXIMUM_COLLECTIONS
							+ " collections, archived ones included.");
				}
			}
		}

		void chapters(E entry, DocumentCollection file, DocumentCollection target, List<ChapterWrite> out) {
			Map<String, Chapter> targetChapters = new LinkedHashMap<>();
			Map<String, UUID> templateIds = new HashMap<>();
			if (target != null) {
				target.chapters().forEach((chapter) -> targetChapters.put(chapter.chapterId(), chapter));
				MetamodelFilePlanner.this.templateIds(target.id()).forEach(templateIds::put);
			}
			Set<String> chapterIds = new HashSet<>();
			int position = 0;
			List<Chapter> sorted = file.chapters().stream().sorted(Comparator.comparingInt(Chapter::position)).toList();
			for (Chapter chapter : sorted) {
				if (!chapterIds.add(chapter.chapterId())) {
					entry.block("invalid", "A chapter occurs twice in the collection.");
					return;
				}
				UUID id = templateIds.get(chapter.chapterId());
				out.add(new ChapterWrite((id != null) ? id : UUID.randomUUID(), id != null, chapter.chapterId(),
						chapter.title(), chapter.prompt(), position++));
			}
			for (Chapter chapter : targetChapters.values().stream()
				.sorted(Comparator.comparingInt(Chapter::position))
				.toList()) {
				if (!chapterIds.contains(chapter.chapterId())) {
					out.add(new ChapterWrite(templateIds.get(chapter.chapterId()), true, chapter.chapterId(),
							chapter.title(), chapter.prompt(), position++));
				}
			}
			if (out.size() > DocumentCollections.MAXIMUM_CHAPTERS) {
				entry.block("invalid", "A collection has at most " + DocumentCollections.MAXIMUM_CHAPTERS + " chapters.");
			}
		}

		List<LabelWrite> translations(DocumentCollection file, List<ChapterWrite> chapters) {
			List<LabelWrite> writes = new ArrayList<>();
			UUID collectionId = translated(file.id());
			Map<String, UUID> templates = new HashMap<>();
			chapters.forEach((chapter) -> templates.put(chapter.chapterId(), chapter.templateId()));
			for (CollectionTranslation translation : file.translations()) {
				if (translation.name() != null) {
					writes.add(new LabelWrite("document_collection", collectionId, translation.locale(), "name",
							translation.name()));
				}
				if (translation.description() != null) {
					writes.add(new LabelWrite("document_collection", collectionId, translation.locale(),
							"description", translation.description()));
				}
				for (MetamodelExporter.ChapterTranslation chapter : translation.chapters()) {
					UUID template = templates.get(chapter.chapterId());
					if (template == null) {
						continue;
					}
					if (chapter.title() != null) {
						writes.add(new LabelWrite("document_chapter", template, translation.locale(), "title",
								chapter.title()));
					}
					if (chapter.prompt() != null) {
						writes.add(new LabelWrite("document_chapter", template, translation.locale(), "prompt",
								chapter.prompt()));
					}
				}
			}
			return writes;
		}

		boolean translationsDiffer(DocumentCollection target, DocumentCollection file) {
			Map<String, CollectionTranslation> existing = new HashMap<>();
			target.translations().forEach((translation) -> existing.put(translation.locale(), translation));
			for (CollectionTranslation translation : file.translations()) {
				CollectionTranslation was = existing.get(translation.locale());
				if (was == null) {
					return true;
				}
				if ((translation.name() != null && !translation.name().equals(was.name()))
						|| (translation.description() != null && !translation.description().equals(was.description()))) {
					return true;
				}
				Map<String, MetamodelExporter.ChapterTranslation> chapters = new HashMap<>();
				was.chapters().forEach((chapter) -> chapters.put(chapter.chapterId(), chapter));
				for (MetamodelExporter.ChapterTranslation chapter : translation.chapters()) {
					MetamodelExporter.ChapterTranslation old = chapters.get(chapter.chapterId());
					if (old == null || (chapter.title() != null && !chapter.title().equals(old.title()))
							|| (chapter.prompt() != null && !chapter.prompt().equals(old.prompt()))) {
						return true;
					}
				}
			}
			return false;
		}

		// ── models ────────────────────────────────────────────────────────────

		void models() {
			OrganizationModels.Parts org = this.f.organizationModel();
			if (Arrays.stream(OrganizationModels.Part.values()).anyMatch((part) -> part.of(org) != null)) {
				E entry = entry("organizationModel", "organizationModel", null, "organizationModel");
				add(entry);
				UUID[] values = new UUID[OrganizationModels.Part.values().length];
				for (OrganizationModels.Part part : OrganizationModels.Part.values()) {
					values[part.ordinal()] = use(entry, part.of(org));
				}
				OrganizationModels.Parts parts = new OrganizationModels.Parts(values[0], values[1], values[2],
						values[3], values[4], values[5]);
				OrganizationModels.Parts current = MetamodelFilePlanner.this.organizationModels.get().parts();
				for (OrganizationModels.Part part : OrganizationModels.Part.values()) {
					if (part.of(org) != null && !Objects.equals(part.of(parts), part.of(current))) {
						entry.changed.add(part.field());
					}
				}
				entry.operation = new ModelOp(parts);
				entry.matchVersion = String.valueOf(MetamodelFilePlanner.this.organizationModels.get().version());
				modelStatus(entry, Arrays.stream(OrganizationModels.Part.values()).allMatch((part) -> part.of(current) == null));
			}
			LineageModels.Parts lineage = this.f.lineageModel();
			if (Arrays.stream(LineageModels.Part.values()).anyMatch((part) -> part.of(lineage) != null)) {
				E entry = entry("lineageModel", "lineageModel", null, "lineageModel");
				add(entry);
				UUID[] values = new UUID[LineageModels.Part.values().length];
				for (LineageModels.Part part : LineageModels.Part.values()) {
					values[part.ordinal()] = use(entry, part.of(lineage));
				}
				LineageModels.Parts parts = new LineageModels.Parts(values[0], values[1], values[2], values[3],
						values[4]);
				LineageModels.Parts current = MetamodelFilePlanner.this.lineageModels.get().parts();
				for (LineageModels.Part part : LineageModels.Part.values()) {
					if (part.of(lineage) != null && !Objects.equals(part.of(parts), part.of(current))) {
						entry.changed.add(part.field());
					}
				}
				entry.operation = new ModelOp(parts);
				entry.matchVersion = String.valueOf(MetamodelFilePlanner.this.lineageModels.get().version());
				modelStatus(entry, Arrays.stream(LineageModels.Part.values()).allMatch((part) -> part.of(current) == null));
			}
			ContinuumModels.Parts continuum = this.f.continuumModel();
			if (Arrays.stream(ContinuumModels.Part.values()).anyMatch((part) -> part.of(continuum) != null)) {
				E entry = entry("continuumModel", "continuumModel", null, "continuumModel");
				add(entry);
				ContinuumModels.Parts current = MetamodelFilePlanner.this.continuumModels.get().parts();
				ContinuumModels.Parts parts = emptyContinuum();
				for (ContinuumModels.Part part : ContinuumModels.Part.values()) {
					UUID id = part.of(continuum);
					if (id != null) {
						UUID resolved = use(entry, id);
						parts = parts.with(part, resolved);
						if (!Objects.equals(resolved, part.of(current))) {
							entry.changed.add(part.field());
						}
					}
				}
				entry.operation = new ModelOp(parts);
				entry.matchVersion = String.valueOf(MetamodelFilePlanner.this.continuumModels.get().version());
				modelStatus(entry, Arrays.stream(ContinuumModels.Part.values()).allMatch((part) -> part.of(current) == null));
			}
		}

		ContinuumModels.Parts emptyContinuum() {
			return new ContinuumModels.Parts(null, null, null, null, null, null, null, null, null, null, null, null,
					null, null, null, null, null, null, null, null, null, null, null, null, null, null);
		}

		void modelStatus(E entry, boolean noneSet) {
			if (entry.blocked()) {
				return;
			}
			entry.status = entry.changed.isEmpty() ? "unchanged" : noneSet ? "new" : "changed";
		}

		// ── labels of the organization on elements that are no own content ───

		void packageLabels() {
			Set<UUID> own = this.ownKey.keySet();
			List<LabelWrite> writes = new ArrayList<>();
			E entry = entry("packageLabels", "packageLabels", null, "packageLabels");
			boolean any = false;
			for (LabelEntry label : this.fileLabels) {
				UUID id = label.key().id();
				if (own.contains(id) || this.enumTranslation.containsKey(id)) {
					continue;
				}
				any = true;
				UUID resolved = use(entry, id);
				writes.add(new LabelWrite(label.key().element().column(), resolved, label.locale(),
						label.key().element().field(), label.text()));
			}
			if (!any) {
				return;
			}
			add(entry);
			entry.operation = new LabelsOp(writes);
			boolean differ = labelsDiffer(entry, writes);
			boolean noneSet = true;
			for (LabelWrite write : writes) {
				Map<String, String> bundle = this.t.organizationLabels().get(write.locale());
				String key = new LabelKey(LabelKey.Element.ofColumn(write.entityType()), write.entityId()).toString();
				if (bundle != null && bundle.containsKey(key)) {
					noneSet = false;
				}
			}
			if (differ) {
				entry.changed.add("labels");
			}
			if (!entry.blocked()) {
				entry.status = !differ ? "unchanged" : noneSet ? "new" : "changed";
			}
		}

		/** Elements that swap names need each other (design D4). */
		void swaps() {
			for (E entry : this.entries) {
				entry.requires.remove(entry.key);
			}
		}

		// ── packages ──────────────────────────────────────────────────────────

		void packageFile() {
			PackageDefinition definition = this.file.packageFile();
			try {
				PackageValidator.validate(definition, MetamodelFilePlanner.this.catalog);
			}
			catch (InvalidPackageException ex) {
				throw MetamodelFileRejectedException.of(MetamodelFileRejectedException.Reason.INVALID_FILE,
						ex.getPointer(), "SCHEMA_VIOLATION", ex.getMessage());
			}
			packageEntry(definition, Map.of());
		}

		void packages() {
			Map<String, PackageDefinition> definitions = new LinkedHashMap<>();
			for (PackageRef ref : this.f.packages()) {
				definitions.put(ref.packageId(), definition(ref));
			}
			Map<UUID, Boolean> together = new HashMap<>();
			definitions.values().forEach((definition) -> definition.metatypes()
				.forEach((metatype) -> together.put(metatype.id(), metatype.connection())));
			for (PackageDefinition definition : definitions.values()) {
				packageEntry(definition, together);
				boolean defaults = this.f.metatypes()
					.stream()
					.filter((metatype) -> isOf(metatype.origin(), definition.packageId()))
					.anyMatch((metatype) -> metatype.mappings().stream().anyMatch((mapping) -> mapping.defaultValue() != null));
				if (defaults) {
					this.byKey.get("package:" + definition.packageId())
						.block("invalid", "A mapping of a package has a default value, which a package cannot carry.");
				}
			}
			// a package needs the packages whose types its viewpoints show
			Map<UUID, String> owner = new HashMap<>();
			definitions.values().forEach((definition) -> definition.metatypes()
				.forEach((metatype) -> owner.put(metatype.id(), definition.packageId())));
			for (PackageDefinition definition : definitions.values()) {
				E entry = this.byKey.get("package:" + definition.packageId());
				Set<UUID> own = new HashSet<>();
				definition.metatypes().forEach((metatype) -> own.add(metatype.id()));
				for (PackageDefinition.Viewpoint viewpoint : definition.viewpoints()) {
					List<UUID> shown = new ArrayList<>(viewpoint.metatypeIds());
					shown.addAll(viewpoint.connectionTypeIds());
					for (UUID type : shown) {
						String other = owner.get(type);
						if (!own.contains(type) && other != null && !this.targetIds.contains(type)) {
							entry.requires.add("package:" + other);
						}
					}
				}
			}
		}

		/** The package as the package format has it, from the elements of the file with the package as origin. */
		PackageDefinition definition(PackageRef ref) {
			String id = ref.packageId();
			List<PackageDefinition.Layer> layers = this.f.layers()
				.stream()
				.filter((layer) -> isOf(layer.origin(), id))
				.map((layer) -> new PackageDefinition.Layer(layer.id(), layer.name(), layer.sortOrder()))
				.toList();
			List<PackageDefinition.Category> categories = this.f.categories()
				.stream()
				.filter((category) -> isOf(category.origin(), id))
				.map((category) -> new PackageDefinition.Category(category.id(), category.name(),
						category.description(), category.sortOrder()))
				.toList();
			List<PackageDefinition.Property> properties = this.f.properties()
				.stream()
				.filter((property) -> isOf(property.origin(), id))
				.map((property) -> new PackageDefinition.Property(property.id(), property.name(), property.dataType(),
						property.categoryId(), property.refMetatypeId(), property.maxLength(), property.minValue(),
						property.maxValue(), property.pattern(),
						property.enumValues()
							.stream()
							.map((value) -> new PackageDefinition.EnumValue(value.id(), value.value(),
									value.sortOrder()))
							.toList()))
				.toList();
			List<PackageDefinition.Metatype> metatypes = this.f.metatypes()
				.stream()
				.filter((metatype) -> isOf(metatype.origin(), id))
				.map((metatype) -> new PackageDefinition.Metatype(metatype.id(), metatype.name(),
						metatype.abbreviation(), metatype.connection(), metatype.sortOrder(), metatype.baseId(),
						metatype.mappings()
							.stream()
							.map((mapping) -> new PackageDefinition.Mapping(mapping.id(), mapping.propertyId(),
									mapping.necessity(), mapping.validFrom(), mapping.sortOrder()))
							.toList(),
						directionOf(metatype, "source"), directionOf(metatype, "target"), metatype.composition(),
						metatype.layerId(), metatype.mentionableBeforeGoLive()))
				.toList();
			List<PackageDefinition.Viewpoint> viewpoints = this.f.viewpoints()
				.stream()
				.filter((viewpoint) -> isOf(viewpoint.origin(), id))
				.map((viewpoint) -> new PackageDefinition.Viewpoint(viewpoint.id(), viewpoint.name(),
						viewpoint.description(), viewpoint.notation(), viewpoint.metatypeIds(),
						viewpoint.connectionTypeIds(),
						viewpoint.mappings()
							.stream()
							.map((mapping) -> new PackageDefinition.ViewpointMapping(mapping.metatypeId(),
									mapping.notationElement(), mapping.visualHint()))
							.toList(),
						viewpoint.sizes()
							.stream()
							.map((size) -> new PackageDefinition.ViewpointSize(size.metatypeId(), size.width(),
									size.height(), size.length()))
							.toList(),
						viewpoint.askNewParent(), viewpoint.defaultRouting()))
				.toList();
			Set<UUID> packageElements = new HashSet<>();
			layers.forEach((layer) -> packageElements.add(layer.id()));
			categories.forEach((category) -> packageElements.add(category.id()));
			properties.forEach((property) -> {
				packageElements.add(property.id());
				property.enumValues().forEach((value) -> packageElements.add(value.id()));
			});
			metatypes.forEach((metatype) -> packageElements.add(metatype.id()));
			Map<String, Map<String, String>> labels = new LinkedHashMap<>();
			if (this.f.packageLabels() != null) {
				this.f.packageLabels().forEach((locale, bundle) -> bundle.forEach((key, text) -> {
					Optional<LabelKey> parsed = LabelKey.parse(key);
					if (parsed.isPresent() && packageElements.contains(parsed.get().id())) {
						labels.computeIfAbsent(locale, (l) -> new TreeMap<>()).put(key, text);
					}
				}));
			}
			return new PackageDefinition(id, ref.version(), ref.publisher(), "merge", List.of(), categories, properties,
					metatypes, labels, viewpoints, layers, emptyOrganization(), emptyLineage(), emptyContinuum());
		}

		OrganizationModels.Parts emptyOrganization() {
			return new OrganizationModels.Parts(null, null, null, null, null, null);
		}

		LineageModels.Parts emptyLineage() {
			return new LineageModels.Parts(null, null, null, null, null);
		}

		boolean isOf(Origin origin, String packageId) {
			return IMPORTED.equals(origin.scope()) && packageId.equals(origin.packageId());
		}

		void packageEntry(PackageDefinition definition, Map<UUID, Boolean> together) {
			String id = definition.packageId();
			E entry = entry("package", "package:" + id, null, id);
			entry.version = definition.version();
			entry.installedVersion = this.installed.get(id);
			add(entry);
			entry.operation = new PackageOp(definition);
			entry.matchVersion = entry.installedVersion;
			if (entry.installedVersion == null) {
				entry.status = "new";
			}
			else if (entry.installedVersion.equals(definition.version())) {
				entry.status = "unchanged";
				return;
			}
			else {
				entry.status = "changed";
				entry.changed.add("version");
			}
			try {
				MetamodelFilePlanner.this.packageImporter.check(definition, together);
			}
			catch (PackageConflictException ex) {
				entry.block("conflict", ex.getConflicts()
					.stream()
					.map((conflict) -> conflict.element() + " (" + conflict.reason() + ")")
					.collect(java.util.stream.Collectors.joining(", ")));
				return;
			}
			catch (InvalidPackageException ex) {
				entry.block("invalid", ex.getMessage());
				return;
			}
			entry.losses = losses(definition);
		}

		/** What the package takes away when it is brought to the version of the file (design D6). */
		Losses losses(PackageDefinition definition) {
			String id = definition.packageId();
			Set<UUID> definitionTypes = new HashSet<>();
			definition.metatypes().forEach((metatype) -> definitionTypes.add(metatype.id()));
			LocalDate today = MetamodelFilePlanner.this.effects.today();
			// the rows of the instance, the package rows of its metatypes replaced by those of the file
			Map<UUID, Map<UUID, String>> before = activeMappings(this.t);
			Map<UUID, Map<UUID, String>> afterRows = activeMappings(this.t, definitionTypes, definition, today);
			Map<UUID, UUID> basesBefore = new HashMap<>();
			Set<UUID> ids = new HashSet<>();
			this.t.metatypes().forEach((metatype) -> {
				ids.add(metatype.id());
				if (metatype.baseId() != null) {
					basesBefore.put(metatype.id(), metatype.baseId());
				}
			});
			basesBefore.putAll(MetamodelFilePlanner.this.fileStore.extensionBases());
			ids.addAll(MetamodelFilePlanner.this.fileStore.extensionBases().keySet());
			MetamodelFilePlanner.this.fileStore.extensionMetatypes().forEach((named) -> ids.add(named.id()));
			Map<UUID, UUID> basesAfter = new HashMap<>(basesBefore);
			for (PackageDefinition.Metatype metatype : definition.metatypes()) {
				ids.add(metatype.id());
				if (metatype.baseMetatypeId() != null) {
					basesAfter.put(metatype.id(), metatype.baseMetatypeId());
				}
				else {
					basesAfter.remove(metatype.id());
				}
			}
			Map<UUID, Map<UUID, String>> beforeAll = new HashMap<>(before);
			MetamodelFilePlanner.this.fileStore.extensionActiveMappings(today)
				.forEach((metatype, mappings) -> beforeAll.put(metatype, mappings));
			Map<UUID, Map<UUID, String>> afterAll = new HashMap<>(afterRows);
			MetamodelFilePlanner.this.fileStore.extensionActiveMappings(today)
				.forEach((metatype, mappings) -> afterAll.put(metatype, mappings));
			// organization mappings of the package's metatypes go where the re-import setting says remove
			Map<UUID, String> policy = MetamodelFilePlanner.this.policies.effective();
			List<UUID> removing = definition.metatypes()
				.stream()
				.map(PackageDefinition.Metatype::id)
				.filter((metatype) -> "remove".equals(policy.get(metatype)))
				.toList();
			int mappingsRemoved = MetamodelFilePlanner.this.fileStore.organizationMappingCount(removing);
			if (mappingsRemoved > 0) {
				for (UUID metatype : removing) {
					Map<UUID, String> rows = afterAll.get(metatype);
					if (rows != null) {
						rows.keySet().removeIf((property) -> organizationOnly(metatype, property, definition));
					}
				}
			}
			MetamodelEffects.Snapshot effectiveBefore = MetamodelEffects.effective(beforeAll, basesBefore, ids);
			MetamodelEffects.Snapshot effectiveAfter = MetamodelEffects.effective(afterAll, basesAfter, ids);
			int removedValues = 0;
			for (Map.Entry<UUID, Map<UUID, String>> each : effectiveBefore.mappings().entrySet()) {
				Map<UUID, String> after = effectiveAfter.mappings().getOrDefault(each.getKey(), Map.of());
				for (UUID property : each.getValue().keySet()) {
					if (!after.containsKey(property)) {
						removedValues += MetamodelFilePlanner.this.values.countEntitiesWithValue(property, each.getKey());
					}
				}
			}
			Set<UUID> kept = new HashSet<>();
			definition.viewpoints().forEach((viewpoint) -> kept.add(viewpoint.id()));
			Map<UUID, Integer> diagramCounts = MetamodelFilePlanner.this.diagrams.countsPerViewpoint();
			int viewpointsDeleted = 0;
			int diagramsDeleted = 0;
			for (Viewpoint viewpoint : this.t.viewpoints()) {
				if (isOf(viewpoint.origin(), id) && !kept.contains(viewpoint.id())) {
					viewpointsDeleted++;
					diagramsDeleted += diagramCounts.getOrDefault(viewpoint.id(), 0);
				}
			}
			Set<UUID> wanted = new HashSet<>();
			definition.layers().forEach((layer) -> wanted.add(layer.id()));
			List<UUID> dropped = this.t.layers()
				.stream()
				.filter((layer) -> isOf(layer.origin(), id) && !wanted.contains(layer.id()))
				.map(Layer::id)
				.toList();
			int assignments = MetamodelFilePlanner.this.layerStore.assignedCount(dropped);
			return new Losses(removedValues, viewpointsDeleted, diagramsDeleted, mappingsRemoved, assignments);
		}

		/** Whether the row of the property on the metatype is not one of the package: the policy removes it. */
		boolean organizationOnly(UUID metatype, UUID property, PackageDefinition definition) {
			for (PackageDefinition.Metatype type : definition.metatypes()) {
				if (type.id().equals(metatype)) {
					return type.mappings().stream().noneMatch((mapping) -> mapping.propertyDefinitionId().equals(property));
				}
			}
			return false;
		}

		// ── active mappings ───────────────────────────────────────────────────

		/** The active mappings of the instance: per metatype and property the entry with the latest date not after today. */
		Map<UUID, Map<UUID, String>> activeMappings(Export export) {
			return active(export, Set.of(), null, MetamodelFilePlanner.this.effects.today());
		}

		Map<UUID, Map<UUID, String>> activeMappings(Export export, Set<UUID> replaced, PackageDefinition definition,
				LocalDate today) {
			return active(export, replaced, definition, today);
		}

		Map<UUID, Map<UUID, String>> active(Export export, Set<UUID> replaced, PackageDefinition definition,
				LocalDate today) {
			Map<UUID, Map<UUID, Mapping>> latest = new HashMap<>();
			for (Metatype metatype : export.metatypes()) {
				for (Mapping mapping : metatype.mappings()) {
					if (replaced.contains(metatype.id()) && !ORGANIZATION.equals(origin(metatype, mapping))) {
						continue;
					}
					take(latest, metatype.id(), mapping, today);
				}
			}
			for (Addition addition : export.additions()) {
				for (Mapping mapping : addition.mappings()) {
					take(latest, addition.metatypeId(), mapping, today);
				}
			}
			if (definition != null) {
				for (PackageDefinition.Metatype metatype : definition.metatypes()) {
					for (PackageDefinition.Mapping mapping : metatype.mappings()) {
						take(latest, metatype.id(), new Mapping(mapping.id(), mapping.propertyDefinitionId(),
								mapping.necessity(), mapping.validFrom(), mapping.sortOrder(), null), today);
					}
				}
			}
			Map<UUID, Map<UUID, String>> result = new HashMap<>();
			latest.forEach((metatype, mappings) -> mappings.forEach((property, mapping) -> result
				.computeIfAbsent(metatype, (key) -> new LinkedHashMap<>())
				.put(property, mapping.necessity())));
			return result;
		}

		/** The scope of the row of a metatype: the rows of an own metatype are the organization's. */
		String origin(Metatype metatype, Mapping mapping) {
			return ORGANIZATION.equals(metatype.origin().scope()) ? ORGANIZATION : IMPORTED;
		}

		void take(Map<UUID, Map<UUID, Mapping>> latest, UUID metatype, Mapping mapping, LocalDate today) {
			if (mapping.validFrom().isAfter(today)) {
				return;
			}
			Map<UUID, Mapping> byProperty = latest.computeIfAbsent(metatype, (key) -> new HashMap<>());
			Mapping known = byProperty.get(mapping.propertyId());
			if (known == null || known.validFrom().isBefore(mapping.validFrom())) {
				byProperty.put(mapping.propertyId(), mapping);
			}
		}

		// ── blocks, selection and fingerprint ─────────────────────────────────

		/** An entry that needs a blocked one, or one that does not exist, is blocked (design D3). */
		void propagateBlocks() {
			boolean grown = true;
			while (grown) {
				grown = false;
				for (E entry : this.entries) {
					if (entry.blocked() || !entry.choosable()) {
						continue;
					}
					for (String key : entry.requires) {
						E needed = this.byKey.get(key);
						if (needed == null || needed.blocked()) {
							entry.block("missing-reference", "It needs " + ((needed != null) ? needed.name : key)
									+ ", which cannot be imported.");
							grown = true;
							break;
						}
					}
				}
			}
			// what an entry needs and cannot be chosen is no need: an unchanged entry exists already
			for (E entry : this.entries) {
				entry.requires.removeIf((key) -> {
					E needed = this.byKey.get(key);
					return needed != null && !needed.choosable() && !needed.blocked();
				});
			}
		}

		void finish() {
			for (E entry : this.entries) {
				entry.selected = "new".equals(entry.status)
						|| ("package".equals(entry.kind) && "changed".equals(entry.status));
			}
		}

		MetamodelFilePlan result() {
			List<Entry> list = new ArrayList<>();
			Map<String, Object> operations = new HashMap<>();
			List<E> ordered = new ArrayList<>(this.entries);
			ordered.sort(Comparator.comparingInt((E entry) -> MetamodelFilePlan.KINDS.indexOf(entry.kind)));
			for (E entry : ordered) {
				list.add(new Entry(entry.key, entry.kind, entry.id, entry.name, entry.status, entry.reason,
						entry.message, List.copyOf(entry.changed), List.copyOf(entry.requires), entry.selected,
						entry.version, entry.installedVersion, entry.losses));
				if (entry.operation != null && entry.choosable()) {
					operations.put(entry.key, entry.operation);
				}
			}
			return new MetamodelFilePlan(this.file, List.copyOf(list), fingerprint(ordered), operations);
		}

		String fingerprint(List<E> ordered) {
			try {
				MessageDigest digest = MessageDigest.getInstance("SHA-256");
				digest.update(this.file.bytes());
				for (E entry : ordered) {
					String line = String.join("|", entry.key, entry.status, String.join(",", entry.changed),
							String.join(",", entry.requires), String.valueOf(entry.matchId),
							String.valueOf(entry.matchVersion), String.valueOf(entry.installedVersion),
							String.valueOf(entry.reason), entry.state);
					digest.update((byte) 0);
					digest.update(line.getBytes(StandardCharsets.UTF_8));
				}
				return java.util.HexFormat.of().formatHex(digest.digest());
			}
			catch (NoSuchAlgorithmException ex) {
				throw new IllegalStateException(ex);
			}
		}

	}

	/** The IDs of the chapter templates of a collection by chapter ID. */
	Map<String, UUID> templateIds(UUID collectionId) {
		Map<String, UUID> ids = new HashMap<>();
		this.collectionStore.templates(List.of(collectionId))
			.getOrDefault(collectionId, List.of())
			.forEach((template) -> ids.put(template.chapterId(), template.id()));
		return ids;
	}

	private static String lower(String text) {
		return text.strip().toLowerCase(Locale.ROOT);
	}

	private static String number(BigDecimal value) {
		return (value != null) ? value.stripTrailingZeros().toPlainString() : null;
	}

}
