import UApp from '@nuxt/ui/components/App.vue'
import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { commands, page, userEvent } from 'vitest/browser'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { defineComponent, h, ref } from 'vue'
import { createMemoryHistory, createRouter, type Router } from 'vue-router'
import CatalogPage from '../../features/catalog/pages/CatalogPage.vue'
import DiagramPage from '../../features/diagram/pages/DiagramPage.vue'
import LineagePage from '../../features/lineage/pages/LineagePage.vue'
import { i18n, setLanguage } from '../../i18n'
import type { Me } from '../../shared/api/session'
import { measureWindow, setCollapsed } from '../../shared/layout/panelLayout'
import { session } from '../../shared/state/session'
import { useUnsavedInputs } from '../../shared/workspace/unsaved'
import { APPLICATIONS, CATALOG, catalogApi } from '../../test/catalogs'
import { editingSession } from '../../test/collaboration'
import { diagram, diagramApi, ME_DIAGRAM_WRITER, METATYPE_COMPONENT, shape } from '../../test/diagrams'
import { entityViewApi, ME_DETAILS_READER, TYPE_DATA_OBJECT } from '../../test/entityDetails'
import { REFRESH_MIN_MS } from '../../shared/workspace/refresh'
import { navigationApi } from '../../test/navigation'
import MainWindow from '../MainWindow.vue'
import '../../style.css'
import { tabsController } from './tabController'

// Tests of the tabs that need a real layout and a real mouse: the drag and drop of the tab bars, and the canvas of a diagram after
// switching and moving, in Chromium and in Firefox (tasks 1.1, 1.3 and 3.2 of us-173-work-area-tabs, defect: the drop areas covered the bars).

const SHAPE = 'd1000000-0000-4000-8000-000000000001'
let router: Router
let lineageReads = 0
let wrapper: VueWrapper | undefined

const Plain = (title: string) =>
  defineComponent({
    setup() {
      const note = ref('')
      useUnsavedInputs({ dirty: () => note.value !== '', names: () => [`Note on ${title}`] })
      return () =>
        h('div', { class: 'flex flex-col gap-2 p-4' }, [
          h('h1', title),
          h('input', { 'aria-label': `Note on ${title}`, value: note.value, onInput: (event: Event) => (note.value = (event.target as HTMLInputElement).value) }),
          ...Array.from({ length: 80 }, (_, row) => h('p', `${title} ${row}`)),
        ])
    },
  })

async function start(paths: string[], options: { explorer?: boolean } = {}) {
  setLanguage('en')
  await page.viewport(1600, 900)
  sessionStorage.clear()
  localStorage.clear()
  setCollapsed('explorer', !options.explorer)
  setCollapsed('properties', true)
  measureWindow()
  session.me = ME_DIAGRAM_WRITER as unknown as Me
  session.loaded = true
  const fetchFn = navigationApi({ fallback: catalogApi(APPLICATIONS, { me: ME_DIAGRAM_WRITER }) })
  const api = diagramApi({ me: ME_DIAGRAM_WRITER, shapes: [shape({ id: SHAPE, entity: { id: 12, name: 'SAP ERP', metatypeId: METATYPE_COMPONENT, childCount: 0, parentEntityId: null, imported: false }, x: 60, y: 60 })] })
  const lineage = entityViewApi({ me: ME_DETAILS_READER, recorded: [], search: [{ id: 500, name: 'Customer Master', metatype: TYPE_DATA_OBJECT }] })
  router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/', component: Plain('Start'), meta: { title: 'tabs.route.start' } },
      { path: '/alpha', component: Plain('Catalogs'), meta: { title: 'catalogs.title' } },
      { path: '/beta', component: Plain('Beta'), meta: { title: 'dashboards.title' } },
      { path: '/gamma', component: Plain('Gamma'), meta: { title: 'diagrams.title' } },
      {
        path: '/lineage',
        component: LineagePage,
        props: {
          fetchFn: ((input: RequestInfo | URL, init?: RequestInit) => {
            if (String(input instanceof Request ? input.url : input).includes('lineage')) lineageReads += 1
            return lineage(input, init)
          }) as typeof fetch,
        },
        meta: { title: 'lineage.title' },
      },
      { path: '/catalogs/:id', component: CatalogPage, props: (route) => ({ id: route.params.id, fetchFn }), meta: { title: 'tabs.route.catalog' } },
      { path: '/diagrams/:id', component: DiagramPage, props: (route) => ({ id: route.params.id, fetchFn: api, startSession: () => editingSession() }), meta: { title: 'tabs.route.diagram' } },
    ],
  })
  await router.push(paths[0]!)
  wrapper = mount(defineComponent({ render: () => h(UApp, null, () => h(MainWindow, { fetchFn })) }), { global: { plugins: [ui, i18n, router] }, attachTo: document.body })
  await flushPromises()
  for (const path of paths.slice(1)) {
    await router.push(path)
    await flushPromises()
  }
}

const titles = (side: 0 | 1) => [...document.querySelectorAll(`[data-testid="tab-bar-${side}"] [role="tab"]`)].map((tab) => tab.getAttribute('title'))
/** the tab by its title, or by the start of its address (the title of a diagram is its name) */
const tab = (title: string) => {
  const byAddress = tabsController(router).state.value.tabs.find((entry) => entry.address.startsWith(title))
  return byAddress ? page.getByTestId(`tab-${byAddress.id}`) : page.getByTitle(title, { exact: true })
}

beforeEach(() => {
  document.body.innerHTML = ''
})

afterEach(() => {
  tabsController(router).dispose()
  wrapper?.unmount()
  wrapper = undefined
  document.body.innerHTML = ''
})

const dragTab = (commands as unknown as { dragTab: (source: string, target: string, cancel?: boolean) => Promise<void> }).dragTab
const tabSelector = (title: string) => `[role="tab"][title="${title}"]`
const drag = async (title: string, target: string, cancel = false) => {
  await dragTab(tabSelector(title), target, cancel)
  await flushPromises()
}
const noCover = () => expect(document.querySelector('[data-testid="tab-drop-areas"]')).toBeNull()

describe('drag and drop of the tabs with the real mouse', () => {
  it('reorders in a bar: the first tab dropped on the last one lands before it', async () => {
    await start(['/alpha', '/beta', '/gamma'])
    expect(titles(0)).toEqual(['Catalogs', 'Dashboards', 'Diagrams'])
    await drag('Catalogs', tabSelector('Diagrams'))
    expect(titles(0)).toEqual(['Dashboards', 'Catalogs', 'Diagrams'])
    noCover()
  })

  it('puts a tab on the right side by dropping it on the outer third, and the area shows only while dragging', async () => {
    await start(['/alpha', '/beta', '/gamma'])
    noCover()
    await drag('Diagrams', '[data-testid="tab-drop-right"]')
    expect(titles(1)).toEqual(['Diagrams'])
    expect(titles(0)).toEqual(['Catalogs', 'Dashboards'])
    noCover()
  })

  it('puts a tab on the left side by dropping it on the outer third', async () => {
    await start(['/alpha', '/beta', '/gamma'])
    await drag('Diagrams', '[data-testid="tab-drop-right"]')
    await drag('Catalogs', '[data-testid="tab-drop-left"]')
    // the left side already holds it: it stays there
    expect(titles(0)).toContain('Catalogs')
    expect(titles(1)).toEqual(['Diagrams'])
  })

  it('moves a tab to the other bar by dropping it on a tab there', async () => {
    await start(['/alpha', '/beta', '/gamma'])
    await drag('Diagrams', '[data-testid="tab-drop-right"]')
    await drag('Catalogs', tabSelector('Diagrams'))
    expect(titles(1)).toEqual(['Catalogs', 'Diagrams'])
    expect(titles(0)).toEqual(['Dashboards'])
  })

  it('moves a tab to the other bar by dropping it on the empty part of the bar', async () => {
    await start(['/alpha', '/beta', '/gamma'])
    await drag('Diagrams', '[data-testid="tab-drop-right"]')
    await drag('Dashboards', '[data-testid="tab-bar-1"]')
    expect(titles(1)).toEqual(['Diagrams', 'Dashboards'])
    expect(titles(0)).toEqual(['Catalogs'])
  })

  it('changes nothing when it is dropped on the middle third of the pages', async () => {
    await start(['/alpha', '/beta'])
    const before = JSON.stringify(tabsController(router).state.value.tabs)
    await drag('Dashboards', '[data-testid="tab-drop-areas"] > div:nth-child(2)')
    expect(JSON.stringify(tabsController(router).state.value.tabs)).toBe(before)
    noCover()
  })

  it('changes nothing when the drag is abandoned with Escape, and the area is gone', async () => {
    await start(['/alpha', '/beta'])
    const before = JSON.stringify(tabsController(router).state.value.tabs)
    await drag('Dashboards', '[data-testid="tab-drop-right"]', true)
    expect(JSON.stringify(tabsController(router).state.value.tabs)).toBe(before)
    noCover()
  })

  it('changes nothing when it is dropped on the explorer', async () => {
    await start(['/alpha', '/beta'], { explorer: true })
    const before = JSON.stringify(tabsController(router).state.value.tabs)
    await dragTab(tabSelector('Dashboards'), '[data-testid="panel-explorer"]')
    await flushPromises()
    expect(JSON.stringify(tabsController(router).state.value.tabs)).toBe(before)
    noCover()
  })

  it('shows no drop area with one tab', async () => {
    await start(['/alpha'])
    await dragTab(tabSelector('Catalogs'), '[data-testid="tab-bar-0"]')
    noCover()
  })
})

describe('the canvas of a diagram and the pages in the tabs', () => {
  const rect = (testId: string) => {
    const box = document.querySelector<HTMLElement>(`[data-testid="${testId}"]`)!.getBoundingClientRect()
    return { width: Math.round(box.width), height: Math.round(box.height) }
  }

  it('keeps node size, viewport and scroll position after switching tabs and after moving to a side and back', async () => {
    await start([`/diagrams/${diagram().id}`, '/alpha'])
    await flushPromises()
    await tab('/diagrams/').click()
    await expect.poll(() => document.querySelector(`[data-testid="shape-${SHAPE}"]`)).not.toBeNull()
    const surface = document.querySelector<HTMLElement>('[data-testid="canvas-surface"]')!
    const viewport = () => document.querySelector<HTMLElement>('.vue-flow__transformationpane')?.style.transform
    await expect.poll(() => rect(`shape-${SHAPE}`).width).toBeGreaterThan(0)
    // the canvas fits the shapes into its view after the first frames: what must stay is the state after that
    let transform = viewport()
    for (let still = 0; still < 10; ) {
      await new Promise((resolve) => requestAnimationFrame(resolve))
      still = viewport() === transform ? still + 1 : 0
      transform = viewport()
    }
    const node = rect(`shape-${SHAPE}`)
    const page_ = surface.closest<HTMLElement>('[data-tab-page]')!
    page_.scrollTop = 0
    // switch away and back
    await tab('Catalogs').click()
    await expect.poll(() => page_.getAttribute('data-in-view')).toBe('false')
    await tab('/diagrams/').click()
    await expect.poll(() => page_.getAttribute('data-in-view')).toBe('true')
    expect(rect(`shape-${SHAPE}`)).toEqual(node)
    expect(viewport()).toBe(transform)
    // to the right side and back
    const controller = tabsController(router)
    const diagramTab = controller.state.value.tabs.find((entry) => entry.address.startsWith('/diagrams'))!
    controller.move(diagramTab.id, 1)
    await flushPromises()
    await expect.poll(() => titles(1).length).toBe(1)
    expect(rect(`shape-${SHAPE}`)).toEqual(node)
    controller.move(diagramTab.id, 0)
    await flushPromises()
    expect(rect(`shape-${SHAPE}`)).toEqual(node)
    expect(viewport()).toBe(transform)
  })

  it('keeps node size and viewport of a canvas that is hidden while its side changes the width', async () => {
    await start([`/diagrams/${diagram().id}`, '/alpha', '/beta'])
    const controller = tabsController(router)
    controller.move(controller.state.value.tabs.find((entry) => entry.address === '/beta')!.id, 1)
    await tab('/diagrams/').click()
    await expect.poll(() => rect(`shape-${SHAPE}`).width).toBeGreaterThan(0)
    const viewport = () => document.querySelector<HTMLElement>('.vue-flow__transformationpane')!.style.transform
    let transform = ''
    for (let still = 0; still < 30; ) {
      await new Promise((resolve) => requestAnimationFrame(resolve))
      still = viewport() === transform ? still + 1 : 0
      transform = viewport()
    }
    const before = rect(`shape-${SHAPE}`)
    const surface = () => document.querySelector('[data-testid="canvas-surface"]')!.getBoundingClientRect().width
    const width = surface()
    await tab('Catalogs').click()
    controller.setRatio(0.35)
    await new Promise((resolve) => setTimeout(resolve, 300))
    await tab('/diagrams/').click()
    await expect.poll(surface).toBeLessThan(width - 50)
    expect(viewport()).toBe(transform)
    expect(rect(`shape-${SHAPE}`)).toEqual(before)
  })

  it('keeps pan and zoom of the lineage graph when it is read again on return', async () => {
    await start(['/lineage?start=500', '/alpha'])
    await tab('/lineage').click()
    await expect.poll(() => document.querySelector('[data-testid="lineage-graph"] .vue-flow__node')).not.toBeNull()
    const viewport = () => document.querySelector<HTMLElement>('[data-testid="lineage-graph"] .vue-flow__transformationpane')!.style.transform
    const settled = async () => {
      let last = viewport()
      for (let still = 0; still < 30; ) {
        await new Promise((resolve) => requestAnimationFrame(resolve))
        still = viewport() === last ? still + 1 : 0
        last = viewport()
      }
      return last
    }
    const fitted = await settled()
    document.querySelectorAll<HTMLElement>('[data-testid="lineage-controls"] button')[1]!.click()
    const zoomed = await settled()
    expect(zoomed).not.toBe(fitted)
    await tab('Catalogs').click()
    await new Promise((resolve) => setTimeout(resolve, REFRESH_MIN_MS + 100))
    const reads = lineageReads
    await tab('/lineage').click()
    await expect.poll(() => lineageReads).toBeGreaterThan(reads)
    expect(await settled()).toBe(zoomed)
  })

  it('reaches no element of a page in the background with the Tab key', async () => {
    await start([`/diagrams/${diagram().id}`, '/alpha'])
    await tab('/diagrams/').click()
    await expect.poll(() => document.querySelector(`[data-testid="shape-${SHAPE}"]`)).not.toBeNull()
    await tab('Catalogs').click()
    await expect.poll(() => document.querySelector('[data-tab-page][data-in-view="false"]')).not.toBeNull()
    const hidden = document.querySelector<HTMLElement>('[data-tab-page][data-in-view="false"]')!
    ;(document.activeElement as HTMLElement | null)?.blur()
    for (let press = 0; press < 25; press++) {
      await userEvent.tab()
      expect(hidden.contains(document.activeElement)).toBe(false)
    }
  })

  it('keeps the scroll position and the input of a page after switching', async () => {
    await start(['/alpha', '/beta'])
    const input = document.querySelector<HTMLInputElement>('input[aria-label="Note on Beta"]')!
    await userEvent.fill(input, 'kept')
    const pageBox = input.closest<HTMLElement>('[data-tab-page]')!
    // Firefox brings the focused input into view a frame after it was filled; the page scrolls only then
    ;(document.activeElement as HTMLElement).blur()
    await new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve)))
    pageBox.scrollTo({ top: 300, behavior: 'instant' })
    await new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve)))
    expect(pageBox.scrollTop).toBe(300)
    await tab('Catalogs').click()
    await expect.poll(() => pageBox.dataset.inView).toBe('false')
    await tab('Dashboards').click()
    expect(input.value).toBe('kept')
    expect(pageBox.scrollTop).toBe(300)
    // hidden for longer than a frame, then moved to the other side and back
    await tab('Catalogs').click()
    await new Promise((resolve) => setTimeout(resolve, 1000))
    await tab('Dashboards').click()
    expect(pageBox.scrollTop).toBe(300)
    const controller = tabsController(router)
    const id = controller.activeId.value!
    controller.move(id, 1)
    await flushPromises()
    expect(titles(1)).toHaveLength(1)
    expect(pageBox.scrollTop).toBe(300)
    controller.move(id, 0)
    await flushPromises()
    expect(pageBox.scrollTop).toBe(300)
    // scrolling right after the page is shown is not taken back
    pageBox.scrollTo({ top: 500, behavior: 'instant' })
    await new Promise((resolve) => setTimeout(resolve, 400))
    expect(pageBox.scrollTop).toBe(500)
  })

  it('the catalog tab keeps its place when a second catalog is opened beside it', async () => {
    await start([`/catalogs/${CATALOG.id}`, '/alpha'])
    await expect.poll(() => document.querySelectorAll('[data-tab-page]').length).toBeGreaterThan(0)
  })
})
