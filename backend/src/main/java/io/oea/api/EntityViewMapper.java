package io.oea.api;

import io.oea.api.generated.model.EntityConnectionCount;
import io.oea.api.generated.model.EntityEnd;
import io.oea.api.generated.model.MetatypeSummary;
import io.oea.api.generated.model.PropertyValue;
import io.oea.api.generated.model.PropertyValueValueRef;
import io.oea.app.entitydetails.EntityValueRead;
import io.oea.app.entitydetails.EntityViews;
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

}
