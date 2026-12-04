package io.oea.app.metamodel;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The document collection templates OEA ships (design D4 of us-070-document-collections): the
 * resource {@code document-templates/arc42.json} with the 12 chapters of the arc42 structure, their
 * titles and OEA's own prompts in English and German. The texts are OEA's own work; arc42 is named
 * as the source of the structure.
 */
@Component
public class DocumentCollectionTemplates {

	/** The locales the templates carry texts for. */
	public static final List<String> LOCALES = List.of("en", "de");

	private static final List<String> SHIPPED = List.of("arc42");

	private final Map<String, Template> templates = new LinkedHashMap<>();

	DocumentCollectionTemplates() {
		for (String id : SHIPPED) {
			this.templates.put(id, load(id));
		}
	}

	/** A shipped template: texts per locale ({@code en}, {@code de}) and its chapters. */
	public record Template(String id, Map<String, String> name, Map<String, String> description,
			List<Chapter> chapters) {
	}

	/** A chapter of a template with its title and prompt per locale. */
	public record Chapter(String chapterId, Map<String, String> title, Map<String, String> prompt) {
	}

	/** The IDs of the shipped templates. */
	public List<String> ids() {
		return List.copyOf(this.templates.keySet());
	}

	/**
	 * One template.
	 *
	 * @throws NoSuchElementException for an unknown ID (404)
	 */
	public Template get(String id) {
		Template template = this.templates.get(id);
		if (template == null) {
			throw new NoSuchElementException("no document collection template " + id);
		}
		return template;
	}

	private static Template load(String id) {
		try (InputStream stream = new ClassPathResource("document-templates/" + id + ".json").getInputStream()) {
			JsonNode root = JsonMapper.shared().readTree(stream);
			List<Chapter> chapters = new ArrayList<>();
			for (JsonNode chapter : root.path("chapters")) {
				chapters.add(new Chapter(chapter.path("chapterId").asString(), texts(chapter.path("title")),
						texts(chapter.path("prompt"))));
			}
			return new Template(root.path("id").asString(), texts(root.path("name")), texts(root.path("description")),
					List.copyOf(chapters));
		}
		catch (IOException ex) {
			throw new IllegalStateException("the document collection template " + id + " cannot be read", ex);
		}
	}

	private static Map<String, String> texts(JsonNode node) {
		Map<String, String> texts = new LinkedHashMap<>();
		for (String locale : LOCALES) {
			texts.put(locale, node.path(locale).asString());
		}
		return Map.copyOf(texts);
	}

}
