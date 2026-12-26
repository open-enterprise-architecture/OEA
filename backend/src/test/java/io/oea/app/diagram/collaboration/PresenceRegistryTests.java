package io.oea.app.diagram.collaboration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import io.oea.app.security.OeaPrincipal;
import io.oea.app.shared.ConnectionBudget;
import io.oea.app.shared.Participant;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.SessionLimitExceededException;

/**
 * Spec diagram/collaboration-session, requirement "Limits of a session", design D4, without a server: a connection that
 * cannot take a message is removed at once, the others hear that it left, and its close status is 1008
 * {@code slow-consumer}.
 */
class PresenceRegistryTests {

	private static final CollaborationProperties PROPERTIES = new CollaborationProperties(true, 50, 500,
			Duration.ofSeconds(1), Duration.ofSeconds(2), DataSize.ofKilobytes(64));

	private final PresenceRegistry registry = new PresenceRegistry(PROPERTIES, new ConnectionBudget());

	private CollaborationConnection connection(UUID diagram, long personId, WebSocketSession raw, WebSocketSession out) {
		OeaPrincipal principal = new OeaPrincipal(OeaPrincipal.Type.PERSON, null, personId, "Person " + personId,
				UUID.randomUUID(), false, Instant.EPOCH);
		CollaborationConnection[] created = new CollaborationConnection[1];
		this.registry.join(diagram, personId, personId, 0L, true, (colour) -> {
			created[0] = new CollaborationConnection(raw, out, diagram, principal,
					new Participant(UUID.randomUUID(), personId, "Person " + personId, colour), Instant.EPOCH);
			return created[0];
		});
		return created[0];
	}

	@Test
	void aConnectionThatExceedsTheSendLimitsIsRemovedAndClosedAsASlowConsumer() throws Exception {
		UUID diagram = UUID.randomUUID();
		WebSocketSession slowRaw = mock(WebSocketSession.class);
		WebSocketSession slowOut = mock(WebSocketSession.class);
		WebSocketSession otherOut = mock(WebSocketSession.class);
		CollaborationConnection slow = connection(diagram, 1, slowRaw, slowOut);
		CollaborationConnection other = connection(diagram, 2, mock(WebSocketSession.class), otherOut);
		doThrow(new SessionLimitExceededException("send buffer limit", CloseStatus.POLICY_VIOLATION)).when(slowOut)
			.sendMessage(any(WebSocketMessage.class));

		this.registry.send(slow, "{\"type\":\"pointer\"}");

		verify(slowRaw, timeout(5000)).close(new CloseStatus(1008, "slow-consumer"));
		assertThat(this.registry.connections()).containsExactly(other);
		// the other participant was told that the slow one left
		verify(otherOut).sendMessage(argThat((WebSocketMessage<?> message) -> message instanceof TextMessage text
				&& text.getPayload().startsWith("{\"type\":\"left\"")
				&& text.getPayload().contains(slow.participant().participantId().toString())));
	}

	@Test
	void aConnectionThatCannotBeCreatedGivesItsPlaceBackToTheSharedCounter() {
		ConnectionBudget budget = new ConnectionBudget();
		PresenceRegistry shared = new PresenceRegistry(PROPERTIES, budget);
		assertThatThrownBy(() -> shared.join(UUID.randomUUID(), 1L, 1L, 0L, true, (colour) -> {
			throw new IllegalStateException("cannot create");
		})).isInstanceOf(IllegalStateException.class);
		assertThat(budget.used()).isZero();
	}

}
