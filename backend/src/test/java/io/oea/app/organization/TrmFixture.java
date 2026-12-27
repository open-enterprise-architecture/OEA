package io.oea.app.organization;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.testsupport.auth.TestPrincipals.TestSession;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Calls and setup shared by the integration tests of the TRM categories (us-115-trm-categories): categories created
 * and updated through the contract operations, assignments and classifications written through the batch.
 */
final class TrmFixture {

	static final String TRM = "/api/v1/continuum/trm";

	private final Api api;

	private final JdbcTemplate jdbc;

	private final ContinuumFixture continuum;

	private final TestSession writer;

	TrmFixture(Api api, JdbcTemplate jdbc, ContinuumFixture continuum, TestSession writer) {
		this.api = api;
		this.jdbc = jdbc;
		this.continuum = continuum;
		this.writer = writer;
	}

	/** Creates a category under the parent (none when {@code null}); its ID. */
	int category(String name, Integer parent) {
		return this.api.created(createCategory(name, parent)).path("entityId").asInt();
	}

	MvcTestResult createCategory(String name, Integer parent) {
		ObjectNode body = Api.object().put("name", name).put("description", "");
		if (parent != null) {
			body.put("parentEntityId", parent);
		}
		return this.api.post(TRM, body, this.writer);
	}

	/** The body of an update that keeps everything of the category and sets the lists. */
	ObjectNode update(JsonNode category, Integer preferred, List<Integer> accepted, List<Integer> deprecated) {
		ObjectNode body = Api.object().put("name", category.path("name").asString())
			.put("description", category.path("description").asString())
			.put("evaluationCriteria", category.path("evaluationCriteria").isNull() ? "" : category.path("evaluationCriteria").asString());
		if (preferred == null) {
			body.putNull("preferredStandardId");
		}
		else {
			body.put("preferredStandardId", preferred);
		}
		ArrayNode a = body.putArray("acceptedAlternativeIds");
		accepted.forEach(a::add);
		ArrayNode d = body.putArray("deprecatedOptionIds");
		deprecated.forEach(d::add);
		return body;
	}

	JsonNode get(int id) {
		return this.api.ok(this.api.get(TRM + "/" + id, this.writer));
	}

	/** Saves the lists of the category as the writer; the result. */
	MvcTestResult assign(int category, Integer preferred, List<Integer> accepted, List<Integer> deprecated) {
		return assign(this.writer, category, preferred, accepted, deprecated);
	}

	MvcTestResult assign(TestSession session, int category, Integer preferred, List<Integer> accepted,
			List<Integer> deprecated) {
		JsonNode current = get(category);
		return this.api.put(TRM + "/" + category, update(current, preferred, accepted, deprecated), session,
				"\"" + current.path("version").asInt() + "\"");
	}

	/** Saves the lists and expects 200. */
	void assignOk(int category, Integer preferred, List<Integer> accepted, List<Integer> deprecated) {
		this.api.ok(assign(category, preferred, accepted, deprecated));
	}

	int classify(int entity, int category) {
		return this.continuum.connection("Classified In", entity, category);
	}

	/** A connection of one of the three assignment types between the category and the SBB; its ID. */
	int assignment(String type, int category, int sbb) {
		return this.continuum.connection(type, category, sbb);
	}

	MvcTestResult connect(String type, int category, int sbb) {
		return this.continuum.connect(type, category, sbb);
	}

	/** Deletes the entity with its current version as the writer. */
	void delete(int entity) {
		MvcTestResult result = this.api.call(HttpMethod.DELETE, "/api/v1/entities/" + entity, null, this.writer,
				"\"" + version(entity) + "\"");
		assertThat(Api.status(result)).as(() -> Api.content(result)).isEqualTo(200);
	}

	int version(int entity) {
		return this.jdbc.queryForObject("SELECT version FROM entities WHERE id = ?", Integer.class, entity);
	}

	boolean deleted(int entity) {
		return this.jdbc.queryForObject("SELECT deleted_at IS NOT NULL FROM entities WHERE id = ?", Boolean.class,
				entity);
	}

	Integer parent(int entity) {
		return this.jdbc.queryForObject("SELECT parent_entity_id FROM entities WHERE id = ?", Integer.class, entity);
	}

	/** Sets the review date of the category directly in the property column. */
	void reviewed(int category, String date) {
		this.jdbc.update("""
				INSERT INTO entity_property_values (entity_id, property_def_id, value_date)
				SELECT ?, id, ?::date FROM property_definitions WHERE name = 'Last Reviewed'
				ON CONFLICT (entity_id, property_def_id) DO UPDATE SET value_date = EXCLUDED.value_date""", category, date);
	}

	/** An open issue of a solution on the entity: the writes of it are rejected with 409. */
	void block(int entity) {
		String solution = this.jdbc.queryForObject("""
				INSERT INTO solutions (id, name, owner_id, created_by, status)
				VALUES (gen_random_uuid(), 'Blocking ' || ?, (SELECT min(id) FROM persons), (SELECT min(id) FROM persons), 'draft')
				RETURNING id::text""", String.class, Api.id());
		String property = this.jdbc.queryForObject("""
				INSERT INTO property_definitions (name, sql_column_name, data_type)
				VALUES ('Gone ' || ?, 'p_' || substr(md5(?), 1, 12), 'string') RETURNING id::text""", String.class, Api.id(),
				Api.id());
		this.jdbc.update("""
				INSERT INTO solution_open_issues (id, solution_id, entity_id, field, property_def_id, kind, kept_value)
				VALUES (gen_random_uuid(), ?::uuid, ?, ?, ?::uuid, 'not-in-metamodel', 'kept')""", solution, entity, property,
				property);
	}

	/** SBBs created in one batch; their IDs. */
	List<Integer> sbbs(String prefix, int count) {
		ObjectNode body = Api.object().put("atomic", true);
		ArrayNode items = body.putArray("entities");
		for (int i = 0; i < count; i++) {
			items.add(this.continuum.sbbItem(prefix + i, "approved"));
		}
		JsonNode result = this.api.ok(this.api.post("/api/v1/entities/batch", body, this.writer));
		return result.path("items").valueStream().map((item) -> item.path("id").asInt()).toList();
	}

	/** A diagram of the continuum viewpoint; its ID. */
	String diagram() {
		String viewpoint = this.jdbc.queryForObject("SELECT id::text FROM viewpoints WHERE name = 'Enterprise Continuum'",
				String.class);
		return this.api.created(this.api.post("/api/v1/diagrams",
				Api.object().put("name", "Trm " + Api.id()).put("viewpointId", viewpoint), this.writer))
			.path("id")
			.asString();
	}

	private ObjectNode shape(ObjectNode body, int entityId, double x) {
		String id = Api.id();
		((ArrayNode) body.path("shapes")).add(Api.object().put("id", id).put("entityId", entityId)
			.put("x", BigDecimal.valueOf(x)).put("y", BigDecimal.ZERO).put("width", BigDecimal.valueOf(100))
			.put("height", BigDecimal.valueOf(60)));
		return Api.object().put("shape", id);
	}

	private MvcTestResult save(String diagram, ObjectNode body) {
		int version = this.jdbc.queryForObject("SELECT version FROM diagrams WHERE id = ?::uuid", Integer.class, diagram);
		return this.api.put("/api/v1/views/diagrams/" + diagram, body, this.writer, "\"" + version + "\"");
	}

	/** The save of a diagram with the entity under the parent (none when {@code null}). */
	MvcTestResult saveParent(int entity, Integer parent) {
		ObjectNode body = Api.object();
		body.putArray("shapes");
		shape(body, entity, 0);
		ObjectNode change = Api.object().put("entityId", entity).put("expectedVersion", version(entity));
		if (parent != null) {
			shape(body, parent, 200);
			change.put("parentEntityId", parent);
		}
		body.putArray("parentChanges").add(change);
		return save(diagram(), body);
	}

	/** The save of a diagram with a new connection of the type. */
	MvcTestResult saveConnection(String type, int source, int target) {
		ObjectNode body = Api.object();
		body.putArray("shapes");
		String shapeSource = shape(body, source, 0).path("shape").asString();
		String shapeTarget = shape(body, target, 200).path("shape").asString();
		String key = Api.id();
		body.putArray("newConnections").add(Api.object().put("key", key).put("metatypeId", this.continuum.metatype(type)));
		body.putArray("edges").add(Api.object().put("id", Api.id()).put("newConnectionKey", key)
			.put("sourceShapeId", shapeSource).put("targetShapeId", shapeTarget).put("routing", "straight")
			.<ObjectNode>set("points", tools.jackson.databind.json.JsonMapper.shared().createArrayNode()));
		return save(diagram(), body);
	}

	/** The undelete of the entity with its current version. */
	MvcTestResult undelete(int entity) {
		return this.api.call(HttpMethod.POST, "/api/v1/entities/" + entity + "/undelete", null, this.writer,
				"\"" + version(entity) + "\"");
	}

	/** A structuring aid under the parent (none when {@code null}); the answer. */
	MvcTestResult structuringAid(String name, Integer parent) {
		ObjectNode body = Api.object().put("name", name);
		if (parent != null) {
			body.put("parentEntityId", parent);
		}
		return this.api.post("/api/v1/structuring-aids", body, this.writer);
	}

	/** A category written directly into the tables, for tests that need many of them; its ID. */
	int sqlCategory(String name) {
		return this.jdbc.queryForObject("""
				INSERT INTO entities (metatype_id, name, created_by)
				SELECT ?::uuid, ?, (SELECT min(id) FROM persons) RETURNING id""", Integer.class,
				this.continuum.metatype("TRM Category"), name);
	}

	/** A connection of the type written directly into the tables; the ID of the connection. */
	int sqlConnection(String type, int source, int target) {
		int id = this.jdbc.queryForObject("""
				INSERT INTO entities (metatype_id, name, created_by)
				SELECT ?::uuid, ?, (SELECT min(id) FROM persons) RETURNING id""", Integer.class,
				this.continuum.metatype(type), type);
		this.jdbc.update("INSERT INTO entity_connections (entity_id, source_entity_id, target_entity_id) VALUES (?, ?, ?)", id,
				source, target);
		return id;
	}

	MvcTestResult setParent(TestSession session, int entity, Integer parent) {
		ObjectNode body = Api.object();
		if (parent == null) {
			body.putNull("parentEntityId");
		}
		else {
			body.put("parentEntityId", parent);
		}
		return this.api.put("/api/v1/entities/" + entity + "/parent", body, session, "\"" + version(entity) + "\"");
	}

}
