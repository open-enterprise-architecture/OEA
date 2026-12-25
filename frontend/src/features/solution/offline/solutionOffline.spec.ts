import { IDBFactory } from 'fake-indexeddb'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createSolutionOffline, type SolutionOffline } from './solutionOffline'
import { MAX_CHANGES, type ChangeInput, type KeptChange } from './changes'
import { createSolutionStore, type SolutionRecord, type SolutionStore } from './solutionStore'
import { createOfflineStore } from '../../diagram/offline/offlineStore'

// spec solution/solution-offline "Device storage of kept changes", "Checks before a change is kept" (limit) and "Saving without connection"
// (saved twice) (US-169 AC1, AC7, AC8; design D2)

const SOLUTION = '5d000000-0000-4000-8000-0000000000a1'
const OTHER_SOLUTION = '5d000000-0000-4000-8000-0000000000a2'
const KEY = btoa(String.fromCharCode(...new Uint8Array(32).fill(1))).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '')

/** The key endpoint: any key ID the spec lists is served; `404` for those it does not. */
function keyFetch(options: { status?: number; known?: string[] } = {}): typeof fetch {
  return (async (input: RequestInfo | URL) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    const asked = url.searchParams.get('keyId')
    if (options.status && options.status !== 200) return new Response('{}', { status: options.status, headers: { 'Content-Type': 'application/problem+json' } })
    if (asked && !(options.known ?? []).includes(asked)) return new Response('{}', { status: 404, headers: { 'Content-Type': 'application/problem+json' } })
    return new Response(JSON.stringify({ keyId: asked ?? 'aaaaaaaaaaaaaaaa', key: KEY }), { status: 200, headers: { 'Content-Type': 'application/json' } })
  }) as typeof fetch
}

const input = (overrides: Partial<ChangeInput> = {}): ChangeInput => ({
  action: 'modify',
  entityId: 102,
  name: 'SAP ERP',
  base: { name: 'SAP ERP', description: 'Old' },
  own: { name: 'SAP S/4' },
  ...overrides,
})

let store: SolutionStore
let idb: IDBFactory

function offline(options: { personId?: number; fetchFn?: typeof fetch; channel?: () => never } = {}): SolutionOffline {
  return createSolutionOffline({ personId: options.personId ?? 7, fetchFn: () => options.fetchFn ?? keyFetch(), store: () => store, channel: options.channel ?? (() => ({ postMessage: () => undefined, close: () => undefined, onmessage: null }) as never) })
}

async function records(): Promise<SolutionRecord[]> {
  return store.allOf(7)
}

beforeEach(() => {
  idb = new IDBFactory()
  store = createSolutionStore({ idb })
})

describe('the records on the device', () => {
  it('keeps a change encrypted: the plain text holds IDs, the key ID, a count of 1 and a time, and no entity ID, name or value', async () => {
    const o = offline()
    expect(await o.keep(SOLUTION, input({ own: { name: 'SAP S/4', description: 'Secret text' } }))).toBe('kept')
    const [record] = await records()
    expect(record).toBeDefined()
    expect(Object.keys(record!).sort()).toEqual(['changeId', 'ciphertext', 'count', 'iv', 'keyId', 'personId', 'solutionId', 'updatedAt'])
    expect(record).toMatchObject({ personId: 7, solutionId: SOLUTION, keyId: 'aaaaaaaaaaaaaaaa', count: 1 })
    // the random ID and the time may hold any digits: they are checked by their form
    expect(record!.changeId).toMatch(/^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/)
    expect(record!.updatedAt).toBeTypeOf('number')
    const plain = JSON.stringify({ ...record, iv: undefined, ciphertext: undefined, changeId: undefined, updatedAt: undefined })
    expect(plain).not.toMatch(/102|SAP|Secret/)
    const bytes = String.fromCharCode(...record!.ciphertext)
    expect(bytes).not.toContain('SAP S/4')
    expect(bytes).not.toContain('Secret text')
  })

  it('keeps one change when the same target is saved twice, with both attributes, the first base and a growing revision', async () => {
    const o = offline()
    await o.keep(SOLUTION, input({ own: { name: 'SAP S/4' } }))
    await o.keep(SOLUTION, input({ base: { name: 'ignored' }, own: { description: 'New description' } }))
    expect(await records()).toHaveLength(1)
    const [change] = o.changesOf(SOLUTION)
    expect(change).toMatchObject({ revision: 2, base: { name: 'SAP ERP', description: 'Old' }, own: { name: 'SAP S/4', description: 'New description' } })
    // a second window reads the same single change
    const again = offline()
    await again.load(SOLUTION)
    expect(again.changesOf(SOLUTION)).toHaveLength(1)
    expect(again.changesOf(SOLUTION)[0]!.own).toEqual({ name: 'SAP S/4', description: 'New description' })
  })

  it('keeps two proposals as two changes', async () => {
    const o = offline()
    await o.keep(SOLUTION, input({ action: 'propose', entityId: undefined, own: { name: 'Salesforce' } }))
    await o.keep(SOLUTION, input({ action: 'propose', entityId: undefined, own: { name: 'Zendesk' } }))
    expect(await records()).toHaveLength(2)
  })

  // the limit of 5,000 changes per person and solution
  it.each([
    [MAX_CHANGES - 1, ['kept', 'limit']],
    [MAX_CHANGES - 2, ['kept', 'kept']],
    [MAX_CHANGES, ['limit', 'limit']],
  ])('with %i changes kept, two further entities are answered %j', async (held, expected) => {
    const o = offline()
    await o.start()
    o.state.changes[SOLUTION] = Array.from({ length: held }, (_, index) => ({ id: `x${index}`, action: 'modify', entityId: 1000 + index, name: 'n', labels: {}, createdAt: index, revision: 1, base: {}, own: {}, state: 'kept' }) as KeptChange)
    expect(await o.keep(SOLUTION, input({ entityId: 1 }))).toBe(expected[0])
    expect(await o.keep(SOLUTION, input({ entityId: 2 }))).toBe(expected[1])
  })

  it('refuses a change the browser has no room for, and leaves an earlier one as it was', async () => {
    const o = offline()
    await o.keep(SOLUTION, input({ own: { name: 'SAP S/4' } }))
    const put = vi.spyOn(store, 'put').mockRejectedValue(new DOMException('full', 'QuotaExceededError'))
    expect(await o.keep(SOLUTION, input({ entityId: 999 }))).toBe('failed')
    expect(await o.keep(SOLUTION, input({ own: { name: 'Another' } }))).toBe('failed')
    expect(o.changesOf(SOLUTION)).toHaveLength(1)
    expect(o.changesOf(SOLUTION)[0]).toMatchObject({ own: { name: 'SAP S/4' }, revision: 1 })
    expect(o.state.memoryOnly).toBe(false)
    put.mockRestore()
  })

  it('holds only the attributes that differ from what the person read', async () => {
    const o = offline()
    await o.keep(SOLUTION, input({ base: { name: 'SAP ERP', description: 'Old' }, own: { name: 'SAP S/4', description: 'Old' } }))
    expect(o.changesOf(SOLUTION)[0]!.own).toEqual({ name: 'SAP S/4' })
  })

  it('drops the record when the attribute is set back to what it was', async () => {
    const o = offline()
    await o.keep(SOLUTION, input({ base: { name: 'SAP ERP' }, own: { name: 'SAP S/4' } }))
    // the panel shows the kept value as read, so its base is the kept value
    expect(await o.keep(SOLUTION, input({ base: { name: 'SAP S/4' }, own: { name: 'SAP ERP' } }))).toBe('kept')
    expect(o.changesOf(SOLUTION)).toHaveLength(0)
    expect(await records()).toHaveLength(0)
  })

  it('writes the changes held in memory to the device once the key can be fetched', async () => {
    let status = 503
    const o = offline({ fetchFn: ((...args: Parameters<typeof fetch>) => keyFetch({ status, known: ['aaaaaaaaaaaaaaaa'] })(...args)) as typeof fetch })
    expect(await o.keep(SOLUTION, input())).toBe('memory')
    expect(o.memoryCount()).toBe(1)
    status = 200
    await o.storeMemory()
    expect(await records()).toHaveLength(1)
    expect(o.memoryCount()).toBe(0)
    expect(o.state.memoryOnly).toBe(false)
  })

  it('reads records again whose key could not be asked for at first', async () => {
    await offline().keep(SOLUTION, input())
    let status = 503
    const o = offline({ fetchFn: ((...args: Parameters<typeof fetch>) => keyFetch({ status, known: ['aaaaaaaaaaaaaaaa'] })(...args)) as typeof fetch })
    await o.load(SOLUTION)
    expect(o.changesOf(SOLUTION)).toHaveLength(0)
    status = 200
    await o.load(SOLUTION)
    expect(o.changesOf(SOLUTION)).toHaveLength(1)
  })

  it('keeps the change in memory when no key is available', async () => {
    const o = offline({ fetchFn: keyFetch({ status: 503 }) })
    expect(await o.keep(SOLUTION, input())).toBe('memory')
    expect(await records()).toHaveLength(0)
    expect(o.changesOf(SOLUTION)).toHaveLength(1)
    expect(o.state.memoryOnly).toBe(true)
  })
})

describe('reading the records', () => {
  async function kept(): Promise<SolutionRecord> {
    await offline().keep(SOLUTION, input())
    return (await records())[0]!
  }

  it('opens a record of the same person, solution and change', async () => {
    await kept()
    const o = offline()
    await o.load(SOLUTION)
    expect(o.changesOf(SOLUTION)).toHaveLength(1)
    expect(o.state.unreadable).toBe(0)
  })

  it('deletes a record with a changed byte and counts it as unreadable', async () => {
    const record = await kept()
    const tampered = new Uint8Array(record.ciphertext)
    tampered[0] = tampered[0]! ^ 1
    await store.put({ ...record, ciphertext: tampered })
    const o = offline()
    await o.load(SOLUTION)
    expect(o.changesOf(SOLUTION)).toHaveLength(0)
    expect(o.state.unreadable).toBe(1)
    expect(await records()).toHaveLength(0)
  })

  it.each([
    ['another solution', (record: SolutionRecord) => ({ ...record, solutionId: OTHER_SOLUTION }), OTHER_SOLUTION],
    ['another change', (record: SolutionRecord) => ({ ...record, changeId: 'another-change' }), SOLUTION],
    ['another person', (record: SolutionRecord) => ({ ...record, personId: 8 }), SOLUTION],
  ])('deletes a record moved to %s', async (_name, move, solutionId) => {
    const record = await kept()
    await store.remove(record.personId, record.solutionId, record.changeId)
    const moved = move(record)
    await store.put(moved)
    const o = offline({ personId: moved.personId })
    await o.load(solutionId)
    expect(o.changesOf(solutionId)).toHaveLength(0)
    expect(o.state.unreadable).toBe(1)
    expect(await store.allOf(moved.personId)).toHaveLength(0)
  })

  it('does not show the changes of one person to another', async () => {
    await kept()
    const kurt = offline({ personId: 8 })
    await kurt.load(SOLUTION)
    expect(kurt.changesOf(SOLUTION)).toHaveLength(0)
    expect(await records()).toHaveLength(1)
  })

  it('opens a record written with the key of a former key-encryption key, and deletes one whose key the instance no longer holds', async () => {
    const o = offline({ fetchFn: keyFetch({ known: ['bbbbbbbbbbbbbbbb'] }) })
    await o.keep(SOLUTION, input())
    const record = (await records())[0]!
    await store.put({ ...record, keyId: 'bbbbbbbbbbbbbbbb' })
    const reader = offline({ fetchFn: keyFetch({ known: ['bbbbbbbbbbbbbbbb'] }) })
    await reader.load(SOLUTION)
    expect(reader.changesOf(SOLUTION)).toHaveLength(1)
    await store.put({ ...record, keyId: 'cccccccccccccccc' })
    const gone = offline({ fetchFn: keyFetch({ known: ['bbbbbbbbbbbbbbbb'] }) })
    await gone.load(SOLUTION)
    expect(gone.changesOf(SOLUTION)).toHaveLength(0)
    expect(gone.state.unreadable).toBe(1)
  })

  it('leaves a record alone when its key cannot be asked for now', async () => {
    const record = await kept()
    await store.put({ ...record, keyId: 'dddddddddddddddd' })
    const o = offline({ fetchFn: keyFetch({ known: [], status: 503 }) })
    await o.load(SOLUTION)
    expect(await records()).toHaveLength(1)
    expect(o.state.unreadable).toBe(0)
  })
})

describe('two tabs', () => {
  it('reads only the record the other tab named', async () => {
    let post: ((data: unknown) => void) | undefined
    const channelA = { postMessage: (data: unknown) => post?.(data), close: () => undefined, onmessage: null }
    const channelB: { onmessage: ((event: MessageEvent) => void) | null; postMessage: () => void; close: () => void } = { onmessage: null, postMessage: () => undefined, close: () => undefined }
    post = (data) => channelB.onmessage?.({ data } as MessageEvent)
    const a = offline({ channel: (() => channelA) as never })
    const b = offline({ channel: (() => channelB) as never })
    await b.load(SOLUTION)
    await b.keep(SOLUTION, input({ entityId: 1 }))
    await a.load(SOLUTION)
    const recordsOf = vi.spyOn(store, 'recordsOf')
    const get = vi.spyOn(store, 'get')
    await a.keep(SOLUTION, input({ entityId: 2 }))
    await vi.waitFor(() => expect(b.changesOf(SOLUTION)).toHaveLength(2))
    expect(recordsOf).not.toHaveBeenCalled()
    expect(get).toHaveBeenCalledTimes(1)
  })

  it('serializes read-modify-write steps under the lock of the solution', async () => {
    const order: string[] = []
    const locks = {
      request: async (name: string, callback: () => Promise<unknown>) => {
        order.push(`lock ${name}`)
        return callback()
      },
    }
    store = createSolutionStore({ idb, locks: locks as never })
    const o = offline()
    await o.keep(SOLUTION, input())
    expect(order).toEqual([`lock oea-offline-solution:7:${SOLUTION}`])
  })
})

describe('the databases', () => {
  it('leaves the database of diagrams at version 1 and readable', async () => {
    const diagrams = createOfflineStore({ idb, locks: undefined, storage: { getItem: () => 'tab', setItem: () => undefined } })
    await diagrams.put({ personId: 7, diagramId: 'd1', tabId: 'tab', keyId: 'k', count: 3, iv: new Uint8Array(12), ciphertext: new Uint8Array(4), updatedAt: 1 })
    await offline().keep(SOLUTION, input())
    const databases = await idb.databases()
    expect(databases.find((database) => database.name === 'oea-offline')?.version).toBe(1)
    expect(databases.find((database) => database.name === 'oea-offline-solution')?.version).toBe(1)
    expect(await diagrams.countOf(7)).toBe(3)
    expect(await store.countOf(7)).toBe(1)
  })
})
