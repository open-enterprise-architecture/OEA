package io.oea.api.collaboration;

import io.oea.api.IfMatch;
import io.oea.api.generated.CollaborationApi;
import io.oea.api.generated.model.CollaborationValueToken;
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

	public CollaborationController(Diagrams diagrams, CollaborationProperties properties,
			CollaborationHandler handler, @Value("${oea.security.cors.allowed-origins:}") List<String> allowedOrigins,
			CollaborationValues values, DiagramHistory history, CollaborationVersionWindows settings) {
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
				version.lastSeq());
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
