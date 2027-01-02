package io.oea.api;

import io.oea.api.generated.model.EntityConnection;
import io.oea.api.generated.model.EntityConnectionCount;
import io.oea.api.generated.model.EntityConnectionOtherEnd;
import io.oea.api.generated.model.EntityConnectionPage;
import io.oea.api.generated.model.EntityDetails;
import io.oea.api.generated.model.PageMeta;
import io.oea.api.generated.model.EntityEnd;
import io.oea.api.generated.model.EntityHistoryActor;
import io.oea.api.generated.model.EntityHistoryResponse;
import io.oea.api.generated.model.EntityHistoryResponseCreated;
import io.oea.api.generated.model.EntityOpenIssue;
import io.oea.api.generated.model.EntityVersionChange;
import io.oea.api.generated.model.EntityVersionDataType;
import io.oea.api.generated.model.EntityVersionDiff;
import io.oea.api.generated.model.EntityVersionField;
import io.oea.api.generated.model.EntityVersionState;
import io.oea.api.generated.model.EntityVersionSummary;
import io.oea.api.generated.model.FieldDiff;
import io.oea.api.generated.model.RestoredField;
import io.oea.api.generated.model.LineageCarriedBy;
import io.oea.api.generated.model.LineageDirection;
import io.oea.api.generated.model.LineageEdge;
import io.oea.api.generated.model.LineageEdgeKind;
import io.oea.api.generated.model.LineageNode;
import io.oea.api.generated.model.LineageResult;
import io.oea.api.generated.model.LineageRole;
import io.oea.api.generated.model.LineageStart;
import io.oea.api.generated.model.MetatypeSummary;
import io.oea.api.generated.model.PropertyValue;
import io.oea.api.generated.model.PropertyValueValueRef;
import io.oea.app.entitydetails.EntityValueRead;
import io.oea.app.entitydetails.EntityViewException;
import io.oea.app.entitydetails.EntityViews;
import io.oea.app.history.EntityHistory;
import io.oea.app.lineage.Lineages;
import io.oea.app.history.EntityVersions;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

/**
 * The contract's form of the values, metatypes, ends and connection counts that several controllers return (change
 * us-066-lineage-view): the diagram, the entity details, the solution details and the entity search. The mapping lives
 * here, so that the packages of the controllers do not depend on each other.
 */
public final class EntityViewMapper {

	private EntityViewMapper() {
	}

	/** A value of an entity; a value the caller may not read has {@code redacted} true and no content. */
	public static PropertyValue value(EntityValueRead.Value value) {
		PropertyValue result = new PropertyValue().propertyDefId(value.propertyDefId())
			.propertyName(value.propertyName())
			.dataType(PropertyValue.DataTypeEnum.fromValue(value.dataType()))
			.redacted(value.redacted());
		EntityValueRead.Typed typed = value.typed();
		if (typed != null) {
			result.valueText(typed.text())
				.valueInt(typed.integer())
				.valueBool(typed.bool())
				.valueDate(typed.date())
				.valueEnum(typed.enumValue());
			if (typed.reference() != null) {
				result.valueRef(new PropertyValueValueRef().id(typed.reference().id())
					.name(typed.reference().name())
					.metatypeAbbr(typed.reference().metatypeAbbreviation()));
			}
		}
		return result;
	}

	/** The metatype as the contract has it. */
	public static MetatypeSummary type(EntityViews.Type type) {
		return new MetatypeSummary().id(type.id()).name(type.name()).abbreviation(type.abbreviation());
	}

	/** An end of a connection, or {@code null}. */
	public static EntityEnd end(EntityViews.End end) {
		return (end == null) ? null : new EntityEnd(end.id(), end.name(), type(end.metatype()));
	}

	/** The counts of the connections as the contract has them. */
	public static List<EntityConnectionCount> counts(List<EntityViews.ConnectionCount> counts) {
		return counts.stream()
			.map((count) -> new EntityConnectionCount(type(count.metatype()),
					count.outgoing() ? EntityConnectionCount.DirectionEnum.OUTGOING
							: EntityConnectionCount.DirectionEnum.INCOMING,
					count.count()))
			.toList();
	}

	/** The details of an entity as the contract has them, for the work area and the portal. */
	public static EntityDetails details(EntityViews.Details details) {
		return new EntityDetails().id(details.id())
			.name(details.name())
			.description(details.description())
			.metatype(type(details.metatype()))
			.connection(details.connection())
			.version(details.version())
			.changedAt(details.changedAt().atOffset(ZoneOffset.UTC))
			.properties(details.properties().stream().map(EntityViewMapper::value).toList())
			.missingMandatory(details.missingMandatory())
			.missingConnections(details.missingConnections())
			.deleted(details.deleted())
			.deletedAt((details.deletedAt() != null) ? details.deletedAt().atOffset(ZoneOffset.UTC) : null)
			.source(end(details.source()))
			.target(end(details.target()))
			.connectionCounts(counts(details.connectionCounts()))
			.diagramCount(details.diagramCount())
			.sourcePackage(sourcePackage(details.sourcePackage()))
			.prohibitedProducts(details.prohibitedProducts().stream().map(EntityViewMapper::end).toList())
			.prohibitedProductCount(details.prohibitedProductCount())
			.withoutAbbReference(details.withoutAbbReference())
			.withoutComposition(details.withoutComposition())
			.trmDeviation((details.trmDeviation() != null)
					? new io.oea.api.generated.model.TrmDeviation(
							details.trmDeviation().categories().stream().map(EntityViewMapper::end).toList(),
							details.trmDeviation().categoryCount())
					: null)
			.nameWritable(details.nameWritable())
			.fields(fields(details.fields()));
	}

	/** The access to the mapped properties as the contract has it. */
	public static List<io.oea.api.generated.model.DiagramEntityField> fields(
			List<io.oea.app.entitydetails.EntityFieldAccess.Field> fields) {
		return fields.stream()
			.map((field) -> new io.oea.api.generated.model.DiagramEntityField(field.propertyDefId(), field.readable(),
					field.writable()))
			.toList();
	}

	/** The origin marking as the contract has it, or {@code null} for an own entity. */
	public static io.oea.api.generated.model.EntitySourcePackage sourcePackage(io.oea.app.entity.SourcePackage origin) {
		return (origin != null) ? new io.oea.api.generated.model.EntitySourcePackage(origin.packageId(),
				origin.version(), origin.name()) : null;
	}

	/**
	 * Whether the direction is {@code outgoing}.
	 *
	 * @throws EntityViewException naming {@code direction} for any other value than outgoing and incoming (400)
	 */
	public static boolean outgoing(String direction) {
		if (!"outgoing".equals(direction) && !"incoming".equals(direction)) {
			throw new EntityViewException(EntityViewException.Reason.INVALID_REQUEST,
					"The direction is outgoing or incoming.", List.of(new io.oea.app.entity.Issue("direction",
							"INVALID_DIRECTION", "The direction is outgoing or incoming.")));
		}
		return "outgoing".equals(direction);
	}

	/** One page of connections as the contract has it. */
	public static EntityConnectionPage connectionPage(EntityViews.ConnectionPage result) {
		return new EntityConnectionPage(result.items().stream().map(EntityViewMapper::connection).toList(),
				new PageMeta(result.page(), result.pageSize(), Math.toIntExact(result.totalElements()),
						result.totalPages()),
				result.nextCursor());
	}

	private static EntityConnection connection(EntityViews.Connection connection) {
		return new EntityConnection(connection.id(), connection.name(), connection.version(), type(connection.metatype()),
				connection.retiring() ? EntityConnection.LifecycleEnum.RETIRING : EntityConnection.LifecycleEnum.ACTIVE,
				new EntityConnectionOtherEnd(connection.otherId(), connection.otherName(), type(connection.otherMetatype()),
						connection.otherConnection(),
						connection.otherRetiring() ? EntityConnectionOtherEnd.LifecycleEnum.RETIRING
								: EntityConnectionOtherEnd.LifecycleEnum.ACTIVE));
	}

	/** The history of an entity as the contract has it, with the given open issues (empty in the portal). */
	public static EntityHistoryResponse history(EntityHistory.Page result, List<EntityOpenIssue> openIssues) {
		return history(result, openIssues, false);
	}

	/** As above; {@code portal} leaves the diagram of a session group out (the portal shows no diagrams). */
	public static EntityHistoryResponse history(EntityHistory.Page result, List<EntityOpenIssue> openIssues,
			boolean portal) {
		EntityHistoryResponse response = new EntityHistoryResponse().entityId(result.entityId())
			.entityName(result.entityName())
			.openIssues(openIssues)
			.currentVersion(result.currentVersion())
			.actors(result.actors().stream().map(EntityViewMapper::actor).toList())
			.versions(result.versions()
				.stream()
				.map((version) -> new EntityVersionSummary().version(version.version())
					.restoredFromVersion(version.restoredFromVersion())
					.restoredFields((version.restoredFields() != null) ? version.restoredFields()
						.stream()
						.map((field) -> new RestoredField().field(field.field())
							.label(field.label())
							.restricted(field.restricted()))
						.toList() : null)
					.reason(version.reason())
					.changedAt(time(version.changedAt()))
					.changedBy(actor(version.changedBy()))
					.sessionGroup((version.sessionGroup() == null) ? null
							: new io.oea.api.generated.model.EntitySessionGroup(version.sessionGroup().id(),
									version.sessionGroup().versionCount(),
									portal ? null : version.sessionGroup().diagramId(),
									portal ? null : version.sessionGroup().diagramName()))
					.changes(version.changes()
						.stream()
						.map((change) -> new EntityVersionChange().field(change.field())
							.label(change.label())
							.isSystemField(change.systemField())
							.restricted(change.restricted()))
						.toList()))
				.toList())
			.page(new PageMeta().page(result.page())
				.pageSize(result.pageSize())
				.totalElements(Math.toIntExact(result.totalElements()))
				.totalPages(result.totalPages()))
			.nextCursor(result.nextCursor());
		if (result.created() != null) {
			response.created(new EntityHistoryResponseCreated().changedAt(time(result.created().changedAt()))
				.changedBy(actor(result.created().changedBy())));
		}
		return response;
	}

	/** The complete state of a version as the contract has it. */
	public static EntityVersionState versionState(EntityVersions.State state) {
		return new EntityVersionState().entityId(state.entityId())
			.entityName(state.entityName())
			.version(state.version())
			.changedAt(time(state.changedAt()))
			.changedBy(actor(state.changedBy()))
			.fields(state.fields()
				.stream()
				.map((field) -> new EntityVersionField().field(field.field())
					.label(field.label())
					.isSystemField(field.systemField())
					.dataType(EntityVersionDataType.fromValue(field.dataType()))
					.value(field.value())
					.restricted(field.restricted()))
				.toList());
	}

	/** The diff of two versions as the contract has it. */
	public static EntityVersionDiff versionDiff(EntityVersions.Diff diff) {
		return new EntityVersionDiff().entityId(diff.entityId())
			.from(diff.from())
			.to(diff.to())
			.changes(diff.changes()
				.stream()
				.map((change) -> new FieldDiff().field(change.field())
					.label(change.label())
					.isSystemField(change.systemField())
					.dataType(EntityVersionDataType.fromValue(change.dataType()))
					.oldValue(change.oldValue())
					.newValue(change.newValue())
					.redacted(change.redacted()))
				.toList());
	}

	private static EntityHistoryActor actor(EntityHistory.Actor actor) {
		return new EntityHistoryActor().id(actor.id()).name(actor.name());
	}

	private static OffsetDateTime time(Instant instant) {
		return instant.atOffset(ZoneOffset.UTC);
	}

	/** The lineage as the contract has it, for the work area and the portal. */
	public static LineageResult lineage(Lineages.Result result) {
		return new LineageResult(new LineageStart(result.start().id(), result.start().name(), result.start().metatypeId()),
				LineageDirection.fromValue(result.direction().value()), result.cycleDetected(), result.truncated(),
				result.nodes().stream().map(EntityViewMapper::node).toList(),
				result.edges().stream().map(EntityViewMapper::edge).toList(), result.paths());
	}

	private static LineageNode node(Lineages.Node node) {
		return new LineageNode(node.id(), node.name(), node.metatypeId(),
				node.roles().stream().map(LineageRole::fromValue).toList(), node.depth(), node.impact());
	}

	private static LineageEdge edge(Lineages.Edge edge) {
		List<LineageCarriedBy> carried = edge.carriedBy()
			.stream()
			.map((found) -> new LineageCarriedBy(found.connectionId(), found.dataObjectId(), found.dataObjectName()))
			.toList();
		LineageEdge body = new LineageEdge(edge.id(), LineageEdgeKind.fromValue(edge.kind()), edge.metatypeId(),
				edge.sourceId(), edge.targetId(), carried, edge.carriedByTruncated(), edge.transformationRestricted());
		if (edge.transformationType() != null) {
			body.setTransformationType(edge.transformationType());
		}
		return body;
	}

	/**
	 * The direction of a lineage walk.
	 *
	 * @throws EntityViewException naming {@code direction} for any other value (400)
	 */
	public static Lineages.Direction lineageDirection(String direction) {
		if (direction == null) {
			return Lineages.Direction.BOTH;
		}
		for (Lineages.Direction candidate : Lineages.Direction.values()) {
			if (candidate.value().equals(direction)) {
				return candidate;
			}
		}
		throw new EntityViewException(EntityViewException.Reason.INVALID_REQUEST,
				"The direction is upstream, downstream, both or impact.", List.of(new io.oea.app.entity.Issue("direction",
						"INVALID_DIRECTION", "The direction is upstream, downstream, both or impact.")));
	}

}
