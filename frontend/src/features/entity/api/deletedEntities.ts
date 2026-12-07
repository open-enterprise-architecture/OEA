import type { components } from '../../../shared/api/generated/schema'
import { api, type Outcome } from '../../../shared/api/client'

// The deleted entities and their restore (REQ-159, ADR-019; design D1 and D3 of s17-deleted-entities):
// the list with its filters and cursor (SCR-068) and the restore of an entity with its cascade.

export type DeletedEntity = components['schemas']['DeletedEntity']
export type DeletedEntityPage = components['schemas']['DeletedEntityPage']
export type EntityUndeleteResult = components['schemas']['EntityUndeleteResult']

/** The input limit of the name filter (contract). */
export const DELETED_ENTITY_LIMITS = { filter: 255 }

/** The parameters of a list query. */
export interface DeletedEntityQuery {
  q?: string
  metatypeId?: string
  page?: number
  pageSize?: number
  cursor?: string
}

/**
 * GET /entities/deleted: one page of the deleted entities, newest deletion first; needs
 * `entity:restore`. A cursor of another query is 400 naming `cursor`.
 */
export function fetchDeletedEntities(query: DeletedEntityQuery, fetchFn: typeof fetch = fetch): Promise<Outcome<DeletedEntityPage>> {
  return api(fetchFn).get('/entities/deleted', {
    query: {
      q: query.q && query.q.trim().length > 0 ? query.q : undefined,
      metatypeId: query.metatypeId || undefined,
      page: query.page || undefined,
      pageSize: query.pageSize || undefined,
      cursor: query.cursor || undefined,
    },
  })
}

/**
 * POST /entities/{id}/undelete with `If-Match` (the version of the deleted entity): restores the
 * entity with what its deletion took along. 412 when it changed, 409 when it is not deleted or is a
 * connection with a deleted endpoint (`connection-not-restorable`), 403 without `entity:restore`.
 */
export function restoreDeletedEntity(entityId: number, version: number, fetchFn: typeof fetch = fetch): Promise<Outcome<EntityUndeleteResult>> {
  return api(fetchFn).post('/entities/{id}/undelete', { path: { id: entityId }, version })
}

/** What a finished restore tells the user: the names of the restored entities and of those that stayed deleted. */
export interface RestoreSummary {
  restored: string[]
  /** `reason` is `endpoint-deleted` or `parent-changed` */
  stayed: { name: string; reason: string }[]
  movedToTopLevel: string[]
}

/** The summary of a result, with the names the page knows; an unknown entity is shown as `#id`. */
export function summarize(result: EntityUndeleteResult, names: ReadonlyMap<number, string>): RestoreSummary {
  const name = (id: number) => names.get(id) ?? `#${id}`
  return {
    restored: result.restored.map(name),
    stayed: result.notRestored.map((entry) => ({ name: name(entry.entityId), reason: entry.reason })),
    movedToTopLevel: result.movedToTopLevel.map(name),
  }
}

/** What the page or the catalog shows after a restore (design D3 of s17-deleted-entities). */
export type RestoreNoticeData =
  | { kind: 'done'; name: string; summary: RestoreSummary }
  | { kind: 'stale'; name: string }
  | { kind: 'endpoint-deleted'; name: string }

/** The deleted entity a restore is asked for: its version is the `If-Match` of the restore. */
export interface RestoreTarget {
  id: number
  name: string
  version: number
  /** the name of the entity whose deletion took this one along, if any */
  deletedWith?: string
}
