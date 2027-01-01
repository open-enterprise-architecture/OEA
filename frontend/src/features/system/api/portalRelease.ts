import type { components } from '../../../shared/api/generated/schema'
import { api, type Outcome } from '../../../shared/api/client'

// The setting "Web portal" of SCR-038 (US-186, us-186-portal-release): whether the portal shows the repository and the sticky
// notes of its diagrams. A write sends the version it read (`ETag`, ADR-052).

export type PortalReleaseSettings = components['schemas']['PortalReleaseSettings']

export function fetchPortalRelease(fetchFn: typeof fetch = fetch): Promise<Outcome<PortalReleaseSettings>> {
  return api(fetchFn).get('/admin/settings/portal-release')
}

/** PUT with `If-Match`: 412 for a stale version. */
export function updatePortalRelease(
  setting: { repositoryReleased: boolean; notesReleased: boolean },
  version: number,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<PortalReleaseSettings>> {
  return api(fetchFn).put('/admin/settings/portal-release', { body: setting, version })
}
