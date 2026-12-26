package io.oea.core.documentation;

import io.oea.core.documentation.EntityDocumentStore.Author;
import io.oea.core.documentation.EntityDocumentStore.ChapterRow;
import io.oea.core.documentation.EntityDocumentStore.VersionRow;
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
 * The documents of solutions with their chapters, chapter versions and removed chapters (design D1 of
 * us-071-solution-documentation; V58), and the reads of the repository documents the copy and the
 * go-live need. The versions of document and chapter are raised by the service, which also checks the
 * limits and the rules; the writes into the repository document go through {@link EntityDocumentStore}.
 */
@Repository
public class SolutionDocumentStore {

	private static final String WRITTEN = "content ~ '[^[:space:]]'";

	private static final String CHAPTER_COLUMNS = "id, parent_id, template_id, title, alias, position, version, "
			+ WRITTEN + ", base_chapter_id, base_version, base_title, base_alias, changed, moved, updated_by, "
			+ "source_chapter_id, live_chapter_id, origin_title, origin_alias, reference_id";

	private final JdbcTemplate jdbc;

	public SolutionDocumentStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** A solution as the documentation needs it; {@code toPlateauId} is set in plateau mode. */
	public record SolutionRow(UUID id, String name, String status, UUID toPlateauId) {
	}

	/** A delta {@code new} of a solution. */
	public record NewDelta(UUID id, UUID metatypeId, String name) {
	}

	/**
	 * A solution document; at most one of {@code entityId} and {@code deltaId} is set, none for an orphaned document.
	 * {@code sourceKind} is {@code repository}, {@code solution} or {@code templates}; {@code subjectName} and
	 * {@code subjectMetatypeId} are the name and metatype of the delta stored for display.
	 */
	public record DocumentRow(UUID id, UUID solutionId, UUID collectionId, Integer entityId, UUID deltaId,
			UUID baseDocumentId, long version, long createdBy, String sourceKind, UUID sourceDocumentId,
			String subjectName, UUID subjectMetatypeId) {

		public DocumentRow(UUID id, UUID solutionId, UUID collectionId, Integer entityId, UUID deltaId, UUID baseDocumentId,
				long version, long createdBy) {
			this(id, solutionId, collectionId, entityId, deltaId, baseDocumentId, version, createdBy,
					(baseDocumentId != null) ? "repository" : "templates", null, null, null);
		}

		/** The document of a delta or entity of the baseline has no subject when both are {@code null}. */
		public boolean noSubject() {
			return this.entityId == null && this.deltaId == null;
		}

		public DocumentRow withVersion(long version) {
			return new DocumentRow(this.id, this.solutionId, this.collectionId, this.entityId, this.deltaId,
					this.baseDocumentId, version, this.createdBy, this.sourceKind, this.sourceDocumentId, this.subjectName,
					this.subjectMetatypeId);
		}

	}

	/** A solution document in a list, with the subject's name, the state of its collection and its counts. */
	public record SummaryRow(DocumentRow document, String subjectName, String collectionName, String baseLocale,
			boolean archived, int written, int total, int changed) {
	}

	/**
	 * A chapter of a solution document; the texts {@code content}, {@code baseAlias} and
	 * {@code baseContent} are loaded on request, otherwise {@code null}. {@code baseVersion} is
	 * {@code null} for a chapter added in the solution.
	 */
	public record Chapter(UUID id, UUID parentId, UUID templateId, String title, String alias, int position, long version,
			boolean written, UUID baseChapterId, Long baseVersion, String baseTitle, String baseAlias, String baseContent,
			boolean changed, boolean moved, long updatedBy, String content, UUID sourceChapterId, UUID liveChapterId,
			String originTitle, String originAlias, String originContent, UUID referenceId) {

		public Chapter(UUID id, UUID parentId, UUID templateId, String title, String alias, int position, long version,
				boolean written, UUID baseChapterId, Long baseVersion, String baseTitle, String baseAlias,
				String baseContent, boolean changed, boolean moved, long updatedBy, String content) {
			this(id, parentId, templateId, title, alias, position, version, written, baseChapterId, baseVersion, baseTitle,
					baseAlias, baseContent, changed, moved, updatedBy, content, null, null, null, null, null, id);
		}

		public Chapter(UUID id, UUID parentId, UUID templateId, String title, String alias, int position, long version,
				boolean written, UUID baseChapterId, Long baseVersion, String baseTitle, String baseAlias,
				String baseContent, boolean changed, boolean moved, long updatedBy, String content, UUID sourceChapterId,
				UUID liveChapterId, String originTitle, String originAlias, String originContent) {
			this(id, parentId, templateId, title, alias, position, version, written, baseChapterId, baseVersion, baseTitle,
					baseAlias, baseContent, changed, moved, updatedBy, content, sourceChapterId, liveChapterId, originTitle,
					originAlias, originContent, id);
		}

		/** The chapter as the row of the repository helpers. */
		public ChapterRow row() {
			return new ChapterRow(this.id, this.parentId, this.templateId, this.title, this.alias, this.position,
					this.version, this.written);
		}

		/** The chapter has the text it was copied with: a repository version, or the text of a source solution. */
		public boolean hasBase() {
			return this.baseTitle != null;
		}

		public boolean hasOrigin() {
			return this.originTitle != null;
		}

	}

	/** A chapter of a repository document; {@code content} is loaded on request. */
	public record RepositoryChapter(UUID id, UUID parentId, UUID templateId, String title, String alias, int position,
			long version, String content) {
	}

	/** A repository document with its version. */
	public record RepositoryDocument(UUID id, int entityId, UUID collectionId, long version) {
	}

	/**
	 * A copied chapter the solution deleted. A project solution compares {@code baseVersion}; a plateau solution
	 * compares the base text ({@code baseTitle}, {@code baseAlias}, {@code baseContent}). {@code inherited} marks a
	 * removal copied from the removed chapters of the source solution.
	 */
	public record Removed(UUID id, UUID baseChapterId, Long baseVersion, UUID sourceChapterId, String baseTitle,
			String baseAlias, String baseContent, boolean inherited) {

		public Removed(UUID baseChapterId, long baseVersion) {
			this(null, baseChapterId, baseVersion, null, null, null, null, false);
		}

	}

	/** A solution document of a predecessor-plateau solution that a start can copy. */
	public record Candidate(UUID documentId, UUID solutionId, String solutionName, Instant lastChangedAt,
			int changedChapters) {
	}

	/** A text of a chapter: title, alias and content. */
	public record ChapterText(String title, String alias, String content) {
	}

	/** An active solution revising an entity and collection. */
	public record Revision(UUID solutionId, String name) {
	}

	/** The head of an entity or a delta {@code new} of the solution: the name and the metatype. */
	public record SubjectName(String name, UUID metatypeId) {
	}

	/** Locks the solution row for the rest of the transaction, so that a go-live waits for the write. */
	public Optional<SolutionRow> lockSolution(UUID id) {
		return this.jdbc
			.query("SELECT id, name, status, to_plateau_id FROM solutions WHERE id = ? FOR SHARE", SolutionDocumentStore::solution,
					id)
			.stream()
			.findFirst();
	}

	public Optional<SolutionRow> solution(UUID id) {
		return this.jdbc.query("SELECT id, name, status, to_plateau_id FROM solutions WHERE id = ?",
				SolutionDocumentStore::solution, id).stream().findFirst();
	}

	/** The delta {@code new} of the solution. */
	public Optional<NewDelta> newDelta(UUID solutionId, UUID deltaId) {
		return this.jdbc.query("""
				SELECT id, metatype_id, name FROM entity_deltas
				WHERE id = ? AND solution_id = ? AND delta_type = 'new'""",
				(rs, n) -> new NewDelta(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3)), deltaId,
				solutionId).stream().findFirst();
	}

	/** The entity of a delta {@code new} that has gone live; empty for any other delta (design D7 of us-073-entity-mentions). */
	public Optional<Integer> entityOfNewDelta(UUID deltaId) {
		return this.jdbc
			.queryForList("SELECT entity_id FROM entity_deltas WHERE id = ? AND delta_type = 'new' AND entity_id IS NOT NULL",
					Integer.class, deltaId)
			.stream()
			.findFirst();
	}

	/** The type of the delta of the solution for the entity; empty without one. */
	public Optional<String> deltaTypeOn(UUID solutionId, int entityId) {
		return this.jdbc
			.queryForList("SELECT delta_type FROM entity_deltas WHERE solution_id = ? AND entity_id = ?", String.class,
					solutionId, entityId)
			.stream()
			.findFirst();
	}

	public Optional<DocumentRow> document(UUID solutionId, UUID documentId) {
		return this.jdbc.query(DOCUMENT + " WHERE solution_id = ? AND id = ?", SolutionDocumentStore::document, solutionId,
				documentId).stream().findFirst();
	}

	/** The document of the subject in the collection; exactly one of {@code entityId} and {@code deltaId}. */
	public Optional<DocumentRow> documentOf(UUID solutionId, Integer entityId, UUID deltaId, UUID collectionId) {
		return this.jdbc.query(DOCUMENT + " WHERE solution_id = ? AND collection_id = ? AND entity_id IS NOT DISTINCT FROM ?"
				+ " AND delta_id IS NOT DISTINCT FROM ?", SolutionDocumentStore::document, solutionId, collectionId, entityId,
				deltaId).stream().findFirst();
	}

	private static final String DOCUMENT = "SELECT id, solution_id, collection_id, entity_id, delta_id, base_document_id, "
			+ "version, created_by, source_kind, source_document_id, subject_name, subject_metatype_id FROM solution_documents";

	/** Every document of the solution, for the go-live and the conflicts, in a stable order. */
	public List<DocumentRow> documents(UUID solutionId) {
		return this.jdbc.query(DOCUMENT + " WHERE solution_id = ? ORDER BY created_at, id", SolutionDocumentStore::document,
				solutionId);
	}

	/** Locks the row of the document for the structure checks of a write; the current version. */
	public long lock(UUID documentId) {
		Long version = this.jdbc.queryForObject("SELECT version FROM solution_documents WHERE id = ? FOR UPDATE",
				Long.class, documentId);
		return (version != null) ? version : 0;
	}

	public void insertDocument(UUID id, UUID solutionId, UUID collectionId, Integer entityId, UUID deltaId,
			UUID baseDocumentId, String sourceKind, UUID sourceDocumentId, String subjectName, UUID subjectMetatypeId,
			long personId, Instant now) {
		this.jdbc.update("""
				INSERT INTO solution_documents (id, solution_id, collection_id, entity_id, delta_id, base_document_id,
				    source_kind, source_document_id, subject_name, subject_metatype_id, created_at, created_by)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""", id, solutionId, collectionId, entityId, deltaId,
				baseDocumentId, sourceKind, sourceDocumentId, subjectName, subjectMetatypeId, Timestamp.from(now), personId);
	}

	/** Locks the row of a document for sharing; {@code false} when it does not exist (any more). */
	public boolean shareLock(UUID documentId) {
		return !this.jdbc.queryForList("SELECT 1 FROM solution_documents WHERE id = ? FOR SHARE", Integer.class, documentId)
			.isEmpty();
	}

	/** The document with the ID in any solution. */
	public Optional<DocumentRow> documentById(UUID documentId) {
		return this.jdbc.query(DOCUMENT + " WHERE id = ?", SolutionDocumentStore::document, documentId)
			.stream()
			.findFirst();
	}

	/** The documents of the solution for the entity and collection, for the simulation of a plateau go-live. */
	public Optional<DocumentRow> documentOfEntity(UUID solutionId, int entityId, UUID collectionId) {
		return this.jdbc.query(DOCUMENT + " WHERE solution_id = ? AND entity_id = ? AND collection_id = ?",
				SolutionDocumentStore::document, solutionId, entityId, collectionId).stream().findFirst();
	}

	/** A delta {@code new} of any solution. */
	public Optional<NewDelta> anyNewDelta(UUID deltaId) {
		return this.jdbc.query("SELECT id, metatype_id, name FROM entity_deltas WHERE id = ? AND delta_type = 'new'",
				(rs, n) -> new NewDelta(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3)), deltaId)
			.stream()
			.findFirst();
	}

	/**
	 * The documents of a subject in the collection in the active solutions of the plateau, by solution name ignoring
	 * case; exactly one of {@code entityId} and {@code deltaId}.
	 */
	public List<Candidate> candidates(UUID plateauId, Integer entityId, UUID deltaId, UUID collectionId) {
		return this.jdbc.query("""
				SELECT d.id, s.id, s.name, greatest(d.created_at, coalesce(max(ch.updated_at), d.created_at)),
				       count(ch.id) FILTER (WHERE ch.changed)
				FROM solution_documents d
				JOIN solutions s ON s.id = d.solution_id
				LEFT JOIN solution_document_chapters ch ON ch.document_id = d.id
				WHERE s.to_plateau_id = ? AND s.status NOT IN ('implemented', 'archived') AND d.collection_id = ?
				    AND d.entity_id IS NOT DISTINCT FROM ? AND d.delta_id IS NOT DISTINCT FROM ?
				GROUP BY d.id, s.id ORDER BY lower(s.name), d.id""",
				(rs, n) -> new Candidate(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3),
						rs.getTimestamp(4).toInstant(), rs.getInt(5)),
				plateauId, collectionId, entityId, deltaId);
	}

	/** The document of the delta {@code new} in the solution that proposes it, as a candidate. */
	public List<Candidate> candidatesOfDelta(UUID solutionId, UUID deltaId, UUID collectionId) {
		return this.jdbc.query("""
				SELECT d.id, s.id, s.name, greatest(d.created_at, coalesce(max(ch.updated_at), d.created_at)),
				       count(ch.id) FILTER (WHERE ch.changed)
				FROM solution_documents d
				JOIN solutions s ON s.id = d.solution_id
				LEFT JOIN solution_document_chapters ch ON ch.document_id = d.id
				WHERE s.id = ? AND d.collection_id = ? AND d.delta_id = ?
				GROUP BY d.id, s.id""",
				(rs, n) -> new Candidate(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3),
						rs.getTimestamp(4).toInstant(), rs.getInt(5)),
				solutionId, collectionId, deltaId);
	}

	/** The name of a solution. */
	public Optional<String> solutionName(UUID solutionId) {
		return this.jdbc.queryForList("SELECT name FROM solutions WHERE id = ?", String.class, solutionId)
			.stream()
			.findFirst();
	}

	/** The status of a solution. */
	public Optional<String> solutionStatus(UUID solutionId) {
		return this.jdbc.queryForList("SELECT status FROM solutions WHERE id = ?", String.class, solutionId)
			.stream()
			.findFirst();
	}

	/** The number of documents of other solutions that refer to the delta. */
	public int documentsOfOtherSolutions(UUID deltaId, UUID solutionId) {
		Integer count = this.jdbc.queryForObject(
				"SELECT count(*) FROM solution_documents WHERE delta_id = ? AND solution_id <> ?", Integer.class, deltaId,
				solutionId);
		return (count != null) ? count : 0;
	}

	/** The number of documents of other solutions per delta of the list. */
	public java.util.Map<UUID, Integer> documentsOfOtherSolutions(List<UUID> deltaIds, UUID solutionId) {
		java.util.Map<UUID, Integer> counts = new java.util.HashMap<>();
		if (deltaIds.isEmpty()) {
			return counts;
		}
		String array = "{" + String.join(",", deltaIds.stream().map(UUID::toString).toList()) + "}";
		this.jdbc.query("""
				SELECT delta_id, count(*) FROM solution_documents WHERE delta_id = ANY (?::uuid[]) AND solution_id <> ?
				GROUP BY delta_id""", (rs) -> {
			counts.put(rs.getObject(1, UUID.class), rs.getInt(2));
		}, array, solutionId);
		return counts;
	}

	/** Refreshes the stored name and metatype of the documents of other solutions that refer to the delta. */
	public void keepSubject(UUID deltaId, UUID solutionId, String name, UUID metatypeId) {
		this.jdbc.update("UPDATE solution_documents SET subject_name = ?, subject_metatype_id = ? "
				+ "WHERE delta_id = ? AND solution_id <> ?", name, metatypeId, deltaId, solutionId);
	}

	/** Deletes the documents of the solution that refer to the delta; the number deleted. */
	public int deleteDocumentsOfDelta(UUID deltaId, UUID solutionId) {
		return this.jdbc.update("DELETE FROM solution_documents WHERE delta_id = ? AND solution_id = ?", deltaId, solutionId);
	}

	/** Binds the documents of other solutions that refer to the delta to the created entity; the number bound. */
	public int bindDocuments(UUID deltaId, UUID solutionId, int entityId) {
		return this.jdbc.update("UPDATE solution_documents SET entity_id = ?, delta_id = NULL "
				+ "WHERE delta_id = ? AND solution_id <> ?", entityId, deltaId, solutionId);
	}

	/**
	 * Assigns the document to another subject and refreshes its stored name and metatype; raises its version. A document
	 * without a repository document it was copied from takes its own ID as the document it belongs to, so that no
	 * repository document counts as its base: its chapters are added at the go-live.
	 */
	public void reassign(UUID documentId, Integer entityId, UUID deltaId, String name, UUID metatypeId) {
		this.jdbc.update("""
				UPDATE solution_documents SET entity_id = ?, delta_id = ?, subject_name = ?, subject_metatype_id = ?,
				    base_document_id = coalesce(base_document_id, id), version = version + 1 WHERE id = ?""", entityId,
				deltaId, name, metatypeId, documentId);
	}

	/** The repository chapters that the chapters copied from the solution chapter became at a go-live. */
	public List<UUID> liveChaptersOf(UUID sourceChapterId) {
		return this.jdbc.queryForList("""
				SELECT live_chapter_id FROM solution_document_chapters
				WHERE live_chapter_id IS NOT NULL AND (id = ? OR source_chapter_id = ?) ORDER BY id""", UUID.class,
				sourceChapterId, sourceChapterId);
	}

	/** Records the repository chapter a solution chapter became at the go-live. */
	public void setLive(UUID chapterId, UUID liveChapterId) {
		this.jdbc.update("UPDATE solution_document_chapters SET live_chapter_id = ? WHERE id = ?", liveChapterId, chapterId);
	}

	/** The chapters of the solution document with a repository chapter they became. */
	public Optional<Chapter> chapterById(UUID chapterId) {
		return this.jdbc.query("SELECT " + CHAPTER_COLUMNS + ", content, base_content, origin_content "
				+ "FROM solution_document_chapters WHERE id = ?", (rs, n) -> chapter(rs, true), chapterId)
			.stream()
			.findFirst();
	}

	public void touchDocument(UUID id) {
		this.jdbc.update("UPDATE solution_documents SET version = version + 1 WHERE id = ?", id);
	}

	public void deleteDocument(UUID id) {
		this.jdbc.update("DELETE FROM solution_documents WHERE id = ?", id);
	}

	/** The documents of the solution, paged by the name of the subject and the collection, ignoring case. */
	public List<SummaryRow> page(UUID solutionId, long offset, int limit) {
		return this.jdbc.query(SUMMARY + " WHERE d.solution_id = ? GROUP BY d.id, c.id, e.id, dl.id "
				+ "ORDER BY lower(coalesce(e.name, dl.name, d.subject_name)), lower(c.name), d.id OFFSET ? LIMIT ?",
				SolutionDocumentStore::summary, solutionId, offset, limit);
	}

	public long count(UUID solutionId) {
		Long count = this.jdbc.queryForObject("SELECT count(*) FROM solution_documents WHERE solution_id = ?", Long.class,
				solutionId);
		return (count != null) ? count : 0;
	}

	/** The documents of the solution for one subject. */
	public List<SummaryRow> documentsOf(UUID solutionId, Integer entityId, UUID deltaId) {
		return this.jdbc.query(SUMMARY + " WHERE d.solution_id = ? AND d.entity_id IS NOT DISTINCT FROM ? "
				+ "AND d.delta_id IS NOT DISTINCT FROM ? GROUP BY d.id, c.id, e.id, dl.id ORDER BY lower(c.name), d.id",
				SolutionDocumentStore::summary, solutionId, entityId, deltaId);
	}

	public Optional<SummaryRow> summary(UUID documentId) {
		return this.jdbc.query(SUMMARY + " WHERE d.id = ? GROUP BY d.id, c.id, e.id, dl.id", SolutionDocumentStore::summary,
				documentId).stream().findFirst();
	}

	private static final String SUMMARY = """
			SELECT d.id, d.solution_id, d.collection_id, d.entity_id, d.delta_id, d.base_document_id, d.version, d.created_by,
			    d.source_kind, d.source_document_id, d.subject_name, d.subject_metatype_id,
			    coalesce(e.name, dl.name, d.subject_name), c.name, c.base_locale, c.archived_at IS NOT NULL,
			    count(ch.id) FILTER (WHERE ch.content ~ '[^[:space:]]'), count(ch.id), count(ch.id) FILTER (WHERE ch.changed)
			FROM solution_documents d
			JOIN document_collections c ON c.id = d.collection_id
			LEFT JOIN entities e ON e.id = d.entity_id
			LEFT JOIN entity_deltas dl ON dl.id = d.delta_id
			LEFT JOIN solution_document_chapters ch ON ch.document_id = d.id""";

	/** The name and metatype of an entity, also of a deleted one. */
	public Optional<SubjectName> entityName(int entityId) {
		return this.jdbc.query("SELECT name, metatype_id FROM entities WHERE id = ?",
				(rs, n) -> new SubjectName(rs.getString(1), rs.getObject(2, UUID.class)), entityId).stream().findFirst();
	}

	/** The name of the subject of a delta. */
	public Optional<String> deltaName(UUID deltaId) {
		return this.jdbc.queryForList("SELECT name FROM entity_deltas WHERE id = ?", String.class, deltaId)
			.stream()
			.findFirst();
	}

	/** Other active solutions with a solution document of the entity and collection, by name ignoring case. */
	public List<Revision> revisions(int entityId, UUID collectionId, UUID except) {
		return this.jdbc.query("""
				SELECT s.id, s.name FROM solution_documents d JOIN solutions s ON s.id = d.solution_id
				WHERE d.entity_id = ? AND d.collection_id = ? AND s.status NOT IN ('implemented', 'archived')
				    AND s.id IS DISTINCT FROM ?::uuid
				GROUP BY s.id, s.name ORDER BY lower(s.name), s.id""",
				(rs, n) -> new Revision(rs.getObject(1, UUID.class), rs.getString(2)), entityId, collectionId, except);
	}

	/** The number of distinct entities and deltas with a solution document of the collection. */
	public long countSubjects(UUID collectionId) {
		Long count = this.jdbc.queryForObject("""
				SELECT count(DISTINCT coalesce('e' || entity_id, 'd' || delta_id, 'o' || id)) FROM solution_documents
				WHERE collection_id = ?""", Long.class, collectionId);
		return (count != null) ? count : 0;
	}

	/** The chapters, root siblings first by position, unordered across parents; the texts when asked. */
	public List<Chapter> chapters(UUID documentId, boolean texts) {
		return this.jdbc.query("SELECT " + CHAPTER_COLUMNS
				+ (texts ? ", content, base_content, origin_content" : ", NULL, NULL, NULL")
				+ " FROM solution_document_chapters WHERE document_id = ? ORDER BY position, id",
				(rs, n) -> chapter(rs, texts), documentId);
	}

	public Optional<Chapter> chapter(UUID documentId, UUID chapterId) {
		return this.jdbc.query("SELECT " + CHAPTER_COLUMNS + ", content, base_content, origin_content "
				+ "FROM solution_document_chapters WHERE document_id = ? AND id = ?", (rs, n) -> chapter(rs, true), documentId,
				chapterId)
			.stream()
			.findFirst();
	}

	/** Whether another chapter of the document has the alias, compared ignoring case. */
	public boolean aliasTaken(UUID documentId, String alias, UUID except) {
		return Boolean.TRUE.equals(this.jdbc.queryForObject("""
				SELECT EXISTS (SELECT 1 FROM solution_document_chapters WHERE document_id = ? AND lower(alias) = lower(?)
				    AND id IS DISTINCT FROM ?::uuid)""", Boolean.class, documentId, alias, except));
	}

	/**
	 * Inserts a chapter; the base is empty for a chapter added in the solution. {@code referenceId} is the ID chapter
	 * references point to (design D4 of us-131-chapter-cross-references).
	 */
	public void insertChapter(UUID id, UUID documentId, UUID parentId, UUID templateId, String title, String alias,
			String content, int position, long personId, Instant now, UUID baseChapterId, Long baseVersion,
			String baseTitle, String baseAlias, String baseContent, boolean changed, UUID referenceId) {
		this.jdbc.update("""
				INSERT INTO solution_document_chapters (id, document_id, parent_id, template_id, title, alias, content,
				    position, updated_at, updated_by, base_chapter_id, base_version, base_title, base_alias, base_content,
				    changed, reference_id)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""", id, documentId, parentId, templateId, title,
				alias, content, position, Timestamp.from(now), personId, baseChapterId, baseVersion, baseTitle, baseAlias,
				baseContent, changed, referenceId);
	}

	/** Inserts a chapter copied from a chapter of a source solution document, with its origin text. */
	public void insertCopiedChapter(UUID id, UUID documentId, UUID parentId, UUID templateId, String title, String alias,
			String content, int position, long personId, Instant now, UUID baseChapterId, UUID sourceChapterId, ChapterText origin,
			UUID referenceId) {
		this.jdbc.update("""
				INSERT INTO solution_document_chapters (id, document_id, parent_id, template_id, title, alias, content,
				    position, updated_at, updated_by, base_chapter_id, base_title, base_alias, base_content, changed,
				    source_chapter_id, origin_title, origin_alias, origin_content, reference_id)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, FALSE, ?, ?, ?, ?, ?)""", id, documentId, parentId, templateId,
				title, alias, content, position, Timestamp.from(now), personId, baseChapterId, title, alias, content,
				sourceChapterId, (origin != null) ? origin.title() : null, (origin != null) ? origin.alias() : null,
				(origin != null) ? origin.content() : null, referenceId);
	}

	/**
	 * Records the state a plateau resolution merged against as the base text and, where the chapter has one, the origin
	 * text, and whether the chapter still differs from it.
	 */
	public void rebaseOnState(UUID id, String title, String alias, String content, boolean changed) {
		this.jdbc.update("""
				UPDATE solution_document_chapters SET base_version = NULL, base_title = ?, base_alias = ?, base_content = ?,
				    changed = ?, origin_title = CASE WHEN origin_title IS NULL THEN NULL ELSE ? END,
				    origin_alias = CASE WHEN origin_title IS NULL THEN NULL ELSE ? END,
				    origin_content = CASE WHEN origin_title IS NULL THEN NULL ELSE ? END WHERE id = ?""", title, alias,
				content, changed, title, alias, content, id);
	}

	/** Writes the text of the chapter and raises its version; {@code changed} is computed by the service. */
	public void updateChapter(UUID id, String title, String alias, String content, boolean changed, long personId,
			Instant now) {
		this.jdbc.update("""
				UPDATE solution_document_chapters SET title = ?, alias = ?, content = ?, changed = ?,
				    version = version + 1, updated_at = ?, updated_by = ? WHERE id = ?""", title, alias, content, changed,
				Timestamp.from(now), personId, id);
	}

	/** Records the repository text a resolution merged against, and whether the chapter still differs from it. */
	public void rebase(UUID id, UUID baseChapterId, long baseVersion, String title, String alias, String content,
			boolean changed) {
		this.jdbc.update("""
				UPDATE solution_document_chapters SET base_chapter_id = ?, base_version = ?, base_title = ?, base_alias = ?,
				    base_content = ?, changed = ? WHERE id = ?""", baseChapterId, baseVersion, title, alias, content,
				changed, id);
	}

	/** Makes the chapter one added in the solution. */
	public void detach(UUID id) {
		this.jdbc.update("""
				UPDATE solution_document_chapters SET base_chapter_id = NULL, base_version = NULL, base_title = NULL,
				    base_alias = NULL, base_content = NULL, changed = TRUE, source_chapter_id = NULL, origin_title = NULL,
				    origin_alias = NULL, origin_content = NULL, live_chapter_id = NULL WHERE id = ?""", id);
	}

	/** Places the chapter under the parent at the position; the unique position is deferred. */
	public void place(UUID id, UUID parentId, int position, Boolean moved) {
		this.jdbc.update("UPDATE solution_document_chapters SET parent_id = ?, position = ?, moved = coalesce(?, moved) "
				+ "WHERE id = ?", parentId, position, moved, id);
	}

	/** Deletes the chapters, with their subchapters and versions (cascade). */
	public void deleteChapter(UUID id) {
		this.jdbc.update("DELETE FROM solution_document_chapters WHERE id = ?", id);
	}

	public void insertVersion(UUID chapterId, long version, String title, String alias, String content, long personId,
			Instant now) {
		this.jdbc.update("""
				INSERT INTO solution_document_chapter_versions (chapter_id, version, title, alias, content, saved_at, saved_by,
				    opened_at, closed_at)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)""", chapterId, version, title, alias, content, Timestamp.from(now), personId,
				Timestamp.from(now), Timestamp.from(now));
	}

	public long countVersions(UUID chapterId) {
		Long count = this.jdbc.queryForObject(
				"SELECT count(*) FROM solution_document_chapter_versions WHERE chapter_id = ?", Long.class, chapterId);
		return (count != null) ? count : 0;
	}

	public List<VersionRow> versions(UUID chapterId, Long before, long offset, int limit) {
		return this.jdbc.query("""
				SELECT v.version, v.saved_at, p.id, p.name, v.title, v.content ~ '[^[:space:]]', v.opened_at, v.closed_at IS NULL
				FROM solution_document_chapter_versions v JOIN persons p ON p.id = v.saved_by
				WHERE v.chapter_id = ? AND (?::bigint IS NULL OR v.version < ?::bigint)
				ORDER BY v.version DESC OFFSET ? LIMIT ?""",
				(rs, n) -> new VersionRow(rs.getLong(1), rs.getTimestamp(2).toInstant(),
						new Author(rs.getLong(3), rs.getString(4)), rs.getString(5), rs.getBoolean(6),
						rs.getTimestamp(7).toInstant(), rs.getBoolean(8)),
				chapterId, before, before, (before == null) ? offset : 0, limit);
	}

	public Optional<EntityDocumentStore.VersionContentRow> version(UUID chapterId, long version) {
		return this.jdbc.query("""
				SELECT v.version, v.saved_at, p.id, p.name, v.title, v.content ~ '[^[:space:]]', v.opened_at, v.closed_at IS NULL, v.alias, v.content
				FROM solution_document_chapter_versions v JOIN persons p ON p.id = v.saved_by
				WHERE v.chapter_id = ? AND v.version = ?""",
				(rs, n) -> new EntityDocumentStore.VersionContentRow(
						new VersionRow(rs.getLong(1), rs.getTimestamp(2).toInstant(),
								new Author(rs.getLong(3), rs.getString(4)), rs.getString(5), rs.getBoolean(6),
								rs.getTimestamp(7).toInstant(), rs.getBoolean(8)),
						rs.getString(9), rs.getString(10), null),
				chapterId, version).stream().findFirst();
	}

	public void insertRemoved(UUID documentId, UUID baseChapterId, long baseVersion) {
		this.jdbc.update("""
				INSERT INTO solution_document_removed_chapters (document_id, base_chapter_id, base_version)
				VALUES (?, ?, ?) ON CONFLICT DO NOTHING""", documentId, baseChapterId, baseVersion);
	}

	/**
	 * Records a chapter a plateau solution deleted, with the text it had; {@code inherited} for a removal copied from the
	 * source solution.
	 */
	public void insertRemoved(UUID documentId, UUID baseChapterId, UUID sourceChapterId, ChapterText base, boolean inherited) {
		this.jdbc.update("""
				INSERT INTO solution_document_removed_chapters (document_id, base_chapter_id, source_chapter_id, base_title,
				    base_alias, base_content, inherited)
				VALUES (?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING""", documentId, baseChapterId, sourceChapterId,
				base.title(), base.alias(), base.content(), inherited);
	}

	public List<Removed> removed(UUID documentId) {
		return this.jdbc.query("""
				SELECT id, base_chapter_id, base_version, source_chapter_id, base_title, base_alias, base_content, inherited
				FROM solution_document_removed_chapters WHERE document_id = ?
				ORDER BY base_chapter_id NULLS LAST, source_chapter_id, id""",
				(rs, n) -> new Removed(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
						rs.getObject(3, Long.class), rs.getObject(4, UUID.class), rs.getString(5), rs.getString(6),
						rs.getString(7), rs.getBoolean(8)),
				documentId);
	}

	public void deleteRemoved(UUID documentId, UUID baseChapterId) {
		this.jdbc.update("DELETE FROM solution_document_removed_chapters WHERE document_id = ? AND base_chapter_id = ?",
				documentId, baseChapterId);
	}

	/** Deletes the removed chapter by its key. */
	public void deleteRemovedById(UUID id) {
		this.jdbc.update("DELETE FROM solution_document_removed_chapters WHERE id = ?", id);
	}

	public void updateRemoved(UUID documentId, UUID baseChapterId, long baseVersion) {
		this.jdbc.update("""
				UPDATE solution_document_removed_chapters SET base_version = ? WHERE document_id = ? AND base_chapter_id = ?""",
				baseVersion, documentId, baseChapterId);
	}

	/** Records the state a plateau resolution accepted the deletion against as the base text of the removed chapter. */
	public void updateRemovedText(UUID id, ChapterText base) {
		this.jdbc.update("UPDATE solution_document_removed_chapters SET base_title = ?, base_alias = ?, base_content = ? "
				+ "WHERE id = ?", base.title(), base.alias(), base.content(), id);
	}

	// the repository documents

	/**
	 * The repository document of the entity and collection; empty without one. {@code lock} is
	 * {@code ""} for none (a read-only transaction), {@code "FOR SHARE"} or {@code "FOR UPDATE"}.
	 */
	public Optional<RepositoryDocument> repositoryDocument(int entityId, UUID collectionId, String lock) {
		return this.jdbc.query("SELECT id, entity_id, collection_id, version FROM entity_documents WHERE entity_id = ? "
				+ "AND collection_id = ? " + lock,
				(rs, n) -> new RepositoryDocument(rs.getObject(1, UUID.class), rs.getInt(2), rs.getObject(3, UUID.class),
						rs.getLong(4)),
				entityId, collectionId).stream().findFirst();
	}

	/** The chapters of a repository document, with the contents when asked. */
	public List<RepositoryChapter> repositoryChapters(UUID documentId, boolean texts) {
		return this.jdbc.query("SELECT id, parent_id, template_id, title, alias, position, version"
				+ (texts ? ", content" : ", NULL") + " FROM entity_document_chapters WHERE document_id = ? "
				+ "ORDER BY position, id",
				(rs, n) -> new RepositoryChapter(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
						rs.getObject(3, UUID.class), rs.getString(4), rs.getString(5), rs.getInt(6), rs.getLong(7),
						rs.getString(8)),
				documentId);
	}

	public Optional<RepositoryChapter> repositoryChapter(UUID chapterId) {
		return this.jdbc.query("SELECT id, parent_id, template_id, title, alias, position, version, content "
				+ "FROM entity_document_chapters WHERE id = ?",
				(rs, n) -> new RepositoryChapter(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
						rs.getObject(3, UUID.class), rs.getString(4), rs.getString(5), rs.getInt(6), rs.getLong(7),
						rs.getString(8)),
				chapterId).stream().findFirst();
	}

	/** Inserts a repository chapter with its text and version 1, written by a go-live. */
	public void insertRepositoryChapter(UUID id, UUID documentId, UUID parentId, UUID templateId, String title,
			String alias, String content, int position, long personId, Instant now) {
		this.jdbc.update("""
				INSERT INTO entity_document_chapters (id, document_id, parent_id, template_id, title, alias, content,
				    position, updated_at, updated_by)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""", id, documentId, parentId, templateId, title, alias, content,
				position, Timestamp.from(now), personId);
	}

	/** Writes a version of a repository chapter taken live from a solution. */
	public void insertRepositoryVersion(UUID chapterId, long version, String title, String alias, String content,
			long personId, UUID solutionId, Instant now) {
		this.jdbc.update("""
				INSERT INTO entity_document_chapter_versions (chapter_id, version, title, alias, content, saved_at, saved_by,
				    solution_id, opened_at, closed_at)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""", chapterId, version, title, alias, content, Timestamp.from(now), personId,
				solutionId, Timestamp.from(now), Timestamp.from(now));
	}

	private static SolutionRow solution(ResultSet rs, int n) throws SQLException {
		return new SolutionRow(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getObject(4, UUID.class));
	}

	private static DocumentRow document(ResultSet rs, int n) throws SQLException {
		return new DocumentRow(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class),
				rs.getObject(4, Integer.class), rs.getObject(5, UUID.class), rs.getObject(6, UUID.class), rs.getLong(7),
				rs.getLong(8), rs.getString(9), rs.getObject(10, UUID.class), rs.getString(11), rs.getObject(12, UUID.class));
	}

	private static SummaryRow summary(ResultSet rs, int n) throws SQLException {
		return new SummaryRow(document(rs, n), rs.getString(13), rs.getString(14), rs.getString(15), rs.getBoolean(16),
				rs.getInt(17), rs.getInt(18), rs.getInt(19));
	}

	private static Chapter chapter(ResultSet rs, boolean texts) throws SQLException {
		return new Chapter(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class),
				rs.getString(4), rs.getString(5), rs.getInt(6), rs.getLong(7), rs.getBoolean(8), rs.getObject(9, UUID.class),
				rs.getObject(10, Long.class), rs.getString(11), rs.getString(12), texts ? rs.getString(22) : null,
				rs.getBoolean(13), rs.getBoolean(14), rs.getLong(15), texts ? rs.getString(21) : null,
				rs.getObject(16, UUID.class), rs.getObject(17, UUID.class), rs.getString(18), rs.getString(19),
				texts ? rs.getString(23) : null, rs.getObject(20, UUID.class));
	}

}
