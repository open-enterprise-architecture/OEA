import type { components } from '../../../shared/api/generated/schema'
import { api, orThrow, type Outcome } from '../../../shared/api/client'

// Diagrams as objects (UC-10, US-074; design D2 and D8 of us-074-diagrams): the list with its
// name filter and cursor (SCR-067), one diagram, and creating, renaming, deleting and restoring it.

export type Diagram = components['schemas']['Diagram']
export type DeletedDiagram = components['schemas']['DeletedDiagram']
export type DiagramPage = components['schemas']['DiagramPage']
export type DeletedDiagramPage = components['schemas']['DeletedDiagramPage']
export type DiagramViewpoint = components['schemas']['DiagramViewpoint']
export type DiagramViewpointChanged = components['schemas']['DiagramViewpointChanged']

/** The input limits of the contract (design D2 of us-074-diagrams). */
export const DIAGRAM_LIMITS = { name: 200, description: 2000, filter: 200 }

/** The parameters of a list query. */
export interface DiagramQuery {
  q?: string
  page?: number
  pageSize?: number
  cursor?: string
}

function pageQuery(query: DiagramQuery) {
  return {
    q: query.q && query.q.trim().length > 0 ? query.q : undefined,
    page: query.page || undefined,
    pageSize: query.pageSize || undefined,
    cursor: query.cursor || undefined,
  }
}

/** GET /diagrams: one page of the diagrams that are not deleted; a cursor of another query is 400 naming `cursor`. */
export function fetchDiagrams(query: DiagramQuery, fetchFn: typeof fetch = fetch): Promise<Outcome<DiagramPage>> {
  return api(fetchFn).get('/diagrams', { query: pageQuery(query) })
}

/** GET /diagrams/deleted: one page of the deleted diagrams; needs `entity:restore`. */
export function fetchDeletedDiagrams(query: DiagramQuery, fetchFn: typeof fetch = fetch): Promise<Outcome<DeletedDiagramPage>> {
  return api(fetchFn).get('/diagrams/deleted', { query: pageQuery(query) })
}

/** GET /diagrams/{id}: `undefined` for an unknown or deleted diagram (404). */
export async function fetchDiagram(id: string, fetchFn: typeof fetch = fetch): Promise<Diagram | undefined> {
  const outcome = await api(fetchFn).get('/diagrams/{id}', { path: { id } })
  if (!outcome.ok && outcome.rejection.status === 404) {
    return undefined
  }
  return orThrow(outcome)
}

/** POST /diagrams. A taken name is 422 `diagram-name-taken`, other invalid input `validation-failed`, both with `invalidFields`. */
export function createDiagram(
  request: { name: string; description: string | null; viewpointId: string },
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<Diagram>> {
  return api(fetchFn).post('/diagrams', { body: request })
}

/** PUT /diagrams/{id} with `If-Match`: name and description; the viewpoint changes only through {@link changeDiagramViewpoint}. */
export function updateDiagram(
  id: string,
  request: { name: string; description: string | null },
  version: number,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<Diagram>> {
  return api(fetchFn).put('/diagrams/{id}', { path: { id }, body: request, version })
}

/**
 * PUT /diagrams/{id}/viewpoint with `If-Match` (design D1 of us-074-diagram-viewpoint-change): the viewpoint is
 * changed at once; the answer is the diagram with the number of its conflicts. 422 names `viewpointId`, 412 is a
 * stale version.
 */
export function changeDiagramViewpoint(
  id: string,
  viewpointId: string,
  version: number,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<DiagramViewpointChanged>> {
  return api(fetchFn).put('/diagrams/{id}/viewpoint', { path: { id }, body: { viewpointId }, version })
}

/** DELETE /diagrams/{id} with `If-Match`: the diagram is marked deleted and can be restored. */
export function deleteDiagram(id: string, version: number, fetchFn: typeof fetch = fetch): Promise<Outcome<undefined>> {
  return api(fetchFn).delete('/diagrams/{id}', { path: { id }, version })
}

/** POST /diagrams/{id}/restore with `If-Match` (the version of the deleted diagram); needs `entity:restore`. */
export function restoreDiagram(id: string, version: number, fetchFn: typeof fetch = fetch): Promise<Outcome<Diagram>> {
  return api(fetchFn).post('/diagrams/{id}/restore', { path: { id }, version })
}
