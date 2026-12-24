import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import { emitLive } from '../../../shared/live/live'
import type { LiveEvent } from '../../../shared/live/sse'
import { detailsState, useEntityDetails } from '../../../shared/state/entityDetails'
import { session } from '../../../shared/state/session'
import { DOC_ENTITY, documentationApi, ME_DOC_WRITER, OFFERED_COLLECTION } from '../../../test/documentation'
import { BILLING, CRM, connection, DWH, entityViewApi, ME_DETAILS_READER, SAP, sapDetails, TYPE_FLOW, usage, SOLUTION_ID, solutionDetails } from '../../../test/entityDetails'
import EntityDetailsModal from './EntityDetailsModal.vue'

// Spec platform/live-views "Entity details", "Documentation tab", "Diagrams tab", "Shape only moved" (US-167 AC3, design D3, D7)
const mounted: VueWrapper[] = []
const calls: Array<{ path: string; background: boolean }> = []

function recording(inner: typeof fetch): typeof fetch {
  return (async (input: RequestInfo | URL, init?: RequestInit) => {
    const headers = (init?.headers ?? {}) as Record<string, string>
    calls.push({ path: new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost').pathname, background: headers['OEA-Background'] === 'true' })
    return inner(input, init)
  }) as typeof fetch
}

const hint = (id: number): LiveEvent => ({ type: 'changes', entities: [{ id, metatypeId: 'm' }], catalogs: [], dashboards: [], solutions: [], all: false })

async function openModal(fetchFn: typeof fetch, subject: Parameters<ReturnType<typeof useEntityDetails>['open']>[0] = { entityId: SAP, name: 'SAP ERP' }, solution?: { id: string; name: string }) {
  const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/', component: { template: '<div />' } }] })
  await router.push('/')
  const wrapper = mount(defineComponent({ setup: () => () => h(EntityDetailsModal, { fetchFn }) }), { global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  useEntityDetails().open(subject, { opener: null, ...(solution ? { solution } : {}) })
  await flushPromises()
  return wrapper
}

const testId = (id: string) => document.querySelector<HTMLElement>(`[data-testid="${id}"]`)
const reads = (suffix: string) => calls.filter((call) => call.path.endsWith(suffix)).length

async function settle(ms = 400) {
  await vi.advanceTimersByTimeAsync(ms)
  await flushPromises()
}

async function openTab(name: string) {
  const trigger = [...document.querySelectorAll<HTMLElement>('[data-testid="details-tabs"] [role="tab"]')].find((element) => element.textContent?.trim() === name)!
  trigger.dispatchEvent(new MouseEvent('mousedown', { bubbles: true }))
  trigger.click()
  await flushPromises()
}

beforeEach(() => {
  calls.length = 0
  session.me = ME_DETAILS_READER as never
  session.loaded = true
  detailsState.stack = []
  detailsState.tab = 'overview'
  vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval', 'Date'] })
})

afterEach(() => {
  vi.useRealTimers()
  detailsState.stack = []
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
})

describe('EntityDetailsModal live update', () => {
  it('shows a changed description highlighted on the same tab, read in the background', async () => {
    const store = { [SAP]: sapDetails() }
    await openModal(recording(entityViewApi({ details: store })))
    expect(testId('details-description')!.textContent).toContain('enterprise resource')
    store[SAP] = sapDetails({ description: 'New description by Kurt', version: 5 })
    emitLive(hint(SAP))
    await settle()
    expect(testId('details-description')!.textContent?.trim()).toBe('New description by Kurt')
    expect(testId('details-description')!.classList.contains('oea-live-changed')).toBe(true)
    expect(testId('details-version')!.classList.contains('oea-live-changed')).toBe(true)
    expect(calls.filter((call) => call.path.endsWith(`/entities/${SAP}/details`)).at(-1)!.background).toBe(true)
    expect(testId('details-overview')).not.toBeNull()
  })

  it('does not read for a hint of another entity', async () => {
    await openModal(recording(entityViewApi({ details: { [SAP]: sapDetails() } })))
    const before = reads(`/entities/${SAP}/details`)
    emitLive(hint(CRM))
    await settle(5000)
    expect(reads(`/entities/${SAP}/details`)).toBe(before)
  })

  // US-168 AC9, design D5: a change of the solution, and of the entity itself after a go-live
  it('reads in the state of a solution for a hint naming the solution or the entity, not for another solution', async () => {
    const subject = { entityId: SAP, name: 'SAP ERP', solution: { id: SOLUTION_ID, name: 'CRM Replacement' } }
    await openModal(recording(entityViewApi({ solutionDetails: { [`e${SAP}`]: solutionDetails() } })), subject)
    const before = reads('/entity-details')
    expect(before).toBeGreaterThan(0)
    const none = { type: 'changes', entities: [], catalogs: [], dashboards: [], all: false } as const
    emitLive({ ...none, entities: [], catalogs: [], dashboards: [], solutions: ['5d000000-0000-4000-8000-0000000000ff'] })
    await settle(5000)
    expect(reads('/entity-details')).toBe(before)
    emitLive({ ...none, entities: [], catalogs: [], dashboards: [], solutions: [SOLUTION_ID] })
    await settle()
    expect(reads('/entity-details')).toBe(before + 1)
    emitLive(hint(SAP))
    await settle(5000)
    expect(reads('/entity-details')).toBe(before + 2)
  })

  // US-177: a proposed entity has no ID; it changes with its solution
  it('reads a proposed entity again for a hint naming its solution, and shows it as not available when it was removed', async () => {
    const delta = 'e1000000-0000-4000-8000-0000000000d1'
    const solution = { id: SOLUTION_ID, name: 'CRM Replacement' }
    const store: Record<string, ReturnType<typeof solutionDetails>> = {
      [`d${delta}`]: solutionDetails({ id: null, name: 'CRM Cloud', lifecycle: 'proposed', version: 0, connectionCounts: [], diagramCount: 0, deltaId: delta }),
    }
    await openModal(recording(entityViewApi({ solutionDetails: store })), { deltaId: delta, name: 'CRM Cloud' }, solution)
    const before = reads('/entity-details')
    expect(before).toBeGreaterThan(0)
    const none = { type: 'changes', all: false } as const
    const hintFor = (solutions: string[]): LiveEvent => ({ ...none, entities: [], catalogs: [], dashboards: [], solutions })
    emitLive(hintFor(['5d000000-0000-4000-8000-0000000000ff']))
    await settle(5000)
    expect(reads('/entity-details')).toBe(before)
    store[`d${delta}`] = solutionDetails({ id: null, name: 'CRM Cloud 2', lifecycle: 'proposed', version: 0, connectionCounts: [], diagramCount: 0, deltaId: delta })
    emitLive(hintFor([SOLUTION_ID]))
    await settle()
    expect(reads('/entity-details')).toBe(before + 1)
    expect(document.body.textContent).toContain('CRM Cloud 2')
    delete store[`d${delta}`]
    emitLive(hintFor([SOLUTION_ID]))
    await settle(5000)
    expect(testId('details-overview')).toBeNull()
  })

  it('reads for a hint that lists the entity as the end of a connection', async () => {
    await openModal(recording(entityViewApi({ details: { [SAP]: sapDetails() } })))
    const before = reads(`/entities/${SAP}/details`)
    emitLive({ type: 'changes', entities: [{ id: 999, metatypeId: 'f' }, { id: SAP, metatypeId: 'a' }], catalogs: [], dashboards: [], solutions: [], all: false })
    await settle()
    expect(reads(`/entities/${SAP}/details`)).toBe(before + 1)
  })

  it('shows the deleted state when the entity was deleted', async () => {
    const store = { [SAP]: sapDetails() }
    await openModal(recording(entityViewApi({ details: store })))
    store[SAP] = sapDetails({ deleted: true, deletedAt: '2026-12-23T10:00:00Z' })
    emitLive(hint(SAP))
    await settle()
    expect(testId('details-deleted')).not.toBeNull()
  })

  it('shows the message of a missing entity when the read answers 404', async () => {
    const store: Record<number, ReturnType<typeof sapDetails>> = { [SAP]: sapDetails() }
    await openModal(recording(entityViewApi({ details: store })))
    delete store[SAP]
    emitLive(hint(SAP))
    await settle()
    expect(testId('details-modal-gone')).not.toBeNull()
  })

  it('reads the open tab "Connections" again, and only that one', async () => {
    const connections: Record<string, ReturnType<typeof connection>[]> = { [`${SAP}|${TYPE_FLOW.id}|outgoing`]: [connection(211, BILLING, 'Billing')] }
    await openModal(recording(entityViewApi({ details: { [SAP]: sapDetails() }, connections, usages: { [SAP]: [usage('Landscape', 2)] } })))
    await openTab('Connections')
    ;[...document.querySelectorAll<HTMLElement>('[data-testid="details-group-toggle"]')].find((element) => element.textContent?.includes('Data Flow'))!.click()
    await flushPromises()
    expect(document.querySelectorAll('[data-testid="details-connection"]')).toHaveLength(1)
    connections[`${SAP}|${TYPE_FLOW.id}|outgoing`] = [connection(211, BILLING, 'Billing'), connection(213, DWH, 'DWH')]
    const usagesBefore = reads('/diagram-usages')
    emitLive(hint(SAP))
    await settle()
    expect(document.querySelectorAll('[data-testid="details-connection"]')).toHaveLength(2)
    expect(reads('/diagram-usages')).toBe(usagesBefore)
  })

  it('keeps the loaded length of a list the reader extended', async () => {
    const usages = { [SAP]: [1, 2, 3, 4, 5].map((n) => usage(`Diagram ${n}`, 1, `d1000000-0000-4000-8000-00000000000${n}`)) }
    await openModal(recording(entityViewApi({ details: { [SAP]: sapDetails() }, usages, pageSize: 2 })))
    await openTab('Diagrams')
    expect(document.querySelectorAll('[data-testid="details-diagram"]')).toHaveLength(2)
    testId('details-diagrams-more')!.click()
    await flushPromises()
    expect(document.querySelectorAll('[data-testid="details-diagram"]')).toHaveLength(4)
    emitLive(hint(SAP))
    await settle()
    expect(document.querySelectorAll('[data-testid="details-diagram"]')).toHaveLength(4)
  })

  it('shows a diagram that uses the entity now, in the open tab "Diagrams"', async () => {
    const usages: Record<number, ReturnType<typeof usage>[]> = { [SAP]: [usage('Landscape', 2, 'd1000000-0000-4000-8000-0000000000f1')] }
    await openModal(recording(entityViewApi({ details: { [SAP]: sapDetails() }, usages })))
    await openTab('Diagrams')
    expect(document.querySelectorAll('[data-testid="details-diagram"]')).toHaveLength(1)
    usages[SAP] = [...usages[SAP]!, usage('Order process', 1, 'd1000000-0000-4000-8000-0000000000f2')]
    const before = reads('/diagram-usages')
    emitLive(hint(SAP))
    await settle()
    expect(reads('/diagram-usages')).toBe(before + 1)
    expect(calls.filter((call) => call.path.endsWith('/diagram-usages')).at(-1)!.background).toBe(true)
    expect(document.querySelectorAll('[data-testid="details-diagram"]')).toHaveLength(2)
    // a diagram that stops using the entity disappears
    usages[SAP] = []
    emitLive(hint(SAP))
    await settle(2500)
    expect(testId('details-no-diagrams')).not.toBeNull()
  })

  it('reads the list of diagrams when the tab is opened after a change, not before', async () => {
    const usages: Record<number, ReturnType<typeof usage>[]> = { [SAP]: [usage('Landscape', 2)] }
    await openModal(recording(entityViewApi({ details: { [SAP]: sapDetails() }, usages })))
    await openTab('Diagrams')
    await openTab('Overview')
    const before = reads('/diagram-usages')
    usages[SAP] = [usage('Landscape', 2), usage('Order process', 1, 'd1000000-0000-4000-8000-0000000000f2')]
    emitLive(hint(SAP))
    await settle()
    // the open tab is "Overview": no read of the usages
    expect(reads('/diagram-usages')).toBe(before)
    await openTab('Diagrams')
    expect(reads('/diagram-usages')).toBe(before + 1)
    expect(document.querySelectorAll('[data-testid="details-diagram"]')).toHaveLength(2)
  })

  it('reads the open tab "Documentation" again and shows a document that was started', async () => {
    session.me = ME_DOC_WRITER as never
    const api = documentationApi({ document: false, offered: [{ collectionId: OFFERED_COLLECTION, name: 'Runbook', templateCount: 3 }] })
    await openModal(recording(api.fetch), { entityId: DOC_ENTITY, name: 'CRM' })
    await openTab('Documentation')
    expect(document.querySelectorAll('[data-testid="details-document"]')).toHaveLength(0)
    expect(document.querySelectorAll('[data-testid="details-offered"]').length).toBeGreaterThan(0)
    api.state.document = true
    emitLive(hint(DOC_ENTITY))
    await settle()
    expect(document.querySelectorAll('[data-testid="details-document"]')).toHaveLength(1)
    expect(calls.filter((call) => call.path.includes('/documentation')).at(-1)!.background).toBe(true)
  })

  it('does not read while closed', async () => {
    await openModal(recording(entityViewApi({ details: { [SAP]: sapDetails() } })))
    detailsState.stack = []
    await flushPromises()
    const before = calls.length
    emitLive(hint(SAP))
    await settle(5000)
    expect(calls.length).toBe(before)
  })
})
