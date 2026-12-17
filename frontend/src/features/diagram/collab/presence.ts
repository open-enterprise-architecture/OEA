import type { Participant, SessionStatus } from './session'

// Helpers of the display of presence (US-161, design D8 of us-161-collaboration-presence).

/** Avatars shown in the header before the rest goes into the list behind "+N". */
export const MAX_AVATARS = 5

/** The full diagram of the contract (REQ-202); shown in "This diagram is full". */
export const PARTICIPANT_LIMIT = 50

/** The CSS color of a participant: the design token of its palette index (`--oea-collab-1` to `--oea-collab-12`). */
export function colourVar(colour: number): string {
  return `var(--oea-collab-${(((colour % 12) + 12) % 12) + 1})`
}

/** Up to two initials of a display name: the first letters of the first two words, or the first two letters of one word. */
export function initials(displayName: string): string {
  const words = displayName.trim().split(/\s+/).filter((word) => word.length > 0)
  if (words.length === 0) {
    return '?'
  }
  const letters = words.length === 1 ? Array.from(words[0]).slice(0, 2) : [Array.from(words[0])[0], Array.from(words[1])[0]]
  return letters.join('').toLocaleUpperCase()
}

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
