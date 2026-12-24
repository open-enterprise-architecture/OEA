package io.oea.core.entity;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Searching entities by name within a set of metatypes (ADR-051: SQL only in core), for the entity
 * search of a diagram (us-074-diagram-canvas D2). Only entities that are not deleted are found.
 */
@Repository
public class EntitySearchStore {

	private final JdbcTemplate jdbc;

	public EntitySearchStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * A found entity with the name and abbreviation of its metatype, the number of its children that
	 * are not deleted and its parent ({@code null} at the root level or when the parent is deleted).
	 */
	public record Found(int id, String name, UUID metatypeId, String metatypeName, String metatypeAbbreviation,
			int childCount, Integer parentEntityId) {
	}

	/**
	 * How the name filter matches: {@code CONTAINS} with an escaped {@code ILIKE} pattern, {@code EXACT}
	 * with the whole name compared ignoring case and spaces around the stored name
	 * (us-171-stencil-list D1).
	 */
	public enum Mode {

		CONTAINS, EXACT

	}

	/** One page of the entities of the metatypes whose name matches {@code like} (an escaped pattern or {@code null}), by name ignoring case, then ID. */
	public List<Found> page(Collection<UUID> metatypeIds, String like, int limit, long offset) {
		return page(metatypeIds, Mode.CONTAINS, like, limit, offset);
	}

	/**
	 * One page as above; with {@link Mode#EXACT} {@code filter} is the stripped name itself, not a
	 * pattern, and {@code null} finds nothing.
	 */
	public List<Found> page(Collection<UUID> metatypeIds, Mode mode, String filter, int limit, long offset) {
		if (metatypeIds.isEmpty() || (mode == Mode.EXACT && filter == null)) {
			return List.of();
		}
		List<Object> args = new ArrayList<>();
		String where = filter(metatypeIds, mode, filter, args);
		args.add(limit);
		args.add(offset);
		return this.jdbc.query("""
				SELECT e.id, e.name, e.metatype_id, m.name, m.abbreviation,
				       (SELECT count(*) FROM entities c WHERE c.parent_entity_id = e.id AND c.deleted_at IS NULL),
				       (SELECT p.id FROM entities p WHERE p.id = e.parent_entity_id AND p.deleted_at IS NULL)
				FROM entities e JOIN metatypes m ON m.id = e.metatype_id
				WHERE\040""" + where + " ORDER BY lower(e.name), e.id LIMIT ? OFFSET ?",
				(rs, n) -> new Found(rs.getInt(1), rs.getString(2), rs.getObject(3, UUID.class), rs.getString(4),
						rs.getString(5), rs.getInt(6), (Integer) rs.getObject(7)),
				args.toArray());
	}

	/** The number of the entities the page query matches. */
	public long count(Collection<UUID> metatypeIds, String like) {
		return count(metatypeIds, Mode.CONTAINS, like);
	}

	/** The number of the entities {@link #page(Collection, Mode, String, int, long)} matches. */
	public long count(Collection<UUID> metatypeIds, Mode mode, String filter) {
		if (metatypeIds.isEmpty() || (mode == Mode.EXACT && filter == null)) {
			return 0;
		}
		List<Object> args = new ArrayList<>();
		String where = filter(metatypeIds, mode, filter, args);
		return this.jdbc.queryForObject("SELECT count(*) FROM entities e WHERE " + where, Long.class, args.toArray());
	}

	private static String filter(Collection<UUID> metatypeIds, Mode mode, String like, List<Object> args) {
		args.add(metatypeIds.stream().map(UUID::toString).toArray(String[]::new));
		StringBuilder filter = new StringBuilder("e.deleted_at IS NULL AND e.metatype_id = ANY (?::uuid[])");
		if (like != null) {
			if (mode == Mode.EXACT) {
				filter.append(" AND lower(btrim(e.name)) = lower(?)");
			}
			else {
				filter.append(" AND e.name ILIKE ? ESCAPE '\\'");
			}
			args.add(like);
		}
		return filter.toString();
	}

}
