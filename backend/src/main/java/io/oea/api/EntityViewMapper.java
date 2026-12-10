package io.oea.api;

import io.oea.api.generated.model.EntityConnection;
import io.oea.api.generated.model.EntityConnectionCount;
import io.oea.api.generated.model.EntityConnectionOtherEnd;
import io.oea.api.generated.model.EntityConnectionPage;
import io.oea.api.generated.model.EntityDetails;
import io.oea.api.generated.model.PageMeta;
import io.oea.api.generated.model.EntityEnd;
import io.oea.api.generated.model.MetatypeSummary;
import io.oea.api.generated.model.PropertyValue;
import io.oea.api.generated.model.PropertyValueValueRef;
import io.oea.app.entitydetails.EntityValueRead;
import io.oea.app.entitydetails.EntityViewException;
import io.oea.app.entitydetails.EntityViews;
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
			.deleted(details.deleted())
			.deletedAt((details.deletedAt() != null) ? details.deletedAt().atOffset(ZoneOffset.UTC) : null)
			.source(end(details.source()))
			.target(end(details.target()))
			.connectionCounts(counts(details.connectionCounts()))
			.diagramCount(details.diagramCount());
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

}
