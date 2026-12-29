package io.oea.app.metamodel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;

import io.oea.app.security.Sessions;
import io.oea.audit.AuditWriter;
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
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.dataformat.yaml.YAMLMapper;

/**
 * Base of the tests of the import of a metamodel file (change us-033-metamodel-file-import) at API level on an own
 * database with the four shipped packages: the requests, the helpers that build own content and the reading of
 * answers. The tests are in its subclasses {@code MetamodelFile*Tests}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@org.springframework.test.annotation.DirtiesContext(classMode = org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
abstract class MetamodelFileImportBase {

	// one database per test class: the context is closed after each class (DirtiesContext), so the next class starts its own
	static OeaDatabase postgres;

	static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	static final String EXPORT = "/api/v1/metamodel/export";

	static final String PREVIEW = "/api/v1/metamodel/import/file/preview";

	static final String IMPORT = "/api/v1/metamodel/import/file";

	static final UUID INSTANCE = UUID.fromString("00000000-0000-0000-0000-000000000001");

	static final List<String> SHIPPED = List.of("oea-starter-togaf-classic", "oea-starter-bpmn",
			"oea-starter-organization", "oea-starter-continuum");

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		registry.add("spring.datasource.url", postgres::getJdbcUrl);
		registry.add("spring.datasource.username", () -> "oea_app");
		registry.add("spring.datasource.password", () -> OeaPostgres.ROLE_PASSWORDS.get("oea_app"));
		registry.add("oea.bootstrap.setup-token-file", () -> TOKEN_FILE);
		registry.add("oea.security.kek.current", OeaTestKeys::sharedKeyFile);
	}

	@org.junit.jupiter.api.BeforeAll
	static void start() {
		postgres = OeaDatabases.freshMigrated();
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	@Autowired
	MockMvcTester mvc;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	Sessions sessions;

	@Autowired
	SystemAdminAccountRepository accounts;

	@Autowired
	AuditWriter audit;

	TestSession admin;

	TestSession viewer;

	TestSession noRole;

	long person;

	@BeforeEach
	void instance() {
		this.jdbc.update("""
				INSERT INTO system_settings (id, instance_slug, setup_phase_ended_at, setup_phase_ended_by_action)
				VALUES (1, 'acme-corp', now(), 'identity-binding') ON CONFLICT (id) DO NOTHING""");
		TestPrincipals principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.admin = principals.personWithIdpRoles("metamodel-admin", "enterprise-architect");
		this.viewer = principals.personWithIdpRole("viewer");
		this.noRole = principals.personWithoutRole();
		this.person = this.jdbc.queryForObject("SELECT min(id) FROM persons", Long.class);
		for (String id : SHIPPED) {
			if (this.jdbc.queryForObject("SELECT count(*) FROM metatypes WHERE source_package_id = ?", Integer.class,
					id) == 0) {
				MvcTestResult imported = this.mvc.post()
					.uri("/api/v1/metamodel/starter-packages/" + id + "/import")
					.cookie(new Cookie(SessionCookie.NAME, this.admin.token()))
					.header(CsrfOriginFilter.HEADER, this.admin.csrfToken())
					.exchange();
				assertThat(imported.getResponse().getStatus()).as(() -> id + " " + content(imported)).isEqualTo(200);
			}
		}
	}

	// ── requests ──────────────────────────────────────────────────────────────

	MvcTestResult export(String format, String content) {
		return this.mvc.get()
			.uri(java.net.URI.create(EXPORT + "?format=" + format + "&content=" + content))
			.cookie(new Cookie(SessionCookie.NAME, this.admin.token()))
			.exchange();
	}

	byte[] exported(String format, String content) {
		MvcTestResult result = export(format, content);
		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(200);
		return result.getResponse().getContentAsByteArray();
	}

	MvcTestResult preview(TestSession session, String fileName, byte[] file) {
		return perform(session, PREVIEW, fileName, file, null, null);
	}

	MvcTestResult preview(String fileName, byte[] file) {
		return preview(this.admin, fileName, file);
	}

	MvcTestResult importFile(TestSession session, String fileName, byte[] file, String fingerprint,
			List<String> entries) {
		return perform(session, IMPORT, fileName, file, fingerprint, entries);
	}

	MvcTestResult importFile(String fileName, byte[] file, String fingerprint, List<String> entries) {
		return importFile(this.admin, fileName, file, fingerprint, entries);
	}

	private MvcTestResult perform(TestSession session, String path, String fileName, byte[] file, String fingerprint,
			List<String> entries) {
		var request = multipart(path).file(new MockMultipartFile("file", fileName, "application/octet-stream", file));
		if (fingerprint != null) {
			request.param("fingerprint", fingerprint);
		}
		if (entries != null) {
			request.file(new MockMultipartFile("entries", "", "application/json",
					JsonMapper.shared().writeValueAsBytes(entries)));
		}
		try {
			return this.mvc.perform(request.cookie(new Cookie(SessionCookie.NAME, session.token()))
				.header(CsrfOriginFilter.HEADER, session.csrfToken()));
		}
		catch (RuntimeException ex) {
			throw ex;
		}
	}

	/** Previews the file and imports the entries the preview preselects. */
	MvcTestResult importPreselected(String fileName, byte[] file) {
		JsonNode preview = json(preview(fileName, file));
		List<String> keys = new ArrayList<>();
		preview.path("entries").forEach((entry) -> {
			if (entry.path("selected").asBoolean()) {
				keys.add(entry.path("key").asString());
			}
		});
		return importFile(fileName, file, preview.path("fingerprint").asString(), keys);
	}

	/** Previews the file and imports every entry that is new or changed. */
	MvcTestResult importAll(String fileName, byte[] file) {
		JsonNode preview = json(preview(fileName, file));
		List<String> keys = new ArrayList<>();
		preview.path("entries").forEach((entry) -> {
			String status = entry.path("status").asString();
			if (status.equals("new") || status.equals("changed")) {
				keys.add(entry.path("key").asString());
			}
		});
		return importFile(fileName, file, preview.path("fingerprint").asString(), keys);
	}

	// ── reading ───────────────────────────────────────────────────────────────

	static JsonNode json(MvcTestResult result) {
		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(200);
		return JsonMapper.shared().readTree(result.getResponse().getContentAsByteArray());
	}

	static JsonNode yaml(byte[] file) {
		return YAMLMapper.shared().readTree(file);
	}

	static String content(MvcTestResult result) {
		try {
			return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
		}
		catch (java.io.UnsupportedEncodingException ex) {
			throw new IllegalStateException(ex);
		}
	}

	static JsonNode entry(JsonNode preview, String key) {
		for (JsonNode entry : preview.path("entries")) {
			if (key.equals(entry.path("key").asString())) {
				return entry;
			}
		}
		return tools.jackson.databind.node.MissingNode.getInstance();
	}

	static String unique() {
		return UUID.randomUUID().toString().substring(0, 8);
	}

	// ── own content ───────────────────────────────────────────────────────────

	UUID idOf(String table, String name) {
		return this.jdbc.queryForObject("SELECT id FROM " + table + " WHERE name = ?", UUID.class, name);
	}

	UUID metatype(String name, boolean connection, UUID base) {
		UUID id = UUID.randomUUID();
		this.jdbc.update("""
				INSERT INTO metatypes (id, config_id, name, scope, is_connection, base_metatype_id)
				VALUES (?, ?, ?, 'organization', ?, ?)""", id, INSTANCE, name, connection, base);
		return id;
	}

	UUID property(String name, String type) {
		UUID id = UUID.randomUUID();
		this.jdbc.update("""
				INSERT INTO property_definitions (id, name, sql_column_name, data_type, scope)
				VALUES (?, ?, ?, ?, 'organization')""", id, name, "p_" + id.toString().replace("-", "").substring(0, 20),
				type);
		return id;
	}

	UUID enumValue(UUID property, String value, int order) {
		UUID id = UUID.randomUUID();
		this.jdbc.update("INSERT INTO property_enum_values (id, property_def_id, value, sort_order) VALUES (?, ?, ?, ?)",
				id, property, value, order);
		return id;
	}

	UUID category(String name, int order) {
		UUID id = UUID.randomUUID();
		this.jdbc.update("INSERT INTO property_categories (id, name, sort_order, scope) VALUES (?, ?, ?, 'organization')",
				id, name, order);
		return id;
	}

	UUID mapping(UUID type, UUID property, String necessity, LocalDate validFrom, String scope) {
		UUID id = UUID.randomUUID();
		this.jdbc.update("""
				INSERT INTO metatype_property_mappings (id, metatype_id, property_def_id, necessity, valid_from, scope,
				    effective_applied_at)
				VALUES (?, ?, ?, ?, ?, ?, CASE WHEN ? <= current_date THEN now() END)""", id, type, property, necessity,
				validFrom, scope, validFrom);
		return id;
	}

	UUID layer(String name, int order) {
		UUID id = UUID.randomUUID();
		this.jdbc.update("INSERT INTO architecture_layers (id, name, sort_order) VALUES (?, ?, ?)", id, name, order);
		return id;
	}

	/** The layers are numbered densely, as the application keeps them. */
	void renumberLayers() {
		this.jdbc.update("""
				WITH ranked AS (
				    SELECT id, row_number() OVER (ORDER BY sort_order, lower(name), id) - 1 AS position
				    FROM architecture_layers)
				UPDATE architecture_layers t SET sort_order = r.position FROM ranked r
				WHERE t.id = r.id AND t.sort_order <> r.position""");
	}

	UUID viewpoint(String name) {
		UUID id = UUID.randomUUID();
		this.jdbc.update("INSERT INTO viewpoints (id, name, created_by) VALUES (?, ?, ?)", id, name, this.person);
		return id;
	}

	UUID collection(String name, String locale, boolean archived) {
		UUID id = UUID.randomUUID();
		this.jdbc.update("""
				INSERT INTO document_collections (id, name, base_locale, archived_at, archived_by)
				VALUES (?, ?, ?, ?, ?)""", id, name, locale, archived ? java.sql.Timestamp.from(java.time.Instant.now()) : null,
				archived ? this.person : null);
		return id;
	}

	UUID chapter(UUID collection, String chapterId, String title, String prompt, int position) {
		UUID id = UUID.randomUUID();
		this.jdbc.update("""
				INSERT INTO document_chapter_templates (id, collection_id, chapter_id, title, prompt, position)
				VALUES (?, ?, ?, ?, ?, ?)""", id, collection, chapterId, title, prompt, position);
		return id;
	}

	void label(String entityType, UUID id, String locale, String field, String value) {
		this.jdbc.update("""
				INSERT INTO i18n_entries (entity_type, entity_id, locale, field, value, scope)
				VALUES (?, ?, ?, ?, ?, 'organization')
				ON CONFLICT (entity_type, entity_id, locale, field, scope) DO UPDATE SET value = EXCLUDED.value""",
				entityType, id, locale, field, value);
	}

	static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-metamodel-file-import").toString();
		}
		catch (IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
