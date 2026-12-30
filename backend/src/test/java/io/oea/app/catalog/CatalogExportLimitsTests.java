package io.oea.app.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.reset;

import io.oea.app.metamodel.MetamodelLabels;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.Sessions;
import io.oea.audit.AuditWriter;
import io.oea.config.security.CsrfOriginFilter;
import io.oea.config.security.SessionCookie;
import io.oea.core.catalog.CatalogQueryStore;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.containers.OeaPostgres;
import io.oea.testsupport.containers.OeaTestKeys;
import jakarta.servlet.http.Cookie;
import java.nio.file.Files;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Spec catalog/catalog-export, requirement "Limit of the file" (change us-181-catalog-csv-export, tasks 2.3): the
 * blocks of 1,000 rows with ties, empty sort values and rows joins, the row limit of 50,000 with its real constant, the
 * size limit and the state of one transaction. The rows are inserted with one statement each.
 */
@SpringBootTest
@AutoConfigureMockMvc
class CatalogExportLimitsTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final String CATALOGS = "/api/v1/catalogs";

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
	private CatalogQueries queries;

	@MockitoSpyBean
	private CatalogQueryStore store;

	@Autowired
	private MetamodelLabels labels;

	@Autowired
	private AuditWriter audit;

	@Autowired
	private PlatformTransactionManager transactions;

	@Autowired
	private CatalogQueryProperties properties;

	private TestSession architect;

	private OeaPrincipal principal;

	private long architectId;

	@AfterEach
	void release() {
		reset(this.store);
	}

	@BeforeEach
	void instance() {
		reset(this.store);
		TestPrincipals principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.architect = principals.personWithIdpRole("enterprise-architect");
		this.principal = this.sessions.authenticate(this.architect.token()).orElseThrow();
		this.architectId = this.jdbc.queryForObject("SELECT person_id FROM sessions WHERE id = ?", Long.class,
				this.architect.sessionId());
	}

	// Scenario: Row limit

	@Test
	void fiftyThousandRowsAreNoTruncationAndFiftyThousandAndOneAre() {
		UUID type = metatype("Application");
		bulk(type, 50_000);
		String catalog = catalog(type);
		columns(catalog, field("name"), field("description"));

		MvcTestResult exact = export(catalog, "");

		assertThat(exact).hasStatus(HttpStatus.OK);
		assertThat(exact.getResponse().getHeader("X-OEA-Truncated")).isNull();
		List<List<String>> records = ExportCsv.parse(exact.getResponse().getContentAsByteArray());
		assertThat(records).hasSize(50_001);
		assertThat(descriptions(records)).hasSize(50_000).doesNotHaveDuplicates();
		assertThat(records.get(50_000).get(0)).startsWith("Application");
		assertThat(lastExported(catalog).path("rows").asInt()).isEqualTo(50_000);
		assertThat(lastExported(catalog).path("truncated").asBoolean()).isFalse();

		bulk(type, 1, 50_001);
		MvcTestResult over = export(catalog, "locale=en");

		assertThat(over).hasStatus(HttpStatus.OK);
		assertThat(over.getResponse().getHeader("X-OEA-Truncated")).isEqualTo("true");
		List<List<String>> cut = ExportCsv.parse(over.getResponse().getContentAsByteArray());
		assertThat(cut).hasSize(50_002);
		assertThat(cut.get(50_001)).containsExactly("Truncated after 50000 rows");
		assertThat(descriptions(cut.subList(0, 50_001))).hasSize(50_000).doesNotHaveDuplicates();
		assertThat(lastExported(catalog).path("rows").asInt()).isEqualTo(50_000);
		assertThat(lastExported(catalog).path("truncated").asBoolean()).isTrue();
		assertThat(ExportCsv.parse(export(catalog, "locale=de").getResponse().getContentAsByteArray()).get(50_001))
			.containsExactly("Abgeschnitten nach 50000 Zeilen");
	}

	/** The limits are injected, so that the same rule is tested with few rows: 3 rows are no cut, 4 are. */
	@ParameterizedTest
	@ValueSource(ints = { 1, 2, 3 })
	void aResultOfTheLimitIsNotCutAndOneRowMoreIs(int limit) {
		UUID type = metatype("Application");
		bulk(type, limit);
		String catalog = catalog(type);
		columns(catalog, field("name"), field("description"));
		CatalogExports exports = exports(limit, CatalogExports.MAX_BYTES, Clock.systemUTC());

		CatalogExports.Export exact = exports.export(this.principal, UUID.fromString(catalog), request(""),
				CatalogQueries.Channel.CATALOG, "en");

		assertThat(exact.truncated()).isFalse();
		assertThat(exact.rows()).isEqualTo(limit);
		assertThat(ExportCsv.parse(exact.body())).hasSize(limit + 1);
		bulk(type, 1, limit + 1);
		CatalogExports.Export cut = exports.export(this.principal, UUID.fromString(catalog), request(""),
				CatalogQueries.Channel.CATALOG, "en");
		assertThat(cut.truncated()).isTrue();
		assertThat(cut.rows()).isEqualTo(limit);
		List<List<String>> records = ExportCsv.parse(cut.body());
		assertThat(records).hasSize(limit + 2);
		assertThat(records.get(records.size() - 1)).containsExactly("Truncated after " + limit + " rows");
	}

	// Scenario: Size limit

	@Test
	void aRowThatWouldExceedTheSizeLimitByOneByteIsNotWritten() {
		UUID type = metatype("Application");
		for (String name : new String[] { "A", "B", "C" }) {
			entity(type, name);
		}
		String catalog = catalog(type);
		columns(catalog, field("name"));
		// byte order mark 3 + "Name\r\n" 6 + three rows of 3 bytes
		int full = 3 + 6 + 3 * 3;

		CatalogExports.Export exact = exports(CatalogExports.MAX_ROWS, full, Clock.systemUTC())
			.export(this.principal, UUID.fromString(catalog), request(""), CatalogQueries.Channel.CATALOG, "en");
		CatalogExports.Export one = exports(CatalogExports.MAX_ROWS, full - 1, Clock.systemUTC())
			.export(this.principal, UUID.fromString(catalog), request(""), CatalogQueries.Channel.CATALOG, "en");

		assertThat(exact.truncated()).isFalse();
		assertThat(exact.body()).hasSize(full);
		assertThat(one.truncated()).isTrue();
		assertThat(one.rows()).isEqualTo(2);
		assertThat(ExportCsv.text(one.body())).isEqualTo("Name\r\nA\r\nB\r\nTruncated after 2 rows\r\n");
	}

	@Test
	void theSizeCountsBytesOfMultiByteTexts() {
		UUID type = metatype("Application");
		entity(type, "Ä");
		entity(type, "Ö");
		String catalog = catalog(type);
		columns(catalog, field("name"));
		int full = 3 + 6 + 2 * 4;

		assertThat(exports(CatalogExports.MAX_ROWS, full, Clock.systemUTC())
			.export(this.principal, UUID.fromString(catalog), request(""), CatalogQueries.Channel.CATALOG, "en")
			.truncated()).isFalse();
		CatalogExports.Export cut = exports(CatalogExports.MAX_ROWS, full - 1, Clock.systemUTC())
			.export(this.principal, UUID.fromString(catalog), request(""), CatalogQueries.Channel.CATALOG, "en");
		assertThat(cut.truncated()).isTrue();
		assertThat(cut.rows()).isEqualTo(1);
	}

	@Test
	void aFileWhoseHeaderAloneExceedsTheLimitHasNoRows() {
		UUID type = metatype("Application");
		entity(type, "A");
		String catalog = catalog(type);
		columns(catalog, field("name"));

		CatalogExports.Export export = exports(CatalogExports.MAX_ROWS, 3 + 6, Clock.systemUTC())
			.export(this.principal, UUID.fromString(catalog), request(""), CatalogQueries.Channel.CATALOG, "en");

		assertThat(export.truncated()).isTrue();
		assertThat(ExportCsv.text(export.body())).isEqualTo("Name\r\nTruncated after 0 rows\r\n");
	}

	// Scenario: Blocks

	/** 999, 1,000 and 1,001 rows are one block, exactly one block and the second block with one row. */
	@ParameterizedTest
	@ValueSource(ints = { 0, 1, 999, 1000, 1001, 2000, 2001 })
	void everyRowIsInTheFileOnceWithAllNamesEqual(int rows) {
		UUID type = metatype("Application");
		bulk(type, rows, 1, "Same");
		String catalog = catalog(type);
		columns(catalog, field("name"), field("description"));

		List<List<String>> records = ExportCsv.parse(export(catalog, "").getResponse().getContentAsByteArray());

		assertThat(records).hasSize(rows + 1);
		assertThat(descriptions(records)).hasSize(rows).doesNotHaveDuplicates();
	}

	@ParameterizedTest
	@ValueSource(strings = { "sort=description:asc", "sort=description:desc", "sort=name:desc", "sort=createdAt:asc" })
	void everyRowIsInTheFileOnceWithEmptySortValues(String sort) {
		UUID type = metatype("Application");
		bulk(type, 2500, 1, "Same");
		this.jdbc.update("UPDATE entities SET description = '' WHERE metatype_id = ? AND id % 3 = 0", type);
		String catalog = catalog(type);
		columns(catalog, field("name"), field("description"), field("createdAt"));

		List<List<String>> records = ExportCsv.parse(export(catalog, sort).getResponse().getContentAsByteArray());

		assertThat(records).as(sort).hasSize(2501);
		// every entity once: those with a description by it, the others by their number
		long empty = records.stream().skip(1).filter((record) -> record.get(1).isEmpty()).count();
		assertThat(empty).as(sort).isEqualTo(this.jdbc.queryForObject(
				"SELECT count(*) FROM entities WHERE metatype_id = ? AND coalesce(description, '') = ''", Long.class,
				type));
		assertThat(descriptions(records.stream().filter((record) -> !record.get(1).isEmpty()).toList()))
			.as(sort)
			.doesNotHaveDuplicates();
	}

	@Test
	void everyCombinationOfTwoRowsJoinsIsInTheFileOnceAcrossBlocks() {
		UUID app = metatype("Application");
		UUID iface = metatype("Interface");
		UUID node = metatype("Node");
		UUID provides = metatype("Provides");
		UUID hosts = metatype("Hosts");
		this.jdbc.update("UPDATE metatypes SET is_connection = true WHERE id IN (?, ?)", provides, hosts);
		bulk(app, 700, 1, "App");
		bulk(iface, 2, 1, "Interface");
		bulk(node, 2, 1, "Node");
		List<Integer> interfaces = this.jdbc.queryForList("SELECT id FROM entities WHERE metatype_id = ? ORDER BY id",
				Integer.class, iface);
		List<Integer> nodes = this.jdbc.queryForList("SELECT id FROM entities WHERE metatype_id = ? ORDER BY id",
				Integer.class, node);
		for (int application : this.jdbc.queryForList("SELECT id FROM entities WHERE metatype_id = ?", Integer.class,
				app)) {
			for (int target : interfaces) {
				connect(provides, application, target);
			}
			for (int target : nodes) {
				connect(hosts, application, target);
			}
		}
		String catalog = catalog(app);
		columns(catalog, field("name"), field("description"));
		String interfacesJoin = join(catalog, "Interfaces", provides, iface);
		String hostsJoin = join(catalog, "Hosts", hosts, node);
		String rows = "joinMode[" + interfacesJoin + "]=rows&joinMode[" + hostsJoin + "]=rows";

		for (String sort : new String[] { "", "&sort=" + interfacesJoin + ".description:desc",
				"&sort=" + hostsJoin + ".description:asc" }) {
			List<List<String>> records = ExportCsv
				.parse(export(catalog, rows + sort).getResponse().getContentAsByteArray());

			assertThat(records).as(sort).hasSize(1 + 700 * 4);
			Set<String> combinations = new HashSet<>();
			records.stream().skip(1).forEach((record) -> combinations.add(String.join("|", record)));
			assertThat(combinations).as(sort).hasSize(700 * 4);
		}
	}

	// Scenario: One state of the repository

	@Test
	void aChangeCommittedBetweenTwoBlocksIsNotInTheFile() {
		UUID type = metatype("Application");
		bulk(type, 1500, 1, "App");
		String catalog = catalog(type);
		columns(catalog, field("name"), field("description"));
		AtomicInteger blocks = new AtomicInteger();
		doAnswer((invocation) -> {
			if (blocks.incrementAndGet() == 2) {
				// another transaction commits between the first and the second block (own thread, own connection)
				java.util.concurrent.CompletableFuture.runAsync(() -> {
					this.jdbc.update("UPDATE entities SET deleted_at = now() WHERE metatype_id = ? AND description = '1400'",
							type);
					this.jdbc.update("UPDATE entities SET name = 'Renamed' WHERE metatype_id = ? AND description = '1450'",
							type);
					this.jdbc.update("INSERT INTO entities (metatype_id, name, description, created_by) VALUES (?, 'ZZZ', 'new', ?)",
							type, this.architectId);
				}).join();
			}
			return invocation.callRealMethod();
		}).when(this.store).page(any(), any(), any(), any(), any(), anyLong(), anyInt(), any());
		CatalogExports exports = new CatalogExports(this.queries, this.store, this.labels, this.audit, this.transactions,
				this.properties, Clock.systemUTC());

		CatalogExports.Export export = exports.export(this.principal, UUID.fromString(catalog), request(""),
				CatalogQueries.Channel.CATALOG, "en");

		assertThat(blocks.get()).isEqualTo(2);
		List<List<String>> records = ExportCsv.parse(export.body());
		assertThat(records).hasSize(1501);
		assertThat(records.stream().skip(1).map((record) -> record.get(0)).distinct().toList()).containsExactly("App");
		assertThat(descriptions(records)).contains("1400", "1450").doesNotContain("new");
		// the next export shows the state after the changes
		assertThat(ExportCsv.parse(exports(CatalogExports.MAX_ROWS, CatalogExports.MAX_BYTES, Clock.systemUTC())
			.export(this.principal, UUID.fromString(catalog), request(""), CatalogQueries.Channel.CATALOG, "en")
			.body())).hasSize(1501);
	}

	@Test
	void aRejectedRequestReleasesItsSlot() {
		String catalog = catalog(metatype("Application"));
		CatalogExports exports = exports(CatalogExports.MAX_ROWS, CatalogExports.MAX_BYTES, Clock.systemUTC());

		for (int i = 0; i < CatalogExports.MAX_CONCURRENT + 2; i++) {
			assertThatThrownBy(() -> exports.export(this.principal, UUID.fromString(catalog), request("sort=nothing:asc"),
					CatalogQueries.Channel.CATALOG, "en"))
				.isInstanceOf(InvalidCatalogQueryException.class);
			assertThatThrownBy(() -> exports.export(this.principal, UUID.randomUUID(), request(""),
					CatalogQueries.Channel.CATALOG, "en"))
				.isInstanceOf(java.util.NoSuchElementException.class);
		}
		assertThat(exports.export(this.principal, UUID.fromString(catalog), request(""),
				CatalogQueries.Channel.CATALOG, "en").rows()).isZero();
	}

	// helpers

	private CatalogExports exports(int maxRows, int maxBytes, Clock clock) {
		return new CatalogExports(this.queries, this.store, this.labels, this.audit, this.transactions, this.properties,
				clock, maxRows, maxBytes, CatalogExports.MAX_DURATION, CatalogExports.MAX_CONCURRENT);
	}

	private static CatalogQueries.Request request(String sort) {
		return new CatalogQueries.Request(0, 1, sort.isEmpty() ? null : sort.replace("sort=", ""), java.util.Map.of(),
				List.of(), null, null, null, false);
	}

	/** The descriptions of the data rows: the number of each generated row. */
	private static List<String> descriptions(List<List<String>> records) {
		return records.stream().skip(1).map((record) -> record.get(1)).toList();
	}

	private MvcTestResult export(String catalog, String parameters) {
		return this.mvc.get()
			.uri(java.net.URI.create(CATALOGS + "/" + catalog + "/export"
					+ (parameters.isEmpty() ? "" : "?" + parameters.replace("[", "%5B").replace("]", "%5D"))))
			.cookie(new Cookie(SessionCookie.NAME, this.architect.token()))
			.exchange();
	}

	private JsonNode lastExported(String catalog) {
		return JsonMapper.shared().readTree(this.jdbc.queryForObject("""
				SELECT details::text FROM audit.events WHERE event_type = 'catalog.exported' AND target_id = ?
				ORDER BY chain_seq DESC LIMIT 1""", String.class, catalog));
	}

	/** {@code count} entities named "Application n" with the description n, from {@code first}, by one statement. */
	private void bulk(UUID type, int count) {
		bulk(type, count, 1, "Application");
	}

	private void bulk(UUID type, int count, int first) {
		bulk(type, count, first, "Application");
	}

	private void bulk(UUID type, int count, int first, String name) {
		this.jdbc.update("""
				INSERT INTO entities (metatype_id, name, description, created_by)
				SELECT ?, ?::text || CASE WHEN ?::text = 'Application' THEN ' ' || lpad(g::text, 6, '0') ELSE '' END, g::text, ?
				FROM generate_series(?, ?) g""", type, name, name, this.architectId, first, first + count - 1);
	}

	private int entity(UUID type, String name) {
		return this.jdbc.queryForObject("""
				INSERT INTO entities (metatype_id, name, created_by) VALUES (?, ?, ?) RETURNING id""", Integer.class, type,
				name, this.architectId);
	}

	private void connect(UUID type, int source, int target) {
		int id = entity(type, "Connection");
		this.jdbc.update("INSERT INTO entity_connections (entity_id, source_entity_id, target_entity_id) VALUES (?, ?, ?)",
				id, source, target);
	}

	private UUID metatype(String name) {
		return this.jdbc.queryForObject("""
				INSERT INTO metatypes (config_id, name) VALUES ('00000000-0000-0000-0000-000000000001', ?)
				RETURNING id""", UUID.class, name + " " + UUID.randomUUID().toString().substring(0, 8));
	}

	private String catalog(UUID type) {
		MvcTestResult created = call(HttpMethod.POST, CATALOGS, JsonMapper.shared()
			.createObjectNode()
			.put("name", "Catalog " + UUID.randomUUID())
			.put("primaryMetatypeId", type.toString())
			.put("scope", "instance"));
		assertThat(created).hasStatus(HttpStatus.CREATED);
		return JsonMapper.shared().readTree(created.getResponse().getContentAsByteArray()).path("id").asString();
	}

	private void columns(String catalog, ObjectNode... columns) {
		ObjectNode body = JsonMapper.shared().createObjectNode();
		ArrayNode list = body.putArray("columns");
		for (ObjectNode column : columns) {
			list.add(column);
		}
		assertThat(call(HttpMethod.PUT, CATALOGS + "/" + catalog + "/columns", body)).hasStatus(HttpStatus.OK);
	}

	private String join(String catalog, String name, UUID connection, UUID target) {
		ObjectNode body = JsonMapper.shared()
			.createObjectNode()
			.put("name", name)
			.put("connectionMetatypeId", connection.toString())
			.put("joinDirection", "outbound")
			.put("targetMetatypeId", target.toString());
		body.putArray("targetColumns").add(field("name")).add(field("description"));
		MvcTestResult created = call(HttpMethod.POST, CATALOGS + "/" + catalog + "/joins", body);
		assertThat(created).hasStatus(HttpStatus.CREATED);
		JsonNode joins = JsonMapper.shared().readTree(created.getResponse().getContentAsByteArray())
			.path("joinDefinitions");
		for (JsonNode join : joins) {
			if (name.equals(join.path("name").asString())) {
				return join.path("id").asString();
			}
		}
		throw new AssertionError("no join " + name);
	}

	private static ObjectNode field(String field) {
		return JsonMapper.shared().createObjectNode().put("field", field);
	}

	private MvcTestResult call(HttpMethod method, String path, ObjectNode body) {
		var request = this.mvc.method(method)
			.uri(path)
			.cookie(new Cookie(SessionCookie.NAME, this.architect.token()))
			.header(CsrfOriginFilter.HEADER, this.architect.csrfToken());
		if (body != null) {
			request = request.contentType("application/json").content(body.toString());
		}
		return request.exchange();
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-catalog-export-limits").toString();
		}
		catch (java.io.IOException ex) {
			throw new java.io.UncheckedIOException(ex);
		}
	}

}
