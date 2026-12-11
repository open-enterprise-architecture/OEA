package io.oea.api.continuum;

import io.oea.api.generated.EnterpriseContinuumApi;
import io.oea.api.generated.model.ContinuumBuildingBlock;
import io.oea.api.generated.model.ContinuumBuildingBlockCreate;
import io.oea.api.generated.model.ContinuumBuildingBlockCreated;
import io.oea.api.generated.model.ContinuumBuildingBlockPage;
import io.oea.api.generated.model.ContinuumBuildingBlockRef;
import io.oea.api.generated.model.ContinuumLevelValue;
import io.oea.api.generated.model.MetatypeSummary;
import io.oea.app.continuum.ContinuumLibrary;
import io.oea.app.entity.EntityInput;
import io.oea.app.security.OeaPrincipal;
import io.oea.audit.AuditEvent;
import io.oea.config.security.OeaAuthentication;
import java.util.List;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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

	public ContinuumController(ContinuumLibrary library) {
		this.library = library;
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
