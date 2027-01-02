import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { measureWindow, setCollapsed } from '../../../shared/layout/panelLayout'
import { emitLive } from '../../../shared/live/live'
import type { LiveEvent } from '../../../shared/live/sse'
import { knownPrincipal } from '../../../shared/state/principal'
import { clearSelection, selectionState } from '../../../shared/state/selection'
import { session } from '../../../shared/state/session'
import { INVENTORY_ID, ME_PORTAL_READER, PORTAL_DASHBOARDS, SHARED_CATALOGS } from '../../../test/portal'
import { FRAME_ENTITIES, portalFrameApi } from '../../../test/portalFrame'
import { manyDiagrams } from '../../../test/portalDiagram'
import { testRouter } from '../../../test/router'
import PortalBrowser from './PortalBrowser.vue'

// spec portal/portal-main-window "Explorer of the portal" (US-175, design D4 of us-175-portal-frame)
const mounted: VueWrapper[] = []
const calls: { path: string; background: boolean }[] = []
let person = 0

function wrap(fetchFn: typeof fetch): typeof fetch {
  return (async (input: RequestInfo | URL, init?: RequestInit) => {
    const headers = (init?.headers ?? {}) as Record<string, string>
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    calls.push({ path: url.pathname + url.search, background: headers['OEA-Background'] === 'true' })
    return fetchFn(input, init)
  }) as typeof fetch
}

async function mountBrowser(fetchFn: typeof fetch = portalFrameApi()) {
  const router = testRouter()
  await router.push('/portal')
  const wrapper = mount(PortalBrowser, { props: { fetchFn: wrap(fetchFn) }, global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  return { wrapper, router }
}

const label = (wrapper: VueWrapper, category: 'catalogs' | 'diagrams' | 'dashboards') => wrapper.get(`[data-category="${category}"] [data-testid="portal-category-label"]`)
const toggle = (wrapper: VueWrapper, category: 'catalogs' | 'diagrams' | 'dashboards') => wrapper.get(`[data-category="${category}"] [data-testid="portal-toggle"]`)
const entityNames = (wrapper: VueWrapper) => wrapper.findAll('[data-testid="portal-entity-link"]').map((entity) => entity.text())
const hint = (overrides: Partial<Extract<LiveEvent, { type: 'changes' }>>): LiveEvent => ({ type: 'changes', entities: [], catalogs: [], dashboards: [], solutions: [], all: false, ...overrides })
const reads = (part: string) => calls.filter((call) => call.path.includes(part))

async function settle(ms = 400) {
  await vi.advanceTimersByTimeAsync(ms)
  await flushPromises()
}

beforeEach(() => {
  calls.length = 0
  person += 1
  knownPrincipal.key = `explorer-${person}`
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

describe('PortalBrowser', () => {
  it('shows the categories with their numbers: two shared catalogs, and the dashboards of the reader', async () => {
    const { wrapper } = await mountBrowser()
    expect(label(wrapper, 'catalogs').text()).toBe(`Catalogs (${SHARED_CATALOGS.length})`)
    expect(label(wrapper, 'dashboards').text()).toBe(`Dashboards (${PORTAL_DASHBOARDS.length})`)
    expect(wrapper.find('[data-testid="portal-catalog"]').exists()).toBe(false)
    expect(calls.every((call) => !call.path.includes('/entities'))).toBe(true)
  })

  it('greys out an empty category and does not expand it', async () => {
    const { wrapper } = await mountBrowser(portalFrameApi({ dashboards: [] }))
    const empty = label(wrapper, 'dashboards')
    expect(empty.text()).toBe('Dashboards (0)')
    expect(empty.attributes('data-empty')).toBe('true')
    await empty.trigger('click')
    expect(wrapper.find('[data-category="dashboards"] [role="group"]').exists()).toBe(false)
    expect(wrapper.get('[data-category="dashboards"]').attributes('aria-expanded')).toBeUndefined()
  })

  it('expands the catalogs, lists them and reads no entity before a catalog is expanded', async () => {
    const { wrapper } = await mountBrowser()
    await toggle(wrapper, 'catalogs').trigger('click')
    expect(wrapper.findAll('[data-testid="portal-catalog-link"]').map((link) => link.text())).toEqual(SHARED_CATALOGS.map((catalog) => catalog.name))
    expect(wrapper.get('[data-category="catalogs"]').attributes('aria-expanded')).toBe('true')
    expect(reads('/entities')).toHaveLength(0)
    await wrapper.get(`[data-catalog-id="${INVENTORY_ID}"] [data-testid="portal-catalog-toggle"]`).trigger('click')
    await flushPromises()
    expect(entityNames(wrapper)).toEqual(FRAME_ENTITIES.map((entity) => entity.name))
    expect(reads('/entities')).toHaveLength(1)
  })

  it.each([
    [50, false],
    [51, true],
  ])('lists %d entities in pages of 50, "Load more" shows: %s', async (count, more) => {
    const { wrapper } = await mountBrowser(portalFrameApi({ extra: count - FRAME_ENTITIES.length }))
    await toggle(wrapper, 'catalogs').trigger('click')
    await wrapper.get(`[data-catalog-id="${INVENTORY_ID}"] [data-testid="portal-catalog-toggle"]`).trigger('click')
    await flushPromises()
    expect(wrapper.findAll('[data-testid="portal-entity"]')).toHaveLength(Math.min(count, 50))
    expect(wrapper.find('[data-testid="portal-load-more"]').exists()).toBe(more)
    if (!more) return
    await wrapper.get('[data-testid="portal-load-more"]').trigger('click')
    await flushPromises()
    expect(wrapper.findAll('[data-testid="portal-entity"]')).toHaveLength(51)
    expect(wrapper.find('[data-testid="portal-load-more"]').exists()).toBe(false)
    expect(reads('/entities').map((call) => call.path)).toEqual([
      expect.stringContaining('page=0&pageSize=50'),
      expect.stringContaining('page=1&pageSize=50'),
    ])
  })

  it('marks an own personal dashboard and no shared one', async () => {
    const { wrapper } = await mountBrowser()
    await toggle(wrapper, 'dashboards').trigger('click')
    const personal = PORTAL_DASHBOARDS.filter((dashboard) => dashboard.scope === 'personal')
    expect(personal.length).toBeGreaterThan(0)
    expect(wrapper.findAll('[data-testid="portal-dashboard-personal"]')).toHaveLength(personal.length)
    for (const dashboard of PORTAL_DASHBOARDS) {
      const row = wrapper.get(`[data-dashboard-id="${dashboard.id}"]`)
      expect(row.find('[data-testid="portal-dashboard-personal"]').exists()).toBe(dashboard.scope === 'personal')
    }
  })

  it('selects and opens a catalog and a dashboard with one click', async () => {
    const { wrapper, router } = await mountBrowser()
    await toggle(wrapper, 'catalogs').trigger('click')
    await wrapper.get(`[data-catalog-id="${INVENTORY_ID}"] [data-testid="portal-catalog-link"]`).trigger('click')
    await flushPromises()
    expect(selectionState.current).toMatchObject({ kind: 'catalog', id: INVENTORY_ID })
    expect(router.currentRoute.value.path).toBe(`/portal/catalogs/${INVENTORY_ID}`)
    await toggle(wrapper, 'dashboards').trigger('click')
    await wrapper.get('[data-testid="portal-dashboard-link"]').trigger('click')
    await flushPromises()
    expect(selectionState.current).toMatchObject({ kind: 'dashboard', id: PORTAL_DASHBOARDS[0]!.id })
    expect(router.currentRoute.value.path).toBe(`/portal/dashboards/${PORTAL_DASHBOARDS[0]!.id}`)
  })

  it.each([
    [50, 50, false],
    [51, 50, true],
  ])('lists %i diagrams in pages of 50 and opens one with a click', async (count, shown, more) => {
    const { wrapper, router } = await mountBrowser(portalFrameApi({ diagrams: manyDiagrams(count) }))
    expect(label(wrapper, 'diagrams').text()).toBe(`Diagrams (${count})`)
    await toggle(wrapper, 'diagrams').trigger('click')
    const links = () => wrapper.findAll('[data-testid="portal-diagram-link"]')
    expect(links()).toHaveLength(shown)
    expect(wrapper.find('[data-testid="portal-diagrams-more"]').exists()).toBe(more)
    if (more) {
      await wrapper.get('[data-testid="portal-diagrams-more"]').trigger('click')
      await flushPromises()
      expect(links()).toHaveLength(count)
      expect(wrapper.find('[data-testid="portal-diagrams-more"]').exists()).toBe(false)
    }
    await links()[0]!.trigger('click')
    await flushPromises()
    const first = manyDiagrams(1)[0]!
    expect(selectionState.current).toMatchObject({ kind: 'diagram', id: first.id })
    expect(router.currentRoute.value.path).toBe(`/portal/diagrams/${first.id}`)
  })

  it('selects an entity with a click and Space, and opens its portal view with a double click and Enter', async () => {
    const { wrapper, router } = await mountBrowser()
    await toggle(wrapper, 'catalogs').trigger('click')
    await wrapper.get(`[data-catalog-id="${INVENTORY_ID}"] [data-testid="portal-catalog-toggle"]`).trigger('click')
    await flushPromises()
    const [sap, billing] = wrapper.findAll('[data-testid="portal-entity-link"]')
    await sap!.trigger('click')
    expect(selectionState.current).toMatchObject({ kind: 'entity', entityId: FRAME_ENTITIES[0]!.id, name: 'SAP ERP' })
    expect(sap!.attributes('aria-current')).toBe('true')
    expect(router.currentRoute.value.path).toBe('/portal')
    await sap!.trigger('dblclick')
    await flushPromises()
    expect(router.currentRoute.value.fullPath).toBe(`/portal/entities/${FRAME_ENTITIES[0]!.id}`)
    await billing!.trigger('keydown', { key: 'Enter' })
    await flushPromises()
    expect(router.currentRoute.value.fullPath).toBe(`/portal/entities/${FRAME_ENTITIES[1]!.id}`)
    expect(selectionState.current).toMatchObject({ kind: 'entity', entityId: FRAME_ENTITIES[1]!.id })
  })

  it('shows names as text, never as markup', async () => {
    const name = '<img src=x onerror=alert(1)>'
    const { wrapper } = await mountBrowser(portalFrameApi({ entities: { [INVENTORY_ID]: [{ id: 1, name }] } }))
    await toggle(wrapper, 'catalogs').trigger('click')
    await wrapper.get(`[data-catalog-id="${INVENTORY_ID}"] [data-testid="portal-catalog-toggle"]`).trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-testid="portal-entity-link"]').text()).toBe(name)
    expect(wrapper.find('img').exists()).toBe(false)
  })

  it('shows the failure of the first read with "Try again", which reads again', async () => {
    let failing = true
    const good = portalFrameApi()
    const bad = portalFrameApi({ failing: 'catalogs' })
    const { wrapper } = await mountBrowser(((input, init) => (failing ? bad(input, init) : good(input, init))) as typeof fetch)
    expect(wrapper.get('[data-testid="portal-browser-failed"]').text()).toContain('The portal could not be loaded.')
    expect(wrapper.find('[data-category="catalogs"]').exists()).toBe(false)
    failing = false
    await wrapper.get('[data-testid="portal-browser-failed"] button').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-testid="portal-browser-failed"]').exists()).toBe(false)
    expect(label(wrapper, 'catalogs').text()).toContain('Catalogs (')
  })

  it('shows the failure to read the entities of a catalog, with a retry that keeps what is expanded', async () => {
    let failing = true
    const good = portalFrameApi()
    const bad = portalFrameApi({ failing: 'entities' })
    const { wrapper } = await mountBrowser(((input, init) => (failing ? bad(input, init) : good(input, init))) as typeof fetch)
    await toggle(wrapper, 'catalogs').trigger('click')
    await wrapper.get(`[data-catalog-id="${INVENTORY_ID}"] [data-testid="portal-catalog-toggle"]`).trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-testid="portal-entities-failed"]').text()).toContain('The entities could not be loaded.')
    failing = false
    await wrapper.get('[data-testid="portal-entities-failed"] button').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-testid="portal-entities-failed"]').exists()).toBe(false)
    expect(entityNames(wrapper)).toHaveLength(FRAME_ENTITIES.length)
  })

  it('shows a failed "Load more" and reads the same page again on a retry', async () => {
    const good = portalFrameApi({ extra: 60 })
    let failing = false
    const { wrapper } = await mountBrowser(((input, init) => {
      const url = String(input instanceof Request ? input.url : input)
      return failing && url.includes('page=1') ? new Response(JSON.stringify({ title: 'x', status: 500, type: 'about:blank' }), { status: 500, headers: { 'Content-Type': 'application/problem+json' } }) : good(input, init)
    }) as typeof fetch)
    await toggle(wrapper, 'catalogs').trigger('click')
    await wrapper.get(`[data-catalog-id="${INVENTORY_ID}"] [data-testid="portal-catalog-toggle"]`).trigger('click')
    await flushPromises()
    failing = true
    await wrapper.get('[data-testid="portal-load-more"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-testid="portal-entities-failed"]').exists()).toBe(true)
    expect(wrapper.findAll('[data-testid="portal-entity"]')).toHaveLength(50)
    failing = false
    await wrapper.get('[data-testid="portal-entities-failed"] button').trigger('click')
    await flushPromises()
    expect(wrapper.findAll('[data-testid="portal-entity"]')).toHaveLength(64)
  })

  it('shows an entity once when one created meanwhile moves it to the next page', async () => {
    const all = Array.from({ length: 51 }, (_, index) => ({ id: 2000 + index, name: `System ${String(index + 1).padStart(3, '0')}` }))
    const entities = { [INVENTORY_ID]: all }
    const { wrapper } = await mountBrowser(portalFrameApi({ entities }))
    await toggle(wrapper, 'catalogs').trigger('click')
    await wrapper.get(`[data-catalog-id="${INVENTORY_ID}"] [data-testid="portal-catalog-toggle"]`).trigger('click')
    await flushPromises()
    all.unshift({ id: 1999, name: 'Aaa System' })
    await wrapper.get('[data-testid="portal-load-more"]').trigger('click')
    await flushPromises()
    const names = entityNames(wrapper)
    expect(names).toHaveLength(51)
    expect(new Set(names).size).toBe(51)
    expect(names).toContain('System 051')
  })

  it('reads nothing while the explorer is collapsed, and once when it is expanded again', async () => {
    setCollapsed('explorer', true)
    const { wrapper } = await mountBrowser()
    expect(calls).toEqual([])
    setCollapsed('explorer', false)
    await flushPromises()
    expect(reads('/portal/catalogs').length).toBe(1)
    expect(label(wrapper, 'catalogs').text()).toContain('Catalogs (')
  })
})

describe('PortalBrowser live update', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval', 'Date'] })
  })

  it('lets a catalog disappear that was deleted meanwhile, and the other catalogs stay expanded', async () => {
    let catalogs: unknown[] = SHARED_CATALOGS
    const base = portalFrameApi()
    const fetchFn = ((input, init) => {
      const url = String(input instanceof Request ? input.url : input)
      if (url.endsWith('/api/v1/portal/catalogs')) return Promise.resolve(new Response(JSON.stringify(catalogs), { headers: { 'Content-Type': 'application/json' } }))
      return base(input, init)
    }) as typeof fetch
    const { wrapper } = await mountBrowser(fetchFn)
    await toggle(wrapper, 'catalogs').trigger('click')
    await wrapper.get(`[data-catalog-id="${INVENTORY_ID}"] [data-testid="portal-catalog-toggle"]`).trigger('click')
    await flushPromises()
    const other = SHARED_CATALOGS[1]!
    catalogs = SHARED_CATALOGS.filter((catalog) => catalog.id !== other.id)
    emitLive(hint({ catalogs: [other.id] }))
    await settle()
    expect(wrapper.find(`[data-catalog-id="${other.id}"]`).exists()).toBe(false)
    expect(label(wrapper, 'catalogs').text()).toBe(`Catalogs (${SHARED_CATALOGS.length - 1})`)
    expect(wrapper.get(`[data-catalog-id="${INVENTORY_ID}"]`).attributes('aria-expanded')).toBe('true')
    expect(entityNames(wrapper)).toHaveLength(FRAME_ENTITIES.length)
    expect(reads('/portal/catalogs').at(-1)!.background).toBe(true)
  })

  it('reads the pages an expanded catalog shows again for an entity of its type, and the focus stays', async () => {
    const entities = { [INVENTORY_ID]: [...FRAME_ENTITIES] }
    const { wrapper } = await mountBrowser(portalFrameApi({ entities }))
    await toggle(wrapper, 'catalogs').trigger('click')
    await wrapper.get(`[data-catalog-id="${INVENTORY_ID}"] [data-testid="portal-catalog-toggle"]`).trigger('click')
    await flushPromises()
    const focused = wrapper.findAll('[data-testid="portal-entity-link"]')[1]!.element as HTMLElement
    focused.focus()
    entities[INVENTORY_ID].push({ id: 5000, name: 'Zulu System' })
    const before = reads('/entities').length
    emitLive(hint({ entities: [{ id: 5000, metatypeId: SHARED_CATALOGS[0]!.primaryMetatypeId }] }))
    await settle()
    expect(reads('/entities').length).toBeGreaterThan(before)
    expect(reads('/entities').at(-1)!.background).toBe(true)
    expect(entityNames(wrapper)).toContain('Zulu System')
    expect(document.activeElement).toBe(wrapper.findAll('[data-testid="portal-entity-link"]')[1]!.element)
  })

  it('drops a "Load more" that a change overtakes, and offers it again', async () => {
    const good = portalFrameApi({ extra: 60 })
    let held = false
    const { wrapper } = await mountBrowser(((input, init) => {
      const url = String(input instanceof Request ? input.url : input)
      return held && url.includes('page=1') ? new Promise<Response>(() => undefined) : good(input, init)
    }) as typeof fetch)
    await toggle(wrapper, 'catalogs').trigger('click')
    await wrapper.get(`[data-catalog-id="${INVENTORY_ID}"] [data-testid="portal-catalog-toggle"]`).trigger('click')
    await flushPromises()
    held = true
    await wrapper.get('[data-testid="portal-load-more"]').trigger('click')
    expect(wrapper.find('[data-testid="portal-entities-loading"]').exists()).toBe(true)
    held = false
    emitLive(hint({ all: true }))
    await settle()
    expect(wrapper.find('[data-testid="portal-entities-loading"]').exists()).toBe(false)
    await wrapper.get('[data-testid="portal-load-more"]').trigger('click')
    await flushPromises()
    expect(entityNames(wrapper)).toHaveLength(64)
  })

  it('reads nothing for an entity of another metatype', async () => {
    const { wrapper } = await mountBrowser()
    await toggle(wrapper, 'catalogs').trigger('click')
    const before = calls.length
    emitLive(hint({ entities: [{ id: 5000, metatypeId: 'aaaaaaaa-0000-4000-8000-0000000000aa' }] }))
    await settle(5000)
    expect(calls.length).toBe(before)
    expect(wrapper.exists()).toBe(true)
  })

  it.each([
    ['all', hint({ all: true })],
    ['a dashboard', hint({ dashboards: [PORTAL_DASHBOARDS[0]!.id] })],
    ['the end of the access', { type: 'access_changed' } as LiveEvent],
  ])('reads the lists again for %s', async (_name, event) => {
    await mountBrowser()
    const before = reads('/portal/dashboards').length
    emitLive(event)
    await settle()
    expect(reads('/portal/dashboards').length).toBe(before + 1)
  })

  it('reads nothing for a hint while the explorer is collapsed, and once when it is expanded', async () => {
    await mountBrowser()
    setCollapsed('explorer', true)
    await flushPromises()
    const before = calls.length
    emitLive(hint({ all: true }))
    await settle(5000)
    expect(calls.length).toBe(before)
    setCollapsed('explorer', false)
    await settle()
    expect(calls.length).toBeGreaterThan(before)
  })

  it('keeps what is shown when the read in the background fails', async () => {
    let failing = false
    const base = portalFrameApi()
    const { wrapper } = await mountBrowser(((input, init) => (failing ? Promise.resolve(new Response('{}', { status: 500, headers: { 'Content-Type': 'application/problem+json' } })) : base(input, init))) as typeof fetch)
    failing = true
    emitLive(hint({ all: true }))
    await settle()
    expect(label(wrapper, 'catalogs').text()).toBe(`Catalogs (${SHARED_CATALOGS.length})`)
    expect(wrapper.find('[data-testid="portal-browser-failed"]').exists()).toBe(false)
  })
})

describe('PortalBrowser and the person', () => {
  it('shows nothing of the lists of another person who logs in in the same browser tab', async () => {
    const first = await mountBrowser()
    expect(first.wrapper.find('[data-category="catalogs"]').exists()).toBe(true)
    mounted.splice(0).forEach((wrapper) => wrapper.unmount())
    knownPrincipal.key = 'someone-else'
    let answer!: (response: Response) => void
    const held = new Promise<Response>((resolve) => (answer = resolve))
    const second = await mountBrowser((() => held) as typeof fetch)
    expect(second.wrapper.find('[data-category="catalogs"]').exists()).toBe(false)
    answer(new Response('[]', { headers: { 'Content-Type': 'application/json' } }))
  })
})
