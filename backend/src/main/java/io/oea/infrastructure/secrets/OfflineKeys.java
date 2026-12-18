package io.oea.infrastructure.secrets;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Optional;
import javax.crypto.KDF;
import javax.crypto.SecretKey;
import javax.crypto.spec.HKDFParameterSpec;

/**
 * The keys that encrypt the changes a person made offline in a diagram on the device (US-164, design D3 of
 * us-164-offline-diagram-editing): HKDF-SHA256 over a key-encryption key of the {@link KeyRing} with a salt and an info of
 * its own, so this use is separated from the other uses of the key-encryption key. Only the derived bytes leave this
 * package; the key-encryption key itself never does.
 */
public class OfflineKeys {

	/** The salt of the derivation. */
	static final byte[] SALT = "oea-offline-v1".getBytes(StandardCharsets.US_ASCII);

	/** Length of the derived key in bytes. */
	public static final int KEY_BYTES = 32;

	private final KeyRing keys;

	public OfflineKeys(KeyRing keys) {
		this.keys = keys;
	}

	/** The key and the ID of the key-encryption key it was derived from. */
	public record Derived(String keyId, byte[] key) {
	}

	/** True when a key-encryption key is configured. */
	public boolean isConfigured() {
		return this.keys.isConfigured();
	}

	/**
	 * Derives the key of the person from the current key-encryption key, or from the one of {@code keyId} when it is not
	 * {@code null}; empty when the ring holds no such key. Requires a configured ring.
	 */
	public Optional<Derived> derive(long personId, String keyId) {
		String id = (keyId != null) ? keyId : this.keys.currentKeyId();
		return this.keys.byId(id).map((kek) -> new Derived(id, hkdf(kek.getEncoded(), SALT, info(personId), KEY_BYTES)));
	}

	/** The info of the derivation: {@code person:<ID as decimal>}. */
	static byte[] info(long personId) {
		return ("person:" + personId).getBytes(StandardCharsets.US_ASCII);
	}

	/** HKDF-SHA256 (RFC 5869) with the HKDF of the JDK. */
	static byte[] hkdf(byte[] ikm, byte[] salt, byte[] info, int length) {
		try {
			KDF kdf = KDF.getInstance("HKDF-SHA256");
			HKDFParameterSpec spec = HKDFParameterSpec.ofExtract().addIKM(ikm).addSalt(salt).thenExpand(info, length);
			SecretKey derived = kdf.deriveKey("AES", spec);
			return derived.getEncoded();
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException("key derivation failed", ex);
		}
	}

}
