package io.oea.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import io.oea.app.history.PreconditionRequiredException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The one parser of {@code If-Match} (design D3 of api-2-if-match-shared-resources, ADR-052; spec
 * platform/optimistic-locking "Accepted If-Match values"): one strong ETag with a version from 1 to 2147483647 without
 * a leading zero; every other value matches no version (412); a missing or empty header is 428.
 */
class IfMatchTests {

	@ParameterizedTest
	@CsvSource({ "\"1\",1", "\"2\",2", "\"3\",3", "\"10\",10", "\"2147483646\",2147483646", "\"2147483647\",2147483647" })
	void aStrongEtagOfAVersionIsItsVersion(String header, long version) {
		assertThat(IfMatch.expectedVersion(header)).isEqualTo(version);
	}

	@Test
	void surroundingWhitespaceIsIgnored() {
		assertThat(IfMatch.expectedVersion("  \"7\" ")).isEqualTo(7);
	}

	@ParameterizedTest
	@ValueSource(strings = { "\"0\"", "\"2147483648\"", "\"99999999999\"", "\"03\"", "\"00\"", "\"-1\"", "*", "W/\"3\"",
			"\"3\", \"4\"", "3", "\"3", "3\"", "\"\"", "\"3 \"", "\"a\"", "\"3.0\"", "'3'" })
	void everyOtherValueMatchesNoVersion(String header) {
		assertThat(IfMatch.expectedVersion(header)).isEqualTo(IfMatch.NO_VERSION);
	}

	@Test
	void noVersionIsNeverAVersionOfARow() {
		assertThat(IfMatch.NO_VERSION).isLessThan(1);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = { " ", "\t" })
	void aMissingOrEmptyHeaderIsPreconditionRequired(String header) {
		assertThatExceptionOfType(PreconditionRequiredException.class).isThrownBy(() -> IfMatch.expectedVersion(header));
	}

	@ParameterizedTest
	@CsvSource({ "1,\"1\"", "2147483647,\"2147483647\"" })
	void theEtagOfAVersionRoundTrips(int version, String etag) {
		assertThat(IfMatch.etag(version)).isEqualTo(etag);
		assertThat(IfMatch.expectedVersion(IfMatch.etag(version))).isEqualTo(version);
	}

}
