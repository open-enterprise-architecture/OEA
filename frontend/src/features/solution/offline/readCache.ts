// The cache of reads (US-169, design D3 of us-169-offline-solution-saving): the last successful answers of the reads the dialogs and the
// properties panel of a solution need, kept in memory and given back when the request fails, never instead of one. It wraps the injected
// `fetchFn`, so the dialogs and the panel keep their calls. It holds at most 500 answers, the least recently used is dropped, it is never
// written to the device and is cleared by logout, another person and `access_changed`.
import { keepsOffline } from './detect'
import type { Rejection } from '../../../shared/api/problem'

export const CACHE_LIMIT = 500

/** The reads that are cached: metatypes, an entity or a delta of a solution, the baseline pages and the details of the panel. */
const CACHED = [
  /^\/api\/v1\/metamodel\/metatypes(\/[^/]+)?$/,
  /^\/api\/v1\/solutions\/[^/]+\/landscape(\/\d+)?$/,
  /^\/api\/v1\/solutions\/[^/]+\/deltas\/[^/]+$/,
  /^\/api\/v1\/solutions\/[^/]+\/entity-details$/,
]

interface Entry {
  status: number
  statusText: string
  headers: [string, string][]
  body: string
}

export function createReadCache(options: { limit?: number } = {}) {
  const limit = options.limit ?? CACHE_LIMIT
  let owner: number | undefined
  const answers = new Map<string, Entry>()
  // the entities of the baseline pages read, by solution: the choices of a reference offline (design D3)
  const known = new Map<string, Map<number, { id: number; name: string; metatypeId: string }>>()

  function urlOf(input: RequestInfo | URL): URL {
    return new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
  }

  /** Whether the cache serves this request: a GET of a cached path. */
  function cached(url: URL, init?: RequestInit, input?: RequestInfo | URL): boolean {
    const method = (init?.method ?? (input instanceof Request ? input.method : 'GET')).toUpperCase()
    return method === 'GET' && CACHED.some((pattern) => pattern.test(url.pathname))
  }

  const keyOf = (url: URL) => url.pathname + url.search

  function put(key: string, entry: Entry) {
    answers.delete(key)
    answers.set(key, entry)
    while (answers.size > limit) answers.delete(answers.keys().next().value as string)
  }

  function take(key: string): Response | undefined {
    const entry = answers.get(key)
    if (!entry) return undefined
    // most recently used
    answers.delete(key)
    answers.set(key, entry)
    return new Response(entry.body, { status: entry.status, statusText: entry.statusText, headers: entry.headers })
  }

  /** The person the answers belong to: another person finds the cache empty. */
  function forPerson(personId: number | undefined) {
    if (owner !== personId) {
      answers.clear()
      known.clear()
      owner = personId
    }
  }

  function wrap(base?: typeof fetch): typeof fetch {
    const fetchFn: typeof fetch = (input, init) => (base ?? fetch)(input, init)
    return async (input, init) => {
      const url = urlOf(input)
      if (!cached(url, init, input)) return fetchFn(input, init)
      const key = keyOf(url)
      let response: Response
      try {
        response = await fetchFn(input, init)
      } catch (error) {
        const answer = take(key)
        if (answer) return answer
        throw error
      }
      if (response.ok) {
        const body = await response.clone().text()
        remember(url, body)
        put(key, { status: response.status, statusText: response.statusText, headers: [...response.headers.entries()], body })
        return response
      }
      const rejection: Rejection = { status: response.status, problemType: 'unknown', invalidFields: [] }
      if (keepsOffline(rejection)) {
        // a gateway or the end of the session: the cache answers when it knows; the answer of the application itself carries a problem type
        const problem = (response.headers.get('Content-Type') ?? '').includes('problem+json')
        if (!problem || response.status === 401) {
          const answer = take(key)
          if (answer) return answer
        }
      }
      return response
    }
  }

  /** Notes the entities of a baseline page that was read. */
  function remember(url: URL, body: string) {
    const match = /^\/api\/v1\/solutions\/([^/]+)\/landscape$/.exec(url.pathname)
    if (!match) return
    try {
      const items = (JSON.parse(body) as { items?: { id: number | null; name: string; metatypeId: string }[] }).items ?? []
      const solution = known.get(match[1]!) ?? new Map()
      for (const item of items) if (item.id !== null) solution.set(item.id, { id: item.id, name: item.name, metatypeId: item.metatypeId })
      known.set(match[1]!, solution)
    } catch {
      // not a page: nothing to note
    }
  }

  /** The entities of the baseline pages read before whose name contains the term (regardless of case), of one metatype. */
  function entities(solutionId: string, metatypeId: string, term: string, limit = 50) {
    const wanted = term.trim().toLowerCase()
    return [...(known.get(solutionId)?.values() ?? [])].filter((entry) => entry.metatypeId === metatypeId && entry.name.toLowerCase().includes(wanted)).slice(0, limit)
  }

  return { wrap, forPerson, entities, clear: () => (answers.clear(), known.clear()), size: () => answers.size, has: (path: string) => answers.has(path) }
}

export type ReadCache = ReturnType<typeof createReadCache>
