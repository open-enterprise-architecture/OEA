package io.oea.app.entity;

import io.oea.app.shared.ConflictException;

/** The undelete of an entity that is not deleted (409 {@code entity-not-deleted}, design D3 of s17-entity-delete). */
public class EntityNotDeletedException extends ConflictException {

	public EntityNotDeletedException() {
		super("The entity is not deleted.");
	}

	@Override
	public String type() {
		return "entity-not-deleted";
	}

	@Override
	public String title() {
		return "Entity not deleted";
	}

}
