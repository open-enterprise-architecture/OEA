import { beforeEach, describe, expect, it } from 'vitest'
import { api, orThrow } from './client'
import { rememberCsrfToken } from './csrf'
import { RequestRejected } from './problem'

interface Call {
  url: string
  init?: RequestInit
}

function recording(status = 200, body: string | null = '{"a":1}', headers: Record<string, string> = {}) {
  const calls: Call[] = []
  const fetchFn = (async (url: string, init?: RequestInit) => {
    calls.push({ url: String(url), init })
    return new Response(status === 204 || status === 304 ? null : body, { status, headers })
  }) as typeof fetch
  return { calls, fetchFn }
}

// the generated types of the contract are not the subject here: the runtime is checked with real paths
const query = (q: Record<string, unknown>) => ({ path: { id: 'c' }, query: q }) as never

beforeEach(() => rememberCsrfToken(undefined))

describe('url', () => {
  it('prefixes the base and encodes path parameters', async () => {
    const { calls, fetchFn } = recording()
    await api(fetchFn).get('/solutions/{id}', { path: { id: 'a/b' } })
    expect(calls[0].url).toBe('/api/v1/solutions/a%2Fb')
  })

  it('writes a numeric path parameter as its digits', async () => {
    const { calls, fetchFn } = recording()
    await api(fetchFn).get('/entities/{id}/undelete' as never, { path: { id: 42 } } as never)
    expect(calls[0].url).toBe('/api/v1/entities/42/undelete')
  })

  it.each([
    ['key order', { sort: 'name:asc', page: 2 }, '?sort=name%3Aasc&page=2'],
    ['undefined and null left out', { page: undefined, view: null, sort: 'x' }, '?sort=x'],
    ['empty string kept', { view: '' }, '?view='],
    ['zero kept', { page: 0 }, '?page=0'],
    ['booleans as text', { includeDeleted: true, x: false }, '?includeDeleted=true&x=false'],
    ['array of two repeats the key', { filter: ['a', 'b'] }, '?filter=a&filter=b'],
    ['array of one', { filter: ['a'] }, '?filter=a'],
    ['empty array gives no query', { filter: [] }, ''],
    ['deepObject', { joinMode: { j1: 'rows' } }, '?joinMode%5Bj1%5D=rows'],
  ])('query: %s', async (_name, q, expected) => {
    const { calls, fetchFn } = recording()
    await api(fetchFn).get('/catalogs/{id}/query', query(q))
    expect(calls[0].url).toBe(`/api/v1/catalogs/c/query${expected}`)
  })
})

describe('init', () => {
  it('sends a plain GET without a method', async () => {
    const { calls, fetchFn } = recording()
    await api(fetchFn).get('/solutions')
    expect(calls[0].init).toEqual({
      credentials: 'same-origin',
      headers: { Accept: 'application/json, application/problem+json' },
    })
  })

  it('lets the accept option override Accept and adds headers, signal and cache only when given', async () => {
    const { calls, fetchFn } = recording()
    const signal = new AbortController().signal
    await api(fetchFn).get('/solutions', { accept: 'image/svg+xml', headers: { 'If-None-Match': '"x"' }, signal, cache: 'no-store' })
    expect(calls[0].init).toEqual({
      credentials: 'same-origin',
      headers: { Accept: 'image/svg+xml', 'If-None-Match': '"x"' },
      signal,
      cache: 'no-store',
    })
  })

  it.each([['post'], ['put'], ['patch'], ['delete']] as const)('sends the CSRF token on %s', async (method) => {
    rememberCsrfToken('tok')
    const { calls, fetchFn } = recording()
    await (api(fetchFn)[method] as (path: string, options: object) => Promise<unknown>)('/solutions', {})
    expect(calls[0].init?.method).toBe(method.toUpperCase())
    expect((calls[0].init?.headers as Record<string, string>)['X-XSRF-TOKEN']).toBe('tok')
  })

  it('sends no CSRF token on GET and on a write without a known token', async () => {
    const { calls, fetchFn } = recording()
    rememberCsrfToken('tok')
    await api(fetchFn).get('/solutions')
    rememberCsrfToken(undefined)
    await api(fetchFn).post('/solutions', { body: { name: 'n' } })
    expect(calls[0].init?.headers).not.toHaveProperty('X-XSRF-TOKEN')
    expect(calls[1].init?.headers).not.toHaveProperty('X-XSRF-TOKEN')
  })

  it('sends an object body as JSON with Content-Type and nothing without a body', async () => {
    const { calls, fetchFn } = recording()
    await api(fetchFn).post('/solutions', { body: { name: 'n' } })
    await api(fetchFn).post('/auth/logout')
    expect(calls[0].init?.body).toBe('{"name":"n"}')
    expect((calls[0].init?.headers as Record<string, string>)['Content-Type']).toBe('application/json')
    expect(calls[1].init).not.toHaveProperty('body')
    expect(calls[1].init?.headers).not.toHaveProperty('Content-Type')
  })

  it('sends If-Match for a version and none without', async () => {
    const { calls, fetchFn } = recording()
    await api(fetchFn).put('/plateaus/{id}', { path: { id: 'p' }, body: { name: 'n' }, version: 1 })
    await api(fetchFn).put('/plateaus/{id}', { path: { id: 'p' }, body: { name: 'n' } })
    expect((calls[0].init?.headers as Record<string, string>)['If-Match']).toBe('"1"')
    expect(calls[1].init?.headers).not.toHaveProperty('If-Match')
  })
})

describe('result', () => {
  it.each([
    [200, '{"a":1}', { a: 1 }],
    [201, '{"a":1}', { a: 1 }],
    [204, null, undefined],
    [200, '', undefined],
    [299, '{"a":1}', { a: 1 }],
  ])('%s is a success', async (status, body, value) => {
    const { fetchFn } = recording(status, body)
    expect(await api(fetchFn).get('/solutions')).toEqual({ ok: true, value })
  })

  it.each([[300], [304], [400], [412], [500]])('%s is a rejection', async (status) => {
    const { fetchFn } = recording(status, '{"type":"urn:oea:problem:stale-version"}')
    const outcome = await api(fetchFn).get('/solutions')
    // a 304 has no body, so its problem type is unknown
    expect(outcome).toMatchObject({ ok: false, rejection: { status, problemType: status === 304 ? 'unknown' : 'stale-version' } })
  })

  it('carries Retry-After of a 429', async () => {
    const { fetchFn } = recording(429, '{"type":"urn:oea:problem:rate-limited"}', { 'Retry-After': '7' })
    expect(await api(fetchFn).get('/solutions')).toMatchObject({
      ok: false,
      rejection: { status: 429, problemType: 'rate-limited', retryAfterSeconds: 7 },
    })
  })

  it('propagates a network error', async () => {
    const fetchFn = (async () => {
      throw new TypeError('offline')
    }) as typeof fetch
    await expect(api(fetchFn).get('/solutions')).rejects.toThrow('offline')
  })

  it('does not call fetch as a method of an object', async () => {
    const holder = {
      fetchFn: function (this: unknown) {
        if (this !== undefined && this !== holder) throw new TypeError('Illegal invocation')
        return Promise.resolve(new Response('{}'))
      },
    }
    expect(await api(holder.fetchFn as unknown as typeof fetch).get('/solutions')).toEqual({ ok: true, value: {} })
  })
})

describe('orThrow and raw', () => {
  it('returns the value of a success and throws RequestRejected otherwise', async () => {
    expect(orThrow({ ok: true, value: 3 })).toBe(3)
    const { fetchFn } = recording(500, '{}')
    const outcome = await api(fetchFn).get('/solutions')
    expect(() => orThrow(outcome)).toThrow(RequestRejected)
    try {
      orThrow(outcome)
    } catch (error) {
      expect((error as RequestRejected).rejection.status).toBe(500)
    }
  })

  it('returns the unread response with the request of get', async () => {
    const { calls, fetchFn } = recording(200, '{"a":1}', { ETag: '"3"' })
    const response = await api(fetchFn).raw('get', '/solutions')
    expect(response.headers.get('ETag')).toBe('"3"')
    expect(await response.json()).toEqual({ a: 1 })
    await api(fetchFn).get('/solutions')
    expect(calls[0]).toEqual(calls[1])
  })
})

describe('background reads (US-167)', () => {
  it('sends OEA-Background: true only with the option', async () => {
    const { calls, fetchFn } = recording()
    await api(fetchFn).get('/solutions/{id}', { path: { id: 'a' }, background: true })
    await api(fetchFn).get('/solutions/{id}', { path: { id: 'a' } })
    const headers = (index: number) => calls[index]!.init!.headers as Record<string, string>
    expect(headers(0)['OEA-Background']).toBe('true')
    expect(headers(1)['OEA-Background']).toBeUndefined()
  })
})
