import type { DataProblem, RecentChange } from '../features/messagelog/api/messageLog'
import type { RecordedRequest } from './fetch'

// A fake backend of the message log (US-172): `/data-problems` with the filters, the page and the total, `/recent-changes` with its
// cursor, and the list of metatypes of the type filter. Other paths go to `fallback`.
export const TYPE_APPLICATION = 'd1000000-0000-4000-8000-000000000001'
export const TYPE_SERVER = 'd1000000-0000-4000-8000-000000000002'
export const SOLUTION_CRM = '5d000000-0000-4000-8000-000000000002'

export function problem(index: number, extra: Partial<DataProblem> = {}): DataProblem {
  return {
    severity: index % 2 === 0 ? 'error' : 'warning',
    kind: index % 2 === 0 ? 'mandatory-missing' : 'recommended-missing',
    entityId: 100 + index,
    deltaId: null,
    entityName: `Entity ${String(index).padStart(4, '0')}`,
    metatypeId: index % 3 === 0 ? TYPE_SERVER : TYPE_APPLICATION,
    metatypeName: index % 3 === 0 ? 'Server' : 'Application',
    field: 'a1000000-0000-4000-8000-0000000000c1',
    label: 'Owner',
    solution: null,
    issueId: null,
    ...extra,
  }
}

export function problems(count: number): DataProblem[] {
  return Array.from({ length: count }, (_, index) => problem(index))
}

export function change(index: number, extra: Partial<RecentChange> = {}): RecentChange {
  return {
    kind: index === 0 ? 'created' : 'updated',
    entityId: 200 + index,
    entityName: `Changed ${index}`,
    metatypeId: TYPE_APPLICATION,
    metatypeName: 'Application',
    deleted: false,
    version: index === 0 ? 1 : 2,
    changedAt: '2026-12-25T10:00:00Z',
    changedBy: { id: 1, name: 'Anna Architect' },
    restoredFromVersion: null,
    cascadedCount: 0,
    changes: index === 0 ? [] : [{ field: 'a1000000-0000-4000-8000-0000000000c1', label: 'Owner', isSystemField: false, restricted: false }],
    ...extra,
  }
}

export interface MessageLogBackend {
  fetchFn: typeof fetch
  recorded: RecordedRequest[]
  /** replaces the data problems (a write of the fake) */
  set: (rows: DataProblem[]) => void
  setChanges: (rows: RecentChange[]) => void
  /** the next answers of the data problems fail with this status (once per request) */
  failWith: (status: number | undefined) => void
}

export function messageLogApi(
  options: { problems?: DataProblem[]; changes?: RecentChange[]; fallback?: typeof fetch; metatypes?: { id: string; name: string }[] } = {},
): MessageLogBackend {
  let rows = options.problems ?? []
  let changes = options.changes ?? []
  let failing: number | undefined
  const recorded: RecordedRequest[] = []
  const json = (body: unknown, status = 200, headers: Record<string, string> = {}) =>
    new Response(JSON.stringify(body), { status, headers: { 'Content-Type': status >= 400 ? 'application/problem+json' : 'application/json', ...headers } })
  const fetchFn: typeof fetch = async (input, init) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    recorded.push({ path: url.pathname + url.search, init })
    if (url.pathname === '/api/v1/data-problems' || url.pathname === '/data-problems') {
      if (failing) {
        return json({ type: 'urn:oea:problem:rate-limited', title: 'Too many requests', status: failing }, failing, failing === 429 ? { 'Retry-After': '7' } : {})
      }
      const severity = url.searchParams.get('severity')
      const metatype = url.searchParams.get('metatypeId')
      const entity = url.searchParams.get('entityId')
      const filtered = rows.filter((row) => (!severity || row.severity === severity) && (!metatype || row.metatypeId === metatype) && (!entity || String(row.entityId) === entity))
      const page = Number(url.searchParams.get('page') ?? 0)
      const size = Number(url.searchParams.get('pageSize') ?? 50)
      return json({
        items: filtered.slice(page * size, page * size + size),
        page: { page, pageSize: size, totalElements: filtered.length, totalPages: Math.ceil(filtered.length / size) },
      })
    }
    if (url.pathname === '/api/v1/recent-changes' || url.pathname === '/recent-changes') {
      const size = Number(url.searchParams.get('pageSize') ?? 50)
      const start = Number(url.searchParams.get('cursor') ?? 0)
      const items = changes.slice(start, start + size)
      return json({ items, nextCursor: start + size < changes.length ? String(start + size) : null })
    }
    if (url.pathname.endsWith('/metamodel/metatypes')) {
      return json(options.metatypes ?? [{ id: TYPE_APPLICATION, name: 'Application' }, { id: TYPE_SERVER, name: 'Server' }])
    }
    if (options.fallback) return options.fallback(input, init)
    throw new TypeError(`no route for ${url.pathname}`)
  }
  return {
    fetchFn,
    recorded,
    set: (next) => {
      rows = next
    },
    setChanges: (next) => {
      changes = next
    },
    failWith: (status) => {
      failing = status
    },
  }
}
