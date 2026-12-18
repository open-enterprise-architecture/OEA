package io.oea.testsupport.containers;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** The realm the test container imports (design D8 of us-164-offline-diagram-editing). */
class OeaKeycloakTests {

	@Test
	void theTestRealmDiffersFromTheDevelopmentRealmOnlyInReusableCodes() throws Exception {
		JsonNode realm = JsonMapper.shared().readTree(Files.readString(OeaKeycloak.REALM_FILE));

		ObjectNode test = OeaKeycloak.testRealm(realm);

		assertThat(test.path("otpPolicyCodeReusable").asBoolean()).isTrue();
		assertThat(realm.has("otpPolicyCodeReusable")).isFalse();
		ObjectNode withoutSetting = test.deepCopy();
		withoutSetting.remove("otpPolicyCodeReusable");
		assertThat(withoutSetting).isEqualTo(realm);
	}

}
