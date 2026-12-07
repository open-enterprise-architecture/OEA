import type { components } from './generated/schema'
import { api, orThrow } from './client'
import type { Rejection } from './problem'

// Authorization roles (SCR-039, US-151; design D4, D5 of us-128-override-role-list): the built-in
// and custom roles with their permissions, the permission catalog, and creating a custom role.

export type AuthorizationRole = components['schemas']['AuthorizationRole']
export type Permission = components['schemas']['Permission']
export type AuthorizationRoleCreate = components['schemas']['AuthorizationRoleCreate']

/** GET /admin/roles: the built-in roles first, then the custom ones. */
export async function fetchAuthorizationRoles(fetchFn: typeof fetch = fetch): Promise<AuthorizationRole[]> {
  return orThrow(await api(fetchFn).get('/admin/roles'))
}

/** GET /admin/permissions: the permission catalog, with the admin-class marker. */
export async function fetchPermissions(fetchFn: typeof fetch = fetch): Promise<Permission[]> {
  return orThrow(await api(fetchFn).get('/admin/permissions'))
}

/**
 * POST /admin/roles: creates a custom role. A taken ID is 409; an unknown permission or SoD-2 is
 * `validation-failed` (422) on `permissions`, SoD-4 on `assignableToServiceAccounts`.
 */
export function createAuthorizationRole(
  role: AuthorizationRoleCreate,
  fetchFn: typeof fetch = fetch,
): Promise<{ ok: true; value: AuthorizationRole } | { ok: false; rejection: Rejection }> {
  // contract mismatch, see PR: the contract also defines 202 (ApprovalRequest), which this function has always read as a role
  return api(fetchFn).post('/admin/roles', { body: role }) as Promise<{ ok: true; value: AuthorizationRole } | { ok: false; rejection: Rejection }>
}
