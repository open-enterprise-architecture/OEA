package io.oea.app.organization;

import io.oea.testsupport.auth.TestPrincipals.TestSession;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Setup and calls shared by the integration tests of the continuum (us-107-continuum-building-blocks): the shipped
 * continuum package and the TOGAF package imported, building blocks written through the batch with the properties the
 * package makes mandatory.
 */
final class ContinuumFixture {

	static final String CONTINUUM = "oea-starter-continuum";

	static final String TOGAF = "oea-starter-togaf-classic";

	static final String MODEL = "/api/v1/metamodel/continuum-model";

	private final Api api;

	private final JdbcTemplate jdbc;

	private final TestSession admin;

	private final TestSession writer;

	ContinuumFixture(Api api, JdbcTemplate jdbc, TestSession admin, TestSession writer) {
		this.api = api;
		this.jdbc = jdbc;
		this.admin = admin;
		this.writer = writer;
	}

	/** Imports the continuum and the TOGAF package once per database. */
	void importPackages() {
		for (String id : List.of(TOGAF, CONTINUUM)) {
			if (this.jdbc.queryForObject("SELECT count(*) FROM metatypes WHERE source_package_id = ?", Integer.class,
					id) == 0) {
				this.api.ok(this.api.post("/api/v1/metamodel/starter-packages/" + id + "/import", null, this.admin));
			}
		}
	}

	String metatype(String name) {
		return this.jdbc.queryForObject("SELECT id::text FROM metatypes WHERE name = ?", String.class, name);
	}

	String property(String name) {
		return this.jdbc.queryForObject("SELECT id::text FROM property_definitions WHERE name = ?", String.class, name);
	}

	/** The ID of an enum value of the property. */
	String value(String property, String value) {
		return this.jdbc.queryForObject("""
				SELECT v.id::text FROM property_enum_values v JOIN property_definitions d ON d.id = v.property_def_id
				WHERE d.name = ? AND v.value = ?""", String.class, property, value);
	}

	/** The properties of an ABB: level, maturity "established" and governance status "proposed". */
	ObjectNode abbItem(String name, String level, String industry) {
		ObjectNode item = Api.object().put("name", name).put("metatypeId", metatype("Architecture Building Block"));
		ArrayNode properties = item.putArray("properties");
		properties.add(property("Continuum Level", level));
		properties.add(property("Maturity Level", "established"));
		properties.add(property("ABB Governance Status", "proposed"));
		if (industry != null) {
			properties.add(property("Industry", industry));
		}
		return item;
	}

	ObjectNode sbbItem(String name, String status) {
		ObjectNode item = Api.object().put("name", name).put("metatypeId", metatype("Solution Building Block"));
		ArrayNode properties = item.putArray("properties");
		if (status != null) {
			properties.add(property("SBB Governance Status", status));
		}
		return item;
	}

	/** A pattern with its problem (none when {@code null}) and optionally its solution. */
	ObjectNode patternItem(String name, String problem, String solution) {
		ObjectNode item = Api.object().put("name", name).put("metatypeId", metatype("Architecture Pattern"));
		ArrayNode properties = item.putArray("properties");
		if (problem != null) {
			properties.add(property("Pattern Problem", problem));
		}
		if (solution != null) {
			properties.add(property("Pattern Solution", solution));
		}
		return item;
	}

	/** A reference architecture with level, maturity "established", the architecture status and optionally an industry. */
	ObjectNode referenceItem(String name, String level, String status, String industry) {
		ObjectNode item = Api.object().put("name", name).put("metatypeId", metatype("Reference Architecture"));
		ArrayNode properties = item.putArray("properties");
		properties.add(property("Continuum Level", level));
		properties.add(property("Maturity Level", "established"));
		properties.add(property("ABB Governance Status", status));
		if (industry != null) {
			properties.add(property("Industry", industry));
		}
		return item;
	}

	/** Creates a pattern with a problem; its ID. */
	int pattern(String name) {
		ObjectNode body = Api.object().put("atomic", true);
		body.putArray("entities").add(patternItem(name, "A problem to solve", null));
		return this.api.ok(this.api.post("/api/v1/entities/batch", body, this.writer)).path("items").get(0).path("id")
			.asInt();
	}

	/** Creates a reference architecture of the level "organization" with the status; its ID. */
	int reference(String name, String status) {
		ObjectNode body = Api.object().put("atomic", true);
		body.putArray("entities").add(referenceItem(name, "organization", status, null));
		return this.api.ok(this.api.post("/api/v1/entities/batch", body, this.writer)).path("items").get(0).path("id")
			.asInt();
	}

	ObjectNode property(String name, String value) {
		return Api.object().put("propertyDefId", property(name)).put("value", value);
	}

	/** Creates an ABB of the level "organization"; its ID. */
	int abb(String name) {
		return abb(name, "organization", null);
	}

	int abb(String name, String level, String industry) {
		ObjectNode body = Api.object().put("atomic", true);
		body.putArray("entities").add(abbItem(name, level, industry));
		return this.api.ok(this.api.post("/api/v1/entities/batch", body, this.writer)).path("items").get(0).path("id")
			.asInt();
	}

	int sbb(String name, String status) {
		ObjectNode body = Api.object().put("atomic", true);
		body.putArray("entities").add(sbbItem(name, status));
		return this.api.ok(this.api.post("/api/v1/entities/batch", body, this.writer)).path("items").get(0).path("id")
			.asInt();
	}

	MvcTestResult connect(String type, int source, int target) {
		return this.api.writeConnection(this.writer, metatype(type), source, target);
	}

	/** The connections of the type from the source to each target, written in one batch. */
	void connections(String type, int source, List<Integer> targets) {
		ObjectNode body = Api.object().put("atomic", true);
		ArrayNode connections = body.putArray("connections");
		for (int target : targets) {
			connections.add(Api.object().put("connectionMetatypeId", metatype(type)).put("sourceId", source)
				.put("targetId", target));
		}
		this.api.ok(this.api.post("/api/v1/entities/batch", body, this.writer));
	}

	int connection(String type, int source, int target) {
		return this.api.ok(connect(type, source, target)).path("items").get(0).path("id").asInt();
	}

	/** The codes of the errors of a 422 of the batch or of the single item of a 200. */
	static List<String> codes(MvcTestResult result) {
		JsonNode body = Api.body(result);
		JsonNode errors = body.has("errors") ? body.path("errors") : body.path("items").get(0).path("errors");
		return errors.valueStream().map((error) -> error.path("code").asString()).toList();
	}

	static List<String> messages(MvcTestResult result) {
		JsonNode body = Api.body(result);
		JsonNode errors = body.has("errors") ? body.path("errors") : body.path("items").get(0).path("errors");
		return errors.valueStream().map((error) -> error.path("message").asString()).toList();
	}

	static List<String> fields(MvcTestResult result) {
		JsonNode body = Api.body(result);
		JsonNode errors = body.has("errors") ? body.path("errors") : body.path("items").get(0).path("errors");
		return errors.valueStream().map((error) -> error.path("field").asString()).toList();
	}

}
