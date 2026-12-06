package io.oea.app.documentation;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.documentation.SolutionDocumentMerge.Found;
import io.oea.app.documentation.SolutionDocumentMerge.Merged;
import io.oea.app.documentation.SolutionDocumentMerge.Source;
import io.oea.app.documentation.SolutionDocumentMerge.State;
import io.oea.app.documentation.SolutionDocumentMerge.Writer;
import io.oea.core.documentation.SolutionDocumentStore.ChapterText;
import io.oea.core.documentation.SolutionDocumentStore.Chapter;
import io.oea.core.documentation.SolutionDocumentStore.Removed;
import io.oea.core.documentation.SolutionDocumentStore.RepositoryChapter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * The pure detection and merge of a plateau solution against the state at its turn (design D4 of
 * us-071-plateau-documentation; spec solution/plateau-go-live).
 */
class PlateauDocumentMergeTests {

	private static final Function<UUID, List<UUID>> NO_LIVE = (source) -> List.of();

	private static RepositoryChapter repo(String title, String content) {
		return new RepositoryChapter(UUID.randomUUID(), null, null, title, null, 0, 1, content);
	}

	private static State state(RepositoryChapter... chapters) {
		return new State(List.of(chapters), new HashMap<>(), new HashMap<>());
	}

	/** A solution chapter copied from the repository chapter with the given texts. */
	private static Chapter copy(RepositoryChapter base, String content, boolean changed) {
		return new Chapter(UUID.randomUUID(), null, null, base.title(), null, 0, 1, false, base.id(), null, base.title(), null,
				base.content(), changed, false, 7L, content, null, null, null, null, null);
	}

	/** A chapter copied from a source solution; the origin text is the repository text. */
	private static Chapter fromSource(RepositoryChapter base, String sourceText, String content, UUID sourceChapter) {
		return new Chapter(UUID.randomUUID(), null, null, base.title(), null, 0, 1, false, base.id(), null, base.title(), null,
				sourceText, !content.equals(sourceText), false, 7L, content, sourceChapter, null, base.title(), null,
				base.content());
	}

	private static List<String> kinds(Merged merged) {
		return merged.conflicts().stream().map(Found::kind).toList();
	}

	@Test
	void aChapterChangedOnlyInTheSolutionTakesItsText() {
		RepositoryChapter goals = repo("Goals", "old");
		Merged merged = SolutionDocumentMerge.mergePlateau(false, false, Source.NONE, List.of(copy(goals, "new", true)),
				List.of(), state(goals), NO_LIVE);
		assertThat(merged.conflicts()).isEmpty();
		assertThat(merged.counts().changed()).isEqualTo(1);
	}

	@ParameterizedTest
	@CsvSource({ "old,false", "other,true" })
	void aChapterChangedInTheSolutionConflictsExactlyWhenTheStateDiffersFromTheCopiedText(String state, boolean conflict) {
		RepositoryChapter copied = repo("Goals", "old");
		RepositoryChapter now = new RepositoryChapter(copied.id(), null, null, "Goals", null, 0, 1, state);
		Merged merged = SolutionDocumentMerge.mergePlateau(false, false, Source.NONE, List.of(copy(copied, "new", true)),
				List.of(), state(now), NO_LIVE);
		assertThat(kinds(merged)).isEqualTo(conflict ? List.of("changed-in-both") : List.of());
		if (conflict) {
			assertThat(merged.conflicts().get(0).stateKnown()).isTrue();
			assertThat(merged.conflicts().get(0).state().content()).isEqualTo("other");
			assertThat(merged.conflicts().get(0).writer()).isNull();
		}
	}

	@Test
	void theConflictNamesTheEarlierSolutionThatWroteTheState() {
		RepositoryChapter copied = repo("Goals", "old");
		RepositoryChapter now = new RepositoryChapter(copied.id(), null, null, "Goals", null, 0, 1, "earlier");
		Writer writer = new Writer(UUID.randomUUID(), "CRM Replacement");
		State state = new State(List.of(now), Map.of(copied.id(), writer), Map.of());
		Merged merged = SolutionDocumentMerge.mergePlateau(false, false, Source.NONE, List.of(copy(copied, "new", true)),
				List.of(), state, NO_LIVE);
		assertThat(merged.conflicts().get(0).writer()).isEqualTo(writer);
	}

	@Test
	void anUnchangedChapterKeepsTheStateWhateverItIs() {
		RepositoryChapter copied = repo("Goals", "old");
		RepositoryChapter now = new RepositoryChapter(copied.id(), null, null, "Goals", null, 0, 1, "other");
		Merged merged = SolutionDocumentMerge.mergePlateau(false, false, Source.NONE, List.of(copy(copied, "old", false)),
				List.of(), state(now), NO_LIVE);
		assertThat(merged.conflicts()).isEmpty();
		assertThat(merged.counts().changed()).isZero();
	}

	@Test
	void aChangedChapterWhoseCounterpartIsGoneConflictsAnUnchangedOneIsNotCreatedAgain() {
		RepositoryChapter goals = repo("Goals", "old");
		RepositoryChapter other = repo("Other", "x");
		Merged changed = SolutionDocumentMerge.mergePlateau(false, false, Source.NONE, List.of(copy(goals, "new", true)),
				List.of(), state(other), NO_LIVE);
		assertThat(kinds(changed)).containsExactly("deleted-in-repository");
		assertThat(changed.conflicts().get(0).state()).isNull();
		assertThat(changed.conflicts().get(0).stateKnown()).isTrue();
		Merged unchanged = SolutionDocumentMerge.mergePlateau(false, false, Source.NONE, List.of(copy(goals, "old", false)),
				List.of(), state(other), NO_LIVE);
		assertThat(unchanged.conflicts()).isEmpty();
		assertThat(unchanged.nodes()).hasSize(1);
		assertThat(unchanged.counts().created()).isZero();
	}

	@Test
	void aSourceThatNeverWentLiveTakesOverItsUnchangedChaptersThatDifferFromTheOrigin() {
		RepositoryChapter goals = repo("Goals", "origin");
		RepositoryChapter other = repo("Other", "origin");
		Chapter changedBySource = fromSource(goals, "source text", "source text", UUID.randomUUID());
		Chapter notChangedBySource = fromSource(other, "origin", "origin", UUID.randomUUID());
		// the repository text is the origin: no conflict, the source's text is taken over
		Merged merged = SolutionDocumentMerge.mergePlateau(false, false, Source.NEVER, List.of(changedBySource, notChangedBySource),
				List.of(), state(goals, other), NO_LIVE);
		assertThat(merged.conflicts()).isEmpty();
		assertThat(merged.counts().changed()).isEqualTo(1);
		// the repository changed the chapter since: a conflict
		RepositoryChapter now = new RepositoryChapter(goals.id(), null, null, "Goals", null, 0, 2, "repository changed");
		Merged conflict = SolutionDocumentMerge.mergePlateau(false, false, Source.NEVER, List.of(changedBySource, notChangedBySource),
				List.of(), state(now, other), NO_LIVE);
		assertThat(kinds(conflict)).containsExactly("changed-in-both");
	}

	@Test
	void aSourceThatWentLiveIgnoresTheOriginText() {
		RepositoryChapter goals = repo("Goals", "origin");
		Chapter chapter = fromSource(goals, "source text", "source text", UUID.randomUUID());
		RepositoryChapter live = new RepositoryChapter(goals.id(), null, null, "Goals", null, 0, 2, "source text");
		Merged merged = SolutionDocumentMerge.mergePlateau(false, false, Source.LIVE, List.of(chapter), List.of(), state(live),
				NO_LIVE);
		assertThat(merged.conflicts()).isEmpty();
		assertThat(merged.counts().changed()).isZero();
	}

	@Test
	void aChapterTheSourceAddedIsCreatedAndMapsThroughTheLiveChapterAfterTheSourceWentLive() {
		UUID sourceChapter = UUID.randomUUID();
		Chapter added = new Chapter(UUID.randomUUID(), null, null, "Risks", null, 0, 1, false, null, null, "Risks", null, "text",
				false, false, 7L, "text", sourceChapter, null, null, null, null);
		Merged created = SolutionDocumentMerge.mergePlateau(false, false, Source.NEVER, List.of(added), List.of(), state(repo("Goals", "")),
				NO_LIVE);
		assertThat(created.counts().created()).isEqualTo(1);
		RepositoryChapter live = repo("Risks", "text");
		Merged mapped = SolutionDocumentMerge.mergePlateau(false, false, Source.LIVE, List.of(added), List.of(), state(live),
				(source) -> List.of(live.id()));
		assertThat(mapped.counts().created()).isZero();
		assertThat(mapped.nodes()).hasSize(1);
		assertThat(mapped.nodes().get(0).id()).isEqualTo(live.id());
	}

	@Test
	void aChapterAnEarlierSolutionCreatedFromTheSameSourceChapterIsTheCounterpart() {
		UUID sourceChapter = UUID.randomUUID();
		Chapter added = new Chapter(UUID.randomUUID(), null, null, "Risks", null, 0, 1, false, null, null, "Risks", null, "text",
				true, false, 7L, "mine", sourceChapter, null, null, null, null);
		RepositoryChapter created = repo("Risks", "text");
		State state = new State(List.of(created), Map.of(), Map.of(created.id(), sourceChapter));
		Merged merged = SolutionDocumentMerge.mergePlateau(false, false, Source.NEVER, List.of(added), List.of(), state, NO_LIVE);
		assertThat(merged.counts().created()).isZero();
		assertThat(kinds(merged)).isEmpty();
		assertThat(merged.nodes().get(0).id()).isEqualTo(created.id());
	}

	@ParameterizedTest
	@CsvSource({ "text,true", "other,false" })
	void aRemovedChapterIsDeletedWhenTheStateEqualsItsBaseTextAndConflictsOtherwise(String state, boolean deleted) {
		RepositoryChapter goals = repo("Goals", "text");
		RepositoryChapter now = new RepositoryChapter(goals.id(), null, null, "Goals", null, 0, 1, state);
		Removed removed = new Removed(UUID.randomUUID(), goals.id(), null, null, "Goals", null, "text", false);
		Merged merged = SolutionDocumentMerge.mergePlateau(false, false, Source.NONE, List.of(), List.of(removed), state(now), NO_LIVE);
		assertThat(merged.counts().deleted()).isEqualTo(1);
		assertThat(kinds(merged)).isEqualTo(deleted ? List.of() : List.of("deleted-in-solution"));
		assertThat(merged.conflicts().isEmpty()).isEqualTo(deleted);
	}

	@Test
	void anInheritedRemovalIsAppliedOnlyWhenTheSourceNeverWentLive() {
		RepositoryChapter goals = repo("Goals", "text");
		Removed inherited = new Removed(UUID.randomUUID(), goals.id(), null, null, "Goals", null, "text", true);
		assertThat(SolutionDocumentMerge
			.mergePlateau(false, false, Source.NEVER, List.of(), List.of(inherited), state(goals), NO_LIVE)
			.counts()
			.deleted()).isEqualTo(1);
		assertThat(SolutionDocumentMerge
			.mergePlateau(false, false, Source.LIVE, List.of(), List.of(inherited), state(goals), NO_LIVE)
			.counts()
			.deleted()).isZero();
	}

	@Test
	void aRemovedChapterWhoseCounterpartIsGoneIsIgnored() {
		Removed removed = new Removed(UUID.randomUUID(), UUID.randomUUID(), null, null, "Goals", null, "text", false);
		Merged merged = SolutionDocumentMerge.mergePlateau(false, false, Source.NONE, List.of(), List.of(removed),
				state(repo("Other", "")), NO_LIVE);
		assertThat(merged.conflicts()).isEmpty();
		assertThat(merged.counts().deleted()).isZero();
	}

	@Test
	void aForeignDocumentAddsEveryChapterAndIgnoresTheRemovedOnes() {
		RepositoryChapter goals = repo("Goals", "old");
		RepositoryChapter existing = repo("Goals", "existing");
		Removed removed = new Removed(UUID.randomUUID(), existing.id(), null, null, "Goals", null, "existing", false);
		Merged merged = SolutionDocumentMerge.mergePlateau(false, true, Source.NONE, List.of(copy(goals, "old", false)),
				List.of(removed), state(existing), NO_LIVE);
		assertThat(merged.conflicts()).isEmpty();
		assertThat(merged.counts().created()).isEqualTo(1);
		assertThat(merged.counts().deleted()).isZero();
		assertThat(merged.nodes()).hasSize(2);
	}

	@Test
	void withoutAStateEveryChapterIsCreated() {
		RepositoryChapter goals = repo("Goals", "old");
		Merged merged = SolutionDocumentMerge.mergePlateau(false, false, Source.NONE, List.of(copy(goals, "old", false)), List.of(),
				null, NO_LIVE);
		assertThat(merged.counts().created()).isEqualTo(1);
	}

	@Test
	void anEarlierSolutionIsAppliedToTheStateWithItsTextsAndWriter() {
		RepositoryChapter goals = repo("Goals", "old");
		Chapter chapter = copy(goals, "new", true);
		State before = state(goals);
		Merged merged = SolutionDocumentMerge.mergePlateau(false, false, Source.NONE, List.of(chapter), List.of(), before, NO_LIVE);
		Writer writer = new Writer(UUID.randomUUID(), "CRM Replacement");
		State after = SolutionDocumentMerge.applyInMemory(before, merged, List.of(chapter), writer);
		assertThat(after.chapters()).hasSize(1);
		assertThat(after.chapters().get(0).content()).isEqualTo("new");
		assertThat(after.chapters().get(0).id()).isEqualTo(goals.id());
		assertThat(after.writers()).containsEntry(goals.id(), writer);
	}

	@Test
	void theTokenIsTheSha256OfTheLengthPrefixedStateAndTheMarkerWhenGone() {
		String token = SolutionDocumentMerge.token(new ChapterText("Goals", null, "text"));
		assertThat(token).hasSize(64).matches("[0-9a-f]+");
		assertThat(SolutionDocumentMerge.token(new ChapterText("Goals", null, "text"))).isEqualTo(token);
		assertThat(SolutionDocumentMerge.token(new ChapterText("Goals", null, "texT"))).isNotEqualTo(token);
		assertThat(SolutionDocumentMerge.token(new ChapterText("Goals", "", "text"))).isNotEqualTo(token);
		// the prefix keeps the parts apart
		assertThat(SolutionDocumentMerge.token(new ChapterText("ab", "c", "d"))).isNotEqualTo(
				SolutionDocumentMerge.token(new ChapterText("a", "bc", "d")));
		assertThat(SolutionDocumentMerge.token(null)).hasSize(64).isNotEqualTo(token);
	}

}
