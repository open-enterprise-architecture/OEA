package io.oea.app.metamodel;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Rules of a metamodel package beyond the contract schema (design D2, D3): element counts,
 * unique identifiers and names, references within the package, derived SQL column names and
 * unsupported content.
 */
public final class PackageValidator {

	static final int MAXIMUM_ELEMENTS = 10_000;

	/** Maximum number of architecture layers of a package (and of the instance). */
	static final int MAXIMUM_LAYERS = ArchitectureLayers.MAXIMUM_LAYERS;

	private static final Pattern PACKAGE_ID = Pattern.compile("^[a-z0-9][a-z0-9-]{1,62}$");

	private static final Set<String> DATA_TYPES = Set.of("string", "integer", "boolean", "enum", "reference", "date",
			"url", "text");

	private static final Set<String> NECESSITIES = Set.of("mandatory", "warning", "optional");

	private PackageValidator() {
	}

	/** The checks of {@link #validate(PackageDefinition)} plus the rules of the notation mappings. */
	public static void validate(PackageDefinition definition, NotationCatalog catalog) {
		validate(definition);
		for (int i = 0; i < definition.viewpoints().size(); i++) {
			PackageDefinition.Viewpoint viewpoint = definition.viewpoints().get(i);
			List<io.oea.core.metamodel.ViewpointStore.MappingRow> mappings = viewpoint.mappings()
				.stream()
				.map((m) -> new io.oea.core.metamodel.ViewpointStore.MappingRow(m.metatypeId(), m.notationElement(),
						m.visualHint()))
				.toList();
			List<io.oea.core.metamodel.ViewpointStore.SizeRow> sizes = viewpoint.sizes()
				.stream()
				.map((s) -> new io.oea.core.metamodel.ViewpointStore.SizeRow(s.metatypeId(), s.width(), s.height(),
						s.length()))
				.toList();
			ViewpointSizes
				.problem(Set.copyOf(viewpoint.metatypeIds()), Set.copyOf(viewpoint.connectionTypeIds()), sizes)
				.ifPresent((problem) -> {
					throw new InvalidPackageException("invalid-package",
							"/viewpoints/" + index(definition, viewpoint) + "/sizes", problem);
				});
			ViewpointMappings
				.problem(catalog, viewpoint.notation(), Set.copyOf(viewpoint.metatypeIds()),
						Set.copyOf(viewpoint.connectionTypeIds()), mappings)
				.ifPresent((problem) -> {
					throw new InvalidPackageException("invalid-package", "/viewpoints/" + index(definition, viewpoint),
							problem);
				});
		}
	}

	private static int index(PackageDefinition definition, PackageDefinition.Viewpoint viewpoint) {
		return definition.viewpoints().indexOf(viewpoint);
	}

	public static void validate(PackageDefinition definition) {
		if (definition.strategy() != null && !"merge".equals(definition.strategy())) {
			throw unsupported("/strategy", "The strategy '" + definition.strategy() + "' is not supported yet.");
		}
		if (!definition.unsupportedSections().isEmpty()) {
			String section = definition.unsupportedSections().get(0);
			throw unsupported("/" + section, "The package section '" + section + "' is not supported yet.");
		}
		require(definition.packageId() != null && PACKAGE_ID.matcher(definition.packageId()).matches(), "/packageId",
				"The package identifier is missing or invalid.");
		require(notBlank(definition.version()), "/packageVersion", "The package version is missing.");
		require(notBlank(definition.publisher()), "/publisher", "The publisher is missing.");
		limit(definition.categories(), "/propertyCategories");
		limit(definition.properties(), "/propertyDefinitions");
		limit(definition.metatypes(), "/metatypes");

		Set<UUID> ids = new HashSet<>();
		Set<UUID> layerIds = new HashSet<>();
		require(definition.layers().size() <= MAXIMUM_LAYERS, "/architectureLayers",
				"A package has at most " + MAXIMUM_LAYERS + " architecture layers.");
		Set<String> layerNames = new HashSet<>();
		for (int i = 0; i < definition.layers().size(); i++) {
			PackageDefinition.Layer layer = definition.layers().get(i);
			String pointer = "/architectureLayers/" + i;
			require(layer.id() != null && ids.add(layer.id()), pointer + "/id", "Missing or duplicate identifier.");
			require(notBlank(layer.name()) && layer.name().strip().length() <= ArchitectureLayers.NAME_MAX_LENGTH
					&& layerNames.add(key(layer.name())), pointer + "/name",
					"Missing, too long or duplicate layer name.");
			require(layer.sortOrder() >= 0, pointer + "/sortOrder", "The order is negative.");
			layerIds.add(layer.id());
		}
		Set<String> categoryNames = new HashSet<>();
		Set<UUID> categoryIds = new HashSet<>();
		for (int i = 0; i < definition.categories().size(); i++) {
			PackageDefinition.Category category = definition.categories().get(i);
			String pointer = "/propertyCategories/" + i;
			require(category.id() != null && ids.add(category.id()), pointer + "/id", "Missing or duplicate identifier.");
			require(notBlank(category.name()) && categoryNames.add(key(category.name())), pointer + "/name",
					"Missing or duplicate category name.");
			categoryIds.add(category.id());
		}
		Set<UUID> metatypeIds = new HashSet<>();
		definition.metatypes().forEach((metatype) -> metatypeIds.add(metatype.id()));
		Set<String> propertyNames = new HashSet<>();
		Set<String> columns = new HashSet<>();
		Set<UUID> propertyIds = new HashSet<>();
		for (int i = 0; i < definition.properties().size(); i++) {
			PackageDefinition.Property property = definition.properties().get(i);
			String pointer = "/propertyDefinitions/" + i;
			require(property.id() != null && ids.add(property.id()), pointer + "/id", "Missing or duplicate identifier.");
			require(notBlank(property.name()) && propertyNames.add(key(property.name())), pointer + "/name",
					"Missing or duplicate property name.");
			require(DATA_TYPES.contains(property.dataType()), pointer + "/dataType", "Unknown data type.");
			String column = StorageNames.derive(property.name());
			require(StorageNames.usable(column) && columns.add(column),
					pointer + "/name", "The name '" + property.name() + "' gives the SQL column name '" + column
							+ "', which is invalid, reserved or used twice.");
			require(property.categoryId() == null || categoryIds.contains(property.categoryId()),
					pointer + "/category", "The category is not part of the package.");
			require("reference".equals(property.dataType()) == (property.refMetatypeId() != null),
					pointer + "/refMetatype", "A reference property needs a metatype, other types none.");
			require(property.refMetatypeId() == null || metatypeIds.contains(property.refMetatypeId()),
					pointer + "/refMetatype", "The referenced metatype is not part of the package.");
			require("enum".equals(property.dataType()) == !property.enumValues().isEmpty(), pointer + "/enumValues",
					"An enum property needs values, other types none.");
			limit(property.enumValues(), pointer + "/enumValues");
			Set<String> values = new HashSet<>();
			for (int j = 0; j < property.enumValues().size(); j++) {
				PackageDefinition.EnumValue value = property.enumValues().get(j);
				require(value.id() != null && ids.add(value.id()) && notBlank(value.value())
						&& values.add(value.value()), pointer + "/enumValues/" + j,
						"Missing or duplicate enum value or identifier.");
			}
			propertyIds.add(property.id());
		}
		Set<String> metatypeNames = new HashSet<>();
		int compositions = 0;
		for (int i = 0; i < definition.metatypes().size(); i++) {
			PackageDefinition.Metatype metatype = definition.metatypes().get(i);
			String pointer = "/metatypes/" + i;
			require(metatype.id() != null && ids.add(metatype.id()), pointer + "/id", "Missing or duplicate identifier.");
			require(notBlank(metatype.name()) && metatype.name().length() <= 100 && metatypeNames.add(key(metatype.name())),
					pointer + "/name", "Missing, too long or duplicate metatype name.");
			require(metatype.abbreviation() == null || metatype.abbreviation().length() <= 10, pointer + "/abbreviation",
					"The abbreviation has more than 10 characters.");
			require(metatype.architectureLayerId() == null || layerIds.contains(metatype.architectureLayerId()),
					pointer + "/architectureLayerId", "The architecture layer is not part of the package.");
			require(!metatype.id().equals(metatype.baseMetatypeId()), pointer + "/baseMetatypeId",
					"A metatype cannot be its own base type.");
			require(metatype.connection() || (metatype.allowedSources().isEmpty() && metatype.allowedTargets().isEmpty()),
					pointer + "/connectionConstraints", "Only connection metatypes have allowed sources and targets.");
			require(!metatype.mentionableBeforeGoLive() || !metatype.connection(), pointer + "/mentionableBeforeGoLive",
					"Only an element metatype can be mentionable before the go-live.");
			require(!metatype.composition() || metatype.connection(), pointer + "/isComposition",
					"Only a connection metatype can be the composition.");
			if (metatype.composition()) {
				compositions++;
				require(compositions == 1, pointer + "/isComposition", "A package has at most one composition metatype.");
			}
			require(!metatype.allowedSources().contains(null) && !metatype.allowedTargets().contains(null),
					pointer + "/connectionConstraints", "A constraint needs a direction and an allowed metatype.");
			limit(metatype.mappings(), pointer + "/propertyMappings");
			for (int j = 0; j < metatype.mappings().size(); j++) {
				PackageDefinition.Mapping mapping = metatype.mappings().get(j);
				String mappingPointer = pointer + "/propertyMappings/" + j;
				require(mapping.id() != null && ids.add(mapping.id()), mappingPointer + "/id",
						"Missing or duplicate identifier.");
				require(propertyIds.contains(mapping.propertyDefinitionId()), mappingPointer + "/propertyDefinition",
						"The property definition is not part of the package.");
				require(NECESSITIES.contains(mapping.necessity()) && mapping.validFrom() != null, mappingPointer,
						"Necessity or validity date missing.");
			}
		}
		noCycles(definition);
		sameKindOfBase(definition);
		labels(definition);
		viewpoints(definition);
		organizationModel(definition);
		lineageModel(definition);
		continuumModel(definition);
	}

	/** Each part of the organization model names a metatype of the package of the right kind. */
	private static void organizationModel(PackageDefinition definition) {
		for (OrganizationModels.Part part : OrganizationModels.Part.values()) {
			UUID id = part.of(definition.organizationModel());
			if (id == null) {
				continue;
			}
			boolean found = definition.metatypes()
				.stream()
				.anyMatch((metatype) -> metatype.id().equals(id) && metatype.connection() == part.connection());
			require(found, "/organizationModel/" + part.field(), "The part " + part.field() + " must name a "
					+ (part.connection() ? "connection" : "element") + " metatype of the package.");
		}
	}

	/** Each part of the lineage model names a metatype of the package of the right kind. */
	private static void lineageModel(PackageDefinition definition) {
		for (LineageModels.Part part : LineageModels.Part.values()) {
			UUID id = part.of(definition.lineageModel());
			if (id == null) {
				continue;
			}
			boolean found = definition.metatypes()
				.stream()
				.anyMatch((metatype) -> metatype.id().equals(id) && metatype.connection() == part.connection());
			require(found, "/lineageModel/" + part.field(), "The part " + part.field() + " must name a "
					+ (part.connection() ? "connection" : "element") + " metatype of the package.");
		}
	}

	/**
	 * Each part of the continuum model names an element of the package of the right kind: a metatype,
	 * a property definition of the right data type, or an enum value of the package property of its
	 * property part (us-107-continuum-building-blocks D3).
	 */
	private static void continuumModel(PackageDefinition definition) {
		for (ContinuumModels.Part part : ContinuumModels.Part.values()) {
			UUID id = part.of(definition.continuumModel());
			if (id == null) {
				continue;
			}
			String pointer = "/continuumModel/" + part.field();
			boolean found = switch (part.kind()) {
				case ELEMENT_METATYPE, CONNECTION_METATYPE -> definition.metatypes()
					.stream()
					.anyMatch((metatype) -> metatype.id().equals(id)
							&& metatype.connection() == (part.kind() == ContinuumModels.Kind.CONNECTION_METATYPE));
				case ENUM_PROPERTY -> definition.properties()
					.stream()
					.anyMatch((property) -> property.id().equals(id) && "enum".equals(property.dataType()));
				case TEXT_PROPERTY -> definition.properties()
					.stream()
					.anyMatch((property) -> property.id().equals(id)
							&& ("string".equals(property.dataType()) || "text".equals(property.dataType())));
				case DATE_PROPERTY -> definition.properties()
					.stream()
					.anyMatch((property) -> property.id().equals(id) && "date".equals(property.dataType()));
				case ENUM_VALUE -> {
					UUID property = part.property().of(definition.continuumModel());
					yield property != null && definition.properties()
						.stream()
						.filter((candidate) -> candidate.id().equals(property))
						.anyMatch((candidate) -> candidate.enumValues()
							.stream()
							.anyMatch((value) -> id.equals(value.id())));
				}
			};
			require(found, pointer, "The part " + part.field() + " must name " + switch (part.kind()) {
				case ELEMENT_METATYPE -> "an element metatype";
				case CONNECTION_METATYPE -> "a connection metatype";
				case ENUM_PROPERTY -> "an enum property";
				case TEXT_PROPERTY -> "a string or text property";
				case DATE_PROPERTY -> "a date property";
				case ENUM_VALUE -> "a value of the property of " + part.property().field();
			} + " of the package.");
		}
	}

	private static final Pattern VISUAL_HINT = Pattern.compile("^#[0-9a-fA-F]{6}$");

	private static final Set<String> NOTATIONS = Set.of("generic", "archimate3", "uml", "bpmn2");

	private static final Set<String> ROUTINGS = Set.of("straight", "curved", "orthogonal");

	/**
	 * Applies the limits of a viewpoint written through the API, because the package path does not
	 * pass the contract checks of {@code ViewpointWrite} (design D8 of us-091-viewpoint-notations).
	 * The messages do not repeat package content.
	 */
	private static void viewpoints(PackageDefinition definition) {
		limit(definition.viewpoints(), "/viewpoints");
		Set<UUID> viewpointIds = new HashSet<>();
		Set<String> names = new HashSet<>();
		for (int i = 0; i < definition.viewpoints().size(); i++) {
			PackageDefinition.Viewpoint viewpoint = definition.viewpoints().get(i);
			String pointer = "/viewpoints/" + i;
			require(viewpoint.id() != null && viewpointIds.add(viewpoint.id()), pointer + "/id",
					"Missing or duplicate identifier.");
			require(notBlank(viewpoint.name()) && viewpoint.name().strip().length() <= 255
					&& names.add(key(viewpoint.name())), pointer + "/name",
					"The viewpoint name is missing, longer than 255 characters or not unique in the package.");
			require(viewpoint.description() == null || viewpoint.description().length() <= 1000,
					pointer + "/description", "The description has more than 1000 characters.");
			require(NOTATIONS.contains(viewpoint.notation()), pointer + "/notation", "Unknown notation.");
			require(ROUTINGS.contains(viewpoint.defaultRouting()),
					pointer + "/defaultRouting", "The course is straight, curved or orthogonal.");
			require(!viewpoint.metatypeIds().isEmpty() && viewpoint.metatypeIds().size() <= 500
					&& !viewpoint.metatypeIds().contains(null), pointer + "/metatypeIds",
					"A viewpoint needs 1 to 500 metatypes.");
			require(viewpoint.connectionTypeIds().size() <= 500 && !viewpoint.connectionTypeIds().contains(null),
					pointer + "/connectionTypeIds", "A viewpoint allows at most 500 connection types.");
			require(viewpoint.mappings().size() <= 1000, pointer + "/mappings",
					"A viewpoint has at most 1000 mappings.");
			for (PackageDefinition.ViewpointMapping mapping : viewpoint.mappings()) {
				require(mapping.metatypeId() != null && notBlank(mapping.notationElement())
						&& mapping.notationElement().length() <= 100, pointer + "/mappings",
						"A mapping needs a metatype and an element key of at most 100 characters.");
				require(mapping.visualHint() == null || VISUAL_HINT.matcher(mapping.visualHint()).matches(),
						pointer + "/mappings", "The visual hint is not of the form #rrggbb.");
			}
			require(viewpoint.sizes().size() <= 1000, pointer + "/sizes", "A viewpoint has at most 1000 sizes.");
			for (PackageDefinition.ViewpointSize size : viewpoint.sizes()) {
				require(size.metatypeId() != null, pointer + "/sizes", "A size needs a metatype.");
			}
		}
	}

	/** Labels name only elements of the package, in a supported locale (us-140-dynamic-labels D5). */
	private static void labels(PackageDefinition definition) {
		Map<LabelKey.Element, Set<UUID>> own = new EnumMap<>(LabelKey.Element.class);
		own.put(LabelKey.Element.PROPERTY_CATEGORY, new HashSet<>());
		own.put(LabelKey.Element.PROPERTY_DEF, new HashSet<>());
		own.put(LabelKey.Element.ENUM_VALUE, new HashSet<>());
		own.put(LabelKey.Element.METATYPE, new HashSet<>());
		own.put(LabelKey.Element.ARCHITECTURE_LAYER, new HashSet<>());
		definition.layers().forEach((layer) -> own.get(LabelKey.Element.ARCHITECTURE_LAYER).add(layer.id()));
		definition.categories().forEach((category) -> own.get(LabelKey.Element.PROPERTY_CATEGORY).add(category.id()));
		definition.metatypes().forEach((metatype) -> own.get(LabelKey.Element.METATYPE).add(metatype.id()));
		for (PackageDefinition.Property property : definition.properties()) {
			own.get(LabelKey.Element.PROPERTY_DEF).add(property.id());
			property.enumValues().forEach((value) -> own.get(LabelKey.Element.ENUM_VALUE).add(value.id()));
		}
		int count = 0;
		for (Map.Entry<String, Map<String, String>> bundle : definition.labels().entrySet()) {
			String pointer = "/i18nBundles/" + bundle.getKey();
			require(LabelKey.LOCALES.contains(bundle.getKey()), pointer, "Unsupported locale.");
			for (Map.Entry<String, String> label : bundle.getValue().entrySet()) {
				String labelPointer = pointer + "/" + label.getKey();
				LabelKey key = LabelKey.parse(label.getKey())
					.orElseThrow(() -> new InvalidPackageException("invalid-package", labelPointer,
							"Malformed label key."));
				require(own.get(key.element()).contains(key.id()), labelPointer,
						"The label names an element that is not part of the package.");
				require(notBlank(label.getValue()) && label.getValue().strip().length() <= LabelKey.MAXIMUM_LENGTH,
						labelPointer, "The label is empty or longer than " + LabelKey.MAXIMUM_LENGTH + " characters.");
				count++;
			}
		}
		require(count <= MAXIMUM_ELEMENTS * 4, "/i18nBundles", "Too many labels.");
	}

	/** A base type within the package has the same kind (us-036-connection-metatypes D2). */
	private static void sameKindOfBase(PackageDefinition definition) {
		Map<UUID, Boolean> connection = new HashMap<>();
		definition.metatypes().forEach((metatype) -> connection.put(metatype.id(), metatype.connection()));
		for (int i = 0; i < definition.metatypes().size(); i++) {
			PackageDefinition.Metatype metatype = definition.metatypes().get(i);
			Boolean base = connection.get(metatype.baseMetatypeId());
			require(base == null || base == metatype.connection(), "/metatypes/" + i + "/baseMetatypeId",
					"The base type is not of the same kind (connection or element).");
		}
	}

	/** Base types within the package form no cycle (us-032-metatype-editing D4). */
	private static void noCycles(PackageDefinition definition) {
		Map<UUID, UUID> bases = new HashMap<>();
		definition.metatypes().stream().filter((metatype) -> metatype.baseMetatypeId() != null)
			.forEach((metatype) -> bases.put(metatype.id(), metatype.baseMetatypeId()));
		for (int i = 0; i < definition.metatypes().size(); i++) {
			Set<UUID> seen = new HashSet<>();
			for (UUID type = definition.metatypes().get(i).id(); type != null; type = bases.get(type)) {
				require(seen.add(type), "/metatypes/" + i + "/baseMetatypeId", "The base types form a cycle.");
			}
		}
	}

	private static String key(String name) {
		return name.strip().toLowerCase(Locale.ROOT);
	}

	private static boolean notBlank(String value) {
		return value != null && !value.isBlank();
	}

	private static void limit(List<?> elements, String pointer) {
		require(elements.size() <= MAXIMUM_ELEMENTS, pointer, "More than " + MAXIMUM_ELEMENTS + " elements.");
	}

	private static void require(boolean condition, String pointer, String message) {
		if (!condition) {
			throw new InvalidPackageException("invalid-package", pointer, message);
		}
	}

	private static InvalidPackageException unsupported(String pointer, String message) {
		return new InvalidPackageException("unsupported-package-content", pointer, message);
	}

}
