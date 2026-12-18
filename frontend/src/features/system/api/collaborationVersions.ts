import type { components } from '../../../shared/api/generated/schema'
import { api, type Outcome } from '../../../shared/api/client'

// The setting "Versions of the diagram history" of SCR-038 (US-162, design D7 of us-162-diagram-co-editing): the idle and the
// maximum window of a version per author, in minutes. A write sends the version it read (`ETag`, ADR-052).

export type CollaborationVersionSettings = components['schemas']['CollaborationVersionSettings']

export type { Outcome }

/** The limits in minutes: idle 1 to 60, maximum 5 to 240 and not below idle. */
export const VERSION_WINDOWS = { idle: { min: 1, max: 60 }, max: { min: 5, max: 240 } } as const

export function fetchCollaborationVersions(fetchFn: typeof fetch = fetch): Promise<Outcome<CollaborationVersionSettings>> {
  return api(fetchFn).get('/admin/settings/collaboration-versions')
}

/** PUT with `If-Match`: 400 for a value out of range or a maximum below the idle window, 412 for a stale version. */
export function updateCollaborationVersions(
  setting: { idleMinutes: number; maxMinutes: number },
  version: number,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<CollaborationVersionSettings>> {
  return api(fetchFn).put('/admin/settings/collaboration-versions', { body: setting, version })
}
