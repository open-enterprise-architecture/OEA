import { IDBFactory } from 'fake-indexeddb'
import { beforeEach, describe, expect, it } from 'vitest'
import { createOfflineStore, type OfflineRecord } from '../features/diagram/offline/offlineStore'
import { createDocumentStore, type DocumentRecord } from '../features/documentation/offline/documentStore'
import { createSolutionStore, type SolutionRecord } from '../features/solution/offline/solutionStore'
import { answerLogout, confirmLogout, logoutAsk } from '../shared/offline/logout'
import { setPendingDeletions } from '../shared/state/pendingDeletion'

// spec diagram/collaboration-editing "Logging out with changes kept" for both stores (US-169 AC8; design D7 of us-169-offline-solution-saving):
// the question counts the changes of diagrams and of solutions, and "Log out" deletes both

const diagramRecord = (personId: number, tabId: string, count: number) =>
  ({ id: `${personId}-${tabId}`, personId, diagramId: 'd1', tabId, keyId: 'k', count, iv: new Uint8Array(12), ciphertext: new Uint8Array(4), updatedAt: 1 }) as unknown as OfflineRecord
const solutionRecord = (personId: number, changeId: string): SolutionRecord =>
  ({ personId, solutionId: 's1', changeId, keyId: 'k', count: 1, iv: new Uint8Array(12), ciphertext: new Uint8Array(4), updatedAt: 1 }) as SolutionRecord

const chapterRecord = (personId: number, recordId: string): DocumentRecord =>
  ({ personId, recordId, keyId: 'k', count: 1, iv: new Uint8Array(12), ciphertext: new Uint8Array(4), updatedAt: 1 }) as DocumentRecord

const idb = () => new IDBFactory()
let diagrams: ReturnType<typeof createOfflineStore>
let solutions: ReturnType<typeof createSolutionStore>
let chapters: ReturnType<typeof createDocumentStore>

beforeEach(async () => {
  const factory = idb()
  diagrams = createOfflineStore({ idb: factory, locks: undefined, storage: { getItem: () => 't', setItem: () => undefined } })
  solutions = createSolutionStore({ idb: factory })
  chapters = createDocumentStore({ idb: factory })
  logoutAsk.open = false
  setPendingDeletions([])
  await solutions.put(solutionRecord(7, 'c1'))
  await solutions.put(solutionRecord(7, 'c2'))
  await diagrams.put(diagramRecord(7, 'a', 3))
  await solutions.put(solutionRecord(8, 'c9'))
  await diagrams.put(diagramRecord(8, 'a', 4))
  await chapters.put(chapterRecord(7, 'r1'))
  await chapters.put(chapterRecord(8, 'r9'))
})

async function ask(proceed: boolean) {
  const pending = confirmLogout(7, [diagrams, solutions, chapters])
  await new Promise((resolve) => setTimeout(resolve, 20))
  const count = logoutAsk.count
  answerLogout(proceed)
  return { count, result: await pending }
}

describe('the logout with changes of solutions and diagrams', () => {
  it('asks with the sum: 2 of solutions, 3 of diagrams and 1 of chapters are 6', async () => {
    expect((await ask(false)).count).toBe(6)
  })

  it('keeps everything on "Cancel"', async () => {
    expect((await ask(false)).result).toBe(false)
    expect(await solutions.countOf(7)).toBe(2)
    expect(await diagrams.countOf(7)).toBe(3)
    expect(await chapters.countOf(7)).toBe(1)
  })

  it('deletes both of the person on "Log out" and leaves those of another person', async () => {
    expect((await ask(true)).result).toBe(true)
    expect(await solutions.countOf(7)).toBe(0)
    expect(await diagrams.countOf(7)).toBe(0)
    expect(await chapters.countOf(7)).toBe(0)
    expect(await solutions.countOf(8)).toBe(1)
    expect(await diagrams.countOf(8)).toBe(4)
    expect(await chapters.countOf(8)).toBe(1)
  })

  it('asks when only solutions hold changes', async () => {
    await diagrams.removeAllOf(7)
    await chapters.removeAllOf(7)
    expect((await ask(false)).count).toBe(2)
  })

  it('asks when only chapters hold changes', async () => {
    await diagrams.removeAllOf(7)
    await solutions.removeAllOf(7)
    expect((await ask(false)).count).toBe(1)
  })

  it('logs out without a question when the person has no kept change', async () => {
    await diagrams.removeAllOf(7)
    await solutions.removeAllOf(7)
    await chapters.removeAllOf(7)
    expect(await confirmLogout(7, [diagrams, solutions, chapters])).toBe(true)
    expect(logoutAsk.open).toBe(false)
  })
})
