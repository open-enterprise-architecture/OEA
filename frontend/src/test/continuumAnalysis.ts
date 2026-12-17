/**
 * Test and story data and a fake backend for the conformance analysis of the Enterprise Continuum (SCR-036,
 * us-118-abb-coverage): the coverage with its summary, filters, sort and cursor, the coverage detail, the standards
 * drift, the plateaus to choose as scope and the active solutions.
 */
import type { components } from '../shared/api/generated/schema'
import type { RecordedRequest } from './fetch'

type Coverage = components['schemas']['ContinuumCoverage']
type CoverageRow = components['schemas']['ContinuumCoverageRow']
type CoverageDetail = components['schemas']['ContinuumCoverageDetail']
type Drift = components['schemas']['ContinuumDrift']
type DriftEntry = components['schemas']['ContinuumDriftEntry']
type Scope = components['schemas']['ContinuumAnalysisScope']
type Part = components['schemas']['ContinuumModelPartName']
type Diversity = components['schemas']['ContinuumDiversity']
type DiversityCategory = components['schemas']['ContinuumDiversityCategory']
type DiversityDetail = components['schemas']['ContinuumDiversityDetail']

function me(displayName: string, id: number, permissions: string[]) {
  return {
    principal: { principalType: 'person', id, displayName },
    mfaSatisfied: true,
    spellChecking: { enabled: false, styleHints: false, language: null },
    roles: [],
    permissions: permissions.map((permission) => ({ permission, grantedBy: [] })),
    csrfToken: 'csrf-analysis',
  }
}

export const ME_ANALYST = me('Kurt', 31, ['portal:read', 'entity:read'])
export const ME_ANALYST_ADMIN = me('Anna', 32, ['portal:read', 'entity:read', 'metamodel:write'])

export const TARGET_2027 = { id: 'b1000000-0000-4000-8000-0000000000a1', name: 'Target 2027', status: 'target' as const }
export const BASELINE = { id: 'b1000000-0000-4000-8000-0000000000a0', name: 'Baseline 2026', status: 'baseline' as const }
export const SOLUTION_IAM = { id: 's1000000-0000-4000-8000-0000000000a1', name: 'IAM Cleanup', status: 'approved' }

/** A row of the fake coverage: the counts and the implementing SBBs of an approved ABB. */
export interface FakeAbb {
  entityId: number
  name: string
  level?: string | null
  levelRestricted?: boolean
  conforming?: number
  via?: number
  sbbs?: string[]
  /** the number of implementing SBBs when it exceeds the listed names */
  sbbCount?: number
}

export const ABBS: FakeAbb[] = [
  { entityId: 801, name: 'API Gateway', level: 'organization', conforming: 2, via: 0 },
  { entityId: 802, name: 'Enterprise IAM', level: 'organization', conforming: 0, via: 1, sbbs: ['Keycloak'] },
  { entityId: 803, name: 'Identity Provider', level: 'common-systems', conforming: 1, via: 0 },
  { entityId: 804, name: 'Message Broker', level: 'organization', conforming: 0, via: 0, sbbs: ['RabbitMQ'] },
  { entityId: 805, name: 'Reporting Platform', level: 'organization', conforming: 0, via: 0 },
]

export const DRIFT: DriftEntry[] = [
  entry(901, 'HR Portal', [{ name: 'Oracle 11g', status: 'prohibited' }, { name: 'Java 8', status: 'deprecated' }]),
  entry(902, 'Intranet', [{ name: 'Oracle 11g', status: 'prohibited' }]),
  entry(903, 'Payroll', [{ name: 'Oracle 11g', status: 'prohibited' }]),
  entry(904, 'CRM', [{ name: 'Java 8', status: 'deprecated' }]),
]

function entry(entityId: number, name: string, products: { name: string; status: 'prohibited' | 'deprecated' }[], productCount = products.length): DriftEntry {
  return {
    entityId,
    name,
    metatype: { id: 'c2000000-0000-4000-8000-0000000000f1', name: 'Application Component', abbreviation: 'AC' },
    products: products.map((product, index) => ({ entityId: 950 + index, ...product })),
    productCount,
    trmCategories: [],
    trmCategoryCount: 0,
  }
}

/** A drift entry of the TRM kinds: the categories it deviates in or is classified in. */
export function trmEntry(entityId: number, name: string, categories: string[], products: { name: string; status: 'prohibited' | 'deprecated' }[] = [], categoryCount = categories.length): DriftEntry {
  return { ...entry(entityId, name, products), trmCategories: categories.map((category, index) => ({ entityId: 700 + index, name: category })), trmCategoryCount: categoryCount }
}

/** The TRM categories of the diversity: Data Management (parent, 2 SBBs through its children), Relational (3 SBBs, potential), Document (1 SBB, no standard). */
export const CATEGORIES: DiversityCategory[] = [
  { entityId: 701, name: 'Data Management', parentEntityId: null, level: 1, leaf: false, sbbCount: 4, classifiedEntityCount: 5, preferredStandard: null, standardizationPotential: false, missingStandard: true },
  { entityId: 702, name: 'Document', parentEntityId: 701, level: 2, leaf: true, sbbCount: 1, classifiedEntityCount: 1, preferredStandard: null, standardizationPotential: false, missingStandard: true },
  { entityId: 703, name: 'Relational', parentEntityId: 701, level: 2, leaf: true, sbbCount: 3, classifiedEntityCount: 4, preferredStandard: { entityId: 810, name: 'PostgreSQL' }, standardizationPotential: true, missingStandard: false },
  { entityId: 704, name: 'Messaging', parentEntityId: null, level: 1, leaf: true, sbbCount: 0, classifiedEntityCount: 0, preferredStandard: null, standardizationPotential: false, missingStandard: true },
]

export function diversityDetailOf(category: DiversityCategory, scope: Scope = { kind: 'repository', id: null, name: null }): DiversityDetail {
  const metatype = { id: 'c2000000-0000-4000-8000-0000000000f1', name: 'Application Component', abbreviation: 'AC' }
  return {
    category: { entityId: category.entityId, name: category.name },
    scope,
    missingParts: [],
    sbbs: [
      { entityId: 810, name: 'PostgreSQL', governanceStatus: 'approved', governanceStatusRestricted: false, role: 'preferred', entityCount: 2, entities: [{ entityId: 1101, name: 'Billing', metatype, categories: [{ entityId: category.entityId, name: category.name }], categoryCount: 1 }, { entityId: 1102, name: 'Catalog', metatype, categories: [], categoryCount: 0 }] },
      { entityId: 811, name: 'MariaDB', governanceStatus: null, governanceStatusRestricted: true, role: 'not-listed', entityCount: 1, entities: [{ entityId: 1103, name: 'Shop', metatype, categories: [], categoryCount: 0 }] },
    ],
    sbbCount: 2,
    withoutProduct: [{ entityId: 1104, name: 'Orphan', metatype, categories: [], categoryCount: 0 }],
    withoutProductCount: 1,
  }
}

export { entry as driftEntry }

export interface AnalysisOptions {
  me?: unknown
  abbs?: FakeAbb[]
  /** all active ABBs, whatever their status (default: the approved ones) */
  abbCount?: number
  missingParts?: Part[]
  drift?: DriftEntry[]
  driftMissingParts?: Part[]
  plateaus?: { id: string; name: string; status: 'baseline' | 'target' | 'transition' }[]
  solutions?: { id: string; name: string; status: string }[]
  /** the coverage detail by ABB ID */
  details?: Record<number, CoverageDetail>
  /** the rows a page of the coverage holds, to see "Load more" with few rows */
  pageSize?: number
  failCoverage?: boolean
  failDrift?: boolean
  /** the entities of the status `trm-deviation` and `classified-without-product` */
  trmDeviations?: DriftEntry[]
  withoutProduct?: DriftEntry[]
  categories?: DiversityCategory[]
  diversityMissingParts?: Part[]
  failDiversity?: boolean
  failDiversityDetail?: boolean
  /** the status of the export answer (default 200) */
  exportStatus?: number
  recorded?: RecordedRequest[]
}

function json(status: number, body: unknown, contentType = 'application/json'): Response {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': contentType } })
}

const METATYPE = { id: 'c2000000-0000-4000-8000-000000000001', name: 'Architecture Building Block', abbreviation: 'ABB' }
const LEVEL_IDS: Record<string, string> = {
  organization: 'c4000000-0000-4000-8000-000000000004',
  'common-systems': 'c4000000-0000-4000-8000-000000000002',
}

function scopeOf(url: URL, options: AnalysisOptions): { scope: Scope } | { problem: Response } {
  const plateauId = url.searchParams.get('plateauId')
  const solutionId = url.searchParams.get('solutionId')
  if (plateauId && solutionId) return { problem: json(400, { type: 'urn:oea:problem:validation-failed', title: 'Invalid request', status: 400, invalidFields: ['plateauId', 'solutionId'] }, 'application/problem+json') }
  if (plateauId) {
    const found = (options.plateaus ?? [BASELINE, TARGET_2027]).find((plateau) => plateau.id === plateauId)
    if (!found) return { problem: json(422, { type: 'urn:oea:problem:validation-failed', title: 'Invalid', status: 422, invalidFields: ['plateauId'] }, 'application/problem+json') }
    return { scope: { kind: 'plateau', id: found.id, name: found.name } }
  }
  if (solutionId) {
    const found = (options.solutions ?? [SOLUTION_IAM]).find((solution) => solution.id === solutionId)
    if (!found) return { problem: json(422, { type: 'urn:oea:problem:validation-failed', title: 'Invalid', status: 422, invalidFields: ['solutionId'] }, 'application/problem+json') }
    return { scope: { kind: 'solution', id: found.id, name: found.name } }
  }
  return { scope: { kind: 'repository', id: null, name: null } }
}

function row(abb: FakeAbb): CoverageRow {
  const conforming = abb.conforming ?? 0
  const via = abb.via ?? 0
  const names = abb.sbbs ?? []
  return {
    abb: { entityId: abb.entityId, name: abb.name },
    metatype: METATYPE,
    level: !abb.levelRestricted && abb.level ? { id: LEVEL_IDS[abb.level] ?? abb.level, value: abb.level } : null,
    levelRestricted: Boolean(abb.levelRestricted),
    conformingCount: conforming,
    viaSbbCount: via,
    implementingSbbs: names.slice(0, 5).map((name, index) => ({ entityId: abb.entityId * 10 + index, name })),
    implementingSbbCount: abb.sbbCount ?? names.length,
    covered: conforming + via > 0,
  }
}

/** The detail the fake builds for an ABB without an entry in `details`. */
export function detailOf(abb: FakeAbb, scope: Scope = { kind: 'repository', id: null, name: null }): CoverageDetail {
  const conforming = abb.conforming ?? 0
  const via = abb.via ?? 0
  const names = abb.sbbs ?? []
  const entity = (id: number, name: string, withVia: boolean) => ({
    entityId: id,
    name,
    metatype: { id: 'c2000000-0000-4000-8000-0000000000f1', name: 'Application Component', abbreviation: 'AC' },
    via: withVia ? names.slice(0, 1).map((sbb, index) => ({ entityId: abb.entityId * 10 + index, name: sbb })) : [],
    viaCount: withVia ? 1 : 0,
  })
  return {
    abb: { entityId: abb.entityId, name: abb.name },
    metatype: METATYPE,
    level: abb.level ? { id: LEVEL_IDS[abb.level] ?? abb.level, value: abb.level } : null,
    levelRestricted: false,
    approval: 'approved',
    covered: conforming + via > 0,
    scope,
    missingParts: [],
    implementingSbbs: names.map((name, index) => ({ entityId: abb.entityId * 10 + index, name, governanceStatus: 'approved', governanceStatusRestricted: false, instanceCount: via })),
    implementingSbbCount: abb.sbbCount ?? names.length,
    conformingEntities: Array.from({ length: Math.min(conforming, 200) }, (_, index) => entity(1000 + index, `Conformer ${index + 1}`, false)),
    conformingCount: conforming,
    instances: Array.from({ length: Math.min(via, 200) }, (_, index) => entity(2000 + index, `Instance ${index + 1}`, true)),
    viaSbbCount: via,
  }
}

/** A stateful fake of the conformance analysis API; the coverage answers by the filters, the sort and the cursor of its query. */
export function analysisApi(options: AnalysisOptions = {}): typeof fetch {
  const abbs = options.abbs ?? ABBS
  const recorded = options.recorded ?? []
  const pageSize = options.pageSize ?? 50
  const missing = options.missingParts ?? []
  const entries = options.drift ?? DRIFT
  const deviations = options.trmDeviations ?? []
  const orphans = options.withoutProduct ?? []
  return async (input, init) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://fake')
    recorded.push({ path: url.pathname + url.search, init })
    const path = url.pathname
    if (path === '/api/v1/me') return json(200, options.me ?? ME_ANALYST)
    if (path === '/api/v1/continuum/analysis/plateaus') return json(200, { items: options.plateaus ?? [BASELINE, TARGET_2027] })
    if (path === '/api/v1/solutions') {
      return json(200, (options.solutions ?? [SOLUTION_IAM]).map((solution) => ({ ...solution, ownerId: 1, ownerName: 'Kurt', createdAt: '2026-12-01T10:00:00Z' })))
    }
    const detail = /^\/api\/v1\/continuum\/coverage\/(\d+)$/.exec(path)
    if (detail) {
      const id = Number(detail[1])
      const scoped = scopeOf(url, options)
      if ('problem' in scoped) return scoped.problem
      const found = abbs.find((abb) => abb.entityId === id)
      if (!found) return json(404, { type: 'urn:oea:problem:not-found', title: 'Not found', status: 404 }, 'application/problem+json')
      return json(200, { ...(options.details?.[id] ?? detailOf(found)), scope: scoped.scope })
    }
    if (path === '/api/v1/continuum/coverage') {
      if (options.failCoverage) return json(500, { type: 'urn:oea:problem:internal', title: 'Error', status: 500 }, 'application/problem+json')
      const scoped = scopeOf(url, options)
      if ('problem' in scoped) return scoped.problem
      const q = (url.searchParams.get('q') ?? '').toLowerCase()
      const filter = url.searchParams.get('coverage') ?? 'all'
      const sort = url.searchParams.get('sort') ?? 'name'
      const all = abbs.map(row)
      const uncovered = all.filter((entryRow) => !entryRow.covered).length
      const matching = all
        .filter((entryRow) => (filter === 'covered' ? entryRow.covered : filter === 'uncovered' ? !entryRow.covered : true))
        .filter((entryRow) => entryRow.abb.name.toLowerCase().includes(q))
        .sort((a, b) =>
          sort === 'gaps'
            ? Number(a.covered) - Number(b.covered) || a.abb.name.localeCompare(b.abb.name)
            : a.abb.name.localeCompare(b.abb.name),
        )
      const size = Math.min(Number(url.searchParams.get('pageSize') ?? 50), pageSize)
      const start = Number(url.searchParams.get('cursor') ?? 0)
      const body: Coverage = {
        scope: scoped.scope,
        missingParts: missing,
        abbCount: options.abbCount ?? all.length,
        approvedAbbCount: all.length,
        uncoveredAbbCount: uncovered,
        gapRate: all.length === 0 ? null : Math.round((uncovered / all.length) * 1000) / 10,
        items: matching.slice(start, start + size),
        nextCursor: start + size < matching.length ? String(start + size) : null,
      }
      return json(200, body)
    }
    if (path === '/api/v1/continuum/drift') {
      if (options.failDrift) return json(500, { type: 'urn:oea:problem:internal', title: 'Error', status: 500 }, 'application/problem+json')
      const scoped = scopeOf(url, options)
      if ('problem' in scoped) return scoped.problem
      const status = url.searchParams.get('status')
      const q = (url.searchParams.get('q') ?? '').toLowerCase()
      const trmKind = status === 'trm-deviation' ? deviations : status === 'classified-without-product' ? orphans : undefined
      const matching = trmKind ? [...trmKind].sort((a, b) => a.name.localeCompare(b.name)).filter((candidate) => candidate.name.toLowerCase().includes(q)) : [...entries]
        .sort((a, b) => a.name.localeCompare(b.name))
        .filter((candidate) => !status || trmKind !== undefined || candidate.products.some((product) => product.status === status))
        .filter((candidate) => candidate.name.toLowerCase().includes(q))
        .map((candidate) => {
          if (!status || trmKind) return candidate
          const products = candidate.products.filter((product) => product.status === status)
          return { ...candidate, products, productCount: Math.min(candidate.productCount, Math.max(products.length, candidate.productCount - (candidate.products.length - products.length))) }
        })
      const size = Math.min(Number(url.searchParams.get('pageSize') ?? 50), pageSize)
      const start = Number(url.searchParams.get('cursor') ?? 0)
      const body: Drift = {
        scope: scoped.scope,
        missingParts: options.driftMissingParts ?? [],
        prohibitedEntityCount: entries.filter((candidate) => candidate.products.some((product) => product.status === 'prohibited')).length,
        deprecatedEntityCount: entries.filter((candidate) => candidate.products.some((product) => product.status === 'deprecated')).length,
        trmDeviationEntityCount: deviations.length,
        classifiedWithoutProductEntityCount: orphans.length,
        items: matching.slice(start, start + size),
        nextCursor: start + size < matching.length ? String(start + size) : null,
      }
      return json(200, body)
    }
    const diversityDetail = /^\/api\/v1\/continuum\/diversity\/(\d+)$/.exec(path)
    if (diversityDetail) {
      if (options.failDiversityDetail) return json(500, { type: 'urn:oea:problem:internal', title: 'Error', status: 500 }, 'application/problem+json')
      const scoped = scopeOf(url, options)
      if ('problem' in scoped) return scoped.problem
      const found = (options.categories ?? CATEGORIES).find((category) => category.entityId === Number(diversityDetail[1]))
      if (!found) return json(404, { type: 'urn:oea:problem:not-found', title: 'Not found', status: 404 }, 'application/problem+json')
      return json(200, diversityDetailOf(found, scoped.scope))
    }
    if (path === '/api/v1/continuum/diversity') {
      if (options.failDiversity) return json(500, { type: 'urn:oea:problem:internal', title: 'Error', status: 500 }, 'application/problem+json')
      const scoped = scopeOf(url, options)
      if ('problem' in scoped) return scoped.problem
      const categories = options.categories ?? CATEGORIES
      const view = url.searchParams.get('view') ?? 'all'
      const missingFilter = url.searchParams.get('missingStandards') ?? 'in-use'
      const q = (url.searchParams.get('q') ?? '').toLowerCase()
      const listed = categories
        .filter((category) => (view === 'potential' ? category.standardizationPotential : view === 'missing-standards' ? category.missingStandard && (missingFilter === 'all' || category.classifiedEntityCount > 0) : true))
        .filter((category) => category.name.toLowerCase().includes(q))
      const body: Diversity = {
        scope: scoped.scope,
        missingParts: options.diversityMissingParts ?? [],
        categoryCount: categories.length,
        potentialCount: categories.filter((category) => category.standardizationPotential).length,
        missingStandardInUseCount: categories.filter((category) => category.missingStandard && category.classifiedEntityCount > 0).length,
        missingStandardCount: categories.filter((category) => category.missingStandard).length,
        categories: listed,
        truncated: false,
      }
      return json(200, body)
    }
    if (path === '/api/v1/continuum/analysis/export') {
      const status = options.exportStatus ?? 200
      if (status !== 200) return json(status, { type: status === 429 ? 'urn:oea:problem:rate-limited' : 'urn:oea:problem:internal', title: 'Error', status }, 'application/problem+json')
      const format = url.searchParams.get('format')
      const section = url.searchParams.get('section')
      const name = format === 'pdf' ? 'conformance-report-2026-12-16.pdf' : `conformance-${section}-2026-12-16.csv`
      return new Response(format === 'pdf' ? '%PDF-1.7' : 'a,b', { status: 200, headers: { 'Content-Type': format === 'pdf' ? 'application/pdf' : 'text/csv', 'Content-Disposition': `attachment; filename="${name}"` } })
    }
    return json(404, { type: 'urn:oea:problem:not-found', title: 'Not found', status: 404 }, 'application/problem+json')
  }
}
