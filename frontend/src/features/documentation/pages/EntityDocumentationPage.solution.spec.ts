import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { defineComponent, h } from 'vue'
import { createMemoryHistory, createRouter, RouterView } from 'vue-router'
import { session } from '../../../shared/state/session'
import { chapterId, DOC_COLLECTION, DOC_ENTITY, documentationApi, ME_DOC_READER, ME_DOC_WRITER } from '../../../test/documentation'
import {
  DELTA_ID,
  ME_SOLUTION_DOC_READER,
  OTHER_SOLUTION,
  SOLUTION_DOCUMENT,
  SOLUTION_ID,
  solutionDocumentationApi,
  type SolutionDocumentationApiOptions,
} from '../../../test/solutionDocumentation'
import EntityDocumentationPage from './EntityDocumentationPage.vue'
import { fakeTab } from '../../../test/tabTitle'

// spec solution/solution-documentation "Reading solution documentation", "Read-only solution documentation", "Revision
// notice in the repository", "Warnings between solutions" and "Documentation page in the state of a solution" (design D8 of
// us-071-solution-documentation; US-158)
const mounted: VueWrapper[] = []

async function mountSolutionPage(options: SolutionDocumentationApiOptions = {}, target = `/solutions/${SOLUTION_ID}/entities/${DOC_ENTITY}/documentation/${DOC_COLLECTION}`) {
  const api = solutionDocumentationApi(options)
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
      {
        path: '/solutions/:solutionId/deltas/:deltaId/documentation/:collectionId',
        component: EntityDocumentationPage,
        props: (route) => ({ solutionId: route.params.solutionId, deltaId: route.params.deltaId, collectionId: route.params.collectionId, fetchFn: api.fetch }),
      },
    ],
  })
  await router.push(target)
  const wrapper = mount(defineComponent({ render: () => h(RouterView) }), { global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  return { wrapper, api, router }
}

const testId = (id: string) => document.querySelector<HTMLElement>(`[data-testid="${id}"]`)
const input = (id: string) => testId(id) as HTMLInputElement | null
const titles = () => [...document.querySelectorAll('[data-testid="tree-title"]')].map((element) => element.textContent)
const click = async (id: string) => {
  testId(id)!.click()
  await flushPromises()
}

async function type(id: string, value: string) {
  const element = input(id)!
  element.value = value
  element.dispatchEvent(new Event('input', { bubbles: true }))
  await flushPromises()
}

beforeEach(() => {
  session.me = undefined
  session.loaded = false
})

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
})

describe('EntityDocumentationPage in the state of a solution', () => {
  it('marks the page "Solution: <name>" and edits the solution document, leaving the repository document unchanged', async () => {
    const { api } = await mountSolutionPage()
    expect(testId('documentation-solution')!.textContent).toContain('Solution: CRM Renewal')
    expect(titles()[0]).toBe('Introduction and Goals')
    await type('chapter-title', 'Goals of the solution')
    await click('chapter-save')
    expect(api.solution.chapters[0]!.title).toBe('Goals of the solution')
    expect(api.repository.chapters[0]!.title).toBe('Introduction and Goals')
    expect(api.repository.chapters[0]!.version).toBe(1)
  })

  it('marks the changed chapters in the tree and counts them', async () => {
    const { api } = await mountSolutionPage()
    expect(document.querySelectorAll('[data-testid^="chapter-changed-"]')).toHaveLength(0)
    expect(testId('documentation-changed')).toBeNull()
    await type('chapter-title', 'Changed title')
    await click('chapter-save')
    expect(testId(`chapter-changed-${chapterId(1)}`)).not.toBeNull()
    expect(testId('documentation-changed')!.textContent).toContain('1 chapters changed')
    expect(api.solution.chapters[0]!.version).toBe(2)
  })

  it('sends every write to the solution operations by route', async () => {
    const recorded: { path: string; init?: RequestInit }[] = []
    await mountSolutionPage({ recorded })
    const paths = recorded.map((request) => request.path)
    expect(paths.some((path) => path.startsWith(`/api/v1/solutions/${SOLUTION_ID}/entity-documentation?entityId=${DOC_ENTITY}`))).toBe(true)
    expect(paths.some((path) => path.startsWith(`/api/v1/solutions/${SOLUTION_ID}/documents/${SOLUTION_DOCUMENT}`))).toBe(true)
    // the repository document is not read while the solution document is shown
    expect(paths.some((path) => path.startsWith(`/api/v1/entities/${DOC_ENTITY}/documentation/${DOC_COLLECTION}`))).toBe(false)
    await type('chapter-title', 'Another')
    await click('chapter-save')
    const writes = recorded.filter((request) => request.init?.method === 'PUT').map((request) => request.path)
    expect(writes).toEqual([expect.stringMatching(new RegExp(`^/api/v1/solutions/${SOLUTION_ID}/documents/${SOLUTION_DOCUMENT}/chapters/`))])
  })

  describe('without a solution document', () => {
    it('shows the repository document read-only with "Edit in this solution" for solution:write', async () => {
      await mountSolutionPage({ started: false })
      expect(testId('documentation-repository-notice')).not.toBeNull()
      expect(testId('chapter-save')).toBeNull()
      expect(testId('tree-new-chapter')).toBeNull()
      expect(testId('documentation-edit-in-solution')).not.toBeNull()
    })

    it('shows no "Edit in this solution" to a reader', async () => {
      await mountSolutionPage({ started: false, me: ME_SOLUTION_DOC_READER })
      expect(testId('documentation-edit-in-solution')).toBeNull()
      expect(titles()).toHaveLength(5)
    })

    it('asks first, then starts the solution document and edits it', async () => {
      const { api } = await mountSolutionPage({ started: false })
      await click('documentation-edit-in-solution')
      expect(testId('start-solution-dialog')).not.toBeNull()
      expect(api.starts).toHaveLength(0)
      await click('start-solution-confirm')
      expect(api.starts).toEqual([expect.objectContaining({ entityId: DOC_ENTITY, collectionId: DOC_COLLECTION })])
      expect(testId('documentation-solution')!.textContent).toContain('CRM Renewal')
      expect(testId('chapter-save')).not.toBeNull()
      expect(testId('documentation-repository-notice')).toBeNull()
    })

    it('offers no "Edit in this solution" for an entity the solution retires and names the reason', async () => {
      await mountSolutionPage({ started: false, subjectReason: 'retiring' })
      expect(testId('documentation-edit-in-solution')).toBeNull()
      expect(testId('documentation-repository-notice')!.textContent).toContain('retires this entity')
      expect(testId('chapter-save')).toBeNull()
    })

    it('starts the document of a proposed entity from its delta', async () => {
      const { api } = await mountSolutionPage({ started: false, proposed: true }, `/solutions/${SOLUTION_ID}/deltas/${DELTA_ID}/documentation/${DOC_COLLECTION}`)
      expect(testId('documentation-none')).not.toBeNull()
      await click('documentation-edit-in-solution')
      await click('start-solution-confirm')
      expect(api.starts).toEqual([expect.objectContaining({ deltaId: DELTA_ID, collectionId: DOC_COLLECTION })])
      expect(testId('chapter-save')).not.toBeNull()
    })
  })

  describe.each([
    ['retiring', 'Read-only: the solution retires this entity'],
    ['solution-completed', 'Read-only: the solution is completed'],
    ['not-in-baseline', 'Read-only: the subject is no longer in the baseline'],
  ] as const)('with the reason %s', (reason, text) => {
    it('disables every action and names the reason', async () => {
      await mountSolutionPage({ subjectReason: reason })
      expect(testId('documentation-readonly')!.textContent).toContain(text)
      for (const action of ['chapter-save', 'tree-new-chapter', 'tree-new-subchapter', 'tree-rename', 'tree-delete', 'documentation-discard']) {
        expect(testId(action), action).toBeNull()
      }
      expect(titles()).toHaveLength(5)
    })
  })

  it('shows the warnings naming the other active solutions', async () => {
    await mountSolutionPage({ warnings: [{ solutionId: OTHER_SOLUTION, name: 'Cloud Move' }] })
    expect(testId('documentation-warnings')!.textContent).toContain('"Cloud Move" revises this documentation too.')
  })

  it('shows the repository state read-only and goes back to the solution state', async () => {
    const { api } = await mountSolutionPage()
    await type('chapter-title', 'Solution title')
    await click('chapter-save')
    await click('documentation-show-repository')
    expect(titles()[0]).toBe('Introduction and Goals')
    expect(testId('chapter-save')).toBeNull()
    expect(testId('documentation-show-repository')!.textContent).toContain('Show solution state')
    await click('documentation-show-repository')
    expect(titles()[0]).toBe('Solution title')
    expect(testId('chapter-save')).not.toBeNull()
    expect(api.repository.chapters[0]!.title).toBe('Introduction and Goals')
  })

  it('discards the changes after a confirmation and shows the repository document again', async () => {
    const { api } = await mountSolutionPage()
    await click('documentation-discard')
    expect(testId('discard-solution-dialog')).not.toBeNull()
    expect(api.discards).toHaveLength(0)
    await click('discard-solution-confirm')
    expect(api.discards).toHaveLength(1)
    expect(api.state.started).toBe(false)
    expect(testId('documentation-repository-notice')).not.toBeNull()
    expect(testId('documentation-edit-in-solution')).not.toBeNull()
  })

  it('does not discard when the confirmation is cancelled', async () => {
    const { api } = await mountSolutionPage()
    await click('documentation-discard')
    ;(document.querySelector('[data-testid="discard-solution-dialog"] button') as HTMLElement).click()
    await flushPromises()
    expect(api.discards).toHaveLength(0)
    expect(api.state.started).toBe(true)
  })

  it('offers no write to a reader of the solution', async () => {
    await mountSolutionPage({ me: ME_SOLUTION_DOC_READER })
    expect(testId('chapter-save')).toBeNull()
    expect(testId('documentation-discard')).toBeNull()
    expect(testId('documentation-reader')).not.toBeNull()
  })

  it('asks for a reload on a stale chapter version, as in the repository', async () => {
    const { api } = await mountSolutionPage()
    await type('chapter-title', 'Stale')
    api.solution.reject(412)
    await click('chapter-save')
    expect(testId('stale-dialog')).not.toBeNull()
    await click('stale-reload')
    expect(testId('stale-dialog')).toBeNull()
  })

  it.each([
    ['an empty title', '', true],
    ['a title of 1 character', 'a', false],
    ['a title of 200 characters', 'a'.repeat(200), false],
  ])('keeps the limits of the title: %s, disabled=%s', async (_name, title, disabled) => {
    await mountSolutionPage()
    await type('chapter-title', title)
    expect(testId('chapter-save')!.hasAttribute('disabled')).toBe(disabled)
    expect(input('chapter-title')!.getAttribute('maxlength')).toBe('200')
  })

  it('keeps the limit of the alias', async () => {
    await mountSolutionPage()
    expect(input('chapter-alias')!.getAttribute('maxlength')).toBe('60')
    await type('chapter-alias', 'Not Valid')
    expect(testId('chapter-save')!.hasAttribute('disabled')).toBe(true)
    await type('chapter-alias', 'valid-alias')
    expect(testId('chapter-save')!.hasAttribute('disabled')).toBe(false)
  })
})

describe('EntityDocumentationPage in the repository', () => {
  it('names the solution revising the document with a link, one per solution', async () => {
    const api = documentationApi({
      revisedIn: [
        { solutionId: SOLUTION_ID, name: 'CRM Renewal' },
        { solutionId: OTHER_SOLUTION, name: 'Cloud Move' },
      ],
    })
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        { path: '/entities/:id/documentation/:collectionId', component: EntityDocumentationPage, props: (route) => ({ id: route.params.id, collectionId: route.params.collectionId, fetchFn: api.fetch }) },
        { path: '/solutions/:solutionId/entities/:id/documentation/:collectionId', component: { template: '<div />' } },
      ],
    })
    await router.push(`/entities/${DOC_ENTITY}/documentation/${DOC_COLLECTION}`)
    mounted.push(mount(defineComponent({ render: () => h(RouterView) }), { global: { plugins: [ui, router] }, attachTo: document.body }))
    await flushPromises()
    const notice = testId('documentation-revised')!
    expect(notice.textContent).toContain('Being revised in solution')
    const links = [...document.querySelectorAll<HTMLAnchorElement>('[data-testid="documentation-revised-link"]')]
    expect(links.map((link) => link.textContent?.trim())).toEqual(['CRM Renewal', 'Cloud Move'])
    expect(links[0]!.getAttribute('href')).toBe(`/solutions/${SOLUTION_ID}/entities/${DOC_ENTITY}/documentation/${DOC_COLLECTION}`)
  })

  it.each([
    ['a writer', ME_DOC_WRITER],
    ['a reader', ME_DOC_READER],
  ])('shows no notice without a revising solution for %s', async (_name, me) => {
    const api = documentationApi({ me })
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [{ path: '/entities/:id/documentation/:collectionId', component: EntityDocumentationPage, props: (route) => ({ id: route.params.id, collectionId: route.params.collectionId, fetchFn: api.fetch }) }],
    })
    await router.push(`/entities/${DOC_ENTITY}/documentation/${DOC_COLLECTION}`)
    mounted.push(mount(defineComponent({ render: () => h(RouterView) }), { global: { plugins: [ui, router] }, attachTo: document.body }))
    await flushPromises()
    expect(testId('documentation-revised')).toBeNull()
  })
})

describe('EntityDocumentationPage in the state of a solution names its tab', () => {
  it.each([
    ['an entity of the baseline', undefined, {}],
    ['a proposed entity', `/solutions/${SOLUTION_ID}/deltas/${DELTA_ID}/documentation/${DOC_COLLECTION}`, { started: false, proposed: true }],
  ])('"<collection>: <entity>" for %s', async (_name, target, options) => {
    const tab = fakeTab()
    try {
      await mountSolutionPage(options, target)
      expect(tab.title).toMatch(/^Arc42 Architecture: .+/)
    } finally {
      tab.restore()
    }
  })
})
