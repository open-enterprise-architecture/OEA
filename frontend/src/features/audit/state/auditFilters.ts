import en from '../../../i18n/en.json'
import type { LocationQuery, LocationQueryRaw } from 'vue-router'
import {
  ACTOR_TYPES,
  CATEGORIES,
  MAX_EVENT_TYPES,
  OUTCOMES,
  SEVERITIES,
  type AuditActorType,
  type AuditQuery,
} from '../api/auditLog'

// The filters of the audit log as the page keeps them: in the query of the route, so that a reload and a link keep them
// (design D6 of us-182-read-audit-log). The period is two local days; the request carries their first and last millisecond.

export interface AuditFilters {
  /** `YYYY-MM-DD`, the local day of the first millisecond */
  from: string
  /** `YYYY-MM-DD`, the local day of the last millisecond */
  to: string
  actorType?: AuditActorType
  actorRef?: string
  /** the name of the chosen actor, only to show it after a reload */
  actorName?: string
  eventTypes: string[]
  category?: (typeof CATEGORIES)[number]
  severities: (typeof SEVERITIES)[number][]
  outcome?: (typeof OUTCOMES)[number]
}

export const NO_FILTERS: AuditFilters = { from: '', to: '', eventTypes: [], severities: [] }

const DAY = /^(\d{4})-(\d{2})-(\d{2})$/

/** The local day as an instant: its first millisecond, or its last one. */
export function instantOf(day: string, end: boolean): string | undefined {
  const match = DAY.exec(day)
  if (!match) return undefined
  const [year, month, date] = [Number(match[1]), Number(match[2]) - 1, Number(match[3])]
  const value = end ? new Date(year, month, date, 23, 59, 59, 999) : new Date(year, month, date, 0, 0, 0, 0)
  // a day that does not exist (2026-02-31) would roll over into the next month
  return value.getFullYear() === year && value.getMonth() === month && value.getDate() === date ? value.toISOString() : undefined
}

/** The request of the filters. */
export function toQuery(filters: AuditFilters): AuditQuery {
  const kinded = filters.actorType !== undefined
  return {
    from: instantOf(filters.from, false),
    to: instantOf(filters.to, true),
    actorType: filters.actorType,
    actorRef: kinded ? filters.actorRef : undefined,
    eventType: filters.eventTypes.slice(0, MAX_EVENT_TYPES),
    category: filters.category,
    severity: filters.severities,
    outcome: filters.outcome,
  }
}

/** Whether the period is reversed: the request would be rejected. */
export function periodReversed(filters: AuditFilters): boolean {
  const from = instantOf(filters.from, false)
  const to = instantOf(filters.to, true)
  return from !== undefined && to !== undefined && from > to
}

export function isFiltered(filters: AuditFilters): boolean {
  return JSON.stringify(toQuery(filters)) !== JSON.stringify(toQuery(NO_FILTERS))
}

function all(value: LocationQuery[string]): string[] {
  return (Array.isArray(value) ? value : [value]).filter((item): item is string => typeof item === 'string' && item !== '')
}

function one<T extends string>(value: LocationQuery[string], allowed: readonly T[]): T | undefined {
  return all(value).find((item): item is T => (allowed as readonly string[]).includes(item))
}

/** The filters of a route query; a value the page does not know is dropped. */
export function fromRoute(query: LocationQuery): AuditFilters {
  const actorType = one(query.actorType, ACTOR_TYPES)
  const ref = all(query.actorRef)[0]
  return {
    from: all(query.from).find((day) => DAY.test(day)) ?? '',
    to: all(query.to).find((day) => DAY.test(day)) ?? '',
    actorType,
    actorRef: actorType && ref ? ref : undefined,
    actorName: actorType && ref ? all(query.actorName)[0] : undefined,
    eventTypes: all(query.eventType).slice(0, MAX_EVENT_TYPES),
    category: one(query.category, CATEGORIES),
    severities: all(query.severity).filter((item): item is (typeof SEVERITIES)[number] => (SEVERITIES as readonly string[]).includes(item)),
    outcome: one(query.outcome, OUTCOMES),
  }
}

/** The route query of the filters; unset filters are left out. */
export function toRoute(filters: AuditFilters): LocationQueryRaw {
  return {
    from: filters.from || undefined,
    to: filters.to || undefined,
    actorType: filters.actorType,
    actorRef: filters.actorType ? filters.actorRef : undefined,
    actorName: filters.actorType && filters.actorRef ? filters.actorName : undefined,
    eventType: filters.eventTypes.length ? filters.eventTypes : undefined,
    category: filters.category,
    severity: filters.severities.length ? filters.severities : undefined,
    outcome: filters.outcome,
  }
}

function flatten(node: unknown, prefix: string, out: string[]): void {
  Object.entries(node as Record<string, unknown>).forEach(([key, value]) => {
    if (typeof value === 'string') out.push(prefix + key)
    else flatten(value, `${prefix}${key}.`, out)
  })
}

/** The event types that have a text, in the order of the bundle (all of `docs/audit-event-catalog.md`). */
export const KNOWN_EVENT_TYPES: string[] = (() => {
  const types: string[] = []
  flatten(en.auditLog.events, '', types)
  return types
})()
