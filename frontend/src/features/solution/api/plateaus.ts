import { api, orThrow } from '../../../shared/api/client'
import type { components } from '../../../shared/api/generated/schema'
import type { Rejection } from '../../../shared/api/problem'

// Plateaus of plateau mode (UC-11, US-084, US-085, US-089, US-155; design D7, D8 of
// us-084-plateaus): the overview SCR-065, creating and editing a plateau, and the plateaus a
// solution may target.

export type Plateau = components['schemas']['Plateau']
export type PlateauCreate = components['schemas']['PlateauCreate']
export type PlateauUpdate = components['schemas']['PlateauUpdate']
export type PlateauBasis = components['schemas']['PlateauBasis']
export type PlateauBlueprint = components['schemas']['PlateauBlueprint']
export type PlateauBlueprintRef = components['schemas']['PlateauBlueprintRef']

export type PlateauOutcome = { ok: true; value: Plateau } | { ok: false; rejection: Rejection }

/** GET /plateaus: the baseline first, then the planned plateaus by `validFrom`, then the realized ones. */
export async function fetchPlateaus(fetchFn: typeof fetch = fetch): Promise<Plateau[]> {
  return orThrow(await api(fetchFn).get('/plateaus'))
}

/** POST /plateaus: 422 names the field, or carries the detail of a rule ("A baseline plateau already exists"). */
export function createPlateau(plateau: PlateauCreate, fetchFn: typeof fetch = fetch): Promise<PlateauOutcome> {
  return api(fetchFn).post('/plateaus', { body: plateau })
}

/**
 * PUT /plateaus/{id} with `If-Match` of the version read: 412 for a stale version, 422 for a realized plateau or a broken
 * rule, 409 `plateau-in-use` for a new predecessor.
 */
export function updatePlateau(
  id: string,
  plateau: PlateauUpdate,
  version: number,
  fetchFn: typeof fetch = fetch,
): Promise<PlateauOutcome> {
  return api(fetchFn).put('/plateaus/{id}', { path: { id }, body: plateau, version })
}

/** The plateaus a solution may target: target and transition plateaus that are not realized. */
export function plannedPlateaus(plateaus: Plateau[]): Plateau[] {
  return plateaus.filter((plateau) => plateau.status === 'target' || plateau.status === 'transition')
}

export type PlateauGoLivePreview = components['schemas']['PlateauGoLivePreview']
export type PlateauGoLiveResult = components['schemas']['PlateauGoLiveResult']

/**
 * GET /plateaus/{id}/go-live: what the go-live of the plateau would do (US-086, US-087, US-157);
 * 409 `plateau-not-next` for a plateau that does not succeed the baseline.
 */
export function fetchPlateauGoLivePreview(
  id: string,
  fetchFn: typeof fetch = fetch,
): Promise<{ ok: true; value: PlateauGoLivePreview } | { ok: false; rejection: Rejection }> {
  return api(fetchFn).get('/plateaus/{id}/go-live', { path: { id } })
}

/**
 * POST /plateaus/{id}/go-live with the exact name of the plateau (US-086, US-088) and `If-Match` of the plateau: 412
 * for a stale version, 422 naming `name` for another name, 409 `merge-required` with the conflicts of its solutions.
 */
export function goLivePlateau(
  id: string,
  name: string,
  version: number,
  fetchFn: typeof fetch = fetch,
): Promise<{ ok: true; value: PlateauGoLiveResult } | { ok: false; rejection: Rejection }> {
  return api(fetchFn).post('/plateaus/{id}/go-live', { path: { id }, body: { name }, version })
}

/** GET /plateaus/{id}/blueprint: the ABBs and patterns of the blueprint of a plateau, each group at most 200 (change us-109-patterns-reference-architectures). */
export function fetchPlateauBlueprint(
  id: string,
  fetchFn: typeof fetch = fetch,
): Promise<{ ok: true; value: PlateauBlueprint } | { ok: false; rejection: Rejection }> {
  return api(fetchFn).get('/plateaus/{id}/blueprint', { path: { id } })
}
