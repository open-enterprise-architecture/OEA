package io.oea.app.access;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.notification.Notifications;
import io.oea.app.security.Sessions;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.containers.OeaPostgres;
import io.oea.testsupport.containers.OeaTestKeys;
import io.oea.testsupport.time.MutableClock;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;

/**
 * Spec identity/notifications (US-150 AC7; design D7 of us-150-four-eyes-approval): recipients, listing, paging, marking
 * as read and the retention.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(NotificationTests.ClockConfiguration.class)
class NotificationTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String LIST = "/api/v1/me/notifications";

	private static final String READ = "/api/v1/me/notifications/read";

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) throws Exception {
		Path tokenFile = Files.createTempDirectory("oea-notifications").resolve("setup-token");
		registry.add("spring.datasource.url", postgres::getJdbcUrl);
		registry.add("spring.datasource.username", () -> "oea_app");
		registry.add("spring.datasource.password", () -> OeaPostgres.ROLE_PASSWORDS.get("oea_app"));
		registry.add("oea.bootstrap.setup-token-file", tokenFile::toString);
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
	private MutableClock clock;

	@Autowired
	private ApprovalRequests approvals;

	@Autowired
	private Notifications notifications;

	private ApprovalFixture fixture;

	@BeforeEach
	void instance() {
		this.fixture = new ApprovalFixture(this.mvc, this.jdbc, new TestPrincipals(this.sessions, this.accounts, this.jdbc));
		this.fixture.instance(true);
		this.jdbc.update("UPDATE approval_requests SET status = 'cancelled', decided_at = now() WHERE status = 'pending'");
	}

	// recipients

	@Test
	void approversAreNotifiedOfARequestExceptRequesterAndAssignee() {
		TestSession max = this.fixture.administrator();
		TestSession paul = this.fixture.administrator();
		TestSession assignee = this.fixture.administrator();
		TestSession plain = this.fixture.person();
		String request = this.fixture.request(max, this.fixture.personId(assignee), "system-admin");
		assertThat(this.fixture.notifications(this.fixture.personId(paul), "approval-requested")).isOne();
		assertThat(this.fixture.notifications(this.fixture.personId(max), "approval-requested")).isZero();
		assertThat(this.fixture.notifications(this.fixture.personId(assignee), "approval-requested")).isZero();
		assertThat(this.fixture.notifications(this.fixture.personId(plain), "approval-requested")).isZero();
		JsonNode item = ApprovalFixture.body(this.fixture.get(LIST, paul)).path("items").get(0);
		assertThat(item.path("kind").asString()).isEqualTo("approval-requested");
		assertThat(item.path("approvalRequestId").asString()).isEqualTo(request);
		assertThat(item.path("read").asBoolean()).isFalse();
	}

	@Test
	void requesterIsToldOfDecisionExpiryAndCancellationButNotOfAWithdrawal() {
		TestSession max = this.fixture.administrator();
		TestSession paul = this.fixture.administrator();
		long maxId = this.fixture.personId(max);
		long erika = this.fixture.personId(this.fixture.person());
		String approved = this.fixture.request(max, erika, "security-admin");
		assertThat(this.fixture.approve(paul, approved, null)).hasStatus(HttpStatus.OK);
		assertThat(this.fixture.notifications(maxId, "approval-approved")).isOne();
		assertThat(this.fixture.notifications(this.fixture.personId(paul), "approval-approved")).isZero();

		long second = this.fixture.personId(this.fixture.person());
		String rejected = this.fixture.request(max, second, "security-admin");
		assertThat(this.fixture.reject(paul, rejected, "No")).hasStatus(HttpStatus.OK);
		assertThat(this.fixture.notifications(maxId, "approval-rejected")).isOne();

		long third = this.fixture.personId(this.fixture.person());
		String withdrawn = this.fixture.request(max, third, "security-admin");
		assertThat(this.fixture.reject(max, withdrawn, "Mistake")).hasStatus(HttpStatus.OK);
		assertThat(this.fixture.notifications(maxId, "approval-rejected")).isOne();

		long fourth = this.fixture.personId(this.fixture.person());
		String expiring = this.fixture.request(max, fourth, "security-admin");
		Instant now = this.clock.instant().truncatedTo(ChronoUnit.MICROS);
		this.jdbc.update("UPDATE approval_requests SET requested_at = ?, expires_at = ? WHERE id = ?::uuid",
				OffsetDateTime.ofInstant(now.minus(7, ChronoUnit.DAYS), ZoneOffset.UTC), OffsetDateTime.ofInstant(now, ZoneOffset.UTC),
				expiring);
		assertThat(this.approvals.expireDue()).isOne();
		assertThat(this.fixture.notifications(maxId, "approval-expired")).isOne();

		long fifth = this.fixture.personId(this.fixture.person());
		this.fixture.request(max, fifth, "security-admin");
		TestSession settings = this.fixture.settingsAdministrator();
		String version = this.jdbc.queryForObject("SELECT privileged_change_approval_version FROM system_settings", String.class);
		assertThat(this.fixture.call(HttpMethod.PUT, "/api/v1/admin/settings/privileged-change-approval", settings,
				"{\"enabled\":false,\"timeoutDays\":7}", "\"" + version + "\"")).hasStatus(HttpStatus.OK);
		assertThat(this.fixture.notifications(maxId, "approval-cancelled")).isOne();
	}

	@Test
	void administratorsExceptTheActorAreToldWhenTheSettingIsOff() {
		this.fixture.instance(false);
		TestSession max = this.fixture.administrator();
		TestSession paul = this.fixture.administrator();
		long erika = this.fixture.personId(this.fixture.person());
		assertThat(this.fixture.assign(max, erika, "{\"roleId\":\"security-admin\"}")).hasStatus(HttpStatus.CREATED);
		assertThat(this.fixture.notifications(this.fixture.personId(paul), "privileged-change")).isOne();
		assertThat(this.fixture.notifications(this.fixture.personId(max), "privileged-change")).isZero();
		// a role without administrative permission is no privileged change
		assertThat(this.fixture.assign(max, erika, "{\"roleId\":\"viewer\"}")).hasStatus(HttpStatus.CREATED);
		assertThat(this.fixture.notifications(this.fixture.personId(paul), "privileged-change")).isOne();
	}

	@Test
	void systemAdminAccountReceivesNothingAndListsNothing() {
		TestSession account = this.fixture.principals.systemAdmin();
		this.fixture.request(this.fixture.administrator(), this.fixture.personId(this.fixture.person()), "security-admin");
		MvcTestResult list = this.fixture.get(LIST, account);
		assertThat(list).hasStatus(HttpStatus.OK);
		JsonNode body = ApprovalFixture.body(list);
		assertThat(body.path("items")).isEmpty();
		assertThat(body.path("unreadCount").asInt()).isZero();
		assertThat(this.fixture.post(READ, account, "{\"all\":true}")).hasStatus(HttpStatus.NO_CONTENT);
	}

	// listing

	@Test
	void onlyOwnNotificationsAreListedNewestFirst() {
		long mine = this.fixture.personId(this.fixture.person());
		TestSession session = sessionOf(mine);
		long other = this.fixture.personId(this.fixture.person());
		insert(mine, 3);
		insert(other, 2);
		JsonNode items = ApprovalFixture.body(this.fixture.get(LIST, session)).path("items");
		assertThat(items).hasSize(3);
		long previous = Long.MAX_VALUE;
		for (JsonNode item : items) {
			long id = item.path("id").asLong();
			assertThat(id).isLessThan(previous);
			previous = id;
			assertThat(this.jdbc.queryForObject("SELECT person_id FROM notifications WHERE id = ?", Long.class, id)).isEqualTo(mine);
		}
	}

	/** 50 notifications fit on one page, 51 need two */
	@ParameterizedTest
	@CsvSource({ "50, false", "51, true" })
	void pageHolds50(int count, boolean second) {
		long person = this.fixture.personId(this.fixture.person());
		TestSession session = sessionOf(person);
		insert(person, count);
		JsonNode first = ApprovalFixture.body(this.fixture.get(LIST, session));
		assertThat(first.path("items")).hasSize(50);
		assertThat(first.path("unreadCount").asInt()).isEqualTo(count);
		if (second) {
			String cursor = first.path("nextCursor").asString();
			assertThat(cursor).isNotBlank();
			JsonNode next = ApprovalFixture.body(this.fixture.get(LIST + "?cursor=" + cursor, session));
			assertThat(next.path("items")).hasSize(1);
			assertThat(next.path("items").get(0).path("id").asLong())
				.isLessThan(first.path("items").get(49).path("id").asLong());
			assertThat(next.path("nextCursor").isMissingNode() || next.path("nextCursor").isNull()).isTrue();
		}
		else {
			assertThat(first.path("nextCursor").isMissingNode() || first.path("nextCursor").isNull()).isTrue();
		}
	}

	@Test
	void unreadOnlyAndUnreadCount() {
		long person = this.fixture.personId(this.fixture.person());
		TestSession session = sessionOf(person);
		insert(person, 4);
		this.jdbc.update("UPDATE notifications SET read_at = now() WHERE id IN (SELECT id FROM notifications WHERE person_id = ? "
				+ "ORDER BY id LIMIT 3)", person);
		JsonNode all = ApprovalFixture.body(this.fixture.get(LIST, session));
		assertThat(all.path("items")).hasSize(4);
		assertThat(all.path("unreadCount").asInt()).isOne();
		JsonNode unread = ApprovalFixture.body(this.fixture.get(LIST + "?unreadOnly=true", session));
		assertThat(unread.path("items")).hasSize(1);
		assertThat(unread.path("items").get(0).path("read").asBoolean()).isFalse();
	}

	@Test
	void invalidCursorIsRejected() {
		TestSession session = this.fixture.person();
		assertThat(this.fixture.get(LIST + "?cursor=garbage", session)).hasStatus(HttpStatus.BAD_REQUEST);
	}

	// marking as read

	@Test
	void markingOneAndAllOwnNotifications() {
		long person = this.fixture.personId(this.fixture.person());
		TestSession session = sessionOf(person);
		insert(person, 3);
		long first = this.jdbc.queryForObject("SELECT min(id) FROM notifications WHERE person_id = ?", Long.class, person);
		assertThat(this.fixture.post(READ, session, "{\"ids\":[" + first + "]}")).hasStatus(HttpStatus.NO_CONTENT);
		assertThat(unread(person)).isEqualTo(2);
		assertThat(this.fixture.post(READ, session, "{\"all\":true}")).hasStatus(HttpStatus.NO_CONTENT);
		assertThat(unread(person)).isZero();
	}

	/** 1 and 100 IDs are accepted, none and 101 are rejected */
	@ParameterizedTest
	@CsvSource({ "1, 204", "100, 204", "0, 400", "101, 400" })
	void idBoundaries(int count, int status) {
		TestSession session = this.fixture.person();
		String ids = IntStream.rangeClosed(1, count).mapToObj(Integer::toString).collect(Collectors.joining(","));
		assertThat(this.fixture.post(READ, session, "{\"ids\":[" + ids + "]}").getResponse().getStatus()).isEqualTo(status);
	}

	@ParameterizedTest
	@CsvSource({ "'{\"ids\":[1],\"all\":true}'", "'{}'", "'{\"all\":false}'" })
	void idsAndAllExcludeEachOther(String body) {
		assertThat(this.fixture.post(READ, this.fixture.person(), body)).hasStatus(HttpStatus.BAD_REQUEST);
	}

	@Test
	void foreignNotificationsStayUnreadAndAnswerTheSame() {
		long mine = this.fixture.personId(this.fixture.person());
		TestSession session = sessionOf(mine);
		long other = this.fixture.personId(this.fixture.person());
		insert(other, 2);
		long foreign = this.jdbc.queryForObject("SELECT min(id) FROM notifications WHERE person_id = ?", Long.class, other);
		assertThat(this.fixture.post(READ, session, "{\"ids\":[" + foreign + ", 999999999]}")).hasStatus(HttpStatus.NO_CONTENT);
		assertThat(unread(other)).isEqualTo(2);
		assertThat(this.fixture.post(READ, session, "{\"all\":true}")).hasStatus(HttpStatus.NO_CONTENT);
		assertThat(unread(other)).isEqualTo(2);
	}

	// retention

	/** 90 days and older are deleted, one microsecond less than 90 days stays */
	@ParameterizedTest
	@CsvSource({ "90, 0, true", "90, 1, false", "89, 0, false", "91, 0, true" })
	void retention(int days, int microsLess, boolean deleted) {
		long person = this.fixture.personId(this.fixture.person());
		Instant at = this.clock.instant().truncatedTo(ChronoUnit.MICROS).minus(days, ChronoUnit.DAYS).plus(microsLess, ChronoUnit.MICROS);
		long id = this.jdbc.queryForObject("INSERT INTO notifications (person_id, kind, created_at) VALUES (?, 'privileged-change', ?) "
				+ "RETURNING id", Long.class, person, OffsetDateTime.ofInstant(at, ZoneOffset.UTC));
		this.notifications.deleteExpired();
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM notifications WHERE id = ?", Integer.class, id))
			.isEqualTo(deleted ? 0 : 1);
	}

	// helpers

	/** The session of the person with the ID: the person is the owner of a new session. */
	private TestSession sessionOf(long personId) {
		// fixture.person() creates the person and the session together; look it up by the person
		TestSession session = this.fixture.person();
		this.jdbc.update("UPDATE sessions SET person_id = ? WHERE id = ?", personId, session.sessionId());
		return session;
	}

	private void insert(long personId, int count) {
		this.jdbc.update("""
				INSERT INTO notifications (person_id, kind, created_at)
				SELECT ?, 'privileged-change', now() - ((? - g) || ' seconds')::interval FROM generate_series(1, ?) g""", personId, count, count);
	}

	private int unread(long personId) {
		return this.jdbc.queryForObject("SELECT count(*) FROM notifications WHERE person_id = ? AND read_at IS NULL",
				Integer.class, personId);
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class ClockConfiguration {

		@Bean
		@Primary
		MutableClock testClock() {
			return new MutableClock();
		}

	}

}
