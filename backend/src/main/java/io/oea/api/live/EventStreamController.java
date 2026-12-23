package io.oea.api.live;

import io.oea.api.generated.EventsApi;
import io.oea.app.live.EventStreams;
import io.oea.app.live.EventStreams.Admission;
import io.oea.app.live.EventStreams.Reserved;
import io.oea.app.live.LiveProperties;
import io.oea.app.live.StreamAccess;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.PermissionDeniedException;
import io.oea.config.security.CsrfOriginFilter;
import io.oea.config.security.OeaAuthentication;
import io.oea.config.security.Problems;
import jakarta.servlet.AsyncContext;
import jakarta.servlet.AsyncEvent;
import jakarta.servlet.AsyncListener;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * The event stream (US-167, design D1 of us-167-live-views). It is a contract operation, so it passes the
 * filter chain and the contract-driven authorization once; here follow the checks specific to the stream, in
 * the order of the contract. The controller starts the asynchronous context on the raw request, answers
 * itself and returns no body, as the handshake of the collaboration session does.
 */
@RestController
public class EventStreamController implements EventsApi {

	private final EventStreams streams;

	private final LiveProperties properties;

	private final StreamAccess access;

	private final List<String> allowedOrigins;

	public EventStreamController(EventStreams streams, LiveProperties properties, StreamAccess access,
			@Value("${oea.security.cors.allowed-origins:}") List<String> allowedOrigins) {
		this.streams = streams;
		this.properties = properties;
		this.access = access;
		this.allowedOrigins = List.copyOf(allowedOrigins);
	}

	@Override
	public ResponseEntity<String> getEventStream() {
		ServletRequestAttributes attributes = (ServletRequestAttributes) RequestContextHolder
			.currentRequestAttributes();
		HttpServletRequest request = attributes.getRequest();
		HttpServletResponse response = attributes.getResponse();
		try {
			open(request, response);
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
		// the response is written or the stream is open; a null entity tells Spring MVC that it is handled
		return null;
	}

	private void open(HttpServletRequest request, HttpServletResponse response) throws IOException {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		OeaAuthentication session = (OeaAuthentication) authentication;
		OeaPrincipal principal = session.getPrincipal();
		if (session.bearer() || principal.type() == OeaPrincipal.Type.SERVICE_ACCOUNT) {
			// audited as every denial
			throw new PermissionDeniedException();
		}
		String origin = request.getHeader("Origin");
		if (origin != null && !CsrfOriginFilter.originAllowed(request, origin, this.allowedOrigins)) {
			Problems.write(response, HttpServletResponse.SC_FORBIDDEN, "csrf-rejected", "Request rejected");
			return;
		}
		if (!this.properties.enabled()) {
			Problems.write(response, HttpServletResponse.SC_NOT_FOUND, "not-found", "Not found");
			return;
		}
		Reserved reserved = this.streams.reserve(principal.sessionId());
		if (reserved.admission() == Admission.SESSION_LIMIT) {
			response.setHeader("Retry-After", "30");
			Problems.write(response, 429, "limit-reached", "Too many streams");
			return;
		}
		if (reserved.admission() == Admission.INSTANCE_LIMIT) {
			response.setHeader("Retry-After", "30");
			Problems.write(response, HttpServletResponse.SC_SERVICE_UNAVAILABLE, "limit-reached", "Too many streams");
			return;
		}
		StreamAccess.Handle opened = null;
		try {
			response.setStatus(HttpServletResponse.SC_OK);
			response.setContentType("text/event-stream");
			response.setCharacterEncoding("UTF-8");
			response.setHeader("Cache-Control", "no-store");
			response.setHeader("X-Accel-Buffering", "no");
			// the headers go out before the stream is known to the hub, whose writer uses the same response;
			// a change committed now is still announced, because the hub waits for its window
			response.flushBuffer();
			AsyncContext async = request.startAsync(request, response);
			async.setTimeout(0);
			StreamAccess.Handle stream = opened = this.access.attach(reserved.reservation(), principal, new ServletOutput(async, response));
			async.addListener(new AsyncListener() {
				@Override
				public void onComplete(AsyncEvent event) {
					stream.close();
				}

				@Override
				public void onTimeout(AsyncEvent event) {
					stream.close();
				}

				@Override
				public void onError(AsyncEvent event) {
					stream.close();
				}

				@Override
				public void onStartAsync(AsyncEvent event) {
				}
			});
		}
		catch (IOException | RuntimeException ex) {
			if (opened != null) {
				opened.close();
			}
			this.streams.release(reserved.reservation());
			throw ex;
		}
	}

	/** The servlet response as the output of a stream. */
	private static final class ServletOutput implements StreamAccess.Output {

		private final AsyncContext async;

		private final HttpServletResponse response;

		private ServletOutput(AsyncContext async, HttpServletResponse response) {
			this.async = async;
			this.response = response;
		}

		@Override
		public void write(String text) throws IOException {
			this.response.getOutputStream().write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
			this.response.getOutputStream().flush();
		}

		@Override
		public void close() {
			try {
				this.async.complete();
			}
			catch (RuntimeException ex) {
				// already completed
			}
		}

	}

}
