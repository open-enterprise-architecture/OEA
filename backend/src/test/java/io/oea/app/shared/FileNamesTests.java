package io.oea.app.shared;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The name part of a downloaded file (change us-181-catalog-csv-export, task 2.1). */
class FileNamesTests {

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "Data Flow Overview|data-flow-overview", "Café Überblick & Co.|cafe-uberblick-co",
			"  Many   spaces--and__marks  |many-spaces-and-marks" })
	void theNameIsLowerCaseAsciiWithHyphens(String name, String expected) {
		assertThat(FileNames.slug(name, "x")).isEqualTo(expected);
	}

	@ParameterizedTest
	@CsvSource({ "!!!", "''", "日本語" })
	void nothingLeftGivesTheFallback(String name) {
		assertThat(FileNames.slug(name, "catalog")).isEqualTo("catalog");
		assertThat(FileNames.slug(name, "the-id")).isEqualTo("the-id");
	}

	@Test
	void sixtyCharactersAreKeptAndTheSixtyFirstIsCut() {
		String sixty = "a".repeat(60);

		assertThat(FileNames.slug(sixty, "x")).isEqualTo(sixty);
		assertThat(FileNames.slug(sixty + "b", "x")).isEqualTo(sixty);
	}

}
