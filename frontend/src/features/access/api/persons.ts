import type { components } from '../../../shared/api/generated/schema'
import { api, orThrow, type Outcome } from '../../../shared/api/client'

// The persons of SCR-075 (US-185, design D8 of us-185-export-personal-data): the accounts and the persons who exist only in the
// architecture.

export type Person = components['schemas']['Person']
export type PersonElementList = components['schemas']['PersonElementList']

/** GET /admin/persons: the accounts of people, without service accounts, by name. */
export async function fetchPersons(fetchFn: typeof fetch = fetch): Promise<Person[]> {
  const persons = await orThrow(await api(fetchFn).get('/admin/persons'))
  return persons.filter((person) => person.personType === 'human').sort((a, b) => a.name.localeCompare(b.name) || a.id - b.id)
}

/** GET /admin/person-elements: up to 50 persons without an account whose name contains the text (2 to 100 characters). */
export function searchPersonElements(q: string, fetchFn: typeof fetch = fetch): Promise<Outcome<PersonElementList>> {
  return api(fetchFn).get('/admin/person-elements', { query: { q } })
}

// ---- one person and what administrators change (SCR-076, us-191-administer-persons) ----------------------------------

export type PersonAccess = components['schemas']['PersonAccess']
export type PersonIdentity = components['schemas']['PersonIdentity']
export type PersonWrite = components['schemas']['PersonWrite']
export type PersonStatus = components['schemas']['PersonStatusChange']['status']
/** A password shown once, and until when it must be used. */
export type ShownPassword = components['schemas']['GeneratedPassword']

/** POST /admin/persons: a new person in the status "invited" (409 when the e-mail address is taken). */
export function createPerson(person: PersonWrite, fetchFn: typeof fetch = fetch): Promise<Outcome<Person>> {
  return api(fetchFn).post('/admin/persons', { body: person })
}

export function fetchPerson(personId: number, fetchFn: typeof fetch = fetch): Promise<Outcome<Person>> {
  return api(fetchFn).get('/admin/persons/{personId}', { path: { personId } })
}

/** GET /admin/persons/{id}/access: password, second factors, open sessions, role assignments and linked element. */
export async function fetchPersonAccess(personId: number, fetchFn: typeof fetch = fetch): Promise<PersonAccess> {
  return orThrow(await api(fetchFn).get('/admin/persons/{personId}/access', { path: { personId } }))
}

export async function fetchPersonIdentities(personId: number, fetchFn: typeof fetch = fetch): Promise<PersonIdentity[]> {
  return orThrow(await api(fetchFn).get('/admin/persons/{personId}/identities', { path: { personId } }))
}

/** POST /admin/persons/{id}/identities: binds the subject of a provider (409 when it is bound already). */
export function bindIdentity(personId: number, authProviderId: string, subject: string, fetchFn: typeof fetch = fetch): Promise<Outcome<PersonIdentity>> {
  return api(fetchFn).post('/admin/persons/{personId}/identities', { path: { personId }, body: { authProviderId, subject } })
}

export function removeIdentity(personId: number, identity: PersonIdentity, fetchFn: typeof fetch = fetch): Promise<Outcome<void>> {
  return api(fetchFn).delete('/admin/persons/{personId}/identities/{identityId}', {
    path: { personId, identityId: identity.id },
    version: identity.version,
  })
}

/** POST /admin/persons/{id}/status with `If-Match`; 409 for the last path to administration. */
export function changePersonStatus(person: Person, status: PersonStatus, reason: string | null, fetchFn: typeof fetch = fetch): Promise<Outcome<Person>> {
  return api(fetchFn).post('/admin/persons/{personId}/status', { path: { personId: person.id }, body: { status, reason }, version: person.version })
}

/** POST /admin/persons/{id}/password: the given initial password, or a generated one when none is given. */
export function setInitialPassword(personId: number, password: string | undefined, fetchFn: typeof fetch = fetch) {
  return api(fetchFn).post('/admin/persons/{personId}/password', {
    path: { personId },
    body: password === undefined ? { generate: true } : { password, generate: false },
  })
}

/** POST /admin/persons/{id}/password/reset: a new temporary password, returned this once. */
export function resetPassword(personId: number, reason: string | undefined, fetchFn: typeof fetch = fetch): Promise<Outcome<ShownPassword>> {
  return api(fetchFn).post('/admin/persons/{personId}/password/reset', { path: { personId }, body: { reason } })
}

export function resetSecondFactors(personId: number, reason: string | undefined, fetchFn: typeof fetch = fetch) {
  return api(fetchFn).post('/admin/persons/{personId}/second-factors/reset', { path: { personId }, body: { reason } })
}

/** PUT /admin/persons/{id}/entity-link with `If-Match`: links an element, or removes the link with null. */
export function linkElement(person: Person, entityId: number | null, fetchFn: typeof fetch = fetch) {
  return api(fetchFn).put('/admin/persons/{personId}/entity-link', { path: { personId: person.id }, body: { entityId }, version: person.version })
}

/** GET /admin/person-link-candidates: up to 50 active elements without an account whose name contains the text (2 to 100 characters). */
export function searchLinkCandidates(q: string, fetchFn: typeof fetch = fetch): Promise<Outcome<PersonElementList>> {
  return api(fetchFn).get('/admin/person-link-candidates', { query: { q } })
}
