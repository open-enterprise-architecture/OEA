import { reactive } from 'vue'
import type { CollaborationSession, Participant, Pointer, SessionState, SessionStatus } from '../features/diagram/collab/session'

// A collaboration session without a socket for stories and specs (US-161): the state is given, the input of the page goes nowhere.
export function fakeSession(state: { status?: SessionStatus; participants: Participant[]; pointers?: Record<string, Pointer>; selections?: Record<string, string[]> }): CollaborationSession {
  const full = reactive<SessionState>({ status: state.status ?? 'live', pointers: state.pointers ?? {}, selections: state.selections ?? {}, participants: state.participants })
  return { state: full, pointerMoved: () => undefined, pointerLeft: () => undefined, selectionChanged: () => undefined, close: () => undefined }
}

export const PEOPLE: Participant[] = [
  { participantId: 'p-kurt', personId: 1, displayName: 'Kurt Keller', colour: 0 },
  { participantId: 'p-michael', personId: 2, displayName: 'Michael Meier', colour: 4 },
  { participantId: 'p-franz', personId: 3, displayName: 'Franz Frei', colour: 8 },
  { participantId: 'p-nora', personId: 4, displayName: 'Nora Nobel', colour: 2 },
  { participantId: 'p-olga', personId: 5, displayName: 'Olga Ott', colour: 6 },
  { participantId: 'p-paul', personId: 6, displayName: 'Paul Pfister', colour: 10 },
  { participantId: 'p-rita', personId: 7, displayName: 'Rita Roth', colour: 11 },
]
