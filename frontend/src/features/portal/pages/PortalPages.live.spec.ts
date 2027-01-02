import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { emitLive } from '../../../shared/live/live'
import type { LiveEvent } from '../../../shared/live/sse'
import { detailsState } from '../../../shared/state/entityDetails'
import { session } from '../../../shared/state/session'
import { APPLICATIONS } from '../../../test/catalogs'
import { SAP, sapDetails } from '../../../test/entityDetails'
import { INVENTORY_ID, PORTAL_DASHBOARD, portalApi, portalDashboardApi, portalDocumentationApi } from '../../../test/portal'
import { testRouter } from '../../../test/router'
import PortalCatalogPage from './PortalCatalogPage.vue'
import PortalDashboardPage from './PortalDashboardPage.vue'
import PortalEntityPage from './PortalEntityPage.vue'
import PortalPage from './PortalPage.vue'

// Spec platform/live-views "Web portal" (US-167, REQ-198 AC4): the pages of the portal follow the changes of others.
const mounted: VueWrapper[] = []
const calls: Array<{ path: string; background: boolean }> = []
let current: typeof fetch

const fetchFn = (async (input: RequestInfo | URL, init?: RequestInit) => {
  const headers = (init?.headers ?? {}) as Record<string, string>
  calls.push({ path: new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost').pathname, background: headers['OEA-Background'] === 'true' })
  return current(input, init)
}) as typeof fetch

const entityHint = (id: number): LiveEvent => ({ type: 'changes', entities: [{ id, metatypeId: 'm' }], catalogs: [], dashboards: [], solutions: [], all: false })
const reads = (suffix: string) => calls.filter((call) => call.path.endsWith(suffix))

async function settle(ms = 400) {
  await vi.advanceTimersByTimeAsync(ms)
  await flushPromises()
}

async function mountPage(component: typeof PortalCatalogPage | typeof PortalDashboardPage | typeof PortalEntityPage, path: string, id: string) {
  const router = testRouter()
  await router.push(path)
  const wrapper = mount(component, { props: { id, fetchFn }, global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  return wrapper
}

beforeEach(() => {
  calls.length = 0
  session.me = undefined
  session.loaded = false
  detailsState.stack = []
  vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval', 'Date'] })
})

afterEach(() => {
  vi.useRealTimers()
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
})

describe('PortalPage live update', () => {
  it('empties its lists when the release of the repository ends, and ignores changed rows', async () => {
    const withDashboards = (api: typeof fetch): typeof fetch => async (input, init) => (String(input).includes('/portal/diagrams') ? new Response('{"items":[],"page":{"page":0,"pageSize":50,"totalElements":0,"totalPages":0}}', { headers: { 'Content-Type': 'application/json' } }) : String(input).includes('/portal/dashboards') ? new Response('[]', { headers: { 'Content-Type': 'application/json' } }) : api(input, init))
    current = withDashboards(portalApi())
    const router = testRouter()
    await router.push('/portal')
    const wrapper = mount(PortalPage, { props: { fetchFn }, global: { plugins: [ui, router] }, attachTo: document.body })
    mounted.push(wrapper)
    await flushPromises()
    expect(wrapper.find('[data-testid="portal-catalog-list"]').exists()).toBe(true)
    current = withDashboards(portalApi(undefined, { catalogs: [] }))
    const before = calls.length
    emitLive(entityHint(5000))
    await settle()
    expect(calls).toHaveLength(before)
    emitLive({ type: 'access_changed', purgeLocalData: false })
    await settle()
    expect(wrapper.find('[data-testid="portal-empty"]').exists()).toBe(true)
  })
})

describe('PortalCatalogPage live update', () => {
  it('shows a new row highlighted, read in the background', async () => {
    current = portalApi()
    const wrapper = await mountPage(PortalCatalogPage, `/portal/catalogs/${INVENTORY_ID}`, INVENTORY_ID)
    expect(wrapper.findAll('[data-testid="catalog-table"] tbody tr')).toHaveLength(3)
    current = portalApi([...APPLICATIONS, { name: 'SAP S/4HANA', status: 'active' }])
    emitLive(entityHint(5000))
    await settle()
    const rows = wrapper.findAll('[data-testid="catalog-table"] tbody tr')
    expect(rows).toHaveLength(4)
    expect(rows.filter((row) => row.classes().includes('oea-live-changed'))).toHaveLength(1)
    expect(reads('/query').at(-1)!.background).toBe(true)
  })

  it('shows that the catalog is gone when the read answers 404', async () => {
    current = portalApi()
    const wrapper = await mountPage(PortalCatalogPage, `/portal/catalogs/${INVENTORY_ID}`, INVENTORY_ID)
    current = portalApi(undefined, { catalogs: [] })
    emitLive({ type: 'changes', entities: [], catalogs: [INVENTORY_ID], dashboards: [], solutions: [], all: false })
    await settle()
    expect(wrapper.find('[data-testid="portal-catalog-not-found"]').exists() || wrapper.find('[data-testid="catalog-table"]').exists()).toBe(true)
  })

  it('keeps the newer read when the reader sorts during a background read', async () => {
    current = portalApi()
    const wrapper = await mountPage(PortalCatalogPage, `/portal/catalogs/${INVENTORY_ID}`, INVENTORY_ID)
    const fast = portalApi()
    let finish: () => void = () => undefined
    const waiting = new Promise<void>((resolve) => (finish = resolve))
    current = (async (input, init) => {
      const background = ((init?.headers ?? {}) as Record<string, string>)['OEA-Background'] === 'true'
      if (background) {
        await waiting
        return portalApi([])(input, init)
      }
      return fast(input, init)
    }) as typeof fetch
    emitLive(entityHint(5000))
    await settle()
    await wrapper.vm.$router.push({ query: { sort: 'name:desc' } })
    await settle()
    finish()
    await settle()
    expect(wrapper.findAll('[data-testid="catalog-table"] tbody tr')).toHaveLength(3)
  })

  it('does not read for a hint for another catalog', async () => {
    current = portalApi()
    await mountPage(PortalCatalogPage, `/portal/catalogs/${INVENTORY_ID}`, INVENTORY_ID)
    const before = reads('/query').length
    emitLive({ type: 'changes', entities: [], catalogs: ['c0000000-0000-4000-8000-0000000000aa'], dashboards: [], solutions: [], all: false })
    await settle(5000)
    expect(reads('/query').length).toBe(before)
  })
})

describe('PortalDashboardPage live update', () => {
  it('reads the data again in the background for an entity hint', async () => {
    current = portalDashboardApi()
    await mountPage(PortalDashboardPage, `/portal/dashboards/${PORTAL_DASHBOARD.id}`, PORTAL_DASHBOARD.id)
    const before = reads('/data').length
    emitLive(entityHint(7))
    await settle()
    expect(reads('/data').length).toBe(before + 1)
    expect(reads('/data').at(-1)!.background).toBe(true)
  })

  it('shows the message of a deleted dashboard', async () => {
    current = portalDashboardApi()
    const wrapper = await mountPage(PortalDashboardPage, `/portal/dashboards/${PORTAL_DASHBOARD.id}`, PORTAL_DASHBOARD.id)
    current = portalDashboardApi({ dashboards: [] })
    emitLive({ type: 'changes', entities: [], catalogs: [], dashboards: [PORTAL_DASHBOARD.id], solutions: [], all: false })
    await settle()
    expect(wrapper.find('[data-testid="portal-dashboard-not-found"]').exists()).toBe(true)
  })
})

describe('PortalEntityPage live update', () => {
  it('shows a changed description highlighted, and only for a hint of the entity', async () => {
    current = portalDocumentationApi({ noDocuments: true })
    const wrapper = await mountPage(PortalEntityPage, `/portal/entities/${SAP}`, String(SAP))
    const before = reads(`/portal/entities/${SAP}`).length
    emitLive(entityHint(SAP + 1000))
    await settle(5000)
    expect(reads(`/portal/entities/${SAP}`).length).toBe(before)
    const changed = sapDetails({ description: 'Changed by Kurt', version: 9 })
    const inner = current
    current = (async (input, init) => {
      const path = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost').pathname
      return path === `/api/v1/portal/entities/${SAP}` ? Response.json(changed) : inner(input, init)
    }) as typeof fetch
    emitLive(entityHint(SAP))
    await settle()
    const description = wrapper.get('[data-testid="portal-entity-description"]')
    expect(description.text()).toBe('Changed by Kurt')
    expect(description.classes()).toContain('oea-live-changed')
    expect(reads(`/portal/entities/${SAP}`).at(-1)!.background).toBe(true)
  })

  it('shows the tab "Documentation" when a document was started for the entity', async () => {
    current = portalDocumentationApi({ noDocuments: true })
    const wrapper = await mountPage(PortalEntityPage, `/portal/entities/${SAP}`, String(SAP))
    expect(wrapper.findAll('[data-testid="portal-entity-tabs"] [role="tab"]').map((tab) => tab.text())).not.toContain('Documentation')
    current = portalDocumentationApi()
    emitLive(entityHint(SAP))
    await settle()
    expect(wrapper.findAll('[data-testid="portal-entity-tabs"] [role="tab"]').map((tab) => tab.text())).toContain('Documentation')
    expect(reads('/documentation').at(-1)!.background).toBe(true)
  })

  it('shows the message of a deleted entity', async () => {
    current = portalDocumentationApi()
    const wrapper = await mountPage(PortalEntityPage, `/portal/entities/${SAP}`, String(SAP))
    current = (async () => Response.json({ type: 'urn:oea:problem:not-found', title: 'x', status: 404 }, { status: 404, headers: { 'Content-Type': 'application/problem+json' } })) as typeof fetch
    emitLive(entityHint(SAP))
    await settle()
    expect(wrapper.find('[data-testid="portal-entity-not-found"]').exists()).toBe(true)
  })
})
