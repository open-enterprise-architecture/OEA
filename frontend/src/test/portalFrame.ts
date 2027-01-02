/**
 * Test and story data for the frame of the portal (US-175): the explorer with the tree, the catalogs, the dashboards and the entities of a
 * catalog, and the properties panel, answered as the portal does for a reader who holds only `portal:read`.
 */
import type { PortalDiagramSummary, PortalTreeFolder } from '../features/portal/api/portal'
import type { DiagramView } from '../features/diagram/api/diagramView'
import type { DashboardConfig } from '../features/dashboard/api/dashboards'
import type { EntityDetails } from '../shared/api/entityDetails'
import { BILLING, CRM, DWH, SAP, sapDetails } from './entityDetails'
import { INVENTORY_ID, ME_PORTAL_READER, PORTAL_DASHBOARDS, portalEntityApi, portalDiagramPage, SHARED_CATALOGS } from './portal'

/** The entities the shared catalog "Application Inventory" lists. */
export const FRAME_ENTITIES = [
  { id: SAP, name: 'SAP ERP' },
  { id: BILLING, name: 'Billing' },
  { id: CRM, name: 'CRM System' },
  { id: DWH, name: 'DWH' },
]

const folder = (id: string, name: string, items: PortalTreeFolder['items'] = [], folders: PortalTreeFolder[] = []): PortalTreeFolder => ({ id, name, items, folders })

/** The tree of the portal: "IT Landscape" holds only the subfolder "Applications", which holds the catalog and an entity it lists. */
export const FRAME_TREE: PortalTreeFolder = folder('f1000000-0000-4000-8000-000000000000', 'Repository', [], [
  folder('f1000000-0000-4000-8000-000000000001', 'IT Landscape', [], [
    folder(
      'f1000000-0000-4000-8000-000000000002',
      'Applications',
      [
        { id: 'f2000000-0000-4000-8000-000000000001', type: 'catalog', catalogId: INVENTORY_ID, name: 'Application Inventory' },
        { id: 'f2000000-0000-4000-8000-000000000002', type: 'entity', entityId: SAP, name: 'SAP ERP' },
      ],
    ),
  ]),
])

/** Every path a reader with `portal:read` only may call (design D7 of us-175-portal-frame); everything else is refused with 403. */
const ALLOWED = [
  /^\/api\/v1\/me$/,
  /^\/api\/v1\/i18n\/[^/]+$/,
  /^\/api\/v1\/events\/stream$/,
  /^\/api\/v1\/me\/notifications(\/read)?$/,
  /^\/api\/v1\/portal\//,
  /^\/api\/v1\/(entities|catalogs|views\/dashboards)\/[^/]+\/presence$/,
  /^\/api\/v1\/rendering\/(capabilities|plantuml)$/,
]

export interface PortalFrameApiOptions {
  me?: unknown
  /** the tree of the portal; `null` when nothing is visible */
  root?: PortalTreeFolder | null
  catalogs?: unknown[]
  dashboards?: DashboardConfig[]
  diagrams?: PortalDiagramSummary[]
  /** the view of a diagram by its ID */
  diagramViews?: Record<string, DiagramView>
  /** the entities of a catalog by its ID */
  entities?: Record<string, { id: number; name: string }[]>
  details?: Record<number, EntityDetails>
  /** every path asked, with its query */
  recorded?: string[]
  /** the paths outside the operations of a portal reader that were asked, each answered with 403 */
  refused?: string[]
  /** the portal operation that answers 500 */
  failing?: 'tree' | 'catalogs' | 'diagrams' | 'dashboards' | 'entities' | 'details'
  /** the number of entities the catalog "Application Inventory" lists beyond the four above, for the pages of 50 */
  extra?: number
}

/**
 * A fake of the frame of the portal: the tree, the lists of catalogs and dashboards, the entities of a catalog in pages, and the details
 * of an entity. It calls nothing a portal reader may not call: any other path is refused with 403 and recorded in `refused`.
 */
export function portalFrameApi(options: PortalFrameApiOptions = {}): typeof fetch {
  const json = (body: unknown, status = 200) =>
    new Response(JSON.stringify(body), { status, headers: { 'Content-Type': status >= 400 ? 'application/problem+json' : 'application/json' } })
  const problem = (status: number) => json({ type: 'urn:oea:problem:validation-failed', title: 'x', status }, status)
  const catalogs = (options.catalogs ?? SHARED_CATALOGS) as { id: string }[]
  const dashboards = options.dashboards ?? PORTAL_DASHBOARDS
  const more = Array.from({ length: options.extra ?? 0 }, (_, index) => ({ id: 1000 + index, name: `Application ${String(index + 1).padStart(3, '0')}` }))
  const entities = options.entities ?? { [INVENTORY_ID]: [...FRAME_ENTITIES, ...more] }
  const details = options.details ?? Object.fromEntries(FRAME_ENTITIES.map((entity) => [entity.id, sapDetails({ id: entity.id, name: entity.name })]))
  const entityApi = portalEntityApi({ details, me: options.me ?? ME_PORTAL_READER })
  return async (input, init) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    options.recorded?.push(url.pathname + url.search)
    if (!ALLOWED.some((pattern) => pattern.test(url.pathname))) {
      options.refused?.push(url.pathname + url.search)
      return problem(403)
    }
    if (url.pathname === '/api/v1/me') return json(options.me ?? ME_PORTAL_READER)
    if (url.pathname === '/api/v1/portal/tree') return options.failing === 'tree' ? problem(500) : json({ root: options.root === undefined ? FRAME_TREE : options.root })
    if (url.pathname === '/api/v1/portal/catalogs') return options.failing === 'catalogs' ? problem(500) : json(catalogs)
    if (url.pathname === '/api/v1/portal/diagrams') return options.failing === 'diagrams' ? problem(500) : json(portalDiagramPage(options.diagrams ?? [], url.searchParams))
    const viewed = /^\/api\/v1\/portal\/diagrams\/([^/]+)$/.exec(url.pathname)
    if (viewed) return options.diagramViews?.[viewed[1]!] ? json(options.diagramViews[viewed[1]!]) : problem(404)
    if (url.pathname === '/api/v1/portal/dashboards') {
      if (options.failing === 'dashboards') return problem(500)
      return json(dashboards.map((config) => ({ id: config.id, name: config.name, description: config.description, scope: config.scope, owner: config.owner, widgetCount: config.widgets.length, canEdit: false })))
    }
    const listed = /^\/api\/v1\/portal\/catalogs\/([^/]+)\/entities$/.exec(url.pathname)
    if (listed) {
      if (options.failing === 'entities') return problem(500)
      const all = entities[listed[1]!]
      if (!all || !catalogs.some((catalog) => catalog.id === listed[1])) return problem(404)
      const page = Number(url.searchParams.get('page') ?? 0)
      const pageSize = Number(url.searchParams.get('pageSize') ?? 50)
      return json({
        items: all.slice(page * pageSize, (page + 1) * pageSize),
        page: { page, pageSize, totalElements: all.length, totalPages: Math.ceil(all.length / pageSize) },
      })
    }
    if (/^\/api\/v1\/portal\/entities\/\d+$/.test(url.pathname)) return options.failing === 'details' ? problem(500) : entityApi(input, init)
    // the stream, the notifications, the bundles of texts and the presence: nothing to show in these tests
    if (url.pathname.endsWith('/presence')) return json({ participants: [] })
    return problem(404)
  }
}

/**
 * The fake of a portal page with the frame around it (stories of SCR-050, SCR-051 and SCR-053): the tree and the entities of a catalog come
 * from {@link portalFrameApi}; the lists of catalogs and dashboards and the entity details come from `inner` when it answers them (`own`),
 * else from the frame, and everything else from `inner`.
 */
export function withPortalFrame(inner: typeof fetch, own: { lists?: boolean; entity?: boolean } = {}, frame: PortalFrameApiOptions = {}): typeof fetch {
  const around = portalFrameApi(frame)
  return (async (input, init) => {
    const path = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost').pathname
    if (path === '/api/v1/portal/tree' || /^\/api\/v1\/portal\/catalogs\/[^/]+\/entities$/.test(path)) return around(input, init)
    if (!own.lists && (path === '/api/v1/portal/catalogs' || path === '/api/v1/portal/diagrams' || path === '/api/v1/portal/dashboards')) return around(input, init)
    if (!own.entity && /^\/api\/v1\/portal\/entities\/\d+$/.test(path)) return around(input, init)
    return inner(input, init)
  }) as typeof fetch
}
