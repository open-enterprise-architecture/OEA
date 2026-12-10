package io.oea.app.rendering;

import io.oea.app.shared.InvalidAccessRequestException;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The rules of the URLs and hosts of the diagram rendering (design D2 of us-078-plantuml-drawio), also used by the
 * LanguageTool server of the spell checking (design D1 of us-082-spell-checking). A violation is a 422 naming the
 * field.
 */
public final class RenderingUrlRules {

	private static final Pattern HOSTNAME = Pattern
		.compile("[A-Za-z0-9]([A-Za-z0-9_-]*[A-Za-z0-9])?(\\.[A-Za-z0-9]([A-Za-z0-9_-]*[A-Za-z0-9])?)*");

	private static final Pattern IPV4 = Pattern.compile("(\\d{1,3})(\\.\\d{1,3}){3}");

	private static final Pattern IPV6 = Pattern.compile("[0-9A-Fa-f:.]*:[0-9A-Fa-f:.]*");

	private RenderingUrlRules() {
	}

	/** Empty means not configured. */
	public static String blankToNull(String value) {
		return (value == null || value.strip().isEmpty()) ? null : value.strip();
	}

	/**
	 * The allowed hosts, trimmed.
	 * @throws InvalidAccessRequestException naming {@code allowedHosts} for an entry that is no hostname or IP
	 * literal, or a duplicate ignoring case
	 */
	public static List<String> hosts(List<String> requested) {
		List<String> hosts = new ArrayList<>();
		Set<String> seen = new HashSet<>();
		for (String entry : requested) {
			String host = entry.strip();
			if (!validHost(host)) {
				throw new InvalidAccessRequestException("allowedHosts",
						"An allowed host is a hostname or an IP address without scheme, port or path.");
			}
			if (!seen.add(host.toLowerCase(Locale.ROOT))) {
				throw new InvalidAccessRequestException("allowedHosts", "An allowed host is listed twice.");
			}
			hosts.add(host);
		}
		return hosts;
	}

	private static boolean validHost(String host) {
		if (host.isEmpty() || host.length() > 253) {
			return false;
		}
		if (IPV4.matcher(host).matches()) {
			return literal(host);
		}
		if (IPV6.matcher(host).matches()) {
			return literal(host);
		}
		return HOSTNAME.matcher(host).matches();
	}

	private static boolean literal(String host) {
		try {
			// the pattern admits digits, colons and dots only, so no name is resolved
			InetAddress.getByName(host);
			return true;
		}
		catch (UnknownHostException ex) {
			return false;
		}
	}

	/**
	 * Checks the PlantUML server URL: absolute, HTTPS or (HTTP with an allowed host), no user info, query or
	 * fragment.
	 * @throws InvalidAccessRequestException naming {@code plantumlServerUrl}
	 */
	static void plantumlUrl(String url, List<String> allowedHosts) {
		serverUrl(url, allowedHosts, "plantumlServerUrl", "PlantUML server URL");
	}

	/**
	 * Checks the URL of an outbound server: absolute, HTTPS or (HTTP with an allowed host), no user info, query
	 * or fragment.
	 * @param field the field named in the 422
	 * @param label the name of the URL in the messages
	 * @throws InvalidAccessRequestException naming {@code field}
	 */
	public static void serverUrl(String url, List<String> allowedHosts, String field, String label) {
		URI uri = parse(url, field);
		String scheme = (uri.getScheme() != null) ? uri.getScheme().toLowerCase(Locale.ROOT) : "";
		String host = uri.getHost();
		if (host == null || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
				|| uri.getRawAuthority() == null) {
			throw invalid(field, "The " + label + " is an absolute URL without user info, query or fragment.");
		}
		boolean allowed = allowedHosts.stream().anyMatch((entry) -> entry.equalsIgnoreCase(bare(host)));
		if (!scheme.equals("https") && !(scheme.equals("http") && allowed)) {
			throw invalid(field, "The " + label + " uses https, or http for an allowed host.");
		}
	}

	/**
	 * Checks the Draw.io editor URL and returns its normalized origin: no path, query, fragment or user info;
	 * HTTPS, or HTTP with a loopback host; no trailing slash, default port omitted.
	 * @throws InvalidAccessRequestException naming {@code drawioEditorUrl}
	 */
	static String drawioOrigin(String url) {
		URI uri = parse(url, "drawioEditorUrl");
		String scheme = (uri.getScheme() != null) ? uri.getScheme().toLowerCase(Locale.ROOT) : "";
		String host = uri.getHost();
		String path = uri.getRawPath();
		if (host == null || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
				|| (path != null && !path.isEmpty() && !path.equals("/"))) {
			throw invalid("drawioEditorUrl", "The Draw.io editor URL is an origin: scheme, host and optional port.");
		}
		if (!scheme.equals("https") && !(scheme.equals("http") && loopback(bare(host)))) {
			throw invalid("drawioEditorUrl", "The Draw.io editor URL uses https, or http for a loopback host.");
		}
		int port = uri.getPort();
		boolean defaultPort = port == -1 || (scheme.equals("https") && port == 443) || (scheme.equals("http") && port == 80);
		return scheme + "://" + host.toLowerCase(Locale.ROOT) + (defaultPort ? "" : ":" + port);
	}

	/** {@code localhost}, 127.0.0.0/8 and ::1, by literal; no name is resolved. */
	private static boolean loopback(String host) {
		String lower = host.toLowerCase(Locale.ROOT);
		return lower.equals("localhost") || lower.equals("::1") || (IPV4.matcher(lower).matches() && lower.startsWith("127."));
	}

	private static String bare(String host) {
		return (host.startsWith("[") && host.endsWith("]")) ? host.substring(1, host.length() - 1) : host;
	}

	private static URI parse(String url, String field) {
		try {
			return new URI(url);
		}
		catch (URISyntaxException ex) {
			throw invalid(field, "The URL is not valid.");
		}
	}

	private static InvalidAccessRequestException invalid(String field, String message) {
		return new InvalidAccessRequestException(field, message);
	}

}
