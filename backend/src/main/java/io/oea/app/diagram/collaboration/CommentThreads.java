package io.oea.app.diagram.collaboration;

import io.oea.app.diagram.Diagrams;
import io.oea.app.notification.Notifications;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.PermissionDeniedException;
import io.oea.app.security.Sessions;
import io.oea.app.shared.ConflictException;
import io.oea.app.shared.InvalidRequestFieldException;
import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import io.oea.core.access.PermissionHolderStore;
import io.oea.core.diagram.CommentThreadStore;
import io.oea.core.diagram.CommentThreadStore.CommentRow;
import io.oea.core.diagram.CommentThreadStore.ThreadRow;
import io.oea.core.diagram.DiagramEdgeStore;
import io.oea.core.diagram.DiagramEdgeStore.StoredEdge;
import io.oea.core.diagram.DiagramShapeStore;
import io.oea.core.diagram.DiagramShapeStore.StoredShape;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The comment threads of a diagram (change us-165-diagram-notes-and-threads D3 to D6): opening, replying, editing and
 * deleting the own comments, resolving and reopening, the mentions, the notifications, the audit, the detachment of the threads
 * of removed shapes and edges, and the {@code thread} messages to the session. Threads are no part of the content, versions or
 * operation log of the diagram. Writes take the row lock of the diagram, without the sequencer.
 */
@Service
public class CommentThreads {

	/** The most comments of a thread (deleted ones counted) and threads of a diagram. */
	public static final int MAX_COMMENTS = 200;

	public static final int MAX_THREADS = 500;

	/** The most mentions of a comment, the most mentionable persons of a search and the longest name part. */
	public static final int MAX_MENTIONS = 20;

	public static final int MAX_NAME_PART = 100;

	/** The longest text of a comment, in code points. */
	public static final int MAX_TEXT = 4000;

	private static final String READ = "entity:read";

	private static final BigDecimal MAX_COORDINATE = new BigDecimal("100000");

	private static final JsonMapper MAPPER = DiagramOperations.MAPPER;

	/** A person with the name shown. */
	public record Person(long id, String name) {
	}

	/** Where a thread sits. */
	public record Anchor(String kind, UUID targetId, BigDecimal x, BigDecimal y) {
	}

	/** A thread without its comments. */
	public record Summary(UUID id, Anchor anchor, boolean detached, String status, Person resolvedBy, Instant resolvedAt,
			Person author, Instant firstCommentAt, int commentCount, Instant createdAt, Instant updatedAt) {
	}

	/** A comment; a deleted one has no text and no mentions. */
	public record Comment(UUID id, Person author, String text, List<Person> mentions, Instant createdAt, Instant editedAt,
			boolean deleted) {
	}

	/** A thread with its comments in order of creation. */
	public record Thread(Summary summary, List<Comment> comments) {
	}

	/** The reasons of a 422 of the thread operations. */
	public enum Reason {

		ANCHOR_NOT_FOUND("anchor-not-found", "Anchor not found"),
		MENTION_NOT_ALLOWED("mention-not-allowed", "Mention not allowed"),
		LIMIT_REACHED("limit-reached", "Limit reached");

		private final String type;

		private final String title;

		Reason(String type, String title) {
			this.type = type;
			this.title = title;
		}

		public String type() {
			return this.type;
		}

		public String title() {
			return this.title;
		}

	}

	/** A request that is valid but refused (422); {@code persons} names the persons of a refused mention. */
	public static final class ThreadRejectedException extends RuntimeException {

		private static final long serialVersionUID = 1L;

		private final Reason reason;

		private final transient List<Person> persons;

		ThreadRejectedException(Reason reason, String message, List<Person> persons) {
			super(message);
			this.reason = reason;
			this.persons = List.copyOf(persons);
		}

		public Reason reason() {
			return this.reason;
		}

		public List<Person> persons() {
			return this.persons;
		}

	}

	/** The thread has the status already (409). */
	public static final class InvalidStatusTransitionException extends ConflictException {

		private static final long serialVersionUID = 1L;

		InvalidStatusTransitionException(String status) {
			super("The thread is " + status + " already.");
		}

		@Override
		public String type() {
			return "invalid-status-transition";
		}

		@Override
		public String title() {
			return "Invalid status transition";
		}

	}

	private final Diagrams diagrams;

	private final CommentThreadStore store;

	private final DiagramShapeStore shapes;

	private final DiagramEdgeStore edges;

	private final PermissionHolderStore holders;

	private final Notifications notifications;

	private final AuditWriter audit;

	private final PresenceRegistry registry;

	private final Clock clock;

	public CommentThreads(Diagrams diagrams, CommentThreadStore store, DiagramShapeStore shapes, DiagramEdgeStore edges,
			PermissionHolderStore holders, Notifications notifications, AuditWriter audit, PresenceRegistry registry,
			Clock clock) {
		this.diagrams = diagrams;
		this.store = store;
		this.shapes = shapes;
		this.edges = edges;
		this.holders = holders;
		this.notifications = notifications;
		this.audit = audit;
		this.registry = registry;
		this.clock = clock;
	}

	// ---- reading ----------------------------------------------------------------------------------------------------------

	/** The summaries of the threads of the diagram, {@code openOnly} for {@code status=open}. */
	@Transactional(readOnly = true)
	public List<Summary> list(OeaPrincipal principal, UUID diagramId, boolean openOnly) {
		requirePerson(principal);
		this.diagrams.get(diagramId);
		Layout layout = layout(diagramId);
		return this.store.threads(diagramId, openOnly).stream().map((row) -> summary(row, layout)).toList();
	}

	@Transactional(readOnly = true)
	public Thread get(OeaPrincipal principal, UUID diagramId, UUID threadId) {
		requirePerson(principal);
		this.diagrams.get(diagramId);
		ThreadRow row = this.store.thread(diagramId, threadId).orElseThrow(() -> new NoSuchElementException("thread"));
		return new Thread(summary(row, layout(diagramId)), this.store.comments(threadId).stream().map(CommentThreads::comment).toList());
	}

	/** The persons who may be mentioned: at most 20 who may read the diagram, by a name part of 1 to 100 characters. */
	@Transactional(readOnly = true)
	public List<Person> mentionable(OeaPrincipal principal, UUID diagramId, String namePart) {
		requirePerson(principal);
		this.diagrams.get(diagramId);
		if (namePart == null || namePart.isEmpty() || namePart.codePointCount(0, namePart.length()) > MAX_NAME_PART) {
			throw new InvalidRequestFieldException("q", "The name part has 1 to 100 characters.");
		}
		return this.holders.search(READ, namePart, MAX_MENTIONS, this.clock.instant())
			.stream()
			.map((holder) -> new Person(holder.id(), holder.name()))
			.toList();
	}

	// ---- writing ----------------------------------------------------------------------------------------------------------

	/** Opens a thread with its first comment. */
	@Transactional
	public Thread create(OeaPrincipal principal, UUID diagramId, String kind, UUID targetId, BigDecimal x, BigDecimal y,
			String text, List<Long> mentions) {
		requirePerson(principal);
		Diagrams.Diagram diagram = this.diagrams.lockCurrent(diagramId);
		validateAnchor(kind, targetId, x, y);
		validateText(text);
		Set<Long> mentioned = validateMentions(mentions);
		Layout layout = layout(diagramId);
		if (!"position".equals(kind) && !layout.shown(kind, targetId)) {
			throw new ThreadRejectedException(Reason.ANCHOR_NOT_FOUND, "The " + kind + " is not shown in the diagram.", List.of());
		}
		checkMentions(mentioned);
		if (this.store.countThreads(diagramId) >= MAX_THREADS) {
			throw new ThreadRejectedException(Reason.LIMIT_REACHED, "A diagram has at most 500 threads.", List.of());
		}
		Instant now = this.clock.instant();
		UUID threadId = UUID.randomUUID();
		UUID commentId = UUID.randomUUID();
		this.store.insertThread(new CommentThreadStore.NewThread(threadId, diagramId, kind, targetId, x, y,
				principal.personId(), now));
		this.store.insertComment(commentId, threadId, principal.personId(), text, now, mentioned);
		audit(principal, "comment-thread.created", diagramId, threadId, null);
		audit(principal, "comment.added", diagramId, threadId, commentId);
		notifyAbout(principal, diagram, threadId, mentioned, List.of(), "comment-replied");
		Thread thread = get(diagramId, threadId);
		broadcastLater(diagramId, thread.summary(), thread.comments().get(0));
		return thread;
	}

	/** Adds a comment; a reply to a resolved thread reopens it. */
	@Transactional
	public Comment addComment(OeaPrincipal principal, UUID diagramId, UUID threadId, String text, List<Long> mentions) {
		requirePerson(principal);
		Diagrams.Diagram diagram = this.diagrams.lockCurrent(diagramId);
		ThreadRow thread = this.store.thread(diagramId, threadId).orElseThrow(() -> new NoSuchElementException("thread"));
		validateText(text);
		Set<Long> mentioned = validateMentions(mentions);
		checkMentions(mentioned);
		if (this.store.countComments(threadId) >= MAX_COMMENTS) {
			throw new ThreadRejectedException(Reason.LIMIT_REACHED, "A thread has at most 200 comments.", List.of());
		}
		Instant now = this.clock.instant();
		List<Long> authors = this.store.authors(threadId);
		UUID commentId = UUID.randomUUID();
		this.store.insertComment(commentId, threadId, principal.personId(), text, now, mentioned);
		audit(principal, "comment.added", diagramId, threadId, commentId);
		if ("resolved".equals(thread.status())) {
			this.store.setStatus(threadId, "open", null, now);
			audit(principal, "comment-thread.reopened", diagramId, threadId, null);
		}
		else {
			this.store.touch(threadId, now);
		}
		notifyAbout(principal, diagram, threadId, mentioned, authors, "comment-replied");
		Thread read = get(diagramId, threadId);
		Comment comment = read.comments().stream().filter((c) -> c.id().equals(commentId)).findFirst().orElseThrow();
		broadcastLater(diagramId, read.summary(), comment);
		return comment;
	}

	/** Replaces the text and the mentions of the own comment. */
	@Transactional
	public Comment editComment(OeaPrincipal principal, UUID diagramId, UUID threadId, UUID commentId, String text,
			List<Long> mentions) {
		requirePerson(principal);
		this.diagrams.lockCurrent(diagramId);
		this.store.thread(diagramId, threadId).orElseThrow(() -> new NoSuchElementException("thread"));
		CommentRow existing = ownComment(principal, threadId, commentId);
		validateText(text);
		Set<Long> mentioned = validateMentions(mentions);
		checkMentions(mentioned);
		Instant now = this.clock.instant();
		this.store.editComment(existing.id(), text, now, mentioned);
		this.store.touch(threadId, now);
		audit(principal, "comment.edited", diagramId, threadId, commentId);
		Thread read = get(diagramId, threadId);
		Comment comment = read.comments().stream().filter((c) -> c.id().equals(commentId)).findFirst().orElseThrow();
		broadcastLater(diagramId, read.summary(), comment);
		return comment;
	}

	/** Deletes the text and the mentions of the own comment; the placeholder stays. */
	@Transactional
	public void deleteComment(OeaPrincipal principal, UUID diagramId, UUID threadId, UUID commentId) {
		requirePerson(principal);
		this.diagrams.lockCurrent(diagramId);
		this.store.thread(diagramId, threadId).orElseThrow(() -> new NoSuchElementException("thread"));
		ownComment(principal, threadId, commentId);
		Instant now = this.clock.instant();
		this.store.deleteComment(commentId, now);
		this.store.touch(threadId, now);
		audit(principal, "comment.deleted", diagramId, threadId, commentId);
		Thread read = get(diagramId, threadId);
		Comment comment = read.comments().stream().filter((c) -> c.id().equals(commentId)).findFirst().orElseThrow();
		broadcastLater(diagramId, read.summary(), comment);
	}

	/** Resolves or reopens a thread. */
	@Transactional
	public Summary setStatus(OeaPrincipal principal, UUID diagramId, UUID threadId, String status) {
		requirePerson(principal);
		Diagrams.Diagram diagram = this.diagrams.lockCurrent(diagramId);
		ThreadRow thread = this.store.thread(diagramId, threadId).orElseThrow(() -> new NoSuchElementException("thread"));
		if (thread.status().equals(status)) {
			throw new InvalidStatusTransitionException(status);
		}
		Instant now = this.clock.instant();
		boolean resolve = "resolved".equals(status);
		this.store.setStatus(threadId, status, resolve ? principal.personId() : null, now);
		audit(principal, resolve ? "comment-thread.resolved" : "comment-thread.reopened", diagramId, threadId, null);
		notifyAbout(principal, diagram, threadId, Set.of(), this.store.authors(threadId),
				resolve ? "thread-resolved" : "thread-reopened");
		Summary summary = get(diagramId, threadId).summary();
		broadcastLater(diagramId, summary, null);
		return summary;
	}

	// ---- detachment (D5) ----------------------------------------------------------------------------------------------------

	/**
	 * Sets the last position of the threads of the shapes and edges a write removed from the diagram, inside its transaction: the
	 * top-right corner of a shape, the midpoint between the centers of the end shapes of an edge (taken from the shapes before the
	 * write). A shape or edge that was hidden stays; a stored one that the write does not keep is removed.
	 *
	 * @return the IDs of the threads that moved
	 */
	@Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
	public List<UUID> detach(UUID diagramId, List<StoredShape> storedShapes, List<StoredEdge> storedEdges, Set<UUID> keptShapes,
			Set<UUID> keptEdges) {
		Map<UUID, StoredShape> shapeById = new HashMap<>();
		storedShapes.forEach((shape) -> shapeById.put(shape.id(), shape));
		Map<UUID, StoredEdge> edgeById = new HashMap<>();
		storedEdges.forEach((edge) -> edgeById.put(edge.id(), edge));
		Set<UUID> removed = new LinkedHashSet<>();
		storedShapes.stream().filter((shape) -> !shape.hidden() && !keptShapes.contains(shape.id())).forEach((s) -> removed.add(s.id()));
		storedEdges.stream().filter((edge) -> !edge.hidden() && !keptEdges.contains(edge.id())).forEach((e) -> removed.add(e.id()));
		if (removed.isEmpty()) {
			return List.of();
		}
		Instant now = this.clock.instant();
		List<UUID> moved = new ArrayList<>();
		for (ThreadRow thread : this.store.anchoredTo(diagramId, removed)) {
			BigDecimal[] place = "shape".equals(thread.anchorKind()) ? corner(shapeById.get(thread.anchorTarget()))
					: midpoint(edgeById.get(thread.anchorTarget()), shapeById);
			if (place != null) {
				this.store.setPosition(thread.id(), place[0], place[1], now);
				moved.add(thread.id());
			}
		}
		return moved;
	}

	/** Sends the {@code thread} messages of threads that moved, after the commit of the write that moved them. */
	public void publishMoved(UUID diagramId, List<UUID> threadIds) {
		for (UUID threadId : threadIds) {
			try {
				Summary summary = summaryOf(diagramId, threadId);
				String message = threadMessage(summary, null);
				this.registry.broadcast(diagramId, (connection) -> message);
			}
			catch (NoSuchElementException ex) {
				// the thread or the diagram is gone meanwhile
			}
		}
	}

	@Transactional(readOnly = true)
	Summary summaryOf(UUID diagramId, UUID threadId) {
		ThreadRow row = this.store.thread(diagramId, threadId).orElseThrow(() -> new NoSuchElementException("thread"));
		return summary(row, layout(diagramId));
	}

	// ---- helpers ----------------------------------------------------------------------------------------------------------

	private static void requirePerson(OeaPrincipal principal) {
		if (principal.type() != OeaPrincipal.Type.PERSON || principal.personId() == null) {
			throw new PermissionDeniedException();
		}
	}

	private CommentRow ownComment(OeaPrincipal principal, UUID threadId, UUID commentId) {
		CommentRow comment = this.store.comment(threadId, commentId).orElseThrow(() -> new NoSuchElementException("comment"));
		if (comment.deletedAt() != null) {
			throw new NoSuchElementException("comment");
		}
		if (comment.authorId() != principal.personId()) {
			throw new PermissionDeniedException();
		}
		return comment;
	}

	private static void validateText(String text) {
		if (text == null || text.isBlank() || text.codePointCount(0, text.length()) > MAX_TEXT) {
			throw new InvalidRequestFieldException("text", "The text has 1 to 4000 characters and is not only white space.");
		}
	}

	private static Set<Long> validateMentions(List<Long> mentions) {
		if (mentions == null) {
			return new LinkedHashSet<>();
		}
		Set<Long> unique = new LinkedHashSet<>(mentions);
		if (mentions.size() > MAX_MENTIONS || unique.size() != mentions.size()) {
			throw new InvalidRequestFieldException("mentions", "A comment mentions at most 20 persons, each once.");
		}
		return unique;
	}

	private static void validateAnchor(String kind, UUID targetId, BigDecimal x, BigDecimal y) {
		boolean position = "position".equals(kind);
		if (!position && !"shape".equals(kind) && !"edge".equals(kind) || position == (targetId != null) || x == null || y == null
				|| !coordinate(x) || !coordinate(y)) {
			throw new InvalidRequestFieldException("anchor", "The anchor is a shape, an edge or a position within 100,000 pt.");
		}
	}

	private static boolean coordinate(BigDecimal value) {
		return value.abs().compareTo(MAX_COORDINATE) <= 0 && value.stripTrailingZeros().scale() <= 2;
	}

	/** Refuses the mention of a person who is inactive or may not read the diagram, naming them. */
	private void checkMentions(Set<Long> mentioned) {
		if (mentioned.isEmpty()) {
			return;
		}
		Set<Long> allowed = new LinkedHashSet<>();
		this.holders.holders(READ, mentioned, this.clock.instant()).forEach((holder) -> allowed.add(holder.id()));
		List<Long> refused = mentioned.stream().filter((id) -> !allowed.contains(id)).toList();
		if (!refused.isEmpty()) {
			Map<Long, String> names = this.holders.names(refused);
			throw new ThreadRejectedException(Reason.MENTION_NOT_ALLOWED, "A mentioned person may not read the diagram.",
					refused.stream().map((id) -> new Person(id, names.getOrDefault(id, "Person " + id))).toList());
		}
	}

	private Thread get(UUID diagramId, UUID threadId) {
		ThreadRow row = this.store.thread(diagramId, threadId).orElseThrow();
		return new Thread(summary(row, layout(diagramId)), this.store.comments(threadId).stream().map(CommentThreads::comment).toList());
	}

	private void audit(OeaPrincipal principal, String event, UUID diagramId, UUID threadId, UUID commentId) {
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("diagramId", diagramId.toString());
		details.put("threadId", threadId.toString());
		if (commentId != null) {
			details.put("commentId", commentId.toString());
		}
		this.audit.append(new AuditEvent(event, AuditEvent.Category.CHANGE, AuditEvent.Severity.INFO, AuditEvent.Outcome.SUCCESS,
				AuditEvent.Source.API, Sessions.actor(principal), "diagram", diagramId.toString(), details));
	}

	/**
	 * Notifies, inside the transaction of the action: the mentioned persons with {@code comment-mentioned}, every other author
	 * with {@code kind}; never the actor and never a person who may no longer read the diagram, each person once.
	 */
	private void notifyAbout(OeaPrincipal principal, Diagrams.Diagram diagram, UUID threadId, Set<Long> mentioned,
			List<Long> authors, String kind) {
		Set<Long> mentions = new LinkedHashSet<>(mentioned);
		Set<Long> others = new LinkedHashSet<>(authors);
		mentions.remove(principal.personId());
		others.remove(principal.personId());
		others.removeAll(mentions);
		Set<Long> candidates = new LinkedHashSet<>(mentions);
		candidates.addAll(others);
		if (candidates.isEmpty()) {
			return;
		}
		Set<Long> readers = new LinkedHashSet<>();
		this.holders.holders(READ, candidates, this.clock.instant()).forEach((holder) -> readers.add(holder.id()));
		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("actor", principal.displayName());
		payload.put("diagram", diagram.name());
		payload.put("diagramId", diagram.id().toString());
		payload.put("threadId", threadId.toString());
		this.notifications.send(mentions.stream().filter(readers::contains).toList(), "comment-mentioned", null, payload);
		this.notifications.send(others.stream().filter(readers::contains).toList(), kind, null, payload);
	}

	// ---- positions ----------------------------------------------------------------------------------------------------------

	/** The shapes and edges of the diagram as stored, the hidden ones included. */
	private record Layout(Map<UUID, StoredShape> shapes, Map<UUID, StoredEdge> edges) {

		boolean shown(String kind, UUID target) {
			if ("shape".equals(kind)) {
				StoredShape shape = this.shapes.get(target);
				return shape != null && !shape.hidden();
			}
			StoredEdge edge = this.edges.get(target);
			return edge != null && !edge.hidden();
		}

	}

	private Layout layout(UUID diagramId) {
		Map<UUID, StoredShape> shapeById = new HashMap<>();
		this.shapes.stored(diagramId).forEach((shape) -> shapeById.put(shape.id(), shape));
		Map<UUID, StoredEdge> edgeById = new HashMap<>();
		this.edges.stored(diagramId).forEach((edge) -> edgeById.put(edge.id(), edge));
		return new Layout(shapeById, edgeById);
	}

	private static BigDecimal[] corner(StoredShape shape) {
		return (shape == null) ? null : new BigDecimal[] { shape.x().add(shape.width()), shape.y() };
	}

	private static BigDecimal[] midpoint(StoredEdge edge, Map<UUID, StoredShape> shapes) {
		if (edge == null) {
			return null;
		}
		StoredShape source = shapes.get(edge.sourceShapeId());
		StoredShape target = shapes.get(edge.targetShapeId());
		if (source == null || target == null) {
			return null;
		}
		BigDecimal two = BigDecimal.valueOf(2);
		BigDecimal x = center(source.x(), source.width()).add(center(target.x(), target.width())).divide(two, 2, RoundingMode.HALF_UP);
		BigDecimal y = center(source.y(), source.height()).add(center(target.y(), target.height())).divide(two, 2, RoundingMode.HALF_UP);
		return new BigDecimal[] { x, y };
	}

	private static BigDecimal center(BigDecimal start, BigDecimal size) {
		return start.add(size.divide(BigDecimal.valueOf(2), 4, RoundingMode.HALF_UP));
	}

	private Summary summary(ThreadRow row, Layout layout) {
		boolean detached = false;
		BigDecimal x = row.x();
		BigDecimal y = row.y();
		if (!"position".equals(row.anchorKind())) {
			boolean shape = "shape".equals(row.anchorKind());
			detached = !layout.shown(row.anchorKind(), row.anchorTarget());
			boolean stored = shape ? layout.shapes().containsKey(row.anchorTarget()) : layout.edges().containsKey(row.anchorTarget());
			if (detached && stored) {
				BigDecimal[] place = shape ? corner(layout.shapes().get(row.anchorTarget()))
						: midpoint(layout.edges().get(row.anchorTarget()), layout.shapes());
				if (place != null) {
					x = place[0];
					y = place[1];
				}
			}
		}
		return new Summary(row.id(), new Anchor(row.anchorKind(), row.anchorTarget(), x, y), detached, row.status(),
				(row.resolvedBy() == null) ? null : new Person(row.resolvedBy(), row.resolvedByName()), row.resolvedAt(),
				new Person(row.firstAuthorId(), row.firstAuthorName()), row.firstCommentAt(), row.commentCount(), row.createdAt(),
				row.updatedAt());
	}

	private static Comment comment(CommentRow row) {
		return new Comment(row.id(), new Person(row.authorId(), row.authorName()), row.text(),
				row.mentions().stream().map((m) -> new Person(m.personId(), m.name())).toList(), row.createdAt(), row.editedAt(),
				row.deletedAt() != null);
	}

	// ---- the thread message (D3) ----------------------------------------------------------------------------------------------

	/** Sends the message to every connection of the diagram after the commit; a rolled-back request sends nothing. */
	private void broadcastLater(UUID diagramId, Summary summary, Comment comment) {
		String message = threadMessage(summary, comment);
		TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
			@Override
			public void afterCommit() {
				CommentThreads.this.registry.broadcast(diagramId, (connection) -> message);
			}
		});
	}

	static String threadMessage(Summary summary, Comment comment) {
		ObjectNode node = MAPPER.createObjectNode();
		node.put("type", "thread");
		ObjectNode thread = node.putObject("thread");
		thread.put("id", summary.id().toString());
		ObjectNode anchor = thread.putObject("anchor");
		anchor.put("kind", summary.anchor().kind());
		if (summary.anchor().targetId() != null) {
			anchor.put("targetId", summary.anchor().targetId().toString());
		}
		anchor.put("x", summary.anchor().x()).put("y", summary.anchor().y());
		thread.put("detached", summary.detached()).put("status", summary.status());
		person(thread, "resolvedBy", summary.resolvedBy());
		thread.put("resolvedAt", (summary.resolvedAt() == null) ? null : summary.resolvedAt().toString());
		person(thread, "author", summary.author());
		thread.put("firstCommentAt", summary.firstCommentAt().toString());
		thread.put("commentCount", summary.commentCount());
		thread.put("createdAt", summary.createdAt().toString()).put("updatedAt", summary.updatedAt().toString());
		if (comment == null) {
			node.putNull("comment");
		}
		else {
			ObjectNode json = node.putObject("comment");
			json.put("id", comment.id().toString());
			person(json, "author", comment.author());
			json.put("text", comment.text());
			var mentions = json.putArray("mentions");
			comment.mentions().forEach((person) -> mentions.addObject().put("id", person.id()).put("displayName", person.name()));
			json.put("createdAt", comment.createdAt().toString());
			json.put("editedAt", (comment.editedAt() == null) ? null : comment.editedAt().toString());
			json.put("deleted", comment.deleted());
		}
		return MAPPER.writeValueAsString(node);
	}

	private static void person(ObjectNode parent, String name, Person person) {
		if (person == null) {
			parent.putNull(name);
		}
		else {
			parent.putObject(name).put("id", person.id()).put("name", person.name());
		}
	}

}
