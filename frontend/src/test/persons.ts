import type { Person, PersonElementList } from '../features/access/api/persons'

// A fake backend for SCR-075 "Persons" (us-185-export-personal-data): the accounts, the search of persons without an account and
// the export of personal data, with the 400 of a text outside 2 to 100 characters and an answer that can be set per export.

function me(displayName: string, permissions: string[]) {
  return {
    principal: { principalType: 'person', id: 9, displayName },
    mfaSatisfied: true,
    spellChecking: { enabled: true, styleHints: true, language: null },
    roles: [],
    permissions: permissions.map((permission) => ({ permission, grantedBy: [] })),
    csrfToken: 'csrf-persons',
  }
}

export const ME_DATA_PROTECTION = me('Max', ['person:manage', 'audit:read'])
export const ME_PERSON_MANAGER = me('Kurt', ['person:manage'])
export const ME_AUDIT_READER = me('Ada', ['audit:read'])

function person(id: number, name: string, email: string | null, status: Person['status'], personType: Person['personType'] = 'human'): Person {
  return { id, personType, name, email, status, createdAt: '2026-10-01T08:00:00Z', entityId: null, mappedEntityId: null, linkSource: null, version: 1 }
}

export const PERSONS: Person[] = [
  person(3, 'Kurt Sample', 'kurt@example.org', 'active'),
  person(1, 'Erika Example', 'erika@example.org', 'active'),
  person(2, 'Ivo Invited', 'ivo@example.org', 'invited'),
  person(4, 'Olga Former', null, 'offboarded'),
  person(5, 'Ines Paused', 'ines@example.org', 'inactive'),
  person(6, 'ci-scanner', null, 'active', 'service-account'),
]

export const ELEMENTS: PersonElementList['items'] = [
  { entityId: 71, name: 'Anna Muster', typeName: 'Person', deleted: false },
  { entityId: 72, name: 'Andreas Muster', typeName: 'Person', deleted: true },
]

interface Options {
  me?: unknown
  persons?: Person[]
  more?: boolean
  /** the status of the list, the search and the export, 200 by default */
  listStatus?: number
  searchStatus?: number
  exportStatus?: number
}

export interface PersonsApi {
  fetch: typeof fetch
  requests: string[]
}

export function personsApi(options: Options = {}): PersonsApi {
  const requests: string[] = []
  const problem = (status: number) => {
    const type = { 403: 'forbidden', 404: 'not-found', 429: 'too-many-requests', 503: 'query-timeout' }[status] ?? 'internal'
    return new Response(JSON.stringify({ type: `urn:oea:problem:${type}`, title: type, status }), {
      status,
      headers: { 'Content-Type': 'application/problem+json', ...(status === 429 ? { 'Retry-After': '7' } : {}) },
    })
  }
  const json = (body: unknown, headers: Record<string, string> = {}) =>
    new Response(JSON.stringify(body), { headers: { 'Content-Type': 'application/json', ...headers } })
  const fetchFn: typeof fetch = async (input) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    requests.push(url.pathname + url.search)
    if (url.pathname === '/api/v1/me') return json(options.me ?? ME_DATA_PROTECTION)
    if (url.pathname === '/api/v1/admin/persons') return options.listStatus ? problem(options.listStatus) : json(options.persons ?? PERSONS)
    if (url.pathname === '/api/v1/admin/person-elements') {
      if (options.searchStatus) return problem(options.searchStatus)
      const q = (url.searchParams.get('q') ?? '').toLowerCase()
      return json({ items: ELEMENTS.filter((item) => item.name.toLowerCase().includes(q)), more: options.more ?? false })
    }
    const match = /^\/api\/v1\/admin\/(persons|person-elements)\/(\d+)\/personal-data$/.exec(url.pathname)
    if (match) {
      if (options.exportStatus) return problem(options.exportStatus)
      const id = match[1] === 'persons' ? match[2] : `element-${match[2]}`
      return json({ format: 'oea-personal-data' }, { 'Content-Disposition': `attachment; filename="personal-data-${id}-2027-01-01.json"` })
    }
    return json([])
  }
  return { fetch: fetchFn, requests }
}
