import type { DocumentationConflict, SolutionDocumentSummary } from '../api/solutionDocumentation'
import { DOC_COLLECTION, DOC_ENTITY, documentationApi, ME_DOC_WRITER, type DocumentationApiOptions, type FakeChapter } from './documentation'
import { sapDetails } from './entityDetails'
import type { RecordedRequest } from './fetch'

/**
 * Test and story data and a fake backend for the documentation in a solution (SCR-069 in the state of a solution, SCR-061 area,
 * SCR-012 tab, SCR-070; us-071-solution-documentation). The repository document and the solution document are two fakes of
 * the repository documentation: the solution routes are mapped onto the second one, whose answers get the members of a solution.
 */
export const SOLUTION_ID = '5a000000-0000-4000-8000-000000000001'
export const SOLUTION_DOCUMENT = '5a000000-0000-4000-8000-0000000000d1'
export const OTHER_SOLUTION = '5a000000-0000-4000-8000-000000000002'
export const DELTA_ID = '5a000000-0000-4000-8000-0000000000e1'

export const ME_SOLUTION_DOC_WRITER = {
  ...ME_DOC_WRITER,
  permissions: ['portal:read', 'entity:read', 'solution:write'].map((permission) => ({ permission, grantedBy: [] as string[] })),
}
export const ME_SOLUTION_DOC_READER = {
  ...ME_DOC_WRITER,
  permissions: ['portal:read', 'entity:read'].map((permission) => ({ permission, grantedBy: [] as string[] })),
}

export interface SolutionDocumentationApiOptions extends DocumentationApiOptions {
  /** the solution document exists */
  started?: boolean
  /** the reason the subject cannot be documented in the solution */
  subjectReason?: 'retiring' | 'solution-completed' | 'plateau-mode' | null
  /** the other active solutions revising the document */
  warnings?: { solutionId: string; name: string }[]
  /** the subject is a delta new (no repository document) */
  proposed?: boolean
}

export interface SolutionDocumentationApi {
  fetch: typeof fetch
  /** the repository fake: its chapters stay as they are */
  repository: ReturnType<typeof documentationApi>
  /** the solution fake: its chapters are the copy */
  solution: ReturnType<typeof documentationApi>
  state: { started: boolean }
  starts: Record<string, unknown>[]
  discards: number[]
}

function copyOf(chapters: FakeChapter[]): FakeChapter[] {
  return chapters.map((chapter) => ({ ...chapter, versions: chapter.versions.map((version) => ({ ...version })) }))
}

/** A fake backend of the documentation of one entity in the state of the solution "CRM Renewal". */
export function solutionDocumentationApi(options: SolutionDocumentationApiOptions = {}): SolutionDocumentationApi {
  const recorded: RecordedRequest[] = options.recorded ?? []
  const repository = documentationApi({ ...options, recorded, document: !options.proposed && (options.document ?? true) })
  const original = copyOf(repository.chapters)
  const solution = documentationApi({ ...options, recorded: [], chapters: copyOf(repository.chapters), document: true, me: options.me ?? ME_SOLUTION_DOC_WRITER })
  const state = { started: options.started ?? true }
  const starts: Record<string, unknown>[] = []
  const discards: number[] = []
  const respond = (status: number, body: unknown) =>
    new Response(status === 204 ? null : JSON.stringify(body), { status, headers: { 'Content-Type': status >= 400 ? 'application/problem+json' : 'application/json' } })
  const changedIds = () =>
    new Set(
      solution.chapters
        .filter((chapter) => {
          const base = original.find((candidate) => candidate.id === chapter.id)
          return !base || base.title !== chapter.title || base.alias !== chapter.alias || base.content !== chapter.content
        })
        .map((chapter) => chapter.id),
    )
  const solutionPart = (body: Record<string, unknown>): Record<string, unknown> => {
    const changed = changedIds()
    const chapters = (body.chapters as Record<string, unknown>[] | undefined)?.map((chapter) => ({
      ...chapter,
      changed: changed.has(String(chapter.id)),
      moved: false,
      baseChapterId: original.some((candidate) => candidate.id === chapter.id) ? chapter.id : null,
    }))
    return {
      ...body,
      id: SOLUTION_DOCUMENT,
      solutionId: SOLUTION_ID,
      subject: options.proposed ? { entityId: null, deltaId: DELTA_ID, name: 'Salesforce' } : { entityId: DOC_ENTITY, deltaId: null, name: 'CRM' },
      ...(chapters ? { chapters, changedChapters: chapters.filter((chapter) => chapter.changed).length } : {}),
      warnings: options.warnings ?? [],
      readOnly: options.subjectReason ? true : body.readOnly,
      readOnlyReason: options.subjectReason ?? body.readOnlyReason,
    }
  }
  const listing = () => ({
    entityId: options.proposed ? null : DOC_ENTITY,
    deltaId: options.proposed ? DELTA_ID : null,
    readOnly: options.subjectReason != null,
    readOnlyReason: options.subjectReason ?? null,
    documents: state.started
      ? [{ origin: 'solution', documentId: SOLUTION_DOCUMENT, collectionId: DOC_COLLECTION, collectionName: 'Arc42 Architecture', progress: { written: 1, total: 5 }, changedChapters: changedIds().size, readOnly: options.subjectReason != null, readOnlyReason: options.subjectReason ?? null }]
      : options.proposed
        ? []
        : [{ origin: 'repository', documentId: null, collectionId: DOC_COLLECTION, collectionName: 'Arc42 Architecture', progress: { written: 2, total: 5 }, changedChapters: 0, readOnly: true, readOnlyReason: options.subjectReason ?? null }],
    offered: options.subjectReason ? [] : (options.offered ?? (options.proposed && !state.started ? [{ collectionId: DOC_COLLECTION, name: 'Arc42 Architecture', templateCount: 12 }] : [])),
  })

  const fetchFn = (async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    const path = url.pathname
    const method = (init?.method ?? 'GET').toUpperCase()
    const base = `/api/v1/solutions/${SOLUTION_ID}`
    if (path === '/api/v1/me') return respond(200, options.me ?? ME_SOLUTION_DOC_WRITER)
    if (!path.startsWith(base)) return repository.fetch(input, init)
    recorded.push({ path: path + url.search, init })
    if (path === base) return respond(200, { id: SOLUTION_ID, name: 'CRM Renewal', status: 'draft', ownerId: 12, ownerName: 'Michael', createdAt: '2026-11-10T09:30:00Z', description: null, fromPlateauId: null, toPlateauId: null, createdBy: { principalType: 'person', id: 12, displayName: 'Michael' }, openIssueCount: 0 })
    if (path === `${base}/entity-details`) return respond(200, { ...sapDetails({ id: options.proposed ? undefined : DOC_ENTITY, name: options.proposed ? 'Salesforce' : 'CRM' }), solutionId: SOLUTION_ID, solutionName: 'CRM Renewal', lifecycle: options.proposed ? 'proposed' : 'active', changedBy: null, deltaId: options.proposed ? DELTA_ID : null })
    if (path === `${base}/entity-documentation`) return respond(200, listing())
    if (path === `${base}/documents` && method === 'POST') {
      const body = JSON.parse(String(init?.body)) as Record<string, unknown>
      starts.push(body)
      if (state.started) return respond(409, { type: 'urn:oea:problem:conflict', title: 'Conflict', status: 409 })
      state.started = true
      const document = await (await solution.fetch(`/api/v1/entities/${DOC_ENTITY}/documentation/${DOC_COLLECTION}`)).json()
      return new Response(JSON.stringify(solutionPart(document)), { status: 201, headers: { 'Content-Type': 'application/json', ETag: '"1"' } })
    }
    const documentBase = `${base}/documents/${SOLUTION_DOCUMENT}`
    if (!path.startsWith(documentBase) || !state.started) return respond(404, { type: 'urn:oea:problem:not-found', title: 'Not found', status: 404 })
    const rest = path.slice(documentBase.length)
    if (rest === '' && method === 'DELETE') {
      discards.push(Number(((init?.headers as Record<string, string> | undefined)?.['If-Match'] ?? '"0"').replaceAll('"', '')))
      state.started = false
      return respond(204, undefined)
    }
    // the solution routes are the routes of the repository documentation
    const delegated = await solution.fetch(`/api/v1/entities/${DOC_ENTITY}/documentation/${DOC_COLLECTION}${rest}${url.search}`, init)
    if (!delegated.ok || delegated.status === 204) return delegated
    const body = (await delegated.json()) as Record<string, unknown>
    const isDocument = rest === '' || rest === '/chapters' || /\/(move)$/.test(rest) || (method === 'DELETE' && /^\/chapters\/[^/]+$/.test(rest))
    const isChapter = /^\/chapters\/[^/]+(\/restore)?$/.test(rest)
    const augmented = isDocument ? solutionPart(body) : isChapter ? { ...body, changed: changedIds().has(String(body.id)), moved: false, baseChapterId: body.id } : body
    return new Response(JSON.stringify(augmented), { status: delegated.status, headers: delegated.headers })
  }) as typeof fetch

  return { fetch: fetchFn, repository, solution, state, starts, discards }
}

/** A solution document in the area "Documentation". */
export function areaDocument(overrides: Partial<SolutionDocumentSummary> = {}): SolutionDocumentSummary {
  return {
    documentId: SOLUTION_DOCUMENT,
    subject: { entityId: DOC_ENTITY, deltaId: null, name: 'CRM' },
    collectionId: DOC_COLLECTION,
    collectionName: 'Arc42 Architecture',
    changedChapters: 2,
    conflictCount: 0,
    warnings: [],
    readOnly: false,
    readOnlyReason: null,
    ...overrides,
  }
}

/** A conflict of kind `changed-in-both` for "Quality Goals": the solution changed the first two paragraphs, the repository the last one. */
export function mergeConflict(overrides: Partial<DocumentationConflict> = {}): DocumentationConflict {
  return {
    documentId: SOLUTION_DOCUMENT,
    subject: { entityId: DOC_ENTITY, deltaId: null, name: 'CRM' },
    collectionId: DOC_COLLECTION,
    collectionName: 'Arc42 Architecture',
    chapterId: 'c1000000-0000-4000-8000-000000000001',
    chapterTitle: 'Quality Goals',
    kind: 'changed-in-both',
    base: { version: 2, title: 'Quality Goals', alias: null, content: 'First paragraph.\n\nSecond paragraph.\n\nThird paragraph.' },
    repository: { version: 4, title: 'Quality Goals', alias: null, content: 'First paragraph.\n\nSecond paragraph.\n\nThird paragraph, extended in the repository.' },
    solution: { version: 3, title: 'Quality Goals', alias: null, content: 'First paragraph, extended in the solution.\n\nSecond paragraph, changed in the solution.\n\nThird paragraph.' },
    ...overrides,
  }
}
