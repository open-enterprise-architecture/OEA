package io.oea.app.metamodel;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;

import io.oea.config.security.CsrfOriginFilter;
import io.oea.config.security.SessionCookie;
import io.oea.testsupport.auth.TestPrincipals.TestSession;
import jakarta.servlet.http.Cookie;
import java.util.List;
import java.util.UUID;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Base of the tests of the exchange of a single viewpoint (change us-079-viewpoint-exchange) at API level: the
 * requests of the three operations, the helpers that build own viewpoints and the reading of audit events. It runs on
 * the database of {@link MetamodelFileImportBase} with the four shipped packages.
 */
abstract class ViewpointFileBase extends MetamodelFileImportBase {

	static final String VIEWPOINTS = "/api/v1/admin/viewpoints";

	static final String VP_PREVIEW = VIEWPOINTS + "/import/preview";

	static final String VP_IMPORT = VIEWPOINTS + "/import";

	// ── requests ──────────────────────────────────────────────────────────────

	MvcTestResult exportVp(TestSession session, UUID id, String format) {
		String query = (format != null) ? "?format=" + format : "";
		return this.mvc.get()
			.uri(java.net.URI.create(VIEWPOINTS + "/" + id + "/export" + query))
			.cookie(new Cookie(SessionCookie.NAME, session.token()))
			.exchange();
	}

	byte[] exportedVp(UUID id, String format) {
		MvcTestResult result = exportVp(this.admin, id, format);
		org.assertj.core.api.Assertions.assertThat(result.getResponse().getStatus()).as(() -> content(result))
			.isEqualTo(200);
		return result.getResponse().getContentAsByteArray();
	}

	MvcTestResult previewVp(TestSession session, byte[] file) {
		return perform(session, VP_PREVIEW, "viewpoint.yaml", file, null);
	}

	MvcTestResult previewVp(byte[] file) {
		return previewVp(this.admin, file);
	}

	MvcTestResult createVp(byte[] file, String name) {
		return importVp(this.admin, file, "create", name, null, null);
	}

	MvcTestResult overwriteVp(byte[] file, UUID target, int version) {
		return importVp(this.admin, file, "overwrite", null, target, version);
	}

	MvcTestResult importVp(TestSession session, byte[] file, String mode, String name, UUID target, Integer version) {
		var request = new java.util.LinkedHashMap<String, String>();
		if (mode != null) {
			request.put("mode", mode);
		}
		if (name != null) {
			request.put("name", name);
		}
		if (target != null) {
			request.put("targetId", target.toString());
		}
		if (version != null) {
			request.put("targetVersion", version.toString());
		}
		return perform(session, VP_IMPORT, "viewpoint.yaml", file, request);
	}

	MvcTestResult perform(TestSession session, String path, String fileName, byte[] file,
			java.util.Map<String, String> parts) {
		var request = multipart(path).file(new MockMultipartFile("file", fileName, "application/octet-stream", file));
		if (parts != null) {
			parts.forEach(request::param);
		}
		return this.mvc.perform(request.cookie(new Cookie(SessionCookie.NAME, session.token()))
			.header(CsrfOriginFilter.HEADER, session.csrfToken()));
	}

	// ── own viewpoints ────────────────────────────────────────────────────────

	UUID type(String name, boolean connection) {
		return metatype(name, connection, null);
	}

	UUID vp(String name, List<UUID> elements, List<UUID> connections) {
		UUID id = viewpoint(name);
		elements.forEach((type) -> this.jdbc.update(
				"INSERT INTO viewpoint_metatypes (viewpoint_id, metatype_id) VALUES (?, ?)", id, type));
		connections.forEach((type) -> this.jdbc.update(
				"INSERT INTO viewpoint_connection_types (viewpoint_id, metatype_id) VALUES (?, ?)", id, type));
		return id;
	}

	void mapped(UUID viewpoint, UUID type, String element) {
		this.jdbc.update("""
				INSERT INTO viewpoint_mappings (viewpoint_id, metatype_id, notation_element) VALUES (?, ?, ?)""",
				viewpoint, type, element);
	}

	void sized(UUID viewpoint, UUID type, int width, int height) {
		this.jdbc.update("""
				INSERT INTO viewpoint_sizes (viewpoint_id, metatype_id, width_pt, height_pt) VALUES (?, ?, ?, ?)""",
				viewpoint, type, width, height);
	}

	void lengthOf(UUID viewpoint, UUID type, int length) {
		this.jdbc.update("INSERT INTO viewpoint_sizes (viewpoint_id, metatype_id, length_pt) VALUES (?, ?, ?)",
				viewpoint, type, length);
	}

	/** A viewpoint of a package: its ID and name. */
	String packageViewpointName() {
		return this.jdbc.queryForObject("""
				SELECT name FROM viewpoints WHERE viewpoint_type = 'system-defined' ORDER BY name LIMIT 1""",
				String.class);
	}

	UUID packageViewpoint() {
		return this.jdbc.queryForObject("""
				SELECT id FROM viewpoints WHERE viewpoint_type = 'system-defined' ORDER BY name LIMIT 1""", UUID.class);
	}

	int version(UUID viewpoint) {
		return this.jdbc.queryForObject("SELECT version FROM viewpoints WHERE id = ?", Integer.class, viewpoint);
	}

	int viewpointCount(String name) {
		return this.jdbc.queryForObject("SELECT count(*) FROM viewpoints WHERE lower(name) = lower(?)", Integer.class,
				name);
	}

	// ── files and events ──────────────────────────────────────────────────────

	static ObjectNode tree(byte[] file) {
		return (ObjectNode) yaml(file);
	}

	static byte[] json(JsonNode tree) {
		return JsonMapper.shared().writeValueAsBytes(tree);
	}

	int events(String type) {
		return this.jdbc.queryForObject("SELECT count(*) FROM audit.events WHERE event_type = ?", Integer.class, type);
	}

	/** The latest event of the type: its category, severity, outcome, target and details. */
	JsonNode lastEvent(String type) {
		String json = this.jdbc.queryForObject("""
				SELECT jsonb_build_object('category', event_category, 'severity', severity, 'outcome', outcome,
				    'targetType', target_type, 'targetId', target_id, 'details', details)::text
				FROM audit.events WHERE event_type = ? ORDER BY id DESC LIMIT 1""", String.class, type);
		return JsonMapper.shared().readTree(json);
	}

	int viewpointEvents() {
		return this.jdbc.queryForObject("SELECT count(*) FROM audit.events WHERE event_type LIKE 'viewpoint.%'",
				Integer.class);
	}

}
