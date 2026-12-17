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
  const state = reactive<SessionState>({ status: 'connecting', participants: [], pointers: {}, selections: {} })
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

  function reset() {
    state.participants = []
    state.pointers = {}
    state.selections = {}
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
    reset()
    lastPointer = undefined
    pendingPointer = undefined
    hasPending = false
    if (code === 4401) return stop('session-ended')
    if (code === 4403) return stop('withdrawn')
    if (code === 4404) return stop('deleted')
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
      if (status === 403) return stop('withdrawn')
      if (status === 404) return stop('deleted')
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
        state.pointers = {}
        state.selections = {}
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
      default:
        break
    }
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

  /** Ends the session and clears the state, when the page leaves. */
  function close() {
    closed = true
    clearTimeout(retry)
    clearTimeout(flush)
    const current = socket
    socket = undefined
    current?.close(1000)
    reset()
  }

  connect()

  return { state: readonly(state) as SessionState, pointerMoved, pointerLeft, selectionChanged, close }
}

export type CollaborationSession = ReturnType<typeof createCollaborationSession>

/** What the canvas needs of a session (a story or a test can provide it without a socket). */
export type PresenceSource = Pick<CollaborationSession, 'state' | 'pointerMoved' | 'pointerLeft' | 'selectionChanged'>
