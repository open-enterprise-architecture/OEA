import type { components } from './generated/schema'
import { etagVersion, ifMatch } from './ifMatch'
import { readRejection, RequestRejected, type Rejection } from './problem'
import { currentCsrfToken } from './session'

// Property visibility for security administration (SCR-032; design D2, D5 of
// us-124-property-visibility): read and change the visibility of property definitions.

export type PropertyVisibilityEntry = components['schemas']['PropertyVisibilityEntry']
export type VisibilityMode = PropertyVisibilityEntry['visibilityMode']
export type AuthorizationRole = components['schemas']['AuthorizationRole']
export type PersonMetatype = components['schemas']['PersonMetatype']

const JSON_HEADERS = { Accept: 'application/json, application/problem+json' }
const VISIBILITY = '/api/v1/admin/property-visibility'
const PERSON_METATYPE = `${VISIBILITY}/person-metatype`

async function read<T>(path: string, fetchFn: typeof fetch): Promise<T> {
  const response = await fetchFn(path, { credentials: 'same-origin', headers: JSON_HEADERS })
  if (!response.ok) {
    throw new RequestRejected(await readRejection(response))
  }
  return (await response.json()) as T
}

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
  const response = await fetchFn(VISIBILITY, { credentials: 'same-origin', headers: JSON_HEADERS })
  if (!response.ok) {
    throw new RequestRejected(await readRejection(response))
  }
  return { entries: (await response.json()) as PropertyVisibilityEntry[], version: requiredVersion(response) }
}

/** GET /admin/roles: the authorization roles, offered as read and write roles. */
export function fetchRoles(fetchFn: typeof fetch = fetch): Promise<AuthorizationRole[]> {
  return read('/api/v1/admin/roles', fetchFn)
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
  const csrfToken = currentCsrfToken()
  const response = await fetchFn(VISIBILITY, {
    method: 'PUT',
    credentials: 'same-origin',
    headers: {
      ...JSON_HEADERS,
      'Content-Type': 'application/json',
      'If-Match': ifMatch(version),
      ...(csrfToken ? { 'X-XSRF-TOKEN': csrfToken } : {}),
    },
    body: JSON.stringify(changes),
  })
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
export function fetchPersonMetatype(fetchFn: typeof fetch = fetch): Promise<PersonMetatype> {
  return read(PERSON_METATYPE, fetchFn)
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
  const csrfToken = currentCsrfToken()
  const response = await fetchFn(PERSON_METATYPE, {
    method: 'PUT',
    credentials: 'same-origin',
    headers: {
      ...JSON_HEADERS,
      'Content-Type': 'application/json',
      'If-Match': ifMatch(version),
      ...(csrfToken ? { 'X-XSRF-TOKEN': csrfToken } : {}),
    },
    body: JSON.stringify({ metatypeId }),
  })
  if (!response.ok) {
    return { ok: false, rejection: await readRejection(response) }
  }
  return { ok: true, value: (await response.json()) as PersonMetatype }
}

const OVERRIDE = `${VISIBILITY}/override-roles`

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
  const { roles, version } = await read<{ roles: string[]; version: number }>(OVERRIDE, fetchFn)
  return { roles, version }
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
  const csrfToken = currentCsrfToken()
  const response = await fetchFn(OVERRIDE, {
    method: 'PUT',
    credentials: 'same-origin',
    headers: {
      ...JSON_HEADERS,
      'Content-Type': 'application/json',
      'If-Match': ifMatch(version),
      ...(csrfToken ? { 'X-XSRF-TOKEN': csrfToken } : {}),
    },
    body: JSON.stringify({ roles }),
  })
  if (!response.ok) {
    return { ok: false, rejection: await readRejection(response) }
  }
  const body = (await response.json()) as { roles: string[]; version: number }
  return { ok: true, value: { roles: body.roles, version: body.version } }
}
