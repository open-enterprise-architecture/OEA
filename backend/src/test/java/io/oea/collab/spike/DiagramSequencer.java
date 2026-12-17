package io.oea.collab.spike;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Orders the operations of one diagram (design D5 of us-160-collaboration-spike): under one lock an accepted operation gets
 * the next serverSeq (gap-free from 1) and is applied; a dropped one gets none and changes nothing. The callback runs under the
 * lock, so that a relay that sends from it delivers in the order of the serverSeq.
 */
final class DiagramSequencer {

	/** serverSeq 0 with a reason: dropped. */
	record Outcome(long serverSeq, String reason) {
		boolean applied() {
			return reason == null;
		}
	}

	private final SpikeDiagramState state;
	private final List<SpikeOperation> accepted = new ArrayList<>();

	DiagramSequencer(SpikeDiagramState state) {
		this.state = state;
	}

	synchronized Outcome submit(SpikeOperation op, Consumer<Outcome> underLock) {
		String reason = state.apply(op);
		Outcome outcome;
		if (reason == null) {
			accepted.add(op);
			outcome = new Outcome(accepted.size(), null);
		} else {
			outcome = new Outcome(0, reason);
		}
		underLock.accept(outcome);
		return outcome;
	}

	Outcome submit(SpikeOperation op) {
		return submit(op, outcome -> {
		});
	}

	synchronized List<SpikeOperation> acceptedInOrder() {
		return List.copyOf(accepted);
	}

	synchronized Map<String, SpikeDiagramState.Shape> shapes() {
		return state.shapes();
	}

	synchronized Map<Long, String> names() {
		return state.names();
	}
}
