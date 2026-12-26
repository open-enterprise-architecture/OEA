package io.oea.api.solution;

import io.oea.api.IfMatch;
import io.oea.api.documentation.DocumentHandshake;
import io.oea.api.entity.EntityHistoryController;
import io.oea.api.generated.SolutionDocumentationApi;
import io.oea.api.generated.model.AvailableChapterTemplate;
import io.oea.api.generated.model.DocumentChapterAuthor;
import io.oea.api.generated.model.DocumentChapterCreate;
import io.oea.api.generated.model.DocumentChapterMove;
import io.oea.api.generated.model.DocumentChapterRestore;
import io.oea.api.generated.model.DocumentChapterVersion;
import io.oea.api.generated.model.DocumentChapterVersionPage;
import io.oea.api.generated.model.DocumentChapterVersionSummary;
import io.oea.api.generated.model.DocumentChapterWriteBody;
import io.oea.api.generated.model.DocumentProgress;
import io.oea.api.generated.model.DocumentRevision;
import io.oea.api.generated.model.DocumentationChapterResolution;
import io.oea.api.generated.model.DocumentationConflict;
import io.oea.api.generated.model.DocumentationConflictKind;
import io.oea.api.generated.model.DocumentationConflictOrigin;
import io.oea.api.generated.model.DocumentationConflictRef;
import io.oea.api.generated.model.DocumentationConflictResolution;
import io.oea.api.generated.model.DocumentationConflictText;
import io.oea.api.generated.model.DocumentationDeletionResolution;
import io.oea.api.generated.model.DocumentationMergedResolution;
import io.oea.api.generated.model.PageMeta;
import io.oea.api.generated.model.SolutionDocument;
import io.oea.api.generated.model.SolutionDocumentChapter;
import io.oea.api.generated.model.SolutionDocumentChapterNode;
import io.oea.api.generated.model.SolutionDocumentListItem;
import io.oea.api.generated.model.SolutionDocumentPage;
import io.oea.api.generated.model.SolutionDocumentReassign;
import io.oea.api.generated.model.SolutionDocumentSource;
import io.oea.api.generated.model.SolutionDocumentSourceChanges;
import io.oea.api.generated.model.SolutionDocumentStart;
import io.oea.api.generated.model.SolutionDocumentSubject;
import io.oea.api.generated.model.SolutionDocumentSummary;
import io.oea.api.generated.model.SolutionEntityDocumentList;
import io.oea.api.generated.model.SolutionOfferedDocumentCollection;
import io.oea.app.documentation.EntityDocumentation;
import io.oea.app.documentation.SharedChapters;
import io.oea.app.documentation.SolutionDocumentMerge;
import io.oea.app.documentation.SolutionDocumentation;
import io.oea.app.security.OeaPrincipal;
import io.oea.config.security.OeaAuthentication;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.server.ResponseStatusException;

/**
 * The documentation of entities within a solution: solution documents, their chapters and versions, the
 * documentation conflicts of the go-live and their resolution (design D2 of
 * us-071-solution-documentation; SCR-061, SCR-069, SCR-070).
 */
@RestController
public class SolutionDocumentationController implements SolutionDocumentationApi {

	private static final Set<String> LOCALES = Set.of("de", "en", "fr", "it");

	private final SolutionDocumentation documentation;

	private final DocumentHandshake handshake;

	public SolutionDocumentationController(SolutionDocumentation documentation, DocumentHandshake handshake) {
		this.documentation = documentation;
		this.handshake = handshake;
	}

	@Override
	public ResponseEntity<Void> getSolutionDocumentCollaboration(UUID id, UUID documentId, String background) {
		return this.handshake.join(SharedChapters.Ref.solution(id, documentId));
	}

	/** No example responses are rendered. */
	@Override
	public Optional<NativeWebRequest> getRequest() {
		return Optional.empty();
	}

	@Override
	public ResponseEntity<SolutionDocumentPage> listSolutionDocuments(UUID id, Integer page, Integer pageSize, String cursor) {
		SolutionDocumentation.SummaryPage result = this.documentation.list(id, (page != null) ? page : 0,
				(pageSize != null) ? pageSize : 50, cursor);
		return ResponseEntity.ok(new SolutionDocumentPage()
			.items(result.items().stream().map(SolutionDocumentationController::summary).toList())
			.page(new PageMeta().page(result.page())
				.pageSize(result.pageSize())
				.totalElements(Math.toIntExact(result.totalElements()))
				.totalPages(result.totalPages()))
			.nextCursor(result.nextCursor()));
	}

	@Override
	public ResponseEntity<SolutionDocument> startSolutionDocument(UUID id, SolutionDocumentStart request) {
		return versioned(HttpStatus.CREATED,
				this.documentation.start(principal(), id, request.getEntityId(), request.getDeltaId(),
						request.getCollectionId(), request.getSourceDocumentId(),
						(request.getLocale() != null) ? request.getLocale().getValue() : null));
	}

	@Override
	public ResponseEntity<SolutionEntityDocumentList> listSolutionEntityDocuments(UUID id, Integer entityId, UUID deltaId,
			String locale) {
		SolutionDocumentation.SubjectDocuments result = this.documentation.subjectDocuments(id, entityId, deltaId,
				locale(locale));
		return ResponseEntity.ok(new SolutionEntityDocumentList().entityId(result.entityId())
			.deltaId(result.deltaId())
			.readOnly(result.readOnly())
			.readOnlyReason(listReason(result.readOnlyReason()))
			.documents(result.documents()
				.stream()
				.map((item) -> new SolutionDocumentListItem()
					.origin(SolutionDocumentListItem.OriginEnum.fromValue(item.origin()))
					.documentId(item.documentId())
					.collectionId(item.collectionId())
					.collectionName(item.collectionName())
					.progress(progress(item.progress()))
					.changedChapters(item.changedChapters())
					.readOnly(item.readOnly())
					.readOnlyReason(itemReason(item.readOnlyReason()))
					.sources(sources(item.sources())))
				.toList())
			.offered(result.offered()
				.stream()
				.map((offered) -> new SolutionOfferedDocumentCollection().sources(sources(offered.sources()))
					.collectionId(offered.collectionId())
					.name(offered.name())
					.templateCount(offered.templateCount()))
				.toList()));
	}

	private static List<SolutionDocumentSource> sources(List<SolutionDocumentation.SourceInfo> sources) {
		return sources.stream()
			.map((source) -> new SolutionDocumentSource()
				.solution(new DocumentRevision().solutionId(source.solutionId()).name(source.solutionName()))
				.documentId(source.documentId())
				.lastChangedAt(source.lastChangedAt().atOffset(ZoneOffset.UTC))
				.changedChapters(source.changedChapters()))
			.toList();
	}

	@Override
	public ResponseEntity<SolutionDocument> reassignSolutionDocument(UUID id, UUID documentId, String ifMatch,
			SolutionDocumentReassign request) {
		return versioned(HttpStatus.OK, this.documentation.reassign(principal(), id, documentId, request.getEntityId(),
				request.getDeltaId(), null, IfMatch.expectedVersion(ifMatch)));
	}

	@Override
	public ResponseEntity<SolutionDocument> getSolutionDocument(UUID id, UUID documentId, String locale) {
		return versioned(HttpStatus.OK, this.documentation.get(id, documentId, locale(locale)));
	}

	@Override
	public ResponseEntity<Void> discardSolutionDocument(UUID id, UUID documentId, String ifMatch) {
		this.documentation.discard(principal(), id, documentId, IfMatch.expectedVersion(ifMatch));
		return ResponseEntity.noContent().build();
	}

	@Override
	public ResponseEntity<SolutionDocument> createSolutionDocumentChapter(UUID id, UUID documentId, String ifMatch,
			DocumentChapterCreate request, String locale) {
		return versioned(HttpStatus.CREATED,
				this.documentation.create(principal(), id, documentId,
						new EntityDocumentation.NewChapter(request.getParentId(), request.getPosition(), request.getTitle(),
								request.getAlias(), request.getTemplateId()),
						locale(locale), IfMatch.expectedVersion(ifMatch)));
	}

	@Override
	public ResponseEntity<SolutionDocumentChapter> getSolutionDocumentChapter(UUID id, UUID documentId, UUID chapterId,
			String locale) {
		return chapter(this.documentation.chapter(id, documentId, chapterId, locale(locale)));
	}

	@Override
	public ResponseEntity<SolutionDocumentChapter> updateSolutionDocumentChapter(UUID id, UUID documentId, UUID chapterId,
			String ifMatch, DocumentChapterWriteBody request, String locale) {
		return chapter(this.documentation.update(principal(), id, documentId, chapterId,
				new EntityDocumentation.ChapterText(request.getTitle(), request.getAlias(), request.getContent()),
				locale(locale), IfMatch.expectedVersion(ifMatch)));
	}

	@Override
	public ResponseEntity<SolutionDocument> deleteSolutionDocumentChapter(UUID id, UUID documentId, UUID chapterId,
			String ifMatch, String locale) {
		return versioned(HttpStatus.OK, this.documentation.delete(principal(), id, documentId, chapterId, locale(locale),
				IfMatch.expectedVersion(ifMatch)));
	}

	@Override
	public ResponseEntity<SolutionDocument> moveSolutionDocumentChapter(UUID id, UUID documentId, UUID chapterId,
			String ifMatch, DocumentChapterMove request, String locale) {
		return versioned(HttpStatus.OK,
				this.documentation.move(principal(), id, documentId, chapterId, request.getParentId(), request.getPosition(),
						locale(locale), IfMatch.expectedVersion(ifMatch)));
	}

	@Override
	public ResponseEntity<DocumentChapterVersionPage> listSolutionDocumentChapterVersions(UUID id, UUID documentId,
			UUID chapterId, Integer page, Integer pageSize, String cursor) {
		EntityDocumentation.VersionPage result = this.documentation.versions(id, documentId, chapterId,
				(page != null) ? page : 0, (pageSize != null) ? pageSize : 50, cursor);
		return ResponseEntity.ok(new DocumentChapterVersionPage()
			.items(result.items()
				.stream()
				.map((version) -> new DocumentChapterVersionSummary().version(Math.toIntExact(version.version()))
					.savedAt(version.savedAt().atOffset(ZoneOffset.UTC))
					.savedBy(author(version.savedBy()))
					.title(version.title())
					.written(version.written())
					.openedAt(version.openedAt().atOffset(ZoneOffset.UTC))
					.open(version.open()))
				.toList())
			.page(new PageMeta().page(result.page())
				.pageSize(result.pageSize())
				.totalElements(Math.toIntExact(result.totalElements()))
				.totalPages(result.totalPages()))
			.nextCursor(result.nextCursor()));
	}

	@Override
	public ResponseEntity<DocumentChapterVersion> getSolutionDocumentChapterVersion(UUID id, UUID documentId, UUID chapterId,
			Integer version) {
		EntityDocumentation.Version result = this.documentation.version(id, documentId, chapterId, version);
		return ResponseEntity.ok(new DocumentChapterVersion().version(Math.toIntExact(result.version()))
			.savedAt(result.savedAt().atOffset(ZoneOffset.UTC))
			.savedBy(author(result.savedBy()))
			.title(result.title())
			.alias(result.alias())
			.content(result.content())
			.written(result.written())
			.openedAt(result.openedAt().atOffset(ZoneOffset.UTC))
			.open(result.open())
			.solution(null));
	}

	@Override
	public ResponseEntity<SolutionDocumentChapter> restoreSolutionDocumentChapter(UUID id, UUID documentId, UUID chapterId,
			String ifMatch, DocumentChapterRestore request, String locale) {
		return chapter(this.documentation.restore(principal(), id, documentId, chapterId, request.getVersion(),
				locale(locale), IfMatch.expectedVersion(ifMatch)));
	}

	@Override
	public ResponseEntity<List<DocumentationConflict>> listDocumentationConflicts(UUID id) {
		return ResponseEntity.ok(this.documentation.conflicts(id).stream().map(SolutionDocumentationController::conflict).toList());
	}

	@Override
	public ResponseEntity<SolutionDocument> resolveDocumentationConflict(UUID id, UUID documentId, UUID chapterId,
			String ifMatch, DocumentationConflictResolution request) {
		SolutionDocumentation.Resolution resolution = switch (request) {
			case DocumentationMergedResolution merged -> {
				requireOneOf(merged.getRepositoryVersion(), merged.getStateToken());
				yield new SolutionDocumentation.Resolution("merged", version(merged.getRepositoryVersion()),
						merged.getStateToken(), merged.getTitle(), merged.getAlias(), merged.getContent());
			}
			case DocumentationChapterResolution chapter ->
				new SolutionDocumentation.Resolution(chapter.getResolution().getValue(), null, null, null, null, null);
			case DocumentationDeletionResolution deletion -> {
				requireOneOf(deletion.getRepositoryVersion(), deletion.getStateToken());
				yield new SolutionDocumentation.Resolution(deletion.getResolution().getValue(),
						version(deletion.getRepositoryVersion()), deletion.getStateToken(), null, null, null);
			}
			default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The resolution is not supported.");
		};
		return versioned(HttpStatus.OK, this.documentation.resolve(principal(), id, documentId, chapterId, resolution, null,
				IfMatch.expectedVersion(ifMatch)));
	}

	/** Exactly one of the repository version and the state token is sent, else 400. */
	private static void requireOneOf(Integer repositoryVersion, String stateToken) {
		if ((repositoryVersion == null) == (stateToken == null)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
					"Exactly one of repositoryVersion and stateToken is needed.");
		}
	}

	private static Long version(Integer version) {
		return (version != null) ? version.longValue() : null;
	}

	/** A conflict without texts, for the preview and for {@code merge-required}. */
	public static DocumentationConflictRef conflictRef(SolutionDocumentMerge.Conflict conflict) {
		boolean solution = conflict.originSolutionId() != null;
		return new DocumentationConflictRef().documentId(conflict.documentId())
			.solutionId(conflict.solutionId())
			.origin(new DocumentationConflictOrigin()
				.kind(solution ? DocumentationConflictOrigin.KindEnum.SOLUTION : DocumentationConflictOrigin.KindEnum.REPOSITORY)
				.solutionId(conflict.originSolutionId())
				.name(conflict.originName()))
			.stateToken(conflict.stateToken())
			.subject(new SolutionDocumentSubject().entityId(conflict.entityId())
				.deltaId(conflict.deltaId())
				.name(conflict.subjectName()))
			.collectionId(conflict.collectionId())
			.collectionName(conflict.collectionName())
			.chapterId(conflict.chapterId())
			.chapterTitle(conflict.chapterTitle())
			.kind(DocumentationConflictKind.fromValue(conflict.kind()));
	}

	private static DocumentationConflict conflict(SolutionDocumentMerge.ConflictDetail detail) {
		SolutionDocumentMerge.Conflict conflict = detail.conflict();
		boolean solution = conflict.originSolutionId() != null;
		return new DocumentationConflict().documentId(conflict.documentId())
			.solutionId(conflict.solutionId())
			.origin(new DocumentationConflictOrigin()
				.kind(solution ? DocumentationConflictOrigin.KindEnum.SOLUTION : DocumentationConflictOrigin.KindEnum.REPOSITORY)
				.solutionId(conflict.originSolutionId())
				.name(conflict.originName()))
			.stateToken(conflict.stateToken())
			.subject(new SolutionDocumentSubject().entityId(conflict.entityId())
				.deltaId(conflict.deltaId())
				.name(conflict.subjectName()))
			.collectionId(conflict.collectionId())
			.collectionName(conflict.collectionName())
			.chapterId(conflict.chapterId())
			.chapterTitle(conflict.chapterTitle())
			.kind(DocumentationConflictKind.fromValue(conflict.kind()))
			.base(text(detail.base()))
			.repository(text(detail.repository()))
			.solution(text(detail.solution()));
	}

	private static DocumentationConflictText text(SolutionDocumentMerge.Text text) {
		return (text == null) ? null
				: new DocumentationConflictText().version((text.version() != null) ? Math.toIntExact(text.version()) : null)
					.title(text.title())
					.alias(text.alias())
					.content(text.content());
	}

	private static SolutionDocumentSummary summary(SolutionDocumentation.Summary summary) {
		return new SolutionDocumentSummary().documentId(summary.documentId())
			.subject(subject(summary.subject()))
			.collectionId(summary.collectionId())
			.collectionName(summary.collectionName())
			.changedChapters(summary.changedChapters())
			.conflictCount(summary.conflictCount())
			.warnings(revisions(summary.warnings()))
			.readOnly(summary.readOnly())
			.readOnlyReason(summaryReason(summary.readOnlyReason()))
			.orphaned(summary.orphaned())
			.sourceChangeCount(summary.sourceChangeCount());
	}

	private static SolutionDocumentSubject subject(SolutionDocumentation.Subject subject) {
		return new SolutionDocumentSubject().entityId(subject.entityId()).deltaId(subject.deltaId()).name(subject.name());
	}

	private static List<DocumentRevision> revisions(List<EntityDocumentation.Revision> revisions) {
		return revisions.stream()
			.map((revision) -> new DocumentRevision().solutionId(revision.solutionId()).name(revision.name()))
			.toList();
	}

	private static ResponseEntity<SolutionDocumentChapter> chapter(SolutionDocumentation.SolutionChapter result) {
		EntityDocumentation.Chapter chapter = result.chapter();
		return ResponseEntity.ok()
			.eTag("\"" + chapter.version() + "\"")
			.body(new SolutionDocumentChapter().id(chapter.id())
				.documentVersion(Math.toIntExact(chapter.documentVersion()))
				.parentId(chapter.parentId())
				.position(chapter.position())
				.title(chapter.title())
				.alias(chapter.alias())
				.content(chapter.content())
				.written(chapter.written())
				.version(Math.toIntExact(chapter.version()))
				.templateId(chapter.templateId())
				.prompt(chapter.prompt())
				.changed(result.changed())
				.moved(result.moved())
				.baseChapterId(result.baseChapterId())
				.referenceId(result.referenceId()));
	}

	private static ResponseEntity<SolutionDocument> versioned(HttpStatus status, SolutionDocumentation.Document document) {
		return ResponseEntity.status(status)
			.eTag("\"" + document.version() + "\"")
			.body(new SolutionDocument().id(document.id())
				.solutionId(document.solutionId())
				.subject(subject(document.subject()))
				.collectionId(document.collectionId())
				.collectionName(document.collectionName())
				.version(Math.toIntExact(document.version()))
				.readOnly(document.readOnly())
				.readOnlyReason(documentReason(document.readOnlyReason()))
				.progress(progress(document.progress()))
				.changedChapters(document.changedChapters())
				.chapters(document.chapters()
					.stream()
					.map((node) -> new SolutionDocumentChapterNode().id(node.node().id())
						.parentId(node.node().parentId())
						.position(node.node().position())
						.title(node.node().title())
						.alias(node.node().alias())
						.written(node.node().written())
						.version(Math.toIntExact(node.node().version()))
						.templateId(node.node().templateId())
						.prompt(node.node().prompt())
						.changed(node.changed())
						.moved(node.moved())
						.baseChapterId(node.baseChapterId())
						.referenceId(node.referenceId()))
					.toList())
				.availableTemplates(document.availableTemplates()
					.stream()
					.map((template) -> new AvailableChapterTemplate(template.id(), template.title(), template.prompt()))
					.toList())
				.warnings(revisions(document.warnings()))
				.orphaned(document.orphaned())
				.sourceChanges((document.sourceChanges() != null)
						? new SolutionDocumentSourceChanges()
							.solution(new DocumentRevision().solutionId(document.sourceChanges().solution().solutionId())
								.name(document.sourceChanges().solution().name()))
							.chapters(document.sourceChanges().chapters())
						: null));
	}

	private static DocumentProgress progress(EntityDocumentation.Progress progress) {
		return new DocumentProgress().written(progress.written()).total(progress.total());
	}

	private static SolutionDocument.ReadOnlyReasonEnum documentReason(String reason) {
		return (reason != null) ? SolutionDocument.ReadOnlyReasonEnum.fromValue(reason) : null;
	}

	private static SolutionDocumentSummary.ReadOnlyReasonEnum summaryReason(String reason) {
		return (reason != null) ? SolutionDocumentSummary.ReadOnlyReasonEnum.fromValue(reason) : null;
	}

	private static SolutionDocumentListItem.ReadOnlyReasonEnum itemReason(String reason) {
		return (reason != null) ? SolutionDocumentListItem.ReadOnlyReasonEnum.fromValue(reason) : null;
	}

	private static SolutionEntityDocumentList.ReadOnlyReasonEnum listReason(String reason) {
		return (reason != null) ? SolutionEntityDocumentList.ReadOnlyReasonEnum.fromValue(reason) : null;
	}

	/** The locale of the request, which has to be one the contract names. */
	private static String locale(String locale) {
		if (locale != null && !LOCALES.contains(locale)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The locale is not supported.");
		}
		return locale;
	}

	private static DocumentChapterAuthor author(EntityDocumentation.Author author) {
		return new DocumentChapterAuthor().id(author.id()).name(author.name());
	}

	private static OeaPrincipal principal() {
		return ((OeaAuthentication) SecurityContextHolder.getContext().getAuthentication()).getPrincipal();
	}

}
