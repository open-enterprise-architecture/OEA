import type { Meta, StoryObj } from '@storybook/vue3-vite'
import { expect, fireEvent, userEvent, within } from 'storybook/test'
import type { Me } from '../shared/api/session'
import MainWindow from '../app/MainWindow.vue'
import PortalDiagramPage from '../features/portal/pages/PortalDiagramPage.vue'
import { clearBrowser, clearTree, sidebarTab } from '../shared/state/navigation'
import { clearSelection, select } from '../shared/state/selection'
import { session } from '../shared/state/session'
import { ME_PORTAL_READER } from '../test/portal'
import { portalDiagramApi, PROCESS_ID, PROCESS_SUMMARY, PROCESS_VIEW, STORE_EDGE, TASK_SHAPE, withNotes, type PortalDiagramApiOptions } from '../test/portalDiagram'
import { withPortalFrame } from '../test/portalFrame'

// SCR-052 Diagram viewer, read-only (UC-05, UC-08, UC-10; US-187): a diagram in the portal with pan, zoom and "Fit", the avatar of the
// responsible person, the released notes, the n-connections of a connection and the selection in the properties panel
// (docs/screens/SCREENS.md). The first story is the screen image.

/** The diagram in the frame of the portal for Petra, a portal reader; it is selected in the explorer. */
function screen(options: PortalDiagramApiOptions = {}): Story {
  return {
    render: () => ({
      components: { MainWindow, PortalDiagramPage },
      setup: () => {
        session.me = ME_PORTAL_READER as Me
        session.loaded = true
        clearSelection()
        clearTree()
        clearBrowser()
        sidebarTab.value = 'browser'
        select({ kind: 'diagram', id: PROCESS_ID, name: 'Order Process' })
        const pageFetch = portalDiagramApi(options)
        return { fetchFn: withPortalFrame(pageFetch, { entity: true }, { diagrams: [PROCESS_SUMMARY] }), pageFetch, id: PROCESS_ID }
      },
      template: `
        <MainWindow :fetch-fn="fetchFn"><PortalDiagramPage :id="id" :fetch-fn="pageFetch" /></MainWindow>`,
    }),
  }
}

const meta: Meta<typeof PortalDiagramPage> = {
  title: 'Screens/SCR-052 Portal Diagram',
  component: PortalDiagramPage,
  parameters: { layout: 'fullscreen' },
}

export default meta
type Story = StoryObj<typeof meta>

/** The process with the responsible person and a released note; a click on the task shows it on the right. */
export const Overview: Story = {
  ...screen({ view: () => withNotes(PROCESS_VIEW) }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByRole('heading', { name: 'Order Process', level: 1 })).toBeInTheDocument()
    await expect(await canvas.findByTestId('assignment-avatar')).toHaveAttribute('title', 'Anna Keller')
    await expect(canvas.getByText('March')).toBeInTheDocument()
    await expect(canvas.queryByTestId('stencil-list')).toBeNull()
    await userEvent.click(canvas.getByTestId(`shape-${TASK_SHAPE}`))
    await expect(await canvas.findByTestId('portal-properties-entity')).toBeInTheDocument()
    await expect(canvas.getByTestId('portal-properties-name')).toHaveTextContent('Check order')
  },
}

/** A double click on the circle of a connection lists its n-connections, without "Add" and "×". */
export const NConnections: Story = {
  ...screen(),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.dblClick(await canvas.findByTestId(`edge-indicator-${STORE_EDGE}`))
    await expect(await canvas.findByRole('button', { name: 'Customer' })).toBeInTheDocument()
    await expect(canvas.queryByTestId('n-add')).toBeNull()
    await expect(canvas.queryByTestId('n-remove')).toBeNull()
  },
}

/** A click on the data output shows its ends and its transformation type on the right (REQ-081 AC8). */
export const Transformation: Story = {
  ...screen(),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await fireEvent.click(await canvas.findByTestId(`edge-hit-${STORE_EDGE}`))
    const panel = within(await canvas.findByTestId('portal-properties-entity'))
    await expect(panel.getByText('Transformation type')).toBeInTheDocument()
    await expect(panel.getByText('create')).toBeInTheDocument()
    await expect(panel.getByText('Orders')).toBeInTheDocument()
  },
}

export const NotFound: Story = {
  ...screen({ view: () => undefined }),
  play: async ({ canvasElement }) => {
    await expect(await within(canvasElement).findByText('Diagram not found')).toBeInTheDocument()
  },
}
