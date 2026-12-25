import UApp from '@nuxt/ui/components/App.vue'
import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { page } from 'vitest/browser'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { defineComponent, h } from 'vue'
import { createMemoryHistory, createRouter, type Router } from 'vue-router'
import PortalEntityPage from '../features/portal/pages/PortalEntityPage.vue'
import PortalPage from '../features/portal/pages/PortalPage.vue'
import { i18n, setLanguage } from '../i18n'
import type { Me } from '../shared/api/session'
import { measureWindow, setCollapsed } from '../shared/layout/panelLayout'
import { knownPrincipal } from '../shared/state/principal'
import { clearBrowser, clearTree, sidebarTab } from '../shared/state/navigation'
import { clearSelection, selectionState } from '../shared/state/selection'
import { session } from '../shared/state/session'
import { INVENTORY_ID, ME_PORTAL_READER, portalDashboardApi, portalEntityApi } from '../test/portal'
import { sapDetails, SAP } from '../test/entityDetails'
import { portalFrameApi } from '../test/portalFrame'
import MainWindow from './MainWindow.vue'
import '../style.css'
import { tabsController } from './tabs/tabController'

// Tests of the frame of the portal that need a real layout and a real mouse, in Chromium and in Firefox (task 3.4 of us-175-portal-frame):
// a click in the explorer selects, a double click opens the portal view in a tab, and two pages stand side by side beside the panels.

let router: Router
let wrapper: VueWrapper | undefined

async function start() {
  setLanguage('en')
  await page.viewport(1600, 900)
  sessionStorage.clear()
  localStorage.clear()
  // every test starts with a collapsed explorer: its state belongs to the person
  knownPrincipal.key = `browser-${crypto.randomUUID()}`
  clearSelection()
  clearTree()
  clearBrowser()
  sidebarTab.value = 'browser'
  setCollapsed('explorer', false)
  setCollapsed('properties', false)
  measureWindow()
  session.me = ME_PORTAL_READER as unknown as Me
  session.loaded = true
  const frame = portalFrameApi()
  const entities = portalEntityApi({ details: { [SAP]: sapDetails() } })
  const lists = portalDashboardApi()
  const fetchFn = ((input: RequestInfo | URL, init?: RequestInit) => {
    const path = new URL(String(input instanceof Request ? input.url : input), 'http://localhost').pathname
    if (/^\/api\/v1\/portal\/entities\/\d+$/.test(path) || path.endsWith('/connections')) return entities(input, init)
    if (path === '/api/v1/portal/dashboards') return lists(input, init)
    return frame(input, init)
  }) as typeof fetch
  router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/portal', component: PortalPage, props: { fetchFn }, meta: { title: 'portal.title' } },
      { path: '/portal/entities/:id', component: PortalEntityPage, props: (route) => ({ id: route.params.id, fetchFn }), meta: { title: 'tabs.route.entity' } },
      { path: '/portal/catalogs/:id', component: { render: () => h('p', 'catalog') }, meta: { title: 'tabs.route.catalog' } },
    ],
  })
  await router.push('/portal')
  wrapper = mount(defineComponent({ render: () => h(UApp, null, () => h(MainWindow, { fetchFn })) }), { global: { plugins: [ui, i18n, router] }, attachTo: document.body })
  await flushPromises()
}

beforeEach(() => {
  document.body.innerHTML = ''
})
afterEach(() => {
  tabsController(router).dispose()
  wrapper?.unmount()
  wrapper = undefined
  document.body.innerHTML = ''
})

async function selectInExplorer() {
  await page.getByTestId('portal-toggle').first().click()
  await page.getByTestId('portal-catalog-toggle').first().click()
  await expect.element(page.getByRole('button', { name: 'SAP ERP' })).toBeVisible()
}

describe('the frame of the portal with the real mouse', () => {
  it('selects with a click, shows the properties and keeps the page in its tab', async () => {
    await start()
    await selectInExplorer()
    await page.getByRole('button', { name: 'SAP ERP' }).click()
    await expect.element(page.getByTestId('portal-properties-name')).toHaveTextContent('SAP ERP')
    expect(selectionState.current).toMatchObject({ kind: 'entity', entityId: SAP })
    expect(router.currentRoute.value.path).toBe('/portal')
    expect(tabsController(router).state.value.tabs).toHaveLength(1)
  })

  it('opens the portal view in a tab with a double click, and keeps the page that was open', async () => {
    await start()
    await selectInExplorer()
    await page.getByRole('button', { name: 'SAP ERP' }).dblClick()
    await expect.poll(() => tabsController(router).state.value.tabs.map((tab) => tab.address)).toContain(`/portal/entities/${SAP}`)
    expect(tabsController(router).state.value.tabs.map((tab) => tab.address)).toContain('/portal')
    await expect.element(page.getByTestId('portal-entity-version')).toHaveTextContent('4')
    expect(INVENTORY_ID).toBeTruthy()
  })

  it('shows the page and the view side by side, beside the explorer and the properties panel', async () => {
    await start()
    await selectInExplorer()
    await page.getByRole('button', { name: 'SAP ERP' }).dblClick()
    await expect.poll(() => tabsController(router).state.value.tabs.length).toBe(2)
    const controller = tabsController(router)
    controller.move(controller.state.value.tabs.find((tab) => tab.address.startsWith('/portal/entities'))!.id, 1)
    await flushPromises()
    await expect.poll(() => document.querySelectorAll('[data-tab-page]').length).toBeGreaterThan(1)
    for (const id of ['panel-explorer', 'panel-properties', 'tab-bar-0', 'tab-bar-1']) {
      const box = document.querySelector(`[data-testid="${id}"]`)!.getBoundingClientRect()
      expect(box.width).toBeGreaterThan(0)
      expect(box.height).toBeGreaterThan(0)
    }
    expect(document.documentElement.scrollWidth).toBeLessThanOrEqual(document.documentElement.clientWidth)
  })
})
