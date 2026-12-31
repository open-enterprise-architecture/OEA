package io.oea.app.solution;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.deletion.EntityDeletions;
import io.oea.app.entity.EntityBatch;
import io.oea.app.entity.EntityInput;
import io.oea.app.history.EntityRestore;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.Sessions;
import io.oea.audit.AuditEvent;
import io.oea.audit.verify.ChainVerifier;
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
import java.sql.Connection;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Design D7 of us-182-read-audit-log, spec platform/audit-value-encryption "No names of modeled persons in the audit
 * trail", through the real services and the API: for the person metatype named "person" and for the one configured under
 * another name, no column of {@code audit.events} and {@code audit.event_changes} (every column as text) holds a name
 * of such an entity, the change of {@code name} is listed without values, and the hash chain verifies. An entity of
 * another metatype keeps its names.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ModeledPersonsEndToEndTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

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
	private EntityBatch batch;

	@Autowired
	private EntityDeletions deletions;

	@Autowired
	private EntityRestore restore;

	@Autowired
	private PlatformTransactionManager transactions;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private Sessions sessions;

	@Autowired
	private SystemAdminAccountRepository accounts;

	private TestSession michael;

	private long michaelId;

	private OeaPrincipal writer;

	private String tag;

	private UUID person;

	private UUID thing;

	private String solution;

	private final List<String> names = new ArrayList<>();

	@BeforeEach
	void instance(org.junit.jupiter.api.TestInfo info) {
		this.tag = UUID.randomUUID().toString().substring(0, 8);
		TestPrincipals principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.michael = principals.personWithIdpRole("solution-architect");
		this.michaelId = this.jdbc.queryForObject("SELECT person_id FROM sessions WHERE id = ?", Long.class,
				this.michael.sessionId());
		this.writer = OeaPrincipal.serviceAccount(this.michaelId, UUID.randomUUID(), "Writer", Instant.now());
		this.thing = metatype("Application " + this.tag);
		this.names.clear();
	}

	/** The person metatype: named "person", or another one configured as the person metatype. */
	private void personMetatype(String kind) {
		if (kind.equals("named")) {
			this.person = this.jdbc.query("SELECT id FROM metatypes WHERE lower(name) = 'person'",
					(rs, n) -> rs.getObject(1, UUID.class)).stream().findFirst().orElseGet(() -> metatype("Person"));
		}
		else {
			this.person = metatype("Employee " + this.tag);
			this.jdbc.update("UPDATE visibility_settings SET person_metatype_id = ? WHERE id = 1", this.person);
		}
		this.solution = this.jdbc.queryForObject("""
				INSERT INTO solutions (id, name, owner_id, created_by) VALUES (gen_random_uuid(), ?, ?, ?) RETURNING id::text""",
				String.class, "Solution " + this.tag + kind, this.michaelId, this.michaelId);
	}

	private String name(String base) {
		String name = base + " " + this.tag;
		this.names.add(name);
		return name;
	}

	@ParameterizedTest
	@ValueSource(strings = { "named", "configured" })
	void theRepositoryWritersRecordNoNameOfAPerson(String kind) throws Exception {
		personMetatype(kind);
		String first = name("Petra Muster");
		String second = name("Petra Beispiel");
		int id = create(first, this.person);
		update(id, 1, second, "A description");
		update(id, 2, null, "Another description");
		// a batch that creates and a batch that updates
		String batched = name("Batch Person");
		this.batch.write(this.writer, new EntityBatch.Request(List.of(input(batched, this.person)), List.of(), false,
				EntityBatch.Strategy.CREATE_ONLY, false, AuditEvent.Agent.NONE));
		// restore the first name from the history: the name is a field of the restore
		this.restore.restore(this.writer, id, 1, version(id), "back", null);
		// parent change
		int parent = create(name("Parent Person"), this.person);
		this.jdbc.update("UPDATE entities SET parent_entity_id = ? WHERE id = ?", parent, id);
		this.deletions.delete(this.writer, id, version(id));
		this.deletions.undelete(this.writer, id, version(id));
		// a cascade: the parent with its child
		this.deletions.delete(this.writer, parent, version(parent));
		assertNoName();
		assertNameChangesWithoutValues(id);
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM audit.events WHERE entity_id = ?", Integer.class, id))
			.isGreaterThanOrEqualTo(6);
		assertChainVerifies();
		// an entity of another metatype keeps both names
		String old = "SAP ERP " + this.tag;
		int sap = create(old, this.thing);
		update(sap, 1, "SAP S4 " + this.tag, null);
		assertThat(this.jdbc.queryForList("SELECT entity_name FROM audit.events WHERE entity_id = ? ORDER BY id", String.class,
				sap)).containsExactly(old, "SAP S4 " + this.tag);
		assertChainVerifies();
	}

	@ParameterizedTest
	@ValueSource(strings = { "named", "configured" })
	void aSolutionRecordsNoNameOfAPersonFromTheDeltaToTheGoLive(String kind) throws Exception {
		personMetatype(kind);
		String added = name("Proposed Person");
		String renamed = name("Proposed Renamed");
		// a delta new: added, renamed, removed
		String delta = created(post("/deltas", newDelta(added)));
		ok(put("/deltas/" + delta, namedBody(renamed)));
		assertThat(delete("/deltas/" + delta)).hasStatus(HttpStatus.NO_CONTENT);
		assertNoName();
		// a delta modified that renames an existing person
		int existing = entity(name("Existing Person"), this.person);
		String repositoryName = name("Repository Rename");
		String modified = created(post("/deltas", modified(existing, name("Modified Person"))));
		ok(put("/deltas/" + modified, modifiedBody(name("Modified Again"), existing)));
		// the repository renames it meanwhile: a conflict on the name, resolved with an own value
		this.jdbc.update("UPDATE entities SET name = ? WHERE id = ?", repositoryName, existing);
		MvcTestResult resolved = post("/deltas/" + modified + "/resolution", resolution(name("Resolved Person")));
		assertThat(resolved).as(() -> content(resolved)).hasStatus(HttpStatus.OK);
		// a new person that goes live with the solution, and a retiring person
		created(post("/deltas", newDelta(name("Live Person"))));
		int leaving = entity(name("Leaving Person"), this.person);
		created(post("/deltas", JsonMapper.shared().createObjectNode().put("deltaType", "retiring").put("entityId", leaving)));
		MvcTestResult live = post("/go-live", JsonMapper.shared().createObjectNode());
		assertThat(live).as(() -> content(live)).hasStatus(HttpStatus.OK);
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM entities WHERE name = ?", Integer.class,
				this.names.get(this.names.size() - 2))).isOne();
		assertNoName();
		assertThat(this.jdbc.queryForObject("""
				SELECT count(*) FROM audit.events WHERE event_type IN ('solution.delta-added', 'solution.delta-updated',
				'solution.delta-removed', 'solution.went-live', 'entity.created', 'entity.deleted')""", Integer.class))
			.isGreaterThanOrEqualTo(8);
		assertChainVerifies();
	}

	// assertions

	/** No column of any audit event or change, as text, holds a name used here. */
	private void assertNoName() {
		for (String name : this.names) {
			assertThat(this.jdbc.queryForObject("SELECT count(*) FROM audit.events e WHERE e::text LIKE '%' || ? || '%'",
					Integer.class, name)).as("audit.events holding " + name).isZero();
			assertThat(this.jdbc.queryForObject("SELECT count(*) FROM audit.event_changes c WHERE c::text LIKE '%' || ? || '%'",
					Integer.class, name)).as("audit.event_changes holding " + name).isZero();
		}
	}

	private void assertNameChangesWithoutValues(int id) {
		assertThat(this.jdbc.queryForObject("""
				SELECT count(*) FROM audit.event_changes c JOIN audit.events e ON e.id = c.event_id
				WHERE e.entity_id = ? AND c.property_name = 'name'""", Integer.class, id)).isGreaterThanOrEqualTo(2);
		assertThat(this.jdbc.queryForObject("""
				SELECT count(*) FROM audit.event_changes c JOIN audit.events e ON e.id = c.event_id
				WHERE e.entity_id = ? AND c.property_name = 'name' AND (c.old_value IS NOT NULL OR c.new_value IS NOT NULL)""",
				Integer.class, id)).isZero();
	}

	private void assertChainVerifies() throws Exception {
		try (Connection connection = OeaDatabases.asSuperuser(postgres)) {
			assertThat(new ChainVerifier().verify(connection, List.of()).problems()).isEmpty();
		}
	}

	// repository helpers

	private static EntityInput input(String name, UUID metatype) {
		return new EntityInput(name, metatype, null, null, null, null, null, List.of());
	}

	private int create(String name, UUID metatype) {
		return inTransaction(() -> this.batch.createInTransaction(this.writer, List.of(input(name, metatype)),
				AuditEvent.Agent.NONE)).items().get(0).entityId();
	}

	private void update(int id, int version, String name, String description) {
		inTransaction(() -> this.batch.updateInTransaction(this.writer,
				List.of(new EntityBatch.EntityUpdate(id, version, name, description, null)), AuditEvent.Agent.NONE));
	}

	private long version(int id) {
		return this.jdbc.queryForObject("SELECT version FROM entities WHERE id = ?", Long.class, id);
	}

	private int entity(String name, UUID metatype) {
		return this.jdbc.queryForObject("INSERT INTO entities (metatype_id, name, created_by) VALUES (?, ?, ?) RETURNING id",
				Integer.class, metatype, name, this.michaelId);
	}

	private UUID metatype(String name) {
		return this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name) VALUES ('00000000-0000-0000-0000-000000000001', ?) RETURNING id""",
				UUID.class, name);
	}

	private <T> T inTransaction(java.util.function.Supplier<T> action) {
		return new TransactionTemplate(this.transactions).execute((status) -> action.get());
	}

	// solution helpers

	private ObjectNode newDelta(String name) {
		return JsonMapper.shared().createObjectNode().put("deltaType", "new").put("metatypeId", this.person.toString())
			.put("name", name);
	}

	private static ObjectNode namedBody(String name) {
		ObjectNode body = JsonMapper.shared().createObjectNode().put("name", name);
		body.putArray("properties");
		return body;
	}

	private static ObjectNode modified(int entity, String name) {
		return JsonMapper.shared().createObjectNode().put("deltaType", "modified").put("entityId", entity).put("name", name);
	}

	private static ObjectNode modifiedBody(String name, int entity) {
		ObjectNode body = namedBody(name);
		return body;
	}

	private static ObjectNode resolution(String value) {
		ObjectNode body = JsonMapper.shared().createObjectNode();
		body.putArray("fields").addObject().put("field", "name").put("choice", "value").put("value", value);
		return body;
	}

	private MvcTestResult post(String path, ObjectNode body) {
		return this.mvc.post()
			.uri("/api/v1/solutions/" + this.solution + path)
			.cookie(new Cookie(SessionCookie.NAME, this.michael.token()))
			.header(CsrfOriginFilter.HEADER, this.michael.csrfToken())
			.contentType("application/json")
			.content(body.toString())
			.exchange();
	}

	private MvcTestResult put(String path, ObjectNode body) {
		return this.mvc.put()
			.uri("/api/v1/solutions/" + this.solution + path)
			.cookie(new Cookie(SessionCookie.NAME, this.michael.token()))
			.header(CsrfOriginFilter.HEADER, this.michael.csrfToken())
			.contentType("application/json")
			.content(body.toString())
			.exchange();
	}

	private MvcTestResult delete(String path) {
		return this.mvc.delete()
			.uri("/api/v1/solutions/" + this.solution + path)
			.cookie(new Cookie(SessionCookie.NAME, this.michael.token()))
			.header(CsrfOriginFilter.HEADER, this.michael.csrfToken())
			.exchange();
	}

	private static String created(MvcTestResult result) {
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.CREATED);
		return json(result).path("id").asString();
	}

	private static void ok(MvcTestResult result) {
		assertThat(result).as(() -> content(result)).hasStatus(HttpStatus.OK);
	}

	private static JsonNode json(MvcTestResult result) {
		return JsonMapper.shared().readTree(content(result));
	}

	private static String content(MvcTestResult result) {
		try {
			return result.getResponse().getContentAsString();
		}
		catch (java.io.UnsupportedEncodingException ex) {
			throw new IllegalStateException(ex);
		}
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-modeled-persons-e2e").toString();
		}
		catch (java.io.IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
