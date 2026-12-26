import { reactive } from 'vue'
import { api } from '../../../shared/api/client'
import { backgroundFetch } from '../../../shared/live/backgroundFetch'
import { session } from '../../../shared/state/session'
import { fetchEntityDocument } from '../api/entityDocumentation'
import { fetchSolutionDocument } from '../api/solutionDocumentation'
import type { ConnectionOptions } from '../collab/connection'
import type { Clock } from '../collab/session'
import { capabilities, ensureCapabilities } from '../state/rendering/capabilities'
import type { DocumentKeeper, KeptEntry } from './documentKeeper'
import type { DocumentRef, KeptSession } from './keptContent'
import type { TransferParams, TransferResult } from './transfer'

// The transfer of the kept chapters (US-179, design D4 and D7 of us-179-offline-document-text): a runner in the application, started by the app
// shell once the session is known, so a text is transferred also when its chapter is not open. One tab at a time (Web Lock
// `oea-offline-document-merge:<personId>`, taken with `ifAvailable`), the documents one after another, every request with `OEA-Background`
// and the socket with `?background=true`: none of it is user input, so the idle timeout of the session stays. The codec, the sessions and the
// connection (Yjs and the schema of the editor) are loaded with a dynamic import, and only when a record of the person exists.

/** The pauses between the probes while chapters are kept, in seconds; the last one repeats. */
export const PROBE_SECONDS = [5, 10, 20, 40, 60]

/** What the main window shows of the transfer. */
export const documentTransfer = reactive({
  /** chapters kept on the device that wait for a transfer */
  waiting: 0,
  merging: false,
  /** chapters saved and chapters listed in the runs since the person last looked */
  transferred: 0,
  listed: 0,
  /** the session ended (401): the chapters are kept until the next login of the same person */
  sessionEnded: false,
  /** chapters deleted for a withdrawn permission, with their number and the reason */
  withdrawn: undefined as { count: number; reason: 'permission' } | undefined,
  /** texts on the device that are listed (not applied) */
  notApplied: 0,
  /** records that could not be opened and were deleted */
  unreadable: 0,
})

/** Resets what the window knows of the transfer (a logout, another person, and specs). */
export function resetDocumentTransfer(): void {
  documentTransfer.waiting = 0
  documentTransfer.merging = false
  documentTransfer.transferred = 0
  documentTransfer.listed = 0
  documentTransfer.sessionEnded = false
  documentTransfer.withdrawn = undefined
  documentTransfer.notApplied = 0
  documentTransfer.unreadable = 0
}

export interface DocumentRunnerOptions {
  keeper: DocumentKeeper
  fetchFn?: () => typeof fetch | undefined
  createSocket?: ConnectionOptions['createSocket']
  location?: ConnectionOptions['location']
  /** the permissions of the person as last known; undefined without a session. Specs replace it. */
  permissions?: () => Set<string> | undefined
  /** replaced by specs */
  clock?: Clock
  timeoutMs?: number
  hidden?: () => boolean
  online?: () => boolean
  locks?: { request(name: string, options: { ifAvailable: true }, callback: (lock: object | null) => Promise<void>): Promise<void> }
  loadTransfer?: () => Promise<{ transferChapters: (params: TransferParams) => Promise<TransferResult>; listEntries: (keeper: DocumentKeeper, entries: KeptEntry[], reason: 'deleted' | 'read-only', detail?: string) => Promise<number> }>
  sessionOptions?: TransferParams['sessionOptions']
}

const documentKey = (document: DocumentRef) =>
  document.kind === 'entity' ? `entity:${document.entityId}:${document.collectionId}` : `solution:${document.solutionId}:${document.documentId}`

const sameDocument = (a: DocumentRef, b: DocumentRef) => documentKey(a) === documentKey(b)

type Group = { document: DocumentRef; entries: KeptEntry[] }

export function createDocumentRunner(options: DocumentRunnerOptions) {
  const { keeper } = options
  const personId = keeper.personId
  const clock = options.clock ?? { now: () => Date.now(), setTimeout: (handler, ms) => setTimeout(handler, ms), clearTimeout: (handle) => clearTimeout(handle as ReturnType<typeof setTimeout>) }
  const hidden = options.hidden ?? (() => typeof document !== 'undefined' && document.visibilityState === 'hidden')
  const online = options.online ?? (() => typeof navigator === 'undefined' || navigator.onLine !== false)
  const loadTransfer = options.loadTransfer ?? (() => import('./transfer'))
  let running = false
  let stopped = false
  /** A 401: nothing is tried until the next login. */
  let loggedOutUntilLogin = false
  let timer: unknown
  let probe = 0

  const permissions = (): Set<string> | undefined => {
    if (options.permissions) return options.permissions()
    return session.me ? new Set(session.me.permissions.map((entry) => entry.permission)) : undefined
  }

  const fetchFn = (): typeof fetch => backgroundFetch(options.fetchFn?.())

  function locked(work: () => Promise<void>): Promise<void> {
    const locks = options.locks ?? (typeof navigator !== 'undefined' ? (navigator.locks as unknown as DocumentRunnerOptions['locks']) : undefined)
    if (!locks) return work()
    return locks.request(`oea-offline-document-merge:${personId}`, { ifAvailable: true }, async (lock) => {
      if (lock) await work()
    })
  }

  function cancelTimer() {
    if (timer !== undefined) clock.clearTimeout(timer)
    timer = undefined
  }

  /** The next probe: 5, 10, 20, 40 and then every 60 s while chapters wait. */
  function scheduleProbe() {
    cancelTimer()
    if (stopped || loggedOutUntilLogin || documentTransfer.waiting === 0) return
    const seconds = PROBE_SECONDS[Math.min(probe, PROBE_SECONDS.length - 1)]!
    probe++
    timer = clock.setTimeout(() => {
      timer = undefined
      // no probe while the tab is hidden: it goes on when the tab is shown again
      if (hidden()) return
      void run()
    }, seconds * 1000)
  }

  /** The permissions after a 403 or a withdrawn right: read from the server. */
  async function readPermissions(): Promise<Set<string> | undefined> {
    try {
      const outcome = await api(fetchFn()).get('/me')
      if (!outcome.ok) return undefined
      return new Set((outcome.value as { permissions: { permission: string }[] }).permissions.map((entry) => entry.permission))
    } catch {
      return undefined
    }
  }

  async function dropAll(entries: KeptEntry[], reason: 'permission') {
    for (const entry of entries) await keeper.discard(entry.recordId)
    if (entries.length > 0) {
      documentTransfer.withdrawn = { count: (documentTransfer.withdrawn?.count ?? 0) + entries.length, reason }
    }
  }

  /** Reads the document with `OEA-Background`; `ok: false` carries the status. */
  async function readDocument(document: DocumentRef): Promise<{ ok: true; chapters: Map<string, { title: string; alias: string | null }>; readOnly: boolean; reason: string | null } | { ok: false; status: number }> {
    try {
      const outcome =
        document.kind === 'entity'
          ? await fetchEntityDocument(document.entityId, document.collectionId, undefined, fetchFn())
          : await fetchSolutionDocument(document.solutionId, document.documentId, undefined, fetchFn())
      if (!outcome.ok) return { ok: false, status: outcome.rejection.status }
      const value = outcome.value
      return {
        ok: true,
        chapters: new Map(value.chapters.map((chapter) => [chapter.id, { title: chapter.title, alias: chapter.alias ?? null }])),
        readOnly: value.readOnly,
        reason: value.readOnlyReason ?? null,
      }
    } catch {
      // the network is down
      return { ok: false, status: 0 }
    }
  }

  /** D4 step 1 to 3 for one document; returns whether the run goes on. */
  async function processGroup(group: Group, fresh?: Set<string>): Promise<'next' | 'stop'> {
    // the locks this call took: every one is let go in the end, also when a step throws
    const owned = new Set<string>()
    try {
      return await processOwned(group, owned, fresh)
    } finally {
      for (const id of owned) keeper.letGo(id)
    }
  }

  async function processOwned(group: Group, owned: Set<string>, fresh?: Set<string>): Promise<'next' | 'stop'> {
    const { document } = group
    // the record of a page or another runner is not touched
    const entries: KeptEntry[] = []
    for (const entry of group.entries) {
      // taking is exclusive: a chapter that is open in this tab, or one that a leave still writes, is the page's, not the runner's
      if (await keeper.acquire(entry.recordId, 0)) {
        entries.push(entry)
        owned.add(entry.recordId)
      }
    }
    if (entries.length === 0) return 'next'
    // listing, deleting and the transfer let go of the locks themselves
    const gone = (list: KeptEntry[]) => list.forEach((entry) => owned.delete(entry.recordId))
    const kind = document.kind
    const write = kind === 'entity' ? 'entity:write' : 'solution:write'
    const read = kind === 'entity' ? 'entity:read' : 'solution:read'
    const known = fresh ?? permissions()
    if (known && !known.has(write)) {
      await dropAll(entries, 'permission')
      gone(entries)
      return 'next'
    }
    const outcome = await readDocument(document)
    if (!outcome.ok) {
      if (outcome.status === 404) {
        const { listEntries } = await loadTransfer()
        documentTransfer.listed += await listEntries(keeper, entries, 'deleted')
        gone(entries)
        return 'next'
      }
      if (outcome.status === 401) {
        loggedOutUntilLogin = true
        documentTransfer.sessionEnded = true
        return 'stop'
      }
      if (outcome.status === 403) {
        const current = await readPermissions()
        if (current && !current.has(read)) {
          await dropAll(entries, 'permission')
          gone(entries)
        } else if (current) {
          if (!current.has(write)) {
            await dropAll(entries, 'permission')
            gone(entries)
          } else {
            const { listEntries } = await loadTransfer()
            documentTransfer.listed += await listEntries(keeper, entries, 'read-only', 'forbidden')
            gone(entries)
          }
        }
        return 'next'
      }
      // a failed request, a server error: the records stay for the next probe
      return 'next'
    }
    if (outcome.readOnly) {
      const { listEntries } = await loadTransfer()
      documentTransfer.listed += await listEntries(keeper, entries, 'read-only', outcome.reason ?? undefined)
      gone(entries)
      return 'next'
    }
    // a chapter that is not in the document any more is listed as deleted
    const missing = entries.filter((entry) => !outcome.chapters.has(entry.content.chapterId))
    if (missing.length > 0) {
      const { listEntries } = await loadTransfer()
      documentTransfer.listed += await listEntries(keeper, missing, 'deleted')
      gone(missing)
    }
    const present = entries.filter((entry) => outcome.chapters.has(entry.content.chapterId))
    if (present.length === 0) return 'next'
    // the instance without the collaboration keeps the records; the chapter offers the text for copying
    await ensureCapabilities(fetchFn())
    if (capabilities.documentCollaboration === false) {
      return 'next'
    }
    const { transferChapters } = await loadTransfer()
    const path =
      document.kind === 'entity'
        ? `/entities/${document.entityId}/documentation/${encodeURIComponent(document.collectionId)}/collaboration`
        : `/solutions/${encodeURIComponent(document.solutionId)}/documents/${encodeURIComponent(document.documentId)}/collaboration`
    const result = await transferChapters({
      keeper,
      entries: present,
      path,
      online: outcome.chapters,
      createSocket: options.createSocket,
      location: options.location,
      clock: options.clock,
      timeoutMs: options.timeoutMs,
      sessionOptions: options.sessionOptions,
    })
    gone(present)
    documentTransfer.transferred += result.saved
    documentTransfer.listed += result.listed
    if (result.ended === 'login') {
      loggedOutUntilLogin = true
      documentTransfer.sessionEnded = true
      return 'stop'
    }
    if (result.ended === 'access' && fresh === undefined) {
      // the right changed during the transfer: `/me` is read and the document is looked at again (step 1)
      const current = await readPermissions()
      if (!current) return 'next'
      const left = (await keeper.list()).filter((entry) => entry.content.kind === 'session' && sameDocument(entry.content.document, document))
      return processGroup({ document, entries: left }, current)
    }
    return 'next'
  }

  async function pass() {
    await refresh()
    const sessions = (await keeper.list()).filter((entry) => entry.content.kind === 'session')
    if (sessions.length === 0) {
      probe = 0
      return
    }
    const groups = new Map<string, Group>()
    for (const entry of sessions) {
      const kept = entry.content as KeptSession
      const key = documentKey(kept.document)
      const group = groups.get(key) ?? { document: kept.document, entries: [] }
      group.entries.push(entry)
      groups.set(key, group)
    }
    documentTransfer.merging = true
    try {
      for (const group of groups.values()) {
        if (stopped || loggedOutUntilLogin) break
        try {
          if ((await processGroup(group)) === 'stop') break
        } catch {
          // one document that fails does not stop the others; its locks are let go, its records stay for the next probe
        }
      }
    } finally {
      documentTransfer.merging = false
    }
    await refresh()
    if (documentTransfer.waiting === 0) probe = 0
  }

  /** Counts the records of the person for the main window: waiting for a transfer and listed (not applied). Returns whether a free one waits. */
  async function refresh(): Promise<boolean> {
    const all = await keeper.list()
    const sessions = all.filter((entry) => entry.content.kind === 'session')
    documentTransfer.waiting = sessions.length
    documentTransfer.notApplied = all.length - sessions.length
    documentTransfer.unreadable = keeper.state.unreadable
    return sessions.some((entry) => !keeper.isHeld(entry.recordId))
  }

  let refreshing: Promise<void> | undefined
  let refreshAgain = false

  /**
   * A record of the person changed in this window (a page left a chapter, a write ended): the counts follow, also offline and while a page is
   * open, and a probe is armed when a free record waits. Not a run: the connection may be down. Changes of another tab come with the next
   * pass or when the tab is shown.
   */
  function notify(): Promise<void> {
    if (stopped) return Promise.resolve()
    if (refreshing) {
      refreshAgain = true
      return refreshing
    }
    refreshing = (async () => {
      do {
        refreshAgain = false
        if ((await refresh().catch(() => false)) && timer === undefined && !running && !loggedOutUntilLogin) scheduleProbe()
      } while (refreshAgain)
    })().finally(() => {
      refreshing = undefined
    })
    return refreshing
  }

  /** Runs one pass now: not while hidden, offline, stopped or after a 401; one document at a time, one tab at a time. */
  async function run(): Promise<void> {
    if (running || stopped || loggedOutUntilLogin || keeper.state.stopped || hidden() || !online()) return
    running = true
    try {
      await locked(pass)
    } catch {
      // the next probe tries again
    } finally {
      running = false
      scheduleProbe()
    }
  }

  return {
    /** A reason to try now: the session was shown, `online`, the connection is back. */
    trigger: () => {
      probe = 0
      // the counts of the main window are read also when nothing can run now (offline, hidden)
      void notify()
      return run()
    },
    /** The same person logged in again after a 401: the pause ends. */
    resume: () => {
      loggedOutUntilLogin = false
      documentTransfer.sessionEnded = false
      probe = 0
      return run()
    },
    /** The stream reported the end of the session: nothing is tried until the next login of the same person. */
    endSession: () => {
      loggedOutUntilLogin = true
      documentTransfer.sessionEnded = true
      cancelTimer()
    },
    /** The tab is shown again: probes that were skipped go on. */
    shown: () => {
      void notify()
    },
    notify,
    stop: () => {
      stopped = true
      cancelTimer()
    },
    state: () => ({ running, stopped, loggedOutUntilLogin }),
  }
}

export type DocumentRunner = ReturnType<typeof createDocumentRunner>
