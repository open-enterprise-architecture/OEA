package io.oea.app.documentation;

import io.oea.app.entitydetails.EntityCursors;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.Sessions;
import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import io.oea.core.documentation.DocumentTextStore;
import io.oea.core.documentation.EntityDocumentStore.ChapterContentRow;
import io.oea.core.documentation.EntityDocumentStore.ChapterRow;
import io.oea.core.documentation.EntityDocumentStore.DocumentRow;
import io.oea.core.documentation.EntityDocumentStore.DocumentSummaryRow;
import io.oea.core.documentation.EntityDocumentStore.EntityHead;
import io.oea.core.documentation.EntityDocumentStore.VersionContentRow;
import io.oea.core.documentation.EntityDocumentStore.VersionRow;
import io.oea.core.documentation.EntityDocumentStore;
import io.oea.core.documentation.SolutionDocumentStore;
import io.oea.core.metamodel.DocumentCollectionStore.CollectionRow;
import io.oea.core.metamodel.DocumentCollectionStore.MetatypeRef;
import io.oea.core.metamodel.DocumentCollectionStore.TemplateRow;
import io.oea.core.metamodel.DocumentCollectionStore;
import io.oea.core.metamodel.MetatypeStore;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The documentation of an entity (design D1 to D6 of us-071-entity-documentation; US-071, US-129,
 * US-130, REQ-069, REQ-132, REQ-133): a document per entity and document collection with free,
 * nested chapters seeded from the templates, the versions of every chapter, the progress and the
 * read-only cases. Writes lock the row of the document, so the checks of depth, count, cycles and
 * aliases run without a race; they need {@code If-Match} with the version of the chapter (save,
 * restore) or of the document (start of a chapter, move, delete), and are audited in the transaction
 * of the change. The permissions are checked from the contract. A deleted entity answers like an
 * unknown one.
 */
@Service
public class EntityDocumentation implements SharedChapters {

	/** The deepest level of a chapter; the root chapters are level 1. */
	public static final int MAXIMUM_DEPTH = 5;

	/** The most chapters of a document. */
	public static final int MAXIMUM_CHAPTERS = 500;

	private static final String TARGET = "entity-document";

	private static final String TITLE = "title";

	private static final String ALIAS = "alias";

	private static final String CONTENT = "content";

	private static final String PARENT_ID = "parentId";

	private static final String POSITION = "position";

	private static final String CHAPTER_ID = "chapterId";

	private static final String READ_ONLY_REASON = "readOnlyReason";

	private static final String ARCHIVED = "archived";

	private static final String NOT_ASSIGNED = "not-assigned";

	private final EntityDocumentStore store;

	private final DocumentCollectionStore collections;

	private final MetatypeStore metatypes;

	private final AuditWriter audit;

	private final Clock clock;

	private final SolutionDocumentStore solutionStore;

	private final DocumentVersions versions;

	private final ApplicationEventPublisher events;

	EntityDocumentation(EntityDocumentStore store, DocumentCollectionStore collections, MetatypeStore metatypes,
			AuditWriter audit, Clock clock, SolutionDocumentStore solutionStore, DocumentVersions versions,
			ApplicationEventPublisher events) {
		this.events = events;
		this.versions = versions;
		this.solutionStore = solutionStore;
		this.store = store;
		this.collections = collections;
		this.metatypes = metatypes;
		this.audit = audit;
		this.clock = clock;
	}


	// ------------------------------------------------------------------ the session of the document (US-178)

	@Override
	public DocumentTextStore.Kind kind() {
		return DocumentTextStore.Kind.ENTITY;
	}

	@Override
	@Transactional(readOnly = true)
	public boolean exists(Ref ref) {
		try {
			context(ref.entityId(), ref.collectionId());
			return true;
		}
		catch (NoSuchElementException ex) {
			return false;
		}
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<Head> head(Ref ref, UUID chapterId) {
		try {
			Context context = context(ref.entityId(), ref.collectionId());
			ChapterContentRow row = this.store.chapter(context.document().id(), chapterId).orElse(null);
			return (row == null) ? Optional.empty() : Optional.of(new Head(row.chapter().version(), row.chapter().title(),
					row.chapter().alias(), row.content(), !context.readOnly(), context.readOnlyReason()));
		}
		catch (NoSuchElementException ex) {
			return Optional.empty();
		}
	}

	@Override
	@Transactional
	public Saved save(Ref ref, UUID chapterId, long personId, String content, long baseVersion, DocumentVersions.Windows windows) {
		Context context;
		ChapterContentRow current;
		try {
			context = context(ref.entityId(), ref.collectionId());
			lock(context);
			current = chapterRow(context, chapterId);
		}
		catch (NoSuchElementException ex) {
			return new Saved(Outcome.GONE, 0);
		}
		if (context.readOnly()) {
			return new Saved(Outcome.READ_ONLY, current.chapter().version());
		}
		if (current.chapter().version() != baseVersion) {
			return new Saved(Outcome.STALE, current.chapter().version());
		}
		if (content.equals(current.content())) {
			return new Saved(Outcome.UNCHANGED, current.chapter().version());
		}
		Instant now = this.clock.instant();
		long version = current.chapter().version() + 1;
		this.store.updateChapter(chapterId, current.chapter().title(), current.chapter().alias(), content, personId, now);
		this.versions.save(DocumentTextStore.Kind.ENTITY, TARGET, context.document().id(),
				details(ref.entityId(), ref.collectionId()), chapterId, personId, version, current.chapter().title(),
				current.chapter().alias(), content, List.of(CONTENT), now, windows);
		return new Saved(Outcome.SAVED, version, current.content().isBlank() != content.isBlank());
	}

	@Override
	@Transactional
	public void closeVersion(Ref ref, UUID chapterId, long personId, String reason) {
		try {
			Context context = context(ref.entityId(), ref.collectionId());
			this.versions.close(DocumentTextStore.Kind.ENTITY, TARGET, context.document().id(),
					details(ref.entityId(), ref.collectionId()), chapterId, personId, reason, this.clock.instant());
		}
		catch (NoSuchElementException ex) {
			// the document is gone, and its versions with it
		}
	}

	@Override
	@Transactional
	public Renamed rename(Ref ref, UUID chapterId, long personId, String title, String alias, DocumentVersions.Windows windows) {
		Context context = context(ref.entityId(), ref.collectionId());
		lock(context);
		ChapterContentRow current = chapterRow(context, chapterId);
		requireWritable(context);
		String checkedTitle = checkTitle((title != null) ? title.strip() : "");
		String checkedAlias = checkAlias(context, alias, chapterId);
		List<String> changed = new ArrayList<>();
		if (!checkedTitle.equals(current.chapter().title())) {
			changed.add(TITLE);
		}
		if (!Objects.equals(checkedAlias, current.chapter().alias())) {
			changed.add(ALIAS);
		}
		if (changed.isEmpty()) {
			return new Renamed(current.chapter().version(), new Head(current.chapter().version(),
					current.chapter().title(), current.chapter().alias(), current.content(), true, null));
		}
		Instant now = this.clock.instant();
		long version = current.chapter().version() + 1;
		this.store.updateChapter(chapterId, checkedTitle, checkedAlias, current.content(), personId, now);
		this.versions.save(DocumentTextStore.Kind.ENTITY, TARGET, context.document().id(),
				details(ref.entityId(), ref.collectionId()), chapterId, personId, version, checkedTitle, checkedAlias,
				current.content(), changed, now, windows);
		return new Renamed(current.chapter().version(),
				new Head(version, checkedTitle, checkedAlias, current.content(), true, null));
	}

	private static Ref ref(Context context) {
		return Ref.entity(context.entity().id(), context.collection().id());
	}

	/** Tells the sessions of the document that its chapters changed; delivered after the commit. */
	private void changed(OeaPrincipal principal, Ref ref, long documentVersion, List<UUID> deleted) {
		if (principal.personId() != null) {
			this.events.publishEvent(new ChapterStructureChanged(ref, documentVersion, principal.personId(),
					principal.displayName(), deleted));
		}
	}

	/** The chapters with content against all chapters. */
	public record Progress(int written, int total) {
	}

	/** A document of the entity in the list. */
	public record Summary(UUID collectionId, String collectionName, Progress progress, boolean readOnly,
			String readOnlyReason) {
	}

	/** A collection offered for a new document. */
	public record Offered(UUID collectionId, String name, int templateCount) {
	}

	/** The documents of the entity and the offered collections. */
	public record DocumentList(int entityId, List<Summary> documents, List<Offered> offered) {
	}

	/** A chapter in the flat list of a document. */
	public record ChapterNode(UUID id, UUID parentId, int position, String title, String alias, boolean written,
			long version, UUID templateId, String prompt) {
	}

	/** A template without a chapter in the document. */
	public record AvailableTemplate(UUID id, String title, String prompt) {
	}

	/** An active solution with a solution document for the entity and the collection. */
	public record Revision(UUID solutionId, String name) {
	}

	/** A document with its chapters in the order of the tree. */
	public record Document(int entityId, UUID collectionId, String collectionName, long version, boolean readOnly,
			String readOnlyReason, Progress progress, List<ChapterNode> chapters,
			List<AvailableTemplate> availableTemplates, List<Revision> revisedIn) {
	}

	/** A chapter with its content. */
	public record Chapter(UUID id, long documentVersion, UUID parentId, int position, String title, String alias,
			String content, boolean written, long version, UUID templateId, String prompt) {
	}

	/** A new chapter; every member may be {@code null}. */
	public record NewChapter(UUID parentId, Integer position, String title, String alias, UUID templateId) {
	}

	/** The text of a chapter to write. */
	public record ChapterText(String title, String alias, String content) {
	}

	/** A person who saved a version. */
	public record Author(long id, String name) {

		static Author of(EntityDocumentStore.Author author) {
			return new Author(author.id(), author.name());
		}

	}

	/** A version in the list. */
	public record VersionSummary(long version, Instant savedAt, Author savedBy, String title, boolean written,
			Instant openedAt, boolean open) {
	}

	/** One page of versions; {@code nextCursor} is {@code null} on the last page. */
	public record VersionPage(List<VersionSummary> items, int page, int pageSize, long totalElements, int totalPages,
			String nextCursor) {
	}

	/** One version with its text. */
	public record Version(long version, Instant savedAt, Author savedBy, String title, String alias, String content,
			boolean written, Revision solution, Instant openedAt, boolean open) {
	}

	/** The state of the collection and the entity for the checks of one request. */
	private record Context(EntityHead entity, CollectionRow collection, DocumentRow document, String readOnlyReason) {

		boolean readOnly() {
			return this.readOnlyReason != null;
		}

	}

	/**
	 * The documents of the entity and the collections offered for a new one, by name ignoring case.
	 *
	 * @param locale the locale of the texts, or {@code null} for the base texts
	 * @throws NoSuchElementException for an unknown or deleted entity (404)
	 */
	@Transactional(readOnly = true)
	public DocumentList list(int entityId, String locale) {
		EntityHead entity = entity(entityId);
		List<UUID> chain = chain(entity.metatypeId());
		List<DocumentSummaryRow> rows = this.store.documents(entityId);
		List<CollectionRow> offeredRows = this.collections.listOfferedFor(chain);
		Set<UUID> documented = new HashSet<>();
		rows.forEach((row) -> documented.add(row.collectionId()));
		offeredRows = offeredRows.stream().filter((row) -> !documented.contains(row.id())).toList();
		List<UUID> ids = new ArrayList<>(documented);
		offeredRows.forEach((row) -> ids.add(row.id()));
		Map<UUID, List<MetatypeRef>> assignments = this.collections.assignments(ids);
		Map<String, String> labels = (locale != null && !ids.isEmpty()) ? this.collections.labels(ids, locale) : Map.of();
		Map<UUID, List<TemplateRow>> templates = this.collections.templates(offeredRows.stream().map(CollectionRow::id).toList());
		List<Summary> documents = rows.stream().map((row) -> {
			String reason = readOnlyReason(row.archived(), assignments.getOrDefault(row.collectionId(), List.of()), chain);
			return new Summary(row.collectionId(),
					text(locale, row.baseLocale(), labels, DocumentCollectionStore.COLLECTION_LABELS, row.collectionId(), "name",
							row.collectionName()),
					new Progress(row.written(), row.total()), reason != null, reason);
		}).sorted(Comparator.comparing(Summary::collectionName, String.CASE_INSENSITIVE_ORDER)
			.thenComparing(Summary::collectionId)).toList();
		List<Offered> offered = offeredRows.stream()
			.map((row) -> new Offered(row.id(),
					text(locale, row.baseLocale(), labels, DocumentCollectionStore.COLLECTION_LABELS, row.id(), "name", row.name()),
					templates.getOrDefault(row.id(), List.of()).size()))
			.sorted(Comparator.comparing(Offered::name, String.CASE_INSENSITIVE_ORDER).thenComparing(Offered::collectionId))
			.toList();
		return new DocumentList(entityId, documents, offered);
	}

	/**
	 * Starts the document of the entity in the collection: one root chapter per template in order,
	 * with its title in the locale (the label of that locale, else the base title), empty content
	 * and version 1. Audits {@code documentation.document-started}.
	 *
	 * @throws NoSuchElementException for an unknown or deleted entity (404)
	 * @throws EntityDocumentationException {@code CONFLICT} for an existing document (409), and
	 *     {@code INVALID} naming {@code collectionId} for an unknown, archived or not offered collection (422)
	 */
	@Transactional
	public Document start(OeaPrincipal principal, int entityId, UUID collectionId, String locale) {
		EntityHead entity = entity(entityId);
		if (this.store.document(entityId, collectionId).isPresent()) {
			throw EntityDocumentationException.conflict("collectionId", "The entity has a document in this collection already.");
		}
		CollectionRow collection = this.collections.find(collectionId).orElse(null);
		if (collection == null || collection.archivedAt() != null
				|| !assigned(collectionId, chain(entity.metatypeId()))) {
			throw EntityDocumentationException.invalid("collectionId",
					"The collection is unknown, archived or not offered for the entity.");
		}
		long person = person(principal);
		Instant now = this.clock.instant();
		UUID documentId = UUID.randomUUID();
		this.store.insertDocument(documentId, entityId, collectionId, person, now);
		this.store.lock(documentId);
		List<TemplateRow> templates = this.collections.templates(List.of(collectionId)).getOrDefault(collectionId, List.of());
		Map<String, String> labels = labelsOf(collection, templates, locale);
		for (int i = 0; i < templates.size(); i++) {
			TemplateRow template = templates.get(i);
			UUID id = UUID.randomUUID();
			String title = text(locale, collection.baseLocale(), labels, DocumentCollectionStore.CHAPTER_LABELS, template.id(),
					TITLE, template.title());
			this.store.insertChapter(id, documentId, null, template.id(), title, null, i, person, now);
			this.store.insertVersion(id, 1, title, null, "", person, now);
		}
		Map<String, Object> details = details(entityId, collectionId);
		details.put("chapterCount", templates.size());
		details.put("locale", (locale != null) ? locale : collection.baseLocale());
		audit("documentation.document-started", principal, documentId, details);
		return view(context(entity, collection, new DocumentRow(documentId, entityId, collectionId, 1)), locale);
	}

	/**
	 * The document of the entity in the collection.
	 *
	 * @throws NoSuchElementException for an unknown or deleted entity, or without a document (404)
	 */
	@Transactional(readOnly = true)
	public Document get(int entityId, UUID collectionId, String locale) {
		return view(context(entityId, collectionId), locale);
	}

	/**
	 * One chapter with its content.
	 *
	 * @throws NoSuchElementException for an unknown entity, document or chapter (404)
	 */
	@Transactional(readOnly = true)
	public Chapter chapter(int entityId, UUID collectionId, UUID chapterId, String locale) {
		Context context = context(entityId, collectionId);
		ChapterContentRow row = chapterRow(context, chapterId);
		return chapterView(context, row, locale);
	}

	/**
	 * Creates a chapter under a parent at a position, in the locale for the title of a template.
	 * Audits {@code documentation.chapter-created}.
	 *
	 * @throws NoSuchElementException for an unknown entity or document (404)
	 * @throws EntityDocumentationException for a missing version (428), a stale one (412), a
	 *     read-only document ({@code CONFLICT} naming {@code readOnlyReason}), a taken alias (409)
	 *     or a value a rule refuses ({@code INVALID}, 422)
	 */
	@Transactional
	public Document create(OeaPrincipal principal, int entityId, UUID collectionId, NewChapter write, String locale,
			Long expectedVersion) {
		Context context = context(entityId, collectionId);
		long documentVersion = lock(context, expectedVersion);
		requireWritable(context);
		List<ChapterRow> chapters = this.store.chapters(context.document().id());
		if (chapters.size() >= MAXIMUM_CHAPTERS) {
			throw EntityDocumentationException.invalid("chapters",
					"A document has at most " + MAXIMUM_CHAPTERS + " chapters.");
		}
		List<TemplateRow> available = available(context, chapters);
		TemplateRow template = null;
		if (write.templateId() != null) {
			template = available.stream().filter((row) -> row.id().equals(write.templateId())).findFirst().orElseThrow(
					() -> EntityDocumentationException.invalid("templateId",
							"The template is unknown, of another collection or used in the document already."));
		}
		String title;
		if (write.title() != null) {
			title = write.title().strip();
		}
		else if (template != null) {
			Map<String, String> labels = labelsOf(context.collection(), List.of(template), locale);
			title = text(locale, context.collection().baseLocale(), labels, DocumentCollectionStore.CHAPTER_LABELS,
					template.id(), TITLE, template.title());
		}
		else {
			title = "";
		}
		title = checkTitle(title);
		String alias = checkAlias(context, write.alias(), null);
		Map<UUID, ChapterRow> byId = index(chapters);
		UUID parentId = write.parentId();
		int parentDepth = 0;
		if (parentId != null) {
			if (!byId.containsKey(parentId)) {
				throw EntityDocumentationException.invalid(PARENT_ID, "The parent is no chapter of this document.");
			}
			parentDepth = depth(parentId, byId);
		}
		if (parentDepth + 1 > MAXIMUM_DEPTH) {
			throw EntityDocumentationException.invalid(PARENT_ID, "Maximum depth (" + MAXIMUM_DEPTH + ") reached.");
		}
		List<UUID> siblings = siblings(chapters, parentId, null);
		int position = (write.position() != null) ? write.position() : siblings.size();
		if (position > siblings.size()) {
			throw EntityDocumentationException.invalid(POSITION,
					"The position is at most the number of siblings (" + siblings.size() + ").");
		}
		long person = person(principal);
		Instant now = this.clock.instant();
		UUID id = UUID.randomUUID();
		this.store.insertChapter(id, context.document().id(), parentId, (template != null) ? template.id() : null, title,
				alias, position, person, now);
		this.store.insertVersion(id, 1, title, alias, "", person, now);
		siblings.add(position, id);
		renumber(parentId, siblings, byId, id);
		this.store.touchDocument(context.document().id());
		Map<String, Object> details = details(entityId, collectionId);
		details.put(CHAPTER_ID, id.toString());
		details.put(TITLE, title);
		present(details, PARENT_ID, parentId);
		present(details, "templateId", (template != null) ? template.id() : null);
		audit("documentation.chapter-created", principal, context.document().id(), details);
		changed(principal, ref(context), documentVersion + 1, List.of());
		return view(context(context, documentVersion + 1), locale);
	}

	/**
	 * Writes the title, alias and content of a chapter. A save that changes nothing keeps the
	 * version and audits nothing; otherwise it writes a version and audits
	 * {@code documentation.chapter-updated}.
	 *
	 * @throws NoSuchElementException for an unknown entity, document or chapter (404)
	 * @throws EntityDocumentationException for a missing version (428), a stale one (412), a
	 *     read-only document or a taken alias (409) or a blank title (422)
	 */
	@Transactional
	public Chapter update(OeaPrincipal principal, int entityId, UUID collectionId, UUID chapterId, ChapterText write,
			String locale, Long expectedVersion) {
		Context context = context(entityId, collectionId);
		lock(context);
		ChapterContentRow current = chapterRow(context, chapterId);
		checkChapterVersion(current.chapter(), expectedVersion);
		requireWritable(context);
		String title = checkTitle((write.title() != null) ? write.title().strip() : "");
		String alias = checkAlias(context, write.alias(), chapterId);
		String content = (write.content() != null) ? write.content() : "";
		List<String> changed = new ArrayList<>();
		if (!title.equals(current.chapter().title())) {
			changed.add(TITLE);
		}
		if (!Objects.equals(alias, current.chapter().alias())) {
			changed.add(ALIAS);
		}
		if (!content.equals(current.content())) {
			changed.add(CONTENT);
		}
		if (changed.isEmpty()) {
			return chapterView(context, current, locale);
		}
		return save(principal, context, current, new ChapterText(title, alias, content), changed, locale,
				"documentation.chapter-updated", null);
	}

	/**
	 * Moves a chapter under another chapter or to the root, at a position among the new siblings.
	 * Audits {@code documentation.chapter-moved}; a move to the place the chapter has changes nothing.
	 *
	 * @throws NoSuchElementException for an unknown entity, document or chapter (404)
	 * @throws EntityDocumentationException for a missing version (428), a stale one (412), a
	 *     read-only document (409), or {@code INVALID} naming {@code parentId} (itself or a descendant,
	 *     another document, a depth over 5) or {@code position} (422)
	 */
	@Transactional
	public Document move(OeaPrincipal principal, int entityId, UUID collectionId, UUID chapterId, UUID parentId,
			int position, String locale, Long expectedVersion) {
		Context context = context(entityId, collectionId);
		long documentVersion = lock(context, expectedVersion);
		ChapterRow chapter = chapterRow(context, chapterId).chapter();
		requireWritable(context);
		List<ChapterRow> chapters = this.store.chapters(context.document().id());
		Map<UUID, ChapterRow> byId = index(chapters);
		int parentDepth = 0;
		if (parentId != null) {
			if (!byId.containsKey(parentId)) {
				throw EntityDocumentationException.invalid(PARENT_ID, "The parent is no chapter of this document.");
			}
			if (isSelfOrDescendant(parentId, chapterId, byId)) {
				throw EntityDocumentationException.invalid(PARENT_ID, "A chapter cannot be moved under itself or a subchapter.");
			}
			parentDepth = depth(parentId, byId);
		}
		if (parentDepth + height(chapterId, chapters) > MAXIMUM_DEPTH) {
			throw EntityDocumentationException.invalid(PARENT_ID, "Maximum depth (" + MAXIMUM_DEPTH + ") reached.");
		}
		List<UUID> target = siblings(chapters, parentId, chapterId);
		if (position > target.size()) {
			throw EntityDocumentationException.invalid(POSITION,
					"The position is at most the number of the other siblings (" + target.size() + ").");
		}
		if (Objects.equals(parentId, chapter.parentId()) && position == chapter.position()) {
			return view(context, locale);
		}
		UUID oldParent = chapter.parentId();
		int oldPosition = chapter.position();
		if (!Objects.equals(oldParent, parentId)) {
			renumber(oldParent, siblings(chapters, oldParent, chapterId), byId, null);
		}
		target.add(position, chapterId);
		renumber(parentId, target, byId, null);
		this.store.touchDocument(context.document().id());
		Map<String, Object> details = details(entityId, collectionId);
		details.put(CHAPTER_ID, chapterId.toString());
		present(details, "oldParentId", oldParent);
		details.put("oldPosition", oldPosition);
		present(details, "newParentId", parentId);
		details.put("newPosition", position);
		audit("documentation.chapter-moved", principal, context.document().id(), details);
		changed(principal, ref(context), documentVersion + 1, List.of());
		return view(context(context, documentVersion + 1), locale);
	}

	/**
	 * Deletes a chapter with its subchapters and versions and closes the gap among its siblings.
	 * Audits {@code documentation.chapter-deleted} with the number of deleted subchapters.
	 *
	 * @throws NoSuchElementException for an unknown entity, document or chapter (404)
	 * @throws EntityDocumentationException for a missing version (428), a stale one (412) or a
	 *     read-only document (409)
	 */
	@Transactional
	public Document delete(OeaPrincipal principal, int entityId, UUID collectionId, UUID chapterId, String locale,
			Long expectedVersion) {
		Context context = context(entityId, collectionId);
		long documentVersion = lock(context, expectedVersion);
		ChapterRow chapter = chapterRow(context, chapterId).chapter();
		requireWritable(context);
		List<ChapterRow> chapters = this.store.chapters(context.document().id());
		Map<UUID, ChapterRow> byId = index(chapters);
		int subchapters = descendants(chapterId, chapters).size();
		this.store.deleteChapter(chapterId);
		renumber(chapter.parentId(), siblings(chapters, chapter.parentId(), chapterId), byId, null);
		this.store.touchDocument(context.document().id());
		Map<String, Object> details = details(entityId, collectionId);
		details.put(CHAPTER_ID, chapterId.toString());
		details.put(TITLE, chapter.title());
		details.put("deletedSubchapters", subchapters);
		audit("documentation.chapter-deleted", principal, context.document().id(), details);
		changed(principal, ref(context), documentVersion + 1, Stream.concat(Stream.of(chapterId), descendants(chapterId, chapters).stream()).toList());
		return view(context(context, documentVersion + 1), locale);
	}

	/**
	 * One page of the versions of a chapter, newest first.
	 *
	 * @throws NoSuchElementException for an unknown entity, document or chapter (404)
	 * @throws io.oea.app.entitydetails.EntityViewException naming {@code cursor} for a cursor of another query (400)
	 */
	@Transactional(readOnly = true)
	public VersionPage versions(int entityId, UUID collectionId, UUID chapterId, int page, int pageSize, String cursor) {
		Context context = context(entityId, collectionId);
		chapterRow(context, chapterId);
		String fingerprint = EntityCursors.fingerprint(List.of("document-chapter-versions", Integer.toString(entityId),
				collectionId.toString(), chapterId.toString(), Integer.toString(pageSize)));
		EntityCursors.Position after = EntityCursors.position(cursor, fingerprint, page);
		long total = this.store.countVersions(chapterId);
		List<VersionRow> rows = this.store.versions(chapterId, (after != null) ? Long.valueOf(after.key()) : null,
				(long) page * pageSize, pageSize);
		String next = null;
		if (!rows.isEmpty() && (long) (page + 1) * pageSize < total) {
			next = EntityCursors.encode(fingerprint, page + 1,
					new EntityCursors.Position("", Long.toString(rows.get(rows.size() - 1).version())));
		}
		int pages = (int) ((total + pageSize - 1) / pageSize);
		return new VersionPage(rows.stream()
			.map((row) -> new VersionSummary(row.version(), row.savedAt(), Author.of(row.savedBy()), row.title(), row.written(),
					row.openedAt(), row.open()))
			.toList(), page, pageSize, total, pages, next);
	}

	/**
	 * One version of a chapter.
	 *
	 * @throws NoSuchElementException for an unknown entity, document, chapter or version (404)
	 */
	@Transactional(readOnly = true)
	public Version version(int entityId, UUID collectionId, UUID chapterId, long version) {
		Context context = context(entityId, collectionId);
		chapterRow(context, chapterId);
		VersionContentRow row = this.store.version(chapterId, version)
			.orElseThrow(() -> new NoSuchElementException("no version " + version));
		return new Version(row.header().version(), row.header().savedAt(), Author.of(row.header().savedBy()), row.header().title(),
				row.alias(), row.content(), row.header().written(),
				(row.solution() != null) ? new Revision(row.solution().id(), row.solution().name()) : null,
				row.header().openedAt(), row.header().open());
	}

	/**
	 * Writes a new version with the text of an earlier one. Audits {@code documentation.chapter-restored}.
	 *
	 * @throws NoSuchElementException for an unknown entity, document, chapter or version (404)
	 * @throws EntityDocumentationException for a missing version (428), a stale one (412), a
	 *     read-only document or an alias taken since then (409)
	 */
	@Transactional
	public Chapter restore(OeaPrincipal principal, int entityId, UUID collectionId, UUID chapterId, long version,
			String locale, Long expectedVersion) {
		Context context = context(entityId, collectionId);
		lock(context);
		ChapterContentRow current = chapterRow(context, chapterId);
		checkChapterVersion(current.chapter(), expectedVersion);
		requireWritable(context);
		VersionContentRow old = this.store.version(chapterId, version)
			.orElseThrow(() -> new NoSuchElementException("no version " + version));
		String alias = checkAlias(context, old.alias(), chapterId);
		ChapterText text = new ChapterText(old.header().title(), alias, old.content());
		return save(principal, context, current, text, List.of(TITLE, ALIAS, CONTENT), locale,
				"documentation.chapter-restored", version);
	}

	/** Writes the chapter text and its version row, audits the event and answers with the chapter. */
	private Chapter save(OeaPrincipal principal, Context context, ChapterContentRow current, ChapterText text,
			List<String> changed, String locale, String event, Long restoredVersion) {
		long person = person(principal);
		Instant now = this.clock.instant();
		UUID chapterId = current.chapter().id();
		long version = current.chapter().version() + 1;
		this.versions.closeAll(DocumentTextStore.Kind.ENTITY, TARGET, context.document().id(),
				details(context.entity().id(), context.collection().id()), chapterId,
				"documentation.chapter-restored".equals(event) ? DocumentVersions.RESTORE : DocumentVersions.WRITE, now);
		this.store.updateChapter(chapterId, text.title(), text.alias(), text.content(), person, now);
		this.store.insertVersion(chapterId, version, text.title(), text.alias(), text.content(), person, now);
		Map<String, Object> details = details(context.entity().id(), context.collection().id());
		details.put(CHAPTER_ID, chapterId.toString());
		if (restoredVersion != null) {
			details.put("restoredVersion", restoredVersion);
		}
		else {
			details.put("changedFields", changed);
		}
		details.put("version", version);
		audit(event, principal, context.document().id(), details);
		return chapterView(context, chapterRow(context, chapterId), locale);
	}

	/** The checked, stripped title. */
	static String checkTitle(String title) {
		if (title.isBlank()) {
			throw EntityDocumentationException.invalid(TITLE, "A chapter needs a title.");
		}
		if (title.codePointCount(0, title.length()) > 200) {
			throw EntityDocumentationException.invalid(TITLE, "A title has at most 200 characters.");
		}
		return title;
	}

	/** The alias, checked for uniqueness in the document ignoring case; {@code null} for none. */
	private String checkAlias(Context context, String alias, UUID self) {
		if (alias == null) {
			return null;
		}
		checkAliasFormat(alias);
		if (this.store.aliasTaken(context.document().id(), alias, self)) {
			throw EntityDocumentationException.conflict(ALIAS, "Another chapter of the document has this alias.");
		}
		return alias;
	}

	/** The alias has 1 to 60 characters: lower-case letters and digits, separated by single hyphens. */
	static void checkAliasFormat(String alias) {
		if (alias.isEmpty() || alias.length() > 60 || !alias.matches("[a-z0-9]+(-[a-z0-9]+)*")) {
			throw EntityDocumentationException.invalid(ALIAS, "An alias has 1 to 60 lower-case letters, digits and hyphens.");
		}
	}

	private EntityHead entity(int entityId) {
		EntityHead entity = this.store.entity(entityId).orElseThrow(() -> new NoSuchElementException("entity " + entityId));
		if (entity.deleted()) {
			throw new NoSuchElementException("entity " + entityId);
		}
		return entity;
	}

	private Context context(int entityId, UUID collectionId) {
		EntityHead entity = entity(entityId);
		DocumentRow document = this.store.document(entityId, collectionId)
			.orElseThrow(() -> new NoSuchElementException("no document of entity " + entityId));
		CollectionRow collection = this.collections.find(collectionId)
			.orElseThrow(() -> new NoSuchElementException("collection " + collectionId));
		return context(entity, collection, document);
	}

	private Context context(EntityHead entity, CollectionRow collection, DocumentRow document) {
		String reason = readOnlyReason(collection.archivedAt() != null,
				this.collections.assignments(List.of(collection.id())).getOrDefault(collection.id(), List.of()),
				chain(entity.metatypeId()));
		return new Context(entity, collection, document, reason);
	}

	/** The context with the document at the version it has after a structure change. */
	private static Context context(Context context, long documentVersion) {
		DocumentRow document = context.document();
		return new Context(context.entity(), context.collection(),
				new DocumentRow(document.id(), document.entityId(), document.collectionId(), documentVersion),
				context.readOnlyReason());
	}

	/** Locks the document and checks {@code If-Match} against its version; the version read. */
	private long lock(Context context, Long expectedVersion) {
		long version = lock(context);
		if (expectedVersion == null) {
			throw EntityDocumentationException.preconditionRequired("document");
		}
		if (expectedVersion != version) {
			throw EntityDocumentationException.staleVersion("document", version);
		}
		return version;
	}

	private long lock(Context context) {
		return this.store.lock(context.document().id());
	}

	private static void checkChapterVersion(ChapterRow chapter, Long expectedVersion) {
		if (expectedVersion == null) {
			throw EntityDocumentationException.preconditionRequired("chapter");
		}
		if (expectedVersion != chapter.version()) {
			throw EntityDocumentationException.staleVersion("chapter", chapter.version());
		}
	}

	private static void requireWritable(Context context) {
		if (context.readOnly()) {
			throw EntityDocumentationException.conflict(READ_ONLY_REASON,
					"The document is read-only: " + context.readOnlyReason() + ".");
		}
	}

	private ChapterContentRow chapterRow(Context context, UUID chapterId) {
		return this.store.chapter(context.document().id(), chapterId)
			.orElseThrow(() -> new NoSuchElementException("no chapter " + chapterId));
	}

	/** The reason a document is read-only: its collection is archived, or not assigned to the type chain. */
	private static String readOnlyReason(boolean archived, List<MetatypeRef> assignment, List<UUID> chain) {
		if (archived) {
			return ARCHIVED;
		}
		return assignment.stream().anyMatch((metatype) -> chain.contains(metatype.id())) ? null : NOT_ASSIGNED;
	}

	private boolean assigned(UUID collectionId, List<UUID> chain) {
		return this.collections.assignments(List.of(collectionId))
			.getOrDefault(collectionId, List.of())
			.stream()
			.anyMatch((metatype) -> chain.contains(metatype.id()));
	}

	/** The metatype and its base types, nearest first. */
	private List<UUID> chain(UUID metatypeId) {
		Map<UUID, UUID> bases = this.metatypes.bases();
		List<UUID> chain = new ArrayList<>();
		for (UUID type = metatypeId; type != null && !chain.contains(type); type = bases.get(type)) {
			chain.add(type);
		}
		return chain;
	}

	private Document view(Context context, String locale) {
		List<ChapterRow> rows = this.store.chapters(context.document().id());
		List<TemplateRow> templates = this.collections.templates(List.of(context.collection().id()))
			.getOrDefault(context.collection().id(), List.of());
		Map<String, String> labels = labelsOf(context.collection(), templates, locale);
		String base = context.collection().baseLocale();
		Map<UUID, TemplateRow> templateById = new HashMap<>();
		templates.forEach((template) -> templateById.put(template.id(), template));
		List<ChapterNode> chapters = ordered(rows).stream()
			.map((row) -> new ChapterNode(row.id(), row.parentId(), row.position(), row.title(), row.alias(), row.written(),
					row.version(), row.templateId(), prompt(row, templateById, locale, base, labels)))
			.toList();
		List<AvailableTemplate> available = available(context, rows).stream()
			.map((template) -> new AvailableTemplate(template.id(),
					text(locale, base, labels, DocumentCollectionStore.CHAPTER_LABELS, template.id(), TITLE, template.title()),
					text(locale, base, labels, DocumentCollectionStore.CHAPTER_LABELS, template.id(), "prompt", template.prompt())))
			.toList();
		int written = (int) rows.stream().filter(ChapterRow::written).count();
		String name = text(locale, base, labels, DocumentCollectionStore.COLLECTION_LABELS, context.collection().id(), "name",
				context.collection().name());
		return new Document(context.entity().id(), context.collection().id(), name, context.document().version(),
				context.readOnly(), context.readOnlyReason(), new Progress(written, rows.size()), chapters, available,
				this.solutionStore.revisions(context.entity().id(), context.collection().id(), null)
					.stream()
					.map((revision) -> new Revision(revision.solutionId(), revision.name()))
					.toList());
	}

	/** The templates of the collection without a chapter in the document, in template order. */
	private List<TemplateRow> available(Context context, List<ChapterRow> rows) {
		Set<UUID> used = new HashSet<>();
		rows.forEach((row) -> {
			if (row.templateId() != null) {
				used.add(row.templateId());
			}
		});
		return this.collections.templates(List.of(context.collection().id()))
			.getOrDefault(context.collection().id(), List.of())
			.stream()
			.filter((template) -> !used.contains(template.id()))
			.toList();
	}

	private Chapter chapterView(Context context, ChapterContentRow row, String locale) {
		List<TemplateRow> templates = this.collections.templates(List.of(context.collection().id()))
			.getOrDefault(context.collection().id(), List.of());
		Map<String, String> labels = labelsOf(context.collection(), templates, locale);
		Map<UUID, TemplateRow> templateById = new HashMap<>();
		templates.forEach((template) -> templateById.put(template.id(), template));
		ChapterRow chapter = row.chapter();
		return new Chapter(chapter.id(), context.document().version(), chapter.parentId(), chapter.position(),
				chapter.title(), chapter.alias(), row.content(), chapter.written(), chapter.version(), chapter.templateId(),
				prompt(chapter, templateById, locale, context.collection().baseLocale(), labels));
	}

	private static String prompt(ChapterRow chapter, Map<UUID, TemplateRow> templates, String locale, String base,
			Map<String, String> labels) {
		TemplateRow template = (chapter.templateId() != null) ? templates.get(chapter.templateId()) : null;
		return (template != null) ? text(locale, base, labels, DocumentCollectionStore.CHAPTER_LABELS, template.id(), "prompt",
				template.prompt()) : null;
	}

	/** The labels of the collection and its templates in the locale; none for the base locale or no locale. */
	private Map<String, String> labelsOf(CollectionRow collection, List<TemplateRow> templates, String locale) {
		if (locale == null || locale.equals(collection.baseLocale())) {
			return Map.of();
		}
		List<UUID> ids = new ArrayList<>();
		ids.add(collection.id());
		templates.forEach((template) -> ids.add(template.id()));
		return this.collections.labels(ids, locale);
	}

	static String text(String locale, String baseLocale, Map<String, String> labels, String entityType, UUID id,
			String field, String baseText) {
		if (locale == null || locale.equals(baseLocale)) {
			return baseText;
		}
		return labels.getOrDefault(DocumentCollectionStore.labelKey(entityType, id, field), baseText);
	}

	/** The chapters in the order of the tree: the children of a chapter follow it, by position. */
	static List<ChapterRow> ordered(List<ChapterRow> rows) {
		Map<UUID, List<ChapterRow>> children = new HashMap<>();
		for (ChapterRow row : rows) {
			children.computeIfAbsent(row.parentId(), (key) -> new ArrayList<>()).add(row);
		}
		children.values().forEach((list) -> list.sort(Comparator.comparingInt(ChapterRow::position)));
		List<ChapterRow> ordered = new ArrayList<>();
		collect(null, children, ordered);
		return ordered;
	}

	private static void collect(UUID parent, Map<UUID, List<ChapterRow>> children, List<ChapterRow> into) {
		for (ChapterRow row : children.getOrDefault(parent, List.of())) {
			into.add(row);
			collect(row.id(), children, into);
		}
	}

	static Map<UUID, ChapterRow> index(List<ChapterRow> rows) {
		Map<UUID, ChapterRow> byId = new LinkedHashMap<>();
		rows.forEach((row) -> byId.put(row.id(), row));
		return byId;
	}

	/** The IDs of the children of the parent by position, without {@code except}; a modifiable list. */
	static List<UUID> siblings(List<ChapterRow> rows, UUID parentId, UUID except) {
		return new ArrayList<>(rows.stream()
			.filter((row) -> Objects.equals(row.parentId(), parentId) && !row.id().equals(except))
			.sorted(Comparator.comparingInt(ChapterRow::position))
			.map(ChapterRow::id)
			.toList());
	}

	/**
	 * Gives the chapters of the list the positions 0, 1, 2 under the parent, where they differ from
	 * the stored ones; {@code placed} is a chapter whose row was just written and needs no update.
	 */
	private void renumber(UUID parentId, List<UUID> ordered, Map<UUID, ChapterRow> current, UUID placed) {
		for (int i = 0; i < ordered.size(); i++) {
			UUID id = ordered.get(i);
			ChapterRow row = current.get(id);
			if (id.equals(placed)) {
				continue;
			}
			if (row == null || !Objects.equals(row.parentId(), parentId) || row.position() != i) {
				this.store.place(id, parentId, i);
			}
		}
	}

	/** The level of the chapter; the root is level 1. */
	static int depth(UUID chapterId, Map<UUID, ChapterRow> byId) {
		int depth = 0;
		for (UUID id = chapterId; id != null && depth <= MAXIMUM_CHAPTERS; id = byId.get(id).parentId()) {
			depth++;
		}
		return depth;
	}

	static boolean isSelfOrDescendant(UUID candidate, UUID chapterId, Map<UUID, ChapterRow> byId) {
		for (UUID id = candidate; id != null; id = byId.get(id).parentId()) {
			if (id.equals(chapterId)) {
				return true;
			}
		}
		return false;
	}

	/** The levels of the subtree of the chapter, the chapter included: 1 for a chapter without subchapters. */
	static int height(UUID chapterId, List<ChapterRow> rows) {
		int height = 1;
		for (ChapterRow row : rows) {
			if (chapterId.equals(row.parentId())) {
				height = Math.max(height, 1 + height(row.id(), rows));
			}
		}
		return height;
	}

	static Set<UUID> descendants(UUID chapterId, List<ChapterRow> rows) {
		Set<UUID> found = new LinkedHashSet<>();
		for (ChapterRow row : rows) {
			if (chapterId.equals(row.parentId())) {
				found.add(row.id());
				found.addAll(descendants(row.id(), rows));
			}
		}
		return found;
	}

	/** Adds the ID to the details when there is one: the audit details hold no null (a root has no parent). */
	static void present(Map<String, Object> details, String key, UUID id) {
		if (id != null) {
			details.put(key, id.toString());
		}
	}

	private static Map<String, Object> details(int entityId, UUID collectionId) {
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("entityId", entityId);
		details.put("collectionId", collectionId.toString());
		return details;
	}

	private void audit(String eventType, OeaPrincipal principal, UUID documentId, Map<String, Object> details) {
		this.audit.append(new AuditEvent(eventType, AuditEvent.Category.CHANGE, AuditEvent.Severity.INFO,
				AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API, Sessions.actor(principal), TARGET, documentId.toString(),
				details));
	}

	private static long person(OeaPrincipal principal) {
		if (principal.personId() == null) {
			throw new IllegalStateException("documentation is written by persons and service accounts");
		}
		return principal.personId();
	}

}
