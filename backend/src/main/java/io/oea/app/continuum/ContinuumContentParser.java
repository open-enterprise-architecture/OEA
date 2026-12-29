package io.oea.app.continuum;

import io.oea.app.shared.ContinuumPackageReader;
import io.oea.app.shared.ContinuumPackageRejectedException;
import io.oea.app.continuum.ContinuumContent.Connection;
import io.oea.app.continuum.ContinuumContent.ConnectionPart;
import io.oea.app.continuum.ContinuumContent.Content;
import io.oea.app.continuum.ContinuumContent.Element;
import io.oea.app.continuum.ContinuumContent.ElementPart;
import io.oea.app.shared.ContinuumPackageReader.Kind;
import io.oea.app.shared.ContinuumPackageReader.Node;
import io.oea.app.shared.ContinuumPackageReader.Parsed;
import io.oea.app.shared.ContinuumPackageRejectedException.PackageError;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * The schema check of a content package (stage A, step 1 of design D3 of us-112-continuum-content-import): the
 * members of design D1 with their types, formats and limits, unknown members, and the consistency of the package
 * (unique IDs, parents and endpoints inside the package). Every error names the line and the JSON pointer; the
 * errors of the step are collected up to the limit of the answer.
 */
final class ContinuumContentParser {

	static final int MAX_ELEMENTS = 5000;

	static final int MAX_CONNECTIONS = 20000;

	static final int MAX_NAME = 255;

	static final int MAX_TEXT = 2000;

	static final int MAX_VALUE = 10000;

	static final int MAX_VALUES = 100;

	static final Pattern PACKAGE_ID = Pattern.compile("^[a-z0-9][a-z0-9-]{1,62}$");

	private static final Set<String> ROOT = Set.of("formatVersion", "kind", "packageId", "packageVersion", "name",
			"publisher", "description", "source", "elements", "connections");

	private static final Set<String> ELEMENT = Set.of("id", "part", "name", "description", "parentId", "values");

	private static final Set<String> CONNECTION = Set.of("id", "part", "sourceId", "targetId", "description", "values");

	private final Parsed parsed;

	private final Errors errors;

	private ContinuumContentParser(Parsed parsed, Errors errors) {
		this.parsed = parsed;
		this.errors = errors;
	}

	/** The collected errors of a package, at most 100 listed. */
	static final class Errors {

		private final Parsed parsed;

		private final List<PackageError> list = new ArrayList<>();

		private boolean truncated;

		Errors(Parsed parsed) {
			this.parsed = parsed;
		}

		void add(String pointer, String code, String message) {
			add(parsed.lineOf(pointer), pointer, code, message);
		}

		void add(Integer line, String pointer, String code, String message) {
			if (this.list.size() >= ContinuumPackageRejectedException.MAX_ERRORS) {
				this.truncated = true;
				return;
			}
			this.list.add(new PackageError(line, pointer, code, message));
		}

		boolean isEmpty() {
			return this.list.isEmpty();
		}

		List<PackageError> list() {
			return this.list;
		}

		boolean truncated() {
			return this.truncated;
		}

		ContinuumPackageRejectedException exception() {
			return new ContinuumPackageRejectedException(this.list, this.truncated);
		}

	}

	/** The content of the file, or the errors of its schema and consistency in {@code errors}. */
	static Content parse(Parsed parsed, Errors errors) {
		// the errors of the structure: anchors, aliases, tags, merge keys, duplicate keys
		parsed.errors().forEach((error) -> errors.add(error.line(), error.field(), error.code(), error.message()));
		return new ContinuumContentParser(parsed, errors).content();
	}

	private Content content() {
		Node root = this.parsed.root();
		if (root.kind() != Kind.OBJECT) {
			this.errors.add("/", "INVALID_TYPE", "The package must be an object.");
			return null;
		}
		unknown(root, "", ROOT);
		if (!"1".equals(scalar(root.get("formatVersion")))) {
			this.errors.add("/formatVersion", root.get("formatVersion") == null ? "REQUIRED" : "INVALID_VALUE",
					"The formatVersion must be \"1\".");
		}
		if (!"continuum-content".equals(scalar(root.get("kind")))) {
			this.errors.add("/kind", root.get("kind") == null ? "REQUIRED" : "INVALID_VALUE",
					"The kind must be \"continuum-content\".");
		}
		String packageId = text(root, "", "packageId", 2, 63, true);
		if (packageId != null && !PACKAGE_ID.matcher(packageId).matches() && packageId.length() >= 2
				&& packageId.length() <= 63) {
			this.errors.add("/packageId", "INVALID_VALUE",
					"The packageId must consist of lower case letters, digits and hyphens and not start with a hyphen.");
		}
		String version = text(root, "", "packageVersion", 1, 32, true);
		String name = text(root, "", "name", 1, 200, true);
		String publisher = text(root, "", "publisher", 1, 200, true);
		String description = text(root, "", "description", 0, MAX_TEXT, false);
		String source = text(root, "", "source", 0, MAX_TEXT, false);
		List<Element> elements = new ArrayList<>();
		List<Connection> connections = new ArrayList<>();
		Node elementNodes = array(root, "elements", MAX_ELEMENTS);
		if (elementNodes != null) {
			for (int i = 0; i < elementNodes.items().size(); i++) {
				Element element = element(elementNodes.items().get(i), i);
				if (element != null) {
					elements.add(element);
				}
			}
		}
		Node connectionNodes = array(root, "connections", MAX_CONNECTIONS);
		if (connectionNodes != null) {
			for (int i = 0; i < connectionNodes.items().size(); i++) {
				Connection connection = connection(connectionNodes.items().get(i), i);
				if (connection != null) {
					connections.add(connection);
				}
			}
		}
		if (this.errors.isEmpty()) {
			consistency(elements, connections);
		}
		return new Content(packageId, version, name, publisher, description, source, elements, connections);
	}

	private Node array(Node root, String member, int max) {
		Node node = root.get(member);
		if (node == null) {
			this.errors.add("/" + member, "REQUIRED", "The member " + member + " is required.");
			return null;
		}
		if (node.kind() != Kind.ARRAY) {
			this.errors.add("/" + member, "INVALID_TYPE", "The member " + member + " must be an array.");
			return null;
		}
		if (node.items().size() > max) {
			this.errors.add("/" + member, "INVALID_VALUE",
					"The package may contain at most " + max + " " + member + ".");
			return null;
		}
		return node;
	}

	private Element element(Node node, int index) {
		String base = "/elements/" + index;
		if (node.kind() != Kind.OBJECT) {
			this.errors.add(base, "INVALID_TYPE", "An element must be an object.");
			return null;
		}
		int before = this.errors.list().size();
		unknown(node, base, ELEMENT);
		String id = uuid(node, base, "id", true);
		String partText = text(node, base, "part", 0, 100, true);
		ElementPart part = (partText != null) ? ElementPart.of(partText) : null;
		if (partText != null && part == null) {
			this.errors.add(base + "/part", "INVALID_VALUE",
					"The part must be one of abb, sbb, pattern, referenceArchitecture, trmCategory.");
		}
		String name = text(node, base, "name", 1, MAX_NAME, true);
		if (name != null && name.isBlank()) {
			this.errors.add(base + "/name", "REQUIRED", "The name must not be blank.");
		}
		String description = text(node, base, "description", 0, MAX_TEXT, false);
		String parentId = uuid(node, base, "parentId", false);
		if (parentId != null && part != null && part != ElementPart.TRM_CATEGORY) {
			this.errors.add(base + "/parentId", "PARENT_NOT_ALLOWED",
					"Only a trmCategory has a parent; building blocks relate through connections.");
		}
		Map<String, String> values = values(node, base);
		return (this.errors.list().size() > before || this.errors.truncated()) ? null
				: new Element(index, id, part, name, description, parentId, values);
	}

	private Connection connection(Node node, int index) {
		String base = "/connections/" + index;
		if (node.kind() != Kind.OBJECT) {
			this.errors.add(base, "INVALID_TYPE", "A connection must be an object.");
			return null;
		}
		int before = this.errors.list().size();
		unknown(node, base, CONNECTION);
		String id = uuid(node, base, "id", true);
		String partText = text(node, base, "part", 0, 100, true);
		ConnectionPart part = (partText != null) ? ConnectionPart.of(partText) : null;
		if (partText != null && part == null) {
			this.errors.add(base + "/part", "INVALID_VALUE", "The part must name a connection part of the continuum model.");
		}
		String source = uuid(node, base, "sourceId", true);
		String target = uuid(node, base, "targetId", true);
		String description = text(node, base, "description", 0, MAX_TEXT, false);
		Map<String, String> values = values(node, base);
		return (this.errors.list().size() > before || this.errors.truncated()) ? null
				: new Connection(index, id, part, source, target, description, values);
	}

	private Map<String, String> values(Node parent, String base) {
		Node node = parent.get("values");
		if (node == null || node.kind() == Kind.NULL) {
			return Map.of();
		}
		String pointer = base + "/values";
		if (node.kind() != Kind.OBJECT) {
			this.errors.add(pointer, "INVALID_TYPE", "The values must be an object.");
			return Map.of();
		}
		if (node.fields().size() > MAX_VALUES) {
			this.errors.add(pointer, "INVALID_VALUE", "An element may have at most " + MAX_VALUES + " values.");
			return Map.of();
		}
		Map<String, String> values = new LinkedHashMap<>();
		node.fields().forEach((key, value) -> {
			String where = pointer + "/" + key.replace("~", "~0").replace("/", "~1");
			if (value.kind() == Kind.OBJECT || value.kind() == Kind.ARRAY) {
				this.errors.add(where, "INVALID_TYPE", "A value must be a text, number or boolean.");
			}
			else if (value.scalar() != null && value.scalar().length() > MAX_VALUE) {
				this.errors.add(where, "INVALID_VALUE", "A value must not be longer than " + MAX_VALUE + " characters.");
			}
			else if (value.scalar() != null) {
				values.put(key, value.scalar());
			}
		});
		return values;
	}

	private void unknown(Node node, String base, Set<String> allowed) {
		node.fields().keySet().forEach((key) -> {
			if (!allowed.contains(key)) {
				this.errors.add(base + "/" + key, "UNKNOWN_MEMBER", "The member " + key + " is not part of the format.");
			}
		});
	}

	private String scalar(Node node) {
		return (node != null) ? node.scalar() : null;
	}

	/** A text member of {@code min} to {@code max} characters; {@code null} when missing or invalid. */
	private String text(Node parent, String base, String member, int min, int max, boolean required) {
		Node node = parent.get(member);
		String pointer = base + "/" + member;
		if (node == null || node.kind() == Kind.NULL) {
			if (required) {
				this.errors.add(pointer, "REQUIRED", "The member " + member + " is required.");
			}
			return null;
		}
		if (node.kind() != Kind.STRING) {
			this.errors.add(pointer, "INVALID_TYPE", "The member " + member + " must be a text.");
			return null;
		}
		String value = node.text();
		if (value.length() < min || value.length() > max) {
			this.errors.add(pointer, (value.isEmpty()) ? "REQUIRED" : "INVALID_VALUE", (min == 0)
					? "The member " + member + " must not be longer than " + max + " characters."
					: "The member " + member + " must have " + min + " to " + max + " characters.");
			return null;
		}
		return value;
	}

	private String uuid(Node parent, String base, String member, boolean required) {
		Node node = parent.get(member);
		String pointer = base + "/" + member;
		if (node == null || node.kind() == Kind.NULL) {
			if (required) {
				this.errors.add(pointer, "REQUIRED", "The member " + member + " is required.");
			}
			return null;
		}
		if (node.kind() != Kind.STRING) {
			this.errors.add(pointer, "INVALID_TYPE", "The member " + member + " must be a UUID.");
			return null;
		}
		try {
			return UUID.fromString(node.text()).toString();
		}
		catch (IllegalArgumentException ex) {
			this.errors.add(pointer, "INVALID_VALUE", "The member " + member + " must be a UUID.");
			return null;
		}
	}

	/** Unique IDs; a parent, a source and a target name elements of the package; a parent is a category. */
	private void consistency(List<Element> elements, List<Connection> connections) {
		Map<String, Element> byId = new HashMap<>();
		Set<String> seen = new HashSet<>();
		for (Element element : elements) {
			if (!seen.add(element.id())) {
				this.errors.add("/elements/" + element.index() + "/id", "DUPLICATE_ID",
						"The ID is used by another element or connection of the package.");
			}
			byId.putIfAbsent(element.id(), element);
		}
		for (Connection connection : connections) {
			if (!seen.add(connection.id())) {
				this.errors.add("/connections/" + connection.index() + "/id", "DUPLICATE_ID",
						"The ID is used by another element or connection of the package.");
			}
		}
		for (Element element : elements) {
			if (element.parentId() == null) {
				continue;
			}
			Element parent = byId.get(element.parentId());
			String pointer = "/elements/" + element.index() + "/parentId";
			if (parent == null) {
				this.errors.add(pointer, "PARENT_NOT_FOUND", "The parent is no element of the package.");
			}
			else if (parent.part() != ElementPart.TRM_CATEGORY) {
				this.errors.add(pointer, "PARENT_NOT_FOUND", "The parent is no trmCategory element of the package.");
			}
		}
		// a parent chain that returns to its start
		for (Element element : elements) {
			Set<String> chain = new HashSet<>();
			Element current = element;
			while (current != null && current.parentId() != null && chain.add(current.id())) {
				current = byId.get(current.parentId());
			}
			if (current != null && current.parentId() != null && chain.contains(current.id())
					&& current.id().equals(element.id())) {
				this.errors.add("/elements/" + element.index() + "/parentId", "PARENT_CYCLE",
						"The parent chain of the element returns to the element.");
			}
		}
		for (Connection connection : connections) {
			if (!byId.containsKey(connection.sourceId())) {
				this.errors.add("/connections/" + connection.index() + "/sourceId", "ENDPOINT_NOT_FOUND",
						"The source is no element of the package.");
			}
			if (!byId.containsKey(connection.targetId())) {
				this.errors.add("/connections/" + connection.index() + "/targetId", "ENDPOINT_NOT_FOUND",
						"The target is no element of the package.");
			}
		}
	}

}
