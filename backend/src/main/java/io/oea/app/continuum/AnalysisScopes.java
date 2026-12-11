package io.oea.app.continuum;

import io.oea.app.entity.Issue;
import io.oea.core.solution.PlateauContentStore;
import io.oea.core.solution.PlateauStore;
import io.oea.core.solution.PlateauStore.PlateauRow;
import io.oea.core.solution.SolutionStore;
import io.oea.core.solution.SolutionStore.SolutionRow;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * The scope of the conformance analysis (design D2 of us-118-abb-coverage): the whole repository, the content of a
 * plateau that is not realized, or the state of an active solution, with the set of entities and connections that
 * the solutions of the scope retire. The permissions are checked from the contract.
 */
@Component
public class AnalysisScopes {

	/** The kind of the whole repository. */
	public static final String REPOSITORY = "repository";

	/** The kind of a plateau. */
	public static final String PLATEAU = "plateau";

	/** The kind of a solution. */
	public static final String SOLUTION = "solution";

	private static final String BOTH = "Filter by a plateau or by a solution, not both.";

	private final PlateauStore plateaus;

	private final SolutionStore solutions;

	private final PlateauContentStore content;

	AnalysisScopes(PlateauStore plateaus, SolutionStore solutions, PlateauContentStore content) {
		this.plateaus = plateaus;
		this.solutions = solutions;
		this.content = content;
	}

	/**
	 * A scope: {@code layers} are the plateaus whose active solutions apply (farthest first), {@code ownSolutionId}
	 * the solution of a solution scope whose deltas apply last, {@code retired} the IDs of the entities and
	 * connections that a delta {@code retiring} of the scope removes.
	 */
	public record Scope(String kind, UUID id, String name, List<UUID> layers, UUID ownSolutionId,
			List<Integer> retired) {

		/** The whole repository. */
		public static final Scope WHOLE = new Scope(REPOSITORY, null, null, List.of(), null, List.of());

		/** Whether the planned values of a scope can differ from the repository. */
		public boolean planned() {
			return !this.layers.isEmpty() || this.ownSolutionId != null;
		}

		/** A text that tells two scopes apart, for the fingerprint of a cursor. */
		String key() {
			return this.kind + ":" + this.id;
		}

	}

	/**
	 * The scope of the request.
	 *
	 * @throws ContinuumException with {@code plateauId} and {@code solutionId} (400); for an unknown or realized
	 *     plateau naming {@code plateauId}, for an unknown, {@code implemented} or {@code archived} solution naming
	 *     {@code solutionId} (422)
	 */
	@Transactional(readOnly = true)
	public Scope resolve(UUID plateauId, UUID solutionId) {
		if (plateauId != null && solutionId != null) {
			throw new ContinuumException(ContinuumException.Reason.INVALID_REQUEST, BOTH,
					List.of(new Issue("plateauId", "INVALID_VALUE", BOTH),
							new Issue("solutionId", "INVALID_VALUE", BOTH)));
		}
		if (plateauId != null) {
			PlateauRow plateau = this.plateaus.find(plateauId)
				.orElseThrow(() -> invalid("plateauId", "Unknown plateau."));
			if ("realized".equals(plateau.status())) {
				throw invalid("plateauId",
						"The plateau is realized; its content is the current repository or a later plateau.");
			}
			return forPlateau(plateau);
		}
		if (solutionId != null) {
			SolutionRow solution = this.solutions.find(solutionId)
				.orElseThrow(() -> invalid("solutionId", "Unknown solution."));
			if ("implemented".equals(solution.status()) || "archived".equals(solution.status())) {
				throw invalid("solutionId", "The solution is closed.");
			}
			List<UUID> layers = this.content.layers(solutionId);
			return new Scope(SOLUTION, solution.id(), solution.name(), layers, solution.id(),
					this.content.retiredIn(layers, solution.id()));
		}
		return Scope.WHOLE;
	}

	/**
	 * The scope of a plateau that is not realized: the baseline is the repository; a target or transition plateau
	 * has its basis layers and itself as layers.
	 */
	@Transactional(readOnly = true)
	public Scope forPlateau(PlateauRow plateau) {
		if ("baseline".equals(plateau.status())) {
			return new Scope(PLATEAU, plateau.id(), plateau.name(), List.of(), null, List.of());
		}
		List<UUID> layers = new ArrayList<>(this.content.layersOfPlateau(plateau.id()));
		layers.add(plateau.id());
		return new Scope(PLATEAU, plateau.id(), plateau.name(), List.copyOf(layers), null,
				this.content.retiredIn(layers, null));
	}

	/** The plateaus that are not realized, in the order of the plateau overview. */
	@Transactional(readOnly = true)
	public List<PlateauRow> choosable() {
		return this.plateaus.list().stream().filter((plateau) -> !"realized".equals(plateau.status())).toList();
	}

	private static ContinuumException invalid(String field, String message) {
		return new ContinuumException(ContinuumException.Reason.INVALID, message,
				List.of(new Issue(field, "INVALID_VALUE", message)));
	}

}
