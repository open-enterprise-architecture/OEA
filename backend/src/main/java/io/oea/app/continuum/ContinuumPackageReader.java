package io.oea.app.continuum;

import io.oea.app.continuum.ContinuumPackageRejectedException.PackageError;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.snakeyaml.engine.v2.api.LoadSettings;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.TokenStreamLocation;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.dataformat.yaml.YAMLFactory;
import tools.jackson.dataformat.yaml.YAMLMapper;
import tools.jackson.dataformat.yaml.YAMLParser;

/**
 * Reads a content package, JSON or YAML, into a tree that remembers the line of each value (design D2 of
 * us-112-continuum-content-import; REQ-184): the file type by the extension of the file name, YAML without anchors,
 * aliases, explicit tags and merge keys, one document, no duplicate key, at most {@value #MAX_DEPTH} levels of
 * nesting, and the YAML code-point limit set to the size limit of the import. Nothing is instantiated by type; the
 * tree holds maps, lists and scalar texts only.
 */
public final class ContinuumPackageReader {

	/** The deepest nesting of objects and arrays; the document itself is level 1. */
	public static final int MAX_DEPTH = 20;

	/** The code of a file that is no {@code .json}, {@code .yaml} or {@code .yml}. */
	public static final String UNSUPPORTED_FILE_TYPE = "UNSUPPORTED_FILE_TYPE";

	/** The format of a file. */
	public enum Format {

		JSON, YAML

	}

	/** The kind of a node of the tree. */
	public enum Kind {

		OBJECT, ARRAY, STRING, NUMBER, BOOLEAN, NULL

	}

	/**
	 * A value of the document with the line it starts in. A scalar keeps its text ({@code text}); an object its
	 * members in file order, an array its items.
	 */
	public record Node(Kind kind, String text, Map<String, Node> fields, List<Node> items, int line) {

		/** The text of a scalar; {@code null} for a null, an object or an array. */
		public String scalar() {
			return (this.kind == Kind.OBJECT || this.kind == Kind.ARRAY || this.kind == Kind.NULL) ? null : this.text;
		}

		/** The member with this name, or {@code null}. */
		public Node get(String name) {
			return (this.fields != null) ? this.fields.get(name) : null;
		}

	}

	/** The tree of a file; the errors are those of its structure, none when the file is well formed. */
	public record Parsed(Node root, List<PackageError> errors) {

		/** The line of the value at the JSON pointer, or of the deepest value of it that exists; null for none. */
		public Integer lineOf(String pointer) {
			Node current = this.root;
			if (current == null) {
				return null;
			}
			if (pointer != null && pointer.startsWith("/")) {
				for (String raw : pointer.substring(1).split("/", -1)) {
					String segment = raw.replace("~1", "/").replace("~0", "~");
					Node next = null;
					if (current.kind() == Kind.OBJECT) {
						next = current.fields().get(segment);
					}
					else if (current.kind() == Kind.ARRAY) {
						try {
							int index = Integer.parseInt(segment);
							next = (index >= 0 && index < current.items().size()) ? current.items().get(index) : null;
						}
						catch (NumberFormatException ex) {
							next = null;
						}
					}
					if (next == null) {
						break;
					}
					current = next;
				}
			}
			return current.line();
		}

	}

	private final JsonMapper json;

	private final YAMLMapper yaml;

	private final LoadSettings settings;

	/** @param maxBytes the size limit of the import, which also bounds the code points of a YAML file */
	public ContinuumPackageReader(long maxBytes) {
		this.json = JsonMapper.builder(JsonFactory.builder()
			.streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(MAX_DEPTH + 1).build())
			.build()).build();
		int codePoints = (int) Math.min(Integer.MAX_VALUE, Math.max(maxBytes, 1024));
		this.settings = LoadSettings.builder().setCodePointLimit(codePoints).build();
		this.yaml = YAMLMapper.builder(YAMLFactory.builder()
			.loadSettings(this.settings)
			.build()).build();
	}

	/**
	 * The format by the extension of the file name.
	 *
	 * @throws ContinuumPackageRejectedException with {@code UNSUPPORTED_FILE_TYPE} on {@code file}
	 */
	public static Format format(String fileName) {
		String name = (fileName != null) ? fileName.toLowerCase(Locale.ROOT) : "";
		if (name.endsWith(".json")) {
			return Format.JSON;
		}
		if (name.endsWith(".yaml") || name.endsWith(".yml")) {
			return Format.YAML;
		}
		throw ContinuumPackageRejectedException.of(new PackageError(null, "file", UNSUPPORTED_FILE_TYPE,
				"The file must be a .json, .yaml or .yml file."));
	}

	/**
	 * Reads the file.
	 *
	 * @throws ContinuumPackageRejectedException for a syntax error (the first one, with line and column) or a file
	 *     type that is not supported
	 */
	public Parsed read(byte[] content, String fileName) {
		return read(content, format(fileName));
	}

	/** As {@link #read(byte[], String)} for a known format. */
	public Parsed read(byte[] content, Format format) {
		List<PackageError> errors = new ArrayList<>();
		if (format == Format.YAML) {
			scanAnchors(content, errors);
		}
		try (JsonParser parser = (format == Format.JSON) ? this.json.createParser(content)
				: this.yaml.createParser(content)) {
			JsonToken first = parser.nextToken();
			if (first == null) {
				throw ContinuumPackageRejectedException
					.of(new PackageError(1, "/", "SYNTAX_ERROR", "The file is empty."));
			}
			Node root = value(parser, first, 1, errors);
			if (parser.nextToken() != null) {
				add(errors, line(parser), "/", "SYNTAX_ERROR", "The file must hold one document.");
			}
			return new Parsed(root, List.copyOf(errors));
		}
		catch (DepthExceeded ex) {
			throw ContinuumPackageRejectedException.of(new PackageError(ex.line, "/", "NESTING_TOO_DEEP",
					"The file is nested more than " + MAX_DEPTH + " levels deep."));
		}
		catch (JacksonException ex) {
			TokenStreamLocation location = ex.getLocation();
			int line = (location != null) ? location.getLineNr() : 1;
			int column = (location != null) ? location.getColumnNr() : 0;
			String message = ex.getOriginalMessage();
			// the parser rejects a key that occurs twice itself
			String code = message.startsWith("Duplicate") ? "DUPLICATE_KEY" : "SYNTAX_ERROR";
			throw ContinuumPackageRejectedException.of(new PackageError(line, "/", code,
					message.lines().findFirst().orElse("Syntax error") + " (line " + line
							+ ", column " + column + ")"));
		}
	}

	private Node value(JsonParser parser, JsonToken token, int depth, List<PackageError> errors) {
		int line = line(parser);
		checkYaml(parser, line, errors);
		switch (token) {
			case START_OBJECT -> {
				if (depth > MAX_DEPTH) {
					throw new DepthExceeded(line);
				}
				Map<String, Node> fields = new LinkedHashMap<>();
				for (JsonToken next = parser.nextToken(); next != JsonToken.END_OBJECT; next = parser.nextToken()) {
					String name = parser.currentName();
					int keyLine = line(parser);
					if (parser instanceof YAMLParser && "<<".equals(name)) {
						add(errors, keyLine, "/", "YAML_MERGE_KEY", "YAML merge keys are not allowed.");
					}
					boolean duplicate = fields.containsKey(name);
					if (duplicate) {
						add(errors, keyLine, "/", "DUPLICATE_KEY", "The key \"" + name + "\" occurs twice.");
					}
					Node member = value(parser, parser.nextToken(), depth + 1, errors);
					if (!duplicate) {
						fields.put(name, member);
					}
				}
				return new Node(Kind.OBJECT, null, fields, null, line);
			}
			case START_ARRAY -> {
				if (depth > MAX_DEPTH) {
					throw new DepthExceeded(line);
				}
				List<Node> items = new ArrayList<>();
				for (JsonToken next = parser.nextToken(); next != JsonToken.END_ARRAY; next = parser.nextToken()) {
					items.add(value(parser, next, depth + 1, errors));
				}
				return new Node(Kind.ARRAY, null, null, items, line);
			}
			case VALUE_NULL -> {
				return new Node(Kind.NULL, null, null, null, line);
			}
			case VALUE_TRUE, VALUE_FALSE -> {
				return new Node(Kind.BOOLEAN, parser.getString(), null, null, line);
			}
			case VALUE_NUMBER_INT, VALUE_NUMBER_FLOAT -> {
				return new Node(Kind.NUMBER, parser.getString(), null, null, line);
			}
			default -> {
				return new Node(Kind.STRING, parser.getString(), null, null, line);
			}
		}
	}

	/** Anchors and aliases are found in the events of the YAML parser, where scalars carry them as well. */
	private void scanAnchors(byte[] content, List<PackageError> errors) {
		try {
			for (org.snakeyaml.engine.v2.events.Event event : new org.snakeyaml.engine.v2.api.lowlevel.Parse(
					this.settings).parseReader(new java.io.InputStreamReader(new java.io.ByteArrayInputStream(content),
							java.nio.charset.StandardCharsets.UTF_8))) {
				int line = event.getStartMark().map((mark) -> mark.getLine() + 1).orElse(1);
				if (event instanceof org.snakeyaml.engine.v2.events.AliasEvent) {
					add(errors, line, "/", "YAML_ALIAS", "YAML aliases are not allowed.");
				}
				else if (event instanceof org.snakeyaml.engine.v2.events.NodeEvent node
						&& node.getAnchor().isPresent()) {
					add(errors, line, "/", "YAML_ANCHOR", "YAML anchors are not allowed.");
				}
			}
		}
		catch (RuntimeException ex) {
			// a syntax error is reported by the read that follows
		}
	}

	private static void checkYaml(JsonParser parser, int line, List<PackageError> errors) {
		if (!(parser instanceof YAMLParser yaml)) {
			return;
		}
		if (yaml.getTypeId() != null) {
			add(errors, line, "/", "YAML_TAG", "YAML tags are not allowed.");
		}
	}

	private static int line(JsonParser parser) {
		TokenStreamLocation location = parser.currentTokenLocation();
		return (location != null) ? location.getLineNr() : 1;
	}

	private static void add(List<PackageError> errors, int line, String field, String code, String message) {
		if (errors.size() <= ContinuumPackageRejectedException.MAX_ERRORS) {
			errors.add(new PackageError(line, field, code, message));
		}
	}

	private static final class DepthExceeded extends RuntimeException {

		private final transient int line;

		DepthExceeded(int line) {
			super(null, null, false, false);
			this.line = line;
		}

	}

}
