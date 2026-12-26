import { reactive } from 'vue'
import { sharedCodec } from '../state/sharedCodec'
import { browserClock, type ChapterSession, type Clock, type SessionSnapshot } from '../collab/session'
import type { DocumentKeeper } from './documentKeeper'
import type { DocumentRef, KeptListed, KeptNames, KeptSession, ListedReason, Rename } from './keptContent'

// The keeping of the open chapter of a page (US-179, design D1, D3 and D6 of us-179-offline-document-text): decides when the session of the
// chapter is written to the device, takes the record of the chapter when it is opened, and deletes it when everything is saved. The page
// asks it, so the page itself grows little. One instance per page; one chapter at a time.

/** Own changes the server has not confirmed for this long are kept (online). */
export const KEEP_AFTER_MS = 1000

/** A rename of the person that the server has not confirmed: the own value and the value the person started from. */
export interface KeepRename {
  title?: Rename<string>
  alias?: Rename<string | null>
}

/** The chapter the page opens. */
export interface KeepTarget {
  chapterId: string
  document: DocumentRef
  names: () => KeptNames
  /** The number of the editor's schema; a record with another one is left to the runner. */
  schema: number
}

export interface ChapterKeepingOptions {
  /** The keeper of the person; undefined without one: nothing is kept (readers, "Save", no session). */
  keeper: () => DocumentKeeper | undefined
  /** The connection of the document is live. */
  live: () => boolean
  /** Title and alias the server has not confirmed. */
  rename: () => KeepRename | undefined
  hidden?: () => boolean
  clock?: Clock
  /** Another owner took the record while the page was in the back-forward cache: the page reads the chapter again. */
  taken?: () => void
  /** A record was handed to the runner (the chapter ended in a way the page does not judge): the runner looks at it now. */
  handOver?: () => void
}

/** Reasons of a closed chapter or a refused write that say the permission is gone; the page does not judge them, the runner reads `/me`. */
export const PERMISSION_REASONS = new Set(['access', 'forbidden', 'permission', 'access-withdrawn'])

/** What a record of the chapter gives back when the chapter is opened. */
export interface Claimed {
  snapshot: SessionSnapshot
  /** Kept title and alias to apply (the online value is still the one the person started from). */
  title?: string
  alias?: string | null
  /** A rename whose online value changed meanwhile; it is listed once the session exists. */
  renamed?: KeepRename
}

const sameDocument = (a: DocumentRef, b: DocumentRef) =>
  a.kind === 'entity' ? b.kind === 'entity' && a.entityId === b.entityId && a.collectionId === b.collectionId : b.kind === 'solution' && a.solutionId === b.solutionId && a.documentId === b.documentId

/** Everything of one opened chapter; the functions capture it, so that a chapter opened next does not change what a leaving one does. */
interface Slot {
  target: KeepTarget
  session?: ChapterSession
  recordId?: string
  /** This chapter holds the lock of its record. */
  owns: boolean
  /** The record exists on the device (written or claimed). */
  written: boolean
  /** The record was replaced by a listed one or handed to the runner: the page writes nothing more. */
  listed: boolean
  /** The runner has the record; when the person may write again, the page starts a new one. */
  handed?: boolean
  kept?: boolean
  limit: boolean
  /** A rename that could not be applied: stays in the session record until the listed one is written. */
  carry?: KeepRename
  since: number | null
  timer: unknown
  holding?: Promise<boolean>
  gone: boolean
  cached: boolean
  stampAtHide?: number
}

export function createChapterKeeping(options: ChapterKeepingOptions) {
  const clock = options.clock ?? browserClock
  const hidden = options.hidden ?? (() => typeof document !== 'undefined' && document.visibilityState === 'hidden')
  /** What the page shows of the open chapter: whether the last write kept it, and that the 200 records are full. */
  const state = reactive({ kept: undefined as boolean | undefined, limit: false })
  let current: Slot | undefined
  const slots = new WeakMap<ChapterSession, Slot>()
  const keeper = () => options.keeper()

  const show = (slot: Slot) => {
    if (slot === current) {
      state.kept = slot.kept
      state.limit = slot.limit
    }
  }

  /** What a write holds; the names and the rename are those of the moment the page asked. */
  interface Frame {
    id: string
    names: KeptNames
    rename: KeepRename | undefined
  }

  function merged(slot: Slot, rename: KeepRename | undefined): KeepRename | undefined {
    const carry = slot.carry
    if (!carry) return rename
    return { ...(carry.title && !rename?.title ? { title: carry.title } : {}), ...(carry.alias && !rename?.alias ? { alias: carry.alias } : {}), ...rename }
  }

  function frame(slot: Slot): Frame {
    return { id: slot.recordId!, names: slot.target.names(), rename: merged(slot, options.rename()) }
  }

  function content(slot: Slot, session: ChapterSession, { id, names, rename }: Frame): KeptSession {
    return {
      version: 1,
      kind: 'session',
      recordId: id,
      chapterId: slot.target.chapterId,
      document: slot.target.document,
      names,
      snapshot: session.snapshot(),
      ...(rename?.title ? { title: rename.title } : {}),
      ...(rename?.alias ? { alias: rename.alias } : {}),
    }
  }

  function clearTimer(slot: Slot) {
    if (slot.timer !== undefined) clock.clearTimeout(slot.timer)
    slot.timer = undefined
  }

  /** Starts the claim of the record of this chapter; call it when the page opens a chapter for a writer. */
  async function claim(next: KeepTarget, online: { title: string; alias: string | null }): Promise<Claimed | undefined> {
    abandon()
    const slot: Slot = { target: next, owns: false, written: false, listed: false, limit: false, since: null, timer: undefined, gone: false, cached: false }
    current = slot
    show(slot)
    const k = keeper()
    if (!k) return undefined
    await k.start()
    // without a key no record can be opened; no wait then
    if (!k.hasKey() || slot.gone) return undefined
    const entry = await k.claim((candidate) => candidate.kind === 'session' && candidate.chapterId === next.chapterId && sameDocument(candidate.document, next.document) && candidate.snapshot.schema === next.schema)
    if (!entry || entry.content.kind !== 'session') return undefined
    // the lock is this call's (taking it is exclusive): going back lets go of it and of nothing else
    if (slot.gone) {
      k.letGo(entry.recordId)
      return undefined
    }
    slot.recordId = entry.recordId
    slot.owns = true
    slot.written = true
    const kept = entry.content
    const claimed: Claimed = { snapshot: kept.snapshot }
    const renamed: KeepRename = {}
    if (kept.title) {
      if (kept.title.own === online.title) {
        // the online value is the own one already
      } else if (kept.title.base === online.title) claimed.title = kept.title.own
      else renamed.title = kept.title
    }
    if (kept.alias) {
      if (kept.alias.own === online.alias) {
        // the same
      } else if (kept.alias.base === online.alias) claimed.alias = kept.alias.own
      else renamed.alias = kept.alias
    }
    if (renamed.title || renamed.alias) {
      claimed.renamed = renamed
      // kept in the session record until the listed one is written
      slot.carry = renamed
    }
    return claimed
  }

  /** The session of the chapter exists: from now on it is watched. A rename that cannot be applied is listed now. */
  function attach(session: ChapterSession, claimed?: Claimed) {
    const slot = current
    if (!slot || slot.gone) return
    slot.session = session
    slots.set(session, slot)
    if (claimed?.renamed) void listRenamed(slot, session, claimed.renamed)
    evaluate()
  }

  /** The name that changed meanwhile goes to the list; the session record keeps it until that record is written. */
  async function listRenamed(slot: Slot, session: ChapterSession, rename: KeepRename) {
    const k = keeper()
    if (!k) return
    const id = k.newRecordId()
    if (!(await k.hold(id))) return
    const text = session.text()
    const entry: KeptListed = {
      version: 1,
      kind: 'listed',
      reason: 'renamed',
      recordId: id,
      chapterId: slot.target.chapterId,
      document: slot.target.document,
      names: slot.target.names(),
      ...(rename.title ? { title: rename.title } : {}),
      ...(rename.alias ? { alias: rename.alias } : {}),
      own: text,
      base: text,
    }
    if ((await k.leave(id, entry)) === 'kept') slot.carry = undefined
  }

  /** Whether a change of the person is neither saved nor kept (D6): only then the page asks before it leaves. */
  function pending(session: ChapterSession | undefined = current?.session): boolean {
    return session !== undefined && (!session.saved || options.rename() !== undefined)
  }

  /** The text of the chapter is on the device: a change is not lost when the page closes. */
  function protectedNow(): boolean {
    return state.kept === true
  }

  /** Takes the lock of the record once; the slot knows that it holds it, so the keeper can refuse every other taker. */
  function ensureHeld(slot: Slot, k: DocumentKeeper): Promise<boolean> {
    slot.recordId ??= k.newRecordId()
    if (slot.owns) return slot.holding ?? Promise.resolve(true)
    if (slot.holding) return slot.holding
    const id = slot.recordId
    const taking = k.hold(id).then((ok) => {
      if (ok) slot.owns = true
      return ok
    })
    slot.holding = taking
    void taking.finally(() => {
      if (slot.holding === taking) slot.holding = undefined
    })
    return taking
  }

  async function write(slot: Slot, session: ChapterSession, immediate: boolean): Promise<void> {
    const k = keeper()
    if (!k || slot.listed || slot.gone) return
    const held = ensureHeld(slot, k)
    const at = frame(slot)
    if (!(await held)) {
      slot.kept = false
      show(slot)
      return
    }
    const outcome = await k.write(at.id, content(slot, session, at), { immediate })
    if (slot.gone) return
    slot.kept = outcome === 'kept'
    slot.limit = outcome === 'limit'
    if (outcome === 'kept') slot.written = true
    show(slot)
  }

  /** Writes the closed chapter as a listed record, so that closing the page loses nothing (D5). */
  async function listClosed(slot: Slot, session: ChapterSession, reason: ListedReason, detail?: string) {
    const k = keeper()
    if (!k || slot.listed) return
    slot.listed = true
    clearTimer(slot)
    const held = ensureHeld(slot, k)
    const { id, names, rename } = frame(slot)
    if (!(await held)) return
    const entry: KeptListed = {
      version: 1,
      kind: 'listed',
      reason,
      ...(detail ? { detail } : {}),
      recordId: id,
      chapterId: slot.target.chapterId,
      document: slot.target.document,
      names,
      ...(rename?.title ? { title: rename.title } : {}),
      ...(rename?.alias ? { alias: rename.alias } : {}),
      own: session.text(),
      base: sharedCodec().toMarkdown(session.confirmed),
    }
    const outcome = await k.leave(id, entry)
    slot.owns = false
    slot.kept = outcome === 'kept'
    slot.written = outcome === 'kept'
    show(slot)
  }

  /** The chapter ended in a way the page does not judge: the latest state is written, the lock let go, and the runner decides. */
  async function handOver(slot: Slot, session: ChapterSession) {
    const k = keeper()
    if (!k || slot.listed) return
    slot.listed = true
    clearTimer(slot)
    const held = ensureHeld(slot, k)
    const at = frame(slot)
    if (!(await held)) return
    const outcome = await k.leave(at.id, content(slot, session, at))
    slot.owns = false
    slot.kept = outcome === 'kept'
    slot.written = outcome === 'kept'
    slot.handed = true
    show(slot)
    if (outcome === 'kept') options.handOver?.()
    // the right may have returned while the record was written
    if (slot === current) evaluate()
  }

  async function removeRecord(slot: Slot, session: ChapterSession) {
    const k = keeper()
    if (!k || slot.recordId === undefined) return
    if (await k.release(slot.recordId, session)) {
      slot.owns = false
      slot.written = false
      slot.kept = undefined
      slot.limit = false
      show(slot)
    }
    // a change made while the record was deleted
    if (slot === current && !slot.gone) evaluate()
  }

  /** Looks at the session and decides: write, wait for the second, delete or nothing. Called with every change of the session. */
  function evaluate() {
    const slot = current
    const session = slot?.session
    const k = keeper()
    if (!slot || !session || !k || slot.gone) return
    if (slot.handed && session.closedReason === null && session.writable) {
      // the right returned: what the person types from now on needs a record of its own, the former one is the runner's
      slot.handed = false
      slot.listed = false
      slot.recordId = undefined
      slot.written = false
      slot.kept = undefined
      slot.since = null
      show(slot)
    }
    if (slot.listed) return
    clearTimer(slot)
    if (session.closedReason !== null || !session.writable) {
      // the chapter ended for this person. The page never decides on a withdrawn permission: a deleted chapter and a reason of a
      // read-only chapter are listed, everything else is handed to the runner, which reads the document and `/me` (D4 step 1)
      const reason = session.closedReason
      if (!pending(session) && !slot.written) return
      if (reason === 'deleted') void listClosed(slot, session, 'deleted')
      else if (reason !== null && !PERMISSION_REASONS.has(reason)) void listClosed(slot, session, 'read-only', reason)
      else void handOver(slot, session)
      return
    }
    const rename = options.rename()
    if (session.saved && rename === undefined && slot.carry === undefined) {
      slot.since = null
      if (slot.written) void removeRecord(slot, session)
      return
    }
    const online = options.live()
    const unconfirmed = session.unconfirmed || rename !== undefined
    const now = clock.now()
    if (unconfirmed) slot.since ??= now
    else slot.since = null
    const wait = !online || hidden() || slot.written ? 0 : slot.since === null ? null : slot.since + KEEP_AFTER_MS - now
    if (wait !== null && wait <= 0) {
      void write(slot, session, hidden())
      // while it holds, once a second: the keeper lets a call within the second wait, the timer comes back for the next
      slot.timer = clock.setTimeout(evaluate, KEEP_AFTER_MS)
    } else if (wait !== null) {
      slot.timer = clock.setTimeout(evaluate, wait)
    }
  }

  /** Leaves the chapter: writes what waits, awaits the queue, lets go of the lock; a text neither saved nor kept is dropped. */
  async function leave(session: ChapterSession | undefined = current?.session, discard = false): Promise<void> {
    // everything is read at once: a chapter opened in the same turn changes nothing of this one
    const slot = session ? slots.get(session) : current
    if (!slot) return
    if (current === slot) current = undefined
    slot.gone = true
    clearTimer(slot)
    const k = keeper()
    const unsaved = session !== undefined && pending(session)
    const at = slot.recordId !== undefined ? frame(slot) : undefined
    const kept = slot.kept === true
    await slot.holding?.catch(() => undefined)
    const id = slot.recordId
    if (!k || id === undefined || !session || !at) return
    if (slot.listed) return
    const had = slot.written
    const finish = () => {
      slot.owns = false
    }
    if (discard) {
      if (had) await k.discard(id)
      else if (slot.owns) k.letGo(id)
    } else if (!unsaved) {
      if (had) await k.release(id, session)
      else if (slot.owns) k.letGo(id)
    } else if (!kept && !had) {
      if (slot.owns) k.letGo(id)
    } else if (slot.owns) {
      await k.leave(id, content(slot, session, at))
    }
    finish()
    if (current === undefined) {
      state.kept = undefined
      state.limit = false
    }
  }

  /** Forgets the chapter without touching the device: the record belongs to somebody else now (a claim that is not used goes back). */
  function abandon() {
    const slot = current
    if (!slot) return
    current = undefined
    slot.gone = true
    clearTimer(slot)
    state.kept = undefined
    state.limit = false
    // a record claimed for a chapter whose session never came: its lock goes back
    if (!slot.session && slot.owns && slot.recordId !== undefined) keeper()?.letGo(slot.recordId)
  }

  // ---------------------------------------------------------------- the page goes away or comes back

  function onVisibility() {
    const session = current?.session
    if (hidden() && session && pending(session)) evaluate()
  }

  function onPageHide(event: { persisted?: boolean }) {
    const slot = current
    const session = slot?.session
    const k = keeper()
    if (!slot || !session || !k) return
    clearTimer(slot)
    if (!pending(session) || slot.listed) return
    if (event.persisted) {
      // the page may come back from the back-forward cache: it writes and lets go of the lock; another owner may take the record
      slot.cached = true
      slot.stampAtHide = undefined
      void (async () => {
        const held = ensureHeld(slot, k)
        const at = frame(slot)
        if (await held) {
          await k.leave(at.id, content(slot, session, at))
          slot.owns = false
        }
        slot.stampAtHide = await k.stamp(at.id)
      })()
    } else void write(slot, session, true)
  }

  function onPageShow(event: { persisted?: boolean }) {
    const slot = current
    if (!event.persisted || !slot?.cached) return
    slot.cached = false
    const k = keeper()
    const id = slot.recordId
    const stamped = slot.stampAtHide
    slot.stampAtHide = undefined
    if (!k || id === undefined) return
    void (async () => {
      const took = await k.acquire(id, 0)
      if (took) slot.owns = true
      // a stamp that was not taken (the write of `pagehide` did not end) cannot show that the record is unchanged: the chapter is read again
      const unchanged = took && stamped !== undefined && (await k.stamp(id)) === stamped
      if (unchanged) {
        evaluate()
        return
      }
      if (took) {
        slot.owns = false
        k.letGo(id)
      }
      options.taken?.()
    })()
  }

  /** The listeners of the document; the page installs them with its mounting. */
  function listen(): () => void {
    if (typeof document === 'undefined') return () => undefined
    const hide = (event: Event) => onPageHide(event as PageTransitionEvent)
    const show = (event: Event) => onPageShow(event as PageTransitionEvent)
    document.addEventListener('visibilitychange', onVisibility)
    window.addEventListener('pagehide', hide)
    window.addEventListener('pageshow', show)
    return () => {
      document.removeEventListener('visibilitychange', onVisibility)
      window.removeEventListener('pagehide', hide)
      window.removeEventListener('pageshow', show)
    }
  }

  return { state, claim, attach, evaluate, leave, abandon, pending, protectedNow, listen }
}

export type ChapterKeeping = ReturnType<typeof createChapterKeeping>
