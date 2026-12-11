import { api, type Outcome } from '../../../shared/api/client'
import type { components } from '../../../shared/api/generated/schema'

// The building block library of the Enterprise Continuum (UC-17, US-107, US-108; SCR-034; changes us-107-continuum-building-blocks and
// us-108-sbb-governance-protection: an ABB refines any number of ABBs).

export type ContinuumBuildingBlock = components['schemas']['ContinuumBuildingBlock']
export type ContinuumBuildingBlockPage = components['schemas']['ContinuumBuildingBlockPage']
export type ContinuumBuildingBlockCreate = components['schemas']['ContinuumBuildingBlockCreate']
export type ContinuumBuildingBlockCreated = components['schemas']['ContinuumBuildingBlockCreated']
export type ContinuumKind = ContinuumBuildingBlock['kind']

/** The limits of the contract and of the page. */
export const CONTINUUM_LIMITS = {
  pageSize: 50,
  nameFilter: 100,
  name: 255,
  description: 2000,
  implemented: 50,
  refined: 50,
  properties: 50,
  listedImplemented: 20,
  listedRefined: 20,
} as const

export interface LibraryQuery {
  kind?: ContinuumKind
  /** the ID of a value of the continuum level, or `none` */
  level?: string
  q?: string
  cursor?: string
  pageSize?: number
}

/** GET /continuum/building-blocks: one page, the cards of one column when a level is given. */
export function listBuildingBlocks(query: LibraryQuery, fetchFn: typeof fetch = fetch): Promise<Outcome<ContinuumBuildingBlockPage>> {
  const params: Record<string, string | number> = { pageSize: query.pageSize ?? CONTINUUM_LIMITS.pageSize }
  if (query.kind) params.kind = query.kind
  if (query.level) params.level = query.level
  if (query.q) params.q = query.q
  if (query.cursor) params.cursor = query.cursor
  return api(fetchFn).get('/continuum/building-blocks', { query: params })
}

/** POST /continuum/building-blocks: 201, or 422 naming `name`, `description`, `properties[<id>]`, `refinesIds[i]` or `implementsIds[i]`. */
export function createBuildingBlock(
  body: ContinuumBuildingBlockCreate,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<ContinuumBuildingBlockCreated>> {
  return api(fetchFn).post('/continuum/building-blocks', { body })
}
