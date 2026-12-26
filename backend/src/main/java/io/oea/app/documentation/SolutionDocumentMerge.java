package io.oea.app.documentation;

import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.Sessions;
import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import io.oea.core.documentation.DocumentTextStore;
import io.oea.core.documentation.EntityDocumentStore;
import io.oea.core.documentation.SolutionDocumentStore.Chapter;
import io.oea.core.documentation.SolutionDocumentStore.ChapterText;
import io.oea.core.documentation.SolutionDocumentStore.DocumentRow;
import io.oea.core.documentation.SolutionDocumentStore.Removed;
import io.oea.core.documentation.SolutionDocumentStore.RepositoryChapter;
import io.oea.core.documentation.SolutionDocumentStore.RepositoryDocument;
import io.oea.core.documentation.SolutionDocumentStore.SolutionRow;
import io.oea.core.documentation.SolutionDocumentStore.SummaryRow;
import io.oea.core.documentation.SolutionDocumentStore;
import io.oea.core.solution.PlateauContentStore;
import io.oea.core.solution.PlateauStore;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * The solution documents in the go-live (design D4 of us-071-solution-documentation): the detection
 * of the documentation conflicts, the merge of a solution document into its repository document and
 * the texts of the conflicts. The detection is a pure function over the solution document, its
 * removed chapters and the current repository document; the preview, the go-live, the list of
 * conflicts and the resolution share it, so all of them agree.
 */
@Service
public class SolutionDocumentMerge {

	public static final String CHANGED_IN_BOTH = "changed-in-both";

	public static final String DELETED_IN_REPOSITORY = "deleted-in-repository";

	public static final String DELETED_IN_SOLUTION = "deleted-in-solution";

	public static final String ALIAS_TAKEN = "alias-taken";

	private static final String TARGET = "entity-document";

	private final SolutionDocumentStore store;

	private final EntityDocumentStore repository;

	private final AuditWriter audit;

	private final PlateauStore plateaus;

	private final DocumentVersions versions;

	SolutionDocumentMerge(SolutionDocumentStore store, EntityDocumentStore repository, AuditWriter audit,
			PlateauStore plateaus, DocumentVersions versions) {
		this.versions = versions;
		this.store = store;
		this.repository = repository;
		this.audit = audit;
		this.plateaus = plateaus;
	}

	/** The solution that last wrote a chapter of the state at its turn; {@code null} for the repository. */
	record Writer(UUID solutionId, String name) {
	}

	/**
	 * A conflict found by the pure detection; {@code chapterId} is the chapter the solution deleted for a deletion in
	 * the solution. In a plateau solution {@code stateKnown} is set and {@code state} is the text at its turn,
	 * {@code null} when it is gone; {@code writer} is the earlier solution that wrote it, {@code null} for the repository.
	 */
	record Found(String kind, UUID chapterId, String chapterTitle, RepositoryChapter stateChapter, boolean stateKnown,
			Writer writer) {

		Found(String kind, UUID chapterId, String chapterTitle) {
			this(kind, chapterId, chapterTitle, null, false, null);
		}

		/** The text of the state at its turn; {@code null} when the chapter is gone. */
		ChapterText state() {
			return (this.stateChapter != null) ? text(this.stateChapter) : null;
		}

	}

	/** The repository document with the earlier solutions of the plateau applied, with the writer of each chapter. */
	record State(List<RepositoryChapter> chapters, Map<UUID, Writer> writers, Map<UUID, UUID> createdFrom) {
	}

	/** A chapter of the merged document, in the order of the tree. */
	record Node(UUID id, boolean created, Chapter source, RepositoryChapter repo, boolean takeText, UUID parentId,
			int position, UUID templateId) {
	}

	/** What a merge changes in the repository document. */
	record Counts(int changed, int created, int moved, int deleted) {

		boolean any() {
			return this.changed + this.created + this.moved + this.deleted > 0;
		}

	}

	/** The result of the pure detection and merge of one solution document. */
	record Merged(List<Found> conflicts, boolean oversize, List<Node> nodes, List<UUID> deleted, Counts counts) {
	}

	/**
	 * A documentation conflict of a solution document. In a plateau solution {@code originSolutionId} and
	 * {@code originName} name the earlier solution of the plateau that wrote the state ({@code null}: the repository)
	 * and {@code stateToken} identifies the state at its turn.
	 */
	public record Conflict(UUID documentId, UUID solutionId, Integer entityId, UUID deltaId, String subjectName,
			UUID collectionId, String collectionName, UUID chapterId, String chapterTitle, String kind,
			UUID originSolutionId, String originName, String stateToken) {
	}

	/** The text of a chapter in a conflict; {@code version} is {@code null} for a state without a repository version. */
	public record Text(Long version, String title, String alias, String content) {
	}

	/** A conflict with the copied, the repository and the solution text. */
	public record ConflictDetail(Conflict conflict, Text base, Text repository, Text solution) {
	}

	/** One solution document with its merge; {@code plateau} for a solution that targets a plateau. */
	record DocumentPlan(SummaryRow summary, RepositoryDocument repository, Merged merged, boolean plateau) {

		DocumentPlan(SummaryRow summary, RepositoryDocument repository, Merged merged) {
			this(summary, repository, merged, false);
		}

		DocumentRow document() {
			return this.summary.document();
		}

		boolean changes() {
			return this.repository == null || this.merged.counts().any();
		}

	}

	/** The plan of the documentation of a go-live. */
	public record Plan(List<DocumentPlan> documents, List<Conflict> conflicts, List<UUID> oversize,
			int documentsChanged) {
	}

	/**
	 * Binds the documents of other solutions that refer to a delta {@code new} of this solution to the entity the go-live
	 * created (design D3 of us-071-plateau-documentation); the own documents keep their delta. Returns the number bound.
	 */
	public int bind(UUID solutionId, Map<UUID, Integer> createdEntities) {
		int bound = 0;
		for (Map.Entry<UUID, Integer> created : createdEntities.entrySet()) {
			bound += this.store.bindDocuments(created.getKey(), solutionId, created.getValue());
		}
		return bound;
	}

	/** The merge of every solution document of a solution; locks the repository documents when {@code lock}. */
	public Plan plan(UUID solutionId, boolean lock) {
		List<DocumentPlan> documents = new ArrayList<>();
		List<Conflict> conflicts = new ArrayList<>();
		List<UUID> oversize = new ArrayList<>();
		int changed = 0;
		for (DocumentRow document : this.store.documents(solutionId)) {
			if (orphaned(solutionId, document)) {
				continue;
			}
			DocumentPlan plan = planOf(document, lock);
			documents.add(plan);
			plan.merged().conflicts().forEach((found) -> conflicts.add(conflict(plan.summary(), found)));
			if (plan.merged().oversize()) {
				oversize.add(document.id());
			}
			if (plan.changes()) {
				changed++;
			}
		}
		return new Plan(documents, conflicts, oversize, changed);
	}

	/**
	 * Whether the document is not applied at the go-live: it has no subject, or its delta is not a delta {@code new} of
	 * the solution (its predecessor solution is archived, or the delta is not bound yet).
	 */
	boolean orphaned(UUID solutionId, DocumentRow document) {
		return document.entityId() == null
				&& (document.deltaId() == null || this.store.newDelta(solutionId, document.deltaId()).isEmpty());
	}

	/** The plan of one document. */
	DocumentPlan planOf(DocumentRow document, boolean lock) {
		SolutionRow solution = this.store.solution(document.solutionId()).orElseThrow();
		if (solution.toPlateauId() != null) {
			return planOfPlateau(solution, document, lock);
		}
		SummaryRow summary = this.store.summary(document.id()).orElseThrow();
		RepositoryDocument repository = (document.entityId() != null)
				? this.store.repositoryDocument(document.entityId(), document.collectionId(), lock ? "FOR UPDATE" : "")
					.orElse(null)
				: null;
		List<Chapter> chapters = this.store.chapters(document.id(), false);
		List<Removed> removed = this.store.removed(document.id());
		List<RepositoryChapter> repositoryChapters = (repository != null)
				? this.store.repositoryChapters(repository.id(), false) : null;
		return new DocumentPlan(summary, repository,
				merge(document.baseDocumentId() == null, chapters, removed, repositoryChapters, this::repositoryChapterTaken));
	}

	/** The conflicts of the solution with the copied, repository and solution text of each. */
	public List<ConflictDetail> details(UUID solutionId) {
		List<ConflictDetail> details = new ArrayList<>();
		Plan plan = plan(solutionId, false);
		boolean plateau = this.store.solution(solutionId).orElseThrow().toPlateauId() != null;
		for (Conflict conflict : plan.conflicts()) {
			if (plateau) {
				details.add(rewritten(plateauDetail(plan, conflict)));
				continue;
			}
			Chapter solution = DELETED_IN_SOLUTION.equals(conflict.kind()) ? null
					: this.store.chapter(conflict.documentId(), conflict.chapterId()).orElse(null);
			RepositoryChapter repo = DELETED_IN_SOLUTION.equals(conflict.kind())
					? this.store.repositoryChapter(conflict.chapterId()).orElse(null)
					: (solution != null) ? repositoryChapterOf(solutionDocument(conflict), solution).orElse(null) : null;
			Text base = (solution != null && solution.hasBase())
					? new Text(solution.baseVersion(), solution.baseTitle(), solution.baseAlias(), solution.baseContent()) : null;
			details.add(rewritten(new ConflictDetail(conflict, base,
					(repo != null) ? new Text(repo.version(), repo.title(), repo.alias(), repo.content()) : null,
					(solution != null) ? new Text(solution.version(), solution.title(), solution.alias(), solution.content())
							: null)));
		}
		return details;
	}

	private DocumentRow solutionDocument(Conflict conflict) {
		return this.store.summary(conflict.documentId()).orElseThrow().document();
	}

	/**
	 * The repository chapter a solution chapter was copied from, or, for a document seeded from the templates, the
	 * repository chapter of the same template.
	 */
	public java.util.Optional<RepositoryChapter> repositoryChapterOf(DocumentRow document, Chapter chapter) {
		if (chapter.baseChapterId() != null) {
			return this.store.repositoryChapter(chapter.baseChapterId());
		}
		if (document.baseDocumentId() != null || chapter.templateId() == null || document.entityId() == null) {
			return java.util.Optional.empty();
		}
		return this.store.repositoryDocument(document.entityId(), document.collectionId(), "")
			.flatMap((repo) -> this.store.repositoryChapters(repo.id(), true)
				.stream()
				.filter((candidate) -> chapter.templateId().equals(candidate.templateId()))
				.findFirst());
	}

	private static Conflict conflict(SummaryRow summary, Found found) {
		DocumentRow document = summary.document();
		return new Conflict(document.id(), document.solutionId(), document.entityId(), document.deltaId(),
				summary.subjectName(), document.collectionId(), summary.collectionName(), found.chapterId(),
				found.chapterTitle(), found.kind(), (found.writer() != null) ? found.writer().solutionId() : null,
				(found.writer() != null) ? found.writer().name() : null,
				found.stateKnown() ? token(found.state()) : null);
	}

	/** The token of the state at its turn: the SHA-256 over the length-prefixed texts, or over the marker for a gone chapter. */
	static String token(ChapterText state) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			if (state == null) {
				digest.update("gone".getBytes(StandardCharsets.UTF_8));
			}
			else {
				for (String part : new String[] { state.title(), state.alias(), state.content() }) {
					if (part == null) {
						digest.update(ByteBuffer.allocate(4).putInt(-1).array());
					}
					else {
						byte[] bytes = part.getBytes(StandardCharsets.UTF_8);
						digest.update(ByteBuffer.allocate(4).putInt(bytes.length).array());
						digest.update(bytes);
					}
				}
			}
			StringBuilder hex = new StringBuilder();
			for (byte value : digest.digest()) {
				hex.append(String.format("%02x", value));
			}
			return hex.toString();
		}
		catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException(exception);
		}
	}

	/**
	 * Applies the planned merges in the transaction of the go-live: creates the repository documents of new
	 * entities and of entities without one, and takes over changed, added, moved and deleted chapters.
	 * Audits {@code documentation.taken-live} per document.
	 *
	 * @param createdEntities the entity of each delta {@code new}
	 */
	public void apply(OeaPrincipal principal, UUID solutionId, Plan plan, Map<UUID, Integer> createdEntities,
			Instant now) {
		for (DocumentPlan documentPlan : plan.documents()) {
			DocumentRow document = documentPlan.document();
			Merged merged = documentPlan.merged();
			Integer created = (document.entityId() != null) ? document.entityId() : createdEntities.get(document.deltaId());
			if (created == null) {
				continue;
			}
			int entityId = created;
			UUID repositoryId;
			boolean createdDocument = documentPlan.repository() == null;
			if (createdDocument) {
				repositoryId = UUID.randomUUID();
				this.repository.insertDocument(repositoryId, entityId, document.collectionId(), principal.personId(), now);
			}
			else {
				repositoryId = documentPlan.repository().id();
			}
			Map<UUID, Chapter> sources = new HashMap<>();
			this.store.chapters(document.id(), true).forEach((chapter) -> sources.put(chapter.id(), chapter));
			// the versions the persons still have open in the solution's own chapters end with the go-live
			sources.keySet().forEach((chapterId) -> this.versions.closeAll(DocumentTextStore.Kind.SOLUTION,
					"solution-document", document.id(), Map.of("solutionId", solutionId.toString()), chapterId,
					DocumentVersions.GO_LIVE, now));
			Map<UUID, UUID> remap = remapped(merged);
			Function<UUID, Integer> entities = (delta) -> createdEntities.containsKey(delta) ? createdEntities.get(delta)
					: liveEntity(delta);
			for (Node node : merged.nodes()) {
				Chapter source = (node.source() != null) ? sources.get(node.source().id()) : null;
				if (node.created()) {
					String content = rewriteMentions(rewriteReferences(source.content(), remap), entities);
					this.store.insertRepositoryChapter(node.id(), repositoryId, node.parentId(), node.templateId(),
							source.title(), source.alias(), content, node.position(), source.updatedBy(), now);
					this.store.insertRepositoryVersion(node.id(), 1, source.title(), source.alias(), content,
							source.updatedBy(), solutionId, now);
				}
			}
			for (Node node : merged.nodes()) {
				if (node.created()) {
					continue;
				}
				RepositoryChapter repo = node.repo();
				if (node.takeText()) {
					Chapter source = sources.get(node.source().id());
					String content = rewriteMentions(rewriteReferences(source.content(), remap), entities);
					this.versions.closeAll(DocumentTextStore.Kind.ENTITY, TARGET, repositoryId,
							Map.of("solutionId", solutionId.toString()), repo.id(), DocumentVersions.GO_LIVE, now);
					this.repository.updateChapter(repo.id(), source.title(), source.alias(), content,
							source.updatedBy(), now);
					this.store.insertRepositoryVersion(repo.id(), repo.version() + 1, source.title(), source.alias(),
							content, source.updatedBy(), solutionId, now);
				}
				if (!Objects.equals(repo.parentId(), node.parentId()) || repo.position() != node.position()) {
					this.repository.place(repo.id(), node.parentId(), node.position());
				}
			}
			merged.deleted().forEach(this.repository::deleteChapter);
			for (Node node : merged.nodes()) {
				if (node.source() != null) {
					this.store.setLive(node.source().id(), node.id());
				}
			}
			if (!createdDocument && merged.counts().any()) {
				this.repository.touchDocument(repositoryId);
			}
			Map<String, Object> details = new LinkedHashMap<>();
			details.put("solutionId", solutionId.toString());
			details.put("documentId", document.id().toString());
			details.put("entityId", entityId);
			details.put("collectionId", document.collectionId().toString());
			details.put("createdDocument", createdDocument);
			details.put("changedChapters", merged.counts().changed());
			details.put("createdChapters", merged.counts().created());
			details.put("movedChapters", merged.counts().moved());
			details.put("deletedChapters", merged.counts().deleted());
			this.audit.append(new AuditEvent("documentation.taken-live", AuditEvent.Category.CHANGE,
					AuditEvent.Severity.INFO, AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API,
					Sessions.actor(principal), TARGET, repositoryId.toString(), details));
		}
	}

	// plateau solutions (design D4 of us-071-plateau-documentation)

	/** How the source of a solution document relates to its go-live. */
	enum Source {

		/** The document was copied from the repository or seeded. */
		NONE,
		/** The source solution document went live. */
		LIVE,
		/** The source solution document was discarded, deleted or belongs to a solution that never went live. */
		NEVER

	}

	private Source source(DocumentRow document) {
		if (!"solution".equals(document.sourceKind())) {
			return Source.NONE;
		}
		if (document.sourceDocumentId() == null) {
			return Source.NEVER;
		}
		boolean live = this.store.documentById(document.sourceDocumentId())
			.flatMap((source) -> this.store.solutionStatus(source.solutionId()))
			.map("implemented"::equals)
			.orElse(false);
		return live ? Source.LIVE : Source.NEVER;
	}

	/**
	 * The plan of a document of a solution that targets a plateau: the document is merged into the repository document
	 * with the documents of the earlier active solutions of the plateau applied in memory, each against the state its
	 * predecessors left.
	 */
	private DocumentPlan planOfPlateau(SolutionRow solution, DocumentRow document, boolean lock) {
		SummaryRow summary = this.store.summary(document.id()).orElseThrow();
		RepositoryDocument repository = (document.entityId() != null)
				? this.store.repositoryDocument(document.entityId(), document.collectionId(), lock ? "FOR UPDATE" : "")
					.orElse(null)
				: null;
		State state = (repository != null)
				? new State(this.store.repositoryChapters(repository.id(), true), new HashMap<>(), new HashMap<>()) : null;
		if (document.entityId() != null) {
			for (UUID earlier : this.plateaus.goLiveOrder(solution.toPlateauId())) {
				if (earlier.equals(solution.id())) {
					break;
				}
				DocumentRow other = this.store.documentOfEntity(earlier, document.entityId(), document.collectionId())
					.orElse(null);
				if (other == null) {
					continue;
				}
				List<Chapter> chapters = this.store.chapters(other.id(), true);
				Merged merged = mergePlateau(other, repository, state, chapters);
				state = applyInMemory(state, merged, chapters,
						new Writer(earlier, this.store.solutionName(earlier).orElse("")), this::liveEntity);
			}
		}
		return new DocumentPlan(summary, repository,
				mergePlateau(document, repository, state, this.store.chapters(document.id(), true)), true);
	}

	private Merged mergePlateau(DocumentRow document, RepositoryDocument repository, State state, List<Chapter> chapters) {
		boolean foreign = document.baseDocumentId() != null
				&& (repository == null || !document.baseDocumentId().equals(repository.id()));
		return mergePlateau(document.baseDocumentId() == null, foreign, source(document), chapters,
				this.store.removed(document.id()), state, this.store::liveChaptersOf, this::repositoryChapterTaken,
				this::liveEntity);
	}

	/** The entity of a delta {@code new} that has gone live, {@code null} for any other delta. */
	private Integer liveEntity(UUID deltaId) {
		return this.store.entityOfNewDelta(deltaId).orElse(null);
	}

	/** Whether a chapter of any repository document has the ID; a chapter ID is unique across all documents. */
	private boolean repositoryChapterTaken(UUID id) {
		return this.store.repositoryChapter(id).isPresent();
	}

	private static boolean same(RepositoryChapter chapter, ChapterText text, Function<UUID, Integer> entities) {
		return chapter.title().equals(text.title()) && Objects.equals(chapter.alias(), text.alias())
				&& Objects.equals(rewriteMentions(chapter.content(), entities),
						rewriteMentions(text.content(), entities));
	}

	private static ChapterText text(RepositoryChapter chapter) {
		return new ChapterText(chapter.title(), chapter.alias(), chapter.content());
	}

	/**
	 * Merges a solution document into the state at its turn, by text (design D4 of us-071-plateau-documentation). A
	 * chapter that changed ({@code changed}, or against the origin text when the source never went live) conflicts when
	 * the state differs from the text it was copied with; a chapter without counterpart is created, one whose
	 * counterpart is gone conflicts when changed. A conflicting chapter takes its own text, so that the state of later
	 * solutions includes it.
	 *
	 * @param seeded whether the document was seeded from the templates
	 * @param foreign whether the document was reassigned to a subject whose repository document it was not copied from:
	 *     every chapter is added and the removed chapters are ignored
	 * @param liveOf the repository chapters the chapters copied from a source chapter became
	 * @param state the state at its turn, {@code null} without a repository document
	 */
	static Merged mergePlateau(boolean seeded, boolean foreign, Source source, List<Chapter> sol, List<Removed> removed,
			State state, Function<UUID, List<UUID>> liveOf) {
		return mergePlateau(seeded, foreign, source, sol, removed, state, liveOf, (id) -> false);
	}

	/** As above, without entities for the delta mentions. */
	static Merged mergePlateau(boolean seeded, boolean foreign, Source source, List<Chapter> sol, List<Removed> removed,
			State state, Function<UUID, List<UUID>> liveOf, Predicate<UUID> taken) {
		return mergePlateau(seeded, foreign, source, sol, removed, state, liveOf, taken, (delta) -> null);
	}

	/**
	 * As above; {@code taken} tells whether a chapter of any repository document has an ID, so that a created chapter
	 * takes its reference ID as ID only where it is free (design D4 of us-131-chapter-cross-references).
	 * {@code entities} gives the entity of a delta {@code new} that has gone live: the texts are compared in the form
	 * the go-live writes, with the mentions of such a delta rewritten (design D7 of us-073-entity-mentions).
	 */
	static Merged mergePlateau(boolean seeded, boolean foreign, Source source, List<Chapter> sol, List<Removed> removed,
			State state, Function<UUID, List<UUID>> liveOf, Predicate<UUID> taken, Function<UUID, Integer> entities) {
		if (state == null) {
			return created(sol, taken);
		}
		List<RepositoryChapter> repo = state.chapters();
		Map<UUID, RepositoryChapter> repoById = new LinkedHashMap<>();
		Map<UUID, RepositoryChapter> repoByTemplate = new HashMap<>();
		for (RepositoryChapter chapter : repo) {
			repoById.put(chapter.id(), chapter);
			if (chapter.templateId() != null) {
				repoByTemplate.put(chapter.templateId(), chapter);
			}
		}
		Map<UUID, RepositoryChapter> byCreated = new HashMap<>();
		state.createdFrom().forEach((id, sourceChapter) -> {
			if (repoById.containsKey(id)) {
				byCreated.put(sourceChapter, repoById.get(id));
			}
		});
		List<Found> conflicts = new ArrayList<>();
		Map<UUID, Draft> byRepo = new LinkedHashMap<>();
		Map<UUID, Draft> bySolution = new HashMap<>();
		Set<UUID> deleted = new LinkedHashSet<>();
		for (Chapter chapter : sol) {
			RepositoryChapter match = null;
			boolean expected = false;
			if (chapter.hasBase() && !foreign) {
				if (chapter.baseChapterId() != null) {
					expected = true;
					match = repoById.get(chapter.baseChapterId());
				}
				else if (chapter.sourceChapterId() != null) {
					for (UUID live : liveOf.apply(chapter.sourceChapterId())) {
						expected = true;
						match = repoById.get(live);
						if (match != null) {
							break;
						}
					}
				}
				if (match == null && !expected && chapter.sourceChapterId() != null) {
					match = byCreated.get(chapter.sourceChapterId());
					expected = match != null;
				}
				if (match == null && !expected && seeded && chapter.templateId() != null
						&& repoByTemplate.containsKey(chapter.templateId())) {
					match = repoByTemplate.get(chapter.templateId());
					expected = true;
				}
			}
			if (!expected || (match != null && byRepo.containsKey(match.id()))) {
				Draft draft = new Draft();
				draft.id = createdId(chapter, repoById, taken);
				draft.created = true;
				draft.source = chapter;
				draft.takeText = true;
				draft.template = (chapter.templateId() != null && !repoByTemplate.containsKey(chapter.templateId()))
						? chapter.templateId() : null;
				bySolution.put(chapter.id(), draft);
				continue;
			}
			boolean useOrigin = source == Source.NEVER && chapter.hasOrigin();
			ChapterText compare = useOrigin
					? new ChapterText(chapter.originTitle(), chapter.originAlias(), chapter.originContent())
					: new ChapterText(chapter.baseTitle(), chapter.baseAlias(), chapter.baseContent());
			boolean changed = useOrigin
					? !(chapter.title().equals(compare.title()) && Objects.equals(chapter.alias(), compare.alias())
							&& Objects.equals(chapter.content(), compare.content()))
					: chapter.changed();
			if (match == null) {
				if (changed) {
					conflicts.add(new Found(DELETED_IN_REPOSITORY, chapter.id(), chapter.title(), null, true, null));
					Draft draft = new Draft();
					draft.id = createdId(chapter, repoById, taken);
					draft.created = true;
					draft.source = chapter;
					draft.takeText = true;
					bySolution.put(chapter.id(), draft);
				}
				continue;
			}
			Draft draft = new Draft();
			draft.id = match.id();
			draft.source = chapter;
			draft.repo = match;
			if (changed) {
				if (!same(match, compare, entities)) {
					conflicts.add(new Found(CHANGED_IN_BOTH, chapter.id(), chapter.title(), match, true,
							state.writers().get(match.id())));
				}
				draft.takeText = true;
			}
			bySolution.put(chapter.id(), draft);
			byRepo.put(match.id(), draft);
		}
		for (Removed gone : removed) {
			if (foreign || (gone.inherited() && source == Source.LIVE)) {
				continue;
			}
			RepositoryChapter match = null;
			if (gone.baseChapterId() != null) {
				match = repoById.get(gone.baseChapterId());
			}
			else if (gone.sourceChapterId() != null) {
				for (UUID live : liveOf.apply(gone.sourceChapterId())) {
					match = repoById.get(live);
					if (match != null) {
						break;
					}
				}
				if (match == null) {
					match = byCreated.get(gone.sourceChapterId());
				}
			}
			if (match == null) {
				continue;
			}
			if (gone.baseTitle() != null
					&& !same(match, new ChapterText(gone.baseTitle(), gone.baseAlias(), gone.baseContent()), entities)) {
				conflicts.add(new Found(DELETED_IN_SOLUTION,
						(gone.baseChapterId() != null) ? gone.baseChapterId() : gone.sourceChapterId(), match.title(),
						match, true, state.writers().get(match.id())));
			}
			deleted.add(match.id());
		}
		return assemble(repo, repoById, conflicts, byRepo, bySolution, deleted);
	}

	/**
	 * The repository ID of a chapter created by the go-live: its reference ID, so that references to it resolve in the
	 * repository, unless a chapter of a repository document has that ID already (a new ID then).
	 */
	private static UUID createdId(Chapter chapter, Map<UUID, RepositoryChapter> repoById, Predicate<UUID> taken) {
		UUID reference = chapter.referenceId();
		return (repoById.containsKey(reference) || taken.test(reference)) ? UUID.randomUUID() : reference;
	}

	private static final Pattern REFERENCE = Pattern
		.compile("#chapter:([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})\\}\\}");

	/**
	 * The chapters of the merged document whose repository ID differs from their reference ID, by reference ID: a chapter
	 * created with a new ID because its reference ID was taken, and a seeded chapter matched to a repository chapter.
	 */
	static Map<UUID, UUID> remapped(Merged merged) {
		Map<UUID, UUID> remap = new HashMap<>();
		for (Node node : merged.nodes()) {
			if (node.source() != null && !node.source().referenceId().equals(node.id())) {
				remap.put(node.source().referenceId(), node.id());
			}
		}
		return remap;
	}

	/**
	 * Rewrites the chapter references of a text that point to a reference ID of {@code remap} to the repository ID. The
	 * text is not parsed as Markdown; only the shape {@code #chapter:<uuid>}} is replaced.
	 */
	static String rewriteReferences(String content, Map<UUID, UUID> remap) {
		if (remap.isEmpty() || content == null || !content.contains("#chapter:")) {
			return content;
		}
		Matcher matcher = REFERENCE.matcher(content);
		StringBuilder out = new StringBuilder();
		while (matcher.find()) {
			UUID target = remap.get(UUID.fromString(matcher.group(1).toLowerCase(java.util.Locale.ROOT)));
			matcher.appendReplacement(out,
					Matcher.quoteReplacement((target != null) ? "#chapter:" + target + "}}" : matcher.group()));
		}
		matcher.appendTail(out);
		return out.toString();
	}

	private static final Pattern DELTA_MENTION = Pattern
		.compile("#delta:([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})\\]\\]");

	/**
	 * Rewrites the entity mentions of a text that name a delta {@code new} with an entity from {@code #delta:<uuid>]]}
	 * to {@code #entity:<id>]]} (design D7 of us-073-entity-mentions). The text is not parsed as Markdown; only that
	 * shape is replaced, also in code. A delta without an entity stays unchanged.
	 */
	static String rewriteMentions(String content, Function<UUID, Integer> entities) {
		if (content == null || !content.contains("#delta:")) {
			return content;
		}
		Matcher matcher = DELTA_MENTION.matcher(content);
		StringBuilder out = new StringBuilder();
		while (matcher.find()) {
			Integer entity = entities.apply(UUID.fromString(matcher.group(1).toLowerCase(java.util.Locale.ROOT)));
			matcher.appendReplacement(out,
					Matcher.quoteReplacement((entity != null) ? "#entity:" + entity + "]]" : matcher.group()));
		}
		matcher.appendTail(out);
		return out.toString();
	}

	/** The conflict with its texts in the form the go-live writes. */
	private ConflictDetail rewritten(ConflictDetail detail) {
		return new ConflictDetail(detail.conflict(), rewritten(detail.base()), rewritten(detail.repository()),
				rewritten(detail.solution()));
	}

	private Text rewritten(Text text) {
		return (text != null) ? new Text(text.version(), text.title(), text.alias(),
				rewriteMentions(text.content(), this::liveEntity)) : null;
	}

	/** The state after an earlier solution of the plateau is applied to it, each chapter with the solution that wrote it. */
	static State applyInMemory(State state, Merged merged, List<Chapter> sol, Writer writer) {
		return applyInMemory(state, merged, sol, writer, (delta) -> null);
	}

	/** As above, with the entities of the deltas that have gone live (see {@link #rewriteMentions}). */
	static State applyInMemory(State state, Merged merged, List<Chapter> sol, Writer writer,
			Function<UUID, Integer> entities) {
		Map<UUID, Chapter> solById = new HashMap<>();
		sol.forEach((chapter) -> solById.put(chapter.id(), chapter));
		Map<UUID, Writer> writers = new HashMap<>();
		Map<UUID, UUID> createdFrom = new HashMap<>();
		if (state != null) {
			writers.putAll(state.writers());
			createdFrom.putAll(state.createdFrom());
		}
		List<RepositoryChapter> next = new ArrayList<>();
		Map<UUID, UUID> remap = remapped(merged);
		for (Node node : merged.nodes()) {
			if (node.created()) {
				Chapter source = solById.get(node.source().id());
				next.add(new RepositoryChapter(node.id(), node.parentId(), node.templateId(), source.title(), source.alias(),
						node.position(), 1,
						rewriteMentions(rewriteReferences(source.content(), remap), entities)));
				writers.put(node.id(), writer);
				createdFrom.put(node.id(),
						(source.sourceChapterId() != null) ? source.sourceChapterId() : source.id());
			}
			else {
				RepositoryChapter repo = node.repo();
				Chapter source = node.takeText() ? solById.get(node.source().id()) : null;
				next.add(new RepositoryChapter(repo.id(), node.parentId(), repo.templateId(),
						(source != null) ? source.title() : repo.title(), (source != null) ? source.alias() : repo.alias(),
						node.position(), repo.version(), (source != null) ? rewriteMentions(rewriteReferences(source.content(), remap), entities)
								: repo.content()));
				if (source != null) {
					writers.put(repo.id(), writer);
				}
			}
		}
		return new State(next, writers, createdFrom);
	}

	/** A conflict of a plateau solution with the text it was copied with, the state at its turn and its own text. */
	private ConflictDetail plateauDetail(Plan plan, Conflict conflict) {
		DocumentPlan documentPlan = plan.documents()
			.stream()
			.filter((candidate) -> candidate.document().id().equals(conflict.documentId()))
			.findFirst()
			.orElseThrow();
		Found found = documentPlan.merged()
			.conflicts()
			.stream()
			.filter((candidate) -> candidate.chapterId().equals(conflict.chapterId())
					&& candidate.kind().equals(conflict.kind()))
			.findFirst()
			.orElseThrow();
		boolean deletion = DELETED_IN_SOLUTION.equals(conflict.kind());
		Chapter solution = deletion ? null : this.store.chapter(conflict.documentId(), conflict.chapterId()).orElse(null);
		Text base = null;
		if (solution != null && solution.hasBase()) {
			boolean origin = solution.hasOrigin() && source(documentPlan.document()) == Source.NEVER;
			base = origin ? new Text(null, solution.originTitle(), solution.originAlias(), solution.originContent())
					: new Text(null, solution.baseTitle(), solution.baseAlias(), solution.baseContent());
		}
		else if (deletion) {
			Removed removed = this.store.removed(conflict.documentId())
				.stream()
				.filter((candidate) -> conflict.chapterId().equals(candidate.baseChapterId())
						|| conflict.chapterId().equals(candidate.sourceChapterId()))
				.findFirst()
				.orElse(null);
			if (removed != null && removed.baseTitle() != null) {
				base = new Text(null, removed.baseTitle(), removed.baseAlias(), removed.baseContent());
			}
		}
		ChapterText state = found.state();
		return new ConflictDetail(conflict, base,
				(state != null) ? new Text(null, state.title(), state.alias(), state.content()) : null,
				(solution != null) ? new Text(solution.version(), solution.title(), solution.alias(), solution.content())
						: null);
	}

	// the pure detection and merge

	/** A chapter of the merged document while it is built. */
	private static final class Draft {

		UUID id;

		boolean created;

		Chapter source;

		RepositoryChapter repo;

		boolean takeText;

		UUID parent;

		int group;

		int key;

		UUID template;

	}

	/**
	 * Merges a solution document into the repository document: the conflicts, the chapters of the merged
	 * document in tree order with their parent and position, the repository chapters to delete and the counts.
	 *
	 * @param seeded whether the solution document was seeded from the templates (its chapters are matched to
	 *     the repository chapters of the same template)
	 * @param repo the chapters of the repository document, {@code null} without one (the document is created)
	 */
	static Merged merge(boolean seeded, List<Chapter> sol, List<Removed> removed, List<RepositoryChapter> repo) {
		return merge(seeded, sol, removed, repo, (id) -> false);
	}

	/** As above; {@code taken} tells whether a chapter of any repository document has an ID (see {@link #createdId}). */
	static Merged merge(boolean seeded, List<Chapter> sol, List<Removed> removed, List<RepositoryChapter> repo,
			Predicate<UUID> taken) {
		if (repo == null) {
			return created(sol, taken);
		}
		Map<UUID, RepositoryChapter> repoById = new LinkedHashMap<>();
		Map<UUID, RepositoryChapter> repoByTemplate = new HashMap<>();
		for (RepositoryChapter chapter : repo) {
			repoById.put(chapter.id(), chapter);
			if (chapter.templateId() != null) {
				repoByTemplate.put(chapter.templateId(), chapter);
			}
		}
		List<Found> conflicts = new ArrayList<>();
		Map<UUID, Draft> byRepo = new LinkedHashMap<>();
		Map<UUID, Draft> bySolution = new HashMap<>();
		Set<UUID> deleted = new LinkedHashSet<>();
		for (Chapter chapter : sol) {
			RepositoryChapter match = null;
			long baseVersion = 0;
			boolean hasBase = false;
			if (chapter.baseChapterId() != null) {
				hasBase = true;
				match = repoById.get(chapter.baseChapterId());
				baseVersion = chapter.baseVersion();
			}
			else if (seeded && chapter.hasBase() && chapter.templateId() != null
					&& repoByTemplate.containsKey(chapter.templateId())) {
				hasBase = true;
				match = repoByTemplate.get(chapter.templateId());
				baseVersion = 1;
			}
			if (!hasBase) {
				Draft draft = new Draft();
				draft.id = createdId(chapter, repoById, taken);
				draft.created = true;
				draft.source = chapter;
				draft.takeText = true;
				draft.template = (chapter.templateId() != null && !repoByTemplate.containsKey(chapter.templateId()))
						? chapter.templateId() : null;
				bySolution.put(chapter.id(), draft);
			}
			else if (match == null) {
				if (chapter.changed()) {
					conflicts.add(new Found(DELETED_IN_REPOSITORY, chapter.id(), chapter.title()));
				}
			}
			else {
				Draft draft = new Draft();
				draft.id = match.id();
				draft.source = chapter;
				draft.repo = match;
				if (chapter.changed()) {
					if (match.version() > baseVersion) {
						conflicts.add(new Found(CHANGED_IN_BOTH, chapter.id(), chapter.title()));
					}
					else {
						draft.takeText = true;
					}
				}
				bySolution.put(chapter.id(), draft);
				byRepo.put(match.id(), draft);
			}
		}
		for (Removed gone : removed) {
			RepositoryChapter match = repoById.get(gone.baseChapterId());
			if (match == null) {
				continue;
			}
			if (match.version() > gone.baseVersion()) {
				conflicts.add(new Found(DELETED_IN_SOLUTION, match.id(), match.title()));
			}
			else {
				deleted.add(match.id());
			}
		}
		return assemble(repo, repoById, conflicts, byRepo, bySolution, deleted);
	}

	/**
	 * Builds the merged document from the decisions per chapter: adds the repository chapters no solution chapter
	 * matched, parents and orders the tree, checks the aliases and counts.
	 */
	private static Merged assemble(List<RepositoryChapter> repo, Map<UUID, RepositoryChapter> repoById,
			List<Found> conflicts, Map<UUID, Draft> byRepo, Map<UUID, Draft> bySolution, Set<UUID> deleted) {
		for (RepositoryChapter chapter : repo) {
			if (!byRepo.containsKey(chapter.id()) && !deleted.contains(chapter.id())) {
				Draft draft = new Draft();
				draft.id = chapter.id();
				draft.repo = chapter;
				byRepo.put(chapter.id(), draft);
			}
		}
		List<Draft> drafts = new ArrayList<>(byRepo.values());
		bySolution.values().stream().filter((draft) -> draft.created).forEach(drafts::add);
		for (Draft draft : drafts) {
			parent(draft, bySolution, repoById, deleted);
		}
		List<Node> nodes = new ArrayList<>();
		boolean oversize = !order(drafts, nodes);
		oversize |= nodes.size() > EntityDocumentation.MAXIMUM_CHAPTERS;
		aliases(drafts, conflicts);
		int changed = 0;
		int created = 0;
		int moved = 0;
		Map<UUID, Node> byId = new HashMap<>();
		nodes.forEach((node) -> byId.put(node.id(), node));
		for (Draft draft : drafts) {
			if (draft.created) {
				created++;
				continue;
			}
			if (draft.takeText) {
				changed++;
			}
			Node node = byId.get(draft.id);
			if (draft.source != null && draft.source.moved() && (!Objects.equals(draft.repo.parentId(), node.parentId())
					|| draft.repo.position() != node.position())) {
				moved++;
			}
		}
		return new Merged(List.copyOf(conflicts), oversize, List.copyOf(nodes), List.copyOf(deleted),
				new Counts(changed, created, moved, deleted.size()));
	}

	/** Every chapter of a solution document creates a chapter of a repository document that does not exist yet. */
	private static Merged created(List<Chapter> sol, Predicate<UUID> taken) {
		Map<UUID, Draft> drafts = new LinkedHashMap<>();
		for (Chapter chapter : sol) {
			Draft draft = new Draft();
			draft.id = createdId(chapter, Map.of(), taken);
			draft.created = true;
			draft.source = chapter;
			draft.takeText = true;
			draft.template = chapter.templateId();
			drafts.put(chapter.id(), draft);
		}
		for (Draft draft : drafts.values()) {
			Draft parent = (draft.source.parentId() != null) ? drafts.get(draft.source.parentId()) : null;
			draft.parent = (parent != null) ? parent.id : null;
			draft.key = draft.source.position();
		}
		List<Node> nodes = new ArrayList<>();
		order(new ArrayList<>(drafts.values()), nodes);
		return new Merged(List.of(), false, List.copyOf(nodes), List.of(), new Counts(0, nodes.size(), 0, 0));
	}

	/** The parent, group and sort key of a chapter of the merged document. */
	private static void parent(Draft draft, Map<UUID, Draft> bySolution, Map<UUID, RepositoryChapter> repoById,
			Set<UUID> deleted) {
		if (draft.source != null && (draft.created || draft.source.moved())) {
			Draft parent = (draft.source.parentId() != null) ? bySolution.get(draft.source.parentId()) : null;
			draft.parent = (parent != null) ? parent.id : null;
			draft.group = (draft.source.parentId() != null && parent == null) ? 2 : 0;
			draft.key = draft.source.position();
			return;
		}
		UUID parent = draft.repo.parentId();
		boolean rehomed = false;
		while (parent != null && deleted.contains(parent)) {
			parent = repoById.get(parent).parentId();
			rehomed = true;
		}
		draft.parent = parent;
		draft.group = rehomed ? 2 : (draft.source != null) ? 0 : 1;
		draft.key = (draft.source != null && !rehomed) ? draft.source.position() : draft.repo.position();
	}

	/**
	 * Orders the drafts into the tree: the children of a parent by group, then key; renumbers the positions. A
	 * chapter that no root reaches (a cycle of moves) goes to the end of the root. Returns {@code false} when the
	 * tree is deeper than 5 levels.
	 */
	private static boolean order(List<Draft> drafts, List<Node> into) {
		Map<UUID, Draft> byId = new HashMap<>();
		drafts.forEach((draft) -> byId.put(draft.id, draft));
		Set<UUID> reached = reach(drafts);
		for (Draft draft : drafts) {
			if (!reached.contains(draft.id)) {
				draft.parent = null;
				draft.group = 2;
			}
		}
		Map<UUID, List<Draft>> children = new HashMap<>();
		for (Draft draft : drafts) {
			children.computeIfAbsent(draft.parent, (key) -> new ArrayList<>()).add(draft);
		}
		children.values()
			.forEach((list) -> list.sort(Comparator.<Draft>comparingInt((draft) -> draft.group)
				.thenComparingInt((draft) -> draft.key)
				.thenComparing((draft) -> draft.id)));
		return walk(null, 1, children, into);
	}

	private static Set<UUID> reach(List<Draft> drafts) {
		Map<UUID, List<Draft>> children = new HashMap<>();
		for (Draft draft : drafts) {
			children.computeIfAbsent(draft.parent, (key) -> new ArrayList<>()).add(draft);
		}
		Set<UUID> reached = new HashSet<>();
		List<Draft> queue = new ArrayList<>(children.getOrDefault(null, List.of()));
		while (!queue.isEmpty()) {
			Draft draft = queue.remove(queue.size() - 1);
			if (reached.add(draft.id)) {
				queue.addAll(children.getOrDefault(draft.id, List.of()));
			}
		}
		return reached;
	}

	private static boolean walk(UUID parent, int depth, Map<UUID, List<Draft>> children, List<Node> into) {
		boolean fits = true;
		int position = 0;
		for (Draft draft : children.getOrDefault(parent, List.of())) {
			fits &= depth <= EntityDocumentation.MAXIMUM_DEPTH;
			into.add(new Node(draft.id, draft.created, draft.source, draft.repo, draft.takeText, parent, position++,
					draft.template));
			fits &= walk(draft.id, depth + 1, children, into);
		}
		return fits;
	}

	/** An alias that two chapters of the merged document share ignoring case is taken for the chapter of the solution. */
	private static void aliases(List<Draft> drafts, List<Found> conflicts) {
		Map<String, List<Draft>> byAlias = new HashMap<>();
		for (Draft draft : drafts) {
			String alias = draft.takeText ? draft.source.alias() : (draft.repo != null) ? draft.repo.alias() : null;
			if (alias != null) {
				byAlias.computeIfAbsent(alias.toLowerCase(java.util.Locale.ROOT), (key) -> new ArrayList<>()).add(draft);
			}
		}
		byAlias.values()
			.stream()
			.filter((group) -> group.size() > 1)
			.flatMap(List::stream)
			.filter((draft) -> draft.takeText)
			.sorted(Comparator.comparing((Draft draft) -> draft.source.id()))
			.forEach((draft) -> conflicts.add(new Found(ALIAS_TAKEN, draft.source.id(), draft.source.title())));
	}

	/** The IDs of the chapters of the plan, for tests. */
	static Set<UUID> ids(Merged merged) {
		Set<UUID> ids = new HashSet<>();
		merged.nodes().forEach((node) -> ids.add(node.id()));
		return ids;
	}

}
