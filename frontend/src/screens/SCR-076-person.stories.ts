import type { Meta, StoryObj } from '@storybook/vue3-vite'
import { expect, userEvent, waitFor, within } from 'storybook/test'
import type { Me } from '../shared/api/session'
import AppHeader from '../app/AppHeader.vue'
import PersonPage from '../features/access/pages/PersonPage.vue'
import { session } from '../shared/state/session'
import { GENERATED, ME_DATA_PROTECTION, personsApi } from '../test/persons'

// SCR-076 Person (UC-23 A2, US-191; design D3 to D7 of us-191-administer-persons): account and status, identities, password and
// second factors, and the element that stands for the person (docs/screens/SCREENS.md). The first story is the screen image.

function screen(id: string, options: Parameters<typeof personsApi>[0] = {}): Story {
  return {
    args: { id },
    render: () => ({
      components: { AppHeader, PersonPage },
      setup: () => {
        session.me = (options.me ?? ME_DATA_PROTECTION) as Me
        session.loaded = true
        return { id, fetchFn: personsApi(options).fetch }
      },
      template: `
        <AppHeader :fetch-fn="fetchFn" />
        <PersonPage :id="id" :fetch-fn="fetchFn" />`,
    }),
  }
}

const meta: Meta<typeof PersonPage> = {
  title: 'Screens/SCR-076 Person',
  component: PersonPage,
}

export default meta
type Story = StoryObj<typeof meta>

export const Person: Story = {
  ...screen('1', { access: { element: { entityId: 71, name: 'Erika Example', deleted: false } } }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByRole('heading', { name: 'Erika Example' })).toBeInTheDocument()
    await expect(canvas.getByRole('region', { name: 'Identities' })).toHaveTextContent('Corporate IdP')
    await expect(canvas.getByRole('button', { name: 'Reset password' })).toBeInTheDocument()
  },
}

export const Offboard: Story = {
  ...screen('1'),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'Offboard' }))
    const body = within(canvasElement.ownerDocument.body)
    await expect(await body.findByTestId('person-change-ends')).toHaveTextContent('2 open sessions end')
    await expect(body.getByText(/cannot be undone/)).toBeInTheDocument()
  },
}

export const BindIdentity: Story = {
  ...screen('2'),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'Bind identity' }))
    const body = within(canvasElement.ownerDocument.body)
    const dialog = within(await body.findByRole('dialog'))
    dialog.getByRole('combobox').focus()
    await userEvent.keyboard('{Enter}')
    await body.findByRole('option', { name: 'Partner IdP' })
    await userEvent.keyboard('{ArrowDown}{Enter}')
    await waitFor(() => expect(body.queryByRole('listbox')).toBeNull())
    await userEvent.type(dialog.getByRole('textbox', { name: /Subject/ }), 'subject-of-ivo')
    await userEvent.click(dialog.getByRole('button', { name: 'Bind identity' }))
    await waitFor(() => expect(canvas.getByTestId('person-identity')).toHaveTextContent('subject-of-ivo'))
    // the check of accessibility after the story must not see the dialog while it fades out
    await waitFor(() => expect(body.queryByRole('dialog')).toBeNull())
  },
}

export const InitialPassword: Story = {
  ...screen('2'),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'Set initial password' }))
    const body = within(canvasElement.ownerDocument.body)
    await userEvent.click(within(await body.findByTestId('person-password-dialog')).getByRole('button', { name: 'Set initial password' }))
    await expect(await body.findByDisplayValue(GENERATED)).toBeInTheDocument()
  },
}

export const OwnAccount: Story = {
  ...screen('1', { me: { ...ME_DATA_PROTECTION, principal: { principalType: 'person', id: 1, displayName: 'Erika Example' } } }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('person-own')).toHaveTextContent('your own account')
    await expect(canvas.queryByRole('button', { name: 'Offboard' })).not.toBeInTheDocument()
  },
}
