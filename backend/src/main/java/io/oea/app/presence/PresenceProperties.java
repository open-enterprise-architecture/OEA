package io.oea.app.presence;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

/**
 * Settings of the presence of objects (design D3 of us-168-presence-and-concurrent-editing).
 *
 * @param enabled whether the endpoints answer; when false the handshake gets 404 and the views work without presence
 * @param maxParticipantsPerObject connections per object; the next one is closed with 1013 {@code object-full}
 * @param maxConnections connections per instance, 1 to 10,000; separate from the limit of the diagram session
 * @param sweepInterval interval of the check of liveness, session, permission and object
 * @param sendTimeLimit time a send to one connection may take before it is closed as a slow consumer
 * @param sendBufferLimit bytes queued for one connection before it is closed as a slow consumer
 */
@ConfigurationProperties("oea.presence")
public record PresenceProperties(@DefaultValue("true") boolean enabled,
		@DefaultValue("50") int maxParticipantsPerObject, @DefaultValue("1000") int maxConnections,
		@DefaultValue("PT1S") Duration sweepInterval, @DefaultValue("PT2S") Duration sendTimeLimit,
		@DefaultValue("64KB") DataSize sendBufferLimit) {

	/** The largest configurable number of connections per instance. */
	public static final int MAX_CONNECTIONS_LIMIT = 10_000;

	public PresenceProperties {
		if (maxParticipantsPerObject < 1) {
			throw new IllegalArgumentException("oea.presence.max-participants-per-object must be at least 1");
		}
		if (maxConnections < 1 || maxConnections > MAX_CONNECTIONS_LIMIT) {
			throw new IllegalArgumentException("oea.presence.max-connections must be from 1 to 10000");
		}
		if (sweepInterval.isNegative() || sweepInterval.isZero() || sendTimeLimit.isNegative()
				|| sendTimeLimit.isZero()) {
			throw new IllegalArgumentException("oea.presence durations must be positive");
		}
	}

}
