package io.oea.core.continuum;

import io.oea.core.entity.EntityStore.Origin;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The reads and writes of the import of continuum content packages (design D4 and D6 of
 * us-112-continuum-content-import; V71): the entities that carry the external IDs of a package, the entities of a
 * package that the package no longer contains, the table of the imports and the lock that serializes the imports of
 * one package. The entities themselves are written through the write path of entities.
 */
@Repository
public class ContinuumPackageStore {

	private final JdbcTemplate jdbc;

	public ContinuumPackageStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * An entity or connection that has the external ID of an element or connection of a package; {@code origin} is
	 * {@code null} for an own one, the endpoints' external IDs are {@code null} for an element.
	 */
	public record Existing(int id, String externalId, UUID metatypeId, String name, int version, boolean deleted,
			Origin origin, Integer parentEntityId, boolean connection, String sourceExternalId,
			String targetExternalId) {
	}

	/** An active entity or connection of a package: its name, metatype and whether it is a connection. */
	public record Imported(int id, String name, UUID metatypeId, boolean connection) {
	}

	/** Takes the lock of the imports of {@code packageId} for the rest of the transaction; a second import waits. */
	public void lock(String packageId) {
		this.jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtext(?))::text", String.class,
				"continuum-package:" + packageId);
	}

	/** The entities and connections that have one of these external IDs, active or deleted, by external ID. */
	public Map<String, Existing> existing(Collection<String> externalIds) {
		Map<String, Existing> found = new HashMap<>();
		List<String> remaining = new ArrayList<>(externalIds);
		for (int from = 0; from < remaining.size(); from += 5000) {
			List<String> chunk = remaining.subList(from, Math.min(from + 5000, remaining.size()));
			this.jdbc.query("""
					SELECT e.id, e.external_id, e.metatype_id, e.name, e.version, e.deleted_at IS NOT NULL,
					       e.source_package_id, e.source_package_version, e.source_package_name, e.parent_entity_id,
					       c.entity_id IS NOT NULL, s.external_id, t.external_id
					FROM entities e
					LEFT JOIN entity_connections c ON c.entity_id = e.id
					LEFT JOIN entities s ON s.id = c.source_entity_id
					LEFT JOIN entities t ON t.id = c.target_entity_id
					WHERE e.external_id = ANY(?)""", (rs) -> {
				String packageId = rs.getString(7);
				found.put(rs.getString(2), new Existing(rs.getInt(1), rs.getString(2), rs.getObject(3, UUID.class),
						rs.getString(4), rs.getInt(5), rs.getBoolean(6),
						(packageId != null) ? new Origin(packageId, rs.getString(8), rs.getString(9)) : null,
						rs.getObject(10, Integer.class), rs.getBoolean(11), rs.getString(12), rs.getString(13)));
			}, (Object) chunk.toArray(String[]::new));
		}
		return found;
	}

	/**
	 * The active entities and connections imported from {@code packageId} whose external ID is not in
	 * {@code keep}, ordered by name.
	 */
	public List<Imported> notIn(String packageId, Collection<String> keep) {
		return this.jdbc.query("""
				SELECT e.id, e.name, e.metatype_id, c.entity_id IS NOT NULL
				FROM entities e LEFT JOIN entity_connections c ON c.entity_id = e.id
				WHERE e.source_package_id = ? AND e.deleted_at IS NULL
				  AND (e.external_id IS NULL OR NOT (e.external_id = ANY(?)))
				ORDER BY e.name, e.id""",
				(rs, row) -> new Imported(rs.getInt(1), rs.getString(2), rs.getObject(3, UUID.class), rs.getBoolean(4)),
				packageId, (Object) keep.toArray(String[]::new));
	}

	/** The version of the latest import of each package, by package ID. */
	public Map<String, String> importedVersions() {
		Map<String, String> versions = new HashMap<>();
		this.jdbc.query("""
				SELECT DISTINCT ON (package_id) package_id, package_version FROM continuum_package_imports
				ORDER BY package_id, imported_at DESC, id DESC""",
				(rs) -> {
					versions.put(rs.getString(1), rs.getString(2));
				});
		return versions;
	}

	/** Stores one import: package, version, name, source, SHA-256, person, batch and the counts as JSON. */
	public void insertImport(String packageId, String version, String name, String source, String sha256,
			long personId, UUID batchId, String countsJson, Instant now) {
		this.jdbc.update("""
				INSERT INTO continuum_package_imports (package_id, package_version, package_name, source, sha256,
				    imported_by, imported_at, batch_id, counts)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb)""", packageId, version, name, source, sha256, personId,
				java.sql.Timestamp.from(now), batchId, countsJson);
	}

}
