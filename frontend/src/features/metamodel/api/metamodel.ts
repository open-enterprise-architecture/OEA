import type { components } from '../../../shared/api/generated/schema'
import { api, orThrow, type ContractLocale, type Outcome } from '../../../shared/api/client'
import { filenameOf, type Download } from '../../../shared/api/download'
import { currentCsrfToken } from '../../../shared/api/csrf'
import { etagVersion } from '../../../shared/api/ifMatch'
import { readRejection, RequestRejected, type Rejection } from '../../../shared/api/problem'

export type StarterPackage = components['schemas']['StarterPackage']
export type ImportResult = components['schemas']['ImportResult']
export type MetatypeDetail = components['schemas']['MetatypeDetail']
export type PropertyDefinitionDetail = components['schemas']['PropertyDefinitionDetail']
export type PropertyCategory = components['schemas']['PropertyCategory']
export type PropertyMapping = components['schemas']['MetatypePropertyMapping']
export type MetatypeWrite = components['schemas']['MetatypeWrite']
export type PropertyDefinitionWrite = components['schemas']['PropertyDefinitionWrite']
export type PropertyCategoryWrite = components['schemas']['PropertyCategoryWrite']
export type PropertyMappingWrite = components['schemas']['MetatypePropertyMappingWrite']
export type MetamodelLabel = components['schemas']['MetamodelLabel']
export type ReimportSetting = components['schemas']['MetatypeReimportPolicy']['organizationMappings']
export type GlobalReimportSetting = components['schemas']['ReimportPolicy']['organizationMappings']
export type MetamodelConfiguration = components['schemas']['MetamodelConfiguration']
export type MetamodelEditMode = components['schemas']['MetamodelEditMode']
export type MetamodelChange = components['schemas']['MetamodelChange']
export type MetamodelChangePage = components['schemas']['MetamodelChangePage']
export type MetamodelChangeKind = components['schemas']['MetamodelChangeKind']
export type ArchitectureLayer = components['schemas']['ArchitectureLayer']
export type ArchitectureLayerWrite = components['schemas']['ArchitectureLayerWrite']
export type DocumentCollection = components['schemas']['DocumentCollection']
export type DocumentCollectionWrite = components['schemas']['DocumentCollectionWrite']
export type DocumentChapterWrite = components['schemas']['DocumentChapterWrite']
export type DocumentChapterTemplate = components['schemas']['DocumentChapterTemplate']
export type DocumentCollectionTemplate = components['schemas']['DocumentCollectionTemplate']

/** The limits of the architecture layers (change s17-architecture-layers): name length and number of layers. */
export const LAYER_NAME_MAX = 100
export const LAYER_LIMIT = 20

/** The limits of the document collections (change us-070-document-collections D2). */
export const DOCUMENT_COLLECTION_LIMIT = 50
export const DOCUMENT_COLLECTION_NAME_MAX = 200
export const DOCUMENT_TEXT_MAX = 2000
export const DOCUMENT_CHAPTER_LIMIT = 100
export const DOCUMENT_CHAPTER_ID_MAX = 60
export const DOCUMENT_CHAPTER_TITLE_MAX = 200
export const DOCUMENT_METATYPE_LIMIT = 200
/** The kebab-case format of a chapter ID. */
export const DOCUMENT_CHAPTER_ID_PATTERN = /^[a-z0-9]+(-[a-z0-9]+)*$/

/** The filters of the metamodel changes; an empty filter is left out. */
export interface ChangeFilter {
  kind?: MetamodelChangeKind
  actorRef?: string
  from?: string
  to?: string
  batchId?: string
}

/** GET /metamodel/metatypes: the metatypes of the instance (US-033, design D8). */
export async function fetchMetatypes(fetchFn: typeof fetch = fetch): Promise<MetatypeDetail[]> {
  return orThrow(await api(fetchFn).get('/metamodel/metatypes'))
}

/** GET /metamodel/metatypes/{id}: one metatype with its mappings, inherited ones included. */
export async function fetchMetatype(id: string, fetchFn: typeof fetch = fetch): Promise<MetatypeDetail> {
  return orThrow(await api(fetchFn).get('/metamodel/metatypes/{id}', { path: { id } }))
}

/** GET /metamodel/property-definitions: the property definitions with their enum values (US-032). */
export async function fetchPropertyDefinitions(fetchFn: typeof fetch = fetch): Promise<PropertyDefinitionDetail[]> {
  return orThrow(await api(fetchFn).get('/metamodel/property-definitions'))
}

/** GET /metamodel/starter-packages: the shipped packages with summary (ADR-005, REQ-112). */
export async function fetchStarterPackages(fetchFn: typeof fetch = fetch): Promise<StarterPackage[]> {
  return orThrow(await api(fetchFn).get('/metamodel/starter-packages'))
}

/** A conflicting element of a refused package import: its type and name, and why it conflicts. */
export interface PackageConflict {
  element: string
  reason: 'other-package' | 'organization' | 'built-in'
}

/** POST /metamodel/starter-packages/{packageId}/import with the CSRF token of the session. */
export async function importStarterPackage(
  packageId: string,
  fetchFn: typeof fetch = fetch,
): Promise<{ ok: true; result: ImportResult } | { ok: false; rejection: Rejection; conflicts?: PackageConflict[] }> {
  const response = await api(fetchFn).raw('post', '/metamodel/starter-packages/{packageId}/import', { path: { packageId } })
  if (response.ok) {
    return { ok: true, result: (await response.json()) as ImportResult }
  }
  if (response.status === 409) {
    // 409 package-conflict with the conflicts in `conflictList` (issue #262 API-3)
    const problem = (await response.clone().json()) as { conflictList?: PackageConflict[] }
    return { ok: false, rejection: await readRejection(response), conflicts: problem.conflictList ?? [] }
  }
  return { ok: false, rejection: await readRejection(response) }
}

/** The content of the export of the metamodel (US-078): everything with the origin of every element, or the own content only. */
export type MetamodelExportContent = 'all' | 'organization'
export type MetamodelExportFormat = 'yaml' | 'json'

/** GET /metamodel/export: the file of the metamodel; 400, 403 and 429 come back as rejections (change us-078-metamodel-export). */
export async function exportMetamodel(
  request: { format: MetamodelExportFormat; content: MetamodelExportContent },
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<Download>> {
  const response = await api(fetchFn).raw('get', '/metamodel/export', {
    query: { format: request.format, content: request.content },
    accept: 'application/yaml, application/json, application/problem+json',
  })
  if (response.status < 200 || response.status > 299) return { ok: false, rejection: await readRejection(response) }
  const fallback = `oea-metamodel.${request.format}`
  return { ok: true, value: { blob: await response.blob(), filename: filenameOf(response.headers.get('Content-Disposition'), fallback) } }
}

export type MetamodelFilePreview = components['schemas']['MetamodelFilePreview']
export type MetamodelFileEntry = components['schemas']['MetamodelFileEntry']
export type MetamodelFileEntryKind = MetamodelFileEntry['kind']
export type MetamodelFileEntryStatus = MetamodelFileEntry['status']
export type MetamodelFileReason = NonNullable<MetamodelFileEntry['reason']>
export type MetamodelFileImportResult = components['schemas']['MetamodelFileImportResult']

/** The limits of the contract for an uploaded metamodel file (US-033). */
export const METAMODEL_FILE = {
  /** the accepted file types of an upload */
  extensions: ['.json', '.yaml', '.yml'] as const,
  /** the errors listed of a rejected file */
  errors: 100,
} as const

/** Whether the file name has an accepted extension (case-insensitive). */
export function hasMetamodelFileExtension(name: string): boolean {
  const lower = name.toLowerCase()
  return METAMODEL_FILE.extensions.some((extension) => lower.endsWith(extension))
}

async function uploadMetamodelFile<T>(
  path: string,
  file: File,
  choice: { entries: string[]; fingerprint: string } | undefined,
  fetchFn: typeof fetch,
): Promise<Outcome<T>> {
  const form = new FormData()
  form.append('file', file, file.name)
  if (choice !== undefined) {
    form.append('entries', new Blob([JSON.stringify(choice.entries)], { type: 'application/json' }))
    form.append('fingerprint', choice.fingerprint)
  }
  const headers: Record<string, string> = { Accept: 'application/json, application/problem+json' }
  const csrf = currentCsrfToken()
  if (csrf) {
    headers['X-XSRF-TOKEN'] = csrf
  }
  // no Content-Type: the browser sets the multipart boundary
  const response = await fetchFn(`/api/v1${path}`, { method: 'POST', credentials: 'same-origin', headers, body: form })
  if (response.status < 200 || response.status > 299) {
    return { ok: false, rejection: await readRejection(response) }
  }
  return { ok: true, value: (await response.json()) as T }
}

/** POST /metamodel/import/file/preview (multipart): 413 `package-too-large`, 422 `invalid-metamodel-file` with the errors; nothing is stored. */
export function previewMetamodelFile(file: File, fetchFn: typeof fetch = fetch): Promise<Outcome<MetamodelFilePreview>> {
  return uploadMetamodelFile('/metamodel/import/file/preview', file, undefined, fetchFn)
}

/**
 * POST /metamodel/import/file (multipart): the chosen entries of the preview with its fingerprint; 409 `preview-outdated` when the
 * instance changed since, 413, 422 `invalid-metamodel-file` (also for a choice that misses a required entry).
 */
export function importMetamodelFile(
  file: File,
  fingerprint: string,
  entries: string[],
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<MetamodelFileImportResult>> {
  return uploadMetamodelFile('/metamodel/import/file', file, { entries, fingerprint }, fetchFn)
}

export type ViewpointFilePreview = components['schemas']['ViewpointFilePreview']
export type ViewpointFileType = components['schemas']['ViewpointFileType']
export type ViewpointFileExisting = components['schemas']['ViewpointFileExisting']
export type ViewpointExportFormat = 'yaml' | 'json'

/** The choice of the viewpoint import: a new viewpoint (under a name, if the file's is taken) or the overwrite of one. */
export type ViewpointImportChoice = { mode: 'create'; name?: string } | { mode: 'overwrite'; targetId: string; targetVersion: number }

/** The stored viewpoint and whether the import created it (201) or overwrote an existing one (200). */
export interface ViewpointImported {
  viewpoint: Viewpoint
  created: boolean
}

/** The limits of the contract for the name of an imported viewpoint (US-079). */
export const VIEWPOINT_IMPORT_NAME_MAX = 255

/** GET /admin/viewpoints/{id}/export (US-079): the file of one viewpoint; 400, 403, 404 and 429 come back as rejections. */
export async function exportViewpoint(id: string, format: ViewpointExportFormat, fetchFn: typeof fetch = fetch): Promise<Outcome<Download>> {
  const response = await api(fetchFn).raw('get', '/admin/viewpoints/{id}/export', {
    path: { id },
    query: { format },
    accept: 'application/yaml, application/json, application/problem+json',
  })
  if (response.status < 200 || response.status > 299) return { ok: false, rejection: await readRejection(response) }
  return { ok: true, value: { blob: await response.blob(), filename: filenameOf(response.headers.get('Content-Disposition'), `oea-viewpoint.${format}`) } }
}

async function uploadViewpointFile(path: string, file: File, parts: Record<string, string>, fetchFn: typeof fetch): Promise<{ status: number; body: unknown } | Rejection> {
  const form = new FormData()
  form.append('file', file, file.name)
  for (const [name, value] of Object.entries(parts)) form.append(name, value)
  const headers: Record<string, string> = { Accept: 'application/json, application/problem+json' }
  const csrf = currentCsrfToken()
  if (csrf) headers['X-XSRF-TOKEN'] = csrf
  // no Content-Type: the browser sets the multipart boundary
  const response = await fetchFn(`/api/v1${path}`, { method: 'POST', credentials: 'same-origin', headers, body: form })
  if (response.status < 200 || response.status > 299) return readRejection(response)
  return { status: response.status, body: await response.json() }
}

/** POST /admin/viewpoints/import/preview (multipart): 413, 422 `invalid-metamodel-file` with the errors; nothing is stored. */
export async function previewViewpointFile(file: File, fetchFn: typeof fetch = fetch): Promise<Outcome<ViewpointFilePreview>> {
  const answer = await uploadViewpointFile('/admin/viewpoints/import/preview', file, {}, fetchFn)
  return 'body' in answer ? { ok: true, value: answer.body as ViewpointFilePreview } : { ok: false, rejection: answer }
}

/**
 * POST /admin/viewpoints/import (multipart): 201 for a new viewpoint, 200 for an overwrite; 409 `viewpoint-name-taken` (with
 * `suggestedName`) or `preview-outdated`, 413, 422 `invalid-metamodel-file`.
 */
export async function importViewpointFile(file: File, choice: ViewpointImportChoice, fetchFn: typeof fetch = fetch): Promise<Outcome<ViewpointImported>> {
  const parts: Record<string, string> = { mode: choice.mode }
  if (choice.mode === 'create' && choice.name !== undefined) parts.name = choice.name
  if (choice.mode === 'overwrite') {
    parts.targetId = choice.targetId
    parts.targetVersion = String(choice.targetVersion)
  }
  const answer = await uploadViewpointFile('/admin/viewpoints/import', file, parts, fetchFn)
  return 'body' in answer ? { ok: true, value: { viewpoint: answer.body as Viewpoint, created: answer.status === 201 } } : { ok: false, rejection: answer }
}

/** The outcome of a metamodel write: the answer, or the rejection with its problem type. */
export type WriteOutcome<T> = Outcome<T>

/** The instance configuration (`configId` of its metatypes); extensions of solutions have their own (US-037). */
export const INSTANCE_CONFIGURATION = '00000000-0000-0000-0000-000000000001'

/** GET /metamodel/property-categories (US-032). */
export async function fetchCategories(fetchFn: typeof fetch = fetch): Promise<PropertyCategory[]> {
  return orThrow(await api(fetchFn).get('/metamodel/property-categories'))
}

/** GET /metamodel/architecture-layers: the layers of the instance in their order (REQ-053 BR-04). */
export async function fetchArchitectureLayers(fetchFn: typeof fetch = fetch): Promise<ArchitectureLayer[]> {
  return orThrow(await api(fetchFn).get('/metamodel/architecture-layers'))
}

/** POST /metamodel/architecture-layers: a new organization layer, last or at the position (422 names `name`). */
export function createArchitectureLayer(body: ArchitectureLayerWrite, fetchFn: typeof fetch = fetch) {
  return api(fetchFn).post('/metamodel/architecture-layers', { body })
}

/** PUT /metamodel/architecture-layers/{id}: renames and, with `sortOrder`, moves the layer; needs the version. */
export function updateArchitectureLayer(
  id: string,
  body: ArchitectureLayerWrite,
  version: number,
  fetchFn: typeof fetch = fetch,
) {
  return api(fetchFn).put('/metamodel/architecture-layers/{id}', { path: { id }, body, version })
}

/** DELETE /metamodel/architecture-layers/{id}: 409 `in-use` with the number of metatypes that have it. */
export function deleteArchitectureLayer(id: string, version: number, fetchFn: typeof fetch = fetch) {
  return api(fetchFn).delete('/metamodel/architecture-layers/{id}', { path: { id }, version })
}

/** GET /metamodel/document-collections: the collections by name with texts in the locale; archived ones on request. */
export async function fetchDocumentCollections(
  locale: ContractLocale,
  includeArchived: boolean,
  fetchFn: typeof fetch = fetch,
): Promise<DocumentCollection[]> {
  return orThrow(
    await api(fetchFn).get('/metamodel/document-collections', {
      query: { locale: locale, includeArchived: includeArchived ? true : undefined },
    }),
  )
}

/** POST /metamodel/document-collections: 409 `name-taken`, 422 naming the field (`metatypeIds`, `chapters/{index}/chapterId`, ...). */
export function createDocumentCollection(body: DocumentCollectionWrite, fetchFn: typeof fetch = fetch) {
  return api(fetchFn).post('/metamodel/document-collections', { body })
}

/** PUT /metamodel/document-collections/{id}: the whole collection in the locale of the texts; needs the version. */
export function updateDocumentCollection(
  id: string,
  body: DocumentCollectionWrite,
  version: number,
  fetchFn: typeof fetch = fetch,
) {
  return api(fetchFn).put('/metamodel/document-collections/{id}', { path: { id }, body, version })
}

/** DELETE /metamodel/document-collections/{id}: 422 naming `documentedEntityCount` for a collection with documentation. */
export function deleteDocumentCollection(id: string, version: number, fetchFn: typeof fetch = fetch) {
  return api(fetchFn).delete('/metamodel/document-collections/{id}', { path: { id }, version })
}

/** POST /metamodel/document-collections/{id}/archive or `/unarchive`; 409 `conflict` when the state already is the requested one. */
export function archiveDocumentCollection(id: string, archive: boolean, version: number, fetchFn: typeof fetch = fetch) {
  const client = api(fetchFn)
  return archive
    ? client.post('/metamodel/document-collections/{id}/archive', { path: { id }, version })
    : client.post('/metamodel/document-collections/{id}/unarchive', { path: { id }, version })
}

/** POST /metamodel/document-collection-templates/{templateId}/import: an editable copy of a shipped template (Arc42). */
export function importDocumentCollectionTemplate(templateId: string, locale: ContractLocale, fetchFn: typeof fetch = fetch) {
  return api(fetchFn).post('/metamodel/document-collection-templates/{templateId}/import', { path: { templateId }, body: { locale: locale } })
}

/** GET /metamodel/metatypes/{id}/property-mappings with every dated entry (US-137). */
export async function fetchMappingHistory(metatypeId: string, fetchFn: typeof fetch = fetch): Promise<PropertyMapping[]> {
  return orThrow(
    await api(fetchFn).get('/metamodel/metatypes/{id}/property-mappings', {
      path: { id: metatypeId },
      query: { includeHistory: true },
    }),
  )
}

/** The global re-import setting with its version. */
export interface GlobalReimport {
  setting: GlobalReimportSetting
  version: number
}

/** GET /metamodel/settings/reimport-policy: the global re-import setting with the version for `If-Match`. */
export async function fetchGlobalReimportSetting(fetchFn: typeof fetch = fetch): Promise<GlobalReimport> {
  const policy = orThrow(await api(fetchFn).get('/metamodel/settings/reimport-policy'))
  return { setting: policy.organizationMappings, version: policy.version ?? 1 }
}

/** GET /metamodel/configurations: the instance configuration and the extensions (US-035, US-037). */
export async function fetchConfigurations(fetchFn: typeof fetch = fetch): Promise<MetamodelConfiguration[]> {
  return orThrow(await api(fetchFn).get('/metamodel/configurations'))
}

/** GET /metamodel/changes: the metamodel changes from the audit trail, newest first (US-034). */
export async function fetchChanges(
  filter: ChangeFilter,
  page: number,
  pageSize: number,
  fetchFn: typeof fetch = fetch,
): Promise<MetamodelChangePage> {
  const query: Record<string, string | number> = {}
  for (const [key, value] of Object.entries(filter)) {
    if (value) {
      query[key] = value
    }
  }
  query.page = page
  query.pageSize = pageSize
  return orThrow(await api(fetchFn).get('/metamodel/changes', { query }))
}

/** PUT /metamodel/configurations/{id}: renames a configuration or switches its edit mode (US-035). */
export function updateConfiguration(
  id: string,
  body: components['schemas']['MetamodelConfigurationUpdate'],
  version: number,
  fetchFn: typeof fetch = fetch,
) {
  return api(fetchFn).put('/metamodel/configurations/{id}', { path: { id }, body, version })
}

/** The labels of a locale with its version, which the `ETag` carries. */
export interface MetamodelLabels {
  labels: MetamodelLabel[]
  version: number
}

/** The version of an answer that carries it as `ETag`; a missing header is a defect of the server. */
function requiredVersion(response: Response): number {
  const version = etagVersion(response)
  if (version === undefined) {
    throw new Error('the answer carries no ETag')
  }
  return version
}

/** GET /metamodel/labels/{locale}: every label key with its texts (US-140) and the version of the locale. */
export async function fetchMetamodelLabels(locale: ContractLocale, fetchFn: typeof fetch = fetch): Promise<MetamodelLabels> {
  const response = await api(fetchFn).raw('get', '/metamodel/labels/{locale}', { path: { locale: locale } })
  if (!response.ok) {
    throw new RequestRejected(await readRejection(response))
  }
  return { labels: (await response.json()) as MetamodelLabel[], version: requiredVersion(response) }
}

export function createMetatype(body: MetatypeWrite, fetchFn: typeof fetch = fetch) {
  return api(fetchFn).post('/metamodel/metatypes', { body })
}

export function updateMetatype(id: string, body: MetatypeWrite, version: number, fetchFn: typeof fetch = fetch) {
  return api(fetchFn).put('/metamodel/metatypes/{id}', { path: { id }, body, version })
}

export function deleteMetatype(id: string, version: number, fetchFn: typeof fetch = fetch) {
  return api(fetchFn).delete('/metamodel/metatypes/{id}', { path: { id }, version })
}

export function createMapping(
  metatypeId: string,
  body: PropertyMappingWrite,
  version: number,
  fetchFn: typeof fetch = fetch,
) {
  return api(fetchFn).post('/metamodel/metatypes/{id}/property-mappings', { path: { id: metatypeId }, body, version })
}

/** A decision for an active solution a metamodel change affects (US-154). */
export type SolutionDecision = components['schemas']['SolutionDecision']

/**
 * The decisions as the repeated query parameter `decision=<solutionId>:apply|keep`, or
 * `decision=plateau:<plateauId>:apply|keep` for the solutions of a plateau (US-156); none without decisions.
 */
function decisionQuery(decisions: SolutionDecision[]): string[] | undefined {
  if (decisions.length === 0) {
    return undefined
  }
  return decisions.map((entry) => `${entry.plateauId ? `plateau:${entry.plateauId}` : entry.solutionId}:${entry.decision}`)
}

/**
 * DELETE /metamodel/metatypes/{id}/property-mappings/{mappingId}; affected active solutions need a
 * decision each, else 409 `solution-decision-required` lists them (US-154).
 */
export function deleteMapping(
  metatypeId: string,
  mappingId: string,
  version: number,
  fetchFn: typeof fetch = fetch,
  decisions: SolutionDecision[] = [],
) {
  return api(fetchFn).delete('/metamodel/metatypes/{id}/property-mappings/{mappingId}', {
    path: { id: metatypeId, mappingId },
    query: { decision: decisionQuery(decisions) },
    version,
  })
}

export type MandatoryConnection = components['schemas']['MandatoryConnection']
export type MandatoryConnectionWrite = components['schemas']['MandatoryConnectionWrite']

/** A connection that every entity of the element type needs (US-189, REQ-243). */
export function createMandatoryConnection(
  metatypeId: string,
  body: MandatoryConnectionWrite,
  version: number,
  fetchFn: typeof fetch = fetch,
) {
  return api(fetchFn).post('/metamodel/metatypes/{id}/mandatory-connections', { path: { id: metatypeId }, body, version })
}

export function deleteMandatoryConnection(metatypeId: string, ruleId: string, version: number, fetchFn: typeof fetch = fetch) {
  return api(fetchFn).delete('/metamodel/metatypes/{id}/mandatory-connections/{ruleId}', { path: { id: metatypeId, ruleId }, version })
}

export function updateMetatypeReimportSetting(
  metatypeId: string,
  setting: ReimportSetting,
  version: number,
  fetchFn: typeof fetch = fetch,
) {
  return api(fetchFn).put('/metamodel/metatypes/{id}/reimport-policy', {
    path: { id: metatypeId },
    body: { organizationMappings: setting },
    version,
  })
}

/** PUT /metamodel/metatypes/{id}/parallel-changes (US-044): whether the baseline shows parallel changes. */
export function updateMetatypeParallelChanges(
  metatypeId: string,
  showInBaseline: boolean,
  version: number,
  fetchFn: typeof fetch = fetch,
) {
  return api(fetchFn).put('/metamodel/metatypes/{id}/parallel-changes', { path: { id: metatypeId }, body: { showInBaseline }, version })
}

/** PUT /metamodel/metatypes/{id}/mention-before-go-live (US-073): whether proposed entities can be mentioned before the go-live. */
export function updateMetatypeMentionBeforeGoLive(
  metatypeId: string,
  mentionableBeforeGoLive: boolean,
  version: number,
  fetchFn: typeof fetch = fetch,
) {
  return api(fetchFn).put('/metamodel/metatypes/{id}/mention-before-go-live', {
    path: { id: metatypeId },
    body: { mentionableBeforeGoLive },
    version,
  })
}

/** PUT /metamodel/settings/reimport-policy with `If-Match` of the global setting; 412 for a stale version. */
export function updateGlobalReimportSetting(setting: GlobalReimportSetting, version: number, fetchFn: typeof fetch = fetch) {
  return api(fetchFn).put('/metamodel/settings/reimport-policy', { body: { organizationMappings: setting }, version })
}

export function createPropertyDefinition(body: PropertyDefinitionWrite, fetchFn: typeof fetch = fetch) {
  return api(fetchFn).post('/metamodel/property-definitions', { body })
}

export function updatePropertyDefinition(
  id: string,
  body: PropertyDefinitionWrite,
  version: number,
  fetchFn: typeof fetch = fetch,
) {
  return api(fetchFn).put('/metamodel/property-definitions/{id}', { path: { id }, body, version })
}

export function deletePropertyDefinition(id: string, version: number, fetchFn: typeof fetch = fetch) {
  return api(fetchFn).delete('/metamodel/property-definitions/{id}', { path: { id }, version })
}

export function createEnumValue(propertyId: string, value: string, version: number, fetchFn: typeof fetch = fetch) {
  return api(fetchFn).post('/metamodel/property-definitions/{id}/enum-values', { path: { id: propertyId }, body: { value }, version })
}

/** DELETE of an enum value; affected active solutions need a decision each (US-154). */
export function deleteEnumValue(
  propertyId: string,
  valueId: string,
  version: number,
  fetchFn: typeof fetch = fetch,
  decisions: SolutionDecision[] = [],
) {
  return api(fetchFn).delete('/metamodel/property-definitions/{id}/enum-values/{valueId}', {
    path: { id: propertyId, valueId },
    query: { decision: decisionQuery(decisions) },
    version,
  })
}

export function createCategory(body: PropertyCategoryWrite, fetchFn: typeof fetch = fetch) {
  return api(fetchFn).post('/metamodel/property-categories', { body })
}

export function updateCategory(id: string, body: PropertyCategoryWrite, version: number, fetchFn: typeof fetch = fetch) {
  return api(fetchFn).put('/metamodel/property-categories/{id}', { path: { id }, body, version })
}

export function deleteCategory(id: string, version: number, fetchFn: typeof fetch = fetch) {
  return api(fetchFn).delete('/metamodel/property-categories/{id}', { path: { id }, version })
}

/**
 * PUT /metamodel/labels/{locale} with `If-Match` of the locale: sets the given keys; `null` removes a translation. The
 * answer carries all labels and the new version, which the `ETag` carries.
 */
export async function updateMetamodelLabels(
  locale: ContractLocale,
  labels: Record<string, string | null>,
  version: number,
  fetchFn: typeof fetch = fetch,
): Promise<WriteOutcome<MetamodelLabels>> {
  const response = await api(fetchFn).raw('put', '/metamodel/labels/{locale}', { path: { locale: locale }, body: { labels }, version })
  if (!response.ok) {
    return { ok: false, rejection: await readRejection(response) }
  }
  return { ok: true, value: { labels: (await response.json()) as MetamodelLabel[], version: requiredVersion(response) } }
}

/**
 * A viewpoint: the element and connection metatypes of a view, its notation and the optional
 * notation mapping; a system-defined one comes from a package and is read-only (US-090 to US-092;
 * us-090-viewpoints, us-091-viewpoint-notations).
 */
export type Viewpoint = components['schemas']['ViewpointConfig']
export type ViewpointWrite = components['schemas']['ViewpointWrite']
export type ViewpointNotation = components['schemas']['ViewpointNotation']
export type ViewpointMapping = components['schemas']['ViewpointMapping']
/** A default size in pt: width and height of an element type, the length of a connection type. */
export type ViewpointSize = components['schemas']['ViewpointSize']
export type NotationElement = components['schemas']['NotationElement']

/** The notations of a viewpoint in the order the dialog offers them. */
export const VIEWPOINT_NOTATIONS: ViewpointNotation[] = ['generic', 'archimate3', 'uml', 'bpmn2']

/** The key prefix of each notation's elements; `generic:` elements fit every notation (REQ-091). */
export const NOTATION_PREFIX: Record<ViewpointNotation, string> = { generic: 'generic:', archimate3: 'archimate:', uml: 'uml:', bpmn2: 'bpmn:' }

/** The size limits of a mapping, in pixels (REQ-091). */
export const MAPPING_SIZE_MIN = 1
export const MAPPING_SIZE_MAX = 2000
/** The size in pt of a shape without a stored size: 90 x 30 for an element, a length of 90 for a connection. */
export const DEFAULT_WIDTH = 90
export const DEFAULT_HEIGHT = 30
export const DEFAULT_LENGTH = 90

const VIEWPOINT_PATH = '/admin/viewpoints/{id}'

/** GET /admin/viewpoints/notations: the shipped element catalog, read with `entity:read` or `viewpoint:manage`. */
export async function fetchNotationElements(fetchFn: typeof fetch = fetch): Promise<NotationElement[]> {
  return orThrow(await api(fetchFn).get('/admin/viewpoints/notations'))
}

/** Whether the catalog element may be used by a viewpoint of the notation: its own or a generic one. */
export function elementFits(notation: ViewpointNotation, key: string): boolean {
  return key.startsWith(NOTATION_PREFIX.generic) || key.startsWith(NOTATION_PREFIX[notation])
}

/** GET /admin/viewpoints, ordered by name. */
export async function fetchViewpoints(fetchFn: typeof fetch = fetch): Promise<Viewpoint[]> {
  return orThrow(await api(fetchFn).get('/admin/viewpoints'))
}

/** POST /admin/viewpoints: 422 names `name`, `metatypeIds`, `connectionTypeIds` or `mappings`. */
export function createViewpoint(viewpoint: ViewpointWrite, fetchFn: typeof fetch = fetch): Promise<WriteOutcome<Viewpoint>> {
  return api(fetchFn).post('/admin/viewpoints', { body: viewpoint })
}

/** PUT /admin/viewpoints/{id} with `If-Match`: 412 `stale-version` when changed meanwhile. */
export function updateViewpoint(
  id: string,
  viewpoint: ViewpointWrite,
  version: number,
  fetchFn: typeof fetch = fetch,
): Promise<WriteOutcome<Viewpoint>> {
  return api(fetchFn).put(VIEWPOINT_PATH, { path: { id }, body: viewpoint, version })
}

/** The global settings of diagrams (design D2 of us-074-diagram-nesting). */
export type DiagramSettings = components['schemas']['DiagramSettings']

/** GET /admin/diagram-settings, read with `entity:read` or `viewpoint:manage`. */
export async function fetchDiagramSettings(fetchFn: typeof fetch = fetch): Promise<DiagramSettings> {
  return orThrow(await api(fetchFn).get('/admin/diagram-settings'))
}

/** PUT /admin/diagram-settings with `If-Match`, `viewpoint:manage`: 412 `stale-version` when changed meanwhile. */
export function updateDiagramSettings(askNewParent: boolean, version: number, fetchFn: typeof fetch = fetch): Promise<WriteOutcome<DiagramSettings>> {
  return api(fetchFn).put('/admin/diagram-settings', { body: { askNewParent }, version })
}

/**
 * POST /admin/viewpoints/{id}/affected-diagrams/query (design D4 of us-074-diagram-viewpoint-change): the number of
 * diagrams of the viewpoint with a shown shape or edge of a type that the proposed allowed types do not contain.
 */
export function countAffectedDiagrams(
  id: string,
  metatypeIds: string[],
  connectionTypeIds: string[],
  fetchFn: typeof fetch = fetch,
): Promise<WriteOutcome<{ count: number }>> {
  return api(fetchFn).post('/admin/viewpoints/{id}/affected-diagrams/query', { path: { id }, body: { metatypeIds, connectionTypeIds } })
}

/** DELETE /admin/viewpoints/{id} with `If-Match`. */
export function deleteViewpoint(id: string, version: number, fetchFn: typeof fetch = fetch): Promise<WriteOutcome<void>> {
  return api(fetchFn).delete(VIEWPOINT_PATH, { path: { id }, version })
}
