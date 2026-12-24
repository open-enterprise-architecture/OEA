import ui from '@nuxt/ui/vue-plugin'
import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { announceObjectSaved } from '../../../shared/editing/objectSaved'
import { dashboardApi, FILLED_DASHBOARD, ME_MANAGER } from '../../../test/dashboards'
import { testRouter } from '../../../test/router'
import DashboardPage from './DashboardPage.vue'

// spec platform/main-window "Edit in the properties panel" AC7 (US-174, design D8): the page that holds exactly the version the panel saved
// from takes name and version over; a page on another version keeps its own, so that it cannot overwrite a change of someone else

enableAutoUnmount(afterEach)

async function open() {
  const fetchFn = dashboardApi({ me: ME_MANAGER, dashboards: [{ ...FILLED_DASHBOARD, canEdit: true }] })
  const router = testRouter()
  await router.push(`/dashboards/${FILLED_DASHBOARD.id}`)
  const wrapper = mount(DashboardPage, { props: { id: FILLED_DASHBOARD.id, fetchFn }, global: { plugins: [ui, router] }, attachTo: document.body })
  await flushPromises()
  vi.spyOn(wrapper.get('[data-testid="dashboard-grid"]').element, 'getBoundingClientRect').mockReturnValue({ width: 1188 } as DOMRect)
  return wrapper
}
const saved = (from: number) => announceObjectSaved({ kind: 'dashboard', id: FILLED_DASHBOARD.id, from, to: from + 1, name: 'Renamed in the panel', description: 'd' })

describe('DashboardPage after a save of the properties panel', () => {
  it('takes name over when it holds the version the panel started from', async () => {
    const wrapper = await open()
    saved(FILLED_DASHBOARD.version)
    await flushPromises()
    expect(wrapper.get('[data-testid="dashboard-title"]').text()).toBe('Renamed in the panel')
  })

  it('keeps its own name when it holds another version', async () => {
    const wrapper = await open()
    saved(FILLED_DASHBOARD.version + 5)
    await flushPromises()
    expect(wrapper.get('[data-testid="dashboard-title"]').text()).toBe(FILLED_DASHBOARD.name)
  })

  it('ignores a save of another dashboard', async () => {
    const wrapper = await open()
    announceObjectSaved({ kind: 'dashboard', id: 'other', from: FILLED_DASHBOARD.version, to: 9, name: 'X', description: '' })
    await flushPromises()
    expect(wrapper.get('[data-testid="dashboard-title"]').text()).toBe(FILLED_DASHBOARD.name)
  })
})
