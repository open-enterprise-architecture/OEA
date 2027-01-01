import type { Meta, StoryObj } from '@storybook/vue3-vite'
import { expect, userEvent, waitFor, within } from 'storybook/test'
import ProfilePage from '../features/identity/pages/ProfilePage.vue'
import { routedFetch } from '../test/fetch'

// SCR-005 Profile and security settings (UC-03, US-029 AC3): the principal, its roles and its
// authenticator apps with removal (docs/screens/SCREENS.md). The first story is the screen image.
const ME = {
  principal: { principalType: 'person' as const, displayName: 'Anna Example' },
  email: 'anna@example.org',
  mfaSatisfied: true,
  spellChecking: { enabled: true, styleHints: true, language: null },
  roles: [
    { role: { id: 'viewer', name: 'Viewer', privileged: false }, source: 'local' as const, effective: true },
    { role: { id: 'metamodel-admin', name: 'Metamodel Admin', privileged: true }, source: 'local' as const, effective: true },
  ],
  permissions: [{ permission: 'entity:read', grantedBy: [] }],
  uiLanguage: null,
}

const FACTORS = [
  { credentialId: 'c1', type: 'totp', label: 'Phone', createdAt: '2026-10-30T08:00:00Z', lastUsedAt: '2026-10-30T08:30:00Z' },
  { credentialId: 'c2', type: 'totp', label: 'Backup phone', createdAt: '2026-10-30T09:00:00Z', lastUsedAt: null },
]

function page(me: object, factors: object[]): Story {
  const fetchFn = routedFetch({ '/api/v1/me': { body: me }, '/api/v1/me/second-factors': { body: factors }, '/api/v1/me/preferences/spell-checking': { status: 204, body: null } })
  return {
    render: () => ({
      components: { ProfilePage },
      setup: () => ({ fetchFn }),
      template: '<ProfilePage :fetch-fn="fetchFn" />',
    }),
  }
}

const meta: Meta<typeof ProfilePage> = {
  title: 'Screens/SCR-005 Profile',
  component: ProfilePage,
}

export default meta
type Story = StoryObj<typeof meta>

export const TwoAuthenticators: Story = {
  ...page(ME, FACTORS),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findAllByTestId('factor-label')).toHaveLength(2)
    // US-140: the language of the user interface, by default that of the browser
    await expect(await canvas.findByTestId('language')).toHaveTextContent('Language of the browser')
  },
}

/** The section "Spell checking": the three preferences of the editor toolbar, applied at once (US-082). */
export const SpellChecking: Story = {
  ...page(ME, FACTORS),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const section = within(await canvas.findByTestId('spell-section'))
    await expect(section.getByRole('heading', { name: 'Spell checking' })).toBeInTheDocument()
    await expect(section.getByTestId('spell-enabled')).toBeChecked()
    await userEvent.click(section.getByTestId('spell-style-hints'))
    await waitFor(() => expect(section.getByTestId('spell-style-hints')).not.toBeChecked())
    await expect(section.getByTestId('spell-language')).toHaveTextContent('Automatic')
  },
}

export const WithoutSecondFactor: Story = {
  ...page({ ...ME, mfaSatisfied: false }, []),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('no-second-factor')).toBeInTheDocument()
  },
}

/** The section "My data": everything OEA stores about the person as one file (US-185 AC7). */
export const PersonalData: Story = {
  ...page(ME, FACTORS),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const section = within(await canvas.findByTestId('personal-data-section'))
    await expect(section.getByRole('button', { name: 'Export my data' })).toBeEnabled()
  },
}
