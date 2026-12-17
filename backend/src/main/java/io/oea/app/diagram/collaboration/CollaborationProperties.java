package io.oea.app.diagram.collaboration;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

/**
 * Settings of the collaboration session (design D3, D4, D6 of us-161-collaboration-presence).
 *
 * @param enabled whether the endpoint answers; when false the handshake gets 404
 * @param maxParticipantsPerDiagram connections per diagram (REQ-202: at least 20)
 * @param maxConnections connections per instance (REQ-202: at least 200)
 * @param sweepInterval interval of the check of liveness, session, permission and diagram
 * @param sendTimeLimit time a send to one connection may take before it is closed as a slow consumer
 * @param sendBufferLimit bytes queued for one connection before it is closed as a slow consumer
 */
@ConfigurationProperties("oea.collaboration")
public record CollaborationProperties(@DefaultValue("true") boolean enabled,
		@DefaultValue("50") int maxParticipantsPerDiagram, @DefaultValue("500") int maxConnections,
		@DefaultValue("PT1S") Duration sweepInterval, @DefaultValue("PT2S") Duration sendTimeLimit,
		@DefaultValue("64KB") DataSize sendBufferLimit) {

	public CollaborationProperties {
		if (maxParticipantsPerDiagram < 1 || maxConnections < 1) {
			throw new IllegalArgumentException("oea.collaboration limits must be at least 1");
		}
		if (sweepInterval.isNegative() || sweepInterval.isZero() || sendTimeLimit.isNegative()
				|| sendTimeLimit.isZero()) {
			throw new IllegalArgumentException("oea.collaboration durations must be positive");
		}
	}

}
