import { beforeEach, describe, expect, it } from 'vitest'
import { CACHE_LIMIT, createReadCache, type ReadCache } from './readCache'

// spec solution/solution-offline "Opening without connection" (US-169 AC1, AC5; design D3)

const SOLUTION = '5d000000-0000-4000-8000-0000000000a1'
const metatype = (id: number | string) => `/api/v1/metamodel/metatypes/${id}`

let cache: ReadCache
let calls: string[]
let behaviour: 'ok' | 'down' | 'gateway' | 'application' | 'session'

const fetchFn = (async (input: RequestInfo | URL, init?: RequestInit) => {
  const path = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
  calls.push(`${init?.method ?? 'GET'} ${path.pathname}`)
  if (behaviour === 'down') throw new TypeError('network')
  if (behaviour === 'gateway') return new Response('<html>502</html>', { status: 502, headers: { 'Content-Type': 'text/html' } })
  if (behaviour === 'application') return new Response('{"type":"urn:oea:problem:query-timeout"}', { status: 503, headers: { 'Content-Type': 'application/problem+json' } })
  if (behaviour === 'session') return new Response('{"type":"urn:oea:problem:unauthorized"}', { status: 401, headers: { 'Content-Type': 'application/problem+json' } })
  return new Response(JSON.stringify({ path: path.pathname, items: [{ id: 1, name: 'SAP ERP', metatypeId: 'm1' }, { id: 2, name: 'SAP CRM', metatypeId: 'm1' }, { id: 3, name: 'Billing', metatypeId: 'm2' }, { id: null, name: 'Proposed', metatypeId: 'm1' }] }), { status: 200, headers: { 'Content-Type': 'application/json' } })
}) as typeof fetch

beforeEach(() => {
  cache = createReadCache()
  calls = []
  behaviour = 'ok'
})

async function read(path: string) {
  const response = await cache.wrap(fetchFn)(path)
  return response
}

describe('answers of the cache', () => {
  it('passes a successful answer through and gives the last one back only when the request fails', async () => {
    const first = await read(metatype('m1'))
    expect((await first.json()).path).toBe(metatype('m1'))
    behaviour = 'down'
    const again = await read(metatype('m1'))
    expect(again.status).toBe(200)
    expect((await again.json()).path).toBe(metatype('m1'))
  })

  it('never answers instead of a request that succeeds', async () => {
    await read(metatype('m1'))
    calls = []
    await read(metatype('m1'))
    expect(calls).toEqual([`GET ${metatype('m1')}`])
  })

  it('fails like the request when it read nothing before', async () => {
    behaviour = 'down'
    await expect(read(metatype('m9'))).rejects.toBeInstanceOf(TypeError)
    behaviour = 'gateway'
    expect((await read(metatype('m9'))).status).toBe(502)
  })

  it.each([
    ['gateway', 'gateway', 200],
    ['session ended', 'session', 200],
    ['application answer 503 with a problem type', 'application', 503],
  ] as const)('on %s', async (_name, state, status) => {
    await read(metatype('m1'))
    behaviour = state
    expect((await read(metatype('m1'))).status).toBe(status)
  })

  it.each([
    ['a metatype', metatype('m1'), true],
    ['the list of metatypes', '/api/v1/metamodel/metatypes', true],
    ['an entity of the baseline', `/api/v1/solutions/${SOLUTION}/landscape/102`, true],
    ['a page of the baseline', `/api/v1/solutions/${SOLUTION}/landscape?q=SAP`, true],
    ['a delta', `/api/v1/solutions/${SOLUTION}/deltas/ae000000-0000-4000-8000-000000000001`, true],
    ['the details of the panel', `/api/v1/solutions/${SOLUTION}/entity-details?entityId=102`, true],
    ['the identity', '/api/v1/me', false],
    ['the list of deltas', `/api/v1/solutions/${SOLUTION}/deltas`, false],
  ])('caches %s: %s', async (_name, path, cached) => {
    await read(path)
    behaviour = 'down'
    if (cached) expect((await read(path)).status).toBe(200)
    else await expect(read(path)).rejects.toBeInstanceOf(TypeError)
  })

  it('does not cache a write', async () => {
    await cache.wrap(fetchFn)(`/api/v1/solutions/${SOLUTION}/deltas/x`, { method: 'PUT', body: '{}' })
    behaviour = 'down'
    await expect(cache.wrap(fetchFn)(`/api/v1/solutions/${SOLUTION}/deltas/x`, { method: 'PUT', body: '{}' })).rejects.toBeInstanceOf(TypeError)
    expect(cache.size()).toBe(0)
  })
})

describe('the size of the cache', () => {
  it('holds 500 answers and drops the least recently used one for the 501st', async () => {
    for (let index = 0; index < CACHE_LIMIT; index++) await read(metatype(index))
    expect(cache.size()).toBe(500)
    // reading the first one again makes it the most recently used
    await read(metatype(0))
    await read(metatype(CACHE_LIMIT))
    expect(cache.size()).toBe(500)
    behaviour = 'down'
    expect((await read(metatype(0))).status).toBe(200)
    await expect(read(metatype(1))).rejects.toBeInstanceOf(TypeError)
    expect((await read(metatype(2))).status).toBe(200)
  })
})

describe('what is cleared', () => {
  it('clears the answers for another person and keeps them for the same person', async () => {
    cache.forPerson(7)
    await read(metatype('m1'))
    cache.forPerson(7)
    expect(cache.size()).toBe(1)
    cache.forPerson(8)
    expect(cache.size()).toBe(0)
    behaviour = 'down'
    await expect(read(metatype('m1'))).rejects.toBeInstanceOf(TypeError)
  })

  it('clears everything on request (logout, access_changed)', async () => {
    await read(metatype('m1'))
    cache.clear()
    expect(cache.size()).toBe(0)
    expect(cache.entities(SOLUTION, 'm1', '')).toEqual([])
  })

  it('writes nothing to the device', async () => {
    await read(metatype('m1'))
    expect(localStorage.length).toBe(0)
    expect(sessionStorage.length).toBe(0)
  })
})

describe('the entities of the baseline pages read', () => {
  it('offers them filtered by name in the client, by metatype, without a proposed one', async () => {
    await read(`/api/v1/solutions/${SOLUTION}/landscape`)
    expect(cache.entities(SOLUTION, 'm1', 'sap').map((entity) => entity.name)).toEqual(['SAP ERP', 'SAP CRM'])
    expect(cache.entities(SOLUTION, 'm1', 'crm').map((entity) => entity.name)).toEqual(['SAP CRM'])
    expect(cache.entities(SOLUTION, 'm2', '').map((entity) => entity.name)).toEqual(['Billing'])
    expect(cache.entities(SOLUTION, 'm1', 'zzz')).toEqual([])
    expect(cache.entities('another-solution', 'm1', '')).toEqual([])
  })
})
