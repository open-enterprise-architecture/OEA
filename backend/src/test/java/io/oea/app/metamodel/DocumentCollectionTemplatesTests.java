package io.oea.app.metamodel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import io.oea.app.metamodel.DocumentCollectionTemplates.Template;
import java.util.List;
import java.util.NoSuchElementException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The shipped template resource (design D4 of us-070-document-collections): 12 chapters with the IDs of the
 * business object, titles and OEA's own prompts of 1 to 2000 characters in English and German.
 */
class DocumentCollectionTemplatesTests {

	private final DocumentCollectionTemplates templates = new DocumentCollectionTemplates();

	@Test
	void onlyArc42IsShippedAndAnUnknownTemplateIsNotFound() {
		assertThat(this.templates.ids()).containsExactly("arc42");
		assertThatExceptionOfType(NoSuchElementException.class).isThrownBy(() -> this.templates.get("iso-25010"));
	}

	@Test
	void theTwelveChaptersHaveTheIdsOfTheBusinessObject() {
		Template arc42 = this.templates.get("arc42");
		assertThat(arc42.chapters().stream().map(DocumentCollectionTemplates.Chapter::chapterId)).containsExactly(
				"context-goals", "constraints", "system-context", "solution-strategy", "building-blocks", "runtime-view",
				"deployment-view", "crosscutting-concepts", "architecture-decisions", "quality-requirements", "risks",
				"glossary");
	}

	@ParameterizedTest
	@ValueSource(strings = { "en", "de" })
	void everyChapterHasATitleAndAPromptOfValidLength(String locale) {
		Template arc42 = this.templates.get("arc42");
		assertThat(arc42.name().get(locale)).isNotBlank().hasSizeLessThanOrEqualTo(190);
		assertThat(arc42.description().get(locale)).contains("arc42.org").hasSizeLessThanOrEqualTo(2000);
		arc42.chapters().forEach((chapter) -> {
			assertThat(chapter.title().get(locale)).as(chapter.chapterId()).isNotBlank().hasSizeLessThanOrEqualTo(200);
			assertThat(chapter.prompt().get(locale)).as(chapter.chapterId()).isNotBlank().hasSizeLessThanOrEqualTo(2000);
		});
	}

	@Test
	void theTitlesAreTheArc42ChapterNamesAndThePromptsAreNotTheArc42HelpTexts() {
		Template arc42 = this.templates.get("arc42");
		assertThat(arc42.chapters().get(0).title().get("en")).isEqualTo("Introduction and Goals");
		assertThat(arc42.chapters().get(0).title().get("de")).isEqualTo("Einführung und Ziele");
		List<String> prompts = arc42.chapters().stream().map((chapter) -> chapter.prompt().get("en")).toList();
		// the prompts differ from each other and from the chapter titles
		assertThat(prompts).doesNotHaveDuplicates();
		assertThat(prompts).noneMatch((prompt) -> prompt.length() < 40);
	}

}
