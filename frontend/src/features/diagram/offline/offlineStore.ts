import { createDevice, locksOf, wrap, type LocksLike } from '../../../shared/offline/deviceDatabase'
import type { Sealed } from '../../../shared/offline/offlineCrypto'

// The device store of the changes kept offline (US-164, design D2 of us-164-offline-diagram-editing): IndexedDB database `oea-offline`,
// object store `diagram-changes`, one record per person, diagram and tab. The record holds the plaintext `count` only (the logout counts
// without the key); everything else is encrypted. A tab keeps a Web Lock `oea-offline:<tabId>` while it is open: a record whose lock is
// free belongs to a closed tab and may be taken over. The database access is in `shared/offline` (US-169, design D7).

const DATABASE = 'oea-offline'
const STORE = 'diagram-changes'
const TAB_KEY = 'oea-offline-tab'
const LOCK_PREFIX = 'oea-offline:'

/** A record of the store. */
export interface OfflineRecord extends Sealed {
  personId: number
  diagramId: string
  tabId: string
  keyId: string
  /** the number of changes and entries not applied: the one plaintext fact about the content */
  count: number
  updatedAt: number
}

export type { LocksLike }

export interface StoreOptions {
  idb?: IDBFactory
  /** the name of the IndexedDB database; stories give each story its own */
  database?: string
  locks?: LocksLike
  storage?: Pick<Storage, 'getItem' | 'setItem'>
}

export function createOfflineStore(options: StoreOptions = {}) {
  const locks = () => locksOf(options.locks)
  const storage = () => options.storage ?? sessionStorage
  const device = createDevice({ get idb() { return options.idb }, database: options.database ?? DATABASE, store: STORE, keyPath: ['personId', 'diagramId', 'tabId'] })
  const run = device.run

  /** The ID of this tab: a random UUID in `sessionStorage`, so a reload keeps it. */
  function tabId(): string {
    let id = storage().getItem(TAB_KEY)
    if (!id) {
      id = crypto.randomUUID()
      storage().setItem(TAB_KEY, id)
    }
    return id
  }

  let held = false
  /** Holds the Web Lock of this tab for as long as the tab lives, so that other tabs see its records as in use. */
  function holdLock(): void {
    if (held) return
    held = true
    void locks()?.request(LOCK_PREFIX + tabId(), () => new Promise(() => undefined))
  }

  /** Whether the lock of a tab is free, i.e. the tab is closed. Without Web Locks nothing is taken over. */
  async function lockFree(id: string): Promise<boolean> {
    const api = locks()
    if (!api) return false
    return api.request(LOCK_PREFIX + id, { ifAvailable: true }, (lock) => lock !== null)
  }

  return {
    tabId,
    holdLock,
    lockFree,
    put: (record: OfflineRecord) => run('readwrite', async (store) => void (await wrap(store.put(record)))),
    remove: (personId: number, diagramId: string, id: string) => run('readwrite', async (store) => void (await wrap(store.delete([personId, diagramId, id])))),
    /** The records of a person for a diagram, of every tab. */
    recordsOf: (personId: number, diagramId: string) =>
      run('readonly', async (store) => ((await wrap(store.getAll())) as OfflineRecord[]).filter((record) => record.personId === personId && record.diagramId === diagramId)),
    /** The records of a person, of every diagram. */
    allOf: (personId: number) => run('readonly', async (store) => ((await wrap(store.getAll())) as OfflineRecord[]).filter((record) => record.personId === personId)),
    /** The sum of the changes of a person's records: the logout needs no key for it. */
    countOf: async (personId: number) => (await run('readonly', async (store) => ((await wrap(store.getAll())) as OfflineRecord[]).filter((record) => record.personId === personId))).reduce((sum, record) => sum + record.count, 0),
    /** Deletes every record of a person; those of other persons stay. */
    removeAllOf: (personId: number) =>
      run('readwrite', async (store) => {
        const records = ((await wrap(store.getAll())) as OfflineRecord[]).filter((record) => record.personId === personId)
        await Promise.all(records.map((record) => wrap(store.delete([record.personId, record.diagramId, record.tabId]))))
      }),
  }
}

export type OfflineStore = ReturnType<typeof createOfflineStore>

/** The store of the page. */
let shared: OfflineStore | undefined
export function offlineStore(): OfflineStore {
  shared ??= createOfflineStore()
  return shared
}

/** Replaces the store of the page (specs). */
export function useOfflineStore(store: OfflineStore | undefined) {
  shared = store
}
