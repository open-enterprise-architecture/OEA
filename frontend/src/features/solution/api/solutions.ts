import { api, orThrow } from '../../../shared/api/client'
import type { components } from '../../../shared/api/generated/schema'
import type { Rejection } from '../../../shared/api/problem'

// Solutions (UC-05, US-038; design D4 of us-038-create-solution): the overview (SCR-060), one
// solution (SCR-061) with its baseline (US-039) and its entity deltas (US-040, US-042), and creating
// a solution in project mode.

export type Solution = components['schemas']['Solution']
export type SolutionSummary = components['schemas']['SolutionSummary']
export type SolutionCreate = components['schemas']['SolutionCreate']
export type SolutionLandscapePage = components['schemas']['SolutionLandscapePage']
export type SolutionLandscapeEntry = components['schemas']['SolutionLandscapeEntry']
export type SolutionDelta = components['schemas']['SolutionDelta']
export type SolutionDeltaWrite = components['schemas']['SolutionDeltaWrite']
export type SolutionDeltaUpdate = components['schemas']['SolutionDeltaUpdate']
export type SolutionDeltaChange = components['schemas']['SolutionDeltaChange']
export type SolutionDeltaValue = components['schemas']['SolutionDeltaValue']
export type SolutionLandscapeEntity = components['schemas']['SolutionLandscapeEntity']
export type SolutionDeltaList = components['schemas']['SolutionDeltaList']
export type SolutionDeltaCounts = components['schemas']['SolutionDeltaCounts']
export type SolutionDiff = components['schemas']['SolutionDiff']
export type SolutionDiffEntry = components['schemas']['SolutionDiffEntry']
export type SolutionDiffField = components['schemas']['SolutionDiffField']
export type SolutionDeltaConflict = components['schemas']['SolutionDeltaConflict']

/** The parameters of a baseline query (design D4 of us-039-solution-baseline). */
export interface LandscapeQuery {
  q?: string
  metatypeId?: string
  page?: number
  pageSize?: number
  cursor?: string
}

/** GET /solutions: all solutions, ordered by name. */
export async function fetchSolutions(fetchFn: typeof fetch = fetch): Promise<SolutionSummary[]> {
  return orThrow(await api(fetchFn).get('/solutions'))
}

/** GET /solutions/{id}: one solution with its architecture vision; 404 for an unknown ID. */
export async function fetchSolution(id: string, fetchFn: typeof fetch = fetch): Promise<Solution> {
  return orThrow(await api(fetchFn).get('/solutions/{id}', { path: { id } }))
}

/**
 * GET /solutions/{id}/landscape: one page of the baseline, the current catalog (US-039). A cursor
 * of another query is rejected with 400 naming `cursor`; the caller then repeats without it.
 */
export function fetchSolutionLandscape(
  id: string,
  query: LandscapeQuery,
  fetchFn: typeof fetch = fetch,
): Promise<{ ok: true; value: SolutionLandscapePage } | { ok: false; rejection: Rejection }> {
  return api(fetchFn).get('/solutions/{id}/landscape', {
    path: { id },
    query: {
      q: query.q && query.q.trim().length > 0 ? query.q : undefined,
      metatypeId: query.metatypeId || undefined,
      page: query.page || undefined,
      pageSize: query.pageSize || undefined,
      cursor: query.cursor || undefined,
    },
  })
}

/** POST /solutions: a taken or blank name is `validation-failed` (422) on `name`. */
export function createSolution(
  solution: SolutionCreate,
  fetchFn: typeof fetch = fetch,
): Promise<{ ok: true; value: Solution } | { ok: false; rejection: Rejection }> {
  return api(fetchFn).post('/solutions', { body: solution })
}

/** The paging of the delta list and the diff (design D0 of us-043-diff-view). */
export interface DeltaPageQuery {
  page?: number
  pageSize?: number
  cursor?: string
}

function pageQuery(query: DeltaPageQuery) {
  return { page: query.page || undefined, pageSize: query.pageSize || undefined, cursor: query.cursor || undefined }
}

/**
 * GET /solutions/{id}/deltas: one page of the deltas, `new`, `modified`, then `retiring`, each by
 * name, with the counts per type over all pages. A rejected cursor is 400 naming `cursor`.
 */
export async function fetchSolutionDeltas(id: string, query: DeltaPageQuery = {}, fetchFn: typeof fetch = fetch): Promise<SolutionDeltaList> {
  return orThrow(await api(fetchFn).get('/solutions/{id}/deltas', { path: { id }, query: pageQuery(query) }))
}

/** GET /solutions/{id}/diff: one page of the diff, current and target state per delta (US-043). */
export async function fetchSolutionDiff(id: string, query: DeltaPageQuery = {}, fetchFn: typeof fetch = fetch): Promise<SolutionDiff> {
  return orThrow(await api(fetchFn).get('/solutions/{id}/diff', { path: { id }, query: pageQuery(query) }))
}

/**
 * POST /solutions/{id}/deltas: a rule violation is `validation-failed` (422) with a message per
 * field, a restricted value without write access 403, and a completed solution 409.
 */
export function createSolutionDelta(
  id: string,
  delta: SolutionDeltaWrite,
  fetchFn: typeof fetch = fetch,
): Promise<{ ok: true; value: SolutionDelta } | { ok: false; rejection: Rejection }> {
  return api(fetchFn).post('/solutions/{id}/deltas', { path: { id }, body: delta })
}

/**
 * GET /solutions/{id}/landscape/{entityId}: one entity of the baseline with its values, redacted
 * where the caller may not read them (US-041 AC2); 404 for an entity outside the baseline.
 */
export async function fetchSolutionLandscapeEntity(
  id: string,
  entityId: number,
  fetchFn: typeof fetch = fetch,
): Promise<SolutionLandscapeEntity> {
  return orThrow(await api(fetchFn).get('/solutions/{id}/landscape/{entityId}', { path: { id, entityId } }))
}

/**
 * GET /solutions/{id}/deltas/{deltaId}: one delta with its version and, per attribute, the person who set it (US-168);
 * redacted like the list. A missing delta is a rejection with status 404.
 */
export function fetchSolutionDelta(
  id: string,
  deltaId: string,
  fetchFn: typeof fetch = fetch,
): Promise<{ ok: true; value: SolutionDelta } | { ok: false; rejection: Rejection }> {
  return api(fetchFn).get('/solutions/{id}/deltas/{deltaId}', { path: { id, deltaId } })
}

/**
 * PUT /solutions/{id}/deltas/{deltaId} with `If-Match` of the delta: replaces the changes of a delta `modified` (US-041);
 * 412 for a stale version, the other rejections are those of a capture, and 422 naming `deltaType` for another type.
 */
export function updateSolutionDelta(
  id: string,
  deltaId: string,
  update: SolutionDeltaUpdate,
  version: number,
  fetchFn: typeof fetch = fetch,
): Promise<{ ok: true; value: SolutionDelta } | { ok: false; rejection: Rejection }> {
  return api(fetchFn).put('/solutions/{id}/deltas/{deltaId}', { path: { id, deltaId }, body: update, version })
}

/** DELETE /solutions/{id}/deltas/{deltaId} with `If-Match` of the delta: 412 for a stale version, 409 for a completed solution. */
export async function deleteSolutionDelta(
  id: string,
  deltaId: string,
  version: number,
  fetchFn: typeof fetch = fetch,
): Promise<{ ok: true } | { ok: false; rejection: Rejection }> {
  const outcome = await api(fetchFn).delete('/solutions/{id}/deltas/{deltaId}', { path: { id, deltaId }, version })
  return outcome.ok ? { ok: true } : outcome
}

export type SolutionGoLivePreview = components['schemas']['SolutionGoLivePreview']
export type SolutionGoLiveResult = components['schemas']['SolutionGoLiveResult']
export type DeltaConflict = components['schemas']['DeltaConflict']
export type SolutionOpenIssue = components['schemas']['SolutionOpenIssue']
export type DeltaConflictChoice = components['schemas']['DeltaConflictResolution']['fields'][number]

/**
 * GET /solutions/{id}/go-live: what the go-live would do (US-152): counts, field conflicts and
 * the metamodel violations that become open issues; 409 for a completed solution.
 */
export async function fetchGoLivePreview(id: string, fetchFn: typeof fetch = fetch): Promise<SolutionGoLivePreview> {
  return orThrow(await api(fetchFn).get('/solutions/{id}/go-live', { path: { id } }))
}

/**
 * POST /solutions/{id}/go-live: takes the solution live. 409 `merge-required` with `conflicts`
 * for unresolved field conflicts, 409 `solution-completed`, 409 `entity-deleted`.
 */
export function goLiveSolution(
  id: string,
  fetchFn: typeof fetch = fetch,
): Promise<{ ok: true; value: SolutionGoLiveResult } | { ok: false; rejection: Rejection }> {
  return api(fetchFn).post('/solutions/{id}/go-live', { path: { id } })
}

/**
 * POST /solutions/{id}/deltas/{deltaId}/resolution with `If-Match` of the delta: resolves field conflicts of a delta with
 * the current value, the delta value or an own value; 412 for a stale version, 422 naming a field without a conflict.
 */
export function resolveDeltaConflicts(
  id: string,
  deltaId: string,
  fields: DeltaConflictChoice[],
  version: number,
  fetchFn: typeof fetch = fetch,
): Promise<{ ok: true; value: SolutionDelta } | { ok: false; rejection: Rejection }> {
  return api(fetchFn).post('/solutions/{id}/deltas/{deltaId}/resolution', { path: { id, deltaId }, body: { fields }, version })
}

/** GET /solutions/{id}/open-issues: the metamodel violations taken live by the go-live, each with its status (US-153). */
export async function fetchSolutionOpenIssues(id: string, fetchFn: typeof fetch = fetch): Promise<SolutionOpenIssue[]> {
  return orThrow(await api(fetchFn).get('/solutions/{id}/open-issues', { path: { id } }))
}

export type OpenIssueResolution = components['schemas']['SolutionOpenIssueResolution']['resolutions'][number]

/**
 * POST /solutions/{id}/open-issues/resolution: resolves open issues with a value or by removing it
 * (US-153); answers every issue of the solution. 422 names the issues in `invalidFields`, 403
 * without `solution:write` or `entity:write` or for a value the person may not write.
 */
export function resolveOpenIssues(
  id: string,
  resolutions: OpenIssueResolution[],
  fetchFn: typeof fetch = fetch,
): Promise<{ ok: true; value: SolutionOpenIssue[] } | { ok: false; rejection: Rejection }> {
  return api(fetchFn).post('/solutions/{id}/open-issues/resolution', { path: { id }, body: { resolutions } })
}
