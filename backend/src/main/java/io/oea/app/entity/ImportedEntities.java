package io.oea.app.entity;

import io.oea.core.entity.EntityStore;
import io.oea.core.entity.EntityStore.Origin;
import io.oea.core.entity.EntityStore.StoredEntity;
import io.oea.core.entity.TypedValue;
import io.oea.core.metamodel.ContinuumModelStore;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * The write protection of imported entities and connections (design D5 of
 * us-108-sbb-governance-protection; US-111 AC1, ADR-002, ADR-049): the package content of an entity
 * with an origin marking is read-only on every write path, the organization's additions are not.
 * Locked are the name, the description, the values of package properties, the parent, the deletion,
 * the undeletion and the retirement; writable are the values of organization-own properties. The
 * check is advisory, run in the application on the locked rows of each path (design D5).
 * Lives in {@code app/entity} beside {@link EntityBlocks}, so that every write path can use it
 * without a package cycle (ADR-028).
 */
@Component
public class ImportedEntities {

	/** At most this many locked fields are named in a message. */
	static final int NAMED_FIELDS = 20;

	private final EntityStore entities;

	private final ContinuumModelStore model;

	public ImportedEntities(EntityStore entities, ContinuumModelStore model) {
		this.entities = entities;
		this.model = model;
	}

	/** A locked field a write would change: its field key in the contract and its label for the message. */
	public record Locked(String field, String label) {
	}

	/** The origin of the entities among these that are imported. */
	public Map<Integer, Origin> origins(Collection<Integer> entityIds) {
		return this.entities.origins(entityIds);
	}

	/** The package of the imported entities among these, for the reads; own entities are left out. */
	public Map<Integer, SourcePackage> sourcePackages(Collection<Integer> entityIds) {
		Map<Integer, SourcePackage> packages = new java.util.LinkedHashMap<>();
		origins(entityIds).forEach((id, origin) -> packages.put(id,
				new SourcePackage(origin.packageId(), origin.version(), origin.name())));
		return packages;
	}

	/** Whether the entity or connection is imported. */
	public boolean isImported(int entityId) {
		return !this.entities.origins(List.of(entityId)).isEmpty();
	}

	/**
	 * Rejects the deletion, undeletion, re-parenting or retirement of these entities when one is
	 * imported; the message names the first imported one in the order given.
	 *
	 * @param field the field the answer points at
	 */
	public void rejectAll(Collection<Integer> entityIds, String field) {
		Map<Integer, Origin> origins = origins(entityIds);
		if (origins.isEmpty()) {
			return;
		}
		for (int id : entityIds) {
			Origin origin = origins.get(id);
			if (origin != null) {
				throw new ImportedReadOnlyException(field, id, message(id, origin, List.of()));
			}
		}
	}

	/** Rejects the operation on one entity when it is imported. */
	public void reject(int entityId, String field) {
		rejectAll(List.of(entityId), field);
	}

	/**
	 * The locked fields the write would change, named as the contract names fields ({@code name},
	 * {@code description}, {@code properties[<propertyDefId>]}); empty for an own entity or when only
	 * organization-own values change. A value equal to the stored one is no change.
	 */
	public List<Locked> lockedChanges(StoredEntity existing, EntityValidator.Checked checked,
			Map<UUID, TypedValue> stored, MetatypeRules rules) {
		return lockedChanges(existing, checked.fields().name(), checked.fields().description(), checked.values(),
				stored, rules);
	}

	/** As {@link #lockedChanges(StoredEntity, EntityValidator.Checked, Map, MetatypeRules)} for the values after the write. */
	public List<Locked> lockedChanges(StoredEntity existing, String name, String description,
			Map<UUID, TypedValue> after, Map<UUID, TypedValue> stored, MetatypeRules rules) {
		List<Locked> changes = new ArrayList<>();
		if (!Objects.equals(existing.name(), name)) {
			changes.add(new Locked("name", "name"));
		}
		if (!Objects.equals(emptyIfNull(existing.description()), emptyIfNull(description))) {
			changes.add(new Locked("description", "description"));
		}
		Set<UUID> definitions = new LinkedHashSet<>(stored.keySet());
		definitions.addAll(after.keySet());
		for (UUID definition : definitions) {
			if (!Objects.equals(stored.get(definition), after.get(definition))
					&& lockedProperty(rules, existing.metatypeId(), definition)) {
				MetatypeRules.Definition named = rules.definition(definition);
				changes.add(new Locked("properties[" + definition + "]",
						(named != null) ? named.name() : definition.toString()));
			}
		}
		return changes;
	}

	/**
	 * Whether the value of the property is locked on an imported entity of the metatype: the property is package
	 * content, not one of the organization's own, and not one of the two properties of the TRM that stay writable on
	 * an imported category, the evaluation criteria and the last review (design D4 of us-115-trm-categories; US-111
	 * AC3). The one place that decides it for the batch, the diagram save, the solution deltas and the version restore.
	 */
	public boolean lockedProperty(MetatypeRules rules, UUID metatypeId, UUID propertyDefId) {
		if (!rules.packageProperty(metatypeId, propertyDefId)) {
			return false;
		}
		ContinuumModelStore.Parts parts = this.model.get().parts();
		return !(rules.isA(metatypeId, parts.trmCategory())
				&& (propertyDefId.equals(parts.evaluationCriteria()) || propertyDefId.equals(parts.lastReviewed())));
	}

	/**
	 * Rejects a write that changes locked fields of {@code existing} when it is imported.
	 *
	 * @throws ImportedReadOnlyException naming {@code field}
	 */
	public void checkWrite(StoredEntity existing, EntityValidator.Checked checked, Map<UUID, TypedValue> stored,
			MetatypeRules rules, String field) {
		Origin origin = this.entities.origins(List.of(existing.id())).get(existing.id());
		if (origin == null) {
			return;
		}
		List<Locked> locked = lockedChanges(existing, checked, stored, rules);
		if (!locked.isEmpty()) {
			throw new ImportedReadOnlyException(field, existing.id(), message(existing.id(), origin, locked));
		}
	}

	/** The message of a rejection: "<name> is imported from <package> and cannot be changed." */
	public String message(int entityId, Origin origin, List<Locked> lockedFields) {
		String name = this.entities.find(entityId).map(StoredEntity::name).orElse("The entity");
		return message(name, origin, lockedFields);
	}

	/** The message of a rejection for the entity with this name. */
	public static String message(String name, Origin origin, List<Locked> lockedFields) {
		StringBuilder text = new StringBuilder(name).append(" is imported from ").append(origin.name())
			.append(" and cannot be changed.");
		if (!lockedFields.isEmpty()) {
			List<Locked> named = lockedFields.size() > NAMED_FIELDS ? lockedFields.subList(0, NAMED_FIELDS)
					: lockedFields;
			text.append(" Locked: ").append(String.join(", ", named.stream().map(Locked::label).toList())).append((lockedFields.size() > NAMED_FIELDS) ? ", …" : "")
				.append('.');
		}
		return text.toString();
	}

	private static String emptyIfNull(String value) {
		return (value != null) ? value : "";
	}

}
