package io.oea.app.diagram.collaboration;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.collaboration.CollaborationClient;
import io.oea.testsupport.collaboration.CollaborationFixtures;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.aopalliance.intercept.MethodInterceptor;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/**
 * Spec diagram/collaboration-session, requirement "Drag positions" (US-163 AC1, AC2, AC6, AC7; REQ-202, REQ-203; design D1, D2
 * of us-163-live-shape-movement): the relay, the rate limit of 30 non-empty messages per second, the end message, readers, the
 * count of invalid messages, the loss of edit access and that nothing is stored. The limits of the values are in
 * {@link CollaborationDragMessageTests}.
 */
@Import(CollaborationDragTests.DatabaseAccess.class)
class CollaborationDragTests extends CollaborationSessionTestBase {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String INSTANCE = "00000000-0000-0000-0000-000000000001";

	private static final Duration QUIET = Duration.ofMillis(300);

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		CollaborationFixtures.properties(registry, postgres);
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	/** Counts the connections the application takes from the pool: a statement needs one. */
	@TestConfiguration(proxyBeanMethods = false)
	static class DatabaseAccess {

		static final AtomicInteger CONNECTIONS = new AtomicInteger();

		@Bean
		static BeanPostProcessor connectionCounter() {
			return new BeanPostProcessor() {
				@Override
				public Object postProcessAfterInitialization(Object bean, String beanName) {
					if (!(bean instanceof DataSource)) {
						return bean;
					}
					ProxyFactory factory = new ProxyFactory(bean);
					factory.setProxyTargetClass(true);
					factory.addAdvice((MethodInterceptor) (invocation) -> {
						if (invocation.getMethod().getName().equals("getConnection")) {
							CONNECTIONS.incrementAndGet();
						}
						return invocation.proceed();
					});
					return factory.getProxy();
				}
			};
		}

	}

	@Autowired
	private CollaborationSweep collaborationSweep;

	private UUID metatype;

	@BeforeEach
	void metatype() {
		this.metatype = this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name, abbreviation) VALUES (?::uuid, ?, 'AC') RETURNING id""", UUID.class,
				INSTANCE, "Component " + UUID.randomUUID());
		this.jdbc.update("""
				INSERT INTO viewpoint_metatypes (viewpoint_id, metatype_id)
				SELECT viewpoint_id, ? FROM diagrams WHERE id = ?""", this.metatype, this.diagram);
	}

	private TestSession editor() {
		return current(this.principals.personWithIdpRole("enterprise-architect"));
	}

	private CollaborationClient editorJoined() {
		return joinAndWelcome(editor());
	}

	private static String shape(UUID id, String x) {
		return "{\"id\":\"" + id + "\",\"x\":" + x + ",\"y\":20,\"width\":100,\"height\":40}";
	}

	private static String drag(UUID id, int x) {
		return "{\"type\":\"drag\",\"shapes\":[" + shape(id, String.valueOf(x)) + "]}";
	}

	private static final String END = "{\"type\":\"drag\",\"shapes\":[]}";

	private static final String INVALID = "{\"type\":\"drag\",\"shapes\":[{\"id\":\"x\"}]}";

	/** A message that is never rate limited: when the others have it, every message before it was handled. */
	private static void marker(CollaborationClient sender) {
		sender.send(selectionOf(0));
	}

	private static void awaitMarker(CollaborationClient receiver) {
		assertThat(receiver.next("selection")).as("marker").isNotNull();
	}

	private static UUID participantOf(JsonNode welcome) {
		return UUID.fromString(welcome.path("self").path("participantId").asString());
	}

	// Positive cases

	@Test
	void aDragIsRelayedToTheOthersWithTheParticipantIdAndNotToTheSender() {
		CollaborationClient michael = join(editor());
		UUID michaelId = participantOf(michael.next("welcome"));
		CollaborationClient kurt = joinAndWelcome(editor());
		CollaborationClient anna = joinAndWelcome(editor());
		michael.next("joined");
		michael.next("joined");
		kurt.next("joined");
		UUID shape = UUID.randomUUID();
		michael.send("{\"type\":\"drag\",\"shapes\":[{\"id\":\"" + shape + "\",\"x\":400,\"y\":120.5,\"width\":150.25,\"height\":60}]}");
		for (CollaborationClient other : new CollaborationClient[] { kurt, anna }) {
			JsonNode relay = other.next("drag");
			assertThat(relay.path("participantId").asString()).isEqualTo(michaelId.toString());
			JsonNode first = relay.path("shapes").get(0);
			assertThat(relay.path("shapes")).hasSize(1);
			assertThat(first.path("id").asString()).isEqualTo(shape.toString());
			assertThat(first.path("x").decimalValue()).isEqualByComparingTo("400");
			assertThat(first.path("y").decimalValue()).isEqualByComparingTo("120.5");
			assertThat(first.path("width").decimalValue()).isEqualByComparingTo("150.25");
			assertThat(first.path("height").decimalValue()).isEqualByComparingTo("60");
		}
		assertThat(michael.quiet(QUIET)).isTrue();
	}

	@Test
	void anIdThatNamesNoShapeOfTheDiagramIsRelayedAndTheRelayReadsNothingFromTheDatabase() {
		CollaborationClient sender = editorJoined();
		CollaborationClient receiver = editorJoined();
		sender.next("joined");
		int before = DatabaseAccess.CONNECTIONS.get();
		UUID unknown = UUID.randomUUID();
		for (int i = 0; i < 10; i++) {
			sender.send(drag(unknown, i));
		}
		sender.send(END);
		marker(sender);
		for (int i = 0; i < 10; i++) {
			JsonNode relay = receiver.next("drag");
			assertThat(relay.path("shapes").get(0).path("id").asString()).isEqualTo(unknown.toString());
		}
		assertThat(receiver.next("drag").path("shapes")).isEmpty();
		awaitMarker(receiver);
		assertThat(DatabaseAccess.CONNECTIONS.get()).as("connections taken from the pool").isEqualTo(before);
		// the counter sees a statement
		this.jdbc.queryForObject("SELECT 1", Integer.class);
		assertThat(DatabaseAccess.CONNECTIONS.get()).as("control").isGreaterThan(before);
	}

	// Rate limit

	@Test
	void thirtyDragsPerSecondAreRelayedThe31stIsDroppedAndTheNextSecondRelaysAgain() {
		CollaborationClient sender = editorJoined();
		CollaborationClient receiver = editorJoined();
		sender.next("joined");
		UUID shape = UUID.randomUUID();
		for (int i = 1; i <= 31; i++) {
			sender.send(drag(shape, i));
		}
		marker(sender);
		for (int i = 1; i <= 30; i++) {
			assertThat(receiver.next("drag").path("shapes").get(0).path("x").asInt()).isEqualTo(i);
		}
		awaitMarker(receiver);
		assertThat(sender.closeCode()).as("not counted as invalid").isEqualTo(-1);

		this.clock.advance(Duration.ofSeconds(1));
		sender.send(drag(shape, 99));
		assertThat(receiver.next("drag").path("shapes").get(0).path("x").asInt()).isEqualTo(99);
	}

	@Test
	void theEndOfARelayedDragIsRelayedEvenAsThe32ndMessageAndASecondEndIsDropped() {
		CollaborationClient sender = editorJoined();
		CollaborationClient receiver = editorJoined();
		sender.next("joined");
		UUID shape = UUID.randomUUID();
		for (int i = 1; i <= 31; i++) {
			sender.send(drag(shape, i));
		}
		sender.send(END);
		sender.send(END);
		marker(sender);
		for (int i = 1; i <= 30; i++) {
			assertThat(receiver.next("drag").path("shapes")).hasSize(1);
		}
		JsonNode end = receiver.next("drag");
		assertThat(end.path("shapes")).isEmpty();
		// the second end message and the 31st drag were dropped
		awaitMarker(receiver);
		assertThat(sender.closeCode()).isEqualTo(-1);
	}

	@Test
	void anEndWithoutARelayedDragIsDroppedWithoutCountingAsInvalid() {
		CollaborationClient sender = editorJoined();
		CollaborationClient receiver = editorJoined();
		sender.next("joined");
		for (int i = 0; i < 12; i++) {
			sender.send(END);
		}
		marker(sender);
		awaitMarker(receiver);
		assertThat(sender.closeCode()).isEqualTo(-1);
		// an end after an end of the same drag is dropped too, a new drag can end again
		sender.send(drag(UUID.randomUUID(), 1));
		sender.send(END);
		sender.send(END);
		sender.send(drag(UUID.randomUUID(), 2));
		sender.send(END);
		marker(sender);
		assertThat(receiver.next("drag").path("shapes")).hasSize(1);
		assertThat(receiver.next("drag").path("shapes")).isEmpty();
		assertThat(receiver.next("drag").path("shapes")).hasSize(1);
		assertThat(receiver.next("drag").path("shapes")).isEmpty();
		awaitMarker(receiver);
	}

	// Invalid messages

	@Test
	void the9thInvalidDragKeepsTheConnectionAndThe10thClosesIt() {
		CollaborationClient sender = editorJoined();
		CollaborationClient receiver = editorJoined();
		sender.next("joined");
		for (int i = 0; i < 9; i++) {
			sender.send(INVALID);
		}
		sender.send(drag(UUID.randomUUID(), 5));
		assertThat(receiver.next("drag").path("shapes").get(0).path("x").asInt()).isEqualTo(5);
		assertThat(sender.closeCode()).isEqualTo(-1);
		sender.send(INVALID);
		assertThat(sender.awaitClose(Duration.ofSeconds(10))).isEqualTo(1008);
		assertThat(sender.closeReason()).isEqualTo("invalid-messages");
	}

	// Readers

	@Test
	void tenValidDragsOfAReaderReachNobodyAndDoNotCloseTheConnection() {
		CollaborationClient franz = joinAndWelcome(viewer());
		CollaborationClient other = editorJoined();
		franz.next("joined");
		UUID shape = UUID.randomUUID();
		for (int i = 0; i < 10; i++) {
			franz.send(drag(shape, i));
		}
		franz.send(END);
		marker(franz);
		awaitMarker(other);
		assertThat(franz.closeCode()).isEqualTo(-1);
		// still open: an 11th valid drag does not close it either
		franz.send(drag(shape, 11));
		marker(franz);
		awaitMarker(other);
		assertThat(franz.closeCode()).isEqualTo(-1);
	}

	@Test
	void tenInvalidDragsOfAReaderCloseTheConnection() {
		CollaborationClient franz = joinAndWelcome(viewer());
		for (int i = 0; i < 9; i++) {
			franz.send(INVALID);
		}
		assertThat(franz.closeCode()).isEqualTo(-1);
		franz.send(INVALID);
		assertThat(franz.awaitClose(Duration.ofSeconds(10))).isEqualTo(1008);
	}

	@Test
	void theLocalSystemAdminAccountIsAReaderAndItsDragsReachNobody() {
		this.jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES ('system-admin', 'entity:read')");
		try {
			this.permissions.evictAll();
			CollaborationClient admin = joinAndWelcome(this.principals.systemAdmin());
			CollaborationClient other = editorJoined();
			admin.next("joined");
			for (int i = 0; i < 12; i++) {
				admin.send(drag(UUID.randomUUID(), i));
			}
			marker(admin);
			awaitMarker(other);
			assertThat(admin.closeCode()).isEqualTo(-1);
		}
		finally {
			this.jdbc.update("DELETE FROM role_permissions WHERE role_id = 'system-admin' AND permission_id = 'entity:read'");
			this.permissions.evictAll();
		}
	}

	// Loss of edit access

	@Test
	void afterTheLossOfEditAccessTheNextDragIsIgnoredAndTheEndOfTheRelayedDragIsStillRelayed() {
		TestSession session = current(this.principals.personWithIdpRoles("enterprise-architect", "viewer"));
		CollaborationClient sender = joinAndWelcome(session);
		CollaborationClient receiver = editorJoined();
		sender.next("joined");
		UUID shape = UUID.randomUUID();
		sender.send(drag(shape, 1));
		assertThat(receiver.next("drag").path("shapes")).hasSize(1);

		this.jdbc.update("UPDATE session_idp_roles SET role_id = 'viewer' WHERE session_id = ? AND role_id = 'enterprise-architect'",
				session.sessionId());
		this.permissions.evictAll();
		this.collaborationSweep.sweep();
		assertThat(sender.next("access").path("canEdit").asBoolean()).isFalse();

		sender.send(drag(shape, 2));
		marker(sender);
		awaitMarker(receiver);
		sender.send(END);
		JsonNode end = receiver.next("drag");
		assertThat(end.path("shapes")).isEmpty();
		assertThat(sender.closeCode()).isEqualTo(-1);
	}

	// Nothing is stored (AC6)

	@Test
	void twoHundredDragsAndOneDropStoreOnlyTheOperationsOfTheDrop() {
		CollaborationClient michael = editorJoined();
		CollaborationClient kurt = editorJoined();
		michael.next("joined");
		UUID shape = UUID.randomUUID();
		int entity = this.jdbc.queryForObject("""
				INSERT INTO entities (metatype_id, name, created_by) VALUES (?, ?, (SELECT min(id) FROM persons))
				RETURNING id""", Integer.class, this.metatype, "SAP ERP");
		michael.send("{\"type\":\"op\",\"clientSeq\":1,\"op\":{\"kind\":\"shape.add\",\"target\":\"" + shape + "\",\"entityId\":"
				+ entity + ",\"x\":0,\"y\":0,\"width\":100,\"height\":40}}");
		michael.next("ack");
		Map<String, Long> before = counts();
		long seqBefore = operationSeq();

		for (int i = 1; i <= 200; i++) {
			if (i % 30 == 0) {
				this.clock.advance(Duration.ofSeconds(1));
			}
			michael.send(drag(shape, i));
		}
		michael.send(END);
		michael.send("{\"type\":\"op\",\"clientSeq\":2,\"op\":{\"kind\":\"shape.set\",\"target\":\"" + shape + "\",\"x\":200,\"y\":20}}");
		assertThat(michael.next("ack")).isNotNull();
		marker(michael);
		awaitMarker(kurt);

		Map<String, Long> after = counts();
		// the operations of the drop: one row per changed attribute (x and y)
		assertThat(after.get("public.diagram_operations") - before.get("public.diagram_operations")).isEqualTo(2);
		assertThat(after.get("public.diagram_versions")).as("versions").isEqualTo(before.get("public.diagram_versions"));
		// the audit trail holds the one event of the drop and nothing of a drag
		assertThat(after.get("audit.events") - before.get("audit.events")).as("audit events").isEqualTo(1);
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM audit.events WHERE event_type ILIKE '%drag%'", Integer.class))
			.isZero();
		assertThat(operationSeq()).as("operation_seq").isEqualTo(seqBefore + 1);
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_operations WHERE diagram_id = ? AND kind = 'shape.set'",
				Integer.class, this.diagram)).isEqualTo(2);
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM diagram_versions WHERE diagram_id = ?", Integer.class,
				this.diagram)).isEqualTo(1);
	}

	private long operationSeq() {
		return this.jdbc.queryForObject("SELECT operation_seq FROM diagrams WHERE id = ?", Long.class, this.diagram);
	}

	/** The rows of the tables a drag could write to, for the whole database. */
	private Map<String, Long> counts() {
		Map<String, Long> counts = new LinkedHashMap<>();
		for (String table : new String[] { "public.diagram_operations", "public.diagram_versions", "audit.events" }) {
			counts.put(table, this.jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class));
		}
		return counts;
	}

	@ParameterizedTest
	@ValueSource(ints = { 1, 30 })
	void anyNumberOfDragsUpToTheLimitLeavesNoRow(int drags) {
		CollaborationClient sender = editorJoined();
		CollaborationClient receiver = editorJoined();
		sender.next("joined");
		Map<String, Long> before = counts();
		for (int i = 0; i < drags; i++) {
			sender.send(drag(UUID.randomUUID(), i));
		}
		sender.send(END);
		marker(sender);
		awaitMarker(receiver);
		assertThat(counts()).isEqualTo(before);
	}

}
