package io.oea.app.rendering;

import io.oea.app.metamodel.MetamodelChangeException;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.Sessions;
import io.oea.app.shared.ConflictException;
import io.oea.app.shared.InvalidAccessRequestException;
import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import io.oea.core.rendering.DiagramRenderingSettingsStore;
import io.oea.core.rendering.DiagramRenderingSettingsStore.Settings;
import io.oea.infrastructure.outbound.OutboundFailure;
import io.oea.infrastructure.outbound.OutboundHttp;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The settings of the diagram rendering and the PlantUML proxy (design D1 to D3 and D8 of
 * us-078-plantuml-drawio): the PlantUML server URL with its allowed internal hosts and the Draw.io editor
 * URL with its entity search switch (us-077-drawio-entity-search D5), audited, the test of a server URL and the rendering of PlantUML source through the server under the
 * outbound request controls. The permissions are checked from the contract.
 */
@Service
public class DiagramRendering {

	/** The fixed diagram of the connection test. */
	static final String TEST_DIAGRAM = "@startuml\nAlice -> Bob: test\n@enduml";

	private static final Logger LOG = LoggerFactory.getLogger(DiagramRendering.class);

	private final DiagramRenderingSettingsStore store;

	private final OutboundHttp outbound;

	private final AuditWriter audit;

	private final Clock clock;

	private final ApplicationEventPublisher events;

	DiagramRendering(DiagramRenderingSettingsStore store, OutboundHttp outbound, AuditWriter audit, Clock clock,
			ApplicationEventPublisher events) {
		this.store = store;
		this.outbound = outbound;
		this.audit = audit;
		this.clock = clock;
		this.events = events;
	}

	/** The settings with their version. */
	public record Values(String plantumlServerUrl, List<String> allowedHosts, String drawioEditorUrl,
			boolean drawioEntitySearch, long version) {
	}

	/** What the rendering offers to readers. */
	public record Capabilities(boolean plantuml, String drawioEditorUrl, boolean drawioEntitySearch) {
	}

	/** The result of a connection test: {@code reason} is {@code null} on success. */
	public record TestResult(boolean ok, String reason) {
	}

	/** Published after a committed change of the settings. */
	public record SettingsChanged(long version, String drawioEditorUrl) {
	}

	/** The PlantUML server is not configured (409 {@code rendering-not-configured}). */
	public static class NotConfiguredException extends ConflictException {

		public NotConfiguredException() {
			super("No PlantUML server is configured.");
		}

		@Override
		public String type() {
			return "rendering-not-configured";
		}

		@Override
		public String title() {
			return "Rendering not configured";
		}

	}

	/** The server could not render the source (502 {@code rendering-failed}). */
	public static class RenderingFailedException extends RuntimeException {

		private final String reason;

		RenderingFailedException(String reason) {
			super("The PlantUML server could not render the source: " + reason + ".");
			this.reason = reason;
		}

		public String reason() {
			return this.reason;
		}

	}

	@Transactional(readOnly = true)
	public Values get() {
		return values(this.store.get());
	}

	@Transactional(readOnly = true)
	public Capabilities capabilities() {
		Settings settings = this.store.get();
		return new Capabilities(settings.plantumlServerUrl() != null, settings.drawioEditorUrl(),
				settings.drawioEntitySearch() && settings.drawioEditorUrl() != null);
	}

	/**
	 * Sets the four values with the expected version and audits {@code settings.diagram-rendering-changed}
	 * with the old and new values of the changed fields. A write that changes nothing keeps the version and
	 * audits nothing (the version is still checked).
	 * @throws MetamodelChangeException without an expected version (428) or with a stale one (412)
	 * @throws InvalidAccessRequestException naming the field of a rule violation (422)
	 */
	@Transactional
	public Values update(OeaPrincipal principal, String plantumlServerUrl, List<String> allowedHosts,
			String drawioEditorUrl, boolean drawioEntitySearch, Long expectedVersion) {
		Settings current = this.store.lock();
		if (expectedVersion == null) {
			throw MetamodelChangeException.preconditionRequired("diagram rendering settings");
		}
		if (expectedVersion != current.version()) {
			throw MetamodelChangeException.staleVersion("diagram rendering settings", (int) current.version());
		}
		List<String> hosts = RenderingUrlRules.hosts(allowedHosts);
		String plantuml = RenderingUrlRules.blankToNull(plantumlServerUrl);
		if (plantuml != null) {
			RenderingUrlRules.plantumlUrl(plantuml, hosts);
		}
		String drawio = RenderingUrlRules.blankToNull(drawioEditorUrl);
		if (drawio != null) {
			drawio = RenderingUrlRules.drawioOrigin(drawio);
		}
		if (drawioEntitySearch && drawio == null) {
			throw new InvalidAccessRequestException("drawioEntitySearch",
					"The entity search in Draw.io labels needs a Draw.io editor URL.");
		}
		Map<String, Object> oldValues = new LinkedHashMap<>();
		Map<String, Object> newValues = new LinkedHashMap<>();
		if (!java.util.Objects.equals(current.plantumlServerUrl(), plantuml)) {
			oldValues.put("plantumlServerUrl", current.plantumlServerUrl());
			newValues.put("plantumlServerUrl", plantuml);
		}
		if (!current.allowedHosts().equals(hosts)) {
			oldValues.put("allowedHosts", current.allowedHosts());
			newValues.put("allowedHosts", hosts);
		}
		if (!java.util.Objects.equals(current.drawioEditorUrl(), drawio)) {
			oldValues.put("drawioEditorUrl", current.drawioEditorUrl());
			newValues.put("drawioEditorUrl", drawio);
		}
		if (current.drawioEntitySearch() != drawioEntitySearch) {
			oldValues.put("drawioEntitySearch", current.drawioEntitySearch());
			newValues.put("drawioEntitySearch", drawioEntitySearch);
		}
		if (newValues.isEmpty()) {
			return values(current);
		}
		Settings updated = this.store.update(plantuml, hosts, drawio, drawioEntitySearch, principal.personId(), this.clock.instant());
		this.audit.append(new AuditEvent("settings.diagram-rendering-changed", AuditEvent.Category.SECURITY,
				AuditEvent.Severity.HIGH, AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API, Sessions.actor(principal),
				"diagram-rendering", "1", Map.of("old", oldValues, "new", newValues)));
		this.events.publishEvent(new SettingsChanged(updated.version(), updated.drawioEditorUrl()));
		return values(updated);
	}

	/**
	 * Renders a fixed diagram at the given, possibly unsaved server (REQ-178).
	 * @throws InvalidAccessRequestException naming the field of a rule violation (422)
	 */
	public TestResult testPlantuml(String plantumlServerUrl, List<String> allowedHosts) {
		List<String> hosts = RenderingUrlRules.hosts(allowedHosts);
		String url = RenderingUrlRules.blankToNull(plantumlServerUrl);
		if (url == null) {
			throw new InvalidAccessRequestException("plantumlServerUrl", "The PlantUML server URL is required.");
		}
		RenderingUrlRules.plantumlUrl(url, hosts);
		try {
			post(url, TEST_DIAGRAM, hosts);
			return new TestResult(true, null);
		}
		catch (OutboundFailure ex) {
			LOG.warn("PlantUML test failed: {}", ex.reason().code());
			return new TestResult(false, ex.reason().code());
		}
	}

	/**
	 * Renders PlantUML source through the configured server.
	 * @throws NotConfiguredException without a server
	 * @throws InvalidAccessRequestException for an include or import directive (422); nothing is sent
	 * @throws RenderingFailedException when the server could not render
	 */
	public String renderPlantuml(String source) {
		Settings settings = this.store.get();
		if (settings.plantumlServerUrl() == null) {
			throw new NotConfiguredException();
		}
		if (hasForbiddenDirective(source)) {
			throw new InvalidAccessRequestException("source",
					"The source holds an include or import directive, which is not allowed.");
		}
		try {
			return new String(post(settings.plantumlServerUrl(), source, settings.allowedHosts()),
					StandardCharsets.UTF_8);
		}
		catch (OutboundFailure ex) {
			LOG.warn("PlantUML rendering failed: {}", ex.reason().code());
			throw new RenderingFailedException(ex.reason().code());
		}
	}

	/** A line that starts, after whitespace, with {@code !include} (also {@code !includeurl} and so on) or {@code !import}. */
	static boolean hasForbiddenDirective(String source) {
		return source.lines().map((line) -> line.stripLeading().toLowerCase(Locale.ROOT))
			.anyMatch((line) -> line.startsWith("!include") || line.startsWith("!import"));
	}

	private byte[] post(String serverUrl, String source, List<String> hosts) {
		String base = serverUrl.endsWith("/") ? serverUrl.substring(0, serverUrl.length() - 1) : serverUrl;
		return this.outbound.postText(URI.create(base + "/svg"), source, hosts, "image/svg+xml");
	}

	private static Values values(Settings settings) {
		return new Values(settings.plantumlServerUrl(), settings.allowedHosts(), settings.drawioEditorUrl(),
				settings.drawioEntitySearch(), settings.version());
	}

}
