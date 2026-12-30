package io.oea.app.catalog;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Reads the CSV file of an export as RFC 4180 describes it, for the tests of change us-181-catalog-csv-export. */
final class ExportCsv {

	private ExportCsv() {
	}

	/** The text of the file without its byte order mark; fails if the mark is missing. */
	static String text(byte[] bytes) {
		if (bytes.length < 3 || bytes[0] != (byte) 0xEF || bytes[1] != (byte) 0xBB || bytes[2] != (byte) 0xBF) {
			throw new AssertionError("the file does not start with a byte order mark");
		}
		return new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8);
	}

	/** The records of the text; every record ends with CRLF. */
	static List<List<String>> parse(String text) {
		List<List<String>> records = new ArrayList<>();
		List<String> record = new ArrayList<>();
		StringBuilder cell = new StringBuilder();
		boolean quoted = false;
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			if (quoted) {
				if (c == '"') {
					if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
						cell.append('"');
						i++;
					}
					else {
						quoted = false;
					}
				}
				else {
					cell.append(c);
				}
			}
			else if (c == '"' && cell.length() == 0) {
				quoted = true;
			}
			else if (c == ',') {
				record.add(cell.toString());
				cell.setLength(0);
			}
			else if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') {
				record.add(cell.toString());
				cell.setLength(0);
				records.add(record);
				record = new ArrayList<>();
				i++;
			}
			else if (c == '\r' || c == '\n') {
				throw new AssertionError("a line end that is not CRLF at " + i);
			}
			else {
				cell.append(c);
			}
		}
		if (quoted || cell.length() > 0 || !record.isEmpty()) {
			throw new AssertionError("the file does not end with CRLF");
		}
		return records;
	}

	static List<List<String>> parse(byte[] bytes) {
		return parse(text(bytes));
	}

}
