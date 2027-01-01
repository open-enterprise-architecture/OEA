import { api, type Outcome } from '../../../shared/api/client'
import { fileOutcome, type Download } from '../../../shared/api/download'

// The export of personal data (US-185, design D1 of us-185-export-personal-data): everything OEA stores about a person as one
// JSON file. Too many exports are the rejection 429 with `Retry-After`, an export above its time limit `query-timeout` (503).

const ACCEPT = 'application/json, application/problem+json'

/** GET /me/personal-data: the data of the person who is logged in, without a further permission. */
export async function exportOwnPersonalData(fetchFn: typeof fetch = fetch): Promise<Outcome<Download>> {
  return fileOutcome(await api(fetchFn).raw('get', '/me/personal-data', { accept: ACCEPT }), 'personal-data.json')
}

/** GET /admin/persons/{personId}/personal-data: the data of an account; needs person:manage and audit:read. */
export async function exportPersonalData(personId: number, fetchFn: typeof fetch = fetch): Promise<Outcome<Download>> {
  return fileOutcome(await api(fetchFn).raw('get', '/admin/persons/{personId}/personal-data', { path: { personId }, accept: ACCEPT }), 'personal-data.json')
}

/** GET /admin/person-elements/{entityId}/personal-data: the data of a person of the architecture without an account. */
export async function exportPersonElementData(entityId: number, fetchFn: typeof fetch = fetch): Promise<Outcome<Download>> {
  return fileOutcome(
    await api(fetchFn).raw('get', '/admin/person-elements/{entityId}/personal-data', { path: { entityId }, accept: ACCEPT }),
    'personal-data.json',
  )
}
