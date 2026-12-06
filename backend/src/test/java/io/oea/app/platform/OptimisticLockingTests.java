package io.oea.app.platform;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.security.Sessions;
import io.oea.config.security.CsrfOriginFilter;
import io.oea.config.security.SessionCookie;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.containers.OeaPostgres;
import io.oea.testsupport.containers.OeaTestKeys;
import io.oea.testsupport.ifmatch.CurrentVersionFilter;
import jakarta.servlet.http.Cookie;
import java.nio.file.Files;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.IntSupplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Spec platform/optimistic-locking (change api-2-if-match-shared-resources, ADR-052): one write of each kind of shared
 * resource is accepted with the version read and raises it by one, is rejected with 412 {@code stale-version} for every
 * other value, with 428 without the header, and then changes and audits nothing. The tests send
 * {@link CurrentVersionFilter#WITHOUT_FILTER}, so that the request reaches the application as written.
 */
@SpringBootTest
@AutoConfigureMockMvc
class OptimisticLockingTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final String INSTANCE_CONFIGURATION = "00000000-0000-0000-0000-000000000001";

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		registry.add("spring.datasource.url", postgres::getJdbcUrl);
		registry.add("spring.datasource.username", () -> "oea_app");
		registry.add("spring.datasource.password", () -> OeaPostgres.ROLE_PASSWORDS.get("oea_app"));
		registry.add("oea.bootstrap.setup-token-file", () -> TOKEN_FILE);
		registry.add("oea.security.kek.current", OeaTestKeys::sharedKeyFile);
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	@Autowired
	private MockMvcTester mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private Sessions sessions;

	@Autowired
	private SystemAdminAccountRepository accounts;

	private TestPrincipals principals;

	private TestSession kurt;

	private TestSession viewer;

	private TestSession admin;

	private TestSession metamodelAdmin;

	private TestSession securityAdmin;

	private String metatype;

	private String rootFolder;

	/** One write of a shared resource: the request and where its version is stored. */
	private record Target(String name, HttpMethod method, String path, String body, IntSupplier version, TestSession by,
			boolean removes) {

		Target(String name, HttpMethod method, String path, String body, IntSupplier version, TestSession by) {
			this(name, method, path, body, version, by, false);
		}

		@Override
		public String toString() {
			return this.name;
		}

	}

	@BeforeEach
	void instance() {
		this.principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.kurt = this.principals.personWithIdpRole("enterprise-architect");
		this.viewer = this.principals.personWithIdpRole("viewer");
		this.admin = this.principals.personWithIdpRole("system-admin");
		this.metamodelAdmin = this.principals.personWithIdpRole("metamodel-admin");
		this.securityAdmin = this.principals.personWithIdpRole("security-admin");
		this.metatype = this.jdbc.queryForList("SELECT id::text FROM metatypes WHERE config_id = ?::uuid AND name = 'Locked'",
				String.class, INSTANCE_CONFIGURATION).stream().findFirst().orElseGet(() -> this.jdbc.queryForObject(
						"INSERT INTO metatypes (config_id, name) VALUES (?::uuid, 'Locked') RETURNING id::text",
						String.class, INSTANCE_CONFIGURATION));
		this.rootFolder = this.jdbc.queryForObject("SELECT id::text FROM tree_nodes WHERE parent_id IS NULL",
				String.class);
	}

	// ── the writes of the resources, one fresh fixture each ─────────────────────────────────────────────────────────

	private Target plateau() {
		String baseline = this.jdbc.queryForList("SELECT id::text FROM plateaus WHERE status = 'baseline'", String.class)
			.stream()
			.findFirst()
			.orElseGet(() -> id(created(call(HttpMethod.POST, "/api/v1/plateaus",
					"{\"name\":\"Baseline\",\"status\":\"baseline\"}", this.kurt, null))));
		String id = id(created(call(HttpMethod.POST, "/api/v1/plateaus", "{\"name\":\"Target " + unique()
				+ "\",\"status\":\"target\",\"succeeds\":\"" + baseline + "\",\"basis\":\"catalog\"}", this.kurt, null)));
		return new Target("plateau", HttpMethod.PUT, "/api/v1/plateaus/" + id,
				"{\"name\":\"Renamed " + unique() + "\",\"succeeds\":\"" + baseline + "\",\"basis\":\"catalog\"}",
				version("plateaus", id), this.kurt);
	}

	private Target catalog() {
		String id = id(created(call(HttpMethod.POST, "/api/v1/catalogs", "{\"name\":\"Catalog " + unique()
				+ "\",\"primaryMetatypeId\":\"" + this.metatype + "\",\"scope\":\"instance\"}", this.kurt, null)));
		return new Target("catalog", HttpMethod.PUT, "/api/v1/catalogs/" + id + "/columns", "{\"columns\":[]}",
				version("catalogs", id), this.kurt);
	}

	private Target catalogView() {
		String id = id(created(call(HttpMethod.POST, "/api/v1/catalogs", "{\"name\":\"Views " + unique()
				+ "\",\"primaryMetatypeId\":\"" + this.metatype + "\",\"scope\":\"instance\"}", this.kurt, null)));
		return new Target("catalog view (POST)", HttpMethod.POST, "/api/v1/catalogs/" + id + "/views",
				"{\"name\":\"View " + unique() + "\",\"columnOrder\":[\"name\"],\"isDefault\":false}",
				version("catalogs", id), this.kurt);
	}

	private Target folder() {
		String id = folderId("Folder " + unique());
		return new Target("folder", HttpMethod.PATCH, "/api/v1/tree-nodes/" + id, "{\"name\":\"Renamed " + unique() + "\"}",
				version("tree_nodes", id), this.kurt);
	}

	private Target delta() {
		String solution = id(created(call(HttpMethod.POST, "/api/v1/solutions",
				"{\"name\":\"Solution " + unique() + "\"}", this.kurt, null)));
		String id = id(created(call(HttpMethod.POST, "/api/v1/solutions/" + solution + "/deltas",
				"{\"deltaType\":\"new\",\"metatypeId\":\"" + this.metatype + "\",\"name\":\"New " + unique() + "\"}",
				this.kurt, null)));
		return new Target("delta (removal)", HttpMethod.DELETE, "/api/v1/solutions/" + solution + "/deltas/" + id, null,
				version("entity_deltas", id), this.kurt, true);
	}

	private Target person() {
		String id = String.valueOf(this.jdbc.queryForObject(
				"INSERT INTO persons (name, email) VALUES ('Person', ?) RETURNING id", Long.class,
				"person-" + unique() + "@example.org"));
		return new Target("person (entity link)", HttpMethod.PUT, "/api/v1/admin/persons/" + id + "/entity-link",
				"{\"entityId\":null}", () -> this.jdbc.queryForObject("SELECT version FROM persons WHERE id = ?::bigint",
						Integer.class, id),
				this.admin);
	}

	private Target visibility() {
		// the person metatype changes with every accepted write; the same value again keeps the version
		boolean set = this.jdbc.queryForObject("SELECT person_metatype_id IS NOT NULL FROM visibility_settings", Boolean.class);
		return new Target("person metatype", HttpMethod.PUT, "/api/v1/admin/property-visibility/person-metatype",
				set ? "{\"metatypeId\":null}" : "{\"metatypeId\":\"" + this.metatype + "\"}",
				() -> this.jdbc.queryForObject("SELECT person_metatype_version FROM visibility_settings", Integer.class),
				this.securityAdmin);
	}

	private Target overrideRoles() {
		boolean listed = this.jdbc.queryForObject(
				"SELECT overrides_property_visibility FROM authorization_roles WHERE id = 'viewer'", Boolean.class);
		return new Target("override roles", HttpMethod.PUT, "/api/v1/admin/property-visibility/override-roles",
				listed ? "{\"roles\":[]}" : "{\"roles\":[\"viewer\"]}",
				() -> this.jdbc.queryForObject("SELECT override_roles_version FROM visibility_settings", Integer.class),
				this.securityAdmin);
	}

	private Target reimport() {
		return new Target("global re-import setting", HttpMethod.PUT, "/api/v1/metamodel/settings/reimport-policy",
				"remove".equals(this.jdbc.queryForObject("SELECT reimport_organization_mappings FROM metamodel_configurations WHERE id = ?::uuid",
						String.class, INSTANCE_CONFIGURATION)) ? "{\"organizationMappings\":\"keep\"}"
								: "{\"organizationMappings\":\"remove\"}",
				() -> this.jdbc.queryForObject("SELECT version FROM metamodel_configurations WHERE id = ?::uuid",
						Integer.class, INSTANCE_CONFIGURATION),
				this.metamodelAdmin);
	}

	private Target labels() {
		return new Target("labels of a language", HttpMethod.PUT, "/api/v1/metamodel/labels/it", "{\"labels\":{\"metatype." + this.metatype + ".name\":\"Gesperrt " + unique() + "\"}}",
				() -> this.jdbc.queryForObject("SELECT version FROM metamodel_label_versions WHERE locale = 'it'",
						Integer.class),
				this.metamodelAdmin);
	}

	private Target category() {
		String id = id(created(call(HttpMethod.POST, "/api/v1/metamodel/property-categories",
				"{\"name\":\"Category " + unique() + "\"}", this.metamodelAdmin, null)));
		return new Target("property category (metamodel)", HttpMethod.PUT, "/api/v1/metamodel/property-categories/" + id,
				"{\"name\":\"Renamed " + unique() + "\"}", version("property_categories", id), this.metamodelAdmin);
	}

	private static final List<String> TARGETS = List.of("plateau", "catalog", "catalog view", "folder", "delta", "person",
			"person metatype", "override roles", "re-import setting", "labels", "property category");

	static Stream<String> targets() {
		return TARGETS.stream();
	}

	private Target target(String name) {
		return switch (name) {
			case "plateau" -> plateau();
			case "catalog" -> catalog();
			case "catalog view" -> catalogView();
			case "folder" -> folder();
			case "delta" -> delta();
			case "person" -> person();
			case "person metatype" -> visibility();
			case "override roles" -> overrideRoles();
			case "re-import setting" -> reimport();
			case "labels" -> labels();
			case "property category" -> category();
			default -> throw new IllegalArgumentException(name);
		};
	}

	// ── the rule ────────────────────────────────────────────────────────────────────────────────────────────────────

	@ParameterizedTest(name = "{0}")
	@MethodSource("targets")
	void theVersionReadIsAcceptedAndRaisedByOne(String name) {
		Target target = target(name);
		int before = target.version().getAsInt();
		MvcTestResult result = write(target, quoted(before));
		assertThat(result.getResponse().getStatus()).as(text(result)).isBetween(200, 204);
		if (target.removes()) {
			assertThat(this.jdbc.queryForObject("SELECT count(*) FROM entity_deltas WHERE id = ?::uuid", Integer.class,
					target.path().substring(target.path().lastIndexOf('/') + 1))).isZero();
		}
		else {
			assertThat(target.version().getAsInt()).isEqualTo(before + 1);
		}
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("targets")
	void aStaleVersionIsRejectedWithTheCurrentVersionAndChangesAndAuditsNothing(String name) {
		Target target = target(name);
		int before = target.version().getAsInt();
		long events = events();
		MvcTestResult result = write(target, quoted(before + 1));
		assertThat(result.getResponse().getStatus()).isEqualTo(412);
		JsonNode problem = body(result);
		assertThat(problem.path("type").asString()).isEqualTo("urn:oea:problem:stale-version");
		assertThat(problem.path("title").asString()).isEqualTo("Changed meanwhile");
		assertThat(problem.path("currentVersion").asInt()).isEqualTo(before);
		assertThat(target.version().getAsInt()).isEqualTo(before);
		assertThat(events()).isEqualTo(events);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("targets")
	void aMissingHeaderIsPreconditionRequiredAndChangesNothing(String name) {
		Target target = target(name);
		int before = target.version().getAsInt();
		long events = events();
		MvcTestResult result = write(target, null);
		assertThat(result.getResponse().getStatus()).isEqualTo(428);
		assertThat(body(result).path("type").asString()).isEqualTo("urn:oea:problem:precondition-required");
		assertThat(body(result).path("title").asString()).isEqualTo("If-Match required");
		assertThat(body(result).has("currentVersion")).isFalse();
		assertThat(target.version().getAsInt()).isEqualTo(before);
		assertThat(events()).isEqualTo(events);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("targets")
	void anEmptyHeaderIsPreconditionRequired(String name) {
		Target target = target(name);
		int before = target.version().getAsInt();
		assertThat(write(target, "").getResponse().getStatus()).isEqualTo(428);
		assertThat(target.version().getAsInt()).isEqualTo(before);
	}

	/** The forms that are not one strong ETag of a version: each is 412, the current version included. */
	@ParameterizedTest(name = "If-Match {0}")
	@ValueSource(strings = { "*", "W/\"@\"", "\"@\", \"9\"", "@", "\"0\"", "\"0@\"", "\"-1\"", "\"2147483648\"",
			"\"99999999999\"", "\"\"" })
	void everyOtherFormIsRejectedWithPreconditionFailed(String form) {
		Target target = plateau();
		int before = target.version().getAsInt();
		MvcTestResult result = write(target, form.replace("@", String.valueOf(before)));
		assertThat(result.getResponse().getStatus()).isEqualTo(412);
		assertThat(body(result).path("type").asString()).isEqualTo("urn:oea:problem:stale-version");
		assertThat(target.version().getAsInt()).isEqualTo(before);
	}

	// spec "Lowest version" and "Largest version": a new resource has version 1; 2147483647 is compared, one above is not
	@Test
	void aNewResourceHasVersionOneAndAcceptsIt() {
		Target target = plateau();
		assertThat(target.version().getAsInt()).isOne();
		assertThat(write(target, "\"0\"").getResponse().getStatus()).isEqualTo(412);
		assertThat(write(target, "\"1\"").getResponse().getStatus()).isEqualTo(200);
		assertThat(target.version().getAsInt()).isEqualTo(2);
	}

	@Test
	void theLargestVersionIsComparedAndTheNextOneIsRejected() {
		Target target = plateau();
		this.jdbc.update("UPDATE plateaus SET version = 2147483647 WHERE id = ?::uuid", target.path().substring(target.path().lastIndexOf('/') + 1));
		assertThat(write(target, "\"2147483648\"").getResponse().getStatus()).isEqualTo(412);
		MvcTestResult stale = write(target, "\"2147483646\"");
		assertThat(stale.getResponse().getStatus()).isEqualTo(412);
		assertThat(body(stale).path("currentVersion").asInt()).isEqualTo(Integer.MAX_VALUE);
	}

	// spec "Version after a change": the answer carries the new version in the body and as ETag; a read returns the same
	@Test
	void theAnswerAndTheReadCarryTheNewVersionInTheBodyAndAsEtag() {
		Target target = plateau();
		MvcTestResult result = write(target, "\"1\"");
		assertThat(body(result).path("version").asInt()).isEqualTo(2);
		assertThat(result.getResponse().getHeader("ETag")).isEqualTo("\"2\"");
		MvcTestResult read = call(HttpMethod.GET, target.path(), null, this.kurt, null);
		assertThat(body(read).path("version").asInt()).isEqualTo(2);
		assertThat(read.getResponse().getHeader("ETag")).isEqualTo("\"2\"");
	}

	@Test
	void aNewResourceIsReturnedInVersionOne() {
		String solution = id(created(call(HttpMethod.POST, "/api/v1/solutions", "{\"name\":\"Solution " + unique() + "\"}",
				this.kurt, null)));
		MvcTestResult delta = call(HttpMethod.POST, "/api/v1/solutions/" + solution + "/deltas",
				"{\"deltaType\":\"new\",\"metatypeId\":\"" + this.metatype + "\",\"name\":\"New " + unique() + "\"}",
				this.kurt, null);
		assertThat(body(delta).path("version").asInt()).isOne();
	}

	// ── order of the checks ─────────────────────────────────────────────────────────────────────────────────────────

	// spec "Without permission": 403, not 412
	@Test
	void aMissingPermissionIsAnsweredBeforeTheVersion() {
		Target catalog = catalog();
		int before = catalog.version().getAsInt();
		MvcTestResult denied = call(catalog.method(), catalog.path(), catalog.body(), this.viewer, quoted(before + 5));
		assertThat(denied.getResponse().getStatus()).isEqualTo(403);
		assertThat(body(denied).has("currentVersion")).isFalse();
		assertThat(catalog.version().getAsInt()).isEqualTo(before);
	}

	@Test
	void aMissingResourceWithAHeaderIsNotFoundNotStale() {
		String unknown = UUID.randomUUID().toString();
		assertThat(call(HttpMethod.PUT, "/api/v1/catalogs/" + unknown + "/columns", "{\"columns\":[]}", this.kurt, "\"7\"")
			.getResponse()
			.getStatus()).isEqualTo(404);
		assertThat(call(HttpMethod.PUT, "/api/v1/plateaus/" + unknown,
				"{\"name\":\"X\",\"succeeds\":\"" + unknown + "\",\"basis\":\"catalog\"}", this.kurt, "\"7\"")
			.getResponse()
			.getStatus()).isEqualTo(404);
	}

	@Test
	void theVersionIsCheckedBeforeTheRulesOfTheDomain() {
		Target plateau = plateau();
		int before = plateau.version().getAsInt();
		// an invalid body: the stale version wins over the 422 of the domain
		MvcTestResult result = call(plateau.method(), plateau.path(), "{\"name\":\" \",\"basis\":\"catalog\"}", this.kurt,
				quoted(before + 1));
		assertThat(result.getResponse().getStatus()).isEqualTo(412);
		MvcTestResult invalid = call(plateau.method(), plateau.path(), "{\"name\":\" \",\"basis\":\"catalog\"}", this.kurt,
				quoted(before));
		assertThat(invalid.getResponse().getStatus()).isEqualTo(422);
		assertThat(plateau.version().getAsInt()).isEqualTo(before);
	}

	// ── what a version covers ───────────────────────────────────────────────────────────────────────────────────────

	// spec "Two architects edit the same delta" for the same version in parallel: exactly one succeeds
	@Test
	void twoWritesWithTheSameVersionInParallelLetExactlyOneSucceed() throws Exception {
		Target target = plateau();
		int before = target.version().getAsInt();
		ExecutorService executor = Executors.newFixedThreadPool(4);
		try {
			List<Callable<Integer>> writes = java.util.stream.IntStream.range(0, 4)
				.<Callable<Integer>>mapToObj((i) -> () -> write(target, quoted(before)).getResponse().getStatus())
				.toList();
			List<Integer> statuses = new java.util.ArrayList<>();
			for (Future<Integer> future : executor.invokeAll(writes)) {
				statuses.add(future.get());
			}
			assertThat(statuses).filteredOn((status) -> status == 200).hasSize(1);
			assertThat(statuses).filteredOn((status) -> status == 412).hasSize(3);
			assertThat(target.version().getAsInt()).isEqualTo(before + 1);
		}
		finally {
			executor.shutdownNow();
		}
	}

	// design D2: the renumbering of siblings by a move does not raise their versions; an entry does not raise its folder
	@Test
	void aMoveRaisesTheMovedFolderOnlyAndAnEntryDoesNotRaiseItsFolder() {
		String first = folderId("A " + unique());
		String second = folderId("B " + unique());
		IntSupplier firstVersion = version("tree_nodes", first);
		IntSupplier secondVersion = version("tree_nodes", second);
		int firstBefore = firstVersion.getAsInt();
		int secondBefore = secondVersion.getAsInt();
		MvcTestResult moved = call(HttpMethod.PUT, "/api/v1/tree-nodes/" + second + "/position",
				"{\"parentId\":\"" + this.rootFolder + "\",\"position\":0}", this.kurt, quoted(secondBefore));
		assertThat(moved.getResponse().getStatus()).isEqualTo(200);
		assertThat(secondVersion.getAsInt()).isEqualTo(secondBefore + 1);
		assertThat(firstVersion.getAsInt()).isEqualTo(firstBefore);

		MvcTestResult placed = call(HttpMethod.POST, "/api/v1/tree-nodes/" + first + "/items",
				"{\"itemType\":\"catalog\",\"referenceId\":\"" + catalog().path().split("/")[4] + "\"}", this.kurt, null);
		assertThat(placed.getResponse().getStatus()).isEqualTo(201);
		assertThat(firstVersion.getAsInt()).isEqualTo(firstBefore);
	}

	// design D2: a write that proceeds without a stored change keeps the version; the list of override roles again
	@Test
	void theSameOverrideRolesAgainKeepTheVersion() {
		Target roles = overrideRoles();
		int before = roles.version().getAsInt();
		assertThat(write(roles, quoted(before)).getResponse().getStatus()).isEqualTo(200);
		int after = roles.version().getAsInt();
		assertThat(after).isEqualTo(before + 1);
		assertThat(write(roles, quoted(after)).getResponse().getStatus()).isEqualTo(200);
		assertThat(roles.version().getAsInt()).isEqualTo(after);
	}

	// design D5: the own resources under /me/ need no If-Match
	@Test
	void theOwnPreferencesNeedNoIfMatch() {
		MvcTestResult result = call(HttpMethod.PUT, "/api/v1/me/preferences", "{\"uiLanguage\":\"de\"}", this.kurt, null);
		assertThat(result.getResponse().getStatus()).isEqualTo(204);
	}

	// ── helpers ─────────────────────────────────────────────────────────────────────────────────────────────────────

	private MvcTestResult write(Target target, String ifMatch) {
		return call(target.method(), target.path(), target.body(), target.by(), ifMatch);
	}

	/** A request as written: the filter that adds the version is switched off; {@code ifMatch} null sends no header. */
	private MvcTestResult call(HttpMethod method, String path, String body, TestSession session, String ifMatch) {
		var request = this.mvc.method(method)
			.uri(path)
			.cookie(new Cookie(SessionCookie.NAME, session.token()))
			.header(CsrfOriginFilter.HEADER, session.csrfToken())
			.header(CurrentVersionFilter.WITHOUT_FILTER, "true");
		if (ifMatch != null) {
			request = request.header("If-Match", ifMatch);
		}
		if (body != null) {
			request = request.contentType("application/json").content(body);
		}
		return request.exchange();
	}

	/** Creates a folder under the root and returns its ID. */
	private String folderId(String name) {
		JsonNode tree = created(call(HttpMethod.POST, "/api/v1/tree-nodes",
				"{\"name\":\"" + name + "\",\"parentId\":\"" + this.rootFolder + "\"}", this.kurt, null));
		for (JsonNode child : tree.path("children")) {
			if (name.equals(child.path("name").asString())) {
				return id(child);
			}
		}
		throw new AssertionError("folder " + name + " not created: " + tree);
	}

	private IntSupplier version(String table, String id) {
		return () -> this.jdbc.queryForObject("SELECT version FROM " + table + " WHERE id = ?::uuid", Integer.class, id);
	}

	private long events() {
		return this.jdbc.queryForObject("SELECT count(*) FROM audit.events", Long.class);
	}

	private static String text(MvcTestResult result) {
		try {
			return result.getResponse().getContentAsString();
		}
		catch (java.io.UnsupportedEncodingException ex) {
			throw new java.io.UncheckedIOException(ex);
		}
	}

	private static String quoted(int version) {
		return "\"" + version + "\"";
	}

	private static String unique() {
		return UUID.randomUUID().toString().substring(0, 8);
	}

	private static JsonNode created(MvcTestResult result) {
		assertThat(result.getResponse().getStatus()).as(text(result)).isBetween(200, 201);
		return body(result);
	}

	private static String id(JsonNode node) {
		return node.path("id").asString();
	}

	private static JsonNode body(MvcTestResult result) {
		try {
			return JsonMapper.shared().readTree(text(result));
		}
		catch (Exception ex) {
			throw new AssertionError(text(result), ex);
		}
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-locking").toString();
		}
		catch (java.io.IOException ex) {
			throw new java.io.UncheckedIOException(ex);
		}
	}

}
