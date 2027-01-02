import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it } from 'vitest'
import { session } from '../../../shared/state/session'
import { ME_WITHOUT_ROLE } from '../../../test/catalogs'
import { ME_ARCHITECT, ME_PORTAL_READER, PORTAL_DASHBOARDS, portalApi, portalDashboardApi, SHARED_CATALOGS } from '../../../test/portal'
import { manyDiagrams } from '../../../test/portalDiagram'
import { testRouter } from '../../../test/router'
import PortalPage from './PortalPage.vue'

async function mountPage(fetchFn: typeof fetch) {
  const router = testRouter()
  await router.push('/portal')
  const wrapper = mount(PortalPage, { props: { fetchFn }, global: { plugins: [ui, router] } })
  await flushPromises()
  return { wrapper, router }
}

// spec portal/portal-catalogs "Portal pages"
describe('PortalPage', () => {
  beforeEach(() => {
    session.me = undefined
    session.loaded = false
  })

  it('lists the shared catalogs with their entity type as links into the portal', async () => {
    const { wrapper } = await mountPage(portalApi())
    const items = wrapper.findAll('[data-testid="portal-catalog-item"]')
    expect(items.map((item) => item.text())).toEqual([
      expect.stringContaining('Application Inventory'),
      expect.stringContaining('Compliance Overview'),
    ])
    expect(items[0]!.text()).toContain('Application Component')
    expect(items[0]!.attributes('href')).toBe(`/portal/catalogs/${SHARED_CATALOGS[0]!.id}`)
  })

  it('lists the same shared catalogs for an architect', async () => {
    const { wrapper } = await mountPage(portalApi(undefined, { me: ME_ARCHITECT }))
    expect(wrapper.findAll('[data-testid="portal-catalog-item"]')).toHaveLength(2)
  })

  it('shows an empty state without shared catalogs', async () => {
    const { wrapper } = await mountPage(portalApi(undefined, { catalogs: [] }))
    expect(wrapper.find('[data-testid="portal-empty"]').text()).toContain('No shared catalogs yet')
  })

  it('shows an error when the catalogs cannot be loaded', async () => {
    const { wrapper } = await mountPage(portalApi(undefined, { failing: true }))
    expect(wrapper.get('[data-testid="portal-failure"]').text()).toContain('The shared catalogs could not be loaded.')
  })

  it('tells a session without portal:read that it has no access', async () => {
    const recorded: string[] = []
    const { wrapper } = await mountPage(portalApi(undefined, { me: ME_WITHOUT_ROLE, recorded }))
    expect(wrapper.find('[data-testid="no-portal-access"]').exists()).toBe(true)
    expect(recorded).not.toContain('/api/v1/portal/catalogs')
  })

  it('keeps the portal reader on the portal', async () => {
    const { router } = await mountPage(portalApi(undefined, { me: ME_PORTAL_READER }))
    expect(router.currentRoute.value.path).toBe('/portal')
  })

  // spec portal/portal-dashboards "Dashboards on the portal pages"
  describe('section "Dashboards"', () => {
    it('lists the dashboards with the badge "Personal" on personal ones, as links into the portal', async () => {
      const { wrapper } = await mountPage(portalDashboardApi())
      const items = wrapper.findAll('[data-testid="portal-dashboard-item"]')
      expect(items).toHaveLength(PORTAL_DASHBOARDS.length)
      expect(items[0]!.text()).toContain(PORTAL_DASHBOARDS[0]!.name)
      expect(items[0]!.attributes('href')).toBe(`/portal/dashboards/${PORTAL_DASHBOARDS[0]!.id}`)
      expect(items[0]!.find('[data-testid="portal-dashboard-badge"]').exists()).toBe(false)
      expect(items[0]!.get('[data-testid="portal-dashboard-widget-count"]').text()).toBe('2 widgets')
      const personal = items[2]!
      expect(personal.text()).toContain('My analysis')
      expect(personal.get('[data-testid="portal-dashboard-badge"]').text()).toBe('Personal')
    })

    it('shows "No dashboards yet." without dashboards, next to the catalogs', async () => {
      const { wrapper } = await mountPage(portalDashboardApi({ dashboards: [] }))
      expect(wrapper.get('[data-testid="portal-dashboards-empty"]').text()).toContain('No dashboards yet.')
      expect(wrapper.findAll('[data-testid="portal-catalog-item"]')).toHaveLength(2)
    })

    it('keeps the catalogs when the dashboards cannot be loaded', async () => {
      const { wrapper } = await mountPage(portalDashboardApi({ failingDashboards: true }))
      expect(wrapper.get('[data-testid="portal-dashboards-failure"]').text()).toContain('The dashboards could not be loaded.')
      expect(wrapper.find('[data-testid="portal-failure"]').exists()).toBe(false)
      expect(wrapper.findAll('[data-testid="portal-catalog-item"]')).toHaveLength(2)
    })

    it('keeps the dashboards when the catalogs cannot be loaded', async () => {
      const { wrapper } = await mountPage(portalDashboardApi({ failingCatalogs: true }))
      expect(wrapper.get('[data-testid="portal-failure"]').text()).toContain('The shared catalogs could not be loaded.')
      expect(wrapper.find('[data-testid="portal-catalog-item"]').exists()).toBe(false)
      expect(wrapper.findAll('[data-testid="portal-dashboard-item"]')).toHaveLength(PORTAL_DASHBOARDS.length)
      expect(wrapper.find('[data-testid="portal-dashboards-failure"]').exists()).toBe(false)
    })

    it('reads no dashboards for a session without portal:read', async () => {
      const recorded: string[] = []
      const { wrapper } = await mountPage(portalDashboardApi({ me: ME_WITHOUT_ROLE, recorded }))
      expect(wrapper.find('[data-testid="no-portal-access"]').exists()).toBe(true)
      expect(wrapper.find('[data-testid="portal-dashboard-list"]').exists()).toBe(false)
      expect(recorded).not.toContain('/api/v1/portal/dashboards')
    })
  })

  // spec portal/portal-diagrams "Diagrams on the portal pages" (US-187)
  describe('section "Diagrams"', () => {
    it('lists the diagrams with their viewpoint as links into the portal, and "Load more" from the 51st on', async () => {
      const { wrapper } = await mountPage(portalDashboardApi({ diagrams: manyDiagrams(51) }))
      const items = () => wrapper.findAll('[data-testid="portal-diagram-item"]')
      expect(items()).toHaveLength(50)
      expect(items()[0]!.text()).toBe('Diagram 001Landscape')
      expect(items()[0]!.attributes('href')).toBe(`/portal/diagrams/${manyDiagrams(1)[0]!.id}`)
      await wrapper.get('[data-testid="portal-diagrams-load-more"]').trigger('click')
      await flushPromises()
      expect(items()).toHaveLength(51)
      expect(wrapper.find('[data-testid="portal-diagrams-load-more"]').exists()).toBe(false)
    })

    it('offers no "Load more" with exactly 50 and shows "No diagrams yet." with none', async () => {
      const full = await mountPage(portalDashboardApi({ diagrams: manyDiagrams(50) }))
      expect(full.wrapper.find('[data-testid="portal-diagrams-load-more"]').exists()).toBe(false)
      const empty = await mountPage(portalDashboardApi())
      expect(empty.wrapper.get('[data-testid="portal-diagrams-empty"]').text()).toContain('No diagrams yet.')
    })

    it('keeps what is shown when a read fails', async () => {
      const first = await mountPage(portalDashboardApi({ failingDiagramsFrom: 1 }))
      expect(first.wrapper.get('[data-testid="portal-diagrams-failure"]').text()).toBe('The diagrams could not be loaded.')
      expect(first.wrapper.findAll('[data-testid="portal-catalog-item"]')).toHaveLength(2)
      const more = await mountPage(portalDashboardApi({ diagrams: manyDiagrams(51), failingDiagramsFrom: 2 }))
      await more.wrapper.get('[data-testid="portal-diagrams-load-more"]').trigger('click')
      await flushPromises()
      expect(more.wrapper.find('[data-testid="portal-diagrams-failure"]').exists()).toBe(true)
      expect(more.wrapper.findAll('[data-testid="portal-diagram-item"]')).toHaveLength(50)
    })
  })
})
