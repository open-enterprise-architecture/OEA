package io.oea.core.metamodel;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The document collections of the metamodel (design D1, D3 of us-070-document-collections; V55):
 * the collections with their assignment to element metatypes, their chapter templates in order,
 * and the organization labels of their texts in another locale ({@code i18n_entries}). The
 * version is raised by the service, which also checks the limits and the rules.
 */
@Repository
public class DocumentCollectionStore {

	/** The entity type of the labels of a collection ({@code name}, {@code description}). */
	public static final String COLLECTION_LABELS = "document_collection";

	/** The entity type of the labels of a chapter template ({@code title}, {@code prompt}). */
	public static final String CHAPTER_LABELS = "document_chapter";

	private static final String SELECT = """
			SELECT id, name, description, base_locale, archived_at, version FROM document_collections
			""";

	private final JdbcTemplate jdbc;

	public DocumentCollectionStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** A collection as stored; {@code archivedAt} is {@code null} while it is active. */
	public record CollectionRow(UUID id, String name, String description, String baseLocale, Instant archivedAt,
			long version) {
	}

	/** A chapter template as stored. */
	public record TemplateRow(UUID id, String chapterId, String title, String prompt, int position) {
	}

	/** A metatype assigned to a collection. */
	public record MetatypeRef(UUID id, String name) {
	}

	/** The collections ordered by name ignoring case; archived ones only on request. */
	public List<CollectionRow> list(boolean includeArchived) {
		return this.jdbc.query(SELECT + (includeArchived ? "" : "WHERE archived_at IS NULL ")
				+ "ORDER BY lower(name), id", DocumentCollectionStore::collection);
	}

	/** The active collections assigned to one of the metatypes. */
	public List<CollectionRow> listOfferedFor(Collection<UUID> metatypeIds) {
		return this.jdbc.query(SELECT + """
				WHERE archived_at IS NULL AND EXISTS (
				    SELECT 1 FROM document_collection_metatypes a
				    WHERE a.collection_id = document_collections.id AND a.metatype_id = ANY (?::uuid[]))
				ORDER BY lower(name), id""", DocumentCollectionStore::collection, array(metatypeIds));
	}

	public Optional<CollectionRow> find(UUID id) {
		return this.jdbc.query(SELECT + "WHERE id = ?", DocumentCollectionStore::collection, id).stream().findFirst();
	}

	/** The number of collections, archived ones included. */
	public int count() {
		Integer count = this.jdbc.queryForObject("SELECT count(*) FROM document_collections", Integer.class);
		return (count != null) ? count : 0;
	}

	/** Whether another collection has the name, compared case-insensitively. */
	public boolean nameTaken(String name, UUID except) {
		return Boolean.TRUE.equals(this.jdbc.queryForObject("""
				SELECT EXISTS (SELECT 1 FROM document_collections WHERE lower(name) = lower(?)
				    AND id IS DISTINCT FROM ?::uuid)""", Boolean.class, name, except));
	}

	/** Stores a collection with version 1; {@code false} if a parallel write took the name. */
	public boolean insert(UUID id, String name, String description, String baseLocale, long personId, Instant now) {
		return this.jdbc.update("""
				INSERT INTO document_collections (id, name, description, base_locale, created_at, created_by,
				    updated_at, updated_by)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?)
				ON CONFLICT DO NOTHING""", id, name, description, baseLocale, Timestamp.from(now), personId,
				Timestamp.from(now), personId) == 1;
	}

	/** Writes the base texts and raises the version. */
	public void update(UUID id, String name, String description, long personId, Instant now) {
		this.jdbc.update("""
				UPDATE document_collections SET name = ?, description = ?, version = version + 1, updated_at = ?,
				    updated_by = ? WHERE id = ?""", name, description, Timestamp.from(now), personId, id);
	}

	/** Raises the version after a change of the assignment, the templates or the labels only. */
	public void touch(UUID id, long personId, Instant now) {
		this.jdbc.update("""
				UPDATE document_collections SET version = version + 1, updated_at = ?, updated_by = ?
				WHERE id = ?""", Timestamp.from(now), personId, id);
	}

	/** Archives or unarchives the collection and raises the version. */
	public void setArchived(UUID id, boolean archived, long personId, Instant now) {
		this.jdbc.update("""
				UPDATE document_collections SET archived_at = ?, archived_by = ?, version = version + 1,
				    updated_at = ?, updated_by = ? WHERE id = ?""", archived ? Timestamp.from(now) : null,
				archived ? personId : null, Timestamp.from(now), personId, id);
	}

	/** Deletes the collection with its assignment and templates (cascade). */
	public void delete(UUID id) {
		this.jdbc.update("DELETE FROM document_collections WHERE id = ?", id);
	}

	/** The assigned metatypes of the collections, by name ignoring case. */
	public Map<UUID, List<MetatypeRef>> assignments(Collection<UUID> collectionIds) {
		Map<UUID, List<MetatypeRef>> assignments = new HashMap<>();
		this.jdbc.query("""
				SELECT a.collection_id, m.id, m.name FROM document_collection_metatypes a
				JOIN metatypes m ON m.id = a.metatype_id
				WHERE a.collection_id = ANY (?::uuid[]) ORDER BY lower(m.name), m.id""", (rs) -> {
					assignments.computeIfAbsent(rs.getObject(1, UUID.class), (key) -> new ArrayList<>())
						.add(new MetatypeRef(rs.getObject(2, UUID.class), rs.getString(3)));
				}, array(collectionIds));
		return assignments;
	}

	/** Replaces the assignment of the collection. */
	public void assign(UUID id, Collection<UUID> metatypeIds) {
		this.jdbc.update("DELETE FROM document_collection_metatypes WHERE collection_id = ?", id);
		for (UUID metatype : metatypeIds) {
			this.jdbc.update("INSERT INTO document_collection_metatypes (collection_id, metatype_id) VALUES (?, ?)", id,
					metatype);
		}
	}

	/** The chapter templates of the collections in their order. */
	public Map<UUID, List<TemplateRow>> templates(Collection<UUID> collectionIds) {
		Map<UUID, List<TemplateRow>> templates = new HashMap<>();
		this.jdbc.query("""
				SELECT collection_id, id, chapter_id, title, prompt, position FROM document_chapter_templates
				WHERE collection_id = ANY (?::uuid[]) ORDER BY collection_id, position""", (rs) -> {
					templates.computeIfAbsent(rs.getObject(1, UUID.class), (key) -> new ArrayList<>())
						.add(new TemplateRow(rs.getObject(2, UUID.class), rs.getString(3), rs.getString(4),
								rs.getString(5), rs.getInt(6)));
				}, array(collectionIds));
		return templates;
	}

	public void insertTemplate(UUID id, UUID collectionId, String chapterId, String title, String prompt, int position) {
		this.jdbc.update("""
				INSERT INTO document_chapter_templates (id, collection_id, chapter_id, title, prompt, position)
				VALUES (?, ?, ?, ?, ?, ?)""", id, collectionId, chapterId, title, prompt, position);
	}

	/** Moves the template and, in the base locale, writes its texts. */
	public void updateTemplate(UUID id, String title, String prompt, int position) {
		this.jdbc.update("UPDATE document_chapter_templates SET title = ?, prompt = ?, position = ? WHERE id = ?",
				title, prompt, position, id);
	}

	public void deleteTemplates(Collection<UUID> ids) {
		this.jdbc.update("DELETE FROM document_chapter_templates WHERE id = ANY (?::uuid[])", array(ids));
	}

	/** The organization labels in the locale of the elements, by {@code entityType/id/field}. */
	public Map<String, String> labels(Collection<UUID> entityIds, String locale) {
		Map<String, String> labels = new LinkedHashMap<>();
		this.jdbc.query("""
				SELECT entity_type, entity_id, field, value FROM i18n_entries
				WHERE entity_type IN ('document_collection', 'document_chapter') AND scope = 'organization'
				    AND locale = ? AND entity_id = ANY (?::uuid[])""", (rs) -> {
					labels.put(labelKey(rs.getString(1), rs.getObject(2, UUID.class), rs.getString(3)),
							rs.getString(4));
				}, locale, array(entityIds));
		return labels;
	}

	/** The key of a label in the map of {@link #labels}. */
	public static String labelKey(String entityType, UUID id, String field) {
		return entityType + "/" + id + "/" + field;
	}

	public void setLabel(String entityType, UUID id, String locale, String field, String value, Instant now) {
		this.jdbc.update("""
				INSERT INTO i18n_entries (entity_type, entity_id, locale, field, value, scope, updated_at)
				VALUES (?, ?, ?, ?, ?, 'organization', ?)
				ON CONFLICT (entity_type, entity_id, locale, field, scope)
				DO UPDATE SET value = EXCLUDED.value, updated_at = EXCLUDED.updated_at""", entityType, id, locale,
				field, value, Timestamp.from(now));
	}

	public void removeLabel(String entityType, UUID id, String locale, String field) {
		this.jdbc.update("""
				DELETE FROM i18n_entries WHERE entity_type = ? AND entity_id = ? AND locale = ? AND field = ?
				    AND scope = 'organization'""", entityType, id, locale, field);
	}

	/** Removes every label of the elements, of any locale. */
	public void removeLabels(Collection<UUID> entityIds) {
		this.jdbc.update("""
				DELETE FROM i18n_entries WHERE entity_type IN ('document_collection', 'document_chapter')
				    AND entity_id = ANY (?::uuid[])""", array(entityIds));
	}

	private static String array(Collection<UUID> ids) {
		return "{" + String.join(",", ids.stream().map(UUID::toString).toList()) + "}";
	}

	private static CollectionRow collection(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
		Timestamp archived = rs.getTimestamp(5);
		return new CollectionRow(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4),
				(archived != null) ? archived.toInstant() : null, rs.getLong(6));
	}

}
