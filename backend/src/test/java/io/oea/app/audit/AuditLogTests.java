package io.oea.app.audit;

import static io.oea.app.audit.AuditLogSupport.EVENTS;
import static io.oea.app.audit.AuditLogSupport.get;
import static io.oea.app.audit.AuditLogSupport.ids;
import static io.oea.app.audit.AuditLogSupport.invalidFields;
import static io.oea.app.audit.AuditLogSupport.json;
import static io.oea.app.audit.AuditLogSupport.ok;
import static io.oea.app.audit.AuditLogSupport.person;
import static io.oea.app.audit.AuditLogSupport.personOf;
import static io.oea.app.audit.AuditLogSupport.suffix;
import static io.oea.testsupport.audit.AuditEvents.event;
import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.security.Sessions;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.containers.OeaPostgres;
import io.oea.testsupport.containers.OeaTestKeys;
import java.nio.file.Files;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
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

/**
 * Spec audit/audit-log-view of us-182-read-audit-log: the list with its order, cursor, filters and
 * names, and the search of actors, on an own database. Fixture events are written with a chosen
 * time and actor, so each test lists the events of its own actor.
 */
@SpringBootTest
@AutoConfigureMockMvc
class AuditLogTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final Instant BASE = Instant.parse("2026-03-01T10:00:00Z");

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

	private TestSession max;

	@BeforeEach
	void auditor() {
		this.principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.max = this.principals.personWithIdpRole("auditor");
	}

	// Requirement: List of the audit events

	@Test
	void latestFirstAndEqualTimesByIdDescending() {
		long anna = person(this.jdbc, "Anna " + suffix());
		long oldest = event(this.jdbc, "entity.updated").person(anna).at(BASE).insert();
		long first = event(this.jdbc, "role.assigned").person(anna).at(BASE.plusSeconds(60)).insert();
		long second = event(this.jdbc, "role.assigned").person(anna).at(BASE.plusSeconds(60)).insert();
		long newest = event(this.jdbc, "entity.updated").person(anna).at(BASE.plusSeconds(120)).insert();

		JsonNode page = ok(list("actorType=person&actorRef=" + anna));
		assertThat(ids(page)).containsExactly(newest, second, first, oldest);
		JsonNode item = page.path("items").get(0);
		assertThat(item.path("eventType").asString()).isEqualTo("entity.updated");
		assertThat(item.path("occurredAt").asString()).startsWith("2026-03-01T10:02:00");
		assertThat(item.path("category").asString()).isEqualTo("change");
		assertThat(item.path("severity").asString()).isEqualTo("info");
		assertThat(item.path("outcome").asString()).isEqualTo("success");
		assertThat(page.path("nextCursor").isNull()).isTrue();
	}

	@ParameterizedTest
	@CsvSource({ "1,200", "100,200", "0,400", "101,400", "-1,400" })
	void pageSizeBoundaries(int pageSize, int status) {
		long anna = person(this.jdbc, "Anna " + suffix());
		for (int i = 0; i < 3; i++) {
			event(this.jdbc, "entity.updated").person(anna).at(BASE.plusSeconds(i)).insert();
		}
		MvcTestResult result = list("actorType=person&actorRef=" + anna + "&pageSize=" + pageSize);
		assertThat(result.getResponse().getStatus()).isEqualTo(status);
		if (status == 200) {
			assertThat(json(result).path("items")).hasSize(Math.min(pageSize, 3));
		}
	}

	@Test
	void pagesFollowEachOtherAndAnEventWrittenBetweenThemChangesNothing() {
		long anna = person(this.jdbc, "Anna " + suffix());
		List<Long> written = new ArrayList<>();
		for (int i = 0; i < 7; i++) {
			// every third event shares its time with the previous one
			written.add(0, event(this.jdbc, "entity.updated").person(anna).at(BASE.plusSeconds(i / 3 * 10)).insert());
		}
		String filter = "actorType=person&actorRef=" + anna + "&pageSize=3";
		JsonNode first = ok(list(filter));
		assertThat(first.path("nextCursor").asString()).isNotEmpty();
		// a newer event is written after the first page
		long newer = event(this.jdbc, "entity.updated").person(anna).at(BASE.plusSeconds(500)).insert();
		JsonNode second = ok(list(filter + "&cursor=" + first.path("nextCursor").asString()));
		JsonNode third = ok(list(filter + "&cursor=" + second.path("nextCursor").asString()));
		List<Long> all = new ArrayList<>(ids(first));
		all.addAll(ids(second));
		all.addAll(ids(third));
		assertThat(all).containsExactlyElementsOf(written).doesNotContain(newer);
		assertThat(third.path("nextCursor").isNull()).isTrue();
		// the list loaded again shows it first
		assertThat(ids(ok(list(filter))).getFirst()).isEqualTo(newer);
	}

	@Test
	void aCursorOfAnotherQueryOrAMalformedOneNamesCursor() {
		long anna = person(this.jdbc, "Anna " + suffix());
		for (int i = 0; i < 4; i++) {
			event(this.jdbc, "entity.updated").person(anna).at(BASE.plusSeconds(i)).insert();
		}
		String filter = "actorType=person&actorRef=" + anna + "&pageSize=2";
		String cursor = ok(list(filter)).path("nextCursor").asString();
		assertThat(ok(list(filter + "&cursor=" + cursor)).path("items")).hasSize(2);
		assertThat(invalidFields(list(filter + "&severity=high&cursor=" + cursor))).containsExactly("cursor");
		assertThat(invalidFields(list(filter + "&category=access&cursor=" + cursor))).containsExactly("cursor");
		assertThat(invalidFields(list("actorType=person&actorRef=" + anna + "&pageSize=3&cursor=" + cursor)))
			.containsExactly("cursor");
		assertThat(invalidFields(list(filter + "&cursor=not-a-cursor"))).containsExactly("cursor");
		assertThat(invalidFields(list(filter + "&cursor=" + "e".repeat(2000)))).containsExactly("cursor");
		assertThat(list(filter + "&cursor=" + "e".repeat(2001))).hasStatus(HttpStatus.BAD_REQUEST);
	}

	@Test
	void everyFilterAloneAndTogether() {
		long kurt = person(this.jdbc, "Kurt " + suffix());
		long a = event(this.jdbc, "t.a").person(kurt).at(BASE.plusSeconds(1)).insert();
		long b = event(this.jdbc, "t.b").person(kurt).at(BASE.plusSeconds(2)).category("security").severity("warning")
			.outcome("denied").insert();
		long c = event(this.jdbc, "t.c").person(kurt).at(BASE.plusSeconds(3)).category("access").severity("high")
			.outcome("failure").insert();
		long d = event(this.jdbc, "t.a").person(kurt).at(BASE.plusSeconds(4)).category("system").severity("critical")
			.insert();
		String actor = "actorType=person&actorRef=" + kurt;
		assertThat(ids(ok(list(actor)))).containsExactly(d, c, b, a);
		assertThat(ids(ok(list(actor + "&eventType=t.a")))).containsExactly(d, a);
		assertThat(ids(ok(list(actor + "&eventType=t.a&eventType=t.c")))).containsExactly(d, c, a);
		assertThat(ids(ok(list(actor + "&category=security")))).containsExactly(b);
		assertThat(ids(ok(list(actor + "&severity=high")))).containsExactly(c);
		assertThat(ids(ok(list(actor + "&severity=high&severity=critical")))).containsExactly(d, c);
		assertThat(ids(ok(list(actor + "&outcome=denied")))).containsExactly(b);
		assertThat(ids(ok(list(actor + "&outcome=failure&severity=warning")))).isEmpty();
		assertThat(ids(ok(list(actor + "&outcome=denied&severity=warning")))).containsExactly(b);
		assertThat(ids(ok(list(actor + "&from=" + BASE.plusSeconds(2) + "&to=" + BASE.plusSeconds(3))))).containsExactly(c,
				b);
		assertThat(ids(ok(list(actor + "&eventType=t.a&severity=critical&outcome=success&category=system&from="
				+ BASE.plusSeconds(4) + "&to=" + BASE.plusSeconds(4))))).containsExactly(d);
		// actor type alone: the events of another kind of actor are not listed
		assertThat(ids(ok(list("actorType=unauthenticated&eventType=t.a")))).doesNotContain(a, d);
		assertThat(ok(list(actor + "&eventType=nothing-like-this")).path("items")).isEmpty();
	}

	@ParameterizedTest
	@CsvSource({ "1,200", "20,200", "21,400" })
	void eventTypeCountBoundary(int count, int status) {
		StringBuilder query = new StringBuilder("actorType=system");
		for (int i = 0; i < count; i++) {
			query.append("&eventType=type.").append(i);
		}
		assertThat(list(query.toString()).getResponse().getStatus()).isEqualTo(status);
	}

	@ParameterizedTest
	@CsvSource({ "100,200", "101,400" })
	void eventTypeLengthBoundary(int length, int status) {
		assertThat(list("actorType=system&eventType=" + "t".repeat(length)).getResponse().getStatus())
			.isEqualTo(status);
	}

	@ParameterizedTest
	@CsvSource({ "4,200", "5,400" })
	void severityCountBoundary(int count, int status) {
		List<String> values = List.of("info", "warning", "high", "critical", "info");
		StringBuilder query = new StringBuilder("actorType=system");
		values.subList(0, count).forEach((value) -> query.append("&severity=").append(value));
		assertThat(list(query.toString()).getResponse().getStatus()).isEqualTo(status);
	}

	@Test
	void periodBoundariesAreInclusiveAtTheMicrosecond() {
		long anna = person(this.jdbc, "Anna " + suffix());
		Instant from = BASE.plus(1, ChronoUnit.HOURS);
		Instant to = from.plusSeconds(30);
		long before = event(this.jdbc, "e").person(anna).at(from.minus(1, ChronoUnit.MICROS)).insert();
		long atFrom = event(this.jdbc, "e").person(anna).at(from).insert();
		long atTo = event(this.jdbc, "e").person(anna).at(to).insert();
		long after = event(this.jdbc, "e").person(anna).at(to.plus(1, ChronoUnit.MICROS)).insert();
		String actor = "actorType=person&actorRef=" + anna;
		assertThat(ids(ok(list(actor + "&from=" + from + "&to=" + to)))).containsExactly(atTo, atFrom)
			.doesNotContain(before, after);
		// one point in time
		assertThat(ids(ok(list(actor + "&from=" + from + "&to=" + from)))).containsExactly(atFrom);
		// the start one microsecond after the end
		assertThat(invalidFields(list(actor + "&from=" + from.plus(1, ChronoUnit.MICROS) + "&to=" + from)))
			.containsExactly("from");
	}

	@ParameterizedTest
	@ValueSource(strings = { "actorRef=1", "actorType=system&actorRef=1", "actorType=unauthenticated&actorRef=1",
			"actorType=person&actorRef=abc", "actorType=person&actorRef=0", "actorType=person&actorRef=-1",
			"actorType=person&actorRef=99999999999999999999", "actorType=service-account&actorRef=1.5",
			"actorType=system-admin-account&actorRef=42", "actorType=system-admin-account&actorRef=1-1-1-1-1" })
	void actorRefThatDoesNotFitItsTypeNamesActorRef(String query) {
		assertThat(invalidFields(list(query))).containsExactly("actorRef");
	}

	@Test
	void actorRefOfEveryKindIsAccepted() {
		UUID admin = this.accounts.findAll().stream().findFirst().map((a) -> a.getId()).orElse(UUID.randomUUID());
		assertThat(list("actorType=system-admin-account&actorRef=" + admin)).hasStatus(HttpStatus.OK);
		assertThat(list("actorType=service-account&actorRef=7")).hasStatus(HttpStatus.OK);
		assertThat(list("actorType=person&actorRef=7")).hasStatus(HttpStatus.OK);
		assertThat(list("actorType=system")).hasStatus(HttpStatus.OK);
		assertThat(list("actorType=unauthenticated")).hasStatus(HttpStatus.OK);
	}

	@Test
	void actorsAreNamedWhenReadingAndARenamedPersonWithTheNewName() {
		String tag = suffix();
		long anna = person(this.jdbc, "Anna " + tag);
		long service = this.jdbc.queryForObject("""
				INSERT INTO persons (person_type, name, status) VALUES ('service-account', ?, 'active') RETURNING id""",
				Long.class, "Robot " + tag);
		TestSession admin = this.principals.systemAdmin();
		UUID adminId = this.jdbc.queryForObject("SELECT system_admin_account_id FROM sessions WHERE id = ?", UUID.class,
				admin.sessionId());
		String login = this.jdbc.queryForObject("SELECT login_name FROM system_admin_accounts WHERE id = ?",
				String.class, adminId);
		Instant at = Instant.parse("2027-06-01T00:00:00Z");
		long byPerson = event(this.jdbc, "x.person").person(anna).at(at.plusSeconds(5)).insert();
		long byService = event(this.jdbc, "x.service").serviceAccount(service).at(at.plusSeconds(4)).insert();
		long byAdmin = event(this.jdbc, "x.admin").admin(adminId).at(at.plusSeconds(3)).insert();
		long bySystem = event(this.jdbc, "x.system").at(at.plusSeconds(2)).insert();
		long byAnonymous = event(this.jdbc, "x.anonymous").actorType("unauthenticated").at(at.plusSeconds(1)).insert();
		this.jdbc.update("UPDATE persons SET name = ? WHERE id = ?", "Anna Meier " + tag, anna);

		JsonNode page = ok(list("from=" + at + "&to=" + at.plusSeconds(10)));
		assertThat(ids(page)).containsExactly(byPerson, byService, byAdmin, bySystem, byAnonymous);
		assertThat(actor(page, byPerson)).containsExactly("person", String.valueOf(anna), "Anna Meier " + tag);
		assertThat(actor(page, byService)).containsExactly("service-account", String.valueOf(service), "Robot " + tag);
		assertThat(actor(page, byAdmin)).containsExactly("system-admin-account", adminId.toString(), login);
		assertThat(actor(page, bySystem)).containsExactly("system", null, null);
		assertThat(actor(page, byAnonymous)).containsExactly("unauthenticated", null, null);
	}

	@Test
	void theObjectNamesComeFromTheEntityThePersonOrTheDetails() {
		String tag = suffix();
		long beat = person(this.jdbc, "Beat " + tag);
		long service = this.jdbc.queryForObject("""
				INSERT INTO persons (person_type, name, status) VALUES ('service-account', ?, 'active') RETURNING id""",
				Long.class, "Robot " + tag);
		UUID client = UUID.randomUUID();
		this.jdbc.update("""
				INSERT INTO machine_credentials (client_id, person_id, client_secret_hash, expires_at)
				VALUES (?, ?, 'unused', now() + interval '1 year')""", client, service);
		Instant at = Instant.parse("2027-07-01T00:00:00Z");
		long entity = event(this.jdbc, "entity.updated").at(at.plusSeconds(1)).target("entity", "1").entity(1, "SAP ERP")
			.insert();
		long modeledPerson = event(this.jdbc, "entity.updated").at(at.plusSeconds(2)).target("entity", "2")
			.entity(2, null).insert();
		long person = event(this.jdbc, "person.updated").at(at.plusSeconds(3)).target("person", String.valueOf(beat))
			.insert();
		long account = event(this.jdbc, "service-account.updated").at(at.plusSeconds(4))
			.target("service-account", client.toString()).insert();
		long role = event(this.jdbc, "role.created").at(at.plusSeconds(5)).target("role", "reviewer")
			.details("{\"name\": \"Reviewer\"}").insert();
		long numeric = event(this.jdbc, "role.created").at(at.plusSeconds(6)).target("role", "x")
			.details("{\"name\": 42}").insert();
		long unknownPerson = event(this.jdbc, "person.updated").at(at.plusSeconds(7)).target("person", "not-a-number")
			.insert();
		JsonNode page = ok(list("from=" + at + "&to=" + at.plusSeconds(10)));
		assertThat(name(page, entity)).isEqualTo("SAP ERP");
		assertThat(name(page, modeledPerson)).isNull();
		assertThat(name(page, person)).isEqualTo("Beat " + tag);
		assertThat(name(page, account)).isEqualTo("Robot " + tag);
		assertThat(name(page, role)).isEqualTo("Reviewer");
		assertThat(name(page, numeric)).isNull();
		assertThat(name(page, unknownPerson)).isNull();
		assertThat(page.path("items").get(0).path("targetType").asString()).isEqualTo("person");
	}

	@Test
	void anItemHasNeitherTheIpAddressNorTheDetailsNorTheChainFields() {
		long anna = person(this.jdbc, "Anna " + suffix());
		long login = event(this.jdbc, "auth.login").person(anna).category("security").sourceIp("203.0.113.9")
			.details("{\"method\": \"password\"}").insert();
		JsonNode item = ok(list("actorType=person&actorRef=" + anna)).path("items").get(0);
		assertThat(item.path("id").asLong()).isEqualTo(login);
		for (String hidden : List.of("sourceIp", "details", "requestId", "agentId", "agentLabel", "agentRun", "chainSeq",
				"recordHash", "changes")) {
			assertThat(item.has(hidden)).as(hidden).isFalse();
		}
		assertThat(item.path("changeCount").asInt()).isZero();
		assertThat(item.toString()).doesNotContain("203.0.113.9").doesNotContain("password");
	}

	@Test
	void theChangeCountIsTheNumberOfStoredChanges() {
		long anna = person(this.jdbc, "Anna " + suffix());
		long id = event(this.jdbc, "entity.updated").person(anna).insert();
		for (String name : List.of("name", "description")) {
			this.jdbc.update("""
					INSERT INTO audit.event_changes (event_id, property_name, system_field, old_value, new_value,
					    chain_seq, hash_version, prev_hash, record_hash)
					VALUES (?, ?, true, 'a', 'b', 0, 0, ''::bytea, ''::bytea)""", id, name);
		}
		assertThat(ok(list("actorType=person&actorRef=" + anna)).path("items").get(0).path("changeCount").asInt())
			.isEqualTo(2);
	}

	@ParameterizedTest
	@ValueSource(strings = { "category=nothing", "outcome=nothing", "severity=nothing", "actorType=nothing" })
	void aValueOutsideAnEnumerationAnswers400(String query) {
		assertThat(list(query)).hasStatus(HttpStatus.BAD_REQUEST);
	}

	// Requirement: Filters of the audit log, search of actors

	@ParameterizedTest
	@CsvSource({ "' a ',400", "a,400", "ab,200", "' ab ',200", "'',400" })
	void actorSearchLengthBoundariesLow(String q, int status) {
		assertThat(search(q).getResponse().getStatus()).isEqualTo(status);
	}

	@Test
	void actorSearchLengthBoundariesHigh() {
		assertThat(search("q".repeat(100))).hasStatus(HttpStatus.OK);
		assertThat(invalidFields(search("q".repeat(101)))).containsExactly("q");
		assertThat(search("q".repeat(100) + "  ")).hasStatus(HttpStatus.OK);
	}

	@Test
	void actorSearchFindsPeopleServiceAccountsAndAdministratorsWithEventsOnly() {
		String tag = "Zq" + suffix();
		long anna = person(this.jdbc, "Anna " + tag);
		long beat = person(this.jdbc, "Beat " + tag);
		long robot = this.jdbc.queryForObject("""
				INSERT INTO persons (person_type, name, status) VALUES ('service-account', ?, 'active') RETURNING id""",
				Long.class, "Robot " + tag);
		TestSession admin = this.principals.systemAdmin();
		UUID adminId = this.jdbc.queryForObject("SELECT system_admin_account_id FROM sessions WHERE id = ?", UUID.class,
				admin.sessionId());
		this.jdbc.update("UPDATE system_admin_accounts SET login_name = ? WHERE id = ?", "root-" + tag.toLowerCase(), adminId);
		event(this.jdbc, "x").person(anna).insert();
		event(this.jdbc, "x").serviceAccount(robot).insert();
		event(this.jdbc, "x").admin(adminId).insert();
		// Beat caused none

		JsonNode actors = ok(search(tag.toLowerCase()));
		List<String> names = new ArrayList<>();
		actors.forEach((actor) -> names.add(actor.path("name").asString()));
		assertThat(names).containsExactly("Anna " + tag, "Robot " + tag, "root-" + tag.toLowerCase());
		assertThat(actors.get(0).path("actorType").asString()).isEqualTo("person");
		assertThat(actors.get(0).path("actorRef").asString()).isEqualTo(String.valueOf(anna));
		assertThat(actors.get(1).path("actorType").asString()).isEqualTo("service-account");
		assertThat(actors.get(2).path("actorType").asString()).isEqualTo("system-admin-account");
		assertThat(actors.get(2).path("actorRef").asString()).isEqualTo(adminId.toString());
		assertThat(actors.toString()).doesNotContain("Beat").doesNotContain("@");
		assertThat(actors.get(0).propertyNames()).containsExactlyInAnyOrder("actorType", "actorRef", "name");
		assertThat(beat).isPositive();
	}

	@Test
	void actorSearchFindsTheTextInTheNameButNotInTheEmailAddress() {
		String tag = suffix();
		long anna = this.jdbc.queryForObject("""
				INSERT INTO persons (name, email, status) VALUES (?, ?, 'active') RETURNING id""", Long.class,
				"Anna " + tag, "mailonly" + tag + "@example.org");
		event(this.jdbc, "x").person(anna).insert();
		assertThat(ok(search("mailonly" + tag))).isEmpty();
		assertThat(ok(search("anna " + tag))).hasSize(1);
	}

	@Test
	void actorSearchReturnsTwentyOfTwentyOneByName() {
		String tag = "Mm" + suffix();
		List<String> expected = new ArrayList<>();
		for (int i = 0; i < 21; i++) {
			String name = "%s %02d".formatted(tag, i);
			long id = person(this.jdbc, name);
			event(this.jdbc, "x").person(id).insert();
			if (i < 20) {
				expected.add(name);
			}
		}
		JsonNode actors = ok(search(tag));
		List<String> names = new ArrayList<>();
		actors.forEach((actor) -> names.add(actor.path("name").asString()));
		assertThat(names).containsExactlyElementsOf(expected);
		// twenty matches are all returned
		assertThat(ok(search(tag + " 0"))).hasSize(10);
	}

	@ParameterizedTest
	@CsvSource({ "50%,'50% Off','50 Off'", "a_b,'a_b Co','axb Co'", "back\\slash,'back\\slash Ltd','backslash Ltd'" })
	void actorSearchTakesWildcardsLiterally(String text, String match, String other) {
		String tag = suffix();
		long matching = person(this.jdbc, match + " " + tag);
		long different = person(this.jdbc, other + " " + tag);
		event(this.jdbc, "x").person(matching).insert();
		event(this.jdbc, "x").person(different).insert();
		JsonNode actors = ok(search(text));
		List<String> names = new ArrayList<>();
		actors.forEach((actor) -> names.add(actor.path("name").asString()));
		assertThat(names).contains(match + " " + tag).doesNotContain(other + " " + tag);
	}

	@Test
	void actorSearchIgnoresCase() {
		String tag = suffix();
		long anna = person(this.jdbc, "ANNA-Case " + tag);
		event(this.jdbc, "x").person(anna).insert();
		assertThat(ok(search("anna-case " + tag.toUpperCase()))).hasSize(1);
		assertThat(ok(search("ANNA-CASE " + tag))).hasSize(1);
	}

	/** 21 persons and one service account match: the kind is filtered in SQL before the 20 are chosen. */
	@Test
	void actorSearchOfOneKindFindsItWhenTwentyOtherKindsMatchToo() {
		String tag = suffix();
		for (int i = 0; i < 21; i++) {
			event(this.jdbc, "x").person(person(this.jdbc, "Aaa Match %02d %s".formatted(i, tag))).insert();
		}
		long account = this.jdbc.queryForObject(
				"INSERT INTO persons (person_type, name, status) VALUES ('service-account', ?, 'active') RETURNING id", Long.class,
				"Zzz Match scanner " + tag);
		event(this.jdbc, "x").person(account).insert();
		assertThat(namesOf(ok(search(tag, null)))).hasSize(20).noneMatch((name) -> name.startsWith("Zzz"));
		assertThat(namesOf(ok(search(tag, "service-account")))).containsExactly("Zzz Match scanner " + tag);
		assertThat(namesOf(ok(search(tag, "person")))).hasSize(20).allMatch((name) -> name.startsWith("Aaa"));
		assertThat(ok(search(tag, "system-admin-account"))).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = { "system", "unauthenticated", "bogus", "Person" })
	void actorSearchRejectsAKindThatIsNoActor(String type) {
		assertThat(invalidFields(search("Match", type))).containsExactly("actorType");
	}

	private static List<String> namesOf(JsonNode actors) {
		List<String> names = new ArrayList<>();
		actors.forEach((actor) -> names.add(actor.path("name").asString()));
		return names;
	}

	// helpers

	private MvcTestResult search(String q, String type) {
		return this.mvc.get()
			.uri("/api/v1/audit/actors?q={q}" + ((type != null) ? "&actorType={t}" : ""),
					(type != null) ? new Object[] { q, type } : new Object[] { q })
			.cookie(new jakarta.servlet.http.Cookie(io.oea.config.security.SessionCookie.NAME, this.max.token()))
			.header(io.oea.config.security.CsrfOriginFilter.HEADER, this.max.csrfToken())
			.exchange();
	}

	private MvcTestResult list(String query) {
		return get(this.mvc, this.max, EVENTS + "?" + query);
	}

	private MvcTestResult search(String q) {
		return this.mvc.get()
			.uri("/api/v1/audit/actors?q={q}", q)
			.cookie(new jakarta.servlet.http.Cookie(io.oea.config.security.SessionCookie.NAME, this.max.token()))
			.header(io.oea.config.security.CsrfOriginFilter.HEADER, this.max.csrfToken())
			.exchange();
	}

	private static List<String> actor(JsonNode page, long id) {
		for (JsonNode item : page.path("items")) {
			if (item.path("id").asLong() == id) {
				return java.util.Arrays.asList(item.path("actorType").asString(),
						item.path("actorRef").isNull() || item.path("actorRef").isMissingNode() ? null
								: item.path("actorRef").asString(),
						item.path("actorDisplayName").isNull() || item.path("actorDisplayName").isMissingNode() ? null
								: item.path("actorDisplayName").asString());
			}
		}
		throw new AssertionError("no event " + id + " in " + page);
	}

	private static String name(JsonNode page, long id) {
		for (JsonNode item : page.path("items")) {
			if (item.path("id").asLong() == id) {
				return item.path("targetName").isNull() || item.path("targetName").isMissingNode() ? null
						: item.path("targetName").asString();
			}
		}
		throw new AssertionError("no event " + id + " in " + page);
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-audit-log").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
