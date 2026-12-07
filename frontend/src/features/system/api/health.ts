import { api } from '../../../shared/api/client'
import type { components } from '../../../shared/api/generated/schema'

/** Overall status of the backend, generated from api/openapi.yaml (ADR-013, spec-first). */
export type HealthStatus = components['schemas']['HealthStatus']['status']

/** Reads GET /api/v1/health; any failure counts as DOWN. */
export async function fetchHealth(fetchFn: typeof fetch = fetch): Promise<HealthStatus> {
  try {
    const outcome = await api(fetchFn).get('/health')
    return outcome.ok ? outcome.value.status : 'DOWN'
  } catch {
    return 'DOWN'
  }
}
