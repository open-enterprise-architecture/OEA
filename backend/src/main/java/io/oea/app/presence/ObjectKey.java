package io.oea.app.presence;

import java.util.UUID;

/**
 * The object of a presence room: an entity ({@code number}), a catalog or dashboard ({@code id}) or an
 * entity in the state of a solution ({@code id} is the solution, {@code number} the entity).
 */
public record ObjectKey(Room room, UUID id, int number) {

	/** The kinds of room, one per join operation of the contract. */
	public enum Room {

		ENTITY, CATALOG, DASHBOARD, SOLUTION_ENTITY

	}

	public static ObjectKey entity(int entityId) {
		return new ObjectKey(Room.ENTITY, null, entityId);
	}

	public static ObjectKey catalog(UUID id) {
		return new ObjectKey(Room.CATALOG, id, 0);
	}

	public static ObjectKey dashboard(UUID id) {
		return new ObjectKey(Room.DASHBOARD, id, 0);
	}

	public static ObjectKey solutionEntity(UUID solutionId, int entityId) {
		return new ObjectKey(Room.SOLUTION_ENTITY, solutionId, entityId);
	}

	/** Whether this room carries {@code focus} messages: only the dialog "Modify entity" does. */
	public boolean carriesFocus() {
		return this.room == Room.SOLUTION_ENTITY;
	}

}
