package io.oea.app.metamodel;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Spec metamodel/viewpoint-exchange, requirements "Types of the file are found in the instance" and, for the preview,
 * "Conflict with an existing viewpoint", and task 2.3 of us-079-viewpoint-exchange: the matching of the types, the
 * viewpoint the file conflicts with, the proposed name, and that the preview stores nothing and audits nothing.
 */
class ViewpointFilePreviewTests extends ViewpointFileBase {

	private UUID zoneA;

	private UUID zoneB;

	private UUID flow;

	private String suffix;

	private UUID own;

	private String ownName;

	/** An own viewpoint with two element types, a connection type, a mapping and a size. */
	private void fixture() {
		this.suffix = unique();
		this.zoneA = type("Zone A " + this.suffix, false);
		this.zoneB = type("Zone B " + this.suffix, false);
		this.flow = type("Flow " + this.suffix, true);
		this.ownName = "Cloud Security View " + this.suffix;
		this.own = vp(this.ownName, List.of(this.zoneA, this.zoneB), List.of(this.flow));
		mapped(this.own, this.zoneA, "generic:Box");
		sized(this.own, this.zoneA, 120, 60);
	}

	/** The file of the own viewpoint as another instance would have written it. */
	private ObjectNode file() {
		return tree(exportedVp(this.own, "json"));
	}

	private JsonNode preview(ObjectNode file) {
		return json(previewVp(json(file)));
	}

	private static JsonNode type(JsonNode preview, String name) {
		for (JsonNode type : preview.path("types")) {
			if (name.equals(type.path("name").asString())) {
				return type;
			}
		}
		return tools.jackson.databind.node.MissingNode.getInstance();
	}

	/** The file of another instance: the viewpoint has another ID and the own types other IDs. */
	private ObjectNode foreign() {
		String text = new String(json(file()), java.nio.charset.StandardCharsets.UTF_8);
		for (UUID id : List.of(this.own, this.zoneA, this.zoneB, this.flow)) {
			text = text.replace(id.toString(), UUID.randomUUID().toString());
		}
		return tree(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
	}

	// ── Types of the file are found in the instance ───────────────────────────

	@Test
	void whenAllTypesExistNoTypeIsMissingAndTheFileCanBeImported() {
		fixture();

		JsonNode preview = preview(file());

		assertThat(preview.path("importable").asBoolean()).isTrue();
		assertThat(preview.path("types")).hasSize(3).allSatisfy((type) -> {
			assertThat(type.path("match").path("missing").asBoolean()).isFalse();
			assertThat(type.path("match").path("byName").asBoolean()).isFalse();
			assertThat(type.path("match").path("id").asString()).isEqualTo(type.path("id").asString());
		});
		assertThat(preview.path("sourceInstance").asString()).isEqualTo("acme-corp");
		JsonNode viewpoint = preview.path("viewpoint");
		assertThat(viewpoint.path("name").asString()).isEqualTo(this.ownName);
		assertThat(viewpoint.path("metatypeCount").asInt()).isEqualTo(2);
		assertThat(viewpoint.path("connectionTypeCount").asInt()).isEqualTo(1);
		assertThat(viewpoint.path("mappingCount").asInt()).isEqualTo(1);
		assertThat(viewpoint.path("sizeCount").asInt()).isEqualTo(1);
		assertThat(viewpoint.path("scope").asString()).isEqualTo("organization");
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "Zone A|Zone A", "Zone A|  zone a  ", "Zone A|ZONE A" })
	void anOwnTypeOfAnotherIdIsFoundByTheStrippedNameRegardlessOfCase(String name, String nameInFile) {
		fixture();
		ObjectNode file = foreign();
		for (JsonNode type : file.path("metatypes")) {
			if (type.path("name").asString().equals("Zone A " + this.suffix)) {
				((ObjectNode) type).put("name", nameInFile + " " + this.suffix);
			}
		}

		JsonNode preview = preview(file);

		JsonNode zone = type(preview, nameInFile + " " + this.suffix);
		assertThat(zone.path("match").path("missing").asBoolean()).isFalse();
		assertThat(zone.path("match").path("byName").asBoolean()).isTrue();
		assertThat(zone.path("match").path("id").asString()).isEqualTo(this.zoneA.toString());
		assertThat(zone.path("match").path("name").asString()).isEqualTo("Zone A " + this.suffix);
		assertThat(preview.path("importable").asBoolean()).isTrue();
	}

	@Test
	void theIdIsMatchedBeforeTheName() {
		fixture();
		ObjectNode file = file();
		// the type of the ID of "Zone A" carries the name of "Zone B"
		for (JsonNode type : file.path("metatypes")) {
			if (type.path("id").asString().equals(this.zoneA.toString())) {
				((ObjectNode) type).put("name", "Zone B " + this.suffix);
			}
		}

		JsonNode preview = preview(file);

		JsonNode matched = null;
		for (JsonNode type : preview.path("types")) {
			if (type.path("id").asString().equals(this.zoneA.toString())) {
				matched = type;
			}
		}
		assertThat(matched).isNotNull();
		assertThat(matched.path("match").path("id").asString()).isEqualTo(this.zoneA.toString());
		assertThat(matched.path("match").path("byName").asBoolean()).isFalse();
	}

	@Test
	void missingTypesAreNamedWithTheirPackages() {
		fixture();
		ObjectNode file = foreign();
		ArrayNode types = (ArrayNode) file.get("metatypes");
		ObjectNode zone = (ObjectNode) types.get(0);
		zone.put("name", "Security Zone " + this.suffix).put("scope", "organization");
		ObjectNode task = (ObjectNode) types.get(1);
		task.put("name", "Unheard Task").put("scope", "imported").put("packageId", "oea-other-package");
		((ArrayNode) file.get("packages")).addObject().put("packageId", "oea-other-package").put("version", "2.1")
			.put("publisher", "Other Publisher");

		JsonNode preview = preview(file);

		assertThat(preview.path("importable").asBoolean()).isFalse();
		List<JsonNode> missing = new java.util.ArrayList<>();
		preview.path("types").forEach((type) -> {
			if (type.path("match").path("missing").asBoolean()) {
				missing.add(type);
			}
		});
		assertThat(missing).extracting((type) -> type.path("name").asString())
			.contains("Security Zone " + this.suffix, "Unheard Task");
		JsonNode userTask = type(preview, "Unheard Task");
		assertThat(userTask.path("scope").asString()).isEqualTo("imported");
		assertThat(userTask.path("packageId").asString()).isEqualTo("oea-other-package");
		assertThat(userTask.path("packageVersion").asString()).isEqualTo("2.1");
		assertThat(userTask.path("match").path("id").isNull()).isTrue();
	}

	@ParameterizedTest
	@CsvSource({ "false", "true" })
	void twoTypesOfTheFileDoNotBecomeOneTypeOfTheInstance(boolean nameFirst) {
		fixture();
		ObjectNode file = file();
		ArrayNode types = (ArrayNode) file.get("metatypes");
		// "Zone A" with its own ID, and "zone a " with another ID and the same name
		ObjectNode other = types.addObject();
		other.put("id", UUID.randomUUID().toString()).put("name", " zone a " + this.suffix).put("isConnection", false)
			.put("scope", "organization");
		((ArrayNode) file.path("viewpoint").get("metatypeIds")).add(other.path("id").asString());
		if (nameFirst) {
			// the order of the lists does not decide: the ID is matched first
			ArrayNode ids = (ArrayNode) file.path("viewpoint").get("metatypeIds");
			ArrayNode reversed = ids.arrayNode();
			for (int i = ids.size() - 1; i >= 0; i--) {
				reversed.add(ids.get(i));
			}
			((ObjectNode) file.get("viewpoint")).set("metatypeIds", reversed);
		}

		JsonNode preview = preview(file);

		JsonNode byId = null;
		JsonNode byName = null;
		for (JsonNode type : preview.path("types")) {
			if (type.path("id").asString().equals(this.zoneA.toString())) {
				byId = type;
			}
			if (type.path("id").asString().equals(other.path("id").asString())) {
				byName = type;
			}
		}
		assertThat(byId.path("match").path("missing").asBoolean()).isFalse();
		assertThat(byId.path("match").path("id").asString()).isEqualTo(this.zoneA.toString());
		assertThat(byName.path("match").path("missing").asBoolean()).isTrue();
		assertThat(preview.path("importable").asBoolean()).isFalse();
	}

	@Test
	void aConnectionTypeIsNotFoundByTheNameOfAnEntityType() {
		fixture();
		UUID entityFlow = type("Entity Flow " + this.suffix, false);
		ObjectNode file = foreign();
		for (JsonNode type : file.path("metatypes")) {
			if (type.path("isConnection").asBoolean()) {
				((ObjectNode) type).put("name", "Entity Flow " + this.suffix);
			}
		}

		JsonNode preview = preview(file);

		JsonNode flowType = type(preview, "Entity Flow " + this.suffix);
		assertThat(flowType.path("isConnection").asBoolean()).isTrue();
		assertThat(flowType.path("match").path("missing").asBoolean()).isTrue();
		assertThat(entityFlow).isNotNull();
	}

	@Test
	void aTypeOfASolutionExtensionIsMissing() {
		fixture();
		UUID solution = UUID.randomUUID();
		this.jdbc.update("INSERT INTO solutions (id, name, owner_id, created_by) VALUES (?, ?, ?, ?)", solution,
				"Extension " + solution, this.person, this.person);
		UUID config = UUID.randomUUID();
		this.jdbc.update("""
				INSERT INTO metamodel_configurations (id, scope, parent_id, solution_id, name)
				VALUES (?, 'solution', ?, ?, ?)""", config, INSTANCE, solution, "Extension " + config);
		this.jdbc.update("INSERT INTO metatypes (id, config_id, name, scope, is_connection) VALUES (?, ?, ?, 'organization', false)",
				UUID.randomUUID(), config, "Extension Zone " + this.suffix);
		ObjectNode file = foreign();
		for (JsonNode type : file.path("metatypes")) {
			if (!type.path("isConnection").asBoolean()) {
				((ObjectNode) type).put("name", "Extension Zone " + this.suffix);
				break;
			}
		}

		JsonNode preview = preview(file);

		assertThat(type(preview, "Extension Zone " + this.suffix).path("match").path("missing").asBoolean()).isTrue();
	}

	@Test
	void aViewpointWithoutAnElementTypeIsNotImportable() {
		fixture();
		ObjectNode file = file();
		((ObjectNode) file.get("viewpoint")).set("metatypeIds", file.arrayNode());
		((ObjectNode) file.get("viewpoint")).set("mappings", file.arrayNode());
		((ObjectNode) file.get("viewpoint")).set("sizes", file.arrayNode());

		JsonNode preview = preview(file);

		assertThat(preview.path("importable").asBoolean()).isFalse();
		assertThat(preview.path("message").asString()).contains("at least one metatype");
	}

	// ── Conflict with an existing viewpoint ───────────────────────────────────

	@Test
	void theOwnViewpointWithTheIdIsNamedWithItsFieldsAndDiagrams() {
		fixture();
		ObjectNode file = file();
		((ObjectNode) file.get("viewpoint")).put("description", "From the file");

		JsonNode preview = preview(file);

		JsonNode existing = preview.path("existing");
		assertThat(existing.path("id").asString()).isEqualTo(this.own.toString());
		assertThat(existing.path("name").asString()).isEqualTo(this.ownName);
		assertThat(existing.path("version").asInt()).isEqualTo(version(this.own));
		assertThat(existing.path("overwritable").asBoolean()).isTrue();
		assertThat(existing.path("reason").isNull()).isTrue();
		assertThat(existing.path("changedFields")).extracting(JsonNode::asString).containsExactly("description");
		assertThat(existing.path("diagramCount").asInt()).isZero();
		assertThat(existing.path("packageId").isNull()).isTrue();
		assertThat(preview.path("suggestedName").asString()).isEqualTo(this.ownName + " (2)");
	}

	@Test
	void anIdenticalViewpointHasNoChangedField() {
		fixture();

		JsonNode existing = preview(file()).path("existing");

		assertThat(existing.path("overwritable").asBoolean()).isTrue();
		assertThat(existing.path("changedFields")).isEmpty();
	}

	@Test
	void aNewViewpointHasNoExistingOneAndNoProposedName() {
		fixture();
		ObjectNode file = foreign();
		((ObjectNode) file.get("viewpoint")).put("name", "Brand New " + this.suffix);

		JsonNode preview = preview(file);

		assertThat(preview.path("existing").isNull()).isTrue();
		assertThat(preview.path("suggestedName").isNull()).isTrue();
		assertThat(preview.path("importable").asBoolean()).isTrue();
	}

	@Test
	void theNameIsComparedStrippedAndRegardlessOfCase() {
		fixture();
		ObjectNode file = foreign();
		((ObjectNode) file.get("viewpoint")).put("name", "  " + this.ownName.toUpperCase() + " ");

		JsonNode preview = preview(file);

		assertThat(preview.path("existing").path("id").asString()).isEqualTo(this.own.toString());
		assertThat(preview.path("existing").path("name").asString()).isEqualTo(this.ownName);
		assertThat(preview.path("suggestedName").asString()).endsWith("(2)");
	}

	@Test
	void theProposedNameSkipsTakenOnes() {
		fixture();
		viewpoint(this.ownName + " (2)");

		JsonNode preview = preview(file());

		assertThat(preview.path("suggestedName").asString()).isEqualTo(this.ownName + " (3)");
	}

	/** a name of the given length is cut so that the proposal has at most 255 characters: 251 still fits whole */
	@ParameterizedTest
	@CsvSource({ "251,251", "252,251", "255,251" })
	void theProposedNameHasAtMost255Characters(int length, int kept) {
		fixture();
		String name = "n".repeat(length - 8) + this.suffix;
		viewpoint(name);
		UUID element = type("Long Zone " + unique(), false);
		UUID source = vp("Source of the long name " + unique(), List.of(element), List.of());
		ObjectNode file = file2(source, name);

		JsonNode preview = preview(file);

		String proposed = preview.path("suggestedName").asString();
		assertThat(proposed).hasSizeLessThanOrEqualTo(255).endsWith(" (2)");
		assertThat(proposed.length()).isEqualTo(Math.min(length, kept) + 4);
		assertThat(viewpointCount(proposed)).isZero();
	}

	private ObjectNode file2(UUID source, String name) {
		ObjectNode file = tree(exportedVp(source, "json"));
		((ObjectNode) file.get("viewpoint")).put("name", name);
		return file;
	}

	@Test
	void aProposalForANameOf255CharactersIsFreeAndHasAtMost255Characters() {
		String name = "m".repeat(247) + unique();
		assertThat(name).hasSize(255);
		viewpoint(name);
		UUID source = vp("Source " + unique(), List.of(type("Z " + unique(), false)), List.of());

		JsonNode preview = preview(file2(source, name));

		assertThat(preview.path("suggestedName").asString()).hasSize(255).endsWith(" (2)");
		assertThat(viewpointCount(preview.path("suggestedName").asString())).isZero();
	}

	@Test
	void aViewpointOfAPackageIsNeverOverwritable() {
		fixture();
		String packageName = packageViewpointName();
		ObjectNode file = foreign();
		((ObjectNode) file.get("viewpoint")).put("name", packageName);

		JsonNode preview = preview(file);

		JsonNode existing = preview.path("existing");
		assertThat(existing.path("id").asString()).isEqualTo(packageViewpoint().toString());
		assertThat(existing.path("overwritable").asBoolean()).isFalse();
		assertThat(existing.path("reason").asString()).isEqualTo("read-only");
		assertThat(existing.path("packageId").asString()).isNotBlank();
		assertThat(preview.path("suggestedName").asString()).isEqualTo(packageName + " (2)");
	}

	@Test
	void anIdHeldByAPackageViewpointAloneIsNoConflict() {
		fixture();
		ObjectNode file = foreign();
		((ObjectNode) file.get("viewpoint")).put("id", packageViewpoint().toString()).put("name", "Fresh " + this.suffix);

		JsonNode preview = preview(file);

		assertThat(preview.path("existing").isNull()).isTrue();
		assertThat(preview.path("suggestedName").isNull()).isTrue();
		assertThat(preview.path("importable").asBoolean()).isTrue();
	}

	@Test
	void aNameHeldByAThirdViewpointBlocksOverwriting() {
		fixture();
		String holderName = "Holder " + this.suffix;
		viewpoint(holderName);
		ObjectNode file = file();
		((ObjectNode) file.get("viewpoint")).put("name", holderName);

		JsonNode preview = preview(file);

		JsonNode existing = preview.path("existing");
		assertThat(existing.path("id").asString()).isEqualTo(this.own.toString());
		assertThat(existing.path("overwritable").asBoolean()).isFalse();
		assertThat(existing.path("reason").asString()).isEqualTo("name-taken");
		assertThat(existing.path("message").asString()).contains(holderName);
		assertThat(preview.path("suggestedName").asString()).isEqualTo(holderName + " (2)");
	}

	@Test
	void aMappingThatNoLongerFitsBlocksOverwriting() {
		fixture();
		UUID node = type("Node " + this.suffix, false);
		this.jdbc.update("UPDATE viewpoints SET notation = 'archimate3' WHERE id = ?", this.own);
		this.jdbc.update("DELETE FROM viewpoint_mappings WHERE viewpoint_id = ?", this.own);
		this.jdbc.update("INSERT INTO viewpoint_metatypes (viewpoint_id, metatype_id) VALUES (?, ?)", this.own, node);
		mapped(this.own, node, "archimate:Node");
		// the file leaves out the type "Node" and has the notation bpmn2
		ObjectNode file = file();
		this.jdbc.update("UPDATE viewpoints SET notation = 'archimate3' WHERE id = ?", this.own);
		((ObjectNode) file.get("viewpoint")).put("notation", "bpmn2");
		ArrayNode ids = (ArrayNode) file.path("viewpoint").get("metatypeIds");
		ArrayNode kept = ids.arrayNode();
		ids.forEach((id) -> {
			if (!id.asString().equals(node.toString())) {
				kept.add(id);
			}
		});
		((ObjectNode) file.get("viewpoint")).set("metatypeIds", kept);
		((ObjectNode) file.get("viewpoint")).set("mappings", file.arrayNode());

		JsonNode preview = preview(file);

		JsonNode existing = preview.path("existing");
		assertThat(existing.path("overwritable").asBoolean()).isFalse();
		assertThat(existing.path("reason").asString()).isEqualTo("invalid");
		assertThat(existing.path("message").asString()).contains("mapping");
	}

	@Test
	void theTypesAnOverwriteKeepsAreNotAChange() {
		fixture();
		UUID extra = type("Network Zone " + this.suffix, false);
		this.jdbc.update("INSERT INTO viewpoint_metatypes (viewpoint_id, metatype_id) VALUES (?, ?)", this.own, extra);
		ObjectNode file = file();
		ArrayNode ids = (ArrayNode) file.path("viewpoint").get("metatypeIds");
		ArrayNode kept = ids.arrayNode();
		ids.forEach((id) -> {
			if (!id.asString().equals(extra.toString())) {
				kept.add(id);
			}
		});
		((ObjectNode) file.get("viewpoint")).set("metatypeIds", kept);

		JsonNode existing = preview(file).path("existing");

		assertThat(existing.path("overwritable").asBoolean()).isTrue();
		assertThat(existing.path("changedFields")).isEmpty();
	}

	// ── permission and no effect ──────────────────────────────────────────────

	@Test
	void aPersonWithoutViewpointManageGets403() {
		fixture();
		byte[] file = json(file());

		for (var session : List.of(this.viewer, this.noRole)) {
			MvcTestResult result = previewVp(session, file);

			assertThat(result.getResponse().getStatus()).isEqualTo(403);
		}
	}

	@Test
	void thePreviewStoresNothingAndAuditsNothing() {
		fixture();
		ObjectNode file = foreign();
		((ObjectNode) file.get("viewpoint")).put("name", "Unchanged World " + this.suffix);
		byte[] same = json(file());
		int viewpoints = this.jdbc.queryForObject("SELECT count(*) FROM viewpoints", Integer.class);
		int links = this.jdbc.queryForObject("SELECT count(*) FROM viewpoint_metatypes", Integer.class);
		int events = this.jdbc.queryForObject("SELECT count(*) FROM audit.events", Integer.class);
		long last = this.jdbc.queryForObject("SELECT max(id) FROM audit.events", Long.class);
		int version = version(this.own);

		MvcTestResult first = previewVp(json(file));
		MvcTestResult second = previewVp(same);

		assertThat(first.getResponse().getStatus()).isEqualTo(200);
		assertThat(second.getResponse().getStatus()).isEqualTo(200);
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM viewpoints", Integer.class)).isEqualTo(viewpoints);
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM viewpoint_metatypes", Integer.class)).isEqualTo(links);
		assertThat(this.jdbc.queryForList("SELECT event_type FROM audit.events WHERE id > ?", String.class, last))
			.isEmpty();
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM audit.events", Integer.class)).isEqualTo(events);
		assertThat(version(this.own)).isEqualTo(version);
	}

}
