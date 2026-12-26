import { reactive } from 'vue'
import { onLogoutAnywhere } from '../../../shared/offline/logout'
import { openWith, sealWith } from '../../../shared/offline/offlineCrypto'
import { createKeyHolder } from '../../../shared/offline/offlineKeys'
import { browserClock, type Clock } from '../collab/session'
import { documentStore, type DocumentRecord, type DocumentStore } from './documentStore'
import type { KeptContent, KeptListed } from './keptContent'

// Keeps the text of the chapters of one person on the device (US-179, design D1, D2 and D3 of us-179-offline-document-text): fetches
// the key once, writes one record per chapter session (one write at a time, the last one wins, at most one per second), reads the
// records, takes those of closed pages and deletes them only on request of the one that knows they are saved.

const AAD_PREFIX = 'oea-offline-document-v1'
const LOCK_PREFIX = 'oea-offline-document:'
const COUNT_LOCK = 'oea-offline-document-count:'

/** At most this many records of a person are kept; the 201st is refused. */
export const MAX_RECORDS = 200
/** A record is written at most once per this time; one write earlier waits for the rest of it. */
export const WRITE_INTERVAL_MS = 1000
/** The wait for the lock of the record of the chapter that is opened: a reloaded page has released it by then. */
export const CLAIM_WAIT_MS = 2000
const POLL_MS = 50

/**
 * How a write ended: kept on the device; refused by the limit of 200; not possible (no key, no Web Locks, the record is not held,
 * the person logged out); or failed (quota, private mode).
 */
export type WriteOutcome = 'kept' | 'limit' | 'unavailable' | 'failed'

export interface DocumentKeeperOptions {
  personId: number
  fetchFn?: () => typeof fetch | undefined
  store?: () => DocumentStore
  clock?: Clock
  /** Registers the listener that is called when the session ends or the person logs out, also in another tab; returns the function that removes it. */
  end?: (listener: () => void) => () => void
}

/** A record read and decrypted. */
export interface KeptEntry {
  recordId: string
  updatedAt: number
  content: KeptContent
}

/**
 * The default end: a logout of the person in this or another tab of the browser. The end of the session is none: the person goes on
 * typing, the connection ends with 4401, and that text is kept with the key in memory until the next login of the same person (US-179
 * AC4, as US-164 and US-169, whose stores forget the key on logout only).
 */
export function sessionEnd(personId: number): (listener: () => void) => () => void {
  return (listener) =>
    onLogoutAnywhere((who) => {
      if (who === undefined || who === personId) listener()
    })
}

interface Throttle {
  /** The time the last write started. */
  last: number | null
  timer: unknown
  waiting: { content: KeptContent; done: Array<(outcome: WriteOutcome) => void> } | null
}

export function createDocumentKeeper(options: DocumentKeeperOptions) {
  const personId = options.personId
  const store = () => (options.store ?? documentStore)()
  const clock = options.clock ?? browserClock
  const holder = createKeyHolder(options.fetchFn)
  const state = reactive({
    /** records that could not be opened and were deleted since the person last looked */
    unreadable: 0,
    /** the person logged out or the session ended: nothing is written any more */
    stopped: false,
  })
  /** The records whose Web Lock this keeper holds, with the function that releases it. */
  const held = new Map<string, () => void>()
  const throttles = new Map<string, Throttle>()
  let chain: Promise<unknown> = Promise.resolve()
  const watchers = new Set<() => void>()
  /** Tells the watchers that a record was written, deleted or let go (the main window counts, the runner probes). */
  const changed = () => watchers.forEach((watcher) => watcher())
  const stopListening = (options.end ?? sessionEnd(personId))(() => stop())

  const additionalData = (recordId: string) => `${AAD_PREFIX}|${personId}|${recordId}`

  /** Fetches the key of the person; without one (503, request failed) nothing is written. A failed fetch is tried again next time. */
  function start(): Promise<void> {
    return state.stopped ? Promise.resolve() : holder.start()
  }

  function newRecordId(): string {
    return crypto.randomUUID()
  }

  // ---------------------------------------------------------------- the lock of a record

  /** Takes the Web Lock of a record at once; false when another owner holds it or there are no Web Locks (nothing is kept then). */
  async function hold(recordId: string): Promise<boolean> {
    if (state.stopped) return false
    // taking is exclusive in this window too: a page, the runner and a leave that is under way are different owners of one record
    if (held.has(recordId)) return false
    const locks = store().locks()
    if (!locks) return false
    return new Promise<boolean>((resolve) => {
      void locks.request(LOCK_PREFIX + recordId, { ifAvailable: true }, (lock) => {
        if (!lock) {
          resolve(false)
          return false
        }
        return new Promise<boolean>((release) => {
          held.set(recordId, () => release(true))
          resolve(true)
        })
      })
    })
  }

  const sleep = (ms: number) => new Promise<void>((resolve) => clock.setTimeout(resolve, ms))

  /** Takes the lock of a record, waiting for a holder to let go for at most `waitMs`; the last try is made at the deadline. */
  async function acquire(recordId: string, waitMs = 0): Promise<boolean> {
    const deadline = clock.now() + waitMs
    for (;;) {
      if (await hold(recordId)) return true
      const left = deadline - clock.now()
      if (left <= 0 || state.stopped) return false
      await sleep(Math.min(POLL_MS, left))
    }
  }

  /**
   * Leaves a record the keeper holds: writes what waits for its second (`content` replaces it when given), awaits every write queued,
   * then lets go of the lock. Every promise of a waiting write resolves. The record stays; the page and the runner leave a record
   * only this way, so the last second is not lost.
   */
  async function leave(recordId: string, content?: KeptContent): Promise<WriteOutcome | undefined> {
    const throttle = throttles.get(recordId)
    let outcome: WriteOutcome | undefined
    if (throttle && !state.stopped) {
      if (throttle.timer) clock.clearTimeout(throttle.timer)
      throttle.timer = null
      const waiting = throttle.waiting
      throttle.waiting = null
      const latest = content ?? waiting?.content
      if (latest) {
        throttle.last = clock.now()
        outcome = await enqueue(recordId, latest)
        waiting?.done.forEach((done) => done(outcome!))
      }
    } else if (content && held.has(recordId)) {
      outcome = await write(recordId, content, { immediate: true })
    }
    await chain.catch(() => undefined)
    letGo(recordId)
    return outcome
  }

  /** Lets go of the lock of a record at once; a write that waits is dropped (and answered `unavailable`). Use `leave` to keep it. */
  function letGo(recordId: string): void {
    const throttle = throttles.get(recordId)
    if (throttle?.timer) clock.clearTimeout(throttle.timer)
    throttle?.waiting?.done.forEach((done) => done('unavailable'))
    throttles.delete(recordId)
    const was = held.get(recordId)
    was?.()
    held.delete(recordId)
    if (was) changed()
  }

  // ---------------------------------------------------------------- writing

  async function writeNow(recordId: string, content: KeptContent): Promise<WriteOutcome> {
    if (state.stopped || !held.has(recordId)) return 'unavailable'
    await start()
    const key = holder.current()
    if (!key || state.stopped) return 'unavailable'
    try {
      const sealed = await sealWith(key, additionalData(recordId), JSON.stringify(content))
      const locks = store().locks()
      // the check of the limit and the write are one step, so two tabs cannot both take the 200th place
      const put = async (): Promise<WriteOutcome> => {
        if (state.stopped) return 'unavailable'
        const existing = await store().get(personId, recordId)
        if (!existing && (await store().allOf(personId)).length >= MAX_RECORDS) return 'limit'
        await store().put({ personId, recordId, keyId: key.keyId, count: 1, ...sealed, updatedAt: Date.now() })
        changed()
        return 'kept'
      }
      return locks ? ((await locks.request(COUNT_LOCK + personId, put)) as WriteOutcome) : 'unavailable'
    } catch {
      return 'failed'
    }
  }

  /** Writes one after another: the last call wins, none overtakes the one before. */
  function enqueue(recordId: string, content: KeptContent): Promise<WriteOutcome> {
    const next = chain.then(() => writeNow(recordId, content))
    chain = next.catch(() => undefined)
    return next
  }

  /**
   * Writes the content of a record the keeper holds. At most one write per second and record: a call within 999 ms of the last write
   * waits for the rest of the second and is replaced by a later call (the last wins); one 1,000 ms after it writes at once, and so
   * does `immediate` (the page is hidden, a listed record). Without the key or the lock nothing is kept.
   */
  function write(recordId: string, content: KeptContent, writeOptions: { immediate?: boolean } = {}): Promise<WriteOutcome> {
    if (state.stopped || !held.has(recordId)) return Promise.resolve('unavailable')
    let throttle = throttles.get(recordId)
    if (!throttle) {
      throttle = { last: null, timer: null, waiting: null }
      throttles.set(recordId, throttle)
    }
    const now = clock.now()
    const due = throttle.last === null ? 0 : throttle.last + WRITE_INTERVAL_MS - now
    if (writeOptions.immediate || due <= 0) {
      // an earlier call that waits is replaced by this one
      const earlier = throttle.waiting
      throttle.waiting = null
      if (throttle.timer) clock.clearTimeout(throttle.timer)
      throttle.timer = null
      throttle.last = now
      const outcome = enqueue(recordId, content)
      if (earlier) void outcome.then((result) => earlier.done.forEach((done) => done(result)))
      return outcome
    }
    return new Promise((resolve) => {
      const current = throttle!
      const done = current.waiting?.done ?? []
      done.push(resolve)
      current.waiting = { content, done }
      if (current.timer === null) {
        current.timer = clock.setTimeout(() => {
          current.timer = null
          const waiting = current.waiting
          current.waiting = null
          if (!waiting) return
          current.last = clock.now()
          void enqueue(recordId, waiting.content).then((result) => waiting.done.forEach((each) => each(result)))
        }, due)
      }
    })
  }

  /** Resolves when every write started so far has ended (the navigation to the login waits for it). */
  function flushed(): Promise<void> {
    return chain.then(() => undefined)
  }

  // ---------------------------------------------------------------- reading

  /** Opens a record; one that cannot be opened, is malformed or claims another ID is deleted and counted. A key not reachable now leaves it. */
  async function open(record: DocumentRecord): Promise<KeptEntry | undefined> {
    const key = await holder.keyFor(record.keyId)
    if (key === 'unavailable') return undefined
    const text = key === 'gone' ? undefined : await openWith(key, additionalData(record.recordId), record)
    let content: KeptContent | undefined
    try {
      content = text === undefined ? undefined : (JSON.parse(text) as KeptContent)
    } catch {
      content = undefined
    }
    if (!isContent(content) || content.recordId !== record.recordId) {
      await store().remove(record.personId, record.recordId).catch(() => undefined)
      state.unreadable++
      changed()
      return undefined
    }
    return { recordId: record.recordId, updatedAt: record.updatedAt, content }
  }

  /** The records of the person that can be opened, newest first. The records of other persons are never read. */
  async function list(): Promise<KeptEntry[]> {
    if (state.stopped) return []
    await start()
    let records: DocumentRecord[]
    try {
      records = await store().allOf(personId)
    } catch {
      return []
    }
    const entries: KeptEntry[] = []
    for (const record of records) {
      const entry = await open(record)
      if (entry) entries.push(entry)
    }
    return entries.sort((a, b) => b.updatedAt - a.updatedAt)
  }

  /**
   * Takes the newest record of a chapter whose lock is got within `waitMs` (session records only; listed ones are the list's). The lock
   * is held until `letGo`, `release` or `discard`. Further records of the chapter stay for the runner.
   */
  async function claim(match: (content: KeptContent) => boolean, waitMs = CLAIM_WAIT_MS): Promise<KeptEntry | undefined> {
    const deadline = clock.now() + waitMs
    for (const entry of await list()) {
      if (entry.content.kind !== 'session' || !match(entry.content)) continue
      if (await acquire(entry.recordId, Math.max(0, deadline - clock.now()))) {
        // the record may have been deleted or rewritten while the lock was awaited
        const record = await store().get(personId, entry.recordId).catch(() => undefined)
        if (!record) {
          letGo(entry.recordId)
          continue
        }
        const fresh = await open(record)
        if (fresh) return fresh
        letGo(entry.recordId)
      }
    }
    return undefined
  }

  // ---------------------------------------------------------------- deleting

  /**
   * Deletes the record of a session that reports everything saved, and lets go of its lock. A session that does not is not deleted:
   * a confirmed update is not a saved text (design D1).
   */
  async function release(recordId: string, session: { saved: boolean }): Promise<boolean> {
    if (!session.saved) return false
    await discard(recordId)
    return true
  }

  /** Deletes a record whatever it holds: transferred, listed and discarded, or kept for a permission that is withdrawn. */
  async function discard(recordId: string): Promise<void> {
    const throttle = throttles.get(recordId)
    if (throttle) {
      if (throttle.timer) clock.clearTimeout(throttle.timer)
      throttle.timer = null
      const waiting = throttle.waiting
      throttle.waiting = null
      waiting?.done.forEach((done) => done('unavailable'))
    }
    // writes started earlier end first, so none of them brings the record back
    await chain.catch(() => undefined)
    await store().remove(personId, recordId).catch(() => undefined)
    letGo(recordId)
    changed()
  }

  /** Turns a record into a listed one: it holds the reason and both sides as Markdown in place of the session (design D5). */
  function list_(recordId: string, listed: KeptListed): Promise<WriteOutcome> {
    return write(recordId, listed, { immediate: true })
  }

  /** The time of the last write of a record, to see that no other owner wrote it meanwhile (back-forward cache); undefined when it is gone. */
  async function stamp(recordId: string): Promise<number | undefined> {
    try {
      return (await store().get(personId, recordId))?.updatedAt
    } catch {
      return undefined
    }
  }

  /** The number of records of the person, listed ones included. */
  async function count(): Promise<number> {
    try {
      return (await store().allOf(personId)).length
    } catch {
      return 0
    }
  }

  /** The person logged out or the session ended: forgets the key, stops every write and lets go of the locks. */
  function stop(): void {
    if (state.stopped) return
    state.stopped = true
    for (const [recordId, throttle] of throttles) {
      if (throttle.timer) clock.clearTimeout(throttle.timer)
      throttle.waiting?.done.forEach((done) => done('unavailable'))
      throttle.waiting = null
      void recordId
    }
    throttles.clear()
    holder.forget()
    for (const release of held.values()) release()
    held.clear()
    stopListening()
  }

  return {
    personId,
    state,
    start,
    newRecordId,
    hold,
    acquire,
    letGo,
    leave,
    write,
    writeListed: list_,
    flushed,
    list,
    claim,
    release,
    discard,
    count,
    stamp,
    /** Calls back when a record of the person changes in this window; returns the function that removes the listener. */
    watch: (watcher: () => void) => {
      watchers.add(watcher)
      return () => void watchers.delete(watcher)
    },
    stop,
    hasKey: () => holder.current() !== undefined,
    isHeld: (recordId: string) => held.has(recordId),
  }
}

export type DocumentKeeper = ReturnType<typeof createDocumentKeeper>

function isContent(value: unknown): value is KeptContent {
  if (typeof value !== 'object' || value === null) return false
  const content = value as Partial<KeptContent> & { snapshot?: unknown; own?: unknown; base?: unknown }
  if (content.version !== 1 || typeof content.recordId !== 'string' || typeof content.chapterId !== 'string') return false
  if (typeof content.document !== 'object' || content.document === null || typeof content.names !== 'object' || content.names === null) return false
  if (content.kind === 'session') return typeof content.snapshot === 'object' && content.snapshot !== null
  return content.kind === 'listed' && typeof content.own === 'string' && typeof content.base === 'string' && typeof (content as { reason?: unknown }).reason === 'string'
}
