package io.oea.audit;

import jakarta.servlet.http.HttpServletRequest;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.databind.json.JsonMapper;

/**
 * Appends audit events in the caller's transaction (READ COMMITTED, required by the chain
 * trigger). The database assigns all chain values; this class never sets them.
 */
@Component
public class AuditWriter {

	/** MDC key of the request correlation ID, set by the request ID filter. */
	public static final String REQUEST_ID = "requestId";

	private static final String INSERT = """
			INSERT INTO audit.events (event_type, event_category, severity, outcome, source, source_ip, request_id,
			                          actor_type, actor_person_id, actor_admin_id, agent_id, target_type, target_id, details)
			VALUES (?, ?, ?, ?, ?, ?::inet, ?, ?, ?, ?, ?, ?, ?, ?::jsonb)
			RETURNING id, chain_seq, record_hash""";

	private static final String INSERT_FOR_ENTITY = """
			INSERT INTO audit.events (event_type, event_category, severity, outcome, source, source_ip, request_id,
			                          actor_type, actor_person_id, actor_admin_id, agent_id, target_type, target_id, details,
			                          entity_id, entity_name, agent_label, agent_run)
			VALUES (?, ?, ?, ?, ?, ?::inet, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?, ?, ?)
			RETURNING id, chain_seq, record_hash""";

	private static final String INSERT_CHANGE = """
			INSERT INTO audit.event_changes (event_id, property_def_id, property_name, system_field, old_value, new_value)
			VALUES (?, ?, ?, ?, ?, ?)""";

	private static final String INSERT_PROTECTED_CHANGE = """
			INSERT INTO audit.event_changes (event_id, property_def_id, property_name, system_field, value_protection,
			                                 old_value_enc, new_value_enc, key_id)
			VALUES (?, ?, ?, false, 'encrypted', ?, ?, ?)""";

	private final JdbcTemplate jdbc;

	private final JsonMapper json = JsonMapper.shared();

	private static final Logger LOG = LoggerFactory.getLogger(AuditWriter.class);

	private final AuditValueCipher values;

	private final ApplicationEventPublisher publisher;

	private final ModeledPersons persons;

	public AuditWriter(JdbcTemplate jdbc, AuditValueCipher values) {
		this(jdbc, values, null, new ModeledPersons(jdbc));
	}

	@Autowired
	public AuditWriter(JdbcTemplate jdbc, AuditValueCipher values, ApplicationEventPublisher publisher,
			ModeledPersons persons) {
		this.persons = persons;
		this.jdbc = jdbc;
		this.values = values;
		this.publisher = publisher;
	}

	/** Tells the live views about an appended event; a failure of a listener never reaches the write. */
	private void publish(AuditEvent event, Integer entityId) {
		if (this.publisher == null) {
			return;
		}
		try {
			this.publisher.publishEvent(AuditAppended.of(event, entityId));
		}
		catch (RuntimeException ex) {
			LOG.warn("A listener of an appended audit event failed: {}", ex.toString());
		}
	}

	/** Appends the event in the current transaction, or in a new one if none is active. */
	@Transactional(propagation = Propagation.REQUIRED)
	public AppendedLink append(AuditEvent event) {
		return insert(namesRemoved(event), sourceIp(), MDC.get(REQUEST_ID));
	}

	/**
	 * Appends an event about an entity with its changed fields and values in the current
	 * transaction. Values of properties whose visibility mode is not {@code public} at this time
	 * are stored encrypted (REQ-160 AC4, ADR-033 §3; design D4 of us-126-role-restricted-enforcement),
	 * all others in plain text.
	 */
	@Transactional(propagation = Propagation.REQUIRED)
	public AppendedLink append(AuditEvent event, AuditEvent.EntityTarget entity, AuditEvent.Agent agent,
			List<AuditEvent.Change> changes) {
		// the rule of modeled persons applies to every event about an entity (design D7 of us-182-read-audit-log)
		if (!this.persons.personsAmong(List.of(entity.entityId())).isEmpty()) {
			entity = new AuditEvent.EntityTarget(entity.entityId(), null);
			event = ModeledPersons.withoutNames(event);
			changes = ModeledPersons.withoutNames(changes);
		}
		AppendedLink link = this.jdbc.queryForObject(INSERT_FOR_ENTITY,
				(ResultSet rs, int rowNum) -> new AppendedLink(rs.getLong(1), rs.getLong(2), rs.getBytes(3)),
				event.eventType(), event.category().dbValue(), event.severity().dbValue(), event.outcome().dbValue(),
				event.source().dbValue(), sourceIp(), MDC.get(REQUEST_ID), event.actor().type(),
				event.actor().personId(), event.actor().adminId(), event.actor().agentId(), event.targetType(),
				event.targetId(),
				event.details().isEmpty() ? null : this.json.writeValueAsString(event.details()), entity.entityId(),
				entity.entityName(), agent.label(), agent.run());
		publish(event, entity.entityId());
		writeChanges(link, changes);
		return link;
	}

	/**
	 * Appends an event with changed fields and values that is about no entity (its target is the object the event
	 * names, e.g. a solution): the values are stored as for {@link #append(AuditEvent, AuditEvent.EntityTarget,
	 * AuditEvent.Agent, List)}, those of properties that are not public encrypted, but the event is not part of the
	 * history of an entity.
	 */
	@Transactional(propagation = Propagation.REQUIRED)
	public AppendedLink append(AuditEvent event, List<AuditEvent.Change> changes) {
		if (this.persons.namesPerson(event.details())) {
			changes = ModeledPersons.withoutNames(changes);
		}
		AppendedLink link = insert(namesRemoved(event), sourceIp(), MDC.get(REQUEST_ID));
		writeChanges(link, changes);
		return link;
	}

	private void writeChanges(AppendedLink link, List<AuditEvent.Change> changes) {
		if (changes.isEmpty()) {
			return;
		}
		List<UUID> properties = changes.stream()
			.map(AuditEvent.Change::propertyDefId)
			.filter(Objects::nonNull)
			.distinct()
			.toList();
		Set<UUID> restricted = properties.isEmpty() ? Set.of()
				: new HashSet<>(this.jdbc.queryForList(
						"SELECT id FROM property_definitions WHERE id = ANY (?) AND visibility_mode <> 'public'", UUID.class,
						(Object) properties.toArray(UUID[]::new)));
		List<Object[]> plain = new ArrayList<>();
		List<Object[]> encrypted = new ArrayList<>();
		String keyId = restricted.isEmpty() ? null : this.values.currentKeyId();
		for (AuditEvent.Change change : changes) {
			if (change.propertyDefId() != null && restricted.contains(change.propertyDefId())) {
				encrypted.add(new Object[] { link.id(), change.propertyDefId(), change.propertyName(),
						seal(keyId, change.oldValue(), AuditValueCipher.context(link.id(), change.propertyDefId(), true)),
						seal(keyId, change.newValue(), AuditValueCipher.context(link.id(), change.propertyDefId(), false)),
						keyId });
			}
			else {
				plain.add(new Object[] { link.id(), change.propertyDefId(), change.propertyName(), change.systemField(),
						change.oldValue(), change.newValue() });
			}
		}
		if (!plain.isEmpty()) {
			this.jdbc.batchUpdate(INSERT_CHANGE, plain);
		}
		if (!encrypted.isEmpty()) {
			this.jdbc.batchUpdate(INSERT_PROTECTED_CHANGE, encrypted);
		}
	}

	/** One event about an entity with its changes, for {@link #appendAll}. */
	public record EntityEvent(AuditEvent event, AuditEvent.EntityTarget entity, AuditEvent.Agent agent,
			List<AuditEvent.Change> changes) {
	}

	/**
	 * As {@link #append(AuditEvent, AuditEvent.EntityTarget, AuditEvent.Agent, List)} for many events: the events go in
	 * multi-row statements, the changes in batches. The chain links follow the order of the list.
	 */
	@Transactional(propagation = Propagation.REQUIRED)
	public List<AppendedLink> appendAll(List<EntityEvent> original) {
		Set<Integer> people = this.persons.personsAmong(original.stream().map((item) -> item.entity().entityId()).toList());
		List<EntityEvent> events = original.stream()
			.map((item) -> people.contains(item.entity().entityId())
					? new EntityEvent(ModeledPersons.withoutNames(item.event()),
							new AuditEvent.EntityTarget(item.entity().entityId(), null), item.agent(),
							ModeledPersons.withoutNames(item.changes()))
					: item)
			.toList();
		List<AppendedLink> links = new ArrayList<>();
		String ip = sourceIp();
		String requestId = MDC.get(REQUEST_ID);
		int chunk = 500;
		for (int from = 0; from < events.size(); from += chunk) {
			List<EntityEvent> part = events.subList(from, Math.min(events.size(), from + chunk));
			StringBuilder sql = new StringBuilder("""
					INSERT INTO audit.events (event_type, event_category, severity, outcome, source, source_ip, request_id,
					                          actor_type, actor_person_id, actor_admin_id, agent_id, target_type, target_id,
					                          details, entity_id, entity_name, agent_label, agent_run)
					VALUES\s""");
			List<Object> args = new ArrayList<>();
			for (int i = 0; i < part.size(); i++) {
				EntityEvent item = part.get(i);
				AuditEvent event = item.event();
				sql.append((i == 0) ? "" : ", ").append("(?, ?, ?, ?, ?, ?::inet, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?, ?, ?)");
				args.addAll(java.util.Arrays.asList(event.eventType(), event.category().dbValue(), event.severity().dbValue(),
						event.outcome().dbValue(), event.source().dbValue(), ip, requestId, event.actor().type(),
						event.actor().personId(), event.actor().adminId(), event.actor().agentId(), event.targetType(),
						event.targetId(), event.details().isEmpty() ? null : this.json.writeValueAsString(event.details()),
						item.entity().entityId(), item.entity().entityName(), item.agent().label(), item.agent().run()));
			}
			sql.append(" RETURNING id, chain_seq, record_hash");
			links.addAll(this.jdbc.query(sql.toString(),
					(ResultSet rs, int rowNum) -> new AppendedLink(rs.getLong(1), rs.getLong(2), rs.getBytes(3)),
					args.toArray()));
		}
		for (EntityEvent item : events) {
			publish(item.event(), item.entity().entityId());
		}
		List<UUID> properties = events.stream()
			.flatMap((item) -> item.changes().stream())
			.map(AuditEvent.Change::propertyDefId)
			.filter(Objects::nonNull)
			.distinct()
			.toList();
		Set<UUID> restricted = properties.isEmpty() ? Set.of()
				: new HashSet<>(this.jdbc.queryForList(
						"SELECT id FROM property_definitions WHERE id = ANY (?) AND visibility_mode <> 'public'", UUID.class,
						(Object) properties.toArray(UUID[]::new)));
		String keyId = restricted.isEmpty() ? null : this.values.currentKeyId();
		List<Object[]> plain = new ArrayList<>();
		List<Object[]> encrypted = new ArrayList<>();
		for (int i = 0; i < events.size(); i++) {
			AppendedLink link = links.get(i);
			for (AuditEvent.Change change : events.get(i).changes()) {
				if (change.propertyDefId() != null && restricted.contains(change.propertyDefId())) {
					encrypted.add(new Object[] { link.id(), change.propertyDefId(), change.propertyName(),
							seal(keyId, change.oldValue(), AuditValueCipher.context(link.id(), change.propertyDefId(), true)),
							seal(keyId, change.newValue(), AuditValueCipher.context(link.id(), change.propertyDefId(), false)),
							keyId });
				}
				else {
					plain.add(new Object[] { link.id(), change.propertyDefId(), change.propertyName(), change.systemField(),
							change.oldValue(), change.newValue() });
				}
			}
		}
		if (!plain.isEmpty()) {
			this.jdbc.batchUpdate(INSERT_CHANGE, plain);
		}
		if (!encrypted.isEmpty()) {
			this.jdbc.batchUpdate(INSERT_PROTECTED_CHANGE, encrypted);
		}
		return links;
	}

	/** The ciphertext of a value, {@code null} for no value. */
	private byte[] seal(String keyId, String value, String context) {
		return (value != null) ? this.values.encrypt(keyId, value, context) : null;
	}

	/** Appends the event in its own transaction, e.g. for rejections whose business transaction rolls back. */
	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public AppendedLink appendIndependently(AuditEvent event) {
		return append(event);
	}

	/**
	 * Appends an event written outside the request it describes (e.g. a summary of suppressed
	 * events) in its own transaction, with the given source address and without request ID.
	 */
	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public AppendedLink appendIndependently(AuditEvent event, String sourceAddress) {
		return insert(event, sourceAddress, null);
	}

	/** The event without the names of modeled persons its details hold. */
	private AuditEvent namesRemoved(AuditEvent event) {
		return this.persons.namesPerson(event.details()) ? ModeledPersons.withoutNames(event) : event;
	}

	private AppendedLink insert(AuditEvent event, String sourceAddress, String requestId) {
		AppendedLink link = insertRow(event, sourceAddress, requestId);
		publish(event, null);
		return link;
	}

	private AppendedLink insertRow(AuditEvent event, String sourceAddress, String requestId) {
		return this.jdbc.queryForObject(INSERT, (ResultSet rs, int rowNum) -> new AppendedLink(rs.getLong(1),
				rs.getLong(2), rs.getBytes(3)), event.eventType(), event.category().dbValue(),
				event.severity().dbValue(), event.outcome().dbValue(), event.source().dbValue(), sourceAddress,
				requestId, event.actor().type(), event.actor().personId(), event.actor().adminId(),
				event.actor().agentId(), event.targetType(), event.targetId(),
				event.details().isEmpty() ? null : this.json.writeValueAsString(event.details()));
	}

	/** Source address of the current request, {@code null} outside a request. */
	static String sourceIp() {
		if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
			HttpServletRequest request = attributes.getRequest();
			return request.getRemoteAddr();
		}
		return null;
	}

}
