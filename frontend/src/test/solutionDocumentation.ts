import type { DocumentationConflict, DocumentationConflictRef, SolutionDocumentSource, SolutionDocumentSourceChanges, SolutionDocumentSummary } from '../features/documentation/api/solutionDocumentation'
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
export const PREDECESSOR_DOCUMENT = '5a000000-0000-4000-8000-0000000000d2'
export const OTHER_PREDECESSOR_DOCUMENT = '5a000000-0000-4000-8000-0000000000d3'

/** A document of a predecessor-plateau solution that a start can copy. */
export function source(overrides: Partial<SolutionDocumentSource> = {}): SolutionDocumentSource {
  return {
    solution: { solutionId: OTHER_SOLUTION, name: 'CRM Replacement' },
    documentId: PREDECESSOR_DOCUMENT,
    lastChangedAt: '2026-12-01T10:00:00Z',
    changedChapters: 2,
    ...overrides,
  }
}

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
  subjectReason?: 'retiring' | 'solution-completed' | 'not-in-baseline' | null
  /** the other active solutions revising the document */
  warnings?: { solutionId: string; name: string }[]
  /** the subject is a delta new (no repository document) */
  proposed?: boolean
  /** the documents of predecessor-plateau solutions the start can copy (a solution that targets a plateau) */
  sources?: SolutionDocumentSource[]
  /** the predecessor notice of the solution document */
  sourceChanges?: SolutionDocumentSourceChanges | null
  /** the solution document has no subject in the baseline */
  orphaned?: boolean
  /** the answer to the assignment of an orphaned document: 200 by default */
  reassignStatus?: 200 | 404 | 409 | 412 | 422
  /** the field a rejected assignment names */
  reassignField?: string
  /** the entity IDs that cannot take the document, which the assignment dialog does not offer */
  unassignable?: number[]
  /** the reference ID of a chapter by its ID, where it differs from the ID: a chapter copied into the solution (default: the ID) */
  referenceIds?: Record<string, string>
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
  reassigns: Record<string, unknown>[]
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
  const reassigns: Record<string, unknown>[] = []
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
      referenceId: options.referenceIds?.[String(chapter.id)] ?? chapter.id,
    }))
    return {
      ...body,
      id: SOLUTION_DOCUMENT,
      solutionId: SOLUTION_ID,
      subject: options.orphaned
        ? { entityId: null, deltaId: null, name: 'Salesforce' }
        : options.proposed
          ? { entityId: null, deltaId: DELTA_ID, name: 'Salesforce' }
          : { entityId: DOC_ENTITY, deltaId: null, name: 'CRM' },
      collectionId: DOC_COLLECTION,
      orphaned: options.orphaned ?? false,
      sourceChanges: options.sourceChanges ?? null,
      ...(chapters ? { chapters, changedChapters: chapters.filter((chapter) => chapter.changed).length } : {}),
      warnings: options.warnings ?? [],
      readOnly: options.subjectReason || options.orphaned ? true : body.readOnly,
      readOnlyReason: options.orphaned ? 'not-in-baseline' : (options.subjectReason ?? body.readOnlyReason),
    }
  }
  const listing = () => ({
    entityId: options.proposed ? null : DOC_ENTITY,
    deltaId: options.proposed ? DELTA_ID : null,
    readOnly: options.subjectReason != null,
    readOnlyReason: options.subjectReason ?? null,
    documents: state.started
      ? [{ origin: 'solution', documentId: SOLUTION_DOCUMENT, collectionId: DOC_COLLECTION, collectionName: 'Arc42 Architecture', progress: { written: 1, total: 5 }, changedChapters: changedIds().size, readOnly: options.subjectReason != null, readOnlyReason: options.subjectReason ?? null, sources: [] }]
      : options.proposed
        ? []
        : [{ origin: 'repository', documentId: null, collectionId: DOC_COLLECTION, collectionName: 'Arc42 Architecture', progress: { written: 2, total: 5 }, changedChapters: 0, readOnly: true, readOnlyReason: options.subjectReason ?? null, sources: options.sources ?? [] }],
    offered: options.subjectReason ? [] : (options.offered ?? (options.proposed && !state.started ? [{ collectionId: DOC_COLLECTION, name: 'Arc42 Architecture', templateCount: 12, sources: options.sources ?? [] }] : [])).map((offered) => ({ sources: options.sources ?? [], ...offered })),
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
    if (path === `${base}/entity-documentation`) {
      const askedDelta = url.searchParams.get('deltaId')
      if (askedDelta && !options.proposed) return respond(200, { entityId: null, deltaId: askedDelta, readOnly: false, readOnlyReason: null, documents: [], offered: [{ collectionId: DOC_COLLECTION, name: 'Arc42 Architecture', templateCount: 12, sources: [] }] })
      const asked = Number(url.searchParams.get('entityId'))
      if (asked && (options.unassignable ?? []).includes(asked)) return respond(200, { ...listing(), entityId: asked, readOnly: true, readOnlyReason: 'retiring', offered: [] })
      return respond(200, asked && asked !== DOC_ENTITY ? { ...listing(), entityId: asked, documents: [], offered: [{ collectionId: DOC_COLLECTION, name: 'Arc42 Architecture', templateCount: 12, sources: [] }] } : listing())
    }
    if (path === `${base}/landscape`) {
      const entries = [
        { id: 7, lifecycle: 'active', changedBy: null, deltaId: null, name: 'ERP-Core', metatypeId: 'f0000000-0000-4000-8000-000000000001', metatypeName: 'Application Component', version: 1 },
        { id: 8, lifecycle: 'active', changedBy: null, deltaId: null, name: 'Legacy CRM', metatypeId: 'f0000000-0000-4000-8000-000000000001', metatypeName: 'Application Component', version: 1 },
        { id: null, lifecycle: 'proposed', changedBy: null, deltaId: DELTA_ID, name: 'Salesforce', metatypeId: 'f0000000-0000-4000-8000-000000000001', metatypeName: 'Application Component', version: 0 },
      ]
      const q = (url.searchParams.get('q') ?? '').toLowerCase()
      const items = entries.filter((entry) => entry.name.toLowerCase().includes(q))
      return respond(200, { items, page: { page: 0, pageSize: 10, totalElements: items.length, totalPages: 1 }, nextCursor: null })
    }
    if (path === `${base}/documents` && method === 'POST') {
      const body = JSON.parse(String(init?.body)) as Record<string, unknown>
      starts.push(body)
      if ((options.sources?.length ?? 0) > 1 && !body.sourceDocumentId) return respond(422, { type: 'urn:oea:problem:validation-failed', title: 'Validation failed', status: 422, invalidFields: ['sourceDocumentId'] })
      if (state.started) return respond(409, { type: 'urn:oea:problem:conflict', title: 'Conflict', status: 409 })
      state.started = true
      const document = await (await solution.fetch(`/api/v1/entities/${DOC_ENTITY}/documentation/${DOC_COLLECTION}`)).json()
      return new Response(JSON.stringify(solutionPart(document)), { status: 201, headers: { 'Content-Type': 'application/json', ETag: '"1"' } })
    }
    const documentBase = `${base}/documents/${SOLUTION_DOCUMENT}`
    if (!path.startsWith(documentBase) || !state.started) return respond(404, { type: 'urn:oea:problem:not-found', title: 'Not found', status: 404 })
    const rest = path.slice(documentBase.length)
    if (rest === '/subject' && method === 'POST') {
      reassigns.push(JSON.parse(String(init?.body)) as Record<string, unknown>)
      const status = options.reassignStatus ?? 200
      if (status !== 200) return respond(status, { type: status === 412 ? 'urn:oea:problem:precondition-failed' : 'urn:oea:problem:conflict', title: 'Rejected', status, invalidFields: options.reassignField ? [options.reassignField] : [] })
      const document = await (await solution.fetch(`/api/v1/entities/${DOC_ENTITY}/documentation/${DOC_COLLECTION}`)).json()
      return respond(200, { ...solutionPart(document), orphaned: false, readOnly: false, readOnlyReason: null, subject: { entityId: (reassigns.at(-1) as { entityId?: number }).entityId ?? null, deltaId: (reassigns.at(-1) as { deltaId?: string }).deltaId ?? null, name: 'ERP-Core' } })
    }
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
    const augmented = isDocument ? solutionPart(body) : isChapter ? { ...body, changed: changedIds().has(String(body.id)), moved: false, baseChapterId: body.id, referenceId: options.referenceIds?.[String(body.id)] ?? body.id } : body
    return new Response(JSON.stringify(augmented), { status: delegated.status, headers: delegated.headers })
  }) as typeof fetch

  return { fetch: fetchFn, repository, solution, state, starts, discards, reassigns }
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
    orphaned: false,
    sourceChangeCount: 0,
    ...overrides,
  }
}

/** A conflict without texts, as the preview and `merge-required` list it. */
export function conflictRef(conflict: DocumentationConflict): DocumentationConflictRef {
  const { base: _base, repository: _repository, solution: _solution, ...ref } = conflict
  return ref
}

/** A conflict of kind `changed-in-both` for "Quality Goals": the solution changed the first two paragraphs, the repository the last one. */
export function mergeConflict(overrides: Partial<DocumentationConflict> = {}): DocumentationConflict {
  return {
    documentId: SOLUTION_DOCUMENT,
    solutionId: SOLUTION_ID,
    origin: { kind: 'repository', solutionId: null, name: null },
    stateToken: null,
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

/** A conflict against the text an earlier solution of the plateau wrote: no repository version, a state token and its origin. */
export function plateauConflict(overrides: Partial<DocumentationConflict> = {}): DocumentationConflict {
  const base = mergeConflict()
  return {
    ...base,
    origin: { kind: 'solution', solutionId: OTHER_SOLUTION, name: 'CRM Replacement' },
    stateToken: 'a'.repeat(64),
    repository: { ...base.repository!, version: null, content: 'First paragraph.\n\nSecond paragraph.\n\nThird paragraph, extended in CRM Replacement.' },
    ...overrides,
  }
}
