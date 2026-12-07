package io.oea.infrastructure.oidc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import io.oea.testsupport.auth.DevRealm;
import io.oea.testsupport.auth.KeycloakAdmin;
import io.oea.testsupport.auth.OidcLogin;
import io.oea.testsupport.auth.UserinfoStub;
import io.oea.testsupport.containers.OeaKeycloak;
import io.oea.testsupport.time.MutableClock;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.oauth2.jwt.Jwt;
import tools.jackson.databind.json.JsonMapper;

/** Spec identity/oidc-login "Invalid identity token" (REQ-166 AC2) against the development realm. */
class OidcClientTests {

	private static final String CLIENT = "oea-portal";

	private final MutableClock clock = new MutableClock();

	private final OidcClient client = new OidcClient(this.clock);

	@Test
	void validTokenOfThePortalClientIsAccepted() {
		Jwt jwt = this.client.validateIdToken(settings(), OidcLogin.login(OeaKeycloak.issuer(), "dev-viewer").idToken(),
				null);
		assertThat(jwt.getSubject()).isEqualTo(DevRealmSubjects.DEV_VIEWER);
		assertThat(jwt.getIssuer()).hasToString(OeaKeycloak.issuer());
	}

	@Test
	void tokenForAnotherApplicationIsRejected() {
		String foreign = OidcLogin
			.login(OeaKeycloak.issuer(), "oea-test-foreign-app", "http://localhost:9999/callback", "dev-viewer")
			.idToken();
		assertThatExceptionOfType(InvalidIdTokenException.class)
			.isThrownBy(() -> this.client.validateIdToken(settings(), foreign, null))
			.withMessageContaining("invalid_id_token");
	}

	@Test
	void expiredTokenIsRejected() {
		String idToken = OidcLogin.login(OeaKeycloak.issuer(), "dev-viewer").idToken();
		this.clock.advance(Duration.ofHours(2));
		assertThatExceptionOfType(InvalidIdTokenException.class)
			.isThrownBy(() -> this.client.validateIdToken(settings(), idToken, null));
	}

	@Test
	void mismatchingNonceIsRejected() {
		String idToken = OidcLogin.login(OeaKeycloak.issuer(), "dev-viewer").idToken();
		assertThatExceptionOfType(InvalidIdTokenException.class)
			.isThrownBy(() -> this.client.validateIdToken(settings(), idToken, "another-nonce"))
			.withMessageContaining("invalid_nonce");
	}

	@Test
	void unsignedAndSymmetricallySignedTokensAreRejected() throws Exception {
		String claims = JsonMapper.shared()
			.createObjectNode()
			.put("iss", OeaKeycloak.issuer())
			.put("sub", DevRealmSubjects.DEV_VIEWER)
			.put("aud", CLIENT)
			.put("iat", this.clock.instant().getEpochSecond())
			.put("exp", this.clock.instant().getEpochSecond() + 300)
			.toString();
		String none = base64("{\"alg\":\"none\",\"typ\":\"JWT\"}") + "." + base64(claims) + ".";
		assertThatExceptionOfType(InvalidIdTokenException.class)
			.isThrownBy(() -> this.client.validateIdToken(settings(), none, null));

		String unsigned = base64("{\"alg\":\"HS256\",\"typ\":\"JWT\"}") + "." + base64(claims);
		Mac mac = Mac.getInstance("HmacSHA256");
		// an attacker would use a public value such as the client ID as HMAC key
		mac.init(new SecretKeySpec(CLIENT.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
		String hs256 = unsigned + "." + Base64.getUrlEncoder()
			.withoutPadding()
			.encodeToString(mac.doFinal(unsigned.getBytes(StandardCharsets.US_ASCII)));
		assertThatExceptionOfType(InvalidIdTokenException.class)
			.isThrownBy(() -> this.client.validateIdToken(settings(), hs256, null));
	}

	@Test
	void unreachableProviderIsReportedAsUnavailable() {
		OidcClientSettings unreachable = new OidcClientSettings(UUID.randomUUID(), "http://127.0.0.1:9/realms/none",
				CLIENT, null, Set.of("openid"));
		assertThatExceptionOfType(OidcProviderUnavailableException.class).isThrownBy(
				() -> this.client.authorizationUri(unreachable, "http://localhost/cb", "s", "n", "c"));
	}

	@Test
	void discoveryLocationIsUsedButTheIssuerIsStillChecked() {
		String issuer = OeaKeycloak.issuer();
		// the location is used instead of the issuer: an unreachable location makes the provider unavailable
		OidcClient unreachable = new OidcClient(this.clock, new OidcProperties(
				List.of(new OidcProperties.DiscoveryLocation(issuer, "http://127.0.0.1:9/realms/oea-dev"))));
		assertThatExceptionOfType(OidcProviderUnavailableException.class)
			.isThrownBy(() -> unreachable.authorizationUri(settings(), "http://localhost/cb", "s", "n", "c"));
		// a document that names another issuer is refused, wherever it was fetched
		OidcClient otherHost = new OidcClient(this.clock, new OidcProperties(List.of(
				new OidcProperties.DiscoveryLocation(issuer, issuer.replace("://localhost:", "://127.0.0.1:")))));
		assertThatExceptionOfType(OidcProviderUnavailableException.class)
			.isThrownBy(() -> otherHost.authorizationUri(settings(), "http://localhost/cb", "s", "n", "c"))
			.withMessageContaining("names another issuer");
	}

	/** US-001 AC4 against Keycloak: a fresh access token passes, the same token after the user's sessions ended does not. */
	@Test
	void userinfoAcceptsAFreshTokenAndRefusesARevokedOne() {
		String user = "dev-email-twin";
		OidcLogin.Tokens tokens = OidcLogin.login(OeaKeycloak.issuer(), user);
		this.client.userinfo(settings(), tokens.accessToken(), DevRealm.subject(user));

		KeycloakAdmin.logout(user);
		assertThatExceptionOfType(OidcTokenRevokedException.class)
			.isThrownBy(() -> this.client.userinfo(settings(), tokens.accessToken(), DevRealm.subject(user)));
	}

	@Test
	void userinfoRefusesAnotherSubjectThanTheIdToken() {
		OidcLogin.Tokens tokens = OidcLogin.login(OeaKeycloak.issuer(), "dev-viewer");
		assertThatExceptionOfType(InvalidIdTokenException.class).isThrownBy(
				() -> this.client.userinfo(settings(), tokens.accessToken(), DevRealm.subject("dev-analyst")));
		this.client.userinfo(settings(), tokens.accessToken(), DevRealm.subject("dev-viewer"));
	}

	@ParameterizedTest
	@EnumSource(value = UserinfoStub.Mode.class, names = { "OTHER_SUBJECT", "NO_SUBJECT" })
	void userinfoWithoutTheSubjectOfTheIdTokenIsInvalid(UserinfoStub.Mode mode) throws Exception {
		try (UserinfoStub stub = new UserinfoStub().mode(mode)) {
			assertThatExceptionOfType(InvalidIdTokenException.class).isThrownBy(
					() -> stubbed(stub).userinfo(settings(), "access-token", DevRealm.subject("dev-viewer")));
		}
	}

	@ParameterizedTest
	@ValueSource(ints = { 400, 403, 404, 500, 503 })
	void userinfoStatusesOtherThan200And401AreUnavailable(int status) throws Exception {
		try (UserinfoStub stub = new UserinfoStub().status(status)) {
			assertThatExceptionOfType(OidcProviderUnavailableException.class)
				.isThrownBy(() -> stubbed(stub).userinfo(settings(), "access-token", "subject"))
				.withMessageContaining(String.valueOf(status));
		}
	}

	@Test
	void userinfoStatus401IsRevocation() throws Exception {
		try (UserinfoStub stub = new UserinfoStub().status(401)) {
			assertThatExceptionOfType(OidcTokenRevokedException.class)
				.isThrownBy(() -> stubbed(stub).userinfo(settings(), "access-token", "subject"));
		}
	}

	@ParameterizedTest
	@EnumSource(value = UserinfoStub.Mode.class, names = { "NOT_JSON", "NOT_AN_OBJECT", "CLOSE" })
	void userinfoAnswerThatIsNoJsonObjectIsUnavailable(UserinfoStub.Mode mode) throws Exception {
		try (UserinfoStub stub = new UserinfoStub().mode(mode)) {
			assertThatExceptionOfType(OidcProviderUnavailableException.class)
				.isThrownBy(() -> stubbed(stub).userinfo(settings(), "access-token", "subject"));
		}
	}

	@Test
	void userinfoRedirectIsNotFollowed() throws Exception {
		try (UserinfoStub stub = new UserinfoStub().mode(UserinfoStub.Mode.REDIRECT)) {
			assertThatExceptionOfType(OidcProviderUnavailableException.class)
				.isThrownBy(() -> stubbed(stub).userinfo(settings(), "access-token", "subject"));
			assertThat(stub.userinfoCalls()).isOne();
			assertThat(stub.redirectTargetCalls()).isZero();
		}
	}

	@Test
	void userinfoConnectionRefusedIsUnavailable() throws Exception {
		UserinfoStub stub = new UserinfoStub();
		OidcClient client = stubbed(stub);
		// the document is fetched while the stub still runs, then the stub goes away
		client.authorizationUri(settings(), "http://localhost/cb", "s", "n", "c");
		stub.close();
		assertThatExceptionOfType(OidcProviderUnavailableException.class)
			.isThrownBy(() -> client.userinfo(settings(), "access-token", "subject"));
	}

	@Test
	void userinfoWithoutEndpointInTheDiscoveryDocumentIsUnavailableButTheRestWorks() throws Exception {
		try (UserinfoStub stub = new UserinfoStub().withUserinfoEndpoint(false)) {
			OidcClient client = stubbed(stub);
			assertThat(client.authorizationUri(settings(), "http://localhost/cb", "s", "n", "c")).isNotNull();
			assertThatExceptionOfType(OidcProviderUnavailableException.class)
				.isThrownBy(() -> client.userinfo(settings(), "access-token", "subject"))
				.withMessageContaining("userinfo_endpoint");
			assertThat(stub.userinfoCalls()).isZero();
		}
	}

	/** Both sides of the 5-second read timeout. */
	@ParameterizedTest
	@ValueSource(longs = { 4000, 6000 })
	void userinfoTimeout(long delayMillis) throws Exception {
		OidcLogin.Tokens tokens = OidcLogin.login(OeaKeycloak.issuer(), "dev-viewer");
		try (UserinfoStub stub = new UserinfoStub().delay(delayMillis)) {
			OidcClient client = stubbed(stub);
			if (delayMillis < 5000) {
				client.userinfo(settings(), tokens.accessToken(), DevRealm.subject("dev-viewer"));
			}
			else {
				assertThatExceptionOfType(OidcProviderUnavailableException.class).isThrownBy(
						() -> client.userinfo(settings(), tokens.accessToken(), DevRealm.subject("dev-viewer")));
			}
		}
	}

	@Test
	void tokensNeverPrintAnyToken() {
		String printed = new OidcClient.Tokens("id-token-value", "access-token-value", "refresh-token-value", null)
			.toString();
		assertThat(printed).doesNotContain("id-token-value", "access-token-value", "refresh-token-value");
	}

	private OidcClient stubbed(UserinfoStub stub) {
		return new OidcClient(this.clock, new OidcProperties(
				List.of(new OidcProperties.DiscoveryLocation(OeaKeycloak.issuer(), stub.location()))));
	}

	private static OidcClientSettings settings() {
		return new OidcClientSettings(UUID.randomUUID(), OeaKeycloak.issuer(), CLIENT, DevRealm.clientSecret(CLIENT),
				Set.of("openid", "profile"));
	}

	private static String base64(String json) {
		return Base64.getUrlEncoder().withoutPadding().encodeToString(json.getBytes(StandardCharsets.UTF_8));
	}

	/** Subjects of the realm file (fixed user IDs). */
	static final class DevRealmSubjects {

		static final String DEV_VIEWER = "a8002a18-4096-52a9-a792-0b0ff0981a5a";

	}

}
