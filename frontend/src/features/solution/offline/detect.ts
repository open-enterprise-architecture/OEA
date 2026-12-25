import { RequestRejected, type Rejection } from '../../../shared/api/problem'

// When a change is kept instead of failing (US-169, design D1 of us-169-offline-solution-saving): no answer of the application arrives,
// i.e. the request fails, or the answer is 502, 503 or 504 without a problem type `urn:oea:problem:…` (a gateway; the own 502 and 503 of
// the application carry one), or 401 (the session ended; the change is kept until the next login of the same person). Every other
// answer is shown as before; 429 is not offline.

/** Whether the rejection of a read or write means that nothing of the application answered, or the session ended. */
export function keepsOffline(rejection: Rejection | undefined): boolean {
  if (!rejection) return false
  if (rejection.status === 401) return true
  return (rejection.status === 502 || rejection.status === 503 || rejection.status === 504) && rejection.problemType === 'unknown'
}

/** Whether an error thrown by a request is a lost connection: `fetch` rejects with a `TypeError`; a rejection is judged by its answer. */
export function failedOffline(error: unknown): boolean {
  if (error instanceof RequestRejected) return keepsOffline(error.rejection)
  return error instanceof TypeError || (typeof DOMException !== 'undefined' && error instanceof DOMException && error.name !== 'AbortError')
}
