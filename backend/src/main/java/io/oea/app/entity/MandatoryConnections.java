package io.oea.app.entity;

import io.oea.app.metamodel.MandatoryConnectionRules;
import io.oea.app.metamodel.MandatoryConnectionRules.Active;
import io.oea.core.entity.MandatoryConnectionStore;
import io.oea.core.entity.MandatoryConnectionStore.Lacking;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * The mandatory connections of entities (US-189, REQ-243; design D3 to D6 of us-189-mandatory-connections): which
 * entities lack one, and the rejection of a change or a deletion that leaves one without. Every check looks at the
 * state after the step and runs in the transaction of the caller.
 */
@Component
public class MandatoryConnections {

	private final MandatoryConnectionRules rules;

	private final MandatoryConnectionStore store;

	MandatoryConnections(MandatoryConnectionRules rules, MandatoryConnectionStore store) {
		this.rules = rules;
		this.store = store;
	}

	/** An active entity without the connection of a rule; {@code label} names the connection. */
	public record Gap(int entityId, String entityName, UUID metatypeId, UUID ruleId, String label) {

		/** The issue of a change that needs the connection, at the field that names the entity. */
		public Issue issue(String field) {
			return MandatoryConnections.issue(field, this.label);
		}

	}

	/** The issue of a new entity of a batch, which has no connection yet. */
	static Issue issue(Active rule) {
		return issue("connections", rule.label());
	}

	private static Issue issue(String field, String label) {
		return new Issue(field, MandatoryConnectionException.CODE,
				"The mandatory connection " + label + " is missing.");
	}

	/** The rules that apply now; load them once for a write of many entities. */
	public List<Active> rules() {
		return this.rules.active();
	}

	/** The gaps of all active entities, in the order of the rules. */
	public List<Gap> all() {
		return gaps(rules(), null, List.of());
	}

	/** The gaps of the active ones among the entities. */
	public List<Gap> of(Collection<Integer> entityIds) {
		return entityIds.isEmpty() ? List.of() : gaps(rules(), entityIds, List.of());
	}

	/** As {@link #of(Collection)}, with the entities and connections in {@code gone} counted as deleted. */
	List<Gap> gaps(List<Active> active, Collection<Integer> entityIds, Collection<Integer> gone) {
		List<Gap> gaps = new ArrayList<>();
		for (Active rule : active) {
			for (Lacking entity : this.store.lacking(rule.search(), entityIds, gone)) {
				if (!gone.contains(entity.entityId())) {
					gaps.add(new Gap(entity.entityId(), entity.name(), entity.metatypeId(), rule.id(), rule.label()));
				}
			}
		}
		return gaps;
	}

	/**
	 * Requires the connections of changed entities.
	 *
	 * @param fields the field of the request that names each entity
	 * @return the issues, empty when every entity has its connections
	 */
	public List<Issue> issues(Map<Integer, String> fields) {
		return of(fields.keySet()).stream().map((gap) -> gap.issue(fields.get(gap.entityId()))).toList();
	}

	/** The entities at the ends of connections about to be deleted, with the gaps they have already. */
	public record Watch(Set<Integer> entityIds, Set<String> before) {
	}

	/** Remembers the ends of the connections before a step that deletes them and may replace them. */
	public Watch watch(Collection<Integer> connectionIds) {
		List<Active> active = connectionIds.isEmpty() ? List.of() : rules();
		if (active.isEmpty()) {
			return new Watch(Set.of(), Set.of());
		}
		Set<Integer> ends = Set.copyOf(this.store.ends(connectionIds));
		Set<String> before = new HashSet<>();
		gaps(active, ends, List.of()).forEach((gap) -> before.add(key(gap)));
		return new Watch(ends, before);
	}

	/** The gap that the step opened at a watched entity, or {@code null}. */
	public Gap opened(Watch watch) {
		return of(watch.entityIds()).stream().filter((gap) -> !watch.before().contains(key(gap))).findFirst().orElse(null);
	}

	/**
	 * Rejects the deletion of the entities and connections when an entity that stays would lose its last mandatory
	 * connection; a gap it has already does not block.
	 *
	 * @throws MandatoryConnectionException naming the entity and the connection (422)
	 */
	public void requireKept(Collection<Integer> deleted, String field) {
		Watch watch = watch(deleted);
		if (watch.entityIds().isEmpty()) {
			return;
		}
		gaps(rules(), watch.entityIds(), deleted).stream()
			.filter((gap) -> !watch.before().contains(key(gap)))
			.findFirst()
			.ifPresent((gap) -> {
				throw new MandatoryConnectionException(field, gap);
			});
	}

	private static String key(Gap gap) {
		return gap.entityId() + "/" + gap.ruleId();
	}

	/** The IDs of the rules that the entity does not fulfil, in their order; none for a deleted entity. */
	public List<UUID> missing(int entityId) {
		return of(List.of(entityId)).stream().map(Gap::ruleId).toList();
	}

	/** The labels of the missing connections per entity. */
	public Map<Integer, List<String>> labels(Collection<Integer> entityIds) {
		Map<Integer, List<String>> labels = new HashMap<>();
		of(entityIds).forEach((gap) -> labels.computeIfAbsent(gap.entityId(), (key) -> new ArrayList<>()).add(gap.label()));
		return labels;
	}

}
