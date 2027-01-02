/** Test and story data for the portal pages (SCR-050, SCR-053; s9-portal-catalogs, us-061-portal-dashboards). */
import type { DashboardConfig } from '../features/dashboard/api/dashboards'
import { APPLICATIONS, CATALOGS, ME_ARCHITECT, type Application } from './catalogs'
import { entityViewApi, lineageChain, SAP, sapDetails, TYPE_SYSTEM, type EntityViewApiOptions } from './entityDetails'
import { historyApi } from './history'
import type { LineageResult } from '../features/lineage/api/lineage'
import { crmChapters, DOC_COLLECTION, type FakeChapter } from './documentation'
import type { PortalDiagramPage, PortalDiagramSummary } from '../features/portal/api/portal'
import type { DiagramView } from '../features/diagram/api/diagramView'
import { BAR_WIDGET, BROKEN_WIDGET, dashboard, FILLED_DASHBOARD, INVALID_WIDGET, KPI_AND_CHARTS_DASHBOARD, KPI_WIDGET, PERSONAL_DASHBOARD, PIE_WIDGET, position, TABLE_WIDGET, widgetData } from './dashboards'

function me(displayName: string, permissions: string[]) {
  return {
    principal: { principalType: 'person', id: 9, displayName },
    mfaSatisfied: true,
    spellChecking: { enabled: true, styleHints: true, language: null },
    roles: [],
    permissions: permissions.map((permission) => ({ permission, grantedBy: [] })),
    csrfToken: 'csrf-portal',
  }
}

export const ME_PORTAL_READER = me('Petra', ['portal:read'])
export { ME_ARCHITECT }

/** The shared catalogs of the portal; the personal catalog of CATALOGS is never listed. */
export const SHARED_CATALOGS = CATALOGS.filter((catalog) => catalog.scope === 'instance')

export const INVENTORY_ID = SHARED_CATALOGS[0]!.id

/**
 * A fake of the portal API: `/me`, the list of shared catalogs and their query with sort and
 * paging over `applications` (columns "Name" and "Status"). `recorded` receives the paths;
 * `failing` answers the list with 500.
 */
export function portalApi(
  applications: Application[] = APPLICATIONS,
  options: {
    me?: unknown
    catalogs?: unknown[]
    recorded?: string[]
    failing?: boolean
    pageSize?: number
    /** Rejects every cursor with 400 `cursor`, as after a restart of the backend. */
    rejectCursors?: boolean
    /** The reader may not see the status (us-126-role-restricted-enforcement). */
    statusUnreadable?: boolean
  } = {},
): typeof fetch {
  const catalogs = (options.catalogs ?? SHARED_CATALOGS) as { id: string }[]
  const json = (body: unknown, status = 200, contentType = 'application/json') =>
    new Response(JSON.stringify(body), { status, headers: { 'Content-Type': contentType } })
  const problem = (status: number, title: string, invalidFields?: string[]) =>
    json({ type: 'urn:oea:problem:validation-failed', title, status, invalidFields }, status, 'application/problem+json')
  return async (input) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    options.recorded?.push(url.pathname + url.search)
    if (url.pathname === '/api/v1/me') {
      return json(options.me ?? ME_PORTAL_READER)
    }
    if (url.pathname === '/api/v1/portal/catalogs') {
      return options.failing ? problem(500, 'Internal error') : json(catalogs)
    }
    const exported = /^\/api\/v1\/portal\/catalogs\/([^/]+)\/export$/.exec(url.pathname)
    if (exported) {
      return catalogs.some((catalog) => catalog.id === exported[1])
        ? new Response('\uFEFFName,Status\r\n', {
            headers: { 'Content-Type': 'text/csv', 'Content-Disposition': 'attachment; filename="application-inventory-2026-12-30.csv"' },
          })
        : problem(404, 'Not found')
    }
    const match = /^\/api\/v1\/portal\/catalogs\/([^/]+)\/query$/.exec(url.pathname)
    if (match) {
      if (!catalogs.some((catalog) => catalog.id === match[1])) {
        return problem(404, 'Not found')
      }
      const sort = url.searchParams.get('sort')
      const sortMatch = sort ? /^(name|status):(asc|desc)$/.exec(sort) : null
      if (sort && !sortMatch) {
        return problem(400, 'Invalid query', ['sort'])
      }
      const pageSize = Number(url.searchParams.get('pageSize') ?? options.pageSize ?? 50)
      const page = Number(url.searchParams.get('page') ?? 0)
      const cursor = url.searchParams.get('cursor')
      if (cursor !== null && (options.rejectCursors || cursor !== `cursor-${page}`)) {
        return problem(400, 'Invalid query', ['cursor'])
      }
      const rows = [...applications]
      if (sortMatch) {
        const key = sortMatch[1] as 'name' | 'status'
        rows.sort((a, b) => (a[key] ?? '').localeCompare(b[key] ?? ''))
        if (sortMatch[2] === 'desc') {
          rows.reverse()
        }
      } else {
        rows.sort((a, b) => a.name.localeCompare(b.name))
      }
      const slice = rows.slice(page * pageSize, (page + 1) * pageSize)
      return json({
        columns: [
          { key: 'name', label: 'Name', sortable: true, filterType: 'text' },
          options.statusUnreadable
            ? { key: 'status', label: 'Status', sortable: false, readable: false, filterType: 'enum', enumValues: ['active', 'planned'] }
            : { key: 'status', label: 'Status', sortable: true, filterType: 'enum', enumValues: ['active', 'planned'] },
        ],
        rows: slice.map((application, index) => ({
          entityId: page * pageSize + index + 1,
          values: { name: application.name, status: options.statusUnreadable ? null : (application.status ?? null) },
          joinResults: {},
        })),
        joins: [],
        page: { page, pageSize, totalElements: rows.length, totalPages: Math.ceil(rows.length / pageSize) },
        nextCursor: (page + 1) * pageSize < rows.length ? `cursor-${page + 1}` : null,
        sort: sortMatch ? { column: sortMatch[1], direction: sortMatch[2] } : null,
      })
    }
    throw new TypeError(`no route for ${url.pathname}`)
  }
}

/** One page of the list of diagrams, as `GET /portal/diagrams` answers it. */
export function portalDiagramPage(diagrams: PortalDiagramSummary[], query: URLSearchParams): PortalDiagramPage {
  const page = Number(query.get('page') ?? 0)
  const pageSize = Number(query.get('pageSize') ?? 50)
  return {
    items: diagrams.slice(page * pageSize, (page + 1) * pageSize),
    page: { page, pageSize, totalElements: diagrams.length, totalPages: Math.ceil(diagrams.length / pageSize) },
  }
}

/** The dashboards the portal fake lists by default: two shared ones and the reader's own personal one. */
export const PORTAL_DASHBOARDS: DashboardConfig[] = [
  FILLED_DASHBOARD,
  { ...KPI_AND_CHARTS_DASHBOARD, id: 'd0000000-0000-4000-8000-000000000012', name: 'Portfolio Health' },
  PERSONAL_DASHBOARD,
].map((config) => ({ ...config, canEdit: false }))
export const PORTAL_DASHBOARD = PORTAL_DASHBOARDS[0]!

/** The dashboard of the screen image SCR-053: a KPI, a table, a bar chart and a pie chart. */
export const PORTAL_OVERVIEW = dashboard({
  id: 'd0000000-0000-4000-8000-000000000010',
  name: 'IT Investment Planning',
  canEdit: false,
  widgets: [
    { ...KPI_WIDGET, position: position(1, 1, 4, 3) },
    { ...TABLE_WIDGET, position: position(5, 1, 8, 3) },
    { ...BAR_WIDGET, position: position(1, 4, 6, 3) },
    { ...PIE_WIDGET, position: position(7, 4, 6, 3) },
  ],
})

/** A dashboard with a widget that fails next to ones that work (the aggregation no longer fits, the catalog is gone). */
export const PORTAL_FAILING = dashboard({
  id: 'd0000000-0000-4000-8000-000000000011',
  name: 'Portfolio Health',
  canEdit: false,
  widgets: [
    { ...KPI_WIDGET, position: position(1, 1, 4, 2) },
    { ...INVALID_WIDGET, position: position(5, 1, 4, 2) },
    { ...BROKEN_WIDGET, position: position(9, 1, 4, 2) },
  ],
})

/**
 * A fake of the portal dashboard API on top of {@link portalApi}: the list, the configuration, the
 * data and the data of one widget of `dashboards`, always with `canEdit: false`. Every read of the
 * data carries a later `generatedAt`, so a refresh can be seen. `recorded` receives all paths.
 */
export function portalDashboardApi(
  options: {
    me?: unknown
    dashboards?: DashboardConfig[]
    recorded?: string[]
    /** the diagrams of the list; default none */
    diagrams?: PortalDiagramSummary[]
    /** Answers the list of diagrams with 500 from the n-th read on (1-based). */
    failingDiagramsFrom?: number
    /** Answers the list of dashboards with 500. */
    failingDashboards?: boolean
    /** Answers the list of catalogs with 500. */
    failingCatalogs?: boolean
    /** The shared catalogs the fake lists (default: all). */
    catalogs?: unknown[]
    /** Answers the data of a dashboard with 500 from the n-th read on (1-based). */
    failingDataFrom?: number
    restricted?: boolean
  } = {},
): typeof fetch {
  const dashboards = options.dashboards ?? PORTAL_DASHBOARDS
  const catalogsApi = portalApi(undefined, { me: options.me, failing: options.failingCatalogs, catalogs: options.catalogs })
  const json = (body: unknown, status = 200) =>
    new Response(JSON.stringify(body), { status, headers: { 'Content-Type': status >= 400 ? 'application/problem+json' : 'application/json' } })
  const problem = (status: number, title: string) => json({ type: 'urn:oea:problem:not-found', title, status }, status)
  let reads = 0
  let diagramReads = 0
  return async (input, init) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    options.recorded?.push(url.pathname + url.search)
    if (url.pathname === '/api/v1/portal/diagrams') {
      diagramReads += 1
      return options.failingDiagramsFrom !== undefined && diagramReads >= options.failingDiagramsFrom ? problem(500, 'Internal error') : json(portalDiagramPage(options.diagrams ?? [], url.searchParams))
    }
    if (url.pathname === '/api/v1/portal/dashboards') {
      return options.failingDashboards
        ? problem(500, 'Internal error')
        : json(
            dashboards.map((config) => ({
              id: config.id,
              name: config.name,
              description: config.description,
              scope: config.scope,
              owner: config.owner,
              widgetCount: config.widgets.length,
              canEdit: false,
            })),
          )
    }
    const match = /^\/api\/v1\/portal\/dashboards\/([^/]+)(?:\/(data)|\/widgets\/([^/]+)\/data)?$/.exec(url.pathname)
    if (match) {
      const found = dashboards.find((config) => config.id === match[1])
      if (!found) {
        return problem(404, 'Not found')
      }
      if (match[2]) {
        reads += 1
        if (options.failingDataFrom !== undefined && reads >= options.failingDataFrom) {
          return problem(500, 'Internal error')
        }
        return json({
          dashboardId: found.id,
          generatedAt: new Date(Date.UTC(2026, 10, 19, 10, reads, 0)).toISOString(),
          widgets: found.widgets.map((widget) => widgetData(widget, 0, options.restricted)),
        })
      }
      if (match[3]) {
        const widget = found.widgets.find((candidate) => candidate.id === match[3])
        return widget ? json(widgetData(widget, Number(url.searchParams.get('page') ?? 0), options.restricted)) : problem(404, 'Not found')
      }
      return json({ ...found, canEdit: false })
    }
    return catalogsApi(input, init)
  }
}

/**
 * A fake of the portal entity operations (SCR-051; us-071-portal-entity-view) on top of {@link entityViewApi}: the details
 * and the connections of `details` and `connections`, answered as the portal does, for the reader `me` (default: a
 * portal reader). A deleted entity is not in `details`, so it answers 404. `recorded` receives all paths.
 */
export function portalEntityApi(options: Omit<EntityViewApiOptions, 'recorded'> & { recorded?: string[] } = {}): typeof fetch {
  const { recorded, me: reader, ...rest } = options
  const inner = entityViewApi({ ...rest, me: reader ?? ME_PORTAL_READER })
  return async (input, init) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    recorded?.push(url.pathname + url.search)
    const portal = /^\/api\/v1\/portal\/entities\/(\d+)(\/connections)?$/.exec(url.pathname)
    if (!portal) return inner(input, init)
    const path = `/api/v1/entities/${portal[1]}${portal[2] ?? '/details'}${url.search}`
    return inner(new URL(path, 'http://localhost').href, init)
  }
}

/** The portal documents of {@link portalDocumentationApi}: the collection of the document of "SAP ERP". */
export const PORTAL_DOCUMENT = DOC_COLLECTION
export const PORTAL_DOCUMENT_SECOND = 'e1000000-0000-4000-8000-000000000002'

export interface PortalDocumentationApiOptions {
  recorded?: string[]
  me?: unknown
  /** the chapters of the first document; default the chapters of the CRM document */
  chapters?: FakeChapter[]
  /** the entity has no document */
  noDocuments?: boolean
  /** the entity has a second document with one chapter */
  secondDocument?: boolean
  /** names of the entity mentions by ID; an ID that is not here is left out of the answer, as a deleted entity */
  names?: Record<number, string>
  /** the views of the OEA diagrams by ID; an ID that is not here answers 404 */
  diagrams?: Record<string, DiagramView>
  /** a PlantUML server is configured */
  plantuml?: boolean
  /** the entity of the page; default "SAP ERP" */
  entity?: number
}

const SECOND_CHAPTER = 'f2000000-0000-4000-8000-000000000001'

/**
 * A fake of the portal documentation operations (SCR-051; us-071-portal-entity-documentation) on top of {@link portalEntityApi}:
 * the documents of the entity, the document, a chapter, the names of mentions, the view of an OEA diagram and the rendering
 * capabilities and PlantUML. Any other path answers 500, so that a spec fails on a request that is none of these; `recorded`
 * receives all paths.
 */
export function portalDocumentationApi(options: PortalDocumentationApiOptions = {}): typeof fetch {
  const entity = options.entity ?? SAP
  const chapters = options.chapters ?? crmChapters()
  const inner = portalEntityApi({ details: { [entity]: sapDetails({ id: entity }) }, recorded: options.recorded })
  const json = (body: unknown, status = 200) =>
    new Response(JSON.stringify(body), { status, headers: { 'Content-Type': status >= 400 ? 'application/problem+json' : 'application/json' } })
  const notFound = () => json({ type: 'urn:oea:problem:not-found', title: 'Not found', status: 404 }, 404)
  const written = (content: string) => /\S/.test(content)
  const node = (chapter: FakeChapter) => ({
    id: chapter.id,
    parentId: chapter.parentId,
    position: chapter.position,
    title: chapter.title,
    alias: chapter.alias,
    written: written(chapter.content),
    version: chapter.version,
    templateId: chapter.templateId,
    prompt: chapter.prompt,
  })
  const second: FakeChapter = { id: SECOND_CHAPTER, parentId: null, position: 0, title: 'Overview', alias: null, content: 'The second document.', version: 1, templateId: null, prompt: null, versions: [] }
  const documents = options.noDocuments
    ? []
    : [
        { id: PORTAL_DOCUMENT, name: 'Arc42 Architecture', chapters },
        ...(options.secondDocument ? [{ id: PORTAL_DOCUMENT_SECOND, name: 'Runbook', chapters: [second] }] : []),
      ]
  return async (input, init) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    const path = url.pathname
    const method = (init?.method ?? 'GET').toUpperCase()
    if (path === '/api/v1/rendering/capabilities') {
      options.recorded?.push(path + url.search)
      return json({ documentCollaboration: false, plantuml: options.plantuml ?? false, drawioEditorUrl: null, drawioEntitySearch: false, spellChecking: false })
    }
    if (path === '/api/v1/rendering/plantuml' && method === 'POST') {
      options.recorded?.push(path)
      return new Response('<svg xmlns="http://www.w3.org/2000/svg" data-testid="plantuml-drawn"><text>drawn</text></svg>', { status: 200, headers: { 'Content-Type': 'image/svg+xml' } })
    }
    if (path === '/api/v1/portal/entity-names' && method === 'POST') {
      options.recorded?.push(path)
      const body = JSON.parse(String(init?.body)) as { ids?: number[] }
      return json({ entities: (body.ids ?? []).filter((id) => options.names?.[id] !== undefined).map((id) => ({ id, name: options.names![id] })), deltas: [] })
    }
    const diagram = /^\/api\/v1\/portal\/diagrams\/([^/]+)$/.exec(path)
    if (diagram) {
      options.recorded?.push(path)
      const view = options.diagrams?.[diagram[1]!]
      return view ? json(view) : notFound()
    }
    const docs = new RegExp(`^/api/v1/portal/entities/${entity}/documentation(?:/([^/]+)(?:/chapters/([^/]+))?)?$`).exec(path)
    if (docs) {
      options.recorded?.push(path + url.search)
      if (docs[1] === undefined) {
        return json({
          entityId: entity,
          documents: documents.map((entry) => ({
            collectionId: entry.id,
            collectionName: entry.name,
            progress: { written: entry.chapters.filter((chapter) => written(chapter.content)).length, total: entry.chapters.length },
            readOnly: false,
            readOnlyReason: null,
          })),
          offered: [],
        })
      }
      const found = documents.find((entry) => entry.id === docs[1])
      if (!found) return notFound()
      if (docs[2] === undefined) {
        return json({
          entityId: entity,
          collectionId: found.id,
          collectionName: found.name,
          version: 1,
          readOnly: false,
          readOnlyReason: null,
          progress: { written: found.chapters.filter((chapter) => written(chapter.content)).length, total: found.chapters.length },
          chapters: found.chapters.map(node),
          availableTemplates: [],
          revisedIn: [],
        })
      }
      const chapter = found.chapters.find((entry) => entry.id === docs[2])
      return chapter ? json({ ...node(chapter), documentVersion: 1, content: chapter.content }) : notFound()
    }
    return inner(input, init)
  }
}

export interface PortalHistoryLineageApiOptions extends Omit<EntityViewApiOptions, 'recorded' | 'lineage' | 'lineageRejection'> {
  recorded?: string[]
  /** the entities of the history fake; by default CRM System with the ID of "SAP ERP" */
  history?: Parameters<typeof historyApi>[0]
  /** the lineage of the entity; by default the chain SAP ERP, DWH and BI Tool from "SAP ERP" */
  lineage?: LineageResult
  /** the answer of the lineage instead of a result */
  lineageRejection?: { status: number; invalidFields?: string[]; errors?: { field: string; code: string; message: string }[] }
}

/**
 * A fake of the portal operations of the tabs "History" and "Lineage" of SCR-051 (us-071-portal-entity-lineage-history) on top of
 * {@link portalEntityApi}: the history, the version and the diff of the history fake of SCR-026 under `/portal/entities/{id}`, and
 * the lineage of the entity from `lineage` with the queries recorded in `lineageQueries`. A path outside `/portal`, `/me` and `/i18n`
 * is not answered, so that a page reading the work area fails.
 */
export function portalHistoryLineageApi(options: PortalHistoryLineageApiOptions = {}) {
  const { history: historyOptions, lineage, lineageRejection, recorded, ...rest } = options
  const outer = portalEntityApi({ details: { [SAP]: sapDetails() }, ...rest, recorded })
  const inner = historyApi({ ...historyOptions, me: historyOptions?.me ?? ME_PORTAL_READER })
  const lineageQueries: URLSearchParams[] = []
  const fetchFn: typeof fetch = async (input, init) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    const history = /^\/api\/v1\/portal\/entities\/(\d+)\/(history|versions\/\d+|diff)$/.exec(url.pathname)
    if (history) {
      recorded?.push(url.pathname + url.search)
      return inner.fetch(new URL(`/api/v1/entities/${history[1]}/${history[2]}${url.search}`, 'http://localhost').href, init)
    }
    const walk = /^\/api\/v1\/portal\/entities\/(\d+)\/lineage$/.exec(url.pathname)
    if (walk) {
      recorded?.push(url.pathname + url.search)
      lineageQueries.push(url.searchParams)
      if (lineageRejection) {
        return new Response(JSON.stringify({ type: 'urn:oea:problem:validation-failed', title: 'x', ...lineageRejection }), {
          status: lineageRejection.status,
          headers: { 'Content-Type': 'application/problem+json' },
        })
      }
      const result = lineage ?? lineageChain({ start: { id: Number(walk[1]), name: 'SAP ERP', metatypeId: TYPE_SYSTEM.id } })
      return new Response(JSON.stringify(result), { status: 200, headers: { 'Content-Type': 'application/json' } })
    }
    return outer(input, init)
  }
  return Object.assign(fetchFn, { history: inner, lineageQueries })
}
