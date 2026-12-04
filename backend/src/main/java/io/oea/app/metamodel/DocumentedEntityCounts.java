package io.oea.app.metamodel;

import java.util.UUID;

/**
 * How many entities have documentation of a collection (design D2 of us-070-document-collections).
 * The documentation of an entity comes with change us-071-entity-documentation, which replaces
 * {@link NoDocumentedEntities}; until then no entity has any.
 */
public interface DocumentedEntityCounts {

	/** The number of entities with documentation of the collection. */
	long count(UUID collectionId);

}
