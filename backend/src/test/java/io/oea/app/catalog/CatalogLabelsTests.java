package io.oea.app.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The headers and values of a catalog export by the rules of the catalog page (change us-181-catalog-csv-export, D3). */
class CatalogLabelsTests {

	private static final UUID STATUS = UUID.fromString("00000000-0000-0000-0000-000000000051");

	private static final Map<String, String> BUNDLE = Map.of("property-def." + STATUS + ".label", "Zustand",
			"property-def." + STATUS + ".value.active", "aktiv");

	private static CatalogQueries.Column property(String key, String label, boolean custom) {
		return new CatalogQueries.Column(key, label, true, "enum", List.of("active", "retired"), true, STATUS, custom);
	}

	private static CatalogQueries.Column field(String key, String label) {
		return new CatalogQueries.Column(key, label, true, "text", null);
	}

	@Test
	void aConfiguredHeaderIsWrittenAsConfigured() {
		CatalogLabels labels = new CatalogLabels("de", BUNDLE);

		assertThat(labels.header(property("status", "My status", true))).isEqualTo("My status");
		assertThat(labels.header(new CatalogQueries.Column("name", "Application", true, "text", null, true, null, true)))
			.isEqualTo("Application");
	}

	@Test
	void aPropertyIsHeadedByItsLabelOfTheLocaleOrItsName() {
		assertThat(new CatalogLabels("de", BUNDLE).header(property("status", "Status", false))).isEqualTo("Zustand");
		assertThat(new CatalogLabels("fr", Map.of()).header(property("status", "Status", false))).isEqualTo("Status");
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "name|Name|en|Name", "name|Name|de|Name", "description|Description|en|Description",
			"description|Description|de|Beschreibung", "externalId|External ID|de|Externe ID",
			"createdAt|Created|de|Angelegt", "createdAt|Created|en|Created", "updatedAt|Updated|de|Geändert",
			"entityVersion|Version|de|Version", "description|Description|fr|Description",
			"createdAt|Created|it|Created", "description|Description|es|Description" })
	void theNameColumnAndEachSystemFieldHaveAFixedText(String key, String label, String locale, String expected) {
		assertThat(new CatalogLabels(locale, Map.of()).header(field(key, label))).isEqualTo(expected);
	}

	@ParameterizedTest
	@CsvSource({ "source.name,en,Source", "target.name,en,Target", "source.name,de,Quelle", "target.name,de,Ziel",
			"source.name,fr,Source" })
	void sourceAndTargetHaveFixedTexts(String key, String locale, String expected) {
		assertThat(new CatalogLabels(locale, Map.of()).header(field(key, "x"))).isEqualTo(expected);
	}

	@Test
	void anAttributeOfSourceOrTargetIsHeadedBySideAndAttribute() {
		CatalogQueries.Column status = property("source.status", "Source: Status", false);
		CatalogQueries.Column created = field("target.createdAt", "Target: Created");

		assertThat(new CatalogLabels("de", BUNDLE).header(status)).isEqualTo("Quelle: Zustand");
		assertThat(new CatalogLabels("en", Map.of()).header(status)).isEqualTo("Source: Status");
		assertThat(new CatalogLabels("de", BUNDLE).header(created)).isEqualTo("Ziel: Angelegt");
		assertThat(new CatalogLabels("de", BUNDLE).header(property("source.status", "Own", true))).isEqualTo("Own");
	}

	@Test
	void anEnumerationValueIsWrittenByItsLabelElseAsStored() {
		CatalogQueries.Column status = property("status", "Status", false);
		CatalogLabels labels = new CatalogLabels("de", BUNDLE);

		assertThat(labels.value(status, "active")).isEqualTo("aktiv");
		assertThat(labels.value(status, "retired")).isEqualTo("retired");
		assertThat(labels.value(status, null)).isNull();
		// a text value that equals an enumeration value is not translated
		assertThat(labels.value(new CatalogQueries.Column("note", "Note", true, "text", null, true, STATUS, false),
				"active"))
			.isEqualTo("active");
	}

	@Test
	void theLastLinesAreInTheLanguage() {
		assertThat(new CatalogLabels("en", Map.of()).truncated(50000)).isEqualTo("Truncated after 50000 rows");
		assertThat(new CatalogLabels("de", Map.of()).truncated(7)).isEqualTo("Abgeschnitten nach 7 Zeilen");
		assertThat(new CatalogLabels("de", Map.of()).deleted()).isEqualTo("Gelöscht");
		assertThat(new CatalogLabels("it", Map.of()).deleted()).isEqualTo("Deleted");
	}

}
