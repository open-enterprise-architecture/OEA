import { IDBFactory } from 'fake-indexeddb'
import { beforeEach, describe, expect, it } from 'vitest'
import { open, seal, type OfflineKey } from './offlineCrypto'
import { createOfflineKeeper } from './offlineKeeper'
import { createOfflineStore, type LocksLike, type OfflineStore } from './offlineStore'

// spec diagram/collaboration-editing "Changes kept on the device" (US-164 AC5, AC6, design D2 and D3 of us-164-offline-diagram-editing)

const PERSON = 3
const DIAGRAM = 'd1'
const NAME = 'Confidential Billing System'

function bytes(seed: number): string {
  const raw = new Uint8Array(32).fill(seed)
  return btoa(String.fromCharCode(...raw)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '')
}

/** The key endpoint: the current key ID `aaaaaaaaaaaaaaaa`, the former `bbbbbbbbbbbbbbbb`; every other ID is unknown. */
function keyEndpoint(options: { status?: number } = {}) {
  const calls: string[] = []
  const fetchFn = (async (input: RequestInfo | URL) => {
    const url = new URL(String(input), 'http://h')
    calls.push(url.search)
    if (options.status) return new Response(JSON.stringify({ type: 'urn:oea:problem:x', status: options.status }), { status: options.status, headers: { 'Content-Type': 'application/problem+json' } })
    const id = url.searchParams.get('keyId') ?? 'aaaaaaaaaaaaaaaa'
    if (id !== 'aaaaaaaaaaaaaaaa' && id !== 'bbbbbbbbbbbbbbbb') return new Response(JSON.stringify({ type: 'urn:oea:problem:x', status: 404 }), { status: 404, headers: { 'Content-Type': 'application/problem+json' } })
    return new Response(JSON.stringify({ keyId: id, key: bytes(id.startsWith('a') ? 1 : 2) }), { status: 200, headers: { 'Content-Type': 'application/json' } })
  }) as unknown as typeof fetch
  return { fetchFn, calls }
}

/** Web Locks that hold the names in `held`. */
function locks(held: Set<string>): LocksLike {
  return {
    request: (async (name: string, second: unknown, third?: (lock: object | null) => unknown) => {
      if (typeof second === 'function') {
        held.add(name)
        return new Promise(() => undefined)
      }
      return (third as (lock: object | null) => unknown)(held.has(name) ? null : {})
    }) as LocksLike['request'],
  }
}

let idb: IDBFactory
let held: Set<string>
function makeStore(tab: string): OfflineStore {
  return createOfflineStore({ idb, locks: locks(held), storage: { getItem: () => tab, setItem: () => undefined } })
}
const keeperFor = (store: OfflineStore, fetchFn: typeof fetch, person = PERSON, diagram = DIAGRAM) => createOfflineKeeper({ personId: person, diagramId: diagram, fetchFn, store })

async function importKey(seed: number, keyId: string): Promise<OfflineKey> {
  return { keyId, key: await crypto.subtle.importKey('raw', new Uint8Array(32).fill(seed), 'AES-GCM', false, ['encrypt', 'decrypt']) }
}

beforeEach(() => {
  idb = new IDBFactory()
  held = new Set()
})

describe('offline crypto', () => {
  it('opens what it sealed, with another IV each time', async () => {
    const key = await importKey(1, 'aaaaaaaaaaaaaaaa')
    const first = await seal(key, PERSON, DIAGRAM, NAME)
    const second = await seal(key, PERSON, DIAGRAM, NAME)
    expect(await open(key, PERSON, DIAGRAM, first)).toBe(NAME)
    expect(await open(key, PERSON, DIAGRAM, second)).toBe(NAME)
    expect(Array.from(first.iv)).not.toEqual(Array.from(second.iv))
    expect(first.iv).toHaveLength(12)
  })

  it.each([
    ['a changed byte', (sealed: { ciphertext: Uint8Array }) => void (sealed.ciphertext[0] = sealed.ciphertext[0]! ^ 1), PERSON, DIAGRAM],
    ['another person', () => undefined, PERSON + 1, DIAGRAM],
    ['another diagram', () => undefined, PERSON, 'd2'],
  ])('refuses a record with %s', async (_name, change, person, diagram) => {
    const key = await importKey(1, 'aaaaaaaaaaaaaaaa')
    const sealed = await seal(key, PERSON, DIAGRAM, NAME)
    change(sealed)
    expect(await open(key, person, diagram, sealed)).toBeUndefined()
  })

  it('refuses a record under another key', async () => {
    const sealed = await seal(await importKey(1, 'aaaaaaaaaaaaaaaa'), PERSON, DIAGRAM, NAME)
    expect(await open(await importKey(2, 'bbbbbbbbbbbbbbbb'), PERSON, DIAGRAM, sealed)).toBeUndefined()
  })
})

describe('offline keeper', () => {
  it('writes and reads the own record, and the stored bytes hold no plaintext name but the count', async () => {
    const store = makeStore('tab-1')
    const keeper = keeperFor(store, keyEndpoint().fetchFn)
    expect(await keeper.write(JSON.stringify({ name: NAME }), 4)).toBe('kept')
    const [record] = await store.recordsOf(PERSON, DIAGRAM)
    expect(record!.count).toBe(4)
    const stored = new TextDecoder('latin1').decode(record!.ciphertext) + new TextDecoder('latin1').decode(record!.iv) + JSON.stringify({ ...record, ciphertext: undefined, iv: undefined })
    expect(stored).not.toContain(NAME)
    expect(stored).not.toContain('Billing')
    const loaded = await keeperFor(makeStore('tab-1'), keyEndpoint().fetchFn).load()
    expect(JSON.parse(loaded.own!.content)).toEqual({ name: NAME })
    expect(loaded.others).toEqual([])
    expect(loaded.discarded).toBe(0)
  })

  it('knows without the key whether the device holds a record of the person for the diagram, of any tab', async () => {
    const store = makeStore('tab-1')
    expect(await keeperFor(store, keyEndpoint({ status: 503 }).fetchFn).hasRecords()).toBe(false)
    await keeperFor(makeStore('tab-2'), keyEndpoint().fetchFn).write('kept in another tab', 1)
    expect(await keeperFor(store, keyEndpoint({ status: 503 }).fetchFn).hasRecords()).toBe(true)
    expect(await keeperFor(store, keyEndpoint().fetchFn, PERSON + 1).hasRecords()).toBe(false)
    expect(await keeperFor(store, keyEndpoint().fetchFn, PERSON, 'd2').hasRecords()).toBe(false)
  })

  it('answers no record when the device cannot be read', async () => {
    const failing = { ...makeStore('tab-1'), recordsOf: async () => Promise.reject(new Error('blocked')) } as OfflineStore
    expect(await keeperFor(failing, keyEndpoint().fetchFn).hasRecords()).toBe(false)
  })

  it('keeps the last of several writes', async () => {
    const store = makeStore('tab-1')
    const keeper = keeperFor(store, keyEndpoint().fetchFn)
    void keeper.write('one', 1)
    void keeper.write('two', 2)
    await keeper.write('three', 3)
    const loaded = await keeperFor(store, keyEndpoint().fetchFn).load()
    expect(loaded.own).toMatchObject({ content: 'three', count: 3 })
  })

  it('writes nothing and stays in memory when the key endpoint answers 503', async () => {
    const store = makeStore('tab-1')
    const keeper = keeperFor(store, keyEndpoint({ status: 503 }).fetchFn)
    expect(await keeper.write('x', 1)).toBe('memory')
    expect(await store.recordsOf(PERSON, DIAGRAM)).toEqual([])
  })

  it('reports a failed write (quota) so that the canvas keeps the state in memory', async () => {
    const store = makeStore('tab-1')
    store.put = () => Promise.reject(new DOMException('full', 'QuotaExceededError'))
    expect(await keeperFor(store, keyEndpoint().fetchFn).write('x', 1)).toBe('failed')
  })

  it('deletes a record whose key ID the endpoint no longer knows, and counts it', async () => {
    const store = makeStore('tab-1')
    const key = await importKey(1, 'cccccccccccccccc')
    const sealed = await seal(key, PERSON, DIAGRAM, 'x')
    await store.put({ personId: PERSON, diagramId: DIAGRAM, tabId: 'tab-1', keyId: 'cccccccccccccccc', count: 2, ...sealed, updatedAt: 1 })
    const loaded = await keeperFor(store, keyEndpoint().fetchFn).load()
    expect(loaded.own).toBeUndefined()
    expect(loaded.discarded).toBe(1)
    expect(await store.recordsOf(PERSON, DIAGRAM)).toEqual([])
  })

  it('opens a record of a former key through the key endpoint with its key ID', async () => {
    const store = makeStore('tab-1')
    const former = await importKey(2, 'bbbbbbbbbbbbbbbb')
    const sealed = await seal(former, PERSON, DIAGRAM, 'old')
    await store.put({ personId: PERSON, diagramId: DIAGRAM, tabId: 'tab-1', keyId: 'bbbbbbbbbbbbbbbb', count: 1, ...sealed, updatedAt: 1 })
    const endpoint = keyEndpoint()
    const loaded = await keeperFor(store, endpoint.fetchFn).load()
    expect(loaded.own?.content).toBe('old')
    expect(endpoint.calls).toContain('?keyId=bbbbbbbbbbbbbbbb')
  })

  it('deletes a record with a changed byte, and one moved to another diagram or person', async () => {
    const store = makeStore('tab-1')
    const key = await importKey(1, 'aaaaaaaaaaaaaaaa')
    const sealed = await seal(key, PERSON, DIAGRAM, 'x')
    const tampered = { ...sealed, ciphertext: sealed.ciphertext.map((byte, index) => (index === 0 ? byte ^ 1 : byte)) }
    await store.put({ personId: PERSON, diagramId: DIAGRAM, tabId: 'tab-1', keyId: 'aaaaaaaaaaaaaaaa', count: 1, ...tampered, updatedAt: 1 })
    const moved = await seal(key, PERSON, 'other-diagram', 'x')
    await store.put({ personId: PERSON, diagramId: DIAGRAM, tabId: 'tab-2', keyId: 'aaaaaaaaaaaaaaaa', count: 1, ...moved, updatedAt: 1 })
    const loaded = await keeperFor(store, keyEndpoint().fetchFn).load()
    expect(loaded.own).toBeUndefined()
    expect(loaded.discarded).toBe(2)
    expect(await store.recordsOf(PERSON, DIAGRAM)).toEqual([])
  })

  describe('records of closed tabs', () => {
    async function put(store: OfflineStore, tab: string, content: string, updatedAt: number) {
      const sealed = await seal(await importKey(1, 'aaaaaaaaaaaaaaaa'), PERSON, DIAGRAM, content)
      await store.put({ personId: PERSON, diagramId: DIAGRAM, tabId: tab, keyId: 'aaaaaaaaaaaaaaaa', count: 1, ...sealed, updatedAt })
    }

    it('shows the own record, and keeps the records of closed tabs for the replay', async () => {
      const store = makeStore('tab-1')
      await put(store, 'tab-1', 'own', 5)
      await put(store, 'tab-2', 'closed', 9)
      const loaded = await keeperFor(store, keyEndpoint().fetchFn).load()
      expect(loaded.own?.content).toBe('own')
      expect(loaded.others.map((entry) => entry.content)).toEqual(['closed'])
    })

    it('makes the newest record of a closed tab the own one when the tab has none, and keeps the further ones', async () => {
      const store = makeStore('tab-1')
      await put(store, 'tab-2', 'older', 5)
      await put(store, 'tab-3', 'newest', 9)
      const loaded = await keeperFor(store, keyEndpoint().fetchFn).load()
      expect(loaded.own).toMatchObject({ content: 'newest', tabId: 'tab-1' })
      expect(loaded.others).toMatchObject([{ content: 'older', tabId: 'tab-2' }])
      const tabs = (await store.recordsOf(PERSON, DIAGRAM)).map((record) => record.tabId).sort()
      expect(tabs).toEqual(['tab-1', 'tab-2'])
    })

    it('takes over a record of a free lock and leaves one of a held lock', async () => {
      const store = makeStore('tab-1')
      await put(store, 'tab-2', 'free', 5)
      await put(store, 'tab-3', 'busy', 9)
      held.add('oea-offline:tab-3')
      const loaded = await keeperFor(store, keyEndpoint().fetchFn).load()
      expect(loaded.own?.content).toBe('free')
      expect(loaded.others).toEqual([])
      expect((await store.recordsOf(PERSON, DIAGRAM)).map((record) => record.tabId).sort()).toEqual(['tab-1', 'tab-3'])
    })
  })

  it('does not read the records of another person or diagram', async () => {
    const store = makeStore('tab-1')
    const key = await importKey(1, 'aaaaaaaaaaaaaaaa')
    await store.put({ personId: PERSON + 1, diagramId: DIAGRAM, tabId: 'tab-1', keyId: 'aaaaaaaaaaaaaaaa', count: 7, ...(await seal(key, PERSON + 1, DIAGRAM, 'x')), updatedAt: 1 })
    await store.put({ personId: PERSON, diagramId: 'd2', tabId: 'tab-1', keyId: 'aaaaaaaaaaaaaaaa', count: 7, ...(await seal(key, PERSON, 'd2', 'x')), updatedAt: 1 })
    const loaded = await keeperFor(store, keyEndpoint().fetchFn).load()
    expect(loaded.own).toBeUndefined()
    expect(loaded.discarded).toBe(0)
  })
})

describe('offline store', () => {
  it('keeps the records of a named database apart from those of the default database', async () => {
    const storage = { getItem: () => 'tab-1', setItem: () => undefined }
    const named = createOfflineStore({ idb, locks: locks(held), storage, database: 'oea-offline-story-1' })
    const key = await importKey(1, 'aaaaaaaaaaaaaaaa')
    await named.put({ personId: PERSON, diagramId: DIAGRAM, tabId: 'tab-1', keyId: 'aaaaaaaaaaaaaaaa', count: 2, ...(await seal(key, PERSON, DIAGRAM, 'x')), updatedAt: 1 })
    expect(await named.countOf(PERSON)).toBe(2)
    expect(await makeStore('tab-1').countOf(PERSON)).toBe(0)
  })

  it('sums the changes of a person and removes only the records of that person', async () => {
    const store = makeStore('tab-1')
    const key = await importKey(1, 'aaaaaaaaaaaaaaaa')
    const put = async (person: number, diagram: string, tab: string, count: number) =>
      store.put({ personId: person, diagramId: diagram, tabId: tab, keyId: 'aaaaaaaaaaaaaaaa', count, ...(await seal(key, person, diagram, 'x')), updatedAt: 1 })
    await put(PERSON, 'd1', 'tab-1', 1)
    await put(PERSON, 'd2', 'tab-1', 2)
    await put(PERSON + 1, 'd1', 'tab-1', 5)
    expect(await store.countOf(PERSON)).toBe(3)
    expect(await store.countOf(99)).toBe(0)
    await store.removeAllOf(PERSON)
    expect(await store.countOf(PERSON)).toBe(0)
    expect(await store.countOf(PERSON + 1)).toBe(5)
  })

  it('keeps the tab ID of a reload and holds the lock of the tab', async () => {
    const values = new Map<string, string>()
    const store = createOfflineStore({ idb, locks: locks(held), storage: { getItem: (key) => values.get(key) ?? null, setItem: (key, value) => void values.set(key, value) } })
    const id = store.tabId()
    expect(store.tabId()).toBe(id)
    store.holdLock()
    expect(held.has(`oea-offline:${id}`)).toBe(true)
    expect(await store.lockFree(id)).toBe(false)
    expect(await store.lockFree('another')).toBe(true)
  })
})
