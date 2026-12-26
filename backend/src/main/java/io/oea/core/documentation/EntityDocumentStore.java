package io.oea.core.documentation;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The documents of entities with their chapters and chapter versions (design D1 of
 * us-071-entity-documentation; V56). The versions of document and chapter are raised by the service,
 * which also checks the limits and the rules; the unique constraints are the last line of defence.
 */
@Repository
public class EntityDocumentStore {

	/** A chapter has content when it holds a character that is not whitespace. */
	private static final String WRITTEN = "content ~ '[^[:space:]]'";

	private static final String CHAPTER_HEAD = "id, parent_id, template_id, title, alias, position, version, "
			+ WRITTEN + " AS written";

	private final JdbcTemplate jdbc;

	public EntityDocumentStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** The metatype of an entity and whether it is deleted. */
	public record EntityHead(int id, UUID metatypeId, boolean deleted) {
	}

	/** A document as stored. */
	public record DocumentRow(UUID id, int entityId, UUID collectionId, long version) {
	}

	/** A document of an entity with the state of its collection and its progress. */
	public record DocumentSummaryRow(UUID id, UUID collectionId, String collectionName, String baseLocale,
			boolean archived, long version, int written, int total) {
	}

	/** A chapter without its content. */
	public record ChapterRow(UUID id, UUID parentId, UUID templateId, String title, String alias, int position,
			long version, boolean written) {
	}

	/** A chapter with its content. */
	public record ChapterContentRow(ChapterRow chapter, String content) {
	}

	/** A person who saved a version. */
	public record Author(long id, String name) {
	}

	/** A version of a chapter without its content. */
	public record VersionRow(long version, Instant savedAt, Author savedBy, String title, boolean written,
			Instant openedAt, boolean open) {
	}

	/** The solution whose go-live wrote a version. */
	public record SolutionRef(UUID id, String name) {
	}

	/** A version of a chapter with its text; {@code solution} is set for a version written by a go-live. */
	public record VersionContentRow(VersionRow header, String alias, String content, SolutionRef solution) {
	}

	public Optional<EntityHead> entity(int id) {
		return this.jdbc
			.query("SELECT id, metatype_id, deleted_at IS NOT NULL FROM entities WHERE id = ?",
					(rs, n) -> new EntityHead(rs.getInt(1), rs.getObject(2, UUID.class), rs.getBoolean(3)), id)
			.stream()
			.findFirst();
	}

	/** The documents of the entity with their collection and progress, by collection name ignoring case. */
	public List<DocumentSummaryRow> documents(int entityId) {
		return this.jdbc.query("""
				SELECT d.id, d.collection_id, c.name, c.base_locale, c.archived_at IS NOT NULL, d.version,
				    count(ch.id) FILTER (WHERE ch.content ~ '[^[:space:]]'), count(ch.id)
				FROM entity_documents d
				JOIN document_collections c ON c.id = d.collection_id
				LEFT JOIN entity_document_chapters ch ON ch.document_id = d.id
				WHERE d.entity_id = ?
				GROUP BY d.id, c.id
				ORDER BY lower(c.name), d.id""",
				(rs, n) -> new DocumentSummaryRow(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
						rs.getString(3), rs.getString(4), rs.getBoolean(5), rs.getLong(6), rs.getInt(7), rs.getInt(8)),
				entityId);
	}

	public Optional<DocumentRow> document(int entityId, UUID collectionId) {
		return this.jdbc.query("""
				SELECT id, entity_id, collection_id, version FROM entity_documents
				WHERE entity_id = ? AND collection_id = ?""",
				(rs, n) -> new DocumentRow(rs.getObject(1, UUID.class), rs.getInt(2), rs.getObject(3, UUID.class),
						rs.getLong(4)),
				entityId, collectionId).stream().findFirst();
	}

	/** Locks the row of the document for the structure checks of a write; the current version. */
	public long lock(UUID documentId) {
		Long version = this.jdbc.queryForObject("SELECT version FROM entity_documents WHERE id = ? FOR UPDATE", Long.class,
				documentId);
		return (version != null) ? version : 0;
	}

	/** Stores a document with version 1. */
	public void insertDocument(UUID id, int entityId, UUID collectionId, long personId, Instant now) {
		this.jdbc.update("""
				INSERT INTO entity_documents (id, entity_id, collection_id, created_at, created_by)
				VALUES (?, ?, ?, ?, ?)""", id, entityId, collectionId, Timestamp.from(now), personId);
	}

	/** Raises the version of the document after a change of its structure. */
	public void touchDocument(UUID id) {
		this.jdbc.update("UPDATE entity_documents SET version = version + 1 WHERE id = ?", id);
	}

	/** The number of distinct entities with a document of the collection, deleted ones included. */
	public long countEntities(UUID collectionId) {
		Long count = this.jdbc.queryForObject("SELECT count(DISTINCT entity_id) FROM entity_documents WHERE collection_id = ?",
				Long.class, collectionId);
		return (count != null) ? count : 0;
	}

	/** The collections with a document of the entity. */
	public List<UUID> documentedCollections(int entityId) {
		return this.jdbc.queryForList("SELECT collection_id FROM entity_documents WHERE entity_id = ?", UUID.class,
				entityId);
	}

	/** The chapters of the document, root siblings first by position, unordered across parents. */
	public List<ChapterRow> chapters(UUID documentId) {
		return this.jdbc.query("SELECT " + CHAPTER_HEAD + " FROM entity_document_chapters WHERE document_id = ? "
				+ "ORDER BY position, id", EntityDocumentStore::chapterRow, documentId);
	}

	public Optional<ChapterContentRow> chapter(UUID documentId, UUID chapterId) {
		return this.jdbc.query("SELECT " + CHAPTER_HEAD + ", content FROM entity_document_chapters "
				+ "WHERE document_id = ? AND id = ?",
				(rs, n) -> new ChapterContentRow(chapterRow(rs, n), rs.getString(9)), documentId, chapterId)
			.stream()
			.findFirst();
	}

	public void insertChapter(UUID id, UUID documentId, UUID parentId, UUID templateId, String title, String alias,
			int position, long personId, Instant now) {
		this.jdbc.update("""
				INSERT INTO entity_document_chapters (id, document_id, parent_id, template_id, title, alias, position,
				    updated_at, updated_by)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)""", id, documentId, parentId, templateId, title, alias, position,
				Timestamp.from(now), personId);
	}

	/** Writes the text of the chapter and raises its version. */
	public void updateChapter(UUID id, String title, String alias, String content, long personId, Instant now) {
		this.jdbc.update("""
				UPDATE entity_document_chapters SET title = ?, alias = ?, content = ?, version = version + 1,
				    updated_at = ?, updated_by = ? WHERE id = ?""", title, alias, content, Timestamp.from(now), personId,
				id);
	}

	/** Places the chapter under the parent at the position; the unique position is deferred. */
	public void place(UUID id, UUID parentId, int position) {
		this.jdbc.update("UPDATE entity_document_chapters SET parent_id = ?, position = ? WHERE id = ?", parentId,
				position, id);
	}

	/** Deletes the chapters, with their subchapters and versions (cascade). */
	public void deleteChapter(UUID id) {
		this.jdbc.update("DELETE FROM entity_document_chapters WHERE id = ?", id);
	}

	/** Whether another chapter of the document has the alias, compared ignoring case. */
	public boolean aliasTaken(UUID documentId, String alias, UUID except) {
		return Boolean.TRUE.equals(this.jdbc.queryForObject("""
				SELECT EXISTS (SELECT 1 FROM entity_document_chapters WHERE document_id = ? AND lower(alias) = lower(?)
				    AND id IS DISTINCT FROM ?::uuid)""", Boolean.class, documentId, alias, except));
	}

	public void insertVersion(UUID chapterId, long version, String title, String alias, String content, long personId,
			Instant now) {
		this.jdbc.update("""
				INSERT INTO entity_document_chapter_versions (chapter_id, version, title, alias, content, saved_at, saved_by,
				    opened_at, closed_at)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)""", chapterId, version, title, alias, content, Timestamp.from(now), personId,
				Timestamp.from(now), Timestamp.from(now));
	}

	public long countVersions(UUID chapterId) {
		Long count = this.jdbc.queryForObject("SELECT count(*) FROM entity_document_chapter_versions WHERE chapter_id = ?",
				Long.class, chapterId);
		return (count != null) ? count : 0;
	}

	/** The versions newest first, below {@code before} (exclusive) when it is set, otherwise from {@code offset}. */
	public List<VersionRow> versions(UUID chapterId, Long before, long offset, int limit) {
		return this.jdbc.query("""
				SELECT v.version, v.saved_at, p.id, p.name, v.title, v.content ~ '[^[:space:]]', v.opened_at, v.closed_at IS NULL
				FROM entity_document_chapter_versions v JOIN persons p ON p.id = v.saved_by
				WHERE v.chapter_id = ? AND (?::bigint IS NULL OR v.version < ?::bigint)
				ORDER BY v.version DESC OFFSET ? LIMIT ?""", EntityDocumentStore::versionRow, chapterId, before, before,
				(before == null) ? offset : 0, limit);
	}

	public Optional<VersionContentRow> version(UUID chapterId, long version) {
		return this.jdbc.query("""
				SELECT v.version, v.saved_at, p.id, p.name, v.title, v.content ~ '[^[:space:]]', v.opened_at, v.closed_at IS NULL,
				    v.alias, v.content, s.id, s.name
				FROM entity_document_chapter_versions v JOIN persons p ON p.id = v.saved_by
				LEFT JOIN solutions s ON s.id = v.solution_id
				WHERE v.chapter_id = ? AND v.version = ?""",
				(rs, n) -> new VersionContentRow(versionRow(rs, n), rs.getString(9), rs.getString(10),
						(rs.getObject(11) != null) ? new SolutionRef(rs.getObject(11, UUID.class), rs.getString(12)) : null),
				chapterId, version)
			.stream()
			.findFirst();
	}


	private static ChapterRow chapterRow(ResultSet rs, int n) throws SQLException {
		return new ChapterRow(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class),
				rs.getString(4), rs.getString(5), rs.getInt(6), rs.getLong(7), rs.getBoolean(8));
	}

	private static VersionRow versionRow(ResultSet rs, int n) throws SQLException {
		return new VersionRow(rs.getLong(1), rs.getTimestamp(2).toInstant(), new Author(rs.getLong(3), rs.getString(4)),
				rs.getString(5), rs.getBoolean(6), rs.getTimestamp(7).toInstant(), rs.getBoolean(8));
	}

}
