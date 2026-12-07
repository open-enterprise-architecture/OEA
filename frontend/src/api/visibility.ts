import type { components } from './generated/schema'
import { api, orThrow } from './client'
import { etagVersion } from './ifMatch'
import { readRejection, RequestRejected, type Rejection } from './problem'

// Property visibility for security administration (SCR-032; design D2, D5 of
// us-124-property-visibility): read and change the visibility of property definitions.

export type PropertyVisibilityEntry = components['schemas']['PropertyVisibilityEntry']
export type VisibilityMode = PropertyVisibilityEntry['visibilityMode']
export type AuthorizationRole = components['schemas']['AuthorizationRole']
export type PersonMetatype = components['schemas']['PersonMetatype']

/** The entries of the property visibility with the version of the whole configuration (the `ETag`). */
export interface PropertyVisibilityList {
  entries: PropertyVisibilityEntry[]
  version: number
}

/** The version of an answer that carries it only as `ETag`; a missing header is a defect of the server. */
function requiredVersion(response: Response): number {
  const version = etagVersion(response)
  if (version === undefined) {
    throw new Error('the answer carries no ETag')
  }
  return version
}

/**
 * GET /admin/property-visibility: every property definition that is not retired, by name, with the version of the
 * configuration, which `updatePropertyVisibility` needs.
 */
export async function fetchPropertyVisibility(fetchFn: typeof fetch = fetch): Promise<PropertyVisibilityList> {
  const response = await api(fetchFn).raw('get', '/admin/property-visibility')
  if (!response.ok) {
    throw new RequestRejected(await readRejection(response))
  }
  return { entries: (await response.json()) as PropertyVisibilityEntry[], version: requiredVersion(response) }
}

/** GET /admin/roles: the authorization roles, offered as read and write roles. */
export async function fetchRoles(fetchFn: typeof fetch = fetch): Promise<AuthorizationRole[]> {
  return orThrow(await api(fetchFn).get('/admin/roles'))
}

/** One change of the visibility of a property. */
export interface VisibilityChange {
  propertyDefId: string
  visibilityMode: VisibilityMode
  readRoles: string[]
  writeRoles: string[]
  scopingConnectionType: string | null
}

/**
 * PUT /admin/property-visibility with `If-Match` of the configuration: changes the listed properties. A version changed
 * meanwhile is 412; an invalid entry is `validation-failed` (422) with `invalidFields` such as `[0].readRoles`; nothing
 * changes then. The answer carries the changed entries and the new version of the configuration.
 */
export async function updatePropertyVisibility(
  changes: VisibilityChange[],
  version: number,
  fetchFn: typeof fetch = fetch,
): Promise<{ ok: true; value: PropertyVisibilityEntry[]; version: number } | { ok: false; rejection: Rejection }> {
  const response = await api(fetchFn).raw('put', '/admin/property-visibility', { body: changes, version })
  if (!response.ok) {
    return { ok: false, rejection: await readRejection(response) }
  }
  return { ok: true, value: (await response.json()) as PropertyVisibilityEntry[], version: requiredVersion(response) }
}

/** The fields of a change that the dialog rejects before sending it (design D2, D5). */
export function invalidFields(change: VisibilityChange): string[] {
  const invalid: string[] = []
  if (change.visibilityMode === 'role-restricted') {
    if (change.readRoles.length === 0) {
      invalid.push('readRoles')
    }
    if (change.writeRoles.some((role) => !change.readRoles.includes(role))) {
      invalid.push('writeRoles')
    }
  }
  if (change.visibilityMode === 'connection-scoped' && !change.scopingConnectionType) {
    invalid.push('scopingConnectionType')
  }
  return invalid
}

/**
 * GET /admin/property-visibility/person-metatype: the entity type whose elements person accounts
 * are linked to, the anchor of connection-scoped visibility (design D2, D8 of
 * us-127-connection-scoped-visibility); `metatypeId` is `null` while none is set.
 */
export async function fetchPersonMetatype(fetchFn: typeof fetch = fetch): Promise<PersonMetatype> {
  return orThrow(await api(fetchFn).get('/admin/property-visibility/person-metatype'))
}

/**
 * PUT /admin/property-visibility/person-metatype with `If-Match`: sets or, with `null`, unsets the person metatype. A
 * version changed meanwhile is 412; a connection metatype or an unknown one is `validation-failed` (422) on `metatypeId`.
 */
export async function updatePersonMetatype(
  metatypeId: string | null,
  version: number,
  fetchFn: typeof fetch = fetch,
): Promise<{ ok: true; value: PersonMetatype } | { ok: false; rejection: Rejection }> {
  return api(fetchFn).put('/admin/property-visibility/person-metatype', { body: { metatypeId }, version })
}

/** The override roles with the version of the list. */
export interface OverrideRoles {
  roles: string[]
  version: number
}

/**
 * GET /admin/property-visibility/override-roles: the roles whose holders read every property of
 * the objects they can read (SCR-040, REQ-128; design D1 of us-128-override-role-list), with the version of the list.
 */
export async function fetchOverrideRoles(fetchFn: typeof fetch = fetch): Promise<OverrideRoles> {
  const { roles, version } = orThrow(await api(fetchFn).get('/admin/property-visibility/override-roles'))
  // contract mismatch, see PR: `version` is optional in the contract, the server always sends it
  return { roles, version: version as number }
}

/**
 * PUT /admin/property-visibility/override-roles with `If-Match`: replaces the list. A version changed meanwhile is 412,
 * an unknown role is `validation-failed` (422) on `roles`; more than 20 roles are 400.
 */
export async function updateOverrideRoles(
  roles: string[],
  version: number,
  fetchFn: typeof fetch = fetch,
): Promise<{ ok: true; value: OverrideRoles } | { ok: false; rejection: Rejection }> {
  const outcome = await api(fetchFn).put('/admin/property-visibility/override-roles', { body: { roles }, version })
  // contract mismatch, see PR: `version` is optional in the contract, the server always sends it
  return outcome.ok ? { ok: true, value: { roles: outcome.value.roles, version: outcome.value.version as number } } : outcome
}
