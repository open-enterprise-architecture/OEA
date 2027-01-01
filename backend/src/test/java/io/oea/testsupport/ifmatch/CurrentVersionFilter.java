package io.oea.testsupport.ifmatch;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.BeansException;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextAware;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Test support (change api-2-if-match-shared-resources, ADR-052): adds {@code If-Match} with the current version to a
 * write of a shared resource that carries none, as a client does that reads the version first. The tests that were
 * written before the rule exercise the behavior of the resources through it; the tests of the rule send
 * {@link #WITHOUT_FILTER} to see the request as it is. A write with its own {@code If-Match} is never changed.
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CurrentVersionFilter extends OncePerRequestFilter implements ApplicationContextAware {

	/** A request with this header reaches the application exactly as sent. */
	public static final String WITHOUT_FILTER = "X-Test-Without-Version-Filter";

	private static final String UUID = "([0-9a-fA-F-]{36})";

	private static final String ANY = "([^/]+)";

	private static final String CONFIGURATION_SQL = "SELECT version FROM metamodel_configurations WHERE id = ?::uuid";

	private static final String VISIBILITY = "SELECT %s FROM visibility_settings WHERE id = 1";

	/** One versioned write: its methods, its path under {@code /api/v1}, and the query for the version. */
	private record Rule(Set<String> methods, Pattern path, String sql, int group) {

		static Rule of(String methods, String path, String sql, int group) {
			return new Rule(Set.of(methods.split("\\|")), Pattern.compile("/api/v1" + path), sql, group);
		}

	}

	private static final List<Rule> RULES = List.of(
			Rule.of("PUT", "/plateaus/" + UUID, "SELECT version FROM plateaus WHERE id = ?::uuid", 1),
			Rule.of("POST", "/plateaus/" + UUID + "/go-live", "SELECT version FROM plateaus WHERE id = ?::uuid", 1),
			Rule.of("PUT|DELETE", "/solutions/" + UUID + "/deltas/" + UUID,
					"SELECT version FROM entity_deltas WHERE id = ?::uuid", 2),
			Rule.of("POST", "/solutions/" + UUID + "/deltas/" + UUID + "/resolution",
					"SELECT version FROM entity_deltas WHERE id = ?::uuid", 2),
			Rule.of("DELETE", "/catalogs/" + UUID, "SELECT version FROM catalogs WHERE id = ?::uuid", 1),
			Rule.of("PUT", "/catalogs/" + UUID + "/columns", "SELECT version FROM catalogs WHERE id = ?::uuid", 1),
			Rule.of("POST", "/catalogs/" + UUID + "/(?:joins|filters|views)",
					"SELECT version FROM catalogs WHERE id = ?::uuid", 1),
			Rule.of("PUT|DELETE", "/catalogs/" + UUID + "/(?:joins|filters|views)/" + ANY,
					"SELECT version FROM catalogs WHERE id = ?::uuid", 1),
			Rule.of("PATCH|DELETE", "/tree-nodes/" + UUID, "SELECT version FROM tree_nodes WHERE id = ?::uuid", 1),
			Rule.of("PUT", "/tree-nodes/" + UUID + "/position", "SELECT version FROM tree_nodes WHERE id = ?::uuid", 1),
			Rule.of("DELETE", "/tree-nodes/" + UUID + "/items/" + UUID,
					"SELECT version FROM tree_node_items WHERE id = ?::uuid", 2),
			Rule.of("PUT", "/tree-nodes/" + UUID + "/items/" + UUID + "/position",
					"SELECT version FROM tree_node_items WHERE id = ?::uuid", 2),
			Rule.of("PUT", "/admin/property-visibility", VISIBILITY.formatted("property_visibility_version"), 0),
			Rule.of("PUT", "/admin/property-visibility/person-metatype", VISIBILITY.formatted("person_metatype_version"),
					0),
			Rule.of("PUT", "/admin/property-visibility/override-roles", VISIBILITY.formatted("override_roles_version"), 0),
			Rule.of("PUT", "/admin/history-visibility", VISIBILITY.formatted("history_visibility_version"), 0),
			Rule.of("PUT", "/admin/property-visibility/person-link-mapping",
					"SELECT version FROM person_link_mapping WHERE id = 1", 0),
			Rule.of("PUT", "/admin/auth/providers/" + UUID, "SELECT version FROM auth_providers WHERE id = ?::uuid", 1),
			Rule.of("PUT|DELETE", "/admin/idp-group-mappings/" + UUID,
					"SELECT version FROM idp_group_mappings WHERE id = ?::uuid", 1),
			Rule.of("PUT|DELETE", "/admin/roles/" + ANY, "SELECT version FROM authorization_roles WHERE id = ?", 1),
			Rule.of("DELETE", "/admin/persons/" + ANY + "/identities/" + UUID,
					"SELECT version FROM person_identities WHERE id = ?::uuid", 2),
			Rule.of("PUT", "/admin/persons/([0-9]+)/entity-link", "SELECT version FROM persons WHERE id = ?::bigint", 1),
			Rule.of("POST", "/admin/persons/([0-9]+)/status", "SELECT version FROM persons WHERE id = ?::bigint", 1),
			Rule.of("PUT|DELETE", "/admin/service-accounts/" + UUID,
					"SELECT p.version FROM persons p WHERE p.id = (SELECT person_id FROM machine_credentials "
							+ "WHERE client_id = ?::uuid LIMIT 1)",
					1),
			Rule.of("PUT", "/admin/settings/password-policy",
					"SELECT password_policy_version FROM system_settings WHERE id = 1", 0),
			Rule.of("PUT", "/admin/settings/second-factor-policy",
					"SELECT second_factor_policy_version FROM system_settings WHERE id = 1", 0),
			Rule.of("PUT", "/admin/settings/privileged-change-approval",
					"SELECT privileged_change_approval_version FROM system_settings WHERE id = 1", 0),
			Rule.of("PUT", "/metamodel/settings/reimport-policy",
					"SELECT version FROM metamodel_configurations WHERE id = '00000000-0000-0000-0000-000000000001'", 0),
			Rule.of("PUT", "/metamodel/labels/" + ANY, "SELECT version FROM metamodel_label_versions WHERE locale = ?", 1),
			Rule.of("PUT|DELETE", "/metamodel/configurations/" + UUID, CONFIGURATION_SQL, 1),
			Rule.of("PUT|DELETE", "/metamodel/metatypes/" + UUID, "SELECT version FROM metatypes WHERE id = ?::uuid", 1),
			Rule.of("PUT", "/metamodel/metatypes/" + UUID + "/(?:reimport-policy|parallel-changes|mention-before-go-live)",
					"SELECT version FROM metatypes WHERE id = ?::uuid", 1),
			Rule.of("POST", "/metamodel/metatypes/" + UUID + "/property-mappings",
					"SELECT version FROM metatypes WHERE id = ?::uuid", 1),
			Rule.of("DELETE", "/metamodel/metatypes/" + UUID + "/property-mappings/" + ANY,
					"SELECT version FROM metatypes WHERE id = ?::uuid", 1),
			Rule.of("PUT|DELETE", "/metamodel/property-categories/" + UUID,
					"SELECT version FROM property_categories WHERE id = ?::uuid", 1),
			Rule.of("PUT|DELETE", "/metamodel/property-definitions/" + UUID,
					"SELECT version FROM property_definitions WHERE id = ?::uuid", 1),
			Rule.of("POST", "/metamodel/property-definitions/" + UUID + "/enum-values",
					"SELECT version FROM property_definitions WHERE id = ?::uuid", 1),
			Rule.of("DELETE", "/metamodel/property-definitions/" + UUID + "/enum-values/" + ANY,
					"SELECT version FROM property_definitions WHERE id = ?::uuid", 1));

	private ApplicationContext context;

	@Override
	public void setApplicationContext(ApplicationContext context) throws BeansException {
		this.context = context;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		String version = missingIfMatch(request) ? currentVersion(request) : null;
		chain.doFilter((version != null) ? new WithIfMatch(request, "\"" + version + "\"") : request, response);
	}

	private static boolean missingIfMatch(HttpServletRequest request) {
		return request.getHeader("If-Match") == null && request.getHeader(WITHOUT_FILTER) == null;
	}

	private String currentVersion(HttpServletRequest request) {
		JdbcTemplate jdbc = (this.context != null) ? this.context.getBeanProvider(JdbcTemplate.class).getIfAvailable() : null;
		if (jdbc == null) {
			return null;
		}
		String path = request.getRequestURI();
		for (Rule rule : RULES) {
			Matcher matcher = rule.path().matcher(path);
			if (rule.methods().contains(request.getMethod()) && matcher.matches()) {
				try {
					List<Integer> found = (rule.group() == 0) ? jdbc.queryForList(rule.sql(), Integer.class)
							: jdbc.queryForList(rule.sql(), Integer.class, matcher.group(rule.group()));
					// a row that does not exist: version 1, so that the application answers 404 as before
					return String.valueOf(found.isEmpty() ? 1 : found.get(0));
				}
				catch (RuntimeException ex) {
					return "1";
				}
			}
		}
		return null;
	}

	private static final class WithIfMatch extends HttpServletRequestWrapper {

		private final String value;

		WithIfMatch(HttpServletRequest request, String value) {
			super(request);
			this.value = value;
		}

		@Override
		public String getHeader(String name) {
			return "If-Match".equalsIgnoreCase(name) ? this.value : super.getHeader(name);
		}

		@Override
		public Enumeration<String> getHeaders(String name) {
			return "If-Match".equalsIgnoreCase(name) ? Collections.enumeration(List.of(this.value)) : super.getHeaders(name);
		}

		@Override
		public Enumeration<String> getHeaderNames() {
			Set<String> names = new LinkedHashSet<>(Collections.list(super.getHeaderNames()));
			names.add("If-Match");
			return Collections.enumeration(names);
		}

	}

}
