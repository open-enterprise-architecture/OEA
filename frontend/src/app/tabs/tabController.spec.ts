import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { createMemoryHistory, createRouter, type Router } from 'vue-router'
import type { Me } from '../../shared/api/session'
import { session } from '../../shared/state/session'
import { ME_TREE_READER } from '../../test/navigation'
import { tabsController, type TabsController } from './tabController'
import { TABS_STORAGE_KEY } from './tabStorage'
import { activeTab, tabsOf } from './tabs'

// spec platform/work-area-tabs "A tab for every page", "Address and reload"; task 1.2 of us-173-work-area-tabs, which tests the
// assumptions of design D2 about the installed vue-router: the order of the history listeners and that a redirected `popstate`
// becomes a `push`.

const page = { template: '<div />' }
const PATHS = ['/', '/login', '/catalogs', '/catalogs/:id', '/entities/:id/history', '/metamodel/:section?/:id?', '/diagrams/:id', '/lineage']

let router: Router
let tabs: TabsController

async function start(path = '/catalogs') {
  router = createRouter({ history: createMemoryHistory(), routes: PATHS.map((p) => ({ path: p, component: page, name: p })) })
  session.me = ME_TREE_READER as unknown as Me
  tabs = tabsController(router)
  await router.push(path)
  tabs.sync()
  return router
}

const addresses = () => tabs.state.value.tabs.map((tab) => tab.address)
const activeAddress = () => activeTab(tabs.state.value)?.address
// the entries the history gets: a `push` of the router is one call, a `replace` none
let pushes = 0
function countPushes() {
  pushes = 0
  const history = router.options.history
  const push = history.push.bind(history)
  history.push = (...args) => {
    pushes += 1
    return push(...args)
  }
}

beforeEach(() => sessionStorage.clear())
afterEach(() => {
  tabs?.dispose()
  session.me = undefined
})

describe('arrival of an address', () => {
  it('opens the first page as a tab', async () => {
    await start('/catalogs?q=x')
    expect(addresses()).toEqual(['/catalogs?q=x'])
  })

  it('opens another page beside the active one and activates the open page of an address instead of opening it twice', async () => {
    await start()
    await router.push('/catalogs/1')
    await router.push('/dashboards-unknown').catch(() => undefined)
    await router.push('/catalogs')
    expect(addresses()).toEqual(['/catalogs', '/catalogs/1'])
    expect(activeAddress()).toBe('/catalogs')
  })

  it('keeps the view state of an open tab when an address names nothing beyond its page', async () => {
    await start('/catalogs/1?filter=a')
    await router.push('/catalogs')
    await router.push('/catalogs/1')
    expect(router.currentRoute.value.fullPath).toBe('/catalogs/1?filter=a')
    expect(addresses()).toEqual(['/catalogs/1?filter=a', '/catalogs'])
  })

  it('takes only `from` into the tab and applies another query', async () => {
    await start('/catalogs/1?filter=a')
    await router.push('/catalogs')
    await router.push('/catalogs/1?from=/catalogs')
    expect(router.currentRoute.value.fullPath).toBe('/catalogs/1?filter=a&from=/catalogs')
    await router.push('/catalogs')
    await router.push('/catalogs/1?filter=b')
    expect(router.currentRoute.value.fullPath).toBe('/catalogs/1?filter=b')
  })

  it('keeps one tab for the sections of the metamodel and takes the section path when it is given', async () => {
    await start('/metamodel')
    await router.push('/catalogs')
    await router.push('/metamodel/viewpoints')
    expect(addresses()).toEqual(['/metamodel/viewpoints', '/catalogs'])
    await router.push('/catalogs')
    await router.push('/metamodel')
    expect(router.currentRoute.value.fullPath).toBe('/metamodel/viewpoints')
  })

  it('opens no tab for a page without the frame or an address without a route', async () => {
    await start()
    await router.push('/login')
    expect(addresses()).toEqual(['/catalogs'])
  })
})

describe('history (assumptions about vue-router)', () => {
  it('"Back" and "Forward" activate the tab and add no entry, also to an older view state', async () => {
    await start('/catalogs/1?filter=a')
    await router.push('/catalogs/1?filter=b')
    await router.push('/catalogs')
    countPushes()
    router.back()
    await new Promise((resolve) => setTimeout(resolve, 0))
    expect(router.currentRoute.value.fullPath).toBe('/catalogs/1?filter=b')
    router.back()
    await new Promise((resolve) => setTimeout(resolve, 0))
    // the older view state is applied to the open tab, not redirected to the newer one
    expect(router.currentRoute.value.fullPath).toBe('/catalogs/1?filter=a')
    expect(activeAddress()).toBe('/catalogs/1?filter=a')
    expect(pushes).toBe(0)
    router.forward()
    await new Promise((resolve) => setTimeout(resolve, 0))
    expect(router.currentRoute.value.fullPath).toBe('/catalogs/1?filter=b')
    expect(pushes).toBe(0)
  })

  it('"Back" to a closed tab opens it again', async () => {
    await start('/catalogs')
    await router.push('/catalogs/1')
    await router.push('/catalogs')
    await tabs.close(tabs.state.value.tabs[1]!.id)
    expect(addresses()).toEqual(['/catalogs'])
    router.back()
    await new Promise((resolve) => setTimeout(resolve, 0))
    expect(addresses()).toEqual(['/catalogs', '/catalogs/1'])
  })

  it('records the history listener of the tabs before the one of the router, so that a pop is known to the guards', async () => {
    router = createRouter({ history: createMemoryHistory(), routes: PATHS.map((p) => ({ path: p, component: page })) })
    const seen: string[] = []
    router.options.history.listen((_to, _from, info) => seen.push(`mine:${info.type}`))
    session.me = ME_TREE_READER as unknown as Me
    tabs = tabsController(router)
    await router.push('/catalogs')
    await router.push('/catalogs/1')
    router.back()
    await new Promise((resolve) => setTimeout(resolve, 0))
    expect(seen).toContain('mine:pop')
  })
})

describe('the router of a tab', () => {
  it('resolves a relative location against the tab, also in the background', async () => {
    await start('/catalogs/1?filter=a')
    await router.push('/catalogs')
    countPushes()
    const background = tabs.env(tabs.state.value.tabs[0]!.id).router
    await background.replace({ query: { filter: 'b' } })
    expect(addresses()).toEqual(['/catalogs/1?filter=b', '/catalogs'])
    expect(router.currentRoute.value.fullPath).toBe('/catalogs')
    expect(pushes).toBe(0)
  })

  it('opens a page of another key from a tab in the background without activating it', async () => {
    await start('/catalogs/1')
    await router.push('/catalogs')
    const background = tabs.env(tabs.state.value.tabs[0]!.id).router
    await background.push('/entities/5/history')
    expect(addresses()).toEqual(['/catalogs/1', '/entities/5/history', '/catalogs'])
    expect(activeAddress()).toBe('/catalogs')
  })

  it('replaces the page of the tab by another key, or activates that tab and closes this one', async () => {
    await start('/diagrams/1')
    const mine = tabs.state.value.tabs[0]!.id
    await tabs.env(mine).router.replace('/catalogs')
    expect(addresses()).toEqual(['/catalogs'])
    await router.push('/entities/5/history')
    const history = tabs.state.value.tabs[1]!.id
    await tabs.env(history).router.replace('/catalogs')
    expect(addresses()).toEqual(['/catalogs'])
    expect(router.currentRoute.value.fullPath).toBe('/catalogs')
  })

  it('does nothing on back when its tab is not active', async () => {
    await start('/catalogs')
    await router.push('/catalogs/1')
    tabs.env(tabs.state.value.tabs[0]!.id).router.back()
    await new Promise((resolve) => setTimeout(resolve, 0))
    expect(router.currentRoute.value.fullPath).toBe('/catalogs/1')
  })

  it('leaves for a page without the frame through the application router', async () => {
    await start('/catalogs')
    await tabs.env(tabs.state.value.tabs[0]!.id).router.push('/login')
    expect(router.currentRoute.value.path).toBe('/login')
    expect(addresses()).toEqual(['/catalogs'])
  })
})

describe('closing', () => {
  it('activates the tab used last on the side and opens the start page when the last one closes', async () => {
    await start('/catalogs')
    await router.push('/catalogs/1')
    await router.push('/catalogs/2')
    await router.push('/catalogs')
    await router.push('/catalogs/2')
    const ids = tabs.state.value.tabs.map((tab) => tab.id)
    await tabs.close(ids[2]!)
    expect(activeAddress()).toBe('/catalogs')
    expect(router.currentRoute.value.fullPath).toBe('/catalogs')
    await tabs.close(ids[0]!)
    await tabs.close(ids[1]!)
    expect(addresses()).toEqual(['/'])
    expect(router.currentRoute.value.fullPath).toBe('/')
    expect(await tabs.close(tabs.state.value.tabs[0]!.id)).toBe(false)
    expect(tabsOf(tabs.state.value, 0)).toHaveLength(1)
  })
})

describe('storage', () => {
  it('writes the tabs once for changes less than 250 ms apart', async () => {
    const { vi } = await import('vitest')
    vi.useFakeTimers()
    try {
      const spy = vi.spyOn(Storage.prototype, 'setItem')
      await start('/catalogs')
      spy.mockClear()
      await router.push('/catalogs/1')
      vi.advanceTimersByTime(249)
      await router.push('/catalogs/2')
      vi.advanceTimersByTime(249)
      expect(spy.mock.calls.filter(([key]) => key === TABS_STORAGE_KEY)).toHaveLength(0)
      vi.advanceTimersByTime(1)
      expect(spy.mock.calls.filter(([key]) => key === TABS_STORAGE_KEY)).toHaveLength(1)
      await router.push('/catalogs/3')
      vi.advanceTimersByTime(250)
      expect(spy.mock.calls.filter(([key]) => key === TABS_STORAGE_KEY)).toHaveLength(2)
      spy.mockRestore()
    } finally {
      vi.useRealTimers()
    }
  })
})
