import ui from '@nuxt/ui/vue-plugin'
import type { Editor } from '@tiptap/core'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'
import { createMemoryHistory, createRouter, RouterView } from 'vue-router'
import { detailsState } from '../../../shared/state/entityDetails'
import { session } from '../../../shared/state/session'
import { crmChapters, DOC_COLLECTION, DOC_ENTITY, documentationApi, ME_DOC_READER, ME_DOC_WRITER, type DocumentationApiOptions } from '../../../test/documentation'
import { DELTA_ID, SOLUTION_ID, solutionDocumentationApi } from '../../../test/solutionDocumentation'
import EntityDocumentationPage from './EntityDocumentationPage.vue'

// spec repository/documentation-rendering "Entity mentions", repository/entity-details "Entity names by ID" and
// solution/solution-documentation "Mentions in solution documents" (design D2 to D4 of us-073-entity-mentions; US-073 AC1 to AC6)
const mounted: VueWrapper[] = []
const mention = (name: string, target = 'entity:7') => `[[${name}#${target}]]`
const OTHER_DELTA = '1b9f1a52-6d2e-4c1e-9a53-5b6f3c2d7e81'

interface NameAnswer {
  entities?: { id: number; name: string }[]
  deltas?: { deltaId: string; name: string; entityId: number | null }[]
  status?: number
}

/** The mention endpoints on top of a fake backend: what a request asked for is recorded. */
function withMentionApi(base: typeof fetch, answers: { names?: (body: Record<string, unknown>) => NameAnswer; targets?: (query: string) => unknown[]; search?: (query: string) => unknown[] } = {}) {
  const resolved: Record<string, unknown>[] = []
  const searches: string[] = []
  const respond = (status: number, body: unknown) =>
    new Response(JSON.stringify(body), { status, headers: { 'Content-Type': status >= 400 ? 'application/problem+json' : 'application/json' } })
  const fetchFn = (async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    if (url.pathname === '/api/v1/views/entities/names') {
      const body = JSON.parse(String(init?.body)) as Record<string, unknown>
      resolved.push(body)
      const answer = answers.names?.(body) ?? {}
      return respond(answer.status ?? 200, { entities: answer.entities ?? [], deltas: answer.deltas ?? [] })
    }
    if (url.pathname.endsWith('/mention-targets')) {
      searches.push(`${url.pathname}${url.search}`)
      const items = answers.targets?.(url.searchParams.get('q') ?? '') ?? []
      return respond(200, { items, page: { page: 0, pageSize: 10, totalElements: items.length, totalPages: 1 } })
    }
    if (url.pathname === '/api/v1/views/entities') {
      searches.push(`${url.pathname}${url.search}`)
      const items = answers.search?.(url.searchParams.get('q') ?? '') ?? []
      return respond(200, { items, page: { page: 0, pageSize: 10, totalElements: items.length, totalPages: 1 } })
    }
    return base(input, init)
  }) as typeof fetch
  return { fetch: fetchFn, resolved, searches }
}

async function mountPage(api: { fetch: typeof fetch }, target: string) {
  const placeholder = { template: '<div />' }
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/catalogs', component: placeholder },
      { path: '/entities/:id/documentation/:collectionId', component: EntityDocumentationPage, props: (route) => ({ id: route.params.id, collectionId: route.params.collectionId, fetchFn: api.fetch }) },
      {
        path: '/solutions/:solutionId/entities/:id/documentation/:collectionId',
        component: EntityDocumentationPage,
        props: (route) => ({ solutionId: route.params.solutionId, id: route.params.id, collectionId: route.params.collectionId, fetchFn: api.fetch }),
      },
    ],
  })
  await router.push(target)
  const wrapper = mount(defineComponent({ render: () => h(RouterView) }), { global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  return { wrapper, router }
}

const REPOSITORY = `/entities/${DOC_ENTITY}/documentation/${DOC_COLLECTION}`
const SOLUTION = `/solutions/${SOLUTION_ID}/entities/${DOC_ENTITY}/documentation/${DOC_COLLECTION}`

function withText(text: string) {
  const chapters = crmChapters()
  chapters[0]!.content = text
  chapters[0]!.versions[0]!.content = text
  return chapters
}

const testId = (id: string) => document.querySelector<HTMLElement>(`[data-testid="${id}"]`)
const mentions = () => [...document.querySelectorAll<HTMLElement>('[data-testid="markdown-view"] [data-testid="entity-mention"]')]
const click = async (id: string) => {
  testId(id)!.click()
  await flushPromises()
}

async function repositoryPage(text: string, answers: Parameters<typeof withMentionApi>[1], options: DocumentationApiOptions = {}) {
  const api = withMentionApi(documentationApi({ me: ME_DOC_READER, chapters: withText(text), ...options }).fetch, answers)
  return { api, ...(await mountPage(api, REPOSITORY)) }
}

async function solutionPage(text: string, answers: Parameters<typeof withMentionApi>[1], options: Parameters<typeof solutionDocumentationApi>[0] = {}) {
  const api = withMentionApi(solutionDocumentationApi({ chapters: withText(text), me: ME_DOC_READER, ...options }).fetch, answers)
  return { api, ...(await mountPage(api, SOLUTION)) }
}

beforeEach(() => {
  session.me = undefined
  session.loaded = false
  detailsState.stack = []
})

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
  vi.useRealTimers()
})

describe('entity mentions on SCR-069', () => {
  it('shows the current name of the entity and resolves the IDs of the chapter in one request without a solution', async () => {
    const { api } = await repositoryPage(`See ${mention('CRM-System')} and ${mention('CRM-System')} and ${mention('ERP', 'entity:9')}.`, {
      names: () => ({ entities: [{ id: 7, name: 'Salesforce CRM' }, { id: 9, name: 'ERP-Core' }] }),
    })
    expect(mentions().map((button) => button.textContent)).toEqual(['Salesforce CRM', 'Salesforce CRM', 'ERP-Core'])
    expect(api.resolved).toEqual([{ ids: [7, 9], deltaIds: [] }])
    expect(document.body.textContent).not.toContain('CRM-System')
  })

  it('opens the details of the entity over the page with the badge as opener', async () => {
    await repositoryPage(mention('CRM-System'), { names: () => ({ entities: [{ id: 7, name: 'Salesforce CRM' }] }) })
    mentions()[0]!.click()
    await flushPromises()
    expect(detailsState.stack).toEqual([{ entityId: 7, name: 'Salesforce CRM' }])
    expect(detailsState.opener).toBe(mentions()[0])
  })

  it.each([
    ['a deleted or unknown entity', {}],
  ])('shows "[deleted]" in red without a button for %s', async (_label, answer: NameAnswer) => {
    await repositoryPage(mention('Gone'), { names: () => answer })
    const deleted = testId('entity-mention-deleted')!
    expect(deleted.textContent).toBe('[deleted]')
    expect(deleted.classList.contains('text-error')).toBe(true)
    expect(document.querySelector('[data-testid="markdown-view"] button')).toBeNull()
    expect(document.body.textContent).not.toContain('Gone')
  })

  it('keeps the chapter readable and shows the stored name without an action when the resolution fails', async () => {
    await repositoryPage(`Text before ${mention('CRM-System')} text after`, { names: () => ({ status: 500 }) })
    expect(testId('entity-mention-pending')!.textContent).toBe('CRM-System')
    expect(testId('entity-mention-pending')!.classList.contains('text-muted')).toBe(true)
    expect(document.querySelector('[data-testid="markdown-view"] button')).toBeNull()
    expect(testId('markdown-view')!.textContent).toContain('Text before')
    expect(testId('markdown-view')!.textContent).toContain('text after')
  })

  it('never puts markup of the name of the source into the page', async () => {
    await repositoryPage(mention('<script>x</script>'), { names: () => ({ entities: [{ id: 7, name: 'CRM-System' }] }) })
    expect(mentions()[0]!.textContent).toBe('CRM-System')
    expect(document.querySelector('[data-testid="markdown-view"] script')).toBeNull()
    expect(document.body.innerHTML).not.toContain('<script>x')
  })

  it('renders a mention in the text of a version', async () => {
    await repositoryPage(mention('CRM-System'), { names: () => ({ entities: [{ id: 7, name: 'Salesforce CRM' }] }) })
    await click('chapter-versions')
    await click('version-1')
    const badge = testId('version-shown')!.querySelector<HTMLElement>('[data-testid="entity-mention"]')!
    expect(badge.textContent).toBe('Salesforce CRM')
    badge.click()
    await flushPromises()
    expect(detailsState.stack[0]).toMatchObject({ entityId: 7 })
  })
})

describe('entity mentions in a solution document', () => {
  const planned = { names: (body: Record<string, unknown>) => ({ entities: [{ id: 7, name: body.solutionId ? 'CRM Cloud' : 'CRM-System' }] }) }

  it('resolves in the state of the solution and opens the details there', async () => {
    const { api } = await solutionPage(mention('CRM-System'), planned)
    expect(api.resolved).toEqual([{ ids: [7], deltaIds: [], solutionId: SOLUTION_ID }])
    expect(mentions()[0]!.textContent).toBe('CRM Cloud')
    mentions()[0]!.click()
    await flushPromises()
    expect(detailsState.stack).toEqual([{ entityId: 7, name: 'CRM Cloud', solution: { id: SOLUTION_ID, name: 'CRM Renewal' } }])
  })

  it('opens a proposed entity by its delta and shows "[deleted]" for a removed one', async () => {
    await solutionPage(`${mention('Portal', `delta:${DELTA_ID}`)} ${mention('Removed', `delta:${OTHER_DELTA}`)}`, {
      names: () => ({ deltas: [{ deltaId: DELTA_ID, name: 'Customer Portal', entityId: null }] }),
    })
    expect(mentions().map((button) => button.textContent)).toEqual(['Customer Portal'])
    expect(testId('entity-mention-deleted')!.textContent).toBe('[deleted]')
    mentions()[0]!.click()
    await flushPromises()
    expect(detailsState.stack[0]).toMatchObject({ deltaId: DELTA_ID, solution: { id: SOLUTION_ID } })
  })

  it('shows the repository names with "Show repository state" and the solution names again after it', async () => {
    const { api } = await solutionPage(mention('CRM-System'), planned)
    expect(mentions()[0]!.textContent).toBe('CRM Cloud')
    await click('documentation-show-repository')
    expect(mentions()[0]!.textContent).toBe('CRM-System')
    expect(api.resolved.at(-1)).toEqual({ ids: [7], deltaIds: [] })
    mentions()[0]!.click()
    await flushPromises()
    expect(detailsState.stack[0]).toEqual({ entityId: 7, name: 'CRM-System' })
    await click('documentation-show-repository')
    expect(mentions()[0]!.textContent).toBe('CRM Cloud')
  })
})

describe('the [[ search on SCR-069', () => {
  async function typeIn(text: string) {
    const element = document.querySelector('.ProseMirror') as HTMLElement & { editor: Editor }
    element.editor.commands.focus('end')
    element.editor.commands.insertContent(text)
    await flushPromises()
    await vi.advanceTimersByTimeAsync(150)
    await flushPromises()
  }
  const entityItem = { id: 7, name: 'CRM-System', metatype: { id: 'm1', name: 'Application', abbreviation: 'APP' }, childCount: 0, parentEntityId: null }

  it('searches the active entities of the repository with at most 10 results', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] })
    const api = withMentionApi(documentationApi({ me: ME_DOC_WRITER, chapters: withText('') }).fetch, { search: () => [entityItem] })
    await mountPage(api, REPOSITORY)
    await typeIn('[[CRM')
    expect(api.searches).toEqual(['/api/v1/views/entities?pageSize=10&q=CRM'])
    expect(document.querySelectorAll('[data-testid="mention-suggestion"]')).toHaveLength(1)
  })

  it('searches the solution targets in the state of the solution and inserts a proposed entity by its delta', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] })
    const api = withMentionApi(solutionDocumentationApi({ chapters: withText('') }).fetch, {
      targets: () => [{ entityId: null, deltaId: DELTA_ID, name: 'Customer Portal', metatype: { id: 'm2', name: 'Logical Application', abbreviation: 'LA' } }],
    })
    await mountPage(api, SOLUTION)
    await typeIn('[[Cust')
    expect(api.searches).toEqual([`/api/v1/solutions/${SOLUTION_ID}/mention-targets?q=Cust&pageSize=10`])
    expect(document.querySelector('[data-testid="mention-suggestion"]')!.textContent).toContain('Customer Portal')
    document.querySelector('.ProseMirror')!.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true, cancelable: true }))
    await flushPromises()
    const element = document.querySelector('.ProseMirror') as HTMLElement & { editor: Editor }
    expect(element.editor.getMarkdown().trim()).toBe(`[[Customer Portal#delta:${DELTA_ID}]]`)
  })
})
