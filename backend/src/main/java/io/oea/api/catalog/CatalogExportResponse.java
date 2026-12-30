package io.oea.api.catalog;

import io.oea.app.catalog.CatalogExports;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** The answer of the export of a catalog: the file as an attachment, not cached (design D1 of us-181-catalog-csv-export). */
public final class CatalogExportResponse {

	/** Header that tells the client that the file was cut; absent otherwise (design D7). */
	public static final String TRUNCATED = "X-OEA-Truncated";

	private CatalogExportResponse() {
	}

	public static ResponseEntity<Resource> of(CatalogExports.Export export) {
		ResponseEntity.BodyBuilder response = ResponseEntity.ok()
			.contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
			.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + export.filename() + "\"")
			.header(HttpHeaders.CACHE_CONTROL, "no-store")
			.contentLength(export.body().length);
		if (export.truncated()) {
			response.header(TRUNCATED, "true");
		}
		return response.body(new ByteArrayResource(export.body()));
	}

}
