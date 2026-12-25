import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import type { Browser, BrowserItem } from '../../../shared/api/navigation'
import { clearBrowser } from '../../../shared/state/navigation'
import { clearSelection, selectionState } from '../../../shared/state/selection'
import {
  BROWSER,
  BROWSER_ITEMS,
  BROWSER_SOLUTION_ID,
  BROWSER_WITHOUT_PLATEAUS,
  ENTITIES,
  navigationApi,
  PLATEAU_2027_ID,
  PLATEAU_2030_ID,
  SOLUTIONS,
  type TreeRequest,
} from '../../../test/navigation'
import { testRouter } from '../../../test/router'
import SolutionBrowser from './SolutionBrowser.vue'

const mounted: VueWrapper[] = []

async function browser(options: Parameters<typeof navigationApi>[0] = {}) {
  const recorded: TreeRequest[] = options.recorded ?? []
  // the options object stays the one of the test, so that a test can change what the fake answers next
  options.recorded = recorded
  const router = testRouter()
  await router.push('/')
  const wrapper = mount(SolutionBrowser, {
    props: { fetchFn: navigationApi(options) },
    global: { plugins: [ui, router] },
    attachTo: document.body,
  })
  mounted.push(wrapper)
  await flushPromises()
  return { wrapper, router, recorded }
}

function row(key: string) {
  return document.querySelector<HTMLElement>(`[data-node-key="${key}"]`)
}

async function expand(key: string) {
  row(key)!.querySelector<HTMLButtonElement>('[data-testid="browser-toggle"]')!.click()
  await flushPromises()
}

function topLevel() {
  return [...document.querySelectorAll('[role="tree"] > [data-testid="browser-node"] > div [data-testid="browser-label"]')].map((element) => element.textContent?.replace(/\s+/g, ' ').trim())
}

function itemsOf(key: string) {
  return [...row(key)!.querySelectorAll('[data-testid="browser-item"]')].map((element) => element.querySelector('[data-testid="browser-item-link"]')!.textContent?.trim())
}

function itemRequests(recorded: TreeRequest[]) {
  return recorded.filter((request) => request.path.startsWith('/api/v1/views/browser/items'))
}

function manyEntities(count: number): BrowserItem[] {
  return Array.from({ length: count }, (_, index) => ({
    kind: 'entity' as const,
    id: String(100 + index),
    name: `Entity ${String(index).padStart(3, '0')}`,
    metatypeAbbreviation: 'APP',
    entityId: null,
    solutionId: null,
    deltaType: null,
    notation: null,
    childCount: 0,
    structuringAid: false,
    version: 1,
  }))
}

// spec navigation/solution-browser
describe('SolutionBrowser', () => {
  beforeEach(() => {
    clearBrowser()
  })

  afterEach(() => {
    mounted.splice(0).forEach((wrapper) => wrapper.unmount())
    document.body.innerHTML = ''
  })

  describe('top level', () => {
    it('shows the current state first, then the plateaus, then the projects', async () => {
      await browser()
      expect(topLevel()).toEqual(['Current state', '2027 (1)', 'TO-BE 2030 (0)', 'Projects (1)'])
    })

    it('shows only the current state and the projects without plateau mode', async () => {
      await browser({ browser: BROWSER_WITHOUT_PLATEAUS })
      expect(topLevel()).toEqual(['Current state', 'Projects (0)'])
    })

    it('greys out an empty plateau and an empty group, not hidden', async () => {
      await browser({ browser: BROWSER_WITHOUT_PLATEAUS })
      const projects = row('projects')!
      expect(projects.querySelector('[data-testid="browser-label"]')!.getAttribute('data-empty')).toBe('true')
      expect(projects.querySelector('[data-testid="browser-label"]')!.className).toContain('text-muted')
      expect(projects.querySelector('[data-testid="browser-toggle"]')!.className).toContain('invisible')
    })

    it('greys out an empty plateau', async () => {
      await browser()
      expect(row(`plateau:${PLATEAU_2030_ID}`)!.querySelector('[data-testid="browser-label"]')!.getAttribute('data-empty')).toBe('true')
      expect(row(`plateau:${PLATEAU_2027_ID}`)!.querySelector('[data-testid="browser-label"]')!.getAttribute('data-empty')).toBeNull()
    })

    it('lists plateau solutions under their plateau and project solutions under the projects', async () => {
      await browser()
      await expand(`plateau:${PLATEAU_2027_ID}`)
      await expand('projects')
      const under2027 = [...row(`plateau:${PLATEAU_2027_ID}`)!.querySelectorAll('[data-testid="browser-node"]')].map((node) => node.getAttribute('data-node-key'))
      expect(under2027).toContain(`solution:${SOLUTIONS[0]!.id}`)
      expect(row('projects')!.querySelector(`[data-node-key="solution:${SOLUTIONS[1]!.id}"]`)).not.toBeNull()
    })

    it('shows a retry when the browser cannot be loaded', async () => {
      await browser({ failingBrowser: true })
      expect(document.querySelector('[data-testid="browser-load-failed"]')).not.toBeNull()
      expect(document.querySelector('[role="tree"]')).toBeNull()
    })
  })

  describe('categories', () => {
    it('shows the counts of the current state and greys out an empty category', async () => {
      await browser({ browser: { ...BROWSER, currentState: { components: 4, connections: 2, catalogs: 0, diagrams: 0, dashboards: 0 } } })
      await expand('current-state')
      const labels = ['components', 'connections', 'catalogs', 'diagrams', 'dashboards'].map((name) => row(`current-state:${name}`)!.querySelector('[data-testid="browser-label"]')!)
      expect(labels.map((label) => label.textContent?.replace(/\s+/g, ' ').trim())).toEqual(['Components (4)', 'Connections (2)', 'Catalogs (0)', 'Diagrams (0)', 'Dashboards (0)'])
      expect(labels.map((label) => label.getAttribute('data-empty'))).toEqual([null, null, 'true', 'true', 'true'])
    })

    it('has the category Components only under a solution, with its number of deltas', async () => {
      await browser()
      await expand('projects')
      await expand(`solution:${SOLUTIONS[1]!.id}`)
      expect([...row(`solution:${SOLUTIONS[1]!.id}`)!.querySelectorAll('[data-testid="browser-label"]')].map((label) => label.textContent?.replace(/\s+/g, ' ').trim())).toEqual([
        'ERP Consolidation',
        'Components (0)',
      ])
    })

    it('loads no category before it is expanded and each only once', async () => {
      const { recorded } = await browser()
      await expand('current-state')
      expect(itemRequests(recorded)).toHaveLength(0)
      await expand('current-state:components')
      expect(itemRequests(recorded)).toHaveLength(1)
      await expand('current-state:components')
      await expand('current-state:components')
      expect(itemRequests(recorded)).toHaveLength(1)
      expect(itemRequests(recorded)[0]!.path).toContain('scope=current-state&category=components&page=0&pageSize=50')
    })

    it('does not load a category with 0 objects', async () => {
      const { recorded } = await browser()
      await expand('projects')
      await expand(`solution:${SOLUTIONS[1]!.id}`)
      await expand(`solution:${SOLUTIONS[1]!.id}:components`)
      expect(itemRequests(recorded)).toHaveLength(0)
    })

    it('asks for the solution of a solution category', async () => {
      const { recorded } = await browser()
      await expand(`plateau:${PLATEAU_2027_ID}`)
      await expand(`solution:${BROWSER_SOLUTION_ID}`)
      await expand(`solution:${BROWSER_SOLUTION_ID}:components`)
      expect(itemRequests(recorded)[0]!.path).toContain(`scope=solution&category=components&page=0&pageSize=50&solutionId=${BROWSER_SOLUTION_ID}`)
    })
  })

  describe('contents', () => {
    it('lists entities as buttons with the metatype abbreviation where there is one', async () => {
      await browser()
      await expand('current-state')
      await expand('current-state:components')
      const links = [...row('current-state:components')!.querySelectorAll<HTMLElement>('[data-testid="browser-item-link"]')]
      expect(links.map((link) => [link.tagName, link.textContent?.trim()])).toEqual([
        ['BUTTON', 'SAP ERP'],
        ['BUTTON', 'Workday'],
        ['BUTTON', 'Zendesk'],
      ])
      expect([...row('current-state:components')!.querySelectorAll('[data-testid="browser-item"]')].map((item) => item.querySelector('[data-testid="browser-item-abbreviation"]')?.textContent?.trim() ?? null)).toEqual(['APP', 'APP', null])
    })

    // spec navigation/solution-browser "Open an entity" (US-170 AC7)
    describe('select and open', () => {
      beforeEach(() => clearSelection())
      const entity = () => row('current-state:components')!.querySelector<HTMLElement>('[data-item-id="9101"] [data-testid="browser-item-link"]')!

      async function components() {
        const result = await browser()
        await expand('current-state')
        await expand('current-state:components')
        return result
      }

      it('selects an entity with one click and keeps the page', async () => {
        const { router } = await components()
        entity().click()
        await flushPromises()
        expect(selectionState.current).toEqual({ kind: 'entity', entityId: 9101, name: 'SAP ERP' })
        expect(router.currentRoute.value.path).toBe('/')
        expect(entity().getAttribute('aria-current')).toBe('true')
      })

      it('opens the change history with a double click, with the page as "from", and selects the entity', async () => {
        const { router } = await components()
        await router.push('/catalogs/7')
        entity().dispatchEvent(new MouseEvent('dblclick', { bubbles: true }))
        await flushPromises()
        expect(router.currentRoute.value.path).toBe('/entities/9101/history')
        expect(router.currentRoute.value.query.from).toBe('/catalogs/7')
        expect(selectionState.current).toMatchObject({ entityId: 9101 })
      })

      it('opens with Enter and does not open with another key', async () => {
        const { router } = await components()
        entity().dispatchEvent(new KeyboardEvent('keydown', { key: 'a', bubbles: true }))
        await flushPromises()
        expect(router.currentRoute.value.path).toBe('/')
        entity().dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true, cancelable: true }))
        await flushPromises()
        expect(router.currentRoute.value.path).toBe('/entities/9101/history')
      })

      it('tells the narrow window to close the explorer after opening but not after selecting', async () => {
        const { wrapper } = await components()
        entity().click()
        await flushPromises()
        expect(wrapper.findComponent({ name: 'SolutionBrowser' }).emitted('navigate')).toBeUndefined()
        entity().dispatchEvent(new MouseEvent('dblclick', { bubbles: true }))
        await flushPromises()
        expect(wrapper.findComponent({ name: 'SolutionBrowser' }).emitted('navigate')).toHaveLength(1)
      })

      it('opens a catalog and a diagram with one click and selects them', async () => {
        const { router } = await browser()
        await expand('current-state')
        await expand('current-state:catalogs')
        row('current-state:catalogs')!.querySelector<HTMLElement>('[data-testid="browser-item-link"]')!.click()
        await flushPromises()
        expect(router.currentRoute.value.path).toBe('/catalogs/c0000000-0000-4000-8000-000000000001')
        expect(selectionState.current).toMatchObject({ kind: 'catalog', id: 'c0000000-0000-4000-8000-000000000001' })
        await expand('current-state:diagrams')
        row('current-state:diagrams')!.querySelector<HTMLElement>('[data-testid="browser-item-link"]')!.click()
        await flushPromises()
        expect(router.currentRoute.value.path).toBe('/diagrams/a1000000-0000-4000-8000-000000000001')
        expect(selectionState.current).toMatchObject({ kind: 'diagram', name: 'Order to Cash' })
      })

      it('selects a delta in the state of its solution: a modified one by its entity, a proposed one by its delta', async () => {
        const { router } = await browser()
        await expand(`plateau:${PLATEAU_2027_ID}`)
        await expand(`solution:${BROWSER_SOLUTION_ID}`)
        await expand(`solution:${BROWSER_SOLUTION_ID}:components`)
        const links = [...row(`solution:${BROWSER_SOLUTION_ID}:components`)!.querySelectorAll<HTMLElement>('[data-testid="browser-item-link"]')]
        const named = (name: string) => links.find((link) => link.textContent?.trim() === name)!
        named('SAP ERP').click()
        expect(selectionState.current).toMatchObject({ kind: 'entity', entityId: 9101, solution: { id: BROWSER_SOLUTION_ID, name: 'Cloud Migration' } })
        expect(router.currentRoute.value.path).toBe('/')
        named('CRM Cloud').click()
        const proposed = selectionState.current
        expect(proposed).toMatchObject({ kind: 'entity', name: 'CRM Cloud', solution: { id: BROWSER_SOLUTION_ID } })
        expect(proposed && 'entityId' in proposed ? proposed.entityId : undefined).toBeUndefined()
        expect(proposed && 'deltaId' in proposed ? proposed.deltaId : undefined).toBeDefined()
        named('CRM Cloud').dispatchEvent(new MouseEvent('dblclick', { bubbles: true }))
        await flushPromises()
        expect(router.currentRoute.value.path).toMatch(new RegExp(`^/solutions/${BROWSER_SOLUTION_ID}/deltas/.+/history$`))
        named('SAP ERP').dispatchEvent(new MouseEvent('dblclick', { bubbles: true }))
        await flushPromises()
        expect(router.currentRoute.value.path).toBe('/entities/9101/history')
      })
    })

    it('links a catalog to its page', async () => {
      await browser()
      await expand('current-state')
      await expand('current-state:catalogs')
      const links = [...row('current-state:catalogs')!.querySelectorAll<HTMLAnchorElement>('[data-testid="browser-item-link"]')]
      expect(links.map((link) => link.getAttribute('href'))).toEqual(['/catalogs/c0000000-0000-4000-8000-000000000001', '/catalogs/c0000000-0000-4000-8000-000000000002'])
    })

    // spec navigation/solution-browser "Diagrams in the browser"
    it('lists the diagrams with the notation of their viewpoint and links them to their page', async () => {
      await browser()
      await expand('current-state')
      expect(row('current-state:diagrams')!.querySelector('[data-testid="browser-label"]')!.textContent?.replace(/\s+/g, ' ').trim()).toBe('Diagrams (2)')
      await expand('current-state:diagrams')
      const items = [...row('current-state:diagrams')!.querySelectorAll<HTMLElement>('[data-testid="browser-item"]')]
      expect(items.map((item) => item.querySelector('[data-testid="browser-item-link"]')!.textContent?.trim())).toEqual(['Order to Cash', 'Procure to Pay'])
      expect(items.map((item) => item.querySelector('[data-testid="browser-item-notation"]')!.textContent?.trim())).toEqual(['archimate3', 'bpmn2'])
      expect(items.map((item) => item.querySelector('[data-testid="browser-item-link"]')!.getAttribute('href'))).toEqual([
        '/diagrams/a1000000-0000-4000-8000-000000000001',
        '/diagrams/a1000000-0000-4000-8000-000000000002',
      ])
    })

    it('lists the deltas as buttons with a badge for each delta type and links a solution to its page', async () => {
      await browser()
      await expand(`plateau:${PLATEAU_2027_ID}`)
      await expand(`solution:${BROWSER_SOLUTION_ID}`)
      await expand(`solution:${BROWSER_SOLUTION_ID}:components`)
      const category = row(`solution:${BROWSER_SOLUTION_ID}:components`)!
      expect(itemsOf(`solution:${BROWSER_SOLUTION_ID}:components`)).toEqual(['CRM Cloud', 'Legacy CRM', 'SAP ERP'])
      expect([...category.querySelectorAll('[data-testid="browser-item-link"]')].map((link) => link.tagName)).toEqual(Array(3).fill('BUTTON'))
      expect([...category.querySelectorAll('[data-testid="browser-item-delta"]')].map((badge) => [badge.getAttribute('data-delta-type'), badge.textContent?.trim()])).toEqual([
        ['new', 'New'],
        ['retiring', 'Retiring'],
        ['modified', 'Modified'],
      ])
      expect(row(`solution:${BROWSER_SOLUTION_ID}`)!.querySelector('[data-testid="browser-solution-link"]')!.getAttribute('href')).toBe(`/solutions/${BROWSER_SOLUTION_ID}`)
    })

    it('shows a name with markup literally', async () => {
      const markup = '<img src=x onerror=alert(1)>'
      const solutions = { ...BROWSER, projects: [{ id: SOLUTIONS[1]!.id, name: markup, status: 'draft', components: 1 }] } as Browser
      await browser({
        browser: solutions,
        browserItems: { ...BROWSER_ITEMS, [`solution:${SOLUTIONS[1]!.id}:components`]: [{ ...BROWSER_ITEMS[`solution:${BROWSER_SOLUTION_ID}:components`]![0]!, name: markup }] },
      })
      await expand('projects')
      await expand(`solution:${SOLUTIONS[1]!.id}`)
      await expand(`solution:${SOLUTIONS[1]!.id}:components`)
      expect(row(`solution:${SOLUTIONS[1]!.id}`)!.querySelector('[data-testid="browser-label"]')!.textContent).toContain(markup)
      expect(itemsOf(`solution:${SOLUTIONS[1]!.id}:components`)).toEqual([markup])
      expect(document.querySelector('img')).toBeNull()
    })

    it('shows an error with a retry when a category cannot be loaded', async () => {
      const failing = navigationApi()
      let failItems = true
      const fetchFn: typeof fetch = async (input, init) => {
        if (failItems && String(input).includes('/views/browser/items')) {
          return new Response('{}', { status: 500, headers: { 'Content-Type': 'application/problem+json' } })
        }
        return failing(input, init)
      }
      const router = testRouter()
      await router.push('/')
      mounted.push(mount(SolutionBrowser, { props: { fetchFn }, global: { plugins: [ui, router] }, attachTo: document.body }))
      await flushPromises()
      await expand('current-state')
      await expand('current-state:components')
      expect(document.querySelector('[data-testid="browser-category-failed"]')).not.toBeNull()
      failItems = false
      document.querySelector<HTMLButtonElement>('[data-testid="browser-category-failed"] button')!.click()
      await flushPromises()
      expect(document.querySelector('[data-testid="browser-category-failed"]')).toBeNull()
      expect(itemsOf('current-state:components')).toHaveLength(3)
    })
  })

  describe('paging', () => {
    // total 51 pages as 50 + 1; 50 and 49 test the boundary below the page size
    it.each([
      { total: 51, loaded: 50, more: true },
      { total: 50, loaded: 50, more: false },
      { total: 49, loaded: 49, more: false },
      { total: 1, loaded: 1, more: false },
    ])('offers "Load more" only while fewer than the total are loaded (total $total)', async ({ total, loaded, more }) => {
      const items = manyEntities(total)
      await browser({
        browser: { ...BROWSER, currentState: { components: total, connections: 0, catalogs: 0, diagrams: 0, dashboards: 0 } },
        browserItems: { 'current-state:components': items },
      })
      await expand('current-state')
      await expand('current-state:components')
      expect(itemsOf('current-state:components')).toHaveLength(loaded)
      expect(row('current-state:components')!.querySelector('[data-testid="browser-load-more"]') !== null).toBe(more)
    })

    it('loads the second page and then no more', async () => {
      const { recorded } = await browser({
        browser: { ...BROWSER, currentState: { components: 51, connections: 0, catalogs: 0, diagrams: 0, dashboards: 0 } },
        browserItems: { 'current-state:components': manyEntities(51) },
      })
      await expand('current-state')
      await expand('current-state:components')
      row('current-state:components')!.querySelector<HTMLButtonElement>('[data-testid="browser-load-more"]')!.click()
      await flushPromises()
      expect(itemsOf('current-state:components')).toHaveLength(51)
      expect(itemsOf('current-state:components')[50]).toBe('Entity 050')
      expect(row('current-state:components')!.querySelector('[data-testid="browser-load-more"]')).toBeNull()
      expect(itemRequests(recorded).map((request) => /page=(\d+)/.exec(request.path)![1])).toEqual(['0', '1'])
    })

    it('keeps the loaded objects when the node is collapsed and expanded again', async () => {
      const { recorded } = await browser()
      await expand('current-state')
      await expand('current-state:components')
      await expand('current-state:components')
      await expand('current-state:components')
      expect(itemsOf('current-state:components')).toEqual([ENTITIES[0]!.name, ENTITIES[1]!.name, 'Zendesk'])
      expect(itemRequests(recorded)).toHaveLength(1)
    })
  })

  // spec navigation/solution-browser "Dashboards in the browser" (US-176, design D1 of us-176-dashboards-in-explorer)
  describe('dashboards', () => {
    beforeEach(() => clearSelection())

    function dashboardRows(count: number): BrowserItem[] {
      return Array.from({ length: count }, (_, index) => ({
        kind: 'dashboard' as const,
        id: `d2000000-0000-4000-8000-${String(index).padStart(12, '0')}`,
        name: `Board ${String(index).padStart(3, '0')}`,
        metatypeAbbreviation: null,
        entityId: null,
        solutionId: null,
        deltaType: null,
        notation: null,
        childCount: 0,
        structuringAid: false,
        version: 0,
      }))
    }

    it('is the last category of the current state, with its count, and lists the dashboards by name', async () => {
      await browser()
      await expand('current-state')
      const categories = [...row('current-state')!.querySelectorAll(':scope > ul > [data-testid="browser-node"]')].map((node) => node.getAttribute('data-node-key'))
      expect(categories).toEqual(['components', 'connections', 'catalogs', 'diagrams', 'dashboards'].map((name) => `current-state:${name}`))
      expect(row('current-state:dashboards')!.querySelector('[data-testid="browser-label"]')!.textContent?.replace(/\s+/g, ' ').trim()).toBe('Dashboards (3)')
      await expand('current-state:dashboards')
      expect(itemsOf('current-state:dashboards')).toEqual(['Cloud Spending', 'IT Costs', 'Run Costs'])
    })

    it('greys out the category without dashboards and does not load it', async () => {
      const { recorded } = await browser({ browser: BROWSER_WITHOUT_PLATEAUS })
      await expand('current-state')
      const label = row('current-state:dashboards')!.querySelector('[data-testid="browser-label"]')!
      expect(label.getAttribute('data-empty')).toBe('true')
      expect(label.textContent?.replace(/\s+/g, ' ').trim()).toBe('Dashboards (0)')
      row('current-state:dashboards')!.querySelector<HTMLButtonElement>('[data-testid="browser-toggle"]')!.click()
      await flushPromises()
      expect(itemRequests(recorded).filter((request) => request.path.includes('category=dashboards'))).toEqual([])
    })

    it('opens a dashboard and selects it with one click, and marks the selection', async () => {
      const { router } = await browser()
      await expand('current-state')
      await expand('current-state:dashboards')
      const first = row('current-state:dashboards')!.querySelector<HTMLElement>('[data-testid="browser-item-link"]')!
      expect(first.getAttribute('aria-current')).toBeNull()
      first.click()
      await flushPromises()
      expect(router.currentRoute.value.path).toBe('/dashboards/d1000000-0000-4000-8000-000000000003')
      expect(selectionState.current).toMatchObject({ kind: 'dashboard', id: 'd1000000-0000-4000-8000-000000000003', name: 'Cloud Spending' })
      expect(first.getAttribute('aria-current')).toBe('true')
    })

    it.each([
      { total: 51, more: true },
      { total: 50, more: false },
    ])('offers "Load more" only while fewer than the total are loaded (total $total) and adds the 51st', async ({ total, more }) => {
      await browser({
        browser: { ...BROWSER, currentState: { ...BROWSER.currentState, dashboards: total } },
        browserItems: { 'current-state:dashboards': dashboardRows(total) },
      })
      await expand('current-state')
      await expand('current-state:dashboards')
      expect(itemsOf('current-state:dashboards')).toHaveLength(50)
      const button = row('current-state:dashboards')!.querySelector<HTMLButtonElement>('[data-testid="browser-load-more"]')
      expect(button !== null).toBe(more)
      if (more) {
        button!.click()
        await flushPromises()
        expect(itemsOf('current-state:dashboards')).toHaveLength(51)
        expect(itemsOf('current-state:dashboards')[50]).toBe('Board 050')
        expect(row('current-state:dashboards')!.querySelector('[data-testid="browser-load-more"]')).toBeNull()
      }
    })

    it('does not add an object twice that a page moved while it was loading', async () => {
      // a dashboard created meanwhile moves "Board 049" from the first page to the second
      const rows = dashboardRows(52)
      const options: Parameters<typeof navigationApi>[0] = {
        browser: { ...BROWSER, currentState: { ...BROWSER.currentState, dashboards: 52 } },
        browserItems: { 'current-state:dashboards': rows.slice(0, 51) },
      }
      await browser(options)
      await expand('current-state')
      await expand('current-state:dashboards')
      options.browserItems = { 'current-state:dashboards': [rows[51]!, ...rows.slice(0, 51)] }
      row('current-state:dashboards')!.querySelector<HTMLButtonElement>('[data-testid="browser-load-more"]')!.click()
      await flushPromises()
      const names = itemsOf('current-state:dashboards')
      expect(new Set(names).size).toBe(names.length)
    })
  })
})
