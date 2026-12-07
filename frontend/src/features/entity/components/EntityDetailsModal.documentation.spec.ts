import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { defineComponent, h } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import { detailsState, useEntityDetails } from '../../../shared/state/entityDetails'
import { session } from '../../../shared/state/session'
import { crmChapters, DOC_COLLECTION, DOC_ENTITY, documentationApi, ME_DOC_READER, ME_DOC_WRITER, OFFERED_COLLECTION, type DocumentationApiOptions } from '../../../test/documentation'
import { flowDetails, SAP_TO_DWH, SOLUTION_ID, solutionDetails } from '../../../test/entityDetails'
import { DELTA_ID, SOLUTION_ID as SOLUTION_ID_DOC, solutionDocumentationApi, type SolutionDocumentationApiOptions } from '../../../test/solutionDocumentation'
import EntityDetailsModal from './EntityDetailsModal.vue'

// spec repository/entity-details "Documentation tab" (design D8 of us-071-entity-documentation; US-071 AC1 AC4)
const mounted: VueWrapper[] = []

async function openModal(options: DocumentationApiOptions = {}, subject = { entityId: DOC_ENTITY, name: 'CRM' }, solution?: { id: string; name: string }) {
  const api = documentationApi(options)
  const base = api.fetch
  // the details of the connection and of the entity in a solution, which the fake backend of the documentation lacks
  const fetchFn = (async (input: RequestInfo | URL, init?: RequestInit) => {
    const path = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost').pathname
    if (path === `/api/v1/entities/${SAP_TO_DWH}/details`) return Response.json(flowDetails())
    if (path === `/api/v1/solutions/${SOLUTION_ID}/entity-details`) return Response.json(solutionDetails({ id: DOC_ENTITY, name: 'CRM' }))
    return base(input, init)
  }) as typeof fetch
  const router = createRouter({
    history: createMemoryHistory(),
    routes: ['/', '/entities/:id/documentation/:collectionId'].map((path) => ({ path, component: { template: '<div />' } })),
  })
  await router.push('/')
  const wrapper = mount(defineComponent({ setup: () => () => h(EntityDetailsModal, { fetchFn }) }), { global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  useEntityDetails().open(subject, { ...(solution ? { solution } : {}), opener: null })
  await flushPromises()
  return { wrapper, router, api }
}

const tabs = () => [...document.querySelectorAll('[data-testid="details-tabs"] [role="tab"]')].map((tab) => tab.textContent?.trim())
const tab = (name: string) => [...document.querySelectorAll<HTMLElement>('[data-testid="details-tabs"] [role="tab"]')].find((element) => element.textContent?.trim() === name)!
const testId = (id: string) => document.querySelector<HTMLElement>(`[data-testid="${id}"]`)

async function openDocumentationTab() {
  tab('Documentation').dispatchEvent(new MouseEvent('mousedown', { bubbles: true }))
  tab('Documentation').click()
  await flushPromises()
  if (!testId('details-documentation')) {
    tab('Documentation').dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }))
    await flushPromises()
  }
}

beforeEach(() => {
  session.me = ME_DOC_WRITER as never
  session.loaded = true
  detailsState.tab = 'overview'
})

afterEach(() => {
  detailsState.stack = []
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
})

describe('the tab "Documentation" of the details modal', () => {
  it('lists the documents with their progress and the offered collections', async () => {
    await openModal({ offered: [{ collectionId: OFFERED_COLLECTION, name: 'Security Review', templateCount: 8 }] })
    expect(tabs()).toEqual(['Overview', 'Connections', 'Diagrams', 'Lineage', 'Documentation', 'History'])
    await openDocumentationTab()
    const document = testId('details-document')!
    expect(document.textContent).toContain('Arc42 Architecture')
    expect(testId('details-document-progress')!.textContent).toBe('2 / 5 written')
    expect(testId('details-offered')!.textContent).toContain('Security Review')
    expect(testId('details-offered')!.textContent).toContain('8 chapters')
  })

  it('marks a read-only document with its reason', async () => {
    await openModal({ readOnlyReason: 'archived' })
    await openDocumentationTab()
    expect(testId('details-document-readonly')!.textContent).toContain('archived')
  })

  it('opens the page of the document with "Open" and closes the modal', async () => {
    const { router } = await openModal()
    await openDocumentationTab()
    testId('details-document-open')!.click()
    await flushPromises()
    expect(router.currentRoute.value.path).toBe(`/entities/${DOC_ENTITY}/documentation/${DOC_COLLECTION}`)
    expect(detailsState.stack).toHaveLength(0)
  })

  it('starts an offered collection with "Start" and opens the document', async () => {
    const { router, api } = await openModal({ document: false, offered: [{ collectionId: OFFERED_COLLECTION, name: 'Security Review', templateCount: 8 }] })
    await openDocumentationTab()
    expect(testId('details-document')).toBeNull()
    testId('details-offered-start')!.click()
    await flushPromises()
    expect(api.state.document).toBe(true)
    expect(router.currentRoute.value.path).toBe(`/entities/${DOC_ENTITY}/documentation/${OFFERED_COLLECTION}`)
    expect(detailsState.stack).toHaveLength(0)
  })

  it('offers no "Start" without entity:write', async () => {
    session.me = ME_DOC_READER as never
    await openModal({ document: false, offered: [{ collectionId: OFFERED_COLLECTION, name: 'Security Review', templateCount: 8 }] })
    await openDocumentationTab()
    expect(testId('details-offered')!.textContent).toContain('Security Review')
    expect(testId('details-offered-start')).toBeNull()
  })

  it('shows a failed start', async () => {
    const { api } = await openModal({ document: false, offered: [{ collectionId: 'e1000000-0000-4000-8000-0000000000ff', name: 'Other', templateCount: 1 }] })
    await openDocumentationTab()
    testId('details-offered-start')!.click()
    await flushPromises()
    expect(api.state.document).toBe(false)
    expect(testId('details-documentation-failed')).not.toBeNull()
    expect(detailsState.stack).toHaveLength(1)
  })

  it('is hidden without a document and without an offered collection', async () => {
    await openModal({ document: false, offered: [] })
    expect(tabs()).toEqual(['Overview', 'Connections', 'Diagrams', 'Lineage', 'History'])
  })

  it('is hidden for a connection', async () => {
    await openModal({}, { entityId: SAP_TO_DWH, name: 'SAP ERP → DWH' })
    expect(tabs()).not.toContain('Documentation')
  })

  it('is hidden for a deleted entity', async () => {
    const api = documentationApi()
    const fetchFn = (async (input: RequestInfo | URL, init?: RequestInit) => {
      const path = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost').pathname
      if (path === `/api/v1/entities/${DOC_ENTITY}/details`) {
        const deleted = await (await api.fetch(input, init)).json()
        return Response.json({ ...deleted, deleted: true, deletedAt: '2026-12-01T10:00:00Z' })
      }
      return api.fetch(input, init)
    }) as typeof fetch
    const wrapper = mount(defineComponent({ setup: () => () => h(EntityDetailsModal, { fetchFn }) }), { global: { plugins: [ui, createRouter({ history: createMemoryHistory(), routes: [] })] }, attachTo: document.body })
    mounted.push(wrapper)
    useEntityDetails().open({ entityId: DOC_ENTITY, name: 'CRM' }, { opener: null })
    await flushPromises()
    expect(tabs()).not.toContain('Documentation')
  })

  // in the state of a solution (design D8 of us-071-solution-documentation)
  describe('in the state of a solution', () => {
    async function openInSolution(options: SolutionDocumentationApiOptions = {}, subject: { entityId?: number; deltaId?: string; name: string } = { entityId: DOC_ENTITY, name: 'CRM' }) {
      const api = solutionDocumentationApi(options)
      const router = createRouter({
        history: createMemoryHistory(),
        routes: ['/', '/solutions/:solutionId/entities/:id/documentation/:collectionId', '/solutions/:solutionId/deltas/:deltaId/documentation/:collectionId'].map((path) => ({
          path,
          component: { template: '<div />' },
        })),
      })
      await router.push('/')
      const wrapper = mount(defineComponent({ setup: () => () => h(EntityDetailsModal, { fetchFn: api.fetch }) }), { global: { plugins: [ui, router] }, attachTo: document.body })
      mounted.push(wrapper)
      useEntityDetails().open(subject, { solution: { id: SOLUTION_ID_DOC, name: 'CRM Renewal' }, opener: null })
      await flushPromises()
      return { api, router }
    }

    it('lists the documents in the state of the solution without "Start", and "Open" opens the page of the solution', async () => {
      const { router } = await openInSolution({ offered: [{ collectionId: OFFERED_COLLECTION, name: 'Security Review', templateCount: 8 }] })
      expect(tabs()).toContain('Documentation')
      await openDocumentationTab()
      expect(testId('details-document')!.textContent).toContain('Arc42 Architecture')
      expect(testId('details-offered')!.textContent).toContain('Security Review')
      expect(testId('details-offered-start')).toBeNull()
      testId('details-document-open')!.click()
      await flushPromises()
      expect(router.currentRoute.value.path).toBe(`/solutions/${SOLUTION_ID_DOC}/entities/${DOC_ENTITY}/documentation/${DOC_COLLECTION}`)
      expect(detailsState.stack).toHaveLength(0)
    })

    it('shows the repository document read-only before the solution document exists', async () => {
      await openInSolution({ started: false })
      await openDocumentationTab()
      expect(testId('details-document')!.textContent).toContain('Arc42 Architecture')
      expect(testId('details-document-readonly')).toBeNull()
    })

    it('is shown for a proposed entity and opens its page by the delta', async () => {
      const { router } = await openInSolution({ proposed: true, started: false }, { deltaId: DELTA_ID, name: 'Salesforce' })
      expect(tabs()).toContain('Documentation')
      await openDocumentationTab()
      expect(testId('details-document')).toBeNull()
      expect(testId('details-offered')!.textContent).toContain('Arc42 Architecture')
      testId('details-offered-open')!.click()
      await flushPromises()
      expect(router.currentRoute.value.path).toBe(`/solutions/${SOLUTION_ID_DOC}/deltas/${DELTA_ID}/documentation/${DOC_COLLECTION}`)
    })

    it('names the reason of a subject that cannot be documented and offers no collection', async () => {
      await openInSolution({ started: false, subjectReason: 'retiring', offered: [{ collectionId: OFFERED_COLLECTION, name: 'Security Review', templateCount: 8 }] })
      await openDocumentationTab()
      expect(testId('details-document')).not.toBeNull()
      expect(testId('details-offered')).toBeNull()
    })

    it('is hidden without a document and without an offered collection', async () => {
      await openInSolution({ proposed: true, started: false, subjectReason: 'retiring' })
      expect(tabs()).not.toContain('Documentation')
    })
  })

  it('appears once the list has answered, not before', async () => {
    const api = documentationApi({ chapters: crmChapters() })
    let release!: () => void
    const gate = new Promise<void>((resolve) => (release = resolve))
    const fetchFn = (async (input: RequestInfo | URL, init?: RequestInit) => {
      const path = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost').pathname
      if (path === `/api/v1/entities/${DOC_ENTITY}/documentation`) await gate
      return api.fetch(input, init)
    }) as typeof fetch
    const wrapper = mount(defineComponent({ setup: () => () => h(EntityDetailsModal, { fetchFn }) }), { global: { plugins: [ui, createRouter({ history: createMemoryHistory(), routes: [] })] }, attachTo: document.body })
    mounted.push(wrapper)
    useEntityDetails().open({ entityId: DOC_ENTITY, name: 'CRM' }, { opener: null })
    await flushPromises()
    expect(tabs()).not.toContain('Documentation')
    release()
    await flushPromises()
    expect(tabs()).toContain('Documentation')
  })
})
