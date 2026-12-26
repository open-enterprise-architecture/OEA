import type { Meta, StoryObj } from '@storybook/vue3-vite'
import { defineComponent, h, onBeforeUnmount, onMounted, provide, ref } from 'vue'
import { createMemoryHistory, createRouter, routeLocationKey, routerKey, type Router } from 'vue-router'
import { expect, fireEvent, userEvent, waitFor, within } from 'storybook/test'
import MainWindow from '../app/MainWindow.vue'
import { tabRoute } from '../app/tabs/tabRouter'
import { tabsController } from '../app/tabs/tabController'
import CatalogPage from '../features/catalog/pages/CatalogPage.vue'
import DiagramPage from '../features/diagram/pages/DiagramPage.vue'
import type { Me } from '../shared/api/session'
import { closeOverlay, reloadLayout, setCollapsed, setLogCollapsed, STORAGE_KEY } from '../shared/layout/panelLayout'
import { clearBrowser, clearTree, sidebarTab } from '../shared/state/navigation'
import { clearSelection, select, selectionState } from '../shared/state/selection'
import { session } from '../shared/state/session'
import { APPLICATIONS, CATALOG, catalogApi } from '../test/catalogs'
import { editingSession } from '../test/collaboration'
import { diagram, diagramApi, ME_DIAGRAM_WRITER, shape, METATYPE_COMPONENT } from '../test/diagrams'
import { entityViewApi, SAP, sapDetails, SOLUTION_ID, solutionDetails } from '../test/entityDetails'
import { emitLive } from '../shared/live/live'
import { dropDraft } from '../shared/editing/panelInputs'
import { PROPERTY_COST, PROPERTY_OWNER, PROPERTY_STATUS, MAPPINGS, panelBackend, type PanelBackend, type PanelBackendOptions } from '../test/entityPanel'
import { change, messageLogApi, problem, problems } from '../test/messageLog'
import type { DataProblem, RecentChange } from '../features/messagelog/api/messageLog'
import { LANDSCAPE_ID, ME_TREE_MANAGER, ME_TREE_READER, navigationApi, ROOT_ID, TREE_WITH_ENTITIES } from '../test/navigation'
import { restoreWindowWidth, setWindowWidth } from '../test/window'
import { useUnsavedInputs } from '../shared/workspace/unsaved'
import { presetKept } from '../test/solutionOfflineStory'
import { mergeStatus } from '../features/solution/offline/runner'
import { documentTransfer, resetDocumentTransfer } from '../features/documentation/offline/runner'

// SCR-010 Main window (UC-25, UC-06, UC-13, US-170; design D1 to D7 of us-170-main-window): the menu bar on top, the explorer on the
// left, the page in the work area and the properties panel on the right, each scrolling on its own. A click on an entity shows its
// current state in the properties panel; a double click opens its history in the work area. The panels collapse to a strip and are
// resized by mouse and keyboard; below 1,024 px they lie over the work area. The first story is the screen image
// (docs/screens/SCREENS.md).

/** The fake of the application: details of the selected entity, else the tree, the browser and the catalogs. */
function application(me: unknown, log?: { problems?: DataProblem[]; changes?: RecentChange[] }): typeof fetch {
  const details = entityViewApi({ details: { 9101: sapDetails({ id: 9101, name: 'SAP ERP' }) }, me })
  const navigation = navigationApi({ tree: TREE_WITH_ENTITIES, fallback: catalogApi(APPLICATIONS, { me }) })
  // the message log (US-172): the data problems and the recent changes
  const rest = messageLogApi({ problems: log?.problems ?? [], changes: log?.changes ?? [], fallback: navigation }).fetchFn
  return ((input: RequestInfo | URL, init?: RequestInit) => {
    const path = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost').pathname
    return /^\/api\/v1\/entities\/\d+\/details$/.test(path) ? details(input, init) : rest(input, init)
  }) as typeof fetch
}

interface Options {
  me?: unknown
  selected?: boolean
  collapsed?: ('explorer' | 'properties')[]
  width?: number
  /** the message log is open, with these data problems and changes (US-172) */
  log?: { problems?: DataProblem[]; changes?: RecentChange[] }
}

function window_(options: Options = {}): Story {
  const me = options.me ?? ME_TREE_MANAGER
  return {
    render: () => ({
      components: { MainWindow, CatalogPage },
      setup: () => {
        restoreWindowWidth()
        localStorage.removeItem(STORAGE_KEY)
        reloadLayout()
        for (const panel of options.collapsed ?? []) setCollapsed(panel, true)
        if (options.width) setWindowWidth(options.width)
        closeOverlay()
        clearSelection()
        session.me = me as Me
        session.loaded = true
        clearTree()
        clearBrowser()
        sidebarTab.value = 'tree'
        sessionStorage.setItem('oea.navigation.expanded', JSON.stringify([ROOT_ID, LANDSCAPE_ID]))
        if (options.selected !== false) select({ kind: 'entity', entityId: 9101, name: 'SAP ERP' })
        if (options.log) setLogCollapsed(false)
        return { fetchFn: application(me, options.log), id: CATALOG.id }
      },
      template: `
        <MainWindow :fetch-fn="fetchFn"><CatalogPage :id="id" :fetch-fn="fetchFn" /></MainWindow>
        <p class="sr-only" data-testid="route-probe">{{ $route.fullPath }}</p>`,
    }),
  }
}

const meta: Meta<typeof MainWindow> = {
  title: 'Screens/SCR-010 Main window',
  component: MainWindow,
  parameters: { layout: 'fullscreen' },
}

export default meta
type Story = StoryObj<typeof meta>

const panel = (canvas: ReturnType<typeof within>, name: 'explorer' | 'properties') => canvas.getByTestId(`panel-${name}`)

/** The screen image: menu bar, explorer, the catalog in the work area and the current state of "SAP ERP" in the properties panel. */
export const PanelsOpen: Story = {
  ...window_(),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByRole('navigation', { name: 'Explorer' })).toBeVisible()
    await expect(canvas.getByRole('complementary', { name: 'Properties' })).toBeVisible()
    await expect(await canvas.findByRole('heading', { name: 'Application Inventory' })).toBeVisible()
    await expect(await canvas.findByText('Current state')).toBeVisible()
    await waitFor(() => expect(canvas.getByTestId('properties-metatype')).toHaveTextContent('Application Component'))
    // nothing makes the window scroll sideways: the areas scroll on their own
    await expect(document.documentElement.scrollWidth).toBeLessThanOrEqual(document.documentElement.clientWidth)
    await expect(panel(canvas, 'explorer').getBoundingClientRect().width).toBe(288)
    await expect(panel(canvas, 'properties').getBoundingClientRect().width).toBe(320)
    // the edges take no width of their own, so the work area gets all that the panels leave (its minimum of 480 px counts on it)
    await expect(canvas.getByTestId('work-area').getBoundingClientRect().width).toBe(canvas.getByTestId('main-window-body').getBoundingClientRect().width - 288 - 320)
  },
}

export const NothingSelected: Story = {
  ...window_({ selected: false }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('properties-nothing')).toHaveTextContent('Nothing selected')
  },
}

/** One click selects an entity and shows its state; the work area stays. A double click opens its history in the work area. */
export const ClickAndDoubleClick: Story = {
  ...window_({ selected: false }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const route = canvas.getByTestId('route-probe')
    const before = route.textContent
    const entry = await canvas.findByRole('button', { name: 'SAP ERP' })
    await userEvent.click(entry)
    await waitFor(() => expect(canvas.getByTestId('properties-name')).toHaveTextContent('SAP ERP'))
    await expect(route.textContent).toBe(before)
    await expect(entry).toHaveAttribute('aria-current', 'true')
    await userEvent.dblClick(entry)
    await waitFor(() => expect(route.textContent).toContain('/entities/9101/history'))
  },
}

/** The menus are grouped; the groups of a person show only what the person may use. */
export const MenuOpen: Story = {
  ...window_(),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByTestId('menu-repository'))
    const body = within(canvasElement.ownerDocument.body)
    // the menu fades in
    await waitFor(async () => expect(await body.findByRole('menuitem', { name: 'Catalogs' })).toBeVisible())
    await expect(body.getByRole('menuitem', { name: 'Diagrams' })).toBeVisible()
    await userEvent.keyboard('{Escape}')
    // the page is no longer hidden from assistive technology when the check runs
    await waitFor(() => expect(body.queryByRole('menu')).toBeNull())
  },
}

export const ReaderMenus: Story = {
  ...window_({ me: ME_TREE_READER }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await canvas.findByTestId('menu-repository')
    await expect(canvas.queryByTestId('menu-administration')).toBeNull()
    await expect(canvas.getByTestId('header-profile')).toBeVisible()
    await expect(canvas.getByTestId('header-logout')).toBeVisible()
  },
}

export const ExplorerCollapsed: Story = {
  ...window_({ collapsed: ['explorer'] }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const strip = await canvas.findByTestId('panel-explorer')
    await waitFor(() => expect(strip.getBoundingClientRect().width).toBe(40))
    await userEvent.click(canvas.getByRole('button', { name: 'Expand Explorer' }))
    await waitFor(() => expect(strip.getBoundingClientRect().width).toBe(288))
  },
}

export const BothCollapsed: Story = {
  ...window_({ collapsed: ['explorer', 'properties'] }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await waitFor(() => expect(panel(canvas, 'explorer').getBoundingClientRect().width).toBe(40))
    await expect(panel(canvas, 'properties').getBoundingClientRect().width).toBe(40)
    await expect(document.documentElement.scrollWidth).toBeLessThanOrEqual(document.documentElement.clientWidth)
  },
}

/** The resizer is a separator with a value; the arrow keys change the width by 16 px and Home and End go to the limits. */
export const ResizeByKeyboard: Story = {
  ...window_(),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const separator = await canvas.findByRole('separator', { name: 'Resize the explorer' })
    await expect(separator).toHaveAttribute('aria-valuenow', '288')
    separator.focus()
    await userEvent.keyboard('{ArrowRight}')
    await waitFor(() => expect(panel(canvas, 'explorer').getBoundingClientRect().width).toBe(304))
    await userEvent.keyboard('{End}')
    // the largest width leaves the work area its 480 px, so it depends on the window
    await waitFor(() => expect(separator.getAttribute('aria-valuenow')).toBe(separator.getAttribute('aria-valuemax')))
    await expect(Number(separator.getAttribute('aria-valuemax'))).toBeLessThanOrEqual(480)
    await userEvent.keyboard('{Home}')
    await waitFor(() => expect(separator).toHaveAttribute('aria-valuenow', '200'))
    await fireEvent.dblClick(separator)
    await waitFor(() => expect(separator).toHaveAttribute('aria-valuenow', '288'))
  },
}

/** Below 1,024 px the panels lie over the work area, closed at first; the header buttons open them, Escape closes them. */
export const NarrowWindow: Story = {
  ...window_({ width: 900 }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await canvas.findByTestId('header-navigation')
    await expect(panel(canvas, 'explorer')).not.toBeVisible()
    await userEvent.click(canvas.getByTestId('header-navigation'))
    await expect(await canvas.findByRole('navigation', { name: 'Explorer' })).toBeVisible()
    await expect(canvas.getByTestId('panel-backdrop')).toBeVisible()
    await userEvent.keyboard('{Escape}')
    await waitFor(() => expect(panel(canvas, 'explorer')).not.toBeVisible())
    await expect(canvas.getByTestId('header-navigation')).toHaveFocus()
    await userEvent.click(canvas.getByTestId('header-properties'))
    await expect(await canvas.findByRole('complementary', { name: 'Properties' })).toBeVisible()
    await userEvent.click(canvas.getByTestId('panel-backdrop'))
    await waitFor(() => expect(panel(canvas, 'properties')).not.toBeVisible())
  },
}

/** The canvas of a diagram fills the work area with at least 32 rem, and its details panel shows in the properties panel. */
export const DiagramInFrame: Story = {
  render: () => ({
    components: { MainWindow, DiagramPage },
    setup: () => {
      restoreWindowWidth()
      localStorage.removeItem(STORAGE_KEY)
      reloadLayout()
      closeOverlay()
      clearSelection()
      session.me = ME_DIAGRAM_WRITER as unknown as Me
      session.loaded = true
      clearTree()
      const shapes = [shape({ id: 'd1000000-0000-4000-8000-000000000001', entity: { id: 12, name: 'SAP ERP', metatypeId: METATYPE_COMPONENT, childCount: 0, parentEntityId: null, imported: false }, x: 60, y: 60 })]
      return { fetchFn: diagramApi({ me: ME_DIAGRAM_WRITER, shapes }), id: diagram().id, startSession: () => editingSession() }
    },
    template: '<MainWindow :fetch-fn="fetchFn"><DiagramPage :id="id" :fetch-fn="fetchFn" :start-session="startSession" /></MainWindow>',
  }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const surface = await canvas.findByTestId('canvas-surface')
    // at least 32 rem (512 px) and the work area scrolls instead of squeezing the canvas
    await expect(surface.getBoundingClientRect().height).toBeGreaterThanOrEqual(512)
    const work = canvas.getByTestId('work-area')
    await expect(work.scrollWidth).toBeLessThanOrEqual(work.clientWidth)
    await userEvent.click(await canvas.findByText('SAP ERP'))
    const host = await canvas.findByTestId('properties-host')
    await waitFor(() => expect(within(host).getByTestId('entity-details')).toBeVisible())
    await expect(within(host).getByTestId('entity-details').getBoundingClientRect().right).toBeLessThanOrEqual(host.getBoundingClientRect().right)
    await expect(within(surface.closest('[data-testid="diagram-canvas"]') as HTMLElement).queryByTestId('entity-details')).toBeNull()
  },
}

// ---- the tabs of the work area (US-173, design D1 to D6 of us-173-work-area-tabs) ----

/** A page of some height with a field, to show what a tab keeps: scroll position and input. */
const TallPage = defineComponent({
  props: { title: { type: String, default: 'List' } },
  setup: (props) => {
    // a note that is not saved: closing the tab asks (design D6)
    const note = ref('')
    useUnsavedInputs({ dirty: () => note.value !== '', names: () => [`Note on ${props.title}`] })
    return () =>
    h('div', { class: 'flex flex-col gap-2 p-4', 'data-testid': `tall-${props.title}` }, [
      h('h1', { class: 'text-xl font-semibold' }, props.title),
      h('input', { 'aria-label': `Note on ${props.title}`, class: 'border border-default rounded px-2 py-1', 'data-testid': `note-${props.title}`, value: note.value, onInput: (event: Event) => (note.value = (event.target as HTMLInputElement).value) }),
      ...Array.from({ length: 80 }, (_, row) => h('p', { 'data-testid': `row-${props.title}-${row}` }, `${props.title} row ${row}`)),
    ])
  },
})

interface TabbedOptions {
  /** the addresses opened one after the other; the last one is active */
  paths: string[]
  width?: number
  /** the panels collapsed to a strip, so that the work area is wide enough for two sides */
  collapsed?: ('explorer' | 'properties')[]
  /** the shapes of every diagram; default one shape */
  shapes?: ReturnType<typeof shape>[]
  /** the answer of the editing session to a change (a move), so that "Undo" has something to undo */
  answer?: Parameters<typeof editingSession>[0]
  /** a hook after the pages are open */
  after?: (router: Router) => Promise<void> | void
}

/** The main window with real routes for the pages, so that every address opens in a tab of its own. */
function tabbed(options: TabbedOptions): Story {
  return {
    render: () => ({
      components: { MainWindow },
      setup: () => {
        restoreWindowWidth()
        localStorage.removeItem(STORAGE_KEY)
        sessionStorage.removeItem('oea.tabs.v1')
        reloadLayout()
        closeOverlay()
        clearSelection()
        for (const panel of options.collapsed ?? []) setCollapsed(panel, true)
        if (options.width) setWindowWidth(options.width)
        session.me = ME_DIAGRAM_WRITER as unknown as Me
        session.loaded = true
        clearTree()
        clearBrowser()
        const fetchFn = application(ME_DIAGRAM_WRITER)
        const api = diagramApi({ me: ME_DIAGRAM_WRITER, shapes: options.shapes ?? [shape({ id: 'd1000000-0000-4000-8000-000000000001', entity: { id: 12, name: 'SAP ERP', metatypeId: METATYPE_COMPONENT, childCount: 0, parentEntityId: null, imported: false }, x: 60, y: 60 })] })
        const router = createRouter({
          history: createMemoryHistory(),
          routes: [
            { path: '/', component: TallPage, props: { title: 'Start' }, meta: { title: 'tabs.route.start' } },
            { path: '/catalogs', component: TallPage, props: { title: 'Catalogs' }, meta: { title: 'catalogs.title' } },
            { path: '/dashboards', component: TallPage, props: { title: 'Dashboards' }, meta: { title: 'dashboards.title' } },
            { path: '/catalogs/:id', component: CatalogPage, props: (route) => ({ id: route.params.id, fetchFn }), meta: { title: 'tabs.route.catalog' } },
            { path: '/diagrams/:id', component: DiagramPage, props: (route) => ({ id: route.params.id, fetchFn: api, startSession: () => editingSession(options.answer) }), meta: { title: 'tabs.route.diagram' } },
            { path: '/entities/:id/history', component: TallPage, props: { title: 'History' }, meta: { title: 'tabs.route.entityHistory' } },
          ],
        })
        // the story has its own router, so that its pages are real routes (the preview router matches every path with nothing)
        provide(routerKey, router)
        provide(routeLocationKey, tabRoute(router.currentRoute as never))
        onMounted(async () => {
          for (const path of options.paths) await router.push(path)
          // the controller opens the tabs when the work area is shown
          await waitFor(() => { if (tabsController(router).state.value.tabs.length < options.paths.length) throw new Error('tabs not open yet') })
          await options.after?.(router)
        })
        onBeforeUnmount(() => tabsController(router).dispose())
        return { fetchFn }
      },
      template: '<MainWindow :fetch-fn="fetchFn" />',
    }),
  }
}

const tabsOf = (canvas: ReturnType<typeof within>) => canvas.getAllByRole('tab').filter((entry: HTMLElement) => entry.closest('[data-tab-bar]'))

/** The screen image of the tabs: the catalog and a diagram open in tabs, the history of "SAP ERP" active. */
export const TabsOpen: Story = {
  ...tabbed({ paths: ['/catalogs/' + CATALOG.id, '/diagrams/' + diagram().id, '/entities/9101/history'] }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await waitFor(() => expect(tabsOf(canvas)).toHaveLength(3))
    await expect(canvas.getByRole('tablist', { name: 'Open pages' })).toBeVisible()
    await expect(tabsOf(canvas).filter((entry: HTMLElement) => entry.getAttribute('aria-selected') === 'true')[0]).toHaveAccessibleName(/History/)
    await expect(canvasElement.querySelectorAll('main')).toHaveLength(1)
  },
}

/** A tab keeps its scroll position and its input; the page in the background is out of reach of keyboard and assistive technology. */
export const KeepsWhatWasLeft: Story = {
  ...tabbed({ paths: ['/catalogs', '/dashboards'] }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await waitFor(() => expect(tabsOf(canvas)).toHaveLength(2))
    const note = await canvas.findByTestId('note-Dashboards')
    await userEvent.type(note, 'kept')
    const page = note.closest('[data-tab-page]') as HTMLElement
    page.scrollTop = 300
    await waitFor(() => expect(page.scrollTop).toBe(300))
    await userEvent.click(canvas.getByRole('tab', { name: /Catalogs/ }))
    await waitFor(() => expect(page.getAttribute('data-in-view')).toBe('false'))
    // hidden and inert: no tab stop, not visible
    await expect(page).toHaveAttribute('inert')
    await expect(note).not.toBeVisible()
    await userEvent.tab()
    await expect(page.contains(document.activeElement)).toBe(false)
    await userEvent.click(canvas.getByRole('tab', { name: /Dashboards/ }))
    await waitFor(() => expect(note).toBeVisible())
    await expect(note).toHaveValue('kept')
    await expect(page.scrollTop).toBe(300)
  },
}

/** Two tabs side by side: the diagram keeps its canvas size while the other side changes its width, and the border takes 360 px at least. */
export const TwoSides: Story = {
  ...tabbed({
    // both panels are strips: the work area gets more than the 720 px that two sides need
    collapsed: ['explorer', 'properties'],
    paths: ['/dashboards', '/diagrams/' + diagram().id],
    after: (router) => {
      const controller = tabsController(router)
      controller.move(controller.state.value.tabs[1]!.id, 1)
    },
  }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await waitFor(() => expect(canvasElement.querySelectorAll('[data-tab-bar]')).toHaveLength(2))
    const surface = await canvas.findByTestId('canvas-surface')
    const node = await canvas.findByTestId('shape-d1000000-0000-4000-8000-000000000001')
    const border = canvas.getByRole('separator', { name: 'Border between the two sides' })
    border.focus()
    await userEvent.keyboard('{Home}')
    await waitFor(() => expect(border).toHaveAttribute('aria-valuenow', '360'))
    const before = { width: node.getBoundingClientRect().width, height: node.getBoundingClientRect().height }
    await userEvent.keyboard('{End}')
    await waitFor(() => expect(border.getAttribute('aria-valuenow')).toBe(border.getAttribute('aria-valuemax')))
    // the side of the diagram keeps its 360 px at the widest the border goes (the canvas has its own panels inside)
    await expect(surface.closest('[data-tab-page]')!.getBoundingClientRect().width).toBeGreaterThanOrEqual(360)
    // the diagram's shapes keep their size while the sides change
    await expect(node.getBoundingClientRect().width).toBe(before.width)
    await expect(node.getBoundingClientRect().height).toBeCloseTo(before.height, 0)
  },
}

/** Two canvases side by side: each keeps its own selection, only the active side undoes, the properties panel follows a click in either (US-173, design D7). */
export const TwoCanvases: Story = {
  ...tabbed({
    paths: ['/diagrams/a1000000-0000-4000-8000-000000000001', '/diagrams/a1000000-0000-4000-8000-000000000002'],
    width: 1800,
    shapes: [
      shape({ id: 'd1000000-0000-4000-8000-000000000001', entity: { id: 12, name: 'SAP ERP', metatypeId: METATYPE_COMPONENT, childCount: 0, parentEntityId: null, imported: false }, x: 60, y: 60 }),
      shape({ id: 'd1000000-0000-4000-8000-000000000002', entity: { id: 13, name: 'Salesforce', metatypeId: METATYPE_COMPONENT, childCount: 0, parentEntityId: null, imported: false }, x: 260, y: 60 }),
    ],
    answer: (ops) => ((ops[0] as unknown as { undoOf?: number }).undoOf === undefined ? { ok: true, serverSeq: 3, lastServerSeq: 3, diagramVersion: 3, old: ops.map(() => ({ x: 60 })), created: {} } : undefined),
    after: (router) => {
      const controller = tabsController(router)
      controller.move(controller.state.value.tabs[1]!.id, 1)
    },
  }),
  play: async ({ canvasElement }) => {
    await waitFor(() => expect(canvasElement.querySelectorAll('[data-tab-bar]')).toHaveLength(2))
    await waitFor(() => expect(canvasElement.querySelectorAll('[data-tab-page] [data-testid="canvas-surface"]')).toHaveLength(2))
    const pages = () => [...canvasElement.querySelectorAll<HTMLElement>('[data-tab-page]')].filter((page) => page.querySelector('[data-testid="canvas-surface"]'))
    const [left, right] = [() => within(pages()[0]!), () => within(pages()[1]!)]
    const ownerOf = () => (selectionState.current?.kind === 'canvas' ? selectionState.current.owner : '')
    const undo = (side: ReturnType<typeof left>) => side.getByRole('button', { name: 'Undo' })
    // a click in the left canvas selects "SAP ERP" there and the properties panel follows
    await userEvent.click(await left().findByText('SAP ERP'))
    await waitFor(() => expect(selectionState.current).toMatchObject({ kind: 'canvas', fallback: { kind: 'entity', entityId: 12 } }))
    const leftOwner = ownerOf()
    // a click in the right canvas selects "Billing" there; the panel follows it, the left canvas keeps its own selection
    await userEvent.click(await right().findByText('Salesforce'))
    await waitFor(() => expect(selectionState.current).toMatchObject({ kind: 'canvas', fallback: { kind: 'entity', entityId: 13 } }))
    await expect(ownerOf()).not.toBe(leftOwner)
    await expect(pages()[0]!.querySelector('.vue-flow__node.selected')).not.toBeNull()
    await expect(pages()[0]!.querySelector('.vue-flow__node.selected')!.textContent).toContain('SAP ERP')
    await expect(pages()[1]!.querySelector('.vue-flow__node.selected')!.textContent).toContain('Salesforce')
    // a move in the active (right) canvas can be undone there only
    await userEvent.keyboard('{ArrowRight}')
    await waitFor(() => expect(undo(right())).toBeEnabled())
    await expect(undo(left())).toBeDisabled()
    // the key of the other side does nothing: the left canvas has no change to undo, the right one is not active after a click on the left
    await userEvent.click(await left().findByText('SAP ERP'))
    await userEvent.keyboard('{Control>}z{/Control}')
    await expect(undo(right())).toBeEnabled()
    // the active side undoes
    await userEvent.click(await right().findByText('Salesforce'))
    await userEvent.keyboard('{Control>}z{/Control}')
    await waitFor(() => expect(undo(right())).toBeDisabled())
  },
}

/** A work area below 720 px shows the tabs of both sides as tabs of one. */
export const NarrowWorkArea: Story = {
  ...tabbed({
    paths: ['/dashboards', '/catalogs'],
    width: 1100,
    after: (router) => {
      const controller = tabsController(router)
      controller.move(controller.state.value.tabs[1]!.id, 1)
    },
  }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await waitFor(() => expect(tabsOf(canvas)).toHaveLength(2))
    await expect(canvasElement.querySelectorAll('[data-tab-bar]')).toHaveLength(1)
  },
}

/** Closing a tab with an unsaved input asks first, with the name of what is not saved; "Stay" keeps tab and input, "Discard" closes. */
export const UnsavedQuestion: Story = {
  ...tabbed({ paths: ['/dashboards', '/catalogs'] }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await waitFor(() => expect(tabsOf(canvas)).toHaveLength(2))
    await userEvent.click(canvas.getByRole('tab', { name: /Dashboards/ }))
    await userEvent.type(await canvas.findByTestId('note-Dashboards'), 'draft')
    await expect(canvas.getByRole('img', { name: 'unsaved inputs' })).toBeVisible()
    canvas.getByRole('tab', { name: /Dashboards/ }).focus()
    await userEvent.keyboard('{Delete}')
    const body = within(canvasElement.ownerDocument.body)
    await waitFor(async () => expect(await body.findByText(/Note on Dashboards/)).toBeVisible())
    await userEvent.click(body.getByTestId('unsaved-stay'))
    await waitFor(() => expect(body.queryByTestId('unsaved-inputs')).toBeNull())
    await expect(tabsOf(canvas)).toHaveLength(2)
    canvas.getByRole('tab', { name: /Dashboards/ }).focus()
    await userEvent.keyboard('{Delete}')
    await userEvent.click(await body.findByTestId('unsaved-discard'))
    await waitFor(() => expect(tabsOf(canvas)).toHaveLength(1))
  },
}

/** The menu of a tab (right click): close, close others and move to the side. */
export const TabMenu: Story = {
  ...tabbed({ paths: ['/dashboards', '/catalogs'], collapsed: ['explorer', 'properties'] }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await waitFor(() => expect(tabsOf(canvas)).toHaveLength(2))
    await userEvent.pointer({ keys: '[MouseRight]', target: tabsOf(canvas)[1] })
    const body = within(canvasElement.ownerDocument.body)
    await waitFor(async () => expect(await body.findByRole('menuitem', { name: 'Close others' })).toBeVisible())
    await expect(body.getByRole('menuitem', { name: 'Close' })).toBeVisible()
    await expect(body.getByRole('menuitem', { name: 'Move to the side' })).toBeVisible()
    await userEvent.keyboard('{Escape}')
    await waitFor(() => expect(body.queryByRole('menu')).toBeNull())
  },
}

// ---- US-174: change an entity in the properties panel (design D4 to D7 of us-174-edit-in-properties-panel) ----

/** The fake of the application with the stateful backend of the panel: details, the metatype with its properties and `patchEntity`. */
function editingApplication(me: unknown, options: PanelBackendOptions = {}): { fetchFn: typeof fetch; backend: PanelBackend } {
  const backend = panelBackend(options)
  const rest = navigationApi({ tree: TREE_WITH_ENTITIES, fallback: catalogApi(APPLICATIONS, { me }) })
  const fetchFn = ((input: RequestInfo | URL, init?: RequestInit) => {
    const path = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost').pathname
    return /^\/api\/v1\/entities\/\d+(\/details)?$/.test(path) || /^\/api\/v1\/metamodel\/metatypes\/[^/]+$/.test(path) ? backend.fetchFn(input, init) : rest(input, init)
  }) as typeof fetch
  return { fetchFn, backend }
}

let editing: PanelBackend | undefined

function editingWindow(options: PanelBackendOptions & { me?: unknown } = {}): Story {
  const me = options.me ?? ME_TREE_MANAGER
  return {
    render: () => ({
      components: { MainWindow, CatalogPage },
      setup: () => {
        restoreWindowWidth()
        localStorage.removeItem(STORAGE_KEY)
        reloadLayout()
        closeOverlay()
        clearSelection()
        dropDraft()
        session.me = me as Me
        session.loaded = true
        clearTree()
        clearBrowser()
        sidebarTab.value = 'tree'
        const { fetchFn, backend } = editingApplication(me, options)
        editing = backend
        select({ kind: 'entity', entityId: SAP, name: 'SAP ERP' })
        return { fetchFn, id: CATALOG.id }
      },
      template: '<MainWindow :fetch-fn="fetchFn"><CatalogPage :id="id" :fetch-fn="fetchFn" /></MainWindow>',
    }),
  }
}

/** A person who may change the entity: inputs for name, description and the properties of the role; the cost center stays "Restricted". */
export const EntityEditable: Story = {
  ...editingWindow(),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await waitFor(() => expect(canvas.getByTestId('properties-name-input')).toBeVisible())
    await expect(canvas.getByTestId('properties-restricted-Cost center')).toHaveTextContent('Restricted')
    await expect(canvas.queryByTestId('properties-buttons')).toBeNull()
    await userEvent.type(canvas.getByTestId('properties-name-input'), ' 2')
    await expect(canvas.getByTestId('properties-save')).toBeEnabled()
    await expect(canvas.getByTestId('properties-discard')).toBeVisible()
  },
}

/** Saving a value the server refuses shows the message at its field and keeps the input. */
export const EntityInvalidValue: Story = {
  ...editingWindow(),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const owner = await waitFor(() => {
      const field = canvasElement.querySelector(`[data-field="${PROPERTY_OWNER}"] input`)
      if (!field) throw new Error('not yet')
      return field as HTMLInputElement
    })
    await userEvent.clear(owner)
    await userEvent.click(canvas.getByTestId('properties-save'))
    await waitFor(() => expect(canvas.getByTestId('properties-field-Owner')).toHaveTextContent('Owner is required'))
    await expect(owner).toHaveFocus()
    await expect(owner.value).toBe('')
  },
}

/** A person who may not change the entity sees the values as text and a reason; no input, no button. */
export const EntityReadOnly: Story = {
  ...editingWindow({ me: ME_TREE_READER, writable: [], nameWritable: false }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await waitFor(() => expect(canvas.getByTestId('properties-metatype')).toBeVisible())
    await expect(canvas.queryByTestId('properties-name-input')).toBeNull()
    await expect(canvas.queryByTestId('properties-save')).toBeNull()
  },
}

/** Another person saves a field the person is typing in: the own value stays and a notice offers "Take over" and "Keep mine". */
export const EntityChangedByAnother: Story = {
  ...editingWindow(),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const owner = await waitFor(() => {
      const field = canvasElement.querySelector(`[data-field="${PROPERTY_OWNER}"] input`)
      if (!field) throw new Error('not yet')
      return field as HTMLInputElement
    })
    await userEvent.clear(owner)
    await userEvent.type(owner, 'Treasury')
    editing!.otherSaves({ values: { [PROPERTY_OWNER]: 'Legal' } })
    emitLive({ type: 'changes', entities: [{ id: SAP, metatypeId: 'x' }], catalogs: [], dashboards: [], solutions: [], all: false })
    await waitFor(() => expect(canvas.getByTestId(`edit-notice-${PROPERTY_OWNER}`)).toBeVisible(), { timeout: 4000 })
    await expect(owner.value).toBe('Treasury')
    await expect(canvas.getByTestId(`edit-takeover-${PROPERTY_OWNER}`)).toBeVisible()
    await expect(canvas.getByTestId(`edit-keep-${PROPERTY_OWNER}`)).toBeVisible()
  },
}

/** A click on another object while inputs are unsaved asks first: save, discard or stay. */
export const PanelQuestion: Story = {
  ...editingWindow(),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const input = await canvas.findByTestId('properties-name-input')
    await userEvent.type(input, ' changed')
    select({ kind: 'entity', entityId: 102, name: 'Other' })
    const body = within(canvasElement.ownerDocument.body)
    await waitFor(async () => expect(await body.findByTestId('panel-question')).toBeVisible())
    await userEvent.click(body.getByTestId('panel-question-stay'))
    await waitFor(() => expect(body.queryByTestId('panel-question')).toBeNull())
    await expect((canvas.getByTestId('properties-name-input') as HTMLInputElement).value).toContain('changed')
  },
}

/** An entity shown in a solution: the same form, "Save in solution", and the change goes to the delta of the solution. */
export const EntityInSolution: Story = {
  render: () => ({
    components: { MainWindow, CatalogPage },
    setup: () => {
      restoreWindowWidth()
      closeOverlay()
      clearSelection()
      dropDraft()
      session.me = ME_TREE_MANAGER as Me
      session.loaded = true
      clearTree()
      clearBrowser()
      sidebarTab.value = 'tree'
      const fields = MAPPINGS.map((mapping) => ({ propertyDefId: mapping.propertyDefinition.id, readable: mapping.propertyDefinition.id !== PROPERTY_COST, writable: mapping.propertyDefinition.id === PROPERTY_OWNER || mapping.propertyDefinition.id === PROPERTY_STATUS }))
      const details = entityViewApi({ me: ME_TREE_MANAGER, solutionDetails: { e9101: solutionDetails({ id: 9101, name: 'SAP ERP', nameWritable: true, fields, lifecycle: 'unchanged' as never }) } })
      const rest = navigationApi({ tree: TREE_WITH_ENTITIES, fallback: catalogApi(APPLICATIONS, { me: ME_TREE_MANAGER }) })
      const fetchFn = ((input: RequestInfo | URL, init?: RequestInit) => {
        const path = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost').pathname
        return /entity-details$/.test(path) || /\/metamodel\/metatypes\//.test(path) ? details(input, init) : rest(input, init)
      }) as typeof fetch
      select({ kind: 'entity', entityId: 9101, name: 'SAP ERP', solution: { id: SOLUTION_ID, name: 'CRM Replacement' } })
      return { fetchFn, id: CATALOG.id }
    },
    template: '<MainWindow :fetch-fn="fetchFn"><CatalogPage :id="id" :fetch-fn="fetchFn" /></MainWindow>',
  }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await waitFor(() => expect(canvas.getByTestId('properties-heading')).toBeVisible())
    await waitFor(() => expect(canvas.getByTestId('properties-name-input')).toBeVisible())
    await userEvent.type(canvas.getByTestId('properties-name-input'), ' 2')
    await expect(canvas.getByTestId('properties-save')).toHaveTextContent('Save in solution')
  },
}

/** A catalog selected in the explorer: name and description are inputs for a person who manages catalogs; the version is taken from the read. */
export const CatalogInPanel: Story = {
  ...window_({ selected: false }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await canvas.findByRole('heading', { name: 'Application Inventory' })
    select({ kind: 'catalog', id: CATALOG.id, name: CATALOG.name })
    const name = await canvas.findByTestId('properties-name-input')
    await expect((name as HTMLInputElement).value).toBe(CATALOG.name)
    await userEvent.type(name, ' 2')
    await expect(canvas.getByTestId('properties-save')).toBeEnabled()
    await expect(canvas.getByTestId('properties-description-input')).toBeVisible()
  },
}

// ---- the message log (US-172, design D5 to D7 of us-172-message-log) ----

const LOG_PROBLEMS = [
  problem(0, { entityName: 'SAP ERP', metatypeName: 'Application Component' }),
  problem(1, { entityName: 'Salesforce', metatypeName: 'Application Component', field: 'a1000000-0000-4000-8000-0000000000c2', label: 'Cost center' }),
  problem(2, { entityName: 'Order Entry', metatypeName: 'Business Process' }),
  problem(3, { entityName: 'CRM Replacement', kind: 'invalid-value', label: 'Status', solution: { id: '5d000000-0000-4000-8000-000000000002', name: 'CRM Replacement' }, issueId: '9d000000-0000-4000-8000-000000000001' }),
  ...problems(40).slice(4),
]
const LOG_CHANGES = [
  change(4, { entityName: 'Old Interface', kind: 'deleted', version: null, deleted: true, cascadedCount: 7, changes: [], changedAt: '2026-12-25T08:00:00Z' }),
  change(1, { entityName: 'SAP ERP', changedAt: '2026-12-24T14:30:00Z' }),
  change(2, { entityName: 'Salesforce', changes: [{ field: 'a1000000-0000-4000-8000-0000000000c2', label: 'Cost center', isSystemField: false, restricted: true }], changedAt: '2026-12-24T09:15:00Z' }),
  change(0, { entityName: 'Order Entry', changedAt: '2026-12-23T09:00:00Z' }),
  change(3, { entityName: 'Billing', kind: 'restored-version', restoredFromVersion: 1, version: 4, changedAt: '2026-12-22T13:40:00Z' }),
  change(5, { entityName: 'Reporting', kind: 'undeleted', version: null, cascadedCount: 0, changes: [], changedAt: '2026-12-22T08:10:00Z' }),
]

/** The log under the work area at its default height of 200 px: the data problems of the repository, with number, filters and "Load more". */
export const LogOpen: Story = {
  ...window_({ log: { problems: LOG_PROBLEMS, changes: LOG_CHANGES } }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await canvas.findByTestId('log-row-0')
    await expect(canvas.getByTestId('panel-log').getBoundingClientRect().height).toBe(200)
    await expect(canvas.getByTestId('log-count')).toHaveTextContent('40 problems')
    await expect(canvas.getByTestId('resizer-log')).toHaveAttribute('aria-orientation', 'horizontal')
    await expect(canvas.getByTestId('log-row-0')).toHaveTextContent('Mandatory value missing')
    await expect(canvas.getByTestId('log-row-3')).toHaveTextContent('CRM Replacement')
  },
}

/** A filter by severity; a number that follows, and an empty answer that says so. */
export const LogFiltered: Story = {
  ...window_({ log: { problems: LOG_PROBLEMS, changes: LOG_CHANGES } }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await canvas.findByTestId('log-row-0')
    await userEvent.click(canvas.getByTestId('log-filter-severity'))
    await userEvent.click(await within(document.body).findByRole('option', { name: 'Warning' }))
    await waitFor(() => expect(canvas.getByTestId('log-count')).toHaveTextContent('20 problems'))
    await expect(canvas.getAllByTestId(/^log-row-/).every((row) => row.getAttribute('data-severity') === 'warning')).toBe(true)
    // "Only this view" needs a page with an object of its own: the catalog list is none
    await expect(canvas.getByTestId('log-filter-view')).toBeDisabled()
  },
}

export const LogEmpty: Story = {
  ...window_({ log: { problems: [], changes: [] } }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('log-empty')).toHaveTextContent('There are no data problems.')
  },
}

/** The tab "Recent changes": a creation, a restricted field and a restore, newest first. */
export const LogRecentChanges: Story = {
  ...window_({ log: { problems: LOG_PROBLEMS, changes: LOG_CHANGES } }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await canvas.findByTestId('log-row-0')
    await userEvent.click(canvas.getByTestId('log-tab-recent'))
    await canvas.findByTestId('recent-row-0')
    await expect(canvas.getByTestId('recent-row-0')).toHaveTextContent('Deleted, with 7 dependent objects')
    await expect(canvas.getByTestId('recent-row-0')).toHaveTextContent('Old Interface (deleted)')
    await expect(canvas.getByTestId('recent-row-2')).toHaveTextContent('Cost center (restricted)')
    await expect(canvas.getByTestId('recent-row-3')).toHaveTextContent('Created')
    await expect(canvas.getByTestId('recent-row-4')).toHaveTextContent('Restored from version 1')
    await expect(canvas.getByTestId('recent-row-5')).toHaveTextContent('Restored after deletion')
  },
}

/** A double click on a recent change, also on a deletion, opens the history of the entity in the work area. */
export const LogRecentChangeOpensHistory: Story = {
  ...window_({ log: { problems: LOG_PROBLEMS, changes: LOG_CHANGES } }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByTestId('log-tab-recent'))
    await userEvent.dblClick(await canvas.findByTestId('recent-row-0'))
    await waitFor(() => expect(canvas.getByTestId('route-probe').textContent).toContain('/entities/204/history'))
  },
}

/** Below 1,024 px the log lies over the work area at the bottom; a button in the menu bar opens it, Escape closes it. */
export const LogNarrow: Story = {
  ...window_({ width: 900, log: { problems: LOG_PROBLEMS, changes: LOG_CHANGES } }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await canvas.findByTestId('header-log')
    await expect(canvas.getByTestId('panel-log')).not.toBeVisible()
    await userEvent.click(canvas.getByTestId('header-log'))
    await expect(await canvas.findByTestId('log-row-0')).toBeVisible()
    await userEvent.keyboard('{Escape}')
    await waitFor(() => expect(canvas.getByTestId('panel-log')).not.toBeVisible())
    await expect(canvas.getByTestId('header-log')).toHaveFocus()
  },
}

/** The upper edge of the log changes its height by keyboard: arrow up enlarges, arrow down reduces, Home and End set the limits. */
export const LogResizeByKeyboard: Story = {
  ...window_({ log: { problems: LOG_PROBLEMS, changes: LOG_CHANGES } }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const edge = await canvas.findByTestId('resizer-log')
    edge.focus()
    await userEvent.keyboard('{ArrowUp}')
    await expect(edge).toHaveAttribute('aria-valuenow', '216')
    await userEvent.keyboard('{ArrowDown}{ArrowDown}')
    await expect(edge).toHaveAttribute('aria-valuenow', '184')
    await userEvent.keyboard('{Home}')
    await expect(edge).toHaveAttribute('aria-valuenow', '120')
    await userEvent.keyboard('{End}')
    await expect(Number(edge.getAttribute('aria-valuenow'))).toBeGreaterThan(120)
    await userEvent.dblClick(edge)
    await expect(edge).toHaveAttribute('aria-valuenow', '200')
  },
}

/** A double click on a problem selects the entity, opens its history in the work area and puts the cursor into the field of the problem (D8, in a real browser). */
export const LogDoubleClickPutsTheCursorInTheField: Story = {
  render: () => ({
    components: { MainWindow, CatalogPage },
    setup: () => {
      restoreWindowWidth()
      localStorage.removeItem(STORAGE_KEY)
      reloadLayout()
      closeOverlay()
      clearSelection()
      dropDraft()
      session.me = ME_TREE_MANAGER as Me
      session.loaded = true
      clearTree()
      clearBrowser()
      sidebarTab.value = 'tree'
      setLogCollapsed(false)
      const { fetchFn: application_ } = editingApplication(ME_TREE_MANAGER)
      const found = [problem(0, { entityId: SAP, entityName: 'SAP ERP', field: PROPERTY_OWNER, label: 'Owner' })]
      const fetchFn = messageLogApi({ problems: found, changes: [], fallback: application_ }).fetchFn
      return { fetchFn, id: CATALOG.id }
    },
    template: '<MainWindow :fetch-fn="fetchFn"><CatalogPage :id="id" :fetch-fn="fetchFn" /></MainWindow><p class="sr-only" data-testid="route-probe">{{ $route.fullPath }}</p>',
  }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.dblClick(await canvas.findByTestId('log-row-0'))
    await waitFor(() => expect(canvas.getByTestId('route-probe').textContent).toContain(`/entities/${SAP}/history`))
    await waitFor(() => expect(canvas.getByTestId('properties-name')).toHaveTextContent('SAP ERP'))
    const input = await waitFor(() => {
      const field = canvasElement.querySelector<HTMLInputElement>(`[data-field="${PROPERTY_OWNER}"] input, input[data-field="${PROPERTY_OWNER}"]`)
      if (!field) throw new Error('no input yet')
      return field
    })
    await waitFor(() => expect(document.activeElement).toBe(input))
  },
}

/**
 * Changes kept in solutions while the connection is lost (US-169): the status under the menu bar says in words how many changes are kept,
 * with a link to the solution; the fake server cannot be reached, so they stay kept.
 */
export const SolutionChangesKept: Story = {
  render: () => ({
    components: { MainWindow, CatalogPage },
    setup: () => {
      restoreWindowWidth()
      localStorage.removeItem(STORAGE_KEY)
      reloadLayout()
      closeOverlay()
      clearSelection()
      session.me = ME_TREE_MANAGER as Me
      session.loaded = true
      clearTree()
      clearBrowser()
      sidebarTab.value = 'tree'
      presetKept('5d000000-0000-4000-8000-000000000002', 'ERP Extension Logistics', [
        { id: 'a', action: 'retire', entityId: 101, name: 'CRM-Legacy', own: {} },
        { id: 'b', action: 'modify', entityId: 102, name: 'ERP-Core', own: { name: 'ERP Core' } },
        { id: 'c', action: 'propose', name: 'Warehouse Cloud', own: { name: 'Warehouse Cloud' } },
      ])
      mergeStatus.sessionEnded = false
      const rest = application(ME_TREE_MANAGER)
      // the server cannot be reached for everything that concerns solutions
      const fetchFn = ((input: RequestInfo | URL, init?: RequestInit) => {
        const path = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost').pathname
        if (path.startsWith('/api/v1/solutions') || path.endsWith('/me/offline-key')) return Promise.reject(new TypeError('network'))
        return rest(input, init)
      }) as typeof fetch
      return { fetchFn, id: CATALOG.id }
    },
    template: '<MainWindow :fetch-fn="fetchFn"><CatalogPage :id="id" :fetch-fn="fetchFn" /></MainWindow>',
  }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('solution-offline-text')).toHaveTextContent('Offline – 3 changes kept on this device')
    await expect(canvas.getByRole('link', { name: /ERP Extension Logistics/ })).toHaveAttribute('href', '/solutions/5d000000-0000-4000-8000-000000000002')
  },
}

/**
 * Chapters written offline (US-179): the status under the menu bar, one line each in the same live region as the status of the
 * solutions: chapters waiting, merged chapters, the texts not applied with the link to their list. A reader has no runner, so the
 * numbers stay as the story sets them.
 */
export const ChaptersKept: Story = {
  render: () => ({
    components: { MainWindow, CatalogPage },
    setup: () => {
      restoreWindowWidth()
      localStorage.removeItem(STORAGE_KEY)
      reloadLayout()
      closeOverlay()
      clearSelection()
      session.me = ME_TREE_READER as Me
      session.loaded = true
      clearTree()
      clearBrowser()
      sidebarTab.value = 'tree'
      resetDocumentTransfer()
      documentTransfer.waiting = 2
      documentTransfer.transferred = 1
      documentTransfer.notApplied = 3
      const fetchFn = application(ME_TREE_READER)
      return { fetchFn, id: CATALOG.id }
    },
    template: '<MainWindow :fetch-fn="fetchFn"><CatalogPage :id="id" :fetch-fn="fetchFn" /></MainWindow>',
  }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('document-offline-waiting')).toHaveTextContent('Offline – 2 chapters kept on this device')
    await expect(canvas.getByTestId('document-offline-transferred')).toHaveTextContent('1 chapter merged')
    await expect(canvas.getByTestId('document-offline-not-applied')).toHaveTextContent('3 texts not applied')
    await expect(canvas.getByTestId('document-offline-link')).toHaveAttribute('href', '/documentation/kept-texts')
  },
}
