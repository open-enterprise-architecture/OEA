import type { components } from '../../../shared/api/generated/schema'
import type { CatalogQueryResult, CatalogSort, CatalogSummary } from '../../catalog/api/catalogs'
import type { DashboardConfig, DashboardData, DashboardSummary, WidgetData } from '../../dashboard/api/dashboards'
import type { DocumentChapter, EntityDocument, EntityDocumentList } from '../../documentation/api/entityDocumentation'
import type { DiagramView } from '../../diagram/api/diagramView'
import { api, orThrow, type ContractLocale, type Outcome } from '../../../shared/api/client'
import { fileOutcome, type CatalogFile } from '../../../shared/api/download'
import type { HistoryQuery, HistoryReader } from '../../entity/api/history'
import type { LineageDirection, LineageResult } from '../../lineage/api/lineage'
import { ENTITY_VIEW_LIMITS, type EntityConnectionPage, type EntityDetails, type EntityNameList, type EntityNameQuery } from '../../../shared/api/entityDetails'

// The portal API of the web portal (SCR-050; design D7 of s9-portal-catalogs): the shared
// catalogs and, since us-061-portal-dashboards, the dashboards read-only for readers with portal:read, and since
// us-071-portal-entity-view one entity with its connections (SCR-051) and, since us-071-portal-entity-documentation, its documentation, the names
// of mentioned entities and the OEA diagrams embedded in the chapters, and since us-071-portal-entity-lineage-history the change history
// with its versions and the data lineage of an entity.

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

/** GET /portal/catalogs/{id}/export: the CSV file of a shared catalog, all rows; 404 for a personal or unknown catalog (US-181). */
export async function exportPortalCatalog(
  id: string,
  query: { sort?: CatalogSort; locale: ContractLocale },
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<CatalogFile>> {
  const response = await api(fetchFn).raw('get', '/portal/catalogs/{id}/export', {
    path: { id },
    query: { sort: query.sort ? `${query.sort.column}:${query.sort.direction}` : undefined, locale: query.locale },
    accept: 'text/csv, application/problem+json',
  })
  return fileOutcome(response, 'catalog.csv')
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

/** GET /portal/entities/{id}/documentation: the documents of the entity, never an offered collection; 404 for an unknown or deleted entity. */
export function fetchPortalEntityDocuments(id: number, locale?: ContractLocale, fetchFn: typeof fetch = fetch): Promise<Outcome<EntityDocumentList>> {
  return api(fetchFn).get('/portal/entities/{id}/documentation', { path: { id }, query: { locale } })
}

/** GET …/documentation/{collectionId}: the document with its chapters as a flat list; no templates, no revising solution. */
export function fetchPortalEntityDocument(id: number, collectionId: string, locale?: ContractLocale, fetchFn: typeof fetch = fetch): Promise<Outcome<EntityDocument>> {
  return api(fetchFn).get('/portal/entities/{id}/documentation/{collectionId}', { path: { id, collectionId }, query: { locale } })
}

/** GET …/chapters/{chapterId}: the chapter with its content. */
export function fetchPortalDocumentChapter(
  id: number,
  collectionId: string,
  chapterId: string,
  locale?: ContractLocale,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<DocumentChapter>> {
  return api(fetchFn).get('/portal/entities/{id}/documentation/{collectionId}/chapters/{chapterId}', {
    path: { id, collectionId, chapterId },
    query: { locale },
  })
}

/** POST /portal/entity-names: the names of 1 to 200 entity and delta IDs in the current repository state (entity mentions). */
export function resolvePortalEntityNames(query: EntityNameQuery, fetchFn: typeof fetch = fetch): Promise<Outcome<EntityNameList>> {
  return api(fetchFn).post('/portal/entity-names', { body: { ids: query.ids, deltaIds: query.deltaIds } })
}

/** A diagram of the portal and a page of them, without a person (US-187). */
export type PortalDiagramSummary = components['schemas']['PortalDiagramSummary']
export type PortalDiagramPage = components['schemas']['PortalDiagramPage']

/** GET /portal/diagrams: one page of the diagrams, ordered by name; empty while the repository is not released. */
export async function fetchPortalDiagrams(page: number, pageSize: number, fetchFn: typeof fetch = fetch): Promise<PortalDiagramPage> {
  return orThrow(await api(fetchFn).get('/portal/diagrams', { query: { page, pageSize } }))
}

/** GET /portal/diagrams/{id}: the diagram of SCR-052 and of an embedded OEA diagram block; `undefined` for an unknown or deleted diagram (404). */
export async function fetchPortalDiagramView(id: string, fetchFn: typeof fetch = fetch): Promise<DiagramView | undefined> {
  const outcome = await api(fetchFn).get('/portal/diagrams/{id}', { path: { id } })
  if (!outcome.ok && outcome.rejection.status === 404) {
    return undefined
  }
  return orThrow(outcome)
}

/** The reader of the tab "History" of SCR-051 (design D3 of us-071-portal-entity-lineage-history): the portal operations, read-only. */
export function portalHistoryReader(fetchFn: typeof fetch = fetch): HistoryReader {
  return {
    history: async (id: number, query: HistoryQuery) =>
      orThrow(
        await api(fetchFn).get('/portal/entities/{id}/history', {
          path: { id },
          query: {
            from: query.from || undefined,
            to: query.to || undefined,
            actorId: query.actorId,
            page: query.page || undefined,
            pageSize: query.pageSize || undefined,
            cursor: query.cursor || undefined,
          },
        }),
      ),
    version: async (id: number, version: number) => orThrow(await api(fetchFn).get('/portal/entities/{id}/versions/{version}', { path: { id, version } })),
    compare: async (id: number, from: number, to: number) => orThrow(await api(fetchFn).get('/portal/entities/{id}/diff', { path: { id }, query: { from, to } })),
  }
}

/** GET /portal/entities/{id}/lineage: the lineage from an element; 404 for an unknown or deleted entity, 422 for a connection and `LINEAGE_MODEL_INCOMPLETE` while the lineage model is unset. */
export function queryPortalLineage(
  id: number,
  direction: LineageDirection,
  maxDepth: number,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<LineageResult>> {
  return api(fetchFn).get('/portal/entities/{id}/lineage', { path: { id }, query: { direction, maxDepth } })
}

export type PortalTree = components['schemas']['PortalTree']
export type PortalTreeFolder = components['schemas']['PortalTreeFolder']
export type PortalTreeItem = components['schemas']['PortalTreeItem']
export type PortalCatalogEntityPage = components['schemas']['PortalCatalogEntityPage']

/** GET /portal/tree: the navigation tree as the portal shows it; `root` is `null` when nothing is visible (design D1 of us-175-portal-frame). */
export async function fetchPortalTree(fetchFn: typeof fetch = fetch): Promise<PortalTree> {
  return orThrow(await api(fetchFn).get('/portal/tree'))
}

/** GET /portal/catalogs/{id}/entities: one page of the entities of a shared catalog by name (design D2 of us-175-portal-frame). */
export async function fetchPortalCatalogEntities(id: string, page: number, pageSize = 50, fetchFn: typeof fetch = fetch): Promise<PortalCatalogEntityPage> {
  return orThrow(await api(fetchFn).get('/portal/catalogs/{id}/entities', { path: { id }, query: { page, pageSize } }))
}
