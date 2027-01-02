package io.oea.app.entitydetails;

import io.oea.app.entity.MandatoryConnections;
import io.oea.app.entity.MetatypeRules;
import io.oea.app.metamodel.OverrideAccessAudit;
import io.oea.app.metamodel.PropertyAccess;
import io.oea.app.security.OeaPrincipal;
import io.oea.core.diagram.DiagramShapeStore;
import io.oea.core.entity.LabeledValue;
import io.oea.core.entity.MetatypeRuleStore;
import io.oea.core.entity.PropertyValueStore;
import io.oea.core.entity.TypedValue;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.ArrayList;
import org.springframework.stereotype.Component;

/**
 * The read of the values of an entity (design D1 of us-066-lineage-view, extracted from the details
 * of a diagram entity of us-074-diagram-entity-details): the values the entity has, redacted for a
 * caller who may not read them (REQ-160), the mandatory properties without a value, and the
 * {@code property-override-access} event of a value read through an override role, with the channel of
 * the read.
 */
@Component
public class EntityValueRead {

	private final PropertyValueStore valueStore;

	private final MetatypeRuleStore ruleStore;

	private final DiagramShapeStore shapes;

	private final OverrideAccessAudit overrideAudit;

	private final Clock clock;

	private final MandatoryConnections mandatory;

	EntityValueRead(PropertyValueStore valueStore, MetatypeRuleStore ruleStore, DiagramShapeStore shapes,
			OverrideAccessAudit overrideAudit, Clock clock, MandatoryConnections mandatory) {
		this.mandatory = mandatory;
		this.valueStore = valueStore;
		this.ruleStore = ruleStore;
		this.shapes = shapes;
		this.overrideAudit = overrideAudit;
		this.clock = clock;
	}

	/** A reference to an entity in a value. */
	public record Reference(int id, String name, String metatypeAbbreviation) {
	}

	/** A typed value: at most one component is set. */
	public record Typed(String text, Long integer, Boolean bool, LocalDate date, String enumValue,
			Reference reference) {
	}

	/** A value of the entity; {@code typed} is {@code null} when {@code redacted}. */
	public record Value(UUID propertyDefId, String propertyName, String dataType, boolean redacted, Typed typed) {
	}

	/** The values of an entity and, by definition, the names of those read through an override role. */
	public record Read(List<Value> values, Map<UUID, String> overridden) {
	}

	/** The values the entity has; a value the snapshot may not read is redacted. */
	public Read read(PropertyAccess.Snapshot snapshot, int entityId) {
		List<Value> values = new ArrayList<>();
		Map<UUID, String> overridden = new LinkedHashMap<>();
		for (PropertyValueStore.NamedValue named : this.valueStore.labeledValues(List.of(entityId))
			.getOrDefault(entityId, List.of())) {
			if (snapshot.readableFor(named.propertyDefId(), entityId)) {
				values.add(new Value(named.propertyDefId(), named.propertyName(), named.dataType(), false,
						typed(named.value())));
				if (snapshot.throughOverrideFor(named.propertyDefId(), entityId)) {
					overridden.put(named.propertyDefId(), named.propertyName());
				}
			}
			else {
				values.add(new Value(named.propertyDefId(), named.propertyName(), named.dataType(), true, null));
			}
		}
		return new Read(values, overridden);
	}

	/**
	 * Writes the one {@code property-override-access} event of the read, if a value was read through an
	 * override role; the target is the entity {@code targetType} {@code targetId} the caller names.
	 */
	public void audit(OeaPrincipal principal, String channel, String targetType, String targetId, Read read,
			int entityId) {
		if (read.overridden().isEmpty()) {
			return;
		}
		Map<UUID, List<Integer>> entities = new LinkedHashMap<>();
		read.overridden().keySet().forEach((definition) -> entities.put(definition, List.of(entityId)));
		this.overrideAudit.append(principal, channel, 0, targetType, targetId, read.overridden(), entities);
	}

	/**
	 * The names of the mandatory properties of the current metatype of each entity that have no
	 * value, ordered by name ignoring case, then its missing mandatory connections. Incompleteness is computed, not stored.
	 */
	public Map<Integer, List<String>> missingMandatory(Map<Integer, UUID> metatypes) {
		Map<Integer, List<String>> missing = new HashMap<>();
		if (metatypes.isEmpty()) {
			return missing;
		}
		MetatypeRules rules = MetatypeRules.load(this.ruleStore, LocalDate.now(this.clock));
		Map<Integer, Set<UUID>> values = this.shapes.valueProperties(metatypes.keySet());
		metatypes.forEach((entityId, metatypeId) -> {
			List<String> names = missing(rules, metatypeId, values.getOrDefault(entityId, Set.of()));
			if (!names.isEmpty()) {
				missing.put(entityId, names);
			}
		});
		// the missing connections follow the properties (design D6 of us-189-mandatory-connections)
		missingConnections(metatypes.keySet()).forEach((entityId, labels) -> missing.merge(entityId, labels,
				(names, more) -> java.util.stream.Stream.concat(names.stream(), more.stream()).toList()));
		return missing;
	}

	/** The missing mandatory connections of the active ones among the entities, in words. */
	public Map<Integer, List<String>> missingConnections(java.util.Collection<Integer> entityIds) {
		return this.mandatory.labels(entityIds);
	}

	/** The mandatory properties of the metatype whose definition is not in {@code have}, by name ignoring case. */
	public List<String> missingMandatory(UUID metatypeId, Set<UUID> have) {
		return missing(MetatypeRules.load(this.ruleStore, LocalDate.now(this.clock)), metatypeId, have);
	}

	private static List<String> missing(MetatypeRules rules, UUID metatypeId, Set<UUID> have) {
		MetatypeRules.Metatype metatype = rules.metatype(metatypeId);
		if (metatype == null) {
			return List.of();
		}
		return metatype.mappings()
			.values()
			.stream()
			.filter((mapping) -> "mandatory".equals(mapping.necessity()) && !have.contains(mapping.definition().id()))
			.map((mapping) -> mapping.definition().name())
			.sorted(Comparator.comparing((String name) -> name.toLowerCase(Locale.ROOT))
				.thenComparing(Comparator.naturalOrder()))
			.toList();
	}

	/** The typed value of a labeled value, or {@code null} for no value. */
	public static Typed typed(LabeledValue labeled) {
		TypedValue value = (labeled != null) ? labeled.value() : null;
		if (value == null) {
			return null;
		}
		Reference reference = (value.reference() != null)
				? new Reference(value.reference(), labeled.referenceName(), labeled.referenceAbbreviation()) : null;
		return new Typed(value.text(), value.integer(), value.bool(), value.date(), value.enumValue(), reference);
	}

}
