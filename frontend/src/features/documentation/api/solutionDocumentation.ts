import type { components } from '../../../shared/api/generated/schema'
import { DOCUMENTATION_LIMITS } from './entityDocumentation'
import { api, type ContractLocale, type Outcome } from '../../../shared/api/client'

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
export type SolutionMentionTargetPage = components['schemas']['SolutionMentionTargetPage']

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

/** GET /solutions/{id}/documents: one page of the area "Documentation". */
export function fetchSolutionDocuments(
  solutionId: string,
  options: { page?: number; pageSize?: number; cursor?: string | null } = {},
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<SolutionDocumentPage>> {
  return api(fetchFn).get('/solutions/{id}/documents', {
    path: { id: solutionId },
    query: { pageSize: options.pageSize ?? AREA_PAGE_SIZE, page: options.page || undefined, cursor: options.cursor || undefined },
  })
}

/** The subject of a request: exactly one of an entity and a delta `new`. */
export type SolutionSubject = { entityId: number; deltaId?: undefined } | { deltaId: string; entityId?: undefined }

/** GET /solutions/{id}/entity-documentation: the documents of one subject in the state of the solution and the offered collections. */
export function fetchSolutionEntityDocuments(
  solutionId: string,
  subject: SolutionSubject,
  locale?: ContractLocale,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<SolutionEntityDocumentList>> {
  return api(fetchFn).get('/solutions/{id}/entity-documentation', {
    path: { id: solutionId },
    query: {
      ...(subject.entityId !== undefined ? { entityId: subject.entityId } : { deltaId: subject.deltaId }),
      locale,
    },
  })
}

/**
 * POST /solutions/{id}/documents: starts the solution document (a copy, or the templates); 409 for an existing one.
 * `sourceDocumentId` names the predecessor-plateau document to copy; with two or more candidates it is required (422).
 */
export function startSolutionDocument(
  solutionId: string,
  subject: SolutionSubject,
  collectionId: string,
  locale?: ContractLocale,
  fetchFn: typeof fetch = fetch,
  sourceDocumentId?: string,
): Promise<Outcome<SolutionDocument>> {
  const body = { ...subject, collectionId, ...(locale ? { locale: locale } : {}), ...(sourceDocumentId ? { sourceDocumentId } : {}) }
  return api(fetchFn).post('/solutions/{id}/documents', { path: { id: solutionId }, body })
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
  return api(fetchFn).post('/solutions/{id}/documents/{documentId}/subject', { path: { id: solutionId, documentId }, body: subject, version: documentVersion })
}

/** GET …/documents/{documentId}: the solution document with its chapters. */
export function fetchSolutionDocument(solutionId: string, documentId: string, locale?: ContractLocale, fetchFn: typeof fetch = fetch): Promise<Outcome<SolutionDocument>> {
  return api(fetchFn).get('/solutions/{id}/documents/{documentId}', { path: { id: solutionId, documentId }, query: { locale } })
}

/** DELETE …/documents/{documentId} with `If-Match` of the document version: discards the changes. */
export function discardSolutionDocument(solutionId: string, documentId: string, documentVersion: number, fetchFn: typeof fetch = fetch): Promise<Outcome<void>> {
  return api(fetchFn).delete('/solutions/{id}/documents/{documentId}', { path: { id: solutionId, documentId }, version: documentVersion })
}

/** GET …/chapters/{chapterId}: the chapter with its content. */
export function fetchSolutionChapter(
  solutionId: string,
  documentId: string,
  chapterId: string,
  locale?: ContractLocale,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<SolutionDocumentChapter>> {
  return api(fetchFn).get('/solutions/{id}/documents/{documentId}/chapters/{chapterId}', {
    path: { id: solutionId, documentId, chapterId },
    query: { locale },
  })
}

export function createSolutionChapter(
  solutionId: string,
  documentId: string,
  chapter: NewSolutionChapter,
  documentVersion: number,
  locale?: ContractLocale,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<SolutionDocument>> {
  return api(fetchFn).post('/solutions/{id}/documents/{documentId}/chapters', {
    path: { id: solutionId, documentId },
    query: { locale },
    body: chapter,
    version: documentVersion,
  })
}

export function updateSolutionChapter(
  solutionId: string,
  documentId: string,
  chapterId: string,
  text: { title: string; alias: string | null; content: string },
  chapterVersion: number,
  locale?: ContractLocale,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<SolutionDocumentChapter>> {
  return api(fetchFn).put('/solutions/{id}/documents/{documentId}/chapters/{chapterId}', {
    path: { id: solutionId, documentId, chapterId },
    query: { locale },
    body: text,
    version: chapterVersion,
  })
}

export function moveSolutionChapter(
  solutionId: string,
  documentId: string,
  chapterId: string,
  target: { parentId: string | null; position: number },
  documentVersion: number,
  locale?: ContractLocale,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<SolutionDocument>> {
  return api(fetchFn).post('/solutions/{id}/documents/{documentId}/chapters/{chapterId}/move', {
    path: { id: solutionId, documentId, chapterId },
    query: { locale },
    body: target,
    version: documentVersion,
  })
}

export function deleteSolutionChapter(
  solutionId: string,
  documentId: string,
  chapterId: string,
  documentVersion: number,
  locale?: ContractLocale,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<SolutionDocument>> {
  return api(fetchFn).delete('/solutions/{id}/documents/{documentId}/chapters/{chapterId}', {
    path: { id: solutionId, documentId, chapterId },
    query: { locale },
    version: documentVersion,
  })
}

export function fetchSolutionChapterVersions(
  solutionId: string,
  documentId: string,
  chapterId: string,
  options: { page?: number; pageSize?: number; cursor?: string | null } = {},
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<DocumentChapterVersionPage>> {
  return api(fetchFn).get('/solutions/{id}/documents/{documentId}/chapters/{chapterId}/versions', {
    path: { id: solutionId, documentId, chapterId },
    query: { pageSize: options.pageSize ?? DOCUMENTATION_LIMITS.pageSize, page: options.page || undefined, cursor: options.cursor || undefined },
  })
}

export function fetchSolutionChapterVersion(
  solutionId: string,
  documentId: string,
  chapterId: string,
  version: number,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<DocumentChapterVersion>> {
  return api(fetchFn).get('/solutions/{id}/documents/{documentId}/chapters/{chapterId}/versions/{version}', { path: { id: solutionId, documentId, chapterId, version } })
}

export function restoreSolutionChapter(
  solutionId: string,
  documentId: string,
  chapterId: string,
  version: number,
  chapterVersion: number,
  locale?: ContractLocale,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<SolutionDocumentChapter>> {
  return api(fetchFn).post('/solutions/{id}/documents/{documentId}/chapters/{chapterId}/restore', {
    path: { id: solutionId, documentId, chapterId },
    query: { locale },
    body: { version },
    version: chapterVersion,
  })
}

/** GET /solutions/{id}/documentation-conflicts: the conflicts with the texts of each side. */
export function fetchDocumentationConflicts(solutionId: string, fetchFn: typeof fetch = fetch): Promise<Outcome<DocumentationConflict[]>> {
  return api(fetchFn).get('/solutions/{id}/documentation-conflicts', { path: { id: solutionId } })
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
  return api(fetchFn).post('/solutions/{id}/documents/{documentId}/conflicts/{chapterId}', {
    path: { id: solutionId, documentId, chapterId },
    body: resolution,
    version,
  })
}

/**
 * GET /solutions/{id}/mention-targets: one page of the entities of the state of the solution and the proposed entities of a
 * mentionable metatype, whose name contains the term (design D2 of us-073-entity-mentions).
 */
export function searchSolutionMentionTargets(
  solutionId: string,
  term: string,
  options: { pageSize?: number; signal?: AbortSignal } = {},
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<SolutionMentionTargetPage>> {
  return api(fetchFn).get('/solutions/{id}/mention-targets', {
    path: { id: solutionId },
    signal: options.signal,
    query: { q: term.trim().length > 0 ? term.trim() : undefined, pageSize: options.pageSize ?? 10 },
  })
}
