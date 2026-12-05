package io.oea.app.metamodel;

import io.oea.core.documentation.EntityDocumentStore;
import io.oea.core.documentation.SolutionDocumentStore;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * The count of documented entities from the documents (design D9 of us-071-entity-documentation):
 * the distinct entities with a document of the collection, deleted ones included, since a deleted
 * entity comes back with its documentation. The entities and deltas with only a solution document count too
 * (design D1 of us-071-solution-documentation).
 */
@Component
class StoredDocumentedEntities implements DocumentedEntityCounts {

	private final EntityDocumentStore store;

	private final SolutionDocumentStore solutionStore;

	StoredDocumentedEntities(EntityDocumentStore store, SolutionDocumentStore solutionStore) {
		this.store = store;
		this.solutionStore = solutionStore;
	}

	@Override
	public long count(UUID collectionId) {
		return this.store.countEntities(collectionId) + this.solutionStore.countSubjects(collectionId);
	}

}
