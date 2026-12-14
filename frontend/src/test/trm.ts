/**
 * Test and story data and a fake backend for the Technical Reference Model (SCR-033, us-115-trm-categories): the tree with its
 * review state, one category, the creation and the whole-form save with the version, the deletion preview and the move.
 */
import type { components } from '../shared/api/generated/schema'
import type { RecordedRequest } from './fetch'

export type FakeNode = components['schemas']['TrmCategoryNode']
export type FakeCategory = components['schemas']['TrmCategory']

function me(displayName: string, id: number, permissions: string[]) {
  return {
    principal: { principalType: 'person', id, displayName },
    mfaSatisfied: true,
    spellChecking: { enabled: false, styleHints: false, language: null },
    roles: [],
    permissions: permissions.map((permission) => ({ permission, grantedBy: [] })),
    csrfToken: 'csrf-trm',
  }
}

export const ME_READER = me('Rita', 41, ['portal:read', 'entity:read'])
export const ME_WRITER = me('Wanda', 42, ['portal:read', 'entity:read', 'entity:write'])
export const ME_OWNER = me('Otto', 43, ['portal:read', 'entity:read', 'entity:write', 'entity:delete'])

export const SBBS = [
  { entityId: 5001, name: 'PostgreSQL 17' },
  { entityId: 5002, name: 'MariaDB 11' },
  { entityId: 5003, name: 'Oracle 12c' },
]

export function node(entityId: number, name: string, parentEntityId: number | null, level: number, extra: Partial<FakeNode> = {}): FakeNode {
  return {
    entityId,
    name,
    parentEntityId,
    level,
    sourcePackage: null,
    preferredStandard: null,
    acceptedAlternativeCount: 0,
    deprecatedOptionCount: 0,
    classifiedEntityCount: 0,
    lastReviewed: '2026-12-01',
    lastReviewedRestricted: false,
    stale: false,
    ...extra,
  } as FakeNode
}

/** Platform (1) > Database (2, stale, preferred standard) > Cache (3); and the imported Network (4). */
export const NODES: FakeNode[] = [
  node(100, 'Platform', null, 1),
  node(101, 'Database', 100, 2, {
    stale: true,
    lastReviewed: '2025-01-10',
    preferredStandard: { entityId: 5001, name: 'PostgreSQL 17', governanceStatus: 'approved' } as never,
    acceptedAlternativeCount: 1,
    deprecatedOptionCount: 1,
    classifiedEntityCount: 3,
  }),
  node(102, 'Cache', 101, 3),
  node(103, 'Network', null, 1, { sourcePackage: { packageId: 'togaf', version: '10', name: 'TOGAF' } as never }),
]

export function categoryOf(base: FakeNode, extra: Partial<FakeCategory> = {}): FakeCategory {
  return {
    entityId: base.entityId,
    version: 1,
    name: base.name,
    description: 'The data stores',
    evaluationCriteria: 'Open source, SQL',
    evaluationCriteriaRestricted: false,
    parentEntityId: base.parentEntityId,
    level: base.level,
    sourcePackage: base.sourcePackage,
    preferredStandard: base.preferredStandard,
    acceptedAlternatives: base.acceptedAlternativeCount > 0 ? [{ entityId: 5002, name: 'MariaDB 11', governanceStatus: 'approved' }] : [],
    deprecatedOptions: base.deprecatedOptionCount > 0 ? [{ entityId: 5003, name: 'Oracle 12c', governanceStatus: 'deprecated' }] : [],
    classifiedEntityCount: base.classifiedEntityCount,
    lastReviewed: base.lastReviewed,
    lastReviewedRestricted: false,
    stale: base.stale,
    ...extra,
  } as unknown as FakeCategory
}

export interface TrmOptions {
  recorded?: RecordedRequest[]
  me?: unknown
  nodes?: FakeNode[]
  missingParts?: string[]
  failTree?: boolean
  /** the answer of the next PUT of a category */
  putAnswer?: { status: number; body: unknown }
  /** the answer of the move */
  parentAnswer?: { status: number; body: unknown }
  /** the answer of the delete */
  deleteAnswer?: { status: number; body: unknown }
}

const problem = (status: number, extra: object = {}) => ({ type: `urn:oea:problem:${status === 412 ? 'stale-version' : status === 422 ? 'validation-failed' : 'x'}`, title: 'Problem', status, ...extra })

function json(status: number, body: unknown, contentType = 'application/json', headers: Record<string, string> = {}): Response {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': contentType, ...headers } })
}

export function trmApi(options: TrmOptions = {}): typeof fetch {
  const nodes = options.nodes ?? NODES
  const recorded = options.recorded ?? []
  return async (input, init) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://fake')
    recorded.push({ path: url.pathname + url.search, init })
    const path = url.pathname
    const method = init?.method ?? 'GET'
    if (path === '/api/v1/me') return json(200, options.me ?? ME_OWNER)
    if (path === '/api/v1/continuum/trm' && method === 'GET') {
      if (options.failTree) return json(500, problem(500), 'application/problem+json')
      const months = Number(url.searchParams.get('staleMonths') ?? 12)
      // a stale flag that follows the interval: 6 months marks one more category
      const items = nodes.map((entry) => (months <= 6 && entry.entityId === 102 ? { ...entry, stale: true } : entry))
      return json(200, { items: options.missingParts?.length ? [] : items, truncated: false, missingParts: options.missingParts ?? [] })
    }
    if (path === '/api/v1/continuum/trm' && method === 'POST') {
      const body = JSON.parse(String(init?.body))
      return json(201, categoryOf(node(900, body.name, body.parentEntityId ?? null, 1)), 'application/json', { ETag: '"1"' })
    }
    const one = /^\/api\/v1\/continuum\/trm\/(\d+)$/.exec(path)
    if (one) {
      const found = nodes.find((entry) => entry.entityId === Number(one[1]))
      if (!found) return json(404, problem(404), 'application/problem+json')
      if (method === 'PUT') {
        if (options.putAnswer) return json(options.putAnswer.status, options.putAnswer.body, options.putAnswer.status >= 400 ? 'application/problem+json' : 'application/json')
        const body = JSON.parse(String(init?.body))
        return json(200, categoryOf(found, { version: 2, name: body.name, lastReviewed: '2026-12-14', stale: false }))
      }
      return json(200, categoryOf(found))
    }
    const parent = /^\/api\/v1\/entities\/(\d+)\/parent$/.exec(path)
    if (parent) {
      const answer = options.parentAnswer ?? { status: 200, body: { entityId: Number(parent[1]), version: 2 } }
      return json(answer.status, answer.body, answer.status >= 400 ? 'application/problem+json' : 'application/json')
    }
    const preview = /^\/api\/v1\/entities\/(\d+)\/deletion$/.exec(path)
    if (preview) {
      const found = nodes.find((entry) => entry.entityId === Number(preview[1]))
      return json(200, { entity: { id: Number(preview[1]), name: found?.name ?? '', version: 1 }, childCount: 1, connectionCount: 2, solutions: [] })
    }
    const entity = /^\/api\/v1\/entities\/(\d+)$/.exec(path)
    if (entity && method === 'DELETE') {
      const answer = options.deleteAnswer ?? { status: 200, body: { deleted: [Number(entity[1])] } }
      return json(answer.status, answer.body, answer.status >= 400 ? 'application/problem+json' : 'application/json')
    }
    if (path === '/api/v1/continuum/building-blocks') {
      return json(200, { items: SBBS.map((sbb) => ({ ...sbb, kind: 'sbb' })), nextCursor: null })
    }
    return json(404, problem(404), 'application/problem+json')
  }
}

export { problem as trmProblem }
