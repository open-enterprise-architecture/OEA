package io.oea.app.documentation;

import io.oea.app.documentation.EntityDocumentation.AvailableTemplate;
import io.oea.app.documentation.EntityDocumentation.ChapterNode;
import io.oea.app.documentation.EntityDocumentation.Offered;
import io.oea.app.documentation.EntityDocumentation.Progress;
import io.oea.app.documentation.EntityDocumentation.Revision;
import io.oea.app.entitydetails.EntityCursors;
import io.oea.app.entitydetails.EntityViewException;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.Sessions;
import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import io.oea.core.documentation.DocumentTextStore;
import io.oea.core.documentation.EntityDocumentStore.DocumentSummaryRow;
import io.oea.core.documentation.EntityDocumentStore.EntityHead;
import io.oea.core.documentation.EntityDocumentStore.VersionContentRow;
import io.oea.core.documentation.EntityDocumentStore.VersionRow;
import io.oea.core.documentation.EntityDocumentStore;
import io.oea.core.documentation.SolutionDocumentStore.Candidate;
import io.oea.core.documentation.SolutionDocumentStore.Chapter;
import io.oea.core.documentation.SolutionDocumentStore.ChapterText;
import io.oea.core.documentation.SolutionDocumentStore.DocumentRow;
import io.oea.core.documentation.SolutionDocumentStore.NewDelta;
import io.oea.core.documentation.SolutionDocumentStore.Removed;
import io.oea.core.documentation.SolutionDocumentStore.RepositoryChapter;
import io.oea.core.documentation.SolutionDocumentStore.SolutionRow;
import io.oea.core.documentation.SolutionDocumentStore.SummaryRow;
import io.oea.core.documentation.SolutionDocumentStore;
import io.oea.core.metamodel.DocumentCollectionStore.CollectionRow;
import io.oea.core.metamodel.DocumentCollectionStore.MetatypeRef;
import io.oea.core.metamodel.DocumentCollectionStore.TemplateRow;
import io.oea.core.metamodel.DocumentCollectionStore;
import io.oea.core.metamodel.MetatypeStore;
import io.oea.core.solution.PlateauContentStore;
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
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The documentation of an entity within a solution in project mode (design D1 to D3, D7 of
 * us-071-solution-documentation; US-071, US-158, REQ-206): the solution documents copied from the
 * repository or seeded from the templates, the editing of their chapters under the rules and limits of
 * the repository documentation, the discarding, the read-only cases, the warnings between solutions and
 * the resolution of the documentation conflicts. Writes lock the solution row {@code FOR SHARE}, so a
 * go-live (which locks it {@code FOR UPDATE}) and a write exclude each other, and the row of the
 * document. The permissions are checked from the contract.
 */
@Service
public class SolutionDocumentation implements SharedChapters {

	private static final String TARGET = "solution-document";

	private static final String TITLE = "title";

	private static final String ALIAS = "alias";

	private static final String CONTENT = "content";

	private static final String PARENT_ID = "parentId";

	private static final String POSITION = "position";

	private static final String CHAPTER_ID = "chapterId";

	private static final String RESOLUTION = "resolution";

	private static final String REPOSITORY_VERSION = "repositoryVersion";

	private static final String READ_ONLY_REASON = "readOnlyReason";

	private static final String COMPLETED = "solution-completed";

	private static final String NOT_IN_BASELINE = "not-in-baseline";

	private static final String SOURCE_DOCUMENT_ID = "sourceDocumentId";

	private static final String STATE_TOKEN = "stateToken";

	private static final String RETIRING = "retiring";

	private static final Set<String> FINISHED = Set.of("implemented", "archived");

	private final SolutionDocumentStore store;

	private final EntityDocumentStore repository;

	private final DocumentCollectionStore collections;

	private final MetatypeStore metatypes;

	private final PlateauContentStore plateauContent;

	private final SolutionDocumentMerge merge;

	private final SolutionDocumentSources sources;

	private final AuditWriter audit;

	private final Clock clock;

	private final DocumentVersions versions;

	private final ApplicationEventPublisher events;

	SolutionDocumentation(SolutionDocumentStore store, EntityDocumentStore repository, DocumentCollectionStore collections,
			MetatypeStore metatypes, PlateauContentStore plateauContent, SolutionDocumentMerge merge,
			SolutionDocumentSources sources, AuditWriter audit, Clock clock, DocumentVersions versions,
			ApplicationEventPublisher events) {
		this.events = events;
		this.versions = versions;
		this.store = store;
		this.repository = repository;
		this.collections = collections;
		this.metatypes = metatypes;
		this.plateauContent = plateauContent;
		this.merge = merge;
		this.sources = sources;
		this.audit = audit;
		this.clock = clock;
	}


	/** Tells the sessions of the document that its chapters changed; delivered after the commit. */
	private void changed(OeaPrincipal principal, Ref ref, long documentVersion, List<UUID> deleted) {
		if (principal.personId() != null) {
			this.events.publishEvent(new ChapterStructureChanged(ref, documentVersion, principal.personId(),
					principal.displayName(), deleted));
		}
	}

	// ------------------------------------------------------------------ the session of the document (US-178)

	@Override
	public DocumentTextStore.Kind kind() {
		return DocumentTextStore.Kind.SOLUTION;
	}

	@Override
	@Transactional(readOnly = true)
	public boolean exists(Ref ref) {
		try {
			context(solution(ref.solutionId()), document(ref.solutionId(), ref.documentId()));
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
			Context context = context(solution(ref.solutionId()), document(ref.solutionId(), ref.documentId()));
			Chapter row = this.store.chapter(context.document().id(), chapterId).orElse(null);
			boolean finished = !isOpen(context.solution());
			boolean writable = !context.readOnly() && !finished;
			String reason = writable ? null : (finished ? "went-live" : context.reason());
			return (row == null) ? Optional.empty() : Optional.of(new Head(row.version(), row.title(),
					row.alias(), row.content(), writable, reason));
		}
		catch (NoSuchElementException ex) {
			return Optional.empty();
		}
	}

	@Override
	@Transactional
	public Saved save(Ref ref, UUID chapterId, long personId, String content, long baseVersion,
			DocumentVersions.Windows windows) {
		Context context;
		Chapter current;
		try {
			context = writeContext(ref.solutionId(), ref.documentId());
			lock(context);
			current = chapterRow(context, chapterId);
		}
		catch (NoSuchElementException ex) {
			return new Saved(Outcome.GONE, 0);
		}
		if (context.readOnly() || !isOpen(context.solution())) {
			return new Saved(Outcome.READ_ONLY, current.version());
		}
		if (current.version() != baseVersion) {
			return new Saved(Outcome.STALE, current.version());
		}
		if (content.equals(current.content())) {
			return new Saved(Outcome.UNCHANGED, current.version());
		}
		Instant now = this.clock.instant();
		long version = current.version() + 1;
		boolean differs = !current.hasBase() || differsFromBase(current.baseTitle(), current.baseAlias(),
				current.baseContent(), current.title(), current.alias(), content);
		this.store.updateChapter(chapterId, current.title(), current.alias(), content, differs, personId, now);
		this.versions.save(DocumentTextStore.Kind.SOLUTION, TARGET, context.document().id(),
				details(context), chapterId, personId, version, current.title(), current.alias(), content,
				List.of(CONTENT), now, windows);
		return new Saved(Outcome.SAVED, version, current.content().isBlank() != content.isBlank() || differs != current.changed());
	}

	@Override
	@Transactional
	public void closeVersion(Ref ref, UUID chapterId, long personId, String reason) {
		try {
			Context context = context(solution(ref.solutionId()), document(ref.solutionId(), ref.documentId()));
			this.versions.close(DocumentTextStore.Kind.SOLUTION, TARGET, context.document().id(),
					details(context), chapterId, personId, reason, this.clock.instant());
		}
		catch (NoSuchElementException ex) {
			// the document is gone, and its versions with it
		}
	}

	@Override
	@Transactional
	public Renamed rename(Ref ref, UUID chapterId, long personId, String title, String alias,
			DocumentVersions.Windows windows) {
		Context context = writeContext(ref.solutionId(), ref.documentId());
		lock(context);
		Chapter current = chapterRow(context, chapterId);
		requireWritable(context);
		String checkedTitle = EntityDocumentation.checkTitle((title != null) ? title.strip() : "");
		String checkedAlias = checkAlias(context, alias, chapterId);
		List<String> changed = new ArrayList<>();
		if (!checkedTitle.equals(current.title())) {
			changed.add(TITLE);
		}
		if (!Objects.equals(checkedAlias, current.alias())) {
			changed.add(ALIAS);
		}
		if (changed.isEmpty()) {
			return new Renamed(current.version(),
					new Head(current.version(), current.title(), current.alias(), current.content(), true, null));
		}
		Instant now = this.clock.instant();
		long version = current.version() + 1;
		boolean differs = !current.hasBase() || differsFromBase(current.baseTitle(), current.baseAlias(),
				current.baseContent(), checkedTitle, checkedAlias, current.content());
		this.store.updateChapter(chapterId, checkedTitle, checkedAlias, current.content(), differs, personId, now);
		this.versions.save(DocumentTextStore.Kind.SOLUTION, TARGET, context.document().id(),
				details(context), chapterId, personId, version, checkedTitle, checkedAlias, current.content(), changed, now,
				windows);
		return new Renamed(current.version(), new Head(version, checkedTitle, checkedAlias, current.content(), true, null));
	}

	private static boolean isOpen(SolutionRow solution) {
		try {
			requireOpen(solution);
			return true;
		}
		catch (EntityDocumentationException ex) {
			return false;
		}
	}

	/** The entity or delta {@code new} a document belongs to. */
	public record Subject(Integer entityId, UUID deltaId, String name) {
	}

	/** A solution document in the area "Documentation". */
	public record Summary(UUID documentId, Subject subject, UUID collectionId, String collectionName, int changedChapters,
			int conflictCount, List<Revision> warnings, boolean readOnly, String readOnlyReason, boolean orphaned,
			int sourceChangeCount) {
	}

	/** A document of a predecessor-plateau solution that a start can copy. */
	public record SourceInfo(UUID solutionId, String solutionName, UUID documentId, Instant lastChangedAt,
			int changedChapters) {

		static SourceInfo of(Candidate candidate) {
			return new SourceInfo(candidate.solutionId(), candidate.solutionName(), candidate.documentId(),
					candidate.lastChangedAt(), candidate.changedChapters());
		}

	}

	/** What the source solution changed in the copied document since the copy. */
	public record SourceChanges(Revision solution, List<String> chapters) {
	}

	/** A collection offered for a new solution document with its sources. */
	public record SolutionOffered(UUID collectionId, String name, int templateCount, List<SourceInfo> sources) {
	}

	/** One page of solution documents; {@code nextCursor} is {@code null} on the last page. */
	public record SummaryPage(List<Summary> items, int page, int pageSize, long totalElements, int totalPages,
			String nextCursor) {
	}

	/** A document of a subject in the state of a solution; the origin is {@code solution} or {@code repository}. */
	public record ListItem(String origin, UUID documentId, UUID collectionId, String collectionName, Progress progress,
			int changedChapters, boolean readOnly, String readOnlyReason, List<SourceInfo> sources) {
	}

	/** The documents of one subject and the collections offered for a new solution document. */
	public record SubjectDocuments(Integer entityId, UUID deltaId, boolean readOnly, String readOnlyReason,
			List<ListItem> documents, List<SolutionOffered> offered) {
	}

	/** A chapter in the flat list of a solution document. */
	public record SolutionChapterNode(ChapterNode node, boolean changed, boolean moved, UUID baseChapterId,
			UUID referenceId) {
	}

	/** A solution document with its chapters in the order of the tree. */
	public record Document(UUID id, UUID solutionId, Subject subject, UUID collectionId, String collectionName,
			long version, boolean readOnly, String readOnlyReason, Progress progress, int changedChapters,
			List<SolutionChapterNode> chapters, List<AvailableTemplate> availableTemplates, List<Revision> warnings,
			boolean orphaned, SourceChanges sourceChanges) {
	}

	/** A chapter of a solution document with its content. */
	public record SolutionChapter(EntityDocumentation.Chapter chapter, boolean changed, boolean moved, UUID baseChapterId,
			UUID referenceId) {
	}

	/**
	 * The resolution of a conflict: {@code merged}, {@code keep}, {@code drop}, {@code keep-deletion} or
	 * {@code withdraw-deletion}; the repository version and the text only where the kind needs them.
	 */
	public record Resolution(String kind, Long repositoryVersion, String stateToken, String title, String alias,
			String content) {
	}

	/** The state a request is checked against. */
	private record Context(SolutionRow solution, DocumentRow document, CollectionRow collection, UUID metatypeId,
			String subjectName, String reason, boolean orphaned) {

		boolean readOnly() {
			return this.reason != null;
		}

		Subject subject() {
			return new Subject(this.document.entityId(), this.document.deltaId(), this.subjectName);
		}

	}

	/** The subject of a request: an entity, or a delta {@code new} of the solution. */
	private record Target(Integer entityId, UUID deltaId, String name, UUID metatypeId) {
	}

	// reads

	/**
	 * The solution documents, by the name of the subject and the collection, in pages.
	 *
	 * @throws NoSuchElementException for an unknown solution (404)
	 * @throws EntityViewException naming {@code cursor} for a cursor of another query (400)
	 */
	@Transactional(readOnly = true)
	public SummaryPage list(UUID solutionId, int page, int pageSize, String cursor) {
		SolutionRow solution = solution(solutionId);
		String fingerprint = EntityCursors
			.fingerprint(List.of("solution-documents", solutionId.toString(), Integer.toString(pageSize)));
		EntityCursors.position(cursor, fingerprint, page);
		long total = this.store.count(solutionId);
		List<Summary> items = this.store.page(solutionId, (long) page * pageSize, pageSize)
			.stream()
			.map((row) -> summary(solution, row))
			.toList();
		String next = (!items.isEmpty() && (long) (page + 1) * pageSize < total)
				? EntityCursors.encode(fingerprint, page + 1, new EntityCursors.Position("", Integer.toString(page + 1)))
				: null;
		int pages = (int) ((total + pageSize - 1) / pageSize);
		return new SummaryPage(items, page, pageSize, total, pages, next);
	}

	/**
	 * The documents of the subject in the state of the solution and the offered collections.
	 *
	 * @throws NoSuchElementException for an unknown solution, a deleted or unknown entity or a delta that is no delta
	 *     {@code new} of the solution (404)
	 * @throws EntityDocumentationException {@code INVALID} naming {@code entityId} for none or both subjects (422)
	 */
	@Transactional(readOnly = true)
	public SubjectDocuments subjectDocuments(UUID solutionId, Integer entityId, UUID deltaId, String locale) {
		SolutionRow solution = solution(solutionId);
		Target target = target(solution, entityId, deltaId);
		String reason = subjectReason(solution, target);
		List<UUID> chain = chain(target.metatypeId());
		List<SummaryRow> own = this.store.documentsOf(solutionId, target.entityId(), target.deltaId());
		Set<UUID> documented = new HashSet<>();
		List<DocumentSummaryRow> repositoryRows = (target.entityId() != null) ? this.repository.documents(target.entityId())
				: List.of();
		own.forEach((row) -> documented.add(row.document().collectionId()));
		repositoryRows.forEach((row) -> documented.add(row.collectionId()));
		List<CollectionRow> offeredRows = this.collections.listOfferedFor(chain)
			.stream()
			.filter((row) -> !documented.contains(row.id()))
			.toList();
		List<UUID> ids = new ArrayList<>(documented);
		offeredRows.forEach((row) -> ids.add(row.id()));
		Map<UUID, List<MetatypeRef>> assignments = this.collections.assignments(ids);
		Map<String, String> labels = (locale != null && !ids.isEmpty()) ? this.collections.labels(ids, locale) : Map.of();
		Map<UUID, List<TemplateRow>> templates = this.collections.templates(offeredRows.stream().map(CollectionRow::id).toList());
		List<ListItem> items = new ArrayList<>();
		for (SummaryRow row : own) {
			String collectionReason = (reason != null) ? reason
					: collectionReason(row.archived(), assignments.getOrDefault(row.document().collectionId(), List.of()), chain);
			items.add(new ListItem("solution", row.document().id(),
					row.document().collectionId(), EntityDocumentation.text(locale, row.baseLocale(), labels,
							DocumentCollectionStore.COLLECTION_LABELS, row.document().collectionId(), "name", row.collectionName()),
					new Progress(row.written(), row.total()), row.changed(), collectionReason != null, collectionReason,
					List.of()));
		}
		for (DocumentSummaryRow row : repositoryRows) {
			if (own.stream().noneMatch((candidate) -> candidate.document().collectionId().equals(row.collectionId()))) {
				items.add(new ListItem("repository", null, row.collectionId(),
						EntityDocumentation.text(locale, row.baseLocale(), labels, DocumentCollectionStore.COLLECTION_LABELS,
								row.collectionId(), "name", row.collectionName()),
						new Progress(row.written(), row.total()), 0, true, reason,
						sourcesOf(solution, target, row.collectionId())));
			}
		}
		items.sort(Comparator.comparing(ListItem::collectionName, String.CASE_INSENSITIVE_ORDER)
			.thenComparing(ListItem::collectionId));
		List<SolutionOffered> offered = (reason != null) ? List.of()
				: offeredRows.stream()
					.map((row) -> new SolutionOffered(row.id(), EntityDocumentation.text(locale, row.baseLocale(), labels,
							DocumentCollectionStore.COLLECTION_LABELS, row.id(), "name", row.name()),
							templates.getOrDefault(row.id(), List.of()).size(), sourcesOf(solution, target, row.id())))
					.sorted(Comparator.comparing(SolutionOffered::name, String.CASE_INSENSITIVE_ORDER)
						.thenComparing(SolutionOffered::collectionId))
					.toList();
		return new SubjectDocuments(target.entityId(), target.deltaId(), reason != null, reason, items, offered);
	}

	private List<SourceInfo> sourcesOf(SolutionRow solution, Target target, UUID collectionId) {
		return this.sources
			.candidates(solution.id(), solution.toPlateauId(), target.entityId(), target.deltaId(), collectionId)
			.stream()
			.map(SourceInfo::of)
			.toList();
	}

	/**
	 * A solution document with its chapters.
	 *
	 * @throws NoSuchElementException for an unknown solution or document (404)
	 */
	@Transactional(readOnly = true)
	public Document get(UUID solutionId, UUID documentId, String locale) {
		return view(context(solution(solutionId), document(solutionId, documentId)), locale);
	}

	/**
	 * One chapter with its content.
	 *
	 * @throws NoSuchElementException for an unknown solution, document or chapter (404)
	 */
	@Transactional(readOnly = true)
	public SolutionChapter chapter(UUID solutionId, UUID documentId, UUID chapterId, String locale) {
		Context context = context(solution(solutionId), document(solutionId, documentId));
		return chapterView(context, chapterRow(context, chapterId), locale);
	}

	// writes

	/**
	 * Starts the solution document of the subject in the collection: a copy of the repository document with all
	 * chapters (version 1 each), or the templates as root chapters. Audits {@code documentation.document-started}.
	 *
	 * @throws NoSuchElementException for an unknown solution, a deleted or unknown entity or a delta that is no delta
	 *     {@code new} of the solution (404)
	 * @throws EntityDocumentationException {@code SOLUTION_COMPLETED} for an {@code implemented} or {@code archived} solution (409)
	 * @throws EntityDocumentationException {@code CONFLICT} for an existing document or a read-only subject (409), and
	 *     {@code INVALID} naming {@code entityId} for none or both subjects, or {@code collectionId} for an unknown,
	 *     archived or not offered collection (422)
	 */
	@Transactional
	public Document start(OeaPrincipal principal, UUID solutionId, Integer entityId, UUID deltaId, UUID collectionId,
			UUID sourceDocumentId, String locale) {
		SolutionRow solution = this.store.lockSolution(solutionId)
			.orElseThrow(() -> new NoSuchElementException("solution " + solutionId));
		Target target = target(solution, entityId, deltaId);
		requireOpen(solution);
		String reason = subjectReason(solution, target);
		if (reason != null) {
			throw EntityDocumentationException.conflict(READ_ONLY_REASON, "The subject is read-only in the solution: " + reason + ".");
		}
		if (this.store.documentOf(solutionId, target.entityId(), target.deltaId(), collectionId).isPresent()) {
			throw EntityDocumentationException.conflict("collectionId",
					"The subject has a solution document in this collection already.");
		}
		CollectionRow collection = this.collections.find(collectionId).orElse(null);
		if (collection == null || collection.archivedAt() != null
				|| !assigned(collectionId, chain(target.metatypeId()))) {
			throw EntityDocumentationException.invalid("collectionId",
					"The collection is unknown, archived or not offered for the subject.");
		}
		List<Candidate> candidates = this.sources.candidates(solutionId, solution.toPlateauId(), target.entityId(),
				target.deltaId(), collectionId);
		Candidate chosen = null;
		if (sourceDocumentId != null) {
			chosen = candidates.stream()
				.filter((candidate) -> candidate.documentId().equals(sourceDocumentId))
				.findFirst()
				.orElseThrow(() -> EntityDocumentationException.invalid(SOURCE_DOCUMENT_ID,
						"The source is no solution document of the predecessor plateau that can be copied."));
		}
		else if (candidates.size() > 1) {
			throw EntityDocumentationException.invalid(SOURCE_DOCUMENT_ID,
					"Several solutions of the predecessor plateau have this document; choose the one to copy.");
		}
		else if (candidates.size() == 1) {
			chosen = candidates.get(0);
		}
		DocumentRow sourceSolutionDocument = null;
		if (chosen != null) {
			if (!this.store.shareLock(chosen.documentId())) {
				throw EntityDocumentationException.invalid(SOURCE_DOCUMENT_ID, "The source document no longer exists.");
			}
			sourceSolutionDocument = this.store.documentById(chosen.documentId()).orElseThrow();
		}
		long person = person(principal);
		Instant now = this.clock.instant();
		UUID documentId = UUID.randomUUID();
		SolutionDocumentStore.RepositoryDocument source = (chosen == null && target.entityId() != null)
				? this.store.repositoryDocument(target.entityId(), collectionId, "FOR SHARE").orElse(null) : null;
		String sourceKind = (chosen != null) ? "solution" : (source != null) ? "repository" : "templates";
		UUID baseDocumentId = (chosen != null) ? sourceSolutionDocument.baseDocumentId()
				: (source != null) ? source.id() : null;
		this.store.insertDocument(documentId, solutionId, collectionId, target.entityId(), target.deltaId(), baseDocumentId,
				sourceKind, (chosen != null) ? chosen.documentId() : null, (target.deltaId() != null) ? target.name() : null,
				(target.deltaId() != null) ? target.metatypeId() : null, person, now);
		this.store.lock(documentId);
		int chapters;
		if (chosen != null) {
			chapters = copyFromSolution(sourceSolutionDocument, documentId, person, now);
		}
		else if (source != null) {
			chapters = copy(source, documentId, person, now);
		}
		else {
			chapters = seed(collection, documentId, locale, person, now);
		}
		Map<String, Object> details = details(solutionId, target.entityId(), target.deltaId(), collectionId);
		details.put("chapterCount", chapters);
		details.put("copied", chosen != null || source != null);
		details.put("sourceKind", sourceKind);
		if (chosen != null) {
			details.put("sourceSolutionId", chosen.solutionId().toString());
			details.put(SOURCE_DOCUMENT_ID, chosen.documentId().toString());
		}
		details.put("locale", (locale != null) ? locale : collection.baseLocale());
		audit("documentation.document-started", principal, documentId, details);
		DocumentRow row = this.store.document(solutionId, documentId).orElseThrow();
		return view(context(solution, row), locale);
	}

	/**
	 * Discards the solution document with its chapters, versions and removed chapters. Audits
	 * {@code documentation.document-discarded}.
	 *
	 * @throws NoSuchElementException for an unknown solution or document (404)
	 * @throws EntityDocumentationException {@code SOLUTION_COMPLETED} for an {@code implemented} or {@code archived} solution (409)
	 * @throws EntityDocumentationException for a missing version (428) or a stale one (412)
	 */
	@Transactional
	public void discard(OeaPrincipal principal, UUID solutionId, UUID documentId, Long expectedVersion) {
		SolutionRow solution = lockSolution(solutionId);
		DocumentRow document = document(solutionId, documentId);
		long version = this.store.lock(documentId);
		requireOpen(solution);
		checkDocumentVersion(version, expectedVersion);
		int chapters = this.store.chapters(documentId, false).size();
		this.store.deleteDocument(documentId);
		Map<String, Object> details = details(solutionId, document.entityId(), document.deltaId(), document.collectionId());
		details.put("chapterCount", chapters);
		audit("documentation.document-discarded", principal, documentId, details);
	}

	/**
	 * Assigns an orphaned solution document to another entity or delta {@code new} in the content of the solution
	 * (design D9 of us-071-plateau-documentation): the chapters, the base and origin texts, the removed chapters and
	 * the source stay. Audits {@code documentation.document-reassigned}.
	 *
	 * @throws NoSuchElementException for an unknown solution or document, or an unknown or deleted entity, an entity
	 *     outside the content or a delta that is no delta {@code new} of the solution or of its layers (404)
	 * @throws EntityDocumentationException {@code SOLUTION_COMPLETED} for an {@code implemented} or {@code archived}
	 *     solution (409), {@code CONFLICT} naming {@code orphaned} for a document with a subject and {@code collectionId}
	 *     for a subject with a document of the collection (409), {@code INVALID} naming {@code entityId} for none or
	 *     both subjects, or for a retiring subject or one the collection is not offered for (422), a missing version
	 *     (428) or a stale one (412)
	 */
	@Transactional
	public Document reassign(OeaPrincipal principal, UUID solutionId, UUID documentId, Integer entityId, UUID deltaId,
			String locale, Long expectedVersion) {
		SolutionRow solution = lockSolution(solutionId);
		DocumentRow document = document(solutionId, documentId);
		long version = this.store.lock(documentId);
		requireOpen(solution);
		checkDocumentVersion(version, expectedVersion);
		Context context = context(solution, document);
		if (!context.orphaned()) {
			throw EntityDocumentationException.conflict("orphaned", "The document has a subject in the baseline.");
		}
		Target target = target(solution, entityId, deltaId);
		String field = (entityId != null) ? "entityId" : "deltaId";
		if (subjectReason(solution, target) != null) {
			throw EntityDocumentationException.invalid(field, "The subject is read-only in the solution.");
		}
		CollectionRow collection = context.collection();
		if (collection.archivedAt() != null || !assigned(collection.id(), chain(target.metatypeId()))) {
			throw EntityDocumentationException.invalid(field, "The collection is not offered for the subject.");
		}
		if (this.store.documentOf(solutionId, target.entityId(), target.deltaId(), collection.id()).isPresent()) {
			throw EntityDocumentationException.conflict("collectionId",
					"The subject has a solution document in this collection already.");
		}
		this.store.reassign(documentId, target.entityId(), target.deltaId(), (target.deltaId() != null) ? target.name() : null,
				(target.deltaId() != null) ? target.metatypeId() : null);
		Map<String, Object> details = details(solutionId, target.entityId(), target.deltaId(), collection.id());
		details.put("subjectName", (document.subjectName() != null) ? document.subjectName() : "");
		if (context.metatypeId() != null) {
			// names the metatype of the old subject: the audit writer leaves the name of a modeled person out (D7 of us-182)
			details.put("metatypeId", context.metatypeId().toString());
		}
		audit("documentation.document-reassigned", principal, documentId, details);
		DocumentRow row = this.store.document(solutionId, documentId).orElseThrow();
		return view(context(solution, row), locale);
	}

	/**
	 * Creates a chapter under a parent at a position. Audits {@code documentation.chapter-created}.
	 *
	 * @throws EntityDocumentationException for a missing version (428), a stale one (412), a read-only document or
	 *     a taken alias (409) or a value a rule refuses ({@code INVALID}, 422)
	 */
	@Transactional
	public Document create(OeaPrincipal principal, UUID solutionId, UUID documentId, EntityDocumentation.NewChapter write,
			String locale, Long expectedVersion) {
		Context context = writeContext(solutionId, documentId);
		long documentVersion = lock(context, expectedVersion);
		requireWritable(context);
		List<Chapter> all = this.store.chapters(documentId, false);
		List<EntityDocumentStore.ChapterRow> chapters = rows(all);
		if (chapters.size() >= EntityDocumentation.MAXIMUM_CHAPTERS) {
			throw EntityDocumentationException.invalid("chapters",
					"A document has at most " + EntityDocumentation.MAXIMUM_CHAPTERS + " chapters.");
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
			title = EntityDocumentation.text(locale, context.collection().baseLocale(), labels,
					DocumentCollectionStore.CHAPTER_LABELS, template.id(), TITLE, template.title());
		}
		else {
			title = "";
		}
		title = EntityDocumentation.checkTitle(title);
		String alias = checkAlias(context, write.alias(), null);
		Map<UUID, EntityDocumentStore.ChapterRow> byId = EntityDocumentation.index(chapters);
		UUID parentId = write.parentId();
		int parentDepth = 0;
		if (parentId != null) {
			if (!byId.containsKey(parentId)) {
				throw EntityDocumentationException.invalid(PARENT_ID, "The parent is no chapter of this document.");
			}
			parentDepth = EntityDocumentation.depth(parentId, byId);
		}
		if (parentDepth + 1 > EntityDocumentation.MAXIMUM_DEPTH) {
			throw EntityDocumentationException.invalid(PARENT_ID,
					"Maximum depth (" + EntityDocumentation.MAXIMUM_DEPTH + ") reached.");
		}
		List<UUID> siblings = EntityDocumentation.siblings(chapters, parentId, null);
		int position = (write.position() != null) ? write.position() : siblings.size();
		if (position > siblings.size()) {
			throw EntityDocumentationException.invalid(POSITION,
					"The position is at most the number of siblings (" + siblings.size() + ").");
		}
		long person = person(principal);
		Instant now = this.clock.instant();
		UUID id = UUID.randomUUID();
		this.store.insertChapter(id, documentId, parentId, (template != null) ? template.id() : null, title, alias, "",
				position, person, now, null, null, null, null, null, true, id);
		this.store.insertVersion(id, 1, title, alias, "", person, now);
		siblings.add(position, id);
		renumber(parentId, siblings, byId, id, null);
		this.store.touchDocument(documentId);
		Map<String, Object> details = details(context);
		details.put(CHAPTER_ID, id.toString());
		details.put(TITLE, title);
		EntityDocumentation.present(details, PARENT_ID, parentId);
		EntityDocumentation.present(details, "templateId", (template != null) ? template.id() : null);
		audit("documentation.chapter-created", principal, documentId, details);
		changed(principal, Ref.solution(context.solution().id(), context.document().id()), documentVersion + 1, List.of());
		return view(context(context, documentVersion + 1), locale);
	}

	/**
	 * Writes the title, alias and content of a chapter. A save that changes nothing keeps the version and audits
	 * nothing; otherwise it writes a version and audits {@code documentation.chapter-updated}.
	 */
	@Transactional
	public SolutionChapter update(OeaPrincipal principal, UUID solutionId, UUID documentId, UUID chapterId,
			EntityDocumentation.ChapterText write, String locale, Long expectedVersion) {
		Context context = writeContext(solutionId, documentId);
		lock(context);
		Chapter current = chapterRow(context, chapterId);
		checkChapterVersion(current, expectedVersion);
		requireWritable(context);
		String title = EntityDocumentation.checkTitle((write.title() != null) ? write.title().strip() : "");
		String alias = checkAlias(context, write.alias(), chapterId);
		String content = (write.content() != null) ? write.content() : "";
		List<String> changed = new ArrayList<>();
		if (!title.equals(current.title())) {
			changed.add(TITLE);
		}
		if (!Objects.equals(alias, current.alias())) {
			changed.add(ALIAS);
		}
		if (!content.equals(current.content())) {
			changed.add(CONTENT);
		}
		if (changed.isEmpty()) {
			return chapterView(context, current, locale);
		}
		return save(principal, context, current, new EntityDocumentation.ChapterText(title, alias, content), changed, locale,
				"documentation.chapter-updated", null);
	}

	/**
	 * Moves a chapter under another chapter or to the root, at a position among the new siblings; the chapter is
	 * marked {@code moved}. Audits {@code documentation.chapter-moved}; a move to the place the chapter has changes
	 * nothing.
	 */
	@Transactional
	public Document move(OeaPrincipal principal, UUID solutionId, UUID documentId, UUID chapterId, UUID parentId,
			int position, String locale, Long expectedVersion) {
		Context context = writeContext(solutionId, documentId);
		long documentVersion = lock(context, expectedVersion);
		EntityDocumentStore.ChapterRow chapter = chapterRow(context, chapterId).row();
		requireWritable(context);
		List<EntityDocumentStore.ChapterRow> chapters = rows(this.store.chapters(documentId, false));
		Map<UUID, EntityDocumentStore.ChapterRow> byId = EntityDocumentation.index(chapters);
		int parentDepth = 0;
		if (parentId != null) {
			if (!byId.containsKey(parentId)) {
				throw EntityDocumentationException.invalid(PARENT_ID, "The parent is no chapter of this document.");
			}
			if (EntityDocumentation.isSelfOrDescendant(parentId, chapterId, byId)) {
				throw EntityDocumentationException.invalid(PARENT_ID, "A chapter cannot be moved under itself or a subchapter.");
			}
			parentDepth = EntityDocumentation.depth(parentId, byId);
		}
		if (parentDepth + EntityDocumentation.height(chapterId, chapters) > EntityDocumentation.MAXIMUM_DEPTH) {
			throw EntityDocumentationException.invalid(PARENT_ID,
					"Maximum depth (" + EntityDocumentation.MAXIMUM_DEPTH + ") reached.");
		}
		List<UUID> target = EntityDocumentation.siblings(chapters, parentId, chapterId);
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
			renumber(oldParent, EntityDocumentation.siblings(chapters, oldParent, chapterId), byId, null, null);
		}
		target.add(position, chapterId);
		renumber(parentId, target, byId, null, chapterId);
		this.store.touchDocument(documentId);
		Map<String, Object> details = details(context);
		details.put(CHAPTER_ID, chapterId.toString());
		EntityDocumentation.present(details, "oldParentId", oldParent);
		details.put("oldPosition", oldPosition);
		EntityDocumentation.present(details, "newParentId", parentId);
		details.put("newPosition", position);
		audit("documentation.chapter-moved", principal, documentId, details);
		changed(principal, Ref.solution(context.solution().id(), context.document().id()), documentVersion + 1, List.of());
		return view(context(context, documentVersion + 1), locale);
	}

	/**
	 * Deletes a chapter with its subchapters and versions and closes the gap among its siblings; the copied chapters
	 * are recorded as removed. Audits {@code documentation.chapter-deleted} with the number of deleted subchapters.
	 */
	@Transactional
	public Document delete(OeaPrincipal principal, UUID solutionId, UUID documentId, UUID chapterId, String locale,
			Long expectedVersion) {
		Context context = writeContext(solutionId, documentId);
		long documentVersion = lock(context, expectedVersion);
		Chapter chapter = chapterRow(context, chapterId);
		requireWritable(context);
		List<UUID> removed = new ArrayList<>();
		removed.add(chapterId);
		removed.addAll(EntityDocumentation.descendants(chapterId, rows(this.store.chapters(documentId, false))));
		int subchapters = remove(context, chapter);
		Map<String, Object> details = details(context);
		details.put(CHAPTER_ID, chapterId.toString());
		details.put(TITLE, chapter.title());
		details.put("deletedSubchapters", subchapters);
		audit("documentation.chapter-deleted", principal, documentId, details);
		changed(principal, Ref.solution(context.solution().id(), context.document().id()), documentVersion + 1, removed);
		return view(context(context, documentVersion + 1), locale);
	}

	/**
	 * One page of the versions of a chapter, newest first.
	 *
	 * @throws NoSuchElementException for an unknown solution, document or chapter (404)
	 */
	@Transactional(readOnly = true)
	public EntityDocumentation.VersionPage versions(UUID solutionId, UUID documentId, UUID chapterId, int page,
			int pageSize, String cursor) {
		Context context = context(solution(solutionId), document(solutionId, documentId));
		chapterRow(context, chapterId);
		String fingerprint = EntityCursors.fingerprint(List.of("solution-chapter-versions", documentId.toString(),
				chapterId.toString(), Integer.toString(pageSize)));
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
		return new EntityDocumentation.VersionPage(rows.stream()
			.map((row) -> new EntityDocumentation.VersionSummary(row.version(), row.savedAt(),
					EntityDocumentation.Author.of(row.savedBy()), row.title(), row.written(), row.openedAt(), row.open()))
			.toList(), page, pageSize, total, pages, next);
	}

	/**
	 * One version of a chapter.
	 *
	 * @throws NoSuchElementException for an unknown solution, document, chapter or version (404)
	 */
	@Transactional(readOnly = true)
	public EntityDocumentation.Version version(UUID solutionId, UUID documentId, UUID chapterId, long version) {
		Context context = context(solution(solutionId), document(solutionId, documentId));
		chapterRow(context, chapterId);
		VersionContentRow row = this.store.version(chapterId, version)
			.orElseThrow(() -> new NoSuchElementException("no version " + version));
		return new EntityDocumentation.Version(row.header().version(), row.header().savedAt(),
				EntityDocumentation.Author.of(row.header().savedBy()), row.header().title(), row.alias(), row.content(),
				row.header().written(), null, row.header().openedAt(), row.header().open());
	}

	/** Writes a new version with the text of an earlier one. Audits {@code documentation.chapter-restored}. */
	@Transactional
	public SolutionChapter restore(OeaPrincipal principal, UUID solutionId, UUID documentId, UUID chapterId, long version,
			String locale, Long expectedVersion) {
		Context context = writeContext(solutionId, documentId);
		lock(context);
		Chapter current = chapterRow(context, chapterId);
		checkChapterVersion(current, expectedVersion);
		requireWritable(context);
		VersionContentRow old = this.store.version(chapterId, version)
			.orElseThrow(() -> new NoSuchElementException("no version " + version));
		String alias = checkAlias(context, old.alias(), chapterId);
		return save(principal, context, current,
				new EntityDocumentation.ChapterText(old.header().title(), alias, old.content()),
				List.of(TITLE, ALIAS, CONTENT), locale, "documentation.chapter-restored", version);
	}

	// conflicts

	/**
	 * The documentation conflicts of the solution with the texts of each.
	 *
	 * @throws NoSuchElementException for an unknown solution (404)
	 * @throws EntityDocumentationException {@code SOLUTION_COMPLETED} for an {@code implemented} or {@code archived} solution (409)
	 */
	@Transactional(readOnly = true)
	public List<SolutionDocumentMerge.ConflictDetail> conflicts(UUID solutionId) {
		requireOpen(solution(solutionId));
		return this.merge.details(solutionId);
	}

	/**
	 * Resolves the conflict of a chapter. Audits {@code documentation.conflict-resolved}. A plateau solution resolves
	 * against the state at its turn, named by its {@code stateToken}; a project solution against the repository
	 * version.
	 *
	 * @throws NoSuchElementException for an unknown solution, document or solution chapter (404)
	 * @throws EntityDocumentationException for a missing version (428), a stale one (412), a repository version or state
	 *     that changed again ({@code CONFLICT} naming {@code repositoryVersion} or {@code stateToken}), a chapter
	 *     without a conflict of that kind or the field of the other kind of solution ({@code INVALID}, 422)
	 */
	@Transactional
	public Document resolve(OeaPrincipal principal, UUID solutionId, UUID documentId, UUID chapterId,
			Resolution resolution, String locale, Long expectedVersion) {
		Context context = writeContext(solutionId, documentId);
		boolean plateau = context.solution().toPlateauId() != null;
		boolean deletion = "keep-deletion".equals(resolution.kind()) || "withdraw-deletion".equals(resolution.kind());
		if (plateau && resolution.repositoryVersion() != null) {
			throw EntityDocumentationException.invalid(REPOSITORY_VERSION,
					"A solution of a plateau resolves against the state at its turn: send the stateToken.");
		}
		if (!plateau && resolution.stateToken() != null) {
			throw EntityDocumentationException.invalid(STATE_TOKEN,
					"A solution without a plateau resolves against the repository: send the repositoryVersion.");
		}
		long documentVersion = lock(context);
		Chapter chapter = null;
		if (deletion) {
			checkDocumentVersion(documentVersion, expectedVersion);
		}
		else {
			chapter = chapterRow(context, chapterId);
			checkChapterVersion(chapter, expectedVersion);
		}
		requireWritable(context);
		SolutionDocumentMerge.DocumentPlan plan = this.merge.planOf(context.document(), true);
		SolutionDocumentMerge.Found found = plan.merged()
			.conflicts()
			.stream()
			.filter((candidate) -> candidate.chapterId().equals(chapterId))
			.findFirst()
			.orElseThrow(() -> EntityDocumentationException.invalid(CHAPTER_ID, "The chapter has no conflict to resolve."));
		String kind = found.kind();
		String expected = switch (resolution.kind()) {
			case "merged" -> SolutionDocumentMerge.CHANGED_IN_BOTH;
			case "keep", "drop" -> SolutionDocumentMerge.DELETED_IN_REPOSITORY;
			default -> SolutionDocumentMerge.DELETED_IN_SOLUTION;
		};
		if (!expected.equals(kind)) {
			throw EntityDocumentationException.invalid(RESOLUTION, "The resolution does not fit the conflict (" + kind + ").");
		}
		boolean needsState = "merged".equals(resolution.kind()) || deletion;
		if (plateau && needsState && !SolutionDocumentMerge.token(found.state()).equals(resolution.stateToken())) {
			throw EntityDocumentationException.conflict(STATE_TOKEN,
					"The state of the chapter changed meanwhile; reload the conflict.");
		}
		long person = person(principal);
		Instant now = this.clock.instant();
		Map<String, Object> details = details(context);
		details.put(CHAPTER_ID, chapterId.toString());
		details.put("kind", kind);
		details.put(RESOLUTION, resolution.kind());
		if (plateau) {
			details.put("origin", (found.writer() != null) ? found.writer().solutionId().toString() : "repository");
		}
		switch (resolution.kind()) {
			case "merged" -> {
				RepositoryChapter repo = null;
				ChapterText base;
				if (plateau) {
					base = found.state();
				}
				else {
					repo = this.merge.repositoryChapterOf(context.document(), chapter)
						.orElseThrow(() -> EntityDocumentationException.invalid(CHAPTER_ID,
								"The chapter has no conflict to resolve."));
					requireRepositoryVersion(resolution, repo.version());
					base = new ChapterText(repo.title(), repo.alias(), repo.content());
					details.put(REPOSITORY_VERSION, repo.version());
				}
				String title = EntityDocumentation.checkTitle((resolution.title() != null) ? resolution.title().strip() : "");
				String alias = checkAlias(context, resolution.alias(), chapterId);
				String content = (resolution.content() != null) ? resolution.content() : "";
				boolean differs = differsFromBase(base.title(), base.alias(), base.content(), title, alias, content);
				if (!title.equals(chapter.title()) || !Objects.equals(alias, chapter.alias())
						|| !content.equals(chapter.content())) {
					this.store.updateChapter(chapterId, title, alias, content, differs, person, now);
					this.store.insertVersion(chapterId, chapter.version() + 1, title, alias, content, person, now);
				}
				if (plateau) {
					this.store.rebaseOnState(chapterId, base.title(), base.alias(), base.content(), differs);
				}
				else {
					this.store.rebase(chapterId, repo.id(), repo.version(), base.title(), base.alias(), base.content(),
							differs);
				}
			}
			case "keep" -> this.store.detach(chapterId);
			case "drop" -> remove(context, chapter);
			case "keep-deletion" -> {
				if (plateau) {
					this.store.updateRemovedText(removedOf(context, chapterId).id(), found.state());
				}
				else {
					RepositoryChapter repo = this.store.repositoryChapter(chapterId).orElseThrow();
					requireRepositoryVersion(resolution, repo.version());
					this.store.updateRemoved(context.document().id(), chapterId, repo.version());
					details.put(REPOSITORY_VERSION, repo.version());
				}
			}
			default -> {
				if (plateau) {
					Removed removed = removedOf(context, chapterId);
					withdrawState(context, removed, found.stateChapter(), person, now);
				}
				else {
					RepositoryChapter repo = this.store.repositoryChapter(chapterId).orElseThrow();
					requireRepositoryVersion(resolution, repo.version());
					withdraw(context, repo, person, now);
					details.put(REPOSITORY_VERSION, repo.version());
				}
			}
		}
		if (!"drop".equals(resolution.kind())) {
			this.store.touchDocument(context.document().id());
		}
		audit("documentation.conflict-resolved", principal, context.document().id(), details);
		return view(context(context, this.store.lock(context.document().id())), locale);
	}

	/** The removed chapter of a conflict: its key is the repository chapter, else the source chapter. */
	private Removed removedOf(Context context, UUID chapterId) {
		return this.store.removed(context.document().id())
			.stream()
			.filter((removed) -> chapterId.equals(removed.baseChapterId()) || chapterId.equals(removed.sourceChapterId()))
			.findFirst()
			.orElseThrow(() -> EntityDocumentationException.invalid(CHAPTER_ID, "The chapter has no conflict to resolve."));
	}

	/** Adds the chapter of the state at its turn back to the solution document unchanged and drops its removal. */
	private void withdrawState(Context context, Removed removed, RepositoryChapter state, long person, Instant now) {
		UUID documentId = context.document().id();
		List<Chapter> all = this.store.chapters(documentId, false);
		if (all.size() >= EntityDocumentation.MAXIMUM_CHAPTERS) {
			throw EntityDocumentationException.invalid("chapters",
					"A document has at most " + EntityDocumentation.MAXIMUM_CHAPTERS + " chapters.");
		}
		UUID parent = null;
		if (state.parentId() != null) {
			parent = all.stream()
				.filter((chapter) -> state.parentId().equals(chapter.baseChapterId()))
				.map(Chapter::id)
				.findFirst()
				.orElse(null);
		}
		List<EntityDocumentStore.ChapterRow> rows = rows(all);
		int depth = (parent != null) ? EntityDocumentation.depth(parent, EntityDocumentation.index(rows)) : 0;
		if (depth + 1 > EntityDocumentation.MAXIMUM_DEPTH) {
			parent = null;
		}
		if (state.alias() != null && this.store.aliasTaken(documentId, state.alias(), null)) {
			throw EntityDocumentationException.conflict(ALIAS, "Another chapter of the document has this alias.");
		}
		boolean templateTaken = state.templateId() != null
				&& all.stream().anyMatch((chapter) -> state.templateId().equals(chapter.templateId()));
		int position = EntityDocumentation.siblings(rows, parent, null).size();
		UUID id = UUID.randomUUID();
		this.store.insertCopiedChapter(id, documentId, parent, templateTaken ? null : state.templateId(), state.title(),
				state.alias(), state.content(), position, person, now, removed.baseChapterId(), removed.sourceChapterId(),
				null, referenceOfRemoved(removed, id));
		this.store.insertVersion(id, 1, state.title(), state.alias(), state.content(), person, now);
		this.store.deleteRemovedById(removed.id());
	}

	/**
	 * The reference ID of a removed chapter that comes back: its repository chapter, else the reference ID of its source
	 * chapter while that exists, else its own ID (design D4 of us-131-chapter-cross-references).
	 */
	private UUID referenceOfRemoved(Removed removed, UUID own) {
		if (removed.baseChapterId() != null) {
			return removed.baseChapterId();
		}
		if (removed.sourceChapterId() != null) {
			return this.store.chapterById(removed.sourceChapterId()).map(Chapter::referenceId).orElse(own);
		}
		return own;
	}

	/** Adds the repository chapter back to the solution document unchanged and drops its removal. */
	private void withdraw(Context context, RepositoryChapter repo, long person, Instant now) {
		UUID documentId = context.document().id();
		List<Chapter> all = this.store.chapters(documentId, false);
		if (all.size() >= EntityDocumentation.MAXIMUM_CHAPTERS) {
			throw EntityDocumentationException.invalid("chapters",
					"A document has at most " + EntityDocumentation.MAXIMUM_CHAPTERS + " chapters.");
		}
		UUID parent = null;
		if (repo.parentId() != null) {
			parent = all.stream().filter((chapter) -> repo.parentId().equals(chapter.baseChapterId())).map(Chapter::id).findFirst().orElse(null);
		}
		List<EntityDocumentStore.ChapterRow> rows = rows(all);
		int depth = (parent != null) ? EntityDocumentation.depth(parent, EntityDocumentation.index(rows)) : 0;
		if (depth + 1 > EntityDocumentation.MAXIMUM_DEPTH) {
			parent = null;
		}
		if (repo.alias() != null && this.store.aliasTaken(documentId, repo.alias(), null)) {
			throw EntityDocumentationException.conflict(ALIAS, "Another chapter of the document has this alias.");
		}
		boolean templateTaken = repo.templateId() != null
				&& all.stream().anyMatch((chapter) -> repo.templateId().equals(chapter.templateId()));
		int position = EntityDocumentation.siblings(rows, parent, null).size();
		UUID id = UUID.randomUUID();
		this.store.insertChapter(id, documentId, parent, templateTaken ? null : repo.templateId(), repo.title(), repo.alias(),
				repo.content(), position, person, now, repo.id(), repo.version(), repo.title(), repo.alias(), repo.content(),
				false, repo.id());
		this.store.insertVersion(id, 1, repo.title(), repo.alias(), repo.content(), person, now);
		this.store.deleteRemoved(documentId, repo.id());
	}

	private static void requireRepositoryVersion(Resolution resolution, long current) {
		if (resolution.repositoryVersion() == null || resolution.repositoryVersion() != current) {
			throw EntityDocumentationException.conflict(REPOSITORY_VERSION,
					"The repository chapter changed meanwhile; its current version is " + current + ".");
		}
	}

	private static boolean differsFromBase(String baseTitle, String baseAlias, String baseContent, String title, String alias,
			String content) {
		return !(title.equals(baseTitle) && Objects.equals(alias, baseAlias) && content.equals(baseContent));
	}

	// copy and seed

	/** Copies the chapters of the repository document, parents first, with version 1 and the copied text as base. */
	private int copy(SolutionDocumentStore.RepositoryDocument source, UUID documentId, long person, Instant now) {
		List<RepositoryChapter> chapters = this.store.repositoryChapters(source.id(), true);
		Map<UUID, UUID> ids = new HashMap<>();
		chapters.forEach((chapter) -> ids.put(chapter.id(), UUID.randomUUID()));
		Map<UUID, List<RepositoryChapter>> children = new HashMap<>();
		chapters.forEach((chapter) -> children.computeIfAbsent(chapter.parentId(), (key) -> new ArrayList<>()).add(chapter));
		copyLevel(null, children, ids, documentId, person, now);
		return chapters.size();
	}

	private void copyLevel(UUID parent, Map<UUID, List<RepositoryChapter>> children, Map<UUID, UUID> ids, UUID documentId,
			long person, Instant now) {
		for (RepositoryChapter chapter : children.getOrDefault(parent, List.of())) {
			UUID id = ids.get(chapter.id());
			this.store.insertChapter(id, documentId, (parent != null) ? ids.get(parent) : null, chapter.templateId(),
					chapter.title(), chapter.alias(), chapter.content(), chapter.position(), person, now, chapter.id(),
					chapter.version(), chapter.title(), chapter.alias(), chapter.content(), false, chapter.id());
			this.store.insertVersion(id, 1, chapter.title(), chapter.alias(), chapter.content(), person, now);
			copyLevel(chapter.id(), children, ids, documentId, person, now);
		}
	}

	/**
	 * Copies the chapters of a solution document of a predecessor-plateau solution, parents first, with version 1: the
	 * text, the repository chapter, the source chapter, the source's current text as base text and the repository text
	 * the chain started from as origin text. The removed chapters with a repository chapter are copied as inherited.
	 */
	private int copyFromSolution(DocumentRow sourceDocument, UUID documentId, long person, Instant now) {
		List<Chapter> chapters = this.store.chapters(sourceDocument.id(), true);
		Map<UUID, UUID> ids = new HashMap<>();
		chapters.forEach((chapter) -> ids.put(chapter.id(), UUID.randomUUID()));
		Map<UUID, List<Chapter>> children = new HashMap<>();
		chapters.forEach((chapter) -> children.computeIfAbsent(chapter.parentId(), (key) -> new ArrayList<>()).add(chapter));
		copyLevelFromSolution(null, children, ids, documentId, person, now);
		for (Removed removed : this.store.removed(sourceDocument.id())) {
			if (removed.baseChapterId() != null && removed.baseTitle() != null) {
				this.store.insertRemoved(documentId, removed.baseChapterId(), null,
						new ChapterText(removed.baseTitle(), removed.baseAlias(), removed.baseContent()), true);
			}
		}
		return chapters.size();
	}

	private void copyLevelFromSolution(UUID parent, Map<UUID, List<Chapter>> children, Map<UUID, UUID> ids, UUID documentId, long person,
			Instant now) {
		for (Chapter chapter : children.getOrDefault(parent, List.of())) {
			UUID id = ids.get(chapter.id());
			ChapterText origin = chapter.hasOrigin()
					? new ChapterText(chapter.originTitle(), chapter.originAlias(), chapter.originContent())
					: (chapter.baseChapterId() != null)
							? new ChapterText(chapter.baseTitle(), chapter.baseAlias(), chapter.baseContent()) : null;
			this.store.insertCopiedChapter(id, documentId, (parent != null) ? ids.get(parent) : null, chapter.templateId(),
					chapter.title(), chapter.alias(), chapter.content(), chapter.position(), person, now,
					chapter.baseChapterId(), chapter.id(), origin, chapter.referenceId());
			this.store.insertVersion(id, 1, chapter.title(), chapter.alias(), chapter.content(), person, now);
			copyLevelFromSolution(chapter.id(), children, ids, documentId, person, now);
		}
	}

	/** Seeds one root chapter per template; the seeded text is the base, so that an untouched chapter is not changed. */
	private int seed(CollectionRow collection, UUID documentId, String locale, long person, Instant now) {
		List<TemplateRow> templates = this.collections.templates(List.of(collection.id()))
			.getOrDefault(collection.id(), List.of());
		Map<String, String> labels = labelsOf(collection, templates, locale);
		for (int i = 0; i < templates.size(); i++) {
			TemplateRow template = templates.get(i);
			UUID id = UUID.randomUUID();
			String title = EntityDocumentation.text(locale, collection.baseLocale(), labels,
					DocumentCollectionStore.CHAPTER_LABELS, template.id(), TITLE, template.title());
			this.store.insertChapter(id, documentId, null, template.id(), title, null, "", i, person, now, null, 1L, title,
					null, "", false, id);
			this.store.insertVersion(id, 1, title, null, "", person, now);
		}
		return templates.size();
	}

	// internals

	/** Deletes a chapter with its subchapters, records the copied ones as removed and closes the gap. */
	private int remove(Context context, Chapter chapter) {
		UUID documentId = context.document().id();
		List<Chapter> all = this.store.chapters(documentId, false);
		List<EntityDocumentStore.ChapterRow> rows = rows(all);
		Map<UUID, EntityDocumentStore.ChapterRow> byId = EntityDocumentation.index(rows);
		Set<UUID> subchapters = EntityDocumentation.descendants(chapter.id(), rows);
		Set<UUID> deleted = new HashSet<>(subchapters);
		deleted.add(chapter.id());
		boolean plateau = context.solution().toPlateauId() != null;
		for (Chapter candidate : (plateau) ? this.store.chapters(documentId, true) : all) {
			if (!deleted.contains(candidate.id())) {
				continue;
			}
			if (plateau) {
				if ((candidate.baseChapterId() != null || candidate.sourceChapterId() != null) && candidate.hasBase()) {
					this.store.insertRemoved(documentId, candidate.baseChapterId(), candidate.sourceChapterId(),
							new ChapterText(candidate.baseTitle(), candidate.baseAlias(), candidate.baseContent()), false);
				}
			}
			else if (candidate.baseChapterId() != null) {
				this.store.insertRemoved(documentId, candidate.baseChapterId(), candidate.baseVersion());
			}
		}
		this.store.deleteChapter(chapter.id());
		renumber(chapter.parentId(), EntityDocumentation.siblings(rows, chapter.parentId(), chapter.id()), byId, null, null);
		this.store.touchDocument(documentId);
		return subchapters.size();
	}

	/** Writes the chapter text and its version row, audits the event and answers with the chapter. */
	private SolutionChapter save(OeaPrincipal principal, Context context, Chapter current,
			EntityDocumentation.ChapterText text, List<String> changed, String locale, String event, Long restoredVersion) {
		long person = person(principal);
		Instant now = this.clock.instant();
		long version = current.version() + 1;
		boolean differs = !current.hasBase() || differsFromBase(current.baseTitle(), current.baseAlias(), current.baseContent(),
				text.title(), text.alias(), text.content());
		this.versions.closeAll(DocumentTextStore.Kind.SOLUTION, TARGET, context.document().id(),
				details(context), current.id(),
				"documentation.chapter-restored".equals(event) ? DocumentVersions.RESTORE : DocumentVersions.WRITE, now);
		this.store.updateChapter(current.id(), text.title(), text.alias(), text.content(), differs, person, now);
		this.store.insertVersion(current.id(), version, text.title(), text.alias(), text.content(), person, now);
		Map<String, Object> details = details(context);
		details.put(CHAPTER_ID, current.id().toString());
		if (restoredVersion != null) {
			details.put("restoredVersion", restoredVersion);
		}
		else {
			details.put("changedFields", changed);
		}
		details.put("version", version);
		audit(event, principal, context.document().id(), details);
		return chapterView(context, chapterRow(context, current.id()), locale);
	}

	private String checkAlias(Context context, String alias, UUID self) {
		if (alias == null) {
			return null;
		}
		EntityDocumentation.checkAliasFormat(alias);
		if (this.store.aliasTaken(context.document().id(), alias, self)) {
			throw EntityDocumentationException.conflict(ALIAS, "Another chapter of the document has this alias.");
		}
		return alias;
	}

	private SolutionRow solution(UUID solutionId) {
		return this.store.solution(solutionId).orElseThrow(() -> new NoSuchElementException("solution " + solutionId));
	}

	private SolutionRow lockSolution(UUID solutionId) {
		return this.store.lockSolution(solutionId).orElseThrow(() -> new NoSuchElementException("solution " + solutionId));
	}

	private DocumentRow document(UUID solutionId, UUID documentId) {
		return this.store.document(solutionId, documentId)
			.orElseThrow(() -> new NoSuchElementException("document " + documentId));
	}

	/** The write context: the solution locked {@code FOR SHARE}, then the document. */
	private Context writeContext(UUID solutionId, UUID documentId) {
		SolutionRow solution = lockSolution(solutionId);
		return context(solution, document(solutionId, documentId));
	}

	/**
	 * The target of a request: an entity, or a delta {@code new} of the solution or, in a solution that targets a
	 * plateau, of an active solution of a predecessor plateau.
	 */
	private Target target(SolutionRow solution, Integer entityId, UUID deltaId) {
		if ((entityId == null) == (deltaId == null)) {
			throw EntityDocumentationException.invalid("entityId", "Exactly one of entityId and deltaId is needed.");
		}
		if (entityId != null) {
			EntityHead head = this.repository.entity(entityId).filter((found) -> !found.deleted())
				.orElseThrow(() -> new NoSuchElementException("entity " + entityId));
			String name = this.store.entityName(entityId).orElseThrow().name();
			return new Target(entityId, null, name, head.metatypeId());
		}
		NewDelta delta = this.store.newDelta(solution.id(), deltaId).orElse(null);
		if (delta == null && layerProposed(solution, deltaId)) {
			delta = this.store.anyNewDelta(deltaId).orElse(null);
		}
		if (delta == null) {
			throw new NoSuchElementException("delta " + deltaId);
		}
		return new Target(null, deltaId, delta.name(), delta.metatypeId());
	}

	/** Whether the delta {@code new} is proposed by an active solution of a layer of the solution's plateau. */
	private boolean layerProposed(SolutionRow solution, UUID deltaId) {
		return solution.toPlateauId() != null && this.plateauContent
			.proposedBy(this.plateauContent.layers(solution.id()), solution.id(), deltaId)
			.isPresent();
	}

	/** Whether the document has no subject in the baseline: its delta is neither the solution's nor proposed by a layer. */
	private boolean orphaned(SolutionRow solution, DocumentRow document) {
		return document.entityId() == null && (document.deltaId() == null
				|| (this.store.newDelta(solution.id(), document.deltaId()).isEmpty()
						&& !layerProposed(solution, document.deltaId())));
	}

	private Context context(SolutionRow solution, DocumentRow document) {
		CollectionRow collection = this.collections.find(document.collectionId())
			.orElseThrow(() -> new NoSuchElementException("collection " + document.collectionId()));
		UUID metatypeId;
		String name;
		boolean orphaned = orphaned(solution, document);
		if (document.entityId() != null) {
			SolutionDocumentStore.SubjectName entity = this.store.entityName(document.entityId()).orElseThrow();
			metatypeId = entity.metatypeId();
			name = entity.name();
		}
		else if (orphaned) {
			metatypeId = document.subjectMetatypeId();
			name = (document.subjectName() != null) ? document.subjectName() : "";
		}
		else {
			NewDelta delta = this.store.anyNewDelta(document.deltaId()).orElseThrow();
			metatypeId = delta.metatypeId();
			name = delta.name();
		}
		String reason = subjectReason(solution, document.entityId(), orphaned);
		if (reason == null) {
			reason = collectionReason(collection.archivedAt() != null,
					this.collections.assignments(List.of(collection.id())).getOrDefault(collection.id(), List.of()),
					chain(metatypeId));
		}
		return new Context(solution, document, collection, metatypeId, name, reason, orphaned);
	}

	/** The context with the document at the version it has after a structure change. */
	private static Context context(Context context, long documentVersion) {
		DocumentRow document = context.document();
		return new Context(context.solution(), new DocumentRow(document.id(), document.solutionId(),
				document.collectionId(), document.entityId(), document.deltaId(), document.baseDocumentId(), documentVersion,
				document.createdBy(), document.sourceKind(), document.sourceDocumentId(), document.subjectName(),
				document.subjectMetatypeId()), context.collection(), context.metatypeId(), context.subjectName(),
				context.reason(), context.orphaned());
	}

	/** The reason the subject cannot be documented in the solution: it is completed, not in the baseline or retiring. */
	private String subjectReason(SolutionRow solution, Target target) {
		return subjectReason(solution, target.entityId(), false);
	}

	private String subjectReason(SolutionRow solution, Integer entityId, boolean orphaned) {
		if (FINISHED.contains(solution.status())) {
			return COMPLETED;
		}
		if (orphaned) {
			return NOT_IN_BASELINE;
		}
		if (entityId != null && retiring(solution, entityId)) {
			return RETIRING;
		}
		return null;
	}

	/** Whether the solution or a layer of its plateau retires the entity. */
	private boolean retiring(SolutionRow solution, int entityId) {
		if ("retiring".equals(this.store.deltaTypeOn(solution.id(), entityId).orElse(null))) {
			return true;
		}
		return solution.toPlateauId() != null
				&& this.plateauContent.entity(this.plateauContent.layers(solution.id()), solution.id(), entityId)
					.map((row) -> "retiring".equals(row.lifecycle()))
					.orElse(false);
	}

	private static String collectionReason(boolean archived, List<MetatypeRef> assignment, List<UUID> chain) {
		if (archived) {
			return "archived";
		}
		return assignment.stream().anyMatch((metatype) -> chain.contains(metatype.id())) ? null : "not-assigned";
	}

	private boolean assigned(UUID collectionId, List<UUID> chain) {
		return this.collections.assignments(List.of(collectionId))
			.getOrDefault(collectionId, List.of())
			.stream()
			.anyMatch((metatype) -> chain.contains(metatype.id()));
	}

	private List<UUID> chain(UUID metatypeId) {
		Map<UUID, UUID> bases = this.metatypes.bases();
		List<UUID> chain = new ArrayList<>();
		for (UUID type = metatypeId; type != null && !chain.contains(type); type = bases.get(type)) {
			chain.add(type);
		}
		return chain;
	}

	private static void requireOpen(SolutionRow solution) {
		if (FINISHED.contains(solution.status())) {
			throw EntityDocumentationException.solutionCompleted();
		}
	}

	private static void requireWritable(Context context) {
		requireOpen(context.solution());
		if (context.readOnly()) {
			throw EntityDocumentationException.conflict(READ_ONLY_REASON, "The document is read-only: " + context.reason() + ".");
		}
	}

	private long lock(Context context) {
		return this.store.lock(context.document().id());
	}

	private long lock(Context context, Long expectedVersion) {
		long version = lock(context);
		checkDocumentVersion(version, expectedVersion);
		return version;
	}

	private static void checkDocumentVersion(long version, Long expectedVersion) {
		if (expectedVersion == null) {
			throw EntityDocumentationException.preconditionRequired("document");
		}
		if (expectedVersion != version) {
			throw EntityDocumentationException.staleVersion("document", version);
		}
	}

	private static void checkChapterVersion(Chapter chapter, Long expectedVersion) {
		if (expectedVersion == null) {
			throw EntityDocumentationException.preconditionRequired("chapter");
		}
		if (expectedVersion != chapter.version()) {
			throw EntityDocumentationException.staleVersion("chapter", chapter.version());
		}
	}

	private Chapter chapterRow(Context context, UUID chapterId) {
		return this.store.chapter(context.document().id(), chapterId)
			.orElseThrow(() -> new NoSuchElementException("no chapter " + chapterId));
	}

	private static List<EntityDocumentStore.ChapterRow> rows(List<Chapter> chapters) {
		return chapters.stream().map(Chapter::row).toList();
	}

	private List<TemplateRow> available(Context context, List<EntityDocumentStore.ChapterRow> rows) {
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

	/** Gives the chapters of the list the positions 0, 1, 2 under the parent, where they differ from the stored ones. */
	private void renumber(UUID parentId, List<UUID> ordered, Map<UUID, EntityDocumentStore.ChapterRow> current, UUID placed,
			UUID moved) {
		for (int i = 0; i < ordered.size(); i++) {
			UUID id = ordered.get(i);
			EntityDocumentStore.ChapterRow row = current.get(id);
			if (id.equals(placed)) {
				continue;
			}
			boolean isMoved = id.equals(moved);
			if (isMoved || row == null || !Objects.equals(row.parentId(), parentId) || row.position() != i) {
				this.store.place(id, parentId, i, isMoved ? Boolean.TRUE : null);
			}
		}
	}

	private Summary summary(SolutionRow solution, SummaryRow row) {
		DocumentRow document = row.document();
		Integer entityId = document.entityId();
		Context context = context(solution, document);
		int conflicts = (FINISHED.contains(solution.status()) || context.orphaned()) ? 0
				: this.merge.planOf(document, false).merged().conflicts().size();
		List<Revision> warnings = warnings(document, solution.id());
		SourceChanges notice = sourceChanges(document);
		return new Summary(document.id(), context.subject(), document.collectionId(), row.collectionName(), row.changed(),
				conflicts, warnings, context.readOnly(), context.reason(), context.orphaned(),
				(notice != null) ? notice.chapters().size() : 0);
	}

	private List<Revision> warnings(DocumentRow document, UUID solutionId) {
		if (document.entityId() == null) {
			return List.of();
		}
		return this.store.revisions(document.entityId(), document.collectionId(), solutionId)
			.stream()
			.map((revision) -> new Revision(revision.solutionId(), revision.name()))
			.toList();
	}

	private Document view(Context context, String locale) {
		DocumentRow document = context.document();
		List<Chapter> all = this.store.chapters(document.id(), false);
		List<TemplateRow> templates = this.collections.templates(List.of(context.collection().id()))
			.getOrDefault(context.collection().id(), List.of());
		Map<String, String> labels = labelsOf(context.collection(), templates, locale);
		String base = context.collection().baseLocale();
		Map<UUID, TemplateRow> templateById = new HashMap<>();
		templates.forEach((template) -> templateById.put(template.id(), template));
		Map<UUID, Chapter> byId = new LinkedHashMap<>();
		all.forEach((chapter) -> byId.put(chapter.id(), chapter));
		List<EntityDocumentStore.ChapterRow> rows = rows(all);
		List<SolutionChapterNode> chapters = EntityDocumentation.ordered(rows).stream().map((row) -> {
			Chapter chapter = byId.get(row.id());
			return new SolutionChapterNode(new ChapterNode(row.id(), row.parentId(), row.position(), row.title(), row.alias(),
					row.written(), row.version(), row.templateId(), prompt(row.templateId(), templateById, locale, base, labels)),
					chapter.changed(), chapter.moved(), chapter.baseChapterId(), chapter.referenceId());
		}).toList();
		List<AvailableTemplate> available = available(context, rows).stream()
			.map((template) -> new AvailableTemplate(template.id(),
					EntityDocumentation.text(locale, base, labels, DocumentCollectionStore.CHAPTER_LABELS, template.id(), TITLE,
							template.title()),
					EntityDocumentation.text(locale, base, labels, DocumentCollectionStore.CHAPTER_LABELS, template.id(),
							"prompt", template.prompt())))
			.toList();
		int written = (int) all.stream().filter(Chapter::written).count();
		int changed = (int) all.stream().filter(Chapter::changed).count();
		String name = EntityDocumentation.text(locale, base, labels, DocumentCollectionStore.COLLECTION_LABELS,
				context.collection().id(), "name", context.collection().name());
		return new Document(document.id(), context.solution().id(), context.subject(), context.collection().id(), name,
				document.version(), context.readOnly(), context.reason(), new Progress(written, all.size()), changed, chapters,
				available, warnings(document, context.solution().id()), context.orphaned(), sourceChanges(document));
	}

	/**
	 * What the source solution changed since the copy (design D6 of us-071-plateau-documentation): the chapters whose
	 * text differs from the text copied, the chapters it added and those it deleted, by title, at most 500; {@code null}
	 * without a source or a change.
	 */
	private SourceChanges sourceChanges(DocumentRow document) {
		if (document.sourceDocumentId() == null) {
			return null;
		}
		DocumentRow source = this.store.documentById(document.sourceDocumentId()).orElse(null);
		if (source == null) {
			return null;
		}
		List<Chapter> own = this.store.chapters(document.id(), true);
		Map<UUID, Chapter> theirs = new LinkedHashMap<>();
		this.store.chapters(source.id(), true).forEach((chapter) -> theirs.put(chapter.id(), chapter));
		Set<UUID> known = new HashSet<>();
		Set<String> titles = new LinkedHashSet<>();
		for (Chapter chapter : own) {
			if (chapter.sourceChapterId() == null) {
				continue;
			}
			known.add(chapter.sourceChapterId());
			Chapter their = theirs.get(chapter.sourceChapterId());
			if (their == null) {
				titles.add(chapter.title());
			}
			else if (!their.title().equals(chapter.baseTitle()) || !Objects.equals(their.alias(), chapter.baseAlias())
					|| !their.content().equals(chapter.baseContent())) {
				titles.add(their.title());
			}
		}
		this.store.removed(document.id()).forEach((removed) -> {
			if (removed.sourceChapterId() != null) {
				known.add(removed.sourceChapterId());
			}
		});
		theirs.values().stream().filter((chapter) -> !known.contains(chapter.id())).forEach((chapter) -> titles.add(chapter.title()));
		if (titles.isEmpty()) {
			return null;
		}
		String name = this.store.solutionName(source.solutionId()).orElse("");
		return new SourceChanges(new Revision(source.solutionId(), name), titles.stream().limit(500).toList());
	}

	private SolutionChapter chapterView(Context context, Chapter chapter, String locale) {
		List<TemplateRow> templates = this.collections.templates(List.of(context.collection().id()))
			.getOrDefault(context.collection().id(), List.of());
		Map<String, String> labels = labelsOf(context.collection(), templates, locale);
		Map<UUID, TemplateRow> templateById = new HashMap<>();
		templates.forEach((template) -> templateById.put(template.id(), template));
		return new SolutionChapter(new EntityDocumentation.Chapter(chapter.id(), context.document().version(), chapter.parentId(),
				chapter.position(), chapter.title(), chapter.alias(), chapter.content(), chapter.written(), chapter.version(),
				chapter.templateId(), prompt(chapter.templateId(), templateById, locale, context.collection().baseLocale(), labels)),
				chapter.changed(), chapter.moved(), chapter.baseChapterId(), chapter.referenceId());
	}

	private static String prompt(UUID templateId, Map<UUID, TemplateRow> templates, String locale, String base,
			Map<String, String> labels) {
		TemplateRow template = (templateId != null) ? templates.get(templateId) : null;
		return (template != null) ? EntityDocumentation.text(locale, base, labels, DocumentCollectionStore.CHAPTER_LABELS,
				template.id(), "prompt", template.prompt()) : null;
	}

	private Map<String, String> labelsOf(CollectionRow collection, List<TemplateRow> templates, String locale) {
		if (locale == null || locale.equals(collection.baseLocale())) {
			return Map.of();
		}
		List<UUID> ids = new ArrayList<>();
		ids.add(collection.id());
		templates.forEach((template) -> ids.add(template.id()));
		return this.collections.labels(ids, locale);
	}

	private static Map<String, Object> details(Context context) {
		return details(context.solution().id(), context.document().entityId(), context.document().deltaId(),
				context.document().collectionId());
	}

	private static Map<String, Object> details(UUID solutionId, Integer entityId, UUID deltaId, UUID collectionId) {
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("solutionId", solutionId.toString());
		if (entityId != null) {
			details.put("entityId", entityId);
		}
		if (deltaId != null) {
			details.put("deltaId", deltaId.toString());
		}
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
