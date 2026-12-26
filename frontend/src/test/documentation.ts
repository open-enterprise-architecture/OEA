import type { DocumentChapter, DocumentChapterNode, EntityDocument } from '../features/documentation/api/entityDocumentation'
import { sapDetails } from './entityDetails'
import type { RecordedRequest } from './fetch'
import { renderingApi } from './rendering'

/** Test and story data and a fake backend for the documentation of an entity (SCR-069, SCR-012; us-071-entity-documentation). */
function me(displayName: string, id: number, permissions: string[]) {
  return {
    principal: { principalType: 'person', id, displayName },
    mfaSatisfied: true,
    spellChecking: { enabled: true, styleHints: true, language: null },
    roles: [],
    permissions: permissions.map((permission) => ({ permission, grantedBy: [] })),
    csrfToken: 'csrf-documentation',
  }
}

export const ME_DOC_READER = me('Franz', 10, ['portal:read', 'entity:read'])
export const ME_DOC_WRITER = me('Michael', 12, ['portal:read', 'entity:read', 'entity:write'])

export const DOC_ENTITY = 103
export const DOC_COLLECTION = 'e1000000-0000-4000-8000-000000000001'
export const OFFERED_COLLECTION = 'e1000000-0000-4000-8000-000000000002'
export const DIAGRAM_ID = 'd1000000-0000-4000-8000-0000000000aa'

export interface FakeChapter {
  id: string
  parentId: string | null
  position: number
  title: string
  alias: string | null
  content: string
  version: number
  templateId: string | null
  prompt: string | null
  versions: { version: number; title: string; alias: string | null; content: string; savedAt: string; savedBy: { id: number; name: string } }[]
}

const AUTHOR = { id: 12, name: 'Michael' }

/** An ID of a chapter by its number. */
export const chapterId = (n: number) => `f1000000-0000-4000-8000-${String(n).padStart(12, '0')}`

function chapter(n: number, title: string, parentId: number | null, position: number, content = '', extra: Partial<FakeChapter> = {}): FakeChapter {
  return {
    id: chapterId(n),
    parentId: parentId === null ? null : chapterId(parentId),
    position,
    title,
    alias: null,
    content,
    version: 1,
    templateId: null,
    prompt: null,
    versions: [{ version: 1, title, alias: null, content, savedAt: '2026-12-01T10:00:00Z', savedBy: AUTHOR }],
    ...extra,
  }
}

/** The chapters of the document of "CRM": 1 and 5 are written, 4 has a subchapter and a guiding question. */
export function crmChapters(): FakeChapter[] {
  return [
    chapter(1, 'Introduction and Goals', null, 0, 'The CRM serves **all** sales teams.', { templateId: 't1', prompt: 'What is the goal, and who are the stakeholders?' }),
    chapter(2, 'Constraints', null, 1, '', { templateId: 't2', prompt: 'Which constraints limit the solution?' }),
    chapter(3, 'Context and Scope', null, 2, '', { templateId: 't3', prompt: 'Which systems does the CRM talk to?' }),
    chapter(4, 'Building Block View', null, 3, '', { templateId: 't5', prompt: 'How is the system built?' }),
    chapter(5, 'Whitebox Overall System', 4, 0, '- Frontend\n- Backend'),
  ]
}

export interface DocumentationApiOptions {
  /** the collaboration of the instance (capabilities): off ("Save") by default */
  collaboration?: boolean | 'unreadable'
  recorded?: RecordedRequest[]
  me?: unknown
  chapters?: FakeChapter[]
  readOnlyReason?: EntityDocument['readOnlyReason']
  /** the document exists */
  document?: boolean
  /** the collections offered for a new document */
  offered?: { collectionId: string; name: string; templateCount: number }[]
  templates?: { id: string; title: string; prompt: string }[]
  /** the entity is unknown */
  unknownEntity?: boolean
  /** the active solutions with a solution document of the entity (the notice of the repository page) */
  revisedIn?: { solutionId: string; name: string }[]
}

/** The state of the fake backend, to look at after a spec. */
export interface DocumentationApi {
  fetch: typeof fetch
  chapters: FakeChapter[]
  state: { version: number; readOnlyReason: EntityDocument['readOnlyReason']; document: boolean; failNext: number | undefined; failFields: string[] }
  /** the next write is answered with this status (and `invalidFields`) once */
  reject(status: number, fields?: string[]): void
}

/** A fake backend of the documentation: the list, the document, the chapters with their versions, and the writes. */
export function documentationApi(options: DocumentationApiOptions = {}): DocumentationApi {
  const chapters = options.chapters ?? crmChapters()
  const state: DocumentationApi['state'] = {
    version: 1,
    readOnlyReason: options.readOnlyReason ?? null,
    document: options.document ?? true,
    failNext: undefined,
    failFields: [],
  }
  const templates = options.templates ?? []
  const respond = (status: number, body: unknown, headers: Record<string, string> = {}) =>
    new Response(JSON.stringify(body), { status, headers: { 'Content-Type': status >= 400 ? 'application/problem+json' : 'application/json', ...headers } })
  const problem = (status: number, type = 'validation-failed', extra: Record<string, unknown> = {}) =>
    respond(status, { type: `urn:oea:problem:${type}`, title: 'x', status, ...extra })
  const written = (content: string) => /\S/.test(content)

  const node = (c: FakeChapter): DocumentChapterNode => ({
    id: c.id,
    parentId: c.parentId,
    position: c.position,
    title: c.title,
    alias: c.alias,
    written: written(c.content),
    version: c.version,
    templateId: c.templateId,
    prompt: c.prompt,
  })
  const document = (): EntityDocument => ({
    entityId: DOC_ENTITY,
    collectionId: DOC_COLLECTION,
    collectionName: 'Arc42 Architecture',
    version: state.version,
    readOnly: state.readOnlyReason !== null,
    readOnlyReason: state.readOnlyReason,
    progress: { written: chapters.filter((c) => written(c.content)).length, total: chapters.length },
    chapters: chapters.map(node),
    availableTemplates: templates,
    revisedIn: options.revisedIn ?? [],
  })
  const full = (c: FakeChapter): DocumentChapter => ({ ...node(c), documentVersion: state.version, content: c.content })
  const siblings = (parentId: string | null, except?: string) =>
    chapters.filter((c) => c.parentId === parentId && c.id !== except).sort((a, b) => a.position - b.position)
  const renumber = (parentId: string | null, list: FakeChapter[]) => list.forEach((c, i) => { c.parentId = parentId; c.position = i })
  const ifMatch = (init?: RequestInit) => {
    const raw = (init?.headers as Record<string, string> | undefined)?.['If-Match']
    return raw === undefined ? undefined : Number(raw.replaceAll('"', ''))
  }

  const fetchFn = (async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    const path = url.pathname
    const method = (init?.method ?? 'GET').toUpperCase()
    options.recorded?.push({ path: path + url.search, init })
    // the page edits with "Save" in these specs: the instance has the collaboration switched off (design D11 of us-178-document-co-editing)
    if (path === '/api/v1/rendering/capabilities') return renderingApi({ documentCollaboration: options.collaboration })(input, init)
    if (path === '/api/v1/me') return respond(200, options.me ?? ME_DOC_WRITER)
    if (path === `/api/v1/entities/${DOC_ENTITY}/details`) {
      return options.unknownEntity ? problem(404) : respond(200, sapDetails({ id: DOC_ENTITY, name: 'CRM' }))
    }
    const base = `/api/v1/entities/${DOC_ENTITY}/documentation`
    if (path === base && method === 'GET') {
      return respond(200, {
        entityId: DOC_ENTITY,
        documents: state.document ? [{ collectionId: DOC_COLLECTION, collectionName: 'Arc42 Architecture', progress: document().progress, readOnly: state.readOnlyReason !== null, readOnlyReason: state.readOnlyReason }] : [],
        offered: options.offered ?? [],
      })
    }
    if (path === base && method === 'POST') {
      const body = JSON.parse(String(init?.body))
      if (body.collectionId === OFFERED_COLLECTION || body.collectionId === DOC_COLLECTION) {
        state.document = true
        return respond(201, document(), { ETag: `"${state.version}"` })
      }
      return problem(422, 'validation-failed', { invalidFields: ['collectionId'] })
    }
    if (!path.startsWith(`${base}/${DOC_COLLECTION}`)) return problem(404)
    if (!state.document) return problem(404)
    const rest = path.slice(`${base}/${DOC_COLLECTION}`.length)
    if (rest === '' && method === 'GET') return respond(200, document(), { ETag: `"${state.version}"` })

    const write = method !== 'GET'
    if (write && state.failNext !== undefined) {
      const status = state.failNext
      state.failNext = undefined
      return problem(status, status === 412 ? 'stale-version' : status === 409 ? 'conflict' : 'validation-failed', { invalidFields: state.failFields, currentVersion: 9 })
    }
    if (rest === '/chapters' && method === 'POST') {
      if (ifMatch(init) !== state.version) return problem(412, 'stale-version', { currentVersion: state.version })
      const body = JSON.parse(String(init?.body))
      const template = templates.find((t) => t.id === body.templateId)
      const title = body.title ?? template?.title
      if (!title) return problem(422, 'validation-failed', { invalidFields: ['title'] })
      if (body.alias && chapters.some((c) => c.alias === body.alias)) return problem(409, 'conflict', { invalidFields: ['alias'] })
      const parent = body.parentId ?? null
      const list = siblings(parent)
      const created = chapter(100 + chapters.length + state.version, title, null, 0, '', { alias: body.alias ?? null, templateId: body.templateId ?? null, prompt: template?.prompt ?? null })
      created.parentId = parent
      list.splice(body.position ?? list.length, 0, created)
      chapters.push(created)
      renumber(parent, list)
      state.version++
      return respond(201, document(), { ETag: `"${state.version}"` })
    }
    const single = /^\/chapters\/([^/]+)(\/move|\/restore|\/versions(?:\/(\d+))?)?$/.exec(rest)
    if (!single) return problem(404)
    const found = chapters.find((c) => c.id === single[1])
    if (!found) return problem(404)
    const kind = single[2]
    if (!kind && method === 'GET') return respond(200, full(found), { ETag: `"${found.version}"` })
    if (kind === '/versions' && method === 'GET') {
      const size = Number(url.searchParams.get('pageSize') ?? 50)
      const index = Number(url.searchParams.get('page') ?? 0)
      const all = [...found.versions].sort((a, b) => b.version - a.version)
      return respond(200, {
        items: all.slice(index * size, (index + 1) * size).map((v) => ({ version: v.version, savedAt: v.savedAt, savedBy: v.savedBy, title: v.title, written: written(v.content) })),
        page: { page: index, pageSize: size, totalElements: all.length, totalPages: Math.ceil(all.length / size) },
        nextCursor: (index + 1) * size < all.length ? `cursor-${index + 1}` : null,
      })
    }
    if (single[3] && method === 'GET') {
      const version = found.versions.find((v) => v.version === Number(single[3]))
      return version ? respond(200, { ...version, written: written(version.content) }) : problem(404)
    }
    if (!kind && method === 'PUT') {
      if (ifMatch(init) !== found.version) return problem(412, 'stale-version', { currentVersion: found.version })
      const body = JSON.parse(String(init?.body))
      if (!String(body.title).trim()) return problem(422, 'validation-failed', { invalidFields: ['title'] })
      if (body.alias && chapters.some((c) => c.alias === body.alias && c.id !== found.id)) return problem(409, 'conflict', { invalidFields: ['alias'] })
      if (body.title !== found.title || body.alias !== found.alias || body.content !== found.content) {
        found.title = body.title
        found.alias = body.alias
        found.content = body.content
        found.version++
        found.versions.push({ version: found.version, title: found.title, alias: found.alias, content: found.content, savedAt: '2026-12-02T10:00:00Z', savedBy: AUTHOR })
      }
      return respond(200, full(found), { ETag: `"${found.version}"` })
    }
    if (kind === '/restore' && method === 'POST') {
      if (ifMatch(init) !== found.version) return problem(412, 'stale-version', { currentVersion: found.version })
      const old = found.versions.find((v) => v.version === JSON.parse(String(init?.body)).version)
      if (!old) return problem(404)
      if (old.alias && chapters.some((c) => c.alias === old.alias && c.id !== found.id)) return problem(409, 'conflict', { invalidFields: ['alias'] })
      found.title = old.title
      found.alias = old.alias
      found.content = old.content
      found.version++
      found.versions.push({ ...old, version: found.version, savedAt: '2026-12-03T10:00:00Z' })
      return respond(200, full(found), { ETag: `"${found.version}"` })
    }
    if (kind === '/move' && method === 'POST') {
      if (ifMatch(init) !== state.version) return problem(412, 'stale-version', { currentVersion: state.version })
      const body = JSON.parse(String(init?.body))
      const old = found.parentId
      const target = siblings(body.parentId, found.id)
      target.splice(body.position, 0, found)
      renumber(body.parentId, target)
      if (old !== body.parentId) renumber(old, siblings(old, found.id))
      state.version++
      return respond(200, document(), { ETag: `"${state.version}"` })
    }
    if (!kind && method === 'DELETE') {
      if (ifMatch(init) !== state.version) return problem(412, 'stale-version', { currentVersion: state.version })
      const doomed = new Set<string>([found.id])
      for (let grew = true; grew; ) {
        grew = false
        for (const c of chapters) if (c.parentId && doomed.has(c.parentId) && !doomed.has(c.id)) { doomed.add(c.id); grew = true }
      }
      const parent = found.parentId
      for (let i = chapters.length - 1; i >= 0; i--) if (doomed.has(chapters[i]!.id)) chapters.splice(i, 1)
      renumber(parent, siblings(parent))
      state.version++
      return respond(200, document(), { ETag: `"${state.version}"` })
    }
    return problem(404)
  }) as typeof fetch

  return {
    fetch: fetchFn,
    chapters,
    state,
    reject(status, fields = []) {
      state.failNext = status
      state.failFields = fields
    },
  }
}
