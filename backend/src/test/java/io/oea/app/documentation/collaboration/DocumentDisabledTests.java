package io.oea.app.documentation.collaboration;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.testsupport.collaboration.CollaborationClient;
import io.oea.testsupport.collaboration.CollaborationClient.Options;
import io.oea.testsupport.collaboration.CollaborationFixtures;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;

/** Spec documentation/document-co-editing, "Collaboration switched off": with {@code oea.collaboration.enabled=false} an authorized handshake answers 404, for entity and solution documents. */
@TestPropertySource(properties = "oea.collaboration.enabled=false")
class DocumentDisabledTests extends DocumentTestBase {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		CollaborationFixtures.properties(registry, postgres);
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	@Test
	void anAuthorizedHandshakeOfAnEntityDocumentAnswers404() {
		CollaborationClient.Refused refused = CollaborationClient
			.refused(Options.ofPath(this.port, this.doc.path(), writer().token(), SUBPROTOCOL));
		assertThat(refused.status()).isEqualTo(404);
		assertThat(refused.body()).contains("urn:oea:problem:not-found");
	}

	@Test
	void anAuthorizedHandshakeOfASolutionDocumentAnswers404() {
		CollaborationClient.Refused refused = CollaborationClient
			.refused(Options.ofPath(this.port, solution().path(), writer().token(), SUBPROTOCOL));
		assertThat(refused.status()).isEqualTo(404);
	}

	@Test
	void theApiStillSavesAChapterSoThatSaveIsTheFallback() {
		assertThat(apiSave(writer(), version(), "saved without a session")).hasStatus(HttpStatus.OK);
		assertThat(content()).isEqualTo("saved without a session");
	}

}
