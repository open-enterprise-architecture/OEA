import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'
import { createMemoryHistory, createRouter, RouterView } from 'vue-router'
import { session } from '../../../shared/state/session'
import { editingSession } from '../../../test/collaboration'
import { diagram, diagramApi, METATYPE_PROCESS, ME_DIAGRAM_READER, ME_DIAGRAM_WRITER, shape } from '../../../test/diagrams'
import DiagramPage from './DiagramPage.vue'

// spec diagram/diagram-checkpoints "Compare a state with the current state" and "Apply a restore" (US-166; design D5, D6 of us-166-diagram-checkpoints)

const ID = diagram().id
const CP = 'c0000000-0000-4000-8000-000000000001'
const mounted: { unmount: () => void }[] = []

const checkpoint = { id: CP, name: 'Before the merge', operationSeq: 3, version: 1, createdBy: { id: 1, name: 'Kurt' }, createdAt: '2026-12-17T09:02:00Z', renamedBy: null, renamedAt: null }
const comparison = {
  operationSeq: 3,
  differenceCount: 1,
  shapes: [{ id: 'd1000000-0000-4000-8000-000000000001', kind: 'shape', change: 'moved', label: 'SAP ERP', entityId: 1, throughDiagram: true, old: { x: 0, y: 0, width: 100, height: 40 }, current: { x: 50, y: 0, width: 100, height: 40 }, attributes: [] }],
  edges: [], hierarchyLines: [], notes: [], entities: [],
}

async function mountPage(me: unknown) {
  const presence = editingSession()
  const base = diagramApi({ me, diagrams: [diagram({ description: 'From order to payment.' })], shapes: [shape()] })
  const requests: string[] = []
  const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status, headers: { 'Content-Type': status >= 400 ? 'application/problem+json' : 'application/json' } })
  const fetchFn = Object.assign(async (input: RequestInfo | URL, init?: RequestInit) => {
    const path = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost').pathname.replace('/api/v1', '')
    requests.push(`${init?.method ?? 'GET'} ${path}`)
    if (path === `/diagrams/${ID}/history`) return json({ versions: [], nextCursor: null })
    if (path === `/diagrams/${ID}/checkpoints`) return json({ items: [checkpoint], reconstructableFromSeq: 0 })
    if (path === `/diagrams/${ID}/comparison`) return json(comparison)
    if (path.includes('/threads')) return json({ items: [], nextCursor: null })
    return base(input, init)
  }, base) as typeof base
  const placeholder = { template: '<div />' }
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/diagrams', component: placeholder },
      { path: '/diagrams/:id', component: DiagramPage, props: (route) => ({ id: route.params.id, fetchFn, startSession: () => presence }) },
    ],
  })
  await router.push(`/diagrams/${ID}`)
  const wrapper = mount(defineComponent({ render: () => h(RouterView) }), { global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  await wrapper.get('[data-testid="diagram-history-toggle"]').trigger('click')
  await flushPromises()
  return { wrapper, presence, requests }
}

async function compare(wrapper: ReturnType<typeof mount>) {
  await wrapper.get(`[data-testid="checkpoint-compare-${CP}"]`).trigger('click')
  await flushPromises()
}

describe('DiagramPage comparison and restore', () => {
  beforeEach(() => {
    session.me = undefined
    session.loaded = false
  })
  afterEach(() => {
    mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  })

  it('compares a checkpoint: the canvas is read-only with the marks and the list of the differences', async () => {
    const { wrapper, requests } = await mountPage(ME_DIAGRAM_WRITER)
    expect(wrapper.find(`[data-testid="palette-${METATYPE_PROCESS}"]`).exists()).toBe(true)
    await compare(wrapper)
    expect(requests).toContain(`GET /diagrams/${ID}/comparison`)
    expect(wrapper.get('[data-testid="comparison-panel"]').text()).toContain('Compared with Before the merge')
    expect(wrapper.find(`[data-testid="palette-${METATYPE_PROCESS}"]`).exists()).toBe(false)
    expect(wrapper.find('[data-testid="comparison-marks"]').exists()).toBe(true)
    expect(wrapper.get('[data-testid="comparison-mark-shapes-d1000000-0000-4000-8000-000000000001"]').attributes('aria-label')).toBe('SAP ERP: moved')
  })

  it('selects the chosen difference and ends with "Close comparison"', async () => {
    const { wrapper } = await mountPage(ME_DIAGRAM_WRITER)
    await compare(wrapper)
    const item = wrapper.get('[data-testid="comparison-item-shapes-d1000000-0000-4000-8000-000000000001"]')
    await item.trigger('click')
    expect(item.attributes('aria-pressed')).toBe('true')
    await wrapper.get('[data-testid="comparison-close"]').trigger('click')
    expect(wrapper.find('[data-testid="comparison-panel"]').exists()).toBe(false)
    expect(wrapper.find(`[data-testid="palette-${METATYPE_PROCESS}"]`).exists()).toBe(true)
  })

  it('a reader can compare', async () => {
    const { wrapper } = await mountPage(ME_DIAGRAM_READER)
    expect(wrapper.find(`[data-testid="checkpoint-restore-${CP}"]`).exists()).toBe(false)
    await compare(wrapper)
    expect(wrapper.find('[data-testid="comparison-panel"]').exists()).toBe(true)
  })

  it('an operation of another person ends the comparison with the notice', async () => {
    const { wrapper, presence } = await mountPage(ME_DIAGRAM_WRITER)
    await compare(wrapper)
    ;(presence.state as { operationSeq: number }).operationSeq = 9
    await flushPromises()
    expect(wrapper.find('[data-testid="comparison-panel"]').exists()).toBe(false)
    expect(wrapper.get('[data-testid="comparison-ended"]').text()).toBe('The diagram changed – compare again.')
  })

  it('a restore message ends the comparison, reads the view and the threads, and undo then says that the change cannot be undone', async () => {
    const { wrapper, presence, requests } = await mountPage(ME_DIAGRAM_WRITER)
    await compare(wrapper)
    const views = () => requests.filter((request) => request === `GET /views/diagrams/${ID}`).length
    const threadReads = () => requests.filter((request) => request.includes('/threads')).length
    const viewsBefore = views()
    const threadsBefore = threadReads()
    const message = { type: 'restored' as const, serverSeq: 40, person: { personId: 2, displayName: 'Michael' }, checkpointName: 'Before the merge', versionId: null }
    ;(presence.state as { operationSeq: number; lastRestore?: unknown }).operationSeq = 40
    ;(presence.state as { lastRestore?: unknown }).lastRestore = message
    presence.handlers.restored?.(message)
    await flushPromises()
    expect(wrapper.find('[data-testid="comparison-panel"]').exists()).toBe(false)
    await vi.waitFor(() => expect(views()).toBeGreaterThan(viewsBefore))
    expect(threadReads()).toBeGreaterThan(threadsBefore)
    await wrapper.get('[data-testid="canvas-undo"]').trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('This change cannot be undone.')
  })
})
