import type { Meta, StoryObj } from '@storybook/vue3-vite'
import { expect, userEvent, waitFor, within } from 'storybook/test'
import { defineComponent, h, onBeforeMount, ref } from 'vue'
import { useRouter } from 'vue-router'
import TrmPage from '../features/continuum/pages/TrmPage.vue'
import { session } from '../shared/state/session'
import { ME_OWNER, ME_READER, trmApi, type TrmOptions } from '../test/trm'

// SCR-033 Technical Reference Model (UC-19, US-115 to US-117; design D7 of us-115-trm-categories): the tree of the TRM categories with
// level, preferred standard, counts and review state, the review filter, the detail with the standards, the form, and the move by
// drag and drop. The first story is the screen image.
const meta: Meta<typeof TrmPage> = {
  title: 'Screens/SCR-033 Technical Reference Model',
  component: TrmPage,
}

export default meta
type Story = StoryObj<typeof meta>

/** The page at `/continuum/trm`, as the tab "Technical Reference Model" opens it. */
function page(options: TrmOptions = {}, query = '') {
  const fetchFn = trmApi({ me: ME_OWNER, ...options })
  return {
    args: { fetchFn },
    render: (args: { fetchFn?: typeof fetch }) => ({
      components: {
        Host: defineComponent({
          setup() {
            const router = useRouter()
            const ready = ref(false)
            onBeforeMount(() => {
              session.me = (options.me ?? ME_OWNER) as never
              void router.replace(`/continuum/trm${query}`).then(() => (ready.value = true))
            })
            return () => (ready.value ? h(TrmPage, { fetchFn: args.fetchFn }) : null)
          },
        }),
      },
      template: '<Host />',
    }),
  } satisfies Partial<Story>
}

/** Four categories on three levels, one due for a review, one imported; the selected category shows its standards. */
export const Default: Story = {
  ...page({}, '?category=101'),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('trm-row-101')).toHaveTextContent('Database')
    await expect(canvas.getByTestId('trm-preferred-101')).toHaveTextContent('PostgreSQL 17')
    await expect(canvas.getByTestId('trm-stale-101')).toBeInTheDocument()
    await expect(canvas.getByTestId('trm-imported-103')).toBeInTheDocument()
    await waitFor(() => expect(canvas.getByTestId('trm-detail-accepted')).toHaveTextContent('MariaDB 11'))
    await expect(canvas.getByTestId('trm-detail-deprecated')).toHaveTextContent('Oracle 12c')
    await expect(canvas.getByRole('link', { name: 'Library' })).toHaveAttribute('href', '/continuum')
  },
}

/** The review filter of 24 months keeps the stale category and its ancestor. */
export const ReviewFilter: Story = {
  ...page({}, '?review=24'),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('trm-row-101')).toBeInTheDocument()
    await expect(canvas.getByTestId('trm-row-100')).toBeInTheDocument()
    await expect(canvas.queryByTestId('trm-row-103')).toBeNull()
  },
}

/** A reader sees the tree and the detail and no action. */
export const ReadOnly: Story = {
  ...page({ me: ME_READER }, '?category=101'),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('trm-detail')).toBeInTheDocument()
    await expect(canvas.queryByTestId('trm-edit')).toBeNull()
    await expect(canvas.queryByTestId('trm-new')).toBeNull()
  },
}

/** The edit form with the three lists; an SBB chosen in one list is disabled in the others. */
export const EditForm: Story = {
  ...page({}, '?category=101'),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByTestId('trm-edit'))
    await expect(await canvas.findByTestId('trm-form-name')).toHaveValue('Database')
    await expect(canvas.getByTestId('trm-form-preferred')).toBeInTheDocument()
    await expect(canvas.getByTestId('trm-form-accepted')).toBeInTheDocument()
  },
}

/** An imported category: the name and description are read-only. */
export const ImportedCategory: Story = {
  ...page({}, '?category=103'),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('trm-detail-imported-hint')).toBeInTheDocument()
    await expect(canvas.queryByTestId('trm-delete')).toBeNull()
  },
}

/** No category yet. */
export const Empty: Story = {
  ...page({ nodes: [] }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('trm-empty')).toHaveTextContent('No TRM categories yet.')
    await expect(canvas.getByTestId('trm-new-empty')).toBeInTheDocument()
  },
}

/** A part of the continuum model is unset: the notice names it. */
export const IncompleteModel: Story = {
  ...page({ missingParts: ['trmCategory'] }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('trm-incomplete')).toHaveTextContent('trmCategory')
  },
}
