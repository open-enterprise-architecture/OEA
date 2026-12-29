package io.oea.app.metamodel;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import io.oea.config.security.CsrfOriginFilter;
import io.oea.config.security.SessionCookie;
import io.oea.testsupport.auth.TestPrincipals;
import jakarta.servlet.http.Cookie;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Spec metamodel/metamodel-file-import, requirements "One transaction on the previewed state" and "Audited import of a
 * file", and tasks 3.5 and 3.8 of us-033-metamodel-file-import: the limits after the union with the instance, the
 * outdated preview, the lock mode, a failure that leaves nothing, two imports at the same time, the audit and the
 * change history.
 */
class MetamodelFileImportExecutionTests extends MetamodelFileImportBase {

	@MockitoSpyBean
	private AuditWriter auditSpy;

	private ObjectNode tree() {
		return (ObjectNode) JsonMapper.shared().readTree(exported("json", "organization"));
	}

	private static byte[] bytes(JsonNode tree) {
		return JsonMapper.shared().writeValueAsBytes(tree);
	}

	private static ObjectNode addType(ObjectNode file, String name) {
		ObjectNode type = ((ArrayNode) file.get("metatypes")).addObject();
		type.put("id", UUID.randomUUID().toString()).put("name", name).put("isConnection", false)
			.put("isComposition", false).put("mentionableBeforeGoLive", false).put("sortOrder", 0)
			.put("scope", "organization");
		type.putArray("connectionConstraints");
		type.putArray("propertyMappings");
		return type;
	}

	private int count(String sql, Object... args) {
		return this.jdbc.queryForObject(sql, Integer.class, args);
	}

	private String fingerprint(byte[] file) {
		return json(preview("file.json", file)).path("fingerprint").asString();
	}

	// ── limits after the union ────────────────────────────────────────────────

	/** the instance has 18 layers; a file with 2 new layers reaches 20, one with 3 can take only 2 of them */
	@ParameterizedTest
	@CsvSource({ "2,200", "3,422" })
	void theLayersOfTheInstanceAndOfTheFileAreAtMost20(int added, int status) {
		int have = count("SELECT count(*) FROM architecture_layers");
		List<UUID> own = new ArrayList<>();
		for (int i = have; i < 18; i++) {
			own.add(layer("Fill " + unique(), i));
		}
		ObjectNode file = tree();
		ArrayNode layers = (ArrayNode) file.get("architectureLayers");
		for (int i = 0; i < added; i++) {
			layers.addObject().put("id", UUID.randomUUID().toString()).put("name", "Added " + unique()).put("sortOrder", 18 + i)
				.put("scope", "organization");
		}
		byte[] bytes = bytes(file);
		int before = count("SELECT count(*) FROM architecture_layers");
		try {
			JsonNode preview = json(preview("file.json", bytes));
			List<String> all = layerKeys(preview).stream()
				.filter((key) -> "new".equals(entry(preview, key).path("status").asString())
						|| "blocked".equals(entry(preview, key).path("status").asString()))
				.toList();
			assertThat(all).hasSize(added);
			if (status == 200) {
				MvcTestResult result = importFile("file.json", bytes, preview.path("fingerprint").asString(), all);
				assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(200);
				assertThat(count("SELECT count(*) FROM architecture_layers")).isEqualTo(20);
			}
			else {
				long blocked = all.stream().filter((key) -> "blocked".equals(entry(preview, key).path("status").asString())).count();
				assertThat(blocked).isEqualTo(1);
				MvcTestResult tooMany = importFile("file.json", bytes, preview.path("fingerprint").asString(), all);
				assertThat(tooMany.getResponse().getStatus()).isEqualTo(422);
				assertThat(count("SELECT count(*) FROM architecture_layers")).isEqualTo(before);
				List<String> choosable = all.stream().filter((key) -> "new".equals(entry(preview, key).path("status").asString())).toList();
				assertThat(importFile("file.json", bytes, preview.path("fingerprint").asString(), choosable)
					.getResponse().getStatus()).isEqualTo(200);
				assertThat(count("SELECT count(*) FROM architecture_layers")).isEqualTo(20);
			}
		}
		finally {
			own.forEach((id) -> this.jdbc.update("DELETE FROM architecture_layers WHERE id = ?", id));
			this.jdbc.update("DELETE FROM architecture_layers WHERE name LIKE 'Added %'");
			renumberLayers();
		}
	}

	private static List<String> layerKeys(JsonNode preview) {
		List<String> keys = new ArrayList<>();
		preview.path("entries").forEach((entry) -> {
			if ("architectureLayer".equals(entry.path("kind").asString())) {
				keys.add(entry.path("key").asString());
			}
		});
		return keys;
	}

	/** the instance has 1 collection, archived ones included; the file adds 49 or 50 new ones: 50 are accepted and 51 not */
	@ParameterizedTest
	@CsvSource({ "49,0", "50,1" })
	void theCollectionsOfTheInstanceAndOfTheFileAreAtMost50(int added, int blocked) {
		this.jdbc.update("DELETE FROM document_collections WHERE name LIKE 'Limit %'");
		assertThat(count("SELECT count(*) FROM document_collections")).isZero();
		collection("Limit archived " + unique(), "en", true);
		ObjectNode file = tree();
		ArrayNode collections = (ArrayNode) file.get("documentCollections");
		collections.removeAll();
		List<String> keys = new ArrayList<>();
		for (int i = 0; i < added; i++) {
			ObjectNode collection = collections.addObject();
			collection.put("id", UUID.randomUUID().toString()).put("name", "Limit new " + i + " " + unique())
				.put("description", "").put("baseLocale", "en").put("archived", false);
			collection.putArray("metatypeIds");
			collection.putArray("chapters");
			collection.putArray("translations");
			keys.add("documentCollection:" + collection.path("id").asString());
		}
		byte[] bytes = bytes(file);
		try {
			JsonNode preview = json(preview("file.json", bytes));
			long refused = keys.stream().filter((key) -> "blocked".equals(entry(preview, key).path("status").asString())).count();
			assertThat(refused).isEqualTo(blocked);
			List<String> choosable = keys.stream().filter((key) -> "new".equals(entry(preview, key).path("status").asString())).toList();
			if (blocked > 0) {
				assertThat(importFile("file.json", bytes, preview.path("fingerprint").asString(), keys).getResponse()
					.getStatus()).isEqualTo(422);
				assertThat(count("SELECT count(*) FROM document_collections")).isEqualTo(1);
			}
			MvcTestResult result = importFile("file.json", bytes, preview.path("fingerprint").asString(), choosable);
			assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(200);
			assertThat(count("SELECT count(*) FROM document_collections")).isEqualTo(50);
		}
		finally {
			this.jdbc.update("DELETE FROM document_collections WHERE name LIKE 'Limit %'");
		}
	}

	/** a collection has at most 100 chapters after the union: 60 of the instance and 40 or 41 of the file */
	@ParameterizedTest
	@CsvSource({ "40,200", "41,422" })
	void aCollectionHasAtMost100ChaptersAfterTheUnion(int added, int status) {
		UUID collection = collection("Chapters " + unique(), "en", false);
		for (int i = 0; i < 60; i++) {
			chapter(collection, "mine-" + i, "Mine " + i, "p", i);
		}
		ObjectNode file = tree();
		ArrayNode chapters = (ArrayNode) find(file.get("documentCollections"), collection).get("chapters");
		chapters.removeAll();
		for (int i = 0; i < added; i++) {
			chapters.addObject().put("chapterId", "theirs-" + i).put("title", "Theirs " + i).put("prompt", "p")
				.put("position", i);
		}
		byte[] bytes = bytes(file);
		JsonNode preview = json(preview("file.json", bytes));
		JsonNode entry = entry(preview, "documentCollection:" + collection);

		if (status == 200) {
			MvcTestResult result = importFile("file.json", bytes, preview.path("fingerprint").asString(),
					List.of(entry.path("key").asString()));
			assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(200);
			assertThat(count("SELECT count(*) FROM document_chapter_templates WHERE collection_id = ?", collection))
				.isEqualTo(100);
		}
		else {
			assertThat(entry.path("reason").asString()).isEqualTo("invalid");
			assertThat(count("SELECT count(*) FROM document_chapter_templates WHERE collection_id = ?", collection))
				.isEqualTo(60);
		}
		this.jdbc.update("DELETE FROM document_collections WHERE id = ?", collection);
	}

	private static ObjectNode find(JsonNode list, Object id) {
		for (JsonNode element : list) {
			if (id.toString().equals(element.path("id").asString())) {
				return (ObjectNode) element;
			}
		}
		throw new AssertionError(id + " not in the list");
	}

	/** a collection is assigned to at most 200 element types, those of the instance and of the file together */
	@ParameterizedTest
	@CsvSource({ "50,200", "51,422" })
	void aCollectionIsAssignedToAtMost200TypesAfterTheUnion(int added, int status) {
		String suffix = unique();
		UUID collection = collection("Assigned " + suffix, "en", false);
		this.jdbc.update("""
				INSERT INTO metatypes (id, config_id, name, scope, is_connection)
				SELECT gen_random_uuid(), ?, 'Assign ' || ? || ' ' || n, 'organization', false FROM generate_series(1, 150) n""",
				INSTANCE, suffix);
		this.jdbc.update("""
				INSERT INTO document_collection_metatypes (collection_id, metatype_id)
				SELECT ?, id FROM metatypes WHERE name LIKE 'Assign ' || ? || ' %'""", collection, suffix);
		ObjectNode file = tree();
		ObjectNode element = find(file.get("documentCollections"), collection);
		ArrayNode types = (ArrayNode) element.get("metatypeIds");
		types.removeAll();
		for (int i = 0; i < added; i++) {
			types.add(addType(file, "Assign extra " + suffix + " " + i).path("id").asString());
		}
		byte[] bytes = bytes(file);
		JsonNode preview = json(preview("file.json", bytes));
		JsonNode entry = entry(preview, "documentCollection:" + collection);

		if (status == 200) {
			List<String> keys = new ArrayList<>();
			preview.path("entries").forEach((each) -> {
				if (each.path("status").asString().equals("new") || each.path("key").asString().equals(entry.path("key").asString())) {
					keys.add(each.path("key").asString());
				}
			});
			MvcTestResult result = importFile("file.json", bytes, preview.path("fingerprint").asString(), keys);
			assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(200);
			assertThat(count("SELECT count(*) FROM document_collection_metatypes WHERE collection_id = ?", collection))
				.isEqualTo(200);
		}
		else {
			assertThat(entry.path("status").asString()).isEqualTo("blocked");
			assertThat(entry.path("reason").asString()).isEqualTo("invalid");
		}
	}

	/** a viewpoint allows at most 500 element types after the union: 300 of the instance and 200 or 201 of the file */
	@ParameterizedTest
	@CsvSource({ "200,200", "201,422" })
	void aViewpointAllowsAtMost500ElementTypesAfterTheUnion(int added, int status) {
		String suffix = unique();
		UUID viewpoint = viewpoint("Wide " + suffix);
		this.jdbc.update("""
				INSERT INTO metatypes (id, config_id, name, scope, is_connection)
				SELECT gen_random_uuid(), ?, 'Wide ' || ? || ' ' || n, 'organization', false FROM generate_series(1, 300) n""",
				INSTANCE, suffix);
		this.jdbc.update("""
				INSERT INTO viewpoint_metatypes (viewpoint_id, metatype_id)
				SELECT ?, id FROM metatypes WHERE name LIKE 'Wide ' || ? || ' %'""", viewpoint, suffix);
		ObjectNode file = tree();
		ArrayNode types = (ArrayNode) find(file.get("viewpoints"), viewpoint).get("metatypeIds");
		types.removeAll();
		for (int i = 0; i < added; i++) {
			types.add(addType(file, "Wide extra " + suffix + " " + i).path("id").asString());
		}
		byte[] bytes = bytes(file);
		JsonNode preview = json(preview("file.json", bytes));
		JsonNode entry = entry(preview, "viewpoint:" + viewpoint);

		if (status == 200) {
			assertThat(entry.path("status").asString()).as(entry.toString()).isEqualTo("changed");
			List<String> keys = new ArrayList<>();
			preview.path("entries").forEach((each) -> {
				if (each.path("status").asString().equals("new")) {
					keys.add(each.path("key").asString());
				}
			});
			keys.add(entry.path("key").asString());
			MvcTestResult result = importFile("file.json", bytes, preview.path("fingerprint").asString(), keys);
			assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(200);
			assertThat(count("SELECT count(*) FROM viewpoint_metatypes WHERE viewpoint_id = ?", viewpoint))
				.isEqualTo(500);
		}
		else {
			assertThat(entry.path("status").asString()).isEqualTo("blocked");
			assertThat(entry.path("reason").asString()).isEqualTo("invalid");
		}
	}

	// ── One transaction on the previewed state ────────────────────────────────

	@Test
	void aTypeCreatedMeanwhileMakesTheImportAnswer409AndStoresNothing() {
		String suffix = unique();
		ObjectNode file = tree();
		ObjectNode type = addType(file, "Meanwhile " + suffix);
		byte[] bytes = bytes(file);
		JsonNode preview = json(preview("file.json", bytes));
		assertThat(entry(preview, "metatype:" + type.path("id").asString()).path("status").asString()).isEqualTo("new");
		UUID other = metatype("Meanwhile " + suffix, false, null);
		int types = count("SELECT count(*) FROM metatypes");
		int rejected = count("SELECT count(*) FROM audit.events WHERE event_type = 'metamodel.file-rejected'");

		MvcTestResult result = importFile("file.json", bytes, preview.path("fingerprint").asString(),
				List.of("metatype:" + type.path("id").asString()));

		assertThat(result.getResponse().getStatus()).isEqualTo(409);
		assertThat(content(result)).contains("urn:oea:problem:preview-outdated");
		assertThat(count("SELECT count(*) FROM metatypes")).isEqualTo(types);
		assertThat(count("SELECT count(*) FROM audit.events WHERE event_type = 'metamodel.file-rejected'"))
			.isEqualTo(rejected + 1);
		this.jdbc.update("DELETE FROM metatypes WHERE id = ?", other);
	}

	@Test
	void anOwnTypeEditedMeanwhileMakesTheImportAnswer409AndTheEditStays() {
		String suffix = unique();
		UUID type = metatype("Edited " + suffix, false, null);
		ObjectNode file = tree();
		find(file.get("metatypes"), type).put("abbreviation", "FILE");
		byte[] bytes = bytes(file);
		JsonNode preview = json(preview("file.json", bytes));
		assertThat(entry(preview, "metatype:" + type).path("status").asString()).isEqualTo("changed");
		this.jdbc.update("UPDATE metatypes SET name = ?, version = version + 1 WHERE id = ?", "Edited later " + suffix, type);

		MvcTestResult result = importFile("file.json", bytes, preview.path("fingerprint").asString(),
				List.of("metatype:" + type));

		assertThat(result.getResponse().getStatus()).isEqualTo(409);
		assertThat(this.jdbc.queryForObject("SELECT name FROM metatypes WHERE id = ?", String.class, type))
			.isEqualTo("Edited later " + suffix);
		assertThat(this.jdbc.queryForObject("SELECT abbreviation FROM metatypes WHERE id = ?", String.class, type)).isNull();
		this.jdbc.update("DELETE FROM metatypes WHERE id = ?", type);
	}

	/** A label has no version of its own: its text is part of the fingerprint. */
	@Test
	void aLabelEditedMeanwhileMakesTheImportAnswer409AndTheEditStays() {
		String suffix = unique();
		UUID type = metatype("Labelled " + suffix, false, null);
		ObjectNode file = tree();
		ObjectNode bundles = (file.get("organizationI18nBundles") instanceof ObjectNode object) ? object
				: file.putObject("organizationI18nBundles");
		bundles.withObject("/de").put("metatype." + type + ".name", "Aus der Datei");
		byte[] bytes = bytes(file);
		label(type, "Vorher");
		JsonNode preview = json(preview("file.json", bytes));
		assertThat(entry(preview, "metatype:" + type).path("changedFields")).extracting(JsonNode::asString)
			.containsExactly("labels");
		label(type, "Nachher");

		MvcTestResult result = importFile("file.json", bytes, preview.path("fingerprint").asString(),
				List.of("metatype:" + type));

		assertThat(result.getResponse().getStatus()).isEqualTo(409);
		assertThat(this.jdbc.queryForObject("SELECT value FROM i18n_entries WHERE entity_id = ? AND locale = 'de'",
				String.class, type)).isEqualTo("Nachher");
		this.jdbc.update("DELETE FROM i18n_entries WHERE entity_id = ?", type);
		this.jdbc.update("DELETE FROM metatypes WHERE id = ?", type);
	}

	private void label(UUID type, String text) {
		this.jdbc.update("""
				INSERT INTO i18n_entries (entity_type, entity_id, locale, field, value, scope)
				VALUES ('metatype', ?, 'de', 'name', ?, 'organization')
				ON CONFLICT ON CONSTRAINT i18n_entries_key DO UPDATE SET value = excluded.value""", type, text);
	}

	@Test
	void aLockedMetamodelStillTakesTheImport() {
		ObjectNode file = tree();
		ObjectNode type = addType(file, "Locked " + unique());
		byte[] bytes = bytes(file);
		this.jdbc.update("UPDATE metamodel_configurations SET edit_mode = 'import-only' WHERE scope = 'instance'");
		try {
			MvcTestResult result = importPreselected("file.json", bytes);

			assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(200);
			assertThat(count("SELECT count(*) FROM metatypes WHERE id = ?::uuid", type.path("id").asString())).isEqualTo(1);
		}
		finally {
			this.jdbc.update("UPDATE metamodel_configurations SET edit_mode = 'gui-and-import' WHERE scope = 'instance'");
		}
		this.jdbc.update("DELETE FROM metatypes WHERE id = ?::uuid", type.path("id").asString());
	}

	@Test
	void aFailureInTheLastStepLeavesNothing() {
		ObjectNode file = tree();
		ObjectNode type = addType(file, "Last Step " + unique());
		byte[] bytes = bytes(file);
		JsonNode preview = json(preview("file.json", bytes));
		int types = count("SELECT count(*) FROM metatypes");
		Mockito.doThrow(new IllegalStateException("audit unavailable"))
			.when(this.auditSpy)
			.append(ArgumentMatchers.argThat((AuditEvent event) -> "metamodel.file-imported".equals(event.eventType())));
		try {
			MvcTestResult result = importFile("file.json", bytes, preview.path("fingerprint").asString(),
					List.of("metatype:" + type.path("id").asString()));

			assertThat(result.getResponse().getStatus()).isEqualTo(500);
		}
		catch (IllegalStateException ex) {
			assertThat(ex.getMessage()).contains("audit unavailable");
		}
		finally {
			Mockito.reset(this.auditSpy);
		}
		assertThat(count("SELECT count(*) FROM metatypes")).isEqualTo(types);
		assertThat(count("SELECT count(*) FROM audit.events WHERE event_type = 'metamodel.metatype-imported' AND target_id = ?",
				type.path("id").asString())).isZero();
	}

	@Test
	void twoImportsAtTheSameTimeStoreOnceAndTheSecondAnswers409() throws Exception {
		ObjectNode file = tree();
		ObjectNode type = addType(file, "Parallel " + unique());
		byte[] bytes = bytes(file);
		String fingerprint = fingerprint(bytes);
		List<String> keys = List.of("metatype:" + type.path("id").asString());
		CountDownLatch start = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Callable<Integer> run = () -> {
				start.await();
				return importFile("file.json", bytes, fingerprint, keys).getResponse().getStatus();
			};
			Future<Integer> first = executor.submit(run);
			Future<Integer> second = executor.submit(run);
			start.countDown();

			assertThat(List.of(first.get(), second.get())).containsExactlyInAnyOrder(200, 409);
		}
		finally {
			executor.shutdownNow();
		}
		assertThat(count("SELECT count(*) FROM metatypes WHERE id = ?::uuid", type.path("id").asString())).isEqualTo(1);
		this.jdbc.update("DELETE FROM metatypes WHERE id = ?::uuid", type.path("id").asString());
	}

	@Test
	void aPrincipalWithoutAPersonIsRefusedWith403AndNothingIsStored() {
		ObjectNode file = tree();
		ObjectNode type = addType(file, "Nobody " + unique());
		byte[] bytes = bytes(file);
		String fingerprint = fingerprint(bytes);
		var systemAdmin = new TestPrincipals(this.sessions, this.accounts, this.jdbc).systemAdmin();

		MvcTestResult result = importFile(systemAdmin, "file.json", bytes, fingerprint,
				List.of("metatype:" + type.path("id").asString()));

		assertThat(result.getResponse().getStatus()).isEqualTo(403);
		assertThat(count("SELECT count(*) FROM metatypes WHERE id = ?::uuid", type.path("id").asString())).isZero();
	}

	// ── Audited import of a file ──────────────────────────────────────────────

	@Test
	void fiveTypesAreAuditedWithTheImportAndTheSameBatchAndShownInTheChangeHistory() {
		String suffix = unique();
		ObjectNode file = tree();
		List<String> ids = new ArrayList<>();
		for (int i = 1; i <= 5; i++) {
			ids.add(addType(file, "Audited " + i + " " + suffix).path("id").asString());
		}
		byte[] bytes = bytes(file);
		JsonNode preview = json(preview("file.json", bytes));
		int events = count("SELECT count(*) FROM audit.events");

		MvcTestResult result = importPreselected("file.json", bytes);

		assertThat(result.getResponse().getStatus()).as(() -> content(result)).isEqualTo(200);
		String batch = json(result).path("batchId").asString();
		assertThat(count("SELECT count(*) FROM audit.events WHERE details ->> 'batchId' = ?", batch)).isEqualTo(6);
		assertThat(count("SELECT count(*) FROM audit.events WHERE event_type = 'metamodel.file-imported' "
				+ "AND details ->> 'batchId' = ? AND actor_person_id = ?", batch, this.person == 0 ? 0 : actor())).isEqualTo(1);
		for (String id : ids) {
			assertThat(count("""
					SELECT count(*) FROM audit.events WHERE event_type = 'metamodel.metatype-imported'
					AND target_id = ? AND details ->> 'batchId' = ? AND (details -> 'packageId') IS NULL""", id, batch)).isEqualTo(1);
		}
		assertThat(count("SELECT count(*) FROM audit.events")).isEqualTo(events + 6);
		String details = this.jdbc.queryForObject("""
				SELECT details::text FROM audit.events WHERE event_type = 'metamodel.file-imported' AND details ->> 'batchId' = ?""",
				String.class, batch);
		JsonNode numbers = JsonMapper.shared().readTree(details);
		assertThat(numbers.path("counts").path("metatype").path("created").asInt()).isEqualTo(5);
		assertThat(numbers.path("kind").asString()).isEqualTo("export");
		assertThat(numbers.path("content").asString()).isEqualTo("organization");

		MvcTestResult history = this.mvc.get()
			.uri(java.net.URI.create("/api/v1/metamodel/changes?kind=package&batchId=" + batch))
			.cookie(new Cookie(SessionCookie.NAME, this.admin.token()))
			.exchange();
		JsonNode page = json(history);
		assertThat(page.path("items")).hasSize(6);
		page.path("items").forEach((item) -> assertThat(item.path("kind").asString()).isEqualTo("package"));
		ids.forEach((id) -> this.jdbc.update("DELETE FROM metatypes WHERE id = ?::uuid", id));
	}

	private long actor() {
		return this.jdbc.queryForObject("""
				SELECT p.id FROM persons p JOIN sessions s ON s.person_id = p.id WHERE s.id = ?""", Long.class,
				this.admin.sessionId());
	}

	@Test
	void anOutdatedPreviewIsAuditedAsRejectedWithItsReasonAndNoTypeIsAudited() {
		ObjectNode file = tree();
		ObjectNode type = addType(file, "Outdated " + unique());
		byte[] bytes = bytes(file);
		String stale = "0".repeat(64);
		int imported = count("SELECT count(*) FROM audit.events WHERE event_type IN ('metamodel.metatype-imported', 'metamodel.file-imported')");

		MvcTestResult result = importFile("file.json", bytes, stale, List.of("metatype:" + type.path("id").asString()));

		assertThat(result.getResponse().getStatus()).isEqualTo(409);
		JsonNode event = JsonMapper.shared().readTree(this.jdbc.queryForObject("""
				SELECT jsonb_build_object('details', details, 'outcome', outcome, 'severity', severity, 'actor', actor_person_id)::text
				FROM audit.events WHERE event_type = 'metamodel.file-rejected' ORDER BY id DESC LIMIT 1""", String.class));
		assertThat(event.path("details").path("reason").asString()).isEqualTo("preview-outdated");
		assertThat(event.path("outcome").asString()).isEqualTo("failure");
		assertThat(event.path("actor").asLong()).isEqualTo(actor());
		assertThat(count("SELECT count(*) FROM audit.events WHERE event_type IN ('metamodel.metatype-imported', 'metamodel.file-imported')"))
			.isEqualTo(imported);
	}

	@Test
	void aFileThatCannotBeReadIsAuditedAsRejectedWithTheReasonInvalidFile() {
		int before = count("SELECT count(*) FROM audit.events WHERE event_type = 'metamodel.file-rejected'");

		MvcTestResult result = importFile("file.json", "{".getBytes(), "a".repeat(64), List.of("x:1"));

		assertThat(result.getResponse().getStatus()).isEqualTo(422);
		assertThat(count("SELECT count(*) FROM audit.events WHERE event_type = 'metamodel.file-rejected'"))
			.isEqualTo(before + 1);
		assertThat(this.jdbc.queryForObject("""
				SELECT details ->> 'reason' FROM audit.events WHERE event_type = 'metamodel.file-rejected'
				ORDER BY id DESC LIMIT 1""", String.class)).isEqualTo("invalid-file");
	}

	@Test
	void aPreviewOfAChangedPackageAuditsNothingAndChangesNothing() {
		ObjectNode file = tree();
		addType(file, "Preview Only " + unique());
		int events = count("SELECT count(*) FROM audit.events");
		int types = count("SELECT count(*) FROM metatypes");

		json(preview("file.json", bytes(file)));

		assertThat(count("SELECT count(*) FROM audit.events")).isEqualTo(events);
		assertThat(count("SELECT count(*) FROM metatypes")).isEqualTo(types);
	}

}
