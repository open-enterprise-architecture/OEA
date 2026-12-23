import type { Participant, SessionStatus } from './session'
import { colourVar, initials, MAX_AVATARS } from '../../../shared/presence/palette'

// The palette moved to shared/presence (US-168); the diagram keeps importing it from here.
export { colourVar, initials, MAX_AVATARS }

// Helpers of the display of presence (US-161, design D8 of us-161-collaboration-presence).

/** The full diagram of the contract (REQ-202); shown in "This diagram is full". */
export const PARTICIPANT_LIMIT = 50

/** The i18n key of the status text, or undefined while the first connection is made. */
export function statusKey(status: SessionStatus): string | undefined {
  switch (status) {
    case 'live':
      return 'diagrams.collaboration.status.live'
    case 'reconnecting':
      return 'diagrams.collaboration.status.reconnecting'
    case 'session-ended':
      return 'diagrams.collaboration.status.sessionEnded'
    case 'withdrawn':
      return 'diagrams.collaboration.status.withdrawn'
    case 'deleted':
      return 'diagrams.collaboration.status.deleted'
    case 'full':
      return 'diagrams.collaboration.status.full'
    case 'unavailable':
      return 'diagrams.collaboration.status.unavailable'
    default:
      return undefined
  }
}

export type { Participant }
