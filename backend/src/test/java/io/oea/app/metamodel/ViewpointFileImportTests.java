package io.oea.app.metamodel;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import io.oea.config.security.CsrfOriginFilter;
import io.oea.config.security.SessionCookie;
import io.oea.core.metamodel.ViewpointStore;
import io.oea.testsupport.auth.TestPrincipals;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Spec metamodel/viewpoint-exchange, requirements "Import as an own viewpoint", "Conflict with an existing viewpoint",
 * "Overwriting keeps what only the instance has" and "Audited exchange of viewpoints", and task 2.5 of
 * us-079-viewpoint-exchange: creating and overwriting, the names, the limits after the union, the choice of the
 * request, concurrent imports, the audit and that a rejection stores nothing.
 */
class ViewpointFileImportTests extends ViewpointFileBase {

	@MockitoSpyBean
	private AuditWriter auditSpy;

	@MockitoSpyBean
	private ViewpointStore storeSpy;

	private UUID zoneA;

	private UUID zoneB;

	private UUID flow;

	private String suffix;

	private UUID own;

	private String ownName;

	private void fixture() {
		this.suffix = unique();
		this.zoneA = type("Zone A " + this.suffix, false);
		this.zoneB = type("Zone B " + this.suffix, false);
		this.flow = type("Flow " + this.suffix, true);
		this.ownName = "Cloud Security View " + this.suffix;
		this.own = vp(this.ownName, List.of(this.zoneA, this.zoneB), List.of(this.flow));
		mapped(this.own, this.zoneA, "generic:Box");
		sized(this.own, this.zoneA, 120, 60);
		this.jdbc.update("UPDATE viewpoints SET description = 'Own description' WHERE id = ?", this.own);
	}

	private ObjectNode file() {
		return tree(exportedVp(this.own, "json"));
	}

	private static ObjectNode viewpoint(ObjectNode file) {
		return (ObjectNode) file.get("viewpoint");
	}

	private static JsonNode body(MvcTestResult result) {
		return JsonMapper.shared().readTree(result.getResponse().getContentAsByteArray());
	}

	/** Deletes the viewpoint, so that its file is the file of another instance. */
	private void forget(UUID viewpoint) {
		this.jdbc.update("DELETE FROM viewpoints WHERE id = ?", viewpoint);
	}

	private int count(String sql, Object... args) {
		return this.jdbc.queryForObject(sql, Integer.class, args);
	}

	private void assertRejected(MvcTestResult result, int status, String reason) {
		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(status);
		JsonNode event = lastEvent("viewpoint.import-rejected");
		assertThat(event.path("details").path("reason").asString()).isEqualTo(reason);
		assertThat(event.path("category").asString()).isEqualTo("change");
		assertThat(event.path("severity").asString()).isEqualTo("warning");
		assertThat(event.path("outcome").asString()).isEqualTo("failure");
	}

	// ── Import as an own viewpoint ────────────────────────────────────────────

	@Test
	void aRoundTripKeepsTheViewpointWithTheSameId() {
		fixture();
		byte[] exported = exportedVp(this.own, "yaml");
		forget(this.own);
		int created = events("viewpoint.created");

		MvcTestResult result = createVp(exported, null);

		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(201);
		assertThat(result.getResponse().getHeader("Location")).isEqualTo(VIEWPOINTS + "/" + this.own);
		assertThat(result.getResponse().getHeader("ETag")).isEqualTo("\"1\"");
		JsonNode stored = body(result);
		assertThat(stored.path("id").asString()).isEqualTo(this.own.toString());
		assertThat(stored.path("viewpointType").asString()).isEqualTo("user-defined");
		assertThat(stored.path("sourcePackage").isNull()).isTrue();
		assertThat(stored.path("version").asInt()).isOne();
		ObjectNode again = tree(exportedVp(this.own, "yaml"));
		ObjectNode before = tree(exported);
		again.remove("exportedAt");
		before.remove("exportedAt");
		assertThat(again).isEqualTo(before);
		JsonNode event = lastEvent("viewpoint.imported");
		assertThat(event.path("category").asString()).isEqualTo("change");
		assertThat(event.path("targetType").asString()).isEqualTo("viewpoint");
		assertThat(event.path("targetId").asString()).isEqualTo(this.own.toString());
		assertThat(event.path("details").path("action").asString()).isEqualTo("created");
		assertThat(event.path("details").path("name").asString()).isEqualTo(this.ownName);
		assertThat(event.path("details").path("notation").asString()).isEqualTo("generic");
		assertThat(event.path("details").path("fileName").asString()).isEqualTo("viewpoint.yaml");
		assertThat(event.path("details").path("sourceInstance").asString()).isEqualTo("acme-corp");
		assertThat(events("viewpoint.created")).isEqualTo(created);
	}

	@Test
	void aViewpointOfAPackageBecomesAnOwnEditableViewpointWithANewId() {
		fixture();
		UUID packaged = packageViewpoint();
		String packageName = packageViewpointName();
		int packageVersion = version(packaged);
		byte[] file = exportedVp(packaged, "json");
		String ownName = "Our Process View " + this.suffix;

		MvcTestResult result = createVp(file, ownName);

		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(201);
		JsonNode stored = body(result);
		UUID id = UUID.fromString(stored.path("id").asString());
		assertThat(id).isNotEqualTo(packaged);
		assertThat(stored.path("name").asString()).isEqualTo(ownName);
		assertThat(stored.path("viewpointType").asString()).isEqualTo("user-defined");
		assertThat(stored.path("sourcePackage").isNull()).isTrue();
		assertThat(stored.path("allowedMetatypes").size()).isEqualTo(tree(file).path("viewpoint").path("metatypeIds").size());
		// the viewpoint of the package is unchanged
		assertThat(version(packaged)).isEqualTo(packageVersion);
		assertThat(this.jdbc.queryForObject("SELECT name FROM viewpoints WHERE id = ?", String.class, packaged))
			.isEqualTo(packageName);
		assertThat(lastEvent("viewpoint.imported").path("details").path("package").asString())
			.isEqualTo(this.jdbc.queryForObject("SELECT source_package_id FROM viewpoints WHERE id = ?", String.class,
					packaged));
		// it is editable: a write with the version succeeds
		MvcTestResult edited = edit(id, 1, ownName + " edited", stored);
		assertThat(edited.getResponse().getStatus()).as(() -> content(edited)).isEqualTo(200);
	}

	private MvcTestResult edit(UUID id, int version, String name, JsonNode stored) {
		ObjectNode write = JsonMapper.shared().createObjectNode().put("name", name);
		ArrayNode types = write.putArray("metatypeIds");
		stored.path("allowedMetatypes").forEach((type) -> types.add(type.path("id").asString()));
		ArrayNode relations = write.putArray("connectionTypeIds");
		stored.path("allowedRelations").forEach((type) -> relations.add(type.path("id").asString()));
		write.put("notation", stored.path("notation").asString());
		write.set("mappings", stored.path("mappings"));
		write.set("sizes", stored.path("sizes"));
		return this.mvc.put()
			.uri(VIEWPOINTS + "/" + id)
			.cookie(new Cookie(SessionCookie.NAME, this.admin.token()))
			.header(CsrfOriginFilter.HEADER, this.admin.csrfToken())
			.header("If-Match", "\"" + version + "\"")
			.contentType(MediaType.APPLICATION_JSON)
			.content(write.toString())
			.exchange();
	}

	@Test
	void anIdHeldByAnotherViewpointGivesTheImportANewId() {
		fixture();
		ObjectNode file = file();
		viewpoint(file).put("name", "Same ID other name " + this.suffix);

		MvcTestResult result = createVp(json(file), null);

		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(201);
		assertThat(body(result).path("id").asString()).isNotEqualTo(this.own.toString());
		assertThat(version(this.own)).isOne();
	}

	@Test
	void anImportIntoALockedMetamodelIsStored() {
		fixture();
		byte[] file = exportedVp(this.own, "json");
		forget(this.own);
		this.jdbc.update("UPDATE metamodel_configurations SET edit_mode = 'import-only' WHERE scope = 'instance'");
		try {
			MvcTestResult result = createVp(file, null);

			assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(201);
		}
		finally {
			this.jdbc.update("UPDATE metamodel_configurations SET edit_mode = 'gui-and-import' WHERE scope = 'instance'");
		}
	}

	@Test
	void aPersonWithoutViewpointManageGets403AndNothingIsStored() {
		fixture();
		byte[] file = exportedVp(this.own, "json");
		forget(this.own);
		int viewpoints = count("SELECT count(*) FROM viewpoints");
		int events = viewpointEvents();

		for (var session : List.of(this.viewer, this.noRole)) {
			assertThat(importVp(session, file, "create", null, null, null).getResponse().getStatus()).isEqualTo(403);
		}

		assertThat(count("SELECT count(*) FROM viewpoints")).isEqualTo(viewpoints);
		assertThat(viewpointEvents()).isEqualTo(events);
	}

	@Test
	void aPrincipalWithoutAPersonIsRefusedWith403AndNothingIsStored() {
		fixture();
		byte[] file = exportedVp(this.own, "json");
		forget(this.own);
		int viewpoints = count("SELECT count(*) FROM viewpoints");
		var systemAdmin = new TestPrincipals(this.sessions, this.accounts, this.jdbc).systemAdmin();

		MvcTestResult result = importVp(systemAdmin, file, "create", null, null, null);

		assertThat(result.getResponse().getStatus()).isEqualTo(403);
		assertThat(count("SELECT count(*) FROM viewpoints")).isEqualTo(viewpoints);
	}

	// ── Names ─────────────────────────────────────────────────────────────────

	@Test
	void aTakenNameAnswers409WithAFreeNameAndStoresNothing() {
		fixture();
		byte[] file = json(file());
		int viewpoints = count("SELECT count(*) FROM viewpoints");

		MvcTestResult result = createVp(file, null);

		assertThat(result.getResponse().getStatus()).isEqualTo(409);
		JsonNode problem = body(result);
		assertThat(problem.path("type").asString()).isEqualTo("urn:oea:problem:viewpoint-name-taken");
		assertThat(problem.path("suggestedName").asString()).isEqualTo(this.ownName + " (2)");
		assertThat(count("SELECT count(*) FROM viewpoints")).isEqualTo(viewpoints);
		assertRejected(result, 409, "name-taken");
		assertThat(lastEvent("viewpoint.import-rejected").path("targetId").asString()).isEqualTo(this.own.toString());
	}

	@Test
	void theFileCanBeImportedUnderTheProposedNameAndTheExistingViewpointStaysUnchanged() {
		fixture();
		byte[] file = json(file());
		int version = version(this.own);

		MvcTestResult result = createVp(file, this.ownName + " (2)");

		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(201);
		assertThat(body(result).path("name").asString()).isEqualTo(this.ownName + " (2)");
		assertThat(viewpointCount(this.ownName)).isOne();
		assertThat(viewpointCount(this.ownName + " (2)")).isOne();
		assertThat(version(this.own)).isEqualTo(version);
		assertThat(this.jdbc.queryForObject("SELECT description FROM viewpoints WHERE id = ?", String.class, this.own))
			.isEqualTo("Own description");
	}

	@ParameterizedTest
	@CsvSource({ "1,201", "255,201", "256,422" })
	void aNameOfTheGivenLengthIsAcceptedUpToTheMaximum(int length, int status) {
		fixture();
		byte[] file = json(file());
		String name = (length > 8) ? "q".repeat(length - 8) + unique() : "z".repeat(length);
		int viewpoints = count("SELECT count(*) FROM viewpoints");
		int rejected = events("viewpoint.import-rejected");

		MvcTestResult result = createVp(file, name);

		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(status);
		if (status == 201) {
			assertThat(body(result).path("name").asString()).isEqualTo(name);
		}
		else {
			assertThat(content(result)).contains("name");
			assertThat(count("SELECT count(*) FROM viewpoints")).isEqualTo(viewpoints);
			// a contract violation of the parts is not audited
			assertThat(events("viewpoint.import-rejected")).isEqualTo(rejected);
		}
	}

	@Test
	void aNameThatIsBlankAfterStrippingIs422InvalidViewpoint() {
		fixture();
		byte[] file = json(file());
		int viewpoints = count("SELECT count(*) FROM viewpoints");

		MvcTestResult result = createVp(file, "   ");

		assertThat(result.getResponse().getStatus()).isEqualTo(422);
		assertThat(content(result)).contains("INVALID_VIEWPOINT").contains("/viewpoint");
		assertThat(count("SELECT count(*) FROM viewpoints")).isEqualTo(viewpoints);
		assertRejected(result, 422, "invalid-viewpoint");
	}

	@Test
	void theNameIsStoredStripped() {
		fixture();
		byte[] file = json(file());

		MvcTestResult result = createVp(file, "  Stripped " + this.suffix + "  ");

		assertThat(body(result).path("name").asString()).isEqualTo("Stripped " + this.suffix);
	}

	// ── Missing types and invalid viewpoints ──────────────────────────────────

	@Test
	void missingTypesAnswer422NamingAllOfThemAndStoreNothing() {
		fixture();
		ObjectNode file = file();
		viewpoint(file).put("name", "Missing " + this.suffix);
		// the first two types of the file (the connection type and "Zone A") get IDs and names the instance lacks
		String text = new String(json(file), java.nio.charset.StandardCharsets.UTF_8);
		for (int i = 0; i < 2; i++) {
			JsonNode type = file.path("metatypes").get(i);
			text = text.replace(type.path("id").asString(), UUID.randomUUID().toString()).replace(
					type.path("name").asString(), "Gone " + i + " " + this.suffix);
		}
		int viewpoints = count("SELECT count(*) FROM viewpoints");

		MvcTestResult result = createVp(text.getBytes(java.nio.charset.StandardCharsets.UTF_8), null);

		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(422);
		JsonNode errors = body(result).path("errors");
		assertThat(errors).hasSize(2);
		errors.forEach((error) -> assertThat(error.path("code").asString()).isEqualTo("UNKNOWN_TYPE"));
		assertThat(errors).extracting((error) -> error.path("field").asString()).containsExactlyInAnyOrder("/metatypes/0",
				"/metatypes/1");
		assertThat(count("SELECT count(*) FROM viewpoints")).isEqualTo(viewpoints);
		assertRejected(result, 422, "unknown-type");
	}

	@ParameterizedTest
	@CsvSource({ "100,100,false", "101,100,true" })
	void atMost100MissingTypesAreListed(int missing, int listed, boolean truncated) {
		fixture();
		ObjectNode file = file();
		viewpoint(file).put("name", "Many missing " + this.suffix);
		for (int i = 0; i < missing; i++) {
			((ArrayNode) viewpoint(file).get("metatypeIds")).add(UUID.randomUUID().toString());
		}

		MvcTestResult result = createVp(json(file), null);

		assertThat(result.getResponse().getStatus()).isEqualTo(422);
		assertThat(body(result).path("errors").size()).isEqualTo(listed);
		assertThat(body(result).path("truncated").asBoolean()).isEqualTo(truncated);
	}

	@Test
	void everyMissingTypeIsNamedWithItsPackage() {
		fixture();
		ObjectNode file = file();
		viewpoint(file).put("name", "Missing package " + this.suffix);
		ObjectNode missing = (ObjectNode) file.path("metatypes").get(0);
		missing.put("name", "Package Task").put("scope", "imported").put("packageId", "oea-other-package");
		((ArrayNode) file.get("packages")).addObject().put("packageId", "oea-other-package").put("version", "2.1")
			.put("publisher", "Other");
		// a type that the file lists is named at its place in the list
		String id = missing.path("id").asString();
		missing.put("id", UUID.randomUUID().toString());
		String replaced = new String(json(file), java.nio.charset.StandardCharsets.UTF_8).replace(id,
				missing.path("id").asString());

		MvcTestResult result = createVp(replaced.getBytes(java.nio.charset.StandardCharsets.UTF_8), null);

		assertThat(result.getResponse().getStatus()).isEqualTo(422);
		JsonNode error = body(result).path("errors").get(0);
		assertThat(error.path("code").asString()).isEqualTo("UNKNOWN_TYPE");
		assertThat(error.path("field").asString()).isEqualTo("/metatypes/0");
		assertThat(error.path("message").asString()).contains("Package Task").contains("oea-other-package 2.1");
	}

	@Test
	void aViewpointWithoutAnElementTypeIs422InvalidViewpoint() {
		fixture();
		ObjectNode file = file();
		viewpoint(file).put("name", "Empty " + this.suffix);
		viewpoint(file).set("metatypeIds", file.arrayNode());
		viewpoint(file).set("mappings", file.arrayNode());
		viewpoint(file).set("sizes", file.arrayNode());
		int viewpoints = count("SELECT count(*) FROM viewpoints");

		MvcTestResult result = createVp(json(file), null);

		assertThat(result.getResponse().getStatus()).isEqualTo(422);
		assertThat(content(result)).contains("INVALID_VIEWPOINT").contains("at least one metatype");
		assertThat(count("SELECT count(*) FROM viewpoints")).isEqualTo(viewpoints);
		assertRejected(result, 422, "invalid-viewpoint");
	}

	@Test
	void aFileThatCannotBeReadIsRejectedAndAudited() {
		int before = events("viewpoint.import-rejected");

		MvcTestResult result = createVp("not: [valid".getBytes(java.nio.charset.StandardCharsets.UTF_8), null);

		assertThat(result.getResponse().getStatus()).isEqualTo(422);
		assertThat(events("viewpoint.import-rejected")).isEqualTo(before + 1);
		assertRejected(result, 422, "invalid-file");
	}

	// ── Overwriting ───────────────────────────────────────────────────────────

	@Test
	void anAdditionalTypeOfTheInstanceIsKeptAndTheTypeOfTheFileIsAdded() {
		fixture();
		UUID network = type("Network Zone " + this.suffix, false);
		UUID iface = type("Interface " + this.suffix, false);
		UUID application = type("Application " + this.suffix, false);
		UUID target = vp("Overwritten " + this.suffix, List.of(application, network), List.of());
		sized(target, network, 200, 80);
		UUID source = vp("Source " + this.suffix, List.of(application, iface), List.of());
		this.jdbc.update("INSERT INTO diagrams (name, viewpoint_id, created_by, updated_by) VALUES (?, ?, ?, ?)",
				"Diagram " + this.suffix, target, this.person, this.person);
		ObjectNode file = tree(exportedVp(source, "json"));
		viewpoint(file).put("id", target.toString()).put("name", "Overwritten " + this.suffix);
		int version = version(target);
		int updated = events("viewpoint.updated");

		MvcTestResult result = overwriteVp(json(file), target, version);

		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(200);
		JsonNode stored = body(result);
		assertThat(stored.path("version").asInt()).isEqualTo(version + 1);
		assertThat(result.getResponse().getHeader("ETag")).isEqualTo("\"" + (version + 1) + "\"");
		assertThat(stored.path("allowedMetatypes")).extracting((type) -> type.path("id").asString())
			.containsExactlyInAnyOrder(application.toString(), network.toString(), iface.toString());
		assertThat(stored.path("sizes")).extracting((size) -> size.path("metatypeId").asString())
			.containsExactly(network.toString());
		assertThat(stored.path("diagramCount").asInt()).isOne();
		JsonNode event = lastEvent("viewpoint.imported");
		assertThat(event.path("details").path("action").asString()).isEqualTo("overwritten");
		assertThat(event.path("details").path("fields")).extracting(JsonNode::asString)
			.containsExactly("metatypeIds");
		assertThat(events("viewpoint.updated")).isEqualTo(updated);
	}

	@Test
	void aFieldTheFileLeavesOutStaysAndOneItHasIsTaken() {
		fixture();
		ObjectNode file = file();
		viewpoint(file).remove("description");
		viewpoint(file).put("defaultRouting", "straight");

		MvcTestResult result = overwriteVp(json(file), this.own, version(this.own));

		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(200);
		assertThat(body(result).path("description").asString()).isEqualTo("Own description");
		assertThat(body(result).path("defaultRouting").asString()).isEqualTo("straight");
		assertThat(lastEvent("viewpoint.imported").path("details").path("fields")).extracting(JsonNode::asString)
			.containsExactly("defaultRouting");
	}

	@Test
	void anOverwriteWithAnotherNameRenamesTheViewpoint() {
		fixture();
		ObjectNode file = file();
		viewpoint(file).put("name", "Renamed " + this.suffix);

		MvcTestResult result = overwriteVp(json(file), this.own, version(this.own));

		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(200);
		assertThat(body(result).path("name").asString()).isEqualTo("Renamed " + this.suffix);
		assertThat(lastEvent("viewpoint.imported").path("details").path("fields")).extracting(JsonNode::asString)
			.containsExactly("name");
	}

	@Test
	void anOverwriteWithoutADifferenceChangesNothingAndIsNotAudited() {
		fixture();
		byte[] file = exportedVp(this.own, "yaml");
		int version = version(this.own);
		int events = viewpointEvents();

		MvcTestResult result = overwriteVp(file, this.own, version);

		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(200);
		assertThat(body(result).path("version").asInt()).isEqualTo(version);
		assertThat(version(this.own)).isEqualTo(version);
		assertThat(viewpointEvents()).isEqualTo(events);
	}

	@Test
	void aViewpointEditedAfterThePreviewAnswers409AndKeepsTheEdit() {
		fixture();
		ObjectNode file = file();
		viewpoint(file).put("defaultRouting", "straight");
		int previewed = version(this.own);
		this.jdbc.update("UPDATE viewpoints SET description = 'Edited by another', version = version + 1 WHERE id = ?",
				this.own);

		MvcTestResult result = overwriteVp(json(file), this.own, previewed);

		assertThat(result.getResponse().getStatus()).isEqualTo(409);
		assertThat(body(result).path("type").asString()).isEqualTo("urn:oea:problem:preview-outdated");
		assertThat(body(result).path("detail").asString()).contains("viewpoint").doesNotContain("metamodel");
		assertThat(this.jdbc.queryForObject("SELECT description FROM viewpoints WHERE id = ?", String.class, this.own))
			.isEqualTo("Edited by another");
		assertThat(this.jdbc.queryForObject("SELECT default_routing FROM viewpoints WHERE id = ?", String.class,
				this.own)).isEqualTo("orthogonal");
		assertRejected(result, 409, "preview-outdated");
	}

	@Test
	void aTargetThatIsNotTheViewpointOfTheFileAnswers409() {
		fixture();
		UUID other = vp("Other " + this.suffix, List.of(this.zoneA), List.of());

		MvcTestResult result = overwriteVp(json(file()), other, version(other));

		assertRejected(result, 409, "preview-outdated");
		assertThat(this.jdbc.queryForObject("SELECT name FROM viewpoints WHERE id = ?", String.class, other))
			.isEqualTo("Other " + this.suffix);
	}

	@Test
	void aTargetThatNoLongerExistsAnswers409() {
		fixture();
		ObjectNode file = file();

		MvcTestResult result = overwriteVp(json(file), UUID.randomUUID(), 1);

		assertRejected(result, 409, "preview-outdated");
	}

	@Test
	void aViewpointOfAPackageIsNeverOverwritten() {
		fixture();
		UUID packaged = packageViewpoint();
		int version = version(packaged);
		ObjectNode file = tree(exportedVp(packaged, "json"));
		viewpoint(file).put("description", "Changed in the file");

		MvcTestResult result = overwriteVp(json(file), packaged, version);

		assertThat(result.getResponse().getStatus()).isEqualTo(422);
		assertThat(content(result)).contains("READ_ONLY_VIEWPOINT");
		assertThat(version(packaged)).isEqualTo(version);
		assertRejected(result, 422, "read-only-viewpoint");
	}

	@Test
	void aNameHeldByAThirdViewpointAnswers409() {
		fixture();
		String holder = "Holder " + this.suffix;
		viewpoint(holder);
		ObjectNode file = file();
		viewpoint(file).put("name", holder);
		int version = version(this.own);

		MvcTestResult result = overwriteVp(json(file), this.own, version);

		assertThat(body(result).path("type").asString()).isEqualTo("urn:oea:problem:viewpoint-name-taken");
		assertThat(body(result).path("suggestedName").asString()).isEqualTo(holder + " (2)");
		assertThat(version(this.own)).isEqualTo(version);
		assertRejected(result, 409, "name-taken");
	}

	@Test
	void aMappingThatNoLongerFitsAnswers422AndStoresNothing() {
		fixture();
		UUID node = type("Node " + this.suffix, false);
		this.jdbc.update("UPDATE viewpoints SET notation = 'archimate3' WHERE id = ?", this.own);
		this.jdbc.update("DELETE FROM viewpoint_mappings WHERE viewpoint_id = ?", this.own);
		this.jdbc.update("INSERT INTO viewpoint_metatypes (viewpoint_id, metatype_id) VALUES (?, ?)", this.own, node);
		mapped(this.own, node, "archimate:Node");
		ObjectNode file = file();
		viewpoint(file).put("notation", "bpmn2");
		ArrayNode kept = file.arrayNode();
		file.path("viewpoint").path("metatypeIds").forEach((id) -> {
			if (!id.asString().equals(node.toString())) {
				kept.add(id);
			}
		});
		viewpoint(file).set("metatypeIds", kept);
		viewpoint(file).set("mappings", file.arrayNode());
		int version = version(this.own);

		MvcTestResult result = overwriteVp(json(file), this.own, version);

		assertThat(result.getResponse().getStatus()).isEqualTo(422);
		assertThat(content(result)).contains("INVALID_VIEWPOINT").contains("mapping");
		assertThat(version(this.own)).isEqualTo(version);
		assertThat(this.jdbc.queryForObject("SELECT notation FROM viewpoints WHERE id = ?", String.class, this.own))
			.isEqualTo("archimate3");
	}

	@Test
	void anImportAuditsTheActorTheActionTheFieldsTheFileAndTheSourceInstance() {
		fixture();
		ObjectNode file = file();
		viewpoint(file).put("description", "From acme-corp");
		file.put("sourceInstance", "acme-corp");

		MvcTestResult result = overwriteVp(json(file), this.own, version(this.own));

		assertThat(result.getResponse().getStatus()).isEqualTo(200);
		JsonNode event = lastEvent("viewpoint.imported");
		assertThat(event.path("targetId").asString()).isEqualTo(this.own.toString());
		assertThat(event.path("details").path("fileName").asString()).isEqualTo("viewpoint.yaml");
		assertThat(event.path("details").path("sourceInstance").asString()).isEqualTo("acme-corp");
		assertThat(event.path("details").path("fields")).extracting(JsonNode::asString).containsExactly("description");
		String actor = this.jdbc.queryForObject("""
				SELECT actor_type || ':' || actor_person_id FROM audit.events WHERE event_type = 'viewpoint.imported'
				ORDER BY id DESC LIMIT 1""", String.class);
		assertThat(actor).matches("person:\\d+");
	}

	// ── Limits after the union ────────────────────────────────────────────────

	private List<UUID> types(String prefix, int count, boolean connection) {
		List<UUID> ids = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			ids.add(UUID.randomUUID());
		}
		this.jdbc.batchUpdate("INSERT INTO metatypes (id, config_id, name, scope, is_connection) VALUES (?, ?, ?, 'organization', ?)",
				ids, 500, (statement, id) -> {
					statement.setObject(1, id);
					statement.setObject(2, INSTANCE);
					statement.setString(3, prefix + " " + id);
					statement.setBoolean(4, connection);
				});
		return ids;
	}

	private void link(UUID viewpoint, List<UUID> ids, boolean connection) {
		this.jdbc.batchUpdate("INSERT INTO " + (connection ? "viewpoint_connection_types" : "viewpoint_metatypes")
				+ " (viewpoint_id, metatype_id) VALUES (?, ?)", ids, 500, (statement, id) -> {
					statement.setObject(1, viewpoint);
					statement.setObject(2, id);
				});
		this.jdbc.batchUpdate("INSERT INTO viewpoint_mappings (viewpoint_id, metatype_id, notation_element) VALUES (?, ?, ?)",
				ids, 500, (statement, id) -> {
					statement.setObject(1, viewpoint);
					statement.setObject(2, id);
					statement.setString(3, connection ? "generic:Arrow" : "generic:Box");
				});
		this.jdbc.batchUpdate("INSERT INTO viewpoint_sizes (viewpoint_id, metatype_id, width_pt, height_pt, length_pt) VALUES (?, ?, ?, ?, ?)",
				ids, 500, (statement, id) -> {
					statement.setObject(1, viewpoint);
					statement.setObject(2, id);
					statement.setObject(3, connection ? null : 100);
					statement.setObject(4, connection ? null : 50);
					statement.setObject(5, connection ? 90 : null);
				});
	}

	/**
	 * the instance has 300 types of the kind, the file 200 other ones, and 201 the other case: the union has 500 and
	 * stays within the limit, or has 501 and is rejected; with 500 element and 500 connection types the viewpoint has
	 * 1000 mappings and 1000 sizes
	 */
	@ParameterizedTest
	@CsvSource({ "element,200,200", "element,201,422", "connection,200,200", "connection,201,422" })
	void theUnionHasAtMost500TypesPerKind(String kind, int added, int status) {
		boolean connection = kind.equals("connection");
		String tag = "U" + unique();
		UUID element = type("Anchor " + tag, false);
		List<UUID> have = types("Have " + tag, connection ? 300 : 299, connection);
		List<UUID> add = types("Add " + tag, added, connection);
		UUID target = vp("Union " + tag, List.of(element), List.of());
		link(target, have, connection);
		UUID source = vp("Union source " + tag, List.of(element), List.of());
		link(source, add, connection);
		ObjectNode file = tree(exportedVp(source, "json"));
		viewpoint(file).put("id", target.toString()).put("name", "Union " + tag);
		int version = version(target);
		int mappingsBefore = count("SELECT count(*) FROM viewpoint_mappings WHERE viewpoint_id = ?", target);

		MvcTestResult result = overwriteVp(json(file), target, version);

		assertThat(result.getResponse().getStatus()).as(() -> content(result).substring(0, Math.min(500, content(result).length())))
			.isEqualTo(status);
		if (status == 200) {
			assertThat(count("SELECT count(*) FROM viewpoint_" + (connection ? "connection_types" : "metatypes")
					+ " WHERE viewpoint_id = ?", target)).isEqualTo(500);
		}
		else {
			assertThat(content(result)).contains("INVALID_VIEWPOINT").contains("500");
			assertThat(version(target)).isEqualTo(version);
			assertThat(count("SELECT count(*) FROM viewpoint_mappings WHERE viewpoint_id = ?", target))
				.isEqualTo(mappingsBefore);
		}
	}

	/** 500 element types and 500 connection types are 1000 mappings and 1000 sizes: the limit is reached and accepted */
	@Test
	void aViewpointOf500ElementAnd500ConnectionTypesWithMappingsAndSizesIsImported() {
		String tag = "M" + unique();
		List<UUID> elements = types("Element " + tag, 500, false);
		List<UUID> connections = types("Connection " + tag, 500, true);
		UUID source = vp("Max " + tag, List.of(), List.of());
		link(source, elements, false);
		link(source, connections, true);
		byte[] file = exportedVp(source, "json");
		forget(source);

		MvcTestResult result = createVp(file, null);

		assertThat(result.getResponse().getStatus()).as(() -> content(result).substring(0, Math.min(500, content(result).length())))
			.isEqualTo(201);
		assertThat(body(result).path("mappings")).hasSize(1000);
		assertThat(body(result).path("sizes")).hasSize(1000);
	}

	// ── The choice of the request ─────────────────────────────────────────────

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "create||existing|1|targetId", "create|||1|targetVersion",
			"overwrite|Name|existing|1|name", "overwrite||||targetId", "overwrite||existing||targetVersion",
			"merge||||mode", "overwrite||existing|0|targetVersion", "create||||" })
	void aPartThatDoesNotFitTheModeIsA422NamingThePartAndIsNotAudited(String mode, String name, String target,
			Integer version, String part) {
		fixture();
		byte[] file = json(file());
		UUID targetId = "existing".equals(target) ? this.own : null;
		int viewpoints = count("SELECT count(*) FROM viewpoints");
		int events = viewpointEvents();

		MvcTestResult result = importVp(this.admin, file, mode, (name == null || name.isEmpty()) ? null : name,
				targetId, version);

		if (part == null || part.isEmpty()) {
			// the plain create is a valid request: the name is taken
			assertThat(result.getResponse().getStatus()).isEqualTo(409);
			return;
		}
		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(422);
		assertThat(body(result).path("type").asString()).isEqualTo("urn:oea:problem:invalid-metamodel-file");
		assertThat(body(result).path("errors")).extracting((error) -> error.path("field").asString()).contains(part);
		assertThat(count("SELECT count(*) FROM viewpoints")).isEqualTo(viewpoints);
		assertThat(viewpointEvents()).isEqualTo(events);
	}

	@Test
	void aRequestWithoutAModeIsA400NamingTheMode() {
		fixture();

		MvcTestResult result = importVp(this.admin, json(file()), null, null, null, null);

		// a required part that is missing is a request that does not match the contract: 400 as for every operation
		assertThat(result.getResponse().getStatus()).isEqualTo(400);
		assertThat(body(result).path("invalidFields")).extracting(JsonNode::asString).containsExactly("mode");
	}

	// ── Concurrency and failures ──────────────────────────────────────────────

	@Test
	void twoImportsOfOneFileStoreOneViewpointAndTheSecondAnswers409() throws Exception {
		fixture();
		byte[] file = exportedVp(this.own, "json");
		forget(this.own);
		int rejected = events("viewpoint.import-rejected");
		int imported = events("viewpoint.imported");
		CountDownLatch start = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			java.util.concurrent.Callable<Integer> run = () -> {
				start.await();
				return createVp(file, null).getResponse().getStatus();
			};
			Future<Integer> first = executor.submit(run);
			Future<Integer> second = executor.submit(run);
			start.countDown();

			assertThat(List.of(first.get(), second.get())).containsExactlyInAnyOrder(201, 409);
		}
		finally {
			executor.shutdownNow();
		}
		assertThat(viewpointCount(this.ownName)).isOne();
		assertThat(events("viewpoint.imported")).isEqualTo(imported + 1);
		assertThat(events("viewpoint.import-rejected")).isEqualTo(rejected + 1);
		assertThat(lastEvent("viewpoint.import-rejected").path("details").path("reason").asString())
			.isIn("name-taken", "preview-outdated");
	}

	@Test
	void aUniqueIndexViolatedByAParallelWriteAnswers409WithoutWaitingOnTheAuditChain() {
		fixture();
		byte[] file = exportedVp(this.own, "json");
		forget(this.own);
		int viewpoints = count("SELECT count(*) FROM viewpoints");
		Mockito.doThrow(new DuplicateKeyException("viewpoints_name_unique"))
			.when(this.storeSpy)
			.insert(ArgumentMatchers.any(), ArgumentMatchers.any(), ArgumentMatchers.anyLong(), ArgumentMatchers.any());
		try {
			MvcTestResult result = org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(Duration.ofSeconds(20),
					() -> createVp(file, null));

			assertThat(result.getResponse().getStatus()).isEqualTo(409);
			assertThat(body(result).path("type").asString()).isEqualTo("urn:oea:problem:viewpoint-name-taken");
			assertThat(body(result).path("suggestedName").asString()).isEqualTo(this.ownName + " (2)");
		}
		finally {
			Mockito.reset(this.storeSpy);
		}
		assertThat(count("SELECT count(*) FROM viewpoints")).isEqualTo(viewpoints);
		assertThat(lastEvent("viewpoint.import-rejected").path("details").path("reason").asString())
			.isEqualTo("name-taken");
	}

	@Test
	void aFailureWhenTheImportIsAuditedLeavesNothing() {
		fixture();
		byte[] file = exportedVp(this.own, "json");
		forget(this.own);
		int viewpoints = count("SELECT count(*) FROM viewpoints");
		Mockito.doThrow(new IllegalStateException("audit unavailable"))
			.when(this.auditSpy)
			.append(ArgumentMatchers.argThat((AuditEvent event) -> "viewpoint.imported".equals(event.eventType())));
		try {
			MvcTestResult result = createVp(file, null);

			assertThat(result.getResponse().getStatus()).isEqualTo(500);
		}
		catch (IllegalStateException ex) {
			assertThat(ex.getMessage()).contains("audit unavailable");
		}
		finally {
			Mockito.reset(this.auditSpy);
		}
		assertThat(count("SELECT count(*) FROM viewpoints")).isEqualTo(viewpoints);
		assertThat(count("SELECT count(*) FROM viewpoint_metatypes WHERE viewpoint_id = ?", this.own)).isZero();
	}

}
