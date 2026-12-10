package io.oea.app.platform;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.security.Sessions;
import io.oea.config.security.CsrfOriginFilter;
import io.oea.config.security.SessionCookie;
import io.oea.core.repository.SystemAdminAccountRepository;
import io.oea.testsupport.auth.TestPrincipals;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import io.oea.testsupport.containers.OeaDatabase;
import io.oea.testsupport.containers.OeaDatabases;
import io.oea.testsupport.containers.OeaPostgres;
import io.oea.testsupport.containers.OeaTestKeys;
import io.oea.testsupport.contract.Contract;
import io.oea.testsupport.ifmatch.CurrentVersionFilter;
import jakarta.servlet.http.Cookie;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Spec platform/optimistic-locking "Contract rule" on the served operations (ADR-052): every {@code PUT}, {@code PATCH}
 * and {@code DELETE} outside {@code /me/} declares the required {@code If-Match}, and every operation with a required
 * {@code If-Match} answers 428 without it, whatever else the request holds.
 */
@SpringBootTest
@AutoConfigureMockMvc
class IfMatchRuleTests {

	/**
	 * An own database: the test session needs an OIDC provider, which in the shared database would stop later
	 * contexts without {@code oea.web.public-url} at the stored-provider guard.
	 */
	private static final OeaDatabase postgres = OeaDatabases.freshMigrated();

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		registry.add("spring.datasource.url", postgres::getJdbcUrl);
		registry.add("spring.datasource.username", () -> "oea_app");
		registry.add("spring.datasource.password", () -> OeaPostgres.ROLE_PASSWORDS.get("oea_app"));
		registry.add("oea.bootstrap.setup-token-file", () -> tempDirectory() + "/setup-token");
		registry.add("oea.security.kek.current", OeaTestKeys::sharedKeyFile);
		registry.add("oea.web.public-url", () -> "https://oea.example.org");
	}

	@AfterAll
	static void stop() {
		postgres.stop();
	}

	private static String tempDirectory() {
		try {
			return java.nio.file.Files.createTempDirectory("oea-if-match-rule").toString();
		}
		catch (java.io.IOException ex) {
			throw new java.io.UncheckedIOException(ex);
		}
	}

	/** The operations of the contract that are planned, not implemented. */
	private static final java.util.Set<String> PLANNED = planned();

	private static java.util.Set<String> planned() {
		java.util.Set<String> planned = new java.util.HashSet<>();
		Contract.root().path("paths").forEach((item) -> item.forEach((operation) -> {
			if (operation.isObject() && "planned".equals(operation.path("x-oea-status").asString())) {
				planned.add(operation.path("operationId").asString());
			}
		}));
		return planned;
	}

	@Autowired
	private MockMvcTester mvc;

	@Autowired
	private RequestMappingHandlerMapping requestMappingHandlerMapping;

	@Autowired
	private Sessions sessions;

	@Autowired
	private SystemAdminAccountRepository accounts;

	@Autowired
	private JdbcTemplate jdbc;

	/** One served operation with its path pattern, method and the handler. */
	private record Served(String method, String pattern, HandlerMethod handler) {

		boolean requiresIfMatch() {
			return java.util.Arrays.stream(this.handler.getMethodParameters()).anyMatch(IfMatchRuleTests::isIfMatch);
		}

		@Override
		public String toString() {
			return this.method + " " + this.pattern;
		}

	}

	private List<Served> served() {
		List<Served> served = new ArrayList<>();
		this.requestMappingHandlerMapping.getHandlerMethods().forEach((RequestMappingInfo info, HandlerMethod handler) -> {
			for (String pattern : info.getPatternValues()) {
				// the planned operations answer 501 and change nothing
				if (pattern.startsWith("/api/v1/") && !PLANNED.contains(handler.getMethod().getName())) {
					info.getMethodsCondition().getMethods().forEach((method) -> served.add(new Served(method.name(), pattern, handler)));
				}
			}
		});
		return served;
	}

	private static boolean isIfMatch(MethodParameter parameter) {
		RequestHeader header = parameter.getParameterAnnotation(RequestHeader.class);
		return header != null && "If-Match".equalsIgnoreCase(header.value().isEmpty() ? header.name() : header.value())
				&& header.required();
	}

	@Test
	void everyWriteOutsideMeRequiresIfMatch() {
		List<Served> operations = served();
		assertThat(operations.size()).isGreaterThan(100);
		List<String> missing = operations.stream()
			.filter((operation) -> List.of("PUT", "PATCH", "DELETE").contains(operation.method()))
			.filter((operation) -> !operation.pattern().startsWith("/api/v1/me/"))
			.filter((operation) -> !operation.requiresIfMatch())
			.map(Served::toString)
			.toList();
		assertThat(missing).as("writes without the required If-Match").isEmpty();
	}

	@Test
	void theOwnResourcesUnderMeAreTheOnlyWritesWithoutIfMatch() {
		List<String> exempt = served().stream()
			.filter((operation) -> List.of("PUT", "PATCH", "DELETE").contains(operation.method()))
			.filter((operation) -> !operation.requiresIfMatch())
			.map(Served::toString)
			.sorted()
			.toList();
		assertThat(exempt).containsExactly("DELETE /api/v1/me/second-factors/{credentialId}", "PUT /api/v1/me/preferences",
				"PUT /api/v1/me/preferences/spell-checking");
	}

	@Test
	void everyOperationWithARequiredIfMatchAnswers428WithoutIt() {
		TestSession admin = new TestPrincipals(this.sessions, this.accounts, this.jdbc).personWithIdpRoles("system-admin",
				"enterprise-architect", "metamodel-admin", "security-admin", "solution-architect", "viewer", "auditor");
		List<String> violations = new ArrayList<>();
		int checked = 0;
		for (Served operation : served()) {
			if (!operation.requiresIfMatch()) {
				continue;
			}
			checked++;
			MvcTestResult result = this.mvc.method(HttpMethod.valueOf(operation.method()))
				.uri(path(operation))
				.cookie(new Cookie(SessionCookie.NAME, admin.token()))
				.header(CsrfOriginFilter.HEADER, admin.csrfToken())
				.header(CurrentVersionFilter.WITHOUT_FILTER, "true")
				.contentType("application/json")
				.content("{}")
				.exchange();
			int status = result.getResponse().getStatus();
			if (status != 428) {
				violations.add(operation + ": " + status);
			}
		}
		assertThat(checked).isGreaterThanOrEqualTo(90);
		assertThat(violations).isEmpty();
	}

	/** The path with a value of the type of each path variable, so that the binding reaches the header. */
	private static String path(Served operation) {
		String path = operation.pattern();
		for (MethodParameter parameter : operation.handler().getMethodParameters()) {
			PathVariable variable = parameter.getParameterAnnotation(PathVariable.class);
			if (variable == null) {
				continue;
			}
			String name = variable.value().isEmpty() ? variable.name() : variable.value();
			Class<?> type = parameter.getParameterType();
			String value = UUID.class.equals(type) ? new UUID(0, 0).toString()
					: (Integer.class.equals(type) || Long.class.equals(type) || int.class.equals(type)) ? "1" : "de";
			path = path.replace("{" + name + "}", value);
		}
		return path;
	}

}
