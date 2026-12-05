package io.oea.app.metamodel;

import java.util.UUID;

/**
 * How many entities have documentation of a collection (design D2 of us-070-document-collections),
 * counted from the documents of the entities by {@link StoredDocumentedEntities} (design D9 of
 * us-071-entity-documentation).
 */
public interface DocumentedEntityCounts {

	/** The number of entities with documentation of the collection, deleted entities included. */
	long count(UUID collectionId);

}
