package io.oea.app.documentation.collaboration;

import io.oea.app.diagram.collaboration.CollaborationProperties;
import io.oea.app.diagram.collaboration.CollaborationVersionWindows;
import io.oea.app.documentation.ChapterStructureChanged;
import io.oea.app.documentation.DocumentationChanged;
import io.oea.app.documentation.DocumentVersions;
import io.oea.app.documentation.EntityDocumentationException;
import io.oea.app.documentation.SharedChapters;
import io.oea.app.documentation.SharedChapters.Head;
import io.oea.app.documentation.SharedChapters.Ref;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.shared.CollaborationColours;
import io.oea.app.shared.ConnectionBudget;
import io.oea.app.shared.Participant;
import io.oea.core.documentation.DocumentTextStore;
import io.oea.core.documentation.DocumentTextStore.Kind;
import io.oea.core.documentation.DocumentTextStore.State;
import io.oea.core.documentation.DocumentVersionStore;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The sessions of the chapters of documents (US-178, design D1 to D8 of us-178-document-co-editing). The shared text of
 * a chapter is a sequence of Yjs updates the server stores under gap-free numbers of an epoch and relays; it never
 * reads them. What the writers see as text reaches the chapter only through {@code text} messages, which are saved as
 * the open version of the sender. A write from elsewhere (the chapter has a version the state did not save) is merged
 * into the shared text by one asked writer, so no text is overwritten. All work on a chapter runs under the lock of its
 * room, and every change of the state is stored before it is acknowledged.
 */
@Component
public class DocumentSessions {

	private static final Logger LOG = LoggerFactory.getLogger(DocumentSessions.class);

	/** How long a writer has to answer a request before another one is asked. */
	static final Duration ASK = Duration.ofSeconds(5);

	/** Updates beyond this count, or bytes beyond {@link #COMPACT_BYTES}, ask a writer for a snapshot. */
	static final int COMPACT_UPDATES = 500;

	static final long COMPACT_BYTES = 1024 * 1024;

	/** Readers get the saved text at most this often. */
	static final Duration READER_INTERVAL = Duration.ofSeconds(2);

	/** The live views hear of the saves of a chapter at most this often (D6). */
	static final Duration HINT_INTERVAL = Duration.ofSeconds(5);

	private static final UUID NONE = new UUID(0, 0);

	/** The transient part of a chapter with writers: who was asked for what. */
	static final class Room {

		final Kind kind;

		final Ref ref;

		final UUID chapterId;

		final ReentrantLock lock = new ReentrantLock();

		final Set<DocumentConnection> conns = ConcurrentHashMap.newKeySet();

		DocumentConnection seedAsk;

		Instant seedAskAt = Instant.MIN;

		DocumentConnection textAsk;

		Instant textAskAt = Instant.MIN;

		DocumentConnection mergeAsk;

		Instant mergeAskAt = Instant.MIN;

		DocumentConnection compaction;

		Instant compactionAt = Instant.MIN;

		Instant uncoveredSince;

		DocumentConnection lastAuthor;

		boolean dropped;

		boolean seedTooLarge;

		boolean mergeTooLarge;

		long tooLongFor = -1;

		final Map<DocumentConnection, Instant> mergeRefused = new HashMap<>();

		Instant readerSentAt = Instant.MIN;

		Instant hintAt = Instant.MIN;

		String readerPending;

		Room(Kind kind, Ref ref, UUID chapterId) {
			this.kind = kind;
			this.ref = ref;
			this.chapterId = chapterId;
		}

		List<DocumentConnection> writers() {
			List<DocumentConnection> writers = new ArrayList<>();
			for (DocumentConnection conn : this.conns) {
				if (Boolean.TRUE.equals(conn.seats().get(this.chapterId))) {
					writers.add(conn);
				}
			}
			return writers;
		}

	}

	/** The outcome of a join. */
	public enum JoinResult {

		JOINED, DOCUMENT_FULL, INSTANCE_FULL

	}

	private final DocumentTextStore store;

	private final DocumentVersionStore versionStore;

	private final DocumentVersions versions;

	private final Map<Kind, SharedChapters> chapters = new EnumMap<>(Kind.class);

	private final CollaborationVersionWindows windows;

	private final CollaborationProperties properties;

	private final ConnectionBudget budget;

	private final TransactionTemplate tx;

	private final Clock clock;

	private final ApplicationEventPublisher events;

	private final Map<UUID, Room> rooms = new ConcurrentHashMap<>();

	private final Map<Ref, Set<DocumentConnection>> documents = new HashMap<>();

	public DocumentSessions(DocumentTextStore store, DocumentVersionStore versionStore, DocumentVersions versions,
			List<SharedChapters> chapters,
			CollaborationVersionWindows windows, CollaborationProperties properties, ConnectionBudget budget,
			TransactionTemplate tx, Clock clock, ApplicationEventPublisher events) {
		this.store = store;
		this.versionStore = versionStore;
		this.versions = versions;
		chapters.forEach((one) -> this.chapters.put(one.kind(), one));
		this.windows = windows;
		this.properties = properties;
		this.budget = budget;
		this.tx = tx;
		this.clock = clock;
		this.events = events;
	}

	/** Whether the document exists (the handshake answers 404 otherwise). */
	public boolean exists(Ref ref) {
		return chapters(ref).exists(ref);
	}

	// ------------------------------------------------------------------ connections

	/** Registers the connection; a refused one is not registered. */
	public JoinResult join(DocumentConnectionFactory factory, Ref ref, OeaPrincipal principal) {
		synchronized (this.documents) {
			Set<DocumentConnection> present = this.documents.getOrDefault(ref, Set.of());
			if (present.size() >= this.properties.maxParticipantsPerDiagram()) {
				return JoinResult.DOCUMENT_FULL;
			}
			if (!this.budget.acquire(this.properties.maxConnections())) {
				return JoinResult.INSTANCE_FULL;
			}
			DocumentConnection conn;
			try {
				Object identity = (principal.personId() != null) ? principal.personId() : principal.systemAdminAccountId();
				conn = factory.create(colourFor(present, identity, principal.personId()));
			}
			catch (RuntimeException ex) {
				// a connection that could not be created gives its place back
				this.budget.release();
				throw ex;
			}
			List<ObjectNode> others = new ArrayList<>();
			for (DocumentConnection other : present) {
				others.add(DocumentMessages.participant(other.participant(), other.canWrite(), firstChapter(other)));
			}
			this.documents.computeIfAbsent(ref, (key) -> ConcurrentHashMap.newKeySet()).add(conn);
			send(conn, DocumentMessages.welcome(conn.participant().participantId(), others));
			String joined = DocumentMessages.joined(DocumentMessages.participant(conn.participant(), conn.canWrite(), null));
			present.stream().filter((other) -> other != conn).forEach((other) -> send(other, joined));
			return JoinResult.JOINED;
		}
	}

	/** Creates the connection with the colour chosen under the lock of the join. */
	@FunctionalInterface
	public interface DocumentConnectionFactory {

		DocumentConnection create(int colour);

	}

	private static UUID firstChapter(DocumentConnection conn) {
		return conn.seats().keySet().stream().findFirst().orElse(null);
	}

	private static int colourFor(Set<DocumentConnection> present, Object identity, Long personId) {
		List<Integer> held = new ArrayList<>();
		for (DocumentConnection other : present) {
			if (other.identity().equals(identity)) {
				return other.participant().colour();
			}
			held.add(other.participant().colour());
		}
		return CollaborationColours.assign(CollaborationColours.preferred(personId), held);
	}

	/** Removes the connection: it leaves its chapters and the others hear of it; false if it was not registered. */
	public boolean leave(DocumentConnection conn) {
		Set<DocumentConnection> others;
		synchronized (this.documents) {
			Set<DocumentConnection> present = this.documents.get(conn.ref());
			if (present == null || !present.remove(conn)) {
				return false;
			}
			if (present.isEmpty()) {
				this.documents.remove(conn.ref());
			}
			this.budget.release();
			others = Set.copyOf(present);
		}
		for (UUID chapter : List.copyOf(conn.seats().keySet())) {
			leaveChapter(conn, chapter);
		}
		String left = DocumentMessages.left(conn.participant().participantId());
		others.forEach((other) -> send(other, left));
		return true;
	}

	/** Removes the connection at once, so the others see it leave, and closes it. */
	public void close(DocumentConnection conn, CloseStatus status) {
		leave(conn);
		try {
			conn.raw().close(status);
		}
		catch (IOException | RuntimeException ex) {
			LOG.debug("Closing a document connection failed: {}", ex.toString());
		}
	}

	List<DocumentConnection> connections() {
		synchronized (this.documents) {
			List<DocumentConnection> all = new ArrayList<>();
			this.documents.values().forEach(all::addAll);
			return all;
		}
	}

	private List<DocumentConnection> peers(Ref ref) {
		synchronized (this.documents) {
			return List.copyOf(this.documents.getOrDefault(ref, Set.of()));
		}
	}

	// ------------------------------------------------------------------ messages

	/** Handles a validated message of the connection. */
	public void handle(DocumentConnection conn, DocumentMessages.In in) {
		conn.active();
		try {
			switch (in.type()) {
				case "enter" -> enter(conn, in);
				case "leave" -> leaveChapter(conn, in.chapter());
				case "update" -> update(conn, in);
				case "seed" -> seed(conn, in);
				case "merge" -> merge(conn, in);
				case "text" -> text(conn, in);
				case "snapshot" -> snapshot(conn, in);
				case "rename" -> rename(conn, in);
				case "cursor", "pointer" -> relayPresence(conn, in);
				default -> {
				}
			}
		}
		catch (RuntimeException ex) {
			LOG.warn("A message of a document session failed: {}", ex.toString());
			reject(conn, in.chapter(), null, 0, 0, "invalid");
		}
	}

	private Room room(UUID chapter, Kind kind, Ref ref) {
		return this.rooms.computeIfAbsent(chapter, (key) -> new Room(kind, ref, chapter));
	}

	private SharedChapters chapters(Ref ref) {
		return this.chapters.get(ref.kind());
	}

	private void enter(DocumentConnection conn, DocumentMessages.In in) {
		UUID chapter = in.chapter();
		Ref ref = conn.ref();
		if (conn.seats().size() >= 100 && !conn.seats().containsKey(chapter)) {
			reject(conn, chapter, null, 0, 0, "invalid");
			return;
		}
		Optional<Head> head = chapters(ref).head(ref, chapter);
		if (head.isEmpty()) {
			closed(conn, chapter, "deleted", null);
			return;
		}
		if (in.number("schema") != DocumentMessages.SCHEMA) {
			reject(conn, chapter, null, 0, 0, "refused");
			return;
		}
		boolean write = in.body().get("write").asBoolean();
		Room room;
		while (true) {
			room = room(chapter, ref.kind(), ref);
			room.lock.lock();
			if (!room.dropped) {
				break;
			}
			room.lock.unlock();
			this.rooms.remove(chapter, room);
		}
		try {
			boolean writer = write && conn.canWrite() && head.get().writable();
			boolean was = conn.seats().containsKey(chapter);
			conn.seats().put(chapter, writer);
			room.conns.add(conn);
			if (!was) {
				String placed = DocumentMessages.placed(conn.participant().participantId(), chapter);
				peers(ref).stream().filter((other) -> other != conn).forEach((other) -> send(other, placed));
			}
			if (!writer) {
				ObjectNode state = DocumentMessages.node("state");
				Optional<State> existing = this.store.find(ref.kind(), chapter);
				state.put("chapter", chapter.toString());
				state.put("epoch", existing.map((value) -> value.epoch().toString()).orElse(NONE.toString()));
				state.put("schema", DocumentMessages.SCHEMA);
				state.put("seq", 0);
				state.put("snapshotSeq", 0);
				state.putNull("snapshot");
				state.putArray("updates");
				state.put("writer", false);
				state.put("savedSeq", 0);
				state.put("savedVersion", head.get().version());
				send(conn, DocumentMessages.text(state));
				if (write && !head.get().writable()) {
					closed(conn, chapter, head.get().closedReason(), null);
				}
				return;
			}
			if (room.seedTooLarge) {
				reject(conn, chapter, null, 0, 0, "too-large");
				return;
			}
			State state = this.tx.execute((status) -> this.store.find(ref.kind(), chapter)
				.orElseGet(() -> this.store.create(ref.kind(), chapter, head.get().version(), head.get().content())));
			Instant now = this.clock.instant();
			if (state.savedSeq() < state.seq() && room.uncoveredSince == null) {
				// text nobody saved (a restart, or the writers left): it is asked for at once (D5)
				room.uncoveredSince = now.minus(ASK);
			}
			else if (room.uncoveredSince != null) {
				room.uncoveredSince = earlier(room.uncoveredSince, now.minusSeconds(4));
			}
			sendState(conn, state, in);
			if (state.seq() == 0) {
				askSeed(room, conn);
			}
			else {
				checkMerge(room, head.get());
			}
		}
		finally {
			room.lock.unlock();
		}
	}

	private static Instant earlier(Instant first, Instant second) {
		return first.isBefore(second) ? first : second;
	}

	private void sendState(DocumentConnection conn, State state, DocumentMessages.In in) {
		UUID epoch = in.has("epoch") ? UUID.fromString(in.string("epoch")) : null;
		boolean known = state.epoch().equals(epoch) && in.has("seq") && in.number("seq") <= state.seq();
		long from = known ? in.number("seq") : 0;
		boolean useSnapshot = state.snapshot() != null && from < state.snapshotSeq();
		ObjectNode node = DocumentMessages.node("state");
		node.put("chapter", in.chapter().toString());
		node.put("epoch", state.epoch().toString());
		node.put("schema", DocumentMessages.SCHEMA);
		node.put("seq", state.seq());
		node.put("snapshotSeq", useSnapshot ? state.snapshotSeq() : 0);
		if (useSnapshot) {
			node.put("snapshot", DocumentMessages.b64(state.snapshot()));
		}
		else {
			node.putNull("snapshot");
		}
		ArrayNode updates = node.putArray("updates");
		for (DocumentTextStore.Update update : this.store.after(state.id(), Math.max(from, state.snapshotSeq()))) {
			ObjectNode entry = updates.addObject();
			entry.put("seq", update.seq());
			entry.put("client", update.client());
			entry.put("counter", update.counter());
			entry.put("data", DocumentMessages.b64(update.data()));
		}
		node.put("writer", true);
		node.put("savedSeq", state.savedSeq());
		node.put("savedVersion", state.savedVersion());
		send(conn, DocumentMessages.text(node));
	}

	private void askSeed(Room room, DocumentConnection candidate) {
		Optional<State> state = this.store.find(room.kind, room.chapterId);
		if (state.isEmpty() || state.get().seq() != 0 || room.seedTooLarge) {
			return;
		}
		Instant now = this.clock.instant();
		List<DocumentConnection> writers = room.writers();
		if (room.seedAsk != null && room.seedAskAt.plus(ASK).isAfter(now) && writers.contains(room.seedAsk)) {
			return;
		}
		DocumentConnection previous = room.seedAsk;
		DocumentConnection pick = (candidate != null) ? candidate : writers.stream()
			.filter((writer) -> writer != previous)
			.findFirst()
			.orElse(writers.isEmpty() ? null : writers.get(0));
		if (pick == null) {
			room.seedAsk = null;
			return;
		}
		Optional<Head> head = chapters(room.ref).head(room.ref, room.chapterId);
		if (head.isEmpty()) {
			return;
		}
		room.seedAsk = pick;
		room.seedAskAt = now;
		ObjectNode node = DocumentMessages.node("seed-request");
		node.put("chapter", room.chapterId.toString());
		node.put("version", head.get().version());
		node.put("content", head.get().content());
		send(pick, DocumentMessages.text(node));
	}

	private void seed(DocumentConnection conn, DocumentMessages.In in) {
		Room room = this.rooms.get(in.chapter());
		if (room == null || !conn.seats().containsKey(in.chapter())) {
			reject(conn, in.chapter(), null, in.number("client"), in.number("counter"), "refused");
			return;
		}
		room.lock.lock();
		try {
			Optional<State> state = this.store.find(room.kind, room.chapterId);
			Optional<Head> head = chapters(room.ref).head(room.ref, room.chapterId);
			boolean allowed = state.isPresent() && head.isPresent() && Boolean.TRUE.equals(conn.seats().get(in.chapter()))
					&& conn.canWrite() && state.get().seq() == 0 && room.seedAsk == conn
					&& head.get().version() == in.number("version");
			byte[] data = in.bytes("data");
			boolean tooLarge = allowed && data.length > DocumentMessages.MAX_SEED_BYTES;
			if (!allowed || tooLarge) {
				String epoch = state.map((value) -> value.epoch().toString()).orElse(null);
				if (tooLarge) {
					// a text that does not fit a frame cannot be written together; no other writer is asked
					room.seedTooLarge = true;
					room.seedAsk = null;
					room.writers().forEach((writer) -> reject(writer, in.chapter(), epoch, in.number("client"),
							in.number("counter"), "too-large"));
					return;
				}
				reject(conn, in.chapter(), epoch, in.number("client"), in.number("counter"), "refused");
				if (state.isPresent() && state.get().seq() == 0) {
					askSeed(room, null);
				}
				return;
			}
			room.seedAsk = null;
			State current = state.get();
			List<Runnable> after = new ArrayList<>();
			this.tx.executeWithoutResult((status) -> {
				accept(room, conn, current, in.number("client"), in.number("counter"), data, after);
				// the seed is the saved text: nothing is uncovered
				this.store.saved(current.id(), 1, head.get().version(), head.get().content());
				this.store.seeded(current.id(), head.get().version());
			});
			after.forEach(Runnable::run);
			room.uncoveredSince = null;
		}
		finally {
			room.lock.unlock();
		}
	}

	private void update(DocumentConnection conn, DocumentMessages.In in) {
		UUID chapter = in.chapter();
		Room room = this.rooms.get(chapter);
		long client = in.number("client");
		long counter = in.number("counter");
		if (room == null || !conn.seats().containsKey(chapter)) {
			reject(conn, chapter, null, client, counter, "stale-epoch");
			return;
		}
		room.lock.lock();
		try {
			Optional<State> found = this.store.find(room.kind, chapter);
			String reason = null;
			if (!conn.canWrite() || !Boolean.TRUE.equals(conn.seats().get(chapter))) {
				reason = "forbidden";
			}
			else if (found.isEmpty() || !found.get().epoch().toString().equals(in.string("epoch"))) {
				reason = "stale-epoch";
			}
			else if (found.get().seq() == 0) {
				reason = "refused";
			}
			if (reason != null) {
				reject(conn, chapter, found.map((value) -> value.epoch().toString()).orElse(null), client, counter, reason);
				return;
			}
			State state = found.get();
			byte[] data = in.bytes("data");
			if (data.length > DocumentMessages.MAX_UPDATE_BYTES) {
				reject(conn, chapter, state.epoch().toString(), client, counter, "too-large");
				return;
			}
			if (!conn.updateAllowed(this.clock.instant())) {
				reject(conn, chapter, state.epoch().toString(), client, counter, "rate-limited");
				return;
			}
			if (this.store.seen(state.id(), client, counter)) {
				long seq = this.store.seqOf(state.id(), client, counter).orElse(state.snapshotSeq());
				ObjectNode ack = ack(chapter, state, seq, client, counter);
				ack.put("duplicate", true);
				send(conn, DocumentMessages.text(ack));
				return;
			}
			if (this.store.bytes(state.id()) + data.length > DocumentMessages.MAX_STATE_BYTES) {
				reject(conn, chapter, state.epoch().toString(), client, counter, "state-full");
				if (state.savedSeq() >= state.seq()) {
					endEpoch(room, state);
				}
				return;
			}
			List<Runnable> after = new ArrayList<>();
			this.tx.executeWithoutResult((status) -> accept(room, conn, state, client, counter, data, after));
			// before the acknowledgement goes out: who has it can rely on the text being asked for 5 s after it at the latest
			if (room.uncoveredSince == null) {
				room.uncoveredSince = this.clock.instant();
			}
			room.lastAuthor = conn;
			after.forEach(Runnable::run);
			maybeCompact(room);
		}
		finally {
			room.lock.unlock();
		}
	}

	private static ObjectNode ack(UUID chapter, State state, long seq, long client, long counter) {
		ObjectNode ack = DocumentMessages.node("ack");
		ack.put("chapter", chapter.toString());
		ack.put("epoch", state.epoch().toString());
		ack.put("seq", seq);
		ack.put("client", client);
		ack.put("counter", counter);
		return ack;
	}

	/** Stores the update under the next number, acknowledges it and relays it; runs in a transaction. */
	private long accept(Room room, DocumentConnection conn, State state, long client, long counter, byte[] data,
			List<Runnable> after) {
		long seq = state.seq() + 1;
		this.store.append(state.id(), seq, client, counter, data, conn.principal().personId());
		// sent after the commit, in the order of seq, still under the lock of the room
		String ack = DocumentMessages.text(ack(room.chapterId, state, seq, client, counter));
		after.add(() -> send(conn, ack));
		ObjectNode relay = DocumentMessages.node("update");
		relay.put("chapter", room.chapterId.toString());
		relay.put("epoch", state.epoch().toString());
		relay.put("seq", seq);
		relay.put("client", client);
		relay.put("counter", counter);
		relay.put("data", DocumentMessages.b64(data));
		relay.put("participant", conn.participant().participantId().toString());
		String text = DocumentMessages.text(relay);
		for (DocumentConnection writer : room.writers()) {
			if (writer != conn) {
				after.add(() -> send(writer, text));
			}
		}
		return seq;
	}

	private void text(DocumentConnection conn, DocumentMessages.In in) {
		UUID chapter = in.chapter();
		Room room = this.rooms.get(chapter);
		if (room == null || !conn.seats().containsKey(chapter)) {
			return;
		}
		long seq = in.number("seq");
		room.lock.lock();
		try {
			Optional<State> found = this.store.find(room.kind, chapter);
			if (found.isEmpty() || !found.get().epoch().toString().equals(in.string("epoch"))) {
				return;
			}
			State state = found.get();
			if (!conn.canWrite() || !Boolean.TRUE.equals(conn.seats().get(chapter))) {
				textRejected(conn, chapter, state, seq, "forbidden");
				return;
			}
			if (seq <= state.savedSeq()) {
				textRejected(conn, chapter, state, seq, "superseded");
				return;
			}
			if (seq > state.seq()) {
				return;
			}
			String content = in.string("content");
			if (content.codePointCount(0, content.length()) > DocumentMessages.MAX_CONTENT_CHARACTERS) {
				room.tooLongFor = seq;
				textRejected(conn, chapter, state, seq, "too-long");
				return;
			}
			Long sender = conn.principal().personId();
			if (sender == null) {
				textRejected(conn, chapter, state, seq, "forbidden");
				return;
			}
			// a text that covers no update of the sender is saved for the author of the last update it covers (D5)
			long author = sender;
			if (!this.store.sentBetween(state.id(), state.savedSeq(), seq, sender)) {
				author = this.store.lastAuthor(state.id(), state.savedSeq(), seq).orElse(sender);
			}
			long saveFor = author;
			SharedChapters.Saved saved = this.tx.execute((status) -> {
				SharedChapters.Saved result = chapters(room.ref).save(room.ref, chapter, saveFor, content,
						state.savedVersion(), windows());
				if (result.outcome() == SharedChapters.Outcome.SAVED || result.outcome() == SharedChapters.Outcome.UNCHANGED) {
					this.store.saved(state.id(), seq, result.version(), content);
				}
				return result;
			});
			switch (saved.outcome()) {
				case STALE -> {
					textRejected(conn, chapter, state, seq, "merge-pending");
					checkMerge(room, null);
				}
				case READ_ONLY -> textRejected(conn, chapter, state, seq, "forbidden");
				case GONE -> closed(conn, chapter, "deleted", null);
				case SAVED, UNCHANGED -> {
					room.uncoveredSince = (seq >= state.seq()) ? null : (room.uncoveredSince != null ? room.uncoveredSince
							: this.clock.instant());
					if (seq >= state.seq()) {
						room.textAsk = null;
					}
					if (saved.outcome() == SharedChapters.Outcome.SAVED) {
						hint(room, saved.urgent());
					}
					broadcastSaved(room, state, saved.version(), seq, conn, content);
					boolean authorConnected = room.writers()
						.stream()
						.anyMatch((writer) -> Long.valueOf(saveFor).equals(writer.principal().personId()));
					if (!authorConnected) {
						closeVersion(room, saveFor, DocumentVersions.LEFT);
					}
				}
			}
		}
		finally {
			room.lock.unlock();
		}
	}

	/** Tells the live views of a save: at once for a change of progress or marker, otherwise at most every 5 s (D6). */
	private void hint(Room room, boolean urgent) {
		Instant now = this.clock.instant();
		if (!urgent && room.hintAt.plus(HINT_INTERVAL).isAfter(now)) {
			return;
		}
		room.hintAt = now;
		try {
			this.events.publishEvent(new DocumentationChanged(room.ref.kind() == Kind.ENTITY ? room.ref.entityId() : null,
					room.ref.kind() == Kind.SOLUTION ? room.ref.solutionId() : null));
		}
		catch (RuntimeException ex) {
			LOG.warn("The live views were not told of a save: {}", ex.toString());
		}
	}

	private void broadcastSaved(Room room, State state, long version, long seq, DocumentConnection sender, String content) {
		ObjectNode node = DocumentMessages.node("saved");
		node.put("chapter", room.chapterId.toString());
		node.put("epoch", state.epoch().toString());
		node.put("version", version);
		node.put("seq", seq);
		node.put("participant", sender.participant().participantId().toString());
		String writerText = DocumentMessages.text(node);
		node.put("content", content);
		String readerText = DocumentMessages.text(node);
		Instant now = this.clock.instant();
		// readers get the text at most every 2 s; what is held back goes out with the sweep (D5)
		boolean readerNow = !room.readerSentAt.plus(READER_INTERVAL).isAfter(now);
		if (readerNow) {
			room.readerSentAt = now;
			room.readerPending = null;
		}
		else {
			room.readerPending = readerText;
		}
		for (DocumentConnection conn : room.conns) {
			if (Boolean.TRUE.equals(conn.seats().get(room.chapterId))) {
				send(conn, writerText);
			}
			else if (readerNow) {
				send(conn, readerText);
			}
		}
	}

	private void textRejected(DocumentConnection conn, UUID chapter, State state, long seq, String reason) {
		ObjectNode node = DocumentMessages.node("text-rejected");
		node.put("chapter", chapter.toString());
		node.put("epoch", state.epoch().toString());
		node.put("seq", seq);
		node.put("reason", reason);
		send(conn, DocumentMessages.text(node));
	}

	private void snapshot(DocumentConnection conn, DocumentMessages.In in) {
		Room room = this.rooms.get(in.chapter());
		if (room == null || !conn.seats().containsKey(in.chapter())) {
			return;
		}
		room.lock.lock();
		try {
			Optional<State> found = this.store.find(room.kind, room.chapterId);
			if (found.isEmpty() || !found.get().epoch().toString().equals(in.string("epoch")) || room.compaction != conn) {
				return;
			}
			room.compaction = null;
			State state = found.get();
			long seq = in.number("seq");
			if (seq <= state.snapshotSeq() || seq > state.seq()) {
				return;
			}
			byte[] data = in.bytes("data");
			if (data.length > DocumentMessages.MAX_STATE_BYTES) {
				reject(conn, in.chapter(), state.epoch().toString(), 0, 0, "state-full");
				return;
			}
			this.tx.executeWithoutResult((status) -> this.store.snapshot(state.id(), seq, data));
		}
		finally {
			room.lock.unlock();
		}
	}

	private void maybeCompact(Room room) {
		if (room.compaction != null) {
			return;
		}
		Optional<State> state = this.store.find(room.kind, room.chapterId);
		if (state.isEmpty()) {
			return;
		}
		if (this.store.updateCount(state.get().id()) <= COMPACT_UPDATES && this.store.bytes(state.get().id()) <= COMPACT_BYTES) {
			return;
		}
		List<DocumentConnection> writers = room.writers();
		if (writers.isEmpty()) {
			return;
		}
		room.compaction = writers.get(0);
		room.compactionAt = this.clock.instant();
		ObjectNode node = DocumentMessages.node("snapshot-request");
		node.put("chapter", room.chapterId.toString());
		node.put("epoch", state.get().epoch().toString());
		send(room.compaction, DocumentMessages.text(node));
	}

	// ------------------------------------------------------------------ writes from elsewhere (D7)

	/**
	 * Asks a writer to merge a write from elsewhere when the chapter has a version the state did not save.
	 *
	 * @param known the head of the chapter, or {@code null} to read it
	 */
	private void checkMerge(Room room, Head known) {
		Optional<State> state = this.store.find(room.kind, room.chapterId);
		if (state.isEmpty() || state.get().seq() == 0 || room.mergeTooLarge) {
			return;
		}
		Head head = (known != null) ? known : chapters(room.ref).head(room.ref, room.chapterId).orElse(null);
		if (head == null || head.version() == state.get().savedVersion()) {
			room.mergeAsk = null;
			return;
		}
		Instant now = this.clock.instant();
		List<DocumentConnection> writers = room.writers();
		if (writers.isEmpty()) {
			room.mergeAsk = null;
			return;
		}
		if (room.mergeAsk != null && room.mergeAskAt.plus(ASK).isAfter(now) && writers.contains(room.mergeAsk)) {
			return;
		}
		room.mergeRefused.keySet().removeIf((conn) -> !writers.contains(conn));
		// a writer that refused is not asked again before the waiting time has passed
		DocumentConnection previous = room.mergeAsk;
		List<DocumentConnection> candidates = writers.stream()
			.filter((writer) -> !room.mergeRefused.containsKey(writer)
					|| !room.mergeRefused.get(writer).plus(ASK).isAfter(now))
			.toList();
		if (candidates.isEmpty()) {
			return;
		}
		DocumentConnection pick = candidates.stream().filter((writer) -> writer != previous).findFirst()
			.orElse(candidates.get(0));
		room.mergeAsk = pick;
		room.mergeAskAt = now;
		ObjectNode node = DocumentMessages.node("merge-request");
		node.put("chapter", room.chapterId.toString());
		node.put("epoch", state.get().epoch().toString());
		node.put("version", head.version());
		node.put("base", state.get().savedContent());
		node.put("content", head.content());
		send(pick, DocumentMessages.text(node));
	}

	private void merge(DocumentConnection conn, DocumentMessages.In in) {
		UUID chapter = in.chapter();
		Room room = this.rooms.get(chapter);
		if (room == null || !conn.seats().containsKey(chapter)) {
			return;
		}
		room.lock.lock();
		try {
			Optional<State> found = this.store.find(room.kind, chapter);
			Optional<Head> head = chapters(room.ref).head(room.ref, chapter);
			byte[] data = in.bytes("data");
			boolean asked = found.isPresent() && head.isPresent() && found.get().epoch().toString().equals(in.string("epoch"))
					&& Boolean.TRUE.equals(conn.seats().get(chapter)) && conn.canWrite() && room.mergeAsk == conn
					&& head.get().version() == in.number("version") && head.get().version() != found.get().savedVersion();
			boolean fits = data.length <= DocumentMessages.MAX_SEED_BYTES
					&& found.isPresent() && this.store.bytes(found.get().id()) + data.length <= DocumentMessages.MAX_STATE_BYTES;
			if (!asked || !fits) {
				ObjectNode node = DocumentMessages.node("merge-refused");
				node.put("chapter", chapter.toString());
				node.put("epoch", in.string("epoch"));
				node.put("version", in.number("version"));
				send(conn, DocumentMessages.text(node));
				if (found.isPresent()) {
					room.mergeAsk = null;
					room.mergeRefused.put(conn, this.clock.instant());
					if (asked && !fits) {
						// the write from elsewhere cannot be merged into this state: the chapter is read-only in the
						// session instead of asking again and again
						room.mergeTooLarge = true;
						room.writers().forEach((writer) -> reject(writer, chapter, found.get().epoch().toString(), 0, 0,
								"too-large"));
					}
					else {
						checkMerge(room, null);
					}
				}
				return;
			}
			State state = found.get();
			room.mergeAsk = null;
			List<Runnable> after = new ArrayList<>();
			this.tx.executeWithoutResult((status) -> {
				long seq = accept(room, conn, state, in.number("client"), in.number("counter"), data, after);
				// the write from elsewhere is part of the shared text now; the merged text is saved by the next text
				// message that covers it, so the texts of earlier updates stay superseded
				this.store.saved(state.id(), seq - 1, head.get().version(), head.get().content());
			});
			after.forEach(Runnable::run);
			room.uncoveredSince = this.clock.instant();
			room.lastAuthor = conn;
		}
		finally {
			room.lock.unlock();
		}
	}

	// ------------------------------------------------------------------ leaving, ending

	/** The connection closes a chapter; its asks pass on and a state nobody needs ends. */
	public void leaveChapter(DocumentConnection conn, UUID chapter) {
		Room room = this.rooms.get(chapter);
		if (room == null) {
			conn.seats().remove(chapter);
			return;
		}
		room.lock.lock();
		try {
			// under the lock: who holds it can rely on the writers it has seen
			Boolean writer = conn.seats().remove(chapter);
			if (writer == null) {
				return;
			}
			room.conns.remove(conn);
			if (writer) {
				releaseWriter(room, conn);
			}
			if (room.conns.isEmpty()) {
				room.dropped = true;
				this.rooms.remove(chapter, room);
			}
		}
		finally {
			room.lock.unlock();
		}
	}

	/** What a writer that stops writing leaves behind: its requests pass on, its version closes, an unused state ends. */
	private void releaseWriter(Room room, DocumentConnection conn) {
		if (room.seedAsk == conn) {
			room.seedAsk = null;
		}
		if (room.textAsk == conn) {
			room.textAsk = null;
		}
		if (room.mergeAsk == conn) {
			room.mergeAsk = null;
		}
		if (room.compaction == conn) {
			room.compaction = null;
		}
		if (room.lastAuthor == conn) {
			room.lastAuthor = null;
		}
		room.mergeRefused.remove(conn);
		askSeed(room, null);
		checkMerge(room, null);
		Long person = conn.principal().personId();
		if (person != null && !room.writers().isEmpty()) {
			// the author of text nobody saved left: another writer is asked at once (D5)
			this.store.find(room.kind, room.chapterId)
				.filter((state) -> state.savedSeq() < state.seq() && room.tooLongFor != state.seq()
						&& this.store.sentBetween(state.id(), state.savedSeq(), state.seq(), person))
				.ifPresent((state) -> askText(room, state, this.clock.instant()));
		}
		if (person != null && room.writers().stream().noneMatch((other) -> person.equals(other.principal().personId()))) {
			closeVersion(room, person, DocumentVersions.LEFT);
		}
		dropIfUnused(room);
	}

	private void closeVersion(Room room, long person, String reason) {
		try {
			chapters(room.ref).closeVersion(room.ref, room.chapterId, person, reason);
		}
		catch (RuntimeException ex) {
			LOG.warn("The version of a person who left a chapter was not closed: {}", ex.toString());
		}
	}

	/** The state ends when no writer is left and everything it holds is saved. */
	private void dropIfUnused(Room room) {
		if (!room.writers().isEmpty()) {
			return;
		}
		Optional<State> state = this.store.find(room.kind, room.chapterId);
		if (state.isPresent() && state.get().savedSeq() >= state.get().seq()) {
			this.tx.executeWithoutResult((status) -> this.store.delete(state.get().id()));
		}
	}

	private void endEpoch(Room room, State state) {
		this.tx.executeWithoutResult((status) -> this.store.delete(state.id()));
		room.seedAsk = null;
		room.textAsk = null;
		room.mergeAsk = null;
		room.compaction = null;
		room.uncoveredSince = null;
		ObjectNode node = DocumentMessages.node("epoch-ended");
		node.put("chapter", room.chapterId.toString());
		node.put("epoch", state.epoch().toString());
		String text = DocumentMessages.text(node);
		room.writers().forEach((writer) -> send(writer, text));
	}

	private void closed(DocumentConnection conn, UUID chapter, String reason, String person) {
		ObjectNode node = DocumentMessages.node("chapter-closed");
		node.put("chapter", chapter.toString());
		node.put("reason", reason);
		if (person == null) {
			node.putNull("person");
		}
		else {
			node.put("person", person);
		}
		send(conn, DocumentMessages.text(node));
	}

	// ------------------------------------------------------------------ rename and presence

	private void rename(DocumentConnection conn, DocumentMessages.In in) {
		UUID chapter = in.chapter();
		Room room = this.rooms.get(chapter);
		Long person = conn.principal().personId();
		if (room == null || person == null || !conn.canWrite() || !Boolean.TRUE.equals(conn.seats().get(chapter))) {
			renameRejected(conn, chapter, "title", "forbidden");
			return;
		}
		room.lock.lock();
		try {
			String title = in.string("title");
			String alias = in.has("alias") ? in.string("alias") : null;
			SharedChapters.Renamed renamed;
			try {
				renamed = this.tx.execute((status) -> {
					SharedChapters.Renamed result = chapters(room.ref).rename(room.ref, chapter, person, title, alias,
							windows());
					Optional<State> state = this.store.find(room.kind, chapter);
					// the version moves only if nothing was written from elsewhere before the rename: otherwise that write
					// is still to be merged and must not be hidden by the new version
					if (state.isPresent() && state.get().savedVersion() == result.versionBefore()
							&& result.head().version() != result.versionBefore()) {
						this.store.savedVersion(state.get().id(), result.head().version(), state.get().savedContent());
					}
					return result;
				});
			}
			catch (EntityDocumentationException ex) {
				renameRejected(conn, chapter, ex.getInvalidFields().isEmpty() ? "title" : ex.getInvalidFields().get(0),
						ex.getMessage());
				return;
			}
			Head head = renamed.head();
			ObjectNode node = DocumentMessages.node("renamed");
			node.put("chapter", chapter.toString());
			node.put("title", head.title());
			if (head.alias() == null) {
				node.putNull("alias");
			}
			else {
				node.put("alias", head.alias());
			}
			node.put("participant", conn.participant().participantId().toString());
			String text = DocumentMessages.text(node);
			peers(room.ref).forEach((other) -> send(other, text));
			checkMerge(room, null);
		}
		finally {
			room.lock.unlock();
		}
	}

	private void renameRejected(DocumentConnection conn, UUID chapter, String field, String reason) {
		ObjectNode node = DocumentMessages.node("rename-rejected");
		node.put("chapter", chapter.toString());
		node.put("field", "alias".equals(field) ? "alias" : "title");
		node.put("reason", reason);
		send(conn, DocumentMessages.text(node));
	}

	/** Relays a cursor or pointer to the other participants of the document; nothing is stored. */
	private void relayPresence(DocumentConnection conn, DocumentMessages.In in) {
		if (!conn.seats().containsKey(in.chapter()) || !conn.presenceAllowed(this.clock.instant())) {
			return;
		}
		boolean writer = Boolean.TRUE.equals(conn.seats().get(in.chapter()));
		if ("cursor".equals(in.type()) && !writer) {
			return;
		}
		ObjectNode node = DocumentMessages.node(in.type());
		node.put("participantId", conn.participant().participantId().toString());
		node.put("chapter", in.chapter().toString());
		// only the known fields: a message must not name another participant, nor carry anything else to the others
		List<String> fields = "cursor".equals(in.type()) ? List.of("anchor", "head") : List.of("block", "position", "x", "y");
		for (String field : fields) {
			if (in.body().has(field)) {
				node.set(field, in.body().get(field));
			}
		}
		if ("pointer".equals(in.type()) && !writer) {
			node.putNull("position");
		}
		String text = DocumentMessages.text(node);
		// only to the participants in the same chapter (D8); a text cursor only to writers, who hold the shared text
		boolean cursor = "cursor".equals(in.type());
		peers(conn.ref()).stream()
			.filter((other) -> other != conn && other.seats().containsKey(in.chapter()))
			.filter((other) -> !cursor || Boolean.TRUE.equals(other.seats().get(in.chapter())))
			.forEach((other) -> send(other, text));
	}

	// ------------------------------------------------------------------ the sweep

	/** One run of the timers: requests that were not answered, merges, text requests, windows and the end of states. */
	void timers() {
		Instant now = this.clock.instant();
		for (Room room : List.copyOf(this.rooms.values())) {
			room.lock.lock();
			try {
				if (room.dropped) {
					continue;
				}
				if (room.readerPending != null && !room.readerSentAt.plus(READER_INTERVAL).isAfter(now)) {
					String pending = room.readerPending;
					room.readerPending = null;
					room.readerSentAt = now;
					room.conns.stream()
						.filter((conn) -> !Boolean.TRUE.equals(conn.seats().get(room.chapterId)))
						.forEach((conn) -> send(conn, pending));
				}
				Optional<Head> head = chapters(room.ref).head(room.ref, room.chapterId);
				if (head.isEmpty()) {
					// the chapter is gone (the event of its deletion names the person; this is the safety net)
					room.conns.forEach((conn) -> closed(conn, room.chapterId, "deleted", null));
					endRoom(room);
					continue;
				}
				if (!head.get().writable() && !room.writers().isEmpty()) {
					closeWriters(room, head.get().closedReason());
					continue;
				}
				if (room.writers().isEmpty()) {
					continue;
				}
				Optional<State> state = this.store.find(room.kind, room.chapterId);
				if (state.isEmpty()) {
					continue;
				}
				if (state.get().seq() == 0) {
					askSeed(room, null);
					continue;
				}
				checkMerge(room, head.get());
				if (room.compaction != null && !room.compactionAt.plus(ASK).isAfter(now)) {
					room.compaction = null;
				}
				if (room.uncoveredSince != null && !room.uncoveredSince.plus(ASK).isAfter(now)
						&& state.get().savedSeq() < state.get().seq() && room.tooLongFor != state.get().seq()
						&& (room.textAsk == null || !room.textAskAt.plus(ASK).isAfter(now))) {
					askText(room, state.get(), now);
				}
			}
			catch (RuntimeException ex) {
				LOG.warn("The timers of a chapter failed: {}", ex.toString());
			}
			finally {
				room.lock.unlock();
			}
		}
		closeDueVersions(now);
	}

	/** Asks the last author, or else the first writer, for the Markdown of the shared text (D5). */
	private void askText(Room room, State state, Instant now) {
		DocumentConnection pick = (room.lastAuthor != null && room.writers().contains(room.lastAuthor)) ? room.lastAuthor
				: room.writers().get(0);
		room.textAsk = pick;
		room.textAskAt = now;
		ObjectNode node = DocumentMessages.node("text-request");
		node.put("chapter", room.chapterId.toString());
		node.put("epoch", state.epoch().toString());
		node.put("seq", state.seq());
		send(pick, DocumentMessages.text(node));
	}

	/** The chapter cannot be written any more (read-only, solution finished): the writers become readers with the reason. */
	private void closeWriters(Room room, String reason) {
		for (DocumentConnection writer : room.writers()) {
			writer.seats().put(room.chapterId, false);
			closed(writer, room.chapterId, reason, null);
		}
		Optional<State> state = this.store.find(room.kind, room.chapterId);
		state.ifPresent((value) -> this.tx.executeWithoutResult((status) -> this.store.delete(value.id())));
		room.seedAsk = null;
		room.textAsk = null;
		room.mergeAsk = null;
		room.compaction = null;
		room.uncoveredSince = null;
		String closing = "went-live".equals(reason) ? DocumentVersions.GO_LIVE : DocumentVersions.READ_ONLY;
		for (DocumentVersionStore.Open open : this.versionStore.allOpen(room.kind)) {
			if (open.chapterId().equals(room.chapterId)) {
				closeVersion(room, open.personId(), closing);
			}
		}
	}

	/** Removes the room and every seat in it. */
	private void endRoom(Room room) {
		this.store.find(room.kind, room.chapterId)
			.ifPresent((value) -> this.tx.executeWithoutResult((status) -> this.store.delete(value.id())));
		for (DocumentConnection conn : room.conns) {
			conn.seats().remove(room.chapterId);
		}
		room.conns.clear();
		room.dropped = true;
		this.rooms.remove(room.chapterId, room);
	}

	/** The structure of a document changed, or chapters were deleted: tells the participants after the commit. */
	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
	public void onStructure(ChapterStructureChanged event) {
		List<DocumentConnection> peers = peers(event.ref());
		String participant = peers.stream()
			.filter((conn) -> Long.valueOf(event.personId()).equals(conn.principal().personId()))
			.map((conn) -> conn.participant().participantId().toString())
			.findFirst()
			.orElse(null);
		ObjectNode node = DocumentMessages.node("structure");
		node.put("version", event.documentVersion());
		if (participant == null) {
			node.putNull("participant");
		}
		else {
			node.put("participant", participant);
		}
		String structure = DocumentMessages.text(node);
		peers.forEach((conn) -> send(conn, structure));
		for (UUID chapter : event.deleted()) {
			Room room = this.rooms.get(chapter);
			if (room == null) {
				continue;
			}
			room.lock.lock();
			try {
				room.conns.forEach((conn) -> closed(conn, chapter, "deleted", event.personName()));
				endRoom(room);
			}
			finally {
				room.lock.unlock();
			}
		}
	}

	/** Closes the versions whose window ended and those of persons who are not connected (after a restart). */
	private void closeDueVersions(Instant now) {
		for (Kind kind : Kind.values()) {
			for (DocumentVersionStore.Open open : this.versionStore.allOpen(kind)) {
				Room room = this.rooms.get(open.chapterId());
				boolean connected = room != null && room.writers()
					.stream()
					.anyMatch((writer) -> Long.valueOf(open.personId()).equals(writer.principal().personId()));
				String reason = DocumentVersions.dueReason(open, now);
				if (reason == null && !connected) {
					// nobody writes it any more (a restart): the sweep closes it
					reason = DocumentVersions.LEFT;
				}
				if (reason != null) {
					try {
						this.versions.closeByChapter(kind, open.chapterId(), open.personId(), reason, now);
					}
					catch (RuntimeException ex) {
						LOG.warn("An open version was not closed: {}", ex.toString());
					}
				}
			}
		}
	}

	/** Sends a text to a connection; a send that fails closes the connection as a slow consumer. */
	void send(DocumentConnection conn, String text) {
		try {
			conn.out().sendMessage(new TextMessage(text));
		}
		catch (IOException | RuntimeException ex) {
			LOG.debug("A send to a document connection failed: {}", ex.toString());
			try {
				conn.raw().close(new CloseStatus(CloseStatus.POLICY_VIOLATION.getCode(), "slow-consumer"));
			}
			catch (IOException | RuntimeException closing) {
				LOG.debug("Closing failed: {}", closing.toString());
			}
		}
	}

	private void reject(DocumentConnection conn, UUID chapter, String epoch, long client, long counter, String reason) {
		ObjectNode node = DocumentMessages.node("reject");
		node.put("chapter", chapter.toString());
		if (epoch == null) {
			node.putNull("epoch");
		}
		else {
			node.put("epoch", epoch);
		}
		node.put("client", client);
		node.put("counter", counter);
		node.put("reason", reason);
		send(conn, DocumentMessages.text(node));
	}

	private DocumentVersions.Windows windows() {
		CollaborationVersionWindows.Windows view = this.windows.view();
		return new DocumentVersions.Windows(view.idleMinutes(), view.maxMinutes());
	}

	/** For the sweep: the connection's write permission changed. */
	void setWritable(DocumentConnection conn, boolean writable) {
		if (conn.canWrite() == writable) {
			return;
		}
		conn.canWrite(writable);
		ObjectNode node = DocumentMessages.node("access");
		node.put("writable", writable);
		send(conn, DocumentMessages.text(node));
		if (writable) {
			// the seats stay readers: the client enters its chapters again as a writer
			return;
		}
		for (UUID chapter : List.copyOf(conn.seats().keySet())) {
			if (!Boolean.TRUE.equals(conn.seats().get(chapter))) {
				continue;
			}
			Room room = this.rooms.get(chapter);
			if (room == null) {
				conn.seats().put(chapter, false);
				continue;
			}
			room.lock.lock();
			try {
				conn.seats().put(chapter, false);
				releaseWriter(room, conn);
			}
			finally {
				room.lock.unlock();
			}
		}
	}

	/** Runs a block in a transaction; for the tests. */
	<T> T inTransaction(Supplier<T> block) {
		return this.tx.execute((status) -> block.get());
	}

}
