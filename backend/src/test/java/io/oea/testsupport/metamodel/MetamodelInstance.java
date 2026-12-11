package io.oea.testsupport.metamodel;

import io.oea.testsupport.auth.KeycloakAdmin;
import io.oea.testsupport.auth.OidcLogin.ApplicationLogin;
import io.oea.testsupport.auth.OidcTestInstance;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import tools.jackson.databind.json.JsonMapper;

/**
 * An OIDC test instance with a metamodel administrator: `dev-metamodel-admin` holds
 * `metamodel-admin` through the mapping of its realm group and logs in with TOTP (SoD-8);
 * `dev-viewer` holds `viewer`; `dev-no-role` is bound without role. Each logs in once, because the IdP accepts a TOTP code
 * only once.
 */
public final class MetamodelInstance implements AutoCloseable {

	private final OidcTestInstance instance;

	/** Session cookie and CSRF token. */
	public record Session(String token, String csrfToken) {
	}

	/** A session and the number of IdP logouts of its user when it was logged in. */
	private record Login(Session session, int logouts) {
	}

	/** The sessions by user, logged in again after an IdP logout of the user (see RepositoryInstance). */
	private final java.util.Map<String, Login> logins = new java.util.HashMap<>();

	private MetamodelInstance(OidcTestInstance instance, Session metamodelAdmin, Session noRole, Session viewer) {
		this.instance = instance;
		this.logins.put("dev-metamodel-admin", new Login(metamodelAdmin, KeycloakAdmin.logouts("dev-metamodel-admin")));
		this.logins.put("dev-no-role", new Login(noRole, KeycloakAdmin.logouts("dev-no-role")));
		this.logins.put("dev-viewer", new Login(viewer, KeycloakAdmin.logouts("dev-viewer")));
	}

	private synchronized Session current(String username) {
		Login login = this.logins.get(username);
		int logouts = KeycloakAdmin.logouts(username);
		if (login.logouts() != logouts) {
			try {
				login = new Login(session(this.instance, this.instance.login(username)), logouts);
			}
			catch (Exception ex) {
				throw new IllegalStateException("login of " + username + " failed", ex);
			}
			this.logins.put(username, login);
		}
		return login.session();
	}

	public static MetamodelInstance start(String... arguments) throws Exception {
		OidcTestInstance instance = OidcTestInstance.start(arguments);
		instance.person("dev-metamodel-admin", "active");
		instance.person("dev-no-role", "active");
		instance.person("dev-viewer", "active");
		instance.mapping("oea-metamodel-admins", "metamodel-admin");
		instance.mapping("oea-viewers", "viewer");
		return new MetamodelInstance(instance, session(instance, instance.login("dev-metamodel-admin")),
				session(instance, instance.login("dev-no-role")), session(instance, instance.login("dev-viewer")));
	}

	public OidcTestInstance oidc() {
		return this.instance;
	}

	public Session metamodelAdmin() {
		return current("dev-metamodel-admin");
	}

	public Session noRole() {
		return current("dev-no-role");
	}

	public Session viewer() {
		return current("dev-viewer");
	}

	public HttpResponse<String> post(String path, String body, Session session) throws Exception {
		return this.instance.send(HttpRequest.newBuilder(URI.create(this.instance.url() + path))
			.header("Cookie", "__Host-OEA_SESSION=" + session.token())
			.header("X-XSRF-TOKEN", session.csrfToken())
			.header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString(body)));
	}

	/** A request with any method and further headers; {@code body} may be {@code null}. */
	public HttpResponse<String> send(String method, String path, String body, Session session,
			java.util.Map<String, String> headers) throws Exception {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(this.instance.url() + path))
			.header("Cookie", "__Host-OEA_SESSION=" + session.token())
			.header("X-XSRF-TOKEN", session.csrfToken())
			.header("Content-Type", "application/json")
			.method(method, (body != null) ? HttpRequest.BodyPublishers.ofString(body)
					: HttpRequest.BodyPublishers.noBody());
		headers.forEach(request::header);
		return this.instance.send(request);
	}

	public HttpResponse<String> get(String path, Session session) throws Exception {
		return this.instance.get(path, session.token());
	}

	@Override
	public void close() {
		this.instance.close();
	}

	private static Session session(OidcTestInstance instance, ApplicationLogin login) throws Exception {
		if (login.sessionToken() == null) {
			throw new IllegalStateException("login failed: " + login.location());
		}
		String csrf = JsonMapper.shared()
			.readTree(instance.get("/api/v1/me", login.sessionToken()).body())
			.path("csrfToken")
			.asString();
		return new Session(login.sessionToken(), csrf);
	}

}
