import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { emitLive } from '../../../shared/live/live'
import { clearSelection } from '../../../shared/state/selection'
import { session } from '../../../shared/state/session'
import { DWH, SAP, sapDetails } from '../../../test/entityDetails'
import { INVENTORY_ID, ME_PORTAL_READER, PORTAL_DASHBOARDS } from '../../../test/portal'
import { portalFrameApi } from '../../../test/portalFrame'
import { PROCESS_ID, PROCESS_VIEW } from '../../../test/portalDiagram'
import { testRouter } from '../../../test/router'
import PortalProperties from './PortalProperties.vue'


// spec portal/portal-main-window "Properties of the selection in the portal" (US-175, design D5 of us-175-portal-frame)
const mounted: VueWrapper[] = []
const calls: string[] = []

async function mountPanel(subject: object, options: { fetchFn?: typeof fetch; visible?: boolean } = {}) {
  const router = testRouter()
  await router.push('/portal')
  const base = options.fetchFn ?? portalFrameApi()
  const counted = ((input: RequestInfo | URL, init?: RequestInit) => {
    const url = new URL(String(input instanceof Request ? input.url : input), 'http://localhost')
    calls.push(url.pathname + url.search)
    return base(input, init)
  }) as typeof fetch
  const wrapper = mount(PortalProperties, {
    props: { subject: subject as never, visible: options.visible ?? true, fetchFn: counted },
    global: { plugins: [ui, router] },
    attachTo: document.body,
  })
  mounted.push(wrapper)
  await flushPromises()
  return { wrapper, router }
}
const text = (wrapper: VueWrapper, id: string) => wrapper.get(`[data-testid="portal-properties-${id}"]`).text()

beforeEach(() => {
  calls.length = 0
  session.me = ME_PORTAL_READER as never
  clearSelection()
})
afterEach(() => {
  vi.useRealTimers()
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
  session.me = undefined
})

describe('PortalProperties', () => {
  it('shows an entity with its type, description and values, a restricted value as such, and reads only portal operations', async () => {
    const { wrapper } = await mountPanel({ kind: 'entity', entityId: SAP, name: 'SAP ERP' })
    expect(text(wrapper, 'kind')).toBe('Entity')
    expect(text(wrapper, 'name')).toBe('SAP ERP')
    expect(text(wrapper, 'metatype')).toBe('Application Component')
    expect(text(wrapper, 'description')).toBe('The enterprise resource planning system')
    expect(text(wrapper, 'value-Owner')).toBe('Finance')
    expect(wrapper.get('[data-testid="portal-properties-value-Cost center"]').text()).not.toContain('undefined')
    expect(calls).toEqual([`/api/v1/portal/entities/${SAP}`])
  })

  it('has no input and no action beyond "Open"', async () => {
    const { wrapper } = await mountPanel({ kind: 'entity', entityId: SAP, name: 'SAP ERP' })
    expect(wrapper.find('input, textarea, select').exists()).toBe(false)
    expect(wrapper.findAll('button').map((button) => button.attributes('data-testid'))).toEqual(['portal-properties-open'])
  })

  it('opens the portal view of the entity with "Open"', async () => {
    const { wrapper, router } = await mountPanel({ kind: 'entity', entityId: SAP, name: 'SAP ERP' })
    await wrapper.get('[data-testid="portal-properties-open"]').trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.fullPath).toBe(`/portal/entities/${SAP}`)
  })

  it('shows a catalog and a dashboard from the lists, a personal dashboard marked', async () => {
    const catalog = await mountPanel({ kind: 'catalog', id: INVENTORY_ID, name: 'Application Inventory' })
    expect(text(catalog.wrapper, 'kind')).toBe('Catalog')
    expect(text(catalog.wrapper, 'primary')).toBe('Application Component')
    const shared = PORTAL_DASHBOARDS.find((dashboard) => dashboard.scope !== 'personal')!
    const own = PORTAL_DASHBOARDS.find((dashboard) => dashboard.scope === 'personal')!
    const first = await mountPanel({ kind: 'dashboard', id: shared.id, name: shared.name })
    expect(text(first.wrapper, 'kind')).toBe('Dashboard')
    expect(first.wrapper.find('[data-testid="portal-properties-personal"]').exists()).toBe(false)
    const second = await mountPanel({ kind: 'dashboard', id: own.id, name: own.name })
    expect(second.wrapper.find('[data-testid="portal-properties-personal"]').exists()).toBe(true)
  })

  it('shows "not available" for an entity that is gone (404), and a failure for an error', async () => {
    const gone = await mountPanel({ kind: 'entity', entityId: 9999, name: 'Gone' })
    expect(gone.wrapper.find('[data-testid="portal-properties-gone"]').exists()).toBe(true)
    const failed = await mountPanel({ kind: 'entity', entityId: SAP, name: 'SAP ERP' }, { fetchFn: portalFrameApi({ failing: 'details' }) })
    expect(failed.wrapper.find('[data-testid="portal-properties-failed"]').exists()).toBe(true)
  })

  it.each([
    ['a change of a solution', { kind: 'entity', entityId: SAP, deltaId: 'x', name: 'SAP ERP' }],
    ['a solution', { kind: 'solution', id: 's', name: 'Cloud' }],
    ['an entity without ID', { kind: 'entity', name: 'Draft' }],
  ])('shows %s as not available and reads nothing', async (_name, subject) => {
    const { wrapper } = await mountPanel(subject)
    expect(wrapper.find('[data-testid="portal-properties-gone"]').exists()).toBe(true)
    expect(calls).toEqual([])
  })

  it('shows a diagram with its description and viewpoint and opens it, and an unknown one as not available', async () => {
    const fetchFn = portalFrameApi({ diagramViews: { [PROCESS_ID]: PROCESS_VIEW } })
    const { wrapper, router } = await mountPanel({ kind: 'diagram', id: PROCESS_ID, name: 'Order Process' }, { fetchFn })
    expect(text(wrapper, 'kind')).toBe('Diagram')
    expect(text(wrapper, 'name')).toBe('Order Process')
    expect(text(wrapper, 'description')).toBe('From the order to its acceptance')
    expect(text(wrapper, 'viewpoint')).toBe(PROCESS_VIEW.viewpoint.name)
    expect(calls).toEqual([`/api/v1/portal/diagrams/${PROCESS_ID}`])
    await wrapper.get('[data-testid="portal-properties-open"]').trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.path).toBe(`/portal/diagrams/${PROCESS_ID}`)
    const gone = await mountPanel({ kind: 'diagram', id: 'd', name: 'Landscape' })
    expect(gone.wrapper.find('[data-testid="portal-properties-gone"]').exists()).toBe(true)
  })

  it('reads nothing while collapsed, and once when it is shown', async () => {
    const { wrapper } = await mountPanel({ kind: 'entity', entityId: SAP, name: 'SAP ERP' }, { visible: false })
    expect(calls).toEqual([])
    await wrapper.setProps({ visible: true })
    await flushPromises()
    expect(calls).toHaveLength(1)
    expect(text(wrapper, 'name')).toBe('SAP ERP')
  })

  it('drops the answer that arrives after the panel was unmounted for another selection, and shows the newer one', async () => {
    const base = portalFrameApi()
    let release!: () => void
    const held = new Promise<void>((resolve) => (release = resolve))
    const slow = (async (input, init) => {
      if (String(input instanceof Request ? input.url : input).endsWith(`/portal/entities/${SAP}`)) await held
      return base(input, init)
    }) as typeof fetch
    const first = await mountPanel({ kind: 'entity', entityId: SAP, name: 'SAP ERP' }, { fetchFn: slow })
    first.wrapper.unmount()
    const second = await mountPanel({ kind: 'entity', entityId: DWH, name: 'DWH' }, { fetchFn: slow })
    release()
    await flushPromises()
    expect(text(second.wrapper, 'name')).toBe('DWH')
    expect(second.wrapper.text()).not.toContain('SAP ERP')
  })

  it('shows names as text, never as markup', async () => {
    const name = '<img src=x onerror=alert(1)>'
    const details = { [SAP]: sapDetails({ name, description: '<b>x</b>' }) }
    const { wrapper } = await mountPanel({ kind: 'entity', entityId: SAP, name }, { fetchFn: portalFrameApi({ details }) })
    expect(text(wrapper, 'name')).toBe(name)
    expect(wrapper.find('img, b').exists()).toBe(false)
  })

  it('reads again in the background for a hint of its entity, and not for another', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval', 'Date'] })
    await mountPanel({ kind: 'entity', entityId: SAP, name: 'SAP ERP' })
    emitLive({ type: 'changes', entities: [{ id: DWH, metatypeId: 'x' }], catalogs: [], dashboards: [], solutions: [], all: false })
    await vi.advanceTimersByTimeAsync(5000)
    expect(calls).toHaveLength(1)
    emitLive({ type: 'changes', entities: [{ id: SAP, metatypeId: 'x' }], catalogs: [], dashboards: [], solutions: [], all: false })
    await vi.advanceTimersByTimeAsync(400)
    await flushPromises()
    expect(calls).toHaveLength(2)
  })
})
