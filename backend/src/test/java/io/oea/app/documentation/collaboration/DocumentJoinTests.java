package io.oea.app.documentation.collaboration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import io.oea.app.diagram.collaboration.CollaborationProperties;
import io.oea.app.documentation.SharedChapters;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.shared.ConnectionBudget;
import io.oea.app.shared.Participant;
import io.oea.core.documentation.DocumentTextStore.Kind;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.unit.DataSize;

/** The join of a document connection against the counter shared with the diagrams (design D1 of us-178-document-co-editing). */
class DocumentJoinTests {

	@Test
	void aDocumentConnectionThatCannotBeCreatedGivesItsPlaceBack() {
		ConnectionBudget budget = new ConnectionBudget();
		DocumentSessions sessions = new DocumentSessions(null, null, null, List.of(), null,
				new CollaborationProperties(true, 50, 500, Duration.ofSeconds(1), Duration.ofSeconds(2),
						DataSize.ofKilobytes(64)),
				budget, mock(TransactionTemplate.class), Clock.systemUTC(), (event) -> {
				});
		OeaPrincipal principal = new OeaPrincipal(OeaPrincipal.Type.PERSON, null, 1L, "Person", UUID.randomUUID(), false,
				Instant.EPOCH);
		SharedChapters.Ref ref = new SharedChapters.Ref(Kind.ENTITY, 1,
				UUID.randomUUID(), null, null);
		try {
			sessions.join((colour) -> {
				throw new IllegalStateException("cannot create");
			}, ref, principal);
		}
		catch (IllegalStateException expected) {
			// the factory failed, the place must be free again
		}
		assertThat(budget.used()).isZero();
	}

	private final ConnectionBudget budget = new ConnectionBudget();

	private final DocumentSessions sessions = new DocumentSessions(null, null, null, List.of(), null,
			new CollaborationProperties(true, 50, 500, Duration.ofSeconds(1), Duration.ofSeconds(2), DataSize.ofKilobytes(64)),
			this.budget, mock(TransactionTemplate.class), Clock.systemUTC(), (event) -> {
			});

	private DocumentSessions.JoinResult joinTo(SharedChapters.Ref ref, long person) {
		OeaPrincipal principal = new OeaPrincipal(OeaPrincipal.Type.PERSON, null, person, "Person " + person,
				UUID.randomUUID(), false, Instant.EPOCH);
		return this.sessions.join((colour) -> new DocumentConnection(mock(WebSocketSession.class), mock(WebSocketSession.class),
				ref, principal, new Participant(UUID.randomUUID(), person, "Person " + person, colour), true, false, Instant.EPOCH),
				ref, principal);
	}

	private static SharedChapters.Ref ref(int entity) {
		return new SharedChapters.Ref(Kind.ENTITY, entity, UUID.randomUUID(), null, null);
	}

	@ParameterizedTest
	@CsvSource({ "49,JOINED", "50,DOCUMENT_FULL", "51,DOCUMENT_FULL" })
	void aDocumentTakes50ParticipantsAndRefusesTheNext(int present, DocumentSessions.JoinResult expected) {
		SharedChapters.Ref ref = ref(1);
		for (int index = 0; index < Math.min(present, 50); index++) {
			assertThat(joinTo(ref, index)).isEqualTo(DocumentSessions.JoinResult.JOINED);
		}
		assertThat(joinTo(ref, 1000)).isEqualTo(expected);
		// another document is not affected by the full one
		assertThat(joinTo(ref(2), 1000)).isEqualTo(DocumentSessions.JoinResult.JOINED);
	}

	@ParameterizedTest
	@CsvSource({ "499,JOINED", "500,INSTANCE_FULL", "501,INSTANCE_FULL" })
	void theInstanceTakes500ConnectionsOfAllDocumentsAndRefusesTheNext(int present, DocumentSessions.JoinResult expected) {
		int joined = 0;
		for (int entity = 1; joined < Math.min(present, 500); entity++) {
			for (int index = 0; index < 50 && joined < Math.min(present, 500); index++, joined++) {
				assertThat(joinTo(ref(entity), index)).isEqualTo(DocumentSessions.JoinResult.JOINED);
			}
		}
		assertThat(this.budget.used()).isEqualTo(Math.min(present, 500));
		assertThat(joinTo(ref(10_000), 1)).isEqualTo(expected);
		assertThat(this.budget.used()).isEqualTo(expected == DocumentSessions.JoinResult.JOINED ? 500 : Math.min(present, 500));
	}

}
