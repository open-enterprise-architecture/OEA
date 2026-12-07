import type { components } from './generated/schema'
import { api, type ContractLocale, type Outcome } from './client'

// The documentation of an entity (UC-09, US-071, US-129, US-130; change us-071-entity-documentation): the documents
// and the offered collections of an entity (SCR-012), and the chapters of one document with their versions (SCR-069).

export type EntityDocumentList = components['schemas']['EntityDocumentList']
export type EntityDocumentSummary = components['schemas']['EntityDocumentSummary']
export type OfferedDocumentCollection = components['schemas']['OfferedDocumentCollection']
export type EntityDocument = components['schemas']['EntityDocument']
export type DocumentChapterNode = components['schemas']['DocumentChapterNode']
export type AvailableChapterTemplate = components['schemas']['AvailableChapterTemplate']
export type DocumentChapter = components['schemas']['DocumentChapter']
export type DocumentChapterVersionPage = components['schemas']['DocumentChapterVersionPage']
export type DocumentChapterVersionSummary = components['schemas']['DocumentChapterVersionSummary']
export type DocumentChapterVersion = components['schemas']['DocumentChapterVersion']
export type DocumentProgress = components['schemas']['DocumentProgress']
export type DocumentReadOnlyReason = NonNullable<EntityDocument['readOnlyReason']>

/** The limits of the contract (design D1 and D2 of us-071-entity-documentation). */
export const DOCUMENTATION_LIMITS = { title: 200, alias: 60, content: 100_000, depth: 5, chapters: 500, pageSize: 50 }

/** The pattern of an alias: kebab-case. */
export const ALIAS_PATTERN = /^[a-z0-9]+(-[a-z0-9]+)*$/

/** A chapter ready for the tree: its level (the root is 1), the number of its subchapters and the levels of its subtree. */
export type TreeNode<T extends DocumentChapterNode = DocumentChapterNode> = T & {
  level: number
  descendants: number
  /** 1 for a chapter without subchapters */
  height: number
}

/** The chapters of a document in the order of the tree with their level and number of subchapters. */
export function treeOf<T extends DocumentChapterNode>(chapters: T[]): TreeNode<T>[] {
  const byParent = new Map<string | null, T[]>()
  for (const chapter of chapters) {
    const key = chapter.parentId ?? null
    byParent.set(key, [...(byParent.get(key) ?? []), chapter])
  }
  const nodes: TreeNode<T>[] = []
  const walk = (parent: string | null, level: number): { count: number; height: number } => {
    let count = 0
    let height = 0
    for (const chapter of [...(byParent.get(parent) ?? [])].sort((a, b) => a.position - b.position)) {
      const node: TreeNode<T> = { ...chapter, level, descendants: 0, height: 1 }
      nodes.push(node)
      const below = walk(chapter.id, level + 1)
      node.descendants = below.count
      node.height = 1 + below.height
      count += 1 + below.count
      height = Math.max(height, node.height)
    }
    return { count, height }
  }
  walk(null, 1)
  return nodes
}

/** GET /entities/{id}/documentation: the documents and the offered collections; 404 for an unknown or deleted entity. */
export function fetchEntityDocuments(entityId: number, locale?: string, fetchFn: typeof fetch = fetch): Promise<Outcome<EntityDocumentList>> {
  return api(fetchFn).get('/entities/{id}/documentation', { path: { id: entityId }, query: { locale: locale as ContractLocale | undefined } })
}

/** POST /entities/{id}/documentation: starts the document; 409 for an existing one, 422 naming `collectionId`. */
export function startEntityDocument(
  entityId: number,
  collectionId: string,
  locale?: string,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<EntityDocument>> {
  return api(fetchFn).post('/entities/{id}/documentation', {
    path: { id: entityId },
    body: { collectionId, ...(locale ? { locale: locale as ContractLocale } : {}) },
  })
}

/** GET …/{collectionId}: the document with its chapters as a flat list; 404 without a document. */
export function fetchEntityDocument(
  entityId: number,
  collectionId: string,
  locale?: string,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<EntityDocument>> {
  return api(fetchFn).get('/entities/{id}/documentation/{collectionId}', {
    path: { id: entityId, collectionId },
    query: { locale: locale as ContractLocale | undefined },
  })
}

/** GET …/chapters/{chapterId}: the chapter with its content. */
export function fetchDocumentChapter(
  entityId: number,
  collectionId: string,
  chapterId: string,
  locale?: string,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<DocumentChapter>> {
  return api(fetchFn).get('/entities/{id}/documentation/{collectionId}/chapters/{chapterId}', {
    path: { id: entityId, collectionId, chapterId },
    query: { locale: locale as ContractLocale | undefined },
  })
}

/** What a new chapter holds; a missing position means the end. */
export interface NewChapter {
  parentId?: string | null
  position?: number
  title?: string
  alias?: string | null
  templateId?: string
}

/** POST …/chapters with `If-Match` of the document version: answers with the document. */
export function createDocumentChapter(
  entityId: number,
  collectionId: string,
  chapter: NewChapter,
  documentVersion: number,
  locale?: string,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<EntityDocument>> {
  return api(fetchFn).post('/entities/{id}/documentation/{collectionId}/chapters', {
    path: { id: entityId, collectionId },
    query: { locale: locale as ContractLocale | undefined },
    body: chapter,
    version: documentVersion,
  })
}

/** PUT …/chapters/{chapterId} with `If-Match` of the chapter version. 409 names `alias` or `readOnlyReason`, 422 `title`. */
export function updateDocumentChapter(
  entityId: number,
  collectionId: string,
  chapterId: string,
  text: { title: string; alias: string | null; content: string },
  chapterVersion: number,
  locale?: string,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<DocumentChapter>> {
  return api(fetchFn).put('/entities/{id}/documentation/{collectionId}/chapters/{chapterId}', {
    path: { id: entityId, collectionId, chapterId },
    query: { locale: locale as ContractLocale | undefined },
    body: text,
    version: chapterVersion,
  })
}

/** POST …/move with `If-Match` of the document version: answers with the document. 422 names `parentId` or `position`. */
export function moveDocumentChapter(
  entityId: number,
  collectionId: string,
  chapterId: string,
  target: { parentId: string | null; position: number },
  documentVersion: number,
  locale?: string,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<EntityDocument>> {
  return api(fetchFn).post('/entities/{id}/documentation/{collectionId}/chapters/{chapterId}/move', {
    path: { id: entityId, collectionId, chapterId },
    query: { locale: locale as ContractLocale | undefined },
    body: target,
    version: documentVersion,
  })
}

/** DELETE …/chapters/{chapterId} with `If-Match` of the document version: deletes the subchapters too, answers with the document. */
export function deleteDocumentChapter(
  entityId: number,
  collectionId: string,
  chapterId: string,
  documentVersion: number,
  locale?: string,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<EntityDocument>> {
  return api(fetchFn).delete('/entities/{id}/documentation/{collectionId}/chapters/{chapterId}', {
    path: { id: entityId, collectionId, chapterId },
    query: { locale: locale as ContractLocale | undefined },
    version: documentVersion,
  })
}

/** GET …/versions: one page of the versions newest first. */
export function fetchChapterVersions(
  entityId: number,
  collectionId: string,
  chapterId: string,
  options: { page?: number; pageSize?: number; cursor?: string | null } = {},
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<DocumentChapterVersionPage>> {
  return api(fetchFn).get('/entities/{id}/documentation/{collectionId}/chapters/{chapterId}/versions', {
    path: { id: entityId, collectionId, chapterId },
    query: { pageSize: options.pageSize ?? DOCUMENTATION_LIMITS.pageSize, page: options.page || undefined, cursor: options.cursor || undefined },
  })
}

/** GET …/versions/{version}: the title, alias and content of that version. */
export function fetchChapterVersion(
  entityId: number,
  collectionId: string,
  chapterId: string,
  version: number,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<DocumentChapterVersion>> {
  return api(fetchFn).get('/entities/{id}/documentation/{collectionId}/chapters/{chapterId}/versions/{version}', {
    path: { id: entityId, collectionId, chapterId, version },
  })
}

/** POST …/restore with `If-Match` of the chapter version: writes a new version with the old text. 409 names `alias`. */
export function restoreDocumentChapter(
  entityId: number,
  collectionId: string,
  chapterId: string,
  version: number,
  chapterVersion: number,
  locale?: string,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<DocumentChapter>> {
  return api(fetchFn).post('/entities/{id}/documentation/{collectionId}/chapters/{chapterId}/restore', {
    path: { id: entityId, collectionId, chapterId },
    query: { locale: locale as ContractLocale | undefined },
    body: { version },
    version: chapterVersion,
  })
}
