package io.oea.app.documentation;

import io.oea.core.documentation.SolutionDocumentStore;
import io.oea.core.documentation.SolutionDocumentStore.Candidate;
import io.oea.core.solution.PlateauContentStore;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * The candidates of the copy a start makes in a solution that targets a plateau (design D2 of
 * us-071-plateau-documentation): the documents of active solutions of the nearest predecessor plateau that has one.
 * Without a candidate the source is the repository document, or the templates.
 */
@Component
class SolutionDocumentSources {

	private final SolutionDocumentStore store;

	private final PlateauContentStore plateauContent;

	SolutionDocumentSources(SolutionDocumentStore store, PlateauContentStore plateauContent) {
		this.store = store;
		this.plateauContent = plateauContent;
	}

	/**
	 * The candidates for the subject (exactly one of {@code entityId} and {@code deltaId}) and the collection, by solution
	 * name ignoring case; empty in project mode, for a delta {@code new} of the solution and without a document.
	 */
	List<Candidate> candidates(UUID solutionId, UUID toPlateauId, Integer entityId, UUID deltaId, UUID collectionId) {
		if (toPlateauId == null) {
			return List.of();
		}
		List<UUID> layers = this.plateauContent.layers(solutionId);
		if (deltaId != null) {
			if (this.store.newDelta(solutionId, deltaId).isPresent()) {
				return List.of();
			}
			Optional<UUID> proposer = this.plateauContent.proposedBy(layers, solutionId, deltaId);
			return proposer.map((solution) -> this.store.candidatesOfDelta(solution, deltaId, collectionId))
				.orElse(List.of());
		}
		for (int i = layers.size() - 1; i >= 0; i--) {
			List<Candidate> found = this.store.candidates(layers.get(i), entityId, null, collectionId);
			if (!found.isEmpty()) {
				return found;
			}
		}
		return List.of();
	}

}
