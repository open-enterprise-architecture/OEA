import type { Meta, StoryObj } from '@storybook/vue3-vite'
import { expect, userEvent, within } from 'storybook/test'
import type { Me } from '../shared/api/session'
import AppHeader from '../app/AppHeader.vue'
import PlateausPage from '../features/solution/pages/PlateausPage.vue'
import { session } from '../shared/state/session'
import { ME_ENTERPRISE_ARCHITECT, ME_PLATEAU_READER, plateauApi, PLATEAUS } from '../test/plateaus'
import { expectMenuEntry } from '../test/menuEntry'

// SCR-065 Plateaus (UC-11, US-084, US-085, US-089, US-155; design D8 of us-084-plateaus): the
// baseline highlighted, the target and transition plateaus with their planned date, predecessor,
// basis and number of solutions, the realized plateaus collapsed, and the dialog "New plateau"
// with predecessor and basis (docs/screens/SCREENS.md). The first story is the screen image.

function screen(fetchFn: typeof fetch, me: unknown = ME_ENTERPRISE_ARCHITECT): Story {
  return {
    render: () => ({
      components: { AppHeader, PlateausPage },
      setup: () => {
        session.me = me as Me
        session.loaded = true
        return { fetchFn }
      },
      template: `
        <AppHeader :fetch-fn="fetchFn" />
        <PlateausPage :fetch-fn="fetchFn" />`,
    }),
  }
}

const meta: Meta<typeof PlateausPage> = {
  title: 'Screens/SCR-065 Plateaus',
  component: PlateausPage,
}

export default meta
type Story = StoryObj<typeof meta>

export const Grouped: Story = {
  ...screen(plateauApi().fetch),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('Baseline 2026-Q2')).toBeInTheDocument()
    await expect(canvas.getByText('Target Cloud Migration 2027')).toBeInTheDocument()
    await expect(canvas.getByRole('button', { name: /Realized plateaus \(1\)/ })).toBeInTheDocument()
    await expectMenuEntry(canvasElement, 'solutions', 'Plateaus')
    // "Go live" on the plateaus that succeed the baseline (us-086-plateau-go-live)
    await expect(canvas.getAllByRole('button', { name: 'Go live' })).toHaveLength(2)
  },
}

export const NoTarget: Story = {
  ...screen(plateauApi({ plateaus: [PLATEAUS[0]!] }).fetch),
  play: async ({ canvasElement }) => {
    await expect(await within(canvasElement).findByText('No target plateau planned yet')).toBeInTheDocument()
  },
}

export const NoBaseline: Story = {
  ...screen(plateauApi({ plateaus: [] }).fetch),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText(/No baseline plateau exists yet/)).toBeInTheDocument()
    await expect(canvas.getByRole('button', { name: 'Create initial baseline' })).toBeInTheDocument()
  },
}

export const NewPlateau: Story = {
  ...screen(plateauApi().fetch),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'New plateau' }))
    const body = within(canvasElement.ownerDocument.body)
    await userEvent.type(await body.findByTestId('plateau-name'), 'Target 2029')
    await expect(body.getByText('Content of the predecessor')).toBeInTheDocument()
    await expect(body.getByRole('button', { name: 'Create plateau' })).toBeEnabled()
  },
}

export const ReadOnly: Story = {
  ...screen(plateauApi({ me: ME_PLATEAU_READER }).fetch, ME_PLATEAU_READER),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('Target 2028')).toBeInTheDocument()
    await expect(canvas.queryByRole('button', { name: 'New plateau' })).toBeNull()
    await expect(canvas.queryByRole('button', { name: 'Edit' })).toBeNull()
  },
}

// A save of a plateau that someone else changed meanwhile (ADR-052): the dialog says so, the input stays until "Reload".
export const StaleVersion: Story = {
  ...screen(plateauApi({ staleOnce: true }).fetch),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click((await canvas.findAllByRole('button', { name: 'Edit' }))[0]!)
    const body = within(canvasElement.ownerDocument.body)
    const name = await body.findByTestId('plateau-name')
    await userEvent.clear(name)
    await userEvent.type(name, 'Phase 1 – CRM')
    await userEvent.click(body.getByTestId('plateau-save'))
    await expect(await body.findByTestId('stale-version-notice')).toHaveTextContent('Changed by someone else meanwhile')
    await expect(body.getByTestId('plateau-name')).toHaveValue('Phase 1 – CRM')
    await expect(body.getByRole('button', { name: 'Reload' })).toBeInTheDocument()
  },
}

const WITH_BLUEPRINTS = PLATEAUS.map((plateau) =>
  plateau.name === 'Target Cloud Migration 2027'
    ? { ...plateau, blueprint: { entityId: 701, name: 'Cloud-Native Platform', state: 'approved' as const } }
    : plateau.name === 'Target 2028'
      ? { ...plateau, blueprint: { entityId: 702, name: 'Banking Core Platform', state: 'not-approved' as const } }
      : plateau.name === 'Baseline 2025'
        ? { ...plateau, blueprint: { entityId: 703, name: null, state: 'deleted' as const } }
        : plateau,
)

/** The blueprint of a plateau with the badges "No longer approved" and "Blueprint deleted", and the open disclosure "Target building blocks" with the coverage "ABBs (3) – 2 covered", the badges "Covered" and "Gap" and the link into the conformance analysis (US-110 AC1, US-118). */
export const Blueprints: Story = {
  ...screen(plateauApi({ plateaus: WITH_BLUEPRINTS }).fetch),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('Cloud-Native Platform')).toBeInTheDocument()
    await expect(canvas.getByText('No longer approved')).toBeInTheDocument()
    await userEvent.click(canvas.getAllByTestId('plateau-target-toggle')[0]!)
    await expect(await canvas.findByTestId('plateau-target-abbs')).toHaveTextContent('ABBs (3) – 2 covered')
    await expect(canvas.getAllByTestId('plateau-target-covered')).toHaveLength(2)
    await expect(canvas.getByTestId('plateau-target-gap')).toHaveTextContent('Gap')
    await expect(canvas.getByRole('link', { name: 'Open in conformance analysis' })).toHaveAttribute('href', expect.stringContaining('/continuum/analysis?plateau='))
    await expect(canvas.getByTestId('plateau-target-patterns')).toHaveTextContent('Patterns (1)')
  },
}

/** The dialog "New plateau" with the field "Blueprint": a search of the approved reference architectures and "Clear" (US-110 AC1). */
export const NewPlateauWithBlueprint: Story = {
  ...screen(plateauApi({ plateaus: WITH_BLUEPRINTS }).fetch),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'New plateau' }))
    const body = within(canvasElement.ownerDocument.body)
    await expect(await body.findByTestId('plateau-blueprint-field')).toHaveTextContent('Blueprint')
    await expect(body.getByTestId('plateau-blueprint-select')).toBeInTheDocument()
  },
}
