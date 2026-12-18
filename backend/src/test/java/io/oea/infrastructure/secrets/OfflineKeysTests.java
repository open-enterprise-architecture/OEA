package io.oea.infrastructure.secrets;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** US-164, design D3: the offline key is HKDF-SHA256 of the key-encryption key, bound to the person. */
class OfflineKeysTests {

	@TempDir
	Path dir;

	private static byte[] bytes(String hex) {
		return HexFormat.of().parseHex(hex);
	}

	private Path key(byte[] key, String name) throws Exception {
		Path file = this.dir.resolve(name);
		Files.writeString(file, Base64.getEncoder().encodeToString(key));
		return file;
	}

	private static byte[] sequence() {
		byte[] key = new byte[32];
		for (int i = 0; i < key.length; i++) {
			key[i] = (byte) i;
		}
		return key;
	}

	@Test
	void hkdfMatchesTestCase1OfRfc5869() {
		byte[] okm = OfflineKeys.hkdf(bytes("0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b"), bytes("000102030405060708090a0b0c"),
				bytes("f0f1f2f3f4f5f6f7f8f9"), 42);
		assertThat(HexFormat.of().formatHex(okm)).isEqualTo(
				"3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865");
	}

	@Test
	void theDerivationHasFixedValuesForAFixedKeyAndPerson() throws Exception {
		OfflineKeys keys = new OfflineKeys(KeyRing.load(new KekProperties(key(sequence(), "a"), null)));
		OfflineKeys.Derived franz = keys.derive(42, null).orElseThrow();
		assertThat(franz.keyId()).isEqualTo("630dcd2966c43366");
		assertThat(HexFormat.of().formatHex(franz.key()))
			.isEqualTo("b3b974f45ff745d790c0b4706a2ff8e2f54455d4075628a340eb3ac90e8ea025");
		assertThat(HexFormat.of().formatHex(keys.derive(43, null).orElseThrow().key()))
			.isEqualTo("4924c33adc486d6a26cb5a3c9b288b33dd0349269aa25284e5bdd5556b73da03");
		assertThat(OfflineKeys.info(42)).isEqualTo("person:42".getBytes(StandardCharsets.US_ASCII));
	}

	@Test
	void aFormerKeyGivesItsOwnKeyAndAnUnknownKeyNone() throws Exception {
		Path former = key(sequence(), "former");
		byte[] other = sequence();
		other[0] = 99;
		OfflineKeys keys = new OfflineKeys(KeyRing.load(new KekProperties(key(other, "current"), List.of(former))));
		OfflineKeys.Derived current = keys.derive(42, null).orElseThrow();
		OfflineKeys.Derived old = keys.derive(42, "630dcd2966c43366").orElseThrow();
		assertThat(old.keyId()).isEqualTo("630dcd2966c43366");
		assertThat(HexFormat.of().formatHex(old.key()))
			.isEqualTo("b3b974f45ff745d790c0b4706a2ff8e2f54455d4075628a340eb3ac90e8ea025");
		assertThat(current.keyId()).isNotEqualTo(old.keyId());
		assertThat(current.key()).isNotEqualTo(old.key());
		assertThat(keys.derive(42, "0000000000000000")).isEmpty();
	}

	@Test
	void withoutAKeyEncryptionKeyNothingIsConfigured() {
		assertThat(new OfflineKeys(KeyRing.load(new KekProperties(null, null))).isConfigured()).isFalse();
	}

}
