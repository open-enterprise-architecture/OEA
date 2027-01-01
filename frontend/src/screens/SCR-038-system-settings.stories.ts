import type { Meta, StoryObj } from '@storybook/vue3-vite'
import { expect, fn, userEvent, waitFor, within } from 'storybook/test'
import type { Me } from '../shared/api/session'
import AppHeader from '../app/AppHeader.vue'
import SystemSettingsPage from '../features/system/pages/SystemSettingsPage.vue'
import { session } from '../shared/state/session'
import { backend, me, problem } from '../test/systemSettings'

// SCR-038 System settings (UC-02; design D9 of us-078-plantuml-drawio): in this change the page holds the section
// "Diagram rendering" for holders of `settings:manage` – the PlantUML server URL with its allowed internal hosts, the
// Draw.io editor URL, a "Test connection" for each, "Save" and the dialog for a stale version (docs/screens/SCREENS.md).
// The section "Spell checking" (change us-082-spell-checking) follows it: the LanguageTool server URL, its allowed hosts, the
// notice that chapter text, descriptions and free-text properties are sent to the server, "Test connection" and "Save". The first story is the screen image.

const SPELL = { languageToolUrl: 'http://languagetool:8010', allowedHosts: ['languagetool'] }
const CONFIGURED = { plantumlServerUrl: 'http://plantuml:8080', allowedHosts: ['plantuml'], drawioEditorUrl: 'https://drawio.example.org', drawioEntitySearch: false }

function screen(api: ReturnType<typeof backend>, props: Record<string, unknown> = {}): Story {
  return {
    render: () => ({
      components: { AppHeader, SystemSettingsPage },
      setup: () => {
        session.me = me(['settings:manage', 'entity:read']) as unknown as Me
        session.loaded = true
        return { fetchFn: api.fetch, props }
      },
      template: `
        <AppHeader :fetch-fn="fetchFn" />
        <SystemSettingsPage :fetch-fn="fetchFn" v-bind="props" />`,
    }),
  }
}

const meta: Meta<typeof SystemSettingsPage> = {
  title: 'Screens/SCR-038 System settings',
  component: SystemSettingsPage,
}

export default meta
type Story = StoryObj<typeof meta>

/** Both services configured, as an operator of the Compose setup does it. */
export const DiagramRendering: Story = {
  ...screen(backend({ settings: CONFIGURED, spell: SPELL })),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByRole('heading', { name: 'Diagram rendering' })).toBeInTheDocument()
    await expect(canvas.getByTestId('plantuml-url')).toHaveValue('http://plantuml:8080')
    await expect(canvas.getByTestId('drawio-url')).toHaveValue('https://drawio.example.org')
    await expect(canvas.getAllByTestId('host-item')).toHaveLength(1)
    await expect(canvas.getByTestId('plantuml-test')).toBeEnabled()
    await expect(canvas.getByTestId('drawio-test')).toBeEnabled()
    await expect(canvas.getByTestId('settings-save')).toBeDisabled()
    await expect(canvas.getByTestId('drawio-entity-search')).not.toBeChecked()
  },
}

/** The entity search switch needs a Draw.io URL, and its test also checks the plugin (US-077, change us-077-drawio-entity-search). */
export const EntitySearch: Story = (() => {
  const drawioTest = fn(async () => ({ ok: false as const, reason: 'plugin-missing' as const }))
  return {
    ...screen(backend({ settings: { ...CONFIGURED, drawioEntitySearch: true } }), { drawioTest }),
    play: async ({ canvasElement }) => {
      const canvas = within(canvasElement)
      const toggle = await canvas.findByTestId('drawio-entity-search')
      await expect(toggle).toBeChecked()
      await userEvent.click(canvas.getByTestId('drawio-test'))
      await waitFor(() => expect(drawioTest).toHaveBeenCalledWith('https://drawio.example.org', true))
      await expect(await canvas.findByTestId('drawio-test-result')).toHaveTextContent('the OEA plugin for the entity search is not loaded')
      await userEvent.clear(canvas.getByTestId('drawio-url'))
      await expect(toggle).not.toBeChecked()
      await expect(toggle).toBeDisabled()
    },
  }
})()

/** A new instance: neither service is configured, and the tests wait for an URL. */
export const NothingConfigured: Story = {
  ...screen(backend()),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('hosts-empty')).toBeInTheDocument()
    await expect(canvas.getByTestId('plantuml-url')).toHaveValue('')
    await expect(canvas.getByTestId('plantuml-test')).toBeDisabled()
    await expect(canvas.getByTestId('drawio-test')).toBeDisabled()
  },
}

/** The PlantUML test runs in the backend and reports a reason. */
export const PlantumlTestFailed: Story = {
  ...screen(backend({ settings: CONFIGURED, test: { ok: false, reason: 'address-not-allowed' } })),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByTestId('plantuml-test'))
    await expect(await canvas.findByTestId('plantuml-test-result')).toHaveTextContent('The address of the server is not allowed.')
  },
}

/** The Draw.io test needs the saved URL: an edit disables it with "Save first". */
export const DrawioTest: Story = {
  ...screen(backend({ settings: CONFIGURED }), { drawioTest: async () => ({ ok: true }) }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByTestId('drawio-test'))
    await expect(await canvas.findByTestId('drawio-test-result')).toHaveTextContent('The connection works.')
    await userEvent.type(canvas.getByTestId('drawio-url'), 'x')
    await expect(canvas.getByTestId('drawio-test')).toBeDisabled()
    await expect(canvas.getByTestId('drawio-save-first')).toHaveTextContent('Save first')
  },
}

/** Saving a changed Draw.io URL reloads the page, so that the new content security policy applies. */
export const SaveReloads: Story = (() => {
  const reload = fn()
  return {
    ...screen(backend(), { reload }),
    play: async ({ canvasElement }) => {
      const canvas = within(canvasElement)
      await userEvent.type(await canvas.findByTestId('drawio-url'), 'https://drawio.example.org')
      await userEvent.click(canvas.getByTestId('settings-save'))
      await waitFor(() => expect(reload).toHaveBeenCalledTimes(1))
    },
  }
})()

/** Another administrator saved first: the dialog offers "Reload". */
export const StaleVersion: Story = {
  ...screen(backend({ putProblem: problem(412, 'stale-version', { currentVersion: 2 }) })),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.type(await canvas.findByTestId('plantuml-url'), 'https://plantuml.example.org')
    await userEvent.click(canvas.getByTestId('settings-save'))
    const dialog = await within(canvasElement.ownerDocument.body).findByTestId('settings-stale')
    await expect(dialog).toHaveTextContent('Another administrator saved the settings.')
  },
}

/** Without `settings:manage` the page shows no section. */
export const WithoutPermission: Story = {
  render: () => ({
    components: { SystemSettingsPage },
    setup: () => {
      const api = backend({ permissions: ['entity:read'] })
      session.me = undefined
      return { fetchFn: api.fetch }
    },
    template: '<SystemSettingsPage :fetch-fn="fetchFn" />',
  }),
  play: async ({ canvasElement }) => {
    await expect(await within(canvasElement).findByTestId('settings-no-access')).toBeInTheDocument()
  },
}

/** The section "Spell checking": the URL of the LanguageTool server, its allowed host and the notice about chapter text. */
export const SpellChecking: Story = {
  ...screen(backend({ settings: CONFIGURED, spell: SPELL })),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByRole('heading', { name: 'Spell checking' })).toBeInTheDocument()
    await expect(await canvas.findByTestId('spell-url')).toHaveValue('http://languagetool:8010')
    await expect(canvas.getAllByTestId('spell-host-item')).toHaveLength(1)
    await expect(canvas.getByTestId('spell-notice')).toHaveTextContent('descriptions and free-text properties you enter is sent to this server')
    await expect(canvas.getByTestId('spell-test')).toBeEnabled()
    await expect(canvas.getByTestId('spell-save')).toBeDisabled()
  },
}

/** A new instance: no server, so only the browser checks, and the test waits for a URL. */
export const SpellCheckingNothingConfigured: Story = {
  ...screen(backend()),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('spell-hosts-empty')).toBeInTheDocument()
    await expect(canvas.getByTestId('spell-url')).toHaveValue('')
    await expect(canvas.getByTestId('spell-test')).toBeDisabled()
  },
}

/** The test of an unsaved URL runs in the backend and reports a reason as text; nothing is stored. */
export const SpellCheckingTestFailed: Story = {
  ...screen(backend({ spellTest: { ok: false, reason: 'unreachable' } })),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.type(await canvas.findByTestId('spell-url'), 'https://languagetool.example.org')
    await userEvent.click(canvas.getByTestId('spell-test'))
    await expect(await canvas.findByTestId('spell-test-result')).toHaveTextContent('The server is not reachable.')
  },
}

/** Another administrator saved first: the dialog offers "Reload". */
export const SpellCheckingStaleVersion: Story = {
  ...screen(backend({ spellPutProblem: problem(412, 'stale-version', { currentVersion: 2 }) })),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.type(await canvas.findByTestId('spell-url'), 'https://languagetool.example.org')
    await userEvent.click(canvas.getByTestId('spell-save'))
    const dialog = await within(canvasElement.ownerDocument.body).findByTestId('spell-stale')
    await expect(dialog).toHaveTextContent('Another administrator saved the settings.')
  },
}

/** The section "Four-eyes approval" (US-150, change us-150-four-eyes-approval): the switch, the timeout and the pending requests. */
export const FourEyesApproval: Story = {
  ...screen(backend({ settings: CONFIGURED, spell: SPELL, fourEyes: { enabled: true, timeoutDays: 7, pendingCount: 3 } })),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByRole('heading', { name: 'Four-eyes approval' })).toBeInTheDocument()
    await expect(await canvas.findByTestId('four-eyes-timeout')).toHaveValue(7)
    await expect(canvas.getByTestId('four-eyes-pending')).toHaveTextContent('3 pending requests.')
    await expect(canvas.getByTestId('four-eyes-save')).toBeDisabled()
  },
}

/** Switching off asks first when requests are pending: they are cancelled. */
export const FourEyesSwitchOff: Story = {
  ...screen(backend({ settings: CONFIGURED, spell: SPELL, fourEyes: { enabled: true, timeoutDays: 7, pendingCount: 3 } })),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByTestId('four-eyes-enabled'))
    await userEvent.click(canvas.getByTestId('four-eyes-save'))
    const body = within(canvasElement.ownerDocument.body)
    await expect(await body.findByTestId('four-eyes-confirm')).toHaveTextContent('3 pending requests will be cancelled.')
  },
}

/** Enabling needs two administrators: the server answers 422. */
export const FourEyesNeedsTwoAdministrators: Story = {
  ...screen(
    backend({
      settings: CONFIGURED,
      spell: SPELL,
      fourEyesPutProblem: problem(422, 'approval-needs-two-administrators'),
    }),
  ),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByTestId('four-eyes-enabled'))
    await userEvent.click(canvas.getByTestId('four-eyes-save'))
    await expect(await canvas.findByText('Four-eyes approval needs at least two administrators.')).toBeInTheDocument()
  },
}

/** The release for the web portal (US-186, us-186-portal-release): the notes need the repository. */
export const PortalRelease: Story = {
  ...screen(backend({ settings: CONFIGURED, spell: SPELL })),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const repository = await canvas.findByTestId('portal-release-repository')
    await expect(repository).toBeChecked()
    await expect(canvas.getByTestId('portal-release-notes')).not.toBeChecked()
    await userEvent.click(repository)
    await expect(canvas.getByTestId('portal-release-notes')).toBeDisabled()
    await userEvent.click(canvas.getByTestId('portal-release-save'))
    await expect(await canvas.findByTestId('portal-release-saved')).toBeInTheDocument()
  },
}
