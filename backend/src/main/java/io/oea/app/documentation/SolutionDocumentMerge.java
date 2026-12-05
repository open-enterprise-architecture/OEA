package io.oea.app.documentation;

import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.Sessions;
import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import io.oea.core.documentation.EntityDocumentStore;
import io.oea.core.documentation.SolutionDocumentStore;
import io.oea.core.documentation.SolutionDocumentStore.Chapter;
import io.oea.core.documentation.SolutionDocumentStore.DocumentRow;
import io.oea.core.documentation.SolutionDocumentStore.Removed;
import io.oea.core.documentation.SolutionDocumentStore.RepositoryChapter;
import io.oea.core.documentation.SolutionDocumentStore.RepositoryDocument;
import io.oea.core.documentation.SolutionDocumentStore.SummaryRow;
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

	SolutionDocumentMerge(SolutionDocumentStore store, EntityDocumentStore repository, AuditWriter audit) {
		this.store = store;
		this.repository = repository;
		this.audit = audit;
	}

	/** A conflict found by the pure detection; {@code chapterId} is the repository chapter for a deletion in the solution. */
	record Found(String kind, UUID chapterId, String chapterTitle) {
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

	/** A documentation conflict of a solution document. */
	public record Conflict(UUID documentId, Integer entityId, UUID deltaId, String subjectName, UUID collectionId,
			String collectionName, UUID chapterId, String chapterTitle, String kind) {
	}

	/** The text of a chapter in a conflict. */
	public record Text(long version, String title, String alias, String content) {
	}

	/** A conflict with the copied, the repository and the solution text. */
	public record ConflictDetail(Conflict conflict, Text base, Text repository, Text solution) {
	}

	/** One solution document with its merge. */
	record DocumentPlan(SummaryRow summary, RepositoryDocument repository, Merged merged) {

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

	/** The merge of every solution document of a solution; locks the repository documents when {@code lock}. */
	public Plan plan(UUID solutionId, boolean lock) {
		List<DocumentPlan> documents = new ArrayList<>();
		List<Conflict> conflicts = new ArrayList<>();
		List<UUID> oversize = new ArrayList<>();
		int changed = 0;
		for (DocumentRow document : this.store.documents(solutionId)) {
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

	/** The plan of one document. */
	DocumentPlan planOf(DocumentRow document, boolean lock) {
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
				merge(document.baseDocumentId() == null, chapters, removed, repositoryChapters));
	}

	/** The conflicts of the solution with the copied, repository and solution text of each. */
	public List<ConflictDetail> details(UUID solutionId) {
		List<ConflictDetail> details = new ArrayList<>();
		Plan plan = plan(solutionId, false);
		for (Conflict conflict : plan.conflicts()) {
			Chapter solution = DELETED_IN_SOLUTION.equals(conflict.kind()) ? null
					: this.store.chapter(conflict.documentId(), conflict.chapterId()).orElse(null);
			RepositoryChapter repo = DELETED_IN_SOLUTION.equals(conflict.kind())
					? this.store.repositoryChapter(conflict.chapterId()).orElse(null)
					: (solution != null) ? repositoryChapterOf(solutionDocument(conflict), solution).orElse(null) : null;
			Text base = (solution != null && solution.hasBase())
					? new Text(solution.baseVersion(), solution.baseTitle(), solution.baseAlias(), solution.baseContent()) : null;
			details.add(new ConflictDetail(conflict, base,
					(repo != null) ? new Text(repo.version(), repo.title(), repo.alias(), repo.content()) : null,
					(solution != null) ? new Text(solution.version(), solution.title(), solution.alias(), solution.content())
							: null));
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
		return new Conflict(document.id(), document.entityId(), document.deltaId(), summary.subjectName(),
				document.collectionId(), summary.collectionName(), found.chapterId(), found.chapterTitle(), found.kind());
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
			int entityId = (document.entityId() != null) ? document.entityId() : createdEntities.get(document.deltaId());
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
			for (Node node : merged.nodes()) {
				Chapter source = (node.source() != null) ? sources.get(node.source().id()) : null;
				if (node.created()) {
					this.store.insertRepositoryChapter(node.id(), repositoryId, node.parentId(), node.templateId(),
							source.title(), source.alias(), source.content(), node.position(), source.updatedBy(), now);
					this.store.insertRepositoryVersion(node.id(), 1, source.title(), source.alias(), source.content(),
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
					this.repository.updateChapter(repo.id(), source.title(), source.alias(), source.content(),
							source.updatedBy(), now);
					this.store.insertRepositoryVersion(repo.id(), repo.version() + 1, source.title(), source.alias(),
							source.content(), source.updatedBy(), solutionId, now);
				}
				if (!Objects.equals(repo.parentId(), node.parentId()) || repo.position() != node.position()) {
					this.repository.place(repo.id(), node.parentId(), node.position());
				}
			}
			merged.deleted().forEach(this.repository::deleteChapter);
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
		if (repo == null) {
			return created(sol);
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
				draft.id = UUID.randomUUID();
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
	private static Merged created(List<Chapter> sol) {
		Map<UUID, Draft> drafts = new LinkedHashMap<>();
		for (Chapter chapter : sol) {
			Draft draft = new Draft();
			draft.id = UUID.randomUUID();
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
