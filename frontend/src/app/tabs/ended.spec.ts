import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'
import { createMemoryHistory, createRouter, type Router } from 'vue-router'
import DashboardPage from '../../features/dashboard/pages/DashboardPage.vue'
import DashboardsPage from '../../features/dashboard/pages/DashboardsPage.vue'
import type { Me } from '../../shared/api/session'
import { clearBrowser, clearTree } from '../../shared/state/navigation'
import { session } from '../../shared/state/session'
import { dashboard, dashboardApi, FILLED_DASHBOARD, ME_MANAGER } from '../../test/dashboards'
import { ME_TREE_READER, navigationApi } from '../../test/navigation'
import MainWindow from '../MainWindow.vue'
import { tabsController } from './tabController'

// design D2 of us-173-work-area-tabs, "pages that have ended" through real pages: a deleted dashboard leaves no tab of its own, whether the
// list is open in another tab (that tab is activated and the ended one closes) or not (the tab shows the list)
vi.mock('../../features/dashboard/state/chartRuntime', () => ({
  createChart: () => ({ setOption: () => undefined, resize: () => undefined, dispose: () => undefined }),
  encodeHTML: (text: string) => text,
}))

const wrappers: VueWrapper[] = []
let router: Router
const placeholder = defineComponent({ setup: () => () => h('div') })
const addresses = () => tabsController(router).state.value.tabs.map((tab) => tab.address)
const activeAddress = () => {
  const state = tabsController(router).state.value
  return state.tabs.find((tab) => tab.id === state.active[state.activeSide])?.address
}

function withoutDetails(fetchFn: typeof fetch): typeof fetch {
  return ((input, init) => {
    const url = typeof input === 'string' ? input : input instanceof URL ? input.href : input.url
    if (url.endsWith('/details')) return Promise.resolve(new Response(JSON.stringify({ type: 'urn:oea:problem:x', status: 404 }), { status: 404, headers: { 'Content-Type': 'application/json' } }))
    return fetchFn(input, init)
  }) as typeof fetch
}

async function start(openFirst: string[]) {
  sessionStorage.clear()
  const fetchFn = dashboardApi({ me: ME_MANAGER, dashboards: [FILLED_DASHBOARD, dashboard({ id: 'd0000000-0000-4000-8000-000000000009', name: 'Security Posture' })] })
  router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/', component: placeholder },
      { path: '/dashboards', component: DashboardsPage, props: { fetchFn }, meta: { title: 'dashboards.title' } },
      { path: '/dashboards/:id', component: DashboardPage, props: (route) => ({ id: route.params.id, fetchFn }) },
      { path: '/login', component: placeholder },
    ],
  })
  session.me = { ...ME_MANAGER, ...ME_TREE_READER } as unknown as Me
  session.loaded = true
  await router.push(openFirst[0]!)
  const wrapper = mount(MainWindow, { props: { fetchFn: withoutDetails(navigationApi({})) }, global: { plugins: [ui, router] }, attachTo: document.body })
  wrappers.push(wrapper)
  await flushPromises()
  for (const path of openFirst.slice(1)) {
    await router.push(path)
    await flushPromises()
  }
  return wrapper
}

afterEach(() => {
  wrappers.splice(0).forEach((wrapper) => wrapper.unmount())
  sessionStorage.clear()
  document.body.innerHTML = ''
  clearBrowser()
  clearTree()
  session.me = undefined
})

async function deleteDashboard(wrapper: VueWrapper) {
  await wrapper.get('[data-testid="edit-dashboard"]').trigger('click')
  await wrapper.get('[data-testid="delete-dashboard"]').trigger('click')
  await flushPromises()
  document.querySelector<HTMLElement>('[data-testid="confirm-submit"]')!.click()
  await flushPromises()
  await flushPromises()
}

describe('a deleted dashboard', () => {
  it('leaves no tab of its own when the list is not open: its tab shows the list', async () => {
    const wrapper = await start(['/dashboards/' + FILLED_DASHBOARD.id])
    await vi.waitFor(() => expect(wrapper.find('[data-testid="dashboard-grid"], [data-testid="edit-dashboard"]').exists()).toBe(true))
    expect(addresses()).toEqual([`/dashboards/${FILLED_DASHBOARD.id}`])
    await deleteDashboard(wrapper)
    expect(addresses()).toEqual(['/dashboards'])
    expect(activeAddress()).toBe('/dashboards')
  })

  it('leaves no tab of its own when the list is open: the list tab is active and the ended one is closed', async () => {
    const wrapper = await start(['/dashboards', `/dashboards/${FILLED_DASHBOARD.id}`])
    await vi.waitFor(() => expect(wrapper.find('[data-testid="edit-dashboard"]').exists()).toBe(true))
    expect(addresses()).toEqual(['/dashboards', `/dashboards/${FILLED_DASHBOARD.id}`])
    await deleteDashboard(wrapper)
    expect(addresses()).toEqual(['/dashboards'])
    expect(activeAddress()).toBe('/dashboards')
  })

  it('does not affect the tab of another dashboard that is open at the same time', async () => {
    const other = 'd0000000-0000-4000-8000-000000000009'
    const wrapper = await start([`/dashboards/${FILLED_DASHBOARD.id}`, `/dashboards/${other}`])
    expect(addresses()).toEqual([`/dashboards/${FILLED_DASHBOARD.id}`, `/dashboards/${other}`])
    await router.push(`/dashboards/${FILLED_DASHBOARD.id}`)
    await flushPromises()
    await vi.waitFor(() => expect(wrapper.findAll('[data-testid="edit-dashboard"]').length).toBeGreaterThan(0))
    // each page shows its own dashboard
    const titles = wrapper.findAll('[data-testid="dashboard-title"]').map((title) => title.text())
    expect(titles).toEqual(expect.arrayContaining([FILLED_DASHBOARD.name, 'Security Posture']))
    expect(new Set(titles).size).toBe(titles.length)
  })
})
