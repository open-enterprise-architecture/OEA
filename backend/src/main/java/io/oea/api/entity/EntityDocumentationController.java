package io.oea.api.entity;

import io.oea.api.IfMatch;
import io.oea.api.documentation.DocumentHandshake;
import io.oea.api.generated.EntityDocumentationApi;
import io.oea.api.generated.model.AvailableChapterTemplate;
import io.oea.api.generated.model.DocumentChapter;
import io.oea.api.generated.model.DocumentChapterAuthor;
import io.oea.api.generated.model.DocumentChapterCreate;
import io.oea.api.generated.model.DocumentChapterMove;
import io.oea.api.generated.model.DocumentChapterNode;
import io.oea.api.generated.model.DocumentChapterRestore;
import io.oea.api.generated.model.DocumentChapterVersion;
import io.oea.api.generated.model.DocumentChapterVersionPage;
import io.oea.api.generated.model.DocumentChapterVersionSummary;
import io.oea.api.generated.model.DocumentChapterWriteBody;
import io.oea.api.generated.model.DocumentProgress;
import io.oea.api.generated.model.EntityDocument;
import io.oea.api.generated.model.EntityDocumentList;
import io.oea.api.generated.model.EntityDocumentStart;
import io.oea.api.generated.model.EntityDocumentSummary;
import io.oea.api.generated.model.OfferedDocumentCollection;
import io.oea.api.generated.model.PageMeta;
import io.oea.app.documentation.EntityDocumentation;
import io.oea.app.documentation.SharedChapters;
import io.oea.app.security.OeaPrincipal;
import io.oea.config.security.OeaAuthentication;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.server.ResponseStatusException;

/**
 * The documentation of an entity: documents, chapters and their versions (design D2 of
 * us-071-entity-documentation; SCR-012, SCR-069). {@code PUT} and {@code DELETE} on a version path
 * are not declared and answer 405 with {@code Allow: GET}.
 */
@RestController
public class EntityDocumentationController implements EntityDocumentationApi {

	private static final java.util.Set<String> LOCALES = java.util.Set.of("de", "en", "fr", "it");

	private final EntityDocumentation documentation;

	private final DocumentHandshake handshake;

	public EntityDocumentationController(EntityDocumentation documentation, DocumentHandshake handshake) {
		this.documentation = documentation;
		this.handshake = handshake;
	}

	@Override
	public ResponseEntity<Void> getEntityDocumentCollaboration(Integer id, UUID collectionId, String background) {
		return this.handshake.join(SharedChapters.Ref.entity(id, collectionId));
	}

	/** No example responses are rendered. */
	@Override
	public Optional<NativeWebRequest> getRequest() {
		return Optional.empty();
	}

	@Override
	public ResponseEntity<EntityDocumentList> listEntityDocuments(Integer id, String locale) {
		return ResponseEntity.ok(list(this.documentation.list(id, locale(locale)), false));
	}

	/**
	 * The list as the contract has it; the portal (design D2 of us-071-portal-entity-documentation) offers no new
	 * document, so {@code offered} is empty there.
	 */
	public static EntityDocumentList list(EntityDocumentation.DocumentList list, boolean portal) {
		return new EntityDocumentList().entityId(list.entityId())
			.documents(list.documents()
				.stream()
				.map((document) -> new EntityDocumentSummary().collectionId(document.collectionId())
					.collectionName(document.collectionName())
					.progress(progress(document.progress()))
					.readOnly(document.readOnly())
					.readOnlyReason(summaryReason(document.readOnlyReason())))
				.toList())
			.offered(portal ? java.util.List.of()
					: list.offered()
						.stream()
						.map((offered) -> new OfferedDocumentCollection().collectionId(offered.collectionId())
							.name(offered.name())
							.templateCount(offered.templateCount()))
						.toList());
	}

	@Override
	public ResponseEntity<EntityDocument> startEntityDocument(Integer id, EntityDocumentStart request) {
		EntityDocumentation.Document document = this.documentation.start(principal(), id, request.getCollectionId(),
				(request.getLocale() != null) ? request.getLocale().getValue() : null);
		return versioned(HttpStatus.CREATED, document);
	}

	@Override
	public ResponseEntity<EntityDocument> getEntityDocument(Integer id, UUID collectionId, String locale) {
		return versioned(HttpStatus.OK, this.documentation.get(id, collectionId, locale(locale)));
	}

	@Override
	public ResponseEntity<EntityDocument> createDocumentChapter(Integer id, UUID collectionId, String ifMatch,
			DocumentChapterCreate request, String locale) {
		return versioned(HttpStatus.CREATED,
				this.documentation.create(principal(), id, collectionId,
						new EntityDocumentation.NewChapter(request.getParentId(), request.getPosition(), request.getTitle(),
								request.getAlias(), request.getTemplateId()),
						locale(locale), IfMatch.expectedVersion(ifMatch)));
	}

	@Override
	public ResponseEntity<DocumentChapter> getDocumentChapter(Integer id, UUID collectionId, UUID chapterId,
			String locale) {
		return chapter(this.documentation.chapter(id, collectionId, chapterId, locale(locale)));
	}

	@Override
	public ResponseEntity<DocumentChapter> updateDocumentChapter(Integer id, UUID collectionId, UUID chapterId,
			String ifMatch, DocumentChapterWriteBody request, String locale) {
		return chapter(this.documentation.update(principal(), id, collectionId, chapterId,
				new EntityDocumentation.ChapterText(request.getTitle(), request.getAlias(), request.getContent()),
				locale(locale), IfMatch.expectedVersion(ifMatch)));
	}

	@Override
	public ResponseEntity<EntityDocument> deleteDocumentChapter(Integer id, UUID collectionId, UUID chapterId,
			String ifMatch, String locale) {
		return versioned(HttpStatus.OK, this.documentation.delete(principal(), id, collectionId, chapterId, locale(locale),
				IfMatch.expectedVersion(ifMatch)));
	}

	@Override
	public ResponseEntity<EntityDocument> moveDocumentChapter(Integer id, UUID collectionId, UUID chapterId,
			String ifMatch, DocumentChapterMove request, String locale) {
		return versioned(HttpStatus.OK,
				this.documentation.move(principal(), id, collectionId, chapterId, request.getParentId(),
						request.getPosition(), locale(locale), IfMatch.expectedVersion(ifMatch)));
	}

	@Override
	public ResponseEntity<DocumentChapterVersionPage> listDocumentChapterVersions(Integer id, UUID collectionId,
			UUID chapterId, Integer page, Integer pageSize, String cursor) {
		EntityDocumentation.VersionPage result = this.documentation.versions(id, collectionId, chapterId,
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
	public ResponseEntity<DocumentChapterVersion> getDocumentChapterVersion(Integer id, UUID collectionId,
			UUID chapterId, Integer version) {
		EntityDocumentation.Version result = this.documentation.version(id, collectionId, chapterId, version);
		return ResponseEntity.ok(new DocumentChapterVersion().version(Math.toIntExact(result.version()))
			.savedAt(result.savedAt().atOffset(ZoneOffset.UTC))
			.savedBy(author(result.savedBy()))
			.title(result.title())
			.alias(result.alias())
			.content(result.content())
			.written(result.written())
			.openedAt(result.openedAt().atOffset(ZoneOffset.UTC))
			.open(result.open())
			.solution((result.solution() != null)
					? new io.oea.api.generated.model.DocumentRevision().solutionId(result.solution().solutionId())
						.name(result.solution().name())
					: null));
	}

	@Override
	public ResponseEntity<DocumentChapter> restoreDocumentChapter(Integer id, UUID collectionId, UUID chapterId,
			String ifMatch, DocumentChapterRestore request, String locale) {
		return chapter(this.documentation.restore(principal(), id, collectionId, chapterId, request.getVersion(),
				locale(locale), IfMatch.expectedVersion(ifMatch)));
	}

	/** The locale of the request, which has to be one the contract names. */
	public static String locale(String locale) {
		if (locale != null && !LOCALES.contains(locale)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The locale is not supported.");
		}
		return locale;
	}

	private static ResponseEntity<DocumentChapter> chapter(EntityDocumentation.Chapter chapter) {
		return ResponseEntity.ok().eTag("\"" + chapter.version() + "\"").body(chapterBody(chapter));
	}

	/** The chapter as the contract has it. */
	public static DocumentChapter chapterBody(EntityDocumentation.Chapter chapter) {
		return (new DocumentChapter().id(chapter.id())
				.documentVersion(Math.toIntExact(chapter.documentVersion()))
				.parentId(chapter.parentId())
				.position(chapter.position())
				.title(chapter.title())
				.alias(chapter.alias())
				.content(chapter.content())
				.written(chapter.written())
				.version(Math.toIntExact(chapter.version()))
				.templateId(chapter.templateId())
				.prompt(chapter.prompt()));
	}

	private static ResponseEntity<EntityDocument> versioned(HttpStatus status, EntityDocumentation.Document document) {
		return ResponseEntity.status(status)
			.eTag("\"" + document.version() + "\"")
			.body(documentBody(document, false));
	}

	/**
	 * The document as the contract has it; the portal sees no templates to add and no revising solution, so
	 * {@code availableTemplates} and {@code revisedIn} are empty there.
	 */
	public static EntityDocument documentBody(EntityDocumentation.Document document, boolean portal) {
		return (new EntityDocument().entityId(document.entityId())
				.collectionId(document.collectionId())
				.collectionName(document.collectionName())
				.version(Math.toIntExact(document.version()))
				.readOnly(document.readOnly())
				.readOnlyReason(documentReason(document.readOnlyReason()))
				.progress(progress(document.progress()))
				.chapters(document.chapters()
					.stream()
					.map((node) -> new DocumentChapterNode(node.id(), node.parentId(), node.position(), node.title(),
							node.alias(), node.written(), Math.toIntExact(node.version()), node.templateId(), node.prompt()))
					.toList())
				.availableTemplates(portal ? java.util.List.of()
						: document.availableTemplates()
							.stream()
							.map((template) -> new AvailableChapterTemplate(template.id(), template.title(),
									template.prompt()))
							.toList())
				.revisedIn(portal ? java.util.List.<io.oea.api.generated.model.DocumentRevision>of()
						: document.revisedIn()
					.stream()
					.map((revision) -> new io.oea.api.generated.model.DocumentRevision().solutionId(revision.solutionId())
						.name(revision.name()))
					.toList()));
	}

	private static DocumentProgress progress(EntityDocumentation.Progress progress) {
		return new DocumentProgress().written(progress.written()).total(progress.total());
	}

	private static EntityDocument.ReadOnlyReasonEnum documentReason(String reason) {
		return (reason != null) ? EntityDocument.ReadOnlyReasonEnum.fromValue(reason) : null;
	}

	private static EntityDocumentSummary.ReadOnlyReasonEnum summaryReason(String reason) {
		return (reason != null) ? EntityDocumentSummary.ReadOnlyReasonEnum.fromValue(reason) : null;
	}

	private static DocumentChapterAuthor author(EntityDocumentation.Author author) {
		return new DocumentChapterAuthor().id(author.id()).name(author.name());
	}

	private static OeaPrincipal principal() {
		return ((OeaAuthentication) SecurityContextHolder.getContext().getAuthentication()).getPrincipal();
	}

}
