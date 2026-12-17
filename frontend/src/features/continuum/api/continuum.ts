import { api, type Outcome } from '../../../shared/api/client'
import { readRejection } from '../../../shared/api/problem'
import type { components } from '../../../shared/api/generated/schema'

// The building block library of the Enterprise Continuum (UC-17, US-107, US-108; SCR-034; changes us-107-continuum-building-blocks and
// us-108-sbb-governance-protection: an ABB refines any number of ABBs).

export type ContinuumBuildingBlock = components['schemas']['ContinuumBuildingBlock']
export type ContinuumBuildingBlockPage = components['schemas']['ContinuumBuildingBlockPage']
export type ContinuumBuildingBlockCreate = components['schemas']['ContinuumBuildingBlockCreate']
export type ContinuumBuildingBlockCreated = components['schemas']['ContinuumBuildingBlockCreated']
export type ContinuumKind = ContinuumBuildingBlock['kind']

// The conformance analysis (SCR-036, US-118, US-119; change us-118-abb-coverage): the ABB coverage with its detail, the standards
// drift and the plateaus to choose as scope.
export type ContinuumCoverage = components['schemas']['ContinuumCoverage']
export type ContinuumCoverageRow = components['schemas']['ContinuumCoverageRow']
export type ContinuumCoverageDetail = components['schemas']['ContinuumCoverageDetail']
export type ContinuumCoverageSbb = components['schemas']['ContinuumCoverageSbb']
export type ContinuumCoverageEntity = components['schemas']['ContinuumCoverageEntity']
export type ContinuumDrift = components['schemas']['ContinuumDrift']
export type ContinuumDriftEntry = components['schemas']['ContinuumDriftEntry']
export type ContinuumDiversity = components['schemas']['ContinuumDiversity']
export type ContinuumDiversityCategory = components['schemas']['ContinuumDiversityCategory']
export type ContinuumDiversityDetail = components['schemas']['ContinuumDiversityDetail']
export type ContinuumDiversitySbb = components['schemas']['ContinuumDiversitySbb']
export type ContinuumDiversityEntity = components['schemas']['ContinuumDiversityEntity']
export type ContinuumAnalysisPlateau = components['schemas']['ContinuumAnalysisPlateau']
export type ContinuumAnalysisScope = components['schemas']['ContinuumAnalysisScope']

/** The limits of the contract and of the page. */
export const CONTINUUM_LIMITS = {
  pageSize: 50,
  nameFilter: 100,
  name: 255,
  description: 2000,
  implemented: 50,
  refined: 50,
  related: 50,
  composed: 100,
  properties: 50,
  listedImplemented: 20,
  listedRefined: 20,
  listedRelated: 20,
  listedComposed: 20,
  /** the largest page of the coverage and of the drift */
  analysisPageSize: 200,
  /** the rows listed per page of the analysis */
  analysisPage: 50,
  /** the entries of a list of the coverage detail */
  detailListed: 200,
  /** the implementing SBBs named in a row of the coverage */
  rowSbbs: 5,
  /** the products named per entity of the drift */
  driftProducts: 20,
  /** the TRM categories named per entity of the drift */
  driftCategories: 20,
  /** the categories listed by the diversity, the SBBs and the entities of its detail */
  diversityCategories: 5000,
  diversitySbbs: 50,
  diversityEntities: 200,
} as const

export interface LibraryQuery {
  kind?: ContinuumKind
  /** keeps the building blocks with the approved architecture governance status (change us-109-patterns-reference-architectures) */
  approved?: boolean
  /** the ID of a value of the continuum level, or `none` */
  level?: string
  q?: string
  cursor?: string
  pageSize?: number
}

/** GET /continuum/building-blocks: one page, the cards of one column when a level is given. */
export function listBuildingBlocks(query: LibraryQuery, fetchFn: typeof fetch = fetch): Promise<Outcome<ContinuumBuildingBlockPage>> {
  const params: Record<string, string | number | boolean> = { pageSize: query.pageSize ?? CONTINUUM_LIMITS.pageSize }
  if (query.kind) params.kind = query.kind
  if (query.approved) params.approved = true
  if (query.level) params.level = query.level
  if (query.q) params.q = query.q
  if (query.cursor) params.cursor = query.cursor
  return api(fetchFn).get('/continuum/building-blocks', { query: params })
}

/** POST /continuum/building-blocks: 201, or 422 naming `name`, `description`, `properties[<id>]`, `refinesIds[i]`, `implementsIds[i]`, `relatedIds[i]`, `composedOfIds[i]`, or the code `PROBLEM_REQUIRED` at `properties[<id>]`. */
export function createBuildingBlock(
  body: ContinuumBuildingBlockCreate,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<ContinuumBuildingBlockCreated>> {
  return api(fetchFn).post('/continuum/building-blocks', { body })
}

/** The scope of the analysis: the whole repository, a plateau that is not realized or an active solution (never both). */
export interface AnalysisScope {
  plateauId?: string
  solutionId?: string
}

export type CoverageFilter = 'all' | 'covered' | 'uncovered'
export type CoverageSort = 'name' | 'gaps'

export interface CoverageQuery extends AnalysisScope {
  coverage?: CoverageFilter
  q?: string
  sort?: CoverageSort
  cursor?: string
  pageSize?: number
}

function scopeParams(scope: AnalysisScope, params: Record<string, string | number | boolean>) {
  if (scope.plateauId) params.plateauId = scope.plateauId
  else if (scope.solutionId) params.solutionId = scope.solutionId
}

/** GET /continuum/coverage: the summary and one page of approved ABBs; a name part is cut to 100 characters; 400, 403 and 422 (naming `plateauId` or `solutionId`) come back as rejections. */
export function fetchCoverage(query: CoverageQuery, fetchFn: typeof fetch = fetch): Promise<Outcome<ContinuumCoverage>> {
  const params: Record<string, string | number | boolean> = { pageSize: query.pageSize ?? CONTINUUM_LIMITS.analysisPage }
  scopeParams(query, params)
  if (query.coverage && query.coverage !== 'all') params.coverage = query.coverage
  if (query.q) params.q = query.q.slice(0, CONTINUUM_LIMITS.nameFilter)
  if (query.sort && query.sort !== 'name') params.sort = query.sort
  if (query.cursor) params.cursor = query.cursor
  return api(fetchFn).get('/continuum/coverage', { query: params })
}

/** GET /continuum/coverage/{id}: the implementing SBBs, the conforming entities and the entities via SBB of an ABB. */
export function fetchCoverageDetail(id: number, scope: AnalysisScope, fetchFn: typeof fetch = fetch): Promise<Outcome<ContinuumCoverageDetail>> {
  const params: Record<string, string | number | boolean> = {}
  scopeParams(scope, params)
  return api(fetchFn).get('/continuum/coverage/{id}', { path: { id }, query: params })
}

export type DriftStatus = 'prohibited' | 'deprecated' | 'trm-deviation' | 'classified-without-product'

export interface DriftQuery extends AnalysisScope {
  status?: DriftStatus
  q?: string
  cursor?: string
  pageSize?: number
}

/** GET /continuum/drift: the entities with drift (prohibited, deprecated, TRM deviation, classified without product) and the counts. */
export function fetchDrift(query: DriftQuery, fetchFn: typeof fetch = fetch): Promise<Outcome<ContinuumDrift>> {
  const params: Record<string, string | number | boolean> = { pageSize: query.pageSize ?? CONTINUUM_LIMITS.analysisPage }
  scopeParams(query, params)
  if (query.status) params.status = query.status
  if (query.q) params.q = query.q.slice(0, CONTINUUM_LIMITS.nameFilter)
  if (query.cursor) params.cursor = query.cursor
  return api(fetchFn).get('/continuum/drift', { query: params })
}

/** GET /continuum/analysis/plateaus: the plateaus that are not realized, for the scope select. */
export async function fetchAnalysisPlateaus(fetchFn: typeof fetch = fetch): Promise<ContinuumAnalysisPlateau[]> {
  const outcome = await api(fetchFn).get('/continuum/analysis/plateaus')
  if (!outcome.ok) throw new Error('plateaus')
  return outcome.value.items
}

export type DiversityView = 'all' | 'potential' | 'missing-standards'
export type MissingStandards = 'in-use' | 'all'

export interface DiversityQuery extends AnalysisScope {
  view?: DiversityView
  missingStandards?: MissingStandards
  q?: string
}

/** GET /continuum/diversity: the TRM categories with their SBBs in use (US-120); the summary ignores the view and the name filter. */
export function fetchDiversity(query: DiversityQuery, fetchFn: typeof fetch = fetch): Promise<Outcome<ContinuumDiversity>> {
  const params: Record<string, string | number | boolean> = {}
  scopeParams(query, params)
  if (query.view && query.view !== 'all') params.view = query.view
  if (query.missingStandards && query.missingStandards !== 'in-use') params.missingStandards = query.missingStandards
  if (query.q) params.q = query.q.slice(0, CONTINUUM_LIMITS.nameFilter)
  return api(fetchFn).get('/continuum/diversity', { query: params })
}

/** GET /continuum/diversity/{id}: the SBBs in use in a category and its subcategories, grouped, with their entities. */
export function fetchDiversityDetail(id: number, scope: AnalysisScope, fetchFn: typeof fetch = fetch): Promise<Outcome<ContinuumDiversityDetail>> {
  const params: Record<string, string | number | boolean> = {}
  scopeParams(scope, params)
  return api(fetchFn).get('/continuum/diversity/{id}', { path: { id }, query: params })
}

export type ExportFormat = 'csv' | 'pdf'
export type ExportSection = 'coverage' | 'drift' | 'diversity'

export interface ExportRequest extends AnalysisScope {
  format: ExportFormat
  /** required for CSV, not allowed for PDF */
  section?: ExportSection
  locale?: 'en' | 'de' | 'fr' | 'it'
}

/** A downloaded file with the name the server gave it. */
export interface Download {
  blob: Blob
  filename: string
}

/** The file name of a `Content-Disposition: attachment; filename="..."` header, or the fallback. */
export function filenameOf(disposition: string | null, fallback: string): string {
  const match = /filename="([^"\\]+)"/.exec(disposition ?? '')
  return match?.[1] ?? fallback
}

/** GET /continuum/analysis/export: the CSV of a section or the PDF report; 400, 403, 422 and 429 come back as rejections. */
export async function exportAnalysis(request: ExportRequest, fetchFn: typeof fetch = fetch): Promise<Outcome<Download>> {
  const params: Record<string, string | number | boolean> = { format: request.format }
  scopeParams(request, params)
  if (request.section) params.section = request.section
  if (request.locale) params.locale = request.locale
  const response = await api(fetchFn).raw('get', '/continuum/analysis/export', {
    query: params as never,
    accept: 'text/csv, application/pdf, application/problem+json',
  })
  if (response.status < 200 || response.status > 299) return { ok: false, rejection: await readRejection(response) }
  const fallback = request.format === 'pdf' ? 'conformance-report.pdf' : `conformance-${request.section ?? 'export'}.csv`
  return { ok: true, value: { blob: await response.blob(), filename: filenameOf(response.headers.get('Content-Disposition'), fallback) } }
}
