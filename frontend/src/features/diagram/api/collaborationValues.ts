import { api, type Outcome } from '../../../shared/api/client'
import type { components } from '../../../shared/api/generated/schema'

export type CollaborationValueToken = components['schemas']['CollaborationValueToken']

/**
 * POST /diagrams/{id}/collaboration/values: uploads a value that is too large for a frame (design D13 of us-162-diagram-co-editing)
 * and answers a single-use token that the operation carries as `valueRef`.
 */
export function uploadCollaborationValue(
  diagramId: string,
  entityId: number,
  propertyDefId: string,
  value: string,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<CollaborationValueToken>> {
  return api(fetchFn).post('/diagrams/{id}/collaboration/values', { path: { id: diagramId }, body: { entityId, propertyDefId, value } })
}
