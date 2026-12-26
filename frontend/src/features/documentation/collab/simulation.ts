import * as Y from 'yjs'
import type { TextCodec } from './codec'
import { FRAGMENT } from './codec'
import {
  fromBase64,
  MAX_CONTENT_CHARACTERS,
  MAX_UPDATE_BYTES,
  toBase64,
  type ClientMessage,
  type ServerMessage,
  type UpdateEntry,
} from './protocol'
import { ChapterSession, type Clock, type SessionEvent, type SessionSnapshot } from './session'
import { plainCodec } from './plainCodec'

// A simulated server and network for the tests of the session. The server follows the rules of the Java server of
// design D4, D5 and D7 of us-178-document-co-editing step by step (one lock, gap-free numbers, dropped duplicates,
// one seed, compaction by a client, merges asked of one writer); the network delivers per connection in order, after
// a random delay, and loses everything in flight when a connection breaks. Time is virtual, so a run is fast and a
// seed reproduces it.

export function prng(seed: number): () => number {
  let state = seed >>> 0
  return () => {
    state = (state + 0x6d2b79f5) >>> 0
    let t = state
    t = Math.imul(t ^ (t >>> 15), t | 1)
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61)
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296
  }
}

interface Row {
  seq: number
  client: number
  counter: number
  bytes: Uint8Array
  person: string
}

interface ServerState {
  epoch: string
  seq: number
  savedSeq: number
  savedVersion: number
  textFloor: number
  snapshotSeq: number
  snapshot: Uint8Array | null
  rows: Row[]
  counters: Map<number, number>
  bytes: number
  merge: { version: number; base: string } | null
  uncoveredSince: number | null
  lastAuthor: string | null
}

interface Transient {
  seedAsk: { conn: number; at: number } | null
  textAsk: { conn: number; at: number } | null
  mergeAsk: { conn: number; at: number } | null
  compaction: { conn: number; at: number } | null
  tooLongFor: number
}

interface Conn {
  id: number
  person: string
  canWrite: boolean
  chapter: string | null
  writer: boolean
  second: number
  count: number
}

export interface ServerOptions {
  /** updates after which a client is asked for a snapshot */
  compactAfter?: number
  maxStateBytes?: number
  /** Whether the state ends when the last writer left and the saved text covers it (D4). */
  endStates?: boolean
}

type Event = { at: number; id: number; run: () => void }

/** Virtual time with timers; shared by the network, the server and the sessions. */
export class VirtualTime implements Clock {
  now_ = 0

  private heap: Event[] = []

  private nextId = 1

  private cancelled = new Set<number>()

  now(): number {
    return this.now_
  }

  setTimeout(handler: () => void, delayMs: number): unknown {
    const id = this.nextId++
    this.push({ at: this.now_ + Math.max(0, delayMs), id, run: handler })
    return id
  }

  clearTimeout(handle: unknown): void {
    this.cancelled.add(handle as number)
  }

  schedule(at: number, run: () => void): void {
    this.push({ at: Math.max(at, this.now_), id: this.nextId++, run })
  }

  private before(a: Event, b: Event): boolean {
    return a.at < b.at || (a.at === b.at && a.id < b.id)
  }

  private push(event: Event): void {
    const heap = this.heap
    heap.push(event)
    let index = heap.length - 1
    while (index > 0) {
      const parent = (index - 1) >> 1
      if (!this.before(heap[index]!, heap[parent]!)) break
      ;[heap[index], heap[parent]] = [heap[parent]!, heap[index]!]
      index = parent
    }
  }

  private pop(): Event {
    const heap = this.heap
    const top = heap[0]!
    const last = heap.pop()!
    if (heap.length > 0) {
      heap[0] = last
      let index = 0
      for (;;) {
        const left = index * 2 + 1
        const right = left + 1
        let smallest = index
        if (left < heap.length && this.before(heap[left]!, heap[smallest]!)) smallest = left
        if (right < heap.length && this.before(heap[right]!, heap[smallest]!)) smallest = right
        if (smallest === index) break
        ;[heap[index], heap[smallest]] = [heap[smallest]!, heap[index]!]
        index = smallest
      }
    }
    return top
  }

  /** Runs everything due up to `now + ms`, in order of time. */
  advance(ms: number): void {
    const until = this.now_ + ms
    let processed = 0
    while (this.heap.length > 0 && this.heap[0]!.at <= until) {
      if (++processed > 2_000_000) throw new Error(`livelock at ${this.now_} ms`)
      const event = this.pop()
      this.now_ = event.at
      if (this.cancelled.delete(event.id)) continue
      event.run()
    }
    this.now_ = until
  }
}

function brief(message: object): string {
  return JSON.stringify(message, (key, value) => (key === 'data' || key === 'snapshot' ? (value ? `<${String(value).length}>` : value) : key === 'content' || key === 'base' ? String(value).slice(0, 40) : key === 'updates' ? (value as unknown[]).map((entry) => (entry as { seq: number }).seq) : value))
}

export interface Chapter {
  content: string
  version: number
}

export class SimServer {
  readonly chapters = new Map<string, Chapter>()

  readonly states = new Map<string, ServerState>()

  private transient = new Map<string, Transient>()

  private conns = new Map<number, Conn>()

  private nextConn = 1

  private epochs = 0

  /** The number of the connection that is open for a client; set by the world. */
  deliver: (conn: number, message: ServerMessage) => void = () => {}

  /** Texts saved, for the checks of the tests. */
  saves: Array<{ chapter: string; version: number; seq: number; person: string }> = []

  private lastSecond = 0

  private readonly time: VirtualTime

  private readonly options: ServerOptions

  constructor(time: VirtualTime, options: ServerOptions = {}) {
    this.time = time
    this.options = options
    const tick = () => {
      this.timers()
      this.time.setTimeout(tick, 100)
    }
    this.time.setTimeout(tick, 100)
  }

  connect(person: string, canWrite = true): number {
    const id = this.nextConn++
    this.conns.set(id, { id, person, canWrite, chapter: null, writer: false, second: -1, count: 0 })
    return id
  }

  disconnect(id: number): void {
    const conn = this.conns.get(id)
    if (!conn) return
    this.leave(conn)
    this.conns.delete(id)
  }

  /** A restart: all connections are gone, the stored states stay, what was asked is forgotten. */
  restart(): void {
    for (const id of [...this.conns.keys()]) this.conns.delete(id)
    this.transient.clear()
  }

  chapterOf(id: string): Chapter {
    let chapter = this.chapters.get(id)
    if (!chapter) {
      chapter = { content: '', version: 1 }
      this.chapters.set(id, chapter)
    }
    return chapter
  }

  private t(chapter: string): Transient {
    let t = this.transient.get(chapter)
    if (!t) {
      t = { seedAsk: null, textAsk: null, mergeAsk: null, compaction: null, tooLongFor: -1 }
      this.transient.set(chapter, t)
    }
    return t
  }

  private writers(chapter: string): Conn[] {
    return [...this.conns.values()].filter((conn) => conn.chapter === chapter && conn.writer)
  }

  private send(conn: Conn | number, message: ServerMessage): void {
    this.deliver(typeof conn === 'number' ? conn : conn.id, message)
  }

  private relay(state: ServerState, chapter: string, except: Conn | null, entry: UpdateEntry): void {
    for (const writer of this.writers(chapter)) {
      if (writer !== except) this.send(writer, { type: 'update', chapter, epoch: state.epoch, ...entry })
    }
  }

  // ------------------------------------------------------------------ messages

  handle(connId: number, message: ClientMessage): void {
    const conn = this.conns.get(connId)
    if (!conn) return
    switch (message.type) {
      case 'enter':
        return this.enter(conn, message)
      case 'leave':
        return this.leave(conn)
      case 'update':
        return this.update(conn, message.chapter, message.epoch, message.client, message.counter, message.data, null)
      case 'seed':
        return this.seed(conn, message)
      case 'merge':
        return this.mergeAnswer(conn, message)
      case 'text':
        return this.text(conn, message)
      case 'snapshot':
        return this.snapshot(conn, message)
      default:
        return
    }
  }

  private enter(conn: Conn, message: Extract<ClientMessage, { type: 'enter' }>): void {
    const chapter = message.chapter
    if (conn.chapter !== null && conn.chapter !== chapter) this.leave(conn)
    if (!message.write) {
      conn.chapter = chapter
      return
    }
    if (!conn.canWrite) {
      this.send(conn, { type: 'state', chapter, epoch: '', schema: message.schema, seq: 0, snapshotSeq: 0, snapshot: null, updates: [], writer: false, savedSeq: 0, savedVersion: 0 })
      return
    }
    conn.chapter = chapter
    conn.writer = true
    let state = this.states.get(chapter)
    if (!state) {
      const content = this.chapterOf(chapter)
      state = {
        epoch: `epoch-${++this.epochs}`,
        seq: 0,
        savedSeq: 0,
        savedVersion: content.version,
        textFloor: 0,
        snapshotSeq: 0,
        snapshot: null,
        rows: [],
        counters: new Map(),
        bytes: 0,
        merge: null,
        uncoveredSince: null,
        lastAuthor: null,
      }
      this.states.set(chapter, state)
    }
    if (state.uncoveredSince !== null) state.uncoveredSince = Math.min(state.uncoveredSince, this.time.now() - 4000)
    this.reply(conn, state, message)
    if (state.seq === 0) this.askSeed(conn.chapter!, conn)
  }

  private reply(conn: Conn, state: ServerState, message: Extract<ClientMessage, { type: 'enter' }>): void {
    const chapter = message.chapter
    const known = message.epoch === state.epoch && message.seq !== null && message.seq !== undefined && message.seq <= state.seq
    const from = known ? message.seq! : 0
    const useSnapshot = state.snapshot !== null && from < state.snapshotSeq
    const rows = state.rows.filter((row) => row.seq > Math.max(from, state.snapshotSeq))
    this.send(conn, {
      type: 'state',
      chapter,
      epoch: state.epoch,
      schema: message.schema,
      seq: state.seq,
      snapshotSeq: useSnapshot ? state.snapshotSeq : 0,
      snapshot: useSnapshot ? toBase64(state.snapshot!) : null,
      updates: rows.map((row) => ({ seq: row.seq, client: row.client, counter: row.counter, data: toBase64(row.bytes), participant: row.person })),
      writer: true,
      savedSeq: state.savedSeq,
      savedVersion: state.savedVersion,
    })
  }

  private askSeed(chapter: string, candidate: Conn | null): void {
    const state = this.states.get(chapter)
    const t = this.t(chapter)
    if (!state || state.seq !== 0) return
    const now = this.time.now()
    if (t.seedAsk && now - t.seedAsk.at < 5000 && this.writers(chapter).some((w) => w.id === t.seedAsk!.conn)) return
    const previous = t.seedAsk?.conn
    const pick = candidate ?? this.writers(chapter).find((writer) => writer.id !== previous) ?? this.writers(chapter)[0]
    if (!pick) {
      t.seedAsk = null
      return
    }
    t.seedAsk = { conn: pick.id, at: now }
    const content = this.chapterOf(chapter)
    this.send(pick, { type: 'seed-request', chapter, version: content.version, content: content.content })
  }

  private seed(conn: Conn, message: Extract<ClientMessage, { type: 'seed' }>): void {
    const chapter = message.chapter
    const state = this.states.get(chapter)
    const t = this.t(chapter)
    const current = this.chapterOf(chapter)
    if (!state || !conn.writer || state.seq !== 0 || t.seedAsk?.conn !== conn.id || message.version !== current.version) {
      this.send(conn, { type: 'reject', chapter, epoch: state?.epoch ?? null, client: message.client, counter: message.counter, reason: 'refused' })
      if (state && state.seq === 0) this.askSeed(chapter, null)
      return
    }
    t.seedAsk = null
    this.accept(conn, chapter, state, message.client, message.counter, fromBase64(message.data))
    // the seed is the saved text: nothing is uncovered
    state.savedSeq = state.seq
    state.savedVersion = current.version
    state.uncoveredSince = null
  }

  private update(conn: Conn, chapter: string, epoch: string, client: number, counter: number, data: string, version: number | null): void {
    const state = this.states.get(chapter)
    const reject = (reason: 'forbidden' | 'too-large' | 'rate-limited' | 'state-full' | 'stale-epoch' | 'refused') =>
      this.send(conn, { type: 'reject', chapter, epoch: state?.epoch ?? null, client, counter, reason })
    if (!conn.canWrite || !conn.writer || conn.chapter !== chapter) return reject('forbidden')
    if (!state || state.epoch !== epoch || state.seq === 0) return reject(state && state.epoch === epoch ? 'refused' : 'stale-epoch')
    const bytes = fromBase64(data)
    if (bytes.length > MAX_UPDATE_BYTES) return reject('too-large')
    const second = Math.floor(this.time.now() / 1000)
    if (conn.second !== second) {
      conn.second = second
      conn.count = 0
    }
    if (++conn.count > 20) return reject('rate-limited')
    if (state.counters.has(client) && state.counters.get(client)! >= counter) {
      const row = state.rows.find((candidate) => candidate.client === client && candidate.counter === counter)
      this.send(conn, { type: 'ack', chapter, epoch, seq: row ? row.seq : state.snapshotSeq, client, counter, duplicate: true })
      return
    }
    if (state.bytes + bytes.length > (this.options.maxStateBytes ?? 8 * 1024 * 1024)) {
      reject('state-full')
      if (state.savedSeq >= state.seq && state.merge === null) this.endEpoch(chapter, state)
      return
    }
    this.accept(conn, chapter, state, client, counter, bytes)
    state.uncoveredSince ??= this.time.now()
    state.lastAuthor = conn.person
    void version
    this.maybeCompact(chapter)
  }

  /** Stores the update under the next number, acknowledges it and relays it. */
  private accept(conn: Conn, chapter: string, state: ServerState, client: number, counter: number, bytes: Uint8Array): number {
    const seq = ++state.seq
    state.rows.push({ seq, client, counter, bytes, person: conn.person })
    state.counters.set(client, counter)
    state.bytes += bytes.length
    this.send(conn, { type: 'ack', chapter, epoch: state.epoch, seq, client, counter })
    this.relay(state, chapter, conn, { seq, client, counter, data: toBase64(bytes), participant: conn.person })
    return seq
  }

  private text(conn: Conn, message: Extract<ClientMessage, { type: 'text' }>): void {
    const chapter = message.chapter
    const state = this.states.get(chapter)
    const reject = (reason: 'superseded' | 'too-long' | 'merge-pending' | 'forbidden') =>
      this.send(conn, { type: 'text-rejected', chapter, epoch: message.epoch, seq: message.seq, reason })
    if (!state || state.epoch !== message.epoch) return
    if (!conn.canWrite || !conn.writer) return reject('forbidden')
    if (state.merge !== null) return reject('merge-pending')
    if (message.seq <= state.savedSeq || message.seq < state.textFloor) return reject('superseded')
    if (message.seq > state.seq) return
    if (Array.from(message.content).length > MAX_CONTENT_CHARACTERS) {
      this.t(chapter).tooLongFor = message.seq
      return reject('too-long')
    }
    const current = this.chapterOf(chapter)
    if (message.content !== current.content) {
      current.content = message.content
      current.version++
    }
    state.savedSeq = message.seq
    state.savedVersion = current.version
    state.uncoveredSince = state.savedSeq >= state.seq ? null : (state.uncoveredSince ?? this.time.now())
    const t = this.t(chapter)
    if (t.textAsk && state.savedSeq >= state.seq) t.textAsk = null
    this.saves.push({ chapter, version: current.version, seq: message.seq, person: conn.person })
    for (const writer of this.writers(chapter)) {
      this.send(writer, { type: 'saved', chapter, epoch: state.epoch, version: current.version, seq: message.seq, participant: conn.person })
    }
  }

  private snapshot(conn: Conn, message: Extract<ClientMessage, { type: 'snapshot' }>): void {
    const state = this.states.get(message.chapter)
    const t = this.t(message.chapter)
    if (!state || state.epoch !== message.epoch || t.compaction?.conn !== conn.id) return
    t.compaction = null
    if (message.seq <= state.snapshotSeq || message.seq > state.seq) return
    state.snapshot = fromBase64(message.data)
    state.snapshotSeq = message.seq
    state.rows = state.rows.filter((row) => row.seq > message.seq)
    state.bytes = state.snapshot.length + state.rows.reduce((sum, row) => sum + row.bytes.length, 0)
  }

  private maybeCompact(chapter: string): void {
    const state = this.states.get(chapter)
    const t = this.t(chapter)
    if (!state || t.compaction) return
    if (state.rows.length <= (this.options.compactAfter ?? 500) && state.bytes <= 1024 * 1024) return
    const pick = this.writers(chapter)[0]
    if (!pick) return
    t.compaction = { conn: pick.id, at: this.time.now() }
    this.send(pick, { type: 'snapshot-request', chapter, epoch: state.epoch })
  }

  private mergeAnswer(conn: Conn, message: Extract<ClientMessage, { type: 'merge' }>): void {
    const chapter = message.chapter
    const state = this.states.get(chapter)
    const t = this.t(chapter)
    if (!state || state.epoch !== message.epoch || !conn.writer || !conn.canWrite || state.merge === null || state.merge.version !== message.version || t.mergeAsk?.conn !== conn.id) {
      this.send(conn, { type: 'merge-refused', chapter, epoch: message.epoch, version: message.version })
      return
    }
    const bytes = fromBase64(message.data)
    if (bytes.length > MAX_UPDATE_BYTES) {
      this.send(conn, { type: 'merge-refused', chapter, epoch: message.epoch, version: message.version })
      return
    }
    state.merge = null
    t.mergeAsk = null
    const seq = this.accept(conn, chapter, state, message.client, message.counter, bytes)
    state.textFloor = seq
    state.uncoveredSince ??= this.time.now()
    state.lastAuthor = conn.person
  }

  private leave(conn: Conn): void {
    const chapter = conn.chapter
    if (chapter === null) return
    const wasWriter = conn.writer
    conn.chapter = null
    conn.writer = false
    if (!wasWriter) return
    const state = this.states.get(chapter)
    if (!state) return
    const t = this.t(chapter)
    if (t.seedAsk?.conn === conn.id) {
      t.seedAsk = null
      this.askSeed(chapter, null)
    }
    if (t.textAsk?.conn === conn.id) t.textAsk = null
    if (t.mergeAsk?.conn === conn.id) {
      t.mergeAsk = null
      this.askMerge(chapter)
    }
    if (t.compaction?.conn === conn.id) t.compaction = null
    if (this.writers(chapter).length === 0 && (this.options.endStates ?? true) && state.savedSeq >= state.seq && state.merge === null) {
      this.states.delete(chapter)
      this.transient.delete(chapter)
    }
  }

  private endEpoch(chapter: string, state: ServerState): void {
    this.states.delete(chapter)
    this.transient.delete(chapter)
    for (const writer of this.writers(chapter)) this.send(writer, { type: 'epoch-ended', chapter, epoch: state.epoch })
  }

  // ------------------------------------------------------------------ writes from elsewhere (D7)

  /** A write through the API, a restore, a resolved conflict or a go-live. */
  externalWrite(chapter: string, content: string): void {
    const current = this.chapterOf(chapter)
    const before = current.content
    current.content = content
    current.version++
    const state = this.states.get(chapter)
    if (!state) return
    if (this.writers(chapter).length === 0 && state.savedSeq >= state.seq && state.merge === null) {
      this.states.delete(chapter)
      this.transient.delete(chapter)
      return
    }
    if (state.merge === null) state.merge = { version: current.version, base: before }
    else state.merge = { version: current.version, base: state.merge.base }
    this.t(chapter).mergeAsk = null
    this.askMerge(chapter)
  }

  private askMerge(chapter: string): void {
    const state = this.states.get(chapter)
    const t = this.t(chapter)
    if (!state || state.merge === null) return
    const writers = this.writers(chapter)
    const previous = t.mergeAsk?.conn
    const pick = writers.find((writer) => writer.id !== previous) ?? writers[0]
    if (!pick) {
      t.mergeAsk = null
      return
    }
    t.mergeAsk = { conn: pick.id, at: this.time.now() }
    this.send(pick, {
      type: 'merge-request',
      chapter,
      epoch: state.epoch,
      version: state.merge.version,
      base: state.merge.base,
      content: this.chapterOf(chapter).content,
    })
  }

  // ------------------------------------------------------------------ timers

  private timers(): void {
    const now = this.time.now()
    for (const [chapter, state] of this.states) {
      const t = this.t(chapter)
      const writers = this.writers(chapter)
      if (state.seq === 0) {
        if (!t.seedAsk || now - t.seedAsk.at >= 5000 || !writers.some((w) => w.id === t.seedAsk!.conn)) {
          this.askSeed(chapter, null)
        }
      }
      if (state.merge !== null && (!t.mergeAsk || now - t.mergeAsk.at >= 5000 || !writers.some((w) => w.id === t.mergeAsk!.conn))) {
        this.askMerge(chapter)
      }
      if (state.merge === null && state.uncoveredSince !== null && now - state.uncoveredSince >= 5000 && t.tooLongFor !== state.seq) {
        if (!t.textAsk || now - t.textAsk.at >= 5000 || !writers.some((w) => w.id === t.textAsk!.conn)) {
          const previous = t.textAsk?.conn
          const pick = writers.find((writer) => writer.id !== previous) ?? writers[0]
          if (pick) {
            t.textAsk = { conn: pick.id, at: now }
            this.send(pick, { type: 'text-request', chapter, epoch: state.epoch, seq: state.seq })
          }
        }
      }
      if (t.compaction && (now - t.compaction.at >= 5000 || !writers.some((w) => w.id === t.compaction!.conn))) t.compaction = null
      this.maybeCompact(chapter)
    }
    void this.lastSecond
  }
}

// -------------------------------------------------------------------- the world

export interface WorldOptions {
  seed: number
  server?: ServerOptions
  /** the delay of a message in ms, from and to */
  delay?: [number, number]
  codec?: TextCodec
}

export class SimClient {
  session: ChapterSession

  conn: number | null = null

  events: SessionEvent[] = []

  /** Messages the session sent while it had no connection are lost, like on a real socket. */
  readonly name: string

  private readonly world: World

  readonly chapter: string

  constructor(name: string, world: World, chapter: string, initialMarkdown: string, canWrite: boolean) {
    this.name = name
    this.world = world
    this.chapter = chapter
    this.canWrite = canWrite
    this.session = this.newSession(initialMarkdown)
  }

  private newSession(initialMarkdown: string, restore?: SessionSnapshot): ChapterSession {
    const world = this.world
    // the session of the closed page may still have a timer: it sends nothing any more
    const token = (this.token = {})
    return new ChapterSession({
      chapter: this.chapter,
      codec: world.codec,
      clock: world.time,
      initialMarkdown,
      writer: true,
      schema: 1,
      senderId: world.nextSender++,
      send: (message) => {
        if (this.token === token) this.sendToServer(message)
      },
      onEvent: (event) => this.events.push(event),
      docFactory: () => world.doc(),
      clientId: () => world.freshClientId(),
      guardLength: this.guardLength,
      restore,
      debug: (line) => world.trace?.push(`${world.time.now()} ${this.name} ${line}`),
    })
  }

  /**
   * The page is closed and opened again from a snapshot: the connection is gone with what was in flight, and the new session has
   * a new sender ID. It is not connected; `connect()` joins it.
   */
  restoreFrom(snapshot: SessionSnapshot): void {
    this.drop()
    this.session = this.newSession('', snapshot)
  }

  canWrite: boolean

  private token: object = {}

  /** The session of a runner compares the length before it sends (design D5 of us-179-offline-document-text); set before `restoreFrom`. */
  guardLength = false

  private sendToServer(message: ClientMessage): void {
    if (this.conn === null) return
    this.world.toServer(this, message)
  }

  connect(): void {
    if (this.conn !== null) return
    this.conn = this.world.server.connect(this.name, this.canWrite)
    this.world.bind(this)
    this.session.connect()
  }

  /** The connection breaks: what is in flight is lost. */
  drop(): void {
    if (this.conn === null) return
    this.world.unbind(this)
    this.world.server.disconnect(this.conn)
    this.conn = null
    this.session.disconnect()
  }

  /** Leaves the chapter the way the page does: the connection stays, the text is handed in first. */
  leaveChapter(): void {
    this.session.close('left')
    if (this.conn !== null) this.sendToServer({ type: 'leave', chapter: this.chapter })
  }
}

export class World {
  readonly time = new VirtualTime()

  readonly server: SimServer

  readonly codec: TextCodec

  readonly rnd: () => number

  nextSender = 1

  private nextClientId = 1000

  /** A Yjs client number for the documents of a restored session, drawn from the seed like those of `doc()`. */
  freshClientId(): number {
    return ++this.nextClientId * 7919 + Math.floor(this.rnd() * 7919)
  }

  /** A document with a client number of its own, drawn from the seed, so a run repeats exactly. */
  doc(): Y.Doc {
    const doc = new Y.Doc()
    doc.clientID = ++this.nextClientId * 7919 + Math.floor(this.rnd() * 7919)
    return doc
  }

  private byConn = new Map<number, SimClient>()

  private lastUp = new Map<number, number>()

  private lastDown = new Map<number, number>()

  private delayRange: [number, number]

  constructor(options: WorldOptions) {
    this.rnd = prng(options.seed)
    this.codec = options.codec ?? plainCodec
    this.server = new SimServer(this.time, options.server)
    this.delayRange = options.delay ?? [0, 80]
    this.server.deliver = (conn, message) => {
      const client = this.byConn.get(conn)
      if (!client) return
      const at = Math.max(this.lastDown.get(conn) ?? 0, this.time.now() + this.delay())
      this.lastDown.set(conn, at)
      this.trace?.push(`${this.time.now()} ${client.name} <- ${message.type} ${brief(message)}`)
      this.time.schedule(at, () => {
        if (client.conn === conn) client.session.receive(message)
      })
    }
  }

  private delay(): number {
    const [low, high] = this.delayRange
    return low + Math.floor(this.rnd() * (high - low + 1))
  }

  bind(client: SimClient): void {
    this.byConn.set(client.conn!, client)
    this.lastUp.delete(client.conn!)
    this.lastDown.delete(client.conn!)
  }

  unbind(client: SimClient): void {
    this.byConn.delete(client.conn!)
  }

  trace: string[] | null = null

  toServer(client: SimClient, message: ClientMessage): void {
    this.trace?.push(`${this.time.now()} ${client.name} -> ${message.type} ${brief(message)}`)
    const conn = client.conn!
    const at = Math.max(this.lastUp.get(conn) ?? 0, this.time.now() + this.delay())
    this.lastUp.set(conn, at)
    // the message is cloned: the network carries data, not objects
    const copy = JSON.parse(JSON.stringify(message)) as ClientMessage
    this.time.schedule(at, () => {
      if (client.conn === conn) this.server.handle(conn, copy)
    })
  }

  client(name: string, chapter: string, initialMarkdown = '', canWrite = true): SimClient {
    return new SimClient(name, this, chapter, initialMarkdown, canWrite)
  }

  /** Runs until nothing is on its way and every client is saved, or the time limit is up. */
  settle(limitMs = 120_000): void {
    const end = this.time.now() + limitMs
    for (let step = 0; this.time.now() < end; step++) {
      this.time.advance(500)
      if (step > 4 && this.quiet()) return
    }
  }

  private quiet(): boolean {
    return [...this.byConn.values()].every((client) => !client.session.unsaved && client.session.joined)
  }
}

/** The paragraphs of a document as plain text (for the tests with the plain codec). */
export function paragraphs(doc: Y.Doc): string[] {
  return doc.getXmlFragment(FRAGMENT).toArray().map((node) => node.toString())
}
