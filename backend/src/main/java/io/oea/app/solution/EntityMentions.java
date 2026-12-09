package io.oea.app.solution;

import io.oea.core.solution.MentionStore;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Entity mentions in the documentation (design D2 and D4 of us-073-entity-mentions; US-073, REQ-070): the names of
 * entities and proposed entities by ID for the rendering of a mention, and the search of the entities and proposed
 * entities a solution document can mention. Both read only names, metatypes and IDs, need {@code entity:read} (the
 * contract checks it) and are not audited.
 */
@Service
public class EntityMentions {

	/** The most IDs one request resolves, entity and delta IDs together. */
	public static final int MAX_IDS = 200;

	private static final int MAX_ENTITY_ID = Integer.MAX_VALUE;

	private final MentionStore store;

	private final Solutions solutions;

	EntityMentions(MentionStore store, Solutions solutions) {
		this.store = store;
		this.solutions = solutions;
	}

	/** The name of an entity. */
	public record EntityName(int id, String name) {
	}

	/** The name of a delta {@code new}; {@code entityId} is {@code null} for a proposed entity. */
	public record DeltaName(UUID deltaId, String name, Integer entityId) {
	}

	/** The resolved names; an ID that could not be resolved is not in it. */
	public record Names(List<EntityName> entities, List<DeltaName> deltas) {
	}

	/** An entity or a proposed entity a mention can name; exactly one of {@code entityId} and {@code deltaId} is set. */
	public record Target(Integer entityId, UUID deltaId, String name, UUID metatypeId, String metatypeName,
			String metatypeAbbreviation) {
	}

	/** One page of the targets of a mention. */
	public record TargetPage(List<Target> items, int page, int pageSize, long totalElements, int totalPages) {
	}

	/**
	 * The names of the entities and deltas, in the state of the solution if one is given.
	 *
	 * @throws InvalidMentionQueryException for no ID, more than 200 IDs together or an ID out of range (400)
	 * @throws java.util.NoSuchElementException for an unknown solution (404)
	 */
	@Transactional(readOnly = true)
	public Names resolve(List<Integer> entityIds, List<UUID> deltaIds, UUID solutionId) {
		List<Integer> ids = (entityIds != null) ? entityIds : List.of();
		List<UUID> deltas = (deltaIds != null) ? deltaIds : List.of();
		if (ids.size() + deltas.size() < 1 || ids.size() + deltas.size() > MAX_IDS) {
			throw new InvalidMentionQueryException("ids", "A request resolves 1 to " + MAX_IDS + " IDs.");
		}
		for (Integer id : ids) {
			if (id == null || id < 1 || id > MAX_ENTITY_ID) {
				throw new InvalidMentionQueryException("ids", "An entity ID is 1 to 2147483647.");
			}
		}
		if (deltas.contains(null)) {
			throw new InvalidMentionQueryException("deltaIds", "A delta ID is a UUID.");
		}
		List<Integer> distinctIds = new ArrayList<>(new TreeSet<>(ids));
		List<UUID> distinctDeltas = new ArrayList<>(new TreeSet<>(deltas));
		if (solutionId == null) {
			return names(this.store.repositoryNames(distinctIds), this.store.repositoryDeltaNames(distinctDeltas));
		}
		this.solutions.get(solutionId);
		List<UUID> layers = this.store.layers(solutionId);
		return names(this.store.solutionNames(layers, solutionId, distinctIds),
				this.store.solutionDeltaNames(layers, solutionId, distinctDeltas));
	}

	private static Names names(List<MentionStore.EntityName> entities, List<MentionStore.DeltaName> deltas) {
		return new Names(entities.stream().map((entity) -> new EntityName(entity.id(), entity.name())).toList(),
				deltas.stream().map((delta) -> new DeltaName(delta.deltaId(), delta.name(), delta.entityId())).toList());
	}

	/**
	 * One page of what a mention in a solution document can name, by name ignoring case, then ID.
	 *
	 * @throws java.util.NoSuchElementException for an unknown solution (404)
	 */
	@Transactional(readOnly = true)
	public TargetPage search(UUID solutionId, String q, int page, int pageSize) {
		this.solutions.get(solutionId);
		List<UUID> layers = this.store.layers(solutionId);
		String search = (q != null && !q.isBlank()) ? q : "";
		long total = this.store.countTargets(layers, solutionId, search);
		List<Target> items = this.store.targets(layers, solutionId, search, pageSize, (long) page * pageSize)
			.stream()
			.map((target) -> new Target(target.entityId(), target.deltaId(), target.name(), target.metatypeId(),
					target.metatypeName(), target.metatypeAbbreviation()))
			.toList();
		return new TargetPage(items, page, pageSize, total, Math.toIntExact((total + pageSize - 1) / pageSize));
	}

}
