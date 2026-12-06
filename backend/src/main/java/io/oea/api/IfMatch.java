package io.oea.api;

import io.oea.app.history.PreconditionRequiredException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The one parser of the {@code If-Match} header of every write (design D3 of api-2-if-match-shared-resources,
 * ADR-052).
 */
public final class IfMatch {

	/** The largest version: an integer column. */
	public static final long MAX_VERSION = Integer.MAX_VALUE;

	/** A value that matches no version: versions start at 1. */
	public static final long NO_VERSION = -1L;

	private static final Pattern STRONG_VERSION = Pattern.compile("\"([1-9][0-9]{0,9})\"");

	private IfMatch() {
	}

	/**
	 * The version named by {@code If-Match}: one strong ETag {@code "<n>"} with 1 to 2147483647 without a leading
	 * zero. Any other value, {@code *} and weak or listed ETags included, gives {@link #NO_VERSION}, which no
	 * version matches (412).
	 *
	 * @throws PreconditionRequiredException for a missing or empty header (428)
	 */
	public static Long expectedVersion(String ifMatch) {
		if (ifMatch == null || ifMatch.isBlank()) {
			throw new PreconditionRequiredException("The write requires If-Match with the version read.");
		}
		Matcher matcher = STRONG_VERSION.matcher(ifMatch.strip());
		if (!matcher.matches()) {
			return NO_VERSION;
		}
		long version = Long.parseLong(matcher.group(1));
		return version <= MAX_VERSION ? version : NO_VERSION;
	}

	/** The {@code ETag} value of a version. */
	public static String etag(int version) {
		return "\"" + version + "\"";
	}

}
