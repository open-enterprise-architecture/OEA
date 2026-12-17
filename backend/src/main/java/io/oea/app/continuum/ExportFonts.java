package io.oea.app.continuum;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/**
 * The fonts of the PDF export (design D5 of us-120-technology-diversity). By default the bundled Ubuntu font, regular
 * and bold (Ubuntu Font Licence 1.0, see {@code fonts/SOURCE.txt}); the operator may configure the path of a TrueType
 * or OpenType file for each face with {@code oea.export.font.regular} and {@code oea.export.font.bold}. An unset bold
 * face takes the configured regular face when one is set, else the bundled bold face. The files are read and checked
 * once, when the application starts: a file that is missing, unreadable or no font fails the start with a message
 * naming the setting and the path, instead of producing reports with missing characters later.
 */
@Component
public class ExportFonts {

	/** The setting of the regular face. */
	public static final String REGULAR_SETTING = "oea.export.font.regular";

	/** The setting of the bold face. */
	public static final String BOLD_SETTING = "oea.export.font.bold";

	private static final String BUNDLED_REGULAR = "fonts/Ubuntu-R.ttf";

	private static final String BUNDLED_BOLD = "fonts/Ubuntu-B.ttf";

	private final byte[] regular;

	private final byte[] bold;

	public ExportFonts(@Value("${" + REGULAR_SETTING + ":}") String regularPath,
			@Value("${" + BOLD_SETTING + ":}") String boldPath) {
		boolean regularConfigured = !regularPath.isBlank();
		this.regular = regularConfigured ? configured(REGULAR_SETTING, regularPath) : bundled(BUNDLED_REGULAR);
		if (!boldPath.isBlank()) {
			this.bold = configured(BOLD_SETTING, boldPath);
		}
		else {
			this.bold = regularConfigured ? this.regular : bundled(BUNDLED_BOLD);
		}
	}

	/** The bytes of the regular face. */
	byte[] regular() {
		return this.regular;
	}

	/** The bytes of the bold face. */
	byte[] bold() {
		return this.bold;
	}

	private static byte[] configured(String setting, String path) {
		byte[] bytes;
		try {
			bytes = Files.readAllBytes(Path.of(path.strip()));
		}
		catch (IOException | RuntimeException ex) {
			throw new IllegalStateException(setting + ": the font file \"" + path + "\" cannot be read ("
					+ ex.getClass().getSimpleName() + ")", ex);
		}
		check(setting, path, bytes);
		return bytes;
	}

	private static byte[] bundled(String resource) {
		try (InputStream in = new ClassPathResource(resource).getInputStream()) {
			return in.readAllBytes();
		}
		catch (IOException ex) {
			throw new IllegalStateException("The bundled font " + resource + " cannot be read", ex);
		}
	}

	private static void check(String setting, String path, byte[] bytes) {
		try (PDDocument scratch = new PDDocument()) {
			PDType0Font font = PDType0Font.load(scratch, new ByteArrayInputStream(bytes), true);
			font.encode("A");
		}
		catch (IOException | RuntimeException ex) {
			throw new IllegalStateException(setting + ": the file \"" + path
					+ "\" is no usable TrueType or OpenType font (" + ex.getClass().getSimpleName() + ")", ex);
		}
	}

}
