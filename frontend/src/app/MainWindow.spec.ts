import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import { router as appRouter } from '../router'
import type { Me } from '../shared/api/session'
import { closeOverlay, layout, measureWindow, overlay, setCollapsed, setWidth, STORAGE_KEY } from '../shared/layout/panelLayout'
import { clearBrowser, clearTree, sidebarTab } from '../shared/state/navigation'
import { clearSelection, selectionState } from '../shared/state/selection'
import { session } from '../shared/state/session'
import { COMPLIANCE_ID, LANDSCAPE_ID, ME_TREE_MANAGER, ME_TREE_READER, navigationApi, ROOT_ID, TREE_WITH_ENTITIES } from '../test/navigation'
import { ME_PORTAL_READER } from '../test/portal'
import { portalFrameApi } from '../test/portalFrame'
import { testRouter } from '../test/router'
import MainWindow from './MainWindow.vue'

// spec platform/main-window "One frame for every view", "Collapse and resize side panels", "Narrow window"

const mounted: VueWrapper[] = []

function setWindow(width: number) {
  Object.defineProperty(window, 'innerWidth', { value: width, configurable: true, writable: true })
  window.dispatchEvent(new Event('resize'))
  measureWindow()
}

async function windowAt(me: unknown, path = '/catalogs', tab: 'browser' | 'tree' = 'tree', tree?: typeof TREE_WITH_ENTITIES, api?: typeof fetch) {
  sidebarTab.value = tab
  session.me = me as Me | undefined
  session.loaded = true
  const router = testRouter()
  await router.push(path)
  const fetchFn = api ?? navigationApi({ tree })
  const wrapper = mount(MainWindow, { props: { fetchFn }, global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  return { wrapper, router }
}

const panel = (wrapper: VueWrapper, name: 'explorer' | 'properties') => wrapper.find(`[data-testid="panel-${name}"]`)

beforeEach(() => {
  localStorage.clear()
  clearTree()
  clearBrowser()
  clearSelection()
  sessionStorage.clear()
  setWidth('explorer', 288)
  setWidth('properties', 320)
  setCollapsed('explorer', false)
  setCollapsed('properties', false)
  closeOverlay()
  setWindow(1280)
})

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
  session.me = undefined
  session.loaded = false
  setWindow(1280)
})

describe('MainWindow frame', () => {
  it('shows menu bar, explorer, work area and properties as landmarks with their own scrolling', async () => {
    const { wrapper } = await windowAt(ME_TREE_READER)
    expect(wrapper.find('header').exists()).toBe(true)
    expect(panel(wrapper, 'explorer').element.tagName).toBe('NAV')
    expect(panel(wrapper, 'explorer').attributes('aria-label')).toBe('Explorer')
    expect(panel(wrapper, 'properties').element.tagName).toBe('ASIDE')
    expect(panel(wrapper, 'properties').attributes('aria-label')).toBe('Properties')
    // each area scrolls on its own, the window does not
    expect(wrapper.get('[data-testid="main-window"]').classes()).toContain('h-dvh')
    // the work area is the one main landmark; each page in its tab scrolls on its own (US-173, design D1)
    expect(wrapper.get('[data-testid="work-area"]').element.tagName).toBe('MAIN')
    expect(wrapper.findAll('main')).toHaveLength(1)
    expect(wrapper.get('[data-tab-page]').classes()).toContain('overflow-y-auto')
    expect(wrapper.get('[data-tab-page]').classes()).toContain('@container')
    expect(wrapper.get('[data-testid="panel-explorer-body"]').classes()).toContain('overflow-y-auto')
    expect(wrapper.get('[data-testid="panel-properties-body"]').classes()).toContain('overflow-y-auto')
    expect(wrapper.get('[data-testid="work-area"]').classes()).toContain('@container')
  })

  it('keeps one main landmark for a page without the frame', async () => {
    const { wrapper } = await windowAt(ME_TREE_READER, '/login')
    expect(wrapper.findAll('main')).toHaveLength(1)
    expect(wrapper.find('[data-testid="tab-area"]').exists()).toBe(false)
  })

  it('keeps the panels at the same place when the page changes', async () => {
    const { wrapper, router } = await windowAt(ME_TREE_READER)
    const explorer = panel(wrapper, 'explorer').element
    for (const path of ['/dashboards', '/diagrams/1', '/solutions', '/admin/roles']) {
      await router.push(path)
      await flushPromises()
      expect(panel(wrapper, 'explorer').element).toBe(explorer)
      expect(panel(wrapper, 'properties').exists()).toBe(true)
    }
  })

  it.each(['/login', '/setup', '/me/password', '/me/second-factor'])('shows %s without panels', async (path) => {
    const { wrapper } = await windowAt(ME_TREE_READER, path)
    expect(panel(wrapper, 'explorer').exists()).toBe(false)
    expect(panel(wrapper, 'properties').exists()).toBe(false)
    expect(wrapper.get('[data-testid="main-window"]').classes()).not.toContain('h-dvh')
  })

  it('shows a required password change without panels, and the panels after it', async () => {
    const { wrapper, router } = await windowAt({ ...ME_TREE_READER, requiredAction: 'change-password' }, '/catalogs')
    expect(panel(wrapper, 'explorer').exists()).toBe(false)
    session.me = ME_TREE_READER as unknown as Me
    await router.push('/catalogs')
    await flushPromises()
    expect(panel(wrapper, 'explorer').exists()).toBe(true)
  })

  // spec portal/portal-main-window "Frame of the portal" (US-175, design D3 of us-175-portal-frame)
  it('shows the frame to a reader of the portal, and no panels with neither permission or without a session', async () => {
    const { wrapper } = await windowAt(ME_PORTAL_READER, '/portal', 'browser', undefined, portalFrameApi())
    expect(panel(wrapper, 'explorer').exists()).toBe(true)
    expect(panel(wrapper, 'properties').exists()).toBe(true)
    expect(wrapper.find('[data-testid="work-area"]').exists()).toBe(true)
    expect(wrapper.find('[data-testid="portal-browser"]').exists()).toBe(true)
    expect(wrapper.find('[data-testid="solution-browser"]').exists()).toBe(false)
    mounted.splice(0).forEach((entry) => entry.unmount())
    const neither = await windowAt({ ...ME_TREE_READER, permissions: [] }, '/portal')
    expect(panel(neither.wrapper, 'explorer').exists()).toBe(false)
    expect(panel(neither.wrapper, 'properties').exists()).toBe(false)
    mounted.splice(0).forEach((entry) => entry.unmount())
    const anonymous = await windowAt(undefined, '/catalogs')
    expect(panel(anonymous.wrapper, 'explorer').exists()).toBe(false)
    expect(anonymous.wrapper.find('[data-testid="header-login"]').exists()).toBe(true)
  })

  it('keeps the explorer and the properties panel on every page of the portal, also for a person who reads the client', async () => {
    const { wrapper, router } = await windowAt(ME_TREE_READER, '/portal')
    expect(panel(wrapper, 'explorer').exists()).toBe(true)
    expect(panel(wrapper, 'properties').exists()).toBe(true)
    await router.push('/portal/entities/1')
    await flushPromises()
    expect(panel(wrapper, 'properties').exists()).toBe(true)
    await router.push('/catalogs')
    await flushPromises()
    expect(panel(wrapper, 'properties').exists()).toBe(true)
    // a person with entity:read keeps the explorer of the client on the portal pages: the frame belongs to the person
    expect(wrapper.find('[data-testid="portal-browser"]').exists()).toBe(false)
  })

  it('shows the message log collapsed under the work area on every page with the frame, the portal included (US-172)', async () => {
    const { wrapper, router } = await windowAt(ME_TREE_READER, '/catalogs')
    const log = wrapper.get('[data-testid="panel-log"]')
    expect(log.attributes('data-state')).toBe('collapsed')
    // under the work area, between explorer and properties: both are in the same row of the body
    const column = wrapper.get('[data-testid="work-area"]').element.parentElement!
    expect(column.contains(log.element)).toBe(true)
    expect(column.children[0]).toBe(wrapper.get('[data-testid="work-area"]').element)
    await router.push('/portal')
    await flushPromises()
    expect(wrapper.find('[data-testid="panel-log"]').exists()).toBe(true)
    await router.push('/catalogs')
    await flushPromises()
    expect(wrapper.find('[data-testid="panel-log"]').exists()).toBe(true)
  })

  it('shows no message log without entity:read', async () => {
    const { wrapper } = await windowAt(ME_PORTAL_READER, '/portal', 'browser', undefined, portalFrameApi())
    expect(panel(wrapper, 'explorer').exists()).toBe(true)
    expect(wrapper.find('[data-testid="panel-log"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="header-log"]').exists()).toBe(false)
  })

  it('shows the selection in the properties panel after navigating', async () => {
    const { wrapper, router } = await windowAt(ME_TREE_READER)
    expect(wrapper.get('[data-testid="properties-nothing"]').text()).toContain('Nothing selected')
    selectionState.current = { kind: 'diagram', id: 'd1', name: 'Order to Cash' }
    await flushPromises()
    expect(wrapper.get('[data-testid="properties-panel"]').text()).toContain('Order to Cash')
    await router.push('/solutions')
    await flushPromises()
    expect(wrapper.get('[data-testid="properties-panel"]').text()).toContain('Order to Cash')
  })
})

describe('another object of the same route', () => {
  it('gives each object its own tab, so no page mounts again, and keeps a page that follows its address', async () => {
    const mounts: string[] = []
    const page = (name: string) => defineComponent({ props: { id: { type: String, required: true } }, setup: (props) => (mounts.push(`${name} ${props.id}`), () => h('div')) })
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        { path: '/', component: { template: '<div />' } },
        { path: '/entities/:id/history', component: page('history'), props: true },
        { path: '/catalogs/:id', component: page('catalog'), props: true },
      ],
    })
    session.me = ME_TREE_READER as unknown as Me
    session.loaded = true
    await router.push('/entities/1/history')
    const wrapper = mount(MainWindow, { props: { fetchFn: navigationApi({}) }, global: { plugins: [ui, router] }, attachTo: document.body })
    mounted.push(wrapper)
    // the version in the query keeps the page; another object opens another tab, and coming back mounts nothing again
    for (const path of ['/entities/1/history?version=2', '/entities/2/history', '/catalogs/a', '/catalogs/b', '/entities/1/history']) {
      await router.push(path)
      await flushPromises()
    }
    expect(mounts).toEqual(['history 1', 'history 2', 'catalog a', 'catalog b'])
    expect(wrapper.findAll('[data-tab-bar] [role="tab"]')).toHaveLength(4)
  })

  it('has no route that mounts its page again for another object', () => {
    expect(appRouter.getRoutes().filter((route) => route.meta.remount !== undefined)).toEqual([])
  })
})

describe('MainWindow side panels', () => {
  it('collapses the explorer to a strip with the button to expand, moves the focus and keeps the content mounted', async () => {
    const { wrapper } = await windowAt(ME_TREE_READER)
    await wrapper.get('[data-testid="collapse-explorer"]').trigger('click')
    await flushPromises()
    expect(panel(wrapper, 'explorer').attributes('data-state')).toBe('collapsed')
    const expand = wrapper.get('[data-testid="expand-explorer"]')
    expect(expand.attributes('aria-expanded')).toBe('false')
    expect(expand.attributes('aria-controls')).toBe('panel-explorer-content')
    expect(document.activeElement).toBe(expand.element)
    expect((panel(wrapper, 'explorer').element as HTMLElement).style.width).toBe('40px')
    // mounted but hidden and inert
    const content = wrapper.get('#panel-explorer-content')
    expect(content.attributes('style')).toContain('display: none')
    expect(content.attributes('inert')).toBeDefined()
    expect(wrapper.find('[data-testid="navigation-tree"]').exists()).toBe(true)
    expect(wrapper.find('[data-testid="resizer-explorer"]').exists()).toBe(false)
    await expand.trigger('click')
    await flushPromises()
    expect(document.activeElement).toBe(wrapper.get('[data-testid="collapse-explorer"]').element)
    expect(panel(wrapper, 'explorer').attributes('data-state')).toBe('open')
    expect(wrapper.get('#panel-explorer-content').attributes('inert')).toBeUndefined()
  })

  it('keeps width and collapsed state for a new mount', async () => {
    const first = await windowAt(ME_TREE_READER)
    setWidth('explorer', 400)
    await first.wrapper.get('[data-testid="collapse-properties"]').trigger('click')
    await flushPromises()
    mounted.splice(0).forEach((wrapper) => wrapper.unmount())
    expect(JSON.parse(localStorage.getItem(STORAGE_KEY)!)).toEqual({ explorer: { width: 400, collapsed: false }, properties: { width: 320, collapsed: true }, log: { height: 200, collapsed: true } })
    const again = await windowAt(ME_TREE_READER)
    expect((panel(again.wrapper, 'explorer').element as HTMLElement).style.width).toBe('400px')
    expect(panel(again.wrapper, 'properties').attributes('data-state')).toBe('collapsed')
    expect(layout.properties.collapsed).toBe(true)
  })

  it('shows the widths of the layout and shrinks them in a window at 1,024 px', async () => {
    setWidth('explorer', 480)
    setWidth('properties', 560)
    const { wrapper } = await windowAt(ME_TREE_READER)
    setWindow(1920)
    await flushPromises()
    expect((panel(wrapper, 'explorer').element as HTMLElement).style.width).toBe('480px')
    expect((panel(wrapper, 'properties').element as HTMLElement).style.width).toBe('560px')
    setWindow(1024)
    await flushPromises()
    expect((panel(wrapper, 'explorer').element as HTMLElement).style.width).toBe('284px')
    expect((panel(wrapper, 'properties').element as HTMLElement).style.width).toBe('260px')
    // the chosen width is stored unchanged
    expect(layout.explorer.width).toBe(480)
  })

  it('resizes by keyboard from the edge', async () => {
    const { wrapper } = await windowAt(ME_TREE_READER)
    const edge = wrapper.get('[data-testid="resizer-explorer"]')
    await edge.trigger('keydown', { key: 'ArrowRight' })
    await edge.trigger('keydown', { key: 'ArrowRight' })
    await flushPromises()
    expect((panel(wrapper, 'explorer').element as HTMLElement).style.width).toBe('320px')
    expect(edge.attributes('aria-valuenow')).toBe('320')
  })
})

describe('MainWindow below 1,024 px', () => {
  it('shows panels beside the work area at 1,024 px and over it at 1,023 px, closed at first and without a minimum of the work area', async () => {
    setWindow(1024)
    const { wrapper } = await windowAt(ME_TREE_READER)
    expect(panel(wrapper, 'explorer').attributes('data-mode')).toBe('docked')
    expect(panel(wrapper, 'explorer').isVisible()).toBe(true)
    setWindow(1023)
    await flushPromises()
    expect(panel(wrapper, 'explorer').attributes('data-mode')).toBe('overlay')
    expect(panel(wrapper, 'explorer').attributes('style')).toContain('display: none')
    expect(panel(wrapper, 'properties').attributes('style')).toContain('display: none')
    expect(wrapper.find('[data-testid="resizer-explorer"]').exists()).toBe(false)
    expect(wrapper.get('[data-testid="work-area"]').attributes('style') ?? '').not.toContain('min-width')
  })

  it('keeps the properties panel mounted with its host while it is closed, and across the change at 1,024 px', async () => {
    const { wrapper } = await windowAt(ME_TREE_READER)
    const host = wrapper.get('[data-testid="properties-host"]').element
    setWindow(1023)
    await flushPromises()
    expect(wrapper.get('[data-testid="properties-host"]').element).toBe(host)
    expect(document.body.contains(host)).toBe(true)
    setWindow(1280)
    await flushPromises()
    expect(wrapper.get('[data-testid="properties-host"]').element).toBe(host)
  })

  it('opens one panel at a time, does not change the stored state, and closes on Escape with the focus back on the button', async () => {
    setWindow(1000)
    const { wrapper } = await windowAt(ME_TREE_READER)
    const stored = localStorage.getItem(STORAGE_KEY)
    await wrapper.get('[data-testid="header-navigation"]').trigger('click')
    await flushPromises()
    expect(panel(wrapper, 'explorer').isVisible()).toBe(true)
    expect(wrapper.find('[data-testid="panel-backdrop"]').exists()).toBe(true)
    await wrapper.get('[data-testid="header-properties"]').trigger('click')
    await flushPromises()
    expect(panel(wrapper, 'explorer').isVisible()).toBe(false)
    expect(panel(wrapper, 'properties').isVisible()).toBe(true)
    await panel(wrapper, 'properties').trigger('keydown', { key: 'Escape' })
    await flushPromises()
    expect(overlay.value).toBeUndefined()
    expect(panel(wrapper, 'properties').isVisible()).toBe(false)
    expect(document.activeElement).toBe(wrapper.get('[data-testid="header-properties"]').element)
    expect(localStorage.getItem(STORAGE_KEY)).toBe(stored)
  })

  it('closes on a click beside the panel and by its button', async () => {
    setWindow(1000)
    const { wrapper } = await windowAt(ME_TREE_READER)
    await wrapper.get('[data-testid="header-navigation"]').trigger('click')
    await wrapper.get('[data-testid="panel-backdrop"]').trigger('click')
    expect(overlay.value).toBeUndefined()
    await wrapper.get('[data-testid="header-navigation"]').trigger('click')
    await flushPromises()
    await wrapper.get('[data-testid="close-explorer"]').trigger('click')
    expect(overlay.value).toBeUndefined()
  })

  it('keeps the explorer open after a selecting click and closes it when an entry opens', async () => {
    setWindow(1000)
    sessionStorage.setItem('oea.navigation.expanded', JSON.stringify([ROOT_ID, LANDSCAPE_ID, COMPLIANCE_ID]))
    const { wrapper, router } = await windowAt(ME_TREE_READER, '/catalogs', 'tree', TREE_WITH_ENTITIES)
    await wrapper.get('[data-testid="header-navigation"]').trigger('click')
    await flushPromises()
    const entity = wrapper.get('button[data-testid="tree-item-link"]')
    await entity.trigger('click')
    expect(overlay.value).toBe('explorer')
    expect(selectionState.current).toMatchObject({ kind: 'entity' })
    await entity.trigger('dblclick')
    await flushPromises()
    expect(overlay.value).toBeUndefined()
    expect(router.currentRoute.value.path).toMatch(/^\/entities\/\d+\/history$/)
  })

  it('closes the explorer when a catalog opens', async () => {
    setWindow(1000)
    sessionStorage.setItem('oea.navigation.expanded', JSON.stringify([ROOT_ID, LANDSCAPE_ID]))
    const { wrapper } = await windowAt(ME_TREE_READER, '/')
    await wrapper.get('[data-testid="header-navigation"]').trigger('click')
    await flushPromises()
    await wrapper.get('[data-testid="tree-item-link"]').trigger('click')
    await flushPromises()
    expect(overlay.value).toBeUndefined()
  })
})

describe('MainWindow for a manager', () => {
  it('offers the folder actions of the tree in the explorer', async () => {
    const { wrapper } = await windowAt(ME_TREE_MANAGER)
    expect(wrapper.find('[data-testid="app-sidebar"] [data-testid="tree-folder-actions"]').exists()).toBe(true)
  })
})

void vi
