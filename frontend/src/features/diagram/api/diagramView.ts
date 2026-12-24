import type { components } from '../../../shared/api/generated/schema'
import { api, orThrow, type Outcome } from '../../../shared/api/client'

// The canvas of a diagram (UC-10, US-074; design D2 of us-074-diagram-canvas): its view with the
// shapes in drawing order, the entity search of "Add existing" and the atomic save of the layout.

export type DiagramView = components['schemas']['DiagramView']
export type DiagramNote = components['schemas']['DiagramNote']
export type DiagramShape = components['schemas']['DiagramShape']
export type DiagramViewWrite = components['schemas']['DiagramViewWrite']
export type DiagramShapeWrite = components['schemas']['DiagramShapeWrite']
export type DiagramNewEntity = components['schemas']['DiagramNewEntity']
export type DiagramEntity = components['schemas']['DiagramEntity']
export type DiagramEntityPage = components['schemas']['DiagramEntityPage']
export type DiagramEntityDetails = components['schemas']['DiagramEntityDetails']
export type DiagramEntityField = components['schemas']['DiagramEntityField']
export type DiagramEntityUpdate = components['schemas']['DiagramEntityUpdate']
export type DiagramEdge = components['schemas']['DiagramEdge']
export type DiagramEdgeWrite = components['schemas']['DiagramEdgeWrite']
export type DiagramNewConnection = components['schemas']['DiagramNewConnection']
export type DiagramConnectionOffer = components['schemas']['DiagramConnectionOffer']
export type DiagramConnectionOfferList = components['schemas']['DiagramConnectionOfferList']
export type AllowedConnectionResult = components['schemas']['AllowedConnectionResult']
export type DiagramHierarchyLine = components['schemas']['DiagramHierarchyLine']
export type DiagramHierarchyLineWrite = components['schemas']['DiagramHierarchyLineWrite']
export type DiagramParentChange = components['schemas']['DiagramParentChange']
export type DiagramEntityChild = components['schemas']['DiagramEntityChild']
export type DiagramEntityChildList = components['schemas']['DiagramEntityChildList']
export type DiagramAssignments = components['schemas']['DiagramAssignments']
export type DiagramAssignment = components['schemas']['DiagramAssignment']
export type DiagramRemovedConnection = components['schemas']['DiagramRemovedConnection']
export type DiagramNConnectionCount = components['schemas']['DiagramNConnectionCount']

/** The limits of the contract (design D1 and D2 of us-074-diagram-canvas, us-074-diagram-nesting), in pt. */
export const CANVAS_LIMITS = {
  position: 100_000,
  sizeMin: 1,
  /** a container may hold many children (design D1 of us-074-diagram-nesting); the default sizes of a viewpoint stay at 2000 */
  sizeMax: 10_000,
  shapes: 2000,
  newEntities: 500,
  /** the changed entities of one save (design D2 of us-074-diagram-entity-details) */
  entityUpdates: 500,
  /** the edges of one diagram and the new connections of one save (design D2 of us-074-diagram-connections) */
  edges: 4000,
  /** the bend points of one edge */
  bendPoints: 50,
  newConnections: 500,
  /** the hierarchy lines of one diagram and the parent changes of one save (design D2 of us-074-diagram-nesting) */
  hierarchyLines: 4000,
  parentChanges: 500,
  /** the assignment connections one save removes (us-075-lane-assignments) */
  removedConnections: 500,
  /** the levels of nested shapes (a shape on the canvas is on level 1) and the children `listDiagramEntityChildren` returns */
  nesting: 10,
  children: 500,
  entityName: 255,
  entityDescription: 2000,
  search: 255,
  searchPageSize: 20,
}

/** A saved layout: the view and the version of the diagram it has now. */
export interface SavedView {
  view: DiagramView
  version: number
}

/** GET /views/diagrams/{id}: `undefined` for an unknown or deleted diagram (404). */
export async function fetchDiagramView(id: string, fetchFn: typeof fetch = fetch): Promise<DiagramView | undefined> {
  const outcome = await api(fetchFn).get('/views/diagrams/{id}', { path: { id } })
  if (!outcome.ok && outcome.rejection.status === 404) {
    return undefined
  }
  return orThrow(outcome)
}

/**
 * PUT /views/diagrams/{id} with `If-Match`: all shapes in drawing order and the new entities. A stale
 * version is 412, a faulty shape or new entity 422 with `invalidFields` and `errors`.
 */
export async function saveDiagramView(
  id: string,
  request: DiagramViewWrite,
  version: number,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<SavedView>> {
  const outcome = await api(fetchFn).put('/views/diagrams/{id}', { path: { id }, body: request, version })
  return outcome.ok ? { ok: true, value: { view: outcome.value, version: outcome.value.diagram.version } } : outcome
}

/** The parameters of the entity search. */
export interface EntitySearchQuery {
  q?: string
  /** `exact` keeps the entities whose whole name is `q`, ignoring case and spaces around it (US-171); the default keeps those that contain it */
  match?: 'contains' | 'exact'
  metatypeId?: string
  page?: number
  pageSize?: number
}

/** GET /views/diagrams/{id}/entities: the active element entities the viewpoint allows, by name. */
export function searchDiagramEntities(id: string, query: EntitySearchQuery, fetchFn: typeof fetch = fetch): Promise<Outcome<DiagramEntityPage>> {
  return api(fetchFn).get('/views/diagrams/{id}/entities', {
    path: { id },
    query: {
      q: query.q && query.q.trim().length > 0 ? query.q.trim() : undefined,
      match: query.match === 'exact' ? 'exact' : undefined,
      metatypeId: query.metatypeId || undefined,
      page: query.page || undefined,
      pageSize: query.pageSize ?? CANVAS_LIMITS.searchPageSize,
    },
  })
}

/** GET /views/diagrams/{id}/entities/{entityId}: the details of a shown entity; `undefined` for a 404. */
export async function fetchDiagramEntityDetails(
  id: string,
  entityId: number,
  fetchFn: typeof fetch = fetch,
): Promise<DiagramEntityDetails | undefined> {
  const outcome = await api(fetchFn).get('/views/diagrams/{id}/entities/{entityId}', { path: { id, entityId } })
  if (!outcome.ok && outcome.rejection.status === 404) {
    return undefined
  }
  return orThrow(outcome)
}

/** GET /views/diagrams/{id}/reference-targets: the entities a reference property may point to, by name. */
export function searchDiagramReferenceTargets(
  id: string,
  propertyDefId: string,
  term: string,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<DiagramEntityPage>> {
  return api(fetchFn).get('/views/diagrams/{id}/reference-targets', {
    path: { id },
    query: { propertyDefId, pageSize: CANVAS_LIMITS.searchPageSize, q: term.trim().length > 0 ? term.trim() : undefined },
  })
}

/**
 * GET /views/diagrams/{id}/reference-targets with `part`: the active entities of the organizational unit, role or person
 * of the organization model (and its subtypes) by name, for the assignment search (us-075-lane-assignments D6); `realizer`
 * searches the active elements of every type for "Realized by" of a data store (us-083-bpmn-data-objects D8).
 */
export function searchAssignmentTargets(
  id: string,
  part: 'org-unit' | 'role' | 'person' | 'realizer',
  term: string,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<DiagramEntityPage>> {
  return api(fetchFn).get('/views/diagrams/{id}/reference-targets', {
    path: { id },
    query: { part, pageSize: CANVAS_LIMITS.searchPageSize, q: term.trim().length > 0 ? term.trim() : undefined },
  })
}

/**
 * POST /views/diagrams/{id}/connections/query: the connections between the placed entities and the
 * other shown ones that the viewpoint allows (design D2 of us-074-diagram-connections), for the offer
 * "N connections available".
 */
export function findDiagramConnections(
  id: string,
  entityIds: number[],
  shownEntityIds: number[],
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<DiagramConnectionOfferList>> {
  return api(fetchFn).post('/views/diagrams/{id}/connections/query', { path: { id }, body: { entityIds, shownEntityIds } })
}

/**
 * GET /metamodel/allowed-connections: the connection metatypes between two metatypes, with the
 * direction they run (the source metatype is the source, the target, or both).
 */
export function fetchAllowedConnections(
  sourceMetatypeId: string,
  targetMetatypeId: string | undefined,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<AllowedConnectionResult>> {
  // without a target: the types that may start at a connection of the source type (us-066-lineage-view D4)
  return api(fetchFn).get('/metamodel/allowed-connections', {
    query: { sourceMetatypeId, targetMetatypeId: targetMetatypeId || undefined },
  })
}

/**
 * GET /views/diagrams/{id}/reference-targets with `part=n-connection`: the active entities that a connection of the
 * type may end at when it starts at a connection, by name (us-066-lineage-view D4).
 */
export function searchNConnectionTargets(
  id: string,
  connectionMetatypeId: string,
  term: string,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<DiagramEntityPage>> {
  return api(fetchFn).get('/views/diagrams/{id}/reference-targets', {
    path: { id },
    query: { part: 'n-connection', connectionMetatypeId, pageSize: CANVAS_LIMITS.searchPageSize, q: term.trim().length > 0 ? term.trim() : undefined },
  })
}

/**
 * GET /views/diagrams/{id}/entities/{entityId}/children: the direct children of an entity that are not
 * deleted, with whether the viewpoint allows them and the composition connection of the pair (design D2 of
 * us-074-diagram-nesting); at most 500, `truncated` says that there are more.
 */
export function fetchDiagramEntityChildren(
  id: string,
  entityId: number,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<DiagramEntityChildList>> {
  return api(fetchFn).get('/views/diagrams/{id}/entities/{entityId}/children', { path: { id, entityId } })
}
