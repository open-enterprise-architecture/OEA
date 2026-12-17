import type { components } from '../shared/api/generated/schema'
import type { RecordedRequest } from './fetch'

/**
 * Test and story data and a fake backend for SCR-071 "Approval requests" (us-150-four-eyes-approval): the list with its status
 * and kind filter and its pages, the approval and the rejection with the answers of the contract (403 with the reason, 409).
 */
export type Request = components['schemas']['ApprovalRequest']

export function me(permissions: string[], id = 7, displayName = 'Paul') {
  return {
    principal: { principalType: 'person', id, displayName },
    mfaSatisfied: true,
    spellChecking: { enabled: true, styleHints: true, language: null },
    roles: [],
    permissions: permissions.map((permission) => ({ permission, grantedBy: [] })),
    csrfToken: 'csrf-approvals',
  }
}
export const ME_APPROVER = me(['role:assign'])
export const ME_READER = me(['entity:read'])

const person = (id: number, displayName: string) => ({ principalType: 'person' as const, id, displayName })
const requestedAt = '2026-12-10T09:00:00Z'
const expiresAt = '2026-12-17T09:00:00Z'

/** A pending assignment of `system-admin` to Erika, requested by Max. */
export const ASSIGNMENT: Request = {
  id: 'a1000000-0000-4000-8000-000000000001',
  kind: 'role-assignment',
  status: 'pending',
  person: person(30, 'Erika'),
  role: { id: 'system-admin', name: 'System Admin', privileged: true },
  assignmentId: 'b1000000-0000-4000-8000-000000000001',
  reason: 'Takes over the administration',
  requestedBy: person(8, 'Max'),
  requestedAt,
  expiresAt,
  sodConflict: false,
  permissions: [],
}
export const MAPPING: Request = {
  id: 'a1000000-0000-4000-8000-000000000002',
  kind: 'idp-group-mapping',
  status: 'pending',
  role: { id: 'security-admin', name: 'Security Admin', privileged: true },
  idpGroupMappingId: 'c1000000-0000-4000-8000-000000000001',
  proposedMapping: { authProviderId: 'd1000000-0000-4000-8000-000000000001', groupIdentifier: '3f1c2a5e-0000-4000-8000-000000000042', roleId: 'security-admin', active: true },
  requestedBy: person(8, 'Max'),
  requestedAt,
  expiresAt,
  sodConflict: false,
  permissions: [],
}
export const PERMISSION: Request = {
  id: 'a1000000-0000-4000-8000-000000000003',
  kind: 'role-permission',
  status: 'pending',
  role: { id: 'data-steward', name: 'Data steward', privileged: true },
  permissions: ['visibility:configure'],
  requestedBy: person(9, 'Sabine'),
  requestedAt,
  expiresAt,
  sodConflict: true,
}
export const REJECTED: Request = {
  ...ASSIGNMENT,
  id: 'a1000000-0000-4000-8000-000000000004',
  status: 'rejected',
  decidedBy: person(7, 'Paul'),
  decidedAt: '2026-12-11T09:00:00Z',
  decisionReason: 'Not needed',
}

export interface Backend {
  fetch: typeof fetch
  recorded: RecordedRequest[]
  /** the bodies of the decisions, by request ID and operation */
  decisions: { id: string; operation: string; body: unknown }[]
  /** the queries of the list requests */
  lists: URLSearchParams[]
}

export function problem(status: number, type: string, extra: object = {}) {
  return new Response(JSON.stringify({ type: `urn:oea:problem:${type}`, title: type, status, ...extra }), {
    status,
    headers: { 'Content-Type': 'application/problem+json' },
  })
}

export function backend(
  options: {
    me?: ReturnType<typeof me>
    requests?: Request[]
    /** the answer to the next decision instead of the success */
    decision?: Response
    /** the list fails with this answer */
    listProblem?: Response
  } = {},
): Backend {
  const recorded: RecordedRequest[] = []
  const decisions: Backend['decisions'] = []
  const lists: URLSearchParams[] = []
  // copies: a decision changes the status of the entry
  const requests = (options.requests ?? [ASSIGNMENT, MAPPING, PERMISSION, REJECTED]).map((entry) => ({ ...entry }))
  const json = (body: unknown, status = 200) =>
    new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
  const handler = async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    const method = init?.method ?? 'GET'
    recorded.push({ path: url.pathname, init })
    if (url.pathname === '/api/v1/me') return json(options.me ?? ME_APPROVER)
    if (url.pathname === '/api/v1/admin/approval-requests' && method === 'GET') {
      if (options.listProblem) return options.listProblem.clone()
      lists.push(url.searchParams)
      const status = url.searchParams.get('status') ?? 'pending'
      const kind = url.searchParams.get('kind')
      const page = Number(url.searchParams.get('page') ?? 0)
      const pageSize = Number(url.searchParams.get('pageSize') ?? 20)
      const matching = requests.filter((entry) => entry.status === status && (!kind || entry.kind === kind))
      return json({
        items: matching.slice(page * pageSize, (page + 1) * pageSize),
        page: { page, pageSize, totalElements: matching.length, totalPages: Math.ceil(matching.length / pageSize) },
      })
    }
    const decision = /^\/api\/v1\/admin\/approval-requests\/([^/]+)\/(approve|reject)$/.exec(url.pathname)
    if (decision && method === 'POST') {
      const id = decision[1]!
      const operation = decision[2]!
      decisions.push({ id, operation, body: init?.body ? JSON.parse(String(init.body)) : undefined })
      if (options.decision) return options.decision.clone()
      const entry = requests.find((candidate) => candidate.id === id)
      if (!entry) return problem(404, 'not-found')
      entry.status = operation === 'approve' ? 'approved' : 'rejected'
      return json(entry)
    }
    return problem(404, 'not-found')
  }
  return { fetch: handler as typeof fetch, recorded, decisions, lists }
}
