import { reactive } from 'vue'
import type { CollaborationSession, DragShape, Participant, Pointer, RemoteDrag, ReplayResult, SessionState, SessionStatus, SubmitResult, WireOperation } from '../features/diagram/collab/session'

// A collaboration session without a socket for stories and specs (US-161): the state is given, the input of the page goes nowhere.
export function fakeSession(state: { status?: SessionStatus; participants: Participant[]; pointers?: Record<string, Pointer>; selections?: Record<string, string[]>; drags?: Record<string, RemoteDrag> }): CollaborationSession {
  const full = reactive<SessionState>({ status: state.status ?? 'live', pointers: state.pointers ?? {}, selections: state.selections ?? {}, drags: state.drags ?? {}, participants: state.participants, canEdit: true, offlineEditing: false, operationSeq: 0 })
  return { state: full, handlers: {}, replay: async () => ({ ok: false as const, code: 'connection-lost', message: '' }), submit: async () => ({ ok: false as const, code: 'connection-lost', target: null, index: null, message: '' }), viewRead: () => undefined, pause: () => undefined, resume: () => undefined, holdsChanges: () => false, pointerMoved: () => undefined, pointerLeft: () => undefined, selectionChanged: () => undefined, dragMoved: () => undefined, dragEnded: () => undefined, close: () => undefined }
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

/**

 * A session that accepts every message: the operations sent are recorded, with `numbering` a new entity or connection gets the next number as its
 * ID, and each message advances the server number. `answer` replaces the answer (a rejection, a lost connection).
 */
export function editingSession(answer?: (ops: WireOperation[]) => SubmitResult | undefined, options: { numbering?: boolean } = { numbering: false }) {
  const session = fakeSession({ participants: [PEOPLE[0]!] })
  const sent: WireOperation[][] = []
  /** what the canvas sent, in order: `drag` (geometry), `op` or `ops`, `end` */
  const events: string[] = []
  const drags: { shapes: DragShape[]; immediate: boolean }[] = []
  session.dragMoved = (shapes: DragShape[], immediate = false) => {
    events.push('drag')
    drags.push({ shapes, immediate })
  }
  session.dragEnded = () => {
    events.push('end')
  }
  /** the replays the canvas sent after an offline phase, and what `answerReplay` returns (by default every group is applied) */
  const replays: { baseSeq: number; groups: WireOperation[][] }[] = []
  const reads: number[] = []
  const handle = { answerReplay: undefined as ((baseSeq: number, groups: WireOperation[][]) => ReplayResult | Promise<ReplayResult>) | undefined }
  session.replay = async (baseSeq: number, groups: WireOperation[][]): Promise<ReplayResult> => {
    replays.push({ baseSeq, groups })
    return handle.answerReplay ? handle.answerReplay(baseSeq, groups) : { ok: true, results: groups.map((_, index) => ({ index, outcome: 'applied' as const, serverSeq: 1000 + index })) }
  }
  session.viewRead = (operationSeq: number) => {
    reads.push(operationSeq)
    ;(session.state as { operationSeq: number }).operationSeq = operationSeq
  }
  let seq = 0
  let counter = 900
  session.submit = async (ops: WireOperation[]): Promise<SubmitResult> => {
    sent.push(ops)
    events.push(ops.length === 1 ? 'op' : 'ops')
    const custom = answer?.(ops)
    if (custom) return custom
    const created: Record<string, number> = {}
    for (const op of ops as unknown as Record<string, unknown>[]) {
      const key = (op.newEntityKey ?? op.newConnectionKey) as string | undefined
      if (options.numbering && key && (op.kind === 'entity.create' || op.kind === 'connection.create')) created[key] = ++counter
    }
    const serverSeq = seq + 1
    seq += ops.length
    return { ok: true, serverSeq, lastServerSeq: seq, diagramVersion: seq, old: ops.map(() => ({})), created }
  }
  return Object.assign(session, { sent, events, drags, replays, reads, handle })
}

/**
 * A session whose server has not answered yet: the canvas shows its changes and keeps them, and the view is not read again (the
 * fixtures of the stories do not keep what the session writes).
 */
export function waitingSession() {
  const session = editingSession()
  session.submit = (ops: WireOperation[]) => {
    session.sent.push(ops)
    session.events.push(ops.length === 1 ? 'op' : 'ops')
    return new Promise<SubmitResult>(() => {})
  }
  return session
}

/** The recording session a canvas under test was mounted with. */
export function presenceOf(wrapper: { props: () => unknown }): ReturnType<typeof editingSession> {
  return (wrapper.props() as { presence: ReturnType<typeof editingSession> }).presence
}
