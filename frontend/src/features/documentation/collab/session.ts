import * as Y from 'yjs'
import type { TextCodec } from './codec'
import {
  fromBase64,
  MAX_CONTENT_CHARACTERS,
  MAX_SEED_BYTES,
  MAX_UPDATE_BYTES,
  toBase64,
  type ClientMessage,
  type ServerMessage,
  type UpdateEntry,
} from './protocol'
import { mergeWords } from './wordMerge'

/**
 * The shared text of one chapter on the client (design D3, D4, D5, D7, D9 of us-178-document-co-editing).
 *
 * Two Yjs documents belong to it. The editor's document holds everything the person typed. The *confirmed copy* holds
 * exactly the updates of the server up to `applied`: the updates of others as they arrive, the own ones when the
 * server acknowledged them. The text handed in for saving, the snapshot of a compaction and every merge are computed
 * from the confirmed copy only, never from changes the server has not accepted.
 *
 * The session knows no WebSocket and no timer of the browser: messages go out through `send`, come in through
 * `receive`, and time comes from `Clock`. That lets the same code run against the simulated server of the tests.
 */

/** Origin of changes applied to the editor's document that are not the person's: they are never sent. */
export const REMOTE = Symbol('oea-remote')

export interface Clock {
  now(): number
  setTimeout(handler: () => void, delayMs: number): unknown
  clearTimeout(handle: unknown): void
}

export const browserClock: Clock = {
  now: () => Date.now(),
  setTimeout: (handler, delayMs) => setTimeout(handler, delayMs),
  clearTimeout: (handle) => clearTimeout(handle as ReturnType<typeof setTimeout>),
}

/** Collects the changes of this long before they are sent as one update. */
export const BATCH_MS = 100
/** A change is saved this long after the last one, and at the latest this long after the first one that is not saved. */
export const SAVE_IDLE_MS = 1000
export const SAVE_MAX_MS = 2000
/** Joining again is tried this often before the session gives up and keeps the text offline. */
const MAX_JOIN_ATTEMPTS = 5

export type SessionEvent =
  | { type: 'oversized' }
  | { type: 'schema-mismatch' }
  | { type: 'closed'; reason: string; person: string | null }
  | { type: 'writable'; writable: boolean }
  | { type: 'saved'; version: number; seq: number; participant: string | null; content: string | null }
  /** The text could not be merged; `merge-too-large`: the merge or the seed does not fit a message, `attempts`: the joins were refused too often. */
  | { type: 'join-failed'; reason: 'merge-too-large' | 'seed-too-large' | 'attempts' }
  /** A session with `guardLength` did not send its text: it has more than 100,000 characters and is longer than the text of the server. */
  | { type: 'merge-too-long'; characters: number; current: number }
  | { type: 'merge-too-large' }

interface Pending {
  /** The sender the update was made under; a restored session holds updates of former senders (design D3 of us-179). */
  sender: number
  counter: number
  data: Uint8Array
  kind: 'update' | 'merge'
  sent: boolean
  /** The version of the chapter a merge answers. */
  version?: number
}

interface Join {
  epoch: string
  fresh: Y.Doc
  applied: number
  savedSeq: number
  savedVersion: number
  seeding: boolean
  seedCounter: number | null
  /** Sender and counter (`sender:counter`) of the own updates the state already holds, those of former senders included. */
  ownSeen: Set<string>
}

const keyOf = (sender: number, counter: number) => `${sender}:${counter}`

/**
 * What a session holds that must survive a closed page (design D1 and D3 of us-179-offline-document-text). JSON-ready: the Yjs
 * states are Base64. The session of a page that restores it has a new sender ID and new Yjs client IDs; see `ChapterSession.restore`.
 */
export interface SessionSnapshot {
  schema: number
  /** The epoch the confirmed copy belongs to; null for a page that never joined. */
  epoch: string | null
  applied: number
  ownSeq: number
  savedSeq: number
  savedVersion: number
  /** The next join merges instead of catching up; true also while a join runs and after a merge that failed. */
  forced: boolean
  /** The person changed the text since the chapter was opened. */
  wrote: boolean
  /** The editor holds changes the page never joined with. */
  detached: boolean
  /** The confirmed copy as a Yjs update. */
  confirmed: string
  /** Own updates the server did not acknowledge (kind `update` only), each with the sender it was made under. */
  pending: { sender: number; counter: number; data: string }[]
  /** The document of the editor as the difference to `confirmed`. */
  doc: string
}

/** The snapshot was made with another schema of the editor than the one of this page. */
export class SchemaMismatchError extends RangeError {
  constructor() {
    super('The snapshot was made with another schema')
  }
}

function randomClientId(): number {
  return Math.floor(Math.random() * 0x1_0000_0000)
}

export interface SessionOptions {
  chapter: string
  codec: TextCodec
  send: (message: ClientMessage) => void
  clock?: Clock
  /** The saved Markdown of the chapter the page read; the confirmed copy of a page that never joined. */
  initialMarkdown: string
  /** Whether the person may write; a reader holds no shared text. */
  writer: boolean
  schema: number
  /** The identity of this client for the counter of its updates; stable for the life of the session. */
  senderId?: number
  onChange?: () => void
  /** Creates the documents of the session; tests give them fixed client numbers so a run can be repeated. */
  docFactory?: () => Y.Doc
  /** Traces for tests of the session. */
  debug?: (line: string) => void
  onEvent?: (event: SessionEvent) => void
  /** Restores the session from a snapshot instead of starting from `initialMarkdown` (a new `senderId` is required then). */
  restore?: SessionSnapshot
  /**
   * The session of the runner (design D5 of us-179-offline-document-text): before it sends anything, it compares the merged text
   * with the text of the server; with more than 100,000 characters (as `sendText` counts) that are more than the server's it sends
   * nothing at all and reports `merge-too-long`. A page session leaves it out and behaves as in US-178.
   */
  guardLength?: boolean
  /** A new Yjs client ID for the documents of a restored session; tests draw it from their seed. */
  clientId?: () => number
}

export class ChapterSession {
  readonly chapter: string

  readonly senderId: number

  /** The document of the editor; replaced (see `generation`) when the session joins another epoch. */
  doc: Y.Doc

  /** Raised whenever `doc` is replaced; the editor is created again for the new document. */
  generation = 0

  confirmed: Y.Doc

  epoch: string | null = null

  applied = 0

  connected = false

  writable: boolean

  closedReason: string | null = null

  /** The text of the chapter has more characters than the limit and is not handed in. */
  tooLong = false

  savedSeq = 0

  savedVersion = 0

  /** Called before a change of others reaches the editor, which then takes the cursor the browser shows. */
  beforeRemote: (() => void) | undefined

  private readonly options: SessionOptions

  private readonly clock: Clock

  private pending: Pending[] = []

  private batch: Uint8Array[] = []

  private batchTimer: unknown = null

  private counter = 0

  private join: Join | null = null

  private joining = false

  private forced = false

  private joinAttempts = 0

  /** The counter of the update that carries the merge of a joined state; the editor is read-only until it is acknowledged. */
  private mergeCounter: number | null = null

  /** Requests for the state that are not answered yet; only the answer to the last one is used. */
  private statesAwaited = 0

  /** Highest seq of an own update that the server accepted. */
  private ownSeq = 0

  /** The editor holds changes the page never joined with (it started without a connection). */
  private detachedChanges = false

  private textTimer: unknown = null

  private firstUnsavedAt: number | null = null


  private textSentFor = -1

  /** The person changed the text since the chapter was opened, in whichever epoch. */
  private wrote = false

  private mergeSentFor: string | null = null

  /** A join or merge failed: the editor holds text that is not merged, and no update says so. */
  private unmerged = false

  /** The guard of the length held the text back: nothing is sent any more. */
  private blocked = false

  private snapshotSentFor = -1

  constructor(options: SessionOptions) {
    this.options = options
    this.chapter = options.chapter
    this.clock = options.clock ?? browserClock
    this.writable = options.writer
    this.senderId = options.senderId ?? Math.floor(Math.random() * Number.MAX_SAFE_INTEGER)
    this.doc = this.newDoc()
    this.confirmed = this.newDoc()
    if (options.restore) {
      this.restoreFrom(options.restore)
    } else {
      options.codec.applyMarkdown(this.doc, options.initialMarkdown)
      Y.applyUpdate(this.confirmed, Y.encodeStateAsUpdate(this.doc))
    }
    this.watch(this.doc)
  }

  /** A new session on the state of a snapshot: see `restore`. */
  private restoreFrom(snapshot: SessionSnapshot): void {
    if (snapshot.schema !== this.options.schema) throw new SchemaMismatchError()
    if (snapshot.pending.some((entry) => entry.sender === this.senderId)) throw new RangeError('A restored session needs a new sender ID')
    // new Yjs client IDs: the former session may have written items under its own that the server holds
    const own = (): Y.Doc => {
      const doc = this.newDoc()
      doc.clientID = this.options.clientId?.() ?? randomClientId()
      return doc
    }
    this.confirmed = own()
    Y.applyUpdate(this.confirmed, fromBase64(snapshot.confirmed))
    this.doc = own()
    Y.applyUpdate(this.doc, Y.encodeStateAsUpdate(this.confirmed))
    Y.applyUpdate(this.doc, fromBase64(snapshot.doc))
    this.epoch = snapshot.epoch
    this.applied = snapshot.applied
    this.ownSeq = snapshot.ownSeq
    this.savedSeq = snapshot.savedSeq
    this.savedVersion = snapshot.savedVersion
    this.forced = snapshot.forced
    this.wrote = snapshot.wrote
    // the counter of the new sender starts at 1; the updates of the former senders keep their own numbers
    this.pending = snapshot.pending.map((entry) => ({ sender: entry.sender, counter: entry.counter, data: fromBase64(entry.data), kind: 'update', sent: false }))
    // what the editor holds beyond the confirmed copy and the pending updates is a change of its own
    const known = new Y.Doc()
    Y.applyUpdate(known, Y.encodeStateAsUpdate(this.confirmed))
    for (const entry of this.pending) Y.applyUpdate(known, entry.data)
    const before = Y.encodeStateAsUpdate(known)
    const extra = Y.encodeStateAsUpdate(this.doc, Y.encodeStateVector(known))
    Y.applyUpdate(known, extra)
    const changed = !sameBytes(before, Y.encodeStateAsUpdate(known))
    if (this.epoch === null) {
      this.detachedChanges = snapshot.detached || changed
    } else if (changed) {
      this.pending.push({ sender: this.senderId, counter: ++this.counter, data: extra, kind: 'update', sent: false })
    }
    if (this.unsaved) this.noteChange()
  }

  /**
   * A session restored from the snapshot of a former one (design D3 of us-179-offline-document-text). It has a new sender ID, so the
   * server's repeat check, which takes every counter up to the highest one of a sender as a repeat, does not swallow its updates;
   * updates of the former senders are never sent under their old counters but as one new update, and the documents get new Yjs
   * client IDs. `options.senderId` must be new.
   */
  static restore(options: Omit<SessionOptions, 'restore' | 'initialMarkdown'>, snapshot: SessionSnapshot): ChapterSession {
    return new ChapterSession({ ...options, initialMarkdown: '', restore: snapshot })
  }

  /**
   * The state a restored session needs, with the batch flushed into the pending updates first. The editor's document is stored as the
   * difference to the confirmed copy, so a page that never joined and changes that are in no pending update are covered.
   */
  snapshot(): SessionSnapshot {
    this.flushBatch()
    return {
      schema: this.options.schema,
      epoch: this.epoch,
      applied: this.applied,
      ownSeq: this.ownSeq,
      savedSeq: this.savedSeq,
      savedVersion: this.savedVersion,
      forced: this.forced || this.joining || this.unmerged,
      wrote: this.wrote,
      detached: this.detachedChanges,
      confirmed: toBase64(Y.encodeStateAsUpdate(this.confirmed)),
      // a merge answer is dropped on a disconnect anyway
      pending: this.pending.filter((entry) => entry.kind === 'update').map((entry) => ({ sender: entry.sender, counter: entry.counter, data: toBase64(entry.data) })),
      doc: toBase64(Y.encodeStateAsUpdate(this.doc, Y.encodeStateVector(this.confirmed))),
    }
  }

  private newDoc(): Y.Doc {
    return this.options.docFactory ? this.options.docFactory() : new Y.Doc()
  }

  /** Whether the editor accepts input: the person may write, the chapter is open and the session is not joining. */
  get editable(): boolean {
    return this.writable && this.closedReason === null && !this.joining && !this.mergeWaiting()
  }

  private mergeWaiting(): boolean {
    return this.mergeCounter !== null && this.pending.some((entry) => entry.sender === this.senderId && entry.counter === this.mergeCounter)
  }

  /** Whether changes of the person are not saved yet. */
  get unsaved(): boolean {
    if (this.epoch === null) return this.detachedChanges
    return this.batch.length > 0 || this.pending.length > 0 || this.ownSeq > this.savedSeq
  }

  /** Own changes the server has not confirmed: collected, not acknowledged, or never joined. A confirmed update is not meant. */
  get unconfirmed(): boolean {
    if (this.epoch === null) return this.detachedChanges
    return this.batch.length > 0 || this.pending.length > 0
  }

  /**
   * Everything the person typed is in the saved text of the chapter: nothing unsaved, no join or merge outstanding. Only then may
   * the copy on the device be deleted; a confirmed update is not enough, its text may never reach the chapter.
   */
  get saved(): boolean {
    return !this.unsaved && !this.joining && !this.forced && !this.unmerged
  }

  /** The person changed the text and everything of it is saved. */
  get stored(): boolean {
    return this.wrote && !this.unsaved
  }

  get joined(): boolean {
    return this.epoch !== null && !this.joining
  }

  /** The Markdown of the editor, for copying and for the check of the limit. */
  text(): string {
    return this.options.codec.toMarkdown(this.doc)
  }

  /** The transport is open: asks for the shared text. */
  connect(): void {
    this.connected = true
    this.statesAwaited = 0
    this.mergeSentFor = null
    this.snapshotSentFor = -1
    // a text that was lost on the wire is sent again
    this.textSentFor = -1
    if (!this.writable || this.closedReason !== null) return
    this.sendEnter()
    this.changed()
  }

  /** The transport broke; the text stays in the editor and is merged when the session returns. */
  disconnect(): void {
    this.connected = false
    this.statesAwaited = 0
    this.join = null
    this.joining = false
    // `forced` stays: a document that was discarded still has to be merged when the session returns
    // an entry that never was part of the editor's document is not sent again
    this.pending = this.pending.filter((entry) => entry.kind === 'update').map((entry) => ({ ...entry, sent: false }))
    this.clearTextTimer()
    this.changed()
  }

  /** Ends the session of the chapter: the editor becomes read-only and keeps its text for copying. */
  close(reason: string, person: string | null = null): void {
    if (this.closedReason !== null) return
    this.closedReason = reason
    this.clearTextTimer()
    this.clearBatchTimer()
    this.options.onEvent?.({ type: 'closed', reason, person })
    this.changed()
  }

  /** The right to write ended or returned. */
  setWritable(writable: boolean): void {
    if (this.writable === writable || this.closedReason !== null) return
    this.writable = writable
    this.options.onEvent?.({ type: 'writable', writable })
    if (writable && this.connected) {
      this.forced = true
      this.sendEnter()
    }
    this.changed()
  }

  receive(message: ServerMessage): void {
    if ('chapter' in message && message.chapter !== this.chapter) return
    switch (message.type) {
      case 'state':
        return this.onState(message)
      case 'seed-request':
        return this.onSeedRequest(message.version, message.content)
      case 'update':
        return this.onEntry(message.epoch, message)
      case 'ack':
        return this.onAck(message)
      case 'reject':
        return this.onReject(message)
      case 'text-request':
        if (this.live(message.epoch)) this.sendText(true)
        return
      case 'text-rejected':
        if (message.reason === 'too-long') this.setTooLong(true)
        else if (message.reason === 'merge-pending') this.armTextTimer(SAVE_IDLE_MS)
        return
      case 'snapshot-request':
        return this.onSnapshotRequest(message.epoch)
      case 'merge-request':
        return this.onMergeRequest(message)
      case 'merge-refused':
        this.pending = this.pending.filter((entry) => !(entry.kind === 'merge' && entry.version === message.version))
        this.mergeSentFor = null
        return
      case 'saved':
        return this.onSaved(message)
      case 'epoch-ended':
        if (this.epoch === message.epoch && this.connected) {
          this.forced = true
          this.sendEnter()
        }
        return
      case 'chapter-closed':
        return this.close(message.reason, message.person)
      default:
        return
    }
  }

  /** Sends what is collected and the text now, and answers when it is saved or the time is up. */
  flush(timeoutMs: number): Promise<boolean> {
    this.flushBatch()
    this.maybeSendText()
    if (!this.unsaved) return Promise.resolve(true)
    return new Promise((resolve) => {
      let done = false
      const finish = (result: boolean) => {
        if (done) return
        done = true
        this.listeners.delete(check)
        this.clock.clearTimeout(timer)
        resolve(result)
      }
      const check = () => {
        if (!this.unsaved) finish(true)
        else this.maybeSendText()
      }
      const timer = this.clock.setTimeout(() => finish(!this.unsaved), timeoutMs)
      this.listeners.add(check)
    })
  }

  private readonly listeners = new Set<() => void>()

  // ---------------------------------------------------------------- local changes

  private watch(doc: Y.Doc): void {
    doc.on('update', (update: Uint8Array, origin: unknown) => {
      if (origin === REMOTE || doc !== this.doc) return
      this.onLocal(update)
    })
  }

  /**
   * Applies a change of others to the document of the editor. Two deletions can leave a table or list without content,
   * which the editor cannot show: it goes in the same transaction, before the editor sees it. The deletion is sent, so
   * that everybody ends with the same text; several clients doing it delete the same element.
   */
  private applyToEditor(bytes: Uint8Array): void {
    this.beforeRemote?.()
    const doc = this.doc
    let removed = false
    Y.transact(
      doc,
      () => {
        Y.applyUpdate(doc, bytes, REMOTE)
        removed = this.writable && this.options.codec.removeEmptied?.(doc) === true
      },
      REMOTE,
      false,
    )
    // against its own state vector a document encodes its deletions only
    if (removed) this.onLocal(Y.encodeStateAsUpdate(doc, Y.encodeStateVector(doc)))
  }

  private onLocal(update: Uint8Array): void {
    this.wrote = true
    this.noteChange()
    if (this.epoch === null) {
      this.detachedChanges = true
      this.changed()
      return
    }
    this.batch.push(update)
    if (this.batchTimer === null) {
      this.batchTimer = this.clock.setTimeout(() => this.flushBatch(), BATCH_MS)
    }
    this.changed()
  }

  private clearBatchTimer(): void {
    if (this.batchTimer !== null) this.clock.clearTimeout(this.batchTimer)
    this.batchTimer = null
  }

  private flushBatch(): void {
    this.clearBatchTimer()
    if (this.batch.length === 0) return
    const data = this.batch.length === 1 ? this.batch[0]! : Y.mergeUpdates(this.batch)
    this.batch = []
    if (data.length > MAX_UPDATE_BYTES) {
      // an update the server would reject: the change is taken back, so the editor holds what the server holds
      this.revertEditor()
      this.options.onEvent?.({ type: 'oversized' })
      return
    }
    this.pending.push({ sender: this.senderId, counter: ++this.counter, data, kind: 'update', sent: false })
    this.trySend()
    this.changed()
  }

  /** The editor continues on the confirmed copy and the updates on their way; the change that was too large is gone. */
  private revertEditor(): void {
    const doc = this.newDoc()
    Y.applyUpdate(doc, Y.encodeStateAsUpdate(this.confirmed), REMOTE)
    // a merge reaches the editor only with its acknowledgement
    for (const entry of this.pending) if (entry.kind === 'update') Y.applyUpdate(doc, entry.data, REMOTE)
    this.doc = doc
    this.watch(doc)
    this.generation++
    this.changed()
  }

  /** Whether sending the text of the editor would lengthen the chapter beyond the limit; then the session sends nothing (`guardLength`). */
  private lengthBlocks(candidate: string, current: string): boolean {
    if (!this.options.guardLength) return false
    const characters = Array.from(candidate).length
    const length = Array.from(current).length
    if (characters <= MAX_CONTENT_CHARACTERS || characters <= length) return false
    this.blocked = true
    this.unmerged = true
    this.options.onEvent?.({ type: 'merge-too-long', characters, current: length })
    return true
  }

  private trySend(): void {
    if (this.blocked) return
    if (!this.connected || !this.joined || !this.writable || this.epoch === null) return
    for (const entry of this.pending) {
      // an update of a former sender is never sent under its counter: the catch-up sends it as one of this sender
      if (entry.sent || entry.sender !== this.senderId) continue
      entry.sent = true
      const base = { chapter: this.chapter, epoch: this.epoch, client: entry.sender, counter: entry.counter, data: toBase64(entry.data) }
      this.options.send({ type: 'update', ...base })
    }
  }

  // ---------------------------------------------------------------- the server

  private sendEnter(): void {
    this.statesAwaited++
    const attached = this.epoch !== null && !this.forced
    this.options.send({
      type: 'enter',
      chapter: this.chapter,
      write: true,
      schema: this.options.schema,
      epoch: attached ? this.epoch : null,
      seq: attached ? this.applied : null,
    })
  }

  private onState(message: Extract<ServerMessage, { type: 'state' }>): void {
    if (this.blocked) return
    this.statesAwaited = Math.max(0, this.statesAwaited - 1)
    if (this.statesAwaited > 0) return
    if (!message.writer) {
      this.setWritable(false)
      return
    }
    if (!this.writable || this.closedReason !== null) return
    if (message.schema !== this.options.schema) {
      this.options.onEvent?.({ type: 'schema-mismatch' })
      return
    }
    if (this.epoch === message.epoch && !this.forced && !this.joining) {
      this.savedSeqFrom(message.savedSeq, message.savedVersion)
      this.catchUp(message)
      return
    }
    this.startJoin(message)
  }

  private savedSeqFrom(seq: number, version: number): void {
    if (seq > this.savedSeq) this.savedSeq = seq
    if (version > this.savedVersion) this.savedVersion = version
  }

  /** Same epoch: the updates this client lacks, then the own ones the server does not have. */
  private catchUp(message: Extract<ServerMessage, { type: 'state' }>): void {
    if (message.snapshot !== null && this.applied < message.snapshotSeq) {
      const bytes = fromBase64(message.snapshot)
      Y.applyUpdate(this.confirmed, bytes, REMOTE)
      this.applyToEditor(bytes)
      this.applied = message.snapshotSeq
    }
    for (const entry of [...message.updates].sort((a, b) => a.seq - b.seq)) {
      if (!this.accept(entry)) return
    }
    if (this.pending.length > 0 && this.lengthBlocks(this.options.codec.toMarkdown(this.doc), this.options.codec.toMarkdown(this.confirmed))) {
      this.changed()
      return
    }
    // what the server did not hand back is sent again, as one update so that a long time offline stays within the rate
    // limit; Yjs ignores what the server holds already
    // a merge answers a version of the chapter and is asked for again if it is still needed: it is never sent as an update,
    // which would bypass the version check of the server
    this.pending = this.pending.filter((entry) => entry.kind === 'update')
    this.mergeSentFor = null
    // (also one update of a former sender: its counter may be at or below the highest one the server holds of that sender)
    if (this.pending.length > 1 || this.pending.some((entry) => entry.sender !== this.senderId)) {
      const data = Y.mergeUpdates(this.pending.map((entry) => entry.data))
      this.pending = [{ sender: this.senderId, counter: ++this.counter, data, kind: 'update', sent: false }]
    }
    this.pending.forEach((entry) => {
      entry.sent = false
    })
    this.trySend()
    this.armTextTimer(SAVE_IDLE_MS)
    this.changed()
  }

  /** Applies the next update of the server to the confirmed copy and the editor; false when a gap needs a new request. */
  private accept(entry: UpdateEntry): boolean {
    if (entry.seq <= this.applied) {
      if (this.dropPending(entry)) this.ownSeq = Math.max(this.ownSeq, entry.seq)
      return true
    }
    if (entry.seq !== this.applied + 1) {
      this.resync()
      return false
    }
    const bytes = fromBase64(entry.data)
    Y.applyUpdate(this.confirmed, bytes, REMOTE)
    this.applyToEditor(bytes)
    this.applied = entry.seq
    if (this.dropPending(entry)) {
      this.ownSeq = Math.max(this.ownSeq, entry.seq)
      this.noteChange()
    }
    return true
  }

  /** Drops the pending update the entry of the server confirms; true when the entry is an update of this client, of a former sender too. */
  private dropPending(entry: { client: number; counter: number }): boolean {
    const before = this.pending.length
    this.pending = this.pending.filter((candidate) => !(candidate.sender === entry.client && candidate.counter === entry.counter))
    return entry.client === this.senderId || this.pending.length !== before
  }

  /** Whether an update of the server was made by this session or by a sender whose pending update it still holds. */
  private isOwnSender(client: number): boolean {
    return client === this.senderId || this.pending.some((entry) => entry.sender === client)
  }

  private resync(): void {
    if (!this.connected) return
    this.sendEnter()
  }

  private onEntry(epoch: string, entry: UpdateEntry): void {
    if (this.join !== null) {
      this.joinEntry(epoch, entry)
      return
    }
    if (epoch !== this.epoch || this.joining) return
    if (this.accept(entry)) {
      this.armTextTimer(SAVE_IDLE_MS)
      this.changed()
    }
  }

  private onAck(message: Extract<ServerMessage, { type: 'ack' }>): void {
    if (this.join !== null) {
      this.joinAck(message)
      return
    }
    if (message.epoch !== this.epoch || this.joining) return
    const entry = this.pending.find((candidate) => candidate.sender === message.client && candidate.counter === message.counter)
    if (!entry) {
      // the server holds an update of this client that is no longer pending and the client has not seen: it lags
      if (message.seq !== null && message.seq > this.applied) this.resync()
      return
    }
    if (message.seq === null) {
      // the server holds it, but its number is not known: the updates are requested again
      this.pending = this.pending.filter((candidate) => candidate !== entry)
      this.resync()
      return
    }
    // an acknowledged update is applied to the confirmed copy; a merge reaches the editor only now
    if (message.seq <= this.applied) {
      // known already, through the catch-up or a compaction: the number of a compacted update is the one of its snapshot
      this.pending = this.pending.filter((candidate) => candidate !== entry)
      this.ownSeq = Math.max(this.ownSeq, message.seq)
      this.noteChange()
      this.armTextTimer(SAVE_IDLE_MS)
      this.changed()
      return
    }
    if (message.seq !== this.applied + 1) {
      this.resync()
      return
    }
    Y.applyUpdate(this.confirmed, entry.data, REMOTE)
    if (entry.kind === 'merge') this.applyToEditor(entry.data)
    if (entry.counter === this.mergeCounter) this.joinAttempts = 0
    this.applied = message.seq
    this.ownSeq = Math.max(this.ownSeq, message.seq)
    this.pending = this.pending.filter((candidate) => candidate !== entry)
    this.noteChange()
    this.armTextTimer(SAVE_IDLE_MS)
    this.changed()
  }

  private onReject(message: Extract<ServerMessage, { type: 'reject' }>): void {
    if (this.join !== null) {
      if (message.client === this.senderId && message.counter === this.join.seedCounter) {
        this.restartJoin()
      }
      return
    }
    if (!this.pending.some((entry) => entry.sender === message.client && entry.counter === message.counter)) return
    if (message.reason === 'forbidden') {
      this.pending = []
      this.batch = []
      this.clearBatchTimer()
      this.setWritable(false)
      return
    }
    // the editor is ahead of the server: its document is discarded, the own text is merged into the server's state
    this.pending = []
    this.batch = []
    this.clearBatchTimer()
    this.forced = true
    if (this.connected) this.sendEnter()
  }

  private onSaved(message: Extract<ServerMessage, { type: 'saved' }>): void {
    // a text of another epoch says nothing about the text of this one
    if (this.epoch === null) {
      // a reader (or a page that never joined) follows the saved text without a shared one
      this.options.onEvent?.({ type: 'saved', version: message.version, seq: message.seq, participant: message.participant, content: message.content ?? null })
      return
    }
    if (message.epoch !== this.epoch || this.joining) return
    this.savedSeqFrom(message.seq, message.version)
    this.options.onEvent?.({ type: 'saved', version: message.version, seq: message.seq, participant: message.participant, content: message.content ?? null })
    if (this.ownSeq <= this.savedSeq) this.firstUnsavedAt = null
    this.changed()
  }

  // ---------------------------------------------------------------- joining

  private startJoin(message: Extract<ServerMessage, { type: 'state' }>): void {
    if (++this.joinAttempts > MAX_JOIN_ATTEMPTS) {
      this.joinAttempts = 0
      this.forced = false
      this.unmerged = true
      this.options.onEvent?.({ type: 'join-failed', reason: 'attempts' })
      return
    }
    this.joining = true
    this.forced = false
    const fresh = this.newDoc()
    const join: Join = {
      epoch: message.epoch,
      fresh,
      applied: 0,
      savedSeq: message.savedSeq,
      savedVersion: message.savedVersion,
      seeding: false,
      seedCounter: null,
      ownSeen: new Set(),
    }
    this.join = join
    if (message.snapshot !== null) {
      Y.applyUpdate(fresh, fromBase64(message.snapshot), REMOTE)
      join.applied = message.snapshotSeq
    }
    for (const entry of [...message.updates].sort((a, b) => a.seq - b.seq)) {
      if (entry.seq <= join.applied) continue
      if (entry.seq !== join.applied + 1) {
        this.restartJoin()
        return
      }
      Y.applyUpdate(fresh, fromBase64(entry.data), REMOTE)
      join.applied = entry.seq
      if (this.isOwnSender(entry.client)) join.ownSeen.add(keyOf(entry.client, entry.counter))
    }
    this.changed()
    if (join.applied > 0) this.finishJoin()
  }

  private restartJoin(): void {
    this.join = null
    this.joining = false
    this.forced = true
    if (this.connected) this.sendEnter()
    this.changed()
  }

  private onSeedRequest(version: number, content: string): void {
    const join = this.join
    if (join === null || join.applied > 0 || join.seeding || !this.connected) return
    const fresh = this.newDoc()
    this.options.codec.applyMarkdown(fresh, content)
    if (Y.encodeStateAsUpdate(fresh).length > MAX_SEED_BYTES) {
      this.unmerged = true
      this.options.onEvent?.({ type: 'join-failed', reason: 'seed-too-large' })
      return
    }
    join.fresh = fresh
    join.seeding = true
    join.seedCounter = ++this.counter
    this.options.send({
      type: 'seed',
      chapter: this.chapter,
      version,
      client: this.senderId,
      counter: join.seedCounter,
      data: toBase64(Y.encodeStateAsUpdate(fresh)),
    })
  }

  private joinEntry(epoch: string, entry: UpdateEntry): void {
    const join = this.join!
    if (epoch !== join.epoch) return
    if (entry.seq <= join.applied) return
    if (entry.seq !== join.applied + 1) {
      this.restartJoin()
      return
    }
    if (join.seeding && !(entry.client === this.senderId && entry.counter === join.seedCounter)) {
      // another client's seed won: the own one is dropped
      this.restartJoin()
      return
    }
    Y.applyUpdate(join.fresh, fromBase64(entry.data), REMOTE)
    join.applied = entry.seq
    if (entry.client === this.senderId && entry.counter === join.seedCounter) join.seeding = false
    if (this.isOwnSender(entry.client)) join.ownSeen.add(keyOf(entry.client, entry.counter))
    this.finishJoin()
  }

  private joinAck(message: Extract<ServerMessage, { type: 'ack' }>): void {
    const join = this.join!
    if (message.epoch !== join.epoch || message.seq === null) {
      if (message.epoch === join.epoch) this.restartJoin()
      return
    }
    if (message.client !== this.senderId || message.counter !== join.seedCounter) return
    if (message.seq <= join.applied) return
    if (message.seq !== join.applied + 1) {
      this.restartJoin()
      return
    }
    join.applied = message.seq
    join.seeding = false
    this.finishJoin()
  }

  /** The state of the server is known: its text is merged with the own one, or taken as it is. */
  private finishJoin(): void {
    const join = this.join!
    const { codec } = this.options
    // the base holds everything of the old state the person had seen: what the server acknowledged, and the own updates
    // it accepted although the acknowledgement did not arrive, so these are not merged in a second time
    const baseDoc = this.newDoc()
    Y.applyUpdate(baseDoc, Y.encodeStateAsUpdate(this.confirmed))
    for (const entry of this.pending) if (join.ownSeen.has(keyOf(entry.sender, entry.counter))) Y.applyUpdate(baseDoc, entry.data)
    const base = codec.toMarkdown(baseDoc)
    const mine = codec.toMarkdown(this.doc)
    const theirs = codec.toMarkdown(join.fresh)
    if (mine === base || mine === theirs) {
      this.adopt()
      return
    }
    const merged = mergeWords(base, theirs, mine)
    if (merged === theirs) {
      this.adopt()
      return
    }
    if (this.lengthBlocks(merged, theirs)) {
      this.join = null
      this.joining = false
      this.forced = false
      this.changed()
      return
    }
    const copy = this.newDoc()
    Y.applyUpdate(copy, Y.encodeStateAsUpdate(join.fresh))
    codec.applyMarkdown(copy, merged)
    const merge = Y.encodeStateAsUpdate(copy, Y.encodeStateVector(join.fresh))
    if (merge.length > MAX_UPDATE_BYTES || Y.encodeStateAsUpdate(join.fresh).length > MAX_SEED_BYTES) {
      // the merge does not fit a message: the text stays in the editor for copying and is not saved
      this.join = null
      this.joining = false
      this.forced = false
      this.unmerged = true
      this.options.onEvent?.({ type: 'join-failed', reason: 'merge-too-large' })
      this.changed()
      return
    }
    this.adopt(merge)
  }

  /** The editor continues on the joined state. */
  private adopt(merge: Uint8Array | null = null): void {
    const join = this.join!
    this.join = null
    this.joining = false
    this.unmerged = false
    // a merge that the server refuses sends the session to join again: the attempts count until it is acknowledged
    if (merge === null) this.joinAttempts = 0
    this.epoch = join.epoch
    this.confirmed = join.fresh
    this.applied = join.applied
    const doc = this.newDoc()
    Y.applyUpdate(doc, Y.encodeStateAsUpdate(join.fresh), REMOTE)
    // an emptied table or list that nobody removed yet
    const removed = Y.transact(doc, () => this.options.codec.removeEmptied?.(doc) === true, REMOTE, false)
    this.doc = doc
    this.watch(doc)
    this.generation++
    this.pending = []
    this.batch = []
    this.clearBatchTimer()
    this.detachedChanges = false
    this.savedSeq = Math.max(join.savedSeq, 0)
    this.savedVersion = join.savedVersion
    this.ownSeq = 0
    this.textSentFor = -1
    if (merge !== null) {
      // the merge goes out like every update of the person; the editor stays read-only until it is acknowledged
      Y.applyUpdate(doc, merge, REMOTE)
      this.mergeCounter = ++this.counter
      this.pending.push({ sender: this.senderId, counter: this.mergeCounter, data: merge, kind: 'update', sent: false })
      this.noteChange()
      this.trySend()
    }
    if (removed && this.writable) this.onLocal(Y.encodeStateAsUpdate(doc, Y.encodeStateVector(doc)))
    this.armTextTimer(SAVE_IDLE_MS)
    this.changed()
  }

  // ---------------------------------------------------------------- compaction, merge, text

  private live(epoch: string): boolean {
    return !this.blocked && this.connected && this.joined && this.writable && this.epoch === epoch
  }

  private onSnapshotRequest(epoch: string): void {
    if (!this.live(epoch) || this.snapshotSentFor === this.applied) return
    this.snapshotSentFor = this.applied
    const data = Y.encodeStateAsUpdate(this.confirmed)
    // a snapshot that does not fit a frame is not sent: the server keeps the updates
    if (data.length > MAX_SEED_BYTES) return
    this.options.send({ type: 'snapshot', chapter: this.chapter, epoch, seq: this.applied, data: toBase64(data) })
  }

  private onMergeRequest(message: Extract<ServerMessage, { type: 'merge-request' }>): void {
    if (!this.live(message.epoch)) return
    const key = `${message.epoch}:${message.version}`
    if (this.mergeSentFor === key && this.pending.some((entry) => entry.kind === 'merge' && entry.version === message.version)) return
    this.mergeSentFor = key
    const { codec } = this.options
    const mine = codec.toMarkdown(this.confirmed)
    // base and content are Markdown of the server; both go through the codec so that notation the editor writes differently
    // (list marks, escapes, table padding) is no change of a person
    const merged = mergeWords(this.normalize(message.base), mine, this.normalize(message.content))
    const copy = this.newDoc()
    Y.applyUpdate(copy, Y.encodeStateAsUpdate(this.confirmed))
    codec.applyMarkdown(copy, merged)
    const data = Y.encodeStateAsUpdate(copy, Y.encodeStateVector(this.confirmed))
    if (data.length > MAX_SEED_BYTES) {
      // it does not fit a frame: the server is not asked again for this version and the text stays as it is
      this.options.onEvent?.({ type: 'merge-too-large' })
      return
    }
    const entry: Pending = { sender: this.senderId, counter: ++this.counter, data, kind: 'merge', sent: true, version: message.version }
    this.pending.push(entry)
    this.options.send({
      type: 'merge',
      chapter: this.chapter,
      epoch: message.epoch,
      version: message.version,
      client: this.senderId,
      counter: entry.counter,
      data: toBase64(data),
    })
  }

  private normalize(markdown: string): string {
    const doc = this.newDoc()
    this.options.codec.applyMarkdown(doc, markdown)
    return this.options.codec.toMarkdown(doc)
  }

  private setTooLong(value: boolean): void {
    if (this.tooLong === value) return
    this.tooLong = value
    this.changed()
  }

  private noteChange(): void {
    const now = this.clock.now()
    this.firstUnsavedAt ??= now
  }

  private clearTextTimer(): void {
    if (this.textTimer !== null) this.clock.clearTimeout(this.textTimer)
    this.textTimer = null
  }

  /** Arms the timer of the text: one second after the last change, two at the latest after the first unsaved one. */
  private armTextTimer(delayMs: number, minimumMs = 0): void {
    if (!this.connected || !this.joined || !this.writable) return
    if (this.ownSeq <= this.savedSeq && this.pending.length === 0 && this.batch.length === 0) return
    this.clearTextTimer()
    const now = this.clock.now()
    const latest = (this.firstUnsavedAt ?? now) + SAVE_MAX_MS
    const wait = Math.max(minimumMs, Math.min(now + delayMs, latest) - now)
    this.textTimer = this.clock.setTimeout(() => {
      this.textTimer = null
      this.maybeSendText()
    }, wait)
  }

  private maybeSendText(): void {
    if (!this.connected || !this.joined || !this.writable) return
    if (this.ownSeq > this.savedSeq) this.sendText(false)
    if (this.pending.length > 0 || this.batch.length > 0) this.armTextTimer(SAVE_IDLE_MS, 200)
  }

  /** Hands in the Markdown of the confirmed copy with the number of the last update it holds. */
  private sendText(requested: boolean): void {
    if (this.epoch === null || this.applied <= this.savedSeq && !requested) return
    if (this.textSentFor === this.applied && !requested) return
    const content = this.options.codec.toMarkdown(this.confirmed)
    const length = Array.from(content).length
    if (length > MAX_CONTENT_CHARACTERS) {
      this.setTooLong(true)
      return
    }
    this.setTooLong(false)
    this.textSentFor = this.applied
    this.options.send({ type: 'text', chapter: this.chapter, epoch: this.epoch, seq: this.applied, content })
  }

  private changed(): void {
    this.options.onChange?.()
    for (const listener of [...this.listeners]) listener()
  }
}

function sameBytes(a: Uint8Array, b: Uint8Array): boolean {
  return a.length === b.length && a.every((value, index) => value === b[index])
}
