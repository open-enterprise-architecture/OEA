import * as Y from 'yjs'
import { DocumentConnection, type ConnectionOptions, type DocumentListener } from '../collab/connection'
import { fromBase64, SCHEMA_NUMBER } from '../collab/protocol'
import { browserClock, ChapterSession, type Clock, type SessionEvent, type SessionOptions, type SessionSnapshot } from '../collab/session'
import { sharedCodec } from '../state/sharedCodec'
import type { DocumentKeeper, KeptEntry } from './documentKeeper'
import type { KeptListed, KeptSession, ListedReason, Rename } from './keptContent'

// The transfer of the kept chapters of one document (US-179, design D3, D4 and D5 of us-179-offline-document-text): sessions restored
// without an editor on one background connection, until each is saved, listed or out of time. This module holds the codec, the sessions and
// the connection, i.e. Yjs and the editor schema; the runner loads it with a dynamic import only when a record of the person exists.

/** The wait for one chapter to be saved; a record that needs longer stays and is tried again. */
export const TRANSFER_MS = 30_000

/** What the transfer of one document did, in chapters. */
export interface TransferResult {
  saved: number
  listed: number
  /** Chapters that stay for the next probe (out of time, the connection failed, joins were refused). */
  kept: number
  /** Why the connection ended before everybody was done: the login ended, or the permission changed (the runner reads `/me`), or the document is gone. */
  ended?: 'login' | 'access' | 'document-deleted'
}

export interface TransferParams {
  keeper: DocumentKeeper
  /** The entries of one document, their locks held by the runner. */
  entries: KeptEntry[]
  /** The path of the collaboration socket below the API root, without the query. */
  path: string
  /** The titles and aliases of the chapters as the document says now. */
  online: Map<string, { title: string; alias: string | null }>
  createSocket?: ConnectionOptions['createSocket']
  location?: ConnectionOptions['location']
  clock?: Clock
  timeoutMs?: number
  /** For specs: more options of every session (a document factory with fixed client IDs, the sender). */
  sessionOptions?: Partial<Omit<SessionOptions, 'send' | 'chapter' | 'restore' | 'codec' | 'schema' | 'writer'>>
}

/** The Markdown of the text of a snapshot and of the confirmed copy it started from. */
export function markdownOf(snapshot: SessionSnapshot): { own: string; base: string } {
  const codec = sharedCodec()
  const confirmed = new Y.Doc()
  Y.applyUpdate(confirmed, fromBase64(snapshot.confirmed))
  const own = new Y.Doc()
  Y.applyUpdate(own, fromBase64(snapshot.confirmed))
  for (const entry of snapshot.pending) Y.applyUpdate(own, fromBase64(entry.data))
  Y.applyUpdate(own, fromBase64(snapshot.doc))
  return { base: codec.toMarkdown(confirmed), own: codec.toMarkdown(own) }
}

/** Turns session records into listed ones, with the Markdown of both sides; a record that cannot be read as Markdown lists empty sides. */
export async function listEntries(keeper: DocumentKeeper, entries: KeptEntry[], reason: ListedReason, detail?: string): Promise<number> {
  let count = 0
  for (const entry of entries) {
    if (entry.content.kind !== 'session') continue
    let sides = { own: '', base: '' }
    try {
      sides = markdownOf(entry.content.snapshot)
    } catch {
      // another version of the editor: the person can still discard it
    }
    if (await listWith(keeper, entry.recordId, entry.content, reason, sides.own, sides.base, detail)) count++
  }
  return count
}

async function listWith(keeper: DocumentKeeper, recordId: string, kept: KeptSession, reason: ListedReason, own: string, base: string, detail?: string): Promise<boolean> {
  const listed: KeptListed = {
    version: 1,
    kind: 'listed',
    reason,
    ...(detail ? { detail } : {}),
    recordId,
    chapterId: kept.chapterId,
    document: kept.document,
    names: kept.names,
    ...(kept.title ? { title: kept.title } : {}),
    ...(kept.alias ? { alias: kept.alias } : {}),
    own,
    base,
  }
  // the lock goes with it: a listed record is the list's, not the runner's
  const outcome = await keeper.leave(recordId, listed)
  return outcome === 'kept'
}

interface Item {
  entry: KeptEntry
  kept: KeptSession
  session: ChapterSession
  state: 'running' | 'saved' | 'listed' | 'kept'
  /** The rename the transfer sends: both fields as they should be. */
  rename?: { title: string; alias: string | null }
  renameSent: boolean
  renameDone: boolean
  /** Fields whose online value changed meanwhile or that the server rejected: listed as "renamed" after the text. */
  conflict?: { title?: Rename<string>; alias?: Rename<string | null> }
  listReason?: { reason: ListedReason; detail?: string }
  failedJoin: boolean
}

/**
 * Transfers the records of one document. Resolves when every record is saved, listed, or out of time (`timeoutMs`), or the connection
 * ended for good. Every lock of the entries is let go when it resolves.
 */
export async function transferChapters(params: TransferParams): Promise<TransferResult> {
  const { keeper } = params
  const codec = sharedCodec()
  const clock = params.clock ?? browserClock
  const result: TransferResult = { saved: 0, listed: 0, kept: 0 }
  const items: Item[] = []
  const rest: KeptEntry[] = []
  let finish: (() => void) | undefined
  let connection: DocumentConnection | undefined
  const concluding = new Set<Promise<void>>()
  // the locks of the entries: every one is let go when this function ends, also on an exception
  const open = new Set(params.entries.map((entry) => entry.recordId))
  const leave = (id: string, kept: KeptSession | KeptListed) => {
    open.delete(id)
    return keeper.leave(id, kept)
  }
  const release = (id: string, session: ChapterSession) => {
    open.delete(id)
    return keeper.release(id, session)
  }
  try {
    const poke = () => queueMicrotask(check)

    function renameOf(kept: KeptSession): Pick<Item, 'rename' | 'conflict'> {
      const online = params.online.get(kept.chapterId)
      if (!online || (!kept.title && !kept.alias)) return {}
      let title = online.title
      let alias = online.alias
      let send = false
      const conflict: NonNullable<Item['conflict']> = {}
      if (kept.title && kept.title.own !== online.title) {
        if (kept.title.base === online.title) {
          title = kept.title.own
          send = true
        } else conflict.title = kept.title
      }
      if (kept.alias && kept.alias.own !== online.alias) {
        if (kept.alias.base === online.alias) {
          alias = kept.alias.own
          send = true
        } else conflict.alias = kept.alias
      }
      return { ...(send ? { rename: { title, alias } } : {}), ...(conflict.title || conflict.alias ? { conflict } : {}) }
    }

    for (const entry of params.entries) {
      if (entry.content.kind !== 'session') continue
      const kept = entry.content
      if (kept.snapshot.schema !== SCHEMA_NUMBER) {
        rest.push(entry)
        continue
      }
      items.push({ entry, kept, session: undefined as unknown as ChapterSession, state: 'running', renameSent: false, renameDone: false, failedJoin: false, ...renameOf(kept) })
    }

    const onEvent = (item: () => Item) => (event: SessionEvent) => {
      const current = item()
      if (event.type === 'merge-too-long') current.listReason = { reason: 'too-long' }
      else if (event.type === 'join-failed') {
        if (event.reason === 'attempts') current.failedJoin = true
        else current.listReason = { reason: 'merge-too-large' }
      } else if (event.type === 'merge-too-large') current.listReason = { reason: 'merge-too-large' }
      else if (event.type === 'writable' && !event.writable) {
        // a `forbidden` rejection or the `access` message: the right changed, the runner reads `/me`
        result.ended ??= 'access'
      } else if (event.type === 'closed') current.listReason = event.reason === 'deleted' ? { reason: 'deleted' } : { reason: 'read-only', detail: event.reason }
      poke()
    }

    if (rest.length > 0) {
      rest.forEach((entry) => open.delete(entry.recordId))
      result.listed += await listEntries(keeper, rest, 'other-version')
    }

    const listener: DocumentListener = {
      renamed: (message) => {
        const item = items.find((candidate) => candidate.kept.chapterId === message.chapter)
        if (item?.rename && item.renameSent && message.title === item.rename.title && message.alias === item.rename.alias) item.renameDone = true
        poke()
      },
      renameRejected: (message) => {
        const item = items.find((candidate) => candidate.kept.chapterId === message.chapter)
        if (item?.rename && item.renameSent && !item.renameDone) {
          const conflict = (item.conflict ??= {})
          if (message.field === 'alias' && item.kept.alias) conflict.alias = item.kept.alias
          else if (item.kept.title) conflict.title = item.kept.title
          item.rename = undefined
        }
        poke()
      },
      access: (writable) => {
        if (!writable) {
          result.ended = 'access'
          poke()
        }
      },
    }

    /** What the person typed since the record was written is in the session: a record that stays is written again with it. */
    const content = (item: Item): KeptSession => ({ ...item.kept, snapshot: item.session.snapshot() })

    async function conclude(item: Item) {
      const { session } = item
      if (item.state !== 'running') return
      if (item.listReason) {
        item.state = 'listed'
        const base = codec.toMarkdown(session.confirmed)
        open.delete(item.entry.recordId)
        if (await listWith(keeper, item.entry.recordId, item.kept, item.listReason.reason, session.text(), base, item.listReason.detail)) result.listed++
        return
      }
      if (item.failedJoin) {
        item.state = 'kept'
        result.kept++
        await leave(item.entry.recordId, content(item))
        return
      }
      // the text is saved and the rename confirmed or none to send
      if (session.saved && (!item.rename || item.renameDone)) {
        item.state = 'saved'
        const names = item.conflict
        if (names) {
          // the text is merged; the name that changed meanwhile replaces the record itself (same ID), so nothing is lost at the limit of 200
          const text = session.text()
          const listed: KeptListed = {
            version: 1,
            kind: 'listed',
            reason: 'renamed',
            recordId: item.entry.recordId,
            chapterId: item.kept.chapterId,
            document: item.kept.document,
            names: item.kept.names,
            ...(names.title ? { title: names.title } : {}),
            ...(names.alias ? { alias: names.alias } : {}),
            own: text,
            base: text,
          }
          if ((await leave(item.entry.recordId, listed)) === 'kept') result.listed++
          else await leave(item.entry.recordId, content(item))
        } else await release(item.entry.recordId, session)
        result.saved++
      }
    }

    function check() {
      const live = connection
      if (!live) return
      if (live.state.status === 'ended') {
        result.ended ??= live.state.endReason === 'login' ? 'login' : live.state.endReason === 'access-withdrawn' ? 'access' : live.state.endReason === 'document-deleted' ? 'document-deleted' : undefined
      }
      for (const item of items) {
        if (item.state !== 'running') continue
        // the rename goes once the chapter is joined
        if (item.rename && !item.renameSent && live.live() && item.session.joined) {
          item.renameSent = true
          live.send({ type: 'rename', chapter: item.kept.chapterId, title: item.rename.title, alias: item.rename.alias })
        }
      }
      // a conclusion writes to the device; it is awaited before the transfer resolves
      for (const item of items) {
        if (item.state !== 'running') continue
        const done = conclude(item)
        concluding.add(done)
        void done.finally(() => concluding.delete(done))
      }
      if (result.ended || items.every((item) => item.state !== 'running')) finish?.()
    }

    if (items.length === 0) return result

    connection = new DocumentConnection({
      path: `${params.path}?background=true`,
      createSocket: params.createSocket,
      location: params.location,
      onChange: poke,
    })
    connection.listeners.add(listener)
    for (const item of items) {
      try {
        item.session = connection.session({
          chapter: item.kept.chapterId,
          codec,
          initialMarkdown: '',
          writer: true,
          schema: SCHEMA_NUMBER,
          guardLength: true,
          clock,
          restore: item.kept.snapshot,
          onChange: poke,
          onEvent: onEvent(() => item),
          ...params.sessionOptions,
        })
      } catch (error) {
        // a record that does not restore (another schema, Yjs data that does not apply) is listed and does not stop the others
        item.state = 'listed'
        open.delete(item.entry.recordId)
        result.listed += await listEntries(keeper, [item.entry], 'other-version')
      }
    }
    const running = items.filter((item) => item.state === 'running')
    if (running.length > 0) {
      const done = new Promise<void>((resolve) => (finish = resolve))
      const timer = clock.setTimeout(() => finish?.(), params.timeoutMs ?? TRANSFER_MS)
      connection.open()
      poke()
      await done
      clock.clearTimeout(timer)
      await Promise.all([...concluding])
    }
    // out of time, or the connection ended: what is not done stays with its new state
    for (const item of items) {
      if (item.state !== 'running') continue
      if (result.ended === 'document-deleted') {
        item.listReason = { reason: 'deleted' }
        await conclude(item)
        continue
      }
      item.state = 'kept'
      result.kept++
      await leave(item.entry.recordId, content(item))
    }
    return result
  } finally {
    connection?.close()
    for (const id of open) keeper.letGo(id)
  }
}
