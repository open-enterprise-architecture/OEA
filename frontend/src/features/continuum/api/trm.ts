import { api, type Outcome } from '../../../shared/api/client'
import type { components } from '../../../shared/api/generated/schema'

// The Technical Reference Model (UC-19, US-115 to US-117; SCR-033; change us-115-trm-categories): the tree of the categories with their
// standards, one category, and the creation and the whole-form save of a category. The hierarchy changes through `setEntityParent`
// (`shared/api/navigation.ts`), the deletion through `features/entity/api/entityDeletion.ts`.

export type TrmCategoryTree = components['schemas']['TrmCategoryTree']
export type TrmCategoryNode = components['schemas']['TrmCategoryNode']
export type TrmCategory = components['schemas']['TrmCategory']
export type TrmCategoryCreate = components['schemas']['TrmCategoryCreate']
export type TrmCategoryUpdate = components['schemas']['TrmCategoryUpdate']
export type TrmSbbRef = components['schemas']['TrmSbbRef']
export type TrmDeviation = components['schemas']['TrmDeviation']

/** The limits of the contract. */
export const TRM_LIMITS = {
  name: 255,
  description: 2000,
  evaluationCriteria: 2000,
  /** the entries of the accepted alternatives and of the deprecated options */
  list: 100,
  /** the deepest level of the tree */
  maxLevel: 5,
  /** the nodes of the tree answer */
  nodes: 5000,
  /** the intervals of the review filter, in months */
  reviewMonths: [6, 12, 24] as const,
  defaultReviewMonths: 12,
} as const

/** GET /continuum/trm: the categories in tree order; `staleMonths` 1 to 120 decides which are due for a review. */
export function listTrmCategories(staleMonths: number = TRM_LIMITS.defaultReviewMonths, fetchFn: typeof fetch = fetch): Promise<Outcome<TrmCategoryTree>> {
  return api(fetchFn).get('/continuum/trm', { query: { staleMonths } })
}

/** GET /continuum/trm/{id}: 404 for an unknown or deleted category, an element of another type, or while the TRM category part is unset. */
export function getTrmCategory(id: number, fetchFn: typeof fetch = fetch): Promise<Outcome<TrmCategory>> {
  return api(fetchFn).get('/continuum/trm/{id}', { path: { id } })
}

/** POST /continuum/trm: 201 with the new category (review date today), 422 naming `parentEntityId` or `CONTINUUM_MODEL_INCOMPLETE`. */
export function createTrmCategory(body: TrmCategoryCreate, fetchFn: typeof fetch = fetch): Promise<Outcome<TrmCategory>> {
  return api(fetchFn).post('/continuum/trm', { body })
}

/**
 * PUT /continuum/trm/{id} with `If-Match`: saves the whole form and sets the review date to today. 412 for a stale version, 403 for a
 * removed assignment without `entity:delete`, 409 for an entity with open issues, 422 naming a field, `IMPORTED_READ_ONLY`,
 * `TRM_SBB_NOT_EXCLUSIVE` or `CONTINUUM_MODEL_INCOMPLETE`.
 */
export function updateTrmCategory(id: number, version: number, body: TrmCategoryUpdate, fetchFn: typeof fetch = fetch): Promise<Outcome<TrmCategory>> {
  return api(fetchFn).put('/continuum/trm/{id}', { path: { id }, body, version })
}
