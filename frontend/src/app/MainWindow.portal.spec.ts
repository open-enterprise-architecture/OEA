import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { closeOverlay, measureWindow, setCollapsed, setWidth } from '../shared/layout/panelLayout'
import { knownPrincipal } from '../shared/state/principal'
import { clearBrowser, clearTree, sidebarTab } from '../shared/state/navigation'
import { clearSelection, selectionState } from '../shared/state/selection'
import { session } from '../shared/state/session'
import { ME_AUDITOR, ME_PORTAL_AUDITOR } from '../test/auditLog'
import { ME_TREE_MANAGER } from '../test/navigation'
import { ME_PORTAL_READER, INVENTORY_ID } from '../test/portal'
import { portalFrameApi } from '../test/portalFrame'
import { testRouter } from '../test/router'
import MainWindow from './MainWindow.vue'

// spec portal/portal-main-window "Frame of the portal" and "Nothing beyond the portal" (US-175, design D3 and D7 of us-175-portal-frame):
// the whole frame for a reader with `portal:read` only calls no operation of the client, and one person's selection is not another's
const mounted: VueWrapper[] = []

async function windowFor(me: unknown, fetchFn: typeof fetch, path = '/portal') {
  session.me = me as never
  session.loaded = true
  const router = testRouter()
  await router.push(path)
  const wrapper = mount(MainWindow, { props: { fetchFn }, global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  return { wrapper, router }
}

beforeEach(() => {
  localStorage.clear()
  sessionStorage.clear()
  clearTree()
  clearBrowser()
  clearSelection()
  knownPrincipal.key = `frame-${Math.random()}`
  setWidth('explorer', 288)
  setWidth('properties', 320)
  setCollapsed('explorer', false)
  setCollapsed('properties', false)
  closeOverlay()
  measureWindow()
})
afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
  session.me = undefined
  session.loaded = false
})

describe('the frame of a reader of the portal', () => {
  it('calls only operations the permission portal:read allows, through the explorer, a selection, the properties panel and a view', async () => {
    const refused: string[] = []
    const { wrapper, router } = await windowFor(ME_PORTAL_READER, portalFrameApi({ refused }))
    // the explorer: both tabs, a catalog expanded, an entity selected, then opened
    await wrapper.get('[data-category="catalogs"] [data-testid="portal-toggle"]').trigger('click')
    await wrapper.get(`[data-catalog-id="${INVENTORY_ID}"] [data-testid="portal-catalog-toggle"]`).trigger('click')
    await flushPromises()
    const entity = wrapper.findAll('[data-testid="portal-entity-link"]')[0]!
    await entity.trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-testid="portal-properties-name"]').text()).toBe('SAP ERP')
    await entity.trigger('dblclick')
    await flushPromises()
    expect(router.currentRoute.value.fullPath).toBe('/portal/entities/101')
    await router.push('/portal')
    await flushPromises()
    expect(refused).toEqual([])
  })

  it('shows the tab with the navigation tree, which calls only the portal tree', async () => {
    const refused: string[] = []
    const recorded: string[] = []
    sidebarTab.value = 'tree'
    const { wrapper } = await windowFor(ME_PORTAL_READER, portalFrameApi({ refused, recorded }))
    expect(wrapper.find('[data-testid="portal-tree"]').exists()).toBe(true)
    expect(recorded).toContain('/api/v1/portal/tree')
    expect(refused).toEqual([])
    expect(recorded.filter((path) => path.startsWith('/api/v1/') && !path.startsWith('/api/v1/portal/') && path !== '/api/v1/me').filter((path) => !path.includes('i18n') && !path.includes('events') && !path.includes('/me/notifications'))).toEqual([])
  })

  it('does not show the selection of another person who used the same browser tab before', async () => {
    const first = await windowFor(ME_TREE_MANAGER, portalFrameApi({ me: ME_TREE_MANAGER }))
    first.wrapper.unmount()
    mounted.splice(0)
    expect(selectionState.current).toBeUndefined()
    const second = await windowFor(ME_PORTAL_READER, portalFrameApi())
    expect(second.wrapper.find('[data-testid="properties-nothing"]').exists()).toBe(true)
    expect(second.wrapper.text()).not.toContain('Kurt')
  })
})

// design D6 of us-182-read-audit-log: the audit log is reached from the menu in the client and in the portal; a session with the role
// Auditor only gets the page without the frame
describe('the audit log for a reader of the portal and for an auditor', () => {
  it('opens in the portal frame for a reader of the portal who holds audit:read, from the menu', async () => {
    const { wrapper, router } = await windowFor(ME_PORTAL_AUDITOR, portalFrameApi({ me: ME_PORTAL_AUDITOR }), '/portal')
    expect(wrapper.find('[data-testid="app-sidebar"]').exists()).toBe(true)
    await wrapper.get('[data-testid="menu-administration"]').trigger('click')
    await flushPromises()
    const entry = document.body.querySelector('[data-testid="header-audit-log"]') as HTMLElement
    expect(entry).not.toBeNull()
    entry.click()
    await flushPromises()
    expect(router.currentRoute.value.fullPath).toBe('/admin/audit-log')
    expect(wrapper.find('[data-testid="app-sidebar"]').exists()).toBe(true)
  })

  it('shows the page without the frame for a session whose only permission is audit:read, and the menu offers it', async () => {
    const { wrapper, router } = await windowFor(ME_AUDITOR, portalFrameApi({ me: ME_AUDITOR }), '/admin/audit-log')
    expect(router.currentRoute.value.fullPath).toBe('/admin/audit-log')
    expect(wrapper.find('[data-testid="app-sidebar"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="work-area"]').exists()).toBe(true)
    await wrapper.get('[data-testid="menu-administration"]').trigger('click')
    await flushPromises()
    expect(document.body.querySelector('[data-testid="header-audit-log"]')).not.toBeNull()
  })
})
