import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import ULink from '@nuxt/ui/components/Link.vue'
import { defineComponent, h, Teleport } from 'vue'
import { createMemoryHistory, createRouter, RouterLink, useRoute, useRouter, type Router } from 'vue-router'
import BackLink from '../../shared/workspace/BackLink.vue'
import EntityName from '../../shared/components/EntityName.vue'
import type { Me } from '../../shared/api/session'
import { clearBrowser, clearTree } from '../../shared/state/navigation'
import { clearSelection, selectionState } from '../../shared/state/selection'
import { session } from '../../shared/state/session'
import { ME_TREE_READER, navigationApi } from '../../test/navigation'
import CatalogPage from '../../features/catalog/pages/CatalogPage.vue'
import { APPLICATIONS, CATALOG, CATALOGS, catalogApi } from '../../test/catalogs'
import MainWindow from '../MainWindow.vue'
import { tabsController } from './tabController'

// spec platform/work-area-tabs "A tab for every page" (scenarios "History beside its catalog", "Already open"); task 1.2 of us-173-work-area-tabs:
// pages and components inside a tab use the router of the tab, also what a menu or a link of a library renders

const Catalog = defineComponent({
  setup() {
    const route = useRoute()
    const router = useRouter()
    return () =>
      h('div', { 'data-testid': 'catalog-page' }, [
        h(EntityName, { entityId: 9101, name: 'SAP ERP' }),
        h('button', { 'data-testid': 'filter', onClick: () => void router.replace({ query: { q: 'a' } }) }, 'filter'),
        h('button', { 'data-testid': 'clear', onClick: () => void router.replace({ query: {} }) }, 'clear'),
        h(RouterLink, { to: '/dashboards', 'data-testid': 'link-dashboards' }, () => 'Dashboards'),
        h(RouterLink, { to: { query: { z: '1' } }, 'data-testid': 'link-relative' }, () => 'relative'),
        // Nuxt UI's link, teleported into the body as menus and popovers are: it still belongs to its page's router
        h(Teleport, { to: 'body' }, [h(ULink as never, { to: { query: { z: '2' } }, 'data-testid': 'teleported-link' }, () => 'Open')]),
        h('span', { 'data-testid': 'route' }, route.fullPath),
      ])
  },
})
const placeholder = defineComponent({ setup: () => () => h('div') })
const History = defineComponent({
  setup() {
    const route = useRoute()
    return () => h(BackLink, { to: String(route.query.from), 'data-testid': 'history-back' }, () => 'Back')
  },
})

let router: Router
const wrappers: VueWrapper[] = []
async function start(path = '/catalogs') {
  router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/', component: placeholder },
      { path: '/catalogs', component: Catalog, meta: { title: 'catalogs.title' } },
      { path: '/dashboards', component: placeholder, meta: { title: 'dashboards.title' } },
      { path: '/entities/:id/history', component: History, meta: { title: 'tabs.route.entityHistory' } },
      { path: '/login', component: placeholder },
    ],
  })
  session.me = ME_TREE_READER as unknown as Me
  session.loaded = true
  await router.push(path)
  const wrapper = mount(MainWindow, { props: { fetchFn: withoutDetails(navigationApi({})) }, global: { plugins: [ui, router] }, attachTo: document.body })
  wrappers.push(wrapper)
  await flushPromises()
  return wrapper
}
/** the properties panel reads the details of the selected entity: a fake answer keeps the spec to the tabs */
function withoutDetails(fetchFn: typeof fetch): typeof fetch {
  return ((input, init) => {
    const url = typeof input === 'string' ? input : input instanceof URL ? input.href : input.url
    if (url.endsWith('/details')) return Promise.resolve(new Response(JSON.stringify({ type: 'urn:oea:problem:x', status: 404 }), { status: 404, headers: { 'Content-Type': 'application/json' } }))
    return fetchFn(input, init)
  }) as typeof fetch
}
const addresses = () => tabsController(router).state.value.tabs.map((tab) => tab.address)

beforeEach(() => {
  sessionStorage.clear()
  localStorage.clear()
  clearTree()
  clearBrowser()
  clearSelection()
})
afterEach(() => {
  wrappers.splice(0).forEach((wrapper) => {
    tabsController(router).dispose()
    wrapper.unmount()
  })
  document.body.innerHTML = ''
  session.me = undefined
})

describe('double click on an entity of a catalog', () => {
  it('opens its history in a new tab beside the catalog, keeps the catalog, and the panel shows the entity', async () => {
    const wrapper = await start()
    await wrapper.get('[data-testid="entity-name"]').trigger('dblclick')
    await flushPromises()
    expect(addresses()).toEqual(['/catalogs', '/entities/9101/history?from=/catalogs'])
    expect(router.currentRoute.value.path).toBe('/entities/9101/history')
    expect(selectionState.current).toMatchObject({ kind: 'entity', entityId: 9101 })
    expect(wrapper.get('[data-testid="properties-panel"]').element).toBeTruthy()
  })

  it('activates the open tab instead of opening a second one', async () => {
    const wrapper = await start()
    await wrapper.get('[data-testid="entity-name"]').trigger('dblclick')
    await flushPromises()
    await tabsController(router).activate(tabsController(router).state.value.tabs[0]!.id)
    await flushPromises()
    await wrapper.get('[data-testid="entity-name"]').trigger('dblclick')
    await flushPromises()
    expect(addresses()).toHaveLength(2)
    expect(router.currentRoute.value.path).toBe('/entities/9101/history')
  })

  it('opens no tab by a single click, which only selects', async () => {
    const wrapper = await start()
    await wrapper.get('[data-testid="entity-name"]').trigger('click')
    await flushPromises()
    expect(addresses()).toEqual(['/catalogs'])
    expect(selectionState.current).toMatchObject({ kind: 'entity', entityId: 9101 })
  })
})

describe('the back link of a history (D2)', () => {
  const link = () => document.querySelector<HTMLAnchorElement>('[data-testid="history-back"]')!
  it('activates the catalog tab as it is, with its present filter, when it is open', async () => {
    const wrapper = await start()
    await wrapper.get('[data-testid="filter"]').trigger('click')
    await flushPromises()
    await wrapper.get('[data-testid="entity-name"]').trigger('dblclick')
    await flushPromises()
    expect(addresses()).toEqual(['/catalogs?q=a', '/entities/9101/history?from=/catalogs?q=a'])
    link().click()
    await flushPromises()
    expect(addresses()).toEqual(['/catalogs?q=a', '/entities/9101/history?from=/catalogs?q=a'])
    expect(router.currentRoute.value.fullPath).toBe('/catalogs?q=a')
  })

  it('opens the catalog when its tab was closed', async () => {
    await start()
    await router.push('/entities/9101/history?from=/catalogs')
    await flushPromises()
    const state = tabsController(router).state.value
    await tabsController(router).close(state.tabs[0]!.id)
    await flushPromises()
    expect(addresses()).toEqual(['/entities/9101/history?from=/catalogs'])
    link().click()
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/catalogs')
    expect(addresses()).toContain('/catalogs')
  })
})

describe('what a page does with its router', () => {
  it('a page that changes its own query and then clears it keeps it cleared', async () => {
    const wrapper = await start()
    await wrapper.get('[data-testid="filter"]').trigger('click')
    await flushPromises()
    expect(addresses()).toEqual(['/catalogs?q=a'])
    await wrapper.get('[data-testid="clear"]').trigger('click')
    await flushPromises()
    expect(addresses()).toEqual(['/catalogs'])
    expect(router.currentRoute.value.fullPath).toBe('/catalogs')
    expect(wrapper.get('[data-testid="route"]').text()).toBe('/catalogs')
  })

  it('a RouterLink in a page opens its target in a tab; a relative one resolves against the tab', async () => {
    const wrapper = await start()
    expect(wrapper.get('[data-testid="link-relative"]').attributes('href')).toBe('/catalogs?z=1')
    await wrapper.get('[data-testid="link-dashboards"]').trigger('click')
    await flushPromises()
    expect(addresses()).toEqual(['/catalogs', '/dashboards'])
    // the relative link of the catalog in the background still names the catalog
    expect(wrapper.get('[data-testid="link-relative"]').attributes('href')).toBe('/catalogs?z=1')
  })

  it('a ULink with `to`, teleported into the body, uses the router of the tab', async () => {
    await start()
    await vi.waitFor(() => expect(document.body.querySelector('[data-testid="teleported-link"]')).not.toBeNull())
    const link = document.body.querySelector<HTMLElement>('[data-testid="teleported-link"]')
    expect(link).not.toBeNull()
    // the menu is in the body, outside the page, and its link names the address of the page it belongs to
    expect(document.body.querySelector('[data-tab-page]')?.contains(link)).toBe(false)
    expect(link!.getAttribute('href')).toBe('/catalogs?z=2')
    // a page in the background keeps its own router: the relative link still names the catalog, not the active tab
    await router.push('/dashboards')
    await flushPromises()
    expect(link!.getAttribute('href')).toBe('/catalogs?z=2')
  })

  it('does not close the open tabs when the session of the person ends', async () => {
    const wrapper = await start()
    await router.push('/dashboards')
    await flushPromises()
    session.me = undefined
    await flushPromises()
    expect(wrapper.findAll('[data-tab-bar] [role="tab"]')).toHaveLength(2)
    expect(wrapper.find('[data-testid="catalog-page"]').exists()).toBe(true)
  })

  it('leaves the frame for the login and returns with the tabs', async () => {
    const wrapper = await start()
    await router.push('/dashboards')
    await flushPromises()
    await router.push('/login')
    await flushPromises()
    expect(wrapper.find('[data-testid="tab-area"]').exists()).toBe(false)
    await router.push('/catalogs')
    await flushPromises()
    expect(wrapper.findAll('[data-tab-bar] [role="tab"]')).toHaveLength(2)
  })
})

describe('the titles of tabs of one kind (design D3)', () => {
  it('two catalogs open at once show two different names, and the names of the objects, not "Catalog"', async () => {
    // every catalog has its own fake with its own name
    const fetches = new Map(CATALOGS.slice(0, 2).map((entry) => [entry.id, catalogApi(APPLICATIONS, { me: ME_TREE_READER, catalog: { ...CATALOG, id: entry.id, name: entry.name } })]))
    const fetchFn = fetches.get(CATALOGS[0]!.id)!
    router = createRouter({
      history: createMemoryHistory(),
      routes: [
        { path: '/', component: placeholder, meta: { title: 'tabs.route.start' } },
        { path: '/catalogs/:id', component: CatalogPage, props: (route) => ({ id: route.params.id, fetchFn: fetches.get(String(route.params.id)) }), meta: { title: 'tabs.route.catalog' } },
      ],
    })
    session.me = ME_TREE_READER as unknown as Me
    session.loaded = true
    await router.push(`/catalogs/${CATALOGS[0]!.id}`)
    const wrapper = mount(MainWindow, { props: { fetchFn: withoutDetails(navigationApi({ fallback: fetchFn })) }, global: { plugins: [ui, router] }, attachTo: document.body })
    wrappers.push(wrapper)
    await flushPromises()
    await router.push(`/catalogs/${CATALOGS[1]!.id}`)
    await flushPromises()
    await vi.waitFor(() => {
      const names = wrapper.findAll('[data-tab-bar] [role="tab"]').map((tab) => tab.attributes('title'))
      expect(names).toEqual(expect.arrayContaining([CATALOGS[0]!.name, CATALOGS[1]!.name]))
    })
    const names = wrapper.findAll('[data-tab-bar] [role="tab"]').map((tab) => tab.attributes('title'))
    expect(new Set(names).size).toBe(names.length)
    expect(names).not.toContain('Catalog')
  })
})
