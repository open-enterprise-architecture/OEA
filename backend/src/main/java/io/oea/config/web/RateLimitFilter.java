package io.oea.config.web;

import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.Sessions;
import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import io.oea.config.security.OeaAuthentication;
import io.oea.config.security.Problems;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Per-principal rate limits (REQ-186 AC1; design D3 of s3-throttling-and-denials): every
 * request of an authenticated principal counts against the request limit, an entity batch
 * additionally against the batch limit and an export of the conformance analysis against the export limit and an export of a catalog against the catalog export limit. A request above a limit is answered with 429 and
 * {@code Retry-After} before its body is read; the first rejection of a window is audited as
 * {@code auth.throttled}. Unauthenticated requests are left to the security chain and the
 * login and setup throttling.
 */
public class RateLimitFilter extends OncePerRequestFilter {

	/** Limit name of all requests. */
	static final String REQUESTS = "requests";

	/** Limit name of entity batches. */
	static final String ENTITY_BATCH = "entity-batch";

	/** Limit name of the exports of the conformance analysis (change us-120-technology-diversity). */
	static final String ANALYSIS_EXPORT = "analysis-export";

	/** The path of the conformance export, below the API prefix. */
	static final String ANALYSIS_EXPORT_PATH = "/api/v1/continuum/analysis/export";

	/** Limit name of the exports of a catalog (change us-181-catalog-csv-export). */
	static final String CATALOG_EXPORT = "catalog-export";

	/** The paths of the catalog export of the client and of the portal, below the API prefix. */
	static final Pattern CATALOG_EXPORT_PATH = Pattern.compile("^/api/v1/(portal/)?catalogs/[^/]+/export$");

	/** Limit name of the exports of personal data (change us-185-export-personal-data). */
	static final String PERSONAL_DATA_EXPORT = "personal-data-export";

	/** The paths of the three exports of personal data, below the API prefix. */
	static final Pattern PERSONAL_DATA_EXPORT_PATH = Pattern
		.compile("^/api/v1/(me|admin/persons/[^/]+|admin/person-elements/[^/]+)/personal-data$");

	private final RateLimiter limiter;

	private final AuditWriter audit;

	private final int requestsPerMinute;

	private final int batchesPerMinute;

	private final int exportsPerMinute;

	private final int catalogExportsPerMinute;

	private final int personalDataExportsPerMinute;

	public RateLimitFilter(RateLimiter limiter, AuditWriter audit, int requestsPerMinute, int batchesPerMinute,
			int exportsPerMinute, int catalogExportsPerMinute, int personalDataExportsPerMinute) {
		this.personalDataExportsPerMinute = personalDataExportsPerMinute;
		this.catalogExportsPerMinute = catalogExportsPerMinute;
		this.limiter = limiter;
		this.audit = audit;
		this.requestsPerMinute = requestsPerMinute;
		this.batchesPerMinute = batchesPerMinute;
		this.exportsPerMinute = exportsPerMinute;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		if (!(SecurityContextHolder.getContext().getAuthentication() instanceof OeaAuthentication authentication)) {
			chain.doFilter(request, response);
			return;
		}
		OeaPrincipal principal = authentication.getPrincipal();
		String key = switch (principal.type()) {
			case PERSON -> "person:" + principal.personId();
			case SERVICE_ACCOUNT -> "service-account:" + principal.clientId();
			case SYSTEM_ADMIN_ACCOUNT -> "system-admin-account:" + principal.systemAdminAccountId();
		};
		RateLimiter.Decision decision = this.limiter.acquire(key, REQUESTS, this.requestsPerMinute);
		int limit = this.requestsPerMinute;
		String limitName = REQUESTS;
		if (decision.allowed() && "POST".equals(request.getMethod())
				&& RequestSizeConfiguration.BATCH_PATH.equals(RequestPaths.normalized(request))) {
			decision = this.limiter.acquire(key, ENTITY_BATCH, this.batchesPerMinute);
			limit = this.batchesPerMinute;
			limitName = ENTITY_BATCH;
		}
		else if (decision.allowed() && "GET".equals(request.getMethod())
				&& ANALYSIS_EXPORT_PATH.equals(RequestPaths.normalized(request))) {
			decision = this.limiter.acquire(key, ANALYSIS_EXPORT, this.exportsPerMinute);
			limit = this.exportsPerMinute;
			limitName = ANALYSIS_EXPORT;
		}
		else if (decision.allowed() && "GET".equals(request.getMethod())
				&& CATALOG_EXPORT_PATH.matcher(RequestPaths.normalized(request)).matches()) {
			decision = this.limiter.acquire(key, CATALOG_EXPORT, this.catalogExportsPerMinute);
			limit = this.catalogExportsPerMinute;
			limitName = CATALOG_EXPORT;
		}
		else if (decision.allowed() && "GET".equals(request.getMethod())
				&& PERSONAL_DATA_EXPORT_PATH.matcher(RequestPaths.normalized(request)).matches()) {
			decision = this.limiter.acquire(key, PERSONAL_DATA_EXPORT, this.personalDataExportsPerMinute);
			limit = this.personalDataExportsPerMinute;
			limitName = PERSONAL_DATA_EXPORT;
		}
		if (decision.allowed()) {
			chain.doFilter(request, response);
			return;
		}
		if (decision.firstRejection()) {
			this.audit.appendIndependently(new AuditEvent("auth.throttled", AuditEvent.Category.SECURITY,
					AuditEvent.Severity.WARNING, AuditEvent.Outcome.DENIED, AuditEvent.Source.API,
					Sessions.actor(principal), null, null,
					Map.of("scope", "principal", "limit", limitName, "limitPerMinute", limit)));
		}
		response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(decision.retryAfterSeconds()));
		Problems.write(response, 429, "too-many-requests", "Too many requests");
	}

}
