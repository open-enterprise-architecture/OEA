package io.oea.app.catalog;

/**
 * Four catalog exports are being built at the same time (design D4 of us-181-catalog-csv-export): answered with 429
 * {@code too-many-requests} and {@code Retry-After}, without a file.
 */
public class CatalogExportBusyException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	/** The seconds after which the client may try again. */
	public static final int RETRY_AFTER_SECONDS = 5;

	public CatalogExportBusyException() {
		super("Too many catalog exports are being built");
	}

}
