package io.oea.app.entity;

import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.Sessions;
import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import io.oea.core.entity.EntityStore;
import io.oea.core.entity.EntityStore.FieldChange;
import io.oea.core.entity.EntityStore.Fields;
import io.oea.core.entity.EntityStore.StoredEntity;
import io.oea.core.entity.PropertyValueStore;
import io.oea.core.entity.TypedValue;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Creates and changes validated entities in the caller's transaction (design D3, D5, D6):
 * version 1 on create, the next version with the previous values of the changed fields on
 * change, nothing for an unchanged write; one audit event per written entity, appended last.
 */
@Service
public class EntityWriter {

	private final EntityStore store;

	private final PropertyValueStore values;

	private final AuditWriter audit;

	private final Clock clock;

	public EntityWriter(EntityStore store, PropertyValueStore values, AuditWriter audit, Clock clock) {
		this.store = store;
		this.values = values;
		this.audit = audit;
		this.clock = clock;
	}

	/**
	 * Correlation of the writes of one request: batch ID and the informational agent fields; a
	 * restore names its target version and reason (us-101-entity-restore D2). A dry run is rolled back by
	 * its caller and appends no audit event, so that its writes do not hold the audit chain (us-141-batch-dry-run D2).
	 */
	public record WriteContext(UUID batchId, AuditEvent.Agent agent, EntityStore.Restore restore, boolean dryRun) {

		public WriteContext(UUID batchId, AuditEvent.Agent agent) {
			this(batchId, agent, null, false);
		}

		static WriteContext ofDryRun(AuditEvent.Agent agent) {
			return new WriteContext(UUID.randomUUID(), agent, null, true);
		}

		/** The context of a restore to {@code fromVersion}; {@code fields} of a partial one, else {@code null}. */
		public static WriteContext restore(int fromVersion, String reason, List<String> fields) {
			return new WriteContext(UUID.randomUUID(), AuditEvent.Agent.NONE,
					new EntityStore.Restore(fromVersion, reason, fields), false);
		}

	}

	public enum Status {

		CREATED, UPDATED, UNCHANGED

	}

	public record Written(Status status, int entityId, int version) {
	}

	/** The fixed source and target of a connection (us-036-connection-metatypes D1, D4). */
	public record Endpoints(int sourceId, int targetId) {
	}

	/**
	 * Writes a valid entity.
	 *
	 * @param existing the stored entity (locked by the caller), {@code null} to create one
	 * @param stored its stored property values
	 */
	public Written write(OeaPrincipal principal, EntityValidator.Checked checked, StoredEntity existing,
			Map<UUID, TypedValue> stored, WriteContext context) {
		return write(principal, checked, existing, stored, context, null);
	}

	/**
	 * Writes a valid entity or, with endpoints, a valid connection; a new connection stores its
	 * endpoints, an existing one keeps them (the caller has checked that they are unchanged).
	 */
	public Written write(OeaPrincipal principal, EntityValidator.Checked checked, StoredEntity existing,
			Map<UUID, TypedValue> stored, WriteContext context, Endpoints endpoints) {
		if (!checked.valid()) {
			throw new IllegalArgumentException("entity is not valid");
		}
		Instant now = this.clock.instant();
		Fields fields = checked.fields();
		Map<UUID, String> names = new HashMap<>();
		checked.metatype().mappings().forEach((id, mapping) -> names.put(id, mapping.definition().name()));
		List<AuditEvent.Change> changes = new ArrayList<>();
		if (existing == null) {
			int id = this.store.create(fields, checked.values(), principal.personId(), now);
			if (endpoints != null) {
				this.store.insertConnection(id, endpoints.sourceId(), endpoints.targetId());
			}
			changes.add(new AuditEvent.Change(null, "name", true, null, fields.name()));
			changes.add(new AuditEvent.Change(null, "description", true, null, fields.description()));
			changes.add(new AuditEvent.Change(null, "is_logical", true, null, Boolean.toString(fields.logical())));
			checked.values()
				.forEach((definition, value) -> changes
					.add(new AuditEvent.Change(definition, names.get(definition), false, null, value.asText())));
			audit("entity.created", principal, checked, id, 1, context, changes, endpoints);
			return new Written(Status.CREATED, id, 1);
		}
		List<FieldChange> fieldChanges = new ArrayList<>();
		compare(fieldChanges, "name", existing.name(), fields.name());
		compare(fieldChanges, "description", existing.description(), fields.description());
		compare(fieldChanges, "is_logical", Boolean.toString(existing.logical()), Boolean.toString(fields.logical()));
		Map<UUID, TypedValue> newValues = new LinkedHashMap<>();
		Set<UUID> definitions = new HashSet<>(stored.keySet());
		definitions.addAll(checked.values().keySet());
		for (UUID definition : definitions) {
			TypedValue after = checked.values().get(definition);
			if (!Objects.equals(stored.get(definition), after)) {
				newValues.put(definition, after);
			}
		}
		if (fieldChanges.isEmpty() && newValues.isEmpty()) {
			return new Written(Status.UNCHANGED, existing.id(), existing.version());
		}
		int version = this.store.update(existing, fields, fieldChanges, stored, newValues, principal.personId(), now,
				context.restore());
		// a value clears the mark of a missing mandatory property (us-032-metatype-editing D7)
		this.values.clearMarks(existing.id(), checked.values().keySet());
		fieldChanges.forEach((change) -> changes
			.add(new AuditEvent.Change(null, change.field(), true, change.oldValue(), change.newValue())));
		newValues.forEach((definition, value) -> {
			TypedValue before = stored.get(definition);
			changes.add(new AuditEvent.Change(definition,
					names.getOrDefault(definition, definition.toString()), false,
					(before != null) ? before.asText() : null, (value != null) ? value.asText() : null));
		});
		audit((context.restore() != null) ? "entity.restored" : "entity.updated", principal, checked, existing.id(),
				version, context, changes, endpoints);
		return new Written(Status.UPDATED, existing.id(), version);
	}

	private void audit(String eventType, OeaPrincipal principal, EntityValidator.Checked checked, int entityId,
			int version, WriteContext context, List<AuditEvent.Change> changes, Endpoints endpoints) {
		if (context.dryRun()) {
			return;
		}
		AuditWriter.EntityEvent event = auditOf(eventType, principal, checked, entityId, version, context, changes, endpoints);
		this.audit.append(event.event(), event.entity(), event.agent(), event.changes());
	}

	private AuditWriter.EntityEvent auditOf(String eventType, OeaPrincipal principal, EntityValidator.Checked checked,
			int entityId, int version, WriteContext context, List<AuditEvent.Change> changes, Endpoints endpoints) {
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("batchId", context.batchId().toString());
		details.put("metatypeId", checked.metatype().id().toString());
		if (endpoints != null) {
			details.put("sourceEntityId", endpoints.sourceId());
			details.put("targetEntityId", endpoints.targetId());
		}
		if (checked.fields().externalId() != null) {
			details.put("externalId", checked.fields().externalId());
		}
		details.put("version", version);
		if (context.restore() != null) {
			details.put("restoredFromVersion", context.restore().fromVersion());
			if (context.restore().reason() != null) {
				details.put("reason", context.restore().reason());
			}
			if (context.restore().fields() != null) {
				details.put("restoredFields", context.restore().fields());
			}
		}
		// ADR-033 §3: the audit writer leaves the name of a modeled person out (ModeledPersons)
		String entityName = checked.fields().name();
		return new AuditWriter.EntityEvent(new AuditEvent(eventType, AuditEvent.Category.CHANGE, AuditEvent.Severity.INFO,
				AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API, Sessions.actor(principal), "entity",
				Integer.toString(entityId), details), new AuditEvent.EntityTarget(entityId, entityName), context.agent(), changes);
	}

	/** An existing entity to write with {@link #writeAll}. */
	public record UpdateItem(EntityValidator.Checked checked, StoredEntity existing, Map<UUID, TypedValue> stored) {
	}

	/**
	 * Writes valid, existing entities as {@link #write} does, with the statements of all entities sent as batches
	 * (a restore of a diagram changes thousands of entities in one transaction). Not for a restore of a version.
	 */
	public List<Written> writeAll(OeaPrincipal principal, List<UpdateItem> items, WriteContext context) {
		if (context.restore() != null) {
			throw new IllegalArgumentException("a restore of a version is written one by one");
		}
		Instant now = this.clock.instant();
		List<Written> written = new ArrayList<>();
		List<EntityStore.UpdateRow> rows = new ArrayList<>();
		List<List<AuditEvent.Change>> changed = new ArrayList<>();
		List<UpdateItem> updated = new ArrayList<>();
		Map<Integer, Set<UUID>> properties = new LinkedHashMap<>();
		for (UpdateItem item : items) {
			EntityValidator.Checked checked = item.checked();
			if (!checked.valid()) {
				throw new IllegalArgumentException("entity is not valid");
			}
			StoredEntity existing = item.existing();
			Fields fields = checked.fields();
			Map<UUID, String> names = new HashMap<>();
			checked.metatype().mappings().forEach((id, mapping) -> names.put(id, mapping.definition().name()));
			List<FieldChange> fieldChanges = new ArrayList<>();
			compare(fieldChanges, "name", existing.name(), fields.name());
			compare(fieldChanges, "description", existing.description(), fields.description());
			compare(fieldChanges, "is_logical", Boolean.toString(existing.logical()), Boolean.toString(fields.logical()));
			Map<UUID, TypedValue> newValues = new LinkedHashMap<>();
			Set<UUID> definitions = new HashSet<>(item.stored().keySet());
			definitions.addAll(checked.values().keySet());
			for (UUID definition : definitions) {
				TypedValue after = checked.values().get(definition);
				if (!Objects.equals(item.stored().get(definition), after)) {
					newValues.put(definition, after);
				}
			}
			if (fieldChanges.isEmpty() && newValues.isEmpty()) {
				written.add(new Written(Status.UNCHANGED, existing.id(), existing.version()));
				continue;
			}
			List<AuditEvent.Change> changes = new ArrayList<>();
			fieldChanges.forEach((change) -> changes
				.add(new AuditEvent.Change(null, change.field(), true, change.oldValue(), change.newValue())));
			newValues.forEach((definition, value) -> {
				TypedValue before = item.stored().get(definition);
				changes.add(new AuditEvent.Change(definition, names.getOrDefault(definition, definition.toString()), false,
						(before != null) ? before.asText() : null, (value != null) ? value.asText() : null));
			});
			rows.add(new EntityStore.UpdateRow(existing, fields, fieldChanges, item.stored(), newValues));
			changed.add(changes);
			updated.add(item);
			properties.put(existing.id(), checked.values().keySet());
			written.add(null);
		}
		if (rows.isEmpty()) {
			return written;
		}
		List<Integer> versions = this.store.updateAll(rows, principal.personId(), now);
		// a value clears the mark of a missing mandatory property (us-032-metatype-editing D7)
		this.values.clearMarks(properties);
		List<AuditWriter.EntityEvent> events = new ArrayList<>();
		for (int i = 0; i < rows.size(); i++) {
			UpdateItem item = updated.get(i);
			events.add(auditOf("entity.updated", principal, item.checked(), item.existing().id(), versions.get(i), context,
					changed.get(i), null));
		}
		if (!context.dryRun()) {
			this.audit.appendAll(events);
		}
		int next = 0;
		for (int i = 0; i < written.size(); i++) {
			if (written.get(i) == null) {
				written.set(i, new Written(Status.UPDATED, updated.get(next).existing().id(), versions.get(next)));
				next++;
			}
		}
		return written;
	}

	private static void compare(List<FieldChange> changes, String field, String before, String after) {
		if (!Objects.equals(before, after)) {
			changes.add(new FieldChange(field, before, after));
		}
	}

}
