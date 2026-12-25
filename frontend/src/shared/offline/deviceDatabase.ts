// The IndexedDB access shared by the device stores (US-164, design D2 of us-164-offline-diagram-editing; US-169, design D2 and D7 of
// us-169-offline-solution-saving): one database with one object store, whose name and key path the feature gives.

/** The part of `navigator.locks` the stores use; a spec replaces it. */
export interface LocksLike {
  request(name: string, options: { ifAvailable: true }, callback: (lock: object | null) => Promise<boolean> | boolean): Promise<boolean>
  request(name: string, callback: () => Promise<unknown>): Promise<unknown>
}

export interface DatabaseOptions {
  idb?: IDBFactory
  /** the name of the IndexedDB database */
  database: string
  version?: number
  /** the object store and the path of its key */
  store: string
  keyPath: string[]
}

export function wrap<T>(request: IDBRequest<T>): Promise<T> {
  return new Promise((resolve, reject) => {
    request.onsuccess = () => resolve(request.result)
    request.onerror = () => reject(request.error)
  })
}

function done(transaction: IDBTransaction): Promise<void> {
  return new Promise((resolve, reject) => {
    transaction.oncomplete = () => resolve()
    transaction.onerror = () => reject(transaction.error)
    transaction.onabort = () => reject(transaction.error ?? new Error('aborted'))
  })
}

/** The database opens once and again after a failure; `run` is one transaction on the object store. */
export function createDevice(options: DatabaseOptions) {
  let database: Promise<IDBDatabase> | undefined

  function db(): Promise<IDBDatabase> {
    database ??= new Promise((resolve, reject) => {
      const request = (options.idb ?? indexedDB).open(options.database, options.version ?? 1)
      request.onupgradeneeded = () => {
        request.result.createObjectStore(options.store, { keyPath: options.keyPath })
      }
      request.onsuccess = () => resolve(request.result)
      request.onerror = () => reject(request.error)
    })
    database.catch(() => (database = undefined))
    return database
  }

  async function run<T>(mode: IDBTransactionMode, work: (store: IDBObjectStore) => Promise<T>): Promise<T> {
    const transaction = (await db()).transaction(options.store, mode)
    const finished = done(transaction)
    const result = await work(transaction.objectStore(options.store))
    await finished
    return result
  }

  return { run }
}

export function locksOf(locks?: LocksLike): LocksLike | undefined {
  return locks ?? (typeof navigator !== 'undefined' ? (navigator.locks as unknown as LocksLike | undefined) : undefined)
}
