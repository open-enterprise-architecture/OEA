package io.oea.steps.diagram;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.After;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.oea.testsupport.auth.OidcTestInstance;
import io.oea.testsupport.collaboration.CollaborationClient;
import io.oea.testsupport.collaboration.CollaborationClient.Options;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Steps for features/diagram/collaboration-editing.feature (us-162-diagram-co-editing): real WebSocket clients against the
 * instance of the collaboration features. Kurt is {@code dev-architect}, Franz {@code dev-architect-metamodel} (both hold
 * {@code entity:write}), Michael {@code dev-viewer} (reads only).
 */
public class CollaborationEditingSteps {

	private static final Map<String, String> USERS = Map.of("Kurt", "dev-architect", "Franz", "dev-architect-metamodel",
			"Michael", "dev-viewer");

	private static final Map<String, String> TOKENS = new HashMap<>();

	private OidcTestInstance instance;

	private UUID diagram;

	private final Map<String, CollaborationClient> clients = new LinkedHashMap<>();

	private final Map<String, UUID> shapes = new HashMap<>();

	private final Map<String, Integer> entities = new HashMap<>();

	private final Map<String, Integer> clientSeq = new HashMap<>();

	private long lastMoveSeq;

	private JsonNode lastReject;

	private String suffix;

	private UUID note;

	private UUID secret;

	private UUID owner;

	private UUID steward;

	private String strictMetatype;

	private String editingMetatype;

	private String sessionRevoked;

	private CollaborationClient reconnected;

	@After
	public void closeClients() throws Exception {
		this.clients.values().forEach(CollaborationClient::close);
		if (this.reconnected != null) {
			this.reconnected.close();
		}
		if (this.sessionRevoked != null) {
			// the sessions are shared by the scenarios of the run: give the role back
			this.instance.update("UPDATE session_idp_roles SET role_id = 'enterprise-architect' WHERE session_id = '" + this.sessionRevoked
					+ "'::uuid AND role_id = 'viewer'");
			this.instance.application().getBean(io.oea.app.security.PermissionResolver.class).evictAll();
		}
	}

	private synchronized String token(String name) {
		String cached = TOKENS.get(name);
		if (cached != null) {
			try {
				// an earlier scenario may have ended or revoked the session
				if (this.instance.get("/api/v1/me", cached).statusCode() == 401) {
					TOKENS.remove(name);
				}
			}
			catch (Exception ex) {
				TOKENS.remove(name);
			}
		}
		return TOKENS.computeIfAbsent(name, (key) -> {
			String token = this.instance.login(USERS.get(key)).sessionToken();
			assertThat(token).as("login of " + key).isNotNull();
			return token;
		});
	}

	private void send(String name, String op) {
		int seq = this.clientSeq.merge(name, 1, Integer::sum);
		this.clients.get(name).send("{\"type\":\"op\",\"clientSeq\":" + seq + ",\"op\":" + op + "}");
	}

	private static String move(UUID shape, int x, int y, Long undoOf) {
		return "{\"kind\":\"shape.set\",\"target\":\"" + shape + "\",\"x\":" + x + ",\"y\":" + y
				+ ((undoOf == null) ? "" : ",\"undoOf\":" + undoOf) + "}";
	}

	private JsonNode answer(String name) {
		CollaborationClient client = this.clients.get(name);
		long end = System.nanoTime() + 10_000_000_000L;
		while (System.nanoTime() < end) {
			JsonNode message = client.next(java.time.Duration.ofMillis(200));
			if (message != null && ("ack".equals(message.path("type").asString()) || "reject".equals(message.path("type").asString()))) {
				return message;
			}
		}
		throw new AssertionError("no answer for " + name);
	}

	@Given("a diagram with the shapes {string} and {string} exists")
	public void diagram(String first, String second) throws Exception {
		this.instance = CollaborationPresenceSteps.shared();
		synchronized (CollaborationEditingSteps.class) {
			if (this.instance.single("SELECT count(*)::text FROM persons WHERE name = 'dev-architect-metamodel'").equals("0")) {
				this.instance.person("dev-architect-metamodel", "active");
			}
		}
		String suffix = UUID.randomUUID().toString();
		this.instance.update("""
				INSERT INTO metatypes (config_id, name, abbreviation) VALUES ('00000000-0000-0000-0000-000000000001'::uuid,
				'Editing %s', 'ED')""".formatted(suffix));
		this.instance.update("""
				INSERT INTO viewpoints (id, name, notation, created_by) VALUES (gen_random_uuid(), 'Editing %s', 'bpmn2',
				(SELECT min(id) FROM persons))""".formatted(suffix));
		this.instance.update("""
				INSERT INTO viewpoint_metatypes (viewpoint_id, metatype_id) VALUES
				((SELECT id FROM viewpoints WHERE name = 'Editing %1$s'), (SELECT id FROM metatypes WHERE name = 'Editing %1$s'))"""
			.formatted(suffix));
		this.suffix = suffix;
		this.editingMetatype = "Editing " + suffix;
		this.strictMetatype = "Strict " + suffix;
		this.instance.update("""
				INSERT INTO metatypes (config_id, name, abbreviation) VALUES ('00000000-0000-0000-0000-000000000001'::uuid,
				'Strict %s', 'ST')""".formatted(suffix));
		this.instance.update("""
				INSERT INTO viewpoint_metatypes (viewpoint_id, metatype_id) VALUES
				((SELECT id FROM viewpoints WHERE name = 'Editing %1$s'), (SELECT id FROM metatypes WHERE name = 'Strict %1$s'))"""
			.formatted(suffix));
		this.note = property("Note", "text", this.editingMetatype, "optional");
		this.secret = property("Secret", "text", this.editingMetatype, "optional");
		this.instance.update("UPDATE property_definitions SET visibility_mode = 'role-restricted' WHERE id = '" + this.secret + "'");
		this.instance.update("INSERT INTO property_visibility_roles VALUES ('" + this.secret + "', 'enterprise-architect', 'read'), ('"
				+ this.secret + "', 'enterprise-architect', 'write')");
		this.owner = property("Owner", "string", this.strictMetatype, "mandatory");
		this.steward = property("Steward", "string", this.strictMetatype, "mandatory");
		for (String name : new String[] { first, second }) {
			this.instance.update("""
					INSERT INTO entities (metatype_id, name, created_by) VALUES ((SELECT id FROM metatypes WHERE name = 'Editing %s'),
					'%s', (SELECT min(id) FROM persons))""".formatted(suffix, name));
			this.entities.put(name, Integer.parseInt(this.instance.single(
					"SELECT max(id)::text FROM entities WHERE name = '" + name + "' AND metatype_id = (SELECT id FROM metatypes WHERE name = 'Editing "
							+ suffix + "')")));
		}
		String diagramName = "Editing " + suffix;
		this.instance.update("""
				INSERT INTO diagrams (name, viewpoint_id, created_by, updated_by) VALUES ('%s',
				(SELECT id FROM viewpoints WHERE name = 'Editing %s'), (SELECT min(id) FROM persons), (SELECT min(id) FROM persons))"""
			.formatted(diagramName, suffix));
		this.diagram = UUID.fromString(this.instance.single("SELECT id::text FROM diagrams WHERE name = '" + diagramName + "'"));
	}

	private UUID property(String name, String type, String metatype, String necessity) throws Exception {
		String id = this.instance.single("""
				INSERT INTO property_definitions (name, sql_column_name, data_type)
				VALUES ('%1$s %2$s', 'p_' || substr(md5('%1$s%2$s'), 1, 12), '%3$s') RETURNING id::text""".formatted(name, this.suffix, type));
		this.instance.update("""
				INSERT INTO metatype_property_mappings (metatype_id, property_def_id, necessity, valid_from, scope)
				VALUES ((SELECT id FROM metatypes WHERE name = '%s'), '%s', '%s', DATE '2026-01-01', 'organization')"""
			.formatted(metatype, id, necessity));
		return UUID.fromString(id);
	}

	@Given("Kurt, Franz and Michael have the diagram open for editing")
	public void open() {
		int port = URI.create(this.instance.url()).getPort();
		for (String name : new String[] { "Kurt", "Franz", "Michael" }) {
			CollaborationClient client = CollaborationClient.connect(Options.of(port, this.diagram, token(name)));
			this.clients.put(name, client);
			client.next("welcome");
		}
		StringBuilder ops = new StringBuilder();
		for (var entity : this.entities.entrySet()) {
			UUID shape = UUID.randomUUID();
			this.shapes.put(entity.getKey(), shape);
			ops.append(ops.isEmpty() ? "" : ",").append("{\"kind\":\"shape.add\",\"target\":\"").append(shape)
				.append("\",\"entityId\":").append(entity.getValue()).append(",\"x\":0,\"y\":0,\"width\":100,\"height\":40}");
		}
		int seq = this.clientSeq.merge("Kurt", 1, Integer::sum);
		this.clients.get("Kurt").send("{\"type\":\"ops\",\"clientSeq\":" + seq + ",\"ops\":[" + ops + "]}");
		assertThat(answer("Kurt").path("type").asString()).isEqualTo("ack");
		// every participant has seen the two shapes
		for (CollaborationClient client : this.clients.values()) {
			client.next("applied");
			client.next("applied");
		}
	}

	// When

	@When("Franz moves the shape {string} to {int} and {int}")
	public void franzMoves(String name, int x, int y) {
		send("Franz", move(this.shapes.get(name), x, y, null));
		assertThat(answer("Franz").path("type").asString()).isEqualTo("ack");
	}

	@When("Franz renames the entity {string} to {string} and Kurt moves its shape to {int} and {int}")
	public void renameAndMove(String entity, String newName, int x, int y) {
		send("Franz", rename(this.entities.get(entity), newName));
		send("Kurt", move(this.shapes.get(entity), x, y, null));
		assertThat(answer("Franz").path("type").asString()).isEqualTo("ack");
		assertThat(answer("Kurt").path("type").asString()).isEqualTo("ack");
	}

	private static String rename(int entityId, String name) {
		return "{\"kind\":\"entity.set\",\"target\":\"" + entityId + "\",\"attribute\":\"name\",\"value\":\"" + name + "\"}";
	}

	@When("Franz renames the entity {string} to {string} and then Kurt renames it to {string}")
	public void renameTwice(String entity, String first, String second) {
		send("Franz", rename(this.entities.get(entity), first));
		assertThat(answer("Franz").path("type").asString()).isEqualTo("ack");
		send("Kurt", rename(this.entities.get(entity), second));
		assertThat(answer("Kurt").path("type").asString()).isEqualTo("ack");
	}

	@When("Franz removes the shape {string} and Kurt then moves it to {int} and {int}")
	public void removeThenMove(String name, int x, int y) {
		send("Franz", "{\"kind\":\"shape.remove\",\"target\":\"" + this.shapes.get(name) + "\"}");
		assertThat(answer("Franz").path("type").asString()).isEqualTo("ack");
		send("Kurt", move(this.shapes.get(name), x, y, null));
		this.lastReject = answer("Kurt");
	}

	@When("Kurt moves the shape {string} to {int} and {int} and Franz moves it to {int} and {int}")
	public void movedByBoth(String name, int kx, int ky, int fx, int fy) {
		send("Kurt", move(this.shapes.get(name), kx, ky, null));
		this.lastMoveSeq = answer("Kurt").path("serverSeq").asLong();
		franzMoves(name, fx, fy);
	}

	@When("Kurt undoes his move")
	public void undo() {
		send("Kurt", move(this.shapes.get("CRM"), 0, 0, this.lastMoveSeq));
		this.lastReject = answer("Kurt");
	}

	@When("Kurt moves the shape {string} to {int} and {int} and undoes it")
	public void moveAndUndo(String name, int x, int y) {
		send("Kurt", move(this.shapes.get(name), x, y, null));
		this.lastMoveSeq = answer("Kurt").path("serverSeq").asLong();
		send("Kurt", move(this.shapes.get(name), 0, 0, this.lastMoveSeq));
		assertThat(answer("Kurt").path("type").asString()).isEqualTo("ack");
	}

	// Then

	private void sees(String name, int x, int y) {
		CollaborationClient client = this.clients.get(name);
		for (int i = 0; i < 20; i++) {
			JsonNode applied = client.next("applied");
			assertThat(applied).as("an applied message").isNotNull();
			JsonNode op = applied.path("op");
			if ("shape.set".equals(op.path("kind").asString()) && op.path("x").asInt() == x && op.path("y").asInt() == y) {
				return;
			}
		}
		throw new AssertionError(name + " did not see the move to " + x + " and " + y);
	}

	@Then("Kurt sees the move of {string} to {int} and {int} without reloading")
	public void kurtSees(String ignored, int x, int y) {
		sees("Kurt", x, y);
	}

	@Then("Michael sees the move of {string} to {int} and {int} without reloading")
	public void michaelSees(String ignored, int x, int y) {
		sees("Michael", x, y);
	}

	private String position(String name) throws Exception {
		return this.instance.single("SELECT x_pt::text || '/' || y_pt::text FROM diagram_shapes WHERE id = '" + this.shapes.get(name) + "'");
	}

	@Then("the position of {string} is stored as {int} and {int}")
	public void stored(String name, int x, int y) throws Exception {
		assertThat(position(name)).isEqualTo(x + ".00/" + y + ".00");
	}

	@Then("the entity {string} has the position {int} and {int}")
	public void entityPosition(String name, int x, int y) throws Exception {
		assertThat(this.instance.single("SELECT name FROM entities WHERE id = " + this.entities.get("ERP"))).isEqualTo(name);
		assertThat(position("ERP")).isEqualTo(x + ".00/" + y + ".00");
	}

	@Then("the entity is named {string} and the name {string} is in the operation log")
	public void named(String name, String logged) throws Exception {
		assertThat(this.instance.single("SELECT name FROM entities WHERE id = " + this.entities.get("ERP"))).isEqualTo(name);
		assertThat(this.instance.single("SELECT count(*)::text FROM diagram_operations WHERE target_id = '" + this.entities.get("ERP")
				+ "' AND attribute = 'name' AND new_value::text = '\"" + logged + "\"'")).isEqualTo("1");
	}

	@Then("the move of Kurt is rejected as deleted")
	public void rejectedAsDeleted() {
		assertThat(this.lastReject.path("type").asString()).isEqualTo("reject");
		assertThat(this.lastReject.path("code").asString()).isEqualTo("deleted");
	}

	@Then("the shape {string} no longer exists")
	public void gone(String name) throws Exception {
		assertThat(this.instance.single("SELECT count(*)::text FROM diagram_shapes WHERE id = '" + this.shapes.get(name)
				+ "'")).isEqualTo("0");
	}

	@Then("the undo is rejected as superseded")
	public void superseded() {
		assertThat(this.lastReject.path("code").asString()).isEqualTo("undo-superseded");
	}

	@Then("the shape {string} is at {int} and {int}")
	public void at(String name, int x, int y) throws Exception {
		stored(name, x, y);
	}

	@Then("the shape {string} is back at its first position")
	public void back(String name) throws Exception {
		stored(name, 0, 0);
	}

	@Then("when Michael tries to move the shape {string} his operation is rejected as forbidden")
	public void readerRejected(String name) {
		send("Michael", move(this.shapes.get(name), 5, 5, null));
		assertThat(answer("Michael").path("code").asString()).isEqualTo("forbidden");
	}

	// ---- AC6 ----

	private long personId(String name) throws Exception {
		return Long.parseLong(this.instance.single("SELECT id::text FROM persons WHERE name = '" + USERS.get(name) + "'"));
	}

	@When("Kurt moves the shape {string} three times within one minute, pauses for 3 minutes and then renames the entity {string} to {string}")
	public void threeMovesAndPause(String shape, String entity, String newName) throws Exception {
		// the placing of the shapes was the setup: its version is closed and left out of the history of the scenario
		this.setupSeq = Long.parseLong(this.instance.single("SELECT max(server_seq)::text FROM diagram_operations WHERE diagram_id = '" + this.diagram + "'"));
		this.instance.update("UPDATE diagram_versions SET closed_at = now(), close_reason = 'left' WHERE diagram_id = '" + this.diagram + "' AND closed_at IS NULL");
		for (int x : new int[] { 10, 20, 30 }) {
			send("Kurt", move(this.shapes.get(shape), x, x, null));
			assertThat(answer("Kurt").path("type").asString()).isEqualTo("ack");
		}
		// the pause: the open versions are as old as after 3 minutes without input
		this.instance.update("UPDATE diagram_versions SET opened_at = opened_at - interval '4 minutes', last_operation_at = last_operation_at - interval '4 minutes' WHERE diagram_id = '"
				+ this.diagram + "'");
		send("Kurt", rename(this.entities.get(entity), newName));
		assertThat(answer("Kurt").path("type").asString()).isEqualTo("ack");
	}

	private JsonNode history() throws Exception {
		HttpResponse<String> response = this.instance.get("/api/v1/diagrams/" + this.diagram + "/history", token("Kurt"));
		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
		return JsonMapper.shared().readTree(response.body()).path("versions");
	}

	@Then("the history of the diagram shows two versions by Kurt, one with {int} operations and one with {int}")
	public void kurtVersions(int first, int second) throws Exception {
		long kurt = personId("Kurt");
		java.util.List<Integer> counts = new java.util.ArrayList<>();
		for (JsonNode version : history()) {
			if (version.path("author").path("id").asLong() == kurt && version.path("firstSeq").asLong() > this.setupSeq) {
				counts.add(version.path("operationCount").asInt());
			}
		}
		assertThat(counts).containsExactlyInAnyOrder(first, second);
	}

	@Then("the history of the diagram shows a version by Franz")
	public void franzVersion() throws Exception {
		long franz = personId("Franz");
		boolean found = false;
		for (JsonNode version : history()) {
			found |= version.path("author").path("id").asLong() == franz;
		}
		assertThat(found).isTrue();
	}

	@Then("the audit trail holds {int} operations of Kurt on the diagram")
	public void audit(int count) throws Exception {
		long kurt = personId("Kurt");
		int layout = Integer.parseInt(this.instance.single("SELECT count(*)::text FROM audit.events WHERE event_type = 'diagram.operation-applied' AND actor_person_id = "
				+ kurt + " AND details ->> 'diagramId' = '" + this.diagram + "' AND (details ->> 'serverSeq')::bigint > " + this.setupSeq));
		int entity = Integer.parseInt(this.instance.single("SELECT count(*)::text FROM audit.events WHERE event_type = 'entity.updated' AND actor_person_id = "
				+ kurt + " AND target_id = '" + this.entities.get("ERP") + "'"));
		assertThat(layout + entity).isEqualTo(count);
	}

	// ---- AC8 ----

	@When("the last role with write permission of Franz is revoked")
	public void revoke() throws Exception {
		token("Franz");
		this.sessionRevoked = this.instance.single("SELECT s.id::text FROM sessions s JOIN persons p ON p.id = s.person_id WHERE p.name = '"
				+ USERS.get("Franz") + "' ORDER BY s.authenticated_at DESC LIMIT 1");
		this.instance.update("UPDATE session_idp_roles SET role_id = 'viewer' WHERE session_id = '" + this.sessionRevoked
				+ "'::uuid AND role_id = 'enterprise-architect'");
		this.instance.application().getBean(io.oea.app.security.PermissionResolver.class).evictAll();
	}

	@Then("Franz is told within {int} seconds that the canvas is read-only")
	public void readOnly(int seconds) {
		CollaborationClient client = this.clients.get("Franz");
		long end = System.nanoTime() + seconds * 1_000_000_000L;
		while (System.nanoTime() < end) {
			JsonNode message = client.next(java.time.Duration.ofMillis(200));
			if (message != null && "access".equals(message.path("type").asString())) {
				assertThat(message.path("canEdit").asBoolean()).isFalse();
				return;
			}
		}
		throw new AssertionError("no access message");
	}

	@Then("an operation Franz sends afterwards is rejected as forbidden and the shape {string} stays at its position")
	public void forbidden(String name) throws Exception {
		send("Franz", move(this.shapes.get(name), 9, 9, null));
		assertThat(answer("Franz").path("code").asString()).isEqualTo("forbidden");
		assertThat(position(name)).isEqualTo("0.00/0.00");
	}

	// ---- AC9 ----

	private String setSecret(int entityId, String value) {
		return "{\"kind\":\"entity.set\",\"target\":\"" + entityId + "\",\"attribute\":\"value:" + this.secret + "\",\"value\":\"" + value + "\"}";
	}

	@When("Kurt sets the secret value {string} of the entity {string}")
	public void setSecretValue(String value, String entity) {
		send("Kurt", setSecret(this.entities.get(entity), value));
		assertThat(answer("Kurt").path("type").asString()).isEqualTo("ack");
	}

	private JsonNode appliedValue(String name) {
		CollaborationClient client = this.clients.get(name);
		for (int i = 0; i < 20; i++) {
			JsonNode applied = client.next("applied");
			assertThat(applied).as("an applied message for " + name).isNotNull();
			if ("entity.set".equals(applied.path("op").path("kind").asString())) {
				return applied;
			}
		}
		throw new AssertionError("no entity.set for " + name);
	}

	@Then("Franz receives the value {string}")
	public void franzReceives(String value) {
		assertThat(appliedValue("Franz").path("op").path("value").asString()).isEqualTo(value);
	}

	@Then("Michael receives the secret value of {string} as restricted and the text {string} never reaches him")
	public void michaelRestricted(String entity, String text) {
		JsonNode applied = appliedValue("Michael");
		assertThat(applied.path("op").path("value").path("restricted").asBoolean()).isTrue();
		assertThat(applied.toString()).doesNotContain(text);
	}

	// ---- AC10 ----

	@When("the connection of Franz drops after he moved the shape {string} to {int} and {int}")
	public void drops(String name, int x, int y) {
		franzMoves(name, x, y);
		this.clients.get("Franz").close();
	}

	@When("Franz sends a move to {int} and {int} that never reaches the server")
	public void neverSent(int x, int y) {
		// the frame is lost with the connection: nothing is sent
	}

	@When("the connection of Franz returns")
	public void returns() throws Exception {
		this.reconnected = CollaborationClient.connect(Options.of(URI.create(this.instance.url()).getPort(), this.diagram, token("Franz")));
	}

	@Then("the welcome of Franz names the last operation stored for the diagram")
	public void welcome() throws Exception {
		JsonNode welcome = this.reconnected.next("welcome");
		assertThat(welcome.path("operationSeq").asLong()).isEqualTo(Long.parseLong(this.instance.single(
				"SELECT max(server_seq)::text FROM diagram_operations WHERE diagram_id = '" + this.diagram + "'")));
	}

	// ---- AC11 ----

	private UUID creationKey;

	private UUID creationShape;

	private int creationEntity;

	private long creationSeq;

	private long shapeSeq;

	private void createBilling(String name) {
		this.creationKey = UUID.randomUUID();
		this.creationShape = UUID.randomUUID();
		int seq = this.clientSeq.merge("Kurt", 1, Integer::sum);
		this.clients.get("Kurt").send("{\"type\":\"ops\",\"clientSeq\":" + seq + ",\"ops\":[{\"kind\":\"entity.create\",\"target\":\""
				+ this.creationKey + "\",\"newEntityKey\":\"" + this.creationKey + "\",\"metatypeId\":\"" + metatypeId(this.editingMetatype)
				+ "\",\"name\":\"" + name + "\"},{\"kind\":\"shape.add\",\"target\":\"" + this.creationShape + "\",\"newEntityKey\":\""
				+ this.creationKey + "\",\"x\":300,\"y\":300,\"width\":100,\"height\":40}]}");
		JsonNode ack = answer("Kurt");
		assertThat(ack.path("type").asString()).isEqualTo("ack");
		this.creationEntity = ack.path("created").path(this.creationKey.toString()).asInt();
		this.creationSeq = ack.path("serverSeq").asLong();
		this.shapeSeq = this.creationSeq + 1;
	}

	private String metatypeId(String name) {
		try {
			return this.instance.single("SELECT id::text FROM metatypes WHERE name = '" + name + "'");
		}
		catch (java.sql.SQLException ex) {
			throw new IllegalStateException(ex);
		}
	}

	private void undoCreation() {
		int seq = this.clientSeq.merge("Kurt", 1, Integer::sum);
		this.clients.get("Kurt").send("{\"type\":\"ops\",\"clientSeq\":" + seq + ",\"ops\":[{\"kind\":\"shape.remove\",\"target\":\""
				+ this.creationShape + "\",\"undoOf\":" + this.shapeSeq + "},{\"kind\":\"entity.delete\",\"target\":\"" + this.creationEntity
				+ "\",\"undoOf\":" + this.creationSeq + "}]}");
		this.lastReject = answer("Kurt");
	}

	@When("Kurt creates the entity {string} on the canvas and undoes the creation")
	public void createAndUndo(String name) {
		createBilling(name);
		undoCreation();
		assertThat(this.lastReject.path("type").asString()).isEqualTo("ack");
	}

	@Then("the entity {string} is deleted and has no shape")
	public void deletedWithoutShape(String name) throws Exception {
		assertThat(this.instance.single("SELECT (deleted_at IS NOT NULL)::text FROM entities WHERE id = " + this.creationEntity)).isEqualTo("true");
		assertThat(this.instance.single("SELECT count(*)::text FROM diagram_shapes WHERE id = '" + this.creationShape + "'")).isEqualTo("0");
	}

	@When("Kurt creates the entity {string} on the canvas and Franz renames it to {string}")
	public void createAndRename(String name, String other) {
		createBilling(name);
		send("Franz", rename(this.creationEntity, other));
		assertThat(answer("Franz").path("type").asString()).isEqualTo("ack");
	}

	@When("Kurt undoes the creation")
	public void kurtUndoesCreation() {
		undoCreation();
	}

	@Then("the entity {string} still exists with its shape")
	public void stillExists(String name) throws Exception {
		assertThat(this.instance.single("SELECT name FROM entities WHERE id = " + this.creationEntity + " AND deleted_at IS NULL")).isEqualTo(name);
		assertThat(this.instance.single("SELECT count(*)::text FROM diagram_shapes WHERE id = '" + this.creationShape + "'")).isEqualTo("1");
	}

	// ---- AC12 ----

	private int payroll;

	private long setupSeq;

	@Given("the entity {string} misses its two mandatory values")
	public void incomplete(String name) throws Exception {
		this.instance.update("INSERT INTO entities (metatype_id, name, created_by) VALUES ((SELECT id FROM metatypes WHERE name = '" + this.strictMetatype
				+ "'), '" + name + "', (SELECT min(id) FROM persons))");
		this.payroll = Integer.parseInt(this.instance.single("SELECT max(id)::text FROM entities WHERE name = '" + name + "'"));
		int seq = this.clientSeq.merge("Kurt", 1, Integer::sum);
		this.clients.get("Kurt").send("{\"type\":\"op\",\"clientSeq\":" + seq + ",\"op\":{\"kind\":\"shape.add\",\"target\":\"" + UUID.randomUUID()
				+ "\",\"entityId\":" + this.payroll + ",\"x\":400,\"y\":0,\"width\":100,\"height\":40}}");
		assertThat(answer("Kurt").path("type").asString()).isEqualTo("ack");
		for (CollaborationClient client : this.clients.values()) {
			client.next("applied");
		}
	}

	private String setValue(UUID property, String value) {
		return "{\"kind\":\"entity.set\",\"target\":\"" + this.payroll + "\",\"attribute\":\"value:" + property + "\",\"value\":\"" + value + "\"}";
	}

	@When("Franz sends the owner of {string} alone")
	public void ownerAlone(String name) {
		send("Franz", setValue(this.owner, "Anna"));
		this.lastReject = answer("Franz");
	}

	@Then("the request is rejected and {string} has no owner")
	public void noOwner(String name) throws Exception {
		assertThat(this.lastReject.path("type").asString()).isEqualTo("reject");
		assertThat(this.instance.single("SELECT count(*)::text FROM entity_property_values WHERE entity_id = " + this.payroll)).isEqualTo("0");
	}

	@When("Franz sends the owner and the steward of {string} in one batch")
	public void ownerAndSteward(String name) {
		int seq = this.clientSeq.merge("Franz", 1, Integer::sum);
		this.clients.get("Franz").send("{\"type\":\"ops\",\"clientSeq\":" + seq + ",\"ops\":[" + setValue(this.owner, "Anna") + ","
				+ setValue(this.steward, "Berta") + "]}");
		this.lastReject = answer("Franz");
	}

	@Then("both values of {string} are stored and Kurt sees them")
	public void bothStored(String name) throws Exception {
		assertThat(this.lastReject.path("type").asString()).isEqualTo("ack");
		assertThat(this.instance.single("SELECT count(*)::text FROM entity_property_values WHERE entity_id = " + this.payroll)).isEqualTo("2");
		CollaborationClient kurt = this.clients.get("Kurt");
		int seen = 0;
		for (int i = 0; i < 20 && seen < 2; i++) {
			JsonNode applied = kurt.next("applied");
			assertThat(applied).as("an applied message").isNotNull();
			if ("entity.set".equals(applied.path("op").path("kind").asString())) {
				seen++;
			}
		}
		assertThat(seen).isEqualTo(2);
	}

	// ---- AC13 ----

	private String tokenOfUpload;

	@When("Kurt uploads a note of {int} characters for the entity {string} and sets it by its token")
	public void upload(int length, String entity) throws Exception {
		String kurt = token("Kurt");
		String csrf = JsonMapper.shared().readTree(this.instance.get("/api/v1/me", kurt).body()).path("csrfToken").asString();
		String body = "{\"entityId\":" + this.entities.get(entity) + ",\"propertyDefId\":\"" + this.note + "\",\"value\":\"" + "n".repeat(length) + "\"}";
		HttpResponse<String> response = this.instance.send(HttpRequest.newBuilder(URI.create(this.instance.url() + "/api/v1/diagrams/" + this.diagram
				+ "/collaboration/values"))
			.header("Cookie", "__Host-OEA_SESSION=" + kurt)
			.header("X-XSRF-TOKEN", csrf)
			.header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString(body)));
		assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
		this.tokenOfUpload = JsonMapper.shared().readTree(response.body()).path("token").asString();
		send("Kurt", "{\"kind\":\"entity.set\",\"target\":\"" + this.entities.get(entity) + "\",\"attribute\":\"value:" + this.note
				+ "\",\"valueRef\":\"" + this.tokenOfUpload + "\"}");
		assertThat(answer("Kurt").path("type").asString()).isEqualTo("ack");
	}

	@Then("the note of {string} has {int} characters")
	public void noteLength(String entity, int length) throws Exception {
		assertThat(this.instance.single("SELECT length(value_text)::text FROM entity_property_values WHERE entity_id = " + this.entities.get(entity)
				+ " AND property_def_id = '" + this.note + "'")).isEqualTo(Integer.toString(length));
	}

	@Then("Franz sees the change of the note of {string} without the text")
	public void franzSeesNote(String entity) {
		JsonNode applied = appliedValue("Franz");
		assertThat(applied.path("op").path("value").asString()).hasSize(50000);
		assertThat(applied.path("op").has("valueRef")).isFalse();
	}


	// ---- US-163: drag positions (us-163-live-shape-movement) ----

	private static String dragMessage(UUID shape, String x, String y, String width, String height) {
		return "{\"type\":\"drag\",\"shapes\":[{\"id\":\"" + shape + "\",\"x\":" + x + ",\"y\":" + y + ",\"width\":" + width
				+ ",\"height\":" + height + "}]}";
	}

	/** The drag messages and the applied messages one participant received until the end of the drag, in order. */
	private final java.util.List<String> received = new java.util.ArrayList<>();

	private final java.util.List<JsonNode> relayed = new java.util.ArrayList<>();

	private void collect(String name) {
		this.received.clear();
		this.relayed.clear();
		CollaborationClient client = this.clients.get(name);
		for (int i = 0; i < 50; i++) {
			JsonNode message = client.next(java.time.Duration.ofSeconds(5));
			assertThat(message).as("a message before the end of the drag").isNotNull();
			String type = message.path("type").asString();
			if ("drag".equals(type)) {
				this.relayed.add(message);
				this.received.add(message.path("shapes").isEmpty() ? "end" : "drag");
				if (message.path("shapes").isEmpty()) {
					return;
				}
			}
			else if ("applied".equals(type)) {
				this.received.add("applied");
			}
		}
		throw new AssertionError("no end of the drag");
	}

	@When("Franz drags the shape {string} to 50 and 25, then to 150 and 75 and drops it at 200 and 100")
	public void franzDragsAndDrops(String name) {
		UUID shape = this.shapes.get(name);
		this.clients.get("Franz").send(dragMessage(shape, "50", "25", "100", "40"));
		this.clients.get("Franz").send(dragMessage(shape, "150", "75", "100", "40"));
		this.clients.get("Franz").send(dragMessage(shape, "200", "100", "100", "40"));
		send("Franz", move(shape, 200, 100, null));
		assertThat(answer("Franz").path("type").asString()).isEqualTo("ack");
		this.clients.get("Franz").send("{\"type\":\"drag\",\"shapes\":[]}");
	}

	@When("Franz resizes the shape {string} from the left edge to x 20 and width 180 and releases the handle")
	public void franzResizes(String name) {
		UUID shape = this.shapes.get(name);
		this.clients.get("Franz").send(dragMessage(shape, "-30", "0", "150", "40"));
		this.clients.get("Franz").send(dragMessage(shape, "20", "0", "180", "40"));
		send("Franz", "{\"kind\":\"shape.set\",\"target\":\"" + shape + "\",\"x\":20,\"width\":180}");
		assertThat(answer("Franz").path("type").asString()).isEqualTo("ack");
		this.clients.get("Franz").send("{\"type\":\"drag\",\"shapes\":[]}");
	}

	@Then("Kurt receives the geometry of {string} with the participant of Franz while Franz drags, then the move, then the end of the drag")
	public void kurtReceivesDrag(String name) {
		collect("Kurt");
		assertThat(this.received).containsExactly("drag", "drag", "drag", "applied", "end");
		assertThat(this.relayed.get(0).path("shapes").get(0).path("x").asInt()).isEqualTo(50);
		assertThat(this.relayed.get(1).path("shapes").get(0).path("x").asInt()).isEqualTo(150);
		assertThat(this.relayed.get(1).path("shapes").get(0).path("y").asInt()).isEqualTo(75);
		assertThat(this.relayed.get(1).path("shapes").get(0).path("id").asString()).isEqualTo(this.shapes.get(name).toString());
		assertThat(this.relayed.get(0).path("participantId").asString()).isNotEmpty();
	}

	@Then("Kurt receives the changed size of {string} during the drag of the handle")
	public void kurtReceivesResize(String name) {
		collect("Kurt");
		assertThat(this.received).containsExactly("drag", "drag", "applied", "end");
		JsonNode last = this.relayed.get(1).path("shapes").get(0);
		assertThat(last.path("x").asInt()).isEqualTo(20);
		assertThat(last.path("width").asInt()).isEqualTo(180);
	}

	@When("Franz sends 45 drag positions of the shape {string} over 2 seconds and drops it at 200 and 100")
	public void franzSendsMany(String name) throws Exception {
		UUID shape = this.shapes.get(name);
		this.operationsBefore = Integer.parseInt(this.instance.single("SELECT count(*)::text FROM diagram_operations WHERE diagram_id = '" + this.diagram + "'"));
		this.auditBefore = Integer.parseInt(this.instance.single("SELECT count(*)::text FROM audit.events"));
		for (int i = 1; i <= 45; i++) {
			this.clients.get("Franz").send(dragMessage(shape, String.valueOf(i * 4), "25", "100", "40"));
			if (i % 20 == 0) {
				Thread.sleep(1000);
			}
		}
		send("Franz", move(shape, 200, 100, null));
		assertThat(answer("Franz").path("type").asString()).isEqualTo("ack");
		this.clients.get("Franz").send("{\"type\":\"drag\",\"shapes\":[]}");
	}

	private int operationsBefore;

	private int auditBefore;

	@Then("the operation log holds only the two attributes of the drop and the audit trail one event for it")
	public void onlyTheDrop() throws Exception {
		// a message that is not rate limited, so the server has handled the drags before the check
		this.clients.get("Kurt").send("{\"type\":\"selection\",\"shapeIds\":[]}");
		assertThat(this.clients.get("Franz").next("selection")).isNotNull();
		assertThat(Integer.parseInt(this.instance.single("SELECT count(*)::text FROM diagram_operations WHERE diagram_id = '" + this.diagram + "'"))
				- this.operationsBefore).isEqualTo(2);
		assertThat(Integer.parseInt(this.instance.single("SELECT count(*)::text FROM audit.events")) - this.auditBefore).isEqualTo(1);
	}

	@When("Michael sends 12 valid drag positions of the shape {string}")
	public void michaelDrags(String name) {
		for (int i = 0; i < 12; i++) {
			this.clients.get("Michael").send(dragMessage(this.shapes.get(name), String.valueOf(i), "0", "100", "40"));
		}
		this.clients.get("Michael").send("{\"type\":\"drag\",\"shapes\":[]}");
		// a message that is not rate limited, so the server has handled the drags before the check
		this.clients.get("Michael").send("{\"type\":\"selection\",\"shapeIds\":[]}");
	}

	@Then("Kurt and Franz receive no drag position and the connection of Michael stays open")
	public void nobodyReceives() {
		for (String name : new String[] { "Kurt", "Franz" }) {
			CollaborationClient client = this.clients.get(name);
			assertThat(client.next("selection")).as("the marker reached " + name).isNotNull();
		}
		assertThat(this.clients.get("Michael").closeCode()).isEqualTo(-1);
	}

	// ---- US-164: the replay of changes made offline ----

	private long offlineBase;

	private JsonNode replayed;

	@Given("the connection of Franz is lost")
	public void connectionLost() throws Exception {
		this.offlineBase = Long.parseLong(this.instance.single("SELECT operation_seq::text FROM diagrams WHERE id = '" + this.diagram + "'"));
		this.clients.get("Franz").close();
	}

	@When("Kurt renames the entity {string} to {string} meanwhile")
	public void kurtRenamesMeanwhile(String entity, String name) {
		send("Kurt", rename(this.entities.get(entity), name));
		assertThat(answer("Kurt").path("type").asString()).isEqualTo("ack");
	}

	@When("Kurt moves the shape {string} to {int} and {int} meanwhile")
	public void kurtMovesMeanwhile(String name, int x, int y) {
		send("Kurt", move(this.shapes.get(name), x, y, null));
		assertThat(answer("Kurt").path("type").asString()).isEqualTo("ack");
	}

	private JsonNode replay(CollaborationClient client, long clientSeq, String... groups) {
		StringBuilder list = new StringBuilder();
		for (String group : groups) {
			list.append(list.isEmpty() ? "" : ",").append("{\"ops\":[").append(group).append("]}");
		}
		client.send("{\"type\":\"replay\",\"clientSeq\":" + clientSeq + ",\"baseSeq\":" + this.offlineBase + ",\"groups\":[" + list + "]}");
		long end = System.nanoTime() + 10_000_000_000L;
		while (System.nanoTime() < end) {
			JsonNode message = client.next(java.time.Duration.ofMillis(200));
			if (message != null && ("replayed".equals(message.path("type").asString()) || "reject".equals(message.path("type").asString()))) {
				return message;
			}
		}
		throw new AssertionError("no answer to the replay");
	}

	private CollaborationClient franzAgain() {
		this.reconnected = CollaborationClient.connect(Options.of(URI.create(this.instance.url()).getPort(), this.diagram, token("Franz")));
		this.reconnected.next("welcome");
		return this.reconnected;
	}

	@When("the connection of Franz returns and he replays his move of {string} to {int} and {int} and his new entity {string}")
	public void replayMoveAndEntity(String name, int x, int y, String entity) throws Exception {
		CollaborationClient franz = franzAgain();
		UUID key = UUID.randomUUID();
		String metatype = this.instance.single("SELECT id::text FROM metatypes WHERE name = '" + this.editingMetatype + "'");
		String create = "{\"kind\":\"entity.create\",\"target\":\"" + key + "\",\"newEntityKey\":\"" + key + "\",\"metatypeId\":\""
				+ metatype + "\",\"name\":\"" + entity + "\"},{\"kind\":\"shape.add\",\"target\":\"" + UUID.randomUUID()
				+ "\",\"newEntityKey\":\"" + key + "\",\"x\":0,\"y\":0,\"width\":100,\"height\":40}";
		this.replayed = replay(franz, 1, move(this.shapes.get(name), x, y, null), create);
	}

	@When("the connection of Franz returns and he replays his rename of the entity {string} to {string}")
	public void replayRename(String entity, String name) {
		this.replayed = replay(franzAgain(), 1, rename(this.entities.get(entity), name));
	}

	@Then("the replay applies both groups")
	public void bothApplied() {
		assertThat(this.replayed.path("type").asString()).as(this.replayed.toString()).isEqualTo("replayed");
		assertThat(this.replayed.path("results")).hasSize(2);
		this.replayed.path("results").forEach((result) -> assertThat(result.path("outcome").asString()).isEqualTo("applied"));
	}

	@Then("the entity {string} exists once")
	public void existsOnce(String name) throws Exception {
		assertThat(this.instance.single("SELECT count(*)::text FROM entities WHERE name = '" + name + "' AND metatype_id = (SELECT id FROM metatypes WHERE name = '"
				+ this.editingMetatype + "')")).isEqualTo("1");
	}

	@Then("the entity {string} is now named {string}")
	public void isNowNamed(String entity, String name) throws Exception {
		assertThat(this.instance.single("SELECT name FROM entities WHERE id = " + this.entities.get(entity))).isEqualTo(name);
	}

	@Then("the replay does not apply the group and names Kurt")
	public void notApplied() throws Exception {
		JsonNode result = this.replayed.path("results").get(0);
		assertThat(result.path("outcome").asString()).as(this.replayed.toString()).isEqualTo("conflict");
		String kurt = this.instance.single("""
				SELECT p.name FROM diagram_operations o JOIN persons p ON p.id = o.person_id
				WHERE o.diagram_id = '%s' AND o.kind = 'shape.set' ORDER BY o.server_seq DESC LIMIT 1""".formatted(this.diagram));
		assertThat(result.path("person").asString()).isEqualTo(kurt);
	}

	@Then("the entity {string} keeps the name {string}")
	public void keepsName(String entity, String name) throws Exception {
		isNowNamed(entity, name);
	}

	@When("Michael sends a replay of a move of the shape {string} to {int} and {int}")
	public void michaelReplays(String name, int x, int y) throws Exception {
		this.offlineBase = 0;
		this.replayed = replay(this.clients.get("Michael"), 1, move(this.shapes.get(name), x, y, null));
	}

	@Then("his replay is rejected as forbidden")
	public void replayForbidden() {
		assertThat(this.replayed.path("type").asString()).isEqualTo("reject");
		assertThat(this.replayed.path("code").asString()).isEqualTo("forbidden");
	}

	// ---- US-165: sticky notes and comment threads ----

	private UUID stickyNote;

	private String entitiesBeforeNotes;

	private JsonNode notesRejection;

	private String threadId;

	private String commentId;

	private int lastStatus;

	private HttpResponse<String> rest(String person, String method, String path, String body) throws Exception {
		String session = token(person);
		String csrf = JsonMapper.shared().readTree(this.instance.get("/api/v1/me", session).body()).path("csrfToken").asString();
		return this.instance.send(HttpRequest.newBuilder(URI.create(this.instance.url() + "/api/v1" + path))
			.header("Cookie", "__Host-OEA_SESSION=" + session)
			.header("X-XSRF-TOKEN", csrf)
			.header("Content-Type", "application/json")
			.method(method, (body == null) ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body)));
	}

	@When("Kurt places a note {string}, links it to the shape {string} and colours it blue")
	public void placesNote(String text, String shape) throws Exception {
		this.entitiesBeforeNotes = this.instance.single("SELECT count(*)::text FROM entities");
		this.stickyNote = UUID.randomUUID();
		send("Kurt", "{\"kind\":\"note.add\",\"target\":\"" + this.stickyNote + "\",\"text\":\"" + text
				+ "\",\"x\":300,\"y\":100,\"width\":160,\"height\":80}");
		assertThat(answer("Kurt").path("type").asString()).isEqualTo("ack");
		send("Kurt", "{\"kind\":\"note.link\",\"target\":\"" + this.stickyNote + "\",\"shapeId\":\"" + this.shapes.get(shape) + "\"}");
		assertThat(answer("Kurt").path("type").asString()).isEqualTo("ack");
		send("Kurt", "{\"kind\":\"note.set\",\"target\":\"" + this.stickyNote + "\",\"color\":\"blue\"}");
		assertThat(answer("Kurt").path("type").asString()).isEqualTo("ack");
	}

	@Then("Michael sees the three changes of the note live")
	public void michaelSeesNote() {
		CollaborationClient michael = this.clients.get("Michael");
		for (String kind : new String[] { "note.add", "note.link", "note.set" }) {
			assertThat(michael.next("applied").path("op").path("kind").asString()).isEqualTo(kind);
		}
	}

	@Then("the note is stored blue with a link to {string} and no entity was created")
	public void noteStored(String shape) throws Exception {
		assertThat(this.instance.single("SELECT color FROM diagram_notes WHERE id = '" + this.stickyNote + "'")).isEqualTo("blue");
		assertThat(this.instance.single("SELECT count(*)::text FROM diagram_note_links WHERE note_id = '" + this.stickyNote + "' AND shape_id = '"
				+ this.shapes.get(shape) + "'")).isEqualTo("1");
		assertThat(this.instance.single("SELECT count(*)::text FROM entities")).isEqualTo(this.entitiesBeforeNotes);
	}

	@When("Michael tries to place a note")
	public void michaelPlacesNote() {
		send("Michael", "{\"kind\":\"note.add\",\"target\":\"" + UUID.randomUUID()
				+ "\",\"text\":\"Nope\",\"x\":0,\"y\":0,\"width\":100,\"height\":50}");
		this.notesRejection = answer("Michael");
	}

	@Then("the note is rejected as forbidden and no note exists")
	public void noteForbidden() throws Exception {
		assertThat(this.notesRejection.path("type").asString()).isEqualTo("reject");
		assertThat(this.notesRejection.path("code").asString()).isEqualTo("forbidden");
		assertThat(this.instance.single("SELECT count(*)::text FROM diagram_notes WHERE diagram_id = '" + this.diagram + "'")).isEqualTo("0");
	}

	@When("Michael opens a thread on the shape {string} with the text {string} and mentions Kurt")
	public void opensThread(String shape, String text) throws Exception {
		String kurt = this.instance.single("SELECT id::text FROM persons WHERE name = 'dev-architect'");
		HttpResponse<String> response = rest("Michael", "POST", "/diagrams/" + this.diagram + "/threads",
				"{\"anchor\":{\"kind\":\"shape\",\"targetId\":\"" + this.shapes.get(shape) + "\",\"x\":0,\"y\":0},\"text\":\"" + text
						+ "\",\"mentions\":[" + kurt + "]}");
		this.lastStatus = response.statusCode();
		assertThat(this.lastStatus).as(response.body()).isEqualTo(201);
		JsonNode thread = JsonMapper.shared().readTree(response.body());
		this.threadId = thread.path("id").asString();
		this.commentId = thread.path("comments").get(0).path("id").asString();
	}

	@Then("Kurt receives the thread live and a notification that he was mentioned")
	public void kurtReceivesThread() throws Exception {
		JsonNode message = this.clients.get("Kurt").next("thread");
		assertThat(message.path("thread").path("id").asString()).isEqualTo(this.threadId);
		assertThat(this.instance.single("SELECT count(*)::text FROM notifications WHERE kind = 'comment-mentioned' AND payload ->> 'threadId' = '"
				+ this.threadId + "'")).isEqualTo("1");
	}

	@When("Kurt tries to edit the comment of Michael")
	public void kurtEdits() throws Exception {
		this.lastStatus = rest("Kurt", "POST", "/diagrams/" + this.diagram + "/threads/" + this.threadId + "/comments/" + this.commentId + "/edit",
				"{\"text\":\"Hijacked\",\"mentions\":[]}").statusCode();
	}

	@Then("the edit is rejected with 403 and the comment keeps its text {string}")
	public void editRejected(String text) throws Exception {
		assertThat(this.lastStatus).isEqualTo(403);
		assertThat(this.instance.single("SELECT text FROM thread_comments WHERE id = '" + this.commentId + "'")).isEqualTo(text);
	}

	@When("Kurt removes the shape {string} from the diagram")
	public void kurtRemoves(String shape) {
		send("Kurt", "{\"kind\":\"shape.remove\",\"target\":\"" + this.shapes.get(shape) + "\"}");
		assertThat(answer("Kurt").path("type").asString()).isEqualTo("ack");
	}

	@Then("the thread of Michael stays at the top right corner of the removed shape marked detached")
	public void threadDetached() throws Exception {
		JsonNode thread = JsonMapper.shared()
			.readTree(rest("Michael", "GET", "/diagrams/" + this.diagram + "/threads/" + this.threadId, null).body());
		assertThat(thread.path("detached").asBoolean()).isTrue();
		assertThat(thread.path("anchor").path("x").asDouble()).isEqualTo(100.0);
		assertThat(thread.path("anchor").path("y").asDouble()).isEqualTo(0.0);
	}

	// ---- US-166 checkpoints ----

	private final Map<String, String> checkpointIds = new HashMap<>();

	private HttpResponse<String> checkpointResponse;

	private HttpResponse<String> staleResponse;

	private String stalePreviewBody;

	private String stalePreviewVersion;

	private HttpResponse<String> checkpoint(String person, String name) throws Exception {
		this.checkpointResponse = rest(person, "POST", "/diagrams/" + this.diagram + "/checkpoints",
				"{\"name\":\"" + name + "\"}");
		if (this.checkpointResponse.statusCode() == 201) {
			this.checkpointIds.put(name, JsonMapper.shared().readTree(this.checkpointResponse.body()).path("id").asString());
		}
		return this.checkpointResponse;
	}

	@When("Kurt names the current state {string}")
	public void kurtNames(String name) throws Exception {
		checkpoint("Kurt", name);
	}

	@When("Michael names the current state {string}")
	public void michaelNames(String name) throws Exception {
		checkpoint("Michael", name);
	}

	@Then("the checkpoint answer is {int}")
	public void checkpointAnswer(int status) {
		assertThat((this.staleResponse != null) ? this.staleResponse.statusCode() : this.checkpointResponse.statusCode())
			.as((this.staleResponse != null) ? this.staleResponse.body() : this.checkpointResponse.body())
			.isEqualTo(status);
	}

	@Then("the checkpoint list names {string} with the position of the state")
	public void checkpointListed(String name) throws Exception {
		JsonNode list = JsonMapper.shared().readTree(rest("Kurt", "GET", "/diagrams/" + this.diagram + "/checkpoints", null).body());
		JsonNode items = list.has("items") ? list.path("items") : list;
		boolean found = false;
		for (JsonNode item : items) {
			if (name.equals(item.path("name").asString())) {
				found = true;
				assertThat(item.path("operationSeq").asLong()).isGreaterThan(0);
			}
		}
		assertThat(found).as(list.toString()).isTrue();
	}

	@Then("one {string} audit event exists for the diagram")
	public void auditEvent(String type) throws Exception {
		assertThat(this.instance.single("SELECT count(*)::text FROM audit.events WHERE event_type = '" + type + "' AND target_id = '"
				+ this.diagram + "'")).isEqualTo("1");
	}

	@Then("Michael compares the checkpoint {string} and gets {int}")
	public void michaelCompares(String name, int status) throws Exception {
		assertThat(rest("Michael", "GET", "/diagrams/" + this.diagram + "/comparison?checkpointId=" + this.checkpointIds.get(name), null)
			.statusCode()).isEqualTo(status);
	}

	private JsonNode comparison;

	@When("Michael compares the checkpoint {string}")
	public void compare(String name) throws Exception {
		HttpResponse<String> response = rest("Michael", "GET", "/diagrams/" + this.diagram + "/comparison?checkpointId="
				+ this.checkpointIds.get(name), null);
		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
		this.comparison = JsonMapper.shared().readTree(response.body());
	}

	@Then("the comparison names one moved shape")
	public void comparisonMoved() {
		assertThat(this.comparison.path("shapes")).hasSize(1);
		assertThat(this.comparison.path("shapes").get(0).path("change").asString()).isEqualTo("moved");
	}

	private JsonNode preview(String name) throws Exception {
		HttpResponse<String> response = rest("Kurt", "POST", "/diagrams/" + this.diagram + "/restore-state/preview",
				"{\"checkpointId\":\"" + this.checkpointIds.get(name) + "\"}");
		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
		return JsonMapper.shared().readTree(response.body());
	}

	private HttpResponse<String> restoreWith(String name, JsonNode preview) throws Exception {
		String csrf = JsonMapper.shared().readTree(this.instance.get("/api/v1/me", token("Kurt")).body()).path("csrfToken").asString();
		return this.instance.send(HttpRequest.newBuilder(URI.create(this.instance.url() + "/api/v1/diagrams/" + this.diagram
				+ "/restore-state"))
			.header("Cookie", "__Host-OEA_SESSION=" + token("Kurt"))
			.header("X-XSRF-TOKEN", csrf)
			.header("Content-Type", "application/json")
			.header("If-Match", "\"" + preview.path("diagramVersion").asLong() + "\"")
			.POST(HttpRequest.BodyPublishers.ofString("{\"checkpointId\":\"" + this.checkpointIds.get(name) + "\",\"previewDigest\":\""
					+ preview.path("previewDigest").asString() + "\"}")));
	}

	@When("Kurt restores the checkpoint {string} after its preview")
	public void restore(String name) throws Exception {
		HttpResponse<String> response = restoreWith(name, preview(name));
		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
	}

	private JsonNode oldPreview;

	@When("Kurt previews the checkpoint {string} and Franz moves the shape {string} to {int} and {int}")
	public void previewThenMove(String name, String shape, int x, int y) throws Exception {
		this.oldPreview = preview(name);
		franzMoves(shape, x, y);
	}

	@When("Kurt restores with the old preview")
	public void restoreOld() throws Exception {
		this.staleResponse = restoreWith(this.checkpointIds.keySet().iterator().next(), this.oldPreview);
	}

	@Then("the shape {string} is stored at {int} and {int}")
	public void shapeStored(String shape, int x, int y) throws Exception {
		assertThat(this.instance.single("SELECT x_pt::int || ',' || y_pt::int FROM diagram_shapes WHERE id = '" + this.shapes.get(shape) + "'"))
			.isEqualTo(x + "," + y);
	}

	@Then("Michael receives the restored message")
	public void michaelRestored() {
		assertThat(this.clients.get("Michael").next("restored").path("type").asString()).isEqualTo("restored");
	}
}
