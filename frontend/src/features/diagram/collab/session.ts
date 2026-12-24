import { reactive, readonly } from 'vue'
import { api } from '../../../shared/api/client'
import type { components } from '../../../shared/api/generated/schema'

// The collaboration session of a diagram page (US-161, design D7 of us-161-collaboration-presence; ADR-047): opens the WebSocket
// of the contract operation `getDiagramCollaboration`, keeps the participants, pointers and selections of the others, sends
// the own pointer and selection and reconnects with backoff. The state is reactive for the page and the canvas.

export type Participant = components['schemas']['CollaborationParticipant']

/** The subprotocol of the session (contract). */
export const SUBPROTOCOL = 'oea.collaboration.v1'

/** Where the session stands; the header shows the text of it (design D8). */
export type SessionStatus =
  | 'connecting'
  | 'live'
  | 'reconnecting'
  /** closed on purpose while the page is in the background of the work area (US-173, design D7); no notice, no offline editing */
  | 'paused'
  | 'session-ended'
  | 'withdrawn'
  | 'deleted'
  | 'full'
  | 'unavailable'

/** The pointer of a participant on the canvas, in pt; `null` when it left the canvas. */
export type Pointer = { x: number; y: number } | null

export const BACKOFF_SECONDS = [1, 2, 4, 8, 16, 30]
/** The retry interval after "diagram full" and while the session is not available. */
export const FULL_RETRY_SECONDS = 30
/** Failed handshakes in a row before the page reads the diagram to learn why. */
export const HANDSHAKES_BEFORE_READ = 3
/** Pointer messages per second the client sends (the server relays 30). */
export const POINTERS_PER_SECOND = 20
/** Shapes of a selection message (contract). */
export const MAX_SELECTED = 100

/** The part of the browser WebSocket the session uses; tests replace it. */
export interface SocketLike {
  readyState: number
  send(data: string): void
  close(code?: number, reason?: string): void
  onopen: ((event: unknown) => void) | null
  onmessage: ((event: { data: unknown }) => void) | null
  onclose: ((event: { code: number; reason: string }) => void) | null
  onerror: ((event: unknown) => void) | null
}

/** An operation as the wire carries it (contract schema `CollaborationOperation`). */
export type WireOperation = components['schemas']['CollaborationOperation']

/** The answer of the server to one message of operations. */
export type SubmitResult =
  | { ok: true; serverSeq: number; lastServerSeq: number; diagramVersion: number; old: unknown[]; created: Record<string, number> }
  | { ok: false; code: string; target: string | null; index: number | null; message: string; person?: string }

/** An accepted operation of any participant, in the order of `serverSeq` (design D2 of us-162-diagram-co-editing). */
export interface AppliedOperation {
  serverSeq: number
  diagramVersion: number
  author: { participantId: string | null; personId: number | null; displayName: string }
  op: Record<string, unknown>
}

/** The geometry of one shape during a gesture: absolute canvas position and size in pt (contract `CollaborationDragShape`). */
export type DragShape = components['schemas']['CollaborationDragShape']

/** The drag of another participant: the shapes it moves or resizes, and when the last message arrived (ms, `Date.now()`). */
export interface RemoteDrag {
  shapes: DragShape[]
  at: number
}

/** The shortest time between two drag messages (US-163, design D1 of us-163-live-shape-movement). */
export const DRAG_INTERVAL_MS = 50
/** While a gesture stands still, the last geometry is sent again after this time, so that receivers keep the drag. */
export const DRAG_REPEAT_MS = 1000
/** Shapes of a drag message (contract). */
export const MAX_DRAG_SHAPES = 100

/** The result of one group of a replay (contract `CollaborationReplayedMessage`). */
export interface ReplayGroupResult {
  index: number
  outcome: 'applied' | 'conflict' | 'rejected'
  serverSeq?: number
  created?: Record<string, number>
  person?: string | null
  code?: string
  current?: Record<string, unknown>
}

/** The answer of the server to a replay: the results per group, or the refusal of the whole message. */
export type ReplayResult =
  | { ok: true; results: ReplayGroupResult[] }
  | { ok: false; code: string; message: string }

/** The most operations of one message. */
export const MAX_BATCH = 500

export interface SessionOptions {
  diagramId: string
  /** `location` of the page: the scheme and host of the WebSocket follow it */
  location?: { protocol: string; host: string }
  createSocket?: (url: string, protocols: string[]) => SocketLike
  fetchFn?: typeof fetch
}

export interface SessionState {
  status: SessionStatus
  /** the own participant first, then the others in the order they joined */
  participants: Participant[]
  pointers: Record<string, Pointer>
  selections: Record<string, string[]>
  /** the drags of the others by participant: the geometry of the shapes they move or resize right now (US-163) */
  drags: Record<string, RemoteDrag>
  /** whether the person may change the diagram; changes with the `access` message */
  canEdit: boolean
  /** the connection was lost while the person could edit and the end was not a withdrawal or deletion: the canvas keeps editing (US-164) */
  offlineEditing: boolean
  /** the last `serverSeq` the session has seen: the view read after it carries this number or a higher one */
  operationSeq: number
  /** the last restore a `restored` message announced; the page ends a comparison and reads the threads again on a change */
  lastRestore?: RestoredMessage
}

/** The message about a comment thread (US-165): the summary of the thread and the comment that changed, or `null` for a status or position change. */
export type ThreadMessage = components['schemas']['CollaborationThreadMessage']

/** A restore of a state was applied (US-166, design D5 of us-166-diagram-checkpoints): the last position, the person and the state. */
export type RestoredMessage = components['schemas']['CollaborationRestoredMessage']

/** Handlers of the editing messages; the canvas sets them. */
export interface EditingHandlers {
  /** a restore was applied: the view is read again and the undo stack cleared */
  restored?: (message: RestoredMessage) => void
  /** a comment thread changed (design D3 of us-165) */
  thread?: (message: ThreadMessage) => void
  applied?: (operation: AppliedOperation) => void
  /** the server asks for the view to be read again, or a number is missing */
  resync?: () => void
}

const OPEN = 1

/** Two decimals, as the contract allows. */
function round2(value: number): number {
  return Math.round(value * 100) / 100
}

export function socketUrl(diagramId: string, location: { protocol: string; host: string }): string {
  const scheme = location.protocol === 'https:' ? 'wss:' : 'ws:'
  return `${scheme}//${location.host}/api/v1/diagrams/${encodeURIComponent(diagramId)}/collaboration`
}

export function createCollaborationSession(options: SessionOptions) {
  const location = options.location ?? window.location
  let viewSeq: number | undefined
  const state = reactive<SessionState>({ status: 'connecting', participants: [], pointers: {}, selections: {}, drags: {}, canEdit: false, offlineEditing: false, operationSeq: 0 })
  const handlers: EditingHandlers = {}
  const waiting = new Map<number, (result: SubmitResult) => void>()
  const waitingReplay = new Map<number, (result: ReplayResult) => void>()
  let clientSeq = 0
  /** the person could edit when the connection was lost, and has not been told otherwise since */
  let couldEdit = false
  const create = options.createSocket ?? ((url: string, protocols: string[]) => new WebSocket(url, protocols) as unknown as SocketLike)

  let socket: SocketLike | undefined
  let retry: ReturnType<typeof setTimeout> | undefined
  let closed = false
  let stopped = false
  /** closes since the last welcome: the step of the backoff */
  let closes = 0
  /** handshakes in a row that never opened */
  let refused = 0
  let opened = false
  // the own input, resent after a reconnect (selection) and de-duplicated (pointer)
  let selection: string[] = []
  let lastPointer: Pointer | undefined
  let pendingPointer: Pointer | undefined
  let hasPending = false
  let windowStart = 0
  let sentInWindow = 0
  let flush: ReturnType<typeof setTimeout> | undefined
  // the own drag (US-163): the latest geometry, the time of the last message and the timers of the 50 ms limit and the repetition
  let dragLatest: DragShape[] = []
  let dragLastSent = -Infinity
  let dragWaiting: ReturnType<typeof setTimeout> | undefined
  let dragRepeat: ReturnType<typeof setTimeout> | undefined
  let dragOpen = false

  function dragReset() {
    clearTimeout(dragWaiting)
    clearTimeout(dragRepeat)
    dragWaiting = undefined
    dragRepeat = undefined
    dragOpen = false
    dragLatest = []
  }

  function reset() {
    dragReset()
    // changes without an answer are lost with the connection (the canvas says so after the reconnect)
    waiting.forEach((resolve) => resolve({ ok: false, code: 'connection-lost', target: null, index: null, message: '' }))
    waiting.clear()
    waitingReplay.forEach((resolve) => resolve({ ok: false, code: 'connection-lost', message: '' }))
    waitingReplay.clear()
    state.canEdit = false
    state.participants = []
    state.pointers = {}
    state.selections = {}
    state.drags = {}
  }

  /** The end that takes the right to edit away: nothing is kept for a replay. */
  function ended(status: SessionStatus) {
    couldEdit = false
    state.offlineEditing = false
    stop(status)
  }

  function stop(status: SessionStatus) {
    stopped = true
    state.status = status
    reset()
  }

  function schedule(seconds: number) {
    retry = setTimeout(connect, seconds * 1000)
  }

  function connect() {
    retry = undefined
    if (closed || stopped) {
      return
    }
    opened = false
    const next = create(socketUrl(options.diagramId, location), [SUBPROTOCOL])
    socket = next
    next.onopen = () => {
      opened = true
    }
    next.onmessage = (event) => receive(event.data)
    next.onclose = (event) => lost(next, event.code)
    next.onerror = () => undefined
  }

  function lost(from: SocketLike, code: number) {
    if (from !== socket || closed) {
      return
    }
    socket = undefined
    couldEdit = couldEdit || state.canEdit
    reset()
    state.offlineEditing = couldEdit
    lastPointer = undefined
    pendingPointer = undefined
    hasPending = false
    if (code === 4401) return stop('session-ended')
    if (code === 4403) return ended('withdrawn')
    if (code === 4404) return ended('deleted')
    if (code === 1013) {
      state.status = 'full'
      return schedule(FULL_RETRY_SECONDS)
    }
    const delay = BACKOFF_SECONDS[Math.min(closes, BACKOFF_SECONDS.length - 1)]
    closes++
    if (!opened) {
      refused++
      if (refused >= HANDSHAKES_BEFORE_READ) {
        void whyRefused()
        return
      }
    }
    if (state.status !== 'unavailable') {
      state.status = 'reconnecting'
    }
    schedule(delay)
  }

  /** The browser hides the status of a refused handshake; the diagram read tells why (design D7). */
  async function whyRefused() {
    if (state.status !== 'unavailable') {
      state.status = 'reconnecting'
    }
    const outcome = await api(options.fetchFn ?? fetch).get('/diagrams/{id}', { path: { id: options.diagramId } })
    if (closed) {
      return
    }
    if (!outcome.ok) {
      const status = outcome.rejection.status
      if (status === 401) return stop('session-ended')
      if (status === 403) return ended('withdrawn')
      if (status === 404) return ended('deleted')
    } else {
      state.status = 'unavailable'
    }
    schedule(BACKOFF_SECONDS[BACKOFF_SECONDS.length - 1])
  }

  function receive(data: unknown) {
    if (typeof data !== 'string') {
      return
    }
    let message: Record<string, unknown>
    try {
      message = JSON.parse(data)
    } catch {
      return
    }
    switch (message.type) {
      case 'welcome': {
        closes = 0
        refused = 0
        state.status = 'live'
        state.participants = [message.self as Participant, ...(message.participants as Participant[])]
        state.canEdit = message.canEdit === true
        couldEdit = false
        state.offlineEditing = false
        state.operationSeq = typeof message.operationSeq === 'number' ? message.operationSeq : 0
        // the view the page holds is older than the session: operations in between were missed, the view is read again
        if (viewSeq !== undefined && viewSeq !== state.operationSeq) {
          handlers.resync?.()
        }
        state.pointers = {}
        state.selections = {}
        state.drags = {}
        if (selection.length > 0) {
          send({ type: 'selection', shapeIds: selection })
        }
        break
      }
      case 'joined':
        state.participants = [...state.participants, message.participant as Participant]
        break
      case 'left': {
        const id = message.participantId as string
        state.participants = state.participants.filter((participant) => participant.participantId !== id)
        delete state.pointers[id]
        delete state.selections[id]
        delete state.drags[id]
        break
      }
      case 'pointer': {
        const id = message.participantId as string
        state.pointers[id] = message.x === null || message.y === null ? null : { x: message.x as number, y: message.y as number }
        break
      }
      case 'selection':
        state.selections[message.participantId as string] = message.shapeIds as string[]
        break
      case 'drag': {
        const id = message.participantId as string
        const shapes = Array.isArray(message.shapes) ? (message.shapes as DragShape[]) : []
        if (typeof id !== 'string') break
        if (shapes.length === 0) {
          delete state.drags[id]
        } else {
          state.drags[id] = { shapes, at: Date.now() }
        }
        break
      }
      case 'ack': {
        const resolve = waiting.get(message.clientSeq as number)
        waiting.delete(message.clientSeq as number)
        resolve?.({
          ok: true,
          serverSeq: message.serverSeq as number,
          lastServerSeq: message.lastServerSeq as number,
          diagramVersion: message.diagramVersion as number,
          old: (message.old as unknown[]) ?? [],
          created: (message.created as Record<string, number>) ?? {},
        })
        break
      }
      case 'reject': {
        const replayWaiting = waitingReplay.get(message.clientSeq as number)
        if (replayWaiting) {
          waitingReplay.delete(message.clientSeq as number)
          replayWaiting({ ok: false, code: message.code as string, message: (message.message as string) ?? '' })
          break
        }
        const resolve = waiting.get(message.clientSeq as number)
        waiting.delete(message.clientSeq as number)
        resolve?.({
          ok: false,
          code: message.code as string,
          target: (message.target as string | null) ?? null,
          index: (message.index as number | null) ?? null,
          message: (message.message as string) ?? '',
          person: message.person as string | undefined,
        })
        break
      }
      case 'replayed': {
        const resolve = waitingReplay.get(message.clientSeq as number)
        waitingReplay.delete(message.clientSeq as number)
        resolve?.({ ok: true, results: (message.results as ReplayGroupResult[]) ?? [] })
        break
      }
      case 'applied': {
        const seq = message.serverSeq as number
        if (seq <= state.operationSeq) {
          break
        }
        if (seq !== state.operationSeq + 1) {
          // a number is missing: the view is read again
          handlers.resync?.()
          break
        }
        state.operationSeq = seq
        handlers.applied?.(message as unknown as AppliedOperation)
        break
      }
      case 'restored': {
        const restored = message as unknown as RestoredMessage
        if (restored.serverSeq > state.operationSeq) {
          state.operationSeq = restored.serverSeq
        }
        state.lastRestore = restored
        handlers.restored?.(restored)
        break
      }
      case 'thread':
        handlers.thread?.(message as unknown as ThreadMessage)
        break
      case 'access':
        state.canEdit = message.canEdit === true
        break
      case 'resync':
        handlers.resync?.()
        break
      default:
        break
    }
  }

  /**
   * Sends one operation or a batch of at most 500 (one gesture) and resolves with the answer of the server; a connection that is
   * not open answers `connection-lost` without sending.
   */
  function submit(ops: WireOperation[]): Promise<SubmitResult> {
    if (ops.length === 0 || ops.length > MAX_BATCH || !state.canEdit) {
      return Promise.resolve({ ok: false, code: ops.length > MAX_BATCH ? 'invalid' : 'forbidden', target: null, index: null, message: '' })
    }
    const seq = ++clientSeq
    const sent = send(ops.length === 1 ? { type: 'op', clientSeq: seq, op: ops[0] } : { type: 'ops', clientSeq: seq, ops })
    if (!sent) {
      return Promise.resolve({ ok: false, code: 'connection-lost', target: null, index: null, message: '' })
    }
    return new Promise((resolve) => waiting.set(seq, resolve))
  }

  /**
   * Sends the changes made offline as groups per element (at most 500 groups, 500 operations in all) with the `serverSeq` of the
   * state they were made on, and resolves with the results of the server; a connection that is not open answers `connection-lost`.
   */
  function replay(baseSeq: number, groups: WireOperation[][]): Promise<ReplayResult> {
    const total = groups.reduce((sum, group) => sum + group.length, 0)
    if (groups.length === 0 || groups.length > MAX_BATCH || total > MAX_BATCH || groups.some((group) => group.length === 0) || !state.canEdit) {
      return Promise.resolve({ ok: false, code: state.canEdit ? 'invalid' : 'forbidden', message: '' })
    }
    const seq = ++clientSeq
    if (!send({ type: 'replay', clientSeq: seq, baseSeq, groups: groups.map((ops) => ({ ops })) })) {
      return Promise.resolve({ ok: false, code: 'connection-lost', message: '' })
    }
    return new Promise((resolve) => waitingReplay.set(seq, resolve))
  }

  /** Where the view that the page has read stands: the session applies only the operations above it. */
  function viewRead(operationSeq: number) {
    viewSeq = operationSeq
    state.operationSeq = operationSeq
  }

  function send(message: object): boolean {
    if (socket?.readyState !== OPEN) {
      return false
    }
    socket.send(JSON.stringify(message))
    return true
  }

  function sendPointer(pointer: Pointer) {
    lastPointer = pointer
    const now = Date.now()
    if (now - windowStart >= 1000) {
      windowStart = now
      sentInWindow = 0
    }
    if (sentInWindow >= POINTERS_PER_SECOND) {
      // the latest position waits for the next second
      pendingPointer = pointer
      hasPending = true
      flush ??= setTimeout(() => {
        flush = undefined
        if (hasPending) {
          hasPending = false
          sendPointer(pendingPointer ?? null)
        }
      }, windowStart + 1000 - now)
      return
    }
    sentInWindow++
    send({ type: 'pointer', x: pointer?.x ?? null, y: pointer?.y ?? null })
  }

  function same(a: Pointer | undefined, b: Pointer | undefined): boolean {
    return a !== undefined && (a === b || (a !== null && b !== null && a?.x === b?.x && a?.y === b?.y))
  }

  /** The own pointer at a canvas position in pt (rounded to two decimals); an unchanged position is not sent. */
  function pointerMoved(x: number, y: number) {
    const pointer = { x: round2(x), y: round2(y) }
    if (same(lastPointer, pointer)) {
      return
    }
    sendPointer(pointer)
  }

  /** The own pointer left the canvas. */
  function pointerLeft() {
    if (same(lastPointer, null)) {
      return
    }
    sendPointer(null)
  }

  /** The own selection; more than 100 shapes are cut (the contract's limit). */
  function selectionChanged(shapeIds: string[]) {
    const next = shapeIds.slice(0, MAX_SELECTED)
    if (next.length === selection.length && next.every((id, index) => id === selection[index])) {
      return
    }
    selection = next
    send({ type: 'selection', shapeIds: next })
  }

  function sendDrag() {
    clearTimeout(dragWaiting)
    dragWaiting = undefined
    dragLastSent = Date.now()
    dragOpen = true
    send({ type: 'drag', shapes: dragLatest })
    // nothing changes for a second: the same geometry again, so that the others keep the drag
    clearTimeout(dragRepeat)
    dragRepeat = setTimeout(sendDrag, DRAG_REPEAT_MS)
  }

  /**
   * The geometry of the shapes the own gesture moves or resizes (absolute, in pt; rounded to two decimals). At most one message per
   * 50 ms is sent, with the latest geometry; `immediate` sends it at once (the last geometry at the drop). Without edit access
   * nothing is sent.
   */
  function dragMoved(shapes: DragShape[], immediate = false) {
    if (!state.canEdit || shapes.length === 0) {
      return
    }
    dragLatest = shapes.slice(0, MAX_DRAG_SHAPES).map((shape) => ({ id: shape.id, x: round2(shape.x), y: round2(shape.y), width: round2(shape.width), height: round2(shape.height) }))
    const wait = DRAG_INTERVAL_MS - (Date.now() - dragLastSent)
    if (immediate || wait <= 0) {
      sendDrag()
    } else {
      dragWaiting ??= setTimeout(sendDrag, wait)
    }
  }

  /** The own gesture ended or was cancelled: the others show the shapes at their confirmed geometry again. */
  function dragEnded() {
    const was = dragOpen
    dragReset()
    if (was) {
      send({ type: 'drag', shapes: [] })
    }
  }

  /** Ends the session and clears the state, when the page leaves. */
  function close() {
    closed = true
    clearTimeout(retry)
    clearTimeout(flush)
    dragReset()
    const current = socket
    socket = undefined
    current?.close(1000)
    reset()
  }

  /**
   * Leaves the session while the page is out of view (US-173, design D7 of us-173-work-area-tabs): the socket closes like on `close()`,
   * but the session stays for `resume`. Nothing counts as lost: `couldEdit` and `offlineEditing` stay false and the status is `paused`.
   */
  function pause() {
    if (closed || stopped || state.status === 'paused') return
    clearTimeout(retry)
    retry = undefined
    clearTimeout(flush)
    flush = undefined
    hasPending = false
    pendingPointer = undefined
    lastPointer = undefined
    const current = socket
    socket = undefined
    // the old socket's close is ignored by `lost`, because it is no longer the current one
    current?.close(1000)
    couldEdit = false
    reset()
    state.offlineEditing = false
    state.status = 'paused'
  }

  /** Connects again at once, also when the socket of the pause has not closed yet; the page is read-only until the `welcome`. */
  function resume() {
    if (closed || stopped || state.status !== 'paused') return
    closes = 0
    refused = 0
    state.status = 'connecting'
    connect()
  }

  /** Changes on their way or kept offline: the session does not pause then (design D7). */
  function holdsChanges(): boolean {
    return waiting.size > 0 || waitingReplay.size > 0 || state.offlineEditing
  }

  connect()

  return { state: readonly(state) as SessionState, handlers, pause, resume, holdsChanges, submit, replay, viewRead, pointerMoved, pointerLeft, selectionChanged, dragMoved, dragEnded, close }
}

export type CollaborationSession = ReturnType<typeof createCollaborationSession>

/** What the canvas needs of a session (a story or a test can provide it without a socket). */
export type PresenceSource = Pick<CollaborationSession, 'state' | 'pointerMoved' | 'pointerLeft' | 'selectionChanged' | 'dragMoved' | 'dragEnded'>
