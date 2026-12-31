import { api, orThrow, type Outcome } from '../../../shared/api/client'
import type { components } from '../../../shared/api/generated/schema'

// The audit log (SCR-074, US-182, design D2 to D6 of us-182-read-audit-log): the list with filters and a cursor,
// the details of an event with its changes, and the search of actors. Reading needs `audit:read`.
export type AuditEventSummary = components['schemas']['AuditEventSummary']
export type AuditEventPage = components['schemas']['AuditEventPage']
export type AuditEvent = components['schemas']['AuditEvent']
export type AuditEventChange = components['schemas']['AuditEventChange']
export type AuditActor = components['schemas']['AuditActor']
export type AuditActorType = components['schemas']['AuditActorType']

export const AUDIT_PAGE_SIZE = 50
/** The limits of the contract: at most 20 event types, the actor search starts at 2 characters. */
export const MAX_EVENT_TYPES = 20
export const MIN_ACTOR_SEARCH = 2

export const CATEGORIES = ['change', 'security', 'access', 'system'] as const
export const SEVERITIES = ['info', 'warning', 'high', 'critical'] as const
export const OUTCOMES = ['success', 'failure', 'denied'] as const
export const ACTOR_TYPES = ['person', 'service-account', 'system-admin-account', 'system', 'unauthenticated'] as const

/** The filters of the list, as the request sends them. `from` and `to` are instants (ISO 8601). */
export interface AuditQuery {
  from?: string
  to?: string
  actorType?: AuditActorType
  actorRef?: string
  eventType?: string[]
  category?: (typeof CATEGORIES)[number]
  severity?: (typeof SEVERITIES)[number][]
  outcome?: (typeof OUTCOMES)[number]
}

/** GET /audit/events: one page, latest first; the cursor of the previous page leads to the next. */
export function fetchAuditEvents(
  query: AuditQuery,
  cursor: string | undefined,
  fetchFn: typeof fetch = fetch,
  background = false,
): Promise<Outcome<AuditEventPage>> {
  return api(fetchFn).get('/audit/events', {
    query: {
      from: query.from,
      to: query.to,
      actorType: query.actorType,
      actorRef: query.actorRef,
      eventType: query.eventType?.length ? query.eventType : undefined,
      category: query.category,
      severity: query.severity?.length ? query.severity : undefined,
      outcome: query.outcome,
      pageSize: AUDIT_PAGE_SIZE,
      cursor,
    },
    background,
  })
}

/** GET /audit/events/{id}/changes: the event with its technical details and the changed properties. */
export function fetchAuditEvent(id: number, fetchFn: typeof fetch = fetch): Promise<Outcome<AuditEvent>> {
  return api(fetchFn).get('/audit/events/{id}/changes', { path: { id } })
}

/** GET /audit/actors: actors of one kind with at least one event whose name contains the text (at most 20). */
export async function searchAuditActors(
  q: string,
  actorType: 'person' | 'service-account' | 'system-admin-account',
  fetchFn: typeof fetch = fetch,
): Promise<AuditActor[]> {
  return orThrow(await api(fetchFn).get('/audit/actors', { query: { q, actorType } }))
}
