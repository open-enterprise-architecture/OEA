import type { components } from './generated/schema'
import { readRejection } from './problem'
import type { Outcome } from './session'

// The details of one entity (SCR-012; change us-066-lineage-view): its values and counts, its connections of one
// type and direction, its diagram usages, the details in the state of a solution, and the entity search.

export type EntityDetails = components['schemas']['EntityDetails']
export type SolutionEntityDetails = components['schemas']['SolutionEntityDetails']
export type EntityConnectionPage = components['schemas']['EntityConnectionPage']
export type EntityConnection = components['schemas']['EntityConnection']
export type EntityDiagramUsagePage = components['schemas']['EntityDiagramUsagePage']
export type EntityDiagramUsage = components['schemas']['EntityDiagramUsage']
export type EntityConnectionCount = components['schemas']['EntityConnectionCount']
export type EntityEnd = components['schemas']['EntityEnd']
export type EntitySearchPage = components['schemas']['DiagramEntityPage']

/** The limits of the contract. */
export const ENTITY_VIEW_LIMITS = { search: 255, pageSize: 50, searchPageSize: 20 }

/** Which entity the modal shows: an entity, or in a solution also a proposed one by its delta. */
export interface EntitySubject {
  entityId?: number
  deltaId?: string
  name: string
  /** a connection has no lineage tab */
  connection?: boolean
}

const JSON_HEADERS = { Accept: 'application/json, application/problem+json' }

async function read<T>(path: string, fetchFn: typeof fetch): Promise<Outcome<T>> {
  const response = await fetchFn(path, { credentials: 'same-origin', headers: JSON_HEADERS })
  if (response.ok) {
    return { ok: true, value: (await response.json()) as T }
  }
  return { ok: false, rejection: await readRejection(response) }
}

/** GET /entities/{id}/details: 404 for an unknown entity and for a deleted one without `entity:restore`. */
export function fetchEntityDetails(id: number, fetchFn: typeof fetch = fetch): Promise<Outcome<EntityDetails>> {
  return read<EntityDetails>(`/api/v1/entities/${id}/details`, fetchFn)
}

/** GET /solutions/{id}/entity-details: the entity, or a proposed one by its delta, in the state of the solution. */
export function fetchSolutionEntityDetails(
  solutionId: string,
  subject: Pick<EntitySubject, 'entityId' | 'deltaId'>,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<SolutionEntityDetails>> {
  const query = subject.deltaId ? `deltaId=${encodeURIComponent(subject.deltaId)}` : `entityId=${subject.entityId}`
  return read<SolutionEntityDetails>(`/api/v1/solutions/${encodeURIComponent(solutionId)}/entity-details?${query}`, fetchFn)
}

/** GET /entities/{id}/connections: one page of the connections of a type and direction, in a solution with its state. */
export function listEntityConnections(
  id: number,
  metatypeId: string,
  direction: 'outgoing' | 'incoming',
  options: { page?: number; pageSize?: number; cursor?: string | null; solutionId?: string } = {},
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<EntityConnectionPage>> {
  const query = new URLSearchParams({ metatypeId, direction, pageSize: String(options.pageSize ?? ENTITY_VIEW_LIMITS.pageSize) })
  if (options.solutionId) query.set('solutionId', options.solutionId)
  if (options.page) query.set('page', String(options.page))
  if (options.cursor) query.set('cursor', options.cursor)
  return read<EntityConnectionPage>(`/api/v1/entities/${id}/connections?${query.toString()}`, fetchFn)
}

/** GET /entities/{id}/diagram-usages: one page of the diagrams that show the entity. */
export function listEntityDiagramUsages(
  id: number,
  options: { page?: number; pageSize?: number; cursor?: string | null } = {},
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<EntityDiagramUsagePage>> {
  const query = new URLSearchParams({ pageSize: String(options.pageSize ?? ENTITY_VIEW_LIMITS.pageSize) })
  if (options.page) query.set('page', String(options.page))
  if (options.cursor) query.set('cursor', options.cursor)
  return read<EntityDiagramUsagePage>(`/api/v1/entities/${id}/diagram-usages?${query.toString()}`, fetchFn)
}

/** GET /views/entities: the active element entities whose name contains the term, for the start of a lineage. */
export function searchEntities(
  term: string,
  options: { metatypeId?: string; pageSize?: number } = {},
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<EntitySearchPage>> {
  const query = new URLSearchParams({ pageSize: String(options.pageSize ?? ENTITY_VIEW_LIMITS.searchPageSize) })
  if (term.trim().length > 0) query.set('q', term.trim())
  if (options.metatypeId) query.set('metatypeId', options.metatypeId)
  return read<EntitySearchPage>(`/api/v1/views/entities?${query.toString()}`, fetchFn)
}
