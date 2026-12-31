package io.oea.app.solution;

import io.oea.app.entity.EntityBlocks;
import io.oea.app.shared.Versions;
import io.oea.core.documentation.SolutionDocumentStore;
import io.oea.core.shared.RowVersions;
import io.oea.core.solution.DeltaStore;
import io.oea.core.solution.DeltaValueStore;
import io.oea.core.solution.SnapshotStore;
import io.oea.core.solution.SolutionStore;
import io.oea.app.entity.EntityInput;
import io.oea.app.entity.ImportedEntities;
import io.oea.app.entity.ImportedReadOnlyException;
import io.oea.app.entity.EntityValidator;
import io.oea.app.entity.Issue;
import io.oea.app.entity.MetatypeRules;
import io.oea.app.entity.PropertyWriteAccess;
import io.oea.app.metamodel.PropertyAccess;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.PermissionDeniedException;
import io.oea.app.security.Sessions;
import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import io.oea.core.entity.EntityStore;
import io.oea.core.entity.EntityStore.StoredEntity;
import io.oea.core.entity.LabeledValue;
import io.oea.core.entity.MetatypeRuleStore;
import io.oea.core.entity.PropertyValueStore;
import io.oea.core.entity.TypedValue;
import io.oea.core.metamodel.BuiltInMetatypes;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The entity deltas of a solution in project mode (US-040, US-041, US-042, REQ-040; design D2–D8 of
 * us-040-entity-deltas, D2–D5 of us-041-modified-delta). A delta {@code new} is checked like the
 * write of a new entity and writes no entity before the go-live (S14); {@code modified} changes an
 * entity of the baseline, checked like its update, with the before values recorded from the
 * catalog; {@code retiring} names an entity of the baseline. The permissions are checked from the
 * contract.
 */
@Service
public class SolutionDeltas {

	static final String DUPLICATE = "A delta already exists for this entity in this solution";

	static final String NOT_IN_LANDSCAPE = "Entity not found in the current landscape";

	static final String NOTHING_CHANGES = "The delta changes nothing.";

	private static final Set<String> COMPLETED = Set.of("implemented", "archived");

	private static final String NAME = "name";

	private static final String DESCRIPTION = "description";

	private final DeltaStore deltaStore;

	private final DeltaValueStore deltaValues;

	private final SolutionStore solutionStore;

	private final MetatypeRuleStore ruleStore;

	private final EntityStore store;

	private final PropertyWriteAccess writeAccess;

	private final PropertyAccess readAccess;

	private final AuditWriter audit;

	private final Clock clock;

	private final EntityBlocks blocks;

	private final SnapshotStore snapshots;

	private final SolutionLandscape landscape;

	private final SolutionDocumentStore documents;

	private final Versions versions;

	private final SolutionDeltaReads reads;

	private final ImportedEntities imported;

	SolutionDeltas(DeltaStore deltaStore, DeltaValueStore deltaValues, SolutionStore solutionStore,
			MetatypeRuleStore ruleStore, EntityStore store, PropertyWriteAccess writeAccess, PropertyAccess readAccess,
			AuditWriter audit, Clock clock, EntityBlocks blocks,
			SnapshotStore snapshots, SolutionLandscape landscape, SolutionDocumentStore documents, Versions versions,
			SolutionDeltaReads reads, ImportedEntities imported) {
		this.imported = imported;
		this.reads = reads;
		this.versions = versions;
		this.documents = documents;
		this.landscape = landscape;
		this.blocks = blocks;
		this.snapshots = snapshots;
		this.deltaStore = deltaStore;
		this.deltaValues = deltaValues;
		this.solutionStore = solutionStore;
		this.ruleStore = ruleStore;
		this.store = store;
		this.writeAccess = writeAccess;
		this.readAccess = readAccess;
		this.audit = audit;
		this.clock = clock;
	}

	/** The type of a delta. */
	public enum Type {

		NEW("new"), MODIFIED("modified"), RETIRING("retiring");

		private final String value;

		Type(String value) {
			this.value = value;
		}

		public String value() {
			return this.value;
		}

		static Type of(String value) {
			for (Type type : values()) {
				if (type.value.equals(value)) {
					return type;
				}
			}
			throw new IllegalArgumentException(value);
		}

	}

	/** A delta to capture; the fields that do not belong to its type must be absent. */
	public record NewDelta(Type type, Integer entityId, UUID metatypeId, String name, String description,
			List<EntityInput.PropertyInput> properties) {

		public NewDelta {
			properties = (properties != null) ? List.copyOf(properties) : List.of();
		}

	}

	/** The intended changes of a delta {@code modified} (replace semantics on an edit). */
	public record Modification(String name, String description, List<EntityInput.PropertyInput> properties) {

		public Modification {
			properties = (properties != null) ? List.copyOf(properties) : List.of();
		}

	}

	/** A typed value in the app layer: exactly one component is set. */
	public record Typed(String text, Long integer, Boolean bool, LocalDate date, String enumValue,
			Reference reference) {

		/** The value with the label of its reference target, or {@code null} for no value. */
		static Typed of(LabeledValue labeled) {
			return (labeled != null) ? of(labeled.value(), labeled.referenceName(), labeled.referenceAbbreviation())
					: null;
		}

		static Typed of(TypedValue value, String referenceName, String referenceAbbreviation) {
			if (value == null) {
				return null;
			}
			Reference reference = (value.reference() != null)
					? new Reference(value.reference(), referenceName, referenceAbbreviation) : null;
			return new Typed(value.text(), value.integer(), value.bool(), value.date(), value.enumValue(), reference);
		}

	}

	/**
	 * A value of an entity or of a delta {@code new}; {@code typed} is {@code null} when
	 * {@code redacted}, because the reader may not read it, and for no value.
	 */
	public record Value(UUID propertyDefId, String propertyName, String dataType, boolean redacted, Typed typed) {

		/** The same value without its content, for a reader who may not read it. */
		Value redact() {
			return new Value(this.propertyDefId, this.propertyName, this.dataType, true, null);
		}

		static Value of(PropertyValueStore.NamedValue named) {
			return new Value(named.propertyDefId(), named.propertyName(), named.dataType(), false,
					Typed.of(named.value()));
		}

	}

	/**
	 * A change of a delta {@code modified}: {@code field} is {@code name}, {@code description} or
	 * {@code property}; {@code before} and {@code after} are {@code null} for no value and when
	 * {@code redacted}.
	 */
	public record Change(String field, UUID propertyDefId, String propertyName, String dataType, boolean redacted,
			Typed before, Typed after, Actor editedBy) {
	}

	/**
	 * The person who last set one field of a delta {@code new}: {@code field} is {@code name},
	 * {@code description} or {@code property}; {@code propertyDefId} is set for a property only.
	 */
	public record FieldEditor(String field, UUID propertyDefId, Actor lastEditedBy) {
	}

	/** A person with the name the readers see. */
	public record Actor(long id, String name) {
	}

	/** The target of a reference value. */
	public record Reference(int id, String name, String metatypeAbbreviation) {
	}

	/**
	 * A captured delta; for {@code modified} and {@code retiring} the current name and metatype, and
	 * the conflicts with other active solutions (US-044). {@code entityDeleted} marks a deletion
	 * conflict: the entity of a delta of an active solution is deleted in the repository.
	 */
	public record Delta(UUID id, Type type, Integer entityId, String name, UUID metatypeId, String metatypeName,
			String description, List<Value> properties, List<Change> changes,
			List<SolutionConflicts.Conflict> conflicts, Instant createdAt, Instant updatedAt, boolean entityDeleted,
			int documentsInOtherSolutions, Actor lastEditedBy, int version, Actor createdBy,
			List<FieldEditor> fieldEditors) {
	}

	/** A computed change before it is stored: a system field or a property, with typed values. */
	private record Computed(String systemField, UUID propertyDefId, String label, TypedValue before,
			TypedValue after, Long editedBy) {

		Computed(String systemField, UUID propertyDefId, String label, TypedValue before, TypedValue after) {
			this(systemField, propertyDefId, label, before, after, null);
		}

		Computed by(Long person) {
			return new Computed(this.systemField, this.propertyDefId, this.label, this.before, this.after, person);
		}

		String key() {
			return (this.systemField != null) ? this.systemField : this.propertyDefId.toString();
		}

	}

	/**
	 * Captures a delta and audits {@code solution.delta-added}.
	 *
	 * @throws NoSuchElementException for an unknown solution (404)
	 * @throws SolutionCompletedException for an implemented or archived solution (409)
	 * @throws PermissionDeniedException for a restricted value without write access, or an account
	 * that is not a person (403)
	 * @throws InvalidSolutionException for a delta that violates a rule (422)
	 */
	@Transactional
	public Delta create(OeaPrincipal principal, UUID solutionId, NewDelta input) {
		requireOpen(lockSolution(solutionId));
		Long person = principal.personId();
		if (person == null) {
			throw new PermissionDeniedException();
		}
		boolean importedEntity = input.type() != Type.NEW && input.entityId() != null
				&& this.imported.isImported(input.entityId());
		if (importedEntity && input.type() == Type.RETIRING) {
			// an imported entity is not retired; the 422 comes before the open issues (design D5 of us-108-sbb-governance-protection)
			this.imported.reject(input.entityId(), "entityId");
		}
		if (input.type() != Type.NEW && input.entityId() != null && !importedEntity) {
			// an entity with open issues of a solution gets no new modification or retirement (US-153 AC1)
			this.blocks.check(principal, List.of(input.entityId()));
		}
		Map<UUID, TypedValue> values = Map.of();
		List<Computed> changes = List.of();
		switch (input.type()) {
			case NEW -> values = checkNew(principal, solutionId, input);
			case RETIRING -> checkRetiring(input);
			case MODIFIED -> {
				if (input.metatypeId() != null) {
					throw new InvalidSolutionException(List.of(new Issue("metatypeId", "NOT_SUPPORTED",
							"A modified delta keeps the metatype of its entity.")));
				}
				changes = computeChanges(principal, solutionId, input.entityId(),
						new Modification(input.name(), input.description(), input.properties()), Map.of(), false,
						false);
			}
		}
		if (importedEntity) {
			this.blocks.check(principal, List.of(input.entityId()));
		}
		UUID id = UUID.randomUUID();
		boolean isNew = input.type() == Type.NEW;
		// asked before the insert: a failed insert leaves the transaction unusable
		UUID existing = existingDelta(solutionId, input, isNew);
		if (existing != null) {
			throw new InvalidSolutionException(List.of(new Issue(isNew ? NAME : "entityId", "DELTA_EXISTS", DUPLICATE)),
					existing);
		}
		try {
			this.deltaStore.insert(id, solutionId, input.type().value(), input.entityId(),
					isNew ? input.metatypeId() : null, isNew ? input.name() : null,
					isNew ? ((input.description() != null) ? input.description() : "") : null, person,
					isNew ? person : null,
					(isNew && input.description() != null && !input.description().isEmpty()) ? person : null);
		}
		catch (DuplicateKeyException ex) {
			// a concurrent capture that committed between the question and the insert
			throw new InvalidSolutionException(List.of(new Issue(isNew ? NAME : "entityId", "DELTA_EXISTS", DUPLICATE)),
					null);
		}
		// the person is named at a value the request sent, not at a default the validator added (design D3 of us-177)
		Set<UUID> sentValues = new HashSet<>();
		input.properties()
			.stream()
			.filter((property) -> property.value() != null && !property.value().isEmpty())
			.forEach((property) -> sentValues.add(property.propertyDefId()));
		values.forEach((definition, value) -> this.deltaValues.insertValue(id, null, definition, null, value,
				sentValues.contains(definition) ? person : null));
		changes.forEach((change) -> this.deltaValues.insertValue(id, change.systemField(), change.propertyDefId(), change.before(),
				change.after(), person));
		Delta delta = this.reads.read(solutionId, id, this.readAccess.of(principal)).get(0);
		List<AuditEvent.Change> recorded = (delta.type() == Type.NEW) ? newDeltaChanges(delta, false)
				: auditChanges(List.of(), changes);
		this.audit.append(event("solution.delta-added", principal, solutionId, delta, recorded), recorded);
		return delta;
	}

	/**
	 * Replaces the changes of a delta {@code modified} (design D3 of us-041-modified-delta) or the content of a delta
	 * {@code new} (US-177, design D1 of us-177-edit-proposed-entity) and audits {@code solution.delta-updated}. The
	 * solution is locked {@code FOR SHARE} before the delta, so that a go-live and the write do not overlap (design D5).
	 *
	 * @throws NoSuchElementException for an unknown solution or a delta of another solution (404)
	 * @throws SolutionCompletedException for an implemented or archived solution (409)
	 * @throws PermissionDeniedException for a restricted value without write access (403)
	 * @throws InvalidSolutionException for a delta {@code retiring} or a change that violates a rule (422)
	 */
	@Transactional
	public Delta update(OeaPrincipal principal, UUID solutionId, UUID deltaId, Long expectedVersion,
			Modification input) {
		String status = lockSolution(solutionId);
		Optional<DeltaStore.Locked> locked = this.deltaStore.lock(deltaId, solutionId);
		if (locked.isEmpty()) {
			throw new NoSuchElementException("delta " + deltaId);
		}
		Long person = principal.personId();
		if (person == null) {
			throw new PermissionDeniedException();
		}
		this.versions.check(RowVersions.Row.DELTA, deltaId, "delta", expectedVersion);
		requireOpen(status);
		if (Type.NEW.value().equals(locked.get().type())) {
			return updateNew(principal, solutionId, deltaId, person, input);
		}
		if (!Type.MODIFIED.value().equals(locked.get().type())) {
			throw new InvalidSolutionException(List.of(new Issue("deltaType", "NOT_SUPPORTED",
					"Only a modified or a new delta can be edited.")));
		}
		int entityId = locked.get().entityId();
		Map<String, TypedValue> recorded = new HashMap<>();
		Map<String, DeltaValueStore.RecordedValue> recordedValues = new HashMap<>();
		PropertyAccess.Snapshot reader = this.readAccess.of(principal);
		// a recorded change of a property the editor may not write stays when it is not sent or sent unchanged;
		// another value is refused with 403 as before (design D6 of us-168-presence-and-concurrent-editing)
		Map<UUID, DeltaValueStore.RecordedValue> recordedProperties = new HashMap<>();
		for (DeltaValueStore.RecordedValue value : this.deltaValues.recorded(deltaId)) {
			recordedValues.put(value.key(), value);
			recorded.put(value.key(), value.before());
			if (value.propertyDefId() != null) {
				recordedProperties.put(value.propertyDefId(), value);
			}
		}
		List<EntityInput.PropertyInput> sentProperties = new ArrayList<>();
		// the index in the request of each property that is checked: a field error names this index
		List<Integer> origin = new ArrayList<>();
		Set<UUID> sent = new HashSet<>();
		Set<UUID> unchangedUnwritable = new HashSet<>();
		for (int i = 0; i < input.properties().size(); i++) {
			EntityInput.PropertyInput property = input.properties().get(i);
			sent.add(property.propertyDefId());
			DeltaValueStore.RecordedValue value = recordedProperties.get(property.propertyDefId());
			// a value the editor may not read is never compared: the answer would tell whether a guess is right
			if (value != null && !writable(reader, property.propertyDefId(), entityId)
					&& reader.readableFor(property.propertyDefId(), entityId) && sameValue(property.value(), value.after())) {
				unchangedUnwritable.add(property.propertyDefId());
			}
			else {
				sentProperties.add(property);
				origin.add(i);
			}
		}
		List<Computed> hidden = new ArrayList<>();
		for (DeltaValueStore.RecordedValue value : recordedProperties.values()) {
			UUID property = value.propertyDefId();
			boolean carried = unchangedUnwritable.contains(property)
					|| !sent.contains(property) && (!reader.readableFor(property, entityId)
							|| !writable(reader, property, entityId));
			if (carried) {
				hidden.add(new Computed(null, property, value.propertyName(), value.before(), value.after(),
						value.editedBy()));
			}
		}
		Modification effective = new Modification(input.name(), input.description(), sentProperties);
		List<Computed> changes = new ArrayList<>();
		List<Computed> computed;
		try {
			computed = computeChanges(principal, solutionId, entityId, effective, recorded, !hidden.isEmpty(), true);
		}
		catch (InvalidSolutionException ex) {
			throw toRequestIndexes(ex, origin);
		}
		for (Computed change : computed) {
			DeltaValueStore.RecordedValue before = recordedValues.get(change.key());
			// the person stays for a value that stays, the editor is named for an added or another one
			changes.add(change.by((before != null && Objects.equals(before.after(), change.after())) ? before.editedBy()
					: person));
		}
		changes.addAll(hidden);
		this.deltaValues.deleteValues(deltaId);
		changes.forEach((change) -> this.deltaValues.insertValue(deltaId, change.systemField(), change.propertyDefId(),
				change.before(), change.after(), change.editedBy()));
		this.deltaStore.touch(deltaId, person);
		Delta delta = this.reads.read(solutionId, deltaId, this.readAccess.of(principal)).get(0);
		List<AuditEvent.Change> audited = auditChanges(recordedValues.values(), changes);
		this.audit.append(event("solution.delta-updated", principal, solutionId, delta, audited), audited);
		return delta;
	}

	/**
	 * The content of a delta {@code new}, replaced (design D1 of us-177-edit-proposed-entity): the checks of a capture
	 * without defaults, the values the editor may not read or write stay, and nothing is stored, audited or versioned
	 * when nothing differs.
	 */
	private Delta updateNew(OeaPrincipal principal, UUID solutionId, UUID deltaId, long person, Modification input) {
		DeltaStore.NewContent content = this.deltaStore.newContent(deltaId).orElseThrow();
		PropertyAccess.Snapshot reader = this.readAccess.of(principal);
		BiPredicate<UUID, Integer> writer = PropertyWriteAccess.writer(reader);
		Map<UUID, DeltaValueStore.RecordedValue> recorded = new LinkedHashMap<>();
		for (DeltaValueStore.RecordedValue value : this.deltaValues.recorded(deltaId)) {
			if (value.propertyDefId() != null && value.after() != null) {
				recorded.put(value.propertyDefId(), value);
			}
		}
		MetatypeRules rules = rules(solutionId).forWriter(writer);
		MetatypeRules.Metatype metatype = rules.metatype(content.metatypeId());
		// the properties of the request that are checked, with their index in the request for the field errors
		List<EntityInput.PropertyInput> checked = new ArrayList<>();
		List<Integer> origin = new ArrayList<>();
		Set<UUID> sent = new HashSet<>();
		Set<UUID> unchanged = new HashSet<>();
		for (int i = 0; i < input.properties().size(); i++) {
			EntityInput.PropertyInput property = input.properties().get(i);
			UUID definition = property.propertyDefId();
			sent.add(definition);
			DeltaValueStore.RecordedValue value = recorded.get(definition);
			// a value the editor may not read is never compared: the answer would tell whether a guess is right
			if (value != null && !writableNew(reader, writer, definition) && reader.readableWithoutEntity(definition)
					&& sameValue(property.value(), value.after())) {
				unchanged.add(definition);
			}
			else {
				checked.add(property);
				origin.add(i);
			}
		}
		// the stored values that stay: not readable or not writable and not sent or sent unchanged, and not mapped
		Map<UUID, TypedValue> staying = new HashMap<>();
		recorded.forEach((definition, value) -> {
			boolean mapped = metatype != null && metatype.mappings().containsKey(definition);
			if (!mapped || unchanged.contains(definition) || !sent.contains(definition)
					&& (!reader.readableWithoutEntity(definition) || !writableNew(reader, writer, definition))) {
				staying.put(definition, value.after());
			}
		});
		EntityInput entity = new EntityInput(input.name(), content.metatypeId(), null, input.description(), null, null,
				null, checked);
		this.writeAccess.require(principal, List.of(entity));
		EntityValidator.Checked result = EntityValidator.check(entity, rules, null, staying, this.store::isActive, false,
				EntityValidator.Necessity.ENFORCE, EntityValidator.Defaults.SKIP);
		List<Issue> errors = new ArrayList<>(result.errors());
		String description = (input.description() != null) ? input.description() : "";
		boolean renamed = input.name() != null && !input.name().equals(content.name());
		if (errors.isEmpty() && renamed) {
			UUID existing = this.deltaStore.newDeltaOf(solutionId, content.metatypeId(), input.name()).orElse(null);
			if (existing != null && !existing.equals(deltaId)) {
				throw new InvalidSolutionException(List.of(new Issue(NAME, "DELTA_EXISTS", DUPLICATE)), existing);
			}
		}
		if (!errors.isEmpty()) {
			throw toRequestIndexes(new InvalidSolutionException(errors), origin);
		}
		Map<UUID, TypedValue> after = result.values();
		boolean described = !description.equals((content.description() != null) ? content.description() : "");
		Set<UUID> changed = new java.util.TreeSet<>();
		for (UUID definition : union(recorded.keySet(), after.keySet())) {
			DeltaValueStore.RecordedValue was = recorded.get(definition);
			if (!Objects.equals((was != null) ? was.after() : null, after.get(definition))) {
				changed.add(definition);
			}
		}
		if (!renamed && !described && changed.isEmpty()) {
			// nothing differs: no version, no editor, no event (design D1)
			return this.reads.read(solutionId, deltaId, this.readAccess.of(principal)).get(0);
		}
		List<AuditEvent.Change> audited = new ArrayList<>();
		if (renamed) {
			audited.add(new AuditEvent.Change(null, NAME, true, content.name(), input.name()));
		}
		if (described) {
			audited.add(new AuditEvent.Change(null, DESCRIPTION, true, emptyToNull(content.description()),
					emptyToNull(description)));
		}
		this.deltaValues.deleteValues(deltaId);
		for (Map.Entry<UUID, TypedValue> value : after.entrySet()) {
			DeltaValueStore.RecordedValue was = recorded.get(value.getKey());
			this.deltaValues.insertValue(deltaId, null, value.getKey(), null, value.getValue(),
					changed.contains(value.getKey()) ? Long.valueOf(person) : (was != null) ? was.editedBy() : null);
		}
		for (UUID definition : changed) {
			DeltaValueStore.RecordedValue was = recorded.get(definition);
			MetatypeRules.Mapping mapping = (metatype != null) ? metatype.mappings().get(definition) : null;
			String label = (mapping != null) ? mapping.definition().name() : was.propertyName();
			TypedValue now = after.get(definition);
			audited.add(new AuditEvent.Change(definition, label, false, (was != null) ? was.after().asText() : null,
					(now != null) ? now.asText() : null));
		}
		try {
			this.deltaStore.replaceContent(deltaId, input.name(), description, renamed ? Long.valueOf(person) : content.nameEditedBy(),
					described ? Long.valueOf(person) : content.descriptionEditedBy(), person);
		}
		catch (DuplicateKeyException ex) {
			// a concurrent capture or edit that committed between the question and the update
			throw new InvalidSolutionException(List.of(new Issue(NAME, "DELTA_EXISTS", DUPLICATE)), null);
		}
		Delta delta = this.reads.read(solutionId, deltaId, this.readAccess.of(principal)).get(0);
		this.audit.append(event("solution.delta-updated", principal, solutionId, delta, audited, null, true), audited);
		return delta;
	}

	private static Set<UUID> union(Set<UUID> first, Set<UUID> second) {
		Set<UUID> all = new HashSet<>(first);
		all.addAll(second);
		return all;
	}

	private static String emptyToNull(String value) {
		return (value == null || value.isEmpty()) ? null : value;
	}

	/** Whether the writer may write the property of a delta {@code new}, which has no entity yet. */
	private static boolean writableNew(PropertyAccess.Snapshot access, BiPredicate<UUID, Integer> writer, UUID property) {
		return !access.restricted(property) || writer.test(property, null);
	}

	/**
	 * The errors with the index of the request: the validator numbers the properties it was given, which leave out the
	 * unchanged values of a property the caller may not write.
	 */
	private static InvalidSolutionException toRequestIndexes(InvalidSolutionException ex, List<Integer> origin) {
		Pattern index = Pattern.compile("^properties\\[(\\d+)\\]");
		List<Issue> mapped = ex.getErrors().stream().map((issue) -> {
			Matcher matcher = index.matcher(issue.field());
			if (!matcher.find()) {
				return issue;
			}
			int checked = Integer.parseInt(matcher.group(1));
			return new Issue("properties[" + ((checked < origin.size()) ? origin.get(checked) : checked) + "]"
					+ issue.field().substring(matcher.end()), issue.code(), issue.message());
		}).toList();
		return new InvalidSolutionException(mapped);
	}

	/**
	 * Removes a delta with its values and audits {@code solution.delta-removed}.
	 *
	 * @throws NoSuchElementException for an unknown solution or a delta of another solution (404)
	 * @throws SolutionCompletedException for an implemented or archived solution (409)
	 */
	@Transactional
	public void delete(OeaPrincipal principal, UUID solutionId, UUID deltaId, Long expectedVersion) {
		String status = lockSolution(solutionId);
		List<Delta> found = this.reads.read(solutionId, deltaId, this.readAccess.of(principal));
		if (found.isEmpty()) {
			throw new NoSuchElementException("delta " + deltaId);
		}
		this.versions.check(RowVersions.Row.DELTA, deltaId, "delta", expectedVersion);
		requireOpen(status);
		Delta delta = found.get(0);
		int others = 0;
		if (delta.type() == Type.NEW) {
			// the documents of this solution go with the delta; those of other solutions stay as orphaned documents
			this.documents.deleteDocumentsOfDelta(deltaId, solutionId);
			others = this.documents.documentsOfOtherSolutions(deltaId, solutionId);
			this.documents.keepSubject(deltaId, solutionId, delta.name(), delta.metatypeId());
		}
		List<AuditEvent.Change> removed = (delta.type() == Type.NEW) ? newDeltaChanges(delta, true)
				: (delta.type() == Type.MODIFIED) ? auditChanges(this.deltaValues.recorded(deltaId), List.of()) : List.of();
		this.deltaStore.delete(deltaId, solutionId);
		this.audit.append(event("solution.delta-removed", principal, solutionId, delta, removed,
				(delta.type() == Type.NEW) ? others : null), removed);
	}


	/** Whether the writer may write the property of the entity: public ones and ones with a write role or in the scope. */
	private static boolean writable(PropertyAccess.Snapshot access, UUID propertyDefId, int entityId) {
		return !access.restricted(propertyDefId) || (access.connectionScoped(propertyDefId)
				? access.writableFor(propertyDefId, entityId) : access.writable(propertyDefId));
	}

	/** Whether the text sent is the recorded after value; an empty text and no value are the same. */
	private static boolean sameValue(String sent, TypedValue recorded) {
		String text = (recorded != null) ? recorded.asText() : null;
		return Objects.equals((sent == null || sent.isEmpty()) ? null : sent, text);
	}

	/** The delta of the solution that makes a capture a duplicate (design D6), or {@code null}. */
	private UUID existingDelta(UUID solutionId, NewDelta input, boolean isNew) {
		if (isNew) {
			return this.deltaStore.newDeltaOf(solutionId, input.metatypeId(), input.name()).orElse(null);
		}
		return (input.entityId() == null) ? null
				: this.deltaStore.ownDelta(solutionId, input.entityId()).map(DeltaStore.OwnDelta::id).orElse(null);
	}

	/**
	 * Locks the solution {@code FOR SHARE} and returns its status: a write of a delta takes effect before a go-live or
	 * not at all (design D5 of us-177-edit-proposed-entity). It is called before the delta is locked.
	 */
	private String lockSolution(UUID solutionId) {
		return this.solutionStore.statusForShare(solutionId)
			.orElseThrow(() -> new NoSuchElementException("solution " + solutionId));
	}

	private static void requireOpen(String status) {
		if (COMPLETED.contains(status)) {
			throw new SolutionCompletedException();
		}
	}


	/**
	 * The rules of today with the snapshots of the solution (design D10 of us-153-open-issues): its
	 * deltas may keep a property or enumeration value a metamodel change removed (US-154 AC3).
	 */
	private MetatypeRules rules(UUID solutionId) {
		return MetatypeRules.load(this.ruleStore, LocalDate.now(this.clock)).withSnapshots(this.snapshots.of(solutionId));
	}

	/** The checks of an entity write (design D2 of us-040-entity-deltas); the values after defaults. */
	private Map<UUID, TypedValue> checkNew(OeaPrincipal principal, UUID solutionId, NewDelta input) {
		EntityInput entity = new EntityInput(input.name(), input.metatypeId(), null, input.description(), null, null,
				null, input.properties());
		PropertyAccess.Snapshot access = this.writeAccess.require(principal, List.of(entity));
		List<Issue> errors = new ArrayList<>();
		if (input.entityId() != null) {
			errors.add(new Issue("entityId", "NOT_SUPPORTED", "A new entity has no entity ID."));
		}
		if (input.metatypeId() == null) {
			errors.add(new Issue("metatypeId", "REQUIRED", "The metatype is required."));
			EntityValidator.Checked named = EntityValidator.check(
					new EntityInput(input.name(), null, null, input.description(), null, null, null, List.of()),
					MetatypeRules.load(this.ruleStore, LocalDate.now(this.clock)), null, Map.of(), this.store::isActive);
			named.errors().stream().filter((issue) -> !"metatypeId".equals(issue.field())).forEach(errors::add);
			throw new InvalidSolutionException(errors);
		}
		if (BuiltInMetatypes.STRUCTURING_AID.equals(input.metatypeId())) {
			errors.add(new Issue("metatypeId", "NOT_SUPPORTED", "A structuring aid is no part of a solution."));
			throw new InvalidSolutionException(errors);
		}
		MetatypeRules rules = rules(solutionId).forWriter(PropertyWriteAccess.writer(access));
		EntityValidator.Checked checked = EntityValidator.check(entity, rules, null, Map.of(), this.store::isActive);
		errors.addAll(checked.errors());
		if (!errors.isEmpty()) {
			throw new InvalidSolutionException(errors);
		}
		return checked.values();
	}

	/** An entity of the baseline and nothing else (design D3 of us-040-entity-deltas). */
	private void checkRetiring(NewDelta input) {
		List<Issue> errors = new ArrayList<>();
		if (input.metatypeId() != null) {
			errors.add(new Issue("metatypeId", "NOT_SUPPORTED", "A retiring delta names only the entity."));
		}
		if (input.name() != null) {
			errors.add(new Issue(NAME, "NOT_SUPPORTED", "A retiring delta names only the entity."));
		}
		if (input.description() != null) {
			errors.add(new Issue(DESCRIPTION, "NOT_SUPPORTED", "A retiring delta names only the entity."));
		}
		if (!input.properties().isEmpty()) {
			errors.add(new Issue("properties", "NOT_SUPPORTED", "A retiring delta names only the entity."));
		}
		if (input.entityId() == null || !inBaseline(input.entityId())) {
			errors.add(new Issue("entityId", "NOT_IN_LANDSCAPE", NOT_IN_LANDSCAPE));
		}
		if (!errors.isEmpty()) {
			throw new InvalidSolutionException(errors);
		}
	}

	private boolean inBaseline(int entityId) {
		return this.store.isBaselineElement(entityId);
	}

	/**
	 * The changes of a modification against the entity, checked like its update (design D2, D3 of
	 * us-041-modified-delta). The before value of a field is its {@code recorded} one if the delta
	 * already holds it, else the current value; a field whose new value equals that before value
	 * is no change.
	 */
	private List<Computed> computeChanges(OeaPrincipal principal, UUID solutionId, Integer entityId, Modification input,
			Map<String, TypedValue> recorded, boolean othersRemain, boolean update) {
		StoredEntity stored = (entityId != null) ? this.store.lockForShare(entityId)
			.filter((entity) -> !entity.deleted() && inBaseline(entity.id()))
			.orElse(null) : null;
		if (stored == null) {
			throw new InvalidSolutionException(List.of(new Issue("entityId", "NOT_IN_LANDSCAPE", NOT_IN_LANDSCAPE)));
		}
		PropertyAccess.Snapshot access = this.writeAccess.require(principal, input.properties(), stored.id());
		Map<UUID, TypedValue> current = this.store.values(stored.id());
		EntityInput entity = new EntityInput((input.name() != null) ? input.name() : stored.name(), stored.metatypeId(),
				null, input.description(), null, null, null, input.properties());
		MetatypeRules rules = rules(solutionId).forWriter(PropertyWriteAccess.writer(access));
		EntityValidator.Checked checked = EntityValidator.check(entity, rules, stored, current, this.store::isActive);
		if (!checked.valid()) {
			throw new InvalidSolutionException(checked.errors());
		}
		List<Computed> changes = new ArrayList<>();
		// the before values come from the baseline of the solution, the basis of its plateau (us-084 D5)
		Map<String, Object> basis = this.landscape.overlay(solutionId, stored.id());
		if (input.name() != null) {
			add(changes, recorded, new Computed(NAME, null, NAME,
					TypedValue.ofText((String) basis.getOrDefault(NAME, stored.name())),
					TypedValue.ofText(input.name())));
		}
		if (input.description() != null) {
			add(changes, recorded, new Computed(DESCRIPTION, null, DESCRIPTION,
					basis.containsKey(DESCRIPTION) ? (TypedValue) basis.get(DESCRIPTION)
							: (stored.description() != null) ? TypedValue.ofText(stored.description()) : null,
					TypedValue.ofText(input.description())));
		}
		Set<UUID> seen = new HashSet<>();
		for (EntityInput.PropertyInput property : input.properties()) {
			UUID definition = property.propertyDefId();
			MetatypeRules.Mapping mapping = checked.metatype().mappings().get(definition);
			if (mapping == null || !seen.add(definition)) {
				// an unmapped property is ignored, as in the batch write (REQ-149)
				continue;
			}
			TypedValue before = basis.containsKey(definition.toString()) ? (TypedValue) basis.get(definition.toString())
					: current.get(definition);
			add(changes, recorded, new Computed(null, definition, mapping.definition().name(), before,
					checked.values().get(definition)));
		}
		checkImported(stored, rules, changes, update);
		if (changes.isEmpty() && !othersRemain) {
			throw new InvalidSolutionException("properties", NOTHING_CHANGES);
		}
		return changes;
	}

	/**
	 * A delta {@code modified} of an imported entity may change organization-own values only (design D5 of
	 * us-108-sbb-governance-protection): 422 naming {@code entityId} on capture, the changed locked field
	 * on update.
	 */
	private void checkImported(StoredEntity stored, MetatypeRules rules, List<Computed> changes, boolean update) {
		var origin = this.imported.origins(List.of(stored.id())).get(stored.id());
		if (origin == null) {
			return;
		}
		List<ImportedEntities.Locked> locked = new ArrayList<>();
		for (Computed change : changes) {
			if (change.systemField() != null) {
				locked.add(new ImportedEntities.Locked(change.systemField(), change.label()));
			}
			else if (this.imported.lockedProperty(rules, stored.metatypeId(), change.propertyDefId())) {
				locked.add(new ImportedEntities.Locked("properties[" + change.propertyDefId() + "]", change.label()));
			}
		}
		if (!locked.isEmpty()) {
			throw new ImportedReadOnlyException(update ? locked.get(0).field() : "entityId", stored.id(),
					this.imported.message(stored.id(), origin, locked));
		}
	}

	private static void add(List<Computed> changes, Map<String, TypedValue> recorded, Computed change) {
		TypedValue before = recorded.containsKey(change.key()) ? recorded.get(change.key()) : change.before();
		if (!Objects.equals(before, change.after())) {
			changes.add(new Computed(change.systemField(), change.propertyDefId(), change.label(), before,
					change.after()));
		}
	}


	/**
	 * The audit event of a delta, without values (design D8 of us-040-entity-deltas, D5 of
	 * us-041-modified-delta): a delta {@code modified} names its changed fields.
	 */
	private static AuditEvent event(String type, OeaPrincipal principal, UUID solutionId, Delta delta,
			List<AuditEvent.Change> changes) {
		return event(type, principal, solutionId, delta, changes, null, delta.type() == Type.MODIFIED);
	}

	/**
	 * The attributes this save changed, each with the value that applied in the solution before it and the one that
	 * applies after it (design D9 of us-168-presence-and-concurrent-editing). The value that applied is the recorded
	 * after value, else the before value of the new change (what the entity holds); an attribute taken out falls back
	 * to its recorded before value. Equal values are no change.
	 */
	static List<AuditEvent.Change> auditChanges(java.util.Collection<DeltaValueStore.RecordedValue> recorded,
			List<Computed> changes) {
		Map<String, DeltaValueStore.RecordedValue> before = new LinkedHashMap<>();
		recorded.forEach((value) -> before.put(value.key(), value));
		Map<String, Computed> after = new LinkedHashMap<>();
		changes.forEach((change) -> after.put(change.key(), change));
		Set<String> keys = new java.util.LinkedHashSet<>(before.keySet());
		keys.addAll(after.keySet());
		List<AuditEvent.Change> result = new ArrayList<>();
		for (String key : keys) {
			DeltaValueStore.RecordedValue was = before.get(key);
			Computed now = after.get(key);
			TypedValue oldValue = (was != null) ? was.after() : now.before();
			TypedValue newValue = (now != null) ? now.after() : was.before();
			String oldText = (oldValue != null) ? oldValue.asText() : null;
			String newText = (newValue != null) ? newValue.asText() : null;
			if (Objects.equals(oldText, newText)) {
				continue;
			}
			String systemField = (now != null) ? now.systemField() : was.systemField();
			UUID property = (now != null) ? now.propertyDefId() : was.propertyDefId();
			// a system field is named by its key ("name"), not by its label: the audit trail leaves out values of the key (D7 of us-182)
			String label = (systemField != null) ? systemField : (now != null) ? now.label() : was.propertyName();
			result.add(new AuditEvent.Change(property, label, systemField != null, oldText, newText));
		}
		return result;
	}

	/** The name, description and values of a delta {@code new} as changes from none (capture) or to none (removal). */
	private List<AuditEvent.Change> newDeltaChanges(Delta delta, boolean removal) {
		List<AuditEvent.Change> result = new ArrayList<>();
		result.add(change(null, "name", true, delta.name(), removal));
		if (delta.description() != null && !delta.description().isEmpty()) {
			result.add(change(null, "description", true, delta.description(), removal));
		}
		for (DeltaValueStore.RecordedValue value : this.deltaValues.recorded(delta.id())) {
			if (value.after() != null && value.after().asText() != null) {
				result.add(change(value.propertyDefId(), value.propertyName(), false, value.after().asText(), removal));
			}
		}
		return result;
	}

	private static AuditEvent.Change change(UUID property, String label, boolean system, String value, boolean removal) {
		return new AuditEvent.Change(property, label, system, removal ? value : null, removal ? null : value);
	}

	private static AuditEvent event(String type, OeaPrincipal principal, UUID solutionId, Delta delta,
			List<AuditEvent.Change> changes, Integer documentsInOtherSolutions) {
		return event(type, principal, solutionId, delta, changes, documentsInOtherSolutions, delta.type() == Type.MODIFIED);
	}

	/** {@code withFields}: the details name the changed fields (the edit of a delta, not capture and removal of a new one). */
	private static AuditEvent event(String type, OeaPrincipal principal, UUID solutionId, Delta delta,
			List<AuditEvent.Change> changes, Integer documentsInOtherSolutions, boolean withFields) {
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("solutionId", solutionId.toString());
		details.put("deltaId", delta.id().toString());
		details.put("deltaType", delta.type().value());
		if (delta.type() == Type.NEW) {
			details.put("metatypeId", delta.metatypeId().toString());
			details.put("name", delta.name());
		}
		else {
			details.put("entityId", delta.entityId());
		}
		if (withFields && !changes.isEmpty()) {
			details.put("fields", changes.stream().map(AuditEvent.Change::propertyName).toList());
		}
		if (documentsInOtherSolutions != null) {
			details.put("documentsInOtherSolutions", documentsInOtherSolutions);
		}
		return new AuditEvent(type, AuditEvent.Category.CHANGE, AuditEvent.Severity.INFO, AuditEvent.Outcome.SUCCESS,
				AuditEvent.Source.API, Sessions.actor(principal), "solution", solutionId.toString(), details);
	}

}
