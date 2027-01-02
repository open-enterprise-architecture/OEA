import type {
  EntityConnection,
  EntityConnectionCount,
  EntityDetails,
  EntityDiagramUsage,
  SolutionEntityDetails,
} from '../shared/api/entityDetails'
import type { LineageEdge, LineageNode, LineageResult } from '../features/lineage/api/lineage'
import type { RecordedRequest } from './fetch'

/** Test and story data and a fake backend for the details modal (SCR-012), the lineage page (SCR-023) and the entity search (us-066-lineage-view). */
function me(displayName: string, id: number, permissions: string[]) {
  return {
    principal: { principalType: 'person', id, displayName },
    mfaSatisfied: true,
    spellChecking: { enabled: true, styleHints: true, language: null },
    roles: [],
    permissions: permissions.map((permission) => ({ permission, grantedBy: [] })),
    csrfToken: 'csrf-details',
  }
}

export const ME_DETAILS_READER = me('Franz', 10, ['portal:read', 'entity:read'])
export const ME_DETAILS_ARCHITECT = me('Lukas', 11, ['portal:read', 'entity:read', 'entity:write', 'entity:delete', 'entity:restore', 'metamodel:write'])

export const TYPE_SYSTEM = { id: 'c1000000-0000-4000-8000-0000000000a1', name: 'Application Component', abbreviation: 'AC' }
export const TYPE_DATA_OBJECT = { id: 'c1000000-0000-4000-8000-0000000000a2', name: 'Data Object', abbreviation: 'DO' }
export const TYPE_FLOW = { id: 'c1000000-0000-4000-8000-0000000000b1', name: 'Data Flow', abbreviation: 'DF' }
export const TYPE_COMPOSITION = { id: 'c1000000-0000-4000-8000-0000000000b2', name: 'Composition', abbreviation: 'CO' }
export const TYPE_CARRIES = { id: 'c1000000-0000-4000-8000-0000000000b3', name: 'Carries Data', abbreviation: 'CD' }

export const SAP = 101
export const BILLING = 102
export const CRM = 103
export const DWH = 104
export const SAP_TO_DWH = 201

const PROPERTY_OWNER = 'a1000000-0000-4000-8000-0000000000c1'
const PROPERTY_COST = 'a1000000-0000-4000-8000-0000000000c2'

/** The details of "SAP ERP": three outgoing data flows, one incoming composition, two diagrams. */
export function sapDetails(overrides: Partial<EntityDetails> = {}): EntityDetails {
  return {
    id: SAP,
    name: 'SAP ERP',
    description: 'The enterprise resource planning system',
    metatype: TYPE_SYSTEM,
    connection: false,
    version: 4,
    changedAt: '2026-11-27T09:30:00Z',
    properties: [
      { propertyDefId: PROPERTY_OWNER, propertyName: 'Owner', dataType: 'string', redacted: false, valueText: 'Finance' },
      { propertyDefId: PROPERTY_COST, propertyName: 'Cost center', dataType: 'string', redacted: true },
    ],
    missingMandatory: [],
    missingConnections: [],
    // nothing may be changed unless a test or story says so (US-174)
    nameWritable: false,
    fields: [],
    deleted: false,
    deletedAt: null,
    source: null,
    target: null,
    connectionCounts: [
      { metatype: TYPE_COMPOSITION, direction: 'incoming', count: 1 },
      { metatype: TYPE_FLOW, direction: 'outgoing', count: 3 },
    ],
    diagramCount: 2,
    sourcePackage: null,
    prohibitedProducts: [],
    prohibitedProductCount: 0,
    trmDeviation: null,
    withoutAbbReference: false,
    withoutComposition: false,
    ...overrides,
  }
}

/** The data flow "SAP ERP → DWH" with its ends. */
export function flowDetails(): EntityDetails {
  return sapDetails({
    id: SAP_TO_DWH,
    name: 'SAP ERP → DWH',
    metatype: TYPE_FLOW,
    connection: true,
    version: 2,
    properties: [],
    source: { id: SAP, name: 'SAP ERP', metatype: TYPE_SYSTEM },
    target: { id: DWH, name: 'DWH', metatype: TYPE_SYSTEM },
    connectionCounts: [{ metatype: TYPE_CARRIES, direction: 'outgoing', count: 1 }],
    diagramCount: 1,
  })
}

export function connection(id: number, otherId: number, otherName: string, overrides: Partial<EntityConnection> = {}): EntityConnection {
  return {
    id,
    name: `SAP ERP → ${otherName}`,
    version: 1,
    metatype: TYPE_FLOW,
    lifecycle: 'active',
    otherEnd: { id: otherId, name: otherName, metatype: TYPE_SYSTEM, connection: false, lifecycle: 'active' },
    ...overrides,
  }
}

export function usage(name: string, count: number, id = `d1000000-0000-4000-8000-00000000000${count}`): EntityDiagramUsage {
  return { diagramId: id, name, viewpoint: { id: 'b1000000-0000-4000-8000-000000000001', name: 'Landscape', notation: 'generic' }, count, updatedAt: '2026-11-27T10:00:00Z' }
}

/** The details of an entity in the state of a solution. */
export function solutionDetails(overrides: Partial<SolutionEntityDetails> = {}): SolutionEntityDetails {
  const base = sapDetails()
  return {
    id: base.id,
    name: 'ERP-Core 2',
    description: base.description,
    metatype: base.metatype,
    connection: false,
    version: base.version,
    properties: base.properties,
    missingMandatory: [],
    source: null,
    target: null,
    connectionCounts: base.connectionCounts,
    diagramCount: base.diagramCount,
    solution: { id: 's1000000-0000-4000-8000-000000000001', name: 'CRM Replacement', completed: false },
    lifecycle: 'modified',
    changedBy: null,
    deltaId: null,
    nameWritable: false,
    fields: [],
    ownDelta: null,
    ...overrides,
  }
}

export const SOLUTION_ID = 's1000000-0000-4000-8000-000000000001'

/** The chain SAP ERP → DWH → BI Tool, each flow carrying "Customer Master". */
export function lineageChain(overrides: Partial<LineageResult> = {}): LineageResult {
  const node = (id: number, name: string, roles: LineageNode['roles'], depth: number): LineageNode => ({ id, name, metatypeId: TYPE_SYSTEM.id, roles, depth, impact: false })
  const flow = (id: number, source: number, target: number): LineageEdge => ({
    id,
    kind: 'data-flow',
    metatypeId: TYPE_FLOW.id,
    sourceId: source,
    targetId: target,
    carriedBy: [{ connectionId: id + 1000, dataObjectId: 500, dataObjectName: 'Customer Master' }],
    carriedByTruncated: false,
    transformationRestricted: false,
  })
  return {
    start: { id: 500, name: 'Customer Master', metatypeId: TYPE_DATA_OBJECT.id },
    direction: 'downstream',
    cycleDetected: false,
    truncated: false,
    nodes: [node(SAP, 'SAP ERP', ['origin'], 0), node(DWH, 'DWH', ['intermediate'], 1), node(105, 'BI Tool', ['sink'], 2)],
    edges: [flow(301, SAP, DWH), flow(302, DWH, 105)],
    paths: [[SAP, DWH, 105]],
    ...overrides,
  }
}

export interface EntityViewApiOptions {
  recorded?: RecordedRequest[]
  details?: Record<number, EntityDetails>
  /** the connections by `<entity>|<metatype>|<direction>` */
  connections?: Record<string, EntityConnection[]>
  usages?: Record<number, EntityDiagramUsage[]>
  /** the details in a solution by `e<entity>` or `d<delta>` */
  solutionDetails?: Record<string, SolutionEntityDetails>
  lineage?: LineageResult
  /** the answer of the lineage query instead of a result */
  lineageRejection?: { status: number; invalidFields?: string[]; errors?: { field: string; code: string; message: string }[] }
  search?: { id: number; name: string; metatype: { id: string; name: string; abbreviation: string } }[]
  pageSize?: number
  /** the number of element metatypes the filter offers besides the three of the stories */
  extraMetatypes?: number
  me?: unknown
}

/** A fake backend of the reads of this change: details, connections, usages, solution details, lineage and the entity search. */
export function entityViewApi(options: EntityViewApiOptions = {}): typeof fetch {
  const respond = (status: number, body: unknown) =>
    new Response(JSON.stringify(body), { status, headers: { 'Content-Type': status >= 400 ? 'application/problem+json' : 'application/json' } })
  const problem = (status: number, extra: Record<string, unknown> = {}) => respond(status, { type: 'urn:oea:problem:validation-failed', title: 'x', status, ...extra })
  return (async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    const path = url.pathname
    options.recorded?.push({ path: path + url.search, init })
    if (path === '/api/v1/me') return respond(200, options.me ?? ME_DETAILS_READER)
    const details = /^\/api\/v1\/entities\/(\d+)\/details$/.exec(path)
    if (details) {
      const found = options.details?.[Number(details[1])]
      return found ? respond(200, found) : problem(404)
    }
    const connections = /^\/api\/v1\/entities\/(\d+)\/connections$/.exec(path)
    if (connections) {
      const all = options.connections?.[`${connections[1]}|${url.searchParams.get('metatypeId')}|${url.searchParams.get('direction')}`] ?? []
      const size = options.pageSize ?? Number(url.searchParams.get('pageSize') ?? 50)
      const index = Number(url.searchParams.get('page') ?? 0)
      return respond(200, {
        items: all.slice(index * size, (index + 1) * size),
        page: { page: index, pageSize: size, totalElements: all.length, totalPages: Math.ceil(all.length / size) },
        nextCursor: (index + 1) * size < all.length ? `cursor-${index + 1}` : null,
      })
    }
    const usages = /^\/api\/v1\/entities\/(\d+)\/diagram-usages$/.exec(path)
    if (usages) {
      const all = options.usages?.[Number(usages[1])] ?? []
      const size = options.pageSize ?? Number(url.searchParams.get('pageSize') ?? 50)
      const index = Number(url.searchParams.get('page') ?? 0)
      return respond(200, {
        items: all.slice(index * size, (index + 1) * size),
        page: { page: index, pageSize: size, totalElements: all.length, totalPages: Math.ceil(all.length / size) },
        nextCursor: (index + 1) * size < all.length ? `cursor-${index + 1}` : null,
      })
    }
    const inSolution = /^\/api\/v1\/solutions\/([^/]+)\/entity-details$/.exec(path)
    if (inSolution) {
      const key = url.searchParams.get('deltaId') ? `d${url.searchParams.get('deltaId')}` : `e${url.searchParams.get('entityId')}`
      const found = options.solutionDetails?.[key]
      return found ? respond(200, found) : problem(404)
    }
    if (path === '/api/v1/views/lineage/query') {
      if (options.lineageRejection) return problem(options.lineageRejection.status, options.lineageRejection)
      return respond(200, options.lineage ?? lineageChain())
    }
    if (path === '/api/v1/views/entities') {
      const q = (url.searchParams.get('q') ?? '').toLowerCase()
      const items = (options.search ?? []).filter((entry) => entry.name.toLowerCase().includes(q))
      return respond(200, { items: items.map((entry) => ({ ...entry, childCount: 0, parentEntityId: null })), page: { page: 0, pageSize: 20, totalElements: items.length, totalPages: 1 } })
    }
    if (path === '/api/v1/metamodel/metatypes') {
      const extra = Array.from({ length: options.extraMetatypes ?? 0 }, (_, index) => ({ id: `c1000000-0000-4000-8000-${String(index + 1).padStart(12, '0')}`, name: `Type ${index + 1}`, abbreviation: `T${index + 1}` }))
      return respond(200, [TYPE_SYSTEM, TYPE_DATA_OBJECT, TYPE_FLOW, ...extra].map((type) => ({ ...type, version: 1, isConnection: type === TYPE_FLOW, propertyMappings: [] })))
    }
    if (path === '/api/v1/metamodel/lineage-model') {
      const part = (type: { id: string; name: string } | null) => ({ metatypeId: type?.id ?? null, metatypeName: type?.name ?? null })
      return respond(200, { dataObject: part(TYPE_DATA_OBJECT), dataFlow: part(TYPE_FLOW), carriesData: part(TYPE_CARRIES), dataInput: part(null), dataOutput: part(null), version: 1 })
    }
    return problem(404)
  }) as typeof fetch
}

export type { EntityConnectionCount }
