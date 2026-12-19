package io.oea.api.collaboration;

import io.oea.api.IfMatch;
import io.oea.api.generated.model.*;
import io.oea.app.diagram.collaboration.*;
import io.oea.api.generated.CollaborationApi;
import io.oea.api.generated.model.CollaborationValueToken;
import io.oea.api.generated.model.CommentThread;
import io.oea.api.generated.model.CommentThreadList;
import io.oea.api.generated.model.CommentThreadSummary;
import io.oea.api.generated.model.MentionablePerson;
import io.oea.api.generated.model.MentionablePersonList;
import io.oea.api.generated.model.ThreadAnchor;
import io.oea.api.generated.model.ThreadComment;
import io.oea.api.generated.model.ThreadCommentInput;
import io.oea.api.generated.model.ThreadCreate;
import io.oea.api.generated.model.ThreadStatusChange;
import io.oea.app.diagram.collaboration.CommentThreads;
import io.oea.api.generated.model.CollaborationValueUpload;
import io.oea.api.generated.model.CollaborationVersionSettings;
import io.oea.api.generated.model.DiagramHistoryOperation;
import io.oea.api.generated.model.DiagramHistoryPage;
import io.oea.api.generated.model.DiagramHistoryVersionDetail;
import io.oea.api.generated.model.EntityHistoryActor;
import io.oea.app.diagram.collaboration.CollaborationValueTokens;
import io.oea.app.diagram.collaboration.CollaborationValues;
import io.oea.app.diagram.collaboration.CollaborationVersionWindows;
import io.oea.app.diagram.collaboration.DiagramHistory;
import java.time.ZoneOffset;
import io.oea.app.diagram.Diagrams;
import io.oea.app.diagram.collaboration.CollaborationHandler;
import io.oea.app.diagram.collaboration.CollaborationProperties;
import io.oea.app.security.OeaPrincipal;
import io.oea.config.security.CsrfOriginFilter;
import io.oea.config.security.OeaAuthentication;
import io.oea.config.security.Problems;
import jakarta.annotation.PostConstruct;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.socket.server.HandshakeFailureException;
import org.springframework.web.socket.server.support.DefaultHandshakeHandler;

/**
 * The WebSocket upgrade of the collaboration session (US-161, design D1 of us-161-collaboration-presence).
 * The handshake is a contract operation, so it passes the filter chain and the contract-driven
 * authorization like every other call; here follow the checks that are specific to the session, in the
 * order of the contract, before the upgrade. The controller answers itself and returns no body.
 */
@RestController
public class CollaborationController implements CollaborationApi {

	private final Diagrams diagrams;

	private final CollaborationProperties properties;

	private final CollaborationHandler handler;

	private final List<String> allowedOrigins;

	private final DefaultHandshakeHandler handshake = new DefaultHandshakeHandler();

	private final CollaborationValues values;

	private final DiagramHistory history;

	private final CollaborationVersionWindows settings;

	private final CommentThreads threads;

	private final DiagramCheckpoints checkpoints;

	private final DiagramComparisons comparisons;

	private final DiagramRestores restores;

	public CollaborationController(Diagrams diagrams, CollaborationProperties properties,
			CollaborationHandler handler, @Value("${oea.security.cors.allowed-origins:}") List<String> allowedOrigins,
			CollaborationValues values, DiagramHistory history, CollaborationVersionWindows settings,
			CommentThreads threads, DiagramCheckpoints checkpoints, DiagramComparisons comparisons, DiagramRestores restores) {
		this.checkpoints = checkpoints;
		this.comparisons = comparisons;
		this.restores = restores;
		this.threads = threads;
		this.values = values;
		this.history = history;
		this.settings = settings;
		this.diagrams = diagrams;
		this.properties = properties;
		this.handler = handler;
		this.allowedOrigins = List.copyOf(allowedOrigins);
		this.handshake.setSupportedProtocols(CollaborationHandler.SUBPROTOCOL);
	}

	@PostConstruct
	void start() {
		this.handshake.start();
	}

	@Override
	public ResponseEntity<Void> getDiagramCollaboration(UUID id) {
		ServletRequestAttributes attributes = (ServletRequestAttributes) RequestContextHolder
			.currentRequestAttributes();
		HttpServletRequest request = attributes.getRequest();
		HttpServletResponse response = attributes.getResponse();
		try {
			handshake(id, request, response);
		}
		catch (IOException ex) {
			throw new java.io.UncheckedIOException(ex);
		}
		// the response is written; a null entity tells Spring MVC that the request is handled
		return null;
	}

	@Override
	public ResponseEntity<CollaborationValueToken> uploadCollaborationValue(UUID id, CollaborationValueUpload request) {
		CollaborationValueTokens.Issued issued = this.values.upload(principal(), id, request.getEntityId(),
				request.getPropertyDefId(), request.getValue());
		return ResponseEntity.status(201)
			.body(new CollaborationValueToken(issued.token(), issued.expiresAt().atOffset(ZoneOffset.UTC)));
	}

	@Override
	public ResponseEntity<DiagramCheckpointList> listDiagramCheckpoints(UUID id) {
		DiagramCheckpoints.Listing listing = this.checkpoints.list(id);
		return ResponseEntity.ok(new DiagramCheckpointList(listing.items().stream().map(CollaborationController::checkpoint).toList(),
				listing.reconstructableFromSeq()));
	}

	@Override
	public ResponseEntity<DiagramCheckpoint> createDiagramCheckpoint(UUID id, DiagramCheckpointInput input) {
		DiagramCheckpoints.Item created = this.checkpoints.create(principal(), id, input.getName());
		return ResponseEntity.status(201).eTag(IfMatch.etag(created.version())).body(checkpoint(created));
	}

	@Override
	public ResponseEntity<DiagramCheckpoint> renameDiagramCheckpoint(UUID id, UUID checkpointId, String ifMatch,
			DiagramCheckpointInput input) {
		DiagramCheckpoints.Item renamed = this.checkpoints.rename(principal(), id, checkpointId, IfMatch.expectedVersion(ifMatch),
				input.getName());
		return ResponseEntity.ok().eTag(IfMatch.etag(renamed.version())).body(checkpoint(renamed));
	}

	@Override
	public ResponseEntity<DiagramComparison> compareDiagramState(UUID id, UUID checkpointId, Long versionId) {
		DiagramComparisons.Comparison result = this.comparisons.compare(principal(), id, checkpointId, versionId);
		return ResponseEntity.ok(new DiagramComparison(result.operationSeq(), result.differenceCount(),
				result.shapes().stream().map(CollaborationController::layout).toList(),
				result.edges().stream().map(CollaborationController::layout).toList(),
				result.lines().stream().map(CollaborationController::layout).toList(),
				result.notes().stream().map(CollaborationController::layout).toList(),
				result.entities().stream().map(CollaborationController::entity).toList()));
	}

	@Override
	public ResponseEntity<DiagramRestorePreview> previewDiagramRestore(UUID id, DiagramRestoreRequest request) {
		DiagramRestores.Preview p = this.restores.preview(principal(), id, request.getCheckpointId(), request.getVersionId());
		return ResponseEntity.ok(new DiagramRestorePreview(p.diagramVersion(), p.previewDigest(), p.operationCount(),
				p.layout().stream().map((count) -> new DiagramRestoreLayoutCount(
						DiagramRestoreLayoutCount.KindEnum.fromValue(count.kind()), count.added(), count.removed(), count.changed())).toList(),
				p.layoutElements().stream().map(CollaborationController::layout).toList(),
				p.attributes().stream().map((a) -> new DiagramRestoreAttribute(a.entityId(), a.name(),
						DiagramRestoreAttribute.KindEnum.fromValue(a.kind()), a.attribute(), plain(a.currentValue()),
						plain(a.restoredValue()))).toList(),
				p.deletions().stream().map(CollaborationController::restoreEntity).toList(),
				p.restorations().stream().map(CollaborationController::restoreEntity).toList(),
				p.otherDiagrams().stream().map((d) -> new DiagramRestoreOtherDiagram(d.id(), d.name())).toList(),
				p.otherDiagramCount(), p.skipped().stream().map(CollaborationController::skipped).toList()));
	}

	@Override
	public ResponseEntity<DiagramRestoreResult> restoreDiagramState(UUID id, String ifMatch, DiagramRestoreRequest request) {
		DiagramRestores.Result r = this.restores.restore(principal(), id, request.getCheckpointId(), request.getVersionId(),
				IfMatch.expectedVersion(ifMatch), request.getPreviewDigest());
		return ResponseEntity.ok().eTag(IfMatch.etag((int) r.diagramVersion()))
			.body(new DiagramRestoreResult(r.diagramVersion(), r.firstSeq(), r.lastSeq(), r.operationCount(),
					r.skipped().stream().map(CollaborationController::skipped).toList()));
	}

	private static DiagramCheckpoint checkpoint(DiagramCheckpoints.Item c) {
		return new DiagramCheckpoint(c.id(), c.name(), c.operationSeq(), c.version(),
				new EntityHistoryActor(c.createdBy(), c.createdByName()), c.createdAt().atOffset(ZoneOffset.UTC),
				(c.renamedBy() == null) ? null : new EntityHistoryActor(c.renamedBy(), c.renamedByName()),
				(c.renamedAt() == null) ? null : c.renamedAt().atOffset(ZoneOffset.UTC));
	}

	private static Object plain(tools.jackson.databind.JsonNode node) {
		return (node == null || node.isNull()) ? null : DiagramOperations.MAPPER.convertValue(node, Object.class);
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> plainMap(tools.jackson.databind.JsonNode node) {
		return (node == null) ? null : DiagramOperations.MAPPER.convertValue(node, Map.class);
	}

	private static DiagramAttributeDifference attribute(DiagramComparisons.AttrDiff a) {
		return new DiagramAttributeDifference(a.attribute(), plain(a.oldValue()), plain(a.newValue()), a.throughDiagram());
	}

	private static DiagramLayoutDifference layout(DiagramComparisons.LayoutDiff d) {
		return new DiagramLayoutDifference(d.id(), DiagramLayoutDifference.KindEnum.fromValue(d.kind()),
				DiagramLayoutDifference.ChangeEnum.fromValue(d.change()), d.label(), d.entityId(), d.throughDiagram(),
				plainMap(d.old()), plainMap(d.current()), d.attributes().stream().map(CollaborationController::attribute).toList());
	}

	private static DiagramEntityDifference entity(DiagramComparisons.EntityDiff d) {
		return new DiagramEntityDifference(d.id(), DiagramEntityDifference.KindEnum.fromValue(d.kind()),
				DiagramEntityDifference.ChangeEnum.fromValue(d.change()), d.name(), d.throughDiagram(),
				d.attributes().stream().map(CollaborationController::attribute).toList());
	}

	private static DiagramRestoreEntity restoreEntity(DiagramRestores.EntityRef e) {
		return new DiagramRestoreEntity(e.entityId(), e.name(), DiagramRestoreEntity.KindEnum.fromValue(e.kind()));
	}

	private static DiagramRestoreSkipped skipped(DiagramRestores.Skipped s) {
		return new DiagramRestoreSkipped(DiagramRestoreSkipReason.fromValue(s.reason()), s.entityId(), s.name(), s.attribute());
	}

	@Override
	public ResponseEntity<DiagramHistoryPage> listDiagramHistory(UUID id, Integer limit, String cursor) {
		DiagramHistory.VersionPage page = this.history.list(id, limit, cursor);
		return ResponseEntity.ok(new DiagramHistoryPage(page.versions().stream().map(CollaborationController::version).toList(),
				page.nextCursor()));
	}

	@Override
	public ResponseEntity<DiagramHistoryVersionDetail> getDiagramHistoryVersion(UUID id, Long versionId, String cursor) {
		DiagramHistory.VersionDetail detail = this.history.version(principal(), id, versionId, cursor);
		return ResponseEntity.ok(new DiagramHistoryVersionDetail(version(detail.version()),
				detail.operations().stream().map((operation) -> {
					DiagramHistoryOperation result = new DiagramHistoryOperation(operation.serverSeq(), operation.kind(),
							DiagramHistoryOperation.TargetTypeEnum.fromValue(operation.targetType()), operation.targetId(),
							operation.attribute(), operation.oldValue(), operation.newValue(),
							operation.appliedAt().atOffset(ZoneOffset.UTC), operation.undoOf());
					return result;
				}).toList(), detail.nextCursor()));
	}

	@Override
	public ResponseEntity<CollaborationVersionSettings> getCollaborationVersionSettings() {
		return settingsResponse(this.settings.view());
	}

	@Override
	public ResponseEntity<CollaborationVersionSettings> updateCollaborationVersionSettings(String ifMatch,
			CollaborationVersionSettings request) {
		return settingsResponse(this.settings.update(principal(), IfMatch.expectedVersion(ifMatch),
				request.getIdleMinutes(), request.getMaxMinutes()));
	}

	private static ResponseEntity<CollaborationVersionSettings> settingsResponse(CollaborationVersionWindows.Windows settings) {
		return ResponseEntity.ok()
			.eTag(IfMatch.etag(settings.version()))
			.body(new CollaborationVersionSettings(settings.idleMinutes(), settings.maxMinutes()).version(settings.version()));
	}

	private static io.oea.api.generated.model.DiagramHistoryVersion version(DiagramHistory.Version version) {
		return new io.oea.api.generated.model.DiagramHistoryVersion(version.id(),
				new EntityHistoryActor(version.personId(), version.personName()),
				version.openedAt().atOffset(ZoneOffset.UTC), version.lastOperationAt().atOffset(ZoneOffset.UTC),
				(version.closedAt() == null) ? null : version.closedAt().atOffset(ZoneOffset.UTC),
				io.oea.api.generated.model.DiagramHistoryVersion.ObjectTypeEnum.fromValue(version.objectType()),
				version.objectId(), version.objectName(), version.operationCount(), version.open(), version.firstSeq(),
				version.lastSeq(), (version.restore() == null) ? null
						: new io.oea.api.generated.model.DiagramHistoryVersionRestore(version.restore().checkpointName(),
								version.restore().versionId()));
	}

	// ---- comment threads (US-165) -------------------------------------------------------------------------------------

	@Override
	public ResponseEntity<CommentThreadList> listDiagramThreads(UUID id, String status) {
		if (!"open".equals(status) && !"all".equals(status)) {
			throw new io.oea.app.shared.InvalidRequestFieldException("status", "The status is open or all.");
		}
		return ResponseEntity.ok(new CommentThreadList(
				this.threads.list(principal(), id, "open".equals(status)).stream().map(CollaborationController::summary).toList()));
	}

	@Override
	public ResponseEntity<CommentThread> getDiagramThread(UUID id, UUID threadId) {
		return ResponseEntity.ok(thread(this.threads.get(principal(), id, threadId)));
	}

	@Override
	public ResponseEntity<CommentThread> createDiagramThread(UUID id, ThreadCreate request) {
		ThreadAnchor anchor = request.getAnchor();
		CommentThreads.Thread created = this.threads.create(principal(), id, anchor.getKind().getValue(), anchor.getTargetId(),
				anchor.getX(), anchor.getY(), request.getText(), mentions(request.getMentions()));
		return ResponseEntity.status(201).body(thread(created));
	}

	@Override
	public ResponseEntity<ThreadComment> addThreadComment(UUID id, UUID threadId, ThreadCommentInput request) {
		return ResponseEntity.status(201)
			.body(comment(this.threads.addComment(principal(), id, threadId, request.getText(), mentions(request.getMentions()))));
	}

	@Override
	public ResponseEntity<ThreadComment> editThreadComment(UUID id, UUID threadId, UUID commentId, ThreadCommentInput request) {
		return ResponseEntity.ok(comment(this.threads.editComment(principal(), id, threadId, commentId, request.getText(),
				mentions(request.getMentions()))));
	}

	@Override
	public ResponseEntity<Void> deleteThreadComment(UUID id, UUID threadId, UUID commentId) {
		this.threads.deleteComment(principal(), id, threadId, commentId);
		return ResponseEntity.noContent().build();
	}

	@Override
	public ResponseEntity<CommentThreadSummary> setDiagramThreadStatus(UUID id, UUID threadId, ThreadStatusChange request) {
		return ResponseEntity.ok(summary(this.threads.setStatus(principal(), id, threadId, request.getStatus().getValue())));
	}

	@Override
	public ResponseEntity<MentionablePersonList> listMentionablePersons(UUID id, String q) {
		return ResponseEntity.ok(new MentionablePersonList(
				this.threads.mentionable(principal(), id, q).stream().map(CollaborationController::mentionable).toList()));
	}

	private static List<Long> mentions(java.util.Collection<Long> mentions) {
		return (mentions == null) ? List.of() : List.copyOf(mentions);
	}

	private static MentionablePerson mentionable(CommentThreads.Person person) {
		return new MentionablePerson(person.id(), person.name());
	}

	private static EntityHistoryActor actor(CommentThreads.Person person) {
		return (person == null) ? null : new EntityHistoryActor(person.id(), person.name());
	}

	private static CommentThreadSummary summary(CommentThreads.Summary summary) {
		return new CommentThreadSummary(summary.id(), anchor(summary.anchor()), summary.detached(),
				CommentThreadSummary.StatusEnum.fromValue(summary.status()), actor(summary.resolvedBy()),
				(summary.resolvedAt() == null) ? null : summary.resolvedAt().atOffset(ZoneOffset.UTC), actor(summary.author()),
				summary.firstCommentAt().atOffset(ZoneOffset.UTC), summary.commentCount(), summary.createdAt().atOffset(ZoneOffset.UTC),
				summary.updatedAt().atOffset(ZoneOffset.UTC));
	}

	private static ThreadAnchor anchor(CommentThreads.Anchor anchor) {
		return new ThreadAnchor(ThreadAnchor.KindEnum.fromValue(anchor.kind()), anchor.x(), anchor.y())
			.targetId(anchor.targetId());
	}

	private static ThreadComment comment(CommentThreads.Comment comment) {
		return new ThreadComment(comment.id(), actor(comment.author()), comment.text(),
				comment.mentions().stream().map(CollaborationController::mentionable).toList(),
				comment.createdAt().atOffset(ZoneOffset.UTC),
				(comment.editedAt() == null) ? null : comment.editedAt().atOffset(ZoneOffset.UTC), comment.deleted());
	}

	private static CommentThread thread(CommentThreads.Thread thread) {
		CommentThreads.Summary summary = thread.summary();
		return new CommentThread(summary.id(), anchor(summary.anchor()), summary.detached(),
				CommentThread.StatusEnum.fromValue(summary.status()), actor(summary.resolvedBy()),
				(summary.resolvedAt() == null) ? null : summary.resolvedAt().atOffset(ZoneOffset.UTC), actor(summary.author()),
				summary.firstCommentAt().atOffset(ZoneOffset.UTC), summary.commentCount(), summary.createdAt().atOffset(ZoneOffset.UTC),
				summary.updatedAt().atOffset(ZoneOffset.UTC),
				thread.comments().stream().map(CollaborationController::comment).toList());
	}

	private static OeaPrincipal principal() {
		return ((OeaAuthentication) SecurityContextHolder.getContext().getAuthentication()).getPrincipal();
	}

	private void handshake(UUID id, HttpServletRequest request, HttpServletResponse response) throws IOException {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		OeaAuthentication session = (OeaAuthentication) authentication;
		OeaPrincipal principal = session.getPrincipal();
		if (session.bearer() || principal.type() == OeaPrincipal.Type.SERVICE_ACCOUNT) {
			Problems.write(response, HttpServletResponse.SC_FORBIDDEN, "forbidden", "Forbidden");
			return;
		}
		String origin = request.getHeader("Origin");
		if (origin == null || !CsrfOriginFilter.originAllowed(request, origin, this.allowedOrigins)) {
			Problems.write(response, HttpServletResponse.SC_FORBIDDEN, "csrf-rejected", "Request rejected");
			return;
		}
		if (!this.properties.enabled() || !this.diagrams.exists(id)) {
			Problems.write(response, HttpServletResponse.SC_NOT_FOUND, "not-found", "Not found");
			return;
		}
		if (!upgradeRequested(request) || !offersSubprotocol(request)) {
			Problems.write(response, HttpServletResponse.SC_BAD_REQUEST, "validation-failed", "Invalid request");
			return;
		}
		Map<String, Object> attributes = new HashMap<>();
		attributes.put(CollaborationHandler.PRINCIPAL, principal);
		attributes.put(CollaborationHandler.DIAGRAM_ID, id);
		try {
			this.handshake.doHandshake(new ServletServerHttpRequest(request), new ServletServerHttpResponse(response),
					this.handler, attributes);
		}
		catch (HandshakeFailureException ex) {
			if (!response.isCommitted()) {
				Problems.write(response, HttpServletResponse.SC_BAD_REQUEST, "validation-failed", "Invalid request");
			}
		}
	}

	private static boolean upgradeRequested(HttpServletRequest request) {
		return "websocket".equalsIgnoreCase(request.getHeader("Upgrade"))
				&& tokens(Collections.list(request.getHeaders("Connection"))).contains("upgrade")
				&& request.getHeader("Sec-WebSocket-Key") != null;
	}

	private static boolean offersSubprotocol(HttpServletRequest request) {
		return tokens(Collections.list(request.getHeaders("Sec-WebSocket-Protocol")))
			.contains(CollaborationHandler.SUBPROTOCOL);
	}

	/** The comma-separated values of the header lines, lower case. */
	private static List<String> tokens(List<String> lines) {
		return lines.stream()
			.flatMap((line) -> Arrays.stream(line.split(",")))
			.map((token) -> token.strip().toLowerCase(Locale.ROOT))
			.toList();
	}

}
