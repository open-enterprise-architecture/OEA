import type { EntityDetails } from '../shared/api/entityDetails'
import { ME_DETAILS_ARCHITECT, SAP, TYPE_SYSTEM, sapDetails } from './entityDetails'
import type { RecordedRequest } from './fetch'

// A stateful fake backend of the properties panel (US-174): the entity "SAP ERP" with the properties Owner (mandatory), Status
// (enumeration), Cost (role-restricted) and a package property, the details with `nameWritable` and `fields`, `patchEntity`, the
// solution reads and writes of the deltas. It follows the rules the specs of the backend state: 412 before the values, `properties[i]`
// for a rejected value, `currentVersion` of a stale version.

export const PROPERTY_OWNER = 'a1000000-0000-4000-8000-0000000000c1'
export const PROPERTY_COST = 'a1000000-0000-4000-8000-0000000000c2'
export const PROPERTY_STATUS = 'a1000000-0000-4000-8000-0000000000c3'
export const PROPERTY_PACKAGE = 'a1000000-0000-4000-8000-0000000000c4'

const definition = (id: string, name: string, dataType: string, extra: Record<string, unknown> = {}) => ({
  id,
  name,
  dataType,
  scope: 'organization',
  sqlColumnName: name.toLowerCase(),
  enumValues: [],
  ...extra,
})

export const MAPPINGS = [
  { id: 'e0000000-0000-4000-8000-000000000001', propertyDefinition: definition(PROPERTY_OWNER, 'Owner', 'string'), necessity: 'mandatory', validFrom: '2026-01-01', sortOrder: 0 },
  {
    id: 'e0000000-0000-4000-8000-000000000003',
    propertyDefinition: definition(PROPERTY_STATUS, 'Status', 'enum', { enumValues: [{ value: 'Draft', sortOrder: 0 }, { value: 'Live', sortOrder: 1 }] }),
    necessity: 'optional',
    validFrom: '2026-01-01',
    sortOrder: 1,
  },
  { id: 'e0000000-0000-4000-8000-000000000002', propertyDefinition: definition(PROPERTY_COST, 'Cost center', 'string'), necessity: 'optional', validFrom: '2026-01-01', sortOrder: 2 },
  { id: 'e0000000-0000-4000-8000-000000000004', propertyDefinition: definition(PROPERTY_PACKAGE, 'Package field', 'string', { scope: 'imported' }), necessity: 'optional', validFrom: '2026-01-01', sortOrder: 3 },
]

export interface PanelBackendOptions {
  recorded?: RecordedRequest[]
  /** the properties the caller may write; default Owner and Status */
  writable?: string[]
  /** the properties the caller may not read (listed as `readable: false`, the value redacted) */
  unreadable?: string[]
  nameWritable?: boolean
  /** values of the properties Owner and Status at the start */
  values?: Record<string, string>
}

export interface PanelBackend {
  fetchFn: typeof fetch
  state: { name: string; description: string; version: number; values: Record<string, string>; deleted: boolean }
  options: PanelBackendOptions
  /** another person saves: the version grows, the values change */
  otherSaves(change: { name?: string; description?: string; values?: Record<string, string> }): void
  /** the next requests of `patchEntity` are answered with this problem, once */
  rejectNext(status: number, body: Record<string, unknown>): void
  /** the next `patchEntity` finds the version stale though the panel sent the current one: another person saved at that moment */
  staleOnce: (change: { name?: string; description?: string; values?: Record<string, string> }) => void
  patches: { id: number; version: string | null; body: Record<string, unknown> }[]
  /** the last details answered */
  reads: () => number
}

/** The backend with SAP ERP as the architect sees it. */
export function panelBackend(options: PanelBackendOptions = {}): PanelBackend {
  const writable = options.writable ?? [PROPERTY_OWNER, PROPERTY_STATUS]
  const unreadable = options.unreadable ?? [PROPERTY_COST]
  const state = { name: 'SAP ERP', description: 'The enterprise resource planning system', version: 4, values: { [PROPERTY_OWNER]: 'Finance', [PROPERTY_STATUS]: 'Draft', ...options.values } as Record<string, string>, deleted: false }
  const patches: PanelBackend['patches'] = []
  let rejection: { status: number; body: Record<string, unknown> } | undefined
  let stale: { name?: string; description?: string; values?: Record<string, string> } | undefined
  let reads = 0
  const respond = (status: number, body: unknown, headers: Record<string, string> = {}) =>
    new Response(JSON.stringify(body), { status, headers: { 'Content-Type': status >= 400 ? 'application/problem+json' : 'application/json', ...headers } })
  const problem = (status: number, extra: Record<string, unknown> = {}) => respond(status, { type: 'urn:oea:problem:validation-failed', title: 'x', status, ...extra })

  function details(): EntityDetails {
    const base = sapDetails()
    const properties = MAPPINGS.flatMap((mapping): EntityDetails['properties'] => {
      const id = mapping.propertyDefinition.id
      if (unreadable.includes(id)) return [{ propertyDefId: id, propertyName: mapping.propertyDefinition.name, dataType: mapping.propertyDefinition.dataType as 'string', redacted: true }]
      const value = state.values[id]
      return value === undefined ? [] : [{ propertyDefId: id, propertyName: mapping.propertyDefinition.name, dataType: mapping.propertyDefinition.dataType as 'string', redacted: false, [id === PROPERTY_STATUS ? 'valueEnum' : 'valueText']: value }]
    })
    const editable = !state.deleted
    return {
      ...base,
      name: state.name,
      description: state.description,
      version: state.version,
      properties,
      missingMandatory: state.values[PROPERTY_OWNER] ? [] : ['Owner'],
      nameWritable: editable && (options.nameWritable ?? true),
      fields: MAPPINGS.map((mapping) => ({
        propertyDefId: mapping.propertyDefinition.id,
        readable: !unreadable.includes(mapping.propertyDefinition.id),
        writable: editable && writable.includes(mapping.propertyDefinition.id) && !unreadable.includes(mapping.propertyDefinition.id),
      })),
      deleted: state.deleted,
      deletedAt: state.deleted ? '2026-12-01T10:00:00Z' : null,
    }
  }

  function apply(change: { name?: string; description?: string; values?: Record<string, string> }) {
    if (change.name !== undefined) state.name = change.name
    if (change.description !== undefined) state.description = change.description
    for (const [id, value] of Object.entries(change.values ?? {})) {
      if (value === '') delete state.values[id]
      else state.values[id] = value
    }
    state.version += 1
  }

  const fetchFn = (async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    const path = url.pathname
    options.recorded?.push({ path: path + url.search, init })
    const method = init?.method ?? 'GET'
    if (path === '/api/v1/me') return respond(200, ME_DETAILS_ARCHITECT)
    if (method === 'GET' && path === `/api/v1/entities/${SAP}/details`) {
      reads += 1
      return respond(200, details())
    }
    if (method === 'GET' && path === `/api/v1/metamodel/metatypes/${TYPE_SYSTEM.id}`) {
      return respond(200, { ...TYPE_SYSTEM, version: 1, isConnection: false, sortOrder: 0, scope: 'imported', propertyMappings: MAPPINGS, connectionConstraints: [] })
    }
    if (method === 'PATCH' && path === `/api/v1/entities/${SAP}`) {
      const headers = new Headers(init?.headers)
      const version = headers.get('If-Match')
      const body = JSON.parse(String(init?.body ?? '{}')) as { name?: string; description?: string; properties?: { propertyDefId: string; value: string }[] }
      patches.push({ id: SAP, version, body })
      if (rejection) {
        const next = rejection
        rejection = undefined
        return problem(next.status, next.body)
      }
      if (stale) {
        apply(stale)
        stale = undefined
      }
      if (version !== `"${state.version}"`) return problem(412, { type: 'urn:oea:problem:stale-version', currentVersion: state.version })
      if (state.deleted) return problem(404)
      const errors: { field: string; message: string; code: string }[] = []
      body.properties?.forEach((entry, index) => {
        if (entry.propertyDefId === PROPERTY_OWNER && entry.value === '') errors.push({ field: `properties[${index}]`, message: 'Owner is required', code: 'MANDATORY_MISSING' })
        if (entry.propertyDefId === PROPERTY_STATUS && entry.value !== '' && !['Draft', 'Live'].includes(entry.value)) errors.push({ field: `properties[${index}]`, message: 'Not one of the values', code: 'INVALID_VALUE' })
      })
      if (body.name !== undefined && (body.name.trim().length === 0 || body.name.length > 255)) errors.push({ field: 'name', message: 'The name has 1 to 255 characters', code: 'INVALID_VALUE' })
      if (errors.length > 0) return problem(422, { errors })
      const values: Record<string, string> = {}
      for (const entry of body.properties ?? []) values[entry.propertyDefId] = entry.value
      const changed = (body.name !== undefined && body.name !== state.name) || (body.description !== undefined && body.description !== state.description) || Object.entries(values).some(([id, value]) => (state.values[id] ?? '') !== value)
      if (changed) apply({ name: body.name, description: body.description, values })
      return respond(200, { id: SAP, version: state.version, changed, warnings: [] }, { ETag: `"${state.version}"` })
    }
    return problem(404)
  }) as typeof fetch

  return {
    fetchFn,
    state,
    options,
    otherSaves: apply,
    rejectNext(status, body) {
      rejection = { status, body }
    },
    staleOnce(change) {
      stale = change
    },
    patches,
    reads: () => reads,
  }
}
