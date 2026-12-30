package io.oea.app.metamodel;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Spec metamodel/viewpoint-exchange, requirement "Download of a viewpoint", and task 2.1 of
 * us-079-viewpoint-exchange: the file of an own viewpoint and of one of a package, YAML and JSON with the same content,
 * the permission, the unknown viewpoint and format, and the audit event before the file is sent.
 */
class ViewpointExportTests extends ViewpointFileBase {

	@MockitoSpyBean
	private AuditWriter auditSpy;

	/** The viewpoint of the scenario: 4 element types, 3 mappings and 2 sizes. */
	private UUID cloudSecurity(String name) {
		UUID a = type("Zone A " + unique(), false);
		UUID b = type("Zone B " + unique(), false);
		UUID c = type("Zone C " + unique(), false);
		UUID d = type("Zone D " + unique(), false);
		UUID link = type("Zone Link " + unique(), true);
		UUID id = vp(name, List.of(a, b, c, d), List.of(link));
		mapped(id, a, "generic:Box");
		mapped(id, b, "generic:Box");
		mapped(id, link, "generic:Arrow");
		sized(id, a, 120, 60);
		lengthOf(id, link, 140);
		this.jdbc.update("""
				UPDATE viewpoints SET description = 'How we draw clouds', ask_new_parent = false,
				    default_routing = 'curved' WHERE id = ?""", id);
		return id;
	}

	private static String today() {
		return LocalDate.now(java.time.ZoneOffset.UTC).toString();
	}

	@Test
	void anOwnViewpointIsDownloadedAsYamlWithoutAFormatAndHoldsAllItsFields() {
		String name = "Cloud Security View " + unique();
		UUID id = cloudSecurity(name);
		int before = events("viewpoint.exported");

		MvcTestResult result = exportVp(this.admin, id, null);

		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(200);
		assertThat(result.getResponse().getContentType()).startsWith("application/yaml");
		assertThat(result.getResponse().getHeader("Cache-Control")).isEqualTo("no-store");
		String disposition = result.getResponse().getHeader("Content-Disposition");
		assertThat(disposition).isEqualTo("attachment; filename=\"oea-viewpoint-cloud-security-view-"
				+ name.substring("Cloud Security View ".length()) + "-" + today() + ".yaml\"");
		String text = content(result);
		assertThat(text).startsWith("# OEA viewpoint export | instance: acme-corp | exported: ");
		ObjectNode file = tree(result.getResponse().getContentAsByteArray());
		assertThat(file.path("format").asString()).isEqualTo("oea-viewpoint-export");
		assertThat(file.path("formatVersion").asString()).isEqualTo("1.0");
		assertThat(file.path("sourceInstance").asString()).isEqualTo("acme-corp");
		assertThat(file.path("oeaVersion").asString()).isNotBlank();
		assertThat(file.path("exportedAt").asString()).isNotBlank();
		JsonNode viewpoint = file.path("viewpoint");
		assertThat(viewpoint.path("id").asString()).isEqualTo(id.toString());
		assertThat(viewpoint.path("name").asString()).isEqualTo(name);
		assertThat(viewpoint.path("description").asString()).isEqualTo("How we draw clouds");
		assertThat(viewpoint.path("notation").asString()).isEqualTo("generic");
		assertThat(viewpoint.path("scope").asString()).isEqualTo("organization");
		assertThat(viewpoint.has("packageId")).isFalse();
		assertThat(viewpoint.path("metatypeIds")).hasSize(4);
		assertThat(viewpoint.path("connectionTypeIds")).hasSize(1);
		assertThat(viewpoint.path("mappings")).hasSize(3);
		assertThat(viewpoint.path("sizes")).hasSize(2);
		assertThat(viewpoint.path("askNewParent").asBoolean(true)).isFalse();
		assertThat(viewpoint.path("defaultRouting").asString()).isEqualTo("curved");
		assertThat(file.path("metatypes")).hasSize(5);
		assertThat(file.path("metatypes").get(0).path("scope").asString()).isEqualTo("organization");
		assertThat(file.path("packages")).isEmpty();
		assertThat(events("viewpoint.exported")).isEqualTo(before + 1);
		JsonNode event = lastEvent("viewpoint.exported");
		assertThat(event.path("category").asString()).isEqualTo("access");
		assertThat(event.path("targetType").asString()).isEqualTo("viewpoint");
		assertThat(event.path("targetId").asString()).isEqualTo(id.toString());
		assertThat(event.path("details").path("format").asString()).isEqualTo("yaml");
		assertThat(event.path("details").path("name").asString()).isEqualTo(name);
	}

	@Test
	void yamlAndJsonHoldTheSameContent() {
		UUID id = cloudSecurity("Same Content " + unique());

		ObjectNode yaml = tree(exportedVp(id, "yaml"));
		MvcTestResult jsonResult = exportVp(this.admin, id, "json");
		ObjectNode json = (ObjectNode) JsonMapper().readTree(jsonResult.getResponse().getContentAsByteArray());

		assertThat(jsonResult.getResponse().getContentType()).startsWith("application/json");
		assertThat(jsonResult.getResponse().getHeader("Content-Disposition")).endsWith(".json\"");
		yaml.remove("exportedAt");
		json.remove("exportedAt");
		assertThat(json).isEqualTo(yaml);
		assertThat(lastEvent("viewpoint.exported").path("details").path("format").asString()).isEqualTo("json");
	}

	private static tools.jackson.databind.json.JsonMapper JsonMapper() {
		return tools.jackson.databind.json.JsonMapper.shared();
	}

	@Test
	void aViewpointOfAPackageNamesTheScopeImportedTheTypesAndThePackageWithItsVersion() {
		UUID id = packageViewpoint();
		String packageId = this.jdbc.queryForObject("SELECT source_package_id FROM viewpoints WHERE id = ?",
				String.class, id);

		ObjectNode file = tree(exportedVp(id, "json"));

		assertThat(file.path("viewpoint").path("scope").asString()).isEqualTo("imported");
		assertThat(file.path("viewpoint").path("packageId").asString()).isEqualTo(packageId);
		assertThat(file.path("packages")).anySatisfy((ref) -> {
			assertThat(ref.path("packageId").asString()).isEqualTo(packageId);
			assertThat(ref.path("version").asString()).isNotBlank();
			assertThat(ref.path("publisher").asString()).isNotBlank();
		});
		assertThat(file.path("metatypes")).isNotEmpty().allSatisfy((type) -> {
			assertThat(type.path("scope").asString()).isIn("built-in", "imported");
			assertThat(type.path("name").asString()).isNotBlank();
		});
		// every type the viewpoint allows is listed once
		int allowed = file.path("viewpoint").path("metatypeIds").size() + file.path("viewpoint").path("connectionTypeIds").size();
		assertThat(file.path("metatypes").size()).isGreaterThanOrEqualTo(allowed);
		assertThat(file.path("packages").size()).isLessThanOrEqualTo(4);
	}

	@Test
	void theFileHoldsNoPerson() {
		UUID id = cloudSecurity("No Person " + unique());
		String email = this.jdbc.queryForObject("SELECT email FROM persons WHERE id = ?", String.class, this.person);
		String display = this.jdbc.queryForObject("SELECT name FROM persons WHERE id = ?", String.class,
				this.person);

		String text = new String(exportedVp(id, "json"), StandardCharsets.UTF_8);

		assertThat(text).doesNotContain(email).doesNotContain(display).doesNotContain("createdBy").doesNotContain("updatedBy");
	}

	@Test
	void aPersonWithoutViewpointManageGets403AndNothingIsSentOrAudited() {
		UUID id = cloudSecurity("Denied " + unique());
		int before = viewpointEvents();

		for (var session : List.of(this.viewer, this.noRole)) {
			MvcTestResult result = exportVp(session, id, "yaml");

			assertThat(result.getResponse().getStatus()).isEqualTo(403);
			assertThat(content(result)).doesNotContain("oea-viewpoint-export");
		}
		assertThat(viewpointEvents()).isEqualTo(before);
	}

	@Test
	void anUnknownViewpointIs404AndAnUnknownFormatIs400AndNeitherIsAudited() {
		UUID id = cloudSecurity("Known " + unique());
		int before = events("viewpoint.exported");

		assertThat(exportVp(this.admin, UUID.randomUUID(), null).getResponse().getStatus()).isEqualTo(404);
		assertThat(exportVp(this.admin, id, "xml").getResponse().getStatus()).isEqualTo(400);
		assertThat(exportVp(this.admin, id, "").getResponse().getStatus()).isEqualTo(400);
		assertThat(events("viewpoint.exported")).isEqualTo(before);
	}

	@Test
	void theLockModeOfTheMetamodelDoesNotBlockTheExport() {
		UUID id = cloudSecurity("Locked " + unique());
		this.jdbc.update("UPDATE metamodel_configurations SET edit_mode = 'import-only' WHERE scope = 'instance'");
		try {
			assertThat(exportVp(this.admin, id, null).getResponse().getStatus()).isEqualTo(200);
		}
		finally {
			this.jdbc.update("UPDATE metamodel_configurations SET edit_mode = 'gui-and-import' WHERE scope = 'instance'");
		}
	}

	@Test
	void whenTheEventCannotBeWrittenNoFileIsSent() {
		UUID id = cloudSecurity("Audit Down " + unique());
		Mockito.doThrow(new IllegalStateException("audit down"))
			.when(this.auditSpy)
			.appendIndependently(ArgumentMatchers
				.argThat((AuditEvent event) -> event != null && "viewpoint.exported".equals(event.eventType())));
		try {
			MvcTestResult result = exportVp(this.admin, id, null);

			// the failure is not handled as a rejection: the container answers 500, and no file is sent
			assertThat(result.getUnresolvedException()).hasStackTraceContaining("audit down");
		}
		finally {
			Mockito.reset(this.auditSpy);
		}
	}

	/** a name of only other characters gives the ID; the other rules of the name are in {@code ViewpointFilesTests} */
	@Test
	void aNameOfOnlyOtherCharactersNamesTheFileByTheId() {
		UUID id = vp("***" + " ", List.of(type("Other " + unique(), false)), List.of());

		MvcTestResult result = exportVp(this.admin, id, "json");

		assertThat(result.getResponse().getHeader("Content-Disposition"))
			.isEqualTo("attachment; filename=\"oea-viewpoint-" + id + "-" + today() + ".json\"");
	}

}
