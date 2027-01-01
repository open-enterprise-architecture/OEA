import type { components } from '../../../shared/api/generated/schema'
import { api, orThrow, type ContractLocale, type Outcome } from '../../../shared/api/client'
import { fileOutcome, type CatalogFile } from '../../../shared/api/download'

export type Catalog = components['schemas']['Catalog']
export type CatalogSummary = components['schemas']['CatalogSummary']
export type CatalogCreate = components['schemas']['CatalogCreate']
export type CatalogScope = components['schemas']['CatalogScope']
export type JoinMode = components['schemas']['JoinMode']
export type CatalogColumn = components['schemas']['CatalogColumn']
export type CatalogRow = components['schemas']['CatalogRow']
export type CatalogSort = components['schemas']['CatalogSort']
export type CatalogQueryResult = components['schemas']['CatalogQueryResult']
export type CatalogColumnConfig = components['schemas']['CatalogColumnConfig']
export type CatalogSystemField = components['schemas']['CatalogSystemField']
export type CatalogJoinDefinition = components['schemas']['CatalogJoinDefinition']
export type CatalogJoinInput = components['schemas']['CatalogJoinInput']
export type CatalogQueryJoin = components['schemas']['CatalogQueryJoin']
export type CatalogJoinResult = components['schemas']['CatalogJoinResult']
export type JoinDirection = CatalogJoinInput['joinDirection']
export type CatalogSavedFilter = components['schemas']['CatalogSavedFilter']
export type CatalogSavedFilterInput = components['schemas']['CatalogSavedFilterInput']
export type CatalogFilterExpression = components['schemas']['CatalogFilterExpression']
export type CatalogFilterOperator = components['schemas']['CatalogFilterOperator']
export type CatalogFilterMode = components['schemas']['CatalogFilterMode']
export type CatalogFilterType = CatalogColumn['filterType']
export type CatalogSavedView = components['schemas']['CatalogSavedView']
export type CatalogSavedViewInput = components['schemas']['CatalogSavedViewInput']

/** The operators per filter type, in the order the filter bar offers them (US-051, catalog BR-12). */
export const FILTER_OPERATORS: Record<CatalogFilterType, CatalogFilterOperator[]> = {
  text: ['eq', 'neq', 'contains', 'startsWith', 'in', 'notIn', 'isNull', 'isNotNull'],
  enum: ['eq', 'neq', 'in', 'notIn', 'isNull', 'isNotNull'],
  boolean: ['eq', 'neq', 'isNull', 'isNotNull'],
  number: ['eq', 'neq', 'gt', 'lt', 'gte', 'lte', 'isNull', 'isNotNull'],
  date: ['eq', 'neq', 'gt', 'lt', 'gte', 'lte', 'isNull', 'isNotNull'],
}

/** At most this many filters apply to a query (US-051). */
export const MAX_FILTERS = 20

/** A filter on a column of the result: no values for `isNull`/`isNotNull`, several for `in`/`notIn`. */
export interface CatalogFilter {
  key: string
  operator: CatalogFilterOperator
  values: string[]
}

const OPERATORS = new Set<string>(Object.values(FILTER_OPERATORS).flat())

/** Whether the operator takes a list of values. */
export function takesList(operator: CatalogFilterOperator): boolean {
  return operator === 'in' || operator === 'notIn'
}

/** Whether the operator takes no value. */
export function takesNoValue(operator: CatalogFilterOperator): boolean {
  return operator === 'isNull' || operator === 'isNotNull'
}

/** The parameter form `{key}:{operator}[:{value}]` of a filter; list values are comma-separated. */
export function filterText(filter: CatalogFilter): string {
  return filter.values.length > 0 ? `${filter.key}:${filter.operator}:${filter.values.join(',')}` : `${filter.key}:${filter.operator}`
}

/** The filter of a parameter `{key}:{operator}[:{value}]`; `undefined` if it does not parse. */
export function parseFilter(text: string): CatalogFilter | undefined {
  const match = /^([^:]+):([a-zA-Z]+)(?::([\s\S]*))?$/.exec(text)
  if (!match || !OPERATORS.has(match[2]!)) {
    return undefined
  }
  const operator = match[2] as CatalogFilterOperator
  const value = match[3]
  const values = value === undefined || value === '' ? [] : takesList(operator) ? value.split(',').map((item) => item.trim()).filter(Boolean) : [value]
  if (takesNoValue(operator) ? values.length > 0 : values.length === 0) {
    return undefined
  }
  return { key: match[1]!, operator, values }
}

/** The filter of a saved expression (US-052). */
export function filterOf(expression: CatalogFilterExpression): CatalogFilter {
  const value = expression.value
  const values = Array.isArray(value) ? value.map(String) : value === undefined || value === null ? [] : [String(value)]
  return { key: expression.attributePath, operator: expression.operator, values }
}

/** The saved expression of a filter (US-052). */
export function expressionOf(filter: CatalogFilter): CatalogFilterExpression {
  if (takesNoValue(filter.operator)) {
    return { attributePath: filter.key, operator: filter.operator }
  }
  return { attributePath: filter.key, operator: filter.operator, value: takesList(filter.operator) ? filter.values : filter.values[0] }
}

/** The system fields of every entity, in the order the configuration offers them (US-047). */
export const SYSTEM_FIELDS: CatalogSystemField[] = ['name', 'description', 'externalId', 'createdAt', 'updatedAt', 'entityVersion']

/** Paging and sort of a catalog query; omitted values are the defaults of the contract. */
export interface CatalogQuery {
  page?: number
  pageSize?: number
  sort?: CatalogSort
  /** Join mode per join ID for this query only (US-050). */
  joinModes?: Record<string, JoinMode>
  /** Filters `{key}:{operator}[:{value}]` on the columns of the result (US-051). */
  filters?: string[]
  /** How the filters combine; `and` is the default. */
  filterMode?: CatalogFilterMode
  /** A saved view whose columns the result shows (US-053). */
  view?: string
  /** Deleted rows as well, marked as deleted; needs `entity:restore` (s17-deleted-entities). */
  includeDeleted?: boolean
  /** The `nextCursor` of the previous page, sent with `page` (design D6 of s9-catalog-query-performance). */
  cursor?: string
}

/** GET /catalogs: instance catalogs and the caller's personal catalogs, ordered by name (US-046). */
export async function fetchCatalogs(fetchFn: typeof fetch = fetch): Promise<CatalogSummary[]> {
  return orThrow(await api(fetchFn).get('/catalogs'))
}

/** GET /catalogs/{id}: `undefined` if the catalog does not exist or is another person's personal catalog. */
export async function fetchCatalog(id: string, fetchFn: typeof fetch = fetch): Promise<Catalog | undefined> {
  const outcome = await api(fetchFn).get('/catalogs/{id}', { path: { id } })
  if (!outcome.ok && outcome.rejection.status === 404) {
    return undefined
  }
  return orThrow(outcome)
}

/**
 * POST /catalogs with the CSRF token of the session. A taken name is the rejection
 * `catalog-name-taken`, other invalid input `validation-failed`, both with `invalidFields`.
 */
export function createCatalog(request: CatalogCreate, fetchFn: typeof fetch = fetch): Promise<Outcome<Catalog>> {
  return api(fetchFn).post('/catalogs', { body: request })
}

/**
 * PUT /catalogs/{id} with `If-Match` (US-174, design D3 of us-174-edit-in-properties-panel): name, description and scope of the catalog; its
 * columns, joins, filters and views stay. A personal catalog becomes shared, never the other way round (US-184). 422 `catalog-name-taken` names `name`, 403 a missing permission, 412 a stale version.
 */
export function updateCatalog(
  id: string,
  request: { name: string; description: string; scope: CatalogScope },
  version: number,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<Catalog>> {
  return api(fetchFn).put('/catalogs/{id}', { path: { id }, body: request, version })
}

/**
 * DELETE /catalogs/{id} with `If-Match` (US-184, design D2 of us-184-delete-catalog): for good, with the named dashboards. While a dashboard
 * that is not named shows the catalog, the rejection `catalog-in-use` (409) lists them in `shownBy`.
 */
export function deleteCatalog(
  id: string,
  version: number,
  withDashboards: string[] = [],
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<void>> {
  const query = withDashboards.length > 0 ? { deleteDashboard: withDashboards } : undefined
  return api(fetchFn).delete('/catalogs/{id}', { path: { id }, query, version })
}

/**
 * PUT /catalogs/{id}/columns with the CSRF token and `If-Match` of the catalog (US-047): the complete column list in
 * display order. Invalid columns are the rejection `validation-failed` (422) with `invalidFields`, a version changed
 * meanwhile 412.
 */
export function updateCatalogColumns(
  id: string,
  columns: CatalogColumnConfig[],
  version: number,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<Catalog>> {
  return api(fetchFn).put('/catalogs/{id}/columns', { path: { id }, body: { columns }, version })
}

/** POST /catalogs/{id}/joins: appends a join with a new ID (US-048). */
export function addCatalogJoin(id: string, join: CatalogJoinInput, version: number, fetchFn: typeof fetch = fetch): Promise<Outcome<Catalog>> {
  return api(fetchFn).post('/catalogs/{id}/joins', { path: { id }, body: join, version })
}

/** PUT /catalogs/{id}/joins/{joinId}: replaces the join and keeps its ID (US-048). */
export function updateCatalogJoin(
  id: string,
  joinId: string,
  join: CatalogJoinInput,
  version: number,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<Catalog>> {
  return api(fetchFn).put('/catalogs/{id}/joins/{joinId}', { path: { id, joinId }, body: join, version })
}

/**
 * POST /catalogs/{id}/filters: saves a filter (US-052). A taken name or an invalid expression is
 * `validation-failed` (422) with `invalidFields`, missing rights 403.
 */
export function addCatalogFilter(
  id: string,
  filter: CatalogSavedFilterInput,
  version: number,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<Catalog>> {
  return api(fetchFn).post('/catalogs/{id}/filters', { path: { id }, body: filter, version })
}

/**
 * POST /catalogs/{id}/views: saves a view (US-053). A taken name or an invalid column, filter or
 * sort is `validation-failed` (422) with `invalidFields`, missing rights 403.
 */
export function addCatalogView(id: string, view: CatalogSavedViewInput, version: number, fetchFn: typeof fetch = fetch): Promise<Outcome<Catalog>> {
  return api(fetchFn).post('/catalogs/{id}/views', { path: { id }, body: view, version })
}

/** PUT /catalogs/{id}/views/{viewId}: replaces a view and keeps its ID (US-053). */
export function updateCatalogView(
  id: string,
  viewId: string,
  view: CatalogSavedViewInput,
  version: number,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<Catalog>> {
  return api(fetchFn).put('/catalogs/{id}/views/{viewId}', { path: { id, viewId }, body: view, version })
}

/** DELETE /catalogs/{id}/views/{viewId}: removes a view (US-053). */
export function removeCatalogView(id: string, viewId: string, version: number, fetchFn: typeof fetch = fetch): Promise<Outcome<Catalog>> {
  return api(fetchFn).delete('/catalogs/{id}/views/{viewId}', { path: { id, viewId }, version })
}

/** DELETE /catalogs/{id}/filters/{filterId}: removes a saved filter (US-052). */
export function removeCatalogFilter(id: string, filterId: string, version: number, fetchFn: typeof fetch = fetch): Promise<Outcome<Catalog>> {
  return api(fetchFn).delete('/catalogs/{id}/filters/{filterId}', { path: { id, filterId }, version })
}

/** DELETE /catalogs/{id}/joins/{joinId}: removes the join (US-048). */
export function removeCatalogJoin(id: string, joinId: string, version: number, fetchFn: typeof fetch = fetch): Promise<Outcome<Catalog>> {
  return api(fetchFn).delete('/catalogs/{id}/joins/{joinId}', { path: { id, joinId }, version })
}

/**
 * GET /catalogs/{id}/query: one page of rows (US-049). A missing or foreign personal catalog is
 * the rejection with status 404, invalid paging, sort, join mode or cursor parameters
 * `validation-failed` (400) with `invalidFields`, a query above the time limit `query-timeout` (503).
 */
export function queryCatalog(
  id: string,
  query: CatalogQuery = {},
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<CatalogQueryResult>> {
  return api(fetchFn).get('/catalogs/{id}/query', {
    path: { id },
    query: {
      page: query.page,
      pageSize: query.pageSize,
      sort: query.sort ? `${query.sort.column}:${query.sort.direction}` : undefined,
      joinMode: query.joinModes,
      filter: query.filters,
      filterMode: query.filterMode === 'or' ? 'or' : undefined,
      view: query.view || undefined,
      includeDeleted: query.includeDeleted ? true : undefined,
      cursor: query.cursor || undefined,
    },
  })
}

/** The state an export of a catalog is requested with: the query without paging, and the language of the file (US-181). */
export type CatalogExportQuery = Omit<CatalogQuery, 'page' | 'pageSize' | 'cursor'> & { locale: ContractLocale }

/**
 * GET /catalogs/{id}/export: the result of the catalog as a CSV file, all rows (US-181). A foreign personal catalog is the
 * rejection with status 404, invalid parameters `validation-failed` (400), a limit of exports 429 with `Retry-After`, an
 * export above its time limit `query-timeout` (503).
 */
export async function exportCatalog(id: string, query: CatalogExportQuery, fetchFn: typeof fetch = fetch): Promise<Outcome<CatalogFile>> {
  const response = await api(fetchFn).raw('get', '/catalogs/{id}/export', {
    path: { id },
    query: {
      sort: query.sort ? `${query.sort.column}:${query.sort.direction}` : undefined,
      joinMode: query.joinModes,
      filter: query.filters,
      filterMode: query.filterMode === 'or' ? 'or' : undefined,
      view: query.view || undefined,
      includeDeleted: query.includeDeleted ? true : undefined,
      locale: query.locale,
    },
    accept: 'text/csv, application/problem+json',
  })
  return fileOutcome(response, 'catalog.csv')
}
