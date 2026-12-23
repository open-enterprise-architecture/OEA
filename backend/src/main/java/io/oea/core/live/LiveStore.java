package io.oea.core.live;

import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The reads the event stream makes once per batch of changes (design D3 of us-167-live-views): the entity
 * type of changed entities, the ends of changed connections and the scope and owner of changed catalogs.
 * Deleted rows are read too: a soft-deleted entity keeps its row.
 */
@Repository
public class LiveStore {

	private final JdbcTemplate jdbc;

	public LiveStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** An entity or connection with its type; a connection also has its two ends ({@code null} otherwise). */
	public record EntityHint(int id, UUID metatypeId, Integer sourceId, UUID sourceMetatypeId, Integer targetId,
			UUID targetMetatypeId) {
	}

	/** Scope ({@code instance} or {@code personal}) and owner of a catalog. */
	public record CatalogOwner(String scope, long ownerId) {
	}

	/** The hints of the entities with these IDs; unknown IDs are absent. */
	public Map<Integer, EntityHint> entities(Collection<Integer> ids) {
		Map<Integer, EntityHint> found = new HashMap<>();
		if (ids.isEmpty()) {
			return found;
		}
		this.jdbc.query("""
				SELECT e.id, e.metatype_id, c.source_entity_id, s.metatype_id, c.target_entity_id, t.metatype_id
				FROM entities e
				LEFT JOIN entity_connections c ON c.entity_id = e.id
				LEFT JOIN entities s ON s.id = c.source_entity_id
				LEFT JOIN entities t ON t.id = c.target_entity_id
				WHERE e.id = ANY (?)""", (rs) -> {
			int sourceId = rs.getInt(3);
			Integer source = rs.wasNull() ? null : sourceId;
			int targetId = rs.getInt(5);
			Integer target = rs.wasNull() ? null : targetId;
			found.put(rs.getInt(1), new EntityHint(rs.getInt(1), rs.getObject(2, UUID.class), source,
					rs.getObject(4, UUID.class), target, rs.getObject(6, UUID.class)));
		}, (Object) ids.toArray(Integer[]::new));
		return found;
	}

	/**
	 * The entities and connections that the diagrams show now (shapes of entities, edges of connections),
	 * at most {@code limit}; a deleted diagram keeps its shapes and is read as well.
	 */
	public Set<Integer> diagramEntities(Collection<UUID> diagramIds, int limit) {
		Set<Integer> found = new LinkedHashSet<>();
		if (diagramIds.isEmpty()) {
			return found;
		}
		this.jdbc.query("""
				SELECT entity_id FROM (
				    SELECT entity_id FROM diagram_shapes WHERE diagram_id = ANY (?::uuid[])
				    UNION
				    SELECT connection_id FROM diagram_edges WHERE diagram_id = ANY (?::uuid[])
				) shown LIMIT ?""", (rs) -> {
					found.add(rs.getInt(1));
				}, diagramIds.stream().map(UUID::toString).toArray(String[]::new),
				diagramIds.stream().map(UUID::toString).toArray(String[]::new), limit);
		return found;
	}

	/** Scope and owner of the catalogs with these IDs; unknown IDs are absent. */
	public Map<UUID, CatalogOwner> catalogs(Collection<UUID> ids) {
		Map<UUID, CatalogOwner> found = new HashMap<>();
		if (ids.isEmpty()) {
			return found;
		}
		this.jdbc.query("SELECT id, scope, created_by FROM catalogs WHERE id = ANY (?)",
				(rs) -> {
					found.put(rs.getObject(1, UUID.class), new CatalogOwner(rs.getString(2), rs.getLong(3)));
				}, (Object) ids.toArray(UUID[]::new));
		return found;
	}

}
