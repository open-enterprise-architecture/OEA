package io.oea.api.personaldata;

import io.oea.api.generated.PersonalDataApi;
import io.oea.api.generated.model.PersonElement;
import io.oea.api.generated.model.PersonElementList;
import io.oea.app.personaldata.PersonalDataExports;
import io.oea.app.security.OeaPrincipal;
import io.oea.config.security.OeaAuthentication;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.zip.GZIPInputStream;
import org.springframework.core.io.AbstractResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.RestController;

/** The export of the personal data of a person and the search of persons without an account (US-185). */
@RestController
public class PersonalDataController implements PersonalDataApi {

	private final PersonalDataExports exports;

	public PersonalDataController(PersonalDataExports exports) {
		this.exports = exports;
	}

	@Override
	public ResponseEntity<Resource> exportPersonalData(Integer personId) {
		return file(this.exports.ofAccount(principal(), personId));
	}

	@Override
	public ResponseEntity<Resource> exportPersonElementData(Integer entityId) {
		return file(this.exports.ofElement(principal(), entityId));
	}

	@Override
	public ResponseEntity<Resource> exportOwnPersonalData() {
		return file(this.exports.own(principal()));
	}

	@Override
	public ResponseEntity<PersonElementList> listPersonElements(String q) {
		PersonalDataExports.Found found = this.exports.search(q);
		return ResponseEntity.ok(new PersonElementList(found.items()
			.stream()
			.map((item) -> new PersonElement(item.entityId(), item.name(), item.typeName(), item.deleted()))
			.toList(), found.more()));
	}

	private static ResponseEntity<Resource> file(PersonalDataExports.Export export) {
		return ResponseEntity.ok()
			.contentType(MediaType.APPLICATION_JSON)
			.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + export.filename() + "\"")
			.header(HttpHeaders.CACHE_CONTROL, "no-store")
			.body(new Decompressed(export.compressed()));
	}

	private static OeaPrincipal principal() {
		return ((OeaAuthentication) SecurityContextHolder.getContext().getAuthentication()).getPrincipal();
	}

	/** The file decompressed while it is sent; its length is not known before (design D6). */
	private static final class Decompressed extends AbstractResource {

		private final byte[] compressed;

		Decompressed(byte[] compressed) {
			this.compressed = compressed;
		}

		@Override
		public long contentLength() {
			return -1;
		}

		@Override
		public String getDescription() {
			return "export of personal data";
		}

		@Override
		public InputStream getInputStream() throws IOException {
			return new GZIPInputStream(new ByteArrayInputStream(this.compressed));
		}

		@Override
		public boolean equals(Object other) {
			return this == other;
		}

		@Override
		public int hashCode() {
			return System.identityHashCode(this);
		}

	}

}
