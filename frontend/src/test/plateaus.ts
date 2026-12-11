import type { Plateau, PlateauBlueprint, PlateauGoLivePreview } from '../features/solution/api/plateaus'
import { continuumModel } from './continuum'
import type { DeltaConflict } from '../features/solution/api/solutions'
import type { DocumentationConflictRef } from '../features/documentation/api/solutionDocumentation'

// A fake backend for SCR-065 and the plateau field of SCR-060 (us-084-plateaus): the plateaus in
// the order of the overview, creating one with the rules of REQ-084 (one baseline, a predecessor
// and a basis for target and transition plateaus, a unique name), and editing one with the
// read-only protection of a realized plateau (US-089) and the lock of the predecessor while
// solutions target it.

function me(displayName: string, permissions: string[]) {
  return {
    principal: { principalType: 'person', id: 14, displayName },
    mfaSatisfied: true,
    spellChecking: { enabled: true, styleHints: true, language: null },
    roles: [],
    permissions: permissions.map((permission) => ({ permission, grantedBy: [] })),
    csrfToken: 'csrf-plateaus',
  }
}

export const ME_ENTERPRISE_ARCHITECT = me('Kurt', [
  'portal:read',
  'entity:read',
  'entity:write',
  'plateau:write',
  'plateau:go-live',
  'solution:write',
])
export const ME_PLATEAU_READER = me('Michael', ['portal:read', 'entity:read', 'solution:write'])

export const BASELINE_ID = 'b1000000-0000-4000-8000-000000000001'
export const TARGET_2027_ID = 'b1000000-0000-4000-8000-000000000002'
export const PHASE_1_ID = 'b1000000-0000-4000-8000-000000000003'
export const REALIZED_ID = 'b1000000-0000-4000-8000-000000000004'
export const TARGET_2028_ID = 'b1000000-0000-4000-8000-000000000005'

export function plateau(overrides: Partial<Plateau> & Pick<Plateau, 'id' | 'name' | 'status'>): Plateau {
  return {
    description: null,
    succeeds: null,
    basis: null,
    validFrom: null,
    validTo: null,
    solutionCount: 0,
    blueprint: null,
    createdAt: '2026-11-01T09:00:00Z',
    createdBy: { id: 14, name: 'Kurt' },
    updatedAt: null,
    version: 1,
    ...overrides,
  }
}

export const PLATEAUS: Plateau[] = [
  plateau({ id: BASELINE_ID, name: 'Baseline 2026-Q2', status: 'baseline', validFrom: '2026-04-01', description: 'The landscape in production.' }),
  plateau({
    id: PHASE_1_ID,
    name: 'Phase 1 – Salesforce introduction',
    status: 'transition',
    succeeds: BASELINE_ID,
    basis: 'catalog',
    validFrom: '2027-01-01',
    solutionCount: 1,
  }),
  plateau({
    id: TARGET_2027_ID,
    name: 'Target Cloud Migration 2027',
    status: 'target',
    succeeds: BASELINE_ID,
    basis: 'catalog',
    validFrom: '2027-07-01',
    description: 'All business applications run in the cloud.',
    solutionCount: 2,
  }),
  plateau({ id: TARGET_2028_ID, name: 'Target 2028', status: 'target', succeeds: TARGET_2027_ID, basis: 'predecessor', validFrom: null }),
  plateau({ id: REALIZED_ID, name: 'Baseline 2025', status: 'realized', validFrom: '2025-01-01', validTo: '2026-04-01' }),
]

/** The reference architectures of the fake: the approved ones are offered as blueprints (us-109-patterns-reference-architectures). */
export const REFERENCES = [
  { entityId: 701, name: 'Cloud-Native Platform', approved: true },
  { entityId: 702, name: 'Banking Core Platform', approved: true },
  { entityId: 703, name: 'Draft Platform', approved: false },
]

/** The target of a blueprint in the fake: three ABBs and one pattern. */
export const TARGET: PlateauBlueprint = {
  blueprint: { entityId: 701, name: 'Cloud-Native Platform', state: 'approved' },
  abbs: [
    { entityId: 711, name: 'API Gateway', covered: true },
    { entityId: 712, name: 'Event Bus', covered: true },
    { entityId: 713, name: 'Identity Provider', covered: false },
  ],
  patterns: [{ entityId: 721, name: 'Sidecar' }],
  abbCount: 3,
  patternCount: 1,
  coveredAbbCount: 2,
}

export interface PlateauApi {
  fetch: typeof fetch
  posts: Record<string, unknown>[]
  puts: { id: string; body: Record<string, unknown> }[]
  goLives: { id: string; name: string }[]
  /** the `If-Match` of every write of a plateau, in order (ADR-052) */
  ifMatches: (string | null)[]
  /** the requests to the library of reference architectures and to the target of a plateau, in order */
  lookups: string[]
}

/** The solutions of Target Cloud Migration 2027 that go live with it (US-157). */
export const GO_LIVE_SOLUTIONS = [
  { id: '5d000000-0000-4000-8000-0000000000c1', name: 'CRM Replacement', status: 'draft' as const },
  { id: '5d000000-0000-4000-8000-0000000000c2', name: 'ERP Extension', status: 'approved' as const },
]

/** The preview of the go-live of Target Cloud Migration 2027, with conflicts of a solution if given. */
export function goLivePreview(options: { conflicts?: DeltaConflict[]; documentation?: DocumentationConflictRef[]; warnings?: boolean; deletions?: boolean } = {}): PlateauGoLivePreview {
  const counts = { created: 1, modified: 2, retired: 1, retiredConnections: 0, notInMetamodel: 0, documentsChanged: 0 }
  const warnings = options.warnings ?? true
  return {
    plateauId: TARGET_2027_ID,
    baselineId: BASELINE_ID,
    counts,
    solutions: GO_LIVE_SOLUTIONS.map((solution, index) => ({
      ...solution,
      status: warnings ? solution.status : 'approved',
      counts,
      conflicts: index === 1 ? (options.conflicts ?? []) : [],
      documentationConflicts: index === 1 ? (options.documentation ?? []) : [],
      deletionConflicts:
        index === 1 && options.deletions ? [{ deltaId: '5d000000-0000-4000-8000-0000000000d1', deltaType: 'modified' as const, entityId: 12, entityName: 'ERP-Core' }] : [],
    })),
    violations: [],
    warnings: warnings ? { notApproved: ['CRM Replacement'], openIssues: 2 } : { notApproved: [], openIssues: 0 },
  }
}

const ORDER = { baseline: 0, transition: 1, target: 1, realized: 2 }

export function plateauApi(
  options: {
    me?: unknown
    plateaus?: Plateau[]
    status?: number
    goLive?: PlateauGoLivePreview
    conflictsOnce?: boolean
    /** someone else changes the plateau (description, version +1) before the next write of it: 412 (ADR-052) */
    staleOnce?: boolean
    /** every write is answered with 428, as if the client had sent no If-Match */
    answer428?: boolean
    /** the continuum model lacks a part of the blueprint: the dialog shows the blueprint read-only */
    noBlueprintParts?: boolean
    /** the answer of the target of a plateau; the target of the fake without */
    target?: PlateauBlueprint
    /** reference architectures that were approved when listed and are not any more when written: the write answers 422 */
    unapproved?: number[]
  } = {},
): PlateauApi {
  const plateaus = (options.plateaus ?? PLATEAUS).map((candidate) => ({ ...candidate }))
  const posts: Record<string, unknown>[] = []
  const puts: { id: string; body: Record<string, unknown> }[] = []
  const goLives: { id: string; name: string }[] = []
  let preview = options.goLive ?? goLivePreview()
  let staleOnce = options.staleOnce
  const ifMatches: (string | null)[] = []
  const lookups: string[] = []
  /** 428 without If-Match, 412 for another version than the current one; undefined when the write may proceed. */
  const precondition = (found: Plateau, init?: RequestInit): Response | undefined => {
    const header = new Headers(init?.headers).get('If-Match')
    ifMatches.push(header)
    if (header === null || options.answer428) {
      return json({ type: 'urn:oea:problem:precondition-required', title: 'If-Match required', status: 428 }, 428)
    }
    if (staleOnce) {
      staleOnce = false
      Object.assign(found, { description: 'Changed by Anna', version: found.version + 1 })
    }
    if (header !== `"${found.version}"`) {
      return json({ type: 'urn:oea:problem:stale-version', title: 'Changed meanwhile', status: 412, currentVersion: found.version }, 412)
    }
    return undefined
  }
  let next = 10
  const json = (body: unknown, status = 200) =>
    new Response(JSON.stringify(body), { status, headers: { 'Content-Type': status < 400 ? 'application/json' : 'application/problem+json' } })
  const invalid = (field: string | null, detail: string) =>
    json({ type: 'urn:oea:problem:validation-failed', title: 'Invalid plateau', status: 422, detail, invalidFields: field ? [field] : [] }, 422)
  const sorted = () =>
    [...plateaus].sort(
      (a, b) =>
        ORDER[a.status] - ORDER[b.status] ||
        (a.status === 'realized' ? (b.validTo ?? '').localeCompare(a.validTo ?? '') : 0) ||
        (a.validFrom ?? '9999').localeCompare(b.validFrom ?? '9999') ||
        a.name.toLowerCase().localeCompare(b.name.toLowerCase()),
    )
  const taken = (name: string, except?: string) =>
    plateaus.some((candidate) => candidate.id !== except && candidate.name.toLowerCase() === name.trim().toLowerCase())
  const predecessor = (body: Record<string, unknown>) => {
    const found = plateaus.find((candidate) => candidate.id === body.succeeds)
    return found && found.status !== 'realized' ? found : undefined
  }
  const referenceName = (id: number) => REFERENCES.find((reference) => reference.entityId === id)?.name ?? null
  const selectable = (id: number) => !(options.unapproved ?? []).includes(id) && REFERENCES.some((reference) => reference.entityId === id && reference.approved)
  const fetchFn: typeof fetch = async (input, init) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    const method = init?.method ?? 'GET'
    if (url.pathname === '/api/v1/me') return json(options.me ?? ME_ENTERPRISE_ARCHITECT)
    if (options.status) return json({ type: 'urn:oea:problem:forbidden', status: options.status }, options.status)
    if (url.pathname === '/api/v1/metamodel/continuum-model') return json(continuumModel(false, options.noBlueprintParts))
    if (url.pathname === '/api/v1/continuum/building-blocks' && method === 'GET') {
      lookups.push(url.pathname + url.search)
      const q = (url.searchParams.get('q') ?? '').toLowerCase()
      const approved = url.searchParams.get('approved') === 'true'
      const items = REFERENCES.filter((reference) => (!approved || reference.approved) && reference.name.toLowerCase().includes(q)).map((reference) => ({
        entityId: reference.entityId,
        name: reference.name,
        kind: 'referenceArchitecture',
      }))
      return json({ items, nextCursor: null })
    }
    const blueprint = /^\/api\/v1\/plateaus\/([^/]+)\/blueprint$/.exec(url.pathname)
    if (blueprint && method === 'GET') {
      lookups.push(url.pathname)
      return json(options.target ?? TARGET)
    }
    if (url.pathname === '/api/v1/plateaus' && method === 'GET') return json(sorted())
    if (url.pathname === '/api/v1/plateaus' && method === 'POST') {
      const body = JSON.parse(String(init?.body)) as Record<string, unknown>
      posts.push(body)
      const name = String(body.name ?? '')
      if (name.trim() === '') return invalid('name', 'The name must not be blank.')
      if (taken(name)) return invalid('name', `Name '${name.trim()}' is already taken`)
      if (body.status === 'baseline') {
        if (plateaus.some((candidate) => candidate.status === 'baseline')) return invalid('status', 'A baseline plateau already exists')
      } else {
        if (!plateaus.some((candidate) => candidate.status === 'baseline')) {
          return invalid('status', 'No baseline plateau exists. Create an initial baseline first.')
        }
        if (!predecessor(body)) return invalid('succeeds', 'A target or transition plateau needs a predecessor.')
        if (!body.basis) return invalid('basis', 'A target or transition plateau needs the basis catalog or predecessor.')
      }
      const created = plateau({
        id: `b1000000-0000-4000-8000-0000000000${next++}`,
        name: name.trim(),
        status: body.status as Plateau['status'],
        description: (body.description as string | undefined) ?? null,
        succeeds: (body.succeeds as string | undefined) ?? null,
        basis: (body.basis as Plateau['basis']) ?? null,
        validFrom: (body.validFrom as string | undefined) ?? null,
        blueprint: ((): Plateau['blueprint'] => (body.blueprintId ? { entityId: Number(body.blueprintId), name: referenceName(Number(body.blueprintId)), state: 'approved' } : null))(),
      })
      if (body.blueprintId && !selectable(Number(body.blueprintId))) return invalid('blueprintId', 'The blueprint must be an approved reference architecture.')
      plateaus.push(created)
      return json(created, 201)
    }
    const goLive = /^\/api\/v1\/plateaus\/([^/]+)\/go-live$/.exec(url.pathname)
    if (goLive && method === 'GET') return json(preview)
    if (goLive && method === 'POST') {
      const id = decodeURIComponent(goLive[1]!)
      const name = String((JSON.parse(String(init?.body)) as { name: string }).name)
      const found = plateaus.find((candidate) => candidate.id === id)!
      const refused = precondition(found, init)
      if (refused) return refused
      goLives.push({ id, name })
      if (name !== found.name) return invalid('name', 'Enter the exact name of the plateau to confirm the go-live.')
      if (preview.solutions.some((solution) => solution.deletionConflicts.length > 0)) {
        return json({ type: 'urn:oea:problem:entity-deleted', title: 'Entity deleted', status: 409, deltaIds: [] }, 409)
      }
      if (preview.solutions.some((solution) => solution.conflicts.length > 0)) {
        return json({ type: 'urn:oea:problem:merge-required', title: 'Merge required', status: 409 }, 409)
      }
      const old = plateaus.find((candidate) => candidate.status === 'baseline')!
      Object.assign(old, { status: 'realized', validTo: '2026-11-17', version: old.version + 1 })
      Object.assign(found, { status: 'baseline', validFrom: '2026-11-17', succeeds: null, basis: null, version: found.version + 1 })
      return json({ baseline: found, realized: old, solutions: [] })
    }
    // a resolution of the merge dialog clears the conflicts of the preview
    if (/^\/api\/v1\/solutions\/[^/]+\/deltas\/[^/]+\/resolution$/.test(url.pathname) && method === 'POST') {
      preview = { ...preview, solutions: preview.solutions.map((solution) => ({ ...solution, conflicts: [] })) }
      return json({})
    }
    const match = /^\/api\/v1\/plateaus\/([^/]+)$/.exec(url.pathname)
    if (match && method === 'PUT') {
      const id = decodeURIComponent(match[1]!)
      const body = JSON.parse(String(init?.body)) as Record<string, unknown>
      puts.push({ id, body })
      const found = plateaus.find((candidate) => candidate.id === id)
      if (!found) return json({ type: 'urn:oea:problem:not-found', status: 404 }, 404)
      const refused = precondition(found, init)
      if (refused) return refused
      if (found.status === 'realized') return invalid(null, 'Realized plateau is read-only')
      const name = String(body.name ?? '')
      if (name.trim() === '') return invalid('name', 'The name must not be blank.')
      if (taken(name, id)) return invalid('name', `Name '${name.trim()}' is already taken`)
      if (found.status !== 'baseline') {
        if (!predecessor(body) || body.succeeds === id) return invalid('succeeds', 'The predecessor would lead back to this plateau.')
        if (body.succeeds !== found.succeeds && found.solutionCount > 0) {
          return json({ type: 'urn:oea:problem:plateau-in-use', title: 'Plateau in use', status: 409 }, 409)
        }
      }
      const chosen = body.blueprintId === undefined || body.blueprintId === null ? null : Number(body.blueprintId)
      if (chosen !== null && chosen !== (found.blueprint?.entityId ?? null) && !selectable(chosen)) {
        return invalid('blueprintId', 'The blueprint must be an approved reference architecture.')
      }
      Object.assign(found, {
        blueprint: chosen === null ? null : { entityId: chosen, name: referenceName(chosen) ?? found.blueprint?.name ?? null, state: found.blueprint?.entityId === chosen ? found.blueprint.state : 'approved' },
        name: name.trim(),
        description: (body.description as string | undefined) ?? null,
        succeeds: (body.succeeds as string | undefined) ?? null,
        basis: (body.basis as Plateau['basis']) ?? null,
        validFrom: (body.validFrom as string | undefined) ?? null,
        updatedAt: '2026-11-17T10:00:00Z',
        version: found.version + 1,
      })
      return json(found)
    }
    if (match && method === 'GET') {
      const found = plateaus.find((candidate) => candidate.id === decodeURIComponent(match[1]!))
      return found ? json(found) : json({ type: 'urn:oea:problem:not-found', status: 404 }, 404)
    }
    if (url.pathname === '/api/v1/me') {
      return json(options.me ?? ME_ENTERPRISE_ARCHITECT)
    }
    throw new TypeError(`no fake route for ${method} ${url.pathname}`)
  }
  return { fetch: fetchFn, posts, puts, goLives, ifMatches, lookups }
}

/** A fetch that answers the plateaus from `plateaus` and everything else from `other`. */
export function withPlateaus(other: typeof fetch, plateaus: typeof fetch): typeof fetch {
  return async (input, init) => {
    const path = typeof input === 'string' ? input : input instanceof URL ? input.pathname : input.url
    return path.startsWith('/api/v1/plateaus') ? plateaus(input, init) : other(input, init)
  }
}
