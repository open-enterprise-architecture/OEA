import type { Meta, StoryObj } from '@storybook/vue3-vite'
import { expect, userEvent, within, waitFor } from 'storybook/test'
import type { Me } from '../shared/api/session'
import MetamodelPage from '../features/metamodel/pages/MetamodelPage.vue'
import { session } from '../shared/state/session'
import { ME_ARCHITECT, ME_READER, metamodelApi, type MetamodelApiOptions } from '../test/metamodel'

// SCR-031 Viewpoints (UC-12, US-090 to US-093; design D4 of us-090-viewpoints, D6 of
// us-091-viewpoint-notations): the section "Viewpoints" of the metamodel page with the viewpoints in
// the groups "System-defined" (read-only, from packages) and "Organization", their notations and
// allowed entity and connection types, and the dialog to create or edit one with the notation and
// the mapping of each type to an element and the default sizes in pt (docs/screens/SCREENS.md). The first story is the screen
// image.
function page(me: unknown, prepare?: (api: ReturnType<typeof metamodelApi>) => void, options: Partial<MetamodelApiOptions> = {}): Story {
  return {
    render: () => ({
      components: { MetamodelPage },
      setup: () => {
        // the session of the previous story must not show its actions
        session.me = me as Me
        session.loaded = true
        const api = metamodelApi({ me, ...options })
        prepare?.(api)
        return { fetchFn: api.fetch }
      },
      template: '<MetamodelPage section="viewpoints" :fetch-fn="fetchFn" />',
    }),
  }
}

const meta: Meta<typeof MetamodelPage> = {
  title: 'Screens/SCR-031 Viewpoints',
  component: MetamodelPage,
}

export default meta
type Story = StoryObj<typeof meta>

export const Viewpoints: Story = {
  ...page(ME_ARCHITECT),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('Application Landscape')).toBeInTheDocument()
    await expect(canvas.getByRole('button', { name: 'New viewpoint' })).toBeInTheDocument()
    await expect(canvas.getByRole('heading', { name: 'System-defined' })).toBeInTheDocument()
    await expect(canvas.getByRole('heading', { name: 'Organization' })).toBeInTheDocument()
  },
}

/** A system-defined viewpoint of a package: a lock, its package, and no "Edit" and "Delete" (US-092 AC2). */
export const SystemDefined: Story = {
  ...page(ME_ARCHITECT),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const group = within(await canvas.findByTestId('viewpoint-group-system'))
    await expect(await group.findByText('Technology Landscape')).toBeInTheDocument()
    await expect(group.getByText('Package oea-starter-togaf-classic 1.2.0')).toBeInTheDocument()
    await expect(group.getByText('System-defined, read-only')).toBeInTheDocument()
    await expect(group.queryByRole('button', { name: 'Edit' })).toBeNull()
    await expect(group.queryByRole('button', { name: 'Delete' })).toBeNull()
    // the organization's viewpoint keeps its actions
    await expect(within(canvas.getByTestId('viewpoint-group-organization')).getByRole('button', { name: 'Edit' })).toBeInTheDocument()
  },
}

/** The dialog with the notation and the mapping of each selected type to an element of it. */
export const NotationMapping: Story = {
  ...page(ME_ARCHITECT),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'Edit' }))
    const body = within(canvasElement.ownerDocument.body)
    await expect(await body.findByRole('combobox', { name: 'Notation' })).toHaveTextContent('ArchiMate 3')
    const table = within(await body.findByTestId('viewpoint-mappings'))
    await expect(table.getByRole('combobox', { name: 'Element of Application Component' })).toHaveTextContent('Application Component')
    await expect(table.getByRole('combobox', { name: 'Element of Application Service' })).toHaveTextContent('None (generic)')
    await expect(table.getByRole('combobox', { name: 'Element of Data Flow' })).toHaveTextContent('None (generic)')
  },
}

/** Changing the notation clears the elements of the old one (US-091 AC3). */
export const NotationChange: Story = {
  ...page(ME_ARCHITECT),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'Edit' }))
    const body = within(canvasElement.ownerDocument.body)
    await userEvent.click(await body.findByRole('combobox', { name: 'Notation' }))
    await userEvent.click(await body.findByRole('option', { name: 'BPMN 2.0' }))
    const table = within(await body.findByTestId('viewpoint-mappings'))
    // the select closes and the dialog is hidden from assistive technology for a moment
    await expect(await table.findByRole('combobox', { name: 'Element of Application Component' })).toHaveTextContent('None (generic)')
    // the default size stays when the notation changes
    await expect(within(await body.findByTestId('viewpoint-sizes')).getByLabelText('Width (pt): Application Component')).toHaveValue(105)
  },
}

/** The default sizes in pt: width and height per entity type, a length per connection type, the defaults as placeholders. */
export const DefaultSizes: Story = {
  ...page(ME_ARCHITECT),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'Edit' }))
    const body = within(canvasElement.ownerDocument.body)
    const table = within(await body.findByTestId('viewpoint-sizes'))
    await expect(table.getByLabelText('Width (pt): Application Component')).toHaveValue(105)
    await expect(table.getByLabelText('Height (pt): Application Component')).toHaveValue(45)
    await expect(table.getByLabelText('Width (pt): Application Service')).toHaveAttribute('placeholder', '90')
    await expect(table.getByLabelText('Height (pt): Application Service')).toHaveAttribute('placeholder', '30')
    await expect(table.getByLabelText('Length (pt): Data Flow')).toHaveValue(120)
    // a width without a height is marked
    await userEvent.type(table.getByLabelText('Width (pt): Application Service'), '100')
    await expect(await body.findByText('Enter width and height together or leave both empty.')).toBeInTheDocument()
    await expect(body.getByRole('button', { name: 'Save' })).toBeDisabled()
  },
}

/** A mapping the server rejects is shown at the mapping. */
export const MappingRejected: Story = {
  render: () => ({
    components: { MetamodelPage },
    setup: () => {
      session.me = ME_ARCHITECT as unknown as Me
      session.loaded = true
      return { fetchFn: metamodelApi({ me: ME_ARCHITECT, rejectMappings: true }).fetch }
    },
    template: '<MetamodelPage section="viewpoints" :fetch-fn="fetchFn" />',
  }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'Edit' }))
    const body = within(canvasElement.ownerDocument.body)
    await userEvent.click(await body.findByRole('button', { name: 'Save' }))
    await expect(await body.findByText('The mapping does not fit the notation.')).toBeInTheDocument()
  },
}

/** Deleting a viewpoint that diagrams use warns with their number (US-093 AC1). */
export const DeleteWithDiagrams: Story = {
  ...page(ME_ARCHITECT, (api) => {
    api.state.viewpoints[0]!.diagramCount = 5
  }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'Delete' }))
    const body = within(canvasElement.ownerDocument.body)
    await expect(await body.findByText(/5 diagrams will be deleted with the viewpoint/)).toBeInTheDocument()
  },
}

/** Removing an allowed type from a viewpoint that diagrams use warns with the number of diagrams that get conflicts, without blocking (US-090 AC2). */
export const EditAffectsDiagrams: Story = {
  ...page(
    ME_ARCHITECT,
    (api) => {
      api.state.viewpoints[0]!.diagramCount = 5
    },
    { affectedCount: 3 },
  ),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'Edit' }))
    const body = within(canvasElement.ownerDocument.body)
    const metatypes = within(await body.findByTestId('viewpoint-metatypes'))
    await userEvent.click(metatypes.getByRole('checkbox', { name: /Application Service/ }))
    await expect(await body.findByText('3 diagrams affected – their shapes of removed types become conflicts')).toBeInTheDocument()
    await expect(body.getByRole('button', { name: 'Save' })).toBeEnabled()
  },
}

export const Reader: Story = {
  ...page(ME_READER),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('Application Landscape')).toBeInTheDocument()
    await expect(canvas.queryByRole('button', { name: 'New viewpoint' })).toBeNull()
  },
}

export const NewViewpoint: Story = {
  ...page(ME_ARCHITECT),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'New viewpoint' }))
    const body = within(canvasElement.ownerDocument.body)
    await userEvent.type(await body.findByTestId('viewpoint-name'), 'Integration View')
    await expect(body.getByText('Connection types')).toBeInTheDocument()
    await expect(body.getByRole('button', { name: 'Save' })).toBeDisabled()
  },
}

export const ChangedMeanwhile: Story = {
  ...page(ME_ARCHITECT),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'Edit' }))
    const body = within(canvasElement.ownerDocument.body)
    await userEvent.type(await body.findByTestId('viewpoint-description'), ' (draft)')
    await expect(body.getByRole('button', { name: 'Save' })).toBeEnabled()
  },
}

/** The global setting "Ask 'New parent?'" above the list; a holder of viewpoint:manage changes it, a reader sees it. */
export const DiagramSettings: Story = {
  ...page(ME_ARCHITECT),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const settings = within(await canvas.findByTestId('diagram-settings'))
    const toggle = await settings.findByRole('switch', { name: /New parent/ })
    await expect(toggle).toBeChecked()
    await userEvent.click(toggle)
    await expect(await settings.findByText('Setting saved.')).toBeInTheDocument()
    await expect(toggle).not.toBeChecked()
  },
}

/** A reader sees the value of the setting as text, without a switch. */
export const DiagramSettingsReadOnly: Story = {
  ...page(ME_READER),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const settings = within(await canvas.findByTestId('diagram-settings'))
    await expect(await settings.findByText("Ask 'New parent?' when moving shapes: Yes")).toBeInTheDocument()
    await expect(settings.queryByRole('switch')).toBeNull()
  },
}

/** The field "Ask 'New parent?'" in the dialog of a viewpoint: the global setting, "Ask" or "Do not ask". */
export const AskNewParent: Story = {
  ...page(ME_ARCHITECT),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'Edit' }))
    const body = within(canvasElement.ownerDocument.body)
    await expect(await body.findByRole('combobox', { name: "Ask 'New parent?'" })).toHaveTextContent('Global setting')
  },
}

/**
 * "Course of new connections" (US-122): one field with the three courses, right-angled preselected; the list names the course of each
 * viewpoint, and a system-defined viewpoint shows it read-only.
 */
export const CourseOfNewConnections: Story = {
  ...page(ME_ARCHITECT),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const group = within(await canvas.findByTestId('viewpoint-group-organization'))
    await expect(group.getByText('Course of new connections: Right-angled')).toBeInTheDocument()
    await userEvent.click(await canvas.findByRole('button', { name: 'New viewpoint' }))
    const body = within(canvasElement.ownerDocument.body)
    const field = await body.findByRole('combobox', { name: 'Course of new connections' })
    await expect(field).toHaveTextContent('Right-angled')
    await userEvent.click(field)
    await expect((await body.findAllByRole('option')).map((option) => option.textContent?.trim())).toEqual(['Right-angled', 'Straight', 'Curved'])
  },
}

// US-079 (design D6 of us-079-viewpoint-exchange): the menu "Export" at each viewpoint and the dialog "Import viewpoint".
function exchangePreview(extra: Record<string, unknown> = {}, types: unknown[] = []) {
  const found = (id: string, name: string, isConnection = false) => ({
    id,
    name,
    isConnection,
    scope: 'organization',
    packageId: null,
    packageVersion: null,
    match: { id, name, missing: false, byName: false },
  })
  return {
    sourceInstance: 'acme-corp',
    exportedAt: '2026-12-30T10:00:00Z',
    oeaVersion: '1.0',
    viewpoint: {
      id: 'c0000000-0000-4000-8000-000000000001',
      name: 'Application Landscape',
      description: 'Applications and the data flows between them.',
      notation: 'archimate3',
      scope: 'organization',
      packageId: null,
      metatypeCount: 2,
      connectionTypeCount: 1,
      mappingCount: 1,
      sizeCount: 2,
    },
    importable: true,
    message: null,
    types: [found('t1', 'Application Component'), found('t2', 'Application Service'), found('t3', 'Data Flow', true), ...types],
    existing: null,
    suggestedName: null,
    ...extra,
  }
}

function exchange(preview: unknown): Story {
  return {
    render: () => ({
      components: { MetamodelPage },
      setup: () => {
        session.me = ME_ARCHITECT as Me
        session.loaded = true
        const api = metamodelApi({ me: ME_ARCHITECT })
        const fetchFn: typeof fetch = async (input, init) => {
          const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://fake')
          if (url.pathname.endsWith('/import/preview')) {
            return new Response(JSON.stringify(preview), { status: 200, headers: { 'Content-Type': 'application/json' } })
          }
          return api.fetch(input, init)
        }
        return { fetchFn }
      },
      template: '<MetamodelPage section="viewpoints" :fetch-fn="fetchFn" />',
    }),
  }
}

async function choosePreviewFile(canvasElement: HTMLElement) {
  const canvas = within(canvasElement)
  await userEvent.click(await canvas.findByRole('button', { name: 'Import viewpoint' }))
  const body = within(canvasElement.ownerDocument.body)
  await userEvent.upload(await body.findByTestId('viewpoint-import-file'), new File(['format: oea-viewpoint-export'], 'viewpoint.yaml'))
  await body.findByTestId('viewpoint-import-preview')
  return body
}

/** The menu "Export" of a viewpoint with YAML and JSON, at the viewpoints of packages as well. */
export const ExportMenu: Story = {
  ...page(ME_ARCHITECT),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const group = within(await canvas.findByTestId('viewpoint-group-organization'))
    // before the menu opens: an open menu hides the rest of the page from assistive technology
    await expect(within(canvas.getByTestId('viewpoint-group-system')).getAllByRole('button', { name: /^Export / }).length).toBeGreaterThan(0)
    await userEvent.click(group.getByRole('button', { name: 'Export Application Landscape' }))
    const body = within(canvasElement.ownerDocument.body)
    await expect(await body.findByRole('menuitem', { name: 'YAML' })).toBeInTheDocument()
    await expect(body.getByRole('menuitem', { name: 'JSON' })).toBeInTheDocument()
    await userEvent.keyboard('{Escape}')
    await waitFor(() => expect(body.queryByRole('menuitem')).toBeNull())
  },
}

/** The preview of a file whose viewpoint exists already: no choice preselected, the import disabled, another name prefilled. */
export const ImportConflict: Story = {
  ...exchange(
    exchangePreview({
      existing: {
        id: 'b0000000-0000-4000-8000-000000000001',
        name: 'Application Landscape',
        version: 1,
        packageId: null,
        diagramCount: 5,
        changedFields: ['description', 'metatypeIds'],
        overwritable: true,
        reason: null,
        message: null,
      },
      suggestedName: 'Application Landscape (2)',
    }),
  ),
  play: async ({ canvasElement }) => {
    const body = await choosePreviewFile(canvasElement)
    await expect(body.getByRole('button', { name: /^Import$/ })).toBeDisabled()
    await expect(body.getByText(/Its 5 diagrams stay/)).toBeInTheDocument()
    await userEvent.click(body.getByRole('radio', { name: /Import under another name/ }))
    await expect(body.getByRole('textbox', { name: /Name of the new viewpoint/ })).toHaveValue('Application Landscape (2)')
    await expect(body.getByRole('button', { name: /^Import$/ })).toBeEnabled()
  },
}

/** The preview of a file that uses types the instance lacks: they are listed with their packages, and the import is disabled. */
export const ImportMissingTypes: Story = {
  ...exchange(
    exchangePreview({ importable: false }, [
      {
        id: 't9',
        name: 'Pool',
        isConnection: false,
        scope: 'imported',
        packageId: 'oea-starter-bpmn',
        packageVersion: '1.2.0',
        match: { id: null, name: null, missing: true, byName: false },
      },
    ]),
  ),
  play: async ({ canvasElement }) => {
    const body = await choosePreviewFile(canvasElement)
    await expect(body.getByTestId('viewpoint-import-missing-note')).toHaveTextContent('Pool (oea-starter-bpmn 1.2.0)')
    await expect(body.getByRole('button', { name: /^Import$/ })).toBeDisabled()
  },
}
