import type { components } from './generated/schema'
import { ifMatch } from './ifMatch'
import { readRejection, RequestRejected, type Rejection } from './problem'
import { currentCsrfToken } from './session'

// The change history of an entity (SCR-026, US-098; design D4, D5 of us-098-entity-history): the
// versions newest first with the fields they changed, without values, and the history visibility
// per role and metatype for security administration (section on SCR-032). The values of a version
// (US-099, US-100; design D4 of us-099-version-diff): its complete state and the net diff of two.
// The restore to an earlier version (US-101 to US-103; design D3, D5 of us-101-entity-restore):
// its preview and the restore itself, which requires `If-Match` with the current version.

export type EntityHistory = components['schemas']['EntityHistoryResponse']
export type EntityVersion = components['schemas']['EntityVersionSummary']
export type EntityVersionChange = components['schemas']['EntityVersionChange']
export type HistoryActor = components['schemas']['EntityHistoryActor']
export type EntityVersionState = components['schemas']['EntityVersionState']
export type EntityVersionField = components['schemas']['EntityVersionField']
export type EntityVersionDiff = components['schemas']['EntityVersionDiff']
export type FieldDiff = components['schemas']['FieldDiff']
export type EntityVersionDataType = components['schemas']['EntityVersionDataType']
export type RestorePreview = components['schemas']['RestorePreview']
export type RestoreField = components['schemas']['RestoreField']
export type RestoreResult = components['schemas']['RestoreResult']
export type RestoreReason = NonNullable<RestoreField['reason']>
export type RestoreConnection = components['schemas']['RestoreConnection']
export type RestoredField = components['schemas']['RestoredField']
export type RestoreWarning = RestorePreview['warnings'][number]
export type HistoryVisibilityEntry = components['schemas']['HistoryVisibilityEntry']
export type HistoryVisibilityMode = HistoryVisibilityEntry['mode']

/** The filters and the page of a history read. */
export interface HistoryQuery {
  from?: string
  to?: string
  actorId?: number
  page?: number
  pageSize?: number
  cursor?: string
}

const JSON_HEADERS = { Accept: 'application/json, application/problem+json' }
const HISTORY_VISIBILITY = '/api/v1/admin/history-visibility'

/**
 * GET /entities/{id}/history: one page of the versions. A reversed period is 400 naming `from`,
 * a cursor of another query 400 naming `cursor`, an unknown entity 404.
 */
export async function fetchEntityHistory(id: number, query: HistoryQuery = {}, fetchFn: typeof fetch = fetch): Promise<EntityHistory> {
  const params = new URLSearchParams()
  if (query.from) params.set('from', query.from)
  if (query.to) params.set('to', query.to)
  if (query.actorId !== undefined) params.set('actorId', String(query.actorId))
  if (query.page) params.set('page', String(query.page))
  if (query.pageSize) params.set('pageSize', String(query.pageSize))
  if (query.cursor) params.set('cursor', query.cursor)
  const search = params.toString()
  const response = await fetchFn(`/api/v1/entities/${id}/history${search ? `?${search}` : ''}`, {
    credentials: 'same-origin',
    headers: JSON_HEADERS,
  })
  if (!response.ok) {
    throw new RequestRejected(await readRejection(response))
  }
  return (await response.json()) as EntityHistory
}

/** GET /entities/{id}/versions/{version}: the complete state of a version; an unknown entity or version is 404. */
export async function fetchEntityVersion(id: number, version: number, fetchFn: typeof fetch = fetch): Promise<EntityVersionState> {
  const response = await fetchFn(`/api/v1/entities/${id}/versions/${version}`, { credentials: 'same-origin', headers: JSON_HEADERS })
  if (!response.ok) {
    throw new RequestRejected(await readRejection(response))
  }
  return (await response.json()) as EntityVersionState
}

/**
 * GET /entities/{id}/diff: the fields whose value differs between the states of `from` and `to`
 * (net diff). `from` below 1 or not before `to` is 400 naming `from`, an unknown version 404.
 */
export async function compareEntityVersions(id: number, from: number, to: number, fetchFn: typeof fetch = fetch): Promise<EntityVersionDiff> {
  const response = await fetchFn(`/api/v1/entities/${id}/diff?from=${from}&to=${to}`, { credentials: 'same-origin', headers: JSON_HEADERS })
  if (!response.ok) {
    throw new RequestRejected(await readRejection(response))
  }
  return (await response.json()) as EntityVersionDiff
}

/**
 * GET /entities/{id}/restore: what a restore to `targetVersion` would do. A target below 1 or not
 * before the current version is 400 naming `targetVersion`, a later one or an unknown entity 404.
 */
export async function fetchRestorePreview(id: number, targetVersion: number, fetchFn: typeof fetch = fetch): Promise<RestorePreview> {
  const response = await fetchFn(`/api/v1/entities/${id}/restore?targetVersion=${targetVersion}`, {
    credentials: 'same-origin',
    headers: JSON_HEADERS,
  })
  if (!response.ok) {
    throw new RequestRejected(await readRejection(response))
  }
  return (await response.json()) as RestorePreview
}

/**
 * POST /entities/{id}/restore with `If-Match` naming `currentVersion`: in full, or with `fields`
 * only the selected fields (us-104-partial-restore). A version changed meanwhile is 412
 * `stale-version` with `currentVersion`, nothing to restore 422 `nothing-to-restore`, an empty or
 * unknown selection 422 `validation-failed` naming `fields`.
 */
export async function restoreEntity(
  id: number,
  request: { targetVersion: number; currentVersion: number; reason?: string; fields?: string[] },
  fetchFn: typeof fetch = fetch,
): Promise<{ ok: true; value: RestoreResult } | { ok: false; rejection: Rejection }> {
  const csrfToken = currentCsrfToken()
  const reason = request.reason?.trim()
  const response = await fetchFn(`/api/v1/entities/${id}/restore`, {
    method: 'POST',
    credentials: 'same-origin',
    headers: {
      ...JSON_HEADERS,
      'Content-Type': 'application/json',
      'If-Match': `"${request.currentVersion}"`,
      ...(csrfToken ? { 'X-XSRF-TOKEN': csrfToken } : {}),
    },
    body: JSON.stringify({
      targetVersion: request.targetVersion,
      ...(reason ? { reason } : {}),
      ...(request.fields ? { fields: request.fields } : {}),
    }),
  })
  if (!response.ok) {
    return { ok: false, rejection: await readRejection(response) }
  }
  return { ok: true, value: (await response.json()) as RestoreResult }
}

/** The configured entries of the history visibility with the version of the settings. */
export interface HistoryVisibilityConfig {
  entries: HistoryVisibilityEntry[]
  version: number
}

/** GET /admin/history-visibility: the configured entries; a pair that is not listed is `show-restricted`. */
export async function fetchHistoryVisibility(fetchFn: typeof fetch = fetch): Promise<HistoryVisibilityConfig> {
  const response = await fetchFn(HISTORY_VISIBILITY, { credentials: 'same-origin', headers: JSON_HEADERS })
  if (!response.ok) {
    throw new RequestRejected(await readRejection(response))
  }
  const body = (await response.json()) as { entries: HistoryVisibilityEntry[]; version: number }
  return { entries: body.entries, version: body.version }
}

/**
 * PUT /admin/history-visibility with `If-Match`: sets the listed entries (1 to 500). A version changed meanwhile is 412,
 * an unknown role or metatype is `validation-failed` (422) with `invalidFields` such as `entries[0].roleId`; nothing
 * changes then.
 */
export async function updateHistoryVisibility(
  entries: HistoryVisibilityEntry[],
  version: number,
  fetchFn: typeof fetch = fetch,
): Promise<{ ok: true; value: HistoryVisibilityConfig } | { ok: false; rejection: Rejection }> {
  const csrfToken = currentCsrfToken()
  const response = await fetchFn(HISTORY_VISIBILITY, {
    method: 'PUT',
    credentials: 'same-origin',
    headers: {
      ...JSON_HEADERS,
      'Content-Type': 'application/json',
      'If-Match': ifMatch(version),
      ...(csrfToken ? { 'X-XSRF-TOKEN': csrfToken } : {}),
    },
    body: JSON.stringify({ entries }),
  })
  if (!response.ok) {
    return { ok: false, rejection: await readRejection(response) }
  }
  const body = (await response.json()) as { entries: HistoryVisibilityEntry[]; version: number }
  return { ok: true, value: { entries: body.entries, version: body.version } }
}
