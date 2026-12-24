import type {
  DeltaConflict,
  Solution,
  SolutionDelta,
  SolutionDeltaChange,
  SolutionDeltaConflict,
  SolutionDeltaValue,
  SolutionDiffEntry,
  SolutionDiffField,
  SolutionLandscapeEntity,
  SolutionLandscapeEntry,
  SolutionOpenIssue,
} from '../features/solution/api/solutions'
import { renderingApi } from './rendering'
import type { DocumentationConflictRef, SolutionDocumentSummary } from '../features/documentation/api/solutionDocumentation'

// A fake backend for SCR-060 and SCR-061 (us-038-create-solution, us-039-solution-baseline,
// us-040-entity-deltas): the solutions, creating one with the server-side name rule of REQ-038,
// reading one, its baseline with search, metatype filter, paging and cursors, and its deltas with
// the rules of a new entity, one delta per entity and the lock of a completed solution; the delta
// list and the diff paged by cursor with the counts per type (us-043-diff-view); the conflicts
// with other active solutions per entity, and the parallel changes in the baseline for the
// metatypes that show them (us-044-conflict-warning).

function me(displayName: string, permissions: string[]) {
  return {
    principal: { principalType: 'person', id: 12, displayName },
    mfaSatisfied: true,
    spellChecking: { enabled: true, styleHints: true, language: null },
    roles: [],
    permissions: permissions.map((permission) => ({ permission, grantedBy: [] })),
    csrfToken: 'csrf-solutions',
  }
}

export const ME_SOLUTION_ARCHITECT = me('Michael', ['portal:read', 'entity:read', 'solution:write', 'solution-metamodel:write'])
/** The architect who also manages the navigation tree (US-097). */
export const ME_SOLUTION_MANAGER = me('Michael', ['portal:read', 'entity:read', 'solution:write', 'solution-metamodel:write', 'viewpoint:manage'])
export const ME_SOLUTION_VIEWER = me('Anna', ['portal:read', 'entity:read'])
export const ME_CATALOG_WRITER = me('Ines', ['portal:read', 'entity:read', 'entity:write'])
export const ME_PORTAL_READER = me('Clara', ['portal:read'])

function solution(id: string, name: string, status: Solution['status'], ownerName: string, createdAt: string, description: string | null): Solution {
  return {
    id,
    name,
    status,
    ownerId: 12,
    ownerName,
    createdAt,
    description,
    fromPlateauId: null,
    toPlateauId: null,
    createdBy: { principalType: 'person', id: 12, displayName: ownerName },
    openIssueCount: 0,
  }
}

/** A field conflict of a go-live: Users of ERP-Core, changed in the repository after the capture (US-152 AC2). */
export function goLiveConflict(deltaId: string, overrides: Partial<DeltaConflict> = {}): DeltaConflict {
  return {
    kind: 'field',
    deltaId,
    deltaVersion: 1,
    entityId: 1,
    entityName: 'ERP-Core',
    field: 'fd000000-0000-4000-8000-000000000002',
    label: 'Users',
    dataType: 'integer',
    before: '10',
    current: '15',
    after: '20',
    redacted: false,
    ...overrides,
  }
}

/** An open issue of a go-live (US-152 AC4, US-153): open unless overridden. */
export function openIssue(overrides: Partial<SolutionOpenIssue> = {}): SolutionOpenIssue {
  return {
    id: '0e000000-0000-4000-8000-000000000001',
    entityId: 7,
    entityName: 'Salesforce',
    field: 'fd000000-0000-4000-8000-000000000009',
    label: 'Contact',
    dataType: 'string',
    kind: 'mandatory-missing',
    createdAt: '2026-11-16T10:00:00Z',
    status: 'open',
    resolution: null,
    resolvedAt: null,
    resolvedBy: null,
    currentValue: null,
    keptValue: null,
    removable: false,
    redacted: false,
    ...overrides,
  }
}

/** The open issues of a go-live: a missing contact, and 250 users where at most 100 are accepted. */
export const OPEN_ISSUES: SolutionOpenIssue[] = [
  openIssue(),
  openIssue({
    id: '0e000000-0000-4000-8000-000000000002',
    entityId: 1,
    entityName: 'ERP-Core',
    field: 'fd000000-0000-4000-8000-000000000002',
    label: 'Users',
    dataType: 'integer',
    kind: 'invalid-value',
    currentValue: '250',
    removable: true,
  }),
]

export const SOLUTIONS: Solution[] = [
  solution(
    '5d000000-0000-4000-8000-000000000001',
    'CRM Replacement',
    'draft',
    'Michael',
    '2026-11-10T09:30:00Z',
    'Replace the legacy CRM by a cloud CRM.\nScope: sales and service, not marketing.',
  ),
  solution(
    '5d000000-0000-4000-8000-000000000002',
    'ERP Extension Logistics',
    'draft',
    'Michael',
    '2026-11-12T08:15:00Z',
    'Goal: warehouse logistics in the ERP.\nScope: inbound and outbound for DACH; transport planning stays external.\nRationale: three manual interfaces are retired.',
  ),
  solution('5d000000-0000-4000-8000-000000000003', 'Integration Platform', 'proposed', 'Kurt', '2026-11-03T14:00:00Z', null),
]

/** Another active solution that changes the same entity (US-044). */
export function conflict(name: string, ownerName: string, deltaType: SolutionDeltaConflict['deltaType'] = 'modified', status: SolutionDeltaConflict['status'] = 'draft', id = '5d000000-0000-4000-8000-000000000003'): SolutionDeltaConflict {
  return { solutionId: id, solutionName: name, status, ownerId: 31, ownerName, deltaType }
}

export const CONFLICT_MARIA = conflict('Solution A', 'Maria', 'retiring', 'draft', '5d000000-0000-4000-8000-0000000000a1')
export const CONFLICT_KURT = conflict('Integration Platform', 'Kurt', 'modified', 'proposed')

export const APPLICATION = '6a000000-0000-4000-8000-000000000001'
export const COMPONENT = '6a000000-0000-4000-8000-000000000002'
export const DATA_FLOW = '6a000000-0000-4000-8000-000000000003'

export const METATYPES = [
  { id: APPLICATION, name: 'Application', isConnection: false },
  { id: COMPONENT, name: 'Technology Component', isConnection: false },
  { id: DATA_FLOW, name: 'Data Flow', isConnection: true },
]

function entry(id: number, name: string, metatypeId: string, version = 1): SolutionLandscapeEntry {
  const metatypeName = METATYPES.find((candidate) => candidate.id === metatypeId)!.name
  return { id, name, metatypeId, metatypeName, version, parallelChanges: [], lifecycle: 'active', changedBy: null, deltaId: null }
}

export const LANDSCAPE: SolutionLandscapeEntry[] = [
  entry(101, 'CRM-Legacy', APPLICATION, 3),
  entry(102, 'ERP-Core', APPLICATION, 4),
  entry(103, 'Warehouse Management', APPLICATION),
  entry(104, 'Customer Portal', APPLICATION, 2),
  entry(105, 'PostgreSQL Cluster', COMPONENT),
  entry(106, 'Message Broker', COMPONENT, 2),
  entry(107, 'Data Warehouse', APPLICATION),
]

/** A landscape of `count` applications, for paging. */
export function manyApplications(count: number): SolutionLandscapeEntry[] {
  return Array.from({ length: count }, (_, index) => entry(1000 + index, `Application ${String(index + 1).padStart(3, '0')}`, APPLICATION))
}

export const OWNER = '7b000000-0000-4000-8000-000000000001'
export const USERS = '7b000000-0000-4000-8000-000000000002'
export const TIER = '7b000000-0000-4000-8000-000000000003'
export const HOSTED_ON = '7b000000-0000-4000-8000-000000000004'
export const LIVE = '7b000000-0000-4000-8000-000000000005'
export const COST = '7b000000-0000-4000-8000-000000000006'

function mapping(id: string, name: string, dataType: string, necessity: string, sortOrder: number, extra: Record<string, unknown> = {}) {
  return {
    id: `8c${id.slice(2)}`,
    necessity,
    validFrom: '2026-01-01',
    sortOrder,
    state: 'active',
    propertyDefinition: { id, name, label: name, dataType, enumValues: [], refMetatype: null, ...extra },
  }
}

/** The active mappings of the application metatype, one per data type the dialog offers. */
export const APPLICATION_MAPPINGS = [
  mapping(OWNER, 'Owner', 'string', 'mandatory', 1),
  mapping(USERS, 'Users', 'integer', 'optional', 2),
  mapping(TIER, 'Tier', 'enum', 'optional', 3, {
    enumValues: [
      { id: '9d000000-0000-4000-8000-000000000001', value: 'gold', sortOrder: 1 },
      { id: '9d000000-0000-4000-8000-000000000002', value: 'silver', sortOrder: 2 },
    ],
  }),
  mapping(HOSTED_ON, 'Hosted on', 'reference', 'optional', 4, { refMetatype: { id: COMPONENT, name: 'Technology Component' } }),
  mapping(LIVE, 'Live', 'boolean', 'optional', 5),
  mapping(COST, 'Cost', 'integer', 'optional', 6),
]

/** The free-text property "Notes", offered on the application with the option `textProperty` of `solutionApi`. */
export const NOTES = '7b000000-0000-4000-8000-000000000007'
const NOTES_MAPPING = mapping(NOTES, 'Notes', 'text', 'optional', 7)

/** The person of the fixtures that capture and edit deltas. */
export const EDITOR = { id: 3, name: 'Kurt Keller' }
/** The person who edits through the fake: the one who saves in the specs. */
export const ME_EDITOR = { id: 7, name: 'Michael Moser' }

function newDelta(id: string, name: string, metatypeId: string, description: string | null = null): SolutionDelta {
  const metatypeName = METATYPES.find((candidate) => candidate.id === metatypeId)!.name
  return {
    id,
    deltaType: 'new',
    entityId: null,
    name,
    metatypeId,
    metatypeName,
    description,
    properties: [],
    changes: [],
    conflicts: [],
    createdAt: '2026-11-12T10:00:00Z',
    updatedAt: null,
    entityDeleted: false,
    documentsInOtherSolutions: 0,
    lastEditedBy: EDITOR,
    createdBy: EDITOR,
    fieldEditors: [{ field: 'name', propertyDefId: null, lastEditedBy: EDITOR }],
    version: 1,
  }
}

function retiringDelta(id: string, entity: SolutionLandscapeEntry): SolutionDelta {
  return {
    id,
    deltaType: 'retiring',
    entityId: entity.id,
    name: entity.name,
    metatypeId: entity.metatypeId,
    metatypeName: entity.metatypeName,
    description: null,
    properties: [],
    changes: [],
    conflicts: [],
    createdAt: '2026-11-12T10:00:00Z',
    updatedAt: null,
    entityDeleted: false,
    documentsInOtherSolutions: 0,
    lastEditedBy: EDITOR,
    createdBy: EDITOR,
    fieldEditors: [],
    version: 1,
  }
}

const DATA_TYPES: Record<string, string> = Object.fromEntries(
  APPLICATION_MAPPINGS.map((entry) => [entry.propertyDefinition.id, entry.propertyDefinition.dataType]),
)
const PROPERTY_NAMES: Record<string, string> = Object.fromEntries(
  APPLICATION_MAPPINGS.map((entry) => [entry.propertyDefinition.id, entry.propertyDefinition.name]),
)

/** A value as the contract carries it, from its text by the data type of the property. */
function typed(propertyDefId: string, text: string): SolutionDeltaValue {
  switch (DATA_TYPES[propertyDefId]) {
    case 'integer':
      return { valueInt: Number(text) }
    case 'boolean':
      return { valueBool: text === 'true' }
    case 'enum':
      return { valueEnum: text }
    default:
      return { valueText: text }
  }
}

/** The value of a property of a delta `new` as the contract carries it. */
export function proposedValue(propertyDefId: string, text: string): SolutionDelta['properties'][number] {
  return {
    propertyDefId,
    propertyName: PROPERTY_NAMES[propertyDefId] ?? propertyDefId,
    dataType: (DATA_TYPES[propertyDefId] ?? 'string') as SolutionDelta['properties'][number]['dataType'],
    redacted: false,
    ...typed(propertyDefId, text),
  } as SolutionDelta['properties'][number]
}

function propertyChange(propertyDefId: string, before: string | undefined, after: string | undefined): SolutionDeltaChange {
  return {
    field: 'property',
    propertyDefId,
    propertyName: PROPERTY_NAMES[propertyDefId] ?? propertyDefId,
    dataType: (DATA_TYPES[propertyDefId] ?? 'string') as SolutionDeltaChange['dataType'],
    redacted: false,
    lastEditedBy: EDITOR,
    before: before !== undefined ? typed(propertyDefId, before) : null,
    after: after !== undefined && after !== '' ? typed(propertyDefId, after) : null,
  }
}

/** The current values of the entities of the landscape, as text by property, with a description. */
export const ENTRY_VALUES: Record<number, { description: string; values: Record<string, string> }> = {
  102: { description: 'Core ERP for finance and logistics', values: { [OWNER]: 'IT', [USERS]: '250', [TIER]: 'silver', [COST]: '900' } },
  103: { description: 'Warehouse management, on premises', values: { [OWNER]: 'Logistics', [USERS]: '40' } },
}

function modifiedDelta(id: string, entity: SolutionLandscapeEntry, changes: SolutionDeltaChange[]): SolutionDelta {
  return { ...retiringDelta(id, entity), deltaType: 'modified', changes }
}

/** The entry of the baseline as getSolutionLandscapeEntity returns it; Cost is hidden. */
export function landscapeEntity(entry: SolutionLandscapeEntry): SolutionLandscapeEntity {
  const stored = (entry.id !== null ? ENTRY_VALUES[entry.id] : undefined) ?? { description: '', values: { [OWNER]: 'IT' } }
  return {
    ...entry,
    description: stored.description,
    properties: Object.entries(stored.values).map(
      ([propertyDefId, text]) =>
        ({
          propertyDefId,
          propertyName: PROPERTY_NAMES[propertyDefId] ?? propertyDefId,
          dataType: DATA_TYPES[propertyDefId] ?? 'string',
          redacted: propertyDefId === COST,
          ...(propertyDefId === COST ? {} : typed(propertyDefId, text)),
        }) as SolutionLandscapeEntity['properties'][number],
    ),
  }
}

/** The deltas of "ERP Extension Logistics" in the screen: two new entities, one retiring. */
export const DELTAS: SolutionDelta[] = [
  newDelta('ae000000-0000-4000-8000-000000000001', 'Warehouse Cloud', APPLICATION, 'Cloud WMS for DACH'),
  newDelta('ae000000-0000-4000-8000-000000000002', 'Scanner Gateway', COMPONENT),
  retiringDelta('ae000000-0000-4000-8000-000000000003', LANDSCAPE[2]!),
]

/** A delta modified of ERP-Core: Users from 250 to 400, Tier from silver to gold. */
export const MODIFIED_ERP = modifiedDelta('ae000000-0000-4000-8000-000000000004', LANDSCAPE[1]!, [
  propertyChange(USERS, '250', '400'),
  propertyChange(TIER, 'silver', 'gold'),
])

/** The deltas of the screen with a modification. */
export const DELTAS_WITH_MODIFIED: SolutionDelta[] = [...DELTAS, MODIFIED_ERP]

/**
 * A delta modified of Warehouse Management whose recorded before value of Users (25) no longer
 * matches the catalog (40): the diff marks the drift.
 */
export const MODIFIED_WAREHOUSE_DRIFT = modifiedDelta('ae000000-0000-4000-8000-000000000005', LANDSCAPE[2]!, [
  { field: 'name', propertyDefId: null, propertyName: null, dataType: null, redacted: false, lastEditedBy: EDITOR, before: { valueText: 'Warehouse Management' }, after: { valueText: 'Warehouse Management 2' } },
  propertyChange(USERS, '25', '120'),
])

/** The deltas of the comparison screen: two new, two modified (one with drift), one retiring. */
export const DIFF_DELTAS: SolutionDelta[] = [
  { ...newDelta('ae000000-0000-4000-8000-000000000001', 'Warehouse Cloud', APPLICATION, 'Cloud WMS for DACH'), properties: [
    { propertyDefId: OWNER, propertyName: 'Owner', dataType: 'string', redacted: false, valueText: 'Logistics' },
    { propertyDefId: USERS, propertyName: 'Users', dataType: 'integer', redacted: false, valueInt: 120 },
  ] as SolutionDelta['properties'] },
  newDelta('ae000000-0000-4000-8000-000000000002', 'Scanner Gateway', COMPONENT),
  MODIFIED_ERP,
  MODIFIED_WAREHOUSE_DRIFT,
  retiringDelta('ae000000-0000-4000-8000-000000000003', LANDSCAPE[0]!),
]

/** `count` new deltas, for paging. */
export function manyDeltas(count: number): SolutionDelta[] {
  return Array.from({ length: count }, (_, index) =>
    newDelta(`ae100000-0000-4000-8000-${String(index).padStart(12, '0')}`, `Delta ${String(index + 1).padStart(3, '0')}`, COMPONENT),
  )
}

function value(found: { valueText?: string | null; valueInt?: number | null; valueBool?: boolean | null; valueDate?: string | null; valueEnum?: string | null; valueRef?: unknown }): SolutionDeltaValue {
  return {
    valueText: found.valueText ?? null,
    valueInt: found.valueInt ?? null,
    valueBool: found.valueBool ?? null,
    valueDate: found.valueDate ?? null,
    valueEnum: found.valueEnum ?? null,
    valueRef: (found.valueRef as SolutionDeltaValue['valueRef']) ?? null,
  }
}

function same(a: SolutionDeltaValue | null, b: SolutionDeltaValue | null): boolean {
  return JSON.stringify(a ? value(a) : null) === JSON.stringify(b ? value(b) : null)
}

function systemField(field: 'name' | 'description', current: SolutionDeltaValue | null, target: SolutionDeltaValue | null, changed: boolean, catalogChanged = false): SolutionDiffField {
  return { field, propertyDefId: null, propertyName: null, dataType: null, redacted: false, current, target, changed, catalogChanged }
}

/** The diff entry of a delta against the landscape, as getSolutionDiff computes it (design D2). */
export function diffEntry(delta: SolutionDelta, landscape: SolutionLandscapeEntry[]): SolutionDiffEntry {
  const entity = delta.entityId !== null ? landscape.find((candidate) => candidate.id === delta.entityId) : undefined
  const base = { deltaId: delta.id, deltaType: delta.deltaType, entityId: delta.entityId, metatypeId: delta.metatypeId, metatypeName: delta.metatypeName, name: delta.name, inCatalog: entity !== undefined, conflicts: delta.conflicts }
  const text = (content: string | null | undefined) => (content ? { valueText: content } : null)
  if (delta.deltaType === 'new') {
    return {
      ...base,
      fields: [
        systemField('name', null, text(delta.name), true),
        ...(delta.description ? [systemField('description', null, text(delta.description), true)] : []),
        ...delta.properties.map((property) => ({
          field: 'property' as const,
          propertyDefId: property.propertyDefId,
          propertyName: property.propertyName,
          dataType: property.dataType as SolutionDiffField['dataType'],
          redacted: property.redacted,
          current: null,
          target: property.redacted ? null : value(property),
          changed: true,
          catalogChanged: false,
        })),
      ],
    }
  }
  const stored = entity ? landscapeEntity(entity) : undefined
  const current = new Map((stored?.properties ?? []).map((property) => [property.propertyDefId, property]))
  if (delta.deltaType === 'retiring') {
    if (!stored) return { ...base, fields: [] }
    return {
      ...base,
      fields: [
        systemField('name', text(stored.name), null, true),
        ...(stored.description ? [systemField('description', text(stored.description), null, true)] : []),
        ...stored.properties.map((property) => ({
          field: 'property' as const,
          propertyDefId: property.propertyDefId,
          propertyName: property.propertyName,
          dataType: property.dataType as SolutionDiffField['dataType'],
          redacted: property.redacted,
          current: property.redacted ? null : value(property),
          target: null,
          changed: true,
          catalogChanged: false,
        })),
      ],
    }
  }
  const change = (field: string) => delta.changes.find((candidate) => candidate.field === field)
  const system = (field: 'name' | 'description', now: SolutionDeltaValue | null) => {
    const found = change(field)
    return found ? systemField(field, now, found.after, true, stored !== undefined && !same(found.before, now)) : systemField(field, now, now, false)
  }
  const fields: SolutionDiffField[] = [system('name', stored ? text(stored.name) : null)]
  const description = system('description', stored ? text(stored.description) : null)
  if (description.current || description.target) fields.push(description)
  const properties = new Map<string, SolutionDiffField>()
  for (const property of stored?.properties ?? []) {
    const now = property.redacted ? null : value(property)
    properties.set(property.propertyDefId, { field: 'property', propertyDefId: property.propertyDefId, propertyName: property.propertyName, dataType: property.dataType as SolutionDiffField['dataType'], redacted: property.redacted, current: now, target: now, changed: false, catalogChanged: false })
  }
  for (const found of delta.changes.filter((candidate) => candidate.field === 'property')) {
    const known = current.get(found.propertyDefId!)
    const redacted = found.redacted || known?.redacted === true
    const now = known && !redacted ? value(known) : null
    properties.set(found.propertyDefId!, {
      field: 'property',
      propertyDefId: found.propertyDefId,
      propertyName: found.propertyName,
      dataType: found.dataType,
      redacted,
      current: redacted ? null : now,
      target: redacted ? null : found.after,
      changed: true,
      catalogChanged: !redacted && stored !== undefined && !same(found.before, now),
    })
  }
  fields.push(...[...properties.values()].sort((a, b) => a.propertyName!.toLowerCase().localeCompare(b.propertyName!.toLowerCase())))
  return { ...base, fields }
}

interface SolutionDeltaWriteBody {
  deltaType: 'new' | 'modified' | 'retiring'
  entityId?: number
  metatypeId?: string
  name?: string
  description?: string
  properties?: { propertyDefId: string; value: string }[]
}

export interface SolutionApi {
  fetch: typeof fetch
  /** the deltas the fake holds; a test adds one "meanwhile" */
  deltas: SolutionDelta[]
  diffQueries: URLSearchParams[]
  deltaQueries: URLSearchParams[]
  /** the conflicts per entity ID; a test changes them "meanwhile" */
  conflicts: Record<number, SolutionDeltaConflict[]>
  /** the entity IDs deleted in the repository: their deltas are deletion conflicts, the go-live answers 409 `entity-deleted` */
  deletedEntities: number[]
  posts: Record<string, unknown>[]
  landscapeQueries: URLSearchParams[]
  deltaPosts: Record<string, unknown>[]
  deltaPuts: Record<string, unknown>[]
  deltaGets: string[]
  deltaDeletes: string[]
  goLives: string[]
  /** the IDs of the solution documents discarded */
  documentDiscards: string[]
  resolutions: { deltaId: string; fields: { field: string; choice: string; value?: string }[] }[]
  issueResolutions: { issueId: string; value?: string | null; remove?: boolean }[][]
  /** the `If-Match` of every edit, removal and resolution of a delta, in order (ADR-052) */
  ifMatches: (string | null)[]
}

export function solutionApi(
  options: {
    me?: unknown
    solutions?: Solution[]
    landscape?: SolutionLandscapeEntry[]
    rejectCursors?: boolean
    deltas?: SolutionDelta[]
    /** answer the diff with this status, e.g. 404 or 500 */
    diffStatus?: number
    /** answer 409 to every delta write, as for a solution completed meanwhile */
    completeOnWrite?: boolean
    /** the other active solutions that change an entity, by entity ID (US-044) */
    conflicts?: Record<number, SolutionDeltaConflict[]>
    /** the metatypes that show parallel changes in the baseline */
    parallelChangeMetatypes?: string[]
    /** the IDs of entities deleted in the repository (deletion conflicts of their deltas) */
    deletedEntities?: number[]
    /** the field conflicts the go-live finds until they are resolved (US-152) */
    goLiveConflicts?: DeltaConflict[]
    /** the open issues the go-live leaves */
    openIssues?: SolutionOpenIssue[]
    /** the open issues whose resolution the server rejects with 422 (US-153) */
    rejectIssues?: string[]
    /** the solution documents of the area "Documentation" (US-158) */
    documents?: SolutionDocumentSummary[]
    /** the documentation conflicts the go-live finds (US-158) */
    documentationConflicts?: DocumentationConflictRef[]
    /** someone else changes the delta (version +1) before the next edit, removal or resolution of it: 412 (ADR-052) */
    staleOnce?: boolean
    /** as `staleOnce`, for this many edits in a row (US-168: the dialog retries up to 3 times) */
    staleTimes?: number
    /** every edit, removal and resolution of a delta is answered with 428, as if the client had sent no If-Match */
    answer428?: boolean
    /** a LanguageTool server is configured: the text fields underline what the stub finds (us-082-spell-checking-text-fields) */
    spellChecking?: boolean
    /** the application has the free-text property "Notes" as well */
    textProperty?: boolean
  } = {},
): SolutionApi {
  // copies: a go-live changes the status of its solution
  const solutions = (options.solutions ?? SOLUTIONS).map((candidate) => ({ ...candidate }))
  const landscape = [...(options.landscape ?? LANDSCAPE)].sort(
    (a, b) => a.name.toLowerCase().localeCompare(b.name.toLowerCase()) || (a.id ?? 0) - (b.id ?? 0),
  )
  const posts: Record<string, unknown>[] = []
  const landscapeQueries: URLSearchParams[] = []
  const deltaPosts: Record<string, unknown>[] = []
  const deltaDeletes: string[] = []
  const deltaPuts: Record<string, unknown>[] = []
  const deltas = [...(options.deltas ?? [])]
  const ifMatches: (string | null)[] = []
  let staleTimes = options.staleTimes ?? (options.staleOnce ? 1 : 0)
  const deltaGets: string[] = []
  /** 428 without If-Match, 412 for another version than the current one; undefined when the write may proceed. */
  const precondition = (deltaId: string, init?: RequestInit): Response | undefined => {
    const header = new Headers(init?.headers).get('If-Match')
    ifMatches.push(header)
    if (header === null || options.answer428) {
      return json({ type: 'urn:oea:problem:precondition-required', title: 'If-Match required', status: 428 }, 428)
    }
    const delta = deltas.find((candidate) => candidate.id === deltaId)
    if (!delta) return undefined
    if (staleTimes > 0) {
      staleTimes -= 1
      delta.version += 1
    }
    if (header !== `"${delta.version}"`) {
      return json({ type: 'urn:oea:problem:stale-version', title: 'Changed meanwhile', status: 412, currentVersion: delta.version }, 412)
    }
    return undefined
  }
  const diffQueries: URLSearchParams[] = []
  const deltaQueries: URLSearchParams[] = []
  const conflicts: Record<number, SolutionDeltaConflict[]> = { ...(options.conflicts ?? {}) }
  const deletedEntities: number[] = [...(options.deletedEntities ?? [])]
  const deletionOf = () => deltas.filter((delta) => delta.entityId !== null && deletedEntities.includes(delta.entityId))
  const goLiveConflicts = [...(options.goLiveConflicts ?? [])]
  const issues = [...(options.openIssues ?? [])]
  const documents = [...(options.documents ?? [])]
  const documentationConflicts = [...(options.documentationConflicts ?? [])]
  const goLives: string[] = []
  const documentDiscards: string[] = []
  const resolutions: { deltaId: string; fields: { field: string; choice: string; value?: string }[] }[] = []
  const issueResolutions: { issueId: string; value?: string | null; remove?: boolean }[][] = []
  // a delta as the server returns it, with its conflicts computed on each read
  const withConflicts = (delta: SolutionDelta): SolutionDelta => ({
    ...delta,
    conflicts: delta.entityId !== null ? (conflicts[delta.entityId] ?? []) : [],
    entityDeleted: delta.entityId !== null && deletedEntities.includes(delta.entityId),
    documentsInOtherSolutions: delta.documentsInOtherSolutions ?? 0,
  })
  // one page of a list in the order of the delta list, with the counts, by page number or cursor
  const paged = <T>(all: T[], params: URLSearchParams, key: 'items' | 'entries') => {
    const page = Number(params.get('page') ?? '0')
    const pageSize = Number(params.get('pageSize') ?? '50')
    const cursor = params.get('cursor')
    if (cursor && cursor !== `dcursor-${page}`) {
      return json({ ...problem(400, ['cursor']), type: 'urn:oea:problem:validation-failed' }, 400)
    }
    const totalPages = Math.ceil(all.length / pageSize)
    const counts = { new: 0, modified: 0, retiring: 0 }
    for (const delta of deltas) counts[delta.deltaType] += 1
    return json({
      [key]: all.slice(page * pageSize, (page + 1) * pageSize),
      page: { page, pageSize, totalElements: all.length, totalPages },
      counts,
      ...(key === 'items' ? { conflicted: deltas.filter((delta) => withConflicts(delta).conflicts.length > 0).length } : {}),
      nextCursor: page + 1 < totalPages ? `dcursor-${page + 1}` : null,
    })
  }
  let nextDelta = 100
  const json = (body: unknown, status = 200) =>
    new Response(JSON.stringify(body), { status, headers: { 'Content-Type': status < 400 ? 'application/json' : 'application/problem+json' } })
  const problem = (status: number, invalidFields: string[] = [], detail?: string) => ({
    type:
      status === 422
        ? 'urn:oea:problem:validation-failed'
        : status === 404
          ? 'urn:oea:problem:not-found'
          : status === 409
            ? 'urn:oea:problem:solution-completed'
            : 'urn:oea:problem:forbidden',
    title: 'Rejected',
    status,
    detail,
    invalidFields,
    errors: invalidFields.map((field) => ({ field, message: detail ?? 'Invalid' })),
  })
  /** the refusal of a second delta of an entity: the code and the ID of the existing one (US-168) */
  const duplicate = (field: string, deltaId: string) => {
    const message = 'A delta already exists for this entity in this solution'
    return { ...problem(422, [field], message), errors: [{ field, message, code: 'DELTA_EXISTS' }], deltaId }
  }
  const sorted = () =>
    [...deltas].sort(
      (a, b) =>
        ['new', 'modified', 'retiring'].indexOf(a.deltaType) - ['new', 'modified', 'retiring'].indexOf(b.deltaType) ||
        a.name.toLowerCase().localeCompare(b.name.toLowerCase()),
    )
  const completedSolution = (id: string) => {
    const found = solutions.find((candidate) => candidate.id === id)
    return options.completeOnWrite || found?.status === 'implemented' || found?.status === 'archived'
  }
  // the changes of a modification against the entry, keeping recorded before values (D2, D3)
  const changesOf = (entity: SolutionLandscapeEntry, body: SolutionDeltaWriteBody, recorded: SolutionDeltaChange[] = []) => {
    const properties = body.properties ?? []
    if (properties.some((property) => property.propertyDefId === COST)) return { status: 403 as const }
    if (body.name !== undefined && body.name.trim().length === 0) return { status: 422 as const, field: 'name', detail: 'The name must not be blank.' }
    const usersIndex = properties.findIndex((property) => property.propertyDefId === USERS && property.value !== '')
    if (usersIndex >= 0 && !/^-?\d+$/.test(properties[usersIndex]!.value)) {
      return { status: 422 as const, field: `properties[${usersIndex}].value`, detail: 'The value must be an integer.' }
    }
    if (properties.some((property) => property.propertyDefId === OWNER && property.value === '')) {
      return { status: 422 as const, field: 'properties', detail: 'The mandatory property Owner has no value.' }
    }
    const stored = landscapeEntity(entity)
    const current = (entity.id !== null ? ENTRY_VALUES[entity.id]?.values : undefined) ?? { [OWNER]: 'IT' }
    const changes: SolutionDeltaChange[] = []
    const keep = (change: SolutionDeltaChange) => {
      const earlier = recorded.find((candidate) => candidate.field === change.field && candidate.propertyDefId === change.propertyDefId)
      const before = earlier ? earlier.before : change.before
      if (JSON.stringify(before) !== JSON.stringify(change.after)) changes.push({ ...change, before })
    }
    if (body.name !== undefined) {
      keep({ field: 'name', propertyDefId: null, propertyName: null, dataType: null, redacted: false, lastEditedBy: EDITOR, before: { valueText: entity.name }, after: { valueText: body.name } })
    }
    if (body.description !== undefined) {
      keep({ field: 'description', propertyDefId: null, propertyName: null, dataType: null, redacted: false, lastEditedBy: EDITOR, before: { valueText: stored.description }, after: { valueText: body.description } })
    }
    for (const property of properties) {
      keep(propertyChange(property.propertyDefId, current[property.propertyDefId], property.value))
    }
    if (changes.length === 0) return { status: 422 as const, field: 'properties', detail: 'The delta changes nothing.' }
    return { status: 200 as const, changes }
  }
  // the edit of a delta `new` replaces its content; nothing differs: nothing changes (US-177 D1)
  const updateProposed = (found: SolutionDelta, body: SolutionDeltaWriteBody) => {
    const properties = body.properties ?? []
    if (properties.some((property) => property.propertyDefId === COST)) return json(problem(403), 403)
    const name = body.name ?? ''
    if (name.trim().length === 0) return json(problem(422, ['name'], 'The name must not be blank.'), 422)
    if (name.length > 255) return json(problem(422, ['name'], 'The name must not be longer than 255 characters.'), 422)
    if ((body.description ?? '').length > 2000) return json(problem(422, ['description'], 'The description must not be longer than 2000 characters.'), 422)
    const usersIndex = properties.findIndex((property) => property.propertyDefId === USERS && property.value !== '')
    if (usersIndex >= 0 && !/^-?\d+$/.test(properties[usersIndex]!.value)) {
      return json(problem(422, [`properties[${usersIndex}].value`], 'The value must be an integer.'), 422)
    }
    if (found.metatypeId === APPLICATION && !properties.some((property) => property.propertyDefId === OWNER && property.value !== '')) {
      return json(problem(422, ['properties'], 'The mandatory property Owner has no value.'), 422)
    }
    const same = deltas.find((candidate) => candidate.id !== found.id && candidate.deltaType === 'new' && candidate.metatypeId === found.metatypeId && candidate.name.toLowerCase() === name.toLowerCase())
    if (same) return json(duplicate('name', same.id), 422)
    const values = properties.filter((property) => property.value !== '').map((property) => proposedValue(property.propertyDefId, property.value))
    const description = body.description ?? ''
    const before = JSON.stringify([found.name, found.description ?? '', found.properties])
    if (before !== JSON.stringify([name, description, values])) {
      const editors = found.fieldEditors.filter((editor) => editor.field === 'property' && values.some((value) => value.propertyDefId === editor.propertyDefId))
      const changed = (key: string) => JSON.stringify(found.properties.find((value) => value.propertyDefId === key)) !== JSON.stringify(values.find((value) => value.propertyDefId === key))
      found.fieldEditors = [
        ...found.fieldEditors.filter((editor) => (editor.field === 'name' && name === found.name) || (editor.field === 'description' && description === (found.description ?? ''))),
        ...(name !== found.name ? [{ field: 'name' as const, propertyDefId: null, lastEditedBy: ME_EDITOR }] : []),
        ...(description !== (found.description ?? '') ? [{ field: 'description' as const, propertyDefId: null, lastEditedBy: ME_EDITOR }] : []),
        ...editors.filter((editor) => !changed(editor.propertyDefId!)),
        ...values.filter((value) => changed(value.propertyDefId)).map((value) => ({ field: 'property' as const, propertyDefId: value.propertyDefId, lastEditedBy: ME_EDITOR })),
      ]
      found.name = name
      found.description = description
      found.properties = values
      found.updatedAt = '2026-11-12T11:00:00Z'
      found.lastEditedBy = ME_EDITOR
      found.version += 1
    }
    return json(withConflicts(found))
  }
  const updateDelta = (solutionId: string, deltaId: string, body: SolutionDeltaWriteBody) => {
    const found = deltas.find((candidate) => candidate.id === deltaId)
    if (!found) return json(problem(404), 404)
    if (completedSolution(solutionId)) {
      return json(problem(409, [], 'This solution is completed and can no longer be changed'), 409)
    }
    if (found.deltaType === 'retiring') return json(problem(422, ['deltaType'], 'Only a modified or a new delta can be edited.'), 422)
    if (found.deltaType === 'new') return updateProposed(found, body)
    const entity = landscape.find((candidate) => candidate.id === found.entityId)!
    const outcome = changesOf(entity, body, found.changes)
    if (outcome.status === 403) return json(problem(403), 403)
    if (outcome.status === 422) return json(problem(422, [outcome.field], outcome.detail), 422)
    found.changes = outcome.changes
    found.updatedAt = '2026-11-12T11:00:00Z'
    found.version += 1
    return json(withConflicts(found))
  }
  const createDelta = (solutionId: string, body: SolutionDeltaWriteBody) => {
    if (completedSolution(solutionId)) {
      return json(problem(409, [], 'This solution is completed and can no longer be changed'), 409)
    }
    if (body.deltaType === 'modified') {
      const entity = landscape.find((candidate) => candidate.id === body.entityId)
      if (!entity) return json(problem(422, ['entityId'], 'Entity not found in the current landscape'), 422)
      const outcome = changesOf(entity, body)
      if (outcome.status === 403) return json(problem(403), 403)
      if (outcome.status === 422) return json(problem(422, [outcome.field], outcome.detail), 422)
      const existing = deltas.find((candidate) => candidate.entityId === entity.id)
      if (existing) return json(duplicate('entityId', existing.id), 422)
      const created = modifiedDelta(`ae000000-0000-4000-8000-${String(nextDelta++).padStart(12, '0')}`, entity, outcome.changes)
      deltas.push(created)
      return json(withConflicts(created), 201)
    }
    if (body.deltaType === 'retiring') {
      const entity = landscape.find((candidate) => candidate.id === body.entityId)
      if (!entity) return json(problem(422, ['entityId'], 'Entity not found in the current landscape'), 422)
      const existing = deltas.find((candidate) => candidate.entityId === entity.id)
      if (existing) return json(duplicate('entityId', existing.id), 422)
      const created = retiringDelta(`ae000000-0000-4000-8000-${String(nextDelta++).padStart(12, '0')}`, entity)
      deltas.push(created)
      return json(withConflicts(created), 201)
    }
    const properties = body.properties ?? []
    if (properties.some((property) => property.propertyDefId === COST)) {
      return json(problem(403), 403)
    }
    const name = body.name ?? ''
    if (name.trim().length === 0) return json(problem(422, ['name'], 'The name must not be blank.'), 422)
    const usersIndex = properties.findIndex((property) => property.propertyDefId === USERS)
    if (usersIndex >= 0 && !/^-?\d+$/.test(properties[usersIndex]!.value)) {
      return json(problem(422, [`properties[${usersIndex}].value`], 'The value must be an integer.'), 422)
    }
    if (body.metatypeId === APPLICATION && !properties.some((property) => property.propertyDefId === OWNER)) {
      return json(problem(422, ['properties'], 'The mandatory property Owner has no value.'), 422)
    }
    const same = deltas.find((candidate) => candidate.deltaType === 'new' && candidate.metatypeId === body.metatypeId && candidate.name.toLowerCase() === name.toLowerCase())
    if (same) return json(duplicate('name', same.id), 422)
    const created = newDelta(`ae000000-0000-4000-8000-${String(nextDelta++).padStart(12, '0')}`, name, body.metatypeId!, body.description ?? null)
    created.properties = properties.filter((property) => property.value !== '').map((property) => proposedValue(property.propertyDefId, property.value))
    created.fieldEditors = [
      { field: 'name', propertyDefId: null, lastEditedBy: EDITOR },
      ...created.properties.map((value) => ({ field: 'property' as const, propertyDefId: value.propertyDefId, lastEditedBy: EDITOR })),
    ]
    deltas.push(created)
    return json(created, 201)
  }
  const parallelChanges = (entry: SolutionLandscapeEntry) =>
    (options.parallelChangeMetatypes ?? []).includes(entry.metatypeId) && entry.id !== null ? (conflicts[entry.id] ?? []) : []
  const fetchFn: typeof fetch = async (input, init) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    const method = init?.method ?? 'GET'
    // the capabilities and the spell check of the text fields (us-082-spell-checking-text-fields)
    if (url.pathname === '/api/v1/rendering/capabilities' || url.pathname === '/api/v1/documentation/spell-check') {
      return renderingApi({ spellChecking: options.spellChecking ?? false })(input, init)
    }
    if (url.pathname === '/api/v1/me') {
      return json(options.me ?? ME_SOLUTION_ARCHITECT)
    }
    if (url.pathname === '/api/v1/solutions' && method === 'GET') {
      return json([...solutions].sort((a, b) => a.name.toLowerCase().localeCompare(b.name.toLowerCase())))
    }
    if (url.pathname === '/api/v1/solutions' && method === 'POST') {
      const body = JSON.parse(String(init?.body)) as { name: string; description?: string }
      posts.push(body)
      const name = body.name.trim()
      if (name.length === 0) {
        return json(problem(422, ['name'], 'The name must not be blank.'), 422)
      }
      if (solutions.some((candidate) => candidate.name.toLowerCase() === name.toLowerCase())) {
        return json(problem(422, ['name'], `Name '${name}' is already taken`), 422)
      }
      const created = solution(`5d000000-0000-4000-8000-${String(solutions.length + 1).padStart(12, '0')}`, name, 'draft', 'Michael', '2026-11-12T10:00:00Z', body.description ?? null)
      solutions.push(created)
      return json(created, 201)
    }
    if (url.pathname === '/api/v1/metamodel/metatypes') {
      return json(METATYPES)
    }
    const metatypeDetail = /^\/api\/v1\/metamodel\/metatypes\/([^/]+)$/.exec(url.pathname)
    if (metatypeDetail) {
      const found = METATYPES.find((candidate) => candidate.id === decodeURIComponent(metatypeDetail[1]!))
      return found ? json({ ...found, propertyMappings: found.id === APPLICATION ? [...APPLICATION_MAPPINGS, ...(options.textProperty ? [NOTES_MAPPING] : [])] : [] }) : json(problem(404), 404)
    }
    const deltaList = /^\/api\/v1\/solutions\/([^/]+)\/deltas$/.exec(url.pathname)
    if (deltaList && method === 'GET') {
      deltaQueries.push(url.searchParams)
      return paged(sorted().map(withConflicts), url.searchParams, 'items')
    }
    const diff = /^\/api\/v1\/solutions\/([^/]+)\/diff$/.exec(url.pathname)
    if (diff && method === 'GET') {
      diffQueries.push(url.searchParams)
      if (options.diffStatus) return json(problem(options.diffStatus), options.diffStatus)
      if (!solutions.some((candidate) => candidate.id === decodeURIComponent(diff[1]!))) return json(problem(404), 404)
      return paged(sorted().map((delta) => diffEntry(withConflicts(delta), landscape)), url.searchParams, 'entries')
    }
    if (deltaList && method === 'POST') {
      const body = JSON.parse(String(init?.body)) as SolutionDeltaWriteBody
      deltaPosts.push(body as unknown as Record<string, unknown>)
      return createDelta(decodeURIComponent(deltaList[1]!), body)
    }
    const deltaOne = /^\/api\/v1\/solutions\/([^/]+)\/deltas\/([^/]+)$/.exec(url.pathname)
    if (deltaOne && method === 'GET') {
      deltaGets.push(decodeURIComponent(deltaOne[2]!))
      const found = deltas.find((candidate) => candidate.id === decodeURIComponent(deltaOne[2]!))
      return found ? json(withConflicts(found)) : json(problem(404), 404)
    }
    if (deltaOne && method === 'PUT') {
      const refused = precondition(decodeURIComponent(deltaOne[2]!), init)
      if (refused) return refused
      const body = JSON.parse(String(init?.body)) as SolutionDeltaWriteBody
      deltaPuts.push(body as unknown as Record<string, unknown>)
      return updateDelta(decodeURIComponent(deltaOne[1]!), decodeURIComponent(deltaOne[2]!), body)
    }
    const entry = /^\/api\/v1\/solutions\/([^/]+)\/landscape\/(\d+)$/.exec(url.pathname)
    if (entry && method === 'GET') {
      const found = landscape.find((candidate) => candidate.id === Number(entry[2]))
      return found ? json({ ...landscapeEntity(found), parallelChanges: parallelChanges(found) }) : json(problem(404), 404)
    }
    if (deltaOne && method === 'DELETE') {
      const refused = precondition(decodeURIComponent(deltaOne[2]!), init)
      if (refused) return refused
      deltaDeletes.push(decodeURIComponent(deltaOne[2]!))
      if (completedSolution(decodeURIComponent(deltaOne[1]!))) {
        return json(problem(409, [], 'This solution is completed and can no longer be changed'), 409)
      }
      const index = deltas.findIndex((candidate) => candidate.id === decodeURIComponent(deltaOne[2]!))
      if (index < 0) return json(problem(404), 404)
      deltas.splice(index, 1)
      return new Response(null, { status: 204 })
    }
    const baseline = /^\/api\/v1\/solutions\/([^/]+)\/landscape$/.exec(url.pathname)
    if (baseline && method === 'GET') {
      landscapeQueries.push(url.searchParams)
      if (!solutions.some((candidate) => candidate.id === decodeURIComponent(baseline[1]!))) {
        return json(problem(404), 404)
      }
      const q = (url.searchParams.get('q') ?? '').trim().toLowerCase()
      const metatypeId = url.searchParams.get('metatypeId')
      const page = Number(url.searchParams.get('page') ?? '0')
      const pageSize = Number(url.searchParams.get('pageSize') ?? '50')
      const cursor = url.searchParams.get('cursor')
      const matches = landscape.filter(
        (candidate) => (!q || candidate.name.toLowerCase().includes(q)) && (!metatypeId || candidate.metatypeId === metatypeId),
      )
      if (cursor && (options.rejectCursors || cursor !== `cursor-${page}`)) {
        return json({ ...problem(400, ['cursor']), type: 'urn:oea:problem:validation-failed' }, 400)
      }
      const items = matches.slice(page * pageSize, (page + 1) * pageSize).map((candidate) => {
        const delta = deltas.find((found) => found.entityId === candidate.id && found.deltaType !== 'new')
        return { ...candidate, deltaType: delta ? delta.deltaType : null, parallelChanges: parallelChanges(candidate) }
      })
      const totalPages = Math.ceil(matches.length / pageSize)
      return json({
        items,
        page: { page, pageSize, totalElements: matches.length, totalPages },
        nextCursor: page + 1 < totalPages ? `cursor-${page + 1}` : null,
      })
    }
    // the documentation in a solution (SCR-061 area, SCR-012 tab; us-071-solution-documentation)
    const area = /^\/api\/v1\/solutions\/([^/]+)\/documents$/.exec(url.pathname)
    if (area && method === 'GET') {
      const page = Number(url.searchParams.get('page') ?? '0')
      const pageSize = Number(url.searchParams.get('pageSize') ?? '50')
      const totalPages = Math.ceil(documents.length / pageSize)
      return json({
        items: documents.slice(page * pageSize, (page + 1) * pageSize),
        page: { page, pageSize, totalElements: documents.length, totalPages },
        nextCursor: page + 1 < totalPages ? `docursor-${page + 1}` : null,
      })
    }
    const subjectDocuments = /^\/api\/v1\/solutions\/([^/]+)\/entity-documentation$/.exec(url.pathname)
    if (subjectDocuments && method === 'GET') {
      const entityId = url.searchParams.get('entityId')
      return json({
        entityId: entityId ? Number(entityId) : null,
        deltaId: url.searchParams.get('deltaId'),
        readOnly: false,
        readOnlyReason: null,
        documents: [],
        offered: [],
      })
    }
    const discarded = /^\/api\/v1\/solutions\/([^/]+)\/documents\/([^/]+)$/.exec(url.pathname)
    if (discarded && method === 'GET') {
      const found = documents.find((document) => document.documentId === decodeURIComponent(discarded[2]!))
      return found ? json({ id: found.documentId, solutionId: decodeURIComponent(discarded[1]!), subject: found.subject, collectionId: found.collectionId, collectionName: found.collectionName, version: 3, readOnly: false, readOnlyReason: null, progress: { written: 0, total: 0 }, changedChapters: found.changedChapters, chapters: [], availableTemplates: [], warnings: found.warnings }) : json(problem(404), 404)
    }
    if (discarded && method === 'DELETE') {
      const index = documents.findIndex((document) => document.documentId === decodeURIComponent(discarded[2]!))
      if (index < 0) return json(problem(404), 404)
      documentDiscards.push(documents[index]!.documentId)
      documents.splice(index, 1)
      return new Response(null, { status: 204 })
    }
    const goLive = /^\/api\/v1\/solutions\/([^/]+)\/go-live$/.exec(url.pathname)
    if (goLive) {
      const found = solutions.find((candidate) => candidate.id === decodeURIComponent(goLive[1]!))
      if (!found) return json(problem(404), 404)
      if (found.status === 'implemented' || found.status === 'archived') return json(problem(409), 409)
      const counts = {
        created: deltas.filter((delta) => delta.deltaType === 'new').length,
        modified: deltas.filter((delta) => delta.deltaType === 'modified').length,
        retired: deltas.filter((delta) => delta.deltaType === 'retiring').length,
        retiredConnections: 0,
        notInMetamodel: goLiveConflicts.filter((conflict) => conflict.kind === 'not-in-metamodel').length,
        documentsChanged: documents.filter((document) => document.changedChapters > 0).length,
      }
      const violations = issues.map((issue) => ({
        deltaId: deltas[0]?.id ?? 'ae000000-0000-4000-8000-000000000001',
        entityId: null,
        entityName: issue.entityName,
        field: issue.field,
        label: issue.label,
        kind: issue.kind,
      }))
      if (method === 'GET') {
        return json({
          solutionId: found.id,
          counts,
          conflicts: goLiveConflicts,
          documentationConflicts,
          deletionConflicts: deletionOf().map((delta) => ({ deltaId: delta.id, deltaType: delta.deltaType, entityId: delta.entityId, entityName: delta.name })),
          violations,
        })
      }
      goLives.push(found.id)
      if (deletionOf().length > 0) {
        return json({ type: 'urn:oea:problem:entity-deleted', title: 'Entity deleted', status: 409, deltaIds: deletionOf().map((delta) => delta.id) }, 409)
      }
      const fieldConflicts = goLiveConflicts.filter((conflict) => conflict.kind !== 'not-in-metamodel')
      if (fieldConflicts.length > 0 || documentationConflicts.length > 0) {
        return json({ type: 'urn:oea:problem:merge-required', title: 'Merge required', status: 409, conflicts: fieldConflicts, documentationConflicts }, 409)
      }
      found.status = 'implemented'
      found.openIssueCount = issues.filter((issue) => issue.status === 'open').length
      return json({ solutionId: found.id, status: 'implemented', counts, openIssues: issues })
    }
    const resolution = /^\/api\/v1\/solutions\/([^/]+)\/deltas\/([^/]+)\/resolution$/.exec(url.pathname)
    if (resolution && method === 'POST') {
      const deltaId = decodeURIComponent(resolution[2]!)
      const refused = precondition(deltaId, init)
      if (refused) return refused
      const body = JSON.parse(String(init?.body)) as { fields: { field: string; choice: string; value?: string }[] }
      resolutions.push({ deltaId, fields: body.fields })
      for (const field of body.fields) {
        const index = goLiveConflicts.findIndex((conflict) => conflict.deltaId === deltaId && conflict.field === field.field)
        if (index < 0) return json(problem(422, [field.field], 'The field has no conflict to resolve.'), 422)
        goLiveConflicts.splice(index, 1)
      }
      const delta = deltas.find((candidate) => candidate.id === deltaId)
      return delta ? json(withConflicts(delta)) : json(problem(404), 404)
    }
    const issueResolution = /^\/api\/v1\/solutions\/([^/]+)\/open-issues\/resolution$/.exec(url.pathname)
    if (issueResolution && method === 'POST') {
      const found = solutions.find((candidate) => candidate.id === decodeURIComponent(issueResolution[1]!))
      if (!found) return json(problem(404), 404)
      const body = JSON.parse(String(init?.body)) as { resolutions: { issueId: string; value?: string | null; remove?: boolean }[] }
      issueResolutions.push(body.resolutions)
      const refused = body.resolutions.map((entry) => entry.issueId).filter((id) => (options.rejectIssues ?? []).includes(id))
      if (refused.length > 0) return json(problem(422, refused, 'The value is not valid for the property.'), 422)
      for (const entry of body.resolutions) {
        const index = issues.findIndex((issue) => issue.id === entry.issueId)
        if (index >= 0) {
          issues[index] = {
            ...issues[index]!,
            status: 'resolved',
            resolution: entry.remove ? 'removed' : 'value',
            resolvedAt: '2026-11-17T09:00:00Z',
            resolvedBy: { id: 12, name: 'Michael' },
          }
        }
      }
      found.openIssueCount = issues.filter((issue) => issue.status === 'open').length
      return json(issues)
    }
    const issuesRoute = /^\/api\/v1\/solutions\/([^/]+)\/open-issues$/.exec(url.pathname)
    if (issuesRoute && method === 'GET') {
      const found = solutions.find((candidate) => candidate.id === decodeURIComponent(issuesRoute[1]!))
      return found && found.status === 'implemented' ? json(issues) : json([])
    }
    const one = /^\/api\/v1\/solutions\/([^/]+)$/.exec(url.pathname)
    if (one && method === 'GET') {
      const found = solutions.find((candidate) => candidate.id === decodeURIComponent(one[1]!))
      return found ? json(found) : json(problem(404), 404)
    }
    // the header and the sidebar ask for further data; an empty answer keeps them quiet
    return json([])
  }
  return {
    fetch: fetchFn,
    deltas,
    diffQueries,
    deltaQueries,
    conflicts,
    deletedEntities,
    posts,
    landscapeQueries,
    deltaPosts,
    deltaPuts,
    deltaGets,
    deltaDeletes,
    goLives,
    documentDiscards,
    resolutions,
    issueResolutions,
    ifMatches,
  }
}
