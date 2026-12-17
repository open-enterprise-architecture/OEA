package io.oea.app.diagram.collaboration;

import java.util.Collection;

/** Assigns palette indices to the persons of a diagram (design D3 of us-161-collaboration-presence). */
public final class CollaborationColours {

	/** Number of colours of the palette ({@code --oea-collab-1} to {@code --oea-collab-12}). */
	public static final int PALETTE = 12;

	private CollaborationColours() {
	}

	/** The preferred index of a person: its ID modulo 12; 0 for the local system admin account. */
	public static int preferred(Long personId) {
		return (personId == null) ? 0 : (int) Math.floorMod(personId, (long) PALETTE);
	}

	/**
	 * The index for a person who is not present yet: the preferred one, or the next free one in
	 * ascending order (wrapping) if another person holds it; the preferred one if all are held.
	 */
	public static int assign(int preferred, Collection<Integer> held) {
		for (int i = 0; i < PALETTE; i++) {
			int index = (preferred + i) % PALETTE;
			if (!held.contains(index)) {
				return index;
			}
		}
		return preferred;
	}

}
