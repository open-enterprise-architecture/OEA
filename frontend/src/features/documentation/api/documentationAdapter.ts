import {
  createDocumentChapter,
  deleteDocumentChapter,
  fetchChapterVersion,
  fetchChapterVersions,
  fetchDocumentChapter,
  fetchEntityDocument,
  moveDocumentChapter,
  restoreDocumentChapter,
  updateDocumentChapter,
  type DocumentChapter,
  type DocumentChapterNode,
  type DocumentChapterVersion,
  type DocumentChapterVersionPage,
  type EntityDocument,
  type NewChapter,
} from './entityDocumentation'
import {
  createSolutionChapter,
  deleteSolutionChapter,
  fetchSolutionChapter,
  fetchSolutionChapterVersion,
  fetchSolutionChapterVersions,
  fetchSolutionDocument,
  moveSolutionChapter,
  restoreSolutionChapter,
  updateSolutionChapter,
  type DocumentRevision,
} from './solutionDocumentation'
import { fetchPortalDocumentChapter, fetchPortalEntityDocument } from '../../portal/api/portal'
import type { ContractLocale } from '../../../shared/api/client'
import type { Outcome } from '../../../shared/api/session'

// The page SCR-069 and its panel of versions work on one document of a collection; the repository document of an entity
// and the solution document of a solution answer the same operations with a few more members (design D8 of
// us-071-solution-documentation: "an API adapter chosen by the route, so the page component, tree and editor stay one
// implementation").

/**
 * A chapter in the tree; the markers come from a solution document. `referenceId` is the ID the chapter references of the
 * text point to: the chapter's own ID in the repository, the reference ID every copy keeps in a solution document
 * (design D4 of us-131-chapter-cross-references).
 */
export type PageChapterNode = DocumentChapterNode & { referenceId: string; changed?: boolean; moved?: boolean; baseChapterId?: string | null }

/** What the page needs of a document, from the repository or from a solution. */
export type PageDocument = Pick<EntityDocument, 'collectionName' | 'version' | 'readOnly' | 'progress' | 'availableTemplates'> & {
  /** the reason the document is read-only; a solution document adds `not-in-baseline` */
  readOnlyReason: string | null
  chapters: PageChapterNode[]
  /** the solution documents revising the repository document (repository only) */
  revisedIn?: DocumentRevision[]
  /** the other active solutions revising the same entity and collection (solution only) */
  warnings?: DocumentRevision[]
  changedChapters?: number
  /** the collection and the subject of a solution document, for the page opened by the document */
  collectionId?: string
  subject?: { entityId: number | null; deltaId: string | null; name: string }
  /** the subject left the baseline (solution only) */
  orphaned?: boolean
  /** the predecessor notice (solution only) */
  sourceChanges?: { solution: DocumentRevision; chapters: string[] } | null
}

export type PageChapter = DocumentChapter & { changed?: boolean; moved?: boolean }

/** What the read-only view needs of an adapter: the document and its chapters (the web portal, design D3 of us-071-portal-entity-documentation). */
export interface ReadingAdapter {
  readonly kind: 'repository' | 'solution' | 'portal'
  fetchDocument(locale?: ContractLocale): Promise<Outcome<PageDocument>>
  fetchChapter(chapterId: string, locale?: ContractLocale): Promise<Outcome<PageChapter>>
}

export interface DocumentationAdapter extends ReadingAdapter {
  readonly kind: 'repository' | 'solution'
  /** the path of the WebSocket of the document below the API root (design D1 of us-178-document-co-editing) */
  readonly collaborationPath: string
  createChapter(chapter: NewChapter, documentVersion: number, locale?: ContractLocale): Promise<Outcome<PageDocument>>
  updateChapter(chapterId: string, text: { title: string; alias: string | null; content: string }, chapterVersion: number, locale?: ContractLocale): Promise<Outcome<PageChapter>>
  moveChapter(chapterId: string, target: { parentId: string | null; position: number }, documentVersion: number, locale?: ContractLocale): Promise<Outcome<PageDocument>>
  deleteChapter(chapterId: string, documentVersion: number, locale?: ContractLocale): Promise<Outcome<PageDocument>>
  fetchVersions(chapterId: string, options: { page?: number; cursor?: string | null }): Promise<Outcome<DocumentChapterVersionPage>>
  fetchVersion(chapterId: string, version: number): Promise<Outcome<DocumentChapterVersion>>
  restoreChapter(chapterId: string, version: number, chapterVersion: number, locale?: ContractLocale): Promise<Outcome<PageChapter>>
}

/** The repository document with the reference ID of every chapter: its own ID, as no copy of it exists. */
function withReferences(outcome: Outcome<EntityDocument>): Outcome<PageDocument> {
  return outcome.ok
    ? { ...outcome, value: { ...outcome.value, chapters: outcome.value.chapters.map((chapter) => ({ ...chapter, referenceId: chapter.id })) } }
    : outcome
}

/** The adapter of the repository document of an entity in a collection. */
export function repositoryAdapter(entityId: number, collectionId: string, fetchFn: typeof fetch = fetch): DocumentationAdapter {
  return {
    kind: 'repository',
    collaborationPath: `/entities/${entityId}/documentation/${encodeURIComponent(collectionId)}/collaboration`,
    fetchDocument: async (locale) => withReferences(await fetchEntityDocument(entityId, collectionId, locale, fetchFn)),
    fetchChapter: (chapterId, locale) => fetchDocumentChapter(entityId, collectionId, chapterId, locale, fetchFn),
    createChapter: async (chapter, version, locale) => withReferences(await createDocumentChapter(entityId, collectionId, chapter, version, locale, fetchFn)),
    updateChapter: (chapterId, text, version, locale) => updateDocumentChapter(entityId, collectionId, chapterId, text, version, locale, fetchFn),
    moveChapter: async (chapterId, target, version, locale) => withReferences(await moveDocumentChapter(entityId, collectionId, chapterId, target, version, locale, fetchFn)),
    deleteChapter: async (chapterId, version, locale) => withReferences(await deleteDocumentChapter(entityId, collectionId, chapterId, version, locale, fetchFn)),
    fetchVersions: (chapterId, options) => fetchChapterVersions(entityId, collectionId, chapterId, options, fetchFn),
    fetchVersion: (chapterId, version) => fetchChapterVersion(entityId, collectionId, chapterId, version, fetchFn),
    restoreChapter: (chapterId, version, chapterVersion, locale) => restoreDocumentChapter(entityId, collectionId, chapterId, version, chapterVersion, locale, fetchFn),
  }
}

/**
 * The adapter of the portal: the repository document of an entity read through the portal operations, which answer with
 * `portal:read` and show the current state only. It reads the document and the chapters and nothing else.
 */
export function portalAdapter(entityId: number, collectionId: string, fetchFn: typeof fetch = fetch): ReadingAdapter {
  return {
    kind: 'portal',
    fetchDocument: async (locale) => withReferences(await fetchPortalEntityDocument(entityId, collectionId, locale, fetchFn)),
    fetchChapter: (chapterId, locale) => fetchPortalDocumentChapter(entityId, collectionId, chapterId, locale, fetchFn),
  }
}

/** The adapter of a solution document. */
export function solutionAdapter(solutionId: string, documentId: string, fetchFn: typeof fetch = fetch): DocumentationAdapter {
  return {
    kind: 'solution',
    collaborationPath: `/solutions/${encodeURIComponent(solutionId)}/documents/${encodeURIComponent(documentId)}/collaboration`,
    fetchDocument: (locale) => fetchSolutionDocument(solutionId, documentId, locale, fetchFn),
    fetchChapter: (chapterId, locale) => fetchSolutionChapter(solutionId, documentId, chapterId, locale, fetchFn),
    createChapter: (chapter, version, locale) => createSolutionChapter(solutionId, documentId, chapter, version, locale, fetchFn),
    updateChapter: (chapterId, text, version, locale) => updateSolutionChapter(solutionId, documentId, chapterId, text, version, locale, fetchFn),
    moveChapter: (chapterId, target, version, locale) => moveSolutionChapter(solutionId, documentId, chapterId, target, version, locale, fetchFn),
    deleteChapter: (chapterId, version, locale) => deleteSolutionChapter(solutionId, documentId, chapterId, version, locale, fetchFn),
    fetchVersions: (chapterId, options) => fetchSolutionChapterVersions(solutionId, documentId, chapterId, options, fetchFn),
    fetchVersion: (chapterId, version) => fetchSolutionChapterVersion(solutionId, documentId, chapterId, version, fetchFn),
    restoreChapter: (chapterId, version, chapterVersion, locale) => restoreSolutionChapter(solutionId, documentId, chapterId, version, chapterVersion, locale, fetchFn),
  }
}
