import type { Meta, StoryObj } from '@storybook/vue3-vite'
import { expect, userEvent, waitFor, within } from 'storybook/test'
import type { Me } from '../shared/api/session'
import AppHeader from '../app/AppHeader.vue'
import AuthorizationRolesPage from '../features/access/pages/AuthorizationRolesPage.vue'
import { session } from '../shared/state/session'
import { ME_SECURITY_ADMIN, visibilityApi } from '../test/visibility'
import { expectMenuEntry } from '../test/menuEntry'

// SCR-039 Authorization roles (UC-23 A5, US-151; design D5 of us-128-override-role-list): the
// built-in and custom roles with their permissions and markers, and the dialogs "New role", "Edit" and "Delete" (US-183)
// (docs/screens/SCREENS.md). The first story is the screen image.

function screen(fetchFn: typeof fetch): Story {
  return {
    render: () => ({
      components: { AppHeader, AuthorizationRolesPage },
      setup: () => {
        session.me = ME_SECURITY_ADMIN as Me
        session.loaded = true
        return { fetchFn }
      },
      template: `
        <AppHeader :fetch-fn="fetchFn" />
        <AuthorizationRolesPage :fetch-fn="fetchFn" />`,
    }),
  }
}

const meta: Meta<typeof AuthorizationRolesPage> = {
  title: 'Screens/SCR-039 Authorization Roles',
  component: AuthorizationRolesPage,
}

export default meta
type Story = StoryObj<typeof meta>

export const List: Story = {
  ...screen(visibilityApi({ customRoles: true, overrideRoles: ['migration-support'] }).fetch),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('Migration support')).toBeInTheDocument()
    await expect(canvas.getAllByText('Built-in')).toHaveLength(3)
    await expect(canvas.getByText('Override role')).toBeInTheDocument()
    await expectMenuEntry(canvasElement, 'administration', 'Authorization roles')
  },
}

export const NewRole: Story = {
  ...screen(visibilityApi().fetch),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'New role' }))
    const body = within(canvasElement.ownerDocument.body)
    await userEvent.type(await body.findByRole('textbox', { name: /ID/ }), 'iso')
    await userEvent.type(body.getByRole('textbox', { name: /Name/ }), 'Information Security Officer')
    await userEvent.click(body.getByRole('button', { name: 'Create role' }))
    await expect(await canvas.findByText('Information Security Officer')).toBeInTheDocument()
  },
}

export const Rejected: Story = {
  ...screen(visibilityApi().fetch),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'New role' }))
    const body = within(canvasElement.ownerDocument.body)
    await userEvent.type(await body.findByRole('textbox', { name: /ID/ }), 'combined')
    await userEvent.type(body.getByRole('textbox', { name: /Name/ }), 'Combined')
    await userEvent.click(body.getByTestId('role-permission-metamodel:write'))
    await userEvent.click(body.getByTestId('role-permission-visibility:configure'))
    await userEvent.click(body.getByRole('button', { name: 'Create role' }))
    await expect(await body.findByText(/combines metamodel administration/)).toBeInTheDocument()
  },
}

/** Four-eyes approval is on: an administrative permission of a new role waits for a second administrator (us-150-four-eyes-approval). */
export const PendingPermission: Story = {
  ...screen(visibilityApi({ customRoles: true, pendingRole: true }).fetch),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('Data steward')).toBeInTheDocument()
    await expect(canvas.getByText('visibility:configure – Waiting for approval')).toBeInTheDocument()
    await expect(canvas.getByText('Privileged')).toBeInTheDocument()
  },
}

/** The 202 of "New role": the role exists, its administrative permissions wait for approval. */
export const NewRoleWaitsForApproval: Story = {
  ...screen(visibilityApi({ approval: true }).fetch),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'New role' }))
    const body = within(canvasElement.ownerDocument.body)
    await userEvent.type(await body.findByRole('textbox', { name: /^ID/ }), 'data-steward')
    await userEvent.type(body.getByRole('textbox', { name: /^Name/ }), 'Data steward')
    await userEvent.click(body.getByTestId('role-permission-visibility:configure'))
    await userEvent.click(body.getByRole('button', { name: 'Create role' }))
    await expect(await canvas.findByTestId('role-pending-notice')).toHaveTextContent('wait for the approval of a second administrator')
    await expect(await canvas.findByText('visibility:configure – Waiting for approval')).toBeInTheDocument()
  },
}

/** "Edit" of a custom role (US-183). */
export const EditRole: Story = {
  ...screen(visibilityApi({ customRoles: true }).fetch),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'Edit' }))
    const body = within(canvasElement.ownerDocument.body)
    const name = await body.findByRole('textbox', { name: /^Name/ })
    await userEvent.clear(name)
    await userEvent.type(name, 'Migration team')
    await userEvent.click(body.getByRole('button', { name: 'Save' }))
    await expect(await canvas.findByText('Migration team')).toBeInTheDocument()
  },
}

/** "Delete" of a custom role nothing uses (US-183). */
export const DeleteRole: Story = {
  ...screen(visibilityApi({ customRoles: true }).fetch),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'Delete' }))
    const body = within(await within(canvasElement.ownerDocument.body).findByTestId('role-delete-dialog'))
    await userEvent.click(body.getByRole('button', { name: 'Delete' }))
    await waitFor(() => expect(canvas.queryByText('Migration support')).not.toBeInTheDocument())
  },
}

/** A role that is still in use: the dialog names what uses it (US-183 AC3). */
export const RoleInUse: Story = {
  ...screen(
    visibilityApi({
      customRoles: true,
      rejectRole: {
        status: 409,
        type: 'role-in-use',
        usage: { persons: 2, serviceAccounts: 0, idpGroupMappings: 1, properties: 0, overrideList: true, secondFactorExemption: false },
      },
    }).fetch,
  ),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'Delete' }))
    const body = within(await within(canvasElement.ownerDocument.body).findByTestId('role-delete-dialog'))
    await userEvent.click(body.getByRole('button', { name: 'Delete' }))
    await expect(await body.findByText('2 persons')).toBeInTheDocument()
    await expect(body.getByText('1 group mapping')).toBeInTheDocument()
  },
}
