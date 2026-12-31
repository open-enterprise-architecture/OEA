package io.oea.app.audit;

import io.oea.app.catalog.CatalogQueryProperties;
import io.oea.app.catalog.CatalogQueryTimeoutException;
import io.oea.app.metamodel.OverrideAccessAudit;
import io.oea.app.metamodel.PropertyAccess;
import io.oea.app.security.OeaPrincipal;
import io.oea.audit.AuditValueCipher;
import io.oea.core.audit.AuditLogStore;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads the audit log for holders of {@code audit:read} (US-182, UC-23; design D2, D3, D5 of
 * us-182-read-audit-log): the events latest first with filters and a cursor, one event with its
 * changes under the visibility rules of the reader, and the actors for the filter. The first valid
 * read of a session is recorded as {@code audit.read} before anything is read (D4). The permission is
 * checked by the contract before a method is called.
 */
@Service
public class AuditLog {

	private static final Logger LOG = LoggerFactory.getLogger(AuditLog.class);

	/** The most event types of one filter. */
	static final int MAX_EVENT_TYPES = 20;

	/** The most severities of one filter. */
	static final int MAX_SEVERITIES = 4;

	/** The longest event type of a filter. */
	static final int MAX_EVENT_TYPE_LENGTH = 100;

	/** The most actors of a search. */
	static final int MAX_ACTORS = 20;

	/** The shortest and the longest text of an actor search, after trimming. */
	static final int MIN_SEARCH = 2;

	static final int MAX_SEARCH = 100;

	private static final Pattern PERSON_REF = Pattern.compile("[1-9][0-9]{0,18}");

	private static final Pattern UUID_REF = Pattern
		.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

	private static final List<String> ACTOR_TYPES = List.of("person", "service-account", "system-admin-account",
			"system", "unauthenticated");

	private static final List<String> CATEGORIES = List.of("change", "security", "access", "system");

	private static final List<String> SEVERITIES = List.of("info", "warning", "high", "critical");

	private static final List<String> OUTCOMES = List.of("success", "failure", "denied");

	private final AuditLogStore store;

	private final AuditReadRecorder recorder;

	private final AuditValueCipher values;

	private final PropertyAccess access;

	private final OverrideAccessAudit overrideAudit;

	private final TransactionTemplate reads;

	private final long timeoutMillis;

	public AuditLog(AuditLogStore store, AuditReadRecorder recorder, AuditValueCipher values, PropertyAccess access,
			OverrideAccessAudit overrideAudit, PlatformTransactionManager transactionManager,
			CatalogQueryProperties properties) {
		this.store = store;
		this.recorder = recorder;
		this.values = values;
		this.access = access;
		this.overrideAudit = overrideAudit;
		this.reads = new TransactionTemplate(transactionManager);
		this.reads.setReadOnly(true);
		this.timeoutMillis = properties.queryTimeout().toMillis();
	}

	/** The filters and the page; every filter may be {@code null}. */
	public record Query(Instant from, Instant to, String actorType, String actorRef, List<String> eventTypes,
			String category, List<String> severities, String outcome, int pageSize, String cursor) {
	}

	/** An actor of an event or of the filter; {@code ref} and {@code name} are {@code null} for the system. */
	public record Actor(String type, String ref, String name) {
	}

	/** One line of the list. */
	public record Item(long id, Instant occurredAt, String eventType, String category, String severity,
			String outcome, Actor actor, String targetType, String targetId, String targetName, Integer entityId,
			int changeCount) {
	}

	public record Page(List<Item> items, String nextCursor) {
	}

	/** A change of an event; the values are {@code null} when redacted or unreadable. */
	public record Change(UUID propertyDefId, String propertyName, boolean systemField, String oldValue,
			String newValue, boolean redacted, boolean unreadable) {
	}

	/** An event of the details: every stored field except the previous hash of the chain. */
	public record Event(long id, long chainSeq, byte[] recordHash, Instant occurredAt, String eventType,
			String category, String severity, String outcome, String source, String sourceIp, String requestId,
			Actor actor, String agentId, String agentLabel, String agentRun, String targetType, String targetId,
			Integer entityId, String entityName, Map<String, Object> details) {
	}

	/** An event with its changes. */
	public record Detail(Event event, List<Change> changes) {
	}

	/** The first page or the page after the cursor of the filtered events. */
	public Page list(OeaPrincipal principal, Query query) {
		AuditLogStore.Filter filter = filter(query);
		String fingerprint = fingerprint(query);
		AuditLogStore.Position after = null;
		if (query.cursor() != null && !query.cursor().isEmpty()) {
			after = AuditCursors.decode(query.cursor(), fingerprint)
				.orElseThrow(() -> new InvalidAuditQueryException("cursor"));
		}
		AuditLogStore.Position position = after;
		this.recorder.record(principal);
		List<AuditLogStore.Row> rows = timed(() -> this.store.page(filter, position, query.pageSize() + 1));
		boolean more = rows.size() > query.pageSize();
		List<AuditLogStore.Row> shown = more ? rows.subList(0, query.pageSize()) : rows;
		String next = null;
		if (more) {
			AuditLogStore.Row last = shown.getLast();
			next = AuditCursors.encode(fingerprint, new AuditLogStore.Position(last.occurredAt(), last.id()));
		}
		return new Page(shown.stream().map(AuditLog::item).toList(), next);
	}

	/**
	 * The event with its details and changes. Values of a property the reader may not read now are withheld; one
	 * read only through an override role is audited as {@code property-override-access} (design D3).
	 *
	 * @throws NoSuchElementException for an unknown event (404)
	 */
	public Detail details(OeaPrincipal principal, long id) {
		this.recorder.record(principal);
		PropertyAccess.Snapshot snapshot = this.access.of(principal);
		Map<UUID, String> overridden = new LinkedHashMap<>();
		Detail detail = timed(() -> {
			AuditLogStore.EventRow event = this.store.event(id)
				.orElseThrow(() -> new NoSuchElementException("audit event " + id));
			List<Change> changes = new ArrayList<>();
			for (AuditLogStore.ChangeRow row : this.store.changes(id)) {
				changes.add(change(snapshot, event, row, overridden));
			}
			return new Detail(event(event), changes);
		});
		if (!overridden.isEmpty()) {
			Map<UUID, Collection<Integer>> entities = new LinkedHashMap<>();
			Integer entityId = detail.event().entityId();
			overridden.keySet().forEach((property) -> entities.put(property,
					(entityId != null) ? List.of(entityId) : List.of()));
			this.overrideAudit.append(principal, "audit-log", 0, "audit-event", Long.toString(id), overridden,
					entities);
		}
		return detail;
	}

	private static final java.util.Set<String> SEARCHABLE_ACTOR_TYPES = java.util.Set.of("person", "service-account",
			"system-admin-account");

	/** The actors (of one kind if given) with events whose name contains the text, for the filter; no event is recorded. */
	public List<Actor> searchActors(String text, String actorType) {
		if (actorType != null && !SEARCHABLE_ACTOR_TYPES.contains(actorType)) {
			throw new InvalidAuditQueryException("actorType");
		}
		String trimmed = (text != null) ? text.strip() : "";
		if (trimmed.length() < MIN_SEARCH || trimmed.length() > MAX_SEARCH) {
			throw new InvalidAuditQueryException("q");
		}
		return timed(() -> this.store.searchActors(trimmed, actorType, MAX_ACTORS)
			.stream()
			.map((row) -> new Actor(row.type(), row.ref(), row.name()))
			.toList());
	}

	private Change change(PropertyAccess.Snapshot snapshot, AuditLogStore.EventRow event,
			AuditLogStore.ChangeRow row, Map<UUID, String> overridden) {
		UUID property = row.propertyDefId();
		if (row.systemField() || (property == null && !row.encrypted())) {
			return values(row, plain(row));
		}
		if (property == null || !snapshot.known(property)) {
			// a deleted definition: no visibility rule can allow an encrypted value, a plain one was public
			return row.encrypted() ? redacted(row) : values(row, plain(row));
		}
		boolean readable = (event.entityId() != null) ? snapshot.readableFor(property, event.entityId())
				: snapshot.readableWithoutEntity(property);
		if (!readable) {
			return redacted(row);
		}
		String[] pair;
		if (row.encrypted()) {
			try {
				pair = new String[] {
						this.values.open(event.id(), property, row.keyId(), row.oldValueSealed(), true),
						this.values.open(event.id(), property, row.keyId(), row.newValueSealed(), false) };
			}
			catch (AuditValueCipher.UnreadableValueException ex) {
				if (!ex.keyMissing()) {
					LOG.warn("The values of the change {} of the audit event {} cannot be decrypted: {}", row.id(),
							event.id(), ex.getCause().toString());
				}
				return new Change(property, row.propertyName(), false, null, null, false, true);
			}
		}
		else {
			pair = plain(row);
		}
		boolean viaOverride = snapshot.override() && snapshot.restricted(property)
				&& ((event.entityId() != null) ? snapshot.throughOverrideFor(property, event.entityId())
						: !snapshot.readableCompletely(property));
		if (viaOverride) {
			overridden.put(property, row.propertyName());
		}
		return values(row, pair);
	}

	private static String[] plain(AuditLogStore.ChangeRow row) {
		return new String[] { row.oldValue(), row.newValue() };
	}

	private static Change values(AuditLogStore.ChangeRow row, String[] pair) {
		return new Change(row.propertyDefId(), row.propertyName(), row.systemField(), pair[0], pair[1], false,
				false);
	}

	private static Change redacted(AuditLogStore.ChangeRow row) {
		return new Change(row.propertyDefId(), row.propertyName(), false, null, null, true, false);
	}

	private <T> T timed(Supplier<T> read) {
		try {
			return this.reads.execute((status) -> {
				this.store.limitStatements(this.timeoutMillis);
				return read.get();
			});
		}
		catch (DataAccessException ex) {
			if (AuditLogStore.cancelled(ex)) {
				throw new CatalogQueryTimeoutException(ex);
			}
			throw ex;
		}
	}

	private static AuditLogStore.Filter filter(Query query) {
		if (query.from() != null && query.to() != null && query.from().isAfter(query.to())) {
			throw new InvalidAuditQueryException("from");
		}
		Long person = null;
		UUID admin = null;
		String type = query.actorType();
		if (type != null && !ACTOR_TYPES.contains(type)) {
			throw new InvalidAuditQueryException("actorType");
		}
		String ref = query.actorRef();
		if (ref != null) {
			if (type == null) {
				throw new InvalidAuditQueryException("actorRef");
			}
			switch (type) {
				case "person", "service-account" -> {
					if (!PERSON_REF.matcher(ref).matches()) {
						throw new InvalidAuditQueryException("actorRef");
					}
					try {
						person = Long.parseLong(ref);
					}
					catch (NumberFormatException ex) {
						throw new InvalidAuditQueryException("actorRef");
					}
				}
				case "system-admin-account" -> {
					if (!UUID_REF.matcher(ref).matches()) {
						throw new InvalidAuditQueryException("actorRef");
					}
					admin = UUID.fromString(ref);
				}
				default -> throw new InvalidAuditQueryException("actorRef");
			}
		}
		List<String> eventTypes = query.eventTypes();
		if (eventTypes != null && (eventTypes.size() > MAX_EVENT_TYPES
				|| eventTypes.stream().anyMatch((t) -> t == null || t.length() > MAX_EVENT_TYPE_LENGTH))) {
			throw new InvalidAuditQueryException("eventType");
		}
		if (query.severities() != null && (query.severities().size() > MAX_SEVERITIES
				|| !SEVERITIES.containsAll(query.severities()))) {
			throw new InvalidAuditQueryException("severity");
		}
		if (query.category() != null && !CATEGORIES.contains(query.category())) {
			throw new InvalidAuditQueryException("category");
		}
		if (query.outcome() != null && !OUTCOMES.contains(query.outcome())) {
			throw new InvalidAuditQueryException("outcome");
		}
		return new AuditLogStore.Filter(query.from(), query.to(), type, person, admin, eventTypes, query.category(),
				query.severities(), query.outcome());
	}

	private static String fingerprint(Query query) {
		List<String> parts = new ArrayList<>();
		parts.add((query.from() != null) ? query.from().toString() : null);
		parts.add((query.to() != null) ? query.to().toString() : null);
		parts.add(query.actorType());
		parts.add(query.actorRef());
		parts.add(sorted(query.eventTypes()));
		parts.add(query.category());
		parts.add(sorted(query.severities()));
		parts.add(query.outcome());
		parts.add(Integer.toString(query.pageSize()));
		return AuditCursors.fingerprint(parts);
	}

	private static String sorted(List<String> values) {
		return (values != null) ? String.join(",", values.stream().sorted().toList()) : null;
	}

	private static Item item(AuditLogStore.Row row) {
		return new Item(row.id(), row.occurredAt(), row.eventType(), row.category(), row.severity(), row.outcome(),
				actor(row.actorType(), row.actorPersonId(), row.actorAdminId(), row.actorName()), row.targetType(),
				row.targetId(), row.targetName(), row.entityId(), row.changeCount());
	}

	private static Event event(AuditLogStore.EventRow row) {
		return new Event(row.id(), row.chainSeq(), row.recordHash(), row.occurredAt(), row.eventType(), row.category(),
				row.severity(), row.outcome(), row.source(), row.sourceIp(), row.requestId(),
				actor(row.actorType(), row.actorPersonId(), row.actorAdminId(), row.actorName()), row.agentId(),
				row.agentLabel(), row.agentRun(), row.targetType(), row.targetId(), row.entityId(), row.entityName(),
				details(row.details()));
	}

	private static Actor actor(String type, Long personId, UUID adminId, String name) {
		String ref = (personId != null) ? personId.toString() : (adminId != null) ? adminId.toString() : null;
		return new Actor(type, ref, name);
	}

	private static Map<String, Object> details(String json) {
		if (json == null) {
			return null;
		}
		return JsonMapper.shared().readValue(json, new TypeReference<LinkedHashMap<String, Object>>() {
		});
	}

}
