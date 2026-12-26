import { IDBFactory } from 'fake-indexeddb'
import { beforeEach, describe, expect, it } from 'vitest'
import type { LocksLike } from '../../../shared/offline/deviceDatabase'
import { sealWith, type OfflineKey } from '../../../shared/offline/offlineCrypto'
import { createDocumentKeeper, CLAIM_WAIT_MS, MAX_RECORDS, WRITE_INTERVAL_MS, type DocumentKeeper } from './documentKeeper'
import { createDocumentStore, type DocumentStore } from './documentStore'
import type { KeptContent, KeptListed, KeptSession } from './keptContent'
import { createSolutionStore } from '../../solution/offline/solutionStore'
import { createOfflineStore } from '../../diagram/offline/offlineStore'
import type { SessionSnapshot } from '../collab/session'
import { VirtualTime } from '../collab/simulation'

// spec documentation-co-editing "Kept text of a chapter" (US-179, design D1, D2 and D3 of us-179-offline-document-text, task 1.2)

const PERSON = 3
const TEXT = 'Confidential Billing System'

function bytes(seed: number): string {
  const raw = new Uint8Array(32).fill(seed)
  return btoa(String.fromCharCode(...raw)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '')
}

/** The key endpoint: the current key ID `aaaaaaaaaaaaaaaa`, the former `bbbbbbbbbbbbbbbb`; every other ID is unknown (404). */
function keyEndpoint(options: { status?: number; failAfter?: boolean } = {}) {
  const calls: string[] = []
  let fail = options.status
  const fetchFn = (async (input: RequestInfo | URL) => {
    const url = new URL(String(input), 'http://h')
    calls.push(url.search)
    if (fail) return new Response(JSON.stringify({ type: 'urn:oea:problem:x', status: fail }), { status: fail, headers: { 'Content-Type': 'application/problem+json' } })
    const id = url.searchParams.get('keyId') ?? 'aaaaaaaaaaaaaaaa'
    if (id !== 'aaaaaaaaaaaaaaaa' && id !== 'bbbbbbbbbbbbbbbb') return new Response(JSON.stringify({ type: 'urn:oea:problem:x', status: 404 }), { status: 404, headers: { 'Content-Type': 'application/problem+json' } })
    return new Response(JSON.stringify({ keyId: id, key: bytes(id.startsWith('a') ? 1 : 2) }), { status: 200, headers: { 'Content-Type': 'application/json' } })
  }) as unknown as typeof fetch
  return { fetchFn, calls, failNow: (status: number | undefined) => (fail = status) }
}

/** Web Locks with the semantics the keeper uses: `ifAvailable` takes a free lock for as long as the callback's promise runs. */
function locks(held: Set<string>): LocksLike {
  return {
    request: (async (name: string, second: unknown, third?: (lock: object | null) => unknown) => {
      if (typeof second === 'function') {
        // exclusive: the callback runs once the name is free (the specs do not contend for it)
        held.add(name)
        try {
          return await (second as () => unknown)()
        } finally {
          held.delete(name)
        }
      }
      if (held.has(name)) return (third as (lock: object | null) => unknown)(null)
      held.add(name)
      try {
        return await (third as (lock: object | null) => unknown)({})
      } finally {
        held.delete(name)
      }
    }) as LocksLike['request'],
  }
}

const snapshot = (): SessionSnapshot => ({ schema: 1, epoch: 'e1', applied: 1, ownSeq: 1, savedSeq: 0, savedVersion: 1, forced: false, wrote: true, detached: false, confirmed: '', pending: [], doc: '' })

function sessionContent(recordId: string, chapterId = 'chapter-1', text = TEXT): KeptSession {
  return {
    version: 1,
    kind: 'session',
    recordId,
    chapterId,
    document: { kind: 'entity', entityId: 7, collectionId: 'col-1' },
    names: { document: 'Billing', chapter: text, subject: 'CRM' },
    title: { own: text, base: 'Goals' },
    snapshot: snapshot(),
  }
}

function listedContent(recordId: string): KeptListed {
  return { ...sessionContent(recordId), kind: 'listed', reason: 'too-long', own: 'own text', base: 'base text', snapshot: undefined } as unknown as KeptListed
}

let idb: IDBFactory
let held: Set<string>
let time: VirtualTime
const flush = async () => {
  for (let index = 0; index < 20; index++) await new Promise((resolve) => setTimeout(resolve, 0))
}
const advance = async (ms: number) => {
  time.advance(ms)
  await flush()
}

function makeStore(): DocumentStore {
  return createDocumentStore({ idb, locks: locks(held) })
}

function keeperFor(options: { store?: DocumentStore; fetchFn?: typeof fetch; person?: number; end?: (listener: () => void) => () => void } = {}): DocumentKeeper {
  return createDocumentKeeper({
    personId: options.person ?? PERSON,
    fetchFn: () => options.fetchFn ?? keyEndpoint().fetchFn,
    store: () => options.store ?? makeStore(),
    clock: time,
    end: options.end ?? (() => () => undefined),
  })
}

async function kept(keeper: DocumentKeeper, text = TEXT) {
  const recordId = keeper.newRecordId()
  const content: KeptContent = sessionContent(recordId, 'chapter-1', text)
  expect(await keeper.hold(recordId)).toBe(true)
  return { recordId, content, outcome: await keeper.write(recordId, content) }
}

async function importKey(seed: number, keyId: string): Promise<OfflineKey> {
  return { keyId, key: await crypto.subtle.importKey('raw', new Uint8Array(32).fill(seed), 'AES-GCM', false, ['encrypt', 'decrypt']) }
}

beforeEach(() => {
  idb = new IDBFactory()
  held = new Set()
  time = new VirtualTime()
})

describe('the record on the device', () => {
  it('holds IDs of person, record and key, a count, a time and the ciphertext, and no name, title or text', async () => {
    const store = makeStore()
    const keeper = keeperFor({ store })
    const { recordId, outcome } = await kept(keeper)
    expect(outcome).toBe('kept')
    const record = await store.get(PERSON, recordId)
    expect(record).toBeDefined()
    expect(Object.keys(record!).sort()).toEqual(['ciphertext', 'count', 'iv', 'keyId', 'personId', 'recordId', 'updatedAt'])
    expect(record!.count).toBe(1)
    expect(record!.keyId).toBe('aaaaaaaaaaaaaaaa')
    const all = new TextDecoder('latin1').decode(record!.ciphertext) + JSON.stringify({ ...record, ciphertext: undefined, iv: undefined })
    for (const secret of [TEXT, 'Billing', 'CRM', 'Goals', 'chapter-1', 'col-1']) expect(all).not.toContain(secret)
  })

  it('opens what it wrote, with another IV each time', async () => {
    const store = makeStore()
    const keeper = keeperFor({ store })
    const { recordId, content } = await kept(keeper)
    const first = await store.get(PERSON, recordId)
    await advance(WRITE_INTERVAL_MS)
    await keeper.write(recordId, content)
    const second = await store.get(PERSON, recordId)
    expect(Array.from(first!.iv)).not.toEqual(Array.from(second!.iv))
    expect((await keeper.list()).map((entry) => entry.content)).toEqual([content])
  })

  it('never stores the key', async () => {
    const store = makeStore()
    await kept(keeperFor({ store }))
    const names = await new Promise<string[]>((resolve) => {
      const request = idb.databases()
      void request.then((all) => resolve(all.map((entry) => entry.name ?? '')))
    })
    expect(names).toEqual(['oea-offline-document'])
  })

  it('leaves the databases of diagrams and solutions untouched', async () => {
    const diagrams = createOfflineStore({ idb, locks: locks(held), storage: { getItem: () => 't', setItem: () => undefined } })
    const solutions = createSolutionStore({ idb, locks: locks(held) })
    await diagrams.countOf(PERSON)
    await solutions.countOf(PERSON)
    const before = (await idb.databases()).map((entry) => `${entry.name}@${entry.version}`).sort()
    await kept(keeperFor())
    const after = (await idb.databases()).map((entry) => `${entry.name}@${entry.version}`).sort()
    expect(after).toEqual([...before, 'oea-offline-document@1'].sort())
    expect(await diagrams.countOf(PERSON)).toBe(0)
    expect(await solutions.countOf(PERSON)).toBe(0)
  })
})

describe('the limit of 200 records per person', () => {
  async function fill(store: DocumentStore, keeper: DocumentKeeper, person: number, count: number) {
    const key = await importKey(1, 'aaaaaaaaaaaaaaaa')
    for (let index = 0; index < count; index++) {
      const recordId = `r${person}-${index}`
      const sealed = await sealWith(key, `oea-offline-document-v1|${person}|${recordId}`, JSON.stringify(sessionContent(recordId)))
      await store.put({ personId: person, recordId, keyId: key.keyId, count: 1, updatedAt: index, ...sealed })
    }
    void keeper
  }

  it('keeps the 200th record and refuses the 201st', async () => {
    const store = makeStore()
    const keeper = keeperFor({ store })
    await fill(store, keeper, PERSON, MAX_RECORDS - 1)
    expect((await kept(keeper)).outcome).toBe('kept')
    expect(await store.allOf(PERSON)).toHaveLength(MAX_RECORDS)
    const refused = await kept(keeper)
    expect(refused.outcome).toBe('limit')
    expect(await store.allOf(PERSON)).toHaveLength(MAX_RECORDS)
    expect(await store.get(PERSON, refused.recordId)).toBeUndefined()
  })

  it('still writes a record that exists when 200 are kept', async () => {
    const store = makeStore()
    const keeper = keeperFor({ store })
    await fill(store, keeper, PERSON, MAX_RECORDS - 1)
    const first = await kept(keeper)
    await advance(WRITE_INTERVAL_MS)
    expect(await keeper.write(first.recordId, first.content)).toBe('kept')
    expect(await store.allOf(PERSON)).toHaveLength(MAX_RECORDS)
  })

  it('counts the records of other persons not, and listed records and sessions alike', async () => {
    const store = makeStore()
    const keeper = keeperFor({ store })
    await fill(store, keeper, PERSON + 1, MAX_RECORDS)
    await fill(store, keeper, PERSON, MAX_RECORDS - 2)
    expect((await kept(keeper)).outcome).toBe('kept')
    const listed = keeper.newRecordId()
    await keeper.hold(listed)
    expect(await keeper.writeListed(listed, listedContent(listed))).toBe('kept')
    expect(await keeper.count()).toBe(MAX_RECORDS)
    expect(await store.countOf(PERSON)).toBe(MAX_RECORDS)
    expect((await kept(keeper)).outcome).toBe('limit')
  }, 30_000)
})

describe('records that cannot be read', () => {
  it('deletes a record that was moved to another person and counts it', async () => {
    const store = makeStore()
    const other = keeperFor({ store, person: PERSON + 1 })
    const { recordId } = await kept(other)
    const moved = await store.get(PERSON + 1, recordId)
    await store.put({ ...moved!, personId: PERSON })
    const keeper = keeperFor({ store })
    expect(await keeper.list()).toEqual([])
    expect(keeper.state.unreadable).toBe(1)
    expect(await store.get(PERSON, recordId)).toBeUndefined()
    // the record of the other person stays
    expect(await store.get(PERSON + 1, recordId)).toBeDefined()
  })

  it('deletes a record that was moved to another record ID', async () => {
    const store = makeStore()
    const keeper = keeperFor({ store })
    const { recordId } = await kept(keeper)
    const record = await store.get(PERSON, recordId)
    await store.put({ ...record!, recordId: 'other' })
    expect((await keeper.list()).map((entry) => entry.recordId)).toEqual([recordId])
    expect(keeper.state.unreadable).toBe(1)
    expect(await store.get(PERSON, 'other')).toBeUndefined()
  })

  it('deletes a record with a changed byte', async () => {
    const store = makeStore()
    const keeper = keeperFor({ store })
    const { recordId } = await kept(keeper)
    const record = await store.get(PERSON, recordId)
    record!.ciphertext[0] = record!.ciphertext[0]! ^ 1
    await store.put(record!)
    expect(await keeper.list()).toEqual([])
    expect(keeper.state.unreadable).toBe(1)
    expect(await store.get(PERSON, recordId)).toBeUndefined()
  })

  it('deletes a record whose content is no content of a chapter', async () => {
    const store = makeStore()
    const keeper = keeperFor({ store })
    const key = await importKey(1, 'aaaaaaaaaaaaaaaa')
    for (const [id, plain] of [['a', 'not json'], ['b', '{"version":2}'], ['c', JSON.stringify({ ...sessionContent('c'), recordId: 'x' })], ['d', JSON.stringify({ ...sessionContent('d'), kind: 'other' })]] as const) {
      const sealed = await sealWith(key, `oea-offline-document-v1|${PERSON}|${id}`, plain)
      await store.put({ personId: PERSON, recordId: id, keyId: key.keyId, count: 1, updatedAt: 1, ...sealed })
    }
    expect(await keeper.list()).toEqual([])
    expect(keeper.state.unreadable).toBe(4)
    expect(await store.allOf(PERSON)).toHaveLength(0)
  })

  it('opens a record written under the former key ID', async () => {
    const store = makeStore()
    const former = await importKey(2, 'bbbbbbbbbbbbbbbb')
    const sealed = await sealWith(former, `oea-offline-document-v1|${PERSON}|old`, JSON.stringify(sessionContent('old')))
    await store.put({ personId: PERSON, recordId: 'old', keyId: 'bbbbbbbbbbbbbbbb', count: 1, updatedAt: 1, ...sealed })
    const endpoint = keyEndpoint()
    const keeper = keeperFor({ store, fetchFn: endpoint.fetchFn })
    const entries = await keeper.list()
    expect(entries.map((entry) => entry.recordId)).toEqual(['old'])
    expect(endpoint.calls).toContain('?keyId=bbbbbbbbbbbbbbbb')
  })

  it('deletes a record whose key is gone (404) and counts it', async () => {
    const store = makeStore()
    const gone = await importKey(3, 'cccccccccccccccc')
    const sealed = await sealWith(gone, `oea-offline-document-v1|${PERSON}|lost`, JSON.stringify(sessionContent('lost')))
    await store.put({ personId: PERSON, recordId: 'lost', keyId: 'cccccccccccccccc', count: 1, updatedAt: 1, ...sealed })
    const keeper = keeperFor({ store })
    expect(await keeper.list()).toEqual([])
    expect(keeper.state.unreadable).toBe(1)
    expect(await store.get(PERSON, 'lost')).toBeUndefined()
  })

  it('keeps a record whose key cannot be reached now, and opens it later', async () => {
    const store = makeStore()
    const writing = keeperFor({ store })
    const { recordId } = await kept(writing)
    // another page: its first key request is answered, the request for the key of the record is not
    const record = await store.get(PERSON, recordId)
    await store.put({ ...record!, keyId: 'bbbbbbbbbbbbbbbb' })
    const former = await importKey(2, 'bbbbbbbbbbbbbbbb')
    const sealed = await sealWith(former, `oea-offline-document-v1|${PERSON}|${recordId}`, JSON.stringify(sessionContent(recordId)))
    await store.put({ ...record!, keyId: 'bbbbbbbbbbbbbbbb', ...sealed })
    const endpoint = keyEndpoint()
    const keeper = keeperFor({ store, fetchFn: endpoint.fetchFn })
    await keeper.start()
    endpoint.failNow(503)
    expect(await keeper.list()).toEqual([])
    expect(keeper.state.unreadable).toBe(0)
    expect(await store.get(PERSON, recordId)).toBeDefined()
    endpoint.failNow(undefined)
    expect((await keeper.list()).map((entry) => entry.recordId)).toEqual([recordId])
  })

  it('reads no record of another person', async () => {
    const store = makeStore()
    await kept(keeperFor({ store, person: PERSON + 1 }))
    const keeper = keeperFor({ store })
    expect(await keeper.list()).toEqual([])
    expect(keeper.state.unreadable).toBe(0)
  })
})

describe('what is not kept', () => {
  it.each([403, 503])('writes nothing without a key (the key endpoint answers %i)', async (status) => {
    const store = makeStore()
    const keeper = keeperFor({ store, fetchFn: keyEndpoint({ status }).fetchFn })
    const { recordId, outcome } = await kept(keeper)
    expect(outcome).toBe('unavailable')
    expect(await store.get(PERSON, recordId)).toBeUndefined()
    expect(keeper.hasKey()).toBe(false)
  })

  it('writes nothing without Web Locks, and holds no lock', async () => {
    const store = createDocumentStore({ idb, locks: undefined })
    const keeper = createDocumentKeeper({ personId: PERSON, fetchFn: () => keyEndpoint().fetchFn, store: () => store, clock: time, end: () => () => undefined })
    const originalLocks = (globalThis.navigator as { locks?: unknown }).locks
    Object.defineProperty(globalThis.navigator, 'locks', { value: undefined, configurable: true })
    try {
      const id = keeper.newRecordId()
      expect(await keeper.hold(id)).toBe(false)
      expect(await keeper.write(id, sessionContent(id))).toBe('unavailable')
      expect(await store.allOf(PERSON)).toEqual([])
    } finally {
      Object.defineProperty(globalThis.navigator, 'locks', { value: originalLocks, configurable: true })
    }
  })

  it('writes nothing for a record whose lock another owner holds', async () => {
    const store = makeStore()
    const recordId = 'r1'
    held.add(`oea-offline-document:${recordId}`)
    const keeper = keeperFor({ store })
    expect(await keeper.hold(recordId)).toBe(false)
    expect(await keeper.write(recordId, sessionContent(recordId))).toBe('unavailable')
    expect(await store.get(PERSON, recordId)).toBeUndefined()
  })

  it('answers failed when the device refuses the write (quota) and keeps what was there', async () => {
    const store = makeStore()
    const keeper = keeperFor({ store })
    const { recordId, content } = await kept(keeper)
    const refusing = { ...store, put: () => Promise.reject(new DOMException('quota', 'QuotaExceededError')) } as DocumentStore
    const failing = keeperFor({ store: refusing })
    await failing.hold('r2')
    expect(await failing.write('r2', sessionContent('r2'))).toBe('failed')
    expect(await store.get(PERSON, 'r2')).toBeUndefined()
    expect((await keeper.list()).map((entry) => entry.content)).toEqual([content])
    void recordId
  })
})

describe('writing at most once per second, the last one wins', () => {
  it.each([
    [WRITE_INTERVAL_MS - 1, false],
    [WRITE_INTERVAL_MS, true],
  ])('a second write %i ms after the first %s at once', async (after, atOnce) => {
    const store = makeStore()
    const keeper = keeperFor({ store })
    const { recordId } = await kept(keeper, 'first')
    await advance(after)
    const second = keeper.write(recordId, sessionContent(recordId, 'chapter-1', 'second'))
    await flush()
    const read = async () => (await keeper.list())[0]!.content.names.chapter
    expect(await read()).toBe(atOnce ? 'second' : 'first')
    // the one that waits is written when the second is over
    await advance(1)
    expect(await second).toBe('kept')
    expect(await read()).toBe('second')
  })

  it('replaces a write that waits by a later one and answers both', async () => {
    const store = makeStore()
    const keeper = keeperFor({ store })
    const { recordId } = await kept(keeper, 'first')
    await advance(100)
    const a = keeper.write(recordId, sessionContent(recordId, 'chapter-1', 'second'))
    await advance(100)
    const b = keeper.write(recordId, sessionContent(recordId, 'chapter-1', 'third'))
    await advance(WRITE_INTERVAL_MS)
    expect(await Promise.all([a, b])).toEqual(['kept', 'kept'])
    expect((await keeper.list())[0]!.content.names.chapter).toBe('third')
    // one write for the first, one for the second and third together
    expect(await store.allOf(PERSON)).toHaveLength(1)
  })

  it('writes at once when the page is hidden, though the second is not over', async () => {
    const keeper = keeperFor()
    const { recordId } = await kept(keeper, 'first')
    await advance(10)
    expect(await keeper.write(recordId, sessionContent(recordId, 'chapter-1', 'hidden'), { immediate: true })).toBe('kept')
    expect((await keeper.list())[0]!.content.names.chapter).toBe('hidden')
  })

  it('writes the records of different chapters independently', async () => {
    const keeper = keeperFor()
    const a = await kept(keeper)
    const b = await kept(keeper)
    expect([a.outcome, b.outcome]).toEqual(['kept', 'kept'])
    expect(await keeper.count()).toBe(2)
  })
})

describe('deleting', () => {
  it('deletes a record when the session reports saved and lets go of its lock', async () => {
    const store = makeStore()
    const keeper = keeperFor({ store })
    const { recordId } = await kept(keeper)
    expect(held.has(`oea-offline-document:${recordId}`)).toBe(true)
    expect(await keeper.release(recordId, { saved: true })).toBe(true)
    expect(await store.get(PERSON, recordId)).toBeUndefined()
    await flush()
    expect(held.has(`oea-offline-document:${recordId}`)).toBe(false)
  })

  it('does not delete a record while the session does not report saved', async () => {
    const store = makeStore()
    const keeper = keeperFor({ store })
    const { recordId } = await kept(keeper)
    expect(await keeper.release(recordId, { saved: false })).toBe(false)
    expect(await store.get(PERSON, recordId)).toBeDefined()
    expect(keeper.isHeld(recordId)).toBe(true)
  })

  it('does not bring a record back by a write that was waiting when it is discarded', async () => {
    const store = makeStore()
    const keeper = keeperFor({ store })
    const { recordId } = await kept(keeper)
    await advance(10)
    const waiting = keeper.write(recordId, sessionContent(recordId, 'chapter-1', 'late'))
    await keeper.discard(recordId)
    await advance(2 * WRITE_INTERVAL_MS)
    expect(await waiting).toBe('unavailable')
    expect(await store.get(PERSON, recordId)).toBeUndefined()
  })
})

describe('listed records', () => {
  it('writes a listed record in place of the session and reads it back with its reason', async () => {
    const store = makeStore()
    const keeper = keeperFor({ store })
    const { recordId } = await kept(keeper)
    const listed = listedContent(recordId)
    expect(await keeper.writeListed(recordId, listed)).toBe('kept')
    const entries = await keeper.list()
    expect(entries).toHaveLength(1)
    expect(entries[0]!.content).toEqual(listed)
    expect(await store.allOf(PERSON)).toHaveLength(1)
  })

  it('does not hand a listed record to a page that opens the chapter', async () => {
    const keeper = keeperFor()
    const { recordId } = await kept(keeper)
    await keeper.writeListed(recordId, listedContent(recordId))
    keeper.letGo(recordId)
    expect(await keeper.claim(() => true, 0)).toBeUndefined()
  })
})

describe('taking the record of a chapter', () => {
  async function leave(store: DocumentStore, chapter: string, text: string) {
    const keeper = keeperFor({ store })
    const id = keeper.newRecordId()
    await keeper.hold(id)
    await keeper.write(id, sessionContent(id, chapter, text))
    // the page is closed: the lock is released, the record stays
    keeper.letGo(id)
    await flush()
    return id
  }

  it('takes the newest record of the chapter, and the others stay for the runner', async () => {
    const store = makeStore()
    const older = await leave(store, 'chapter-1', 'older')
    await advance(5)
    await new Promise((resolve) => setTimeout(resolve, 5))
    const newer = await leave(store, 'chapter-1', 'newer')
    await leave(store, 'chapter-2', 'other chapter')
    const keeper = keeperFor({ store })
    const taken = await keeper.claim((content) => content.chapterId === 'chapter-1')
    expect(taken?.recordId).toBe(newer)
    expect(keeper.isHeld(newer)).toBe(true)
    expect(keeper.isHeld(older)).toBe(false)
    expect(await store.allOf(PERSON)).toHaveLength(3)
  })

  it('takes a record that is not claimed by any chapter as nothing', async () => {
    const store = makeStore()
    await leave(store, 'chapter-2', 'other')
    expect(await keeperFor({ store }).claim((content) => content.chapterId === 'chapter-1')).toBeUndefined()
  })

  it.each([
    [CLAIM_WAIT_MS - 1, true],
    [CLAIM_WAIT_MS, true],
    [CLAIM_WAIT_MS + 1, false],
  ])('a lock released after %i ms is taken: %s', async (after, taken) => {
    const store = makeStore()
    const id = await leave(store, 'chapter-1', 'text')
    held.add(`oea-offline-document:${id}`)
    time.schedule(time.now() + after, () => held.delete(`oea-offline-document:${id}`))
    const keeper = keeperFor({ store })
    const claim = keeper.claim((content) => content.chapterId === 'chapter-1')
    await flush()
    // the wait goes on in steps of the virtual clock
    for (let step = 0; step < CLAIM_WAIT_MS + 200; step += 10) {
      time.advance(10)
      for (let tick = 0; tick < 10; tick++) await Promise.resolve()
    }
    await flush()
    expect((await claim)?.recordId).toBe(taken ? id : undefined)
  })

  it('does not take a record the runner holds, and does not wait for it beyond 2 s', async () => {
    const store = makeStore()
    const id = await leave(store, 'chapter-1', 'text')
    held.add(`oea-offline-document:${id}`)
    const keeper = keeperFor({ store })
    expect(await keeper.claim(() => true, 0)).toBeUndefined()
    expect(await store.get(PERSON, id)).toBeDefined()
  })

  it('two pages: a free and a held lock', async () => {
    const store = makeStore()
    const free = await leave(store, 'chapter-1', 'free')
    await new Promise((resolve) => setTimeout(resolve, 5))
    const busy = await leave(store, 'chapter-1', 'busy')
    held.add(`oea-offline-document:${busy}`)
    const keeper = keeperFor({ store })
    // the newest is held by another tab: the one whose lock is free is taken
    expect((await keeper.claim((content) => content.chapterId === 'chapter-1', 0))?.recordId).toBe(free)
  })
})

describe('the end of the session', () => {
  function endable() {
    let listener: (() => void) | undefined
    return { end: (next: () => void) => ((listener = next), () => (listener = undefined)), fire: () => listener?.(), listening: () => listener !== undefined }
  }

  it('forgets the key, stops writing and lets go of the locks when the person logs out', async () => {
    const store = makeStore()
    const ending = endable()
    const keeper = keeperFor({ store, end: ending.end })
    const { recordId } = await kept(keeper)
    expect(keeper.hasKey()).toBe(true)
    ending.fire()
    await flush()
    expect(keeper.state.stopped).toBe(true)
    expect(keeper.hasKey()).toBe(false)
    expect(keeper.isHeld(recordId)).toBe(false)
    expect(held.has(`oea-offline-document:${recordId}`)).toBe(false)
    await advance(2 * WRITE_INTERVAL_MS)
    expect(await keeper.write(recordId, sessionContent(recordId, 'chapter-1', 'after'))).toBe('unavailable')
    expect(await keeper.list()).toEqual([])
    expect(ending.listening()).toBe(false)
  })

  it('drops a write that waits when the person logs out', async () => {
    const store = makeStore()
    const ending = endable()
    const keeper = keeperFor({ store, end: ending.end })
    const { recordId } = await kept(keeper)
    await advance(10)
    const waiting = keeper.write(recordId, sessionContent(recordId, 'chapter-1', 'late'))
    ending.fire()
    await advance(2 * WRITE_INTERVAL_MS)
    expect(await waiting).toBe('unavailable')
    expect((await new Promise((resolve) => resolve(store.allOf(PERSON)))) as unknown[]).toHaveLength(1)
  })

  it('does not hold or claim after it ended', async () => {
    const ending = endable()
    const keeper = keeperFor({ end: ending.end })
    ending.fire()
    expect(await keeper.hold('r')).toBe(false)
    expect(await keeper.claim(() => true, 0)).toBeUndefined()
  })
})

describe('leaving a record', () => {
  it('writes what waits for its second and resolves it, then lets go of the lock', async () => {
    const store = makeStore()
    const keeper = keeperFor({ store })
    const { recordId } = await kept(keeper, 'first')
    await advance(10)
    const waiting = keeper.write(recordId, sessionContent(recordId, 'chapter-1', 'last second'))
    await flush()
    expect((await keeper.list())[0]!.content.names.chapter).toBe('first')
    await keeper.leave(recordId)
    expect(await waiting).toBe('kept')
    expect(keeper.isHeld(recordId)).toBe(false)
    await flush()
    expect(held.has(`oea-offline-document:${recordId}`)).toBe(false)
    expect((await store.allOf(PERSON)).length).toBe(1)
    expect((await keeperFor({ store }).list())[0]!.content.names.chapter).toBe('last second')
  })

  it('writes the content it is given and replaces the one that waits', async () => {
    const store = makeStore()
    const keeper = keeperFor({ store })
    const { recordId } = await kept(keeper, 'first')
    await advance(10)
    const waiting = keeper.write(recordId, sessionContent(recordId, 'chapter-1', 'waiting'))
    expect(await keeper.leave(recordId, sessionContent(recordId, 'chapter-1', 'final'))).toBe('kept')
    expect(await waiting).toBe('kept')
    expect((await keeperFor({ store }).list())[0]!.content.names.chapter).toBe('final')
  })

  it('writes a write that is queued directly before leaving', async () => {
    const store = makeStore()
    const keeper = keeperFor({ store })
    const { recordId } = await kept(keeper, 'first')
    await advance(WRITE_INTERVAL_MS)
    // not awaited: the write is in the queue when the page leaves
    const queued = keeper.write(recordId, sessionContent(recordId, 'chapter-1', 'queued'))
    await keeper.leave(recordId)
    expect(await queued).toBe('kept')
    expect((await keeperFor({ store }).list())[0]!.content.names.chapter).toBe('queued')
  })

  it('leaves a record that has nothing waiting, and one that is not held', async () => {
    const keeper = keeperFor()
    const { recordId } = await kept(keeper)
    await keeper.leave(recordId)
    expect(keeper.isHeld(recordId)).toBe(false)
    expect(await keeper.leave('unknown')).toBeUndefined()
  })
})

describe('the end of the session and the logout (default end)', () => {
  const tell = async (personId: number) => {
    const other = new BroadcastChannel('oea-offline-logout')
    other.postMessage({ personId, from: 'another tab' })
    await new Promise((resolve) => setTimeout(resolve, 60))
    other.close()
  }

  function plain(person = PERSON) {
    return createDocumentKeeper({ personId: person, fetchFn: () => keyEndpoint().fetchFn, store: () => makeStore(), clock: time })
  }

  it('goes on keeping when the session ends: the person types on, the key stays in memory', async () => {
    const { emitLive } = await import('../../../shared/live/live')
    const keeper = plain()
    const { recordId } = await kept(keeper, 'before')
    emitLive({ type: 'session_ended', reason: 'revoked', purgeLocalData: true } as never)
    await flush()
    expect(keeper.state.stopped).toBe(false)
    expect(keeper.hasKey()).toBe(true)
    await advance(WRITE_INTERVAL_MS)
    expect(await keeper.write(recordId, sessionContent(recordId, 'chapter-1', 'after the end'))).toBe('kept')
    expect((await keeper.list())[0]!.content.names.chapter).toBe('after the end')
    keeper.stop()
  })

  it('stops when the person logs out in another tab, and not for another person', async () => {
    const keeper = plain()
    const { recordId } = await kept(keeper)
    await tell(PERSON + 1)
    expect(keeper.state.stopped).toBe(false)
    await tell(PERSON)
    expect(keeper.state.stopped).toBe(true)
    expect(keeper.hasKey()).toBe(false)
    await advance(WRITE_INTERVAL_MS)
    expect(await keeper.write(recordId, sessionContent(recordId))).toBe('unavailable')
  })
})

