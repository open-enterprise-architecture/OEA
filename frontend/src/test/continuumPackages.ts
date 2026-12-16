import type { ContinuumPackageConflict, ContinuumPackageImportLog, ContinuumPackagePreview, ContinuumPackageSummary } from '../features/continuum/api/packages'
import type { RecordedRequest } from './fetch'

// Mock data of the import of content packages (SCR-035, us-112-continuum-content-import): the shipped TRM, its preview with conflicts, the
// import log and the rejection of a package.

export const ME_ADMIN = { permissions: [{ permission: 'metamodel:write' }] }
export const ME_READER = { permissions: [{ permission: 'entity:read' }] }

export const SHIPPED: ContinuumPackageSummary = {
  packageId: 'oea-trm',
  name: 'OEA Technical Reference Model',
  version: '1.0.0',
  publisher: 'OEA',
  description: 'A technical reference model with generic architecture building blocks.',
  source: 'Structured after the Technical Reference Model of the TOGAF Standard. TOGAF is a registered trademark of The Open Group.',
  counts: { abb: 40, sbb: 0, pattern: 0, referenceArchitecture: 0, trmCategory: 43, connections: 48 },
  mainCategories: ['Data Management', 'Security'],
  importedVersion: null,
}

export const IMPORTED: ContinuumPackageSummary = { ...SHIPPED, importedVersion: '0.9.0' }

export function conflict(id: string, updatable: boolean, reason: ContinuumPackageConflict['reason'] = null): ContinuumPackageConflict {
  return {
    id,
    kind: 'abb',
    name: `Package ${id}`,
    existingName: `Existing ${id}`,
    existingKind: 'abb',
    existingSourcePackage: null,
    existingDeleted: false,
    updatable,
    reason,
  } as ContinuumPackageConflict
}

export const UPDATABLE = conflict('00000000-0000-4000-8000-000000000001', true)
export const OWN = conflict('00000000-0000-4000-8000-000000000002', false, 'other-type')
export const BLOCKED = conflict('00000000-0000-4000-8000-000000000003', false, 'blocked')

export function previewOf(conflicts: ContinuumPackageConflict[] = [], extra: Partial<ContinuumPackagePreview> = {}): ContinuumPackagePreview {
  return {
    packageId: 'oea-trm',
    name: SHIPPED.name,
    version: '1.0.0',
    publisher: 'OEA',
    description: SHIPPED.description,
    source: SHIPPED.source,
    sourceKind: 'shipped',
    importedVersion: null,
    counts: SHIPPED.counts,
    mainCategories: SHIPPED.mainCategories,
    conflictCount: conflicts.length,
    conflicts,
    noLongerInPackageCount: 0,
    noLongerInPackage: [],
    ...extra,
  } as ContinuumPackagePreview
}

export const LOG: ContinuumPackageImportLog = {
  packageId: 'oea-trm',
  version: '1.0.0',
  name: SHIPPED.name,
  source: 'shipped',
  batchId: '00000000-0000-4000-8000-0000000000aa',
  kinds: [
    { kind: 'abb', created: 38, updated: 1, unchanged: 0, skipped: 1, incomplete: 0, noLongerInPackage: 0 },
    { kind: 'trmCategory', created: 43, updated: 0, unchanged: 0, skipped: 0, incomplete: 0, noLongerInPackage: 0 },
    { kind: 'connection', created: 48, updated: 0, unchanged: 0, skipped: 0, incomplete: 0, noLongerInPackage: 0 },
  ],
  skippedCount: 1,
  skipped: [{ id: OWN.id, kind: 'abb', name: OWN.name, reason: 'conflict' }],
  noLongerInPackageCount: 0,
  noLongerInPackage: [],
} as ContinuumPackageImportLog

export const REJECTION = {
  type: 'urn:oea:problem:invalid-package',
  title: 'Invalid package',
  status: 422,
  errors: [
    { line: 12, field: '/elements/3/name', code: 'REQUIRED', message: 'The name is required.' },
    { line: 40, field: '/connections/1/targetId', code: 'UNKNOWN_ID', message: 'The target does not exist in the package.' },
  ],
  truncated: false,
}

export interface PackageApiOptions {
  packages?: ContinuumPackageSummary[]
  preview?: ContinuumPackagePreview
  /** an answer of the import or the preview instead of the success */
  rejection?: { status: number; body: unknown }
  /** an answer of the import only; the preview succeeds */
  importRejection?: { status: number; body: unknown }
  recorded?: RecordedRequest[]
}

/** A fetch that answers the five operations of the content packages. */
export function packageApi(options: PackageApiOptions = {}): typeof fetch {
  const recorded = options.recorded ?? []
  return async (input, init) => {
    const path = typeof input === 'string' ? input : input instanceof URL ? input.pathname : input.url
    recorded.push({ path, init })
    const answer = (status: number, body: unknown) =>
      new Response(JSON.stringify(body), { status, headers: { 'Content-Type': status >= 400 ? 'application/problem+json' : 'application/json' } })
    const method = init?.method ?? 'GET'
    if (path === '/api/v1/continuum/packages' && method === 'GET') return answer(200, options.packages ?? [SHIPPED])
    if (options.importRejection && path.endsWith('/import')) return answer(options.importRejection.status, options.importRejection.body)
    if (options.rejection && method !== 'GET') return answer(options.rejection.status, options.rejection.body)
    if (options.rejection && path.endsWith('/preview')) return answer(options.rejection.status, options.rejection.body)
    if (path.endsWith('/preview')) return answer(200, options.preview ?? previewOf())
    if (path.endsWith('/import')) return answer(200, LOG)
    return answer(404, {})
  }
}
