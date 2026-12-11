import type { Meta, StoryObj } from '@storybook/vue3-vite'
import { expect, userEvent, waitFor, within } from 'storybook/test'
import { defineComponent, h, onBeforeMount, ref } from 'vue'
import { useRouter } from 'vue-router'
import ContinuumLibraryPage from '../features/continuum/pages/ContinuumLibraryPage.vue'
import { session } from '../shared/state/session'
import { CONTINUUM_IDS, ME_LIBRARY_ADMIN, ME_LIBRARY_READER, ME_LIBRARY_WRITER, continuumApi, type ContinuumApiOptions } from '../test/continuum'

// SCR-034 Enterprise Continuum (UC-17, US-107, US-108; design D6 of us-107-continuum-building-blocks): the library of the
// Architecture Building Blocks (ABB) and Solution Building Blocks (SBB), one column per continuum level and "No level",
// filters by kind and name, and the form "New building block" for holders of entity:write. The first story is the screen
// image.
const meta: Meta<typeof ContinuumLibraryPage> = {
  title: 'Screens/SCR-034 Enterprise Continuum',
  component: ContinuumLibraryPage,
}

export default meta
type Story = StoryObj<typeof meta>

/** The page at `/continuum`, as the menu entry opens it. */
function page(options: ContinuumApiOptions = {}, query = '') {
  const fetchFn = continuumApi({ me: ME_LIBRARY_WRITER, ...options })
  return {
    args: { fetchFn },
    render: (args: { fetchFn?: typeof fetch }) => ({
      components: {
        Host: defineComponent({
          setup() {
            const router = useRouter()
            const ready = ref(false)
            onBeforeMount(() => {
              session.me = (options.me ?? ME_LIBRARY_WRITER) as never
              void router.replace(`/continuum${query}`).then(() => (ready.value = true))
            })
            return () => (ready.value ? h(ContinuumLibraryPage, { fetchFn: args.fetchFn }) : null)
          },
        }),
      },
      template: '<Host />',
    }),
  } satisfies Partial<Story>
}

/** The library: ABBs under their level, "Enterprise IAM" refines "Identity Provider", the SBB "Keycloak" implements two ABBs. */
export const Library: Story = {
  ...page(),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('continuum-card-602')).toHaveTextContent('Refines Identity Provider')
    await waitFor(() => expect(canvas.getByTestId('continuum-card-604')).toHaveTextContent('Implements Enterprise IAM, Identity Provider'))
    await expect(canvas.getByTestId('continuum-card-604')).toHaveTextContent('approved')
    await expect(canvas.getByTestId(`continuum-column-${CONTINUUM_IDS.organization}`)).toHaveTextContent('Enterprise IAM')
    await expect(canvas.getByTestId('continuum-column-none')).toHaveTextContent('Keycloak')
    // no edit or delete action: the page creates and shows
    await expect(canvas.getByRole('button', { name: 'New building block' })).toBeInTheDocument()
    await expect(canvas.queryByRole('button', { name: /edit|delete/i })).toBeNull()
  },
}

/** A reader: the same cards, without "New building block". */
export const Reader: Story = {
  ...page({ me: ME_LIBRARY_READER }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('continuum-card-602')).toBeInTheDocument()
    await expect(canvas.queryByRole('button', { name: 'New building block' })).toBeNull()
  },
}

/** An ABB that refines several ABBs, an imported ABB with its badge, and an SBB without ABB with its marker (US-108 AC3, US-111 AC2). */
export const GovernanceAndImport: Story = {
  ...page({
    blocks: [
      { entityId: 601, name: 'Identity Provider', kind: 'abb', level: 'common-systems', sourcePackage: { packageId: 'togaf-10-trm', version: '10.0.0', name: 'TOGAF 10 TRM' } },
      { entityId: 602, name: 'Authentication Service', kind: 'abb', level: 'common-systems' },
      { entityId: 603, name: 'MFA Identity Provider', kind: 'abb', level: 'organization', refines: [{ entityId: 601, name: 'Identity Provider' }, { entityId: 602, name: 'Authentication Service' }] },
      { entityId: 604, name: 'Legacy FTP Server', kind: 'sbb', governanceStatus: 'approved' },
    ],
  }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('continuum-card-603')).toHaveTextContent('Refines Identity Provider, Authentication Service')
    await expect(canvas.getByTestId('continuum-card-601')).toHaveTextContent('Imported – TOGAF 10 TRM')
    await expect((await canvas.findByTestId('continuum-card-604')).querySelector('[data-testid="continuum-without-abb"]')).toHaveAttribute('aria-label', 'SBB without ABB reference is only a product catalog entry')
  },
}

/** Kind "SBB" and the name part "Key" from the URL: only SBBs whose name contains "Key". */
export const Filtered: Story = {
  ...page({}, '?kind=sbb&q=Key'),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('continuum-card-604')).toBeInTheDocument()
    await expect(canvas.queryByTestId('continuum-card-602')).toBeNull()
    await expect((canvas.getByTestId('continuum-name') as HTMLInputElement).value).toBe('Key')
  },
}

/** A level and a status the reader may not read are marked "Restricted". */
export const Restricted: Story = {
  ...page({ restricted: true, me: ME_LIBRARY_READER }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('continuum-card-604')).toHaveTextContent('Restricted')
    await waitFor(() => expect(canvas.getByTestId('continuum-card-602')).toBeInTheDocument())
    await expect(canvas.getByTestId('continuum-card-602').querySelector('[data-testid="continuum-level-restricted"]')).toHaveTextContent('Restricted')
  },
}

/** The continuum model names no building block types: the notice, with a link for a metamodel administrator. */
export const IncompleteModel: Story = {
  ...page({ incomplete: true, me: ME_LIBRARY_ADMIN }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('The continuum model is incomplete')).toBeInTheDocument()
    await expect(canvas.getByRole('link', { name: 'Open the continuum model' })).toBeInTheDocument()
  },
}

/** No building block yet: the empty state, with "New building block" for a writer. */
export const Empty: Story = {
  ...page({ blocks: [] }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('No building blocks yet.')).toBeInTheDocument()
    await expect(canvas.getByTestId('block-new-empty')).toBeInTheDocument()
  },
}

/** The form "New building block": an ABB on the level "industry" without industry shows the error at "Industry". */
export const NewBuildingBlock: Story = {
  ...page(),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const body = within(canvasElement.ownerDocument.body)
    await userEvent.click(await canvas.findByRole('button', { name: 'New building block' }))
    await userEvent.type(await body.findByTestId('block-name'), 'Core Banking Plus')
    const field = (name: string) => body.getByTestId(`block-property-${name}`)
    const choose = async (name: string, option: string) => {
      await userEvent.click(field(name).querySelector('button')!)
      await userEvent.click(await body.findByRole('option', { name: option }))
      // the list leaves the page before the next field takes a click
      await waitFor(() => expect(body.queryByRole('listbox')).toBeNull())
    }
    await choose('Continuum Level', 'industry')
    await userEvent.click(body.getByTestId('block-save'))
    await waitFor(() => expect(field('Industry')).toHaveTextContent('needs a value of Industry'))
    await expect(body.getByTestId('block-name')).toHaveValue('Core Banking Plus')
  },
}
