package io.oea.app.continuum;

import io.oea.app.shared.ContinuumPackageReader;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The shipped package oea-trm (design D8 of us-112-continuum-content-import). */
class OeaTrmPackageTests {

	private JsonNode load() throws Exception {
		try (InputStream in = getClass().getResourceAsStream("/packages/content/oea-trm.json")) {
			assertThat(in).as("packages/content/oea-trm.json on the classpath").isNotNull();
			return JsonMapper.shared().readTree(in);
		}
	}

	@Test
	void sourceNamesTheStandardAndTheTrademark() throws Exception {
		String source = load().path("source").asString();
		assertThat(source).contains("TOGAF").contains("The Open Group").contains("trademark");
	}

	@Test
	void taxonomyHasAtMostThreeLevelsAndEveryBuildingBlockIsClassifiedAndProposed() throws Exception {
		JsonNode doc = load();
		Map<String, String> parents = new HashMap<>();
		Map<String, String> parts = new HashMap<>();
		for (JsonNode element : doc.path("elements")) {
			parts.put(element.path("id").asString(), element.path("part").asString());
			if (element.has("parentId")) {
				parents.put(element.path("id").asString(), element.path("parentId").asString());
			}
		}
		int deepest = 0;
		for (Map.Entry<String, String> part : parts.entrySet()) {
			if (part.getValue().equals("trmCategory")) {
				int depth = 1;
				for (String id = part.getKey(); parents.containsKey(id); id = parents.get(id)) {
					depth++;
				}
				deepest = Math.max(deepest, depth);
			}
		}
		assertThat(deepest).isEqualTo(3);
		Map<String, Integer> classified = new HashMap<>();
		for (JsonNode connection : doc.path("connections")) {
			if (connection.path("part").asString().equals("classifiedIn")) {
				classified.merge(connection.path("sourceId").asString(), 1, Integer::sum);
			}
		}
		int abbs = 0;
		for (JsonNode element : doc.path("elements")) {
			if (element.path("part").asString().equals("abb")) {
				abbs++;
				assertThat(classified).containsKey(element.path("id").asString());
				JsonNode values = element.path("values");
				assertThat(values.path("architectureGovernanceStatus").asString()).isEqualTo("proposed");
				assertThat(values.path("continuumLevel").asString()).isEqualTo("foundation");
			}
		}
		assertThat(abbs).isBetween(35, 45);
		assertThat(parts.values().stream().filter("trmCategory"::equals).count()).isBetween(35L, 50L);
	}

	@Test
	void theFileIsParsedByTheContentReaderAndHasNoSchemaErrors() throws Exception {
		byte[] content;
		try (InputStream in = getClass().getResourceAsStream("/packages/content/oea-trm.json")) {
			content = in.readAllBytes();
		}
		ContinuumPackageReader.Parsed parsed = new ContinuumPackageReader(10_000_000).read(content,
				ContinuumPackageReader.Format.JSON);
		ContinuumContentParser.Errors errors = new ContinuumContentParser.Errors(parsed);
		assertThat(ContinuumContentParser.parse(parsed, errors)).isNotNull();
		assertThat(errors.list()).isEmpty();
	}

	@Test
	void theFileIsNotAStarterPackage() {
		assertThat(io.oea.app.metamodel.StarterPackages.class.getResource("/packages/oea-trm.json")).isNull();
	}

}
