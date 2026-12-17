package io.oea.app.diagram.collaboration;

import java.util.UUID;

/**
 * One connection to a diagram as the others see it.
 *
 * @param personId the person, {@code null} for the local system admin account
 * @param colour index into the palette of 12 colours, 0 to 11
 */
public record Participant(UUID participantId, Long personId, String displayName, int colour) {
}
