import ui from '@nuxt/ui/vue-plugin'
import { enableAutoUnmount, flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { DashboardConfig } from '../api/dashboards'
import PlaceInNavigation from '../../../shared/components/PlaceInNavigation.vue'
import { dashboardApi, EMPTY_DASHBOARD, FILLED_DASHBOARD, ME_ADMIN, ME_MANAGER, ME_READER, PERSONAL_DASHBOARD } from '../../../test/dashboards'
import { testRouter } from '../../../test/router'
import DashboardPage from './DashboardPage.vue'

// ECharts draws in the browser; the stories show the charts
vi.mock('../state/chartRuntime', () => ({
  createChart: () => ({ setOption: () => undefined, resize: () => undefined, dispose: () => undefined }),
  encodeHTML: (text: string) => text,
}))

afterEach(() => {
  document.body.innerHTML = ''
})
// registered last, so that it runs first: the pages go before the document is emptied
enableAutoUnmount(afterEach)

type Me = typeof ME_MANAGER

const grant = (base: Me, ...permissions: string[]): Me => ({ ...base, permissions: [...base.permissions, ...permissions.map((permission) => ({ permission, grantedBy: [] }))] })
const revoke = (base: Me, permission: string): Me => ({ ...base, permissions: base.permissions.filter((entry) => entry.permission !== permission) })

async function open(me: Me, config: DashboardConfig): Promise<VueWrapper> {
  const router = testRouter()
  await router.push(`/dashboards/${config.id}`)
  const fetchFn = dashboardApi({ me, dashboards: [config] })
  const wrapper = mount(DashboardPage, { props: { id: config.id, fetchFn }, global: { plugins: [ui, router] }, attachTo: document.body })
  await flushPromises()
  return wrapper
}

const placement = (wrapper: VueWrapper) => wrapper.findComponent(PlaceInNavigation)

// spec navigation/navigation-tree "Place a dashboard" (US-176, design D3 of us-176-dashboards-in-explorer)
describe('DashboardPage place in navigation', () => {
  it('offers "Place in navigation" with viewpoint:manage and entity:read, also outside the edit mode', async () => {
    const wrapper = await open(grant(ME_MANAGER, 'viewpoint:manage'), { ...FILLED_DASHBOARD, widgets: [] })
    expect(wrapper.find('[data-testid="save-dashboard"]').exists()).toBe(false)
    expect(placement(wrapper).props('placement')).toEqual({ itemType: 'dashboard', referenceId: FILLED_DASHBOARD.id, name: FILLED_DASHBOARD.name })
  })

  it('offers it to a person who cannot change the dashboard, without any edit button', async () => {
    const wrapper = await open(grant(ME_READER, 'viewpoint:manage'), { ...EMPTY_DASHBOARD, canEdit: false })
    expect(placement(wrapper).exists()).toBe(true)
    expect(wrapper.find('[data-testid="edit-dashboard"]').exists()).toBe(false)
  })

  it('does not offer it without viewpoint:manage, and still offers the edit button', async () => {
    const wrapper = await open(ME_MANAGER, EMPTY_DASHBOARD)
    expect(placement(wrapper).exists()).toBe(false)
    expect(wrapper.find('[data-testid="edit-dashboard"]').exists()).toBe(true)
  })

  it('does not offer it without entity:read', async () => {
    const wrapper = await open(revoke(grant(ME_MANAGER, 'viewpoint:manage'), 'entity:read'), EMPTY_DASHBOARD)
    expect(placement(wrapper).exists()).toBe(false)
  })

  it('does not offer it for the personal dashboard of another person, also not to an administrator', async () => {
    const wrapper = await open(grant(ME_ADMIN, 'viewpoint:manage'), { ...PERSONAL_DASHBOARD, widgets: [], canEdit: false })
    expect(wrapper.find('[data-testid="dashboard-foreign"]').exists()).toBe(true)
    expect(placement(wrapper).exists()).toBe(false)
  })

  it('offers it for the own personal dashboard', async () => {
    const wrapper = await open(grant(ME_READER, 'viewpoint:manage'), { ...PERSONAL_DASHBOARD, widgets: [] })
    expect(placement(wrapper).exists()).toBe(true)
  })
})
