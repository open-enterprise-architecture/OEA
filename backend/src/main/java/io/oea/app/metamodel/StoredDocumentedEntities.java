package io.oea.app.metamodel;

import io.oea.core.documentation.EntityDocumentStore;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * The count of documented entities from the documents (design D9 of us-071-entity-documentation):
 * the distinct entities with a document of the collection, deleted ones included, since a deleted
 * entity comes back with its documentation.
 */
@Component
class StoredDocumentedEntities implements DocumentedEntityCounts {

	private final EntityDocumentStore store;

	StoredDocumentedEntities(EntityDocumentStore store) {
		this.store = store;
	}

	@Override
	public long count(UUID collectionId) {
		return this.store.countEntities(collectionId);
	}

}
