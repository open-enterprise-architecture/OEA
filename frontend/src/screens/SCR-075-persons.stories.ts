import type { Meta, StoryObj } from '@storybook/vue3-vite'
import { expect, userEvent, within } from 'storybook/test'
import type { Me } from '../shared/api/session'
import AppHeader from '../app/AppHeader.vue'
import PersonsPage from '../features/access/pages/PersonsPage.vue'
import { session } from '../shared/state/session'
import { expectMenuEntry } from '../test/menuEntry'
import { ME_DATA_PROTECTION, ME_PERSON_MANAGER, personsApi } from '../test/persons'

// SCR-075 Persons (UC-23 A10, US-185; design D8 of us-185-export-personal-data): the accounts of people with a filter, the search
// of persons without an account and the export of the personal data (docs/screens/SCREENS.md). The first story is the screen image.

function screen(me: unknown, fetchFn: typeof fetch): Story {
  return {
    render: () => ({
      components: { AppHeader, PersonsPage },
      setup: () => {
        session.me = me as Me
        session.loaded = true
        return { fetchFn }
      },
      template: `
        <AppHeader :fetch-fn="fetchFn" />
        <PersonsPage :fetch-fn="fetchFn" />`,
    }),
  }
}

const meta: Meta<typeof PersonsPage> = {
  title: 'Screens/SCR-075 Persons',
  component: PersonsPage,
}

export default meta
type Story = StoryObj<typeof meta>

export const List: Story = {
  ...screen(ME_DATA_PROTECTION, personsApi().fetch),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('Erika Example')).toBeInTheDocument()
    await userEvent.type(canvas.getByRole('textbox', { name: 'Name, at least 2 characters' }), 'muster')
    await userEvent.click(canvas.getByRole('button', { name: 'Search' }))
    await expect(await canvas.findByText('Anna Muster')).toBeInTheDocument()
    await expect(canvas.getByRole('button', { name: 'Export data: Anna Muster' })).toBeInTheDocument()
    await expectMenuEntry(canvasElement, 'administration', 'Persons')
  },
}

export const NewPerson: Story = {
  ...screen(ME_DATA_PROTECTION, personsApi().fetch),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'New person' }))
    const body = within(canvasElement.ownerDocument.body)
    await userEvent.type(await body.findByRole('textbox', { name: /Name/ }), 'Erika Again')
    await userEvent.type(body.getByRole('textbox', { name: /E-mail/ }), 'erika@example.org')
    await userEvent.click(body.getByRole('button', { name: 'Create' }))
    await expect(await body.findByTestId('person-create-failure')).toHaveTextContent('already exists')
  },
}

export const WithoutAuditPermission: Story = {
  ...screen(ME_PERSON_MANAGER, personsApi({ me: ME_PERSON_MANAGER }).fetch),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('Erika Example')).toBeInTheDocument()
    await expect(canvas.getByTestId('persons-no-export')).toHaveTextContent('audit:read')
    await expect(canvas.queryByRole('button', { name: /Export data/ })).not.toBeInTheDocument()
  },
}

export const ExportRejected: Story = {
  ...screen(ME_DATA_PROTECTION, personsApi({ exportStatus: 429 }).fetch),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'Export data: Erika Example' }))
    await expect(await canvas.findByTestId('personal-data-export-message')).toHaveTextContent('Try again in 7 seconds')
  },
}
