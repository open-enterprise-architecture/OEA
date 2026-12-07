import type { components } from '../../../shared/api/generated/schema'
import { api, type Outcome } from '../../../shared/api/client'

// Deleting an entity from the repository (REQ-146, US-074; design D2 and D6 of s17-entity-delete):
// the preview of what a deletion takes along, and the deletion with its cascade.

export type EntityDeletionPreview = components['schemas']['EntityDeletionPreview']
export type EntityDeletionResult = components['schemas']['EntityDeletionResult']

/**
 * GET /entities/{id}/deletion: the name and version of the entity, its children and connections,
 * and the active solutions with deltas on them. 404 for an unknown or deleted entity, 422 for a
 * structuring aid or an automatic composition connection.
 */
export function fetchDeletionPreview(entityId: number, fetchFn: typeof fetch = fetch): Promise<Outcome<EntityDeletionPreview>> {
  return api(fetchFn).get('/entities/{id}/deletion', { path: { id: entityId } })
}

/**
 * DELETE /entities/{id} with `If-Match`: soft-deletes the entity, its children and their connections
 * and answers the IDs of everything deleted. 412 `stale-version` when the entity changed since the
 * preview, 409 `entity-blocked` for open issues, 403 without `entity:delete` (or
 * `visibility-scope:assign` for a connection of a scoping type).
 */
export function deleteEntityFromRepository(entityId: number, version: number, fetchFn: typeof fetch = fetch): Promise<Outcome<EntityDeletionResult>> {
  return api(fetchFn).delete('/entities/{id}', { path: { id: entityId }, version })
}
