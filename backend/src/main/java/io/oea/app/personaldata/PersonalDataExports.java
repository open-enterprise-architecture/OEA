package io.oea.app.personaldata;

import io.oea.app.catalog.CatalogQueryTimeoutException;
import io.oea.app.metamodel.OverrideAccessAudit;
import io.oea.app.metamodel.PropertyAccess;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.Sessions;
import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import io.oea.core.personaldata.PersonalDataStore;
import io.oea.core.personaldata.PersonalDataStore.Subject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.zip.GZIPOutputStream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.json.JsonMapper;

/**
 * The export of everything OEA stores about a person as one JSON file (US-185, REQ-189 AC1; design D2 to D7 of
 * us-185-export-personal-data). The file is complete or there is none: all rows come from one state of the database and
 * are written compressed into memory. The permissions are checked by the contract before a method is called.
 */
@Service
public class PersonalDataExports {

	/** The most exports built at the same time per backend instance. */
	public static final int MAX_CONCURRENT = 2;

	/** The time an export may take in total. */
	public static final Duration MAX_DURATION = Duration.ofSeconds(50);

	/** The most persons of a search. */
	public static final int MAX_ELEMENTS = 50;

	/** The shortest and the longest text of a search, after trimming. */
	static final int MIN_SEARCH = 2;

	static final int MAX_SEARCH = 100;

	private static final List<String> NOTES = List.of(
			"Other persons appear as person-<id>, elements that stand for them as person-element-<id>, the local system admin account as system-admin; self is the person this file is about.",
			"Passwords, secrets, keys and tokens are stored only as hashes or encrypted and are not part of this file.",
			"Free text (notes, comments, reasons, descriptions, documentation) is exported as written and can name other persons.",
			"A value marked with restricted exists, but the person who exported this file may not read it.");

	private final PersonalDataStore store;

	private final PropertyAccess access;

	private final OverrideAccessAudit overrideAudit;

	private final AuditWriter audit;

	private final TransactionTemplate reads;

	private final Clock clock;

	private final Duration maxDuration;

	private final Semaphore slots;

	@Autowired
	PersonalDataExports(PersonalDataStore store, PropertyAccess access, OverrideAccessAudit overrideAudit,
			AuditWriter audit, PlatformTransactionManager transactionManager, Clock clock) {
		this(store, access, overrideAudit, audit, transactionManager, clock, MAX_DURATION, MAX_CONCURRENT);
	}

	/** The limits are injectable for tests; the constants above are the ones in operation. */
	PersonalDataExports(PersonalDataStore store, PropertyAccess access, OverrideAccessAudit overrideAudit,
			AuditWriter audit, PlatformTransactionManager transactionManager, Clock clock, Duration maxDuration,
			int concurrent) {
		this.store = store;
		this.access = access;
		this.overrideAudit = overrideAudit;
		this.audit = audit;
		this.reads = new TransactionTemplate(transactionManager);
		this.reads.setReadOnly(true);
		this.reads.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
		this.clock = clock;
		this.maxDuration = maxDuration;
		this.slots = new Semaphore(concurrent);
	}

	/** The file, compressed with gzip. */
	public record Export(String filename, byte[] compressed) {
	}

	/** A person of the architecture without an account. */
	public record FoundPerson(int entityId, String name, String typeName, boolean deleted) {
	}

	/** The persons found and whether there are more. */
	public record Found(List<FoundPerson> items, boolean more) {
	}

	/** The time limit was exceeded between two rows. */
	private static final class LimitExceeded extends RuntimeException {

		private static final long serialVersionUID = 1L;

		LimitExceeded() {
			super("Export above its time limit", null, false, false);
		}

	}

	/** The property values read through an override role, to be audited after the read. */
	private static final class Overrides {

		private final Map<UUID, String> names = new LinkedHashMap<>();

		private final Map<UUID, Collection<Integer>> entities = new LinkedHashMap<>();

	}

	/**
	 * Exports the data of the person of a human account.
	 * @throws NoSuchElementException for an unknown ID and for a service account (404)
	 */
	public Export ofAccount(OeaPrincipal principal, long personId) {
		return export(principal, () -> this.store.account(personId), "person", Long.toString(personId),
				principal.type() == OeaPrincipal.Type.PERSON && personId == principal.personId());
	}

	/**
	 * Exports the data of a person of the architecture.
	 * @throws NoSuchElementException for an unknown ID and for an element that is no person (404)
	 */
	public Export ofElement(OeaPrincipal principal, int entityId) {
		return export(principal, () -> this.store.element(entityId), "entity", Integer.toString(entityId), false);
	}

	/**
	 * Exports the data of the caller.
	 * @throws NoPersonException for a principal that is no person (403)
	 */
	public Export own(OeaPrincipal principal) {
		if (principal.type() != OeaPrincipal.Type.PERSON) {
			throw new NoPersonException();
		}
		return ofAccount(principal, principal.personId());
	}

	/** The persons without an account whose name contains the text. */
	@Transactional(readOnly = true)
	public Found search(String text) {
		String trimmed = (text != null) ? text.strip() : "";
		int length = trimmed.codePointCount(0, trimmed.length());
		if (length < MIN_SEARCH || length > MAX_SEARCH) {
			throw new InvalidPersonSearchException();
		}
		List<FoundPerson> found = this.store.elements(trimmed, MAX_ELEMENTS + 1)
			.stream()
			.map((item) -> new FoundPerson(item.entityId(), item.name(), item.typeName(), item.deleted()))
			.toList();
		boolean more = found.size() > MAX_ELEMENTS;
		return new Found(more ? found.subList(0, MAX_ELEMENTS) : found, more);
	}

	private Export export(OeaPrincipal principal, Supplier<Optional<Subject>> lookup, String targetType,
			String targetId, boolean own) {
		if (!this.slots.tryAcquire()) {
			throw new PersonalDataExportBusyException();
		}
		try {
			Instant started = this.clock.instant();
			PropertyAccess.Snapshot snapshot = this.access.of(principal);
			Overrides overrides = new Overrides();
			byte[] file = read(() -> {
				limit(started);
				Subject subject = lookup.get().orElseThrow(() -> new NoSuchElementException("no person " + targetId));
				return new File(snapshot, subject, overrides, started).write();
			});
			this.overrideAudit.append(principal, "personal-data", 0, targetType, targetId, overrides.names,
					overrides.entities, Map.of("export", true));
			this.audit.appendIndependently(new AuditEvent("person.data-exported", AuditEvent.Category.ACCESS,
					AuditEvent.Severity.INFO, AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API,
					Sessions.actor(principal), targetType, targetId, Map.of("own", own)));
			String date = started.atOffset(ZoneOffset.UTC).toLocalDate().toString();
			String id = "entity".equals(targetType) ? "element-" + targetId : targetId;
			return new Export("personal-data-" + id + "-" + date + ".json", file);
		}
		finally {
			this.slots.release();
		}
	}

	private byte[] read(Supplier<byte[]> work) {
		try {
			return this.reads.execute((status) -> work.get());
		}
		catch (LimitExceeded ex) {
			throw new CatalogQueryTimeoutException(ex);
		}
		catch (DataAccessException ex) {
			if (PersonalDataStore.cancelled(ex)) {
				throw new CatalogQueryTimeoutException(ex);
			}
			throw ex;
		}
	}

	private long remaining(Instant started) {
		long remaining = this.maxDuration.minus(Duration.between(started, this.clock.instant())).toMillis();
		if (remaining < 1) {
			throw new LimitExceeded();
		}
		return remaining;
	}

	private void limit(Instant started) {
		this.store.limitStatements(remaining(started));
	}

	/** A query of the store. */
	private interface Query extends BiConsumer<Subject, Consumer<Map<String, Object>>> {
	}

	/** One file while it is written. */
	private final class File {

		private final PropertyAccess.Snapshot snapshot;

		private final Subject subject;

		private final Overrides overrides;

		private final Instant started;

		private JsonGenerator json;

		File(PropertyAccess.Snapshot snapshot, Subject subject, Overrides overrides, Instant started) {
			this.snapshot = snapshot;
			this.subject = subject;
			this.overrides = overrides;
			this.started = started;
		}

		byte[] write() {
			ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			try (GZIPOutputStream compressed = new GZIPOutputStream(bytes);
					JsonGenerator generator = JsonMapper.shared()
						.writerWithDefaultPrettyPrinter()
						.createGenerator(compressed)) {
				this.json = generator;
				content();
			}
			catch (IOException ex) {
				throw new UncheckedIOException(ex);
			}
			return bytes.toByteArray();
		}

		private void content() {
			this.json.writeStartObject();
			this.json.writeStringProperty("format", "oea-personal-data");
			this.json.writeNumberProperty("formatVersion", 1);
			this.json.writeStringProperty("exportedAt", this.started.toString());
			this.json.writeName("notes");
			this.json.writePOJO(NOTES);
			PersonalDataStore store = PersonalDataExports.this.store;
			boolean account = this.subject.personId() != null;
			if (account) {
				member("account", store::account);
				list("identities", store::identities);
				list("credentials", store::credentials);
				list("roleAssignments", store::roleAssignments);
				list("approvalRequests", store::approvalRequests);
				list("sessions", store::sessions);
				list("notifications", store::notifications);
			}
			if (this.subject.entityId() != null) {
				this.json.writeObjectPropertyStart("architecture");
				member("element", store::element);
				list("values", store::values);
				list("connections", store::connections);
				list("referencedBy", store::referencedBy);
				list("shownIn", store::shownIn);
				list("documentation", store::documentation);
				list("solutionChanges", store::solutionChanges);
				list("solutionValues", store::solutionValues);
				list("fieldHistory", store::fieldHistory);
				list("valueHistory", store::valueHistory);
				this.json.writeEndObject();
			}
			if (account) {
				this.json.writeObjectPropertyStart("texts");
				list("notes", store::notes);
				list("comments", store::comments);
				list("mentions", store::mentions);
				this.json.writeEndObject();
				list("references", store::references);
				list("auditEvents", store::auditEvents);
				list("auditEventsAboutPerson", store::auditEventsAboutPerson);
			}
			this.json.writeEndObject();
		}

		private void member(String name, Query query) {
			this.json.writeName(name);
			run(query);
		}

		private void list(String name, Query query) {
			this.json.writeArrayPropertyStart(name);
			run(query);
			this.json.writeEndArray();
		}

		private void run(Query query) {
			limit(this.started);
			int[] count = { 0 };
			query.accept(this.subject, (row) -> {
				if (++count[0] % 1000 == 0) {
					remaining(this.started);
				}
				this.json.writePOJO(visible(row));
			});
		}

		/** The row without its value and everything that would tell it, if the caller may not read it (design D5). */
		private Map<String, Object> visible(Map<String, Object> row) {
			Integer entity = (Integer) row.remove(PersonalDataStore.ENTITY);
			UUID property = (UUID) row.remove(PersonalDataStore.PROPERTY);
			if (property == null) {
				return row;
			}
			if (!this.snapshot.readableFor(property, entity)) {
				Map<String, Object> restricted = new LinkedHashMap<>();
				for (String kept : List.of("connectionId", "changeId", "version", "property")) {
					if (row.containsKey(kept)) {
						restricted.put(kept, row.get(kept));
					}
				}
				restricted.put("restricted", true);
				return restricted;
			}
			if (this.snapshot.throughOverrideFor(property, entity)) {
				this.overrides.names.put(property, (String) row.get("property"));
				this.overrides.entities.computeIfAbsent(property, (id) -> new TreeSet<>()).add(entity);
			}
			return row;
		}

	}

}
