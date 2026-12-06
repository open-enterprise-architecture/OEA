import type { components } from './generated/schema'
import { DOCUMENTATION_LIMITS } from './entityDocumentation'
import { readRejection } from './problem'
import { currentCsrfToken, type Outcome } from './session'

// The documentation of entities within a solution (UC-09, US-071, US-158; change us-071-solution-documentation): the
// solution documents of a solution (SCR-061), the documents of one subject in the state of a solution (SCR-012), one
// solution document with its chapters (SCR-069), and the documentation conflicts of the go-live (SCR-070).

export type SolutionDocument = components['schemas']['SolutionDocument']
export type SolutionDocumentChapter = components['schemas']['SolutionDocumentChapter']
export type SolutionDocumentChapterNode = components['schemas']['SolutionDocumentChapterNode']
export type SolutionDocumentPage = components['schemas']['SolutionDocumentPage']
export type SolutionDocumentSummary = components['schemas']['SolutionDocumentSummary']
export type SolutionDocumentSubject = components['schemas']['SolutionDocumentSubject']
export type SolutionEntityDocumentList = components['schemas']['SolutionEntityDocumentList']
export type SolutionDocumentListItem = components['schemas']['SolutionDocumentListItem']
export type DocumentRevision = components['schemas']['DocumentRevision']
export type SolutionDocumentSource = components['schemas']['SolutionDocumentSource']
export type SolutionDocumentSourceChanges = components['schemas']['SolutionDocumentSourceChanges']
export type SolutionOfferedCollection = components['schemas']['SolutionOfferedDocumentCollection']
export type DocumentationConflictOrigin = components['schemas']['DocumentationConflictOrigin']
export type DocumentationConflict = components['schemas']['DocumentationConflict']
export type DocumentationConflictRef = components['schemas']['DocumentationConflictRef']
export type DocumentationConflictText = components['schemas']['DocumentationConflictText']
export type DocumentationConflictKind = components['schemas']['DocumentationConflictKind']
export type DocumentChapterVersionPage = components['schemas']['DocumentChapterVersionPage']
export type DocumentChapterVersion = components['schemas']['DocumentChapterVersion']
export type NewSolutionChapter = components['schemas']['DocumentChapterCreate']

/**
 * What a resolution merges against: the repository version in a project solution, the state token of the conflict in a
 * solution of a plateau (design D5 of us-071-plateau-documentation); exactly one of the two.
 */
export type ResolutionTarget = { repositoryVersion: number; stateToken?: undefined } | { stateToken: string; repositoryVersion?: undefined }

/** The resolution of a documentation conflict, by `resolution` (design D2 of us-071-solution-documentation). */
export type ConflictResolution =
  | ({ resolution: 'merged'; title: string; alias: string | null; content: string } & ResolutionTarget)
  | { resolution: 'keep' | 'drop' }
  | ({ resolution: 'keep-deletion' | 'withdraw-deletion' } & ResolutionTarget)

/** The page size of the area "Documentation" (1 to 200, default 50). */
export const AREA_PAGE_SIZE = 50

const JSON_HEADERS = { Accept: 'application/json, application/problem+json' }

function headers(options: { version?: number; body?: boolean } = {}): Record<string, string> {
  const csrfToken = currentCsrfToken()
  return {
    ...JSON_HEADERS,
    ...(options.body ? { 'Content-Type': 'application/json' } : {}),
    ...(options.version !== undefined ? { 'If-Match': `"${options.version}"` } : {}),
    ...(csrfToken ? { 'X-XSRF-TOKEN': csrfToken } : {}),
  }
}

const solutionBase = (solutionId: string) => `/api/v1/solutions/${encodeURIComponent(solutionId)}`
const documentPath = (solutionId: string, documentId: string) => `${solutionBase(solutionId)}/documents/${encodeURIComponent(documentId)}`
const chapterPath = (solutionId: string, documentId: string, chapterId: string) =>
  `${documentPath(solutionId, documentId)}/chapters/${encodeURIComponent(chapterId)}`
const localeQuery = (locale: string | undefined) => (locale ? `?locale=${encodeURIComponent(locale)}` : '')

async function outcome<T>(response: Response, ...statuses: number[]): Promise<Outcome<T>> {
  if (statuses.includes(response.status)) {
    return { ok: true, value: statuses.includes(204) ? (undefined as T) : ((await response.json()) as T) }
  }
  return { ok: false, rejection: await readRejection(response) }
}

async function read<T>(path: string, fetchFn: typeof fetch): Promise<Outcome<T>> {
  return outcome<T>(await fetchFn(path, { credentials: 'same-origin', headers: JSON_HEADERS }), 200)
}

async function write<T>(
  method: string,
  path: string,
  body: unknown,
  version: number | undefined,
  fetchFn: typeof fetch,
  ...statuses: number[]
): Promise<Outcome<T>> {
  const response = await fetchFn(path, {
    method,
    credentials: 'same-origin',
    headers: headers({ version, body: body !== undefined }),
    ...(body !== undefined ? { body: JSON.stringify(body) } : {}),
  })
  return outcome<T>(response, ...statuses)
}

/** GET /solutions/{id}/documents: one page of the area "Documentation". */
export function fetchSolutionDocuments(
  solutionId: string,
  options: { page?: number; pageSize?: number; cursor?: string | null } = {},
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<SolutionDocumentPage>> {
  const query = new URLSearchParams({ pageSize: String(options.pageSize ?? AREA_PAGE_SIZE) })
  if (options.page) query.set('page', String(options.page))
  if (options.cursor) query.set('cursor', options.cursor)
  return read(`${solutionBase(solutionId)}/documents?${query.toString()}`, fetchFn)
}

/** The subject of a request: exactly one of an entity and a delta `new`. */
export type SolutionSubject = { entityId: number; deltaId?: undefined } | { deltaId: string; entityId?: undefined }

/** GET /solutions/{id}/entity-documentation: the documents of one subject in the state of the solution and the offered collections. */
export function fetchSolutionEntityDocuments(
  solutionId: string,
  subject: SolutionSubject,
  locale?: string,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<SolutionEntityDocumentList>> {
  const query = new URLSearchParams(subject.entityId !== undefined ? { entityId: String(subject.entityId) } : { deltaId: subject.deltaId })
  if (locale) query.set('locale', locale)
  return read(`${solutionBase(solutionId)}/entity-documentation?${query.toString()}`, fetchFn)
}

/**
 * POST /solutions/{id}/documents: starts the solution document (a copy, or the templates); 409 for an existing one.
 * `sourceDocumentId` names the predecessor-plateau document to copy; with two or more candidates it is required (422).
 */
export function startSolutionDocument(
  solutionId: string,
  subject: SolutionSubject,
  collectionId: string,
  locale?: string,
  fetchFn: typeof fetch = fetch,
  sourceDocumentId?: string,
): Promise<Outcome<SolutionDocument>> {
  const body = { ...subject, collectionId, ...(locale ? { locale } : {}), ...(sourceDocumentId ? { sourceDocumentId } : {}) }
  return write('POST', `${solutionBase(solutionId)}/documents`, body, undefined, fetchFn, 201)
}

/**
 * POST …/documents/{documentId}/subject with `If-Match` of the document version: assigns an orphaned document to another
 * entity or delta `new`; 409 names `orphaned` or `collectionId`, 422 the subject, 404 an unknown one.
 */
export function reassignSolutionDocument(
  solutionId: string,
  documentId: string,
  subject: SolutionSubject,
  documentVersion: number,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<SolutionDocument>> {
  return write('POST', `${documentPath(solutionId, documentId)}/subject`, subject, documentVersion, fetchFn, 200)
}

/** GET …/documents/{documentId}: the solution document with its chapters. */
export function fetchSolutionDocument(solutionId: string, documentId: string, locale?: string, fetchFn: typeof fetch = fetch): Promise<Outcome<SolutionDocument>> {
  return read(`${documentPath(solutionId, documentId)}${localeQuery(locale)}`, fetchFn)
}

/** DELETE …/documents/{documentId} with `If-Match` of the document version: discards the changes. */
export function discardSolutionDocument(solutionId: string, documentId: string, documentVersion: number, fetchFn: typeof fetch = fetch): Promise<Outcome<void>> {
  return write('DELETE', documentPath(solutionId, documentId), undefined, documentVersion, fetchFn, 204)
}

/** GET …/chapters/{chapterId}: the chapter with its content. */
export function fetchSolutionChapter(
  solutionId: string,
  documentId: string,
  chapterId: string,
  locale?: string,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<SolutionDocumentChapter>> {
  return read(`${chapterPath(solutionId, documentId, chapterId)}${localeQuery(locale)}`, fetchFn)
}

export function createSolutionChapter(
  solutionId: string,
  documentId: string,
  chapter: NewSolutionChapter,
  documentVersion: number,
  locale?: string,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<SolutionDocument>> {
  return write('POST', `${documentPath(solutionId, documentId)}/chapters${localeQuery(locale)}`, chapter, documentVersion, fetchFn, 201)
}

export function updateSolutionChapter(
  solutionId: string,
  documentId: string,
  chapterId: string,
  text: { title: string; alias: string | null; content: string },
  chapterVersion: number,
  locale?: string,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<SolutionDocumentChapter>> {
  return write('PUT', `${chapterPath(solutionId, documentId, chapterId)}${localeQuery(locale)}`, text, chapterVersion, fetchFn, 200)
}

export function moveSolutionChapter(
  solutionId: string,
  documentId: string,
  chapterId: string,
  target: { parentId: string | null; position: number },
  documentVersion: number,
  locale?: string,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<SolutionDocument>> {
  return write('POST', `${chapterPath(solutionId, documentId, chapterId)}/move${localeQuery(locale)}`, target, documentVersion, fetchFn, 200)
}

export function deleteSolutionChapter(
  solutionId: string,
  documentId: string,
  chapterId: string,
  documentVersion: number,
  locale?: string,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<SolutionDocument>> {
  return write('DELETE', `${chapterPath(solutionId, documentId, chapterId)}${localeQuery(locale)}`, undefined, documentVersion, fetchFn, 200)
}

export function fetchSolutionChapterVersions(
  solutionId: string,
  documentId: string,
  chapterId: string,
  options: { page?: number; pageSize?: number; cursor?: string | null } = {},
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<DocumentChapterVersionPage>> {
  const query = new URLSearchParams({ pageSize: String(options.pageSize ?? DOCUMENTATION_LIMITS.pageSize) })
  if (options.page) query.set('page', String(options.page))
  if (options.cursor) query.set('cursor', options.cursor)
  return read(`${chapterPath(solutionId, documentId, chapterId)}/versions?${query.toString()}`, fetchFn)
}

export function fetchSolutionChapterVersion(
  solutionId: string,
  documentId: string,
  chapterId: string,
  version: number,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<DocumentChapterVersion>> {
  return read(`${chapterPath(solutionId, documentId, chapterId)}/versions/${version}`, fetchFn)
}

export function restoreSolutionChapter(
  solutionId: string,
  documentId: string,
  chapterId: string,
  version: number,
  chapterVersion: number,
  locale?: string,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<SolutionDocumentChapter>> {
  return write('POST', `${chapterPath(solutionId, documentId, chapterId)}/restore${localeQuery(locale)}`, { version }, chapterVersion, fetchFn, 200)
}

/** GET /solutions/{id}/documentation-conflicts: the conflicts with the texts of each side. */
export function fetchDocumentationConflicts(solutionId: string, fetchFn: typeof fetch = fetch): Promise<Outcome<DocumentationConflict[]>> {
  return read(`${solutionBase(solutionId)}/documentation-conflicts`, fetchFn)
}

/**
 * POST …/documents/{documentId}/conflicts/{chapterId} with `If-Match` of the solution chapter, or of the document for a
 * deletion in the solution; 409 names `repositoryVersion` when the repository changed again.
 */
export function resolveDocumentationConflict(
  solutionId: string,
  documentId: string,
  chapterId: string,
  resolution: ConflictResolution,
  version: number,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<SolutionDocument>> {
  return write('POST', `${documentPath(solutionId, documentId)}/conflicts/${encodeURIComponent(chapterId)}`, resolution, version, fetchFn, 200)
}
