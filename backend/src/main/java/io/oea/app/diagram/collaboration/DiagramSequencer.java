package io.oea.app.diagram.collaboration;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;

/**
 * The sequencer of a diagram (design D4 of us-162-diagram-co-editing): one lock per diagram in the instance (ADR-047 keeps
 * one node), held by session operations and by {@code saveDiagramView} around the transaction and the hand-over of the
 * {@code applied} messages to the send queues, so that the messages leave in {@code serverSeq} order.
 */
@Component
public class DiagramSequencer {

	private final ConcurrentHashMap<UUID, ReentrantLock> locks = new ConcurrentHashMap<>();

	public <T> T run(UUID diagramId, Supplier<T> action) {
		ReentrantLock lock = this.locks.computeIfAbsent(diagramId, (id) -> new ReentrantLock());
		lock.lock();
		try {
			return action.get();
		}
		finally {
			lock.unlock();
		}
	}

}
