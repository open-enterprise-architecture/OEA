import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import PlaceInNavigation from '../../../shared/components/PlaceInNavigation.vue'
import { measureWindow, setCollapsed } from '../../../shared/layout/panelLayout'
import { emitLive } from '../../../shared/live/live'
import type { LiveEvent } from '../../../shared/live/sse'
import { clearTree, navigation } from '../../../shared/state/navigation'
import { clearSelection, selectionState } from '../../../shared/state/selection'
import { DASHBOARD_LIST, dashboardItem, folder, navigationApi, ROOT_ID, type TreeRequest } from '../../../test/navigation'
import { testRouter } from '../../../test/router'
import NavigationTree from './NavigationTree.vue'

// specs navigation/navigation-tree "Place a dashboard" and "Explorer follows dashboards" (US-176, design D3 and D4 of
// us-176-dashboards-in-explorer): the navigation tree
const FINANCE = 'f1000000-0000-4000-8000-000000000001'
const FIRST = 'f2000000-0000-4000-8000-000000000001'
const SECOND = 'f2000000-0000-4000-8000-000000000002'
const [IT_COSTS, RUN_COSTS, CLOUD_SPENDING] = DASHBOARD_LIST

const mounted: VueWrapper[] = []
const TIMERS = ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval', 'Date'] as const
type Options = NonNullable<Parameters<typeof navigationApi>[0]>

const financeTree = (...entries: ReturnType<typeof dashboardItem>[]) =>
  folder(ROOT_ID, 'Repository', null, [], [folder(FINANCE, 'Finance', ROOT_ID, entries)])

async function tree(canManage: boolean, options: Options = {}) {
  options.tree ??= financeTree()
  const recorded: TreeRequest[] = []
  options.recorded = recorded
  const router = testRouter()
  await router.push('/')
  const fake = navigationApi(options)
  // the tree the fake answers follows the options, so that a test can change it between two reads
  const fetchFn = ((input: RequestInfo | URL, init?: RequestInit) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://oea.test')
    if (url.pathname === '/api/v1/views/explorer' && (init?.method ?? 'GET') === 'GET' && !options.failing) {
      recorded.push({ path: url.pathname, method: 'GET', body: undefined })
      return Promise.resolve(new Response(JSON.stringify(options.tree), { status: 200, headers: { 'Content-Type': 'application/json' } }))
    }
    return fake(input, init)
  }) as typeof fetch
  const wrapper = mount(NavigationTree, { props: { canManage, fetchFn }, global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  return { wrapper, router, recorded }
}

const folderEl = () => document.querySelector<HTMLElement>(`[data-folder-id="${FINANCE}"]`)!
const itemEl = (id: string) => document.querySelector<HTMLElement>(`[data-item-id="${id}"]`)!
const link = (id: string) => itemEl(id).querySelector<HTMLElement>('[data-testid="tree-item-link"]')!
const labels = () => [...folderEl().querySelectorAll('[data-testid="tree-item-link"]')].map((element) => element.firstChild?.textContent?.trim())
const treeReads = (recorded: TreeRequest[]) => recorded.filter((request) => request.method === 'GET' && request.path === '/api/v1/views/explorer').length

async function expandFinance() {
  if (folderEl().getAttribute('aria-expanded') === 'true') return
  folderEl().querySelector<HTMLButtonElement>('[data-testid="tree-toggle"]')!.click()
  await flushPromises()
}

const hint = (overrides: Partial<Extract<LiveEvent, { type: 'changes' }>> = {}): LiveEvent => ({
  type: 'changes',
  entities: [],
  catalogs: [],
  dashboards: [IT_COSTS!.id],
  solutions: [],
  all: false,
  ...overrides,
})

async function settle(ms = 400) {
  await vi.advanceTimersByTimeAsync(ms)
  await flushPromises()
}

beforeEach(() => {
  clearTree()
  clearSelection()
  sessionStorage.clear()
  measureWindow()
  setCollapsed('explorer', false)
})

afterEach(() => {
  vi.useRealTimers()
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
  setCollapsed('explorer', false)
})

describe('NavigationTree dashboards', () => {
  it('marks an own personal dashboard as such, for the eye and for a screen reader, and no shared one', async () => {
    const own = { ...CLOUD_SPENDING!, scope: 'personal' as const }
    await tree(false, { tree: financeTree(dashboardItem(FIRST, IT_COSTS!), dashboardItem(SECOND, own)) })
    await expandFinance()
    expect(itemEl(FIRST).querySelector('[data-testid="tree-item-personal"]')).toBeNull()
    expect(link(FIRST).textContent).not.toContain('Personal')
    expect(itemEl(SECOND).querySelector('[data-testid="tree-item-personal"]')).not.toBeNull()
    expect(link(SECOND).textContent).toContain('(Personal dashboard)')
  })

  it('shows a dashboard entry with its name, or with the display label, and an icon', async () => {
    const { wrapper } = await tree(false, { tree: financeTree(dashboardItem(FIRST, IT_COSTS!), dashboardItem(SECOND, RUN_COSTS!, 'Running costs')) })
    await expandFinance()
    expect(labels()).toEqual(['IT Costs', 'Running costs'])
    expect(wrapper.findAllComponents({ name: 'Icon' }).map((icon) => icon.props('name'))).toContain('i-lucide-layout-dashboard')
  })

  it('opens and selects a dashboard with one click', async () => {
    const { router } = await tree(false, { tree: financeTree(dashboardItem(FIRST, IT_COSTS!)) })
    await expandFinance()
    expect(link(FIRST).getAttribute('href')).toBe(`/dashboards/${IT_COSTS!.id}`)
    expect(link(FIRST).getAttribute('aria-current')).toBeNull()
    link(FIRST).click()
    await flushPromises()
    expect(router.currentRoute.value.path).toBe(`/dashboards/${IT_COSTS!.id}`)
    expect(selectionState.current).toMatchObject({ kind: 'dashboard', id: IT_COSTS!.id, name: 'IT Costs' })
    expect(link(FIRST).getAttribute('aria-current')).toBe('true')
  })

  it('removes a dashboard entry for viewpoint:manage, and offers nothing without it', async () => {
    const { recorded } = await tree(true, { tree: financeTree(dashboardItem(FIRST, IT_COSTS!), dashboardItem(SECOND, RUN_COSTS!)) })
    await expandFinance()
    itemEl(FIRST).querySelector<HTMLButtonElement>('[data-testid="tree-item-remove"]')!.click()
    await flushPromises()
    document.querySelector<HTMLButtonElement>('[data-testid="tree-confirm-submit"], [data-testid="tree-delete-confirm"]')?.click()
    await flushPromises()
    expect(recorded.filter((request) => request.method === 'DELETE').map((request) => request.path)).toEqual([`/api/v1/tree-nodes/${FINANCE}/items/${FIRST}`])
    expect(labels()).toEqual(['Run Costs'])
  })

  it('offers no removal to a reader', async () => {
    await tree(false, { tree: financeTree(dashboardItem(FIRST, IT_COSTS!)) })
    await expandFinance()
    expect(document.querySelector('[data-testid="tree-item-remove"]')).toBeNull()
  })

  describe('place in navigation', () => {
    const placement = { itemType: 'dashboard' as const, referenceId: IT_COSTS!.id, name: 'IT Costs' }

    async function place(options: Options) {
      const recorded: TreeRequest[] = []
      options.recorded = recorded
      const wrapper = mount(PlaceInNavigation, { props: { placement, fetchFn: navigationApi(options) }, global: { plugins: [ui, testRouter()] }, attachTo: document.body })
      mounted.push(wrapper)
      await wrapper.get('[data-testid="place-in-navigation"]').trigger('click')
      await flushPromises()
      document.querySelector<HTMLButtonElement>('[data-testid="place-submit"]')!.click()
      await flushPromises()
      return { recorded }
    }

    it('places a dashboard in the chosen folder and shows it in the tree', async () => {
      const { recorded } = await place({ tree: financeTree() })
      expect(recorded.at(-1)).toEqual({
        path: `/api/v1/tree-nodes/${ROOT_ID}/items`,
        method: 'POST',
        body: { itemType: 'dashboard', referenceId: IT_COSTS!.id, displayLabel: null },
      })
      expect(document.querySelector('[data-testid="place-error"]')).toBeNull()
      expect(navigation.tree?.items.map((entry) => entry.itemType)).toEqual(['dashboard'])
    })

    it('shows the text of a second entry in the same folder', async () => {
      await place({ tree: folder(ROOT_ID, 'Repository', null, [dashboardItem(FIRST, IT_COSTS!)]) })
      expect(document.querySelector('[data-testid="place-error"]')?.textContent).toBe('The dashboard is already in this folder, no longer exists, or the folder is full.')
    })
  })

  describe('follows dashboards', () => {
    beforeEach(() => {
      vi.useFakeTimers({ toFake: [...TIMERS] })
    })

    it.each([
      ['a hint with a dashboard', hint()],
      ['a hint for everything', hint({ dashboards: [], all: true })],
      ['a change of access', { type: 'access_changed' } as LiveEvent],
    ])('reads the tree again for %s and keeps what is expanded', async (_name, event) => {
      const options: Options = { tree: financeTree(dashboardItem(FIRST, IT_COSTS!)) }
      const { recorded } = await tree(false, options)
      await expandFinance()
      const before = treeReads(recorded)
      options.tree = financeTree(dashboardItem(FIRST, IT_COSTS!), dashboardItem(SECOND, CLOUD_SPENDING!))
      emitLive(event)
      await settle()
      expect(treeReads(recorded)).toBe(before + 1)
      expect(folderEl().getAttribute('aria-expanded')).toBe('true')
      expect(labels()).toEqual(['IT Costs', 'Cloud Spending'])
    })

    it.each([
      ['entities', hint({ dashboards: [], entities: [{ id: 1, metatypeId: 'm' }] })],
      ['catalogs', hint({ dashboards: [], catalogs: ['c0000000-0000-4000-8000-000000000001'] })],
    ])('reads nothing for a hint that names only %s', async (_name, event) => {
      const { recorded } = await tree(false, { tree: financeTree() })
      const before = recorded.length
      emitLive(event)
      await settle(5000)
      expect(recorded.length).toBe(before)
    })

    it('reads nothing while the explorer is collapsed, and once when it is shown again', async () => {
      const { recorded } = await tree(false, { tree: financeTree() })
      setCollapsed('explorer', true)
      await flushPromises()
      const before = treeReads(recorded)
      emitLive(hint())
      await settle(5000)
      expect(treeReads(recorded)).toBe(before)
      setCollapsed('explorer', false)
      await settle()
      expect(treeReads(recorded)).toBe(before + 1)
    })

    it('waits while a drag runs and reads once afterwards', async () => {
      const { recorded } = await tree(true, { tree: financeTree(dashboardItem(FIRST, IT_COSTS!), dashboardItem(SECOND, RUN_COSTS!)) })
      await expandFinance()
      const source = itemEl(FIRST).querySelector<HTMLElement>('[data-testid="tree-item-row"]')!
      const event = (type: string) => {
        const made = new Event(type, { bubbles: true, cancelable: true })
        Object.defineProperty(made, 'dataTransfer', { value: { effectAllowed: '', dropEffect: '', setData: () => undefined, getData: () => '' } })
        return made
      }
      const before = treeReads(recorded)
      source.dispatchEvent(event('dragstart'))
      await flushPromises()
      emitLive(hint())
      await settle(5000)
      expect(treeReads(recorded)).toBe(before)
      source.dispatchEvent(event('dragend'))
      await settle()
      expect(treeReads(recorded)).toBe(before + 1)
    })

    it('drops the answer of a read that a logout overtook', async () => {
      let release: () => void = () => undefined
      const gate = new Promise<void>((resolve) => (release = resolve))
      const options: Options = { tree: financeTree(dashboardItem(FIRST, IT_COSTS!)) }
      const fake = navigationApi(options)
      let hold = false
      const recorded: TreeRequest[] = []
      options.recorded = recorded
      const router = testRouter()
      await router.push('/')
      const fetchFn = ((input: RequestInfo | URL, init?: RequestInit) => {
        const answered = fake(input, init)
        return hold ? gate.then(() => answered) : answered
      }) as typeof fetch
      mounted.push(mount(NavigationTree, { props: { canManage: false, fetchFn }, global: { plugins: [ui, router] }, attachTo: document.body }))
      await flushPromises()
      hold = true
      emitLive(hint())
      await settle()
      clearTree()
      release()
      await flushPromises()
      expect(navigation.tree).toBeUndefined()
      expect(navigation.loading).toBe(false)
    })

    it('keeps the tree when the read fails', async () => {
      const options: Options = { tree: financeTree(dashboardItem(FIRST, IT_COSTS!)) }
      await tree(false, options)
      await expandFinance()
      options.failing = true
      emitLive(hint())
      await settle()
      expect(labels()).toEqual(['IT Costs'])
      expect(document.querySelector('[data-testid="tree-load-failed"]')).toBeNull()
    })
  })
})
