import type { Meta, StoryObj } from '@storybook/vue3-vite'
import { expect, fireEvent, userEvent, waitFor, within } from 'storybook/test'
import MainWindow from '../app/MainWindow.vue'
import CatalogPage from '../features/catalog/pages/CatalogPage.vue'
import DiagramPage from '../features/diagram/pages/DiagramPage.vue'
import type { Me } from '../shared/api/session'
import { closeOverlay, reloadLayout, setCollapsed, STORAGE_KEY } from '../shared/layout/panelLayout'
import { clearBrowser, clearTree, sidebarTab } from '../shared/state/navigation'
import { clearSelection, select } from '../shared/state/selection'
import { session } from '../shared/state/session'
import { APPLICATIONS, CATALOG, catalogApi } from '../test/catalogs'
import { editingSession } from '../test/collaboration'
import { diagram, diagramApi, ME_DIAGRAM_WRITER, shape, METATYPE_COMPONENT } from '../test/diagrams'
import { entityViewApi, sapDetails } from '../test/entityDetails'
import { LANDSCAPE_ID, ME_TREE_MANAGER, ME_TREE_READER, navigationApi, ROOT_ID, TREE_WITH_ENTITIES } from '../test/navigation'
import { restoreWindowWidth, setWindowWidth } from '../test/window'

// SCR-010 Main window (UC-25, UC-06, UC-13, US-170; design D1 to D7 of us-170-main-window): the menu bar on top, the explorer on the
// left, the page in the work area and the properties panel on the right, each scrolling on its own. A click on an entity shows its
// current state in the properties panel; a double click opens its history in the work area. The panels collapse to a strip and are
// resized by mouse and keyboard; below 1,024 px they lie over the work area. The first story is the screen image
// (docs/screens/SCREENS.md).

/** The fake of the application: details of the selected entity, else the tree, the browser and the catalogs. */
function application(me: unknown): typeof fetch {
  const details = entityViewApi({ details: { 9101: sapDetails({ id: 9101, name: 'SAP ERP' }) }, me })
  const rest = navigationApi({ tree: TREE_WITH_ENTITIES, fallback: catalogApi(APPLICATIONS, { me }) })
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
        return { fetchFn: application(me), id: CATALOG.id }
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
