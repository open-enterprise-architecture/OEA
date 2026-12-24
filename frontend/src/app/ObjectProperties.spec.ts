import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { emitLive } from '../shared/live/live'
import type { ObjectSelection } from '../shared/state/selection'
import { CATALOG } from '../test/catalogs'
import { diagramView } from '../test/diagrams'
import { testRouter } from '../test/router'
import ObjectProperties from './ObjectProperties.vue'

// spec platform/main-window and diagram/diagram-entity-details "Properties of a diagram, catalog or dashboard" (US-170, design D5)

const mounted: VueWrapper[] = []
const DASHBOARD = { id: 'b0000000-0000-4000-8000-000000000001', name: 'Landscape', description: '', scope: 'instance', owner: { id: 3, displayName: 'Kurt' }, version: 1, widgets: [] }
const diagram = diagramView([]).diagram

function api(status = 200) {
  const calls: string[] = []
  const fetchFn = (async (input: RequestInfo | URL) => {
    const path = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost').pathname
    calls.push(path)
    const body = path.startsWith('/api/v1/diagrams/') ? diagram : path.startsWith('/api/v1/catalogs/') ? CATALOG : path.startsWith('/api/v1/views/dashboards/') ? DASHBOARD : {}
    return new Response(JSON.stringify(status === 200 ? body : { type: 'x', title: 'x', status }), { status, headers: { 'Content-Type': status === 200 ? 'application/json' : 'application/problem+json' } })
  }) as typeof fetch
  return { fetchFn, calls }
}

const hint = (change: object) => ({ type: 'changes', entities: [], catalogs: [], dashboards: [], solutions: [], all: false, ...change }) as never

async function show(subject: ObjectSelection, status = 200, visible = true) {
  const { fetchFn, calls } = api(status)
  const router = testRouter()
  await router.push('/')
  const wrapper = mount(ObjectProperties, { props: { subject, visible, fetchFn }, global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  return { wrapper, calls }
}

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
})

describe('ObjectProperties', () => {
  it('shows a diagram with its viewpoint, creator and last change, and a link to open it', async () => {
    const { wrapper } = await show({ kind: 'diagram', id: diagram.id, name: diagram.name })
    expect(wrapper.get('[data-testid="properties-heading"]').text()).toBe('Diagram')
    expect(wrapper.get('[data-testid="properties-name"]').text()).toBe(diagram.name)
    expect(wrapper.text()).toContain(diagram.viewpoint.name)
    expect(wrapper.text()).toContain(diagram.createdBy.displayName)
    expect(wrapper.get('[data-testid="properties-open"]').attributes('href')).toBe(`/diagrams/${diagram.id}`)
  })

  it('shows a catalog with its description and a dashboard with its owner', async () => {
    const catalog = await show({ kind: 'catalog', id: CATALOG.id, name: CATALOG.name })
    expect(catalog.wrapper.get('[data-testid="properties-description"]').text()).toBe(CATALOG.description)
    expect(catalog.wrapper.get('[data-testid="properties-open"]').attributes('href')).toBe(`/catalogs/${CATALOG.id}`)
    const dashboard = await show({ kind: 'dashboard', id: DASHBOARD.id, name: DASHBOARD.name })
    expect(dashboard.wrapper.text()).toContain('Kurt')
    expect(dashboard.wrapper.get('[data-testid="properties-description"]').text()).toBe('No description')
  })

  it('says that an object is not available (404) and that a read failed (500), and shows no content', async () => {
    const gone = await show({ kind: 'diagram', id: diagram.id, name: 'Gone' }, 404)
    expect(gone.wrapper.find('[data-testid="properties-gone"]').exists()).toBe(true)
    expect(gone.wrapper.find('[data-testid="properties-description"]').exists()).toBe(false)
    const failed = await show({ kind: 'catalog', id: CATALOG.id, name: 'Broken' }, 500)
    expect(failed.wrapper.find('[data-testid="properties-failed"]').exists()).toBe(true)
  })

  it('reads nothing while hidden, reads once on becoming visible and again only for another object', async () => {
    const { wrapper, calls } = await show({ kind: 'diagram', id: diagram.id, name: diagram.name }, 200, false)
    expect(calls).toEqual([])
    await wrapper.setProps({ visible: true })
    await flushPromises()
    expect(calls).toHaveLength(1)
    await wrapper.setProps({ visible: false })
    await wrapper.setProps({ visible: true })
    await flushPromises()
    expect(calls).toHaveLength(1)
    await wrapper.setProps({ subject: { kind: 'catalog', id: CATALOG.id, name: CATALOG.name } })
    await flushPromises()
    expect(calls).toHaveLength(2)
  })

  it.each([
    ['catalog', CATALOG.id, { catalogs: [CATALOG.id] }],
    ['dashboard', DASHBOARD.id, { dashboards: [DASHBOARD.id] }],
    ['diagram', diagram.id, { all: true }],
  ] as const)('reads a %s again for a hint about it, also one that came while hidden', async (kind, id, change) => {
    const { wrapper, calls } = await show({ kind, id, name: 'X' })
    emitLive(hint({ catalogs: ['other'], dashboards: ['other'] }))
    await wrapper.setProps({ visible: false })
    emitLive(hint(change))
    await flushPromises()
    expect(calls).toHaveLength(1)
    await wrapper.setProps({ visible: true })
    await vi.waitFor(() => expect(calls).toHaveLength(2))
  })
})
