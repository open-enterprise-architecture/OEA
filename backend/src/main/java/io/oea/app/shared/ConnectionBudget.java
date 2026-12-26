package io.oea.app.shared;

import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.stereotype.Component;

/**
 * The connections of the co-editing sessions of an instance (REQ-202): diagrams and documents share one limit,
 * {@code oea.collaboration.max-connections}, so a document cannot take the room of the diagram sessions.
 */
@Component
public class ConnectionBudget {

	private final AtomicInteger used = new AtomicInteger();

	/** Takes one connection if fewer than {@code limit} are in use; false when the instance is full. */
	public boolean acquire(int limit) {
		while (true) {
			int current = this.used.get();
			if (current >= limit) {
				return false;
			}
			if (this.used.compareAndSet(current, current + 1)) {
				return true;
			}
		}
	}

	/** Gives one connection back. */
	public void release() {
		this.used.updateAndGet((value) -> Math.max(0, value - 1));
	}

	/** The connections in use. */
	public int used() {
		return this.used.get();
	}

}
