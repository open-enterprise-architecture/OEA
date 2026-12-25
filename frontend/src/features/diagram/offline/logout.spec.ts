import { IDBFactory } from 'fake-indexeddb'
import { beforeEach, describe, expect, it } from 'vitest'
import { setPendingDeletions, isDeletionPending } from '../../../shared/state/pendingDeletion'
import { answerLogout, confirmLogout, logoutAsk } from '../../../shared/offline/logout'
import { createOfflineStore, type OfflineRecord, type OfflineStore } from './offlineStore'

// spec diagram/collaboration-editing "Logging out with changes kept" (US-164 AC7, design D7)

let store: OfflineStore

const record = (personId: number, tabId: string, count: number): OfflineRecord =>
  ({ id: `${personId}-${tabId}`, personId, diagramId: 'd1', tabId, keyId: 'k', count, iv: new Uint8Array(12), ciphertext: new Uint8Array(4), updatedAt: 1 }) as unknown as OfflineRecord

beforeEach(() => {
  store = createOfflineStore({ idb: new IDBFactory(), locks: undefined, storage: { getItem: () => 't', setItem: () => undefined } })
  logoutAsk.open = false
  setPendingDeletions([])
})

describe('confirmLogout', () => {
  it('logs out without a question when no changes are kept', async () => {
    expect(await confirmLogout(7, [store])).toBe(true)
    expect(logoutAsk.open).toBe(false)
  })

  it('logs out without a question when the person is unknown', async () => {
    expect(await confirmLogout(undefined, [store])).toBe(true)
  })

  it('asks with the sum of the changes of all records and keeps them on "Cancel"', async () => {
    await store.put(record(7, 'a', 2))
    await store.put(record(7, 'b', 1))
    const pending = confirmLogout(7, [store])
    await new Promise((resolve) => setTimeout(resolve, 20))
    expect(logoutAsk.open).toBe(true)
    expect(logoutAsk.count).toBe(3)
    answerLogout(false)
    expect(await pending).toBe(false)
    expect(await store.countOf(7)).toBe(3)
  })

  it('deletes the records of the person first on "Log out", and those of others stay', async () => {
    await store.put(record(7, 'a', 2))
    await store.put(record(8, 'a', 5))
    setPendingDeletions([12])
    const pending = confirmLogout(7, [store])
    await new Promise((resolve) => setTimeout(resolve, 20))
    answerLogout(true)
    expect(await pending).toBe(true)
    expect(await store.countOf(7)).toBe(0)
    expect(await store.countOf(8)).toBe(5)
    expect(isDeletionPending(12)).toBe(false)
  }, 30_000)
})
