package io.oea.app.documentation;

import static org.assertj.core.api.Assertions.assertThat;

import io.oea.app.documentation.SolutionDocumentMerge.Merged;
import io.oea.app.documentation.SolutionDocumentMerge.Node;
import io.oea.core.documentation.SolutionDocumentStore.Chapter;
import io.oea.core.documentation.SolutionDocumentStore.Removed;
import io.oea.core.documentation.SolutionDocumentStore.RepositoryChapter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * The pure detection and merge of a solution document into its repository document (design D4 of
 * us-071-solution-documentation; spec solution/solution-go-live "Documentation in the go-live" and
 * "Documentation conflicts").
 */
class SolutionDocumentMergeTests {

	private static final UUID TEMPLATE = UUID.randomUUID();

	/** A repository chapter of the given version at the root. */
	private static RepositoryChapter repo(String title, UUID parent, int position, long version) {
		return new RepositoryChapter(UUID.randomUUID(), parent, null, title, null, position, version, null);
	}

	/** A solution chapter copied from the repository chapter at its version. */
	private static Chapter copy(RepositoryChapter base, UUID parent, int position, boolean changed, boolean moved) {
		return new Chapter(UUID.randomUUID(), parent, base.templateId(), base.title(), base.alias(), position, 1, false, base.id(),
				base.version(), base.title(), base.alias(), null, changed, moved, 7L, null);
	}

	/** A chapter added in the solution. */
	private static Chapter added(String title, UUID parent, int position, String alias) {
		return new Chapter(UUID.randomUUID(), parent, null, title, alias, position, 1, false, null, null, null, null, null, true,
				false, 7L, null);
	}

	private static List<String> kinds(Merged merged) {
		return merged.conflicts().stream().map(SolutionDocumentMerge.Found::kind).toList();
	}

	private static List<String> order(Merged merged, List<RepositoryChapter> repo, List<Chapter> solution) {
		List<String> titles = new ArrayList<>();
		for (Node node : merged.nodes()) {
			String title = (node.source() != null) ? node.source().title() : node.repo().title();
			titles.add(((node.parentId() == null) ? "" : "  ") + title);
		}
		return titles;
	}

	@Test
	void withoutARepositoryDocumentEveryChapterIsCreatedInTheOrderOfTheSolution() {
		Chapter first = added("First", null, 0, null);
		Chapter second = added("Second", first.id(), 0, null);
		Merged merged = SolutionDocumentMerge.merge(false, List.of(first, second), List.of(), null);
		assertThat(merged.conflicts()).isEmpty();
		assertThat(merged.nodes()).hasSize(2).allMatch(Node::created);
		assertThat(merged.nodes().get(1).parentId()).isEqualTo(merged.nodes().get(0).id());
		assertThat(merged.counts().created()).isEqualTo(2);
	}

	@ParameterizedTest
	@CsvSource({ "1,false", "2,true", "3,true" })
	void aChapterChangedInBothConflictsExactlyWhenTheRepositoryVersionExceedsTheBase(long repositoryVersion, boolean conflict) {
		RepositoryChapter base = repo("Goals", null, 0, 1);
		Chapter solution = copy(base, null, 0, true, false);
		RepositoryChapter now = new RepositoryChapter(base.id(), null, null, "Goals", null, 0, repositoryVersion, null);
		Merged merged = SolutionDocumentMerge.merge(false, List.of(solution), List.of(), List.of(now));
		assertThat(kinds(merged)).isEqualTo(conflict ? List.of("changed-in-both") : List.of());
		assertThat(merged.counts().changed()).isEqualTo((repositoryVersion == 1) ? 1 : 0);
	}

	@Test
	void aChapterChangedOnlyInTheRepositoryKeepsTheRepositoryText() {
		RepositoryChapter base = repo("Goals", null, 0, 1);
		Chapter solution = copy(base, null, 0, false, false);
		RepositoryChapter now = new RepositoryChapter(base.id(), null, null, "Goals", null, 0, 5, null);
		Merged merged = SolutionDocumentMerge.merge(false, List.of(solution), List.of(), List.of(now));
		assertThat(merged.conflicts()).isEmpty();
		assertThat(merged.counts().changed()).isZero();
		assertThat(merged.counts().any()).isFalse();
	}

	@Test
	void aChapterChangedInTheSolutionAndDeletedInTheRepositoryConflictsButAnUnchangedOneIsNotCreatedAgain() {
		RepositoryChapter gone = repo("Gone", null, 0, 1);
		Chapter changed = copy(gone, null, 0, true, false);
		Chapter unchanged = copy(gone, null, 1, false, false);
		assertThat(kinds(SolutionDocumentMerge.merge(false, List.of(changed), List.of(), List.of()))).containsExactly("deleted-in-repository");
		Merged merged = SolutionDocumentMerge.merge(false, List.of(unchanged), List.of(), List.of());
		assertThat(merged.conflicts()).isEmpty();
		assertThat(merged.nodes()).isEmpty();
	}

	@ParameterizedTest
	@CsvSource({ "1,false", "2,true" })
	void aChapterDeletedInTheSolutionConflictsExactlyWhenTheRepositoryChangedIt(long repositoryVersion, boolean conflict) {
		RepositoryChapter base = repo("Glossary", null, 0, 1);
		RepositoryChapter now = new RepositoryChapter(base.id(), null, null, "Glossary", null, 0, repositoryVersion, null);
		Merged merged = SolutionDocumentMerge.merge(false, List.of(), List.of(new Removed(base.id(), 1)), List.of(now));
		assertThat(kinds(merged)).isEqualTo(conflict ? List.of("deleted-in-solution") : List.of());
		assertThat(merged.deleted()).isEqualTo(conflict ? List.of() : List.of(base.id()));
		assertThat(merged.nodes()).hasSize(conflict ? 1 : 0);
	}

	@Test
	void aChapterDeletedOnBothSidesIsNoConflict() {
		Merged merged = SolutionDocumentMerge.merge(false, List.of(), List.of(new Removed(UUID.randomUUID(), 1)), List.of());
		assertThat(merged.conflicts()).isEmpty();
		assertThat(merged.counts().any()).isFalse();
	}

	@Test
	void aRepositorySubchapterAddedSinceTheCopyMovesToTheEndOfTheParentOfTheDeletedChapter() {
		RepositoryChapter top = repo("Top", null, 0, 1);
		RepositoryChapter deleted = repo("Deleted", top.id(), 0, 1);
		RepositoryChapter late = repo("Late", deleted.id(), 0, 1);
		RepositoryChapter sibling = repo("Sibling", top.id(), 1, 1);
		Chapter solutionTop = copy(top, null, 0, false, false);
		Chapter solutionSibling = copy(sibling, solutionTop.id(), 0, false, false);
		Merged merged = SolutionDocumentMerge.merge(false, List.of(solutionTop, solutionSibling),
				List.of(new Removed(deleted.id(), 1)), List.of(top, deleted, late, sibling));
		assertThat(merged.conflicts()).isEmpty();
		assertThat(merged.deleted()).containsExactly(deleted.id());
		Node moved = merged.nodes().stream().filter((node) -> node.id().equals(late.id())).findFirst().orElseThrow();
		assertThat(moved.parentId()).isEqualTo(top.id());
		assertThat(moved.position()).isEqualTo(1);
		assertThat(merged.nodes().stream().filter((node) -> node.id().equals(sibling.id())).findFirst().orElseThrow().position())
			.isZero();
	}

	@Test
	void aMovedChapterGetsTheMappedParentAndPositionAndTheSolutionOrderComesFirst() {
		RepositoryChapter a = repo("A", null, 0, 1);
		RepositoryChapter b = repo("B", null, 1, 1);
		RepositoryChapter fresh = repo("Fresh", null, 2, 1);
		Chapter solutionB = copy(b, null, 0, false, true);
		Chapter solutionA = copy(a, null, 1, false, false);
		Merged merged = SolutionDocumentMerge.merge(false, List.of(solutionB, solutionA), List.of(), List.of(a, b, fresh));
		assertThat(merged.conflicts()).isEmpty();
		assertThat(order(merged, List.of(a, b, fresh), List.of(solutionA, solutionB))).containsExactly("B", "A", "Fresh");
		assertThat(merged.counts().moved()).isOne();
	}

	@Test
	void aChapterAddedUnderAParentThatIsGoneGoesToTheEndOfTheRoot() {
		RepositoryChapter other = repo("Other", null, 0, 1);
		RepositoryChapter gone = repo("Gone", null, 1, 1);
		Chapter solutionOther = copy(other, null, 0, false, false);
		Chapter solutionGone = copy(gone, null, 1, false, false);
		Chapter child = added("Child", solutionGone.id(), 0, null);
		Merged merged = SolutionDocumentMerge.merge(false, List.of(solutionOther, solutionGone, child), List.of(), List.of(other));
		assertThat(merged.conflicts()).isEmpty();
		assertThat(order(merged, List.of(other), List.of(child))).containsExactly("Other", "Child");
		assertThat(merged.nodes().get(1).parentId()).isNull();
	}

	@Test
	void anAliasThatTwoChaptersShareIgnoringCaseIsTakenForTheSolutionChapter() {
		RepositoryChapter other = new RepositoryChapter(UUID.randomUUID(), null, null, "Other", "goals", 0, 1, null);
		Chapter solution = added("Mine", null, 0, "goals");
		Merged merged = SolutionDocumentMerge.merge(false, List.of(solution), List.of(), List.of(other));
		assertThat(kinds(merged)).containsExactly("alias-taken");
		assertThat(merged.conflicts().get(0).chapterId()).isEqualTo(solution.id());
		Chapter renamed = added("Mine", null, 0, "my-goals");
		assertThat(SolutionDocumentMerge.merge(false, List.of(renamed), List.of(), List.of(other)).conflicts()).isEmpty();
	}

	@Test
	void aTemplateAlreadyLinkedInTheRepositoryIsNotLinkedAgainByAnAddedChapter() {
		RepositoryChapter linked = new RepositoryChapter(UUID.randomUUID(), null, TEMPLATE, "Intro", null, 0, 1, null);
		Chapter added = new Chapter(UUID.randomUUID(), null, TEMPLATE, "Intro again", null, 0, 1, false, null, null, null, null, null,
				true, false, 7L, null);
		Merged merged = SolutionDocumentMerge.merge(false, List.of(added), List.of(), List.of(linked));
		Node created = merged.nodes().stream().filter(Node::created).findFirst().orElseThrow();
		assertThat(created.templateId()).isNull();
	}

	@Test
	void aSeededChapterIsMatchedByItsTemplateAndAnUnmatchedOneIsAdded() {
		RepositoryChapter linked = new RepositoryChapter(UUID.randomUUID(), null, TEMPLATE, "Intro", null, 0, 1, null);
		Chapter seeded = new Chapter(UUID.randomUUID(), null, TEMPLATE, "Intro", null, 0, 1, false, null, 1L, "Intro", null, null,
				true, false, 7L, null);
		Chapter other = new Chapter(UUID.randomUUID(), null, UUID.randomUUID(), "Other", null, 1, 1, false, null, 1L, "Other", null,
				null, false, false, 7L, null);
		Merged merged = SolutionDocumentMerge.merge(true, List.of(seeded, other), List.of(), List.of(linked));
		assertThat(merged.conflicts()).isEmpty();
		assertThat(merged.counts().changed()).isOne();
		assertThat(merged.counts().created()).isOne();
		Node matched = merged.nodes().stream().filter((node) -> node.id().equals(linked.id())).findFirst().orElseThrow();
		assertThat(matched.takeText()).isTrue();
		RepositoryChapter changedSince = new RepositoryChapter(linked.id(), null, TEMPLATE, "Intro", null, 0, 2, null);
		assertThat(kinds(SolutionDocumentMerge.merge(true, List.of(seeded), List.of(), List.of(changedSince))))
			.containsExactly("changed-in-both");
	}

	@Test
	void aChainDeeperThanFiveOrOver500ChaptersIsOversizeAndTheLimitsThemselvesFit() {
		List<Chapter> chain = new ArrayList<>();
		UUID parent = null;
		for (int depth = 1; depth <= 6; depth++) {
			Chapter chapter = added("L" + depth, parent, 0, null);
			chain.add(chapter);
			parent = chapter.id();
		}
		assertThat(SolutionDocumentMerge.merge(false, chain.subList(0, 5), List.of(), List.of(repo("X", null, 0, 1))).oversize())
			.isFalse();
		assertThat(SolutionDocumentMerge.merge(false, chain, List.of(), List.of(repo("X", null, 0, 1))).oversize()).isTrue();
		List<Chapter> flat = new ArrayList<>();
		for (int i = 0; i < 500; i++) {
			flat.add(added("C" + i, null, i, null));
		}
		assertThat(SolutionDocumentMerge.merge(false, flat, List.of(), List.of(repo("X", null, 500, 1))).oversize()).isTrue();
		assertThat(SolutionDocumentMerge.merge(false, flat.subList(0, 499), List.of(), List.of(repo("X", null, 499, 1))).oversize())
			.isFalse();
	}

	@Test
	void aCycleOfMovesGoesToTheEndOfTheRoot() {
		RepositoryChapter a = repo("A", null, 0, 1);
		RepositoryChapter b = repo("B", a.id(), 0, 1);
		// the solution moved A under B, while the repository has B under A
		Chapter solutionB = copy(b, null, 0, false, false);
		Chapter solutionA = copy(a, solutionB.id(), 0, false, true);
		Merged merged = SolutionDocumentMerge.merge(false, List.of(solutionB, solutionA), List.of(), List.of(a, b));
		assertThat(merged.nodes()).hasSize(2);
		assertThat(merged.nodes()).allMatch((node) -> node.parentId() == null);
		assertThat(SolutionDocumentMerge.ids(merged)).containsExactlyInAnyOrder(a.id(), b.id());
	}


	// chapter references (change us-131-chapter-cross-references D4)

	@Test
	void aCreatedChapterTakesItsReferenceIdAsRepositoryIdWhereItIsFree() {
		UUID reference = UUID.randomUUID();
		Chapter added = new Chapter(UUID.randomUUID(), null, null, "Risks", null, 0, 1, false, null, null, null, null, null, true,
				false, 7L, null, null, null, null, null, null, reference);
		RepositoryChapter other = repo("Other", null, 0, 1);

		assertThat(SolutionDocumentMerge.ids(SolutionDocumentMerge.merge(false, List.of(added), List.of(), List.of(other), (id) -> false)))
			.contains(reference);
		assertThat(SolutionDocumentMerge.ids(SolutionDocumentMerge.merge(false, List.of(added), List.of(), null, (id) -> false))).containsExactly(reference);
	}

	@Test
	void aCreatedChapterWhoseReferenceIdIsTakenGetsANewId() {
		UUID reference = UUID.randomUUID();
		Chapter added = new Chapter(UUID.randomUUID(), null, null, "Risks", null, 0, 1, false, null, null, null, null, null, true,
				false, 7L, null, null, null, null, null, null, reference);
		RepositoryChapter sameId = new RepositoryChapter(reference, null, null, "Same", null, 0, 1, null);

		assertThat(createdIds(SolutionDocumentMerge.merge(false, List.of(added), List.of(), List.of(sameId), (id) -> false)))
			.hasSize(1)
			.doesNotContain(reference);
		assertThat(createdIds(SolutionDocumentMerge.merge(false, List.of(added), List.of(), List.of(repo("Other", null, 0, 1)),
				reference::equals)))
			.hasSize(1)
			.doesNotContain(reference);
		assertThat(createdIds(SolutionDocumentMerge.merge(false, List.of(added), List.of(), null, reference::equals)))
			.hasSize(1)
			.doesNotContain(reference);
	}

	private static List<UUID> createdIds(Merged merged) {
		return merged.nodes().stream().filter(Node::created).map(Node::id).toList();
	}

	@Test
	void aSeededChapterMatchedByTemplateIsRemappedFromItsReferenceIdToTheRepositoryId() {
		UUID template = UUID.randomUUID();
		RepositoryChapter linked = new RepositoryChapter(UUID.randomUUID(), null, template, "Intro", null, 0, 1, null);
		Chapter seeded = new Chapter(UUID.randomUUID(), null, template, "Intro", null, 0, 1, false, null, 1L, "Intro", null, null,
				true, false, 7L, null);

		Map<UUID, UUID> remap = SolutionDocumentMerge.remapped(SolutionDocumentMerge.merge(true, List.of(seeded), List.of(),
				List.of(linked)));

		assertThat(remap).containsExactly(Map.entry(seeded.referenceId(), linked.id()));
	}

	@Test
	void aCopiedChapterIsNotRemappedBecauseItsReferenceIdIsTheRepositoryId() {
		RepositoryChapter repo = repo("Intro", null, 0, 1);
		Chapter copy = new Chapter(UUID.randomUUID(), null, null, "Intro", null, 0, 1, false, repo.id(), 1L, "Intro", null, null,
				false, false, 7L, null, null, null, null, null, null, repo.id());

		assertThat(SolutionDocumentMerge.remapped(SolutionDocumentMerge.merge(false, List.of(copy), List.of(), List.of(repo))))
			.isEmpty();
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			"{{A#chapter:11111111-1111-1111-1111-111111111111}}|{{A#chapter:22222222-2222-2222-2222-222222222222}}",
			"{{A#chapter:11111111-1111-1111-1111-111111111111}} {{B#chapter:11111111-1111-1111-1111-111111111111}}|{{A#chapter:22222222-2222-2222-2222-222222222222}} {{B#chapter:22222222-2222-2222-2222-222222222222}}",
			"{{A#chapter:AAAAAAAA-1111-1111-1111-111111111111}}|{{A#chapter:33333333-3333-3333-3333-333333333333}}",
			"{{A#chapter:44444444-4444-4444-4444-444444444444}}|{{A#chapter:44444444-4444-4444-4444-444444444444}}",
			"{{A#chapter:1111111-1111-1111-1111-111111111111}}|{{A#chapter:1111111-1111-1111-1111-111111111111}}",
			"{{A#chapter:not-a-uuid}}|{{A#chapter:not-a-uuid}}",
			"no reference|no reference" })
	void referencesToARemappedReferenceIdAreRewrittenAndOthersStay(String content, String expected) {
		Map<UUID, UUID> remap = Map.of(UUID.fromString("11111111-1111-1111-1111-111111111111"),
				UUID.fromString("22222222-2222-2222-2222-222222222222"), UUID.fromString("aaaaaaaa-1111-1111-1111-111111111111"),
				UUID.fromString("33333333-3333-3333-3333-333333333333"));

		assertThat(SolutionDocumentMerge.rewriteReferences(content, remap)).isEqualTo(expected);
	}

	@Test
	void anEmptyRemapLeavesTheTextAsItIs() {
		assertThat(SolutionDocumentMerge.rewriteReferences("{{A#chapter:11111111-1111-1111-1111-111111111111}}", Map.of()))
			.isEqualTo("{{A#chapter:11111111-1111-1111-1111-111111111111}}");
	}

	// entity mentions (change us-073-entity-mentions D7)

	private static final UUID DELTA = UUID.fromString("0a1b2c3d-1111-2222-3333-444455556666");

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			"[[A#delta:0a1b2c3d-1111-2222-3333-444455556666]]|[[A#entity:7]]",
			"[[A#delta:0A1B2C3D-1111-2222-3333-444455556666]]|[[A#entity:7]]",
			"x [[A#delta:0a1b2c3d-1111-2222-3333-444455556666]] [[B#delta:0a1b2c3d-1111-2222-3333-444455556666]]|x [[A#entity:7]] [[B#entity:7]]",
			"[[A#delta:99999999-1111-2222-3333-444455556666]]|[[A#delta:99999999-1111-2222-3333-444455556666]]",
			"[[A#entity:7]]|[[A#entity:7]]",
			"[[A#delta:0a1b2c3d-1111-2222-3333-44445555666]]|[[A#delta:0a1b2c3d-1111-2222-3333-44445555666]]",
			"[[A#delta:0a1b2c3d-1111-2222-3333-444455556666|[[A#delta:0a1b2c3d-1111-2222-3333-444455556666",
			"no mention|no mention" })
	void mentionsOfADeltaWithAnEntityAreRewrittenAndOthersStay(String content, String expected) {
		assertThat(SolutionDocumentMerge.rewriteMentions(content, (delta) -> DELTA.equals(delta) ? 7 : null))
			.isEqualTo(expected);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			"[[Cloud &amp; Co#delta:0a1b2c3d-1111-2222-3333-444455556666]]|[[Cloud &amp; Co#entity:7]]",
			"[[Cloud#delta:0a1b2c3d-1111-2222-3333-444455556666]][[ERP#delta:99999999-1111-2222-3333-444455556666]]|[[Cloud#entity:7]][[ERP#delta:99999999-1111-2222-3333-444455556666]]",
			"[[Cloud#delta:99999999-1111-2222-3333-444455556666]]|[[Cloud#delta:99999999-1111-2222-3333-444455556666]]" })
	void aMentionInTheOeaMentionsOfADrawioBlockIsRewrittenAtTheGoLive(String mentions, String expected) {
		// design D6 of us-180-drawio-label-names: the attribute holds the mentions as the text does
		String block = "```drawio\n<mxGraphModel><root><object id=\"a\" label=\"Cloud &amp; Co\" oeaMentions=\"%s\">"
				+ "<mxCell/></object></root></mxGraphModel>\n```";

		assertThat(SolutionDocumentMerge.rewriteMentions(block.formatted(mentions),
				(delta) -> DELTA.equals(delta) ? 7 : null))
			.isEqualTo(block.formatted(expected));
	}

	@Test
	void aNullTextAndAnEmptyAnswerLeaveTheTextAsItIs() {
		assertThat(SolutionDocumentMerge.rewriteMentions(null, (delta) -> 7)).isNull();
		assertThat(SolutionDocumentMerge.rewriteMentions("[[A#delta:" + DELTA + "]]", (delta) -> null))
			.isEqualTo("[[A#delta:" + DELTA + "]]");
	}

	@ParameterizedTest
	@CsvSource({ "true,0", "false,1" })
	void theTextsAreComparedInTheRewrittenFormSoThatTheRewriteCausesNoConflict(boolean known, int conflicts) {
		RepositoryChapter repository = new RepositoryChapter(UUID.randomUUID(), null, null, "Goals", null, 0, 2,
				"See [[A#entity:7]]");
		SolutionDocumentMerge.State state = new SolutionDocumentMerge.State(List.of(repository), Map.of(), Map.of());
		Chapter solution = new Chapter(UUID.randomUUID(), null, null, "Goals", null, 0, 1, false, repository.id(), 1L,
				"Goals", null, "See [[A#delta:" + DELTA + "]]", true, false, 7L, "See [[A#delta:" + DELTA + "]] more");

		Merged merged = SolutionDocumentMerge.mergePlateau(false, false, SolutionDocumentMerge.Source.NONE,
				List.of(solution), List.of(), state, (id) -> List.of(), (id) -> false,
				(delta) -> (known && DELTA.equals(delta)) ? 7 : null);

		assertThat(merged.conflicts()).hasSize(conflicts);
		assertThat(merged.counts().changed()).isEqualTo(1);
	}

}
