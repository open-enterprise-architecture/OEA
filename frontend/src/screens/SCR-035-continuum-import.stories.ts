import type { Meta, StoryObj } from '@storybook/vue3-vite'
import { expect, userEvent, waitFor, within } from 'storybook/test'
import { defineComponent, h, onBeforeMount, ref } from 'vue'
import { useRouter } from 'vue-router'
import ContinuumImportPage from '../features/continuum/pages/ContinuumImportPage.vue'
import { session } from '../shared/state/session'
import { BLOCKED, ME_ADMIN, ME_READER, OWN, REJECTION, UPDATABLE, packageApi, previewOf, type PackageApiOptions } from '../test/continuumPackages'

// SCR-035 Import package (UC-17, US-112 to US-114; design D7 of us-112-continuum-content-import): the shipped TRM package, the preview with
// conflicts, the error table of a rejected package and the import log. The first story is the screen image.
const meta: Meta<typeof ContinuumImportPage> = {
  title: 'Screens/SCR-035 Import package',
  component: ContinuumImportPage,
}

export default meta
type Story = StoryObj<typeof meta>

/** The page at `/continuum/import`, as the action "Import package" of the library opens it. */
function page(options: PackageApiOptions = {}, me: unknown = ME_ADMIN) {
  const fetchFn = packageApi(options)
  return {
    args: { fetchFn },
    render: (args: { fetchFn?: typeof fetch }) => ({
      components: {
        Host: defineComponent({
          setup() {
            const router = useRouter()
            const ready = ref(false)
            onBeforeMount(() => {
              session.me = me as never
              void router.replace('/continuum/import').then(() => (ready.value = true))
            })
            return () => (ready.value ? h(ContinuumImportPage, { fetchFn: args.fetchFn }) : null)
          },
        }),
      },
      template: '<Host />',
    }),
  } satisfies Partial<Story>
}

/** Step Choose: the shipped package with its counts and the upload of a file. */
export const Default: Story = {
  ...page(),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('import-card-oea-trm')).toHaveTextContent('OEA Technical Reference Model')
    await expect(canvas.getByTestId('import-state-oea-trm')).toHaveTextContent('Not imported yet')
    await expect(canvas.getByTestId('import-file')).toBeInTheDocument()
  },
}

/** Step Preview with three conflicts: skipped by default, "Update" only where it is possible. */
export const Conflicts: Story = {
  ...page({ preview: previewOf([UPDATABLE, OWN, BLOCKED], { importedVersion: '0.9.0', noLongerInPackageCount: 1, noLongerInPackage: ['Old building block'] }) }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByTestId('import-preview-oea-trm'))
    await expect(await canvas.findByTestId('import-conflicts')).toBeInTheDocument()
    await expect(canvas.getByTestId(`import-action-${UPDATABLE.id}`)).toHaveValue('skip')
    await expect(canvas.getByTestId(`import-reason-${OWN.id}`)).toHaveTextContent('Another type')
    await expect(canvas.getByTestId('import-no-longer')).toHaveTextContent('Old building block')
  },
}

/** A rejected package: the table of the errors with line, field and message. */
export const Errors: Story = {
  ...page({ importRejection: { status: 422, body: REJECTION } }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByTestId('import-preview-oea-trm'))
    await userEvent.click(await canvas.findByTestId('import-run'))
    await waitFor(() => expect(canvas.getByTestId('import-errors')).toBeInTheDocument())
    await expect(canvas.getByTestId('import-error-0')).toHaveTextContent('/elements/3/name')
    await expect(canvas.getByTestId('import-choose-other')).toBeInTheDocument()
  },
}

/** Step Result: the log per kind and the skipped elements. */
export const Result: Story = {
  ...page({ preview: previewOf([OWN]) }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByTestId('import-preview-oea-trm'))
    await userEvent.click(await canvas.findByTestId('import-run'))
    await expect(await canvas.findByTestId('import-done')).toBeInTheDocument()
    await expect(canvas.getByTestId('import-kind-abb')).toHaveTextContent('38')
    await expect(canvas.getByTestId('import-skipped')).toBeInTheDocument()
  },
}

/** Without the permission to change the metamodel the page shows no action. */
export const NoPermission: Story = {
  ...page({}, ME_READER),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('import-no-permission')).toBeInTheDocument()
    await expect(canvas.queryByTestId('import-file')).toBeNull()
  },
}
