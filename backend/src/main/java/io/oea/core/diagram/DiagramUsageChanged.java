package io.oea.core.diagram;

import java.util.Set;

/**
 * Application event the diagram stores publish when a diagram starts or stops showing entities or
 * connections: a shape or an edge was added or removed, or shows another entity. A mere move or resize
 * publishes nothing (design D3 of us-167-live-views): it changes no usage, and co-editing would flood
 * the views. The live views turn it into hints for the entities, so that an open tab "Diagrams" reads
 * again. At most {@link #LIMIT} + 1 identifiers are carried; one beyond the limit is enough to say that
 * more changed.
 *
 * @param entityIds the entities and connections whose usage changed
 */
public record DiagramUsageChanged(Set<Integer> entityIds) {

	/** Identifiers a listing can hold; the event carries one more at most. */
	public static final int LIMIT = 200;

}
