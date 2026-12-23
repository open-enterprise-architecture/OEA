// The client of the presence of an object (US-168, design D1, D3, D8 of us-168-presence-and-concurrent-editing): opens the
// WebSocket of `/entities/{id}/presence` and its siblings, keeps the list of participants (one entry per person) and the
// field each one edits, and reconnects with growing waits. A lost connection is no error of the view: the view works
// without presence. Imports nothing from `features/`.
import { reactive } from 'vue'

/** The subprotocol of the presence (contract). */
export const PRESENCE_SUBPROTOCOL = 'oea.presence.v1'
/** The waits of the reconnects in seconds; the last one repeats. */
export const BACKOFF_SECONDS = [1, 2, 4, 8, 16, 30]
/** The wait after "object full" (1013) and "instance full". */
export const FULL_RETRY_SECONDS = 30
/** A hidden tab leaves after this time and joins again when visible. */
export const HIDDEN_LEAVE_MS = 60_000

export type PresenceStatus = 'connecting' | 'live' | 'reconnecting' | 'ended' | 'full'

export interface PresenceParticipant {
  participantId: string
  personId: number | null
  displayName: string
  colour: number
  /** the field the participant edits: `name`, `description` or `value:<propertyDefId>`; only in the dialog of a solution */
  focus: string | null
}

/** One entry per person, whatever the number of tabs. */
export interface PresencePerson {
  key: string
  personId: number | null
  displayName: string
  colour: number
  focus: string | null
  /** the connection that is this tab */
  self: boolean
}

/** The part of the browser WebSocket the client uses; tests replace it. */
export interface SocketLike {
  readyState: number
  send(data: string): void
  close(code?: number, reason?: string): void
  onopen: ((event: unknown) => void) | null
  onmessage: ((event: { data: unknown }) => void) | null
  onclose: ((event: { code: number; reason: string }) => void) | null
  onerror: ((event: unknown) => void) | null
}

export interface PresenceOptions {
  /** the path below the API root, e.g. `/entities/5/presence` */
  path: string
  location?: { protocol: string; host: string }
  createSocket?: (url: string, protocols: string[]) => SocketLike
  /** the field edited when the connection opens; told to the others after the welcome */
  focus?: string | null
  /** called with every change of the state */
  onChange?: () => void
}

export interface PresenceState {
  status: PresenceStatus
  participants: PresenceParticipant[]
  selfId: string | undefined
}

export function socketUrl(path: string, location: { protocol: string; host: string }): string {
  const scheme = location.protocol === 'https:' ? 'wss:' : 'ws:'
  return `${scheme}//${location.host}/api/v1${path}`
}

/** One entry per person: the person is the key, a local system admin account its own key; the first tab shows. */
export function persons(participants: PresenceParticipant[], selfId: string | undefined): PresencePerson[] {
  const seen = new Map<string, PresencePerson>()
  for (const participant of participants) {
    const key = participant.personId === null ? `admin:${participant.displayName}` : `person:${participant.personId}`
    const known = seen.get(key)
    const self = participant.participantId === selfId
    if (!known) {
      seen.set(key, { key, personId: participant.personId, displayName: participant.displayName, colour: participant.colour, focus: participant.focus, self })
    } else {
      known.self = known.self || self
      known.focus = known.focus ?? participant.focus
    }
  }
  return [...seen.values()]
}

export interface PresenceConnection {
  state: PresenceState
  /** tells the others which field is edited; `null` leaves the field. Kept while not connected and told after the next welcome. */
  focus(field: string | null): void
  /** leaves; the connection does not reopen */
  close(): void
}

export function openPresence(options: PresenceOptions): PresenceConnection {
  const location = options.location ?? window.location
  const create = options.createSocket ?? ((url: string, protocols: string[]) => new WebSocket(url, protocols) as unknown as SocketLike)
  const state = reactive<PresenceState>({ status: 'connecting', participants: [], selfId: undefined })
  let socket: SocketLike | undefined
  let retry: ReturnType<typeof setTimeout> | undefined
  let closed = false
  let closes = 0
  let wanted: string | null = options.focus ?? null

  function changed() {
    options.onChange?.()
  }

  function schedule(seconds: number) {
    clearTimeout(retry)
    retry = setTimeout(connect, seconds * 1000)
  }

  function connect() {
    retry = undefined
    if (closed) {
      return
    }
    const next = create(socketUrl(options.path, location), [PRESENCE_SUBPROTOCOL])
    socket = next
    next.onmessage = (event) => receive(next, event.data)
    next.onclose = (event) => lost(next, event.code)
    next.onerror = () => undefined
  }

  function lost(from: SocketLike, code: number) {
    if (from !== socket || closed) {
      return
    }
    socket = undefined
    // no stale participants after a reconnect: the welcome of the next connection brings the whole list
    state.participants = []
    state.selfId = undefined
    if (code === 4401 || code === 4403 || code === 4404) {
      state.status = 'ended'
      changed()
      return
    }
    if (code === 1013) {
      state.status = 'full'
      changed()
      return schedule(FULL_RETRY_SECONDS)
    }
    const delay = BACKOFF_SECONDS[Math.min(closes, BACKOFF_SECONDS.length - 1)]
    closes++
    state.status = 'reconnecting'
    changed()
    schedule(delay)
  }

  function receive(from: SocketLike, data: unknown) {
    if (from !== socket || closed || typeof data !== 'string') {
      return
    }
    let message: { type?: string; self?: PresenceParticipant; participants?: PresenceParticipant[]; participant?: PresenceParticipant; participantId?: string; field?: string | null }
    try {
      message = JSON.parse(data)
    } catch {
      return
    }
    switch (message.type) {
      case 'welcome':
        closes = 0
        state.status = 'live'
        state.selfId = message.self?.participantId
        state.participants = message.self ? [message.self, ...(message.participants ?? [])] : [...(message.participants ?? [])]
        if (wanted !== null) tellFocus()
        break
      case 'joined':
        if (message.participant && !state.participants.some((p) => p.participantId === message.participant!.participantId)) {
          state.participants.push(message.participant)
        }
        break
      case 'left':
        state.participants = state.participants.filter((p) => p.participantId !== message.participantId)
        break
      case 'focus': {
        const who = state.participants.find((p) => p.participantId === message.participantId)
        if (who) who.focus = message.field ?? null
        break
      }
      default:
        return
    }
    changed()
  }

  function tellFocus() {
    if (socket && socket.readyState === 1 && state.status === 'live') {
      socket.send(JSON.stringify({ type: 'focus', field: wanted }))
      const self = state.participants.find((p) => p.participantId === state.selfId)
      if (self) self.focus = wanted
    }
  }

  connect()

  return {
    state,
    focus(field) {
      wanted = field
      tellFocus()
    },
    close() {
      closed = true
      clearTimeout(retry)
      retry = undefined
      const last = socket
      socket = undefined
      state.participants = []
      state.selfId = undefined
      last?.close(1000)
    },
  }
}
