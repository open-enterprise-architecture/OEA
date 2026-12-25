import { api, type Outcome } from '../../../shared/api/client'
import type { components } from '../../../shared/api/generated/schema'

// The message log (US-172, design D1 and D4 of us-172-message-log): the data problems and the recent changes.
export type DataProblem = components['schemas']['DataProblem']
export type DataProblemPage = components['schemas']['DataProblemPage']
export type RecentChange = components['schemas']['RecentChange']
export type RecentChangePage = components['schemas']['RecentChangePage']

/** The limits of the contract and of the list (design D6). */
/** `recent`: one page size for every read of the recent changes, because a cursor belongs to the page size it was made for. */
export const LOG_PAGE = { first: 50, live: 200, max: 1000, recent: 100 } as const

/** The filter of the list; at most one of the four places is set. */
export interface ProblemQuery {
  severity?: 'error' | 'warning'
  metatypeId?: string
  diagramId?: string
  solutionId?: string
  catalogId?: string
  entityId?: number
  page: number
  pageSize: number
}

/** GET /data-problems: one page of the data problems the caller may see, with the number of all. */
export function fetchDataProblems(query: ProblemQuery, fetchFn: typeof fetch = fetch, background = false): Promise<Outcome<DataProblemPage>> {
  return api(fetchFn).get('/data-problems', {
    query: {
      severity: query.severity,
      metatypeId: query.metatypeId || undefined,
      diagramId: query.diagramId,
      solutionId: query.solutionId,
      catalogId: query.catalogId,
      entityId: query.entityId,
      page: query.page,
      pageSize: query.pageSize,
    },
    background,
  })
}

/** GET /recent-changes: the latest entity versions, newest first; the cursor of the previous page leads to the next. */
export function fetchRecentChanges(cursor: string | undefined, pageSize: number, fetchFn: typeof fetch = fetch, background = false): Promise<Outcome<RecentChangePage>> {
  return api(fetchFn).get('/recent-changes', { query: { cursor, pageSize }, background })
}
