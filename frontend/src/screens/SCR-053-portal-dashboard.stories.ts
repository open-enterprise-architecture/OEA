import type { Meta, StoryObj } from '@storybook/vue3-vite'
import { expect, userEvent, waitFor, within } from 'storybook/test'
import type { Me } from '../shared/api/session'
import MainWindow from '../app/MainWindow.vue'
import PortalDashboardPage from '../features/portal/pages/PortalDashboardPage.vue'
import { clearSelection, select } from '../shared/state/selection'
import { clearBrowser, clearTree, sidebarTab } from '../shared/state/navigation'
import { session } from '../shared/state/session'
import { FRAME_TREE, withPortalFrame } from '../test/portalFrame'
import { PERSONAL_DASHBOARD } from '../test/dashboards'
import { ME_PORTAL_READER, PORTAL_FAILING, PORTAL_OVERVIEW, portalDashboardApi } from '../test/portal'

// SCR-053 Dashboard view, read-only (UC-07, US-061, US-060 AC5): a dashboard in the portal with its
// widgets in the saved grid positions, without edit mode, drag handles or resizing, and with
// "Refresh" (docs/screens/SCREENS.md). The first story is the screen image.

/** The dashboard `id` of `dashboards` in the frame of the portal for Petra, a portal reader: the dashboard is selected in the explorer. */
function screen(id: string, dashboards: Parameters<typeof portalDashboardApi>[0] = {}, tab: 'browser' | 'tree' = 'browser', frame: Parameters<typeof withPortalFrame>[2] = {}): Story {
  return {
    render: () => ({
      components: { MainWindow, PortalDashboardPage },
      setup: () => {
        session.me = ME_PORTAL_READER as Me
        session.loaded = true
        clearSelection()
        clearTree()
        clearBrowser()
        sidebarTab.value = tab
        const pageFetch = portalDashboardApi(dashboards)
        select({ kind: 'dashboard', id, name: 'Dashboard' })
        return { fetchFn: withPortalFrame(pageFetch, { lists: true }, frame), pageFetch, id }
      },
      template: `
        <MainWindow :fetch-fn="fetchFn"><PortalDashboardPage :id="id" :fetch-fn="pageFetch" /></MainWindow>`,
    }),
  }
}

const meta: Meta<typeof PortalDashboardPage> = {
  title: 'Screens/SCR-053 Portal Dashboard',
  component: PortalDashboardPage,
  parameters: { layout: 'fullscreen' },
}

export default meta
type Story = StoryObj<typeof meta>

/** A KPI, a table, a bar chart and a pie chart in their saved positions; no edit action. */
export const Overview: Story = {
  ...screen(PORTAL_OVERVIEW.id, { dashboards: [PORTAL_OVERVIEW] }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByRole('heading', { name: 'IT Investment Planning' })).toBeInTheDocument()
    await expect(await canvas.findByRole('heading', { name: 'Application Overview' })).toBeInTheDocument()
    await expect(canvas.getByRole('button', { name: 'Refresh' })).toBeInTheDocument()
    await expect(canvas.queryByRole('button', { name: 'Edit' })).toBeNull()
    await expect(canvas.queryByRole('button', { name: 'Add widget' })).toBeNull()
    await expect(canvas.queryByRole('button', { name: /Move widget/ })).toBeNull()
    await expect(canvas.queryByRole('button', { name: /Resize widget/ })).toBeNull()
  },
}

/** "Refresh" reads the data again and updates the time of the data. */
export const Refresh: Story = {
  ...screen(PORTAL_OVERVIEW.id, { dashboards: [PORTAL_OVERVIEW] }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const before = (await canvas.findByTestId('portal-dashboard-generated')).textContent
    await userEvent.click(await canvas.findByRole('button', { name: 'Refresh' }))
    await expect(await canvas.findByText((text) => text.startsWith('Data as of') && text !== before)).toBeInTheDocument()
  },
}

/** A widget that fails shows its message; the others show their data. */
export const FailingWidget: Story = {
  ...screen(PORTAL_FAILING.id, { dashboards: [PORTAL_FAILING] }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('The widget no longer fits the metamodel. Edit or remove it.')).toBeInTheDocument()
    await expect(canvas.getByText('Catalog not found')).toBeInTheDocument()
  },
}

/** The own personal dashboard carries the badge "Personal". */
export const Personal: Story = {
  ...screen(PERSONAL_DASHBOARD.id, { dashboards: [{ ...PERSONAL_DASHBOARD, canEdit: false }] }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByRole('heading', { name: 'My analysis' })).toBeInTheDocument()
    await expect(canvas.getByText('Personal')).toBeInTheDocument()
  },
}

/** An unknown dashboard, or another person's personal one: "Dashboard not found" with a link back. */
export const NotFound: Story = {
  ...screen('d0000000-0000-4000-8000-0000000000ff'),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('Dashboard not found')).toBeInTheDocument()
    await expect(canvas.getAllByRole('link', { name: 'Back to the portal' }).length).toBeGreaterThan(0)
  },
}

/** The navigation tree of the portal lists the dashboard (US-176); one click opens it, and the open dashboard is marked. */
export const InTheNavigationTree: Story = {
  ...screen(PORTAL_OVERVIEW.id, { dashboards: [PORTAL_OVERVIEW] }, 'tree', {
    root: { ...FRAME_TREE, items: [{ id: 'f2000000-0000-4000-8000-000000000009', type: 'dashboard', dashboardId: PORTAL_OVERVIEW.id, name: PORTAL_OVERVIEW.name }] },
  }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByRole('heading', { name: 'IT Investment Planning' })).toBeInTheDocument()
    const entry = await canvas.findByRole('link', { name: 'IT Investment Planning' })
    await expect(entry).toHaveAttribute('href', `/portal/dashboards/${PORTAL_OVERVIEW.id}`)
    await waitFor(() => expect(entry).toHaveAttribute('aria-current', 'true'))
  },
}
