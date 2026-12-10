import type { CatalogQueryResult, CatalogSort, CatalogSummary } from '../../catalog/api/catalogs'
import type { DashboardConfig, DashboardData, DashboardSummary, WidgetData } from '../../dashboard/api/dashboards'
import { api, orThrow, type Outcome } from '../../../shared/api/client'
import { ENTITY_VIEW_LIMITS, type EntityConnectionPage, type EntityDetails } from '../../../shared/api/entityDetails'

// The portal API of the web portal (SCR-050; design D7 of s9-portal-catalogs): the shared
// catalogs and, since us-061-portal-dashboards, the dashboards read-only for readers with portal:read, and since
// us-071-portal-entity-view one entity with its connections (SCR-051).

/** Paging and sort of a portal query. */
export interface PortalQuery {
  page?: number
  pageSize?: number
  sort?: CatalogSort
  /** The `nextCursor` of the previous page, sent with `page` (design D6 of s9-catalog-query-performance). */
  cursor?: string
}

/** GET /portal/catalogs: the shared catalogs, ordered by name. */
export async function fetchPortalCatalogs(fetchFn: typeof fetch = fetch): Promise<CatalogSummary[]> {
  return orThrow(await api(fetchFn).get('/portal/catalogs'))
}

/** GET /portal/catalogs/{id}/query: one page of a shared catalog; 404 for a personal or unknown catalog. */
export function queryPortalCatalog(
  id: string,
  query: PortalQuery = {},
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<CatalogQueryResult>> {
  return api(fetchFn).get('/portal/catalogs/{id}/query', {
    path: { id },
    query: {
      page: query.page,
      pageSize: query.pageSize,
      sort: query.sort ? `${query.sort.column}:${query.sort.direction}` : undefined,
      cursor: query.cursor || undefined,
    },
  })
}

/** GET /portal/dashboards: the shared dashboards and the caller's own personal ones, ordered by name (US-061). */
export async function fetchPortalDashboards(fetchFn: typeof fetch = fetch): Promise<DashboardSummary[]> {
  return orThrow(await api(fetchFn).get('/portal/dashboards'))
}

/** GET /portal/dashboards/{id}: `undefined` if the dashboard does not exist or is not visible in the portal (404). */
export async function fetchPortalDashboard(id: string, fetchFn: typeof fetch = fetch): Promise<DashboardConfig | undefined> {
  const outcome = await api(fetchFn).get('/portal/dashboards/{id}', { path: { id } })
  if (!outcome.ok && outcome.rejection.status === 404) {
    return undefined
  }
  return orThrow(outcome)
}

/** GET /portal/dashboards/{id}/data: the data of all widgets, computed with the reader's visibility. */
export async function fetchPortalDashboardData(id: string, fetchFn: typeof fetch = fetch): Promise<DashboardData> {
  return orThrow(await api(fetchFn).get('/portal/dashboards/{id}/data', { path: { id } }))
}

/** GET /portal/dashboards/{id}/widgets/{widgetId}/data: another page of a table widget (`page` is 0-based). */
export function fetchPortalWidgetData(
  id: string,
  widgetId: string,
  page: number,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<WidgetData>> {
  return api(fetchFn).get('/portal/dashboards/{id}/widgets/{widgetId}/data', { path: { id, widgetId }, query: { page } })
}

/** GET /portal/entities/{id}: one entity of the current repository state (SCR-051); 404 for an unknown or a deleted one. */
export function fetchPortalEntity(id: number, fetchFn: typeof fetch = fetch): Promise<Outcome<EntityDetails>> {
  return api(fetchFn).get('/portal/entities/{id}', { path: { id } })
}

/** GET /portal/entities/{id}/connections: one page of the connections of a type and direction (SCR-051). */
export function listPortalEntityConnections(
  id: number,
  metatypeId: string,
  direction: 'outgoing' | 'incoming',
  options: { page?: number; pageSize?: number; cursor?: string | null } = {},
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<EntityConnectionPage>> {
  return api(fetchFn).get('/portal/entities/{id}/connections', {
    path: { id },
    query: {
      metatypeId,
      direction,
      pageSize: options.pageSize ?? ENTITY_VIEW_LIMITS.pageSize,
      page: options.page || undefined,
      cursor: options.cursor || undefined,
    },
  })
}
