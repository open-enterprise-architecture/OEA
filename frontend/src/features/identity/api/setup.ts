import { api } from '../../../shared/api/client'
import type { components } from '../../../shared/api/generated/schema'

export type SetupRequest = components['schemas']['SetupRequest']
export type SetupResult = components['schemas']['SetupResult']

/** Outcome of POST /setup: the result, or the problem type of the rejection (RFC 9457). */
export type SetupOutcome =
  | { ok: true; result: SetupResult }
  | { ok: false; status: number; problemType: string; invalidFields: string[]; retryAfterSeconds?: number }

/** Reads GET /api/v1/setup/status; an unreachable backend counts as "no setup required". */
export async function fetchSetupRequired(fetchFn: typeof fetch = fetch): Promise<boolean> {
  try {
    const outcome = await api(fetchFn).get('/setup/status')
    return outcome.ok ? outcome.value.setupRequired : false
  } catch {
    return false
  }
}

/** Sends POST /api/v1/setup (US-013). */
export async function completeSetup(request: SetupRequest, fetchFn: typeof fetch = fetch): Promise<SetupOutcome> {
  const outcome = await api(fetchFn).post('/setup', { body: request })
  if (outcome.ok) {
    return { ok: true, result: outcome.value }
  }
  const { status, problemType, invalidFields, retryAfterSeconds } = outcome.rejection
  return { ok: false, status, problemType, invalidFields, retryAfterSeconds }
}
