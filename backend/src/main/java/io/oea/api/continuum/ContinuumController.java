package io.oea.api.continuum;

import io.oea.api.generated.EnterpriseContinuumApi;
import io.oea.api.generated.model.ContinuumBuildingBlock;
import io.oea.api.generated.model.ContinuumBuildingBlockCreate;
import io.oea.api.generated.model.ContinuumBuildingBlockCreated;
import io.oea.api.generated.model.ContinuumBuildingBlockPage;
import io.oea.api.generated.model.ContinuumAnalysisPlateau;
import io.oea.api.generated.model.ContinuumAnalysisPlateauList;
import io.oea.api.generated.model.ContinuumAnalysisScope;
import io.oea.api.generated.model.ContinuumBuildingBlockRef;
import io.oea.api.generated.model.ContinuumPackageConflict;
import io.oea.api.generated.model.ContinuumPackageCounts;
import io.oea.api.generated.model.ContinuumPackageImportLog;
import io.oea.api.generated.model.ContinuumPackageImportRequest;
import io.oea.api.generated.model.ContinuumPackageKindCounts;
import io.oea.api.generated.model.ContinuumPackagePreview;
import io.oea.api.generated.model.ContinuumPackageSkipped;
import io.oea.api.generated.model.ContinuumPackageSummary;
import io.oea.api.generated.model.ContinuumCoverage;
import io.oea.api.generated.model.ContinuumCoverageDetail;
import io.oea.api.generated.model.ContinuumCoverageEntity;
import io.oea.api.generated.model.ContinuumCoverageRow;
import io.oea.api.generated.model.ContinuumCoverageSbb;
import io.oea.api.generated.model.ContinuumDiversity;
import io.oea.api.generated.model.ContinuumDiversityCategory;
import io.oea.api.generated.model.ContinuumDiversityDetail;
import io.oea.api.generated.model.ContinuumDiversityEntity;
import io.oea.api.generated.model.ContinuumDiversitySbb;
import io.oea.api.generated.model.ContinuumDrift;
import io.oea.api.generated.model.ContinuumDriftEntry;
import io.oea.api.generated.model.ContinuumDriftProduct;
import io.oea.api.generated.model.ContinuumModelPartName;
import io.oea.api.generated.model.ContinuumLevelValue;
import io.oea.api.generated.model.MetatypeSummary;
import io.oea.app.continuum.ContinuumAnalysis;
import io.oea.app.continuum.ContinuumAnalysisExport;
import io.oea.app.continuum.ContinuumLibrary;
import io.oea.app.continuum.ContinuumPackages;
import io.oea.app.continuum.TrmCategories;
import io.oea.api.ContractViolationResponse;
import io.oea.api.IfMatch;
import io.oea.api.generated.model.TrmCategory;
import io.oea.api.generated.model.TrmCategoryCreate;
import io.oea.api.generated.model.TrmCategoryNode;
import io.oea.api.generated.model.TrmCategoryTree;
import io.oea.api.generated.model.TrmCategoryUpdate;
import io.oea.api.generated.model.TrmSbbRef;
import io.oea.app.entity.EntityInput;
import io.oea.app.security.OeaPrincipal;
import io.oea.audit.AuditEvent;
import io.oea.config.security.ConditionsEnforcedByHandler;
import io.oea.config.security.OeaAuthentication;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.NativeWebRequest;

/**
 * The building block library of the Enterprise Continuum (SCR-034; US-107, US-108): the list and the
 * creation of ABBs, SBBs, patterns and reference architectures (change us-109-patterns-reference-architectures). The planned operations of the tag stay unimplemented and answer 501 (the
 * defaults of the generated interface).
 */
@RestController
public class ContinuumController implements EnterpriseContinuumApi {

	private final ContinuumLibrary library;

	private final ContinuumAnalysis analysis;

	private final ContinuumAnalysisExport export;

	private final TrmCategories trm;

	private final ContinuumPackages packages;

	public ContinuumController(ContinuumLibrary library, ContinuumAnalysis analysis, ContinuumAnalysisExport export,
			TrmCategories trm, ContinuumPackages packages) {
		this.library = library;
		this.analysis = analysis;
		this.export = export;
		this.trm = trm;
		this.packages = packages;
	}

	/** Every interface declares this default; no example responses are rendered. */
	@Override
	public Optional<NativeWebRequest> getRequest() {
		return Optional.empty();
	}

	@Override
	public ResponseEntity<ContinuumBuildingBlockPage> listContinuumBuildingBlocks(String kind, Boolean approved,
			String level, String q, Integer pageSize, String cursor) {
		ContinuumLibrary.Page page = this.library.list(principal(), new ContinuumLibrary.Query(kind, level, q,
				(pageSize != null) ? pageSize : 50, cursor, Boolean.TRUE.equals(approved)));
		return ResponseEntity.ok(new ContinuumBuildingBlockPage(page.items().stream().map(ContinuumController::item).toList(),
				page.nextCursor()));
	}

	@Override
	public ResponseEntity<ContinuumBuildingBlockCreated> createContinuumBuildingBlock(
			ContinuumBuildingBlockCreate request) {
		List<EntityInput.PropertyInput> properties = (request.getProperties() != null) ? request.getProperties()
			.stream()
			.map((property) -> new EntityInput.PropertyInput(property.getPropertyDefId(), property.getValue()))
			.toList() : List.of();
		ContinuumLibrary.Created created = this.library.create(principal(),
				new ContinuumLibrary.Create(request.getKind().getValue(), request.getName(), request.getDescription(),
						properties, (request.getRefinesIds() != null) ? new java.util.ArrayList<>(request.getRefinesIds()) : null,
						request.getImplementsIds(), request.getRelatedIds(), request.getComposedOfIds(),
						AuditEvent.Agent.NONE));
		return ResponseEntity.status(HttpStatus.CREATED)
			.body(new ContinuumBuildingBlockCreated(created.entityId(), created.version(), created.connectionIds()));
	}

	@Override
	public ResponseEntity<TrmCategoryTree> listTrmCategories(Integer staleMonths) {
		TrmCategories.Tree tree = this.trm.list(principal(),
				(staleMonths != null) ? staleMonths : TrmCategories.DEFAULT_STALE_MONTHS);
		return ResponseEntity.ok(new TrmCategoryTree(tree.items().stream().map(ContinuumController::trmNode).toList(),
				tree.truncated(), parts(tree.missingParts())));
	}

	@Override
	public ResponseEntity<TrmCategory> getTrmCategory(Integer id) {
		return trmCategory(HttpStatus.OK, this.trm.get(principal(), id));
	}

	@Override
	public ResponseEntity<TrmCategory> createTrmCategory(TrmCategoryCreate request) {
		return trmCategory(HttpStatus.CREATED, this.trm.create(principal(), new TrmCategories.Create(request.getName(),
				request.getDescription(), request.getParentEntityId(), request.getEvaluationCriteria())));
	}

	@Override
	@ConditionsEnforcedByHandler(value = "TrmCategories.update: a removed assignment needs entity:delete, a created or "
			+ "removed connection of a scoping type needs visibility-scope:assign; both after the existence of the "
			+ "category and before the version check and every 422",
			probeRole = "integration-writer", probePath = "/api/v1/continuum/trm/2000000010",
			probeBody = """
					{"name": "Probe category", "description": "", "evaluationCriteria": "", "preferredStandardId": 2000000004,
					 "acceptedAlternativeIds": [], "deprecatedOptionIds": []}""")
	public ResponseEntity<TrmCategory> updateTrmCategory(Integer id, String ifMatch, TrmCategoryUpdate request) {
		requireDistinct(request.getAcceptedAlternativeIds());
		requireDistinct(request.getDeprecatedOptionIds());
		return trmCategory(HttpStatus.OK, this.trm.update(principal(), id, IfMatch.expectedVersion(ifMatch),
				new TrmCategories.Update(request.getName(), request.getDescription(), request.getEvaluationCriteria(),
						request.getPreferredStandardId(), request.getAcceptedAlternativeIds(),
						request.getDeprecatedOptionIds())));
	}

	/** The contract lists each ID at most once; a duplicate is a 400 of the request validation. */
	private static void requireDistinct(java.util.Collection<Integer> ids) {
		if (ids != null && new java.util.HashSet<>(ids).size() != ids.size()) {
			throw new jakarta.validation.ConstraintViolationException("an ID twice in a list", java.util.Set.of());
		}
	}

	private static TrmCategoryNode trmNode(TrmCategories.Node node) {
		return new TrmCategoryNode(node.entityId(), node.name(), node.parentEntityId(), node.level(),
				io.oea.api.EntityViewMapper.sourcePackage(node.sourcePackage()), trmRef(node.preferredStandard()),
				node.acceptedAlternativeCount(), node.deprecatedOptionCount(), node.classifiedEntityCount(),
				node.lastReviewed(), node.lastReviewedRestricted(), node.stale());
	}

	private static TrmSbbRef trmRef(TrmCategories.SbbRef ref) {
		return (ref != null) ? new TrmSbbRef(ref.entityId(), ref.name(), ref.governanceStatus(),
				ref.governanceStatusRestricted(), ref.imported()) : null;
	}

	private static ResponseEntity<TrmCategory> trmCategory(HttpStatus status, TrmCategories.Category category) {
		TrmCategories.Node node = category.node();
		TrmCategory body = new TrmCategory(node.entityId(), node.name(), node.parentEntityId(), node.level(),
				io.oea.api.EntityViewMapper.sourcePackage(node.sourcePackage()), trmRef(node.preferredStandard()),
				node.acceptedAlternativeCount(), node.deprecatedOptionCount(), node.classifiedEntityCount(),
				node.lastReviewed(), node.lastReviewedRestricted(), node.stale(), category.description(),
				category.evaluationCriteria(), category.evaluationCriteriaRestricted(),
				category.acceptedAlternatives().stream().map(ContinuumController::trmRef).toList(),
				category.deprecatedOptions().stream().map(ContinuumController::trmRef).toList(), category.version(),
				parts(category.missingParts()));
		return ResponseEntity.status(status).eTag("\"" + category.version() + "\"").body(body);
	}

	@Override
	public ResponseEntity<ContinuumAnalysisPlateauList> listContinuumAnalysisPlateaus() {
		return ResponseEntity.ok(new ContinuumAnalysisPlateauList(this.analysis.plateaus()
			.stream()
			.map((plateau) -> new ContinuumAnalysisPlateau(plateau.id(), plateau.name(),
					ContinuumAnalysisPlateau.StatusEnum.fromValue(plateau.status())))
			.toList()));
	}

	@Override
	public ResponseEntity<ContinuumCoverage> getContinuumCoverage(UUID plateauId, UUID solutionId, String coverage,
			String q, String sort, Integer pageSize, String cursor) {
		ContinuumAnalysis.Coverage result = this.analysis.coverage(principal(),
				new ContinuumAnalysis.CoverageQuery(plateauId, solutionId, coverage, q, sort, pageSize, cursor));
		return ResponseEntity.ok(new ContinuumCoverage(scope(result.scope()), parts(result.missingParts()),
				result.abbCount(), result.approvedAbbCount(), result.uncoveredAbbCount(),
				(result.gapRate() != null) ? BigDecimal.valueOf(result.gapRate()) : null,
				result.items().stream().map(ContinuumController::row).toList(), result.nextCursor()));
	}

	@Override
	public ResponseEntity<ContinuumCoverageDetail> getContinuumCoverageDetail(Integer id, UUID plateauId,
			UUID solutionId) {
		ContinuumAnalysis.Detail detail = this.analysis.coverageDetail(principal(), id, plateauId, solutionId);
		return ResponseEntity.ok(new ContinuumCoverageDetail(ref(detail.abb()),
				metatype(detail.metatypeId(), detail.metatypeName(), detail.metatypeAbbreviation()),
				level(detail.level()), detail.levelRestricted(),
				ContinuumCoverageDetail.ApprovalEnum.fromValue(detail.approval()), detail.covered(),
				scope(detail.scope()), parts(detail.missingParts()),
				detail.implementingSbbs()
					.stream()
					.map((sbb) -> new ContinuumCoverageSbb(sbb.entityId(), sbb.name(), sbb.governanceStatus(),
							sbb.governanceStatusRestricted(), sbb.instanceCount()))
					.toList(),
				detail.implementingSbbCount(), detail.conformingEntities().stream().map(ContinuumController::member).toList(),
				detail.conformingCount(), detail.instances().stream().map(ContinuumController::member).toList(),
				detail.viaSbbCount()));
	}

	@Override
	public ResponseEntity<ContinuumDrift> listContinuumDrift(UUID plateauId, UUID solutionId, String status, String q,
			Integer pageSize, String cursor) {
		ContinuumAnalysis.Drift drift = this.analysis.drift(principal(),
				new ContinuumAnalysis.DriftQuery(plateauId, solutionId, status, q, pageSize, cursor));
		return ResponseEntity.ok(new ContinuumDrift(scope(drift.scope()), parts(drift.missingParts()),
				drift.prohibitedEntityCount(), drift.deprecatedEntityCount(), drift.trmDeviationEntityCount(),
				drift.classifiedWithoutProductEntityCount(),
				drift.items()
					.stream()
					.map((entry) -> new ContinuumDriftEntry(entry.entityId(), entry.name(),
							metatype(entry.metatypeId(), entry.metatypeName(), entry.metatypeAbbreviation()),
							entry.products()
								.stream()
								.map((product) -> new ContinuumDriftProduct(product.entityId(), product.name(),
										ContinuumDriftProduct.StatusEnum.fromValue(product.status())))
								.toList(),
							entry.productCount(), entry.trmCategories().stream().map(ContinuumController::ref).toList(),
							entry.trmCategoryCount()))
					.toList(),
				drift.nextCursor()));
	}

	@Override
	public ResponseEntity<ContinuumDiversity> getContinuumDiversity(UUID plateauId, UUID solutionId, String view,
			String missingStandards, String q) {
		ContinuumAnalysis.Diversity diversity = this.analysis
			.diversity(new ContinuumAnalysis.DiversityQuery(plateauId, solutionId, view, missingStandards, q));
		return ResponseEntity.ok(new ContinuumDiversity(scope(diversity.scope()), parts(diversity.missingParts()),
				diversity.categoryCount(), diversity.potentialCount(), diversity.missingStandardInUseCount(),
				diversity.missingStandardCount(),
				diversity.categories()
					.stream()
					.map((category) -> new ContinuumDiversityCategory(category.entityId(), category.name(),
							category.parentEntityId(), category.level(), category.leaf(), category.sbbCount(),
							category.classifiedEntityCount(),
							(category.preferredStandard() != null) ? ref(category.preferredStandard()) : null,
							category.standardizationPotential(), category.missingStandard()))
					.toList(),
				diversity.truncated()));
	}

	@Override
	public ResponseEntity<ContinuumDiversityDetail> getContinuumDiversityDetail(Integer id, UUID plateauId,
			UUID solutionId) {
		ContinuumAnalysis.DiversityDetail detail = this.analysis.diversityDetail(principal(), id, plateauId,
				solutionId);
		return ResponseEntity.ok(new ContinuumDiversityDetail(ref(detail.category()), scope(detail.scope()),
				parts(detail.missingParts()),
				detail.sbbs()
					.stream()
					.map((sbb) -> new ContinuumDiversitySbb(sbb.entityId(), sbb.name(), sbb.governanceStatus(),
							sbb.governanceStatusRestricted(), ContinuumDiversitySbb.RoleEnum.fromValue(sbb.role()),
							sbb.entities().stream().map(ContinuumController::diversityEntity).toList(),
							sbb.entityCount()))
					.toList(),
				detail.sbbCount(), detail.withoutProduct().stream().map(ContinuumController::diversityEntity).toList(),
				detail.withoutProductCount()));
	}

	@Override
	public ResponseEntity<org.springframework.core.io.Resource> exportContinuumAnalysis(String format, UUID plateauId,
			UUID solutionId, String section, String locale) {
		ContinuumAnalysisExport.Result result = this.export.export(principal(), plateauId, solutionId, format, section,
				locale);
		return ResponseEntity.ok()
			.contentType(org.springframework.http.MediaType.parseMediaType(result.contentType()))
			.header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION,
					"attachment; filename=\"" + result.filename() + "\"")
			.header(org.springframework.http.HttpHeaders.CACHE_CONTROL, "no-store")
			.contentLength(result.body().length)
			.body(new org.springframework.core.io.ByteArrayResource(result.body()));
	}

	private static ContinuumDiversityEntity diversityEntity(ContinuumAnalysis.DiversityEntityView entity) {
		return new ContinuumDiversityEntity(entity.entityId(), entity.name(),
				metatype(entity.metatypeId(), entity.metatypeName(), entity.metatypeAbbreviation()),
				entity.categories().stream().map(ContinuumController::ref).toList(), entity.categoryCount());
	}

	@Override
	public ResponseEntity<List<ContinuumPackageSummary>> listContinuumPackages() {
		return ResponseEntity.ok(this.packages.list()
			.stream()
			.map((summary) -> new ContinuumPackageSummary(summary.shipped().packageId(), summary.shipped().name(),
					summary.shipped().version(), summary.shipped().publisher(), summary.shipped().description(),
					summary.shipped().source(), counts(summary.shipped().counts()), summary.shipped().mainCategories(),
					summary.importedVersion()))
			.toList());
	}

	@Override
	@ContractViolationResponse(shape = ContractViolationResponse.Shape.CONTINUUM_PACKAGE, status = 422,
			title = "Invalid package", detail = "The request is invalid.")
	public ResponseEntity<ContinuumPackagePreview> previewShippedContinuumPackage(String packageId) {
		return ResponseEntity.ok(preview(this.packages.previewShipped(principal(), packageId)));
	}

	@Override
	@ContractViolationResponse(shape = ContractViolationResponse.Shape.CONTINUUM_PACKAGE, status = 422,
			title = "Invalid package", detail = "The list update may contain at most 25000 IDs.")
	public ResponseEntity<ContinuumPackageImportLog> importShippedContinuumPackage(String packageId,
			ContinuumPackageImportRequest request) {
		return ResponseEntity.ok(log(this.packages.importShipped(principal(), packageId, request.getUpdate())));
	}

	@Override
	@ContractViolationResponse(shape = ContractViolationResponse.Shape.CONTINUUM_PACKAGE, status = 422,
			title = "Invalid package", detail = "The request is invalid.")
	public ResponseEntity<ContinuumPackagePreview> previewContinuumPackage(MultipartFile file) {
		return ResponseEntity.ok(preview(this.packages.preview(principal(), bytes(file), file.getOriginalFilename())));
	}

	@Override
	@ContractViolationResponse(shape = ContractViolationResponse.Shape.CONTINUUM_PACKAGE, status = 422,
			title = "Invalid package", detail = "The list update may contain at most 25000 IDs.")
	public ResponseEntity<ContinuumPackageImportLog> importContinuumPackage(MultipartFile file, List<UUID> update) {
		return ResponseEntity.ok(log(this.packages.importUpload(principal(), bytes(file), file.getOriginalFilename(),
				(update != null) ? new java.util.LinkedHashSet<>(update) : List.of())));
	}

	private static byte[] bytes(MultipartFile file) {
		try {
			return file.getBytes();
		}
		catch (java.io.IOException ex) {
			throw new java.io.UncheckedIOException(ex);
		}
	}

	private static ContinuumPackageCounts counts(ContinuumPackages.Counts counts) {
		return new ContinuumPackageCounts(counts.abb(), counts.sbb(), counts.pattern(), counts.referenceArchitecture(),
				counts.trmCategory(), counts.connections());
	}

	private static ContinuumPackagePreview preview(ContinuumPackages.Preview preview) {
		return new ContinuumPackagePreview(preview.packageId(), preview.name(), preview.version(), preview.publisher(),
				preview.description(), preview.source(),
				ContinuumPackagePreview.SourceKindEnum.fromValue(preview.sourceKind()), preview.importedVersion(),
				counts(preview.counts()), preview.mainCategories(), preview.conflictCount(),
				preview.conflicts().stream().map(ContinuumController::conflict).toList(),
				preview.noLongerInPackageCount(), preview.noLongerInPackage());
	}

	private static ContinuumPackageConflict conflict(ContinuumPackages.Conflict conflict) {
		return new ContinuumPackageConflict(UUID.fromString(conflict.id()),
				ContinuumPackageConflict.KindEnum.fromValue(conflict.kind()), conflict.name(), conflict.existingName(),
				conflict.existingKind(), io.oea.api.EntityViewMapper.sourcePackage(conflict.existingSourcePackage()),
				conflict.existingDeleted(), conflict.updatable(),
				(conflict.reason() != null) ? ContinuumPackageConflict.ReasonEnum.fromValue(conflict.reason()) : null);
	}

	private static ContinuumPackageImportLog log(ContinuumPackages.ImportLog log) {
		return new ContinuumPackageImportLog(log.packageId(), log.version(), log.name(),
				ContinuumPackageImportLog.SourceEnum.fromValue(log.source()), log.batchId(),
				log.kinds()
					.stream()
					.map((kind) -> new ContinuumPackageKindCounts(
							ContinuumPackageKindCounts.KindEnum.fromValue(kind.kind()), kind.created(), kind.updated(),
							kind.unchanged(), kind.skipped(), kind.incomplete(), kind.noLongerInPackage()))
					.toList(),
				log.skippedCount(),
				log.skipped()
					.stream()
					.map((skipped) -> new ContinuumPackageSkipped(UUID.fromString(skipped.id()),
							ContinuumPackageSkipped.KindEnum.fromValue(skipped.kind()), skipped.name(),
							ContinuumPackageSkipped.ReasonEnum.fromValue(skipped.reason())))
					.toList(),
				log.noLongerInPackageCount(), log.noLongerInPackage());
	}

	private static ContinuumAnalysisScope scope(ContinuumAnalysis.ScopeView scope) {
		return new ContinuumAnalysisScope(ContinuumAnalysisScope.KindEnum.fromValue(scope.kind()), scope.id(),
				scope.name());
	}

	private static List<ContinuumModelPartName> parts(List<String> parts) {
		return parts.stream().map(ContinuumModelPartName::fromValue).toList();
	}

	private static MetatypeSummary metatype(UUID id, String name, String abbreviation) {
		return new MetatypeSummary(id, name, (abbreviation != null) ? abbreviation : "");
	}

	private static ContinuumBuildingBlockRef ref(ContinuumAnalysis.Ref ref) {
		return new ContinuumBuildingBlockRef(ref.entityId(), ref.name());
	}

	private static ContinuumLevelValue level(ContinuumAnalysis.Level level) {
		return (level != null) ? new ContinuumLevelValue(level.id(), level.value()) : null;
	}

	private static ContinuumCoverageRow row(ContinuumAnalysis.Row row) {
		return new ContinuumCoverageRow(ref(row.abb()),
				metatype(row.metatypeId(), row.metatypeName(), row.metatypeAbbreviation()), level(row.level()),
				row.levelRestricted(), row.conformingCount(), row.viaSbbCount(),
				row.implementingSbbs().stream().map(ContinuumController::ref).toList(), row.implementingSbbCount(),
				row.covered());
	}

	private static ContinuumCoverageEntity member(ContinuumAnalysis.EntityView member) {
		return new ContinuumCoverageEntity(member.entityId(), member.name(),
				metatype(member.metatypeId(), member.metatypeName(), member.metatypeAbbreviation()),
				member.via().stream().map(ContinuumController::ref).toList(), member.viaCount());
	}

	private static ContinuumBuildingBlock item(ContinuumLibrary.Item item) {
		ContinuumBuildingBlock block = new ContinuumBuildingBlock(item.entityId(), item.name(),
				new MetatypeSummary(item.metatypeId(), item.metatypeName(),
						(item.metatypeAbbreviation() != null) ? item.metatypeAbbreviation() : ""),
				ContinuumBuildingBlock.KindEnum.fromValue(item.kind()),
				(item.level() != null) ? new ContinuumLevelValue(item.level().id(), item.level().value()) : null,
				item.levelRestricted(), item.refines().stream().map(ContinuumController::ref).toList(),
				item.refinesCount(), item.implementsList().stream().map(ContinuumController::ref).toList(),
				item.implementsCount(), item.related().stream().map(ContinuumController::ref).toList(),
				item.relatedCount(), item.composedOfAbbs().stream().map(ContinuumController::ref).toList(),
				item.composedOfAbbCount(), item.composedOfPatterns().stream().map(ContinuumController::ref).toList(),
				item.composedOfPatternCount(), io.oea.api.EntityViewMapper.sourcePackage(item.sourcePackage()),
				item.withoutAbbReference(), item.withoutComposition());
		block.setGovernanceStatus(item.governanceStatus());
		block.setGovernanceStatusRestricted(item.governanceStatusRestricted());
		return block;
	}

	private static ContinuumBuildingBlockRef ref(ContinuumLibrary.Ref ref) {
		return new ContinuumBuildingBlockRef(ref.entityId(), ref.name());
	}

	private static OeaPrincipal principal() {
		return ((OeaAuthentication) SecurityContextHolder.getContext().getAuthentication()).getPrincipal();
	}

}
