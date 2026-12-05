package io.oea.app.rendering;

import io.oea.core.rendering.DiagramRenderingSettingsStore;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * The content security policy of the portal's responses, which follows the stored Draw.io editor URL
 * (design D7 of us-078-plantuml-drawio): the base policy plus {@code frame-src 'self'} and, with a Draw.io
 * origin, that origin. The policy is cached with the settings version. A committed change replaces it
 * at once; before use the cached version is compared with the stored one at most every
 * {@code oea.rendering.policy-refresh} (30 s), which covers a second backend instance.
 */
@Component
public class PortalContentSecurityPolicy {

	private record Snapshot(long version, String drawioOrigin, Instant checked) {
	}

	private final DiagramRenderingSettingsStore store;

	private final Clock clock;

	private final Duration refresh;

	private volatile Snapshot snapshot;

	PortalContentSecurityPolicy(DiagramRenderingSettingsStore store, Clock clock,
			@Value("${oea.rendering.policy-refresh:30s}") Duration refresh) {
		this.store = store;
		this.clock = clock;
		this.refresh = refresh;
	}

	/** The base policy with the frame sources. */
	public String policy(String basePolicy) {
		String origin = current().drawioOrigin();
		return basePolicy + "; frame-src 'self'" + ((origin != null) ? " " + origin : "");
	}

	/**
	 * The policy of the Draw.io viewer page (design D5): scripts, styles and images only from the instance's
	 * origin, framing only by it.
	 */
	public static String viewerPolicy(String origin) {
		return "default-src 'none'; script-src " + origin + "; style-src " + origin + " 'unsafe-inline'; img-src "
				+ origin + " data:; base-uri 'none'; form-action 'none'; frame-ancestors " + origin;
	}

	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
	void changed(DiagramRendering.SettingsChanged event) {
		this.snapshot = new Snapshot(event.version(), event.drawioEditorUrl(), this.clock.instant());
	}

	private Snapshot current() {
		Snapshot known = this.snapshot;
		Instant now = this.clock.instant();
		if (known == null) {
			return load(now);
		}
		if (Duration.between(known.checked(), now).compareTo(this.refresh) >= 0) {
			return (this.store.version() == known.version()) ? (this.snapshot = new Snapshot(known.version(),
					known.drawioOrigin(), now)) : load(now);
		}
		return known;
	}

	private Snapshot load(Instant now) {
		DiagramRenderingSettingsStore.Settings settings = this.store.get();
		return this.snapshot = new Snapshot(settings.version(), settings.drawioEditorUrl(), now);
	}

}
