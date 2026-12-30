package io.oea.app.shared;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * A CSV file as the exports write it (US-120, US-181): UTF-8 with a byte order mark, comma, CRLF line ends, RFC 4180
 * quoting and the neutralization of formulas. The file is built in memory as bytes and counts them, so that an export
 * can keep to a size limit.
 */
public final class CsvFile {

	private static final String BYTE_ORDER_MARK = "\uFEFF";

	private final ByteArrayOutputStream out = new ByteArrayOutputStream();

	/** A new file that holds the byte order mark. */
	public CsvFile() {
		this.out.writeBytes(BYTE_ORDER_MARK.getBytes(StandardCharsets.UTF_8));
	}

	/** A number written as it is, also when it starts with {@code -} (a text of this form is not a formula). */
	public record Numeric(String text) {
	}

	/**
	 * Appends one line if the file stays within {@code maximum} bytes with it; otherwise the line is not written.
	 *
	 * @return whether the line was written
	 */
	public boolean append(List<?> cells, int maximum) {
		byte[] bytes = line(cells).getBytes(StandardCharsets.UTF_8);
		if ((long) this.out.size() + bytes.length > maximum) {
			return false;
		}
		this.out.writeBytes(bytes);
		return true;
	}

	/** Appends one line and returns the number of bytes written. */
	public int append(List<?> cells) {
		byte[] bytes = line(cells).getBytes(StandardCharsets.UTF_8);
		this.out.writeBytes(bytes);
		return bytes.length;
	}

	/** The number of bytes written so far, the byte order mark included. */
	public int size() {
		return this.out.size();
	}

	/** The bytes of the file. */
	public byte[] toBytes() {
		return this.out.toByteArray();
	}

	/** One line, CRLF included. */
	public static String line(List<?> cells) {
		StringBuilder line = new StringBuilder();
		for (int i = 0; i < cells.size(); i++) {
			if (i > 0) {
				line.append(',');
			}
			line.append(cell(cells.get(i)));
		}
		return line.append("\r\n").toString();
	}

	/**
	 * A cell: a {@link Number} or {@link Numeric} as it is, a text with a formula prefix ({@code =}, {@code +},
	 * {@code -}, {@code @}, tab, CR) prefixed with {@code '}, and quoted as RFC 4180 asks.
	 */
	public static String cell(Object value) {
		if (value instanceof Number) {
			return value.toString();
		}
		if (value instanceof Numeric number) {
			return number.text();
		}
		String text = String.valueOf(value);
		if (!text.isEmpty() && "=+-@\t\r".indexOf(text.charAt(0)) >= 0) {
			text = "'" + text;
		}
		if (text.indexOf(',') >= 0 || text.indexOf('"') >= 0 || text.indexOf('\r') >= 0 || text.indexOf('\n') >= 0
				|| text.indexOf('\t') >= 0) {
			return "\"" + text.replace("\"", "\"\"") + "\"";
		}
		return text;
	}

}
