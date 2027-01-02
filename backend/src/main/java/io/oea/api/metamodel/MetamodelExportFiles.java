package io.oea.api.metamodel;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.oea.api.generated.model.DiagramEdgeRouting;
import io.oea.api.generated.model.MetamodelExport;
import io.oea.api.generated.model.MetamodelExportAddition;
import io.oea.api.generated.model.MetamodelExportCategory;
import io.oea.api.generated.model.MetamodelExportChapter;
import io.oea.api.generated.model.MetamodelExportChapterTranslation;
import io.oea.api.generated.model.MetamodelExportCollection;
import io.oea.api.generated.model.MetamodelExportCollectionTranslation;
import io.oea.api.generated.model.MetamodelExportConstraint;
import io.oea.api.generated.model.MetamodelExportContinuumModel;
import io.oea.api.generated.model.MetamodelExportEnumValue;
import io.oea.api.generated.model.MetamodelExportLayer;
import io.oea.api.generated.model.MetamodelExportLineageModel;
import io.oea.api.generated.model.MetamodelExportMandatoryConnection;
import io.oea.api.generated.model.MetamodelExportMapping;
import io.oea.api.generated.model.MetamodelExportMetatype;
import io.oea.api.generated.model.MetamodelExportOrganizationModel;
import io.oea.api.generated.model.MetamodelExportPackage;
import io.oea.api.generated.model.MetamodelExportPropertyDefinition;
import io.oea.api.generated.model.MetamodelExportViewpoint;
import io.oea.api.generated.model.MetamodelScope;
import io.oea.api.generated.model.ViewpointMapping;
import io.oea.api.generated.model.ViewpointNotation;
import io.oea.api.generated.model.ViewpointSize;
import io.oea.app.metamodel.MetamodelExporter;
import io.oea.app.metamodel.MetamodelExporter.Export;
import io.oea.app.metamodel.MetamodelExporter.Origin;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.function.Function;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.dataformat.yaml.YAMLMapper;
import tools.jackson.dataformat.yaml.YAMLWriteFeature;

/**
 * The file of the export of the metamodel configuration (change us-078-metamodel-export, design D5, D7): maps the
 * result of the export to the generated model {@code MetamodelExport} and writes it as YAML or JSON. Absent optional
 * fields are left out, the keys have the order of the schema, YAML strings are quoted so that {@code No}, {@code 1.0}
 * or {@code 2026-01-01} stay texts, and the YAML starts with a comment line naming the instance, the time and the
 * OEA version.
 */
final class MetamodelExportFiles {

	/** The value of {@code format} in the head of the file. */
	static final String FORMAT = "oea-metamodel-export";

	/** The version of the format. */
	static final String FORMAT_VERSION = "1.0";

	private static final JsonInclude.Value NON_NULL = JsonInclude.Value.construct(JsonInclude.Include.NON_NULL,
			JsonInclude.Include.NON_NULL);

	private static final JsonMapper JSON = JsonMapper.builder()
		.changeDefaultPropertyInclusion((inclusion) -> NON_NULL)
		.enable(SerializationFeature.INDENT_OUTPUT)
		.build();

	// every string is quoted (MINIMIZE_QUOTES stays off): a text is never read as a boolean, number or date
	private static final YAMLMapper YAML = YAMLMapper.builder()
		.changeDefaultPropertyInclusion((inclusion) -> NON_NULL)
		.disable(YAMLWriteFeature.WRITE_DOC_START_MARKER)
		.enable(YAMLWriteFeature.INDENT_ARRAYS_WITH_INDICATOR)
		.build();

	private MetamodelExportFiles() {
	}

	/** The file to hand out. */
	record File(String filename, String contentType, byte[] body) {
	}

	/** The file of the export in the format it names. */
	static File file(Export export) {
		MetamodelExport model = model(export);
		boolean yaml = "yaml".equals(export.format());
		String date = export.exportedAt().atOffset(ZoneOffset.UTC).toLocalDate().toString();
		String name = "oea-metamodel-" + export.sourceInstance() + "-" + date + (yaml ? ".yaml" : ".json");
		String comment = "# OEA metamodel export | instance: " + export.sourceInstance() + " | exported: "
				+ DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(model.getExportedAt()) + " | oea-version: "
				+ export.oeaVersion().replaceAll("[\\r\\n]", " ") + "\n";
		return write(model, yaml, name, comment);
	}

	/** The model as a JSON file, or as a YAML file that starts with the comment line. */
	static File write(Object model, boolean yaml, String name, String comment) {
		if (!yaml) {
			return new File(name, "application/json", JSON.writeValueAsBytes(model));
		}
		byte[] content = YAML.writeValueAsBytes(model);
		byte[] head = comment.getBytes(StandardCharsets.UTF_8);
		byte[] body = new byte[head.length + content.length];
		System.arraycopy(head, 0, body, 0, head.length);
		System.arraycopy(content, 0, body, head.length, content.length);
		return new File(name, "application/yaml", body);
	}

	static MetamodelExport model(Export export) {
		MetamodelExport model = new MetamodelExport(FORMAT, FORMAT_VERSION,
				OffsetDateTime.ofInstant(export.exportedAt().truncatedTo(ChronoUnit.SECONDS), ZoneOffset.UTC),
				export.oeaVersion(), export.sourceInstance(), MetamodelExport.ContentEnum.fromValue(export.content()),
				list(export.packages(), (ref) -> new MetamodelExportPackage(ref.packageId(), ref.version(), ref.publisher())),
				list(export.layers(), MetamodelExportFiles::layer),
				list(export.categories(), MetamodelExportFiles::category),
				list(export.properties(), MetamodelExportFiles::property),
				list(export.metatypes(), MetamodelExportFiles::metatype),
				list(export.viewpoints(), MetamodelExportFiles::viewpoint),
				list(export.additions(), (addition) -> new MetamodelExportAddition(addition.metatypeId(),
						list(addition.mappings(), MetamodelExportFiles::mapping))),
				list(export.mandatoryConnections(),
						(rule) -> new MetamodelExportMandatoryConnection(rule.id(), rule.metatypeId(),
								rule.connectionMetatypeId(),
								MetamodelExportMandatoryConnection.DirectionEnum.fromValue(rule.direction()))
							.otherMetatypeId(rule.otherMetatypeId())),
				organizationModel(export.organizationModel()), lineageModel(export.lineageModel()),
				continuumModel(export.continuumModel()),
				list(export.documentCollections(), MetamodelExportFiles::collection), export.organizationLabels());
		model.setI18nBundles(export.packageLabels());
		return model;
	}

	private static MetamodelExportLayer layer(MetamodelExporter.Layer layer) {
		MetamodelExportLayer result = new MetamodelExportLayer(layer.id(), layer.name(), layer.sortOrder(),
				scope(layer.origin()));
		return result.packageId(layer.origin().packageId());
	}

	private static MetamodelExportCategory category(MetamodelExporter.Category category) {
		MetamodelExportCategory result = new MetamodelExportCategory(category.id(), category.name(),
				category.sortOrder(), scope(category.origin()));
		return result.description(category.description()).packageId(category.origin().packageId());
	}

	private static MetamodelExportPropertyDefinition property(MetamodelExporter.Property property) {
		MetamodelExportPropertyDefinition result = new MetamodelExportPropertyDefinition(property.id(),
				property.name(), MetamodelExportPropertyDefinition.DataTypeEnum.fromValue(property.dataType()),
				list(property.enumValues(),
						(value) -> new MetamodelExportEnumValue(value.id(), value.value(), value.sortOrder())),
				scope(property.origin()));
		return result.categoryId(property.categoryId())
			.refMetatypeId(property.refMetatypeId())
			.maxLength(property.maxLength())
			.minValue(property.minValue())
			.maxValue(property.maxValue())
			.pattern(property.pattern())
			.packageId(property.origin().packageId());
	}

	private static MetamodelExportMapping mapping(MetamodelExporter.Mapping mapping) {
		MetamodelExportMapping result = new MetamodelExportMapping(mapping.id(), mapping.propertyId(),
				MetamodelExportMapping.NecessityEnum.fromValue(mapping.necessity()), mapping.validFrom(),
				mapping.sortOrder());
		return result.defaultValue(mapping.defaultValue());
	}

	private static MetamodelExportMetatype metatype(MetamodelExporter.Metatype metatype) {
		MetamodelExportMetatype result = new MetamodelExportMetatype(metatype.id(), metatype.name(),
				metatype.connection(), metatype.composition(), metatype.mentionableBeforeGoLive(),
				metatype.sortOrder(), scope(metatype.origin()),
				list(metatype.constraints(),
						(constraint) -> new MetamodelExportConstraint(
								MetamodelExportConstraint.DirectionEnum.fromValue(constraint.direction()),
								constraint.allowedMetatypeId())),
				list(metatype.mappings(), MetamodelExportFiles::mapping));
		return result.abbreviation(metatype.abbreviation())
			.architectureLayerId(metatype.layerId())
			.baseMetatypeId(metatype.baseId())
			.packageId(metatype.origin().packageId());
	}

	static MetamodelExportViewpoint viewpoint(MetamodelExporter.Viewpoint viewpoint) {
		MetamodelExportViewpoint result = new MetamodelExportViewpoint(viewpoint.id(), viewpoint.name(),
				ViewpointNotation.fromValue(viewpoint.notation()),
				MetamodelExportViewpoint.ScopeEnum.fromValue(viewpoint.origin().scope()), viewpoint.metatypeIds(),
				viewpoint.connectionTypeIds(),
				list(viewpoint.mappings(),
						(mapping) -> new ViewpointMapping(mapping.metatypeId(), mapping.notationElement())
							.visualHint(mapping.visualHint())),
				list(viewpoint.sizes(),
						(size) -> new ViewpointSize(size.metatypeId()).width(size.width())
							.height(size.height())
							.length(size.length())),
				DiagramEdgeRouting.fromValue(viewpoint.defaultRouting()));
		return result.description(viewpoint.description())
			.packageId(viewpoint.origin().packageId())
			.askNewParent(viewpoint.askNewParent());
	}

	private static MetamodelExportOrganizationModel organizationModel(
			io.oea.app.metamodel.OrganizationModels.Parts parts) {
		return new MetamodelExportOrganizationModel().orgUnit(parts.orgUnit())
			.role(parts.role())
			.person(parts.person())
			.belongsTo(parts.belongsTo())
			.performsRole(parts.performsRole())
			.responsible(parts.responsible());
	}

	private static MetamodelExportLineageModel lineageModel(io.oea.app.metamodel.LineageModels.Parts parts) {
		return new MetamodelExportLineageModel().dataObject(parts.dataObject())
			.dataFlow(parts.dataFlow())
			.carriesData(parts.carriesData())
			.dataInput(parts.dataInput())
			.dataOutput(parts.dataOutput());
	}

	private static MetamodelExportContinuumModel continuumModel(io.oea.app.metamodel.ContinuumModels.Parts parts) {
		return new MetamodelExportContinuumModel().abb(parts.abb())
			.sbb(parts.sbb())
			.refines(parts.refines())
			._implements(parts.implementsType())
			._instanceOf(parts.instanceOf())
			.conformsTo(parts.conformsTo())
			.continuumLevel(parts.continuumLevel())
			.industryLevel(parts.industryLevel())
			.industry(parts.industry())
			.governanceStatus(parts.governanceStatus())
			.prohibitedStatus(parts.prohibitedStatus())
			.pattern(parts.pattern())
			.referenceArchitecture(parts.referenceArchitecture())
			.composedOf(parts.composedOf())
			.relatedTo(parts.relatedTo())
			.problem(parts.problem())
			.architectureGovernanceStatus(parts.architectureGovernanceStatus())
			.approvedStatus(parts.approvedStatus())
			.deprecatedStatus(parts.deprecatedStatus())
			.trmCategory(parts.trmCategory())
			.classifiedIn(parts.classifiedIn())
			.preferredStandard(parts.preferredStandard())
			.acceptedAlternative(parts.acceptedAlternative())
			.deprecatedOption(parts.deprecatedOption())
			.evaluationCriteria(parts.evaluationCriteria())
			.lastReviewed(parts.lastReviewed());
	}

	private static MetamodelExportCollection collection(MetamodelExporter.DocumentCollection collection) {
		return new MetamodelExportCollection(collection.id(), collection.name(), collection.description(),
				MetamodelExportCollection.BaseLocaleEnum.fromValue(collection.baseLocale()), collection.archived(),
				collection.metatypeIds(),
				list(collection.chapters(),
						(chapter) -> new MetamodelExportChapter(chapter.chapterId(), chapter.title(), chapter.prompt(),
								chapter.position())),
				list(collection.translations(), MetamodelExportFiles::translation));
	}

	private static MetamodelExportCollectionTranslation translation(MetamodelExporter.CollectionTranslation text) {
		return new MetamodelExportCollectionTranslation(
				MetamodelExportCollectionTranslation.LocaleEnum.fromValue(text.locale()),
				list(text.chapters(),
						(chapter) -> new MetamodelExportChapterTranslation(chapter.chapterId()).title(chapter.title())
							.prompt(chapter.prompt())))
			.name(text.name())
			.description(text.description());
	}

	static MetamodelScope scope(Origin origin) {
		return MetamodelScope.fromValue(origin.scope());
	}

	static <S, T> List<T> list(List<S> source, Function<S, T> mapper) {
		return source.stream().map(mapper).toList();
	}

}
