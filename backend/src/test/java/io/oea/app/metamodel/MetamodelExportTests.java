package io.oea.app.metamodel;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.security.Sessions;
import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import io.oea.config.security.CsrfOriginFilter;
import io.oea.config.security.SessionCookie;
import io.oea.core.metamodel.MetamodelExportStore;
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
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.dataformat.yaml.YAMLMapper;

/**
 * Spec metamodel/metamodel-export (us-078-metamodel-export) at API level on an own database with the four shipped
 * packages imported: the download, the content with origin, additions to packages, own content only, comparable
 * files, the audit and the reading of the file back. Own content of one test is told apart from that of the others by
 * unique names.
 */
@SpringBootTest
@AutoConfigureMockMvc
class MetamodelExportTests {

	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	private static final String TOKEN_FILE = tempDirectory() + "/setup-token";

	private static final String EXPORT = "/api/v1/metamodel/export";

	private static final UUID INSTANCE = UUID.fromString("00000000-0000-0000-0000-000000000001");

	private static final List<String> SHIPPED = List.of("oea-starter-togaf-classic", "oea-starter-bpmn",
			"oea-starter-organization", "oea-starter-continuum");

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

	@MockitoSpyBean
	private AuditWriter audit;

	@MockitoSpyBean
	private MetamodelExportStore store;

	@Autowired
	private MockMvcTester mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private Sessions sessions;

	@Autowired
	private SystemAdminAccountRepository accounts;

	private TestSession admin;

	private TestSession viewer;

	private TestSession noRole;

	private long person;

	/** a connection of its own: its writes commit while the export reads in its transaction */
	private JdbcTemplate committed;

	@BeforeEach
	void instance() {
		this.jdbc.update("""
				INSERT INTO system_settings (id, instance_slug, setup_phase_ended_at, setup_phase_ended_by_action)
				VALUES (1, 'acme-corp', now(), 'identity-binding') ON CONFLICT (id) DO NOTHING""");
		TestPrincipals principals = new TestPrincipals(this.sessions, this.accounts, this.jdbc);
		this.admin = principals.personWithIdpRole("metamodel-admin");
		this.viewer = principals.personWithIdpRole("viewer");
		this.noRole = principals.personWithoutRole();
		this.person = this.jdbc.queryForObject("SELECT min(id) FROM persons", Long.class);
		if (this.committed == null) {
			try {
				this.committed = new JdbcTemplate(new org.springframework.jdbc.datasource.SingleConnectionDataSource(
						OeaDatabases.asRole(postgres, "oea_app"), true));
			}
			catch (java.sql.SQLException ex) {
				throw new IllegalStateException(ex);
			}
		}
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

	// ----------------------------------------------------------------------------------------------------------
	// Requirement: Download of the metamodel

	@Test
	void theDefaultIsYamlWithTheNameTheHeadersAndAnIntroducingComment() {
		String before = today();
		MvcTestResult result = get("", this.admin, null);
		String after = today();

		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(200);
		assertThat(result.getResponse().getContentType()).startsWith("application/yaml");
		assertThat(result.getResponse().getHeader("Cache-Control")).isEqualTo("no-store");
		String disposition = result.getResponse().getHeader("Content-Disposition");
		assertThat(disposition).isIn("attachment; filename=\"oea-metamodel-acme-corp-" + before + ".yaml\"",
				"attachment; filename=\"oea-metamodel-acme-corp-" + after + ".yaml\"");
		String yaml = new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
		assertThat(yaml.lines().findFirst().orElseThrow())
			.matches("# OEA metamodel export \\| instance: acme-corp \\| exported: \\d{4}-\\d\\d-\\d\\dT[\\d:]+Z"
					+ " \\| oea-version: \\S+");
		JsonNode file = yaml(result);
		assertThat(file.path("format").asString()).isEqualTo("oea-metamodel-export");
		assertThat(file.path("formatVersion").asString()).isEqualTo("1.0");
		assertThat(file.path("sourceInstance").asString()).isEqualTo("acme-corp");
		assertThat(file.path("content").asString()).isEqualTo("all");
	}

	@Test
	void jsonIsTheSameDataAsYamlAndNamedWithItsExtension() {
		MvcTestResult asJson = get("format=json", this.admin, null);
		MvcTestResult asYaml = get("format=yaml", this.admin, null);

		assertThat(asJson.getResponse().getContentType()).startsWith("application/json");
		assertThat(asJson.getResponse().getHeader("Content-Disposition")).endsWith(".json\"");
		ObjectNode fromJson = (ObjectNode) json(asJson);
		ObjectNode fromYaml = (ObjectNode) yaml(asYaml);
		fromJson.remove("exportedAt");
		fromYaml.remove("exportedAt");
		assertThat(fromJson).isEqualTo(fromYaml);
	}

	@Test
	void aMetatypeNamedNoAndAnEnumerationValueOf1Point0AreTextsInTheYaml() {
		String suffix = unique();
		UUID type = metatype("No", false, INSTANCE, "organization", null);
		UUID property = property("Version " + suffix, "enum", "organization");
		enumValue(property, "1.0", 1);
		enumValue(property, "2026-01-01", 2);

		JsonNode file = yaml(get("", this.admin, null));

		assertThat(find(file.path("metatypes"), "id", type.toString()).path("name").isString()).isTrue();
		assertThat(find(file.path("metatypes"), "id", type.toString()).path("name").asString()).isEqualTo("No");
		JsonNode values = find(file.path("propertyDefinitions"), "id", property.toString()).path("enumValues");
		assertThat(values.get(0).path("value").isString()).isTrue();
		assertThat(values.get(0).path("value").asString()).isEqualTo("1.0");
		assertThat(values.get(1).path("value").asString()).isEqualTo("2026-01-01");
		this.jdbc.update("DELETE FROM metatypes WHERE id = ?", type);
	}

	@Test
	void withoutMetamodelWriteTheExportIsRejectedAndNothingIsAudited() {
		int before = exportEvents();

		MvcTestResult reader = get("", this.viewer, null);
		MvcTestResult withoutRole = get("", this.noRole, null);
		MvcTestResult anonymous = this.mvc.get().uri(EXPORT).exchange();

		assertThat(reader.getResponse().getStatus()).isEqualTo(403);
		assertThat(withoutRole.getResponse().getStatus()).isEqualTo(403);
		assertThat(anonymous.getResponse().getStatus()).isEqualTo(401);
		assertThat(reader.getResponse().getHeader("Content-Disposition")).isNull();
		assertThat(exportEvents()).isEqualTo(before);
	}

	/** the query and why it is rejected; every answer is a problem, whatever the Accept header says */
	@ParameterizedTest
	@CsvSource(value = { "format=xml;;", "format=xml;application/yaml;", "format=YAML;application/yaml;",
			"format=Json;application/json;", "format=;application/yaml;", "format=;;", "content=own;;",
			"content=own;application/yaml;", "content=ALL;application/yaml;", "content=;application/yaml;",
			"content=;;", "format=json&content=own;application/yaml;", "format=xml&content=all;application/json;" },
			delimiter = ';')
	void anUnknownFormatOrContentIsA400WithAProblemAndNothingIsAudited(String query, String accept) {
		int before = exportEvents();

		MvcTestResult result = get(query, this.admin, accept);

		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(400);
		assertThat(result.getResponse().getContentType()).startsWith("application/problem+json");
		assertThat(content(result)).contains("urn:oea:problem:validation-failed");
		assertThat(exportEvents()).isEqualTo(before);
	}

	/** the offered values and the omitted parameter are accepted */
	@ParameterizedTest
	@ValueSource(strings = { "", "format=yaml", "format=json", "content=all", "content=organization",
			"format=json&content=organization", "format=yaml&content=all" })
	void theOfferedFormatsAndContentsAreAccepted(String query) {
		assertThat(get(query, this.admin, null).getResponse().getStatus()).isEqualTo(200);
	}

	@Test
	void aLockedMetamodelCanBeExported() {
		this.jdbc.update("UPDATE metamodel_configurations SET edit_mode = 'import-only' WHERE scope = 'instance'");
		try {
			assertThat(get("", this.admin, null).getResponse().getStatus()).isEqualTo(200);
		}
		finally {
			this.jdbc.update("UPDATE metamodel_configurations SET edit_mode = 'gui-and-import' WHERE scope = 'instance'");
		}
	}

	// ----------------------------------------------------------------------------------------------------------
	// Requirement: Complete content with origin

	@Test
	void ownImportedAndBuiltInContentCarryTheirScopeAndPackage() {
		String suffix = unique();
		List<UUID> types = new ArrayList<>();
		for (int i = 1; i <= 5; i++) {
			types.add(metatype("Own Type " + i + " " + suffix, false, INSTANCE, "organization", null));
		}
		UUID firstLayer = layer("Own Layer A " + suffix, 1);
		UUID secondLayer = layer("Own Layer B " + suffix, 2);
		List<UUID> viewpoints = new ArrayList<>();
		for (int i = 1; i <= 3; i++) {
			UUID viewpoint = viewpoint("Own Viewpoint " + i + " " + suffix);
			this.jdbc.update("INSERT INTO viewpoint_metatypes (viewpoint_id, metatype_id) VALUES (?, ?)", viewpoint,
					types.get(0));
			viewpoints.add(viewpoint);
		}

		JsonNode file = yaml(get("", this.admin, null));

		for (UUID type : types) {
			assertThat(find(file.path("metatypes"), "id", type.toString()).path("scope").asString())
				.isEqualTo("organization");
		}
		for (UUID layer : List.of(firstLayer, secondLayer)) {
			JsonNode element = find(file.path("architectureLayers"), "id", layer.toString());
			assertThat(element.path("scope").asString()).isEqualTo("organization");
			assertThat(element.has("packageId")).isFalse();
		}
		for (UUID viewpoint : viewpoints) {
			JsonNode element = find(file.path("viewpoints"), "id", viewpoint.toString());
			assertThat(element.path("scope").asString()).isEqualTo("organization");
			assertThat(element.has("packageId")).isFalse();
		}
		JsonNode application = byName(file.path("metatypes"), "Application Component");
		assertThat(application.path("scope").asString()).isEqualTo("imported");
		assertThat(application.path("packageId").asString()).isEqualTo("oea-starter-togaf-classic");
		JsonNode structuring = byName(file.path("metatypes"), "Structuring aid");
		assertThat(structuring.path("scope").asString()).isEqualTo("built-in");
		assertThat(structuring.has("packageId")).isFalse();
		assertThat(packageIds(file)).containsExactlyElementsOf(SHIPPED.stream().sorted().toList());
		assertThat(find(file.path("packages"), "packageId", "oea-starter-togaf-classic").path("version").asString())
			.isEqualTo(this.jdbc.queryForObject("""
					SELECT package_version FROM metamodel_package_imports WHERE package_id = 'oea-starter-togaf-classic'
					ORDER BY imported_at DESC LIMIT 1""", String.class));
	}

	@Test
	void collectionsCarryChaptersAssignedTypesTranslationsAndTheArchiveMark() {
		String suffix = unique();
		UUID type = metatype("Documented " + suffix, false, INSTANCE, "organization", null);
		UUID active = collection("Handbook " + suffix, "en", false);
		UUID archived = collection("Retired Handbook " + suffix, "de", true);
		this.jdbc.update("INSERT INTO document_collection_metatypes (collection_id, metatype_id) VALUES (?, ?)",
				active, type);
		List<UUID> templates = new ArrayList<>();
		for (int i = 0; i < 12; i++) {
			templates.add(chapter(active, "chapter-" + (i + 1), "Chapter " + (i + 1), "Prompt " + (i + 1), i));
		}
		label("document_collection", active, "de", "name", "Handbuch " + suffix);
		label("document_collection", active, "de", "description", "Für alle");
		label("document_chapter", templates.get(1), "de", "title", "Kapitel 2");
		label("document_chapter", templates.get(1), "fr", "prompt", "Texte");
		this.jdbc.update("UPDATE document_collections SET description = 'All of it' WHERE id = ?", active);

		JsonNode file = yaml(get("", this.admin, null));

		JsonNode first = find(file.path("documentCollections"), "id", active.toString());
		assertThat(first.path("name").asString()).isEqualTo("Handbook " + suffix);
		assertThat(first.path("description").asString()).isEqualTo("All of it");
		assertThat(first.path("baseLocale").asString()).isEqualTo("en");
		assertThat(first.path("archived").asBoolean()).isFalse();
		assertThat(first.path("metatypeIds")).extracting(JsonNode::asString).containsExactly(type.toString());
		assertThat(first.path("chapters")).hasSize(12);
		assertThat(first.path("chapters").get(11).path("chapterId").asString()).isEqualTo("chapter-12");
		assertThat(first.path("chapters").get(11).path("position").asInt()).isEqualTo(11);
		assertThat(first.path("translations")).hasSize(2);
		JsonNode german = first.path("translations").get(0);
		assertThat(german.path("locale").asString()).isEqualTo("de");
		assertThat(german.path("name").asString()).isEqualTo("Handbuch " + suffix);
		assertThat(german.path("description").asString()).isEqualTo("Für alle");
		assertThat(german.path("chapters").get(0).path("chapterId").asString()).isEqualTo("chapter-2");
		assertThat(german.path("chapters").get(0).path("title").asString()).isEqualTo("Kapitel 2");
		assertThat(german.path("chapters").get(0).has("prompt")).isFalse();
		JsonNode french = first.path("translations").get(1);
		assertThat(french.path("locale").asString()).isEqualTo("fr");
		assertThat(french.has("name")).isFalse();
		assertThat(french.path("chapters").get(0).path("prompt").asString()).isEqualTo("Texte");
		JsonNode second = find(file.path("documentCollections"), "id", archived.toString());
		assertThat(second.path("archived").asBoolean()).isTrue();
		assertThat(second.path("baseLocale").asString()).isEqualTo("de");
	}

	@Test
	void mappingEntriesDatedYesterdayTodayAndTomorrowAreAllExported() {
		UUID type = metatype("Dated " + unique(), false, INSTANCE, "organization", null);
		UUID status = property("Dated Status " + unique(), "string", "organization");
		LocalDate today = LocalDate.now(ZoneOffset.UTC);
		mapping(type, status, "optional", today.minusDays(1), "organization");
		mapping(type, status, "warning", today, "organization");
		mapping(type, status, "mandatory", today.plusDays(1), "organization");

		JsonNode mappings = find(yaml(get("", this.admin, null)).path("metatypes"), "id", type.toString())
			.path("propertyMappings");

		assertThat(mappings).extracting((mapping) -> mapping.path("validFrom").asString())
			.containsExactly(today.minusDays(1).toString(), today.toString(), today.plusDays(1).toString());
		assertThat(mappings).extracting((mapping) -> mapping.path("necessity").asString())
			.containsExactly("optional", "warning", "mandatory");
	}

	@Test
	void aRetiredPropertyIsLeftOutAndNoReferenceNamesIt() {
		String suffix = unique();
		UUID retired = property("Retired " + suffix, "string", "organization");
		UUID kept = property("Kept " + suffix, "string", "organization");
		UUID type = metatype("Retiring " + suffix, false, INSTANCE, "organization", null);
		mapping(type, retired, "optional", LocalDate.parse("2026-01-01"), "organization");
		mapping(type, kept, "optional", LocalDate.parse("2026-01-01"), "organization");
		this.jdbc.update("UPDATE property_definitions SET retired_at = now() WHERE id = ?", retired);
		UUID previous = this.jdbc.queryForObject("SELECT industry_property_id FROM continuum_model", UUID.class);
		this.jdbc.update("UPDATE continuum_model SET industry_property_id = ?", retired);
		try {
			String text = content(get("format=json", this.admin, null));
			JsonNode file = JsonMapper.shared().readTree(text);

			assertThat(text).doesNotContain(retired.toString());
			assertThat(find(file.path("propertyDefinitions"), "id", kept.toString()).isMissingNode()).isFalse();
			assertThat(find(file.path("metatypes"), "id", type.toString()).path("propertyMappings")).hasSize(1);
			// the part is unset; a part naming an active element stays
			assertThat(file.path("continuumModel").has("industry")).isFalse();
			assertThat(file.path("continuumModel").path("abb").asString())
				.isEqualTo(this.jdbc.queryForObject("SELECT abb_metatype_id::text FROM continuum_model", String.class));
		}
		finally {
			this.jdbc.update("UPDATE continuum_model SET industry_property_id = ?", previous);
		}
	}

	@Test
	void aPartOfAModelThatNamesAnActivePropertyIsExported() {
		JsonNode file = yaml(get("", this.admin, null));

		String industry = this.jdbc.queryForObject("SELECT industry_property_id::text FROM continuum_model",
				String.class);
		assertThat(industry).isNotNull();
		assertThat(file.path("continuumModel").path("industry").asString()).isEqualTo(industry);
		assertThat(file.path("organizationModel").path("orgUnit").asString())
			.isEqualTo(this.jdbc.queryForObject("SELECT org_unit_metatype_id::text FROM organization_model",
					String.class));
	}

	@Test
	void theTypeOfASolutionExtensionIsLeftOutAndAnInstanceTypeIsExported() {
		String suffix = unique();
		UUID extension = metatype("Cloud Service " + suffix, false, extensionConfig(), "organization", null);
		UUID own = metatype("Cloud Instance " + suffix, false, INSTANCE, "organization", null);
		UUID property = property("Extension Property " + suffix, "string", "organization");
		mapping(extension, property, "optional", LocalDate.parse("2026-01-01"), "organization");
		UUID collection = collection("Extension Notes " + suffix, "en", false);
		this.jdbc.update("INSERT INTO document_collection_metatypes (collection_id, metatype_id) VALUES (?, ?), (?, ?)",
				collection, own, collection, extension);
		UUID previous = this.jdbc.queryForObject("SELECT org_unit_metatype_id FROM organization_model", UUID.class);
		this.jdbc.update("UPDATE organization_model SET org_unit_metatype_id = ?", extension);
		try {
			String text = content(get("format=json", this.admin, null));
			JsonNode file = JsonMapper.shared().readTree(text);

			assertThat(text).doesNotContain(extension.toString());
			assertThat(find(file.path("metatypes"), "id", own.toString()).path("name").asString())
				.isEqualTo("Cloud Instance " + suffix);
			assertThat(find(file.path("documentCollections"), "id", collection.toString()).path("metatypeIds"))
				.extracting(JsonNode::asString)
				.containsExactly(own.toString());
			assertThat(file.path("organizationModel").has("orgUnit")).isFalse();
		}
		finally {
			this.jdbc.update("UPDATE organization_model SET org_unit_metatype_id = ?", previous);
		}
	}

	// ----------------------------------------------------------------------------------------------------------
	// Requirement: Additions to packages

	@Test
	void mappingsAndOverridesOfTheOrganizationOnAPackageTypeAreAdditions() {
		UUID type = idOf("metatypes", "Application Component");
		UUID costCenter = property("Cost Center " + unique(), "string", "organization");
		UUID status = idOf("property_definitions", "Status");
		long packageMappings = this.jdbc.queryForObject(
				"SELECT count(*) FROM metatype_property_mappings WHERE metatype_id = ? AND scope <> 'organization'",
				Long.class, type);
		UUID addition = mapping(type, costCenter, "optional", LocalDate.parse("2026-01-01"), "organization");
		UUID override = mapping(type, status, "mandatory", LocalDate.parse("2026-07-01"), "organization");

		JsonNode file = yaml(get("", this.admin, null));

		JsonNode additions = find(file.path("packageAdditions"), "metatypeId", type.toString()).path("propertyMappings");
		assertThat(additions).extracting((mapping) -> mapping.path("id").asString())
			.contains(addition.toString(), override.toString());
		assertThat(find(additions, "id", override.toString()).path("necessity").asString()).isEqualTo("mandatory");
		assertThat(find(additions, "id", override.toString()).path("validFrom").asString()).isEqualTo("2026-07-01");
		JsonNode inType = find(file.path("metatypes"), "id", type.toString()).path("propertyMappings");
		assertThat(inType).hasSize((int) packageMappings);
		assertThat(inType).extracting((mapping) -> mapping.path("id").asString())
			.doesNotContain(addition.toString(), override.toString());
		// the same additions in the own content
		JsonNode own = yaml(get("content=organization", this.admin, null));
		assertThat(find(own.path("packageAdditions"), "metatypeId", type.toString()).path("propertyMappings"))
			.extracting((mapping) -> mapping.path("id").asString())
			.contains(addition.toString(), override.toString());
		assertThat(own.path("metatypes")).extracting((element) -> element.path("id").asString())
			.doesNotContain(type.toString());
	}

	@Test
	void anOwnLabelOfAPackageTypeIsSeparateFromTheLabelOfThePackage() {
		UUID type = idOf("metatypes", "Application Component");
		label("metatype", type, "de", "name", "Anwendungskomponente (eigen)");
		String key = "metatype." + type + ".name";

		JsonNode all = yaml(get("", this.admin, null));
		JsonNode own = yaml(get("content=organization", this.admin, null));

		assertThat(all.path("organizationI18nBundles").path("de").path(key).asString())
			.isEqualTo("Anwendungskomponente (eigen)");
		assertThat(all.path("i18nBundles").path("de").path(key).asString()).isNotEqualTo("Anwendungskomponente (eigen)")
			.isNotEmpty();
		assertThat(own.path("organizationI18nBundles").path("de").path(key).asString())
			.isEqualTo("Anwendungskomponente (eigen)");
		assertThat(own.has("i18nBundles")).isFalse();
	}

	// ----------------------------------------------------------------------------------------------------------
	// Requirement: Own content only

	@Test
	void theOwnContentListsOnlyThePackagesItReferTo() {
		String suffix = unique();
		UUID base = idOf("metatypes", "Application Component");
		UUID type = metatype("SaaS Application " + suffix, false, INSTANCE, "organization", base);

		JsonNode file = yaml(get("content=organization", this.admin, null));

		assertThat(file.path("content").asString()).isEqualTo("organization");
		JsonNode element = find(file.path("metatypes"), "id", type.toString());
		assertThat(element.path("baseMetatypeId").asString()).isEqualTo(base.toString());
		assertThat(file.path("metatypes")).extracting((each) -> each.path("scope").asString())
			.containsOnly("organization");
		assertThat(file.path("architectureLayers")).extracting((each) -> each.path("scope").asString())
			.containsOnly("organization");
		assertThat(file.path("propertyDefinitions")).extracting((each) -> each.path("scope").asString())
			.containsOnly("organization");
		assertThat(file.path("viewpoints")).extracting((each) -> each.path("scope").asString())
			.containsOnly("organization");
		assertThat(packageIds(file)).contains("oea-starter-togaf-classic");
		assertThat(find(file.path("packages"), "packageId", "oea-starter-togaf-classic").path("version").asString())
			.isNotEmpty();
		assertThat(file.has("i18nBundles")).isFalse();
		assertThat(file.path("metatypes")).extracting((each) -> each.path("name").asString())
			.doesNotContain("Application Component", "Structuring aid");
	}

	@Test
	void aPackageNobodyReferstoIsNotListed() {
		metatype("Plain Own " + unique(), false, INSTANCE, "organization", null);
		// the lineage model of the instance is assigned from both the TOGAF and the BPMN package; unassigned, nothing
		// of the own content leads to the BPMN package
		List<Map<String, Object>> lineage = this.jdbc.queryForList("SELECT * FROM lineage_model");
		this.jdbc.update("""
				UPDATE lineage_model SET data_object_metatype_id = NULL, data_flow_metatype_id = NULL,
				    carries_data_metatype_id = NULL, data_input_metatype_id = NULL, data_output_metatype_id = NULL""");
		try {
			JsonNode file = yaml(get("content=organization", this.admin, null));

			// the organization model and the continuum model of the shipped packages are assignments that refer to them
			assertThat(packageIds(file)).contains("oea-starter-organization", "oea-starter-continuum");
			assertThat(packageIds(file)).doesNotContain("oea-starter-bpmn");
		}
		finally {
			Map<String, Object> row = lineage.get(0);
			this.jdbc.update("""
					UPDATE lineage_model SET data_object_metatype_id = ?, data_flow_metatype_id = ?,
					    carries_data_metatype_id = ?, data_input_metatype_id = ?, data_output_metatype_id = ?""",
					row.get("data_object_metatype_id"), row.get("data_flow_metatype_id"),
					row.get("carries_data_metatype_id"), row.get("data_input_metatype_id"),
					row.get("data_output_metatype_id"));
		}
	}

	// ----------------------------------------------------------------------------------------------------------
	// every reference of the file is resolved

	@Test
	void everyReferenceIsResolvedInTheFileInThePackagesOrAsBuiltIn() {
		referencingOwnContent();

		JsonNode all = yaml(get("", this.admin, null));
		JsonNode own = yaml(get("content=organization", this.admin, null));

		assertThat(unresolved(all, false)).isEmpty();
		assertThat(unresolved(own, true)).isEmpty();
		// the check proves something: the own file does refer to elements that are not in it
		assertThat(unresolved(own, false)).isNotEmpty();
	}

	/** own content that refers to the elements of the shipped packages in every way a reference exists */
	private void referencingOwnContent() {
		String suffix = unique();
		UUID applicationComponent = idOf("metatypes", "Application Component");
		UUID status = idOf("property_definitions", "Status");
		UUID layer = this.jdbc.queryForObject("SELECT id FROM architecture_layers LIMIT 1", UUID.class);
		UUID category = this.jdbc.queryForObject("SELECT id FROM property_categories WHERE scope = 'imported' LIMIT 1",
				UUID.class);
		UUID link = metatype("Own Link " + suffix, true, INSTANCE, "organization", null);
		UUID type = metatype("Own Application " + suffix, false, INSTANCE, "organization", applicationComponent);
		this.jdbc.update("UPDATE metatypes SET architecture_layer_id = ? WHERE id = ?", layer, type);
		UUID property = property("Own Property " + suffix, "string", "organization");
		this.jdbc.update("UPDATE property_definitions SET category_id = ? WHERE id = ?", category, property);
		UUID reference = property("Own Reference " + suffix, "reference", "organization", applicationComponent);
		mapping(type, status, "mandatory", LocalDate.parse("2026-01-01"), "organization");
		mapping(applicationComponent, reference, "optional", LocalDate.parse("2026-01-01"), "organization");
		this.jdbc.update("""
				INSERT INTO metatype_connection_constraints (metatype_id, direction, allowed_metatype_id)
				VALUES (?, 'source', ?), (?, 'target', ?)""", link, applicationComponent, link, type);
		UUID viewpoint = viewpoint("Referencing Viewpoint " + suffix);
		this.jdbc.update("INSERT INTO viewpoint_metatypes (viewpoint_id, metatype_id) VALUES (?, ?), (?, ?)", viewpoint,
				applicationComponent, viewpoint, type);
		this.jdbc.update("INSERT INTO viewpoint_connection_types (viewpoint_id, metatype_id) VALUES (?, ?)", viewpoint,
				link);
		this.jdbc.update("""
				INSERT INTO viewpoint_mappings (viewpoint_id, metatype_id, notation_element) VALUES (?, ?, 'generic:Box')""",
				viewpoint, applicationComponent);
		this.jdbc.update("""
				INSERT INTO viewpoint_sizes (viewpoint_id, metatype_id, width_pt, height_pt) VALUES (?, ?, 90, 30)""",
				viewpoint, applicationComponent);
		UUID collection = collection("Referencing Notes " + suffix, "en", false);
		this.jdbc.update("INSERT INTO document_collection_metatypes (collection_id, metatype_id) VALUES (?, ?)",
				collection, applicationComponent);
		label("metatype", applicationComponent, "de", "name", "Eigene Komponente " + suffix);
		label("property_def", status, "de", "label", "Eigener Status " + suffix);
		label("architecture_layer", layer, "de", "name", "Eigene Ebene " + suffix);
		label("property_category", category, "de", "name", "Eigene Kategorie " + suffix);
		UUID value = this.jdbc.queryForObject("SELECT id FROM property_enum_values WHERE property_def_id = ? LIMIT 1",
				UUID.class, status);
		label("enum_value", value, "de", "label", "Eigener Wert " + suffix);
	}

	/**
	 * The references of the file that are neither in the file, nor owned by a package it lists, nor built-in. With
	 * {@code packagesAreTheFile} the packages count as part of the file; for the other check they do not.
	 */
	private List<String> unresolved(JsonNode file, boolean packagesResolve) {
		Set<String> inFile = new HashSet<>();
		for (String list : List.of("architectureLayers", "propertyCategories", "propertyDefinitions", "metatypes",
				"viewpoints")) {
			file.path(list).forEach((element) -> inFile.add(element.path("id").asString()));
		}
		file.path("propertyDefinitions")
			.forEach((property) -> property.path("enumValues").forEach((value) -> inFile.add(value.path("id").asString())));
		Set<String> packages = new HashSet<>(packageIds(file));
		List<String> references = new ArrayList<>();
		file.path("propertyDefinitions").forEach((property) -> {
			add(references, property.path("categoryId"));
			add(references, property.path("refMetatypeId"));
		});
		file.path("metatypes").forEach((type) -> {
			add(references, type.path("architectureLayerId"));
			add(references, type.path("baseMetatypeId"));
			type.path("connectionConstraints").forEach((constraint) -> add(references, constraint.path("allowedMetatypeId")));
			type.path("propertyMappings").forEach((mapping) -> add(references, mapping.path("propertyDefinitionId")));
		});
		file.path("packageAdditions").forEach((addition) -> {
			add(references, addition.path("metatypeId"));
			addition.path("propertyMappings").forEach((mapping) -> add(references, mapping.path("propertyDefinitionId")));
		});
		file.path("viewpoints").forEach((viewpoint) -> {
			viewpoint.path("metatypeIds").forEach((id) -> add(references, id));
			viewpoint.path("connectionTypeIds").forEach((id) -> add(references, id));
			viewpoint.path("mappings").forEach((mapping) -> add(references, mapping.path("metatypeId")));
			viewpoint.path("sizes").forEach((size) -> add(references, size.path("metatypeId")));
		});
		for (String model : List.of("organizationModel", "lineageModel", "continuumModel")) {
			file.path(model).forEach((part) -> add(references, part));
		}
		file.path("documentCollections").forEach((collection) -> collection.path("metatypeIds").forEach((id) -> add(references, id)));
		for (String bundles : List.of("i18nBundles", "organizationI18nBundles")) {
			file.path(bundles).forEach((bundle) -> bundle.propertyNames().forEach((key) -> references.add(key.substring(key.indexOf('.') + 1, key.lastIndexOf('.')))));
		}
		List<String> missing = new ArrayList<>();
		for (String id : references) {
			if (inFile.contains(id)) {
				continue;
			}
			String owner = ownerOf(id);
			boolean builtIn = "built-in".equals(owner);
			boolean listed = packagesResolve && packages.contains(owner);
			if (!builtIn && !listed) {
				missing.add(id + " owned by " + owner);
			}
		}
		return missing;
	}

	/** {@code built-in}, the package ID of imported content, or {@code organization} / {@code unknown} */
	private String ownerOf(String id) {
		for (String sql : List.of("SELECT scope, source_package_id FROM metatypes WHERE id = ?::uuid",
				"SELECT scope, source_package_id FROM property_definitions WHERE id = ?::uuid",
				"SELECT scope, source_package_id FROM property_categories WHERE id = ?::uuid",
				"SELECT scope, source_package_id FROM architecture_layers WHERE id = ?::uuid", """
						SELECT d.scope, d.source_package_id FROM property_enum_values v
						JOIN property_definitions d ON d.id = v.property_def_id WHERE v.id = ?::uuid""")) {
			List<String> owner = this.jdbc.query(sql, (rs, n) -> "imported".equals(rs.getString(1))
					? rs.getString(2) : rs.getString(1), id);
			if (!owner.isEmpty()) {
				return owner.get(0);
			}
		}
		return "unknown";
	}

	private static void add(List<String> references, JsonNode id) {
		if (id.isString()) {
			references.add(id.asString());
		}
	}

	// ----------------------------------------------------------------------------------------------------------
	// Requirement: Comparable files

	@Test
	void twoExportsOfAnUnchangedMetamodelDifferOnlyInTheTimeOfTheExport() {
		for (String query : List.of("", "format=json", "content=organization", "format=json&content=organization")) {
			byte[] first = get(query, this.admin, null).getResponse().getContentAsByteArray();
			byte[] second = get(query, this.admin, null).getResponse().getContentAsByteArray();

			assertThat(withoutTime(first)).as(query).isEqualTo(withoutTime(second));
		}
	}

	@Test
	void theFileShowsOneStateEvenIfTheMetamodelChangesWhileItIsRead() {
		String name = "Meanwhile " + unique();
		AtomicBoolean changed = new AtomicBoolean();
		// a change that is committed after the export started reading, before it reads the metatypes
		Mockito.doAnswer((invocation) -> {
			Object layers = invocation.callRealMethod();
			if (changed.compareAndSet(false, true)) {
				this.committed.update("INSERT INTO metatypes (config_id, name, scope) VALUES (?, ?, 'organization')",
						INSTANCE, name);
			}
			return layers;
		}).when(this.store).layers();
		try {
			String during = content(get("format=json", this.admin, null));
			assertThat(changed).isTrue();
			assertThat(during).doesNotContain(name);
		}
		finally {
			Mockito.reset(this.store);
		}
		assertThat(content(get("format=json", this.admin, null))).contains(name);
	}

	// ----------------------------------------------------------------------------------------------------------
	// Requirement: Audited export without personal data

	@Test
	void everyExportIsAuditedWithFormatContentAndTheNumbersOfElements() {
		int before = exportEvents();

		MvcTestResult result = get("format=json&content=organization", this.admin, null);

		assertThat(exportEvents()).isEqualTo(before + 1);
		JsonNode file = json(result);
		JsonNode event = lastExport();
		assertThat(event.path("category").asString()).isEqualTo("access");
		assertThat(event.path("target_type").asString()).isEqualTo("metamodel");
		JsonNode details = event.path("details");
		assertThat(details.path("format").asString()).isEqualTo("json");
		assertThat(details.path("content").asString()).isEqualTo("organization");
		assertThat(details.path("metatypes").asInt()).isEqualTo(file.path("metatypes").size());
		assertThat(details.path("propertyDefinitions").asInt()).isEqualTo(file.path("propertyDefinitions").size());
		assertThat(details.path("viewpoints").asInt()).isEqualTo(file.path("viewpoints").size());
		assertThat(details.path("documentCollections").asInt()).isEqualTo(file.path("documentCollections").size());
	}

	@Test
	void whenTheEventCannotBeWrittenNoFileIsSent() {
		Mockito.doThrow(new IllegalStateException("audit down"))
			.when(this.audit)
			.appendIndependently(ArgumentMatchers
				.argThat((AuditEvent event) -> event != null && "metamodel.exported".equals(event.eventType())));
		try {
			MvcTestResult result = get("", this.admin, null);

			// the failure is not handled as a rejection: the container answers 500, and no file is sent
			assertThat(result.getUnresolvedException()).hasStackTraceContaining("audit down");
		}
		finally {
			Mockito.reset(this.audit);
		}
	}

	@Test
	void theFileHoldsNeitherPersonsNorCreatorsNorTheVisibilityOfProperties() {
		UUID property = property("Restricted " + unique(), "string", "organization");
		this.jdbc.update("UPDATE property_definitions SET visibility_mode = 'role-restricted' WHERE id = ?", property);
		String email = this.jdbc.queryForObject("SELECT email FROM persons WHERE id = ?", String.class, this.person);
		String name = this.jdbc.queryForObject("SELECT name FROM persons WHERE id = ?", String.class, this.person);

		String text = content(get("format=json", this.admin, null));
		JsonNode element = find(JsonMapper.shared().readTree(text).path("propertyDefinitions"), "id", property.toString());

		assertThat(element.isMissingNode()).isFalse();
		assertThat(element.propertyNames()).doesNotContain("visibility", "visibilityMode", "createdBy");
		assertThat(text).doesNotContain(email).doesNotContainIgnoringCase("visibility").doesNotContain("createdBy");
		assertThat(text).doesNotContain("\"" + name + "\"");
	}

	// ----------------------------------------------------------------------------------------------------------
	// The import refuses the export file until US-033

	@Test
	void theImportRefusesAJsonExportFileWith422AndAYamlFileWith415() {
		MvcTestResult json = post(content(get("format=json", this.admin, null)), "application/json");
		MvcTestResult yaml = post(content(get("format=yaml", this.admin, null)), "application/yaml");

		assertThat(json.getResponse().getStatus()).as(() -> content(json)).isEqualTo(422);
		assertThat(content(json)).contains("urn:oea:problem:invalid-package");
		assertThat(yaml.getResponse().getStatus()).isEqualTo(415);
	}

	// ----------------------------------------------------------------------------------------------------------
	// helpers

	private MvcTestResult post(String body, String contentType) {
		return this.mvc.post()
			.uri("/api/v1/metamodel/import")
			.cookie(new Cookie(SessionCookie.NAME, this.admin.token()))
			.header(CsrfOriginFilter.HEADER, this.admin.csrfToken())
			.contentType(contentType)
			.content(body)
			.exchange();
	}

	private MvcTestResult get(String query, TestSession session, String accept) {
		var request = this.mvc.get()
			.uri(java.net.URI.create(EXPORT + (query.isEmpty() ? "" : "?" + query)))
			.cookie(new Cookie(SessionCookie.NAME, session.token()));
		if (accept != null && !accept.isEmpty()) {
			request = request.header("Accept", accept);
		}
		return request.exchange();
	}

	private static JsonNode yaml(MvcTestResult result) {
		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(200);
		return YAMLMapper.shared().readTree(result.getResponse().getContentAsByteArray());
	}

	private static JsonNode json(MvcTestResult result) {
		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(200);
		return JsonMapper.shared().readTree(result.getResponse().getContentAsByteArray());
	}

	private static String content(MvcTestResult result) {
		try {
			return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
		}
		catch (java.io.UnsupportedEncodingException ex) {
			throw new IllegalStateException(ex);
		}
	}

	/** The file without the line and the field that name the time of the export. */
	private static String withoutTime(byte[] file) {
		return new String(file, StandardCharsets.UTF_8).replaceAll("(?m)^# OEA metamodel export.*$", "")
			.replaceAll("\"?exportedAt\"?\\s*:\\s*\"[^\"]*\",?", "");
	}

	private static String today() {
		return LocalDate.now(ZoneOffset.UTC).toString();
	}

	private static String unique() {
		return UUID.randomUUID().toString().substring(0, 8);
	}

	private static JsonNode find(JsonNode list, String field, String value) {
		for (JsonNode element : list) {
			if (value.equals(element.path(field).asString())) {
				return element;
			}
		}
		return tools.jackson.databind.node.MissingNode.getInstance();
	}

	private static JsonNode byName(JsonNode list, String name) {
		return find(list, "name", name);
	}

	private static List<String> packageIds(JsonNode file) {
		List<String> ids = new ArrayList<>();
		file.path("packages").forEach((element) -> ids.add(element.path("packageId").asString()));
		return ids;
	}

	private UUID idOf(String table, String name) {
		return this.jdbc.queryForObject("SELECT id FROM " + table + " WHERE name = ?", UUID.class, name);
	}

	private int exportEvents() {
		return this.jdbc.queryForObject("SELECT count(*) FROM audit.events WHERE event_type = 'metamodel.exported'",
				Integer.class);
	}

	private JsonNode lastExport() {
		String json = this.jdbc.queryForObject("""
				SELECT jsonb_build_object('category', event_category, 'target_type', target_type, 'details', details)::text
				FROM audit.events WHERE event_type = 'metamodel.exported' ORDER BY id DESC LIMIT 1""", String.class);
		return JsonMapper.shared().readTree(json);
	}

	private UUID metatype(String name, boolean connection, UUID config, String scope, UUID base) {
		UUID id = UUID.randomUUID();
		this.jdbc.update("""
				INSERT INTO metatypes (id, config_id, name, scope, is_connection, base_metatype_id)
				VALUES (?, ?, ?, ?, ?, ?)""", id, config, name, scope, connection, base);
		return id;
	}

	private UUID property(String name, String type, String scope) {
		return property(name, type, scope, null);
	}

	private UUID property(String name, String type, String scope, UUID referenced) {
		UUID id = UUID.randomUUID();
		this.jdbc.update("""
				INSERT INTO property_definitions (id, name, sql_column_name, data_type, scope, ref_metatype_id)
				VALUES (?, ?, ?, ?, ?, ?)""", id, name, "p_" + id.toString().replace("-", "").substring(0, 20), type,
				scope, referenced);
		return id;
	}

	private void enumValue(UUID property, String value, int order) {
		this.jdbc.update("INSERT INTO property_enum_values (property_def_id, value, sort_order) VALUES (?, ?, ?)",
				property, value, order);
	}

	private UUID mapping(UUID type, UUID property, String necessity, LocalDate validFrom, String scope) {
		UUID id = UUID.randomUUID();
		this.jdbc.update("""
				INSERT INTO metatype_property_mappings (id, metatype_id, property_def_id, necessity, valid_from, scope)
				VALUES (?, ?, ?, ?, ?, ?)""", id, type, property, necessity, validFrom, scope);
		return id;
	}

	private UUID layer(String name, int order) {
		UUID id = UUID.randomUUID();
		this.jdbc.update("INSERT INTO architecture_layers (id, name, sort_order) VALUES (?, ?, ?)", id, name, order);
		return id;
	}

	private UUID viewpoint(String name) {
		UUID id = UUID.randomUUID();
		this.jdbc.update("INSERT INTO viewpoints (id, name, created_by) VALUES (?, ?, ?)", id, name, this.person);
		return id;
	}

	private UUID collection(String name, String locale, boolean archived) {
		UUID id = UUID.randomUUID();
		this.jdbc.update("""
				INSERT INTO document_collections (id, name, base_locale, archived_at, archived_by)
				VALUES (?, ?, ?, ?, ?)""", id, name, locale, archived ? java.sql.Timestamp.from(java.time.Instant.now()) : null,
				archived ? this.person : null);
		return id;
	}

	private UUID chapter(UUID collection, String chapterId, String title, String prompt, int position) {
		UUID id = UUID.randomUUID();
		this.jdbc.update("""
				INSERT INTO document_chapter_templates (id, collection_id, chapter_id, title, prompt, position)
				VALUES (?, ?, ?, ?, ?, ?)""", id, collection, chapterId, title, prompt, position);
		return id;
	}

	private void label(String entityType, UUID id, String locale, String field, String value) {
		this.jdbc.update("""
				INSERT INTO i18n_entries (entity_type, entity_id, locale, field, value, scope)
				VALUES (?, ?, ?, ?, ?, 'organization')
				ON CONFLICT (entity_type, entity_id, locale, field, scope) DO UPDATE SET value = EXCLUDED.value""",
				entityType, id, locale, field, value);
	}

	private UUID extensionConfig() {
		UUID solution = UUID.randomUUID();
		this.jdbc.update("INSERT INTO solutions (id, name, owner_id, created_by) VALUES (?, ?, ?, ?)", solution,
				"Extension " + solution, this.person, this.person);
		UUID config = UUID.randomUUID();
		this.jdbc.update("""
				INSERT INTO metamodel_configurations (id, scope, parent_id, solution_id, name)
				VALUES (?, 'solution', ?, ?, ?)""", config, INSTANCE, solution, "Extension " + config);
		return config;
	}

	private static String tempDirectory() {
		try {
			return Files.createTempDirectory("oea-metamodel-export").toString();
		}
		catch (IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
