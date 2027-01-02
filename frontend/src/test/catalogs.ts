import type { CatalogDashboardUse } from '../shared/api/problem'
/** Test and story data for the catalog screens (US-046, US-049, SCR-020, SCR-028). */
function me(displayName: string, permissions: string[]) {
  return {
    principal: { principalType: 'person', id: 7, displayName },
    mfaSatisfied: true,
    spellChecking: { enabled: true, styleHints: true, language: null },
    roles: [],
    permissions: permissions.map((permission) => ({ permission, grantedBy: [] })),
    csrfToken: 'csrf-catalogs',
  }
}

export const ME_ARCHITECT = me('Kurt', ['portal:read', 'entity:read', 'entity:write', 'catalog:manage', 'viewpoint:manage'])
export const ME_VIEWER = me('Franz', ['portal:read', 'entity:read'])
export const ME_WITHOUT_ROLE = me('Max', [])

function metatype(id: string, name: string, sortOrder: number) {
  return { id, name, abbreviation: '', isConnection: false, sortOrder, scope: 'imported', propertyMappings: [], connectionConstraints: [] }
}

export const METATYPES = [
  metatype('5a000000-0000-4000-8000-000000000002', 'Business Process', 2),
  metatype('5a000000-0000-4000-8000-000000000001', 'Application Component', 1),
  metatype('5a000000-0000-4000-8000-000000000003', 'Technology Node', 3),
]

function summary(id: string, name: string, primaryMetatypeName: string, scope: 'instance' | 'personal') {
  return {
    id,
    name,
    primaryMetatypeId: '5a000000-0000-4000-8000-000000000001',
    primaryMetatypeName,
    scope,
    createdBy: { principalType: 'person', id: 7, displayName: 'Kurt' },
    createdAt: '2026-10-19T10:00:00Z',
  }
}

export const CATALOGS = [
  summary('c0000000-0000-4000-8000-000000000001', 'Application Inventory', 'Application Component', 'instance'),
  summary('c0000000-0000-4000-8000-000000000002', 'Compliance Overview', 'Application Component', 'instance'),
  summary('c0000000-0000-4000-8000-000000000003', 'My Integration Candidates', 'Application Component', 'personal'),
]

export const CATALOG = {
  ...CATALOGS[0]!,
  description: 'All applications of the group with their lifecycle status',
  defaultJoinMode: 'aggregate',
  lastModifiedAt: '2026-10-19T10:00:00Z',
  columns: [],
  joinDefinitions: [],
  savedFilters: [],
  savedViews: [],
}

export const NAME_TAKEN = {
  status: 422,
  contentType: 'application/problem+json',
  body: {
    type: 'urn:oea:problem:catalog-name-taken',
    title: 'Catalog name taken',
    status: 422,
    detail: 'A catalog with this name already exists',
    invalidFields: ['name'],
  },
}

/** The enum property behind the column `status` (US-140). */
export const STATUS_DEFINITION = {
  id: 'fc59811d-d59e-539e-877a-c9164435eba7',
  name: 'Status',
  dataType: 'enum',
  scope: 'imported',
  sqlColumnName: 'status',
  enumValues: [
    { id: 'a3474cb3-3251-5979-82c0-1684659d9d39', value: 'planned', sortOrder: 0 },
    { id: '9fc16c24-3814-5c3a-aa99-7aba8ef9ede9', value: 'active', sortOrder: 1 },
  ],
}

/** An organization property mapped to applications, for the column configuration (US-047). */
export const VENDOR_DEFINITION = {
  id: 'fd000000-0000-4000-8000-0000000000aa',
  name: 'Vendor',
  dataType: 'string',
  scope: 'organization',
  sqlColumnName: 'vendor',
  enumValues: [],
}

/** Application Component with its mappings, as `getMetatype` answers. */
export const APPLICATION_COMPONENT = {
  ...METATYPES[1]!,
  propertyMappings: [
    { id: 'b0000000-0000-4000-8000-000000000001', propertyDefinition: STATUS_DEFINITION, necessity: 'optional', validFrom: '2026-01-01', sortOrder: 0 },
    { id: 'b0000000-0000-4000-8000-000000000002', propertyDefinition: VENDOR_DEFINITION, necessity: 'optional', validFrom: '2026-01-01', sortOrder: 1 },
  ],
}

/** The owner of an application, a mandatory property without a column in the catalog (US-069). */
export const OWNER_DEFINITION = { id: 'fd000000-0000-4000-8000-0000000000cc', name: 'Owner', dataType: 'string', scope: 'organization', sqlColumnName: 'owner', enumValues: [] }

/** Every application belongs to a domain (US-189, US-069). */
export const DOMAIN_RULE = {
  id: 'ac000000-0000-4000-8000-000000000001',
  connectionMetatype: { id: '5a000000-0000-4000-8000-000000000041', name: 'Belongs To', abbreviation: '' },
  direction: 'outgoing',
  otherMetatype: { id: '5a000000-0000-4000-8000-000000000040', name: 'Domain', abbreviation: '' },
  inheritedFrom: null,
}

/** Application Component that needs an owner and a domain (US-069). */
export const APPLICATION_WITH_DOMAIN = {
  ...APPLICATION_COMPONENT,
  propertyMappings: [
    ...APPLICATION_COMPONENT.propertyMappings,
    { id: 'b0000000-0000-4000-8000-000000000003', propertyDefinition: OWNER_DEFINITION, necessity: 'mandatory', validFrom: '2026-01-01', sortOrder: 2 },
  ],
  mandatoryConnections: [DOMAIN_RULE],
}

/** The domains offered for the rule. */
export const DOMAINS = [
  { id: 901, name: 'Finance' },
  { id: 902, name: 'Sales' },
]

/** The protocol of an interface, for the joins (US-048). */
export const PROTOCOL_DEFINITION = {
  id: 'fd000000-0000-4000-8000-0000000000bb',
  name: 'Protocol',
  dataType: 'string',
  scope: 'organization',
  sqlColumnName: 'protocol',
  enumValues: [],
}

/** Interfaces, reached from applications through the connection metatype Data Flow (US-048). */
export const INTERFACE = {
  ...metatype('5a000000-0000-4000-8000-000000000010', 'Interface', 10),
  propertyMappings: [
    { id: 'b0000000-0000-4000-8000-000000000010', propertyDefinition: PROTOCOL_DEFINITION, necessity: 'optional', validFrom: '2026-01-01', sortOrder: 0 },
  ],
}

export const DATA_FLOW = {
  ...metatype('5a000000-0000-4000-8000-000000000020', 'Data Flow', 20),
  isConnection: true,
  connectionConstraints: [
    { direction: 'source', allowedMetatype: { id: METATYPES[1]!.id, name: 'Application Component', abbreviation: '' } },
    { direction: 'target', allowedMetatype: { id: '5a000000-0000-4000-8000-000000000010', name: 'Interface', abbreviation: '' } },
  ],
}

/** The metatypes with interfaces and data flows, as `listMetatypes` answers on the catalog page. */
export const METATYPES_WITH_CONNECTIONS = [...METATYPES, INTERFACE, DATA_FLOW]

/** Information flows between applications, the primary metatype of a connection catalog (US-080). */
export const INFORMATION_FLOW = {
  ...metatype('5a000000-0000-4000-8000-000000000030', 'Information Flow', 30),
  isConnection: true,
  connectionConstraints: [
    { direction: 'source', allowedMetatype: { id: METATYPES[1]!.id, name: 'Application Component', abbreviation: '' } },
    { direction: 'target', allowedMetatype: { id: METATYPES[1]!.id, name: 'Application Component', abbreviation: '' } },
  ],
}

/** The metatypes of a connection catalog: applications with their mappings and information flows. */
export const METATYPES_WITH_FLOWS = [METATYPES[0]!, APPLICATION_COMPONENT, METATYPES[2]!, INTERFACE, DATA_FLOW, INFORMATION_FLOW]

/** The catalog "Data Flow Overview" of information flows (US-080). */
export const FLOW_CATALOG = {
  ...CATALOG,
  id: 'c0000000-0000-4000-8000-000000000010',
  name: 'Data Flow Overview',
  description: 'The information flows between the applications',
  primaryMetatypeId: INFORMATION_FLOW.id,
  primaryMetatypeName: 'Information Flow',
}

/** The join "Interfaces" of the catalog (US-048). */
export const INTERFACES_JOIN = {
  id: 'f0000000-0000-4000-8000-000000000001',
  name: 'Interfaces',
  connectionMetatypeId: DATA_FLOW.id,
  joinDirection: 'outbound',
  targetMetatypeId: INTERFACE.id,
  targetColumns: [{ field: 'name' }, { propertyDefId: PROTOCOL_DEFINITION.id }],
  defaultJoinMode: null,
  available: true,
}

/** German labels of the starter package for the catalog screens (US-140). */
export const GERMAN_LABELS: Record<string, string> = {
  'metatype.5a000000-0000-4000-8000-000000000001.name': 'Anwendungskomponente',
  'property-def.fc59811d-d59e-539e-877a-c9164435eba7.label': 'Status',
  'enum-value.a3474cb3-3251-5979-82c0-1684659d9d39.label': 'Geplant',
  'enum-value.9fc16c24-3814-5c3a-aa99-7aba8ef9ede9.label': 'Aktiv',
  'property-def.fc59811d-d59e-539e-877a-c9164435eba7.value.planned': 'Geplant',
  'property-def.fc59811d-d59e-539e-877a-c9164435eba7.value.active': 'Aktiv',
}

/** An application row of the catalog query (US-049). */
export interface Application {
  name: string
  /** The entity has open issues of a solution (US-153 AC5). */
  openIssues?: boolean
  status?: string
  vendor?: string
  description?: string
  /** The interfaces reached through data flows (US-048). */
  interfaces?: { name: string; protocol?: string }[]
  /** The entity is deleted: the row appears only with `includeDeleted` (s17-deleted-entities). */
  deleted?: { at: string; version: number }
  /** Source and target of a connection row of a connection catalog (US-080). */
  source?: { name: string; vendor?: string }
  target?: { name: string; vendor?: string }
}

export const APPLICATIONS: Application[] = [
  {
    name: 'CRM System',
    status: 'active',
    vendor: 'Salesforce',
    description: 'Customer relations',
    interfaces: [
      { name: 'REST API', protocol: 'REST' },
      { name: 'SFTP Export', protocol: 'SFTP' },
    ],
  },
  { name: 'ERP', status: 'active', vendor: 'SAP' },
  { name: 'Intranet', status: 'planned', interfaces: [{ name: 'LDAP', protocol: 'LDAP' }] },
]

/** Information flows, rows of the catalog "Data Flow Overview" (US-080). */
/** Holds `entity:restore`: shows deleted rows and restores them (s17-deleted-entities). */
export const ME_RESTORER = me('Kurt', ['portal:read', 'entity:read', 'entity:write', 'entity:restore', 'catalog:manage', 'viewpoint:manage'])

/** A deleted application of the catalog "Application Inventory". */
export const LEGACY_CRM: Application = { name: 'Legacy CRM', status: 'planned', deleted: { at: '2026-11-20T10:00:00Z', version: 3 } }

export const FLOWS: Application[] = [
  { name: 'Orders', status: 'active', source: { name: 'CRM System', vendor: 'Salesforce' }, target: { name: 'ERP', vendor: 'SAP' } },
  { name: 'Invoices', status: 'active', source: { name: 'ERP', vendor: 'SAP' }, target: { name: 'Accounting' } },
  { name: 'Leads', status: 'planned', source: { name: 'Intranet' }, target: { name: 'CRM System', vendor: 'Salesforce' } },
]

/** `count` applications "Application 001" … with alternating status. */
export function manyApplications(count: number): Application[] {
  return Array.from({ length: count }, (_, i) => ({
    name: `Application ${String(i + 1).padStart(3, '0')}`,
    status: i % 3 === 0 ? undefined : i % 3 === 1 ? 'active' : 'planned',
  }))
}

/** A request the catalog API received; `query` holds the parameters of a catalog query. */
export interface CatalogRequest {
  path: string
  query: Record<string, string>
  /** The repeated `filter` parameters (US-051). */
  filters?: string[]
  method?: string
  body?: unknown
  /** The `If-Match` of a write of the configuration of the catalog (ADR-052). */
  ifMatch?: string
}

/** A saved filter of the catalog (US-052). */
export const ACTIVE_SYSTEMS = {
  id: 'f1000000-0000-4000-8000-000000000001',
  name: 'Active systems only',
  description: null,
  logicalOperator: 'and',
  expressions: [{ attributePath: 'status', operator: 'eq', value: 'active' }],
  available: true,
}

/** A saved view with the columns status and name and a filter on the status (US-053). */
export const COMPACT_VIEW = {
  id: 'f2000000-0000-4000-8000-000000000001',
  name: 'Compact view',
  description: null,
  columnOrder: ['status', 'name'],
  filters: [{ attributePath: 'status', operator: 'eq', value: 'active' }],
  filterMode: 'and',
  joinModeOverrides: [],
  sort: null,
  isDefault: false,
  available: true,
}

/** A saved view of all columns sorted by name descending (US-053). */
export const FULL_VIEW = {
  id: 'f2000000-0000-4000-8000-000000000002',
  name: 'Full view',
  description: null,
  columnOrder: ['name', 'status'],
  filters: [],
  filterMode: 'and',
  joinModeOverrides: [],
  sort: { column: 'name', direction: 'desc' },
  isDefault: false,
  available: true,
}

/** A saved filter on a column the catalog no longer shows (US-052). */
export const SAP_ONLY = {
  id: 'f1000000-0000-4000-8000-000000000002',
  name: 'SAP only',
  description: null,
  logicalOperator: 'and',
  expressions: [{ attributePath: 'vendor', operator: 'eq', value: 'SAP' }],
  available: false,
}

/**
 * A fetch for the catalog page: session, catalog and a catalog query that sorts and pages the
 * applications like the server (design D1–D3 of us-049-show-catalog-data).
 */
export function catalogApi(
  initial: Application[],
  options: {
    me?: unknown
    catalog?: unknown
    recorded?: CatalogRequest[]
    throttledFor?: number
    metatypes?: unknown[]
    /** Rejects every cursor with 400 `cursor`, as after a restart of the backend. */
    rejectCursors?: boolean
    /** Answers every query with this status: 503 `query-timeout` or another failure. */
    queryFails?: 503 | 500
    /** Column keys whose values the reader may not see (us-126-role-restricted-enforcement). */
    unreadable?: string[]
    /** Answers the restore of a deleted entity with this problem instead of restoring it (s17-deleted-entities). */
    undeleteFails?: { status: number; type: string }
    /** What a restore answers besides the entity itself (s17-deleted-entities). */
    undeleteResult?: { movedToTopLevel?: number[]; notRestored?: { entityId: number; reason: string }[] }
    /** Someone else changes the catalog (version +1) before the next write of its configuration: 412 `stale-version` (ADR-052). */
    staleOnce?: boolean
    /** Every write of the configuration is answered with 428, as if the client had sent no If-Match. */
    answer428?: boolean
    /** The dashboards that show the catalog: its deletion is answered with 409 until the request names them all (US-184). */
    shownBy?: CatalogDashboardUse
    /** Answers the change and the deletion of the catalog itself with this status. */
    rejectCatalog?: number
    /** The type of the rows as `getMetatype` answers it; default without mandatory information (US-069). */
    type?: unknown
    /** Answers the creation of an entity with this problem (US-069). */
    rejectEntity?: { status: number; errors?: { field: string; message: string; code: string }[] }
    /** The search for an entity of the same name fails (US-069). */
    searchFails?: boolean
    /** The entities imported with a package, by ID: name and description are locked (US-190). */
    imported?: number[]
    /** The properties nobody may write, by ID (US-190). */
    locked?: string[]
    /** Answers the change of an entity with this problem, or never (US-190). */
    rejectPatch?: { status: number; type?: string; errors?: { field: string; message: string; code: string }[]; entities?: unknown[] } | 'offline'
    /** What others do before the n-th change arrives (from 1); true raises the version of the entity (US-190). */
    beforePatch?: (application: Application, attempt: number) => boolean | void
  } = {},
): typeof fetch {
  // the rows are state: restoring a deleted entity makes it an active row (s17-deleted-entities)
  const applications = initial.map((application) => ({ ...application }))
  const versions = new Map<number, number>()
  let patches = 0
  // the catalog is state: saving columns changes what the next query returns (US-047)
  type ColumnConfig = {
    endpoint?: string | null
    field?: string
    propertyDefId?: string
    displayLabel?: string | null
    visible?: boolean
    sortable?: boolean
    defaultSortDirection?: string | null
  }
  type Join = { id: string; name: string; targetColumns: ColumnConfig[]; defaultJoinMode?: string | null }
  type SavedFilter = { id: string; name: string }
  type SavedView = { id: string; name: string; isDefault: boolean; columnOrder: string[]; available?: boolean }
  const catalog = structuredClone(options.catalog ?? CATALOG) as {
    id: string
    primaryMetatypeId: string
    defaultJoinMode: string
    columns: ColumnConfig[]
    joinDefinitions: Join[]
    savedFilters: SavedFilter[]
    savedViews: SavedView[]
    version: number
  }
  catalog.version ??= 3
  let staleOnce = options.staleOnce
  catalog.joinDefinitions ??= []
  catalog.savedFilters ??= []
  catalog.savedViews ??= []
  let filterCount = 0
  let viewCount = 0
  const definitions = [STATUS_DEFINITION, VENDOR_DEFINITION, PROTOCOL_DEFINITION]
  let joinCount = 0
  const connection = catalog.primaryMetatypeId === INFORMATION_FLOW.id
  const side = (endpoint: string) => (endpoint === 'source' ? 'Source' : 'Target')
  const resolved = () => {
    const configured = catalog.columns
      .filter((column) => column.visible !== false)
      .map((column) => {
        const definition = definitions.find((candidate) => candidate.id === column.propertyDefId)
        const key = column.field ?? definition!.sqlColumnName
        const name = definition?.name ?? key[0]!.toUpperCase() + key.slice(1)
        const label = column.endpoint ? (key === 'name' ? side(column.endpoint) : `${side(column.endpoint)}: ${name}`) : name
        const restricted = options.unreadable?.includes(key) ? { readable: false, sortable: false } : {}
        return { key: column.endpoint ? `${column.endpoint}.${key}` : key, label: column.displayLabel ?? label, customLabel: Boolean(column.displayLabel), sortable: column.sortable !== false, ...typeOf(key), ...restricted }
      })
    if (configured.length > 0) {
      return configured
    }
    const defaults = [
      { key: 'name', label: 'Name', sortable: true, ...typeOf('name') },
      { key: 'status', label: 'Status', sortable: true, ...typeOf('status') },
    ]
    // a connection catalog: source, name and target; information flows map no status (US-080)
    return connection
      ? [
          { key: 'source.name', label: 'Source', sortable: true, ...typeOf('name') },
          defaults[0]!,
          { key: 'target.name', label: 'Target', sortable: true, ...typeOf('name') },
        ]
      : defaults
  }
  // the status is the only enum; every other column of the fake is text (US-051)
  function typeOf(key: string): { filterType: string; enumValues?: string[]; propertyDefId?: string } {
    const definition = definitions.find((candidate) => candidate.sqlColumnName === key)
    const own = definition ? { propertyDefId: definition.id } : {}
    return key === 'status' ? { filterType: 'enum', enumValues: STATUS_DEFINITION.enumValues.map((value) => value.value), ...own } : { filterType: 'text', ...own }
  }
  const valueOf = (row: Application, key: string): string | undefined => {
    const endpoint = /^(source|target)\.(.+)$/.exec(key)
    if (endpoint) {
      return row[endpoint[1] as 'source' | 'target']?.[endpoint[2] as 'name' | 'vendor']
    }
    return row[key as keyof Application] as string | undefined
  }
  return async (input, init) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://oea.test')
    const query = Object.fromEntries(url.searchParams.entries())
    const method = init?.method ?? 'GET'
    const body = typeof init?.body === 'string' ? JSON.parse(init.body) : undefined
    const filters = url.searchParams.getAll('filter')
    const ifMatch = new Headers(init?.headers).get('If-Match')
    options.recorded?.push({ path: url.pathname, query, filters, method, body, ...(ifMatch ? { ifMatch } : {}) })
    const json = (body: unknown, status = 200) =>
      new Response(JSON.stringify(body), {
        status,
        headers: { 'Content-Type': status >= 400 ? 'application/problem+json' : 'application/json' },
      })
    if (url.pathname === '/api/v1/me') {
      return json(options.me ?? ME_ARCHITECT)
    }
    // a write of the columns, joins, saved filters and saved views needs the version read (428 without, 412 when stale)
    const configuration = new RegExp(`^/api/v1/catalogs/${catalog.id}/(columns|joins|filters|views)(/.*)?$`).test(url.pathname) || url.pathname === `/api/v1/catalogs/${catalog.id}`
    if (configuration && ['PUT', 'POST', 'DELETE'].includes(method)) {
      if (ifMatch === null || options.answer428) {
        return json({ type: 'urn:oea:problem:precondition-required', title: 'If-Match required', status: 428 }, 428)
      }
      if (staleOnce) {
        staleOnce = false
        catalog.version += 1
      }
      if (ifMatch !== `"${catalog.version}"`) {
        return json({ type: 'urn:oea:problem:stale-version', title: 'Changed meanwhile', status: 412, currentVersion: catalog.version }, 412)
      }
    }
    if (url.pathname === '/api/v1/catalogs') {
      return json(CATALOGS)
    }
    const undelete = /^\/api\/v1\/entities\/(\d+)\/undelete$/.exec(url.pathname)
    if (undelete && method === 'POST') {
      const application = applications[Number(undelete[1]) - 1]
      const given = (init?.headers as Record<string, string> | undefined)?.['If-Match']
      if (options.undeleteFails) {
        return json({ type: `urn:oea:problem:${options.undeleteFails.type}`, title: 'Not restorable', status: options.undeleteFails.status }, options.undeleteFails.status)
      }
      if (!application?.deleted) {
        return json({ type: 'urn:oea:problem:entity-not-deleted', title: 'Not deleted', status: 409 }, 409)
      }
      if (given !== `"${application.deleted.version}"`) {
        return json({ type: 'urn:oea:problem:stale-version', title: 'Changed meanwhile', status: 412 }, 412)
      }
      delete application.deleted
      return json({ restored: [Number(undelete[1])], movedToTopLevel: options.undeleteResult?.movedToTopLevel ?? [], notRestored: options.undeleteResult?.notRestored ?? [] })
    }
    if (url.pathname === '/api/v1/metamodel/property-definitions') {
      return json(definitions)
    }
    if (url.pathname === '/api/v1/metamodel/metatypes') {
      return json(options.metatypes ?? METATYPES_WITH_CONNECTIONS)
    }
    if (url.pathname === `/api/v1/metamodel/metatypes/${INFORMATION_FLOW.id}`) {
      return json(INFORMATION_FLOW)
    }
    if (url.pathname === `/api/v1/metamodel/metatypes/${INTERFACE.id}`) {
      return json(INTERFACE)
    }
    if (url.pathname === `/api/v1/catalogs/${catalog.id}/joins` && method === 'POST') {
      joinCount += 1
      catalog.joinDefinitions.push({ ...(body as Join), id: `f0000000-0000-4000-8000-1000000000${String(joinCount).padStart(2, '0')}`, available: true } as Join)
      catalog.version += 1
      return json(catalog, 201)
    }
    const joinPath = new RegExp(`^/api/v1/catalogs/${catalog.id}/joins/([0-9a-f-]+)$`).exec(url.pathname)
    if (joinPath) {
      const index = catalog.joinDefinitions.findIndex((join) => join.id === joinPath[1])
      if (index < 0) {
        return json({ type: 'urn:oea:problem:not-found', title: 'Not found', status: 404 }, 404)
      }
      if (method === 'DELETE') {
        catalog.joinDefinitions.splice(index, 1)
      } else {
        catalog.joinDefinitions[index] = { ...(body as Join), id: joinPath[1]!, available: true } as Join
      }
      catalog.version += 1
      return json(catalog)
    }
    if (url.pathname === `/api/v1/catalogs/${catalog.id}/filters` && method === 'POST') {
      const saved = body as SavedFilter & { expressions: unknown[] }
      if (options.me === ME_VIEWER && (catalog as { scope?: string }).scope !== 'personal') {
        return json({ type: 'urn:oea:problem:forbidden', title: 'Forbidden', status: 403 }, 403)
      }
      if (catalog.savedFilters.some((filter) => filter.name.toLowerCase() === saved.name.trim().toLowerCase())) {
        return json({ type: 'urn:oea:problem:validation-failed', title: 'Invalid catalog', status: 422, invalidFields: ['name'] }, 422)
      }
      filterCount += 1
      catalog.savedFilters.push({ ...saved, id: `f1000000-0000-4000-8000-1000000000${String(filterCount).padStart(2, '0')}`, available: true } as SavedFilter)
      catalog.version += 1
      return json(catalog, 201)
    }
    if (url.pathname === `/api/v1/catalogs/${catalog.id}/views` && method === 'POST') {
      const saved = body as SavedView
      if (catalog.savedViews.some((view) => view.name.toLowerCase() === saved.name.trim().toLowerCase())) {
        return json({ type: 'urn:oea:problem:validation-failed', title: 'Invalid catalog', status: 422, invalidFields: ['name'] }, 422)
      }
      viewCount += 1
      if (saved.isDefault) {
        catalog.savedViews.forEach((view) => (view.isDefault = false))
      }
      catalog.savedViews.push({ ...saved, id: `f2000000-0000-4000-8000-1000000000${String(viewCount).padStart(2, '0')}`, available: true })
      catalog.version += 1
      return json(catalog, 201)
    }
    const viewPath = new RegExp(`^/api/v1/catalogs/${catalog.id}/views/([0-9a-f-]+)$`).exec(url.pathname)
    if (viewPath) {
      const index = catalog.savedViews.findIndex((view) => view.id === viewPath[1])
      if (index < 0) {
        return json({ type: 'urn:oea:problem:not-found', title: 'Not found', status: 404 }, 404)
      }
      if (method === 'DELETE') {
        catalog.savedViews.splice(index, 1)
      } else {
        const changed = body as SavedView
        if (changed.isDefault) {
          catalog.savedViews.forEach((view) => (view.isDefault = false))
        }
        catalog.savedViews[index] = { ...changed, id: viewPath[1]!, available: true }
      }
      catalog.version += 1
      return json(catalog)
    }
    const filterPath = new RegExp(`^/api/v1/catalogs/${catalog.id}/filters/([0-9a-f-]+)$`).exec(url.pathname)
    if (filterPath && method === 'DELETE') {
      catalog.savedFilters = catalog.savedFilters.filter((filter) => filter.id !== filterPath[1])
      catalog.version += 1
      return json(catalog)
    }
    if (url.pathname === `/api/v1/metamodel/metatypes/${APPLICATION_COMPONENT.id}`) {
      return json(options.type ?? APPLICATION_COMPONENT)
    }
    // the candidates of a mandatory connection, and the entities of the same name (US-069)
    if (url.pathname === '/api/v1/views/entities') {
      if (options.searchFails && query.match === 'exact') return json({ type: 'urn:oea:problem:internal-error', title: 'Internal error', status: 500 }, 500)
      const wanted = (query.q ?? '').toLowerCase()
      const known = query.mandatoryConnectionId ? DOMAINS : applications.flatMap((application, index) => (application.deleted ? [] : [{ id: index + 1, name: application.name }]))
      const items = known
        .filter((entity) => (query.match === 'exact' ? entity.name.toLowerCase() === wanted : entity.name.toLowerCase().includes(wanted)))
        .map((entity) => ({ ...entity, metatype: { id: APPLICATION_COMPONENT.id, name: APPLICATION_COMPONENT.name, abbreviation: '' }, childCount: 0, parentEntityId: null }))
      return json({ items, page: { page: 0, pageSize: 50, totalElements: items.length, totalPages: 1 } })
    }
    // the details and the change of one entity, for the cells of the table (US-190)
    const detailsOf = /^\/api\/v1\/entities\/(\d+)\/details$/.exec(url.pathname)
    if (detailsOf) {
      const id = Number(detailsOf[1])
      const application = applications[id - 1]
      if (!application) return json({ type: 'urn:oea:problem:not-found', title: 'Not found', status: 404 }, 404)
      const imported = options.imported?.includes(id) ?? false
      const type = (options.type ?? APPLICATION_COMPONENT) as typeof APPLICATION_COMPONENT
      const values = { [STATUS_DEFINITION.id]: application.status, [VENDOR_DEFINITION.id]: application.vendor } as Record<string, string | undefined>
      return json({
        id,
        name: application.name,
        description: application.description ?? '',
        metatype: { id: type.id, name: type.name, abbreviation: '' },
        connection: false,
        version: versions.get(id) ?? 1,
        changedAt: '2027-01-02T08:00:00Z',
        properties: type.propertyMappings
          .filter((mapping) => values[mapping.propertyDefinition.id])
          .map(({ propertyDefinition }) => ({
            propertyDefId: propertyDefinition.id,
            propertyName: propertyDefinition.name,
            dataType: propertyDefinition.dataType,
            redacted: false,
            [propertyDefinition.dataType === 'enum' ? 'valueEnum' : 'valueText']: values[propertyDefinition.id],
          })),
        missingMandatory: [],
        missingConnections: [],
        nameWritable: !imported && !application.deleted,
        fields: type.propertyMappings.map(({ propertyDefinition }) => ({ propertyDefId: propertyDefinition.id, readable: true, writable: !application.deleted && !options.locked?.includes(propertyDefinition.id) })),
        deleted: application.deleted !== undefined,
        deletedAt: application.deleted?.at ?? null,
        source: null,
        target: null,
        connectionCounts: [],
        diagramCount: 0,
        sourcePackage: imported ? { id: 'ab000000-0000-4000-8000-000000000001', name: 'oea-starter-retail', version: '1.0.0' } : null,
        prohibitedProducts: [],
        prohibitedProductCount: 0,
        withoutAbbReference: false,
        withoutComposition: false,
        trmDeviation: null,
      })
    }
    const patched = /^\/api\/v1\/entities\/(\d+)$/.exec(url.pathname)
    if (patched && method === 'PATCH') {
      const id = Number(patched[1])
      const application = applications[id - 1]!
      patches += 1
      if (options.rejectPatch === 'offline') throw new TypeError('Failed to fetch')
      if (options.rejectPatch) {
        const { status, type, errors, entities } = options.rejectPatch
        return json({ type: `urn:oea:problem:${type ?? 'validation-failed'}`, title: 'Rejected', status, errors, entities, invalidFields: errors?.map((error) => error.field) ?? [] }, status)
      }
      if (options.beforePatch?.(application, patches)) versions.set(id, (versions.get(id) ?? 1) + 1)
      const version = versions.get(id) ?? 1
      if (ifMatch !== `"${version}"`) return json({ type: 'urn:oea:problem:stale-version', title: 'Changed meanwhile', status: 412, currentVersion: version }, 412)
      const change = body as { name?: string; description?: string; properties?: { propertyDefId: string; value: string }[] }
      if (change.name !== undefined) application.name = change.name
      if (change.description !== undefined) application.description = change.description
      for (const property of change.properties ?? []) {
        if (property.propertyDefId === STATUS_DEFINITION.id) application.status = property.value || undefined
        if (property.propertyDefId === VENDOR_DEFINITION.id) application.vendor = property.value || undefined
      }
      versions.set(id, version + 1)
      return json({ id, version: version + 1, changed: true, warnings: [] })
    }
    if (url.pathname === '/api/v1/entities' && method === 'POST') {
      if (options.rejectEntity) {
        const { status, errors } = options.rejectEntity
        return json({ type: 'urn:oea:problem:validation-failed', title: 'Rejected', status, errors, invalidFields: errors?.map((error) => error.field) ?? [] }, status)
      }
      const created = body as { name: string; description?: string; properties?: { propertyDefId: string; value: string }[] }
      const valueFor = (id: string) => created.properties?.find((property) => property.propertyDefId === id)?.value || undefined
      applications.push({ name: created.name, description: created.description, status: valueFor(STATUS_DEFINITION.id), vendor: valueFor(VENDOR_DEFINITION.id) })
      return json({ id: applications.length, version: 1, warnings: [] }, 201)
    }
    if (url.pathname === `/api/v1/catalogs/${catalog.id}/columns` && method === 'PUT') {
      const columns = (body?.columns ?? []) as typeof catalog.columns
      if (columns.length > 0 && !columns.some((column) => column.visible !== false)) {
        return json({ type: 'urn:oea:problem:validation-failed', title: 'Invalid catalog', status: 422, invalidFields: ['columns'] }, 422)
      }
      catalog.columns = columns.map((column) => ({ ...column, available: true }))
      catalog.version += 1
      return json(catalog)
    }
    if (url.pathname === '/api/v1/i18n/de') {
      return new Response(JSON.stringify(GERMAN_LABELS), {
        headers: { 'Content-Type': 'application/json', ETag: 'W/"labels-de"' },
      })
    }
    if (url.pathname === `/api/v1/catalogs/${catalog.id}` && method !== 'GET') {
      if (options.rejectCatalog !== undefined) {
        return json({ type: 'urn:oea:problem:rejected', title: 'Rejected', status: options.rejectCatalog }, options.rejectCatalog)
      }
      if (method === 'DELETE') {
        const named = url.searchParams.getAll('deleteDashboard')
        const use = options.shownBy
        if (use && (use.otherPersonalDashboards > 0 || !use.dashboards.every((dashboard) => named.includes(dashboard.id)))) {
          return json({ type: 'urn:oea:problem:catalog-in-use', title: 'Catalog in use', status: 409, shownBy: use }, 409)
        }
        return new Response(null, { status: 204 })
      }
      Object.assign(catalog, body, { version: catalog.version + 1 })
      return json(catalog)
    }
    if (url.pathname === `/api/v1/catalogs/${catalog.id}`) {
      return json(catalog)
    }
    if (options.throttledFor !== undefined && url.pathname === `/api/v1/catalogs/${catalog.id}/query`) {
      return new Response(JSON.stringify({ type: 'urn:oea:problem:too-many-requests', title: 'Too many requests', status: 429 }), {
        status: 429,
        headers: { 'Content-Type': 'application/problem+json', 'Retry-After': String(options.throttledFor) },
      })
    }
    if (url.pathname === `/api/v1/catalogs/${catalog.id}/export`) {
      return new Response('\uFEFFName,Status\r\n', {
        headers: { 'Content-Type': 'text/csv', 'Content-Disposition': 'attachment; filename="application-inventory-2026-12-30.csv"', 'X-OEA-Truncated': 'true' },
      })
    }
    if (url.pathname !== `/api/v1/catalogs/${catalog.id}/query`) {
      return json({ type: 'urn:oea:problem:not-found', title: 'Not found', status: 404 }, 404)
    }
    if (options.queryFails === 503) {
      return json({ type: 'urn:oea:problem:query-timeout', title: 'Query took too long', status: 503 }, 503)
    }
    if (options.queryFails === 500) {
      return json({ type: 'urn:oea:problem:internal-error', title: 'Internal error', status: 500 }, 500)
    }
    const page = Number(query.page ?? '0')
    const pageSize = Number(query.pageSize ?? '50')
    if (query.cursor !== undefined && (options.rejectCursors || query.cursor !== `cursor-${page}`)) {
      return json({ type: 'urn:oea:problem:validation-failed', title: 'Invalid query', status: 400, invalidFields: ['cursor'] }, 400)
    }
    let columns = resolved()
    // a view shows its columns in its order (US-053)
    if (query.view !== undefined) {
      const view = catalog.savedViews.find((candidate) => candidate.id === query.view && candidate.available !== false)
      if (!view) {
        return json({ type: 'urn:oea:problem:validation-failed', title: 'Invalid query', status: 400, invalidFields: ['view'] }, 400)
      }
      const all = columns
      columns = view.columnOrder.map((key) => all.find((column) => column.key === key)).filter((column) => column !== undefined)
    }
    // joins: the interfaces of the applications, in their mode (US-048, US-050)
    const modes = Object.fromEntries(
      Object.entries(query)
        .filter(([name]) => name.startsWith('joinMode['))
        .map(([name, value]) => [name.slice('joinMode['.length, -1), value]),
    )
    if (Object.keys(modes).some((id) => !catalog.joinDefinitions.some((join) => join.id === id))) {
      return json({ type: 'urn:oea:problem:validation-failed', title: 'Invalid query', status: 400, invalidFields: ['joinMode'] }, 400)
    }
    const joins = catalog.joinDefinitions.map((join) => {
      const mode = modes[join.id] ?? join.defaultJoinMode ?? catalog.defaultJoinMode
      const joinColumns = join.targetColumns
        .filter((column) => column.visible !== false)
        .map((column) => {
          const key = column.field ?? 'protocol'
          return { key, label: column.displayLabel ?? (column.field ? 'Name' : 'Protocol'), customLabel: Boolean(column.displayLabel), sortable: mode === 'rows' && column.sortable !== false, filterType: 'text', ...(column.field ? {} : { propertyDefId: PROTOCOL_DEFINITION.id }) }
        })
      return { id: join.id, name: join.name, mode, columns: joinColumns }
    })
    const rowsJoin = joins.find((join) => join.mode === 'rows')
    const match = query.sort === undefined ? null : /^((?:[0-9a-f-]{36}\.|source\.|target\.)?[a-zA-Z_]+):(asc|desc)$/.exec(query.sort)
    const sortable = (key: string) =>
      columns.some((column) => column.key === key && column.sortable) ||
      joins.some((join) => join.columns.some((column) => `${join.id}.${column.key}` === key && column.sortable))
    if (query.sort !== undefined && (!match || !sortable(match[1]!))) {
      return json({ type: 'urn:oea:problem:validation-failed', title: 'Invalid query', status: 400, invalidFields: ['sort'] }, 400)
    }
    // filters like the server (design D3 of us-051-catalog-filters): text ignores case, a join
    // filter keeps entries with a matching interface and narrows the interfaces to the matching ones
    type Interface = { name: string; protocol?: string }
    const parsed = filters.map((filter) => /^([^:]+):([a-zA-Z]+)(?::(.*))?$/s.exec(filter))
    const known = (key: string) =>
      columns.some((column) => column.key === key) || joins.some((join) => join.columns.some((column) => `${join.id}.${column.key}` === key))
    if (parsed.some((match) => !match || !known(match[1]!)) || filters.length > 20) {
      return json({ type: 'urn:oea:problem:validation-failed', title: 'Invalid query', status: 400, invalidFields: ['filter'] }, 400)
    }
    const holds = (value: string | undefined, operator: string, expected: string | undefined, enumColumn: boolean) => {
      const fold = (text: string | undefined) => (enumColumn ? text : text?.toLowerCase())
      const actual = fold(value)
      const values = (expected ?? '').split(',').map((item) => fold(item.trim()))
      switch (operator) {
        case 'eq':
          return actual === fold(expected)
        case 'neq':
          return actual !== fold(expected)
        case 'contains':
          return actual?.includes(fold(expected)!) ?? false
        case 'startsWith':
          return actual?.startsWith(fold(expected)!) ?? false
        case 'in':
          return actual !== undefined && values.includes(actual)
        case 'notIn':
          return actual === undefined || !values.includes(actual)
        case 'isNull':
          return value === undefined
        default:
          return value !== undefined
      }
    }
    const or = query.filterMode === 'or'
    const primaryFilters = parsed.filter((match) => !/^[0-9a-f-]{36}\./.test(match![1]!))
    const joinFilters = parsed.filter((match) => /^[0-9a-f-]{36}\./.test(match![1]!))
    const matchesJoin = (joined: Interface) =>
      joinFilters.length === 0 ||
      (or ? joinFilters.some : joinFilters.every).call(joinFilters, (match) =>
        holds(joined[match![1]!.split('.')[1] as 'name' | 'protocol'], match![2]!, match![3], false),
      )
    const includeDeleted = query.includeDeleted === 'true'
    if (includeDeleted && !((options.me ?? ME_ARCHITECT) as { permissions: { permission: string }[] }).permissions.some((entry) => entry.permission === 'entity:restore')) {
      return json({ type: 'urn:oea:problem:forbidden', title: 'Forbidden', status: 403 }, 403)
    }
    const filtered = applications
      .filter((application) => includeDeleted || !application.deleted)
      .map((application) => ({ ...application, interfaces: (application.interfaces ?? []).filter(matchesJoin) }))
      .filter((application) => {
        const tests = [
          ...primaryFilters.map((match) => holds(valueOf(application, match![1]!), match![2]!, match![3], match![1] === 'status')),
          ...(joinFilters.length > 0 ? [application.interfaces.length > 0] : []),
        ]
        return tests.length === 0 || (or ? tests.some(Boolean) : tests.every(Boolean))
      })
    type Expanded = Application & { joined?: Interface }
    const expanded: Expanded[] = filtered.flatMap((application) =>
      rowsJoin && (application.interfaces ?? []).length > 0
        ? application.interfaces!.map((joined) => ({ ...application, joined }))
        : [{ ...application }],
    )
    const joinKey = /^[0-9a-f-]{36}\./.test(match?.[1] ?? '') ? (match![1]!.split('.')[1] as 'name' | 'protocol') : undefined
    const key = match?.[1] ?? 'name'
    const direction = match?.[2] === 'desc' ? -1 : 1
    const sorted = [...expanded].sort((a, b) => {
      const left = joinKey ? a.joined?.[joinKey]?.toLowerCase() : valueOf(a, key)?.toLowerCase()
      const right = joinKey ? b.joined?.[joinKey]?.toLowerCase() : valueOf(b, key)?.toLowerCase()
      if (left === right) {
        return a.name.toLowerCase().localeCompare(b.name.toLowerCase())
      }
      if (left === undefined) {
        return 1
      }
      if (right === undefined) {
        return -1
      }
      return direction * left.localeCompare(right)
    })
    const result = (joined: { name: string; protocol?: string }, index: number) => ({
      entityId: 100 + index,
      values: { name: joined.name, protocol: joined.protocol ?? null },
    })
    return json({
      columns,
      joins,
      rows: sorted.slice(page * pageSize, (page + 1) * pageSize).map((application) => ({
        entityId: applications.findIndex((candidate) => candidate.name === application.name) + 1,
        openIssues: application.openIssues ?? false,
        ...(application.deleted ? { deleted: true, deletedAt: application.deleted.at, version: application.deleted.version } : {}),
        values: Object.fromEntries(
          columns.map((column) => [column.key, (column as { readable?: boolean }).readable === false ? null : (valueOf(application, column.key) ?? null)]),
        ),
        joinResults: Object.fromEntries(
          joins.map((join) => [
            join.id,
            join.mode === 'rows'
              ? application.joined
                ? [result(application.joined, 0)]
                : []
              : (application.interfaces ?? []).map(result),
          ]),
        ),
      })),
      page: { page, pageSize, totalElements: sorted.length, totalPages: Math.ceil(sorted.length / pageSize) },
      nextCursor: (page + 1) * pageSize < sorted.length ? `cursor-${page + 1}` : null,
      sort: match ? { column: match[1], direction: match[2] } : null,
    })
  }
}

/** The dashboards that show a catalog, as in the answer to its deletion (US-184). */
export function catalogUse(dashboards: { name: string; scope?: 'instance' | 'personal'; canDelete?: boolean }[], more: Partial<CatalogDashboardUse> = {}): CatalogDashboardUse {
  return {
    dashboards: dashboards.map((dashboard, index) => ({
      id: `da000000-0000-4000-8000-00000000000${index + 1}`,
      name: dashboard.name,
      scope: dashboard.scope ?? 'instance',
      owner: { id: 7, displayName: 'Kurt Keller' },
      canDelete: dashboard.canDelete ?? true,
    })),
    dashboardCount: dashboards.length,
    otherPersonalDashboards: 0,
    ...more,
  }
}
