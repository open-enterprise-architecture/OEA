import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, onMounted, onUnmounted } from 'vue'
import { createMemoryHistory, createRouter, type Router } from 'vue-router'
import type { Me } from '../../shared/api/session'
import { endSession, session } from '../../shared/state/session'
import { ME_TREE_READER, navigationApi } from '../../test/navigation'
import MainWindow from '../MainWindow.vue'
import { tabsController, type TabsController } from './tabController'
import { TABS_STORAGE_KEY } from './tabStorage'
import { activeTab } from './tabs'

// spec platform/work-area-tabs "Tabs are kept for a reload" and "A tab for every page": the tabs over the end of a session, a
// logout, another person and a browser without storage, and the guards for a page in the background (tasks 1.2 and 1.5 of us-173-work-area-tabs)

const page = { template: '<div />' }
const PATHS = ['/', '/login', '/me', '/me/password', '/me/second-factor', '/portal', '/portal/dashboards/:id', '/catalogs', '/catalogs/:id', '/dashboards', '/dashboards/:id', '/diagrams/:id']
const PERSON = ME_TREE_READER as unknown as Me
const OTHER = { ...PERSON, principal: { ...PERSON.principal, id: 4711, displayName: 'Nora' } } as Me

let router: Router
let tabs: TabsController

/** A browser tab that is loaded at an address, as after a reload: a new router and a new controller. */
async function load(path: string, me: Me | undefined = PERSON) {
  tabs?.dispose()
  router = createRouter({ history: createMemoryHistory(), routes: PATHS.map((p) => ({ path: p, component: page, name: p })) })
  session.me = me
  tabs = tabsController(router)
  await router.push(path)
  tabs.sync()
}
const leavePage = () => window.dispatchEvent(new Event('pagehide'))
const addresses = () => tabs.state.value.tabs.map((tab) => tab.address)
const active = () => activeTab(tabs.state.value)?.address

beforeEach(() => sessionStorage.clear())
afterEach(() => {
  tabs?.dispose()
  session.me = undefined
  vi.restoreAllMocks()
  vi.useRealTimers()
})

describe('the end of a session', () => {
  it('gives the same person the tabs back after the login, with the `returnTo` of the login active', async () => {
    await load('/catalogs/1')
    await router.push('/dashboards')
    await router.push('/diagrams/7')
    // the session is gone and the browser tab is loaded anew at the login, as "Log in again" of a diagram does
    session.me = undefined
    leavePage()
    await load('/login?returnTo=/catalogs/1', undefined)
    expect(addresses()).toEqual([])
    session.me = PERSON
    await router.push('/catalogs/1')
    tabs.sync()
    expect(addresses()).toEqual(['/catalogs/1', '/dashboards', '/diagrams/7'])
    expect(active()).toBe('/catalogs/1')
  })

  it('opens the profile beside the restored tabs after a login without `returnTo`', async () => {
    await load('/catalogs/1')
    leavePage()
    await load('/login', undefined)
    session.me = PERSON
    await router.push('/me')
    tabs.sync()
    expect(new Set(addresses())).toEqual(new Set(['/catalogs/1', '/me']))
    expect(active()).toBe('/me')
  })

  it('gives another person nothing of the tabs, neither after a reload nor in the same page', async () => {
    await load('/catalogs/1')
    await router.push('/dashboards')
    leavePage()
    await load('/catalogs', OTHER)
    expect(addresses()).toEqual(['/catalogs'])
    await router.push('/dashboards/9')
    session.me = PERSON
    tabs.sync()
    // only the page of the address opens for the new person
    expect(addresses()).toEqual(['/dashboards/9'])
    leavePage()
    expect(JSON.parse(sessionStorage.getItem(TABS_STORAGE_KEY)!).tabs).toHaveLength(1)
  })

  it('a logout forgets the tabs and deletes what is stored, and nothing is written afterwards', async () => {
    vi.useFakeTimers()
    await load('/catalogs/1')
    await router.push('/dashboards')
    vi.advanceTimersByTime(1000)
    expect(sessionStorage.getItem(TABS_STORAGE_KEY)).not.toBeNull()
    // a change whose write is still waiting when the person logs out
    await router.push('/diagrams/7')
    await endSession(async () => new Response(null, { status: 204 }))
    expect(addresses()).toEqual([])
    vi.advanceTimersByTime(1000)
    leavePage()
    expect(sessionStorage.getItem(TABS_STORAGE_KEY)).toBeNull()
  })
})

describe('a browser without storage', () => {
  it.each(['getItem', 'setItem', 'removeItem'] as const)('works until the reload when %s throws', async (method) => {
    vi.spyOn(Storage.prototype, method).mockImplementation(() => {
      throw new DOMException('denied', 'SecurityError')
    })
    await load('/catalogs/1')
    await router.push('/dashboards')
    leavePage()
    expect(addresses()).toEqual(['/catalogs/1', '/dashboards'])
    await endSession(async () => new Response(null, { status: 204 }))
    expect(addresses()).toEqual([])
  })

  it('works when the access to the storage itself is refused', async () => {
    vi.spyOn(globalThis, 'sessionStorage', 'get').mockImplementation(() => {
      throw new DOMException('denied', 'SecurityError')
    })
    await load('/catalogs/1')
    leavePage()
    expect(addresses()).toEqual(['/catalogs/1'])
  })
})

describe('the time between two writes', () => {
  it.each([
    [249, 1],
    [250, 2],
  ])('writes two changes %d ms apart %d time(s)', async (apart, writes) => {
    vi.useFakeTimers()
    await load('/catalogs/1')
    vi.advanceTimersByTime(1000)
    const write = vi.spyOn(Storage.prototype, 'setItem')
    tabs.setRatio(0.4)
    vi.advanceTimersByTime(apart)
    tabs.setRatio(0.6)
    vi.advanceTimersByTime(1000)
    expect(write).toHaveBeenCalledTimes(writes)
  })
})

describe('the guards for a page in the background', () => {
  async function background() {
    await load('/catalogs/1')
    const id = tabs.activeId.value!
    await router.push('/dashboards')
    return tabs.env(id).router
  }

  it('opens a page of the background beside its tab when no guard speaks against it', async () => {
    const own = await background()
    await own.push('/diagrams/7')
    expect(addresses()).toEqual(['/catalogs/1', '/diagrams/7', '/dashboards'])
    expect(active()).toBe('/dashboards')
  })

  it.each([
    ['a required password change', { requiredAction: 'change-password' }],
    ['a required second factor', { requiredAction: 'enroll-second-factor' }],
    ['a reader of the portal only', { permissions: [{ permission: 'portal:read' }] }],
  ])('changes nothing with %s', async (_name, change) => {
    const own = await background()
    session.me = { ...PERSON, ...change } as Me
    const before = addresses()
    await own.push('/dashboards/9')
    await own.replace('/dashboards/9')
    await flushPromises()
    expect(addresses()).toEqual(before)
    expect(router.currentRoute.value.fullPath).toBe('/dashboards')
  })
})

describe('the first load of a browser tab', () => {
  it.each([
    ['a person with the frame', PERSON],
    ['a reader of the portal only', { ...PERSON, permissions: [{ permission: 'portal:read' }] }],
    ['nobody', undefined],
  ])('mounts the page once, after the session is known: %s', async (_name, me) => {
    const events: string[] = []
    const counted = defineComponent({
      setup() {
        onMounted(() => events.push('mounted'))
        onUnmounted(() => events.push('unmounted'))
        return () => h('div', { 'data-testid': 'counted' })
      },
    })
    session.me = undefined
    session.loaded = false
    let answer!: (response: Response) => void
    const held = new Promise<Response>((resolve) => (answer = resolve))
    const other = navigationApi({})
    const fetchFn = ((input: RequestInfo | URL, init?: RequestInit) => {
      const url = input instanceof Request ? input.url : String(input)
      return url.endsWith('/api/v1/me') ? held.then((response) => response.clone()) : other(input, init)
    }) as typeof fetch
    router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/portal', component: counted }, { path: '/', component: page }] })
    await router.push('/portal')
    const wrapper = mount(MainWindow, { props: { fetchFn }, global: { plugins: [ui, router] }, attachTo: document.body })
    tabs = tabsController(router)
    await flushPromises()
    expect(events).toEqual([])
    answer(me ? new Response(JSON.stringify(me), { status: 200, headers: { 'Content-Type': 'application/json' } }) : new Response(null, { status: 401 }))
    await flushPromises()
    await flushPromises()
    expect(events).toEqual(['mounted'])
    expect(wrapper.findAll('[data-testid="counted"]')).toHaveLength(1)
    wrapper.unmount()
    session.loaded = false
  })
})
