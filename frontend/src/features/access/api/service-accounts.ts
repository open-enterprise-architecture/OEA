import type { components } from '../../../shared/api/generated/schema'
import { api, orThrow, type Outcome } from '../../../shared/api/client'
import type { AuthorizationRole } from './roles'

// Service accounts (SCR-041, US-142, US-149; design D8 of us-142-service-accounts): the list, the
// roles assignable to service accounts, creating with a secret shown once, changing the roles,
// rotating the secret and the final deactivation. Create, rotate and deactivate need an
// authentication within the last 5 minutes (401 `reauthentication-required`).

export type ServiceAccount = components['schemas']['ServiceAccount']
export type ServiceAccountCreated = components['schemas']['ServiceAccountCreated']
export type ServiceAccountWrite = components['schemas']['ServiceAccountWrite']

export type { Outcome }

/** GET /admin/service-accounts: all service accounts, without secrets. */
export async function fetchServiceAccounts(fetchFn: typeof fetch = fetch): Promise<ServiceAccount[]> {
  return orThrow(await api(fetchFn).get('/admin/service-accounts'))
}

/** GET /admin/roles?assignableToServiceAccounts=true: the roles a service account may hold (SoD-4). */
export async function fetchAssignableRoles(fetchFn: typeof fetch = fetch): Promise<AuthorizationRole[]> {
  return orThrow(await api(fetchFn).get('/admin/roles', { query: { assignableToServiceAccounts: true } }))
}

/** POST /admin/service-accounts: the account with its secret, shown once. */
export function createServiceAccount(
  account: ServiceAccountWrite,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<ServiceAccountCreated>> {
  return api(fetchFn).post('/admin/service-accounts', { body: account })
}

/** PUT /admin/service-accounts/{id} with `If-Match`: name, description and roles of an active account (412 for a stale version). */
export function updateServiceAccount(
  id: string,
  account: ServiceAccountWrite,
  version: number,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<ServiceAccount>> {
  return api(fetchFn).put('/admin/service-accounts/{id}', { path: { id }, body: account, version })
}

/** POST /admin/service-accounts/{id}/credentials/rotate: a new secret, shown once; the old one is invalid. */
export function rotateServiceAccountSecret(id: string, fetchFn: typeof fetch = fetch): Promise<Outcome<ServiceAccountCreated>> {
  return api(fetchFn).post('/admin/service-accounts/{id}/credentials/rotate', { path: { id }, body: {} })
}

/** DELETE /admin/service-accounts/{id} with `If-Match`: the final deactivation (412 for a stale version). */
export function deactivateServiceAccount(id: string, version: number, fetchFn: typeof fetch = fetch): Promise<Outcome<void>> {
  return api(fetchFn).delete('/admin/service-accounts/{id}', { path: { id }, version })
}
