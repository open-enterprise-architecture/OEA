package io.oea.core.entity;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Which entities lack a mandatory connection (design D6 of us-189-mandatory-connections); computed, never stored. */
@Repository
public class MandatoryConnectionStore {

	private final JdbcTemplate jdbc;

	public MandatoryConnectionStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * What to look for: entities of {@code metatypes} without a connection of {@code connectionTypes} in the direction,
	 * with an entity of {@code others} at the other end ({@code null} for any); the subtypes are resolved already.
	 */
	public record Search(Set<UUID> metatypes, Set<UUID> connectionTypes, boolean outgoing, Set<UUID> others) {
	}

	/** An active entity without the connection. */
	public record Lacking(int entityId, String name, UUID metatypeId) {
	}

	/**
	 * The active entities without the connection, by ID.
	 *
	 * @param entityIds the entities to look at, {@code null} for all
	 * @param gone connections and other ends that count as deleted
	 */
	public List<Lacking> lacking(Search search, Collection<Integer> entityIds, Collection<Integer> gone) {
		if (entityIds != null && entityIds.isEmpty()) {
			return List.of();
		}
		String own = search.outgoing() ? "source_entity_id" : "target_entity_id";
		String other = search.outgoing() ? "target_entity_id" : "source_entity_id";
		Integer[] ids = (entityIds != null) ? entityIds.toArray(Integer[]::new) : null;
		Integer[] deleted = gone.toArray(Integer[]::new);
		String[] others = (search.others() != null) ? texts(search.others()) : null;
		return this.jdbc.query("""
				SELECT e.id, e.name, e.metatype_id FROM entities e
				WHERE e.deleted_at IS NULL AND e.metatype_id = ANY (?::uuid[])
				  AND (?::int[] IS NULL OR e.id = ANY (?::int[]))
				  AND NOT EXISTS (
				      SELECT 1 FROM entity_connections c
				      JOIN entities k ON k.id = c.entity_id AND k.deleted_at IS NULL AND k.metatype_id = ANY (?::uuid[])
				      JOIN entities o ON o.id = c.%s AND o.deleted_at IS NULL
				      WHERE c.%s = e.id AND (?::uuid[] IS NULL OR o.metatype_id = ANY (?::uuid[]))
				        AND k.id <> ALL (?::int[]) AND o.id <> ALL (?::int[]))
				ORDER BY e.id""".formatted(other, own),
				(rs, n) -> new Lacking(rs.getInt(1), rs.getString(2), rs.getObject(3, UUID.class)),
				texts(search.metatypes()), ids, ids, texts(search.connectionTypes()), others, others, deleted, deleted);
	}

	/** The ends of the connections among {@code ids}. */
	public List<Integer> ends(Collection<Integer> ids) {
		Integer[] array = ids.toArray(Integer[]::new);
		return this.jdbc.queryForList("""
				SELECT source_entity_id FROM entity_connections WHERE entity_id = ANY (?)
				UNION SELECT target_entity_id FROM entity_connections WHERE entity_id = ANY (?)""", Integer.class, array,
				array);
	}

	private static String[] texts(Set<UUID> ids) {
		return ids.stream().map(UUID::toString).toArray(String[]::new);
	}

}
