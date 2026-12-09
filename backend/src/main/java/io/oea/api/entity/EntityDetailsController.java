package io.oea.api.entity;

import io.oea.api.EntityViewMapper;
import io.oea.api.generated.EntityDetailsApi;
import io.oea.api.generated.model.DiagramViewpoint;
import io.oea.api.generated.model.EntityConnection;
import io.oea.api.generated.model.EntityConnectionOtherEnd;
import io.oea.api.generated.model.EntityConnectionPage;
import io.oea.api.generated.model.EntityDetails;
import io.oea.api.generated.model.EntityDiagramUsage;
import io.oea.api.generated.model.DeltaEntityName;
import io.oea.api.generated.model.EntityDiagramUsagePage;
import io.oea.api.generated.model.EntityName;
import io.oea.api.generated.model.EntityNameList;
import io.oea.api.generated.model.EntityNameQuery;
import io.oea.api.generated.model.PageMeta;
import io.oea.api.generated.model.ViewpointNotation;
import io.oea.app.entitydetails.EntityViewException;
import io.oea.app.entitydetails.EntityViews;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.solution.EntityMentions;
import io.oea.app.solution.SolutionEntityDetails;
import io.oea.config.security.OeaAuthentication;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.NativeWebRequest;

/**
 * The details of one entity, its connections and its diagram usages (SCR-012; design D1 and D5 of
 * us-066-lineage-view). The connections of an entity in the state of a solution are answered by
 * {@link SolutionEntityDetails}.
 */
@RestController
public class EntityDetailsController implements EntityDetailsApi {

	private final EntityViews views;

	private final SolutionEntityDetails solutionDetails;

	private final EntityMentions mentions;

	public EntityDetailsController(EntityViews views, SolutionEntityDetails solutionDetails, EntityMentions mentions) {
		this.views = views;
		this.solutionDetails = solutionDetails;
		this.mentions = mentions;
	}

	/** No example responses are rendered. */
	@Override
	public Optional<NativeWebRequest> getRequest() {
		return Optional.empty();
	}

	@Override
	public ResponseEntity<EntityDetails> getEntityDetails(Integer id) {
		EntityViews.Details details = this.views.details(principal(), id);
		return ResponseEntity.ok(new EntityDetails().id(details.id())
			.name(details.name())
			.description(details.description())
			.metatype(EntityViewMapper.type(details.metatype()))
			.connection(details.connection())
			.version(details.version())
			.properties(details.properties().stream().map(EntityViewMapper::value).toList())
			.missingMandatory(details.missingMandatory())
			.deleted(details.deleted())
			.deletedAt((details.deletedAt() != null) ? details.deletedAt().atOffset(ZoneOffset.UTC) : null)
			.source(EntityViewMapper.end(details.source()))
			.target(EntityViewMapper.end(details.target()))
			.connectionCounts(EntityViewMapper.counts(details.connectionCounts()))
			.diagramCount(details.diagramCount()));
	}

	@Override
	public ResponseEntity<EntityNameList> resolveEntityNames(EntityNameQuery query) {
		EntityMentions.Names names = this.mentions.resolve(query.getIds(), query.getDeltaIds(), query.getSolutionId());
		return ResponseEntity.ok(new EntityNameList(
				names.entities().stream().map((entity) -> new EntityName(entity.id(), entity.name())).toList(),
				names.deltas()
					.stream()
					.map((delta) -> new DeltaEntityName(delta.deltaId(), delta.name(), delta.entityId()))
					.toList()));
	}

	@Override
	public ResponseEntity<EntityConnectionPage> listEntityConnections(Integer id, UUID metatypeId, String direction,
			UUID solutionId, Integer page, Integer pageSize, String cursor) {
		if (!"outgoing".equals(direction) && !"incoming".equals(direction)) {
			throw new EntityViewException(EntityViewException.Reason.INVALID_REQUEST,
					"The direction is outgoing or incoming.", List.of(new io.oea.app.entity.Issue("direction",
							"INVALID_DIRECTION", "The direction is outgoing or incoming.")));
		}
		boolean outgoing = "outgoing".equals(direction);
		EntityViews.ConnectionPage result = (solutionId != null)
				? this.solutionDetails.connections(principal(), solutionId, id, metatypeId, outgoing, page(page),
						size(pageSize), cursor)
				: this.views.connections(principal(), id, metatypeId, outgoing, page(page), size(pageSize), cursor);
		return ResponseEntity.ok(new EntityConnectionPage(result.items().stream().map(EntityDetailsController::connection).toList(),
				new PageMeta(result.page(), result.pageSize(), Math.toIntExact(result.totalElements()),
						result.totalPages()),
				result.nextCursor()));
	}

	@Override
	public ResponseEntity<EntityDiagramUsagePage> listEntityDiagramUsages(Integer id, Integer page, Integer pageSize,
			String cursor) {
		EntityViews.UsagePage result = this.views.usages(principal(), id, page(page), size(pageSize), cursor);
		return ResponseEntity.ok(new EntityDiagramUsagePage(result.items()
			.stream()
			.map((usage) -> new EntityDiagramUsage(usage.diagramId(), usage.name(),
					new DiagramViewpoint(usage.viewpointId(), usage.viewpointName(),
							ViewpointNotation.fromValue(usage.viewpointNotation())),
					usage.count(), usage.updatedAt().atOffset(ZoneOffset.UTC)))
			.toList(),
				new PageMeta(result.page(), result.pageSize(), Math.toIntExact(result.totalElements()),
						result.totalPages()),
				result.nextCursor()));
	}

	private static EntityConnection connection(EntityViews.Connection connection) {
		return new EntityConnection(connection.id(), connection.name(), connection.version(), EntityViewMapper.type(connection.metatype()),
				connection.retiring() ? EntityConnection.LifecycleEnum.RETIRING : EntityConnection.LifecycleEnum.ACTIVE,
				new EntityConnectionOtherEnd(connection.otherId(), connection.otherName(), EntityViewMapper.type(connection.otherMetatype()),
						connection.otherConnection(),
						connection.otherRetiring() ? EntityConnectionOtherEnd.LifecycleEnum.RETIRING
								: EntityConnectionOtherEnd.LifecycleEnum.ACTIVE));
	}

	private static int page(Integer page) {
		return (page != null) ? page : 0;
	}

	private static int size(Integer pageSize) {
		return (pageSize != null) ? pageSize : 50;
	}

	private static OeaPrincipal principal() {
		return ((OeaAuthentication) SecurityContextHolder.getContext().getAuthentication()).getPrincipal();
	}

}
