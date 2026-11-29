import type { components } from './generated/schema'
import { readRejection } from './problem'
import { currentCsrfToken, type Outcome } from './session'

// The lineage query (UC-08, US-065; SCR-023): the walk over the data flows from a data object or a system.

export type LineageQuery = components['schemas']['LineageQuery']
export type LineageResult = components['schemas']['LineageResult']
export type LineageNode = components['schemas']['LineageNode']
export type LineageEdge = components['schemas']['LineageEdge']
export type LineageDirection = components['schemas']['LineageDirection']

/** The directions of the page. */
export const LINEAGE_DIRECTIONS = ['downstream', 'upstream', 'both', 'impact'] as const

/** The limits of the contract and of the page. */
export const LINEAGE_LIMITS = { depthMin: 1, depthMax: 100, depthDefault: 50, metatypes: 50, nodesDrawn: 500 }

/** POST /views/lineage/query: 404 for a start that is gone, 422 `LINEAGE_MODEL_INCOMPLETE` while the lineage model is unset. */
export async function queryLineage(request: LineageQuery, fetchFn: typeof fetch = fetch): Promise<Outcome<LineageResult>> {
  const csrfToken = currentCsrfToken()
  const response = await fetchFn('/api/v1/views/lineage/query', {
    method: 'POST',
    credentials: 'same-origin',
    headers: {
      'Content-Type': 'application/json',
      Accept: 'application/json, application/problem+json',
      ...(csrfToken ? { 'X-XSRF-TOKEN': csrfToken } : {}),
    },
    body: JSON.stringify(request),
  })
  if (response.ok) {
    return { ok: true, value: (await response.json()) as LineageResult }
  }
  return { ok: false, rejection: await readRejection(response) }
}
