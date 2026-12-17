import type { Meta, StoryObj } from '@storybook/vue3-vite'
import { expect, userEvent, waitFor, within } from 'storybook/test'
import { defineComponent, h, onBeforeMount, ref } from 'vue'
import { useRouter } from 'vue-router'
import ContinuumAnalysisPage from '../features/continuum/pages/ContinuumAnalysisPage.vue'
import { session } from '../shared/state/session'
import { ABBS, ME_ANALYST, ME_ANALYST_ADMIN, TARGET_2027, analysisApi, trmEntry, type AnalysisOptions } from '../test/continuumAnalysis'

// SCR-036 Conformance analysis (UC-20, US-118, US-119; design D9 of us-118-abb-coverage): the scope (whole repository, plateau or
// solution), the section "ABB coverage" with the approved ABBs, those without coverage, the gap rate, the table and the detail
// panel, the section "Standards drift" with the entities that use prohibited or deprecated products or deviate from the TRM
// (us-120-technology-diversity), the section "Technology diversity" with the TRM categories and their SBBs in use, and the menu
// "Export". The first story is the screen image.
const meta: Meta<typeof ContinuumAnalysisPage> = {
  title: 'Screens/SCR-036 Conformance analysis',
  component: ContinuumAnalysisPage,
}

export default meta
type Story = StoryObj<typeof meta>

/** The page at `/continuum/analysis`, as the tab "Conformance analysis" opens it. */
function page(options: AnalysisOptions = {}, query = '') {
  const fetchFn = analysisApi({ me: ME_ANALYST, ...options })
  return {
    args: { fetchFn },
    render: (args: { fetchFn?: typeof fetch }) => ({
      components: {
        Host: defineComponent({
          setup() {
            const router = useRouter()
            const ready = ref(false)
            onBeforeMount(() => {
              session.me = (options.me ?? ME_ANALYST) as never
              void router.replace(`/continuum/analysis${query}`).then(() => (ready.value = true))
            })
            return () => (ready.value ? h(ContinuumAnalysisPage, { fetchFn: args.fetchFn }) : null)
          },
        }),
      },
      template: '<Host />',
    }),
  } satisfies Partial<Story>
}

/** Five approved ABBs, two without coverage: the gap rate 40%, the table with "Gap" and "Covered", and the drift of four entities. */
export const Default: Story = {
  ...page(),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('coverage-approved')).toHaveTextContent('5')
    await expect(canvas.getByTestId('coverage-uncovered')).toHaveTextContent('2')
    await expect(canvas.getByTestId('coverage-rate')).toHaveTextContent('40%')
    await expect(canvas.getAllByTestId('coverage-badge').filter((badge) => badge.textContent?.trim() === 'Gap')).toHaveLength(2)
    await waitFor(() => expect(canvas.getByTestId('drift-prohibited-count')).toHaveTextContent('3'))
    await expect(canvas.getByTestId('drift-deprecated-count')).toHaveTextContent('2')
    await expect(canvas.getByRole('link', { name: 'Library' })).toHaveAttribute('href', '/continuum')
    await expect(canvas.getByRole('link', { name: 'Technical Reference Model' })).toHaveAttribute('href', '/continuum/trm')
  },
}

/** No ABB exists: the text and "Open library". */
export const Empty: Story = {
  ...page({ abbs: [], abbCount: 0, drift: [], categories: [] }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('coverage-empty')).toHaveTextContent('No architecture building blocks yet. Create them in the Enterprise Continuum library first.')
    await expect(canvas.getByRole('link', { name: 'Open library' })).toHaveAttribute('href', '/continuum')
    await expect(await canvas.findByTestId('drift-empty')).toHaveTextContent('No entity uses a prohibited or deprecated product.')
  },
}

/** The approved value of the continuum model is unset: the notice names the missing part and links to SCR-030 for an administrator. */
export const IncompleteModel: Story = {
  ...page({ me: ME_ANALYST_ADMIN, abbs: [], abbCount: 3, missingParts: ['approvedStatus'], drift: [], driftMissingParts: ['deprecatedStatus'] }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('coverage-incomplete')).toHaveTextContent('The continuum model is incomplete')
    await expect(canvas.getByTestId('coverage-incomplete')).toHaveTextContent('approvedStatus')
    await expect(canvas.getByTestId('coverage-incomplete-link')).toHaveAttribute('href', '/metamodel/continuum')
  },
}

/** The scope "Target 2027": a solution of the plateau retires the only conforming entity of "Identity Provider", which becomes a gap. */
export const PlateauScope: Story = {
  ...page(
    { abbs: ABBS.map((abb) => (abb.name === 'Identity Provider' ? { ...abb, conforming: 0 } : abb)) },
    `?plateau=${TARGET_2027.id}`,
  ),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await waitFor(() => expect(canvas.getByTestId('coverage-uncovered')).toHaveTextContent('3'))
    await expect(canvas.getByTestId('coverage-rate')).toHaveTextContent('60%')
  },
}

/** "Show coverage" on "Enterprise IAM": the implementing SBBs, the conforming entities and the entities via SBB as links. */
export const DetailOpen: Story = {
  ...page(),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await canvas.findByTestId('coverage-table')
    const row = canvas.getAllByTestId('coverage-row').find((entry) => entry.textContent?.includes('Enterprise IAM'))!
    await userEvent.click(within(row).getByTestId('coverage-show'))
    const body = within(canvasElement.ownerDocument.body)
    await expect(await body.findByTestId('coverage-detail-sbbs')).toHaveTextContent('Keycloak')
    await expect(body.getByTestId('coverage-detail-instance')).toHaveTextContent('via Keycloak')
  },
}

/** The figure "Entities with prohibited products" chosen: only the entities that use a prohibited product. */
export const DriftFiltered: Story = {
  ...page({}, '?drift=prohibited'),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await waitFor(() => expect(canvas.getAllByTestId('drift-row')).toHaveLength(3))
    await expect(canvas.getByTestId('drift-prohibited')).toHaveAttribute('aria-pressed', 'true')
    await expect(canvas.getAllByTestId('drift-badge-prohibited').length).toBeGreaterThan(0)
  },
}

/** The technology diversity: "Relational" with three SBBs is marked as standardization potential, its parent "Data Management" is not. */
export const Diversity: Story = {
  ...page({}, '?view=all'),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await waitFor(() => expect(canvas.getAllByTestId('diversity-row')).toHaveLength(4))
    await expect(canvas.getByTestId('diversity-potential-count')).toHaveTextContent('1')
    await expect(canvas.getAllByTestId('diversity-badge')).toHaveLength(1)
    await expect(canvas.getByTestId('export-button')).toBeVisible()
  },
}

/** "Show SBBs" on "Relational": the SBBs in use with their role and entities, and the entities without product. */
export const DiversityDetail: Story = {
  ...page(),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await canvas.findByTestId('diversity-table')
    const row = canvas.getAllByTestId('diversity-row').find((entry) => entry.textContent?.includes('Relational'))!
    await userEvent.click(within(row).getByTestId('diversity-show'))
    const body = within(canvasElement.ownerDocument.body)
    await expect((await body.findAllByTestId('diversity-detail-sbb'))[0]).toHaveTextContent('PostgreSQL')
    await expect(body.getByTestId('diversity-detail-without-product')).toHaveTextContent('Orphan')
  },
}

/** The drift filtered by the TRM deviation: the entity with the categories it deviates in. */
export const TrmDeviation: Story = {
  ...page({ trmDeviations: [trmEntry(910, 'Billing', ['Relational'], [{ name: 'Oracle 11g', status: 'deprecated' }])], withoutProduct: [trmEntry(920, 'Orphan App', ['Document'])] }, '?drift=trm-deviation'),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await waitFor(() => expect(canvas.getAllByTestId('drift-row')).toHaveLength(1))
    await expect(canvas.getByTestId('drift-trm-deviation')).toHaveAttribute('aria-pressed', 'true')
    await expect(canvas.getByTestId('drift-category')).toHaveTextContent('Relational')
  },
}
