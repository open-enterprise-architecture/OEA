import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { measureWindow, setCollapsed } from '../../../shared/layout/panelLayout'
import { emitLive } from '../../../shared/live/live'
import { knownPrincipal } from '../../../shared/state/principal'
import { clearSelection, selectionState } from '../../../shared/state/selection'
import { session } from '../../../shared/state/session'
import { ME_PORTAL_READER, INVENTORY_ID } from '../../../test/portal'
import { FRAME_TREE, portalFrameApi } from '../../../test/portalFrame'
import { testRouter } from '../../../test/router'
import PortalTree from './PortalTree.vue'

// spec portal/portal-main-window "Explorer of the portal" (US-175, design D1 and D4 of us-175-portal-frame): the tree is read-only
const mounted: VueWrapper[] = []
const calls: string[] = []
let person = 0
const DASHBOARD_ID = 'd1000000-0000-4000-8000-000000000001'

async function mountTree(fetchFn: typeof fetch = portalFrameApi()) {
  const router = testRouter()
  await router.push('/portal')
  const counted = ((input: RequestInfo | URL, init?: RequestInit) => {
    calls.push(String(input instanceof Request ? input.url : input))
    return fetchFn(input, init)
  }) as typeof fetch
  const wrapper = mount(PortalTree, { props: { fetchFn: counted }, global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  return { wrapper, router }
}
const folders = (wrapper: VueWrapper) => wrapper.findAll('[data-testid="portal-tree-folder-name"]').map((folder) => folder.text())

beforeEach(() => {
  calls.length = 0
  person += 1
  knownPrincipal.key = `tree-${person}`
  session.me = ME_PORTAL_READER as never
  clearSelection()
  measureWindow()
  setCollapsed('explorer', false)
})
afterEach(() => {
  vi.useRealTimers()
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
  session.me = undefined
  setCollapsed('explorer', false)
})

describe('PortalTree', () => {
  it('shows the root folder with its name, expanded folders open down to the entries, and nothing else', async () => {
    const { wrapper } = await mountTree()
    // the root is open at first
    expect(folders(wrapper)).toEqual(['Repository', 'IT Landscape'])
    await wrapper.findAll('[data-testid="portal-tree-toggle"]')[1]!.trigger('click')
    await wrapper.findAll('[data-testid="portal-tree-toggle"]')[2]!.trigger('click')
    expect(folders(wrapper)).toEqual(['Repository', 'IT Landscape', 'Applications'])
    expect(wrapper.findAll('[data-testid="portal-tree-item-link"]').map((link) => link.text())).toEqual(['Application Inventory', 'SAP ERP'])
    // the tree knows no action: no menu, no input, no drag
    expect(wrapper.find('input').exists()).toBe(false)
    expect(wrapper.find('[draggable="true"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="folder-menu"]').exists()).toBe(false)
  })

  async function expandAll(wrapper: VueWrapper) {
    for (let round = 1; round < 3; round += 1) {
      await wrapper.findAll('[data-testid="portal-tree-toggle"]')[round]!.trigger('click')
    }
  }

  it('selects and opens a catalog with one click, and selects an entity with a click and opens its portal view with a double click', async () => {
    const { wrapper, router } = await mountTree()
    await expandAll(wrapper)
    const [catalog, entity] = wrapper.findAll('[data-testid="portal-tree-item-link"]')
    await catalog!.trigger('click')
    await flushPromises()
    expect(selectionState.current).toMatchObject({ kind: 'catalog', id: INVENTORY_ID })
    expect(router.currentRoute.value.path).toBe(`/portal/catalogs/${INVENTORY_ID}`)
    await entity!.trigger('click')
    expect(selectionState.current).toMatchObject({ kind: 'entity', entityId: 101 })
    expect(router.currentRoute.value.path).toBe(`/portal/catalogs/${INVENTORY_ID}`)
    await entity!.trigger('dblclick')
    await flushPromises()
    expect(router.currentRoute.value.fullPath).toBe('/portal/entities/101')
  })

  it('shows a message without any folder name when nothing is visible', async () => {
    const { wrapper } = await mountTree(portalFrameApi({ root: null }))
    expect(wrapper.get('[data-testid="portal-tree-empty"]').text()).toBe('There is nothing to show in the navigation tree yet.')
    expect(wrapper.find('[data-testid="portal-tree-folder"]').exists()).toBe(false)
  })

  it('shows names as text, never as markup', async () => {
    const name = '<b>Bold</b> folder'
    const { wrapper } = await mountTree(portalFrameApi({ root: { ...FRAME_TREE, name } }))
    expect(folders(wrapper)[0]).toBe(name)
    expect(wrapper.find('b').exists()).toBe(false)
  })

  it('shows a failure with "Try again", which reads again', async () => {
    let failing = true
    const good = portalFrameApi()
    const bad = portalFrameApi({ failing: 'tree' })
    const { wrapper } = await mountTree(((input, init) => (failing ? bad(input, init) : good(input, init))) as typeof fetch)
    expect(wrapper.find('[data-testid="portal-tree-failed"]').exists()).toBe(true)
    failing = false
    await wrapper.get('[data-testid="portal-tree-failed"] button').trigger('click')
    await flushPromises()
    expect(folders(wrapper)).toEqual(['Repository', 'IT Landscape'])
  })

  it('reads nothing while the explorer is collapsed, and once when it is expanded', async () => {
    setCollapsed('explorer', true)
    const { wrapper } = await mountTree()
    expect(calls).toEqual([])
    setCollapsed('explorer', false)
    await flushPromises()
    expect(calls.filter((call) => call.endsWith('/portal/tree'))).toHaveLength(1)
    expect(folders(wrapper)).toEqual(['Repository', 'IT Landscape'])
  })

  it('reads the tree again in the background for a change of a catalog and keeps the folders that are open', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval', 'Date'] })
    const { wrapper } = await mountTree()
    await wrapper.findAll('[data-testid="portal-tree-toggle"]')[1]!.trigger('click')
    expect(folders(wrapper)).toEqual(['Repository', 'IT Landscape', 'Applications'])
    const before = calls.length
    emitLive({ type: 'changes', entities: [], catalogs: [INVENTORY_ID], dashboards: [], solutions: [], all: false })
    await vi.advanceTimersByTimeAsync(400)
    await flushPromises()
    expect(calls.length).toBe(before + 1)
    expect(folders(wrapper)).toEqual(['Repository', 'IT Landscape', 'Applications'])
  })

  it('reads the tree again for a change of a dashboard and reads nothing for a change of a solution', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval', 'Date'] })
    await mountTree()
    const before = calls.length
    emitLive({ type: 'changes', entities: [], catalogs: [], dashboards: [], solutions: ['d0000000-0000-4000-8000-0000000000bb'], all: false })
    await vi.advanceTimersByTimeAsync(5000)
    expect(calls.length).toBe(before)
    emitLive({ type: 'changes', entities: [], catalogs: [], dashboards: [DASHBOARD_ID], solutions: [], all: false })
    await vi.advanceTimersByTimeAsync(400)
    await flushPromises()
    expect(calls.length).toBe(before + 1)
  })

  it('selects and opens a dashboard with one click and marks it', async () => {
    const root = { ...FRAME_TREE, items: [{ id: 'f2000000-0000-4000-8000-000000000009', type: 'dashboard' as const, dashboardId: DASHBOARD_ID, name: 'IT Costs' }] }
    const { wrapper, router } = await mountTree(portalFrameApi({ root }))
    const link = wrapper.get('[data-testid="portal-tree-item"][data-item-type="dashboard"] [data-testid="portal-tree-item-link"]')
    expect(link.text()).toBe('IT Costs')
    expect(link.attributes('aria-current')).toBeUndefined()
    await link.trigger('click')
    await flushPromises()
    expect(selectionState.current).toMatchObject({ kind: 'dashboard', id: DASHBOARD_ID, name: 'IT Costs' })
    expect(router.currentRoute.value.path).toBe(`/portal/dashboards/${DASHBOARD_ID}`)
    expect(link.attributes('aria-current')).toBe('true')
  })

  it('selects and opens a diagram with one click', async () => {
    const root = { ...FRAME_TREE, items: [{ id: 'f2000000-0000-4000-8000-00000000000a', type: 'diagram' as const, diagramId: 'e5', name: 'Order Process' }] }
    const { wrapper, router } = await mountTree(portalFrameApi({ root }))
    await wrapper.get('[data-item-type="diagram"] [data-testid="portal-tree-item-link"]').trigger('click')
    await flushPromises()
    expect(selectionState.current).toMatchObject({ kind: 'diagram', id: 'e5', name: 'Order Process' })
    expect(router.currentRoute.value.path).toBe('/portal/diagrams/e5')
  })
})
