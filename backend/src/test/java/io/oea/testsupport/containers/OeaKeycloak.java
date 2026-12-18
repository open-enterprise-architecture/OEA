package io.oea.testsupport.containers;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * JVM-wide Keycloak singleton with the development realm {@code dev/keycloak/realm-oea-dev.json}
 * (ADR-036 §4-§5). Tests obtain tokens only through real flows, see
 * {@link io.oea.testsupport.auth.OidcLogin}. The container imports the realm with one test setting, see
 * {@link #testRealm(JsonNode)}.
 */
public final class OeaKeycloak {

	/** quay.io/keycloak/keycloak:26.8.1, pinned by digest (REQ-191); same image as compose.dev.yaml. */
	public static final DockerImageName IMAGE = DockerImageName
		.parse("quay.io/keycloak/keycloak@sha256:79c623a22abacf3fe6c00a5fb30f5b7843d717b234033b80995891c06116d244");

	public static final String REALM = "oea-dev";

	public static final Path REALM_FILE = Path.of("..", "dev", "keycloak", "realm-oea-dev.json");

	/** Bootstrap admin of the test container (Admin REST API, ADR-036 §5); random per test JVM. */
	public static final String ADMIN_USER = "oea-test-admin";

	public static final String ADMIN_PASSWORD = UUID.randomUUID().toString();

	private static final GenericContainer<?> CONTAINER = new GenericContainer<>(IMAGE)
		.withCommand("start-dev", "--import-realm")
		.withEnv("KC_HEALTH_ENABLED", "true")
		.withEnv("KC_BOOTSTRAP_ADMIN_USERNAME", ADMIN_USER)
		.withEnv("KC_BOOTSTRAP_ADMIN_PASSWORD", ADMIN_PASSWORD)
		.withCopyFileToContainer(MountableFile.forHostPath(testRealmFile(), 0644),
				"/opt/keycloak/data/import/realm-oea-dev.json")
		.withExposedPorts(8080, 9000)
		.waitingFor(Wait.forHttp("/health/ready").forPort(9000).withStartupTimeout(Duration.ofMinutes(3)));

	private OeaKeycloak() {
	}

	/**
	 * The development realm as the tests import it: a TOTP code may be used again within its time step
	 * ({@code otpPolicyCodeReusable}). Scenarios log the same person in several times within 30 seconds, and with single-use
	 * codes every further login waited for the next step (design D8 of us-164-offline-diagram-editing). The replay protection
	 * of codes is a property of the IdP, not of OEA; the OEA tests of its own TOTP replay protection (REQ-170) are unaffected.
	 * Everything else of the realm stays as in {@link #REALM_FILE}.
	 */
	static ObjectNode testRealm(JsonNode realm) {
		ObjectNode copy = (ObjectNode) realm.deepCopy();
		copy.put("otpPolicyCodeReusable", true);
		return copy;
	}

	private static Path testRealmFile() {
		try {
			Path file = Files.createTempFile("realm-oea-dev", ".json");
			file.toFile().deleteOnExit();
			JsonMapper mapper = JsonMapper.shared();
			Files.writeString(file, mapper.writeValueAsString(testRealm(mapper.readTree(Files.readString(REALM_FILE)))));
			return file;
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	public static synchronized GenericContainer<?> started() {
		if (!CONTAINER.isRunning()) {
			CONTAINER.start();
		}
		return CONTAINER;
	}

	/** Issuer of the development realm as seen from the test JVM. */
	public static String issuer() {
		GenericContainer<?> container = started();
		return "http://" + container.getHost() + ":" + container.getMappedPort(8080) + "/realms/" + REALM;
	}

}
