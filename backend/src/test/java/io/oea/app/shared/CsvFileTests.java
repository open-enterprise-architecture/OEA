package io.oea.app.shared;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The CSV writer both exports share (change us-181-catalog-csv-export, task 2.1). */
class CsvFileTests {

	@ParameterizedTest
	@ValueSource(strings = { "=1+1", "+1", "-1", "@SUM(A1)", "\tcell", "\rcell" })
	void aTextStartingWithAFormulaCharacterIsPrefixed(String text) {
		String cell = CsvFile.cell(text);

		assertThat(cell).startsWith((text.startsWith("\t") || text.startsWith("\r")) ? "\"'" : "'");
		assertThat(cell).contains("'" + text.charAt(0));
	}

	@ParameterizedTest
	@ValueSource(strings = { "CRM", "a=b", "1+1", "x-1", "name@example", "", " =1" })
	void otherTextsStayUnchanged(String text) {
		assertThat(CsvFile.cell(text)).isEqualTo(text);
	}

	@Test
	void aNumberStaysUnchangedEvenWhenNegative() {
		assertThat(CsvFile.cell(-5)).isEqualTo("-5");
		assertThat(CsvFile.cell(new CsvFile.Numeric("-5"))).isEqualTo("-5");
		assertThat(CsvFile.cell("-5")).isEqualTo("'-5");
	}

	@Test
	void commaQuoteAndLineBreakAreQuoted() {
		assertThat(CsvFile.cell("a,b")).isEqualTo("\"a,b\"");
		assertThat(CsvFile.cell("say \"hi\"")).isEqualTo("\"say \"\"hi\"\"\"");
		assertThat(CsvFile.cell("one\ntwo")).isEqualTo("\"one\ntwo\"");
		assertThat(CsvFile.cell("one\r\ntwo")).isEqualTo("\"one\r\ntwo\"");
	}

	@Test
	void aLineEndsWithCrlfAndAFileStartsWithTheByteOrderMark() {
		CsvFile file = new CsvFile();
		file.append(List.of("a", "b,c", 3));
		byte[] bytes = file.toBytes();

		assertThat(Arrays.copyOf(bytes, 3)).containsExactly((byte) 0xEF, (byte) 0xBB, (byte) 0xBF);
		assertThat(new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8)).isEqualTo("a,\"b,c\",3\r\n");
	}

	@Test
	void theSizeCountsBytesNotCharacters() {
		CsvFile file = new CsvFile();
		int written = file.append(List.of("Überblick €"));

		// 11 characters, but Ü (2 bytes) and € (3 bytes) take 14 bytes, plus CRLF
		assertThat("Überblick €".length()).isEqualTo(11);
		assertThat(written).isEqualTo("Überblick €".getBytes(StandardCharsets.UTF_8).length + 2).isEqualTo(16);
		assertThat(file.size()).isEqualTo(3 + 16);
	}

	@Test
	void aLineThatWouldExceedTheMaximumIsNotWritten() {
		CsvFile file = new CsvFile();
		int line = "abc\r\n".length();

		assertThat(file.append(List.of("abc"), 3 + line)).isTrue();
		assertThat(file.size()).isEqualTo(3 + line);
		assertThat(file.append(List.of("a"), 3 + line + 2)).isFalse();
		assertThat(file.append(List.of("a"), 3 + line + 3)).isTrue();
	}

}
