package io.oea.api.metamodel;

import io.oea.api.generated.model.ImportMetamodelPackageRequest;
import io.oea.api.generated.model.ImportResult;
import io.oea.api.generated.model.ImportResultConflictListInner;
import io.oea.api.generated.model.MetamodelPackageContinuumModel;
import io.oea.api.generated.model.MetamodelPackageLineageModel;
import io.oea.api.generated.model.MetamodelPackageOrganizationModel;
import io.oea.api.generated.model.MetatypeDetail;
import io.oea.api.generated.model.MetatypePropertyMapping;
import io.oea.api.generated.model.PackageArchitectureLayer;
import io.oea.api.generated.model.PackageViewpoint;
import io.oea.api.generated.model.PropertyCategory;
import io.oea.api.generated.model.PropertyDefinitionDetail;
import io.oea.api.generated.model.PropertyEnumValue;
import io.oea.app.metamodel.ContinuumModels;
import io.oea.app.metamodel.LineageModels;
import io.oea.app.metamodel.PackageDefinition;
import io.oea.app.metamodel.PackageImporter;
import io.oea.app.metamodel.OrganizationModels;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import tools.jackson.databind.json.JsonMapper;

/** Mapping between the contract's package format (ADR-026) and the import (design D2, D3). */
final class MetamodelPackages {

	private MetamodelPackages() {
	}

	static PackageDefinition definition(ImportMetamodelPackageRequest request) {
		List<String> unsupported = new ArrayList<>();
		if (!empty(request.getShapeAssignments())) {
			unsupported.add("shapeAssignments");
		}
		return new PackageDefinition(request.getPackageId(), request.getPackageVersion(), request.getPublisher(),
				(request.getStrategy() != null) ? request.getStrategy().getValue() : null, unsupported,
				list(request.getPropertyCategories()).stream().map(MetamodelPackages::category).toList(),
				list(request.getPropertyDefinitions()).stream().map(MetamodelPackages::property).toList(),
				list(request.getMetatypes()).stream().map(MetamodelPackages::metatype).toList(),
				labels(request.getI18nBundles()),
				list(request.getViewpoints()).stream().map(MetamodelPackages::viewpoint).toList(),
				list(request.getArchitectureLayers()).stream().map(MetamodelPackages::layer).toList(),
				organizationModel(request.getOrganizationModel()), lineageModel(request.getLineageModel()),
				continuumModel(request.getContinuumModel()));
	}

	private static ContinuumModels.Parts continuumModel(MetamodelPackageContinuumModel model) {
		if (model == null) {
			return new ContinuumModels.Parts(null, null, null, null, null, null, null, null, null, null, null, null, null,
					null, null, null, null, null, null, null, null, null, null, null, null, null);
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

	private static LineageModels.Parts lineageModel(MetamodelPackageLineageModel model) {
		if (model == null) {
			return new LineageModels.Parts(null, null, null, null, null);
		}
		return new LineageModels.Parts(model.getDataObject(), model.getDataFlow(), model.getCarriesData(),
				model.getDataInput(), model.getDataOutput());
	}

	private static OrganizationModels.Parts organizationModel(MetamodelPackageOrganizationModel model) {
		if (model == null) {
			return new OrganizationModels.Parts(null, null, null, null, null, null);
		}
		return new OrganizationModels.Parts(model.getOrgUnit(), model.getRole(), model.getPerson(),
				model.getBelongsTo(), model.getPerformsRole(), model.getResponsible());
	}

	private static PackageDefinition.Layer layer(PackageArchitectureLayer layer) {
		return new PackageDefinition.Layer(layer.getId(), layer.getName(),
				Objects.requireNonNullElse(layer.getSortOrder(), 0));
	}

	private static PackageDefinition.Viewpoint viewpoint(PackageViewpoint viewpoint) {
		return new PackageDefinition.Viewpoint(viewpoint.getId(), viewpoint.getName(), viewpoint.getDescription(),
				viewpoint.getNotation().getValue(), list(viewpoint.getMetatypeIds()),
				list(viewpoint.getConnectionTypeIds()),
				list(viewpoint.getMappings()).stream()
					.map((mapping) -> new PackageDefinition.ViewpointMapping(mapping.getMetatypeId(),
							mapping.getNotationElement(), mapping.getVisualHint()))
					.toList(),
				list(viewpoint.getSizes()).stream()
					.map((size) -> new PackageDefinition.ViewpointSize(size.getMetatypeId(), size.getWidth(),
							size.getHeight(), size.getLength()))
					.toList(),
				viewpoint.getAskNewParent(),
				(viewpoint.getDefaultRouting() == null) ? "orthogonal" : viewpoint.getDefaultRouting().getValue());
	}

	private static Map<String, Map<String, String>> labels(Map<String, Map<String, String>> bundles) {
		Map<String, Map<String, String>> labels = new LinkedHashMap<>();
		if (bundles != null) {
			bundles.forEach((locale, bundle) -> labels.put(locale, (bundle != null) ? bundle : Map.of()));
		}
		return labels;
	}

	/** A package in the contract format, e.g. a shipped starter package. */
	static ImportMetamodelPackageRequest read(byte[] content) {
		return JsonMapper.shared().readValue(content, ImportMetamodelPackageRequest.class);
	}

	static ImportResult result(PackageImporter.Outcome outcome) {
		return new ImportResult(ImportResult.StatusEnum.COMPLETED, outcome.created(), outcome.updated(), 0)
			.batchId(outcome.batchId())
			.labelCount(outcome.labels())
			.viewpointsCreated(outcome.viewpointsCreated())
			.viewpointsUpdated(outcome.viewpointsUpdated())
			.viewpointsDeleted(outcome.viewpointsDeleted())
			.diagramsDeleted(outcome.diagramsDeleted())
			.layersCreated(outcome.layersCreated())
			.layersUpdated(outcome.layersUpdated())
			.layersDeleted(outcome.layersDeleted())
			.layerAssignmentsCleared(outcome.layerAssignmentsCleared())
			.organizationModelFilled(outcome.organizationModelFilled().stream()
				.map(ImportResult.OrganizationModelFilledEnum::fromValue)
				.toList())
			.lineageModelFilled(outcome.lineageModelFilled().stream()
				.map(ImportResult.LineageModelFilledEnum::fromValue)
				.toList())
			.continuumModelFilled(outcome.continuumModelFilled().stream()
				.map(ImportResult.ContinuumModelFilledEnum::fromValue)
				.toList())
			.conflictList(List.of());
	}

	private static PackageDefinition.Category category(PropertyCategory category) {
		return new PackageDefinition.Category(category.getId(), category.getName(), category.getDescription(),
				Objects.requireNonNullElse(category.getSortOrder(), 0));
	}

	private static PackageDefinition.Property property(PropertyDefinitionDetail property) {
		return new PackageDefinition.Property(property.getId(), property.getName(),
				(property.getDataType() != null) ? property.getDataType().getValue() : null,
				(property.getCategory() != null) ? property.getCategory().getId() : null,
				(property.getRefMetatype() != null) ? property.getRefMetatype().getId() : null, property.getMaxLength(),
				property.getMinValue(), property.getMaxValue(), property.getPattern(),
				list(property.getEnumValues()).stream().map(MetamodelPackages::enumValue).toList());
	}

	private static PackageDefinition.EnumValue enumValue(PropertyEnumValue value) {
		return new PackageDefinition.EnumValue(value.getId(), value.getValue(),
				Objects.requireNonNullElse(value.getSortOrder(), 0));
	}

	private static PackageDefinition.Metatype metatype(MetatypeDetail metatype) {
		return new PackageDefinition.Metatype(metatype.getId(), metatype.getName(), metatype.getAbbreviation(),
				Boolean.TRUE.equals(metatype.getIsConnection()), Objects.requireNonNullElse(metatype.getSortOrder(), 0),
				metatype.getBaseMetatypeId(),
				list(metatype.getPropertyMappings()).stream().map(MetamodelPackages::mapping).toList(),
				allowed(metatype, "source"), allowed(metatype, "target"),
				Boolean.TRUE.equals(metatype.getIsComposition()), metatype.getArchitectureLayerId(),
				Boolean.TRUE.equals(metatype.getMentionableBeforeGoLive()));
	}

	/** The allowed metatypes of a connection metatype in one direction (us-036-connection-metatypes D2). */
	private static List<UUID> allowed(MetatypeDetail metatype, String direction) {
		return list(metatype.getConnectionConstraints()).stream()
			.filter((constraint) -> constraint.getDirection() != null
					&& direction.equals(constraint.getDirection().getValue()))
			.map((constraint) -> (constraint.getAllowedMetatype() != null) ? constraint.getAllowedMetatype().getId()
					: null)
			.toList();
	}

	private static PackageDefinition.Mapping mapping(MetatypePropertyMapping mapping) {
		return new PackageDefinition.Mapping(mapping.getId(),
				(mapping.getPropertyDefinition() != null) ? mapping.getPropertyDefinition().getId() : null,
				(mapping.getNecessity() != null) ? mapping.getNecessity().getValue() : null, mapping.getValidFrom(),
				Objects.requireNonNullElse(mapping.getSortOrder(), 0));
	}

	private static <T> List<T> list(List<T> values) {
		return (values != null) ? values : List.of();
	}

	private static boolean empty(List<?> values) {
		return values == null || values.isEmpty();
	}

	static boolean empty(Map<?, ?> values) {
		return values == null || values.isEmpty();
	}

}
