import type { components } from '../../../shared/api/generated/schema'
import { api, orThrow, type Outcome } from '../../../shared/api/client'

export type DashboardConfig = components['schemas']['DashboardConfig']
export type DashboardSummary = components['schemas']['DashboardSummary']
export type DashboardScope = components['schemas']['DashboardScope']
export type DashboardData = components['schemas']['DashboardData']
export type WidgetConfig = components['schemas']['WidgetConfig']
export type WidgetData = components['schemas']['WidgetData']
export type WidgetWrite = components['schemas']['WidgetWrite']
export type WidgetType = components['schemas']['WidgetType']
export type WidgetSettings = components['schemas']['WidgetSettings']
export type WidgetAggregation = components['schemas']['WidgetAggregation']
export type WidgetGroupBy = components['schemas']['WidgetGroupBy']
export type WidgetSeriesEntry = components['schemas']['WidgetSeriesEntry']
export type ChartType = NonNullable<WidgetSettings['chartType']>
export type GridPosition = components['schemas']['GridPosition']
export type LayoutPosition = components['schemas']['LayoutPosition']

/** The columns of the grid (US-060, REQ-057). */
export const GRID_COLUMNS = 12
/** The last row a widget may start in. */
export const MAX_ROW = 500
/** The tallest widget, in rows. */
export const MAX_HEIGHT = 6
/** The input limits of the contract (design D6 of us-055-dashboards). */
export const LIMITS = { name: 200, description: 1000, title: 150, content: 10000, minPageSize: 5, maxPageSize: 100, defaultPageSize: 10, unit: 20, maxGroups: 50 }

/** Why a position is not allowed: the widget leaves the grid to the right, or another limit is exceeded. */
export type PositionProblem = 'exceeds-grid' | 'out-of-range'

/**
 * Checks a position against the grid before it is sent (US-060 AC2): `col + width` is at most 13,
 * the row is 1 to 500 and the height 1 to 6. `undefined` if the position is allowed.
 */
export function positionProblem(position: GridPosition): PositionProblem | undefined {
  const { col, row, width, height } = position
  if (col < 1 || col > GRID_COLUMNS || width < 1 || row < 1 || row > MAX_ROW || height < 1 || height > MAX_HEIGHT) {
    return 'out-of-range'
  }
  return col + width > GRID_COLUMNS + 1 ? 'exceeds-grid' : undefined
}

/** Whether two positions share a cell of the grid. */
export function overlap(a: GridPosition, b: GridPosition): boolean {
  return a.col < b.col + b.width && b.col < a.col + a.width && a.row < b.row + b.height && b.row < a.row + a.height
}

/** The IDs of the widgets that overlap another widget (US-060 AC4). */
export function overlappingIds(widgets: Pick<WidgetConfig, 'id' | 'position'>[]): Set<string> {
  const found = new Set<string>()
  for (let i = 0; i < widgets.length; i++) {
    for (let j = i + 1; j < widgets.length; j++) {
      if (overlap(widgets[i]!.position, widgets[j]!.position)) {
        found.add(widgets[i]!.id)
        found.add(widgets[j]!.id)
      }
    }
  }
  return found
}

/** The row below all widgets, where a new widget is placed. */
export function nextFreeRow(widgets: Pick<WidgetConfig, 'position'>[]): number {
  return widgets.reduce((row, widget) => Math.max(row, widget.position.row + widget.position.height), 1)
}

/** GET /dashboards: the shared dashboards and the caller's own, for administrators also others' personal ones (US-055). */
export async function fetchDashboards(fetchFn: typeof fetch = fetch): Promise<DashboardSummary[]> {
  return orThrow(await api(fetchFn).get('/dashboards'))
}

/** GET /views/dashboards/{id}: `undefined` if the dashboard does not exist or is not visible (404). */
export async function fetchDashboard(id: string, fetchFn: typeof fetch = fetch): Promise<DashboardConfig | undefined> {
  const outcome = await api(fetchFn).get('/views/dashboards/{id}', { path: { id } })
  if (!outcome.ok && outcome.rejection.status === 404) {
    return undefined
  }
  return orThrow(outcome)
}

/** GET /views/dashboards/{id}/data: the data of all widgets, computed with the reader's visibility (REQ-055). */
export async function fetchDashboardData(id: string, fetchFn: typeof fetch = fetch): Promise<DashboardData> {
  return orThrow(await api(fetchFn).get('/views/dashboards/{id}/data', { path: { id } }))
}

/** GET /views/dashboards/{id}/widgets/{widgetId}/data: another page of a table widget (`page` is 0-based). */
export function fetchWidgetData(id: string, widgetId: string, page: number, fetchFn: typeof fetch = fetch): Promise<Outcome<WidgetData>> {
  return api(fetchFn).get('/views/dashboards/{id}/widgets/{widgetId}/data', { path: { id, widgetId }, query: { page } })
}

/**
 * POST /dashboards. A taken name is the rejection `dashboard-name-taken`, other invalid input
 * `validation-failed`, both 422 with `invalidFields`; a shared dashboard without `dashboard:manage` is 403.
 */
export function createDashboard(
  request: { name: string; description: string; scope: DashboardScope },
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<DashboardConfig>> {
  return api(fetchFn).post('/dashboards', { body: request })
}

/** PUT /dashboards/{id} with `If-Match`: name, description and scope (US-062 AC4). */
export function updateDashboard(
  id: string,
  request: { name: string; description: string; scope: DashboardScope },
  version: number,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<DashboardConfig>> {
  return api(fetchFn).put('/dashboards/{id}', { path: { id }, body: request, version })
}

/** DELETE /dashboards/{id} with `If-Match`: the dashboard and its widgets. */
export function deleteDashboard(id: string, version: number, fetchFn: typeof fetch = fetch): Promise<Outcome<undefined>> {
  return api(fetchFn).delete('/dashboards/{id}', { path: { id }, version })
}

/** POST /dashboards/{id}/widgets with `If-Match` (US-058, US-059). */
export function addWidget(id: string, widget: WidgetWrite, version: number, fetchFn: typeof fetch = fetch): Promise<Outcome<DashboardConfig>> {
  return api(fetchFn).post('/dashboards/{id}/widgets', { path: { id }, body: widget, version })
}

/** PUT /dashboards/{id}/widgets/{widgetId} with `If-Match`; the type does not change. */
export function updateWidget(
  id: string,
  widgetId: string,
  widget: WidgetWrite,
  version: number,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<DashboardConfig>> {
  return api(fetchFn).put('/dashboards/{id}/widgets/{widgetId}', { path: { id, widgetId }, body: widget, version })
}

/** DELETE /dashboards/{id}/widgets/{widgetId} with `If-Match`. */
export function removeWidget(id: string, widgetId: string, version: number, fetchFn: typeof fetch = fetch): Promise<Outcome<DashboardConfig>> {
  return api(fetchFn).delete('/dashboards/{id}/widgets/{widgetId}', { path: { id, widgetId }, version })
}

/** PUT /dashboards/{id}/layout with `If-Match`: the positions of 1 to 50 widgets in one request (US-060). */
export function updateLayout(id: string, positions: LayoutPosition[], version: number, fetchFn: typeof fetch = fetch): Promise<Outcome<DashboardConfig>> {
  return api(fetchFn).put('/dashboards/{id}/layout', { path: { id }, body: { positions }, version })
}
