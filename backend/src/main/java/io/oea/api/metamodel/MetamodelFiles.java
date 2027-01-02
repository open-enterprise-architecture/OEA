package io.oea.api.metamodel;

import io.oea.api.generated.model.ImportMetamodelPackageRequest;
import io.oea.api.generated.model.MetamodelExport;
import io.oea.api.generated.model.MetamodelExportCategory;
import io.oea.api.generated.model.MetamodelExportCollection;
import io.oea.api.generated.model.MetamodelExportContinuumModel;
import io.oea.api.generated.model.MetamodelExportLayer;
import io.oea.api.generated.model.MetamodelExportLineageModel;
import io.oea.api.generated.model.MetamodelExportMapping;
import io.oea.api.generated.model.MetamodelExportMetatype;
import io.oea.api.generated.model.MetamodelExportOrganizationModel;
import io.oea.api.generated.model.MetamodelExportPropertyDefinition;
import io.oea.api.generated.model.MetamodelExportViewpoint;
import io.oea.app.metamodel.ContinuumModels;
import io.oea.app.metamodel.LabelKey;
import io.oea.app.metamodel.LineageModels;
import io.oea.app.metamodel.MetamodelExporter;
import io.oea.app.metamodel.MetamodelExporter.Export;
import io.oea.app.metamodel.MetamodelExporter.Origin;
import io.oea.app.metamodel.MetamodelFile;
import io.oea.app.metamodel.MetamodelFileRejectedException;
import io.oea.app.metamodel.MetamodelFileRejectedException.Reason;
import io.oea.app.metamodel.OrganizationModels;
import io.oea.app.metamodel.PackageDefinition;
import io.oea.app.metamodel.ViewpointFile;
import io.oea.app.shared.ContinuumPackageReader;
import io.oea.app.shared.ContinuumPackageReader.Kind;
import io.oea.app.shared.ContinuumPackageReader.Node;
import io.oea.app.shared.ContinuumPackageReader.Parsed;
import io.oea.app.shared.ContinuumPackageRejectedException;
import io.oea.app.shared.ContinuumPackageRejectedException.PackageError;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Path;
import jakarta.validation.Validator;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Reads a metamodel file (change us-033-metamodel-file-import, design D1, D8): the safe reader of the content
 * package import (no anchors, aliases, tags or merge keys, bounded depth), the kind by content, the contract's
 * constraints through bean validation, and the mapping of the generated model to the records of the import. Every
 * problem is reported with the line of the value, at most 100 of them.
 */
@Component
public class MetamodelFiles {

	/** The value of {@code format} in the head of an export. */
	static final String EXPORT_FORMAT = "oea-metamodel-export";

	private static final JsonMapper JSON = JsonMapper.shared();

	private final ContinuumPackageReader reader;

	private final Validator validator;

	public MetamodelFiles(Validator validator, @Value("${oea.metamodel.import.max-size:10MB}") DataSize maxSize) {
		this.reader = new ContinuumPackageReader(maxSize.toBytes());
		this.validator = validator;
	}

	/**
	 * Reads the file.
	 *
	 * @throws MetamodelFileRejectedException with the errors if the file is not a valid export or package
	 */
	public MetamodelFile read(byte[] content, String fileName) {
		Parsed parsed = parse(content, fileName);
		Node root = parsed.root();
		if (root.kind() != Kind.OBJECT) {
			throw reject(parsed, "/", "INVALID_VALUE", "The file must hold one object.");
		}
		JsonNode tree = tree(root);
		Node format = root.get("format");
		if (format != null && EXPORT_FORMAT.equals(format.scalar())) {
			return export(content, parsed, tree);
		}
		if (root.get("packageId") != null) {
			return packageFile(content, parsed, tree);
		}
		if (format != null && ViewpointFile.FORMAT.equals(format.scalar())) {
			throw reject(parsed, "/format", "UNKNOWN_FILE", "The file holds one viewpoint (format: "
					+ ViewpointFile.FORMAT + "). Import it with \"Import viewpoint\" in the section Viewpoints.");
		}
		throw reject(parsed, "/", "UNKNOWN_FILE",
				"The file is neither an OEA metamodel export (format: " + EXPORT_FORMAT + ") nor a metamodel package.");
	}

	/**
	 * Reads the bytes with the safe reader.
	 *
	 * @throws MetamodelFileRejectedException with the errors if the file is not readable
	 */
	Parsed parse(byte[] content, String fileName) {
		Parsed parsed;
		try {
			parsed = this.reader.read(content, fileName);
		}
		catch (ContinuumPackageRejectedException ex) {
			throw MetamodelFileRejectedException.of(Reason.INVALID_FILE, ex.getErrors());
		}
		if (!parsed.errors().isEmpty()) {
			throw MetamodelFileRejectedException.of(Reason.INVALID_FILE, parsed.errors());
		}
		return parsed;
	}

	private MetamodelFile export(byte[] content, Parsed parsed, JsonNode tree) {
		Node version = parsed.root().get("formatVersion");
		if (version == null || !MetamodelExportFiles.FORMAT_VERSION.equals(version.scalar())) {
			throw reject(parsed, "/formatVersion", "UNSUPPORTED_FORMAT_VERSION",
					"Only the format version " + MetamodelExportFiles.FORMAT_VERSION + " is supported.");
		}
		MetamodelExport model = bind(parsed, tree, MetamodelExport.class);
		validate(parsed, model, null);
		labelErrors(parsed, model.getI18nBundles(), "/i18nBundles");
		labelErrors(parsed, model.getOrganizationI18nBundles(), "/organizationI18nBundles");
		return new MetamodelFile(MetamodelFile.EXPORT, content, map(model), null);
	}

	private MetamodelFile packageFile(byte[] content, Parsed parsed, JsonNode tree) {
		ImportMetamodelPackageRequest request = bind(parsed, tree, ImportMetamodelPackageRequest.class);
		validate(parsed, request, null);
		PackageDefinition definition = MetamodelPackages.definition(request);
		return new MetamodelFile(MetamodelFile.PACKAGE, content, null, definition);
	}

	// ── binding and validation ────────────────────────────────────────────────

	static JsonNode tree(Node node) {
		JsonNodeFactory factory = JSON.getNodeFactory();
		return switch (node.kind()) {
			case OBJECT -> {
				ObjectNode object = factory.objectNode();
				node.fields().forEach((name, member) -> object.set(name, tree(member)));
				yield object;
			}
			case ARRAY -> {
				var array = factory.arrayNode();
				node.items().forEach((item) -> array.add(tree(item)));
				yield array;
			}
			case STRING -> factory.stringNode(node.text());
			case BOOLEAN -> factory.booleanNode(Boolean.parseBoolean(node.text()));
			case NUMBER -> factory.numberNode(new BigDecimal(node.text()));
			case NULL -> factory.nullNode();
		};
	}

	<T> T bind(Parsed parsed, JsonNode tree, Class<T> type) {
		List<PackageError> empty = new ArrayList<>();
		emptyItems(parsed, tree, "", empty);
		if (!empty.isEmpty()) {
			throw MetamodelFileRejectedException.of(Reason.INVALID_FILE, empty);
		}
		try {
			return JSON.treeToValue(tree, type);
		}
		catch (JacksonException ex) {
			String pointer = ex.getPath().stream().map((reference) -> (reference.getIndex() >= 0)
					? "/" + reference.getIndex() : (reference.getPropertyName() != null) ? "/" + reference.getPropertyName() : "")
				.reduce("", String::concat);
			throw reject(parsed, pointer.isEmpty() ? "/" : pointer, "INVALID_VALUE",
					ex.getOriginalMessage().lines().findFirst().orElse("The value is invalid."));
		}
	}

	/** No list of the formats holds an empty item; the bean validation of the generated model does not check it. */
	private static void emptyItems(Parsed parsed, JsonNode node, String pointer, List<PackageError> errors) {
		if (node.isArray()) {
			for (int i = 0; i < node.size(); i++) {
				String item = pointer + "/" + i;
				if (node.get(i).isNull()) {
					errors.add(new PackageError(parsed.lineOf(item), item, "INVALID_VALUE",
							"A list must not hold an empty item."));
				}
				else {
					emptyItems(parsed, node.get(i), item, errors);
				}
			}
		}
		else if (node.isObject()) {
			node.properties()
				.forEach((member) -> emptyItems(parsed, member.getValue(), pointer + "/" + member.getKey(), errors));
		}
	}

	void validate(Parsed parsed, Object model, String prefix) {
		List<PackageError> errors = new ArrayList<>();
		for (ConstraintViolation<Object> violation : this.validator.validate(model)) {
			String pointer = pointer(violation.getPropertyPath());
			errors.add(new PackageError(parsed.lineOf(pointer), pointer, "CONTRACT_VIOLATION",
					violation.getMessage()));
		}
		if (!errors.isEmpty()) {
			errors.sort((a, b) -> a.field().compareTo(b.field()));
			throw MetamodelFileRejectedException.of(Reason.INVALID_FILE, errors);
		}
	}

	private static String pointer(Path path) {
		StringBuilder pointer = new StringBuilder();
		for (Path.Node node : path) {
			// the index or key of a container element belongs to the node of the element, before its property
			if (node.getIndex() != null) {
				pointer.append('/').append(node.getIndex());
			}
			else if (node.getKey() != null) {
				pointer.append('/').append(node.getKey());
			}
			if (node.getName() != null && node.getKind() == jakarta.validation.ElementKind.PROPERTY) {
				pointer.append('/').append(node.getName());
			}
		}
		return pointer.isEmpty() ? "/" : pointer.toString();
	}

	/** The keys of the labels are label keys, the locales are offered ones, the texts have at most 200 characters. */
	private void labelErrors(Parsed parsed, Map<String, Map<String, String>> bundles, String base) {
		if (bundles == null) {
			return;
		}
		List<PackageError> errors = new ArrayList<>();
		bundles.forEach((locale, bundle) -> {
			if (!LabelKey.LOCALES.contains(locale)) {
				String pointer = base + "/" + locale;
				errors.add(new PackageError(parsed.lineOf(pointer), pointer, "INVALID_VALUE",
						"The locale must be one of de, en, fr, it."));
				return;
			}
			bundle.forEach((key, text) -> {
				String pointer = base + "/" + locale + "/" + key;
				if (LabelKey.parse(key).isEmpty()) {
					errors.add(new PackageError(parsed.lineOf(pointer), pointer, "INVALID_VALUE",
							"The key is not a label key."));
				}
				else if (text == null || text.isBlank() || text.length() > LabelKey.MAXIMUM_LENGTH) {
					errors.add(new PackageError(parsed.lineOf(pointer), pointer, "INVALID_VALUE",
							"A label has 1 to " + LabelKey.MAXIMUM_LENGTH + " characters."));
				}
			});
		});
		if (!errors.isEmpty()) {
			throw MetamodelFileRejectedException.of(Reason.INVALID_FILE, errors);
		}
	}

	static MetamodelFileRejectedException reject(Parsed parsed, String pointer, String code, String message) {
		return MetamodelFileRejectedException.of(Reason.INVALID_FILE,
				List.of(new PackageError(parsed.lineOf(pointer), pointer, code, message)));
	}

	// ── mapping to the records of the import ──────────────────────────────────

	static Export map(MetamodelExport model) {
		return new Export("file", model.getContent().getValue(), model.getExportedAt().toInstant(),
				model.getOeaVersion(), model.getSourceInstance(),
				list(model.getPackages(),
						(ref) -> new MetamodelExporter.PackageRef(ref.getPackageId(), ref.getVersion(),
								ref.getPublisher())),
				list(model.getArchitectureLayers(), MetamodelFiles::layer),
				list(model.getPropertyCategories(), MetamodelFiles::category),
				list(model.getPropertyDefinitions(), MetamodelFiles::property),
				list(model.getMetatypes(), MetamodelFiles::metatype),
				list(model.getViewpoints(), MetamodelFiles::viewpoint),
				list(model.getPackageAdditions(),
						(addition) -> new MetamodelExporter.Addition(addition.getMetatypeId(),
								list(addition.getPropertyMappings(), MetamodelFiles::mapping))),
				list(model.getMandatoryConnections(),
						(rule) -> new MetamodelExporter.MandatoryConnection(rule.getId(), rule.getMetatypeId(),
								rule.getConnectionMetatypeId(), rule.getDirection().getValue(), rule.getOtherMetatypeId())),
				organizationModel(model.getOrganizationModel()), lineageModel(model.getLineageModel()),
				continuumModel(model.getContinuumModel()),
				list(model.getDocumentCollections(), MetamodelFiles::collection),
				(model.getI18nBundles() != null) ? model.getI18nBundles() : Map.of(),
				(model.getOrganizationI18nBundles() != null) ? model.getOrganizationI18nBundles() : Map.of());
	}

	private static Origin origin(String scope, String packageId) {
		return new Origin(scope, packageId);
	}

	private static MetamodelExporter.Layer layer(MetamodelExportLayer layer) {
		return new MetamodelExporter.Layer(layer.getId(), layer.getName(), layer.getSortOrder(),
				origin(layer.getScope().getValue(), layer.getPackageId()));
	}

	private static MetamodelExporter.Category category(MetamodelExportCategory category) {
		return new MetamodelExporter.Category(category.getId(), category.getName(), category.getDescription(),
				category.getSortOrder(), origin(category.getScope().getValue(), category.getPackageId()));
	}

	private static MetamodelExporter.Property property(MetamodelExportPropertyDefinition property) {
		return new MetamodelExporter.Property(property.getId(), property.getName(), property.getDataType().getValue(),
				property.getCategoryId(), property.getRefMetatypeId(), property.getMaxLength(), property.getMinValue(),
				property.getMaxValue(), property.getPattern(),
				list(property.getEnumValues(),
						(value) -> new MetamodelExporter.EnumValue(value.getId(), value.getValue(),
								value.getSortOrder())),
				origin(property.getScope().getValue(), property.getPackageId()));
	}

	private static MetamodelExporter.Mapping mapping(MetamodelExportMapping mapping) {
		return new MetamodelExporter.Mapping(mapping.getId(), mapping.getPropertyDefinitionId(),
				mapping.getNecessity().getValue(), mapping.getValidFrom(), mapping.getSortOrder(),
				mapping.getDefaultValue());
	}

	private static MetamodelExporter.Metatype metatype(MetamodelExportMetatype metatype) {
		return new MetamodelExporter.Metatype(metatype.getId(), metatype.getName(), metatype.getAbbreviation(),
				metatype.getIsConnection(), metatype.getIsComposition(), metatype.getMentionableBeforeGoLive(),
				metatype.getArchitectureLayerId(), metatype.getBaseMetatypeId(), metatype.getSortOrder(),
				list(metatype.getConnectionConstraints(),
						(constraint) -> new MetamodelExporter.Constraint(constraint.getDirection().getValue(),
								constraint.getAllowedMetatypeId())),
				list(metatype.getPropertyMappings(), MetamodelFiles::mapping),
				origin(metatype.getScope().getValue(), metatype.getPackageId()));
	}

	static MetamodelExporter.Viewpoint viewpoint(MetamodelExportViewpoint viewpoint) {
		return new MetamodelExporter.Viewpoint(viewpoint.getId(), viewpoint.getName(), viewpoint.getDescription(),
				viewpoint.getNotation().getValue(), origin(viewpoint.getScope().getValue(), viewpoint.getPackageId()),
				viewpoint.getMetatypeIds(), viewpoint.getConnectionTypeIds(),
				list(viewpoint.getMappings(),
						(mapping) -> new MetamodelExporter.ViewpointMapping(mapping.getMetatypeId(),
								mapping.getNotationElement(), mapping.getVisualHint())),
				list(viewpoint.getSizes(),
						(size) -> new MetamodelExporter.ViewpointSize(size.getMetatypeId(), size.getWidth(),
								size.getHeight(), size.getLength())),
				viewpoint.getAskNewParent(), viewpoint.getDefaultRouting().getValue());
	}

	private static MetamodelExporter.DocumentCollection collection(MetamodelExportCollection collection) {
		return new MetamodelExporter.DocumentCollection(collection.getId(), collection.getName(),
				collection.getDescription(), collection.getBaseLocale().getValue(), collection.getArchived(),
				collection.getMetatypeIds(),
				list(collection.getChapters(),
						(chapter) -> new MetamodelExporter.Chapter(chapter.getChapterId(), chapter.getTitle(),
								chapter.getPrompt(), chapter.getPosition())),
				list(collection.getTranslations(),
						(text) -> new MetamodelExporter.CollectionTranslation(text.getLocale().getValue(),
								text.getName(), text.getDescription(),
								list(text.getChapters(),
										(chapter) -> new MetamodelExporter.ChapterTranslation(chapter.getChapterId(),
												chapter.getTitle(), chapter.getPrompt())))));
	}

	private static OrganizationModels.Parts organizationModel(MetamodelExportOrganizationModel model) {
		if (model == null) {
			return new OrganizationModels.Parts(null, null, null, null, null, null);
		}
		return new OrganizationModels.Parts(model.getOrgUnit(), model.getRole(), model.getPerson(),
				model.getBelongsTo(), model.getPerformsRole(), model.getResponsible());
	}

	private static LineageModels.Parts lineageModel(MetamodelExportLineageModel model) {
		if (model == null) {
			return new LineageModels.Parts(null, null, null, null, null);
		}
		return new LineageModels.Parts(model.getDataObject(), model.getDataFlow(), model.getCarriesData(),
				model.getDataInput(), model.getDataOutput());
	}

	private static ContinuumModels.Parts continuumModel(MetamodelExportContinuumModel model) {
		if (model == null) {
			return new ContinuumModels.Parts(null, null, null, null, null, null, null, null, null, null, null, null,
					null, null, null, null, null, null, null, null, null, null, null, null, null, null);
		}
		return new ContinuumModels.Parts(model.getAbb(), model.getSbb(), model.getRefines(), model.getImplements(),
				model.getInstanceOf(), model.getConformsTo(), model.getContinuumLevel(), model.getIndustryLevel(),
				model.getIndustry(), model.getGovernanceStatus(), model.getProhibitedStatus(), model.getPattern(),
				model.getReferenceArchitecture(), model.getComposedOf(), model.getRelatedTo(), model.getProblem(),
				model.getArchitectureGovernanceStatus(), model.getApprovedStatus(), model.getDeprecatedStatus(),
				model.getTrmCategory(), model.getClassifiedIn(), model.getPreferredStandard(),
				model.getAcceptedAlternative(), model.getDeprecatedOption(), model.getEvaluationCriteria(),
				model.getLastReviewed());
	}

	static <S, T> List<T> list(List<S> source, Function<S, T> mapper) {
		return (source != null) ? source.stream().filter(Objects::nonNull).map(mapper).toList() : List.of();
	}

}
