package io.oea.api.metamodel;

import io.oea.api.IfMatch;
import io.oea.api.ContractViolationResponse;
import io.oea.api.generated.MetamodelApi;
import io.oea.api.generated.model.SolutionDecision;
import io.oea.api.generated.model.AllowedConnectionResult;
import io.oea.api.generated.model.ArchitectureLayer;
import io.oea.api.generated.model.ArchitectureLayerWrite;
import io.oea.api.generated.model.DocumentChapterTemplate;
import io.oea.api.generated.model.DocumentCollection;
import io.oea.api.generated.model.DocumentCollectionMetatype;
import io.oea.api.generated.model.DocumentCollectionTemplate;
import io.oea.api.generated.model.DocumentCollectionTemplateImport;
import io.oea.api.generated.model.DocumentCollectionWrite;
import io.oea.api.generated.model.DocumentLocale;
import io.oea.api.generated.model.AllowedConnectionResultOptionsInner;
import io.oea.api.generated.model.CreateEnumValueRequest;
import io.oea.api.generated.model.AuditActorType;
import io.oea.api.generated.model.MetamodelChange;
import io.oea.api.generated.model.MetamodelChangeActor;
import io.oea.api.generated.model.MetamodelChangeKind;
import io.oea.api.generated.model.MetamodelChangePage;
import io.oea.api.generated.model.MetamodelConfiguration;
import io.oea.api.generated.model.PageMeta;
import io.oea.api.generated.model.MetamodelConfigurationCreate;
import io.oea.api.generated.model.MetamodelConfigurationUpdate;
import io.oea.api.generated.model.MetamodelEditMode;
import io.oea.api.generated.model.MetamodelScope;
import io.oea.api.generated.model.MetamodelLabel;
import io.oea.api.generated.model.MetamodelLabelsUpdate;
import io.oea.api.generated.model.MetatypeDetail;
import io.oea.api.generated.model.MetatypeDetailAllOfConnectionConstraints;
import io.oea.api.generated.model.MandatoryConnection;
import io.oea.api.generated.model.MandatoryConnectionWrite;
import io.oea.api.generated.model.MetatypePropertyMapping;
import io.oea.api.generated.model.MetatypePropertyMappingWrite;
import io.oea.api.generated.model.MetatypePropertyMappingWriteDefaultValue;
import io.oea.api.generated.model.MetatypeMentionBeforeGoLive;
import io.oea.api.generated.model.MetatypeParallelChanges;
import io.oea.api.generated.model.MetatypeReimportPolicy;
import io.oea.api.generated.model.MetatypeSummary;
import io.oea.api.generated.model.MetatypeWrite;
import io.oea.api.generated.model.PropertyCategory;
import io.oea.api.generated.model.PropertyCategoryWrite;
import io.oea.api.generated.model.PropertyDefinitionDetail;
import io.oea.api.generated.model.PropertyDefinitionWrite;
import io.oea.api.generated.model.PropertyEnumValue;
import io.oea.api.generated.model.ReimportPolicy;
import io.oea.api.generated.model.SourcePackage;
import io.oea.app.metamodel.SolutionImpact;
import io.oea.app.metamodel.AllowedConnections;
import io.oea.app.metamodel.ArchitectureLayers;
import io.oea.app.metamodel.DocumentCollections;
import io.oea.app.metamodel.MetamodelChanges;
import io.oea.app.metamodel.MetamodelConfigurations;
import io.oea.app.metamodel.MetamodelLabels;
import io.oea.app.metamodel.MetatypeCatalog;
import io.oea.app.metamodel.MetatypeEditing;
import io.oea.app.metamodel.ContinuumModels;
import io.oea.app.metamodel.LineageModels;
import io.oea.app.metamodel.OrganizationModels;
import io.oea.app.metamodel.PropertyDefinitions;
import io.oea.app.metamodel.MandatoryConnectionRules;
import io.oea.app.metamodel.PropertyMappings;
import io.oea.app.metamodel.MentionSettings;
import io.oea.app.metamodel.ParallelChangeSettings;
import io.oea.app.metamodel.ReimportPolicies;
import io.oea.app.security.OeaPrincipal;
import io.oea.config.security.ConditionsEnforcedByHandler;
import io.oea.config.security.OeaAuthentication;
import java.math.BigDecimal;
import java.net.URI;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.RestController;

/**
 * Reading and editing the metamodel (design D8 of us-033-import-metamodel, design D1 to D9 of
 * us-032-metatype-editing).
 */
@RestController
public class MetamodelController implements MetamodelApi {


	private final MetatypeCatalog catalog;

	private final MetatypeEditing metatypes;

	private final PropertyDefinitions properties;

	private final PropertyMappings mappings;

	private final ReimportPolicies policies;

	private final MetamodelLabels labels;

	private final AllowedConnections allowedConnections;

	private final MetamodelConfigurations configurations;

	private final MetamodelChanges changes;

	private final ParallelChangeSettings parallelChanges;

	private final MentionSettings mentionSettings;

	private final ArchitectureLayers layers;

	private final OrganizationModels organizationModels;

	private final LineageModels lineageModels;

	private final ContinuumModels continuumModels;

	private final DocumentCollections documentCollections;

	private final MandatoryConnectionRules mandatoryConnections;

	public MetamodelController(MetatypeCatalog catalog, MetatypeEditing metatypes, PropertyDefinitions properties,
			PropertyMappings mappings, ReimportPolicies policies, MetamodelLabels labels,
			AllowedConnections allowedConnections, MetamodelConfigurations configurations, MetamodelChanges changes,
			ParallelChangeSettings parallelChanges, MentionSettings mentionSettings, ArchitectureLayers layers, OrganizationModels organizationModels,
			LineageModels lineageModels, ContinuumModels continuumModels, DocumentCollections documentCollections,
			MandatoryConnectionRules mandatoryConnections) {
		this.mandatoryConnections = mandatoryConnections;
		this.documentCollections = documentCollections;
		this.organizationModels = organizationModels;
		this.lineageModels = lineageModels;
		this.continuumModels = continuumModels;
		this.layers = layers;
		this.parallelChanges = parallelChanges;
		this.mentionSettings = mentionSettings;
		this.configurations = configurations;
		this.changes = changes;
		this.labels = labels;
		this.allowedConnections = allowedConnections;
		this.catalog = catalog;
		this.metatypes = metatypes;
		this.properties = properties;
		this.mappings = mappings;
		this.policies = policies;
	}

	@Override
	public ResponseEntity<MetamodelChangePage> listMetamodelChanges(String kind, String actorRef,
			LocalDate from, LocalDate to, UUID batchId, Integer page, Integer pageSize) {
		int number = (page != null) ? page : 0;
		int size = (pageSize != null) ? pageSize : 50;
		MetamodelChanges.Page result = this.changes.list(new MetamodelChanges.Query(
				kind, actorRef, from, to, batchId), number, size);
		return ResponseEntity.ok(new MetamodelChangePage()
			.items(result.items().stream().map(MetamodelController::change).toList())
			.page(new PageMeta().page(number).pageSize(size).totalElements((int) result.total())
				.totalPages((int) ((result.total() + size - 1) / size)))
			.actors(result.actors().stream().map(MetamodelController::actor).toList()));
	}

	@Override
	public ResponseEntity<List<MetamodelConfiguration>> listMetamodelConfigurations() {
		return ResponseEntity
			.ok(this.configurations.list().stream().map(MetamodelController::configuration).toList());
	}

	@Override
	public ResponseEntity<MetamodelConfiguration> createMetamodelConfiguration(MetamodelConfigurationCreate create) {
		UUID id = this.configurations.create(principal(), new MetamodelConfigurations.NewExtension(
				create.getSolutionId(), create.getName(),
				(create.getEditMode() != null) ? create.getEditMode().getValue() : null));
		MetamodelConfiguration created = configuration(this.configurations.get(id));
		return ResponseEntity.created(URI.create("/api/v1/metamodel/configurations/" + id))
			.eTag(etag(created.getVersion()))
			.body(created);
	}

	@Override
	@ConditionsEnforcedByHandler(value = "MetamodelConfigurations.requireWritable: the instance needs metamodel:write, an extension solution-metamodel:write",
			probeRole = "enterprise-architect", probeBody = """
					{"name": "Probe", "editMode": "import-only"}""",
			probePath = "/api/v1/metamodel/configurations/00000000-0000-0000-0000-000000000001")
	public ResponseEntity<MetamodelConfiguration> updateMetamodelConfiguration(UUID id,
			String ifMatch, MetamodelConfigurationUpdate update) {
		this.configurations.update(principal(), id, new MetamodelConfigurations.Change(update.getName(),
				(update.getEditMode() != null) ? update.getEditMode().getValue() : null), IfMatch.expectedVersion(ifMatch));
		MetamodelConfiguration changed = configuration(this.configurations.get(id));
		return ResponseEntity.ok().eTag(etag(changed.getVersion())).body(changed);
	}

	@Override
	public ResponseEntity<Void> deleteMetamodelConfiguration(UUID id, String ifMatch) {
		this.configurations.delete(principal(), id, IfMatch.expectedVersion(ifMatch));
		return ResponseEntity.noContent().build();
	}

	@Override
	public ResponseEntity<io.oea.api.generated.model.OrganizationModel> getOrganizationModel() {
		return organizationModel(this.organizationModels.get());
	}

	@Override
	@ContractViolationResponse(status = 422, title = "Invalid organization model", detail = "Some fields are invalid.")
	public ResponseEntity<io.oea.api.generated.model.OrganizationModel> updateOrganizationModel(String ifMatch,
			io.oea.api.generated.model.OrganizationModelWrite write) {
		return organizationModel(this.organizationModels.update(principal(),
				new OrganizationModels.Parts(write.getOrgUnit(), write.getRole(), write.getPerson(),
						write.getBelongsTo(), write.getPerformsRole(), write.getResponsible()),
				IfMatch.expectedVersion(ifMatch)));
	}

	private static ResponseEntity<io.oea.api.generated.model.OrganizationModel> organizationModel(
			OrganizationModels.View view) {
		OrganizationModels.Parts parts = view.parts();
		OrganizationModels.Names names = view.names();
		io.oea.api.generated.model.OrganizationModel body = new io.oea.api.generated.model.OrganizationModel(
				part(parts.orgUnit(), names.orgUnit()), part(parts.role(), names.role()),
				part(parts.person(), names.person()), part(parts.belongsTo(), names.belongsTo()),
				part(parts.performsRole(), names.performsRole()), part(parts.responsible(), names.responsible()),
				view.version());
		return ResponseEntity.ok().eTag(etag(view.version())).body(body);
	}

	private static io.oea.api.generated.model.OrganizationModelPart part(UUID id, String name) {
		return new io.oea.api.generated.model.OrganizationModelPart(id).metatypeName(name);
	}

	@Override
	public ResponseEntity<io.oea.api.generated.model.LineageModel> getLineageModel() {
		return lineageModel(this.lineageModels.get());
	}

	@Override
	@ContractViolationResponse(status = 422, title = "Invalid lineage model", detail = "Some fields are invalid.")
	public ResponseEntity<io.oea.api.generated.model.LineageModel> updateLineageModel(String ifMatch,
			io.oea.api.generated.model.LineageModelWrite write) {
		return lineageModel(this.lineageModels.update(principal(),
				new LineageModels.Parts(write.getDataObject(), write.getDataFlow(), write.getCarriesData(),
						write.getDataInput(), write.getDataOutput()),
				IfMatch.expectedVersion(ifMatch)));
	}

	private static ResponseEntity<io.oea.api.generated.model.LineageModel> lineageModel(LineageModels.View view) {
		LineageModels.Parts parts = view.parts();
		LineageModels.Names names = view.names();
		io.oea.api.generated.model.LineageModel body = new io.oea.api.generated.model.LineageModel(
				linePart(parts.dataObject(), names.dataObject()), linePart(parts.dataFlow(), names.dataFlow()),
				linePart(parts.carriesData(), names.carriesData()), linePart(parts.dataInput(), names.dataInput()),
				linePart(parts.dataOutput(), names.dataOutput()), view.version());
		return ResponseEntity.ok().eTag(etag(view.version())).body(body);
	}

	private static io.oea.api.generated.model.LineageModelPart linePart(UUID id, String name) {
		return new io.oea.api.generated.model.LineageModelPart(id).metatypeName(name);
	}

	@Override
	public ResponseEntity<io.oea.api.generated.model.ContinuumModel> getContinuumModel() {
		return continuumModel(this.continuumModels.get());
	}

	@Override
	@ContractViolationResponse(status = 422, title = "Invalid continuum model", detail = "Some fields are invalid.")
	public ResponseEntity<io.oea.api.generated.model.ContinuumModel> updateContinuumModel(String ifMatch,
			io.oea.api.generated.model.ContinuumModelWrite write) {
		return continuumModel(this.continuumModels.update(principal(),
				new ContinuumModels.Parts(write.getAbb(), write.getSbb(), write.getRefines(), write.getImplements(),
						write.getInstanceOf(), write.getConformsTo(), write.getContinuumLevel(),
						write.getIndustryLevel(), write.getIndustry(), write.getGovernanceStatus(),
						write.getProhibitedStatus(), write.getPattern(), write.getReferenceArchitecture(),
						write.getComposedOf(), write.getRelatedTo(), write.getProblem(),
						write.getArchitectureGovernanceStatus(), write.getApprovedStatus(), write.getDeprecatedStatus(),
						write.getTrmCategory(), write.getClassifiedIn(), write.getPreferredStandard(),
						write.getAcceptedAlternative(), write.getDeprecatedOption(), write.getEvaluationCriteria(),
						write.getLastReviewed()),
				IfMatch.expectedVersion(ifMatch)));
	}

	private static ResponseEntity<io.oea.api.generated.model.ContinuumModel> continuumModel(
			ContinuumModels.View view) {
		ContinuumModels.Parts parts = view.parts();
		ContinuumModels.Names names = view.names();
		io.oea.api.generated.model.ContinuumModel body = new io.oea.api.generated.model.ContinuumModel(
				metatypePart(parts.abb(), names.abb()), metatypePart(parts.sbb(), names.sbb()),
				metatypePart(parts.refines(), names.refines()),
				metatypePart(parts.implementsType(), names.implementsType()),
				metatypePart(parts.instanceOf(), names.instanceOf()),
				metatypePart(parts.conformsTo(), names.conformsTo()),
				propertyPart(parts.continuumLevel(), names.continuumLevel()),
				valuePart(parts.industryLevel(), names.industryLevel()), propertyPart(parts.industry(), names.industry()),
				propertyPart(parts.governanceStatus(), names.governanceStatus()),
				valuePart(parts.prohibitedStatus(), names.prohibitedStatus()),
				metatypePart(parts.pattern(), names.pattern()),
				metatypePart(parts.referenceArchitecture(), names.referenceArchitecture()),
				metatypePart(parts.composedOf(), names.composedOf()),
				metatypePart(parts.relatedTo(), names.relatedTo()),
				propertyPart(parts.problem(), names.problem()),
				propertyPart(parts.architectureGovernanceStatus(), names.architectureGovernanceStatus()),
				valuePart(parts.approvedStatus(), names.approvedStatus()),
				valuePart(parts.deprecatedStatus(), names.deprecatedStatus()),
				metatypePart(parts.trmCategory(), names.trmCategory()),
				metatypePart(parts.classifiedIn(), names.classifiedIn()),
				metatypePart(parts.preferredStandard(), names.preferredStandard()),
				metatypePart(parts.acceptedAlternative(), names.acceptedAlternative()),
				metatypePart(parts.deprecatedOption(), names.deprecatedOption()),
				propertyPart(parts.evaluationCriteria(), names.evaluationCriteria()),
				propertyPart(parts.lastReviewed(), names.lastReviewed()), view.version());
		return ResponseEntity.ok().eTag(etag(view.version())).body(body);
	}

	private static io.oea.api.generated.model.ContinuumModelMetatypePart metatypePart(UUID id, String name) {
		return new io.oea.api.generated.model.ContinuumModelMetatypePart(id).metatypeName(name);
	}

	private static io.oea.api.generated.model.ContinuumModelPropertyPart propertyPart(UUID id, String name) {
		return new io.oea.api.generated.model.ContinuumModelPropertyPart(id).propertyName(name);
	}

	private static io.oea.api.generated.model.ContinuumModelValuePart valuePart(UUID id, String value) {
		return new io.oea.api.generated.model.ContinuumModelValuePart(id).value(value);
	}

	@Override
	public ResponseEntity<List<ArchitectureLayer>> listArchitectureLayers() {
		return ResponseEntity.ok(this.layers.list().stream().map(MetamodelController::layer).toList());
	}

	@Override
	@ContractViolationResponse(status = 422, title = "Invalid architecture layer", detail = "Some fields are invalid.")
	public ResponseEntity<ArchitectureLayer> createArchitectureLayer(ArchitectureLayerWrite write) {
		ArchitectureLayer created = layer(this.layers.create(principal(), write.getName(), write.getSortOrder()));
		return ResponseEntity.created(URI.create("/api/v1/metamodel/architecture-layers/" + created.getId()))
			.eTag(etag(created.getVersion()))
			.body(created);
	}

	@Override
	@ContractViolationResponse(status = 422, title = "Invalid architecture layer", detail = "Some fields are invalid.")
	public ResponseEntity<ArchitectureLayer> updateArchitectureLayer(UUID id, String ifMatch,
			ArchitectureLayerWrite write) {
		ArchitectureLayer updated = layer(this.layers.update(principal(), id, write.getName(), write.getSortOrder(),
				IfMatch.expectedVersion(ifMatch)));
		return ResponseEntity.ok().eTag(etag(updated.getVersion())).body(updated);
	}

	@Override
	public ResponseEntity<Void> deleteArchitectureLayer(UUID id, String ifMatch) {
		this.layers.delete(principal(), id, IfMatch.expectedVersion(ifMatch));
		return ResponseEntity.noContent().build();
	}

	@Override
	public ResponseEntity<List<DocumentCollection>> listDocumentCollections(String locale,
			Boolean includeArchived, UUID metatypeId) {
		return ResponseEntity.ok(this.documentCollections
			.list(localeValue(locale), Boolean.TRUE.equals(includeArchived), metatypeId)
			.stream()
			.map(MetamodelController::documentCollection)
			.toList());
	}

	@Override
	public ResponseEntity<DocumentCollection> getDocumentCollection(UUID id, String locale) {
		return versioned(documentCollection(this.documentCollections.get(id, localeValue(locale))));
	}

	@Override
	public ResponseEntity<DocumentCollection> createDocumentCollection(DocumentCollectionWrite write) {
		DocumentCollection created = documentCollection(this.documentCollections.create(principal(), documentWrite(write)));
		return ResponseEntity.created(URI.create("/api/v1/metamodel/document-collections/" + created.getId()))
			.eTag(etag(created.getVersion()))
			.body(created);
	}

	@Override
	public ResponseEntity<DocumentCollection> updateDocumentCollection(UUID id, String ifMatch,
			DocumentCollectionWrite write) {
		return versioned(documentCollection(
				this.documentCollections.update(principal(), id, documentWrite(write), IfMatch.expectedVersion(ifMatch))));
	}

	@Override
	public ResponseEntity<Void> deleteDocumentCollection(UUID id, String ifMatch) {
		this.documentCollections.delete(principal(), id, IfMatch.expectedVersion(ifMatch));
		return ResponseEntity.noContent().build();
	}

	@Override
	public ResponseEntity<DocumentCollection> archiveDocumentCollection(UUID id, String ifMatch) {
		return versioned(documentCollection(
				this.documentCollections.archive(principal(), id, true, IfMatch.expectedVersion(ifMatch))));
	}

	@Override
	public ResponseEntity<DocumentCollection> unarchiveDocumentCollection(UUID id, String ifMatch) {
		return versioned(documentCollection(
				this.documentCollections.archive(principal(), id, false, IfMatch.expectedVersion(ifMatch))));
	}

	@Override
	public ResponseEntity<List<DocumentCollectionTemplate>> listDocumentCollectionTemplates(String locale) {
		return ResponseEntity.ok(this.documentCollections.listTemplates(localeValue(locale))
			.stream()
			.map((template) -> new DocumentCollectionTemplate(template.id(), template.name(), template.chapterCount()))
			.toList());
	}

	@Override
	public ResponseEntity<DocumentCollection> importDocumentCollectionTemplate(String templateId,
			DocumentCollectionTemplateImport request) {
		DocumentCollection created = documentCollection(this.documentCollections.importTemplate(principal(), templateId,
				request.getLocale().getValue()));
		return ResponseEntity.created(URI.create("/api/v1/metamodel/document-collections/" + created.getId()))
			.eTag(etag(created.getVersion()))
			.body(created);
	}

	@Override
	public ResponseEntity<List<MetatypeDetail>> listMetatypes(UUID configId) {
		List<MetatypeCatalog.Metatype> metatypes = (configId != null) ? this.catalog.list(configId)
				: this.catalog.list();
		return ResponseEntity.ok(metatypes.stream().map(MetamodelController::metatype).toList());
	}

	@Override
	public ResponseEntity<MetatypeDetail> getMetatype(UUID id) {
		return versioned(metatype(this.catalog.get(id)));
	}

	@Override
	@ConditionsEnforcedByHandler(value = "MetamodelConfigurations.requireWritable: the instance needs metamodel:write, an extension solution-metamodel:write",
			probeRole = "enterprise-architect", probeBody = """
					{"name": "Probe", "configId": "00000000-0000-0000-0000-000000000001"}""")
	public ResponseEntity<MetatypeDetail> createMetatype(MetatypeWrite metatypeWrite) {
		UUID id = this.metatypes.create(principal(), metatypeInput(metatypeWrite));
		return ResponseEntity.status(HttpStatus.CREATED).body(metatype(this.catalog.get(id)));
	}

	@Override
	@ConditionsEnforcedByHandler(value = "MetamodelConfigurations.requireWritable: the instance needs metamodel:write, an extension solution-metamodel:write",
			probeRole = "enterprise-architect", probeBody = """
					{"name": "Probe", "configId": "00000000-0000-0000-0000-000000000001"}""",
			probePath = "/api/v1/metamodel/metatypes/00000000-0000-0000-0000-000000000000")
	public ResponseEntity<MetatypeDetail> updateMetatype(UUID id, String ifMatch, MetatypeWrite metatypeWrite) {
		this.metatypes.update(principal(), id, metatypeInput(metatypeWrite), IfMatch.expectedVersion(ifMatch),
				bodyDecisions(metatypeWrite.getSolutionDecisions()));
		return versioned(metatype(this.catalog.get(id)));
	}

	@Override
	@ConditionsEnforcedByHandler(value = "MetamodelConfigurations.requireWritable: the instance needs metamodel:write, an extension solution-metamodel:write",
			probeRole = "enterprise-architect", probeBody = """
					{}""",
			probePath = "/api/v1/metamodel/metatypes/00000000-0000-0000-0000-000000000000")
	public ResponseEntity<Void> deleteMetatype(UUID id, String ifMatch) {
		this.metatypes.delete(principal(), id, IfMatch.expectedVersion(ifMatch));
		return ResponseEntity.noContent().build();
	}

	@Override
	public ResponseEntity<MetatypeDetail> updateMetatypeReimportPolicy(UUID id,
			String ifMatch, MetatypeReimportPolicy metatypeReimportPolicy) {
		this.policies.updateMetatype(principal(), id, metatypeReimportPolicy.getOrganizationMappings().getValue(),
				IfMatch.expectedVersion(ifMatch));
		return versioned(metatype(this.catalog.get(id)));
	}

	@Override
	public ResponseEntity<MetatypeDetail> updateMetatypeParallelChanges(UUID id,
			String ifMatch, MetatypeParallelChanges metatypeParallelChanges) {
		this.parallelChanges.update(principal(), id, metatypeParallelChanges.getShowInBaseline(),
				IfMatch.expectedVersion(ifMatch));
		return versioned(metatype(this.catalog.get(id)));
	}

	@Override
	public ResponseEntity<MetatypeDetail> updateMetatypeMentionBeforeGoLive(UUID id, String ifMatch,
			MetatypeMentionBeforeGoLive metatypeMentionBeforeGoLive) {
		this.mentionSettings.update(principal(), id, metatypeMentionBeforeGoLive.getMentionableBeforeGoLive(),
				IfMatch.expectedVersion(ifMatch));
		return versioned(metatype(this.catalog.get(id)));
	}

	@Override
	public ResponseEntity<AllowedConnectionResult> getAllowedConnections(UUID sourceMetatypeId,
			UUID targetMetatypeId) {
		List<AllowedConnectionResultOptionsInner> options = this.allowedConnections
			.between(sourceMetatypeId, targetMetatypeId)
			.stream()
			.map((option) -> new AllowedConnectionResultOptionsInner(
					new MetatypeSummary(option.connection().id(), option.connection().name(),
							(option.connection().abbreviation() != null) ? option.connection().abbreviation() : ""),
					AllowedConnectionResultOptionsInner.DirectionEnum
						.fromValue(option.direction().name().toLowerCase(java.util.Locale.ROOT).replace('_', '-'))))
			.toList();
		return ResponseEntity.ok(new AllowedConnectionResult(!options.isEmpty(), options));
	}

	@Override
	public ResponseEntity<ReimportPolicy> getReimportPolicy() {
		int version = this.policies.globalVersion();
		return ResponseEntity.ok().eTag(etag(version)).body(reimportPolicy(this.policies.global(), version));
	}

	@Override
	public ResponseEntity<ReimportPolicy> updateReimportPolicy(String ifMatch, ReimportPolicy reimportPolicy) {
		int version = this.policies.updateGlobal(principal(), reimportPolicy.getOrganizationMappings().getValue(),
				IfMatch.expectedVersion(ifMatch));
		return ResponseEntity.ok().eTag(etag(version)).body(reimportPolicy(this.policies.global(), version));
	}

	@Override
	public ResponseEntity<List<MetamodelLabel>> getMetamodelLabels(String locale) {
		return labelList(this.labels.listing(locale));
	}

	@Override
	@ContractViolationResponse(status = 422, title = "Invalid labels", detail = "Some labels are invalid.")
	public ResponseEntity<List<MetamodelLabel>> updateMetamodelLabels(String locale, String ifMatch,
			MetamodelLabelsUpdate metamodelLabelsUpdate) {
		Map<String, String> labels = (metamodelLabelsUpdate.getLabels() != null) ? metamodelLabelsUpdate.getLabels()
				: Map.of();
		return labelList(this.labels.update(principal(), locale, IfMatch.expectedVersion(ifMatch), labels));
	}

	/** The labels as the body and the version of the locale as the {@code ETag}. */
	private static ResponseEntity<List<MetamodelLabel>> labelList(MetamodelLabels.Listing listing) {
		return ResponseEntity.ok()
			.eTag(etag(listing.version()))
			.body(listing.labels().stream().map(MetamodelController::label).toList());
	}

	private static MetamodelLabel label(MetamodelLabels.Label label) {
		return new MetamodelLabel(label.key().toString(),
				MetamodelLabel.ElementTypeEnum.fromValue(label.key().element().prefix()), label.name(),
				label.packageText(), label.organizationText());
	}

	@Override
	public ResponseEntity<List<MetatypePropertyMapping>> listPropertyMappings(UUID id, Boolean includeHistory) {
		return ResponseEntity.ok(this.catalog.get(id, Boolean.TRUE.equals(includeHistory))
			.mappings()
			.stream()
			.map(MetamodelController::mapping)
			.toList());
	}

	@Override
	@ConditionsEnforcedByHandler(value = "MetamodelConfigurations.requireWritable: the instance needs metamodel:write, an extension solution-metamodel:write",
			probeRole = "enterprise-architect", probeBody = """
					{"propertyDefId": "00000000-0000-0000-0000-000000000000", "necessity": "optional"}""",
			probePath = "/api/v1/metamodel/metatypes/00000000-0000-0000-0000-000000000000/property-mappings")
	public ResponseEntity<MetatypePropertyMapping> createPropertyMapping(UUID id,
			String ifMatch, MetatypePropertyMappingWrite write) {
		MetatypePropertyMappingWriteDefaultValue value = write.getDefaultValue();
		PropertyMappings.DefaultValue defaultValue = (value != null)
				? new PropertyMappings.DefaultValue(value.getValueText(),
						(value.getValueInt() != null) ? value.getValueInt().longValue() : null, value.getValueBool(),
						value.getValueDate(), value.getValueEnum())
				: null;
		PropertyMappings.Created created = this.mappings.create(principal(), id,
				new PropertyMappings.Input(write.getPropertyDefId(), write.getNecessity().getValue(),
						write.getValidFrom(), Objects.requireNonNullElse(write.getSortOrder(), 0), defaultValue),
				IfMatch.expectedVersion(ifMatch));
		MetatypeCatalog.Mapping mapping = this.catalog.get(id, true)
			.mappings()
			.stream()
			.filter((candidate) -> candidate.id().equals(created.id()))
			.findFirst()
			.orElseThrow();
		return ResponseEntity.status(HttpStatus.CREATED)
			.body(mapping(mapping).markedEntityCount(created.markedEntities()));
	}

	@Override
	@ConditionsEnforcedByHandler(value = "MetamodelConfigurations.requireWritable: the instance needs metamodel:write, an extension solution-metamodel:write",
			probeRole = "enterprise-architect", probeBody = """
					{}""",
			probePath = "/api/v1/metamodel/metatypes/00000000-0000-0000-0000-000000000000/property-mappings/00000000-0000-0000-0000-000000000000")
	public ResponseEntity<Void> deletePropertyMapping(UUID id, String ifMatch, UUID mappingId, List<String> decision) {
		this.mappings.delete(principal(), id, mappingId, IfMatch.expectedVersion(ifMatch), decisions(decision));
		return ResponseEntity.noContent().build();
	}

	@Override
	public ResponseEntity<List<PropertyDefinitionDetail>> listPropertyDefinitions(UUID categoryId, String dataType) {
		return ResponseEntity.ok(this.catalog.properties()
			.stream()
			.filter((property) -> categoryId == null
					|| (property.category() != null && categoryId.equals(property.category().id())))
			.filter((property) -> dataType == null || dataType.equals(property.dataType()))
			.map(MetamodelController::property)
			.toList());
	}

	@Override
	public ResponseEntity<PropertyDefinitionDetail> createPropertyDefinition(PropertyDefinitionWrite write) {
		UUID id = this.properties.create(principal(), propertyInput(write));
		return ResponseEntity.status(HttpStatus.CREATED).body(property(this.catalog.property(id)));
	}

	@Override
	public ResponseEntity<PropertyDefinitionDetail> updatePropertyDefinition(UUID id, String ifMatch,
			PropertyDefinitionWrite write) {
		this.properties.update(principal(), id, propertyInput(write), IfMatch.expectedVersion(ifMatch));
		PropertyDefinitionDetail property = property(this.catalog.property(id));
		return ResponseEntity.ok().eTag(etag(property.getVersion())).body(property);
	}

	@Override
	public ResponseEntity<Void> deletePropertyDefinition(UUID id, String ifMatch) {
		this.properties.delete(principal(), id, IfMatch.expectedVersion(ifMatch));
		return ResponseEntity.noContent().build();
	}

	@Override
	public ResponseEntity<List<PropertyEnumValue>> listEnumValues(UUID id) {
		return ResponseEntity.ok(this.catalog.property(id).enumValues().stream().map(MetamodelController::enumValue)
			.toList());
	}

	@Override
	public ResponseEntity<PropertyEnumValue> createEnumValue(UUID id, String ifMatch,
			CreateEnumValueRequest request) {
		UUID valueId = this.properties.createEnumValue(principal(), id, request.getValue(), request.getSortOrder(),
				IfMatch.expectedVersion(ifMatch));
		return ResponseEntity.status(HttpStatus.CREATED)
			.body(this.catalog.property(id)
				.enumValues()
				.stream()
				.filter((value) -> value.id().equals(valueId))
				.map(MetamodelController::enumValue)
				.findFirst()
				.orElseThrow());
	}

	@Override
	public ResponseEntity<Void> deleteEnumValue(UUID id, String ifMatch, UUID valueId, List<String> decision) {
		this.properties.deleteEnumValue(principal(), id, valueId, IfMatch.expectedVersion(ifMatch), decisions(decision));
		return ResponseEntity.noContent().build();
	}

	@Override
	public ResponseEntity<List<PropertyCategory>> listPropertyCategories() {
		return ResponseEntity.ok(this.catalog.categories().stream().map(MetamodelController::category).toList());
	}

	@Override
	public ResponseEntity<PropertyCategory> createPropertyCategory(PropertyCategoryWrite write) {
		UUID id = this.properties.createCategory(principal(), categoryInput(write));
		return ResponseEntity.status(HttpStatus.CREATED).body(category(id));
	}

	@Override
	public ResponseEntity<PropertyCategory> updatePropertyCategory(UUID id, String ifMatch,
			PropertyCategoryWrite write) {
		this.properties.updateCategory(principal(), id, categoryInput(write), IfMatch.expectedVersion(ifMatch));
		PropertyCategory category = category(id);
		return ResponseEntity.ok().eTag(etag(category.getVersion())).body(category);
	}

	@Override
	public ResponseEntity<Void> deletePropertyCategory(UUID id, String ifMatch) {
		this.properties.deleteCategory(principal(), id, IfMatch.expectedVersion(ifMatch));
		return ResponseEntity.noContent().build();
	}

	private PropertyCategory category(UUID id) {
		return this.catalog.categories()
			.stream()
			.filter((category) -> category.id().equals(id))
			.map(MetamodelController::category)
			.findFirst()
			.orElseThrow(() -> new NoSuchElementException("no property category " + id));
	}


	private static String etag(Integer version) {
		return "\"" + version + "\"";
	}

	private static ResponseEntity<MetatypeDetail> versioned(MetatypeDetail metatype) {
		return ResponseEntity.ok().eTag(etag(metatype.getVersion())).body(metatype);
	}

	private static MetatypeEditing.Input metatypeInput(MetatypeWrite write) {
		return new MetatypeEditing.Input(write.getName(), write.getAbbreviation(),
				Boolean.TRUE.equals(write.getIsConnection()), write.getArchitectureLayerId(),
				Objects.requireNonNullElse(write.getSortOrder(), 0), write.getConfigId(), write.getBaseMetatypeId(),
				write.getAllowedSourceMetatypeIds(), write.getAllowedTargetMetatypeIds(),
				Boolean.TRUE.equals(write.getIsComposition()));
	}

	private static PropertyDefinitions.Input propertyInput(PropertyDefinitionWrite write) {
		return new PropertyDefinitions.Input(write.getName(),
				(write.getDataType() != null) ? write.getDataType().getValue() : null, write.getCategoryId(),
				write.getRefMetatypeId(), write.getMaxLength(), decimal(write.getMinValue()),
				decimal(write.getMaxValue()), write.getPattern());
	}

	private static PropertyDefinitions.CategoryInput categoryInput(PropertyCategoryWrite write) {
		return new PropertyDefinitions.CategoryInput(write.getName(), write.getDescription(),
				Objects.requireNonNullElse(write.getSortOrder(), 0));
	}

	private static BigDecimal decimal(Number number) {
		return (number == null) ? null
				: (number instanceof BigDecimal value) ? value : new BigDecimal(number.toString());
	}

	private static ReimportPolicy reimportPolicy(String value, int version) {
		return new ReimportPolicy().organizationMappings(ReimportPolicy.OrganizationMappingsEnum.fromValue(value))
			.version(version);
	}

	private static MetatypeDetail metatype(MetatypeCatalog.Metatype metatype) {
		return new MetatypeDetail(metatype.id(), metatype.name(),
				(metatype.abbreviation() != null) ? metatype.abbreviation() : "", metatype.version())
			.isConnection(metatype.connection())
			.isComposition(metatype.composition())
			.architectureLayerId(metatype.architectureLayerId())
			.architectureLayerName(metatype.architectureLayerName())
			.sortOrder(metatype.sortOrder())
			.scope(MetamodelScope.fromValue(metatype.scope()))
			.baseMetatypeId(metatype.baseMetatypeId())
			.reimportPolicy(MetatypeDetail.ReimportPolicyEnum.fromValue(metatype.reimportPolicy()))
			.effectiveReimportPolicy(
					MetatypeDetail.EffectiveReimportPolicyEnum.fromValue(metatype.effectiveReimportPolicy()))
			.sourcePackage(source(metatype.sourcePackageId(), metatype.sourcePackageVersion()))
			.propertyMappings(metatype.mappings().stream().map(MetamodelController::mapping).toList())
			.connectionConstraints(metatype.constraints()
				.stream()
				.map((constraint) -> new MetatypeDetailAllOfConnectionConstraints()
					.direction(MetatypeDetailAllOfConnectionConstraints.DirectionEnum.fromValue(constraint.direction()))
					.allowedMetatype(new MetatypeSummary(constraint.allowed().id(), constraint.allowed().name(),
							(constraint.allowed().abbreviation() != null) ? constraint.allowed().abbreviation() : "")))
				.toList())
			.configId(metatype.configId())
			.showParallelChanges(metatype.showParallelChanges())
			.mentionableBeforeGoLive(metatype.mentionableBeforeGoLive())
			.mandatoryConnections(metatype.mandatoryConnections().stream().map(MetamodelController::mandatory).toList());
	}

	private static MandatoryConnection mandatory(MetatypeCatalog.MandatoryConnection rule) {
		return new MandatoryConnection(rule.id(), summary(rule.connection()),
				MandatoryConnection.DirectionEnum.fromValue(rule.direction()), summary(rule.other()),
				summary(rule.inheritedFrom()));
	}

	private static MetatypeSummary summary(MetatypeCatalog.MetatypeRef type) {
		return (type == null) ? null
				: new MetatypeSummary(type.id(), type.name(), (type.abbreviation() != null) ? type.abbreviation() : "");
	}

	@Override
	public ResponseEntity<MandatoryConnection> createMandatoryConnection(UUID id, String ifMatch,
			MandatoryConnectionWrite write) {
		UUID rule = this.mandatoryConnections.create(principal(), id,
				new MandatoryConnectionRules.Input(write.getConnectionMetatypeId(), write.getDirection().getValue(),
						write.getOtherMetatypeId()),
				IfMatch.expectedVersion(ifMatch));
		return ResponseEntity.status(HttpStatus.CREATED)
			.body(this.catalog.get(id)
				.mandatoryConnections()
				.stream()
				.filter((candidate) -> candidate.id().equals(rule))
				.findFirst()
				.map(MetamodelController::mandatory)
				.orElseThrow());
	}

	@Override
	public ResponseEntity<Void> deleteMandatoryConnection(UUID id, String ifMatch, UUID ruleId) {
		this.mandatoryConnections.delete(principal(), id, ruleId, IfMatch.expectedVersion(ifMatch));
		return ResponseEntity.noContent().build();
	}

	/** The locale of a query parameter, {@code null} without one; another value than {@link DocumentLocale} gives 400. */
	private static String localeValue(String locale) {
		if (locale != null && java.util.Arrays.stream(DocumentLocale.values()).noneMatch((l) -> l.getValue().equals(locale))) {
			throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST,
					"The locale is not supported.");
		}
		return locale;
	}

	private static String localeValue(DocumentLocale locale) {
		return (locale != null) ? locale.getValue() : null;
	}

	private static DocumentCollections.Write documentWrite(DocumentCollectionWrite write) {
		return new DocumentCollections.Write(write.getName(), write.getDescription(), write.getMetatypeIds(),
				write.getChapters()
					.stream()
					.map((chapter) -> new DocumentCollections.ChapterWrite(chapter.getChapterId(), chapter.getTitle(),
							chapter.getPrompt()))
					.toList(),
				localeValue(write.getLocale()));
	}

	private static ResponseEntity<DocumentCollection> versioned(DocumentCollection collection) {
		return ResponseEntity.ok().eTag(etag(collection.getVersion())).body(collection);
	}

	private static DocumentCollection documentCollection(DocumentCollections.Collection collection) {
		return new DocumentCollection(collection.id(), collection.name(), collection.description(),
				DocumentLocale.fromValue(collection.baseLocale()),
				collection.metatypes()
					.stream()
					.map((metatype) -> new DocumentCollectionMetatype(metatype.id(), metatype.name()))
					.toList(),
				collection.chapters()
					.stream()
					.map((chapter) -> new DocumentChapterTemplate(chapter.id(), chapter.chapterId(), chapter.title(),
							chapter.prompt()))
					.toList(),
				(int) collection.documentedEntityCount(), collection.archived(), (int) collection.version())
			.archivedAt((collection.archivedAt() != null) ? collection.archivedAt().atOffset(ZoneOffset.UTC) : null);
	}

	private static ArchitectureLayer layer(ArchitectureLayers.Layer layer) {
		return new ArchitectureLayer(layer.id(), layer.name(), layer.sortOrder(), MetamodelScope.fromValue(layer.scope()),
				(int) layer.metatypeCount(), layer.version())
			.sourcePackage((layer.sourcePackage() != null)
					? new SourcePackage(layer.sourcePackage().packageId(), layer.sourcePackage().version()) : null);
	}

	private static MetamodelChange change(MetamodelChanges.Change change) {
		return new MetamodelChange().id(change.id())
			.occurredAt(change.occurredAt().atOffset(ZoneOffset.UTC))
			.eventType(change.eventType())
			.kind(MetamodelChangeKind.fromValue(change.kind()))
			.actor(actor(change.actor()))
			.targetType(change.targetType())
			.targetId(change.targetId())
			.elementName(change.elementName())
			.batchId(change.batchId())
			.details(change.details());
	}

	private static MetamodelChangeActor actor(MetamodelChanges.Actor actor) {
		return new MetamodelChangeActor().actorType(AuditActorType.fromValue(actor.type()))
			.actorRef(actor.ref())
			.actorName(actor.name());
	}

	private static MetamodelConfiguration configuration(MetamodelConfigurations.Configuration configuration) {
		return new MetamodelConfiguration().id(configuration.id())
			.scope(MetamodelConfiguration.ScopeEnum.fromValue(configuration.scope()))
			.parentId(configuration.parentId())
			.solutionId(configuration.solutionId())
			.name(configuration.name())
			.editMode(MetamodelEditMode.fromValue(configuration.editMode()))
			.version(configuration.version())
			.lastModifiedAt(configuration.lastModifiedAt().atOffset(ZoneOffset.UTC))
			.metatypeCount(configuration.metatypeCount());
	}

	private static MetatypePropertyMapping mapping(MetatypeCatalog.Mapping mapping) {
		MetatypeCatalog.MetatypeRef owner = mapping.inheritedFrom();
		return new MetatypePropertyMapping(mapping.id(), property(mapping.property()),
				MetatypePropertyMapping.NecessityEnum.fromValue(mapping.necessity()), mapping.validFrom(),
				mapping.sortOrder())
			.scope(MetamodelScope.fromValue(mapping.scope()))
			.state(MetatypePropertyMapping.StateEnum.fromValue(mapping.state()))
			.inheritedFrom((owner != null) ? new MetatypeSummary(owner.id(), owner.name(),
					(owner.abbreviation() != null) ? owner.abbreviation() : "") : null)
			.snapshot(mapping.snapshot() ? Boolean.TRUE : null)
			.snapshotEnumValues(mapping.snapshotEnumValues().isEmpty() ? null : mapping.snapshotEnumValues());
	}

	private static PropertyDefinitionDetail property(MetatypeCatalog.Property property) {
		if (property == null) {
			throw new NoSuchElementException("mapped property definition missing");
		}
		PropertyCategory category = (property.category() != null) ? category(property.category()) : null;
		return new PropertyDefinitionDetail(property.id(), property.name(),
				PropertyDefinitionDetail.DataTypeEnum.fromValue(property.dataType()), property.version())
			.label(property.name())
			.category(category)
			.sqlColumnName(property.sqlColumnName())
			.maxLength(property.maxLength())
			.minValue(property.minValue())
			.maxValue(property.maxValue())
			.pattern(property.pattern())
			.scope(MetamodelScope.fromValue(property.scope()))
			.sourcePackage(source(property.sourcePackageId(), property.sourcePackageVersion()))
			.enumValues(property.enumValues().stream().map(MetamodelController::enumValue).toList())
			.version(property.version())
			.visibility(visibility(property.visibility()));
	}

	/** The visibility, read-only in the metamodel (design D2 of us-124-property-visibility). */
	private static io.oea.api.generated.model.PropertyVisibility visibility(
			io.oea.app.metamodel.PropertyVisibility.Visibility visibility) {
		return new io.oea.api.generated.model.PropertyVisibility(
				io.oea.api.generated.model.PropertyVisibility.VisibilityModeEnum.fromValue(visibility.mode()),
				new java.util.LinkedHashSet<>(visibility.readRoles()), new java.util.LinkedHashSet<>(visibility.writeRoles()))
			.scopingConnectionType(visibility.scopingType());
	}

	private static PropertyCategory category(MetatypeCatalog.Category category) {
		return new PropertyCategory(category.id(), category.name(), category.sortOrder(), category.version())
			.description(category.description())
			.scope(MetamodelScope.fromValue(category.scope()));
	}

	private static PropertyEnumValue enumValue(MetatypeCatalog.EnumValue value) {
		return new PropertyEnumValue(value.id(), value.value(), value.sortOrder()).label(value.value());
	}

	private static SourcePackage source(String packageId, String version) {
		return (packageId != null) ? new SourcePackage(packageId, version) : null;
	}

	private static OeaPrincipal principal() {
		return ((OeaAuthentication) SecurityContextHolder.getContext().getAuthentication()).getPrincipal();
	}


	/**
	 * The decisions {@code <solutionId>:apply|keep} and {@code plateau:<plateauId>:apply|keep} of a
	 * request (US-154, US-156); the contract checks their shape.
	 */
	private static SolutionImpact.Decisions decisions(List<String> decision) {
		Map<UUID, String> bySolution = new java.util.LinkedHashMap<>();
		Map<UUID, String> byPlateau = new java.util.LinkedHashMap<>();
		for (String entry : (decision != null) ? decision : List.<String>of()) {
			int colon = entry.lastIndexOf(':');
			// the pattern of the contract guarantees the shape (400 otherwise)
			String id = entry.substring(0, colon);
			if (id.startsWith("plateau:")) {
				byPlateau.put(UUID.fromString(id.substring("plateau:".length())), entry.substring(colon + 1));
			}
			else {
				bySolution.put(UUID.fromString(id), entry.substring(colon + 1));
			}
		}
		return SolutionImpact.Decisions.of(bySolution, byPlateau);
	}

	/** The decisions of a metatype write, each naming exactly one solution or plateau (400 otherwise). */
	private static SolutionImpact.Decisions bodyDecisions(List<SolutionDecision> decisions) {
		Map<UUID, String> bySolution = new java.util.LinkedHashMap<>();
		Map<UUID, String> byPlateau = new java.util.LinkedHashMap<>();
		for (SolutionDecision entry : (decisions != null) ? decisions : List.<SolutionDecision>of()) {
			if ((entry.getSolutionId() == null) == (entry.getPlateauId() == null)) {
				throw new org.springframework.web.server.ResponseStatusException(
						org.springframework.http.HttpStatus.BAD_REQUEST,
						"A decision names either a solution or a plateau.");
			}
			if (entry.getSolutionId() != null) {
				bySolution.put(entry.getSolutionId(), entry.getDecision().getValue());
			}
			else {
				byPlateau.put(entry.getPlateauId(), entry.getDecision().getValue());
			}
		}
		return SolutionImpact.Decisions.of(bySolution, byPlateau);
	}

}
