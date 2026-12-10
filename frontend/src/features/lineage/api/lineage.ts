import type { components } from '../../../shared/api/generated/schema'
import { api, type Outcome } from '../../../shared/api/client'

// The lineage query (UC-08, US-065; SCR-023): the walk over the data flows from a data object or a system.

export type LineageQuery = components['schemas']['LineageQuery']
export type LineageResult = components['schemas']['LineageResult']
export type LineageNode = components['schemas']['LineageNode']
export type LineageEdge = components['schemas']['LineageEdge']
export type LineageDirection = components['schemas']['LineageDirection']

/** A lineage read for the given start, direction and depth, e.g. the portal operation of the tab "Lineage" of SCR-051. */
export type LineageLoader = (start: number, direction: LineageDirection, depth: number) => Promise<Outcome<LineageResult>>

/** The directions of the page. */
export const LINEAGE_DIRECTIONS = ['downstream', 'upstream', 'both', 'impact'] as const

/** The limits of the contract and of the page. */
export const LINEAGE_LIMITS = { depthMin: 1, depthMax: 100, depthDefault: 50, metatypes: 50, nodesDrawn: 500 }

/** POST /views/lineage/query: 404 for a start that is gone, 422 `LINEAGE_MODEL_INCOMPLETE` while the lineage model is unset. */
export function queryLineage(request: LineageQuery, fetchFn: typeof fetch = fetch): Promise<Outcome<LineageResult>> {
  return api(fetchFn).post('/views/lineage/query', { body: request })
}
