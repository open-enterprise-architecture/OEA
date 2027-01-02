import type { components } from './generated/schema'
import { api, type Outcome } from './client'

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
export type EntityNameList = components['schemas']['EntityNameList']
export type EntityNameQuery = components['schemas']['EntityNameQuery']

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

/** GET /entities/{id}/details: 404 for an unknown entity and for a deleted one without `entity:restore`. */
export function fetchEntityDetails(id: number, fetchFn: typeof fetch = fetch): Promise<Outcome<EntityDetails>> {
  return api(fetchFn).get('/entities/{id}/details', { path: { id } })
}

/** GET /solutions/{id}/entity-details: the entity, or a proposed one by its delta, in the state of the solution. */
export function fetchSolutionEntityDetails(
  solutionId: string,
  subject: Pick<EntitySubject, 'entityId' | 'deltaId'>,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<SolutionEntityDetails>> {
  return api(fetchFn).get('/solutions/{id}/entity-details', {
    path: { id: solutionId },
    query: subject.deltaId ? { deltaId: subject.deltaId } : { entityId: subject.entityId },
  })
}

/** GET /entities/{id}/connections: one page of the connections of a type and direction, in a solution with its state. */
export function listEntityConnections(
  id: number,
  metatypeId: string,
  direction: 'outgoing' | 'incoming',
  options: { page?: number; pageSize?: number; cursor?: string | null; solutionId?: string } = {},
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<EntityConnectionPage>> {
  return api(fetchFn).get('/entities/{id}/connections', {
    path: { id },
    query: {
      metatypeId,
      direction,
      pageSize: options.pageSize ?? ENTITY_VIEW_LIMITS.pageSize,
      solutionId: options.solutionId || undefined,
      page: options.page || undefined,
      cursor: options.cursor || undefined,
    },
  })
}

/** GET /entities/{id}/diagram-usages: one page of the diagrams that show the entity. */
export function listEntityDiagramUsages(
  id: number,
  options: { page?: number; pageSize?: number; cursor?: string | null } = {},
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<EntityDiagramUsagePage>> {
  return api(fetchFn).get('/entities/{id}/diagram-usages', {
    path: { id },
    query: { pageSize: options.pageSize ?? ENTITY_VIEW_LIMITS.pageSize, page: options.page || undefined, cursor: options.cursor || undefined },
  })
}

/**
 * GET /views/entities: the active element entities whose name contains the term, or equals it with `exact`; with a mandatory connection the
 * entities that can fulfil it (US-069).
 */
export function searchEntities(
  term: string,
  options: { metatypeId?: string; mandatoryConnectionId?: string; exact?: boolean; pageSize?: number; signal?: AbortSignal } = {},
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<EntitySearchPage>> {
  return api(fetchFn).get('/views/entities', {
    signal: options.signal,
    query: {
      pageSize: options.pageSize ?? ENTITY_VIEW_LIMITS.searchPageSize,
      q: term.trim().length > 0 ? term.trim() : undefined,
      metatypeId: options.metatypeId || undefined,
      mandatoryConnectionId: options.mandatoryConnectionId || undefined,
      match: options.exact ? 'exact' : undefined,
    },
  })
}

/**
 * POST /views/entities/names: the current names of 1 to 200 entity and delta IDs (design D4 of us-073-entity-mentions), in the
 * state of the solution when one is given. An ID that cannot be resolved is not in the answer.
 */
export function resolveEntityNames(query: EntityNameQuery, fetchFn: typeof fetch = fetch): Promise<Outcome<EntityNameList>> {
  return api(fetchFn).post('/views/entities/names', { body: query })
}

export type EntityPatch = components['schemas']['EntityPatch']
export type EntityPatchResult = components['schemas']['EntityPatchResult']

/** The limits of `patchEntity` (US-174). */
export const ENTITY_PATCH_LIMITS = { name: 255, description: 2000, properties: 500 }

/**
 * PATCH /entities/{id} with the version read as `If-Match` (US-174, design D1 of us-174-edit-in-properties-panel): the name, the
 * description and the values of the body as one new version. An empty value removes the value. 412 is a stale version (with
 * `currentVersion`), 409 an entity with an open issue, 422 a rejected value with `errors[]` naming `properties[i]`.
 */
export function patchEntity(id: number, body: EntityPatch, version: number, fetchFn: typeof fetch = fetch): Promise<Outcome<EntityPatchResult>> {
  return api(fetchFn).patch('/entities/{id}', { path: { id }, body, version })
}

export type EntityCreate = components['schemas']['EntityCreate']
export type EntityCreated = components['schemas']['EntityCreated']

/** POST /entities: one entity with its values and connections, all or nothing (US-069); 422 with `errors[]` per field. */
export function createEntity(body: EntityCreate, fetchFn: typeof fetch = fetch): Promise<Outcome<EntityCreated>> {
  return api(fetchFn).post('/entities', { body })
}

/** POST /connections: one connection between two entities, written at once. */
export function createConnection(connectionMetatypeId: string, sourceId: number, targetId: number, fetchFn: typeof fetch = fetch): Promise<Outcome<unknown>> {
  return api(fetchFn).post('/connections', { body: { connectionMetatypeId, sourceId, targetId } })
}
