package io.oea.app.entity;

import io.oea.core.entity.EntityStore;

/**
 * The origin a content package import writes with (design D6 of us-112-continuum-content-import): the package ID,
 * its version and its display name. A write with a {@code PackageWrite} sets the origin of the entities and
 * connections it creates, moves the origin of those it updates, and passes the write protection of
 * {@link ImportedEntities} for an entity of the same package ID only. No request model and no controller carries one;
 * an architecture rule allows constructing it in {@code io.oea.app.continuum.ContinuumPackages} only.
 */
public record PackageWrite(String packageId, String version, String name) {

	EntityStore.Origin origin() {
		return new EntityStore.Origin(this.packageId, this.version, this.name);
	}

	/** Whether the entity with this origin belongs to the same package ID, so that this write may change it. */
	boolean owns(EntityStore.Origin origin) {
		return origin != null && this.packageId.equals(origin.packageId());
	}

	/** Whether the write of {@code write} owns the origin; no write owns nothing. */
	public static boolean owns(PackageWrite write, EntityStore.Origin origin) {
		return write != null && write.owns(origin);
	}

}
