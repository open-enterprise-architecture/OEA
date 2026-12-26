import { IDBFactory } from 'fake-indexeddb'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { currentDocumentKeeper, resetDocumentOffline } from '../features/documentation/offline/documentHost'
import { createDocumentStore, useDocumentStore } from '../features/documentation/offline/documentStore'
import { session } from '../shared/state/session'
import { ME_DOC_WRITER } from './documentation'
import { fakeLocks } from './documentOfflineHarness'
import { KEPT_AT, listedText, presetKeptTexts, withDeviceKey } from './keptTextsStory'

// The stories of SCR-073 (US-180, task 4.2): the time shown does not depend on the clock, so that two renderings give the same image
afterEach(() => {
  resetDocumentOffline()
  useDocumentStore(undefined)
  session.me = undefined
  vi.useRealTimers()
})

async function preset(clock: Date): Promise<number[]> {
  vi.useFakeTimers({ toFake: ['Date'] })
  vi.setSystemTime(clock)
  session.me = ME_DOC_WRITER as unknown as typeof session.me
  const fetchFn = withDeviceKey((async () => new Response('{}')) as typeof fetch)
  await presetKeptTexts(fetchFn, [listedText('too-long', 1, 'Introduction'), listedText('renamed', 2, 'Constraints'), listedText('deleted', 3, 'Context')], createDocumentStore({ idb: new IDBFactory(), locks: fakeLocks(new Set()) }))
  const entries = await currentDocumentKeeper(() => fetchFn)!.list()
  return entries.map((entry) => entry.updatedAt)
}

describe('presetKeptTexts', () => {
  it('stamps the records with the fixed time, the newest first, a minute apart', async () => {
    expect(await preset(new Date('2027-03-01T08:00:00Z'))).toEqual([KEPT_AT + 120_000, KEPT_AT + 60_000, KEPT_AT])
  })

  it.each([['2026-01-01T00:00:00Z'], ['2031-07-15T23:59:59Z']])('gives the same times at the clock %s', async (clock) => {
    expect(await preset(new Date(clock))).toEqual([KEPT_AT + 120_000, KEPT_AT + 60_000, KEPT_AT])
  })

  it('shows the same local time on every device', () => {
    const shown = new Date(KEPT_AT)
    expect([shown.getFullYear(), shown.getMonth(), shown.getDate(), shown.getHours(), shown.getMinutes()]).toEqual([2026, 11, 18, 10, 0])
  })
})
