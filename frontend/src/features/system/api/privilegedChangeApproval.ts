import type { components } from '../../../shared/api/generated/schema'
import { api, type Outcome } from '../../../shared/api/client'

// The setting "Four-eyes approval" of SCR-038 (design D1 of us-150-four-eyes-approval): the switch, the timeout of a
// request in days and the number of pending requests. A write sends the version it read (`ETag`, ADR-052).

export type PrivilegedChangeApproval = components['schemas']['PrivilegedChangeApproval']

export type { Outcome }

/** The timeout of a request in days: at least 1 and at most 30. */
export const APPROVAL_TIMEOUT = { min: 1, max: 30 } as const

/** GET /admin/settings/privileged-change-approval; the `version` field carries the `ETag`. */
export function fetchPrivilegedChangeApproval(fetchFn: typeof fetch = fetch): Promise<Outcome<PrivilegedChangeApproval>> {
  return api(fetchFn).get('/admin/settings/privileged-change-approval')
}

/**
 * PUT with `If-Match`: 400 for a timeout out of range, 412 for a stale version, 422 `approval-needs-two-administrators` when
 * switching on with fewer than two administrators. Switching off cancels the pending requests (`cancelledCount`).
 */
export function updatePrivilegedChangeApproval(
  setting: { enabled: boolean; timeoutDays: number },
  version: number,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<PrivilegedChangeApproval>> {
  return api(fetchFn).put('/admin/settings/privileged-change-approval', { body: setting, version })
}
