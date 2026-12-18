import type { components } from '../../../shared/api/generated/schema'
import { api, type Outcome } from '../../../shared/api/client'

// The history of a diagram (US-162, design D7 and D8 of us-162-diagram-co-editing): the versions per author and the operations of
// one version, in the order of their server numbers.

export type DiagramHistoryVersion = components['schemas']['DiagramHistoryVersion']
export type DiagramHistoryPage = components['schemas']['DiagramHistoryPage']
export type DiagramHistoryOperation = components['schemas']['DiagramHistoryOperation']
export type DiagramHistoryVersionDetail = components['schemas']['DiagramHistoryVersionDetail']

export type { Outcome }

/** GET /diagrams/{id}/history: newest first; `limit` 1 to 100 (default 50) and the cursor of the page before. */
export function fetchDiagramHistory(
  diagramId: string,
  options: { limit?: number; cursor?: string } = {},
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<DiagramHistoryPage>> {
  return api(fetchFn).get('/diagrams/{id}/history', { path: { id: diagramId }, query: options })
}

/** GET /diagrams/{id}/history/{versionId}: at most 1000 operations a page. */
export function fetchDiagramHistoryVersion(
  diagramId: string,
  versionId: number,
  cursor?: string,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<DiagramHistoryVersionDetail>> {
  return api(fetchFn).get('/diagrams/{id}/history/{versionId}', { path: { id: diagramId, versionId }, query: { cursor } })
}
