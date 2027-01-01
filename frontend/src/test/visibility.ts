import type { HistoryVisibilityEntry } from '../features/entity/api/history'
import type { PropertyVisibilityEntry, VisibilityChange } from '../features/access/api/visibility'
import type { RoleUsage } from '../shared/api/problem'
import { ME_METAMODEL_ADMIN, ME_SECURITY_ADMIN } from './metamodel'

// A fake backend for SCR-032 (us-124-property-visibility): the visibility list, the roles and the
// metatypes, and the PUT with the server-side rules of REQ-124; the person metatype of
// us-127-connection-scoped-visibility; the override role list, the permission catalog and creating
// custom roles of us-128-override-role-list (SCR-039, SCR-040); the history visibility per role and
// metatype of us-098-entity-history with the 422 of a rejected entry.

export { ME_METAMODEL_ADMIN, ME_SECURITY_ADMIN }

export const VISIBILITY_IDS = {
  cost: 'fd100000-0000-4000-8000-000000000001',
  classification: 'fd100000-0000-4000-8000-000000000002',
  status: 'fd100000-0000-4000-8000-000000000003',
  accountId: 'fd100000-0000-4000-8000-000000000004',
  application: 'a1000000-0000-4000-8000-000000000001',
  assignment: 'a1000000-0000-4000-8000-000000000002',
  actor: 'a1000000-0000-4000-8000-000000000003',
}

export const ROLES = [
  { id: 'auditor', name: 'Auditor', permissions: ['audit:read', 'entity:read'] },
  { id: 'enterprise-architect', name: 'Enterprise Architect', permissions: ['entity:read', 'entity:write'] },
  { id: 'viewer', name: 'Viewer', permissions: ['entity:read', 'portal:read'] },
].map((role) => ({ ...role, isBuiltin: true, privileged: false, assignableToServiceAccounts: false, overridesPropertyVisibility: false, version: 1 }))

export const PERMISSIONS = [
  { id: 'entity:read', category: 'entity', adminClass: false, description: 'Read entities' },
  { id: 'entity:write', category: 'entity', adminClass: false, description: 'Write entities' },
  { id: 'portal:read', category: 'portal', adminClass: false, description: 'Read the portal' },
  { id: 'audit:read', category: 'audit', adminClass: false, description: 'Read the audit log' },
  { id: 'metamodel:write', category: 'metamodel', adminClass: true, description: 'Change the metamodel' },
  { id: 'visibility:configure', category: 'visibility', adminClass: true, description: 'Configure visibility' },
  { id: 'person:manage', category: 'person', adminClass: true, description: 'Manage persons' },
]

/** A role whose administrative permission waits for approval (us-150-four-eyes-approval). */
export const PENDING_ROLE = {
  id: 'data-steward',
  name: 'Data steward',
  description: 'Stewards of the master data',
  isBuiltin: false,
  privileged: true,
  assignableToServiceAccounts: false,
  overridesPropertyVisibility: false,
  permissions: ['entity:read'],
  pendingPermissions: ['visibility:configure'],
  version: 2,
}

interface FakeRole {
  id: string
  version: number
  pendingPermissions?: string[]
  name: string
  description?: string | null
  isBuiltin: boolean
  privileged: boolean
  assignableToServiceAccounts: boolean
  overridesPropertyVisibility: boolean
  permissions: string[]
}

/** The custom role of the stories and tests, on the override list when `overrideRoles` names it. */
export const MIGRATION_SUPPORT = {
  id: 'migration-support',
  name: 'Migration support',
  description: 'Data migration of 2026',
  version: 4,
  isBuiltin: false,
  privileged: false,
  assignableToServiceAccounts: false,
  overridesPropertyVisibility: false,
  permissions: ['entity:read'],
}

function entries(): PropertyVisibilityEntry[] {
  return [
    {
      propertyDefId: VISIBILITY_IDS.cost,
      propertyName: 'Investment Cost',
      label: 'Investment Cost',
      metatypes: ['Application Component'],
      visibilityMode: 'role-restricted',
      readRoles: ['auditor'],
      writeRoles: [],
      scopingConnectionType: null,
    },
    {
      propertyDefId: VISIBILITY_IDS.classification,
      propertyName: 'Security Classification',
      label: 'Security Classification',
      metatypes: [],
      visibilityMode: 'public',
      readRoles: [],
      writeRoles: [],
      scopingConnectionType: null,
    },
    {
      propertyDefId: VISIBILITY_IDS.status,
      propertyName: 'Status',
      label: 'Status',
      metatypes: ['Application Component'],
      visibilityMode: 'public',
      readRoles: [],
      writeRoles: [],
      scopingConnectionType: null,
    },
  ]
}

export interface VisibilityApi {
  fetch: typeof fetch
  puts: VisibilityChange[][]
  state: PropertyVisibilityEntry[]
  personMetatypePuts: (string | null)[]
  overridePuts: string[][]
  rolePosts: Record<string, unknown>[]
  /** the changes and deletions of roles with their `If-Match` (US-183) */
  roleWrites: { method: string; id: string; ifMatch: string | null; body?: Record<string, unknown> }[]
  historyPuts: HistoryVisibilityEntry[][]
  mappingPuts: { propertyDefId: string | null; accountAttribute: string | null }[]
  /** the `If-Match` header of every write, in order, with the resource it was meant for (ADR-052) */
  ifMatches: { resource: VersionedResource; header: string | null }[]
}

/** The versioned resources of SCR-032 and SCR-040. */
export type VersionedResource = 'visibility' | 'override' | 'mapping' | 'personMetatype' | 'history'

function problem(status: number, invalidFields: string[] = []) {
  return { type: `urn:oea:problem:${status === 409 ? 'conflict' : 'validation-failed'}`, title: 'Rejected', status, invalidFields }
}

export function visibilityApi(
  options: {
    me?: unknown
    rejectWith?: string[]
    personMetatype?: string | null
    connectionScoped?: boolean
    customRoles?: boolean
    /** four-eyes approval is on (us-150-four-eyes-approval): the administrative permissions of a new role wait for approval (202) */
    approval?: boolean
    /** a custom role with one pending administrative permission (a story of SCR-039) */
    pendingRole?: boolean
    overrideRoles?: string[]
    /** the answer of every change and deletion of a role (US-183): a rejection, or none for the rules of the fake */
    rejectRole?: { status: number; type: string; invalidFields?: string[]; reason?: string; usage?: RoleUsage }
    rejectOverride?: boolean
    historyVisibility?: HistoryVisibilityEntry[]
    /** answer the next history visibility change with 422 naming these fields */
    rejectHistory?: string[]
    /** the account mapping at the start (us-075-lane-assignments): the property by ID and the account attribute */
    mapping?: { propertyDefId: string; accountAttribute: 'email' | 'idp-subject' }
    /** the answer of a change of the account mapping with 422 naming `propertyDefId` */
    rejectMapping?: boolean
    /** someone else changes this resource before the next write of it: the write is answered with 412 (ADR-052) */
    staleOn?: VersionedResource
    /** every write is answered with 428, as if the client had sent no If-Match (a defect of the client) */
    answer428?: boolean
  } = {},
): VisibilityApi {
  let historyVisibility = [...(options.historyVisibility ?? [])]
  const historyPuts: HistoryVisibilityEntry[][] = []
  const roles: FakeRole[] = [
    ...ROLES,
    ...(options.customRoles ? [MIGRATION_SUPPORT] : []),
    ...(options.pendingRole ? [PENDING_ROLE] : []),
  ]
  let overrideRoles = [...(options.overrideRoles ?? [])]
  const overridePuts: string[][] = []
  const rolePosts: Record<string, unknown>[] = []
  const roleWrites: VisibilityApi['roleWrites'] = []
  const withOverride = () => roles.map((role) => ({ ...role, overridesPropertyVisibility: overrideRoles.includes(role.id) }))
  let mapping: { propertyDefId: string | null; accountAttribute: string | null } = options.mapping ?? { propertyDefId: null, accountAttribute: null }
  const mappingPuts: { propertyDefId: string | null; accountAttribute: string | null }[] = []
  const state = entries()
  if (options.connectionScoped) {
    state[1] = { ...state[1]!, visibilityMode: 'connection-scoped', scopingConnectionType: VISIBILITY_IDS.assignment }
  }
  const puts: VisibilityChange[][] = []
  const personMetatypePuts: (string | null)[] = []
  let personMetatype = options.personMetatype ?? null
  const personMetatypeBody = () => ({
    version: versions.personMetatype,
    metatypeId: personMetatype,
    metatypeName: personMetatype === VISIBILITY_IDS.actor ? 'Business Actor' : null,
  })
  // the versions of the resources; a write needs the current one as If-Match (ADR-052)
  const versions: Record<VersionedResource, number> = { visibility: 3, override: 2, mapping: 5, personMetatype: 4, history: 6 }
  let staleOn = options.staleOn
  const ifMatches: { resource: VersionedResource; header: string | null }[] = []
  const json = (body: unknown, status = 200, headers: Record<string, string> = {}) =>
    new Response(JSON.stringify(body), {
      status,
      headers: { 'Content-Type': status < 400 ? 'application/json' : 'application/problem+json', ...headers },
    })
  const etag = (resource: VersionedResource) => ({ ETag: `"${versions[resource]}"` })
  /** 428 without If-Match, 412 for another version than the current one; undefined when the write may proceed. */
  const guard = (resource: VersionedResource, init?: RequestInit): Response | undefined => {
    const header = new Headers(init?.headers).get('If-Match')
    ifMatches.push({ resource, header })
    if (header === null || options.answer428) {
      return json({ type: 'urn:oea:problem:precondition-required', title: 'If-Match required', status: 428 }, 428)
    }
    if (staleOn === resource) {
      staleOn = undefined
      versions[resource] += 1
    }
    if (header !== `"${versions[resource]}"`) {
      return json(
        { type: 'urn:oea:problem:stale-version', title: 'Changed meanwhile', status: 412, currentVersion: versions[resource] },
        412,
      )
    }
    return undefined
  }
  const fetchFn: typeof fetch = async (input, init) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    const method = init?.method ?? 'GET'
    if (url.pathname === '/api/v1/me') {
      return json(options.me ?? ME_SECURITY_ADMIN)
    }
    if (url.pathname === '/api/v1/admin/roles' && method === 'GET') {
      return json(withOverride())
    }
    if (url.pathname === '/api/v1/admin/roles' && method === 'POST') {
      const role = JSON.parse(String(init?.body)) as { id: string; name: string; description: string | null; permissions: string[]; assignableToServiceAccounts: boolean }
      rolePosts.push(role)
      if (roles.some((candidate) => candidate.id === role.id)) {
        return json(problem(409), 409)
      }
      if (role.permissions.includes('metamodel:write') && role.permissions.includes('visibility:configure')) {
        return json(problem(422, ['permissions']), 422)
      }
      const privileged = role.permissions.some((id) => PERMISSIONS.find((permission) => permission.id === id)?.adminClass)
      if (privileged && role.assignableToServiceAccounts) {
        return json(problem(422, ['assignableToServiceAccounts']), 422)
      }
      if (options.approval && privileged) {
        const admin = role.permissions.filter((id) => PERMISSIONS.find((permission) => permission.id === id)?.adminClass)
        roles.push({
          ...role,
          version: 1,
          permissions: role.permissions.filter((id) => !admin.includes(id)),
          pendingPermissions: admin,
          isBuiltin: false,
          privileged,
          overridesPropertyVisibility: false,
        })
        return json(
          {
            id: 'a1000000-0000-4000-8000-000000000003',
            kind: 'role-permission',
            status: 'pending',
            role: { id: role.id, name: role.name, privileged: true },
            permissions: admin,
            requestedBy: { principalType: 'person', id: 7, displayName: 'Max' },
            requestedAt: '2026-12-17T09:00:00Z',
            expiresAt: '2026-12-24T09:00:00Z',
            sodConflict: false,
          },
          202,
        )
      }
      const created = { ...role, version: 1, isBuiltin: false, privileged, overridesPropertyVisibility: false }
      roles.push(created)
      return json(created, 201)
    }
    const roleId = /^\/api\/v1\/admin\/roles\/([^/]+)$/.exec(url.pathname)?.[1]
    if (roleId && (method === 'PUT' || method === 'DELETE')) {
      const body = method === 'PUT' ? (JSON.parse(String(init?.body)) as Pick<FakeRole, 'name' | 'description' | 'permissions' | 'assignableToServiceAccounts'>) : undefined
      roleWrites.push({ method, id: roleId, ifMatch: new Headers(init?.headers).get('If-Match'), ...(body ? { body } : {}) })
      if (options.rejectRole) {
        const { status, type, ...members } = options.rejectRole
        return json({ type: `urn:oea:problem:${type}`, title: 'Rejected', status, ...members }, status)
      }
      const index = roles.findIndex((role) => role.id === roleId)
      const current = roles[index]!
      if (!body) {
        roles.splice(index, 1)
        return new Response(null, { status: 204 })
      }
      const isAdmin = (id: string) => PERMISSIONS.find((permission) => permission.id === id)?.adminClass === true
      const waiting = options.approval ? body.permissions.filter((id) => isAdmin(id) && !current.permissions.includes(id)) : []
      const changed: FakeRole = {
        ...current,
        ...body,
        version: current.version + 1,
        permissions: body.permissions.filter((id) => !waiting.includes(id)),
        pendingPermissions: waiting,
        privileged: body.permissions.some(isAdmin),
      }
      roles[index] = changed
      return waiting.length > 0
        ? json({ id: 'a1000000-0000-4000-8000-000000000004', kind: 'role-permission', status: 'pending', permissions: waiting }, 202)
        : json(changed)
    }
    if (url.pathname === '/api/v1/admin/permissions') {
      return json(PERMISSIONS)
    }
    if (url.pathname === '/api/v1/admin/property-visibility/override-roles' && method === 'GET') {
      return json({ roles: overrideRoles, version: versions.override }, 200, etag('override'))
    }
    if (url.pathname === '/api/v1/admin/property-visibility/override-roles' && method === 'PUT') {
      const { roles: next } = JSON.parse(String(init?.body)) as { roles: string[] }
      const refused = guard('override', init)
      if (refused) return refused
      overridePuts.push(next)
      if (options.rejectOverride) {
        return json(problem(422, ['roles']), 422)
      }
      overrideRoles = [...next].sort()
      versions.override += 1
      return json({ roles: overrideRoles, version: versions.override }, 200, etag('override'))
    }
    if (url.pathname === '/api/v1/metamodel/property-definitions') {
      return json([
        { id: VISIBILITY_IDS.cost, name: 'Investment Cost', dataType: 'integer' },
        { id: VISIBILITY_IDS.accountId, name: 'Account ID', dataType: 'string' },
        { id: VISIBILITY_IDS.classification, name: 'Classification', dataType: 'string' },
      ])
    }
    if (url.pathname === '/api/v1/admin/property-visibility/person-link-mapping' && method === 'GET') {
      return json({ ...mapping, version: versions.mapping, propertyName: mapping.propertyDefId === VISIBILITY_IDS.accountId ? 'Account ID' : null }, 200, etag('mapping'))
    }
    if (url.pathname === '/api/v1/admin/property-visibility/person-link-mapping' && method === 'PUT') {
      const body = JSON.parse(String(init?.body)) as { propertyDefId: string | null; accountAttribute: string | null }
      const refused = guard('mapping', init)
      if (refused) return refused
      mappingPuts.push(body)
      if (options.rejectMapping && body.propertyDefId) {
        return json(problem(422, ['propertyDefId']), 422)
      }
      mapping = body
      versions.mapping += 1
      return json({ ...mapping, version: versions.mapping, propertyName: mapping.propertyDefId === VISIBILITY_IDS.accountId ? 'Account ID' : null }, 200, etag('mapping'))
    }
    if (url.pathname === '/api/v1/metamodel/metatypes') {
      return json([
        { id: VISIBILITY_IDS.application, name: 'Application Component', isConnection: false },
        { id: VISIBILITY_IDS.assignment, name: 'Domain Assignment', isConnection: true },
        { id: VISIBILITY_IDS.actor, name: 'Business Actor', isConnection: false },
      ])
    }
    if (url.pathname === '/api/v1/admin/property-visibility/person-metatype' && method === 'GET') {
      return json(personMetatypeBody(), 200, etag('personMetatype'))
    }
    if (url.pathname === '/api/v1/admin/property-visibility/person-metatype' && method === 'PUT') {
      const { metatypeId } = JSON.parse(String(init?.body)) as { metatypeId: string | null }
      const refused = guard('personMetatype', init)
      if (refused) return refused
      personMetatypePuts.push(metatypeId)
      if (metatypeId === VISIBILITY_IDS.assignment) {
        return json({ type: 'urn:oea:problem:validation-failed', title: 'Invalid', status: 422, invalidFields: ['metatypeId'] }, 422)
      }
      personMetatype = metatypeId
      versions.personMetatype += 1
      return json(personMetatypeBody(), 200, etag('personMetatype'))
    }
    if (url.pathname === '/api/v1/admin/history-visibility' && method === 'GET') {
      return json({ entries: historyVisibility, version: versions.history }, 200, etag('history'))
    }
    if (url.pathname === '/api/v1/admin/history-visibility' && method === 'PUT') {
      const { entries: changes } = JSON.parse(String(init?.body)) as { entries: HistoryVisibilityEntry[] }
      const refused = guard('history', init)
      if (refused) return refused
      historyPuts.push(changes)
      if (options.rejectHistory) {
        return json(problem(422, options.rejectHistory), 422)
      }
      for (const change of changes) {
        historyVisibility = historyVisibility.filter((entry) => !(entry.roleId === change.roleId && entry.metatypeId === change.metatypeId))
        if (change.mode === 'hide') historyVisibility.push(change)
      }
      versions.history += 1
      return json({ entries: historyVisibility, version: versions.history }, 200, etag('history'))
    }
    if (url.pathname === '/api/v1/admin/property-visibility' && method === 'GET') {
      return json(state, 200, etag('visibility'))
    }
    if (url.pathname === '/api/v1/admin/property-visibility' && method === 'PUT') {
      const changes = JSON.parse(String(init?.body)) as VisibilityChange[]
      const refused = guard('visibility', init)
      if (refused) return refused
      puts.push(changes)
      if (options.rejectWith) {
        return json({ type: 'urn:oea:problem:validation-failed', title: 'Invalid', status: 422, invalidFields: options.rejectWith }, 422)
      }
      const changed = changes.map((change) => {
        const index = state.findIndex((entry) => entry.propertyDefId === change.propertyDefId)
        state[index] = { ...state[index]!, ...change }
        return state[index]!
      })
      versions.visibility += 1
      return json(changed, 200, etag('visibility'))
    }
    throw new TypeError(`no route for ${method} ${url.pathname}`)
  }
  return { fetch: fetchFn, puts, state, personMetatypePuts, overridePuts, rolePosts, roleWrites, historyPuts, mappingPuts, ifMatches }
}
