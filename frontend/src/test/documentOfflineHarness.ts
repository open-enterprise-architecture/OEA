import { IDBFactory } from 'fake-indexeddb'
import type { LocksLike } from '../shared/offline/deviceDatabase'
import { renderingApi } from './rendering'
import { SCHEMA_NUMBER } from '../features/documentation/collab/protocol'
import { ChapterSession } from '../features/documentation/collab/session'
import { VirtualTime, World } from '../features/documentation/collab/simulation'
import { sharedCodec } from '../features/documentation/state/sharedCodec'
import { createDocumentKeeper, type DocumentKeeper } from '../features/documentation/offline/documentKeeper'
import { createDocumentStore, type DocumentStore } from '../features/documentation/offline/documentStore'
import type { DocumentRef, KeptSession } from '../features/documentation/offline/keptContent'
import { SimulatedFarm } from './simulationSocket'

// The harness of the specs of the runner and of the page with the keeper (US-179): a simulated server for the chapters, a fake REST API for the
// documents, `/me` and the key, a device store on fake-indexeddb with Web Locks, and a keeper on the virtual time of the simulation.

export const PERSON = 12
export const ENTITY = 103
export const COLLECTION = 'e1000000-0000-4000-8000-000000000001'
export const SOLUTION = 's1000000-0000-4000-8000-000000000001'
export const SOLUTION_DOCUMENT = 'd1000000-0000-4000-8000-000000000001'
export const chapterOf = (n: number) => `f1000000-0000-4000-8000-${String(n).padStart(12, '0')}`
export const ENTITY_DOCUMENT: DocumentRef = { kind: 'entity', entityId: ENTITY, collectionId: COLLECTION }
export const SOLUTION_DOCUMENT_REF: DocumentRef = { kind: 'solution', solutionId: SOLUTION, documentId: SOLUTION_DOCUMENT }

const keyBytes = (seed: number) => btoa(String.fromCharCode(...new Uint8Array(32).fill(seed))).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '')

/** Web Locks with the semantics of the keeper: `ifAvailable` takes a free lock for as long as the callback's promise runs. */
export function fakeLocks(held: Set<string>): LocksLike {
  return {
    request: (async (name: string, second: unknown, third?: (lock: object | null) => unknown) => {
      if (typeof second === 'function') {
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

/** What the fake REST API answers for a document. */
export interface DocumentAnswer {
  /** a status other than 200 answers with a problem */
  status?: number
  readOnlyReason?: string | null
  chapters: Array<{ id: string; title: string; alias?: string | null }>
}

export interface Harness {
  world: World
  time: VirtualTime
  farm: SimulatedFarm
  idb: IDBFactory
  held: Set<string>
  store: DocumentStore
  keeper: DocumentKeeper
  /** the answers of the documents, by `entity` and `solution` */
  documents: { entity: DocumentAnswer; solution: DocumentAnswer }
  /** the permissions `/me` answers with; `meStatus` other than 200 fails it */
  permissions: Set<string>
  meStatus: number
  collaboration: boolean
  requests: Array<{ path: string; background: boolean }>
  fetchFn: typeof fetch
  /** Writes a kept record of a chapter as the page would: the text `own` typed offline on top of `base`. */
  keep(options: KeepOptions): Promise<string>
  /** Lets the virtual time run while the promise is pending. */
  pump<T>(promise: Promise<T>, limitMs?: number): Promise<T>
  /** Lets the virtual time run until the condition holds. */
  until(condition: () => boolean, limitMs?: number): Promise<void>
  /** Runs the virtual time for `ms`, letting the device and the runner follow. */
  advance(ms: number, step?: number): Promise<void>
  /** The records of the person, opened. */
  records(): Promise<Awaited<ReturnType<DocumentKeeper['list']>>>
  /** The text the server holds for a chapter. */
  serverText(chapter: string): string
}

export interface KeepOptions {
  recordId?: string
  document?: DocumentRef
  chapter?: string
  base: string
  own: string
  title?: { own: string; base: string }
  alias?: { own: string | null; base: string | null }
  /** the text the server holds; defaults to `base` */
  server?: string
}

const flush = async (rounds = 2) => {
  for (let index = 0; index < rounds; index++) await new Promise((resolve) => setTimeout(resolve, 0))
}

export function createHarness(): Harness {
  const world = new World({ seed: 1, codec: sharedCodec(), delay: [0, 0] })
  const time = world.time
  const farm = new SimulatedFarm(world)
  const idb = new IDBFactory()
  const held = new Set<string>()
  const store = createDocumentStore({ idb, locks: fakeLocks(held) })
  const requests: Harness['requests'] = []
  const harness: Harness = {
    world,
    time,
    farm,
    idb,
    held,
    store,
    keeper: undefined as unknown as DocumentKeeper,
    documents: {
      entity: { chapters: [{ id: chapterOf(1), title: 'Goals', alias: null }, { id: chapterOf(2), title: 'Limits', alias: null }] },
      solution: { chapters: [{ id: chapterOf(1), title: 'Goals', alias: null }, { id: chapterOf(2), title: 'Limits', alias: null }] },
    },
    permissions: new Set(['entity:read', 'entity:write', 'solution:read', 'solution:write']),
    meStatus: 200,
    collaboration: true,
    requests,
    fetchFn: undefined as unknown as typeof fetch,
    async keep(options) {
      const recordId = options.recordId ?? harness.keeper.newRecordId()
      const chapter = options.chapter ?? chapterOf(1)
      const codec = sharedCodec()
      const session = new ChapterSession({ chapter, codec, initialMarkdown: options.base, writer: true, schema: SCHEMA_NUMBER, send: () => undefined, clock: time })
      codec.applyMarkdown(session.doc, options.own)
      world.server.chapters.set(chapter, { content: options.server ?? options.base, version: 1 })
      const content: KeptSession = {
        version: 1,
        kind: 'session',
        recordId,
        chapterId: chapter,
        document: options.document ?? ENTITY_DOCUMENT,
        names: { document: 'Arc42', chapter: 'Goals', subject: 'CRM' },
        ...(options.title ? { title: options.title } : {}),
        ...(options.alias ? { alias: options.alias } : {}),
        snapshot: session.snapshot(),
      }
      expectKept(await harness.keeper.hold(recordId))
      expectKept((await harness.keeper.write(recordId, content, { immediate: true })) === 'kept')
      harness.keeper.letGo(recordId)
      return recordId
    },
    async pump(promise, limitMs = 120_000) {
      let done = false
      let failure: unknown
      void promise.then(
        () => (done = true),
        (error) => {
          done = true
          failure = error
        },
      )
      for (let spent = 0; !done && spent < limitMs; spent += 50) {
        await flush()
        time.advance(50)
      }
      await flush(4)
      if (failure) throw failure
      return promise
    },
    async until(condition, limitMs = 60_000) {
      for (let spent = 0; !condition() && spent < limitMs; spent += 10) {
        await flush()
        time.advance(10)
      }
      await flush(2)
    },
    async advance(ms, given) {
      const step = given ?? (ms > 10_000 ? 1000 : 50)
      for (let spent = 0; spent < ms; spent += step) {
        time.advance(Math.min(step, ms - spent))
        await flush(step > 50 ? 8 : 2)
      }
      await flush(4)
    },
    records: () => harness.keeper.list(),
    serverText: (chapter) => world.server.chapterOf(chapter).content,
  }
  const json = (status: number, body: unknown) => new Response(JSON.stringify(body), { status, headers: { 'Content-Type': status >= 400 ? 'application/problem+json' : 'application/json' } })
  const problem = (status: number) => json(status, { type: 'urn:oea:problem:x', title: 'x', status })
  const answer = (which: 'entity' | 'solution') => {
    const state = harness.documents[which]
    if (state.status && state.status !== 200) return problem(state.status)
    return json(200, {
      entityId: ENTITY,
      collectionId: COLLECTION,
      collectionName: 'Arc42',
      version: 1,
      readOnly: (state.readOnlyReason ?? null) !== null,
      readOnlyReason: state.readOnlyReason ?? null,
      progress: { written: 0, total: state.chapters.length },
      chapters: state.chapters.map((chapter, index) => ({ id: chapter.id, parentId: null, position: index, title: chapter.title, alias: chapter.alias ?? null, written: true, version: 1, templateId: null, prompt: null, referenceId: chapter.id })),
      availableTemplates: [],
    })
  }
  harness.fetchFn = (async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    const headers = new Headers(init?.headers)
    requests.push({ path: url.pathname, background: headers.get('OEA-Background') === 'true' })
    if (url.pathname === '/api/v1/me/offline-key') return json(200, { keyId: url.searchParams.get('keyId') ?? 'aaaaaaaaaaaaaaaa', key: keyBytes(1) })
    if (url.pathname === '/api/v1/me') {
      return harness.meStatus !== 200
        ? problem(harness.meStatus)
        : json(200, { principal: { principalType: 'person', id: PERSON, displayName: 'Michael' }, permissions: [...harness.permissions].map((permission) => ({ permission, grantedBy: [] })), roles: [] })
    }
    if (url.pathname === '/api/v1/rendering/capabilities') return renderingApi({ documentCollaboration: harness.collaboration })(input, init)
    if (url.pathname === `/api/v1/entities/${ENTITY}/documentation/${COLLECTION}`) return answer('entity')
    if (url.pathname === `/api/v1/solutions/${SOLUTION}/documents/${SOLUTION_DOCUMENT}`) return answer('solution')
    return problem(404)
  }) as typeof fetch
  harness.keeper = createDocumentKeeper({ personId: PERSON, fetchFn: () => harness.fetchFn, store: () => store, clock: time, end: () => () => undefined })
  return harness
}

let expectKept = (ok: boolean): void => {
  if (!ok) throw new Error('the harness could not keep the record')
}
