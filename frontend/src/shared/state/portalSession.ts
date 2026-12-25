import type { Me } from '../api/session'

/**
 * Whether the session reads the web portal and not the client: `portal:read` without `entity:read` (design D3 of us-175-portal-frame).
 * A module of its own, so that the selection can ask it without a cycle with the session.
 */
export function isPortalSession(me: Me | undefined): boolean {
  const permissions = (me?.permissions ?? []).map((entry) => entry.permission)
  return permissions.includes('portal:read') && !permissions.includes('entity:read')
}
