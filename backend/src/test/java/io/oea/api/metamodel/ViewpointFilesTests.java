package io.oea.api.metamodel;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;

/** The name of the file of a viewpoint (change us-079-viewpoint-exchange, design D1, task 2.1). */
class ViewpointFilesTests {

	private static final UUID ID = UUID.fromString("00000000-0000-0000-0000-0000000000aa");

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "Cloud Security View|cloud-security-view",
			"Café Überblick & Co.|cafe-uberblick-co", "  Many   spaces--and__marks  |many-spaces-and-marks",
			"Ärger mit ß|arger-mit" })
	void theNameIsLowerCaseAsciiWithHyphens(String name, String expected) {
		assertThat(ViewpointFiles.fileName(name, ID, "2026-12-30")).isEqualTo("oea-viewpoint-" + expected + "-2026-12-30");
	}

	@ParameterizedTest
	@CsvSource({ "!!!", "***", "ß", "日本語" })
	void aNameOfOnlyOtherCharactersGivesTheId(String name) {
		assertThat(ViewpointFiles.fileName(name, ID, "2026-12-30")).isEqualTo("oea-viewpoint-" + ID + "-2026-12-30");
	}

	@Test
	void sixtyCharactersAreKeptAndTheSixtyFirstIsCut() {
		String sixty = "a".repeat(60);

		assertThat(ViewpointFiles.fileName(sixty, ID, "2026-12-30")).isEqualTo("oea-viewpoint-" + sixty + "-2026-12-30");
		assertThat(ViewpointFiles.fileName(sixty + "b", ID, "2026-12-30")).isEqualTo("oea-viewpoint-" + sixty + "-2026-12-30");
	}

	@Test
	void aHyphenAtTheEndOfTheCutIsRemoved() {
		// the 60th character of the hyphenated name is a hyphen: it is removed after the cut
		String name = "a".repeat(59) + " b";

		assertThat(ViewpointFiles.fileName(name, ID, "2026-12-30"))
			.isEqualTo("oea-viewpoint-" + "a".repeat(59) + "-2026-12-30");
	}

}
