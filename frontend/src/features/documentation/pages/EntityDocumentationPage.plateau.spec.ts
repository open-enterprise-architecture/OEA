import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { defineComponent, h } from 'vue'
import { createMemoryHistory, createRouter, RouterView } from 'vue-router'
import { session } from '../../../shared/state/session'
import { DOC_COLLECTION, DOC_ENTITY } from '../../../test/documentation'
import {
  ME_SOLUTION_DOC_READER,
  OTHER_PREDECESSOR_DOCUMENT,
  OTHER_SOLUTION,
  PREDECESSOR_DOCUMENT,
  SOLUTION_DOCUMENT,
  SOLUTION_ID,
  solutionDocumentationApi,
  source,
  type SolutionDocumentationApiOptions,
} from '../../../test/solutionDocumentation'
import EntityDocumentationPage from './EntityDocumentationPage.vue'
import { fakeTab } from '../../../test/tabTitle'

// spec solution/solution-documentation "Choosing the predecessor version", "Predecessor notice", "Proposed entities of a
// predecessor", "Read-only cases" and "Reassigning an orphaned document" (design D7 of us-071-plateau-documentation; US-159)
const mounted: VueWrapper[] = []

async function mountPage(options: SolutionDocumentationApiOptions = {}, target = `/solutions/${SOLUTION_ID}/entities/${DOC_ENTITY}/documentation/${DOC_COLLECTION}`) {
  const api = solutionDocumentationApi(options)
  const placeholder = { template: '<div />' }
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/catalogs', component: placeholder },
      { path: `/solutions/${SOLUTION_ID}`, component: placeholder },
      {
        path: '/solutions/:solutionId/entities/:id/documentation/:collectionId',
        component: EntityDocumentationPage,
        props: (route) => ({ solutionId: route.params.solutionId, id: route.params.id, collectionId: route.params.collectionId, fetchFn: api.fetch }),
      },
      {
        path: '/solutions/:solutionId/documents/:documentId',
        component: EntityDocumentationPage,
        props: (route) => ({ solutionId: route.params.solutionId, documentId: route.params.documentId, fetchFn: api.fetch }),
      },
    ],
  })
  await router.push(target)
  const wrapper = mount(defineComponent({ render: () => h(RouterView) }), { global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  return { wrapper, api, router }
}

const orphanTarget = `/solutions/${SOLUTION_ID}/documents/${SOLUTION_DOCUMENT}`
const testId = (id: string) => document.querySelector<HTMLElement>(`[data-testid="${id}"]`)
const click = async (id: string) => {
  testId(id)!.click()
  await flushPromises()
}

async function type(id: string, value: string) {
  const element = testId(id) as HTMLInputElement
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

describe('"Edit in this solution" with the sources of a predecessor plateau', () => {
  const second = source({ solution: { solutionId: '5a000000-0000-4000-8000-000000000003', name: 'ERP Extension' }, documentId: OTHER_PREDECESSOR_DOCUMENT, changedChapters: 1 })

  it('requires the choice with two candidates, lists them and sends the chosen one', async () => {
    const { api } = await mountPage({ started: false, sources: [source(), second] })
    await click('documentation-edit-in-solution')
    const dialog = testId('start-solution-sources')!
    expect(dialog.textContent).toContain('CRM Replacement')
    expect(dialog.textContent).toContain('ERP Extension')
    expect(dialog.textContent).toContain('2 chapters changed')
    expect(dialog.textContent).toContain('1 chapter changed')
    // without a choice nothing is sent
    expect((testId('start-solution-confirm') as HTMLButtonElement).disabled).toBe(true)
    await click('start-solution-confirm')
    expect(api.starts).toHaveLength(0)
    ;(testId(`start-source-${OTHER_PREDECESSOR_DOCUMENT}`)!.querySelector('input') as HTMLInputElement).click()
    await flushPromises()
    expect((testId('start-solution-confirm') as HTMLButtonElement).disabled).toBe(false)
    await click('start-solution-confirm')
    expect(api.starts).toEqual([expect.objectContaining({ entityId: DOC_ENTITY, sourceDocumentId: OTHER_PREDECESSOR_DOCUMENT })])
    expect(testId('chapter-save')).not.toBeNull()
  })

  it('confirms one candidate with its name and copies it without a choice', async () => {
    const { api } = await mountPage({ started: false, sources: [source()] })
    await click('documentation-edit-in-solution')
    expect(testId('start-solution-source')!.textContent).toContain('CRM Replacement')
    expect(testId('start-solution-sources')).toBeNull()
    expect(testId('start-solution-confirm')!.textContent).toContain('Copy from CRM Replacement')
    await click('start-solution-confirm')
    expect(api.starts).toEqual([expect.objectContaining({ sourceDocumentId: PREDECESSOR_DOCUMENT })])
  })

  it('copies the repository document without a candidate and sends no source', async () => {
    const { api } = await mountPage({ started: false, sources: [] })
    await click('documentation-edit-in-solution')
    expect(testId('start-solution-source')).toBeNull()
    expect(testId('start-solution-sources')).toBeNull()
    await click('start-solution-confirm')
    expect(api.starts).toHaveLength(1)
    expect(api.starts[0]).not.toHaveProperty('sourceDocumentId')
  })

  it('offers the proposed entity of a predecessor like an entity', async () => {
    const { api } = await mountPage({ started: false, proposed: true, sources: [source()] }, `/solutions/${SOLUTION_ID}/entities/${DOC_ENTITY}/documentation/${DOC_COLLECTION}`)
    expect(testId('documentation-none')).not.toBeNull()
    await click('documentation-edit-in-solution')
    expect(testId('start-solution-source')!.textContent).toContain('CRM Replacement')
    await click('start-solution-confirm')
    expect(api.starts).toHaveLength(1)
  })
})

describe('the predecessor notice', () => {
  it('names the source solution and the changed chapters, and never blocks a write', async () => {
    await mountPage({ sourceChanges: { solution: { solutionId: OTHER_SOLUTION, name: 'CRM Replacement' }, chapters: ['Risks', 'Quality Goals'] } })
    expect(testId('documentation-source-changes')!.textContent).toContain('Changed in CRM Replacement since the copy')
    expect(testId('documentation-source-chapters')!.textContent).toBe('Risks, Quality Goals')
    expect(testId('chapter-save')).not.toBeNull()
  })

  it('shows no notice without a change', async () => {
    await mountPage({ sourceChanges: null })
    expect(testId('documentation-source-changes')).toBeNull()
  })
})

describe('an orphaned document', () => {
  it('shows the stored name, "No longer in the baseline", "Assign to another entity" and "Discard changes" and no edit action', async () => {
    await mountPage({ orphaned: true }, orphanTarget)
    expect(testId('documentation-orphaned')!.textContent).toContain('No longer in the baseline')
    expect(testId('documentation-orphaned')!.textContent).toContain('Salesforce')
    expect(testId('documentation-title')!.textContent).toContain('Salesforce')
    expect(testId('documentation-readonly')!.textContent).toContain('no longer in the baseline')
    expect(testId('documentation-assign')).not.toBeNull()
    expect(testId('documentation-discard')).not.toBeNull()
    for (const action of ['chapter-save', 'tree-new-chapter', 'tree-rename', 'tree-delete', 'documentation-edit-in-solution', 'documentation-show-repository']) {
      expect(testId(action), action).toBeNull()
    }
  })

  it('discards the orphaned document and leaves for the solution', async () => {
    const { api, router } = await mountPage({ orphaned: true }, orphanTarget)
    await click('documentation-discard')
    await click('discard-solution-confirm')
    expect(api.discards).toHaveLength(1)
    expect(router.currentRoute.value.path).toBe(`/solutions/${SOLUTION_ID}`)
  })

  it('offers "Assign to another entity" and "Discard changes" only with solution:write', async () => {
    await mountPage({ orphaned: true, me: ME_SOLUTION_DOC_READER }, orphanTarget)
    expect(testId('documentation-orphaned')).not.toBeNull()
    expect(testId('documentation-assign')).toBeNull()
    expect(testId('documentation-discard')).toBeNull()
  })

  describe('the dialog "Assign to another entity"', () => {
    async function openDialog(options: SolutionDocumentationApiOptions = {}) {
      const result = await mountPage({ orphaned: true, ...options }, orphanTarget)
      await click('documentation-assign')
      return result
    }

    it('searches and offers only the entries the collection is offered for', async () => {
      await openDialog({ unassignable: [8] })
      await type('assign-search', '')
      await click('assign-search-button')
      const candidates = testId('assign-candidates')!
      expect(candidates.textContent).toContain('ERP-Core')
      expect(candidates.textContent).toContain('Salesforce')
      expect(candidates.textContent).not.toContain('Legacy CRM')
    })

    it('says that no entry can take the document', async () => {
      await openDialog({ unassignable: [7, 8] })
      await type('assign-search', 'Legacy')
      await click('assign-search-button')
      expect(testId('assign-empty')).not.toBeNull()
      expect(testId('assign-candidates')).toBeNull()
    })

    it('sends the document version and leaves for the page of the new subject', async () => {
      const { api, router } = await openDialog()
      await type('assign-search', 'ERP')
      await click('assign-search-button')
      await click('assign-choose-e7')
      expect(api.reassigns).toEqual([{ entityId: 7 }])
      expect(router.currentRoute.value.path).toBe(`/solutions/${SOLUTION_ID}/entities/7/documentation/${DOC_COLLECTION}`)
    })

    it.each([
      [409, 'collectionId', 'already'],
      [409, 'orphaned', 'subject in the baseline'],
      [422, 'entityId', 'cannot be used'],
      [404, '', 'not found'],
      [412, '', 'changed meanwhile'],
    ] as const)('shows the rejection %s %s without closing', async (status, field, text) => {
      const { api } = await openDialog({ reassignStatus: status, reassignField: field || undefined })
      await type('assign-search', 'ERP')
      await click('assign-search-button')
      await click('assign-choose-e7')
      expect(api.reassigns).toHaveLength(1)
      expect(testId('assign-message')!.textContent).toContain(text)
      expect(testId('assign-dialog')).not.toBeNull()
    })
  })
})

// design D3 of us-173-work-area-tabs, route `solution-document`: the document by its ID names its tab "<collection>: <entity>" with the name of
// the subject it had, also while it is no longer in the baseline, and the name of the new subject after the assignment
describe('the tab of a document by its ID (route solution-document)', () => {
  it('names its tab "<collection>: <entity>" also when the document is no longer in the baseline, and after the assignment', async () => {
    const tab = fakeTab()
    try {
      await mountPage({ orphaned: true }, orphanTarget)
      expect(tab.title).toBe('Arc42 Architecture: Salesforce')
      await click('documentation-assign')
      await type('assign-search', 'ERP')
      await click('assign-search-button')
      await click('assign-choose-e7')
      expect(tab.title).toMatch(/^Arc42 Architecture: (?!Salesforce).+/)
    } finally {
      tab.restore()
    }
  })
})
