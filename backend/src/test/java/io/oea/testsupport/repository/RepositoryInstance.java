package io.oea.testsupport.repository;

import io.oea.testsupport.auth.KeycloakAdmin;
import io.oea.testsupport.auth.OidcLogin.ApplicationLogin;
import io.oea.testsupport.auth.OidcTestInstance;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;

/**
 * An OIDC test instance with the starter package imported: `dev-architect` holds
 * `enterprise-architect` (entity:write), `dev-viewer` holds `viewer`, `dev-metamodel-admin`
 * holds `metamodel-admin`. Besides the starter
 * types, the metatype "Checked Type" maps the mandatory property "Version", the property
 * "Owner" with necessity warning and the role-restricted property "Secret".
 */
public final class RepositoryInstance implements AutoCloseable {

	private final OidcTestInstance instance;

	/** Session cookie and CSRF token. */
	public record Session(String token, String csrfToken) {
	}

	/** A session and the number of IdP logouts of its user when it was logged in. */
	private record Login(Session session, int logouts) {
	}

	/**
	 * The sessions of the instance by user. A feature may end all IdP sessions of a user
	 * (idp-roles.feature); a session logged in before that is logged in again, because it would
	 * otherwise answer 401 once its IdP re-evaluation is due.
	 */
	private final Map<String, Login> logins = new java.util.HashMap<>();

	private RepositoryInstance(OidcTestInstance instance, Session architect, Session viewer, Session metamodelAdmin) {
		this.instance = instance;
		this.logins.put("dev-architect", new Login(architect, KeycloakAdmin.logouts("dev-architect")));
		this.logins.put("dev-viewer", new Login(viewer, KeycloakAdmin.logouts("dev-viewer")));
		this.logins.put("dev-metamodel-admin", new Login(metamodelAdmin, KeycloakAdmin.logouts("dev-metamodel-admin")));
	}

	private synchronized Session current(String username) {
		Login login = this.logins.get(username);
		int logouts = KeycloakAdmin.logouts(username);
		if (login == null || login.logouts() != logouts) {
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

	public static RepositoryInstance start() throws Exception {
		return start(new String[0]);
	}

	/** As {@link #start()} with extra arguments for the application. */
	public static RepositoryInstance start(String... arguments) throws Exception {
		OidcTestInstance instance = OidcTestInstance.start(withTestRateLimits(arguments));
		instance.person("dev-metamodel-admin", "active");
		instance.person("dev-architect", "active");
		instance.person("dev-viewer", "active");
		instance.mapping("oea-metamodel-admins", "metamodel-admin");
		instance.mapping("oea-enterprise-architects", "enterprise-architect");
		instance.mapping("oea-viewers", "viewer");
		Session metamodelAdmin = session(instance, instance.login("dev-metamodel-admin"));
		RepositoryInstance repository = new RepositoryInstance(instance,
				session(instance, instance.login("dev-architect")), session(instance, instance.login("dev-viewer")),
				metamodelAdmin);
		HttpResponse<String> imported = repository.post(
				"/api/v1/metamodel/starter-packages/oea-starter-togaf-classic/import", "", metamodelAdmin, Map.of());
		if (imported.statusCode() != 200) {
			throw new IllegalStateException("starter import failed: " + imported.body());
		}
		instance.update("""
				WITH type AS (
				    INSERT INTO metatypes (config_id, name) VALUES ('00000000-0000-0000-0000-000000000001', 'Checked Type')
				    RETURNING id),
				version AS (
				    INSERT INTO property_definitions (name, sql_column_name, data_type) VALUES ('Version', 'version', 'string')
				    RETURNING id),
				owner AS (
				    INSERT INTO property_definitions (name, sql_column_name, data_type) VALUES ('Owner', 'owner', 'string')
				    RETURNING id),
				secret AS (
				    INSERT INTO property_definitions (name, sql_column_name, data_type, visibility_mode)
				    VALUES ('Secret', 'secret', 'string', 'role-restricted') RETURNING id)
				INSERT INTO metatype_property_mappings (metatype_id, property_def_id, necessity, valid_from, sort_order, scope)
				SELECT type.id, version.id, 'mandatory', DATE '2026-01-01', 0, 'organization' FROM type, version
				UNION ALL SELECT type.id, owner.id, 'warning', DATE '2026-01-01', 1, 'organization' FROM type, owner
				UNION ALL SELECT type.id, secret.id, 'optional', DATE '2026-01-01', 2, 'organization' FROM type, secret""");
		return repository;
	}

	/**
	 * The features drive one shared principal through many requests and batches within a
	 * minute; unless a feature sets its own rate limits, they are raised far above the defaults
	 * of REQ-186 (the default limits are tested by the request-limits feature and RateLimitTests).
	 */
	private static String[] withTestRateLimits(String... arguments) {
		if (Arrays.stream(arguments).anyMatch((argument) -> argument.startsWith("--oea.web.rate-limit."))) {
			return arguments;
		}
		List<String> raised = new ArrayList<>(List.of(arguments));
		raised.add("--oea.web.rate-limit.requests-per-minute=100000");
		raised.add("--oea.web.rate-limit.entity-batch-per-minute=100000");
		raised.add("--oea.web.rate-limit.analysis-export-per-minute=100000");
		raised.add("--oea.web.rate-limit.catalog-export-per-minute=100000");
		raised.add("--oea.web.rate-limit.personal-data-export-per-minute=100000");
		return raised.toArray(String[]::new);
	}

	public OidcTestInstance oidc() {
		return this.instance;
	}

	public Session architect() {
		return current("dev-architect");
	}

	public Session viewer() {
		return current("dev-viewer");
	}

	/** `dev-metamodel-admin`, holding `metamodel-admin` (metamodel:write). */
	public Session metamodelAdmin() {
		return current("dev-metamodel-admin");
	}

	/**
	 * The session of a user of the development realm, logged in once per instance and shared by all
	 * features, so that the person is created only once.
	 */
	public synchronized Session sharedLogin(String username) throws Exception {
		Login login = this.logins.get(username);
		if (login == null) {
			this.instance.person(username, "active");
		}
		return current(username);
	}

	/** Logs in a user of the development realm as an active person; returns the session. */
	public Session login(String username) throws Exception {
		this.instance.person(username, "active");
		return session(this.instance, this.instance.login(username));
	}

	public HttpResponse<String> post(String path, String body, Session session, Map<String, String> headers)
			throws Exception {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(this.instance.url() + path))
			.header("Cookie", "__Host-OEA_SESSION=" + session.token())
			.header("X-XSRF-TOKEN", session.csrfToken())
			.header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString(body));
		headers.forEach(request::header);
		return this.instance.send(request);
	}

	/** A request with any method; {@code body} may be {@code null}. */
	public HttpResponse<String> send(String method, String path, String body, Session session) throws Exception {
		return send(method, path, body, session, Map.of());
	}

	/** A request with any method and further headers; {@code body} may be {@code null}. */
	public HttpResponse<String> send(String method, String path, String body, Session session,
			Map<String, String> headers) throws Exception {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(this.instance.url() + path))
			.header("Cookie", "__Host-OEA_SESSION=" + session.token())
			.header("X-XSRF-TOKEN", session.csrfToken())
			.header("Content-Type", "application/json")
			.method(method, (body != null) ? HttpRequest.BodyPublishers.ofString(body)
					: HttpRequest.BodyPublishers.noBody());
		headers.forEach(request::header);
		return this.instance.send(request);
	}

	/** A GET whose body is read as bytes, for files such as a PDF. */
	public java.net.http.HttpResponse<byte[]> getBytes(String path, Session session, Map<String, String> headers)
			throws Exception {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(this.instance.url() + path))
			.header("Cookie", "__Host-OEA_SESSION=" + session.token())
			.header("X-XSRF-TOKEN", session.csrfToken())
			.GET();
		headers.forEach(request::header);
		return java.net.http.HttpClient.newHttpClient()
			.send(request.build(), java.net.http.HttpResponse.BodyHandlers.ofByteArray());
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
