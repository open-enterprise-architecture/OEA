package io.oea.app.spellchecking;

import io.oea.app.metamodel.MetamodelChangeException;
import io.oea.app.rendering.RenderingUrlRules;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.Sessions;
import io.oea.app.shared.ConflictException;
import io.oea.app.shared.InvalidAccessRequestException;
import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import io.oea.core.spellchecking.SpellCheckingSettingsStore;
import io.oea.core.spellchecking.SpellCheckingSettingsStore.Settings;
import io.oea.infrastructure.outbound.OutboundFailure;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The settings of the spell checking and the check of a text (design D1 to D4 of us-082-spell-checking): the
 * LanguageTool server URL with its allowed internal hosts, audited, the test of a server URL and the check of a
 * text through the server under the outbound request controls. The permissions are checked from the contract.
 * The text and the answer are never logged.
 */
@Service
public class SpellChecking {

	/** The fixed text of the connection test. */
	static final String TEST_TEXT = "This is a test.";

	/** The fixed language of the connection test. */
	static final String TEST_LANGUAGE = "en-US";

	private static final Logger LOG = LoggerFactory.getLogger(SpellChecking.class);

	private final SpellCheckingSettingsStore store;

	private final LanguageToolClient client;

	private final AuditWriter audit;

	private final Clock clock;

	SpellChecking(SpellCheckingSettingsStore store, LanguageToolClient client, AuditWriter audit, Clock clock) {
		this.store = store;
		this.client = client;
		this.audit = audit;
		this.clock = clock;
	}

	/** The settings with their version. */
	public record Values(String languageToolUrl, List<String> allowedHosts, long version) {
	}

	/** The result of a connection test: {@code reason} is {@code null} on success. */
	public record TestResult(boolean ok, String reason) {
	}

	/** One match of a check; offset and length are UTF-16 code units of the text. */
	public record Match(int offset, int length, String category, String message, List<String> suggestions) {
	}

	/** The LanguageTool server is not configured (409 {@code spell-checking-not-configured}). */
	public static class NotConfiguredException extends ConflictException {

		public NotConfiguredException() {
			super("No LanguageTool server is configured.");
		}

		@Override
		public String type() {
			return "spell-checking-not-configured";
		}

		@Override
		public String title() {
			return "Spell checking not configured";
		}

	}

	/** The server could not check the text (502 {@code spell-checking-failed}). */
	public static class SpellCheckFailedException extends RuntimeException {

		private final String reason;

		SpellCheckFailedException(String reason) {
			super("The LanguageTool server could not check the text: " + reason + ".");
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

	/** Whether a LanguageTool server is configured. */
	@Transactional(readOnly = true)
	public boolean configured() {
		return this.store.get().languageToolUrl() != null;
	}

	/**
	 * Sets both values with the expected version and audits {@code settings.spell-checking-changed} with the old
	 * and new values of the changed fields. A write that changes nothing keeps the version and audits nothing
	 * (the version is still checked).
	 * @throws MetamodelChangeException without an expected version (428) or with a stale one (412)
	 * @throws InvalidAccessRequestException naming the field of a rule violation (422)
	 */
	@Transactional
	public Values update(OeaPrincipal principal, String languageToolUrl, List<String> allowedHosts,
			Long expectedVersion) {
		Settings current = this.store.lock();
		if (expectedVersion == null) {
			throw MetamodelChangeException.preconditionRequired("spell checking settings");
		}
		if (expectedVersion != current.version()) {
			throw MetamodelChangeException.staleVersion("spell checking settings", (int) current.version());
		}
		List<String> hosts = RenderingUrlRules.hosts(allowedHosts);
		String url = RenderingUrlRules.blankToNull(languageToolUrl);
		if (url != null) {
			RenderingUrlRules.serverUrl(url, hosts, "languageToolUrl", "LanguageTool server URL");
		}
		Map<String, Object> oldValues = new LinkedHashMap<>();
		Map<String, Object> newValues = new LinkedHashMap<>();
		if (!Objects.equals(current.languageToolUrl(), url)) {
			oldValues.put("languageToolUrl", current.languageToolUrl());
			newValues.put("languageToolUrl", url);
		}
		if (!current.allowedHosts().equals(hosts)) {
			oldValues.put("allowedHosts", current.allowedHosts());
			newValues.put("allowedHosts", hosts);
		}
		if (newValues.isEmpty()) {
			return values(current);
		}
		Settings updated = this.store.update(url, hosts, principal.personId(), this.clock.instant());
		this.audit.append(new AuditEvent("settings.spell-checking-changed", AuditEvent.Category.SECURITY,
				AuditEvent.Severity.HIGH, AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API, Sessions.actor(principal),
				"spell-checking", "1", Map.of("old", oldValues, "new", newValues)));
		return values(updated);
	}

	/**
	 * Checks a fixed text at the given, possibly unsaved server (REQ-178).
	 * @throws InvalidAccessRequestException naming the field of a rule violation (422)
	 */
	public TestResult test(String languageToolUrl, List<String> allowedHosts) {
		List<String> hosts = RenderingUrlRules.hosts(allowedHosts);
		String url = RenderingUrlRules.blankToNull(languageToolUrl);
		if (url == null) {
			throw new InvalidAccessRequestException("languageToolUrl", "The LanguageTool server URL is required.");
		}
		RenderingUrlRules.serverUrl(url, hosts, "languageToolUrl", "LanguageTool server URL");
		try {
			this.client.check(url, hosts, TEST_TEXT, TEST_LANGUAGE);
			return new TestResult(true, null);
		}
		catch (OutboundFailure ex) {
			LOG.warn("LanguageTool test failed: {}", ex.reason().code());
			return new TestResult(false, ex.reason().code());
		}
	}

	/**
	 * Checks a text through the configured server.
	 * @throws NotConfiguredException without a server; nothing is sent
	 * @throws SpellCheckFailedException when the server could not check
	 */
	public List<Match> check(String text, String language) {
		Settings settings = this.store.get();
		if (settings.languageToolUrl() == null) {
			throw new NotConfiguredException();
		}
		try {
			return this.client.check(settings.languageToolUrl(), settings.allowedHosts(), text, language)
				.stream()
				.map((match) -> new Match(match.offset(), match.length(), match.category(), match.message(),
						match.suggestions()))
				.toList();
		}
		catch (OutboundFailure ex) {
			LOG.warn("LanguageTool check failed: {}", ex.reason().code());
			throw new SpellCheckFailedException(ex.reason().code());
		}
	}

	private static Values values(Settings settings) {
		return new Values(settings.languageToolUrl(), settings.allowedHosts(), settings.version());
	}

}
