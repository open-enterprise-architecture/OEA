import type { LoginProvider } from '../shared/api/session'
import type { Person, PersonAccess, PersonElementList, PersonIdentity } from '../features/access/api/persons'

// A fake backend for SCR-075 "Persons" (us-185-export-personal-data): the accounts, the search of persons without an account and
// the export of personal data, with the 400 of a text outside 2 to 100 characters and an answer that can be set per export.
// For SCR-076 "Person" (us-191-administer-persons) it keeps the state of each person and applies the changes with the rules of
// the API that the page shows: taken address and subject, stale version, rejections that can be set per operation.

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

export const PROVIDERS: LoginProvider[] = [
  { id: 'aa000000-0000-4000-8000-000000000001', name: 'Corporate IdP' },
  { id: 'aa000000-0000-4000-8000-000000000002', name: 'Partner IdP' },
]

/** The generated password of the fake. */
export const GENERATED = 'Temp-orary-pass-1234'

function accessOf(person: Person): PersonAccess {
  const erika = person.id === 1
  return {
    passwordLoginPossible: true,
    password: erika ? 'own' : 'none',
    passwordExpiresAt: null,
    secondFactors: erika ? 2 : 0,
    openSessions: erika ? 2 : 0,
    roleAssignments: erika ? 1 : 0,
    resetRestricted: false,
    element: null,
  }
}

export const ERIKA_IDENTITY: PersonIdentity = {
  id: 'bb000000-0000-4000-8000-000000000001',
  authProviderId: PROVIDERS[0]!.id,
  issuer: 'https://idp.example.org/realms/corporate',
  subject: '7f2c9a10-erika',
  linkMethod: 'admin-entered',
  linkedAt: '2026-10-01T08:00:00Z',
  lastLoginAt: '2026-12-30T07:45:00Z',
  version: 3,
}

interface Options {
  me?: unknown
  persons?: Person[]
  more?: boolean
  /** the status of the list, the search and the export, 200 by default */
  listStatus?: number
  searchStatus?: number
  exportStatus?: number
  /** what the access of the persons says instead of the default */
  access?: Partial<PersonAccess>
  providers?: LoginProvider[]
  /** the problem that answers every change of a person */
  reject?: { status: number; type: string; [key: string]: unknown }
  /** the status that answers the reads of one person */
  personStatus?: number
}

/** A change the page sent: method, path below `/admin`, body and `If-Match`. */
export interface PersonChangeRequest {
  method: string
  path: string
  body: unknown
  ifMatch: string | null
}

export interface PersonsApi {
  fetch: typeof fetch
  requests: string[]
  changes: PersonChangeRequest[]
  persons: Person[]
  access: (id: number) => PersonAccess
}

export function personsApi(options: Options = {}): PersonsApi {
  const requests: string[] = []
  const changes: PersonChangeRequest[] = []
  const persons = (options.persons ?? PERSONS).map((entry) => ({ ...entry }))
  const accesses = new Map(persons.map((entry) => [entry.id, { ...accessOf(entry), ...options.access }]))
  const identities = new Map<number, PersonIdentity[]>([[1, [{ ...ERIKA_IDENTITY }]]])
  const problem = (status: number) => {
    const type = { 403: 'forbidden', 404: 'not-found', 429: 'too-many-requests', 503: 'query-timeout' }[status] ?? 'internal'
    return new Response(JSON.stringify({ type: `urn:oea:problem:${type}`, title: type, status }), {
      status,
      headers: { 'Content-Type': 'application/problem+json', ...(status === 429 ? { 'Retry-After': '7' } : {}) },
    })
  }
  const json = (body: unknown, headers: Record<string, string> = {}) =>
    new Response(JSON.stringify(body), { headers: { 'Content-Type': 'application/json', ...headers } })
  const rejected = ({ status, type, ...rest }: { status: number; type: string; [key: string]: unknown }) =>
    new Response(JSON.stringify({ type: `urn:oea:problem:${type}`, title: type, status, ...rest }), { status, headers: { 'Content-Type': 'application/problem+json' } })

  /** The operations on one person; undefined for another path. */
  function onPerson(method: string, path: string, body: Record<string, unknown>, ifMatch: string | null): Response | undefined {
    const match = /^\/persons\/(\d+)(?:\/(access|identities|status|password|entity-link|second-factors)(?:\/(.+))?)?$/.exec(path)
    if (!match) return undefined
    const [, id, part, rest] = match
    const found = persons.find((entry) => entry.id === Number(id))
    if (options.personStatus) return problem(options.personStatus)
    if (!found) return problem(404)
    const access = accesses.get(found.id)!
    const bound = identities.get(found.id) ?? []
    if (method === 'GET') return json(part === 'access' ? access : part === 'identities' ? bound : found, part ? {} : { ETag: `"${found.version}"` })
    if (part === 'status' || part === 'entity-link') {
      if (ifMatch !== `"${found.version}"`) return rejected({ status: 412, type: 'stale-version', currentVersion: found.version })
      found.version += 1
    }
    const expiresAt = '2027-01-05T09:00:00Z'
    switch (part) {
      case 'status':
        found.status = body.status as Person['status']
        if (found.status !== 'active') access.openSessions = 0
        if (found.status === 'offboarded') access.roleAssignments = 0
        return json(found)
      case 'entity-link': {
        found.entityId = body.entityId as number | null
        found.linkSource = found.entityId === null ? null : 'manual'
        const element = ELEMENTS.find((entry) => entry.entityId === found.entityId)
        access.element = element ? { entityId: element.entityId, name: element.name, deleted: element.deleted } : null
        return json({ personId: found.id, entityId: found.entityId, version: found.version })
      }
      case 'identities': {
        if (method === 'DELETE') {
          identities.set(found.id, bound.filter((entry) => entry.id !== rest))
          return new Response(null, { status: 204 })
        }
        if ([...identities.values()].flat().some((entry) => entry.subject === body.subject)) return rejected({ status: 409, type: 'conflict' })
        const created: PersonIdentity = { ...ERIKA_IDENTITY, id: 'bb000000-0000-4000-8000-000000000009', authProviderId: body.authProviderId as string, subject: body.subject as string, lastLoginAt: null, version: 1 }
        identities.set(found.id, [...bound, created])
        return json(created)
      }
      case 'password':
        if (rest === 'reset') access.openSessions = 0
        access.password = 'temporary'
        access.passwordExpiresAt = expiresAt
        return json(rest === 'reset' || body.generate ? { password: GENERATED, expiresAt } : { expiresAt })
      case 'second-factors':
        access.secondFactors = 0
        access.openSessions = 0
        return json({ credentialsRevoked: 2 })
    }
    return undefined
  }

  const fetchFn: typeof fetch = async (input, init) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    requests.push(url.pathname + url.search)
    if (url.pathname === '/api/v1/me') return json(options.me ?? ME_DATA_PROTECTION)
    if (url.pathname === '/api/v1/auth/oidc/providers') return json(options.providers ?? PROVIDERS)
    const method = init?.method ?? 'GET'
    const path = url.pathname.replace('/api/v1/admin', '')
    const body = (init?.body ? JSON.parse(String(init.body)) : {}) as Record<string, unknown>
    const ifMatch = new Headers(init?.headers).get('If-Match')
    if (method !== 'GET') {
      changes.push({ method, path, body, ifMatch })
      if (options.reject) return rejected(options.reject)
    }
    if (path === '/persons' && method === 'POST') {
      if (persons.some((entry) => entry.email === body.email)) return rejected({ status: 409, type: 'conflict' })
      const created = person(50, String(body.name), String(body.email), 'invited')
      persons.push(created)
      accesses.set(created.id, { ...accessOf(created), ...options.access })
      return json(created)
    }
    if (path === '/persons') return options.listStatus ? problem(options.listStatus) : json(persons)
    if (path === '/person-link-candidates') {
      if (options.searchStatus) return problem(options.searchStatus)
      const q = (url.searchParams.get('q') ?? '').toLowerCase()
      return json({ items: ELEMENTS.filter((item) => !item.deleted && item.name.toLowerCase().includes(q)), more: options.more ?? false })
    }
    const answer = onPerson(method, path, body, ifMatch)
    if (answer) return answer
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
  return { fetch: fetchFn, requests, changes, persons, access: (id) => accesses.get(id)! }
}
