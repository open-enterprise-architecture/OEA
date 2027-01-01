import type { components } from '../../../shared/api/generated/schema'
import { api, orThrow, type Outcome } from '../../../shared/api/client'
import type { Rejection } from '../../../shared/api/problem'

// Authorization roles (SCR-039, US-151; design D4, D5 of us-128-override-role-list): the built-in
// and custom roles with their permissions, the permission catalog, and creating, changing and deleting a
// custom role (US-183).

export type AuthorizationRole = components['schemas']['AuthorizationRole']
export type Permission = components['schemas']['Permission']
export type AuthorizationRoleWrite = components['schemas']['AuthorizationRoleWrite']
export type AuthorizationRoleCreate = components['schemas']['AuthorizationRoleCreate']
export type ApprovalRequest = components['schemas']['ApprovalRequest']

/**
 * The answer to a new role: `201` with the role, or `202` with the request for its administrative permissions when
 * four-eyes approval is on (US-150; the role exists, its administrative permissions wait for a second administrator).
 */
export type RoleCreated = { kind: 'created'; role: AuthorizationRole } | { kind: 'pending'; request: ApprovalRequest }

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
 * `validation-failed` (422) on `permissions`, SoD-4 on `assignableToServiceAccounts`. With four-eyes approval on,
 * administrative permissions wait for approval and the answer is 202 with the request.
 */
export async function createAuthorizationRole(
  role: AuthorizationRoleCreate,
  fetchFn: typeof fetch = fetch,
): Promise<{ ok: true; value: RoleCreated } | { ok: false; rejection: Rejection }> {
  const outcome = await api(fetchFn).post('/admin/roles', { body: role })
  if (!outcome.ok) {
    return outcome
  }
  const value = outcome.value as AuthorizationRole | ApprovalRequest
  return { ok: true, value: 'kind' in value ? { kind: 'pending', request: value } : { kind: 'created', role: value } }
}

/** The answer to a change: the role, or the request for its added administrative permissions (202); the rest applies. */
export type RoleChanged = { kind: 'changed'; role: AuthorizationRole } | { kind: 'pending'; request: ApprovalRequest }

/**
 * PUT /admin/roles/{roleId} with `If-Match`: changes a custom role for all its holders. An own role is 403, a changed
 * version 412, waiting permissions 409 `role-approval-pending`; 422 as at the creation.
 */
export async function updateAuthorizationRole(
  roleId: string,
  role: AuthorizationRoleWrite,
  version: number,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<RoleChanged>> {
  const outcome = await api(fetchFn).put('/admin/roles/{roleId}', { path: { roleId }, body: role, version })
  if (!outcome.ok) {
    return outcome
  }
  const value = outcome.value as AuthorizationRole | ApprovalRequest
  return { ok: true, value: 'kind' in value ? { kind: 'pending', request: value } : { kind: 'changed', role: value } }
}

/** DELETE /admin/roles/{roleId} with `If-Match`: deletes a custom role nothing uses (409 `role-in-use` with `usage`). */
export function deleteAuthorizationRole(roleId: string, version: number, fetchFn: typeof fetch = fetch): Promise<Outcome<void>> {
  return api(fetchFn).delete('/admin/roles/{roleId}', { path: { roleId }, version })
}
