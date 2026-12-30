package io.oea.config.web;

import jakarta.servlet.MultipartConfigElement;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.servlet.MultipartConfigFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.unit.DataSize;

/** Size limits of request bodies (REQ-186, REQ-184; design D1 of s2b-backend-hardening). */
@Configuration(proxyBeanMethods = false)
public class RequestSizeConfiguration {

	/** Path that accepts metamodel packages. */
	public static final String IMPORT_PATH = "/api/v1/metamodel/import";

	/** The paths of the uploads of continuum content packages (us-112-continuum-content-import). */
	public static final String CONTINUUM_PREVIEW_PATH = "/api/v1/continuum/packages/preview";

	public static final String CONTINUUM_IMPORT_PATH = "/api/v1/continuum/packages/import";

	/** The paths of the uploads of a metamodel file (us-033-metamodel-file-import). */
	public static final String METAMODEL_FILE_PREVIEW_PATH = "/api/v1/metamodel/import/file/preview";

	public static final String METAMODEL_FILE_IMPORT_PATH = "/api/v1/metamodel/import/file";

	/** The paths of the uploads of a viewpoint file (us-079-viewpoint-exchange). */
	public static final String VIEWPOINT_FILE_PREVIEW_PATH = "/api/v1/admin/viewpoints/import/preview";

	public static final String VIEWPOINT_FILE_IMPORT_PATH = "/api/v1/admin/viewpoints/import";

	/** What the multipart envelope and the part {@code update} of an upload may add to the file. */
	static final long UPLOAD_ENVELOPE_BYTES = 1024 * 1024;

	/** Path of the entity batch. */
	public static final String BATCH_PATH = "/api/v1/entities/batch";

	/** The layout save of a diagram (design D5 of us-074-diagram-canvas). */
	static final Pattern DIAGRAM_VIEW_PATH = Pattern.compile("/api/v1/views/diagrams/[^/]+");

	/** The upload of a collaboration value (design D13 of us-162-diagram-co-editing): 4,194,304 bytes. */
	static final Pattern COLLABORATION_VALUE_PATH = Pattern.compile("/api/v1/diagrams/[^/]+/collaboration/values");

	@Bean
	FilterRegistrationBean<RequestSizeLimitFilter> requestSizeLimitFilter(
			@Value("${oea.web.request-size.default:1MB}") DataSize defaultSize,
			@Value("${oea.web.request-size.entity-batch:10MB}") DataSize batchSize,
			@Value("${oea.metamodel.import.max-size:10MB}") DataSize packageSize,
			@Value("${oea.web.request-size.diagram-view:4MB}") DataSize diagramViewSize) {
		RequestSizeLimitFilter.Limit uploadLimit = new RequestSizeLimitFilter.Limit(
				packageSize.toBytes() + UPLOAD_ENVELOPE_BYTES, "package-too-large", "Package too large");
		RequestSizeLimitFilter.Limit requestLimit = new RequestSizeLimitFilter.Limit(defaultSize.toBytes(),
				"request-too-large", "Request too large");
		FilterRegistrationBean<RequestSizeLimitFilter> registration = new FilterRegistrationBean<>(
				new RequestSizeLimitFilter(requestLimit,
						Map.of(BATCH_PATH,
								new RequestSizeLimitFilter.Limit(batchSize.toBytes(), "request-too-large",
										"Request too large"),
								IMPORT_PATH, new RequestSizeLimitFilter.Limit(packageSize.toBytes(), "package-too-large",
										"Package too large"),
								CONTINUUM_PREVIEW_PATH, uploadLimit, CONTINUUM_IMPORT_PATH, uploadLimit,
								METAMODEL_FILE_PREVIEW_PATH, uploadLimit, METAMODEL_FILE_IMPORT_PATH, uploadLimit,
								VIEWPOINT_FILE_PREVIEW_PATH, uploadLimit, VIEWPOINT_FILE_IMPORT_PATH, uploadLimit),
						List.of(new RequestSizeLimitFilter.PatternLimit(DIAGRAM_VIEW_PATH,
								new RequestSizeLimitFilter.Limit(diagramViewSize.toBytes(), "request-too-large",
										"Request too large")),
								new RequestSizeLimitFilter.PatternLimit(COLLABORATION_VALUE_PATH,
										new RequestSizeLimitFilter.Limit(4_194_304L, "request-too-large",
												"Request too large")))));
		registration.addUrlPatterns("/api/v1/*");
		// after the security filter chain: unauthenticated requests get 401 first
		registration.setOrder(0);
		return registration;
	}

	/**
	 * The limits of the multipart resolver: the file part is limited to the import limit itself and the request to the
	 * limit plus the envelope, answered 413 {@code package-too-large} (design D2 of us-112-continuum-content-import);
	 * Spring's default of 1 MB per file would cut the limit.
	 */
	@Bean
	MultipartConfigElement multipartConfigElement(@Value("${oea.metamodel.import.max-size:10MB}") DataSize packageSize) {
		MultipartConfigFactory factory = new MultipartConfigFactory();
		factory.setMaxFileSize(packageSize);
		factory.setMaxRequestSize(DataSize.ofBytes(packageSize.toBytes() + UPLOAD_ENVELOPE_BYTES));
		return factory.createMultipartConfig();
	}

}
