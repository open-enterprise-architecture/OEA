import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'
import { createMemoryHistory, createRouter, RouterView } from 'vue-router'
import { setLanguage } from '../../../i18n'
import { APPLICATIONS, CATALOG, catalogApi, type Application } from '../../../test/catalogs'
import { emitLive, live } from '../../../shared/live/live'
import { detailsState } from '../../../shared/state/entityDetails'
import type { LiveEvent } from '../../../shared/live/sse'
import CatalogPage from './CatalogPage.vue'

// Spec platform/live-views (US-167, design D7 and D8): the open catalog follows the changes of others.
const MATCHING = CATALOG.primaryMetatypeId
const OTHER = '5a000000-0000-4000-8000-0000000000ff'

interface Recorded {
  url: string
  background: boolean
}

let current: typeof fetch
const recorded: Recorded[] = []
const mounted: VueWrapper[] = []

const fetchFn = (async (input: RequestInfo | URL, init?: RequestInit) => {
  const headers = (init?.headers ?? {}) as Record<string, string>
  recorded.push({ url: String(input), background: headers['OEA-Background'] === 'true' })
  return current(input, init)
}) as typeof fetch

function hint(metatypeId: string, id = 99): LiveEvent {
  return { type: 'changes', entities: [{ id, metatypeId }], catalogs: [], dashboards: [], solutions: [], all: false }
}

async function open(applications: Application[] = APPLICATIONS, query = '') {
  current = catalogApi(applications)
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [{ path: '/catalogs/:id', component: CatalogPage, props: (route) => ({ id: route.params.id, fetchFn }) }],
  })
  await router.push(`/catalogs/${CATALOG.id}${query}`)
  const wrapper = mount(defineComponent({ render: () => h(RouterView) }), { global: { plugins: [ui, router] } })
  mounted.push(wrapper)
  await flushPromises()
  return { wrapper, router }
}

function rows(wrapper: VueWrapper) {
  return wrapper.findAll('[data-testid="catalog-table"] tbody tr')
}

function queries(): Recorded[] {
  return recorded.filter((call) => call.url.includes('/query'))
}

/** Lets the hint pass the jitter (0 to 300 ms) and the read finish. */
async function settle(ms = 400) {
  await vi.advanceTimersByTimeAsync(ms)
  await flushPromises()
}

beforeEach(() => {
  setLanguage('en')
  recorded.length = 0
  live.interrupted = false
  detailsState.stack = []
  vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval', 'Date'] })
})

afterEach(() => {
  for (const wrapper of mounted.splice(0)) {
    wrapper.unmount()
  }
  vi.useRealTimers()
})

describe('CatalogPage live update', () => {
  it('shows a new row of the listed type highlighted, in the background, and keeps the URL', async () => {
    const { wrapper, router } = await open()
    const url = router.currentRoute.value.fullPath
    const before = queries().length
    current = catalogApi([...APPLICATIONS, { name: 'SAP S/4HANA', status: 'active' }])
    emitLive(hint(MATCHING))
    await settle()
    expect(queries().length).toBe(before + 1)
    expect(queries().at(-1)!.background).toBe(true)
    const shown = rows(wrapper)
    expect(shown).toHaveLength(4)
    const added = shown.find((row) => row.text().includes('SAP S/4HANA'))!
    expect(added.classes()).toContain('oea-live-changed')
    expect(shown.find((row) => row.text().includes('ERP'))!.classes()).not.toContain('oea-live-changed')
    expect(router.currentRoute.value.fullPath).toBe(url)
    expect(wrapper.get('[data-testid="live-announcement"]').text()).toBe('Updated: one change')
  })

  // design D8 of us-173-work-area-tabs: what the person chose in the list stays through a read in the background
  it('reads again with the sort and the page of the address, which stay', async () => {
    const many = Array.from({ length: 120 }, (_, index) => ({ name: `App ${String(index).padStart(3, '0')}`, status: 'active' as const }))
    const { router } = await open(many, '?sort=name:desc&page=1')
    const first = queries().map((call) => call.url)
    expect(first.length).toBeGreaterThan(0)
    emitLive(hint(MATCHING))
    await settle()
    // the same reads again, in the background: the sort and the way to the page of the address are the same
    expect(queries().slice(first.length).map((call) => call.url)).toEqual(first)
    expect(queries().slice(first.length).every((call) => call.background)).toBe(true)
    expect(router.currentRoute.value.query).toEqual({ sort: 'name:desc', page: '1' })
  })

  it('keeps the tint for 3 s: shown at 2,999 ms, gone at 3,000 ms', async () => {
    const { wrapper } = await open()
    current = catalogApi([...APPLICATIONS, { name: 'SAP S/4HANA', status: 'active' }])
    emitLive(hint(MATCHING))
    const tinted = () => rows(wrapper).filter((row) => row.classes().includes('oea-live-changed')).length
    // the read follows after a random 0 to 300 ms; the 3 s start with the tint
    for (let step = 0; step < 400 && tinted() === 0; step++) {
      await vi.advanceTimersByTimeAsync(1)
      await flushPromises()
    }
    expect(tinted()).toBe(1)
    await vi.advanceTimersByTimeAsync(2998)
    await flushPromises()
    expect(tinted()).toBe(1)
    await vi.advanceTimersByTimeAsync(2)
    await flushPromises()
    expect(tinted()).toBe(0)
  })

  it('lets a removed row disappear and tints a changed one', async () => {
    const { wrapper } = await open()
    current = catalogApi([{ ...APPLICATIONS[0]!, status: 'retired' }, APPLICATIONS[1]!])
    emitLive(hint(MATCHING))
    await settle()
    const shown = rows(wrapper)
    expect(shown.map((row) => row.findAll('td')[0]!.text())).toEqual(['CRM System', 'ERP'])
    expect(shown[0]!.classes()).toContain('oea-live-changed')
    expect(shown[1]!.classes()).not.toContain('oea-live-changed')
  })

  it('does not read for an entity type the catalog neither lists nor joins', async () => {
    await open()
    const before = queries().length
    emitLive(hint(OTHER, 12345))
    await settle(5000)
    expect(queries().length).toBe(before)
  })

  it('reads for an overflow hint, for the metamodel and for a lost stream', async () => {
    await open()
    let before = queries().length
    emitLive({ type: 'changes', entities: [], catalogs: [], dashboards: [], solutions: [], all: true })
    await settle(2500)
    expect(queries().length).toBe(before + 1)
    before = queries().length
    emitLive({ type: 'metamodel_updated' })
    await settle(2500)
    expect(queries().length).toBe(before + 1)
    before = queries().length
    emitLive({ type: 'resync' })
    await settle(2500)
    expect(queries().length).toBe(before + 1)
  })

  it('reads the catalog again only for a hint for the catalog itself', async () => {
    await open()
    const definitions = () => recorded.filter((call) => call.url.endsWith(`/catalogs/${CATALOG.id}`)).length
    const before = definitions()
    emitLive(hint(MATCHING))
    await settle(2500)
    expect(definitions()).toBe(before)
    emitLive({ type: 'changes', entities: [], catalogs: [CATALOG.id], dashboards: [], solutions: [], all: false })
    await settle(2500)
    expect(definitions()).toBe(before + 1)
    expect(recorded.filter((call) => call.url.endsWith(`/catalogs/${CATALOG.id}`)).at(-1)!.background).toBe(true)
    // after a lost stream the definition may have changed, too
    emitLive({ type: 'resync' })
    await settle(2500)
    expect(definitions()).toBe(before + 2)
  })

  it('sends every request of a live update as a background read, the entity types included', async () => {
    await open()
    recorded.length = 0
    emitLive({ type: 'metamodel_updated' })
    await settle(2500)
    expect(recorded.length).toBeGreaterThanOrEqual(3)
    expect(recorded.filter((call) => !call.background)).toEqual([])
  })

  it('reads the catalog itself again after that read failed', async () => {
    await open()
    const definitions = () => recorded.filter((call) => call.url.endsWith(`/catalogs/${CATALOG.id}`)).length
    const working = current
    current = (async () => new Response('', { status: 500 })) as typeof fetch
    emitLive({ type: 'changes', entities: [], catalogs: [CATALOG.id], dashboards: [], solutions: [], all: false })
    await settle()
    const before = definitions()
    current = working
    await settle(30_000)
    expect(definitions()).toBe(before + 1)
  })

  it('defers the read while the entity details are open and reads once afterwards', async () => {
    await open()
    detailsState.stack = [{ entityId: 1, name: 'ERP' } as never]
    await flushPromises()
    const before = queries().length
    emitLive(hint(MATCHING))
    emitLive(hint(MATCHING))
    await settle(5000)
    expect(queries().length).toBe(before)
    detailsState.stack = []
    await settle(400)
    expect(queries().length).toBe(before + 1)
  })

  it('shows the message of a deleted catalog when the read answers 404', async () => {
    const { wrapper } = await open()
    current = (async () => new Response(JSON.stringify({ type: 'urn:oea:problem:not-found', title: 'Not found', status: 404 }), { status: 404, headers: { 'Content-Type': 'application/problem+json' } })) as typeof fetch
    emitLive(hint(MATCHING))
    await settle()
    expect(wrapper.find('[data-testid="catalog-not-found"]').exists()).toBe(true)
  })

  it('keeps the shown rows when the background read fails', async () => {
    const { wrapper } = await open()
    current = (async () => new Response('', { status: 500 })) as typeof fetch
    emitLive(hint(MATCHING))
    await settle()
    expect(rows(wrapper)).toHaveLength(3)
    expect(wrapper.find('[data-testid="catalog-failure"]').exists()).toBe(false)
  })

  it('says that live updates are interrupted, and the notice goes with the reconnect', async () => {
    const { wrapper } = await open()
    expect(wrapper.find('[data-testid="live-interrupted"]').exists()).toBe(false)
    live.interrupted = true
    await flushPromises()
    expect(wrapper.get('[data-testid="live-interrupted"]').text()).toContain('Live updates are interrupted')
    live.interrupted = false
    await flushPromises()
    expect(wrapper.find('[data-testid="live-interrupted"]').exists()).toBe(false)
  })
})
