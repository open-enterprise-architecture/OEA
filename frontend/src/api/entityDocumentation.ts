import type { components } from './generated/schema'
import { readRejection } from './problem'
import { currentCsrfToken, type Outcome } from './session'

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

function base(entityId: number): string {
  return `/api/v1/entities/${entityId}/documentation`
}

function documentPath(entityId: number, collectionId: string): string {
  return `${base(entityId)}/${encodeURIComponent(collectionId)}`
}

function chapterPath(entityId: number, collectionId: string, chapterId: string): string {
  return `${documentPath(entityId, collectionId)}/chapters/${encodeURIComponent(chapterId)}`
}

function localeQuery(locale: string | undefined): string {
  return locale ? `?locale=${encodeURIComponent(locale)}` : ''
}

async function outcome<T>(response: Response, ...statuses: number[]): Promise<Outcome<T>> {
  if (statuses.includes(response.status)) {
    return { ok: true, value: (await response.json()) as T }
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

/** GET /entities/{id}/documentation: the documents and the offered collections; 404 for an unknown or deleted entity. */
export function fetchEntityDocuments(entityId: number, locale?: string, fetchFn: typeof fetch = fetch): Promise<Outcome<EntityDocumentList>> {
  return read(`${base(entityId)}${localeQuery(locale)}`, fetchFn)
}

/** POST /entities/{id}/documentation: starts the document; 409 for an existing one, 422 naming `collectionId`. */
export function startEntityDocument(
  entityId: number,
  collectionId: string,
  locale?: string,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<EntityDocument>> {
  return write('POST', base(entityId), { collectionId, ...(locale ? { locale } : {}) }, undefined, fetchFn, 201)
}

/** GET …/{collectionId}: the document with its chapters as a flat list; 404 without a document. */
export function fetchEntityDocument(
  entityId: number,
  collectionId: string,
  locale?: string,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<EntityDocument>> {
  return read(`${documentPath(entityId, collectionId)}${localeQuery(locale)}`, fetchFn)
}

/** GET …/chapters/{chapterId}: the chapter with its content. */
export function fetchDocumentChapter(
  entityId: number,
  collectionId: string,
  chapterId: string,
  locale?: string,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<DocumentChapter>> {
  return read(`${chapterPath(entityId, collectionId, chapterId)}${localeQuery(locale)}`, fetchFn)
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
  return write('POST', `${documentPath(entityId, collectionId)}/chapters${localeQuery(locale)}`, chapter, documentVersion, fetchFn, 201)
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
  return write('PUT', `${chapterPath(entityId, collectionId, chapterId)}${localeQuery(locale)}`, text, chapterVersion, fetchFn, 200)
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
  return write('POST', `${chapterPath(entityId, collectionId, chapterId)}/move${localeQuery(locale)}`, target, documentVersion, fetchFn, 200)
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
  return write('DELETE', `${chapterPath(entityId, collectionId, chapterId)}${localeQuery(locale)}`, undefined, documentVersion, fetchFn, 200)
}

/** GET …/versions: one page of the versions newest first. */
export function fetchChapterVersions(
  entityId: number,
  collectionId: string,
  chapterId: string,
  options: { page?: number; pageSize?: number; cursor?: string | null } = {},
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<DocumentChapterVersionPage>> {
  const query = new URLSearchParams({ pageSize: String(options.pageSize ?? DOCUMENTATION_LIMITS.pageSize) })
  if (options.page) query.set('page', String(options.page))
  if (options.cursor) query.set('cursor', options.cursor)
  return read(`${chapterPath(entityId, collectionId, chapterId)}/versions?${query.toString()}`, fetchFn)
}

/** GET …/versions/{version}: the title, alias and content of that version. */
export function fetchChapterVersion(
  entityId: number,
  collectionId: string,
  chapterId: string,
  version: number,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<DocumentChapterVersion>> {
  return read(`${chapterPath(entityId, collectionId, chapterId)}/versions/${version}`, fetchFn)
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
  return write('POST', `${chapterPath(entityId, collectionId, chapterId)}/restore${localeQuery(locale)}`, { version }, chapterVersion, fetchFn, 200)
}
