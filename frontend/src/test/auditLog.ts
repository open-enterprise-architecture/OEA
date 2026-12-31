import type { AuditActor, AuditEvent, AuditEventSummary } from '../features/audit/api/auditLog'

// A fake backend for SCR-074 "Audit log" (us-182-read-audit-log): the list with its filters and a cursor over a set of events, the
// details with restricted, unreadable and valueless changes, and the search of actors. It records every request.

function me(displayName: string, permissions: string[]) {
  return {
    principal: { principalType: 'person', id: 9, displayName },
    mfaSatisfied: true,
    spellChecking: { enabled: true, styleHints: true, language: null },
    roles: [],
    permissions: permissions.map((permission) => ({ permission, grantedBy: [] })),
    csrfToken: 'csrf-audit-log',
  }
}

/** A person whose only role is the Auditor: reads the audit log and nothing else. */
export const ME_AUDITOR = me('Ada Auditor', ['audit:read'])
/** An architect without the permission. */
export const ME_ARCHITECT = me('Erika', ['portal:read', 'entity:read', 'entity:write'])
/** An auditor with read access to entities (the history link). */
export const ME_AUDITOR_READER = me('Ada Auditor', ['audit:read', 'entity:read'])

/** A reader of the portal who may also read the audit log: the page shows in the portal frame. */
export const ME_PORTAL_AUDITOR = me('Petra', ['portal:read', 'audit:read'])

export const ACTORS: AuditActor[] = [
  { actorType: 'person', actorRef: '11', name: 'Anna Meier' },
  { actorType: 'person', actorRef: '12', name: 'Anton Weber' },
  { actorType: 'service-account', actorRef: '21', name: 'Scanner' },
]

function summary(id: number, patch: Partial<AuditEventSummary> = {}): AuditEventSummary {
  return {
    id,
    occurredAt: new Date(Date.UTC(2026, 10, 14, 10, 0, 0) - id * 60_000).toISOString(),
    eventType: 'entity.updated',
    category: 'change',
    severity: 'info',
    outcome: 'success',
    actorType: 'person',
    actorRef: '11',
    actorDisplayName: 'Anna Meier',
    targetType: 'entity',
    targetId: String(100 + id),
    targetName: `Application ${id}`,
    entityId: 100 + id,
    changeCount: 1,
    ...patch,
  }
}

/** The events of the fake, latest first (ids 120 down to 1) with a few of other kinds. */
export function events(): AuditEventSummary[] {
  const list = Array.from({ length: 120 }, (_, index) => summary(120 - index))
  list[0] = summary(120, { eventType: 'authz.denied', category: 'security', severity: 'warning', outcome: 'denied', targetType: 'role', targetName: null, targetId: null, entityId: null, changeCount: 0 })
  list[1] = summary(119, { actorType: 'system', actorRef: null, actorDisplayName: null, eventType: 'audit.checkpoint', category: 'system', targetType: null, targetId: null, targetName: null, entityId: null, changeCount: 0 })
  list[2] = summary(118, { eventType: 'future.unknown-event', targetType: 'thing', targetName: '<b>Stored</b>' })
  return list
}

export const DETAILS: Record<number, Partial<AuditEvent>> = {
  120: { sourceIp: '203.0.113.9', requestId: 'req-120', details: { operation: 'getEntity', note: '<script>alert(1)</script>' }, changes: [] },
  119: { changes: [] },
  117: {
    sourceIp: '2001:db8::1',
    changes: [
      { propertyName: 'name', isSystemField: true, oldValue: null, newValue: null, redacted: false, unreadable: false },
      { propertyName: 'Vendor', isSystemField: false, oldValue: 'SAP', newValue: '', redacted: false, unreadable: false },
      { propertyName: 'Investment cost', isSystemField: false, oldValue: null, newValue: null, redacted: true, unreadable: false },
      { propertyName: 'Risk', isSystemField: false, oldValue: null, newValue: null, redacted: false, unreadable: true },
    ],
  },
}

export interface AuditLogApi {
  fetch: typeof fetch
  /** the paths with their query of every request, in order */
  requests: string[]
  /** the requests of the list and the details (not of /me) */
  reads: () => URL[]
}

export function auditLogApi(
  options: {
    me?: unknown
    /** the list answers with this status */
    failList?: number
    /** no event at all */
    empty?: boolean
    /** the details answer with this status */
    failDetails?: number
    /** the second page answers 503 */
    failSecondPage?: boolean
  } = {},
): AuditLogApi {
  const all = options.empty ? [] : events()
  const requests: string[] = []
  const json = (body: unknown, status = 200) =>
    new Response(JSON.stringify(body), {
      status,
      headers: { 'Content-Type': status < 400 ? 'application/json' : 'application/problem+json' },
    })
  const problem = (status: number, type: string) => json({ type: `urn:oea:problem:${type}`, title: 'Rejected', status, invalidFields: [] }, status)
  const matches = (event: AuditEventSummary, params: URLSearchParams) => {
    const types = params.getAll('eventType')
    const severities = params.getAll('severity')
    return (
      (!params.get('actorType') || event.actorType === params.get('actorType')) &&
      (!params.get('actorRef') || event.actorRef === params.get('actorRef')) &&
      (types.length === 0 || types.includes(event.eventType)) &&
      (!params.get('category') || event.category === params.get('category')) &&
      (severities.length === 0 || severities.includes(event.severity)) &&
      (!params.get('outcome') || event.outcome === params.get('outcome')) &&
      (!params.get('from') || event.occurredAt >= params.get('from')!) &&
      (!params.get('to') || event.occurredAt <= params.get('to')!)
    )
  }
  const fetchFn: typeof fetch = async (input) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    requests.push(url.pathname + url.search)
    if (url.pathname === '/api/v1/me') return json(options.me ?? ME_AUDITOR)
    if (url.pathname === '/api/v1/audit/actors') {
      const q = (url.searchParams.get('q') ?? '').toLowerCase()
      const type = url.searchParams.get('actorType')
      return json(ACTORS.filter((actor) => actor.name.toLowerCase().includes(q) && (!type || actor.actorType === type)))
    }
    if (url.pathname === '/api/v1/audit/events') {
      if (options.failList) return problem(options.failList, options.failList === 503 ? 'query-timeout' : 'internal-error')
      const params = url.searchParams
      const cursor = params.get('cursor')
      if (cursor && options.failSecondPage) return problem(503, 'query-timeout')
      const matching = all.filter((event) => matches(event, params))
      const size = Number(params.get('pageSize') ?? 50)
      const start = cursor ? Number(atob(cursor)) : 0
      const items = matching.slice(start, start + size)
      const next = start + size < matching.length ? btoa(String(start + size)) : null
      return json({ items, nextCursor: next })
    }
    const detail = /^\/api\/v1\/audit\/events\/(\d+)\/changes$/.exec(url.pathname)
    if (detail) {
      if (options.failDetails) return problem(options.failDetails, options.failDetails === 404 ? 'not-found' : 'internal-error')
      const id = Number(detail[1])
      const row = all.find((event) => event.id === id)
      if (!row) return problem(404, 'not-found')
      return json({
        id,
        chainSeq: 1000 + id,
        recordHash: 'ab'.repeat(32),
        eventType: row.eventType,
        category: row.category,
        severity: row.severity,
        outcome: row.outcome,
        occurredAt: row.occurredAt,
        actorType: row.actorType,
        actorRef: row.actorRef,
        actorDisplayName: row.actorDisplayName,
        source: 'API',
        targetType: row.targetType,
        targetId: row.targetId,
        entityId: row.entityId,
        changes: [],
        ...DETAILS[id],
      })
    }
    return problem(404, 'not-found')
  }
  return { fetch: fetchFn, requests, reads: () => requests.filter((path) => path.startsWith('/api/v1/audit')).map((path) => new URL(path, 'http://localhost')) }
}
