import { createDevice, locksOf, wrap, type LocksLike } from '../../../shared/offline/deviceDatabase'
import type { Sealed } from '../../../shared/offline/offlineCrypto'

// The device store of the changes kept in a solution (US-169, design D2 of us-169-offline-solution-saving): IndexedDB database
// `oea-offline-solution` (version 1), object store `changes`, one record per person, solution and change. In plain text a record holds the
// IDs, the ID of the key, the count (always 1, so that the logout counts without the key) and the time; everything else, the entity ID
// included, is in the ciphertext. The database of the diagrams (`oea-offline`) is not touched: a tab of the former version holds it open.

const DATABASE = 'oea-offline-solution'
const STORE = 'changes'

export interface SolutionRecord extends Sealed {
  personId: number
  solutionId: string
  changeId: string
  keyId: string
  count: number
  updatedAt: number
}

export interface SolutionStoreOptions {
  idb?: IDBFactory
  /** stories give each story its own database */
  database?: string
  locks?: LocksLike
}

export function createSolutionStore(options: SolutionStoreOptions = {}) {
  const device = createDevice({
    get idb() {
      return options.idb
    },
    database: options.database ?? DATABASE,
    store: STORE,
    keyPath: ['personId', 'solutionId', 'changeId'],
  })
  const { run } = device
  const all = async (store: IDBObjectStore) => (await wrap(store.getAll())) as SolutionRecord[]

  return {
    locks: () => locksOf(options.locks),
    put: (record: SolutionRecord) => run('readwrite', async (store) => void (await wrap(store.put(record)))),
    get: (personId: number, solutionId: string, changeId: string) => run('readonly', async (store) => (await wrap(store.get([personId, solutionId, changeId]))) as SolutionRecord | undefined),
    remove: (personId: number, solutionId: string, changeId: string) => run('readwrite', async (store) => void (await wrap(store.delete([personId, solutionId, changeId])))),
    /** The records of a person for a solution. */
    recordsOf: (personId: number, solutionId: string) => run('readonly', async (store) => (await all(store)).filter((record) => record.personId === personId && record.solutionId === solutionId)),
    /** The records of a person, of every solution. */
    allOf: (personId: number) => run('readonly', async (store) => (await all(store)).filter((record) => record.personId === personId)),
    /** The sum of the changes of a person's records: the logout needs no key for it. */
    countOf: async (personId: number) => (await run('readonly', async (store) => (await all(store)).filter((record) => record.personId === personId))).reduce((sum, record) => sum + record.count, 0),
    /** Deletes every record of a person; those of other persons stay. */
    removeAllOf: (personId: number) =>
      run('readwrite', async (store) => {
        const records = (await all(store)).filter((record) => record.personId === personId)
        await Promise.all(records.map((record) => wrap(store.delete([record.personId, record.solutionId, record.changeId]))))
      }),
    /** Deletes every record of a person for a solution. */
    removeSolution: (personId: number, solutionId: string) =>
      run('readwrite', async (store) => {
        const records = (await all(store)).filter((record) => record.personId === personId && record.solutionId === solutionId)
        await Promise.all(records.map((record) => wrap(store.delete([record.personId, record.solutionId, record.changeId]))))
      }),
  }
}

export type SolutionStore = ReturnType<typeof createSolutionStore>

let shared: SolutionStore | undefined
/** The store of the page. */
export function solutionStore(): SolutionStore {
  shared ??= createSolutionStore()
  return shared
}

/** Replaces the store of the page (specs, stories). */
export function useSolutionStore(store: SolutionStore | undefined) {
  shared = store
}
