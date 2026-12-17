package io.oea.app.continuum;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.context.annotation.UserConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * Spec continuum/conformance-export, requirement "Configurable PDF font" (us-120-technology-diversity D5): the
 * default, the configured faces and the failing start for a file that is missing, unreadable or no font.
 */
class ExportFontsTests {

	private static final Path REGULAR = Path.of("src/main/resources/fonts/Ubuntu-R.ttf");

	private static final Path BOLD = Path.of("src/main/resources/fonts/Ubuntu-B.ttf");

	@Test
	void withoutSettingsTheBundledUbuntuFacesAreUsed() throws IOException {
		ExportFonts fonts = new ExportFonts("", "");
		assertThat(fonts.regular()).isEqualTo(Files.readAllBytes(REGULAR));
		assertThat(fonts.bold()).isEqualTo(Files.readAllBytes(BOLD));
	}

	@Test
	void aConfiguredRegularFaceIsAlsoUsedForBoldWhileBoldIsUnset() throws IOException {
		ExportFonts fonts = new ExportFonts(BOLD.toString(), "  ");
		assertThat(fonts.regular()).isEqualTo(Files.readAllBytes(BOLD));
		assertThat(fonts.bold()).isSameAs(fonts.regular());
	}

	@Test
	void aConfiguredBoldFaceAloneKeepsTheBundledRegularFace() throws IOException {
		ExportFonts fonts = new ExportFonts("", REGULAR.toString());
		assertThat(fonts.regular()).isEqualTo(Files.readAllBytes(REGULAR));
		assertThat(fonts.bold()).isEqualTo(Files.readAllBytes(REGULAR));
	}

	@Test
	void bothConfiguredFacesAreUsed() throws IOException {
		ExportFonts fonts = new ExportFonts(BOLD.toString(), REGULAR.toString());
		assertThat(fonts.regular()).isEqualTo(Files.readAllBytes(BOLD));
		assertThat(fonts.bold()).isEqualTo(Files.readAllBytes(REGULAR));
	}

	/** the setting, and the file it names: missing, a directory or a text file */
	@ParameterizedTest
	@CsvSource({ "regular, missing", "regular, directory", "regular, text", "bold, missing", "bold, directory",
			"bold, text" })
	void aFileThatIsMissingUnreadableOrNoFontFailsTheStartNamingTheSettingAndThePath(String face, String kind,
			@TempDir Path directory) throws IOException {
		Path path = switch (kind) {
			case "missing" -> directory.resolve("missing.ttf");
			case "directory" -> directory;
			default -> Files.writeString(directory.resolve("not-a-font.ttf"), "this is no font");
		};
		String setting = "oea.export.font." + face;
		assertThatThrownBy(() -> new ExportFonts("regular".equals(face) ? path.toString() : "",
				"bold".equals(face) ? path.toString() : ""))
			.isInstanceOf(IllegalStateException.class)
			.hasMessageContaining(setting)
			.hasMessageContaining(path.toString());
	}

	@Test
	void theApplicationContextDoesNotStartWithABadFontFileAndStartsWithAGoodOne(@TempDir Path directory) {
		ApplicationContextRunner runner = new ApplicationContextRunner()
			.withConfiguration(UserConfigurations.of(ExportFonts.class));
		String missing = directory.resolve("nope.ttf").toString();
		runner.withPropertyValues("oea.export.font.regular=" + missing).run((context) -> {
			assertThat(context).hasFailed();
			assertThat(context.getStartupFailure()).hasRootCauseInstanceOf(java.nio.file.NoSuchFileException.class);
			assertThat(rootMessages(context.getStartupFailure())).contains("oea.export.font.regular").contains(missing);
		});
		runner.withPropertyValues("oea.export.font.bold=" + missing).run((context) -> {
			assertThat(context).hasFailed();
			assertThat(rootMessages(context.getStartupFailure())).contains("oea.export.font.bold");
		});
		runner.withPropertyValues("oea.export.font.regular=" + BOLD).run((context) -> assertThat(context).hasNotFailed());
		runner.run((context) -> assertThat(context).hasNotFailed());
	}

	private static String rootMessages(Throwable failure) {
		StringBuilder messages = new StringBuilder();
		for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
			messages.append(cause.getMessage()).append('\n');
		}
		return messages.toString();
	}

}
