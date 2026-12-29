package io.oea.app.metamodel;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Spec metamodel/metamodel-file-import, requirement "Own content stays editable and is never deleted", for the three
 * model assignments (design D5): a part the file names is set, a part it leaves out keeps the value of the instance, and
 * the import is audited as a change of the model with the batch ID of the file.
 */
class MetamodelFileModelTests extends MetamodelFileImportBase {

	private ObjectNode tree() {
		return (ObjectNode) JsonMapper.shared().readTree(exported("json", "organization"));
	}

	private static byte[] bytes(JsonNode tree) {
		return JsonMapper.shared().writeValueAsBytes(tree);
	}

	private String text(String sql) {
		return this.jdbc.queryForObject(sql, String.class);
	}

	@Test
	void aPartOfTheOrganizationModelThatTheFileNamesIsSetAndALeftOutPartKeepsItsValue() {
		ObjectNode file = tree();
		String unit = text("SELECT org_unit_metatype_id::text FROM organization_model");
		String role = text("SELECT role_metatype_id::text FROM organization_model");
		assertThat(unit).isNotNull();
		// the instance lacks the unit; the file names it and leaves the role out
		this.jdbc.update("UPDATE organization_model SET org_unit_metatype_id = NULL, version = version + 1");
		((ObjectNode) file.get("organizationModel")).remove("role");
		JsonNode preview = json(preview("file.json", bytes(file)));
		JsonNode entry = entry(preview, "organizationModel");
		assertThat(entry.path("status").asString()).isEqualTo("changed");
		assertThat(entry.path("changedFields").toString()).contains("orgUnit");

		MvcTestResult result = importFile("file.json", bytes(file), preview.path("fingerprint").asString(),
				List.of("organizationModel"));

		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(200);
		assertThat(text("SELECT org_unit_metatype_id::text FROM organization_model")).isEqualTo(unit);
		assertThat(text("SELECT role_metatype_id::text FROM organization_model")).isEqualTo(role);
		String batch = json(result).path("batchId").asString();
		assertThat(this.jdbc.queryForObject(
				"SELECT count(*) FROM audit.events WHERE details ->> 'batchId' = ? AND event_type LIKE '%model%'",
				Integer.class, batch)).isPositive();
	}

	@Test
	void anUnchangedModelIsUnchangedAndCannotBeChosen() {
		ObjectNode file = tree();

		JsonNode preview = json(preview("file.json", bytes(file)));

		for (String kind : List.of("organizationModel", "lineageModel", "continuumModel")) {
			JsonNode entry = entry(preview, kind);
			assertThat(entry.path("status").asString()).as(kind).isEqualTo("unchanged");
			assertThat(importFile("file.json", bytes(file), preview.path("fingerprint").asString(), List.of(kind))
				.getResponse().getStatus()).as(kind).isEqualTo(422);
		}
	}

	@Test
	void aPartOfTheLineageModelThatTheFileNamesIsSet() {
		ObjectNode file = tree();
		String object = text("SELECT data_object_metatype_id::text FROM lineage_model");
		assertThat(object).isNotNull();
		this.jdbc.update("UPDATE lineage_model SET data_object_metatype_id = NULL, version = version + 1");

		MvcTestResult result = importAll("file.json", bytes(file));

		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(200);
		assertThat(text("SELECT data_object_metatype_id::text FROM lineage_model")).isEqualTo(object);
	}

	@Test
	void aPartThatNamesATypeNotInTheInstanceOrTheFileIsNotImportable() {
		ObjectNode file = tree();
		((ObjectNode) file.get("organizationModel")).put("orgUnit", UUID.randomUUID().toString());

		JsonNode entry = entry(json(preview("file.json", bytes(file))), "organizationModel");

		assertThat(entry.path("status").asString()).isEqualTo("blocked");
		assertThat(entry.path("reason").asString()).isEqualTo("missing-reference");
	}

	@Test
	void aMetatypeOfTheModelIsRequiredByTheModelEntry() {
		String suffix = unique();
		ObjectNode file = tree();
		UUID unit = UUID.randomUUID();
		ObjectNode type = ((ArrayNode) file.get("metatypes")).addObject();
		type.put("id", unit.toString()).put("name", "New Unit " + suffix).put("isConnection", false)
			.put("isComposition", false).put("mentionableBeforeGoLive", false).put("sortOrder", 0)
			.put("scope", "organization");
		type.putArray("connectionConstraints");
		type.putArray("propertyMappings");
		((ObjectNode) file.get("organizationModel")).put("orgUnit", unit.toString());

		JsonNode entry = entry(json(preview("file.json", bytes(file))), "organizationModel");

		assertThat(entry.path("requires")).extracting(JsonNode::asString).contains("metatype:" + unit);
	}

	/** The rule of the screen: the unit is an element metatype. The rejection names the entry and is audited. */
	@Test
	void aModelPartThatViolatesARuleRejectsTheImportAndIsAudited() {
		UUID connection = metatype("No Unit " + unique(), true, null);
		ObjectNode file = tree();
		((ObjectNode) file.get("organizationModel")).put("orgUnit", connection.toString());
		byte[] bytes = bytes(file);
		int before = rejections();

		MvcTestResult result = importFile("file.json", bytes,
				json(preview("file.json", bytes)).path("fingerprint").asString(), List.of("organizationModel"));

		assertThat(result.getResponse().getStatus()).isEqualTo(422);
		assertThat(content(result)).contains("INVALID_ENTRY").contains("organizationModel");
		assertThat(rejections()).isEqualTo(before + 1);
		this.jdbc.update("DELETE FROM metatypes WHERE id = ?", connection);
	}

	private int rejections() {
		return this.jdbc.queryForObject("SELECT count(*) FROM audit.events WHERE event_type = "
				+ "'metamodel.file-rejected' AND details->>'reason' = 'invalid-entry'", Integer.class);
	}

}
