package io.oea.infrastructure.secrets;

/** No key-encryption key is configured, so nothing can be derived from it (answered with 503). */
public class NoKeyEncryptionKeyException extends RuntimeException {

	public NoKeyEncryptionKeyException() {
		super("No key-encryption key is configured.");
	}

}
