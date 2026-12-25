package io.oea.app.navigation;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.security.OeaPrincipal;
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
import jakarta.servlet.http.Cookie;
import java.nio.file.Files;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The category Dashboards of the solution browser (us-176-dashboards-in-explorer, D1 and D2;
 * navigation/solution-browser) on an own database, so that counts and pages are exact. Kurt is an
 * enterprise architect, Michael a viewer with a personal dashboard, Sandra holds {@code viewer}
 * and {@code system-admin}, that is {@code settings:manage}. The tests read the raw answers.
 */
@SpringBootTest
@AutoConfigureMockMvc
class BrowserDashboardTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final String BROWSER = "/api/v1/views/browser";

	private static final String ITEMS = "/api/v1/views/browser/items";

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

	@Autowired
	private Browser browser;

	private TestPrincipals principals;

	private TestSession kurt;

	private TestSession michael;

	private TestSession sandra;

	private long kurtId;

	private long michaelId;

	private long sandraId;

	@BeforeEach
	void instance() {
		this.principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.kurt = this.principals.personWithIdpRole("enterprise-architect");
		this.michael = this.principals.personWithIdpRole("viewer");
		this.sandra = this.principals.personWithIdpRoles("viewer", "system-admin");
		this.kurtId = person(this.kurt);
		this.michaelId = person(this.michael);
		this.sandraId = person(this.sandra);
		this.jdbc.update("DELETE FROM dashboards");
	}

	@Test
	void countAndListShowSharedAndOwnDashboardsOnly() {
		String shared = "IT Costs " + suffix();
		String other = "Run Costs " + suffix();
		String own = "Kurt Draft " + suffix();
		String foreign = "Cloud Spending " + suffix();
		dashboard(shared, "instance", this.michaelId);
		dashboard(other, "instance", this.kurtId);
		dashboard(own, "personal", this.kurtId);
		dashboard(foreign, "personal", this.michaelId);
		MvcTestResult top = get(BROWSER, this.kurt);
		assertThat(ok(top).path("currentState").path("dashboards").asInt()).isEqualTo(3);
		MvcTestResult list = items("dashboards", 0, 50, this.kurt);
		assertThat(names(ok(list).path("items"))).containsExactlyInAnyOrder(shared, other, own);
		assertThat(content(list)).doesNotContain(foreign);
		assertThat(ok(list).path("page").path("totalElements").asInt()).isEqualTo(3);
		JsonNode item = byName(ok(list).path("items"), own);
		assertThat(item.path("kind").asString()).isEqualTo("dashboard");
		assertThat(item.path("childCount").asInt()).isZero();
		assertThat(item.path("version").asInt()).isZero();
		assertThat(item.path("structuringAid").asBoolean()).isFalse();
		assertThat(item.path("metatypeAbbreviation").isNull()).isTrue();
	}

	@Test
	void aHolderOfSettingsManageSeesNoPersonalDashboardOfOthers() {
		dashboard("Shared Board " + suffix(), "instance", this.kurtId);
		String foreign = "Cloud Spending " + suffix();
		String kurtsOwn = "Kurt Secret " + suffix();
		dashboard(foreign, "personal", this.michaelId);
		dashboard(kurtsOwn, "personal", this.kurtId);
		dashboard("Sandra Own " + suffix(), "personal", this.sandraId);
		MvcTestResult top = get(BROWSER, this.sandra);
		assertThat(ok(top).path("currentState").path("dashboards").asInt()).isEqualTo(2);
		assertThat(content(top)).doesNotContain(foreign).doesNotContain(kurtsOwn);
		MvcTestResult list = items("dashboards", 0, 200, this.sandra);
		assertThat(ok(list).path("items")).hasSize(2);
		assertThat(content(list)).doesNotContain(foreign).doesNotContain(kurtsOwn);
		// the personal dashboard of Kurt is invisible to Michael as well
		assertThat(content(items("dashboards", 0, 200, this.michael))).doesNotContain(kurtsOwn);
	}

	@Test
	void aCallerThatIsNoPersonSeesSharedDashboardsOnly() {
		String shared = "Shared " + suffix();
		String personal = "Kurt Personal " + suffix();
		dashboard(shared, "instance", this.kurtId);
		dashboard(personal, "personal", this.kurtId);
		OeaPrincipal account = OeaPrincipal.serviceAccount(this.kurtId, UUID.randomUUID(), "robot", Instant.now());
		Browser.ItemPage page = this.browser.items(account, Browser.CURRENT_STATE, null, Browser.DASHBOARDS, null, 0,
				50);
		assertThat(page.items().stream().map(Browser.Item::name)).containsExactly(shared);
		assertThat(this.browser.top(account).currentState().dashboards()).isEqualTo(1);
	}

	@Test
	void noDashboardGivesAnEmptyPageAndCountZero() {
		assertThat(ok(get(BROWSER, this.kurt)).path("currentState").path("dashboards").asInt()).isZero();
		JsonNode page = ok(items("dashboards", 0, 50, this.kurt));
		assertThat(page.path("items")).isEmpty();
		assertThat(page.path("page").path("totalElements").asInt()).isZero();
	}

	@Test
	void orderedByNameIgnoringCaseThenById() {
		String suffix = suffix();
		dashboard("b-board " + suffix, "instance", this.kurtId);
		dashboard("A-board " + suffix, "instance", this.kurtId);
		dashboard("a-board2 " + suffix, "instance", this.kurtId);
		dashboard("C-board " + suffix, "personal", this.kurtId);
		assertThat(names(ok(items("dashboards", 0, 50, this.kurt)).path("items"))).containsExactly(
				"A-board " + suffix, "a-board2 " + suffix, "b-board " + suffix, "C-board " + suffix);
	}

	@Test
	void equalNamesOrderById() {
		// the unique index forbids equal shared names; a shared and a personal dashboard can share one
		String name = "Same " + suffix();
		UUID shared = dashboard(name, "instance", this.michaelId);
		UUID personal = dashboard(name, "personal", this.kurtId);
		List<String> ids = new ArrayList<>();
		ok(items("dashboards", 0, 50, this.kurt)).path("items").forEach((node) -> ids.add(node.path("id").asString()));
		List<String> expected = List.of(shared.toString(), personal.toString()).stream().sorted().toList();
		assertThat(ids).containsExactlyElementsOf(expected);
	}

	@Test
	void fiftyDashboardsFitOnePageAndThe51stIsOnTheSecond() {
		for (int index = 1; index <= 50; index++) {
			dashboard(String.format("Board %02d", index), "instance", this.kurtId);
		}
		JsonNode full = ok(items("dashboards", 0, 50, this.kurt));
		assertThat(full.path("items")).hasSize(50);
		assertThat(full.path("page").path("totalPages").asInt()).isEqualTo(1);
		dashboard("Board 51", "instance", this.kurtId);
		JsonNode first = ok(get(ITEMS + "?scope=current-state&category=dashboards", this.kurt));
		assertThat(first.path("items")).hasSize(50);
		assertThat(first.path("page").path("totalPages").asInt()).isEqualTo(2);
		assertThat(first.path("page").path("totalElements").asInt()).isEqualTo(51);
		JsonNode second = ok(items("dashboards", 1, 50, this.kurt));
		assertThat(names(second.path("items"))).containsExactly("Board 51");
		assertThat(ok(get(BROWSER, this.kurt)).path("currentState").path("dashboards").asInt()).isEqualTo(51);
	}

	@ParameterizedTest
	@ValueSource(ints = { 1, 200 })
	void pageSizeAtTheLimitsIsAccepted(int pageSize) {
		dashboard("Limit " + suffix(), "instance", this.kurtId);
		assertThat(items("dashboards", 0, pageSize, this.kurt)).hasStatus(HttpStatus.OK);
	}

	@ParameterizedTest
	@ValueSource(ints = { 0, 201 })
	void pageSizeOutsideTheLimitsGives400(int pageSize) {
		assertThat(items("dashboards", 0, pageSize, this.kurt)).hasStatus(HttpStatus.BAD_REQUEST);
	}

	@Test
	void pageZeroIsAcceptedAndMinusOneGives400() {
		assertThat(items("dashboards", 0, 50, this.kurt)).hasStatus(HttpStatus.OK);
		assertThat(items("dashboards", -1, 50, this.kurt)).hasStatus(HttpStatus.BAD_REQUEST);
	}

	@Test
	void aSolutionHasNoCategoryDashboards() {
		UUID solution = this.jdbc.queryForObject("""
				INSERT INTO solutions (id, name, status, owner_id, created_by)
				VALUES (gen_random_uuid(), ?, 'draft', ?, ?) RETURNING id""", UUID.class, "Solution " + suffix(),
				this.kurtId, this.kurtId);
		MvcTestResult result = get(ITEMS + "?scope=solution&solutionId=" + solution + "&category=dashboards",
				this.kurt);
		assertThat(result).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(body(result).path("invalidFields").get(0).asString()).isEqualTo("category");
	}

	@Test
	void parentEntityIdOfTheCategoryDashboardsGives422NamingIt() {
		MvcTestResult result = get(ITEMS + "?scope=current-state&category=dashboards&parentEntityId=1", this.kurt);
		assertThat(result).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(body(result).path("invalidFields").get(0).asString()).isEqualTo("parentEntityId");
	}

	@Test
	void withoutEntityReadOrSession() {
		TestSession nobody = this.principals.personWithoutRole();
		assertThat(items("dashboards", 0, 50, nobody)).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(this.mvc.get().uri(ITEMS + "?scope=current-state&category=dashboards").exchange())
			.hasStatus(HttpStatus.UNAUTHORIZED);
	}

	@ParameterizedTest
	@CsvSource({ "instance, true", "personal, false" })
	void aSharedDashboardIsListedForOthersAPersonalOneIsNot(String scope, boolean listed) {
		String name = "Becomes " + suffix();
		dashboard(name, scope, this.michaelId);
		assertThat(names(ok(items("dashboards", 0, 50, this.kurt)).path("items")).contains(name)).isEqualTo(listed);
		assertThat(names(ok(items("dashboards", 0, 50, this.michael)).path("items"))).contains(name);
	}

	// helpers

	private long person(TestSession session) {
		return this.jdbc.queryForObject("SELECT person_id FROM sessions WHERE id = ?", Long.class,
				session.sessionId());
	}

	private UUID dashboard(String name, String scope, long ownerId) {
		return this.jdbc.queryForObject("""
				INSERT INTO dashboards (name, scope, owner_id, created_by, updated_by)
				VALUES (?, ?, ?, ?, ?) RETURNING id""", UUID.class, name, scope, ownerId, ownerId, ownerId);
	}

	private MvcTestResult items(String category, int page, int pageSize, TestSession session) {
		return get(ITEMS + "?scope=current-state&category=" + category + "&page=" + page + "&pageSize=" + pageSize,
				session);
	}

	private MvcTestResult get(String path, TestSession session) {
		return this.mvc.get()
			.uri(path)
			.cookie(new Cookie(SessionCookie.NAME, session.token()))
			.header(CsrfOriginFilter.HEADER, session.csrfToken())
			.exchange();
	}

	private static JsonNode ok(MvcTestResult result) {
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
		return body(result);
	}

	private static List<String> names(JsonNode array) {
		List<String> names = new ArrayList<>();
		array.forEach((node) -> names.add(node.path("name").asString()));
		return names;
	}

	private static JsonNode byName(JsonNode array, String name) {
		for (JsonNode node : array) {
			if (name.equals(node.path("name").asString())) {
				return node;
			}
		}
		throw new AssertionError("no " + name + " in " + array);
	}

	private static String content(MvcTestResult result) {
		try {
			return result.getResponse().getContentAsString();
		}
		catch (java.io.UnsupportedEncodingException ex) {
			throw new IllegalStateException(ex);
		}
	}

	private static JsonNode body(MvcTestResult result) {
		return JsonMapper.shared().readTree(content(result));
	}

	private static String suffix() {
		return UUID.randomUUID().toString().substring(0, 8);
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-browser-dashboards").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
