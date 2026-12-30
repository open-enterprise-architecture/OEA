package io.oea.app.shared;

import java.text.Normalizer;
import java.util.Locale;

/** The name part of a downloaded file (US-079 D1, US-181 D1). */
public final class FileNames {

	/** The longest name part. */
	public static final int MAXIMUM_NAME = 60;

	private FileNames() {
	}

	/**
	 * The name in lower-case ASCII: accents removed, every other run of characters one hyphen, at most 60 characters,
	 * no hyphen at either end; {@code fallback} when nothing is left.
	 */
	public static String slug(String name, String fallback) {
		String ascii = Normalizer.normalize(name, Normalizer.Form.NFD)
			.replaceAll("\\p{M}+", "")
			.toLowerCase(Locale.ROOT)
			.replaceAll("[^a-z0-9]+", "-");
		String cut = ascii.substring(0, Math.min(ascii.length(), MAXIMUM_NAME)).replaceAll("^-+|-+$", "");
		return cut.isEmpty() ? fallback : cut;
	}

}
