import { createDevice, locksOf, wrap, type LocksLike } from '../../../shared/offline/deviceDatabase'
import type { Sealed } from '../../../shared/offline/offlineCrypto'

// The device store of the text kept in chapters (US-179, design D2 of us-179-offline-document-text): IndexedDB database
// `oea-offline-document` (version 1), object store `chapters`, one record per person and record ID (random per chapter session of a
// page). In plain text a record holds the IDs of person, record and key, the count (always 1, so that the logout counts without the
// key) and the time of the last write; everything else, chapter and document IDs, names, title and text included, is in the
// ciphertext. The databases of the diagrams (`oea-offline`) and of the solutions (`oea-offline-solution`) are not touched.

const DATABASE = 'oea-offline-document'
const STORE = 'chapters'

export interface DocumentRecord extends Sealed {
  personId: number
  recordId: string
  keyId: string
  count: number
  updatedAt: number
}

export interface DocumentStoreOptions {
  idb?: IDBFactory
  /** stories give each story its own database */
  database?: string
  locks?: LocksLike
}

export function createDocumentStore(options: DocumentStoreOptions = {}) {
  const device = createDevice({
    get idb() {
      return options.idb
    },
    database: options.database ?? DATABASE,
    store: STORE,
    keyPath: ['personId', 'recordId'],
  })
  const { run } = device
  const all = async (store: IDBObjectStore) => (await wrap(store.getAll())) as DocumentRecord[]

  return {
    locks: () => locksOf(options.locks),
    put: (record: DocumentRecord) => run('readwrite', async (store) => void (await wrap(store.put(record)))),
    get: (personId: number, recordId: string) => run('readonly', async (store) => (await wrap(store.get([personId, recordId]))) as DocumentRecord | undefined),
    remove: (personId: number, recordId: string) => run('readwrite', async (store) => void (await wrap(store.delete([personId, recordId])))),
    /** The records of a person. */
    allOf: (personId: number) => run('readonly', async (store) => (await all(store)).filter((record) => record.personId === personId)),
    /** The sum of the counts of a person's records: the logout needs no key for it. */
    countOf: async (personId: number) => (await run('readonly', async (store) => (await all(store)).filter((record) => record.personId === personId))).reduce((sum, record) => sum + record.count, 0),
    /** Deletes every record of a person; those of other persons stay. */
    removeAllOf: (personId: number) =>
      run('readwrite', async (store) => {
        const records = (await all(store)).filter((record) => record.personId === personId)
        await Promise.all(records.map((record) => wrap(store.delete([record.personId, record.recordId]))))
      }),
  }
}

export type DocumentStore = ReturnType<typeof createDocumentStore>

let shared: DocumentStore | undefined
/** The store of the page. */
export function documentStore(): DocumentStore {
  shared ??= createDocumentStore()
  return shared
}

/** Replaces the store of the page (specs, stories). */
export function useDocumentStore(store: DocumentStore | undefined) {
  shared = store
}
