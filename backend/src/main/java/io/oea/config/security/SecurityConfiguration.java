package io.oea.config.security;

import io.oea.app.login.AccessTokens;
import io.oea.app.security.PermissionDenials;
import io.oea.app.security.PermissionResolver;
import io.oea.app.security.Sessions;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import io.oea.app.rendering.PortalContentSecurityPolicy;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.header.writers.ContentSecurityPolicyHeaderWriter;
import org.springframework.security.web.header.HeaderWriter;
import org.springframework.security.web.header.writers.DelegatingRequestMatcherHeaderWriter;
import org.springframework.security.web.header.writers.frameoptions.XFrameOptionsHeaderWriter;
import org.springframework.security.web.header.writers.frameoptions.XFrameOptionsHeaderWriter.XFrameOptionsMode;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * L1 authentication (ADR-032 §8, REQ-163): only the public operations of the contract are
 * reachable without a session. Security headers and CORS per REQ-187. Outside {@code /api/},
 * {@code GET} and {@code HEAD} are open: there the backend serves only the files of the web
 * portal, whose login runs in the portal, with the portal's content security policy (design D3,
 * D4 of s9-portal-catalogs).
 */
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@Configuration(proxyBeanMethods = false)
public class SecurityConfiguration implements WebMvcConfigurer {

	/** Content security policy of the API responses. */
	public static final String API_CONTENT_SECURITY_POLICY = "default-src 'none'; frame-ancestors 'none'";

	/**
	 * Content security policy of the web portal, shared with the frontend smoke test (D4). Styles
	 * allow 'unsafe-inline': Nuxt UI writes its color variables as a style element at runtime
	 * ("nuxt-ui-colors"), which the smoke test reported; scripts stay 'self' only.
	 */
	public static final String PORTAL_CONTENT_SECURITY_POLICY = portalPolicy();

	/** The page of the Draw.io preview, which frames itself under a policy of its own (design D5 of us-078-plantuml-drawio). */
	public static final String VIEWER_PATH = "/drawio-viewer/";

	private static final RequestMatcher VIEWER = (request) -> viewer(request);

	private static final RequestMatcher PORTAL_PAGE = (request) -> !api(request) && !viewer(request);

	private static final RequestMatcher API = (request) -> api(request);

	/** Reads of portal files; actuator paths stay closed even though no endpoint is exposed. */
	private static final RequestMatcher PORTAL_READ = (request) -> !api(request) && !actuator(request)
			&& ("GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod()));

	private final ContractAuthorizationRules rules;

	private final PermissionResolver permissions;

	private final PermissionDenials denials;

	private final PortalContentSecurityPolicy portalPolicy;

	public SecurityConfiguration(ContractAuthorizationRules rules, PermissionResolver permissions,
			PermissionDenials denials, ObjectProvider<PortalContentSecurityPolicy> portalPolicy) {
		this.portalPolicy = portalPolicy.getIfAvailable();
		this.rules = rules;
		this.permissions = permissions;
		this.denials = denials;
	}

	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http, Sessions sessions, AccessTokens tokens,
			@Value("${oea.security.cors.allowed-origins:}") List<String> allowedOrigins) throws Exception {
		http.csrf((csrf) -> csrf.disable())
			.httpBasic((basic) -> basic.disable())
			.formLogin((form) -> form.disable())
			.logout((logout) -> logout.disable())
			.requestCache((cache) -> cache.disable())
			.sessionManagement((session) -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.cors((cors) -> cors.configurationSource(cors(allowedOrigins)))
			.headers((headers) -> headers
				.httpStrictTransportSecurity((hsts) -> hsts.includeSubDomains(true)
					.maxAgeInSeconds(31536000)
					.requestMatcher((request) -> true))
				.contentTypeOptions((options) -> {
				})
				.referrerPolicy((referrer) -> referrer.policy(ReferrerPolicy.NO_REFERRER))
				.addHeaderWriter(new DelegatingRequestMatcherHeaderWriter(API,
						new ContentSecurityPolicyHeaderWriter(API_CONTENT_SECURITY_POLICY)))
				.addHeaderWriter(new DelegatingRequestMatcherHeaderWriter(PORTAL_PAGE, portalPolicyWriter()))
				.addHeaderWriter(new DelegatingRequestMatcherHeaderWriter(VIEWER, (request, response) -> response
					.setHeader("Content-Security-Policy", PortalContentSecurityPolicy.viewerPolicy(origin(request)))))
				.addHeaderWriter(new DelegatingRequestMatcherHeaderWriter((request) -> !viewer(request),
						new XFrameOptionsHeaderWriter(XFrameOptionsMode.DENY)))
				.addHeaderWriter(new DelegatingRequestMatcherHeaderWriter(VIEWER,
						new XFrameOptionsHeaderWriter(XFrameOptionsMode.SAMEORIGIN)))
				.frameOptions((frame) -> frame.disable()))
			.addFilterBefore(new OeaTokenFilter(tokens), AnonymousAuthenticationFilter.class)
			.addFilterAfter(new OeaSessionFilter(sessions), OeaTokenFilter.class)
			.addFilterAfter(new CsrfOriginFilter(allowedOrigins), OeaSessionFilter.class)
			.exceptionHandling((exceptions) -> exceptions
				.authenticationEntryPoint((request, response, ex) -> Problems.write(response,
						HttpServletResponse.SC_UNAUTHORIZED, "unauthenticated", "Authentication required"))
				.accessDeniedHandler((request, response, ex) -> Problems.write(response,
						HttpServletResponse.SC_FORBIDDEN, "forbidden", "Forbidden")))
			.authorizeHttpRequests((authorize) -> {
				for (ContractAuthorizationRules.PublicEndpoint endpoint : this.rules.publicEndpoints()) {
					authorize.requestMatchers(HttpMethod.valueOf(endpoint.method()), endpoint.pathPattern()).permitAll();
				}
				authorize.requestMatchers("/error").permitAll()
					.requestMatchers(PORTAL_READ)
					.permitAll()
					.anyRequest()
					.authenticated();
			});
		return http.build();
	}

	@Override
	public void addInterceptors(InterceptorRegistry registry) {
		registry.addInterceptor(new AuthorizationInterceptor(this.rules, this.permissions, this.denials))
			.addPathPatterns(ContractAuthorizationRules.API_PREFIX + "/**");
		registry.addInterceptor(new NotImplementedInterceptor())
			.addPathPatterns(ContractAuthorizationRules.API_PREFIX + "/**");
	}

	/** The base policy with the frame sources that follow the stored Draw.io editor URL (design D7). */
	private HeaderWriter portalPolicyWriter() {
		return (request, response) -> response.setHeader("Content-Security-Policy", (this.portalPolicy != null)
				? this.portalPolicy.policy(PORTAL_CONTENT_SECURITY_POLICY) : PORTAL_CONTENT_SECURITY_POLICY);
	}

	/** The external origin of the request: {@code X-Forwarded-*} of a trusted proxy are applied by the server. */
	static String origin(HttpServletRequest request) {
		String scheme = request.getScheme().toLowerCase(Locale.ROOT);
		int port = request.getServerPort();
		boolean defaultPort = (scheme.equals("https") && port == 443) || (scheme.equals("http") && port == 80);
		return scheme + "://" + request.getServerName().toLowerCase(Locale.ROOT) + (defaultPort ? "" : ":" + port);
	}

	private static boolean viewer(HttpServletRequest request) {
		String path = request.getRequestURI().substring(request.getContextPath().length());
		return path.startsWith(VIEWER_PATH);
	}

	private static boolean api(HttpServletRequest request) {
		String path = request.getRequestURI().substring(request.getContextPath().length());
		return path.equals("/api") || path.startsWith("/api/");
	}

	private static boolean actuator(HttpServletRequest request) {
		String path = request.getRequestURI().substring(request.getContextPath().length());
		return path.equals("/actuator") || path.startsWith("/actuator/");
	}

	private static String portalPolicy() {
		try {
			return new ClassPathResource("portal/content-security-policy.txt").getContentAsString(StandardCharsets.UTF_8)
				.strip();
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	private static UrlBasedCorsConfigurationSource cors(List<String> allowedOrigins) {
		UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
		if (!allowedOrigins.isEmpty()) {
			CorsConfiguration configuration = new CorsConfiguration();
			configuration.setAllowedOrigins(allowedOrigins);
			configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE"));
			configuration.setAllowedHeaders(List.of("Content-Type", CsrfOriginFilter.HEADER, "X-Request-Id",
					OeaSessionFilter.BACKGROUND_HEADER));
			// the file name and the cut of an export (US-181 D7); neither is a CORS-safelisted response header
			configuration.setExposedHeaders(List.of("Content-Disposition", "X-OEA-Truncated"));
			configuration.setAllowCredentials(true);
			source.registerCorsConfiguration("/**", configuration);
		}
		return source;
	}

}
