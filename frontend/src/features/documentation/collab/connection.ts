import { reactive } from 'vue'
import {
  DOCUMENT_SUBPROTOCOL,
  type ClientMessage,
  type DocumentParticipant,
  type ServerMessage,
} from './protocol'
import { ChapterSession, type SessionOptions } from './session'

// The WebSocket of one document (design D1, D8, D9 of us-178-document-co-editing): one connection for all chapters of the
// document, with a session per chapter the page holds as a writer and a seat per chapter it only reads. The connection
// reconnects with growing waits, keeps what the sessions hold while it is down, and says why it ended.

/** The waits of the reconnects in seconds; the last one repeats. */
export const BACKOFF_SECONDS = [1, 2, 4, 8, 16, 30]
/** The wait after "document full" or "instance full" (1013). */
export const FULL_RETRY_SECONDS = 30
/** A tab in the background leaves after this time unless own changes are not saved. */
export const HIDDEN_LEAVE_MS = 60_000

/** Why the connection will not come back by itself. */
export type EndReason = 'login' | 'access-withdrawn' | 'document-deleted' | 'reload-required' | 'invalid-messages'

export type ConnectionStatus = 'connecting' | 'live' | 'reconnecting' | 'full' | 'ended' | 'left'

export interface SocketLike {
  readyState: number
  send(data: string): void
  close(code?: number, reason?: string): void
  onopen: ((event: unknown) => void) | null
  onmessage: ((event: { data: unknown }) => void) | null
  onclose: ((event: { code: number; reason: string }) => void) | null
  onerror: ((event: unknown) => void) | null
}

export interface ConnectionOptions {
  /** the path below the API root, e.g. `/entities/5/documentation/<collection>/collaboration` */
  path: string
  location?: { protocol: string; host: string }
  createSocket?: (url: string, protocols: string[]) => SocketLike
  onChange?: () => void
}

/** What a reader of a chapter is told: the saved text (at most every 2 s), the end of the chapter, and the structure. */
export interface ReaderSeat {
  saved?: (message: Extract<ServerMessage, { type: 'saved' }>) => void
  closed?: (reason: string, person: string | null) => void
}

export interface Pointer {
  participantId: string
  chapter: string
  block: number
  position: string | null
  x: number
  y: number
}

export interface Cursor {
  participantId: string
  chapter: string
  anchor: string
  head: string
}

/** A hook of the page for the messages that belong to the document, not to a chapter. */
export interface DocumentListener {
  structure?: (version: number, participant: string | null) => void
  renamed?: (message: Extract<ServerMessage, { type: 'renamed' }>) => void
  renameRejected?: (message: Extract<ServerMessage, { type: 'rename-rejected' }>) => void
  access?: (writable: boolean) => void
  cursor?: (message: Extract<ServerMessage, { type: 'cursor' }>) => void
  pointer?: (message: Extract<ServerMessage, { type: 'pointer' }>) => void
  participantLeft?: (participantId: string) => void
}

export interface ConnectionState {
  status: ConnectionStatus
  endReason: EndReason | null
  /** it never opened since the page started: "Live collaboration is not available." */
  everLive: boolean
  selfId: string | undefined
  participants: DocumentParticipant[]
  /** the chapter each participant is in */
  where: Record<string, string | null>
}

export function socketUrl(path: string, location: { protocol: string; host: string }): string {
  const scheme = location.protocol === 'https:' ? 'wss:' : 'ws:'
  return `${scheme}//${location.host}/api/v1${path}`
}

export class DocumentConnection {
  readonly state: ConnectionState = reactive({
    status: 'connecting',
    endReason: null,
    everLive: false,
    selfId: undefined,
    participants: [],
    where: {},
  }) as ConnectionState

  readonly listeners = new Set<DocumentListener>()

  private readonly sessions = new Map<string, ChapterSession>()

  private readonly readers = new Map<string, ReaderSeat>()

  private readonly options: ConnectionOptions

  private socket: SocketLike | undefined

  private retry: ReturnType<typeof setTimeout> | undefined

  private closes = 0

  private stopped = false

  constructor(options: ConnectionOptions) {
    this.options = options
  }

  /** Opens the socket; calling it again after `leave()` joins again. */
  open(): void {
    if (this.socket || this.state.status === 'ended') return
    this.stopped = false
    this.state.status = this.state.everLive ? 'reconnecting' : 'connecting'
    this.connect()
  }

  /** The session of a chapter the person writes; its messages go through this connection. */
  session(options: Omit<SessionOptions, 'send'>): ChapterSession {
    const created = new ChapterSession({ ...options, send: (message) => this.send(message) })
    this.sessions.set(options.chapter, created)
    if (this.live()) created.connect()
    return created
  }

  /** A chapter the person only reads: the connection enters it without writing. */
  read(chapter: string, seat: ReaderSeat): void {
    this.readers.set(chapter, seat)
    if (this.live()) this.send({ type: 'enter', chapter, write: false, schema: 1 })
  }

  /** Leaves a chapter, as a writer or a reader. */
  release(chapter: string): void {
    const session = this.sessions.get(chapter)
    if (session) session.disconnect()
    this.sessions.delete(chapter)
    this.readers.delete(chapter)
    if (this.live()) this.send({ type: 'leave', chapter })
  }

  /** Whether a session holds own changes that are not saved. */
  unsaved(): boolean {
    return [...this.sessions.values()].some((session) => session.unsaved)
  }

  live(): boolean {
    return this.state.status === 'live' && this.socket !== undefined && this.socket.readyState === 1
  }

  send(message: ClientMessage): void {
    if (!this.live()) return
    this.socket!.send(JSON.stringify(message))
  }

  /** Leaves (a tab in the background); the sessions keep their text and merge it when the connection opens again. */
  leave(): void {
    this.stopped = true
    clearTimeout(this.retry)
    this.retry = undefined
    const last = this.socket
    this.socket = undefined
    this.sessions.forEach((session) => session.disconnect())
    this.state.participants = []
    this.state.where = {}
    this.state.selfId = undefined
    if (this.state.status !== 'ended') this.state.status = 'left'
    last?.close(1000)
    this.changed()
  }

  /** Ends the connection for good (the page is closed). */
  close(): void {
    this.leave()
    this.sessions.clear()
    this.readers.clear()
    this.listeners.clear()
  }

  private changed(): void {
    this.options.onChange?.()
  }

  private connect(): void {
    this.retry = undefined
    if (this.stopped) return
    const location = this.options.location ?? window.location
    const create = this.options.createSocket ?? ((url: string, protocols: string[]) => new WebSocket(url, protocols) as unknown as SocketLike)
    const next = create(socketUrl(this.options.path, location), [DOCUMENT_SUBPROTOCOL])
    this.socket = next
    next.onmessage = (event) => this.receive(next, event.data)
    next.onclose = (event) => this.lost(next, event.code, event.reason)
    next.onerror = () => undefined
  }

  private schedule(seconds: number): void {
    clearTimeout(this.retry)
    this.retry = setTimeout(() => this.connect(), seconds * 1000)
  }

  private lost(from: SocketLike, code: number, reason: string): void {
    if (from !== this.socket || this.stopped) return
    this.socket = undefined
    this.sessions.forEach((session) => session.disconnect())
    this.state.participants = []
    this.state.where = {}
    this.state.selfId = undefined
    const ended: Record<number, EndReason> = {
      4401: 'login',
      4403: 'access-withdrawn',
      4404: 'document-deleted',
      4409: 'reload-required',
    }
    if (ended[code] !== undefined) {
      this.state.status = 'ended'
      this.state.endReason = ended[code]!
      this.changed()
      return
    }
    // a connection that was too slow comes back; one that sent invalid messages would only repeat them
    if (code === 1008 && reason !== 'slow-consumer') {
      this.state.status = 'ended'
      this.state.endReason = 'invalid-messages'
      this.changed()
      return
    }
    if (code === 1013) {
      this.state.status = 'full'
      this.changed()
      this.schedule(FULL_RETRY_SECONDS)
      return
    }
    const delay = BACKOFF_SECONDS[Math.min(this.closes, BACKOFF_SECONDS.length - 1)]!
    this.closes++
    this.state.status = 'reconnecting'
    this.changed()
    this.schedule(delay)
  }

  private receive(from: SocketLike, data: unknown): void {
    if (from !== this.socket || this.stopped || typeof data !== 'string') return
    let message: ServerMessage
    try {
      message = JSON.parse(data) as ServerMessage
    } catch {
      return
    }
    switch (message.type) {
      case 'welcome':
        this.closes = 0
        this.state.status = 'live'
        this.state.everLive = true
        this.state.selfId = message.participantId
        this.state.participants = [...message.participants]
        this.state.where = Object.fromEntries(message.participants.map((participant) => [participant.participantId, participant.chapter]))
        this.sessions.forEach((session) => session.connect())
        this.readers.forEach((_seat, chapter) => this.send({ type: 'enter', chapter, write: false, schema: 1 }))
        break
      case 'joined':
        if (!this.state.participants.some((participant) => participant.participantId === message.participant.participantId)) {
          this.state.participants.push(message.participant)
        }
        this.state.where[message.participant.participantId] = message.participant.chapter
        break
      case 'left':
        this.state.participants = this.state.participants.filter((participant) => participant.participantId !== message.participant)
        delete this.state.where[message.participant]
        this.listeners.forEach((listener) => listener.participantLeft?.(message.participant))
        break
      case 'placed':
        this.state.where[message.participantId] = message.chapter
        break
      case 'structure':
        this.listeners.forEach((listener) => listener.structure?.(message.version, message.participant))
        break
      case 'renamed':
        this.listeners.forEach((listener) => listener.renamed?.(message))
        break
      case 'rename-rejected':
        this.listeners.forEach((listener) => listener.renameRejected?.(message))
        break
      case 'access':
        this.sessions.forEach((session) => session.setWritable(message.writable))
        this.listeners.forEach((listener) => listener.access?.(message.writable))
        break
      case 'cursor':
        this.listeners.forEach((listener) => listener.cursor?.(message))
        break
      case 'pointer':
        this.listeners.forEach((listener) => listener.pointer?.(message))
        break
      case 'saved': {
        const session = this.sessions.get(message.chapter)
        if (session) session.receive(message)
        this.readers.get(message.chapter)?.saved?.(message)
        break
      }
      case 'chapter-closed': {
        const session = this.sessions.get(message.chapter)
        if (session) session.receive(message)
        this.readers.get(message.chapter)?.closed?.(message.reason, message.person)
        break
      }
      default:
        if ('chapter' in message) this.sessions.get(message.chapter)?.receive(message)
        else return
    }
    this.changed()
  }
}
