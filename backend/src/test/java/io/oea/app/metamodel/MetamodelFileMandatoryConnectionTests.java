package io.oea.app.metamodel;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** Spec metamodel/mandatory-connections, "Rules in the metamodel file" (US-189 AC6, design D7). */
class MetamodelFileMandatoryConnectionTests extends MetamodelFileImportBase {

	private UUID domain;

	private UUID link;

	private UUID rule;

	private UUID application;

	private void build() {
		String suffix = unique();
		this.application = idOf("metatypes", "Application Component");
		this.domain = metatype("File Domain " + suffix, false, null);
		this.link = metatype("File Link " + suffix, true, null);
		this.rule = rule(this.domain, this.link, "incoming", this.application);
	}

	private UUID rule(UUID type, UUID connection, String direction, UUID other) {
		UUID id = UUID.randomUUID();
		this.jdbc.update("""
				INSERT INTO metatype_mandatory_connections (id, metatype_id, connection_metatype_id, direction, other_metatype_id)
				VALUES (?, ?, ?, ?, ?)""", id, type, connection, direction, other);
		return id;
	}

	private void remove(boolean types) {
		this.jdbc.update("DELETE FROM metatype_mandatory_connections");
		if (types) {
			this.jdbc.update("DELETE FROM metatypes WHERE id IN (?, ?)", this.domain, this.link);
		}
	}

	private int rules() {
		return this.jdbc.queryForObject("SELECT count(*) FROM metatype_mandatory_connections", Integer.class);
	}

	@ParameterizedTest
	@CsvSource({ "yaml,all", "json,all", "yaml,organization", "json,organization" })
	void aRuleIsExportedUnchangedInItsInstanceAndImportedWhereItIsMissing(String format, String content) {
		remove(false);
		build();
		byte[] file = exported(format, content);
		JsonNode rules = (format.equals("json") ? JsonMapper.shared().readTree(file) : yaml(file))
			.path("mandatoryConnections");
		assertThat(rules).hasSize(1);
		assertThat(rules.get(0).path("direction").asString()).isEqualTo("incoming");
		assertThat(entry(json(preview("m." + format, file)), key()).path("status").asString()).isEqualTo("unchanged");

		remove(true);
		MvcTestResult imported = importAll("m." + format, file);
		assertThat(imported.getResponse().getStatus()).as(() -> content(imported)).isEqualTo(200);
		assertThat(this.jdbc.queryForObject("""
				SELECT count(*) FROM metatype_mandatory_connections WHERE id = ? AND metatype_id = ?
				AND connection_metatype_id = ? AND direction = 'incoming' AND other_metatype_id = ?""", Integer.class,
				this.rule, this.domain, this.link, this.application)).isOne();
	}

	@Test
	void aRuleWithoutItsNewTypeIsRejected() {
		remove(false);
		build();
		byte[] file = exported("json", "all");
		remove(true);
		JsonNode preview = json(preview("m.json", file));
		MvcTestResult refused = importFile("m.json", file, preview.path("fingerprint").asString(), List.of(key()));
		assertThat(refused.getResponse().getStatus()).as(() -> content(refused)).isEqualTo(422);
		assertThat(rules()).isZero();
	}

	@Test
	void anImportAddsAndNeverDeletesAndTheSameRuleWithAnotherIdIsUnchanged() {
		remove(false);
		build();
		UUID added = rule(this.domain, this.link, "outgoing", null);
		byte[] file = exported("json", "all");
		remove(false);
		UUID own = rule(this.domain, this.link, "incoming", this.application);
		UUID extra = rule(this.domain, this.link, "incoming", null);
		assertThat(entry(json(preview("m.json", file)), key()).path("status").asString()).isEqualTo("unchanged");
		assertThat(importAll("m.json", file).getResponse().getStatus()).isEqualTo(200);
		assertThat(this.jdbc.queryForList("SELECT id FROM metatype_mandatory_connections", UUID.class))
			.containsExactlyInAnyOrder(own, extra, added);
	}

	@Test
	void aRuleThatTheConnectionTypeDoesNotAllowIsRejected() {
		remove(false);
		build();
		byte[] file = exported("json", "all");
		remove(false);
		// here the connection type starts only at the domain
		this.jdbc.update("INSERT INTO metatype_connection_constraints (metatype_id, direction, allowed_metatype_id) "
				+ "VALUES (?, 'source', ?)", this.link, this.domain);
		JsonNode preview = json(preview("m.json", file));
		MvcTestResult refused = importFile("m.json", file, preview.path("fingerprint").asString(), List.of(key()));
		assertThat(refused.getResponse().getStatus()).as(() -> content(refused)).isEqualTo(422);
		assertThat(content(refused)).contains("could not be fulfilled");
		assertThat(rules()).isZero();
	}

	@Test
	void aRuleWithAWrongKindOfTypeIsBlocked() {
		remove(false);
		build();
		ObjectNode file = (ObjectNode) JsonMapper.shared().readTree(exported("json", "all"));
		remove(false);
		((ObjectNode) file.path("mandatoryConnections").get(0)).put("connectionMetatypeId", this.application.toString());
		JsonNode entry = entry(json(preview("m.json", JsonMapper.shared().writeValueAsBytes(file))), key());
		assertThat(entry.path("status").asString()).isNotIn("new", "unchanged");
	}

	private String key() {
		return "mandatoryConnection:" + this.rule;
	}

}
