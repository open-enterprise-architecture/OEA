package io.oea.app.entitydetails;

import io.oea.core.metamodel.BuiltInMetatypes;
import io.oea.app.entity.ImportedEntities;
import io.oea.app.entity.MetatypeRules;
import io.oea.app.entity.PropertyWriteAccess;
import io.oea.app.metamodel.PropertyAccess;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.PermissionResolver;
import io.oea.core.entity.MetatypeRuleStore;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BiPredicate;
import org.springframework.stereotype.Component;

/**
 * What the caller may read and change of an entity (design D2 of us-174-edit-in-properties-panel): whether name and
 * description are changeable, and per active mapped property of the metatype whether the value is readable and
 * changeable. The one place that computes it for the details of a diagram, of the work area, and of a solution, so
 * that the three agree; the portal does not call it and marks nothing changeable. The marks are hints for the client;
 * every write checks again. {@code writable} is never {@code true} without {@code readable}, so that the client never
 * gets an input for a value the person may not see.
 */
@Component
public class EntityFieldAccess {

	/** The permission that makes the inputs available. */
	public enum Mode {

		/** Changes of the repository: {@code entity:write}. */
		REPOSITORY("entity:write"),

		/** Changes captured in a solution: {@code solution:write}. */
		SOLUTION("solution:write");

		private final String permission;

		Mode(String permission) {
			this.permission = permission;
		}

		String permission() {
			return this.permission;
		}

	}

	/** Whether the caller may read and change the value of a mapped property. */
	public record Field(UUID propertyDefId, boolean readable, boolean writable) {
	}

	/** The access to name and description and to the mapped properties, in the order of the metatype. */
	public record Access(boolean nameWritable, List<Field> fields) {
	}

	private final MetatypeRuleStore ruleStore;

	private final ImportedEntities imported;

	private final PermissionResolver permissions;

	private final Clock clock;

	EntityFieldAccess(MetatypeRuleStore ruleStore, ImportedEntities imported, PermissionResolver permissions,
			Clock clock) {
		this.ruleStore = ruleStore;
		this.imported = imported;
		this.permissions = permissions;
		this.clock = clock;
	}

	/** Whether the principal holds the permission of the mode. */
	public boolean mayWrite(OeaPrincipal principal, Mode mode) {
		return this.permissions.permissions(principal).contains(mode.permission());
	}

	/**
	 * The access to an existing entity or connection.
	 *
	 * @param mayWrite whether the principal holds the permission of the mode
	 * @param open whether the entity can be changed at all: not deleted, and in a solution not retiring, not of a
	 *        completed solution and no connection; the caller decides, this component adds the rules of the
	 *        entity itself
	 * @param importedEntity whether the entity or connection is imported: name, description and the package
	 *        properties are locked
	 */
	public Access of(PropertyAccess.Snapshot snapshot, int entityId, UUID metatypeId, boolean mayWrite, boolean open,
			boolean importedEntity) {
		MetatypeRules rules = MetatypeRules.load(this.ruleStore, LocalDate.now(this.clock))
			.forWriter(PropertyWriteAccess.writer(snapshot));
		MetatypeRules.Metatype metatype = rules.metatype(metatypeId);
		boolean aid = BuiltInMetatypes.STRUCTURING_AID.equals(metatypeId);
		boolean may = mayWrite && open && !aid;
		BiPredicate<UUID, Integer> writer = PropertyWriteAccess.writer(snapshot);
		List<Field> fields = new ArrayList<>();
		if (metatype != null) {
			for (UUID definition : metatype.mappings().keySet()) {
				boolean readable = snapshot.readableFor(definition, entityId);
				// the package properties of an imported entity are locked, its organization-own ones stay writable
				boolean writable = may && readable && writer.test(definition, entityId)
						&& !(importedEntity && this.imported.lockedProperty(rules, metatypeId, definition));
				fields.add(new Field(definition, readable, writable));
			}
		}
		return new Access(may && !importedEntity, fields);
	}

	/**
	 * The access to a proposed entity of a delta {@code new}, which has no entity ID: a property is readable when the
	 * person may read it without an entity, and changeable by the rule of a capture.
	 */
	public Access ofProposal(PropertyAccess.Snapshot snapshot, UUID metatypeId, boolean may) {
		MetatypeRules rules = MetatypeRules.load(this.ruleStore, LocalDate.now(this.clock));
		MetatypeRules.Metatype metatype = rules.metatype(metatypeId);
		BiPredicate<UUID, Integer> writer = PropertyWriteAccess.writer(snapshot);
		List<Field> fields = new ArrayList<>();
		if (metatype != null) {
			for (UUID definition : metatype.mappings().keySet()) {
				boolean readable = snapshot.readableWithoutEntity(definition);
				// a connection-scoped value has no scope without an entity: never writable
				boolean writable = may && readable && (!snapshot.restricted(definition) || writer.test(definition, null));
				fields.add(new Field(definition, readable, writable));
			}
		}
		return new Access(may, fields);
	}

}
