import type { Meta, StoryObj } from '@storybook/vue3-vite'
import { expect, userEvent, within } from 'storybook/test'
import type { Me } from '../shared/api/session'
import AppHeader from '../app/AppHeader.vue'
import PortalEntityPage from '../features/portal/pages/PortalEntityPage.vue'
import { session } from '../shared/state/session'
import { BILLING, connection, CRM, DWH, flowDetails, SAP, SAP_TO_DWH, sapDetails, TYPE_COMPOSITION, TYPE_FLOW } from '../test/entityDetails'
import { ME_PORTAL_READER, portalEntityApi } from '../test/portal'

// SCR-051 Entity view, read-only (UC-06; change us-071-portal-entity-view): one entity in the portal with the header
// (name, type, version, last change) and the tabs "Overview" and "Connections"; no action changes data
// (docs/screens/SCREENS.md). The first story is the screen image.

const OUTGOING = `${SAP}|${TYPE_FLOW.id}|outgoing`
const INCOMING = `${SAP}|${TYPE_COMPOSITION.id}|incoming`

/** The page of the entity `id` for Petra, a portal reader. */
function screen(id: number, options: Parameters<typeof portalEntityApi>[0] = {}): Story {
  return {
    render: () => ({
      components: { AppHeader, PortalEntityPage },
      setup: () => {
        session.me = ME_PORTAL_READER as Me
        session.loaded = true
        return { fetchFn: portalEntityApi(options), id: String(id) }
      },
      template: `
        <AppHeader :fetch-fn="fetchFn" />
        <PortalEntityPage :id="id" :fetch-fn="fetchFn" />`,
    }),
  }
}

const meta: Meta<typeof PortalEntityPage> = {
  title: 'Screens/SCR-051 Portal Entity',
  component: PortalEntityPage,
}

export default meta
type Story = StoryObj<typeof meta>

const DATA = {
  details: { [SAP]: sapDetails({ connectionCounts: [{ metatype: TYPE_COMPOSITION, direction: 'incoming', count: 1 }, { metatype: TYPE_FLOW, direction: 'outgoing', count: 2 }] }), [SAP_TO_DWH]: flowDetails() },
  connections: {
    [OUTGOING]: [connection(301, BILLING, 'Billing'), connection(302, DWH, 'DWH')],
    [INCOMING]: [connection(303, CRM, 'CRM', { name: 'CRM ◇ SAP ERP', metatype: TYPE_COMPOSITION })],
  },
}

/** The header and the tab "Overview": description and the values the reader may read; a restricted value is not shown. */
export const Overview: Story = {
  ...screen(SAP, DATA),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByRole('heading', { name: 'SAP ERP' })).toBeInTheDocument()
    await expect(canvas.getByTestId('portal-entity-version')).toHaveTextContent('4')
    await expect(canvas.getByTestId('portal-entity-value-Owner')).toHaveTextContent('Finance')
    await expect(canvas.queryByText('Cost center')).toBeNull()
    await expect(canvas.queryByRole('button', { name: 'Edit' })).toBeNull()
    await expect(canvas.queryByRole('button', { name: 'Open in App' })).toBeNull()
  },
}

/** The tab "Connections": one group per connection type and direction; the other ends are links to their views. */
export const Connections: Story = {
  ...screen(SAP, DATA),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('tab', { name: 'Connections' }))
    await expect(await canvas.findByText('Data Flow – outgoing (2)')).toBeInTheDocument()
    await expect(await canvas.findByRole('link', { name: 'Billing' })).toHaveAttribute('href', `/portal/entities/${BILLING}`)
    await expect(canvas.getByRole('link', { name: 'CRM' })).toHaveAttribute('href', `/portal/entities/${CRM}`)
  },
}

/** A connection shows its source and target as links in the header. */
export const ConnectionEntity: Story = {
  ...screen(SAP_TO_DWH, DATA),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByRole('heading', { name: 'SAP ERP → DWH' })).toBeInTheDocument()
    await expect(canvas.getByRole('link', { name: 'SAP ERP' })).toHaveAttribute('href', `/portal/entities/${SAP}`)
    await expect(canvas.getByRole('link', { name: 'DWH' })).toHaveAttribute('href', `/portal/entities/${DWH}`)
  },
}

/** A deleted or unknown entity shows the notice with a link back to the portal. */
export const NotFound: Story = {
  ...screen(9999, DATA),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('This entity does not exist (anymore).')).toBeInTheDocument()
    await expect(canvas.getByRole('link', { name: 'Back to the portal' })).toHaveAttribute('href', '/portal')
  },
}
