import type { components } from '../../../shared/api/generated/schema'
import { api, orThrow, type Outcome } from '../../../shared/api/client'

// The organization model of the instance (change us-075-lane-assignments; SCR-030) and the account
// mapping of the person link (SCR-032): which metatypes play organizational unit, role, person and
// the connections belongs-to, performs-role and responsible.

export type OrganizationModel = components['schemas']['OrganizationModel']
export type OrganizationModelWrite = components['schemas']['OrganizationModelWrite']
export type PersonLinkMapping = components['schemas']['PersonLinkMapping']

/** The parts of the organization model, as the API names them. */
export const ORGANIZATION_PARTS = ['orgUnit', 'role', 'person', 'belongsTo', 'performsRole', 'responsible'] as const
export type OrganizationPart = (typeof ORGANIZATION_PARTS)[number]

/** The account attributes the mapping compares: the e-mail address or a subject of an identity binding. */
export const ACCOUNT_ATTRIBUTES = ['email', 'idp-subject'] as const

export type WriteOutcome<T> = Outcome<T>

/** The organization model with its version (the `ETag`), read by every entity reader. */
export async function fetchOrganizationModel(fetchFn: typeof fetch = fetch): Promise<OrganizationModel> {
  return orThrow(await api(fetchFn).get('/metamodel/organization-model'))
}

/** PUT /metamodel/organization-model with `If-Match`: a part left out is unset; 412 for a stale version, 422 naming the part. */
export function updateOrganizationModel(
  body: OrganizationModelWrite,
  version: number,
  fetchFn: typeof fetch = fetch,
): Promise<WriteOutcome<OrganizationModel>> {
  return api(fetchFn).put('/metamodel/organization-model', { body, version })
}

/** GET /admin/property-visibility/person-link-mapping. */
export async function fetchPersonLinkMapping(fetchFn: typeof fetch = fetch): Promise<PersonLinkMapping> {
  return orThrow(await api(fetchFn).get('/admin/property-visibility/person-link-mapping'))
}

/**
 * PUT /admin/property-visibility/person-link-mapping with `If-Match`: sets the mapping or, with a null property, clears it
 * (412 for a stale version, 422 naming `propertyDefId`).
 */
export function updatePersonLinkMapping(
  propertyDefId: string | null,
  accountAttribute: PersonLinkMapping['accountAttribute'],
  version: number,
  fetchFn: typeof fetch = fetch,
): Promise<WriteOutcome<PersonLinkMapping>> {
  return api(fetchFn).put('/admin/property-visibility/person-link-mapping', { body: { propertyDefId, accountAttribute }, version })
}
