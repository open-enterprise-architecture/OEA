package io.oea.app.metamodel;

import java.util.UUID;
import org.springframework.stereotype.Component;

/** The count of documented entities while no documentation exists: always 0. */
@Component
class NoDocumentedEntities implements DocumentedEntityCounts {

	@Override
	public long count(UUID collectionId) {
		return 0;
	}

}
