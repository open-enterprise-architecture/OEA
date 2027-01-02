package io.oea.api.lineage;

import io.oea.api.generated.LineageApi;
import io.oea.api.generated.model.LineageQuery;
import io.oea.api.generated.model.LineageResult;
import io.oea.api.EntityViewMapper;
import io.oea.api.generated.model.DiagramEntity;
import io.oea.api.generated.model.DiagramEntityPage;
import io.oea.api.generated.model.PageMeta;
import io.oea.app.entitydetails.EntityViews;
import io.oea.app.lineage.Lineages;
import java.util.UUID;
import io.oea.app.security.OeaPrincipal;
import io.oea.config.security.OeaAuthentication;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.RestController;

/** The data lineage query (UC-08, US-065, REQ-062; design D4 of us-065-lineage-model-and-query). */
@RestController
public class LineageController implements LineageApi {

	private static final int DEFAULT_MAX_DEPTH = 50;

	private final Lineages lineages;

	private final EntityViews entities;

	public LineageController(Lineages lineages, EntityViews entities) {
		this.lineages = lineages;
		this.entities = entities;
	}

	@Override
	public ResponseEntity<LineageResult> queryLineage(LineageQuery request) {
		Lineages.Direction direction = (request.getDirection() != null)
				? Lineages.Direction.valueOf(request.getDirection().name()) : Lineages.Direction.BOTH;
		Lineages.Result result = this.lineages.query(principal(),
				new Lineages.Query(request.getStartEntityId(), direction,
						(request.getMaxDepth() != null) ? request.getMaxDepth() : DEFAULT_MAX_DEPTH,
						request.getMetatypeIds(), request.getDataObjectId()));
		return ResponseEntity.ok(EntityViewMapper.lineage(result));
	}

	@Override
	public ResponseEntity<DiagramEntityPage> searchEntities(String q, UUID metatypeId, UUID mandatoryConnectionId,
			String match, Integer page, Integer pageSize) {
		EntityViews.EntityPage result = this.entities.search(
				new EntityViews.Search(q, "exact".equals(match), metatypeId, mandatoryConnectionId), (page != null) ? page : 0,
				(pageSize != null) ? pageSize : 50);
		return ResponseEntity.ok(new DiagramEntityPage(result.items()
			.stream()
			.map((found) -> new DiagramEntity(found.id(), found.name(), EntityViewMapper.type(found.metatype()),
					found.childCount(), found.parentEntityId()))
			.toList(), new PageMeta(result.page(), result.pageSize(), Math.toIntExact(result.totalElements()),
					result.totalPages())));
	}

	private static OeaPrincipal principal() {
		return ((OeaAuthentication) SecurityContextHolder.getContext().getAuthentication()).getPrincipal();
	}

}
