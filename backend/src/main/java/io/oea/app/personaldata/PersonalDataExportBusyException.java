package io.oea.app.personaldata;

/**
 * Two exports of personal data are being built at the same time (design D6 of us-185-export-personal-data): answered
 * with 429 {@code too-many-requests} and {@code Retry-After}, without a file.
 */
public class PersonalDataExportBusyException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	/** The seconds after which the client may try again. */
	public static final int RETRY_AFTER_SECONDS = 5;

	public PersonalDataExportBusyException() {
		super("Too many exports of personal data are being built");
	}

}
