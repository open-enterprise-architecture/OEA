import type { Meta, StoryObj } from '@storybook/vue3-vite'
import { expect, userEvent, waitFor, within } from 'storybook/test'
import type { Me } from '../shared/api/session'
import MainWindow from '../app/MainWindow.vue'
import PortalCatalogPage from '../features/portal/pages/PortalCatalogPage.vue'
import PortalPage from '../features/portal/pages/PortalPage.vue'
import { clearSelection } from '../shared/state/selection'
import { clearBrowser, clearTree, sidebarTab } from '../shared/state/navigation'
import { session } from '../shared/state/session'
import { ME_PORTAL_READER, INVENTORY_ID, portalApi, portalDashboardApi } from '../test/portal'
import { expectMenuEntry } from '../test/menuEntry'
import { PROCESS_SUMMARY } from '../test/portalDiagram'
import { withPortalFrame } from '../test/portalFrame'

// SCR-050 Portal home page (UC-06, UC-07; s9-portal-catalogs, us-061-portal-dashboards): the shared
// catalogs and the dashboards for a reader with only portal:read, and a shared catalog opened read-only (docs/screens/SCREENS.md). The first
// story is the screen image.

/** The frame with the portal page `page` for Petra, a portal reader: the explorer of the portal on the left, the properties on the right. */
function screen(page: 'home' | 'catalog', fetchFn: typeof fetch, id = INVENTORY_ID): Story {
  return {
    render: () => ({
      components: { MainWindow, PortalPage, PortalCatalogPage },
      setup: () => {
        session.me = ME_PORTAL_READER as Me
        session.loaded = true
        clearSelection()
        clearTree()
        clearBrowser()
        sidebarTab.value = 'browser'
        return { fetchFn: withPortalFrame(fetchFn, { lists: true }), pageFetch: fetchFn, id, page }
      },
      template: `
        <MainWindow :fetch-fn="fetchFn">
          <PortalPage v-if="page === 'home'" :fetch-fn="pageFetch" />
          <PortalCatalogPage v-else :id="id" :fetch-fn="pageFetch" />
        </MainWindow>`,
    }),
  }
}

const meta: Meta<typeof PortalPage> = {
  title: 'Screens/SCR-050 Portal Home',
  component: PortalPage,
  parameters: { layout: 'fullscreen' },
}

export default meta
type Story = StoryObj<typeof meta>

export const Overview: Story = {
  ...screen('home', portalDashboardApi({ diagrams: [PROCESS_SUMMARY] })),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByRole('link', { name: /Application Inventory/ })).toBeInTheDocument()
    await expect(canvas.getByRole('link', { name: /Order Process/ })).toBeInTheDocument()
    await expect(canvas.getByRole('heading', { name: 'Dashboards' })).toBeInTheDocument()
    await expect(canvas.getByRole('link', { name: /IT Investment Planning/ })).toBeInTheDocument()
    await expect(canvas.getByText('Personal')).toBeInTheDocument()
    await expect(canvas.getByRole('link', { name: /Compliance Overview/ })).toBeInTheDocument()
    await expect(canvas.queryByText('My Integration Candidates')).toBeNull()
    await expectMenuEntry(canvasElement, 'repository', 'Portal')
    await expectMenuEntry(canvasElement, 'repository', 'Catalogs', false)
  },
}

export const Empty: Story = {
  ...screen('home', portalDashboardApi({ catalogs: [] })),
  play: async ({ canvasElement }) => {
    await expect(await within(canvasElement).findByText('No shared catalogs yet')).toBeInTheDocument()
  },
}

export const NoDashboards: Story = {
  ...screen('home', portalDashboardApi({ dashboards: [] })),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('No dashboards yet.')).toBeInTheDocument()
    await expect(await canvas.findByRole('link', { name: /Application Inventory/ })).toBeInTheDocument()
  },
}

export const Catalog: Story = {
  ...screen('catalog', portalApi()),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByRole('heading', { name: 'Application Inventory' })).toBeInTheDocument()
    await expect(await canvas.findByText('CRM System')).toBeInTheDocument()
    await expect(canvas.queryByRole('button', { name: /Configure/ })).toBeNull()
  },
}

/** US-181: a reader of the portal exports the shared catalog as CSV. */
export const ExportAsCsv: Story = {
  ...screen('catalog', portalApi()),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const original = HTMLAnchorElement.prototype.click
    HTMLAnchorElement.prototype.click = () => undefined
    try {
      await userEvent.click(await canvas.findByTestId('catalog-export-button'))
      await expect(await canvas.findByTestId('catalog-export-message')).toHaveTextContent('The file application-inventory-2026-12-30.csv was downloaded.')
    } finally {
      HTMLAnchorElement.prototype.click = original
    }
  },
}

export const NotFound: Story = {
  ...screen('catalog', portalApi(), 'c0000000-0000-4000-8000-000000000003'),
  play: async ({ canvasElement }) => {
    await expect(await within(canvasElement).findByText('Catalog not found')).toBeInTheDocument()
  },
}

/** The explorer of the portal: the catalogs expand to their entities, a click selects one and the properties panel shows it; no action. */
export const ExplorerAndProperties: Story = {
  ...screen('home', portalDashboardApi()),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const explorer = within(await canvas.findByTestId('portal-browser'))
    await userEvent.click((await explorer.findAllByTestId('portal-toggle'))[0]!)
    await userEvent.click((await explorer.findAllByTestId('portal-catalog-toggle'))[0]!)
    await userEvent.click(await explorer.findByRole('button', { name: 'SAP ERP' }))
    await waitFor(() => expect(canvas.getByTestId('portal-properties-name')).toHaveTextContent('SAP ERP'))
    await expect(canvas.getByTestId('portal-properties-kind')).toHaveTextContent('Entity')
    await expect(await canvas.findByTestId('portal-properties-metatype')).toHaveTextContent('Application Component')
    await expect(canvas.queryByRole('button', { name: 'Edit' })).toBeNull()
    await expect(canvas.queryByTestId('panel-log')).toBeNull()
  },
}
