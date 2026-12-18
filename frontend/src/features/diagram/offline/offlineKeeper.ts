import { fetchOfflineKey, open, seal, type OfflineKey } from './offlineCrypto'
import { offlineStore, type OfflineRecord, type OfflineStore } from './offlineStore'

// Keeps the content of one diagram page on the device (US-164, design D2 and D3 of us-164-offline-diagram-editing): fetches the key of the
// person once, writes the content encrypted (one write at a time, the last one wins), reads the records on open and takes over those of
// closed tabs.

/** A record read and decrypted. */
export interface LoadedRecord {
  content: string
  tabId: string
  count: number
}

export interface LoadResult {
  /** the record of this tab, or the newest taken over from a closed tab (re-keyed to this tab) */
  own?: LoadedRecord
  /** further records of closed tabs: kept in the store for their own replay */
  others: LoadedRecord[]
  /** records that failed to open or whose key is gone: deleted, the canvas says so */
  discarded: number
}

/** How a write ended: kept on the device, kept in memory only (no key), or failed (quota, private mode). */
export type WriteOutcome = 'kept' | 'memory' | 'failed'

export interface KeeperOptions {
  personId: number
  diagramId: string
  fetchFn?: typeof fetch
  store?: OfflineStore
}

export function createOfflineKeeper(options: KeeperOptions) {
  const store = () => options.store ?? offlineStore()
  const keys = new Map<string, OfflineKey>()
  let current: OfflineKey | undefined
  let started: Promise<void> | undefined
  let chain: Promise<unknown> = Promise.resolve()

  /** Fetches the key of the person; without one (503, request failed) nothing is written. */
  function start(): Promise<void> {
    started ??= (async () => {
      store().holdLock()
      const outcome = await fetchOfflineKey(options.fetchFn)
      if (outcome.ok) {
        current = outcome.key
        keys.set(outcome.key.keyId, outcome.key)
      }
    })()
    return started
  }

  async function keyFor(keyId: string): Promise<OfflineKey | 'gone' | 'unavailable'> {
    const known = keys.get(keyId)
    if (known) return known
    const outcome = await fetchOfflineKey(options.fetchFn, keyId)
    if (outcome.ok) {
      keys.set(keyId, outcome.key)
      return outcome.key
    }
    return outcome.status === 404 ? 'gone' : 'unavailable'
  }

  async function writeNow(plaintext: string, count: number): Promise<WriteOutcome> {
    await start()
    if (!current) return 'memory'
    try {
      const sealed = await seal(current, options.personId, options.diagramId, plaintext)
      await store().put({ personId: options.personId, diagramId: options.diagramId, tabId: store().tabId(), keyId: current.keyId, count, ...sealed, updatedAt: Date.now() })
      return 'kept'
    } catch {
      return 'failed'
    }
  }

  /** Writes the content of this tab's record; writes run one after another, so the last call wins. */
  function write(plaintext: string, count: number): Promise<WriteOutcome> {
    const next = chain.then(() => writeNow(plaintext, count))
    chain = next.catch(() => undefined)
    return next
  }

  /** Resolves when every write started so far has ended (the navigation to the login waits for it). */
  function flushed(): Promise<void> {
    return chain.then(() => undefined)
  }

  /** Deletes the record of this tab. */
  function clear(): Promise<void> {
    const next = chain.then(() => store().remove(options.personId, options.diagramId, store().tabId()).catch(() => undefined))
    chain = next
    return next
  }

  /** Deletes the record of a closed tab after its replay. */
  function discard(tabId: string): Promise<void> {
    return store().remove(options.personId, options.diagramId, tabId).catch(() => undefined)
  }

  async function load(): Promise<LoadResult> {
    await start()
    const own = store().tabId()
    let records: OfflineRecord[]
    try {
      records = await store().recordsOf(options.personId, options.diagramId)
    } catch {
      return { others: [], discarded: 0 }
    }
    const result: LoadResult = { others: [], discarded: 0 }
    const opened: (LoadedRecord & { updatedAt: number })[] = []
    for (const record of records) {
      if (record.tabId !== own && !(await store().lockFree(record.tabId))) continue
      const key = await keyFor(record.keyId)
      if (key === 'unavailable') continue
      const content = key === 'gone' ? undefined : await open(key, record.personId, record.diagramId, record)
      if (content === undefined) {
        await store().remove(record.personId, record.diagramId, record.tabId).catch(() => undefined)
        result.discarded++
        continue
      }
      opened.push({ content, tabId: record.tabId, count: record.count, updatedAt: record.updatedAt })
    }
    const ownRecord = opened.find((entry) => entry.tabId === own)
    const closed = opened.filter((entry) => entry.tabId !== own).sort((a, b) => b.updatedAt - a.updatedAt)
    if (ownRecord) {
      result.own = ownRecord
      result.others = closed
    } else if (closed.length > 0) {
      const [newest, ...rest] = closed as [(typeof closed)[number], ...typeof closed]
      // re-keyed to this tab: the content is shown at once and the closed tab's record goes
      const taken = records.find((record) => record.tabId === newest.tabId)!
      await store().put({ ...taken, tabId: own }).catch(() => undefined)
      await store().remove(taken.personId, taken.diagramId, newest.tabId).catch(() => undefined)
      result.own = { content: newest.content, tabId: own, count: newest.count }
      result.others = rest
    }
    return result
  }

  /** Whether the device holds a record of the person for the diagram, of any tab; read without the key. */
  async function hasRecords(): Promise<boolean> {
    try {
      return (await store().recordsOf(options.personId, options.diagramId)).length > 0
    } catch {
      return false
    }
  }

  return { start, write, flushed, clear, discard, load, hasRecords, hasKey: () => current !== undefined }
}

export type OfflineKeeper = ReturnType<typeof createOfflineKeeper>
