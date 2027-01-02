package io.oea.app.metamodel;

import io.oea.app.metamodel.LabelKey.Element;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.Sessions;
import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import io.oea.core.metamodel.DocumentCollectionStore;
import io.oea.core.metamodel.DocumentCollectionStore.CollectionRow;
import io.oea.core.metamodel.DocumentCollectionStore.TemplateRow;
import io.oea.core.metamodel.MandatoryConnectionRuleStore;
import io.oea.core.metamodel.MetamodelExportStore;
import io.oea.core.metamodel.MetamodelExportStore.AssignmentRow;
import io.oea.core.metamodel.MetamodelExportStore.CategoryRow;
import io.oea.core.metamodel.MetamodelExportStore.ConstraintRow;
import io.oea.core.metamodel.MetamodelExportStore.EnumValueRow;
import io.oea.core.metamodel.MetamodelExportStore.LabelRow;
import io.oea.core.metamodel.MetamodelExportStore.LayerRow;
import io.oea.core.metamodel.MetamodelExportStore.MappingRow;
import io.oea.core.metamodel.MetamodelExportStore.MetatypeRow;
import io.oea.core.metamodel.MetamodelExportStore.PropertyRow;
import io.oea.core.metamodel.MetamodelExportStore.ViewpointMappingRow;
import io.oea.core.metamodel.MetamodelExportStore.ViewpointRow;
import io.oea.core.metamodel.MetamodelExportStore.ViewpointSizeRow;
import io.oea.core.metamodel.PackageImportStore;
import io.oea.core.repository.SystemSettingsRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The export of the metamodel configuration (change us-078-metamodel-export, US-078, REQ-058, UC-04): reads the whole
 * configuration of the instance in one read-only transaction with the isolation {@code REPEATABLE READ}, so that a
 * change made meanwhile is in the result completely or not at all, and returns it as records in a fixed order (design
 * D2 to D4). The mapping to the contract and the writing of the file are in the API layer. Every export is audited as
 * {@code metamodel.exported} in its own transaction before the result is returned (REQ-175); if the event cannot be
 * written, the export fails.
 */
@Service
public class MetamodelExporter {

	/** The values of {@code format}; the first is the default. */
	public static final List<String> FORMATS = List.of("yaml", "json");

	/** The content with the origin of every element ({@code content=all}, the default). */
	public static final String ALL = "all";

	/** Only the content of the organization with the packages it needs. */
	public static final String ORGANIZATION = "organization";

	private static final List<String> CONTENTS = List.of(ALL, ORGANIZATION);

	private static final String ORGANIZATION_SCOPE = "organization";

	private static final String BUILT_IN_SCOPE = "built-in";

	private static final String IMPORTED_SCOPE = "imported";

	/** The publisher of a package whose import is not recorded (content that was not installed by an import). */
	static final String UNKNOWN_PUBLISHER = "unknown";

	private static final Comparator<String> BY_TEXT = Comparator.naturalOrder();

	private final MetamodelExportStore store;

	private final DocumentCollectionStore collections;

	private final PackageImportStore imports;

	private final OrganizationModels organizationModels;

	private final LineageModels lineageModels;

	private final ContinuumModels continuumModels;

	private final SystemSettingsRepository settings;

	private final AuditWriter audit;

	private final Clock clock;

	private final String oeaVersion;

	private final MandatoryConnectionRuleStore mandatoryStore;

	MetamodelExporter(MetamodelExportStore store, DocumentCollectionStore collections, PackageImportStore imports,
			OrganizationModels organizationModels, LineageModels lineageModels, ContinuumModels continuumModels,
			SystemSettingsRepository settings, AuditWriter audit, Clock clock,
			org.springframework.boot.info.BuildProperties build, MandatoryConnectionRuleStore mandatoryStore) {
		this.mandatoryStore = mandatoryStore;
		this.store = store;
		this.collections = collections;
		this.imports = imports;
		this.organizationModels = organizationModels;
		this.lineageModels = lineageModels;
		this.continuumModels = continuumModels;
		this.settings = settings;
		this.audit = audit;
		this.clock = clock;
		this.oeaVersion = build.getVersion();
	}

	/** A request with a {@code format} or {@code content} that is not offered (400). */
	public static class InvalidRequestException extends RuntimeException {

		private final String field;

		InvalidRequestException(String field, String message) {
			super(message);
			this.field = field;
		}

		/** The name of the rejected parameter. */
		public String getField() {
			return this.field;
		}

	}

	/** The origin of an element: its scope and, for {@code imported}, its package. */
	public record Origin(String scope, String packageId) {
	}

	/** A package the file carries or refers to, with the version and the publisher of its last import. */
	public record PackageRef(String packageId, String version, String publisher) {
	}

	/** An architecture layer. */
	public record Layer(UUID id, String name, int sortOrder, Origin origin) {
	}

	/** A property category. */
	public record Category(UUID id, String name, String description, int sortOrder, Origin origin) {
	}

	/** An enumeration value of a property definition. */
	public record EnumValue(UUID id, String value, int sortOrder) {
	}

	/** A property definition with its enumeration values. */
	public record Property(UUID id, String name, String dataType, UUID categoryId, UUID refMetatypeId,
			Integer maxLength, BigDecimal minValue, BigDecimal maxValue, String pattern, List<EnumValue> enumValues,
			Origin origin) {
	}

	/** An entry of the mappings of a metatype; the default value is in its text form or {@code null}. */
	public record Mapping(UUID id, UUID propertyId, String necessity, LocalDate validFrom, int sortOrder,
			String defaultValue) {
	}

	/** An allowed source or target of a connection metatype. */
	public record Constraint(String direction, UUID allowedMetatypeId) {
	}

	/** A metatype with its connection constraints and the mappings of its own scope. */
	public record Metatype(UUID id, String name, String abbreviation, boolean connection, boolean composition,
			boolean mentionableBeforeGoLive, UUID layerId, UUID baseId, int sortOrder, List<Constraint> constraints,
			List<Mapping> mappings, Origin origin) {
	}

	/** The mappings of the organization on a built-in or imported metatype. */
	public record Addition(UUID metatypeId, List<Mapping> mappings) {
	}

	/** A mandatory connection of an element metatype; {@code otherMetatypeId} is {@code null} for any metatype (US-189). */
	public record MandatoryConnection(UUID id, UUID metatypeId, UUID connectionMetatypeId, String direction,
			UUID otherMetatypeId) {
	}

	/** The notation mapping of an allowed metatype of a viewpoint. */
	public record ViewpointMapping(UUID metatypeId, String notationElement, String visualHint) {
	}

	/** The default size of a shape of a viewpoint: width and height or length. */
	public record ViewpointSize(UUID metatypeId, Integer width, Integer height, Integer length) {
	}

	/** A viewpoint; the origin is {@code imported} (system-defined) or {@code organization}. */
	public record Viewpoint(UUID id, String name, String description, String notation, Origin origin,
			List<UUID> metatypeIds, List<UUID> connectionTypeIds, List<ViewpointMapping> mappings,
			List<ViewpointSize> sizes, Boolean askNewParent, String defaultRouting) {
	}

	/** A chapter template. */
	public record Chapter(String chapterId, String title, String prompt, int position) {
	}

	/** The translated text of a chapter; a field without a translation is {@code null}. */
	public record ChapterTranslation(String chapterId, String title, String prompt) {
	}

	/** The translations of a collection into one locale; a field without a translation is {@code null}. */
	public record CollectionTranslation(String locale, String name, String description,
			List<ChapterTranslation> chapters) {
	}

	/** A document collection. */
	public record DocumentCollection(UUID id, String name, String description, String baseLocale, boolean archived,
			List<UUID> metatypeIds, List<Chapter> chapters, List<CollectionTranslation> translations) {
	}

	/**
	 * The metamodel of the instance. {@code packageLabels} is {@code null} with {@code content=organization}; both label
	 * maps are by locale and label key.
	 */
	public record Export(String format, String content, Instant exportedAt, String oeaVersion, String sourceInstance,
			List<PackageRef> packages, List<Layer> layers, List<Category> categories, List<Property> properties,
			List<Metatype> metatypes, List<Viewpoint> viewpoints, List<Addition> additions,
			List<MandatoryConnection> mandatoryConnections,
			OrganizationModels.Parts organizationModel, LineageModels.Parts lineageModel,
			ContinuumModels.Parts continuumModel, List<DocumentCollection> documentCollections,
			Map<String, Map<String, String>> packageLabels, Map<String, Map<String, String>> organizationLabels) {
	}

	/**
	 * Exports the metamodel and records the export in the audit trail before it is returned.
	 *
	 * @param format {@code yaml} or {@code json}; {@code null} means {@code yaml}
	 * @param content {@code all} or {@code organization}; {@code null} means {@code all}
	 * @throws InvalidRequestException for another {@code format} or {@code content}, an empty one included (400)
	 */
	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	public Export export(OeaPrincipal principal, String format, String content) {
		String fileFormat = (format != null) ? format : FORMATS.getFirst();
		String selection = (content != null) ? content : ALL;
		if (!FORMATS.contains(fileFormat)) {
			throw new InvalidRequestException("format", "The format must be yaml or json.");
		}
		if (!CONTENTS.contains(selection)) {
			throw new InvalidRequestException("content", "The content must be all or organization.");
		}
		Export export = read(fileFormat, selection);
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("format", fileFormat);
		details.put("content", selection);
		details.put("metatypes", export.metatypes().size());
		details.put("propertyDefinitions", export.properties().size());
		details.put("viewpoints", export.viewpoints().size());
		details.put("documentCollections", export.documentCollections().size());
		// in its own transaction: the read-only transaction cannot write; a failure fails the export
		this.audit.appendIndependently(new AuditEvent("metamodel.exported", AuditEvent.Category.ACCESS,
				AuditEvent.Severity.INFO, AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API, Sessions.actor(principal),
				"metamodel", "instance", details));
		return export;
	}

	/**
	 * The metamodel as an export of the whole instance, without an audit event; for the comparison of the metamodel
	 * file import (change us-033-metamodel-file-import). Runs in the transaction of the caller.
	 */
	Export snapshot() {
		return read(FORMATS.getFirst(), ALL);
	}

	private Export read(String format, String content) {
		boolean all = ALL.equals(content);
		Instant now = this.clock.instant();
		String slug = this.settings.findById((short) 1).orElseThrow().getInstanceSlug();

		List<LayerRow> layerRows = this.store.layers();
		List<CategoryRow> categoryRows = this.store.categories();
		List<PropertyRow> propertyRows = this.store.properties();
		List<EnumValueRow> enumRows = this.store.enumValues();
		List<MetatypeRow> metatypeRows = this.store.metatypes();
		List<MappingRow> mappingRows = this.store.mappings();
		List<ViewpointRow> viewpointRows = this.store.viewpoints();

		// the origin of every element of the instance, to resolve references and to name the packages
		Origins origins = new Origins(this.imports.importedVersions(), this.imports.importedPublishers());
		layerRows.forEach((row) -> origins.add(row.id(), row.scope(), row.packageId(), row.packageVersion()));
		categoryRows.forEach((row) -> origins.add(row.id(), row.scope(), row.packageId(), row.packageVersion()));
		propertyRows.forEach((row) -> origins.add(row.id(), row.scope(), row.packageId(), row.packageVersion()));
		metatypeRows.forEach((row) -> origins.add(row.id(), row.scope(), row.packageId(), row.packageVersion()));
		Map<UUID, UUID> enumProperties = new HashMap<>();
		enumRows.forEach((row) -> {
			enumProperties.put(row.id(), row.propertyId());
			origins.alias(row.id(), row.propertyId());
		});
		Set<UUID> metatypeIds = ids(metatypeRows, MetatypeRow::id);
		Set<UUID> propertyIds = ids(propertyRows, PropertyRow::id);
		Set<UUID> enumIds = enumProperties.keySet();

		// layers, categories, properties and metatypes of the content
		List<Layer> layers = layerRows.stream()
			.filter((row) -> all || ORGANIZATION_SCOPE.equals(row.scope()))
			.map((row) -> new Layer(row.id(), row.name(), row.sortOrder(), origin(row.scope(), row.packageId())))
			.sorted(byName(Layer::name, Layer::id))
			.toList();
		List<Category> categories = categoryRows.stream()
			.filter((row) -> all || ORGANIZATION_SCOPE.equals(row.scope()))
			.map((row) -> new Category(row.id(), row.name(), row.description(), row.sortOrder(),
					origin(row.scope(), row.packageId())))
			.sorted(byName(Category::name, Category::id))
			.toList();
		Map<UUID, List<EnumValue>> enumValues = new HashMap<>();
		for (EnumValueRow row : enumRows) {
			enumValues.computeIfAbsent(row.propertyId(), (key) -> new ArrayList<>())
				.add(new EnumValue(row.id(), row.value(), row.sortOrder()));
		}
		List<Property> properties = propertyRows.stream()
			.filter((row) -> all || ORGANIZATION_SCOPE.equals(row.scope()))
			.map((row) -> new Property(row.id(), row.name(), row.dataType(), row.categoryId(), row.refMetatypeId(),
					row.maxLength(), row.minValue(), row.maxValue(), row.pattern(),
					enumValues.getOrDefault(row.id(), List.of()), origin(row.scope(), row.packageId())))
			.sorted(byName(Property::name, Property::id))
			.toList();

		Map<UUID, List<Constraint>> constraints = new HashMap<>();
		for (ConstraintRow row : this.store.constraints()) {
			constraints.computeIfAbsent(row.metatypeId(), (key) -> new ArrayList<>())
				.add(new Constraint(row.direction(), row.allowedMetatypeId()));
		}
		Map<UUID, MetatypeRow> metatypeById = new HashMap<>();
		metatypeRows.forEach((row) -> metatypeById.put(row.id(), row));
		Map<UUID, List<Mapping>> ownMappings = new HashMap<>();
		Map<UUID, List<Mapping>> additionMappings = new LinkedHashMap<>();
		for (MappingRow row : mappingRows) {
			Mapping mapping = new Mapping(row.id(), row.propertyId(), row.necessity(), row.validFrom(),
					row.sortOrder(), row.defaultValue());
			boolean ownType = ORGANIZATION_SCOPE.equals(metatypeById.get(row.metatypeId()).scope());
			if (!ORGANIZATION_SCOPE.equals(row.scope()) || ownType) {
				ownMappings.computeIfAbsent(row.metatypeId(), (key) -> new ArrayList<>()).add(mapping);
			}
			else {
				additionMappings.computeIfAbsent(row.metatypeId(), (key) -> new ArrayList<>()).add(mapping);
			}
		}
		List<Metatype> metatypes = metatypeRows.stream()
			.filter((row) -> all || ORGANIZATION_SCOPE.equals(row.scope()))
			.map((row) -> new Metatype(row.id(), row.name(), row.abbreviation(), row.connection(),
					row.composition(), row.mentionableBeforeGoLive(), row.layerId(), row.baseId(), row.sortOrder(),
					constraints.getOrDefault(row.id(), List.of()), ownMappings.getOrDefault(row.id(), List.of()),
					origin(row.scope(), row.packageId())))
			.sorted(byName(Metatype::name, Metatype::id))
			.toList();
		List<Addition> additions = metatypeRows.stream()
			.filter((row) -> additionMappings.containsKey(row.id()))
			.sorted(byName(MetatypeRow::name, MetatypeRow::id))
			.map((row) -> new Addition(row.id(), additionMappings.get(row.id())))
			.toList();

		List<MandatoryConnection> mandatoryConnections = this.mandatoryStore.all()
			.stream()
			.map((rule) -> new MandatoryConnection(rule.id(), rule.metatypeId(), rule.connectionMetatypeId(),
					rule.direction(), rule.otherMetatypeId()))
			.sorted(java.util.Comparator.comparing((MandatoryConnection rule) -> rule.metatypeId().toString())
				.thenComparing((rule) -> rule.id().toString()))
			.toList();

		List<Viewpoint> viewpoints = viewpoints(viewpointRows, all, origins);
		OrganizationModels.Parts organization = organizationModel(metatypeIds);
		LineageModels.Parts lineage = lineageModel(metatypeIds);
		ContinuumModels.Parts continuum = continuumModel(metatypeIds, propertyIds, enumIds);
		List<LabelRow> labelRows = this.store.labels();
		List<DocumentCollection> documentCollections = documentCollections(metatypeIds, labelRows);

		// the labels, by locale and label key
		Set<UUID> labeled = new HashSet<>(origins.known());
		Map<String, Map<String, String>> packageLabels = new TreeMap<>();
		Map<String, Map<String, String>> organizationLabels = new TreeMap<>();
		Set<String> labelPackages = new HashSet<>();
		Set<UUID> labelElements = new HashSet<>();
		for (LabelRow row : labelRows) {
			Element element = element(row.entityType());
			if (element == null || !element.field().equals(row.field()) || !labeled.contains(row.entityId())) {
				continue;
			}
			String key = new LabelKey(element, row.entityId()).toString();
			if (ORGANIZATION_SCOPE.equals(row.scope())) {
				organizationLabels.computeIfAbsent(row.locale(), (locale) -> new TreeMap<>(BY_TEXT))
					.put(key, row.value());
				labelElements.add(row.entityId());
			}
			else if (all && IMPORTED_SCOPE.equals(row.scope())) {
				packageLabels.computeIfAbsent(row.locale(), (locale) -> new TreeMap<>(BY_TEXT)).put(key, row.value());
				labelPackages.add(row.packageId());
			}
		}

		// the packages the file carries or refers to
		Set<String> packageIds = new HashSet<>();
		if (all) {
			origins.packages().forEach(packageIds::add);
			viewpoints.forEach((viewpoint) -> addPackage(packageIds, viewpoint.origin()));
			packageIds.addAll(labelPackages);
		}
		else {
			References references = new References(origins, packageIds);
			properties.forEach((property) -> {
				references.add(property.categoryId());
				references.add(property.refMetatypeId());
			});
			metatypes.forEach((metatype) -> {
				references.add(metatype.layerId());
				references.add(metatype.baseId());
				metatype.constraints().forEach((constraint) -> references.add(constraint.allowedMetatypeId()));
				metatype.mappings().forEach((mapping) -> references.add(mapping.propertyId()));
			});
			additions.forEach((addition) -> {
				references.add(addition.metatypeId());
				addition.mappings().forEach((mapping) -> references.add(mapping.propertyId()));
			});
			mandatoryConnections.forEach((rule) -> references.add(rule.metatypeId(), rule.connectionMetatypeId(),
					rule.otherMetatypeId()));
			viewpoints.forEach((viewpoint) -> {
				viewpoint.metatypeIds().forEach(references::add);
				viewpoint.connectionTypeIds().forEach(references::add);
				viewpoint.mappings().forEach((mapping) -> references.add(mapping.metatypeId()));
				viewpoint.sizes().forEach((size) -> references.add(size.metatypeId()));
			});
			references.add(organization.orgUnit(), organization.role(), organization.person(),
					organization.belongsTo(), organization.performsRole(), organization.responsible());
			references.add(lineage.dataObject(), lineage.dataFlow(), lineage.carriesData(), lineage.dataInput(),
					lineage.dataOutput());
			for (ContinuumModels.Part part : ContinuumModels.Part.values()) {
				references.add(part.of(continuum));
			}
			documentCollections.forEach((collection) -> collection.metatypeIds().forEach(references::add));
			labelElements.forEach(references::add);
		}
		List<PackageRef> packages = packageIds.stream()
			.sorted(BY_TEXT)
			.map((packageId) -> new PackageRef(packageId, origins.version(packageId), origins.publisher(packageId)))
			.toList();

		return new Export(format, content, now, this.oeaVersion, slug, packages, layers, categories, properties,
				metatypes, viewpoints, additions, mandatoryConnections, organization, lineage, continuum, documentCollections,
				all ? packageLabels : null, organizationLabels);
	}

	private List<Viewpoint> viewpoints(List<ViewpointRow> rows, boolean all, Origins origins) {
		Map<UUID, List<UUID>> metatypes = group(this.store.viewpointMetatypes());
		Map<UUID, List<UUID>> connectionTypes = group(this.store.viewpointConnectionTypes());
		Map<UUID, List<ViewpointMapping>> mappings = new HashMap<>();
		for (ViewpointMappingRow row : this.store.viewpointMappings()) {
			mappings.computeIfAbsent(row.viewpointId(), (key) -> new ArrayList<>())
				.add(new ViewpointMapping(row.metatypeId(), row.notationElement(), row.visualHint()));
		}
		Map<UUID, List<ViewpointSize>> sizes = new HashMap<>();
		for (ViewpointSizeRow row : this.store.viewpointSizes()) {
			sizes.computeIfAbsent(row.viewpointId(), (key) -> new ArrayList<>())
				.add(new ViewpointSize(row.metatypeId(), row.width(), row.height(), row.length()));
		}
		List<Viewpoint> viewpoints = new ArrayList<>();
		for (ViewpointRow row : rows) {
			boolean imported = row.packageId() != null;
			if (!all && imported) {
				continue;
			}
			if (imported) {
				origins.version(row.packageId(), row.packageVersion());
			}
			viewpoints.add(new Viewpoint(row.id(), row.name(), row.description(), row.notation(),
					imported ? new Origin(IMPORTED_SCOPE, row.packageId()) : new Origin(ORGANIZATION_SCOPE, null),
					metatypes.getOrDefault(row.id(), List.of()), connectionTypes.getOrDefault(row.id(), List.of()),
					mappings.getOrDefault(row.id(), List.of()), sizes.getOrDefault(row.id(), List.of()),
					row.askNewParent(), row.defaultRouting()));
		}
		viewpoints.sort(byName(Viewpoint::name, Viewpoint::id));
		return viewpoints;
	}

	private OrganizationModels.Parts organizationModel(Set<UUID> metatypeIds) {
		OrganizationModels.Parts parts = this.organizationModels.get().parts();
		return new OrganizationModels.Parts(known(parts.orgUnit(), metatypeIds), known(parts.role(), metatypeIds),
				known(parts.person(), metatypeIds), known(parts.belongsTo(), metatypeIds),
				known(parts.performsRole(), metatypeIds), known(parts.responsible(), metatypeIds));
	}

	private LineageModels.Parts lineageModel(Set<UUID> metatypeIds) {
		LineageModels.Parts parts = this.lineageModels.get().parts();
		return new LineageModels.Parts(known(parts.dataObject(), metatypeIds), known(parts.dataFlow(), metatypeIds),
				known(parts.carriesData(), metatypeIds), known(parts.dataInput(), metatypeIds),
				known(parts.dataOutput(), metatypeIds));
	}

	/**
	 * The parts of the continuum model that name an element of the exported configuration; a part that names a retired
	 * property definition, one of its values or a metatype of a solution extension is unset, so that every reference of
	 * the file resolves.
	 */
	private ContinuumModels.Parts continuumModel(Set<UUID> metatypeIds, Set<UUID> propertyIds, Set<UUID> enumIds) {
		ContinuumModels.Parts parts = this.continuumModels.get().parts();
		ContinuumModels.Parts result = parts;
		for (ContinuumModels.Part part : ContinuumModels.Part.values()) {
			Set<UUID> resolvable = switch (part.kind()) {
				case ELEMENT_METATYPE, CONNECTION_METATYPE -> metatypeIds;
				case ENUM_VALUE -> enumIds;
				case ENUM_PROPERTY, TEXT_PROPERTY, DATE_PROPERTY -> propertyIds;
			};
			UUID id = part.of(parts);
			if (id != null && !resolvable.contains(id)) {
				result = result.with(part, null);
			}
		}
		return result;
	}

	private List<DocumentCollection> documentCollections(Set<UUID> metatypeIds, List<LabelRow> labelRows) {
		List<CollectionRow> rows = this.collections.list(true);
		List<UUID> ids = rows.stream().map(CollectionRow::id).toList();
		Map<UUID, List<UUID>> assigned = group(this.store.collectionMetatypes());
		Map<UUID, List<TemplateRow>> templates = this.collections.templates(ids);
		Map<UUID, UUID> collectionOfTemplate = new HashMap<>();
		Map<UUID, String> chapterOfTemplate = new HashMap<>();
		templates.forEach((collection, list) -> list.forEach((template) -> {
			collectionOfTemplate.put(template.id(), collection);
			chapterOfTemplate.put(template.id(), template.chapterId());
		}));
		// the translations by collection and locale
		Map<UUID, Map<String, CollectionTranslationBuilder>> translations = new HashMap<>();
		for (LabelRow row : labelRows) {
			if (!ORGANIZATION_SCOPE.equals(row.scope())) {
				continue;
			}
			if (DocumentCollectionStore.COLLECTION_LABELS.equals(row.entityType())) {
				translations.computeIfAbsent(row.entityId(), (key) -> new TreeMap<>())
					.computeIfAbsent(row.locale(), CollectionTranslationBuilder::new)
					.text(row.field(), row.value());
			}
			else if (DocumentCollectionStore.CHAPTER_LABELS.equals(row.entityType())
					&& collectionOfTemplate.containsKey(row.entityId())) {
				translations.computeIfAbsent(collectionOfTemplate.get(row.entityId()), (key) -> new TreeMap<>())
					.computeIfAbsent(row.locale(), CollectionTranslationBuilder::new)
					.chapter(chapterOfTemplate.get(row.entityId()), row.field(), row.value());
			}
		}
		List<DocumentCollection> result = new ArrayList<>();
		for (CollectionRow row : rows) {
			List<UUID> types = assigned.getOrDefault(row.id(), List.of())
				.stream()
				.filter(metatypeIds::contains)
				.toList();
			List<Chapter> chapters = templates.getOrDefault(row.id(), List.of())
				.stream()
				.sorted(Comparator.comparingInt(TemplateRow::position))
				.map((template) -> new Chapter(template.chapterId(), template.title(), template.prompt(),
						template.position()))
				.toList();
			List<CollectionTranslation> translated = translations.getOrDefault(row.id(), Map.of())
				.values()
				.stream()
				.map(CollectionTranslationBuilder::build)
				.toList();
			result.add(new DocumentCollection(row.id(), row.name(), row.description(), row.baseLocale(),
					row.archivedAt() != null, types, chapters, translated));
		}
		result.sort(byName(DocumentCollection::name, DocumentCollection::id));
		return result;
	}

	/** Collects the translated texts of one collection into one locale. */
	private static final class CollectionTranslationBuilder {

		private final String locale;

		private String name;

		private String description;

		private final Map<String, String[]> chapters = new TreeMap<>(BY_TEXT);

		CollectionTranslationBuilder(String locale) {
			this.locale = locale;
		}

		void text(String field, String value) {
			if ("name".equals(field)) {
				this.name = value;
			}
			else if ("description".equals(field)) {
				this.description = value;
			}
		}

		void chapter(String chapterId, String field, String value) {
			String[] texts = this.chapters.computeIfAbsent(chapterId, (key) -> new String[2]);
			if ("title".equals(field)) {
				texts[0] = value;
			}
			else if ("prompt".equals(field)) {
				texts[1] = value;
			}
		}

		CollectionTranslation build() {
			List<ChapterTranslation> translated = new ArrayList<>();
			this.chapters.forEach((chapterId, texts) -> {
				if (texts[0] != null || texts[1] != null) {
					translated.add(new ChapterTranslation(chapterId, texts[0], texts[1]));
				}
			});
			return new CollectionTranslation(this.locale, this.name, this.description, translated);
		}

	}

	/** The origins of the elements of the instance and the versions of the packages. */
	private static final class Origins {

		private final Map<UUID, Origin> byId = new HashMap<>();

		private final Map<String, String> versions = new HashMap<>();

		private final Map<String, String> imported;

		private final Map<String, String> publishers;

		Origins(Map<String, String> imported, Map<String, String> publishers) {
			this.imported = imported;
			this.publishers = publishers;
		}

		/** The publisher recorded at the last import of the package. */
		String publisher(String packageId) {
			return this.publishers.getOrDefault(packageId, UNKNOWN_PUBLISHER);
		}

		void add(UUID id, String scope, String packageId, String packageVersion) {
			this.byId.put(id, new Origin(scope, packageId));
			if (packageId != null) {
				version(packageId, packageVersion);
			}
		}

		/** An element that has the origin of another one. */
		void alias(UUID id, UUID of) {
			this.byId.put(id, this.byId.get(of));
		}

		/** Records the version the elements of a package were imported with. */
		void version(String packageId, String packageVersion) {
			this.versions.merge(packageId, packageVersion, (first, second) -> first);
		}

		Origin of(UUID id) {
			return this.byId.get(id);
		}

		Collection<UUID> known() {
			return this.byId.keySet();
		}

		Collection<String> packages() {
			return this.versions.keySet();
		}

		/** The version of the last import of the package, else the one its elements carry. */
		String version(String packageId) {
			String version = this.imported.get(packageId);
			return (version != null) ? version : this.versions.get(packageId);
		}

	}

	/** Collects the packages the own content of the file refers to. */
	private static final class References {

		private final Origins origins;

		private final Set<String> packageIds;

		References(Origins origins, Set<String> packageIds) {
			this.origins = origins;
			this.packageIds = packageIds;
		}

		void add(UUID... ids) {
			for (UUID id : ids) {
				if (id != null) {
					Origin origin = this.origins.of(id);
					if (origin != null) {
						addPackage(this.packageIds, origin);
					}
				}
			}
		}

	}

	private static void addPackage(Set<String> packageIds, Origin origin) {
		if (IMPORTED_SCOPE.equals(origin.scope())) {
			packageIds.add(origin.packageId());
		}
	}

	private static Origin origin(String scope, String packageId) {
		return new Origin(scope, IMPORTED_SCOPE.equals(scope) ? packageId : null);
	}

	private static Element element(String entityType) {
		return switch (entityType) {
			case "metatype", "property_category", "property_def", "enum_value", "architecture_layer" ->
				Element.ofColumn(entityType);
			default -> null;
		};
	}

	private static UUID known(UUID id, Set<UUID> resolvable) {
		return (id != null && resolvable.contains(id)) ? id : null;
	}

	private static <T> Set<UUID> ids(Collection<T> rows, Function<T, UUID> id) {
		Set<UUID> ids = new HashSet<>();
		rows.forEach((row) -> ids.add(id.apply(row)));
		return ids;
	}

	private static Map<UUID, List<UUID>> group(List<AssignmentRow> rows) {
		Map<UUID, List<UUID>> grouped = new HashMap<>();
		rows.forEach((row) -> grouped.computeIfAbsent(row.ownerId(), (key) -> new ArrayList<>()).add(row.metatypeId()));
		return grouped;
	}

	/** Named elements by lower-case name, then ID (design D4). */
	private static <T> Comparator<T> byName(Function<T, String> name, Function<T, UUID> id) {
		return Comparator.comparing((T element) -> name.apply(element).toLowerCase(Locale.ROOT), BY_TEXT)
			.thenComparing((T element) -> id.apply(element).toString(), BY_TEXT);
	}

}
