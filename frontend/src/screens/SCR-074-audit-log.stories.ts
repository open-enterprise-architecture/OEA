import type { Meta, StoryObj } from '@storybook/vue3-vite'
import { expect, userEvent, waitFor, within } from 'storybook/test'
import AppHeader from '../app/AppHeader.vue'
import MainWindow from '../app/MainWindow.vue'
import AuditLogPage from '../features/audit/pages/AuditLogPage.vue'
import type { Me } from '../shared/api/session'
import { clearSelection } from '../shared/state/selection'
import { clearBrowser, clearTree, sidebarTab } from '../shared/state/navigation'
import { session } from '../shared/state/session'
import { ME_ARCHITECT, ME_AUDITOR, ME_AUDITOR_READER, ME_PORTAL_AUDITOR, auditLogApi } from '../test/auditLog'
import { expectMenuEntry } from '../test/menuEntry'
import { withPortalFrame } from '../test/portalFrame'

// SCR-074 Audit log (US-182, REQ-228; design D6 of us-182-read-audit-log): the audit events latest first with the filters above the list and the
// details of an event beside it – the changed properties with old and new value, "Restricted", "No longer readable" and "Not recorded", and the
// technical details with the IP address (docs/screens/SCREENS.md). The first story is the screen image.
const meta: Meta<typeof AuditLogPage> = {
  title: 'Screens/SCR-074 Audit Log',
  component: AuditLogPage,
}

export default meta
type Story = StoryObj<typeof meta>

function screen(fetchFn: typeof fetch, me: unknown = ME_AUDITOR_READER): Pick<Story, 'render'> {
  return {
    render: () => ({
      components: { AppHeader, AuditLogPage },
      setup: () => {
        session.me = me as Me
        session.loaded = true
        return { fetchFn }
      },
      template: `
        <AppHeader :fetch-fn="fetchFn" />
        <AuditLogPage :fetch-fn="fetchFn" />`,
    }),
  }
}

export const List: Story = {
  ...screen(auditLogApi().fetch),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('Access denied')).toBeInTheDocument()
    await expect(canvas.getByText('Audit checkpoint')).toBeInTheDocument()
    await expect(canvas.getByRole('button', { name: 'Load more' })).toBeInTheDocument()
    await expectMenuEntry(canvasElement, 'administration', 'Audit log')
  },
}

export const Details: Story = {
  ...screen(auditLogApi().fetch),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click((await canvas.findAllByTestId('audit-row'))[3]!)
    const changes = await canvas.findByTestId('audit-changes')
    await expect(within(changes).getByText('Restricted')).toBeInTheDocument()
    await expect(within(changes).getByText('No longer readable')).toBeInTheDocument()
    await expect(within(changes).getByText('Not recorded')).toBeInTheDocument()
    await expect(within(changes).getByText('SAP')).toBeInTheDocument()
  },
}

export const TechnicalDetails: Story = {
  ...screen(auditLogApi().fetch),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click((await canvas.findAllByTestId('audit-row'))[0]!)
    await userEvent.click(await canvas.findByText('Technical details'))
    await expect(await canvas.findByText('203.0.113.9')).toBeVisible()
  },
}

export const FilterWithoutResult: Story = {
  ...screen(auditLogApi().fetch),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await canvas.findAllByTestId('audit-row')
    const from = canvas.getByTestId('audit-from').querySelector('input') ?? canvas.getByTestId('audit-from')
    await userEvent.type(from, '2020-01-01')
    await userEvent.type(canvas.getByTestId('audit-to').querySelector('input') ?? canvas.getByTestId('audit-to'), '2020-01-02')
    await waitFor(() => expect(canvas.getByTestId('audit-empty')).toHaveTextContent('No events match the filters.'))
    await expect(canvas.getByTestId('audit-empty-reset')).toBeEnabled()
  },
}

export const NoAccess: Story = {
  ...screen(auditLogApi({ me: ME_ARCHITECT }).fetch, ME_ARCHITECT),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('no-audit-access')).toHaveTextContent('no access')
    // the architect has no entry of the menu "Administration", so the group is not offered at all
    await expect(canvas.queryByTestId('menu-administration')).not.toBeInTheDocument()
  },
}

/** A reader of the portal who holds `audit:read`: the page shows in the portal frame with its explorer on the left. */
export const InPortalFrame: Story = {
  render: () => ({
    components: { MainWindow, AuditLogPage },
    setup: () => {
      session.me = ME_PORTAL_AUDITOR as Me
      session.loaded = true
      clearSelection()
      clearTree()
      clearBrowser()
      sidebarTab.value = 'browser'
      const pageFetch = auditLogApi({ me: ME_PORTAL_AUDITOR }).fetch
      return { fetchFn: withPortalFrame(pageFetch, { lists: true }), pageFetch }
    },
    template: `
      <MainWindow :fetch-fn="fetchFn">
        <AuditLogPage :fetch-fn="pageFetch" />
      </MainWindow>`,
  }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('Access denied')).toBeInTheDocument()
    await expect(canvas.getByTestId('app-sidebar')).toBeInTheDocument()
    await expectMenuEntry(canvasElement, 'administration', 'Audit log')
  },
}

/** A person whose only role is the Auditor: no frame, the menu offers the audit log. */
export const AuditorOnly: Story = {
  ...screen(auditLogApi({ me: ME_AUDITOR }).fetch, ME_AUDITOR),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('Access denied')).toBeInTheDocument()
    await expectMenuEntry(canvasElement, 'administration', 'Audit log')
  },
}
