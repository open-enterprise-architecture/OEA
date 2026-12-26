import type { Meta, StoryObj } from '@storybook/vue3-vite'
import { expect, userEvent, waitFor, within } from 'storybook/test'
import KeptTextsPage from '../features/documentation/pages/KeptTextsPage.vue'
import { resetDocumentTransfer } from '../features/documentation/offline/runner'
import type { Me } from '../shared/api/session'
import { session } from '../shared/state/session'
import { documentationApi, ME_DOC_WRITER } from '../test/documentation'
import { listedText, presetKeptTexts, withDeviceKey } from '../test/keptTextsStory'

// SCR-073 Texts not applied (US-179 AC5, design D5 of us-179-offline-document-text): the texts written offline that could not be
// applied to their chapter. The entries are on the left, the selected one on the right with the actions of its reason; "Resolve" merges
// line by line and offers the sides of a conflict as on GitHub (docs/screens/SCREENS.md). The first story is the screen image.
const meta: Meta<typeof KeptTextsPage> = {
  title: 'Screens/SCR-073 Texts not applied',
  component: KeptTextsPage,
}

export default meta
type Story = StoryObj<typeof meta>

const ENTRIES = () => [
  listedText('too-long', 1, 'Introduction and Goals'),
  listedText('renamed', 2, 'Constraints', { title: { own: 'Boundaries', base: 'Constraints' }, own: '', base: '' }),
  listedText('deleted', 3, 'Context and Scope'),
  listedText('read-only', 4, 'Building Block View', { detail: 'archived' }),
]

/** The loader sets the session, the device store and the fake server; `fetchFn` is the same for the page. */
function screen(records: () => ReturnType<typeof ENTRIES>, options: { content?: string } = {}): Pick<Story, 'loaders' | 'render'> {
  const chapters = () => {
    const api = documentationApi({})
    if (options.content !== undefined) api.chapters[0]!.content = options.content
    return api
  }
  let fetchFn: typeof fetch
  return {
    loaders: [
      async () => {
        session.me = ME_DOC_WRITER as unknown as Me
        session.loaded = true
        resetDocumentTransfer()
        fetchFn = withDeviceKey(chapters().fetch)
        await presetKeptTexts(fetchFn, records())
      },
    ],
    render: () => ({
      components: { KeptTextsPage },
      setup: () => ({ fetchFn }),
      template: '<KeptTextsPage :fetch-fn="fetchFn" />',
    }),
  }
}

/** Four texts that were not applied; the first is longer than 100,000 characters after the merge. */
export const TextsNotApplied: Story = {
  ...screen(ENTRIES),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('kept-detail')).toBeInTheDocument()
    await expect(canvasElement.querySelectorAll('[data-testid^="kept-entry-"]')).toHaveLength(4)
    // the newest entry is selected first; the image shows the one that is too long
    await userEvent.click(canvas.getByText('Introduction and Goals'))
    await expect(canvas.getByTestId('kept-reason')).toHaveTextContent('longer than 100000 characters')
    await expect(canvas.getByTestId('kept-resolve')).toBeInTheDocument()
    await expect(canvas.getByTestId('kept-copy')).toBeInTheDocument()
    await expect(canvas.getByTestId('kept-discard')).toBeInTheDocument()
  },
}

/** A text of a deleted chapter can be copied or discarded; "Discard" asks first. */
export const DeletedChapter: Story = {
  ...screen(() => [listedText('deleted', 3, 'Context and Scope')]),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('kept-detail')).toBeInTheDocument()
    await expect(canvas.queryByTestId('kept-resolve')).toBeNull()
    await userEvent.click(canvas.getByTestId('kept-discard'))
    await expect(canvas.getByTestId('kept-discard-ask')).toBeInTheDocument()
  },
}

/** "Resolve": the current text of the chapter and the own text are merged line by line; a conflict offers both sides. */
export const Resolve: Story = {
  ...screen(() => [listedText('merge-too-large', 1, 'Introduction and Goals', { base: 'The CRM serves all sales teams.\nVendors: none.', own: 'The CRM serves all sales teams.\nVendors: two evaluated.' })], {
    content: 'The CRM serves all sales teams.\nVendors: one under contract.',
  }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByTestId('kept-resolve'))
    await waitFor(() => expect((canvas.getByTestId('conflict-content') as HTMLTextAreaElement).value).toContain('<<<<<<< Your text'), { timeout: 5000 })
    await expect(canvas.getByTestId('kept-resolve-save')).toBeDisabled()
    await userEvent.click(canvas.getByTestId('accept-both'))
    await expect(canvas.getByTestId('kept-resolve-save')).toBeEnabled()
  },
}

/** A merged text of more than 100,000 characters: the count and the excess are shown now, and "Save" waits. */
export const TooLong: Story = {
  ...screen(() => [listedText('too-long', 1, 'Introduction and Goals', { base: 'x', own: 'y'.repeat(100_005) })], { content: 'x' }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByTestId('kept-resolve'))
    await expect(await canvas.findByTestId('kept-resolve-too-long')).toHaveTextContent('5 too long')
    await expect(canvas.getByTestId('kept-resolve-save')).toBeDisabled()
  },
}

/** Nothing is waiting any more. */
export const Empty: Story = {
  ...screen(() => []),
  play: async ({ canvasElement }) => {
    await expect(await within(canvasElement).findByTestId('kept-empty')).toBeInTheDocument()
  },
}

