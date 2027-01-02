import type { Meta, StoryObj } from '@storybook/vue3-vite'
import UCard from '@nuxt/ui/components/Card.vue'
import { expect, userEvent, waitFor, within } from 'storybook/test'
import { onBeforeMount, ref } from 'vue'
import DeleteDialog from '../features/metamodel/components/DeleteDialog.vue'
import MetatypeDialog from '../features/metamodel/components/MetatypeDialog.vue'
import { loadMetamodel, metatypeById } from '../features/metamodel/state/store'
import MetamodelPage from '../features/metamodel/pages/MetamodelPage.vue'
import { refreshSession } from '../shared/state/session'
import { IDS, ME_READER, metamodelApi } from '../test/metamodel'

// SCR-030 Metamodel configuration (UC-04, US-032, REQ-032; design D6 of
// scr-030-metamodel-configuration): the first story is the screen image, an administrator on the
// detail of an organization entity type, with its re-import setting and the setting of parallel
// changes in the baseline (US-044).
function page(section: string, id?: string, me?: unknown, locked = false, restrictedOwner = false): Story {
  return {
    render: () => ({
      components: { MetamodelPage },
      setup: () => ({ fetchFn: metamodelApi({ me, locked, restrictedOwner }).fetch, section, id }),
      template: '<MetamodelPage :section="section" :id="id" :fetch-fn="fetchFn" />',
    }),
  }
}

const meta: Meta<typeof MetamodelPage> = {
  title: 'Screens/SCR-030 Metamodel Configuration',
  component: MetamodelPage,
}

export default meta
type Story = StoryObj<typeof meta>

export const EntityTypeDetail: Story = page('metatypes', IDS.zone)

/** A connection that every entity of the type needs is added in the dialog (US-189 AC1, UC-04 A9). */
export const MandatoryConnectionDialog: Story = {
  ...page('metatypes', IDS.component),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const body = within(canvasElement.ownerDocument.body)
    await expect(await canvas.findByTestId('mandatory-connection-empty')).toBeInTheDocument()
    await userEvent.click(canvas.getByTestId('mandatory-connection-new'))
    await userEvent.click(await body.findByTestId('mandatory-connection-type'))
    await userEvent.click(await body.findByRole('option', { name: 'Data Flow → (outgoing)' }))
    // the closing list blocks the pointer until it is gone
    const closed = () => waitFor(() => expect(body.queryByRole('listbox')).not.toBeInTheDocument())
    await closed()
    await userEvent.click(body.getByTestId('mandatory-connection-other'))
    await userEvent.click(await body.findByRole('option', { name: 'Application Component' }))
    await closed()
    await userEvent.click(body.getByTestId('mandatory-connection-submit'))
    await expect(await canvas.findByText('The mandatory connection is saved.')).toBeInTheDocument()
    await expect(await canvas.findByTestId('mandatory-connection-row')).toHaveTextContent('Data Flow → (outgoing)')
  },
}

/** A reader with entity:read: everything visible, nothing changeable. */
export const Reader: Story = page('metatypes', IDS.component, ME_READER)

/** An imported entity type with a dated organization entry on a package mapping (ADR-049). */
export const ImportedEntityType: Story = page('metatypes', IDS.component)

/** A connection metatype with its allowed sources and targets (US-036). */
export const ConnectionType: Story = page('metatypes', IDS.dataFlow)

/** The organization model: which entity types play organizational unit, role and person, and which connections assign them (us-075-lane-assignments). */
export const OrganizationModel: Story = {
  ...page('organization'),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByRole('heading', { name: 'Organization model' })).toBeInTheDocument()
    await expect(await canvas.findByTestId('organization-part-orgUnit')).toBeInTheDocument()
    // the save is offered once a part changes
    await expect(await canvas.findByRole('button', { name: 'Save' })).toBeDisabled()
    await userEvent.click(canvas.getByTestId('organization-select-orgUnit'))
    await userEvent.click(await within(canvasElement.ownerDocument.body).findByRole('option', { name: 'Network Zone' }))
    await waitFor(() => expect(canvas.getByRole('button', { name: 'Save' })).toBeEnabled())
    await userEvent.click(canvas.getByRole('button', { name: 'Save' }))
    await expect(await canvas.findByText('The organization model is saved.')).toBeInTheDocument()
  },
}

/** The lineage model: which entity type plays the data object and which connections play flow, carries-data and the data associations (us-065-lineage-model-and-query). */
export const LineageModel: Story = {
  ...page('lineage'),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByRole('heading', { name: 'Lineage model' })).toBeInTheDocument()
    await expect(await canvas.findByTestId('lineage-part-dataObject')).toBeInTheDocument()
    await expect(await canvas.findByRole('button', { name: 'Save' })).toBeDisabled()
    await userEvent.click(canvas.getByTestId('lineage-select-dataObject'))
    await userEvent.click(await within(canvasElement.ownerDocument.body).findByRole('option', { name: 'Network Zone' }))
    await waitFor(() => expect(canvas.getByRole('button', { name: 'Save' })).toBeEnabled())
    await userEvent.click(canvas.getByRole('button', { name: 'Save' }))
    await expect(await canvas.findByText('The lineage model is saved.')).toBeInTheDocument()
  },
}

/** The continuum model: which entity types play the ABB and the SBB, which connections refine, implement, instantiate and conform, and which properties and values play the continuum level, the industry and the governance status (us-107-continuum-building-blocks). */
export const ContinuumModel: Story = {
  ...page('continuum'),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByRole('heading', { name: 'Continuum model' })).toBeInTheDocument()
    await expect(await canvas.findByTestId('continuum-part-abb')).toBeInTheDocument()
    await expect(await canvas.findByRole('button', { name: 'Save' })).toBeDisabled()
    await userEvent.click(canvas.getByTestId('continuum-select-sbb'))
    await userEvent.click(await within(canvasElement.ownerDocument.body).findByRole('option', { name: 'Network Zone' }))
    await waitFor(() => expect(canvas.getByRole('button', { name: 'Save' })).toBeEnabled())
    await userEvent.click(canvas.getByRole('button', { name: 'Save' }))
    await expect(await canvas.findByText('The continuum model is saved.')).toBeInTheDocument()
  },
}

/** A reader sees the continuum parts and cannot change them. */
export const ContinuumModelReader: Story = {
  ...page('continuum', undefined, ME_READER),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('continuum-value-abb')).toHaveTextContent('Not set')
    await expect(canvas.queryByRole('button', { name: 'Save' })).toBeNull()
  },
}

/** A reader sees the lineage parts and cannot change them. */
export const LineageModelReader: Story = {
  ...page('lineage', undefined, ME_READER),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('lineage-value-dataObject')).toHaveTextContent('Not set')
    await expect(canvas.queryByRole('button', { name: 'Save' })).toBeNull()
  },
}

/** A reader sees the parts and cannot change them. */
export const OrganizationModelReader: Story = {
  ...page('organization', undefined, ME_READER),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('organization-value-orgUnit')).toHaveTextContent('Not set')
    await expect(canvas.queryByRole('button', { name: 'Save' })).toBeNull()
  },
}

export const Properties: Story = page('properties')

/** A role-restricted property: the badge "Restricted", changed only on SCR-032 (us-124-property-visibility). */
export const RestrictedProperty: Story = {
  ...page('properties', undefined, undefined, false, true),
  play: async ({ canvasElement }) => {
    await expect(await within(canvasElement).findByText('Restricted')).toBeInTheDocument()
  },
}

export const Translations: Story = page('translations')

/** The tab "Export": everything and YAML are preselected; the button downloads the file and names it (us-078-metamodel-export). */
export const Export: Story = {
  ...page('export'),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByRole('radio', { name: /Everything/ })).toBeChecked()
    await expect(canvas.getByRole('radio', { name: /YAML/ })).toBeChecked()
    await userEvent.click(canvas.getByRole('radio', { name: /Own content only/ }))
    await userEvent.click(canvas.getByRole('radio', { name: /JSON/ }))
    await userEvent.click(canvas.getByRole('button', { name: 'Export metamodel' }))
    await waitFor(() => expect(canvas.getByText('Exported as oea-metamodel-acme-corp-2026-12-29.json.')).toBeInTheDocument())
  },
}

/** The tab "Import": every status of the preview, a package that deletes data, the confirmation and the result (us-033-metamodel-file-import). */
export const Import: Story = {
  ...page('import'),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const input = await canvas.findByLabelText('Metamodel file')
    await userEvent.upload(input, new File(['format: oea-metamodel-export'], 'metamodel.yaml'))
    await expect(await canvas.findByText('3 new, 2 changed, 1 unchanged, 1 not importable')).toBeInTheDocument()
    // the status is written out next to its icon
    for (const status of ['New', 'Changed', 'Unchanged', 'Not importable']) {
      await expect(canvas.getAllByText(status).length).toBeGreaterThan(0)
    }
    await expect(canvas.getByText(/Version 1.0.0 replaces version 1.1.0/)).toBeInTheDocument()
    // choosing an entry chooses what it needs; the status line says so
    await userEvent.click(canvas.getByRole('checkbox', { name: 'Cost centre' }))
    await expect(canvas.getByRole('checkbox', { name: 'SaaS Application' })).not.toBeChecked()
    await userEvent.click(canvas.getByRole('checkbox', { name: 'SaaS Application' }))
    await expect(canvas.getByRole('checkbox', { name: 'Cost centre' })).toBeChecked()
    await expect(canvas.getByRole('status')).toHaveTextContent('Cost centre was chosen as well')
    await userEvent.click(canvas.getByRole('button', { name: 'Import 4 entries' }))
    // the package deletes data: the dialog names the numbers
    const body = within(canvasElement.ownerDocument.body)
    const dialog = within(await body.findByRole('dialog', { name: 'Delete data with this import?' }))
    await expect(await dialog.findByText('The values of 12 entities are deleted.')).toBeInTheDocument()
    await userEvent.click(body.getByRole('button', { name: 'Import and delete' }))
    await waitFor(() => expect(canvas.getByText('The entries were imported')).toBeInTheDocument())
  },
}

/** The starter packages shipped with OEA: TOGAF is imported, BPMN can be imported next to it (us-074-bpmn-process-diagrams). */
export const StarterPackages: Story = {
  ...page('starter'),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('BPMN 2.0 process modeling')).toBeInTheDocument()
    await expect(canvas.getByText('Imported')).toBeInTheDocument()
    await userEvent.click(canvas.getByRole('button', { name: 'Import: BPMN 2.0 process modeling' }))
    const body = within(canvasElement.ownerDocument.body)
    await expect(await body.findByText('Import BPMN 2.0 process modeling?')).toBeInTheDocument()
    await userEvent.click(body.getByRole('button', { name: 'Import' }))
    await waitFor(() => expect(canvas.getByText(/imported: 42 elements created/)).toBeInTheDocument())
  },
}

/** A package that is imported in an older version offers "Update to 1.1.0" (us-083-bpmn-data-objects). */
export const StarterPackageUpdate: Story = {
  render: () => ({
    components: { MetamodelPage },
    setup: () => ({ fetchFn: metamodelApi({ bpmnImportedVersion: '1.0.0' }).fetch }),
    template: '<MetamodelPage section="starter" :fetch-fn="fetchFn" />',
  }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('Imported version 1.0.0')).toBeInTheDocument()
    await userEvent.click(canvas.getByRole('button', { name: 'Update to 1.1.0: BPMN 2.0 process modeling' }))
    const body = within(canvasElement.ownerDocument.body)
    await expect(await body.findByText('Update BPMN 2.0 process modeling to 1.1.0?')).toBeInTheDocument()
    await userEvent.click(body.getByRole('button', { name: 'Update to 1.1.0' }))
    await waitFor(() => expect(canvas.getByText('Imported version 1.1.0')).toBeInTheDocument())
    await expect(canvas.queryByRole('button', { name: /^Update to/ })).toBeNull()
  },
}

/** The architecture layers: the layers of the starter package and one of the organization (change s17-architecture-layers). */
export const Layers: Story = {
  ...page('layers'),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('Strategy')).toBeInTheDocument()
    await expect(canvas.getAllByTestId('layer-row')).toHaveLength(4)
    // only the layer of the organization has actions
    await expect(canvas.getAllByTestId('layer-edit')).toHaveLength(1)
  },
}

/** A reader sees the layers and their entity types, nothing changeable. */
export const LayersReader: Story = {
  ...page('layers', undefined, ME_READER),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('Strategy')).toBeInTheDocument()
    // the notice of a reader appears once the session of the reader is loaded
    await expect(await canvas.findByText(/Changes need the metamodel administrator role/)).toBeInTheDocument()
    await expect(canvas.queryByTestId('layer-new')).toBeNull()
  },
}

/** The document collections: Arc42 for application components, one with documentation (delete disabled) and the chapter dialog (us-070-document-collections). */
export const DocumentCollections: Story = {
  ...page('collections'),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('Arc42 Standard')).toBeInTheDocument()
    await expect(canvas.getAllByTestId('collection-row')).toHaveLength(2)
    // a collection with documentation can only be archived
    const deletes = await canvas.findAllByTestId('collection-delete')
    await expect(deletes[0]).toBeEnabled()
    await expect(deletes[1]).toBeDisabled()
    await expect(canvas.getByTestId('collection-delete-hint')).toHaveTextContent('3 entities have documentation')
    await userEvent.click(canvas.getAllByTestId('collection-edit')[0]!)
    const dialog = within(canvasElement.ownerDocument.body)
    await expect(await dialog.findAllByTestId('chapter-row')).toHaveLength(3)
    // Alt+ArrowUp moves the second chapter before the first
    const rows = dialog.getAllByTestId('chapter-row')
    rows[1]!.focus()
    await userEvent.keyboard('{Alt>}{ArrowUp}{/Alt}')
    await waitFor(() => expect((dialog.getAllByTestId('chapter-title')[0] as HTMLInputElement).value).toBe('Constraints'))
  },
}

/** A reader sees the collections and what they are offered for, and can show the archived ones. */
export const DocumentCollectionsReader: Story = {
  ...page('collections', undefined, ME_READER),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('Arc42 Standard')).toBeInTheDocument()
    await expect(await canvas.findByText(/Changes need the metamodel administrator role/)).toBeInTheDocument()
    for (const testId of ['collection-new', 'collection-import', 'collection-edit', 'collection-archive', 'collection-delete']) {
      await expect(canvas.queryByTestId(testId)).toBeNull()
    }
    await userEvent.click(canvas.getByTestId('collections-show-archived'))
    await expect(await canvas.findByText('Legacy documentation')).toBeInTheDocument()
  },
}

/** The warning of deleting a layer that entity types still have: the number of entity types (409 in-use). */
export const LayerInUse: Story = {
  render: () => ({
    components: { MetamodelPage },
    setup: () => {
      const api = metamodelApi()
      api.state.metatypes.find((metatype) => metatype.id === IDS.zone)!.architectureLayerId = IDS.layerStrategy
      return { fetchFn: api.fetch }
    },
    template: '<MetamodelPage section="layers" :fetch-fn="fetchFn" />',
  }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByTestId('layer-delete'))
    const dialog = within(canvasElement.ownerDocument.body)
    await userEvent.click(await dialog.findByTestId('delete-confirm'))
    await expect(await dialog.findByTestId('delete-failure')).toHaveTextContent('It is assigned to 1 entity type')
  },
}

/** The metamodel is locked (import-only, US-035): a notice and no changing actions. */
export const Locked: Story = {
  ...page('metatypes', IDS.zone, undefined, true),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('Metamodel locked')).toBeInTheDocument()
    await expect(canvas.queryByTestId('metatype-new')).toBeNull()
  },
}

/**
 * The setting "Show parallel changes in the baseline" of an imported entity type, switched on
 * while the metamodel is locked (US-044; design D4 of us-044-conflict-warning).
 */
export const ParallelChanges: Story = {
  ...page('metatypes', IDS.component, undefined, true),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const toggle = await canvas.findByRole('switch', { name: 'Show parallel changes in the baseline' })
    await expect(toggle).toHaveAttribute('aria-checked', 'false')
    await userEvent.click(toggle)
    await waitFor(() =>
      expect(canvas.getByRole('switch', { name: 'Show parallel changes in the baseline' })).toHaveAttribute('aria-checked', 'true'),
    )
  },
}

/** Who changed the metamodel: two administrators, an import batch and the system (US-034). */
export const Changes: Story = {
  ...page('changes'),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('Legacy Zone')).toBeInTheDocument()
    await expect(canvas.getAllByText('Import batch').length).toBeGreaterThan(0)
  },
}

/** The settings with the lock switch and the global re-import setting. */
export const Settings: Story = page('settings')

/** Someone else changed the entity type meanwhile: warning with the current state (UC-04 A5). */
export const Collision: Story = {
  render: () => ({
    components: { MetatypeDialog, UCard },
    setup: () => {
      const api = metamodelApi()
      const ready = ref(false)
      onBeforeMount(async () => {
        await refreshSession(api.fetch)
        await loadMetamodel(api.fetch)
        api.changeElsewhere(IDS.zone, 'NET')
        ready.value = true
      })
      return { fetchFn: api.fetch, ready, metatype: () => metatypeById(IDS.zone) }
    },
    template: `
      <div class="flex min-h-screen items-start justify-center bg-elevated/50 p-8">
        <UCard class="w-full max-w-lg">
          <template #header><h2 class="text-lg font-semibold text-highlighted">Edit entity type</h2></template>
          <MetatypeDialog v-if="ready" :metatype="metatype()" :fetch-fn="fetchFn" />
        </UCard>
      </div>`,
  }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const abbreviation = await canvas.findByLabelText(/Abbreviation/)
    await userEvent.clear(abbreviation)
    await userEvent.type(abbreviation, 'ZN')
    await userEvent.click(canvas.getByRole('button', { name: 'Save' }))
    await expect(await canvas.findByText('Changed by someone else meanwhile')).toBeInTheDocument()
    await expect(canvas.getByTestId('collision-abbreviation')).toHaveTextContent('NET')
  },
}

/** The field "Layer" of the entity type dialog, with the layers of the instance and "No layer". */
export const LayerSelect: Story = {
  render: () => ({
    components: { MetatypeDialog, UCard },
    setup: () => {
      const api = metamodelApi()
      const ready = ref(false)
      onBeforeMount(async () => {
        await refreshSession(api.fetch)
        await loadMetamodel(api.fetch)
        ready.value = true
      })
      return { fetchFn: api.fetch, ready, metatype: () => ({ ...metatypeById(IDS.zone)!, architectureLayerId: IDS.layerStrategy }) }
    },
    template: `
      <div class="flex min-h-screen items-start justify-center bg-elevated/50 p-8">
        <UCard class="w-full max-w-lg">
          <template #header><h2 class="text-lg font-semibold text-highlighted">Edit entity type</h2></template>
          <MetatypeDialog v-if="ready" :metatype="metatype()" :fetch-fn="fetchFn" />
        </UCard>
      </div>`,
  }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const layer = await canvas.findByTestId('metatype-layer')
    await expect(layer).toHaveTextContent('Strategy')
  },
}

/** The switch "Composition" of a connection metatype: the type of the automatic connection of the hierarchy (US-135). */
export const CompositionSwitch: Story = {
  render: () => ({
    components: { MetatypeDialog, UCard },
    setup: () => {
      const api = metamodelApi()
      const ready = ref(false)
      onBeforeMount(async () => {
        await refreshSession(api.fetch)
        await loadMetamodel(api.fetch)
        ready.value = true
      })
      return { fetchFn: api.fetch, ready, metatype: () => metatypeById(IDS.dataFlow) }
    },
    template: `
      <div class="flex min-h-screen items-start justify-center bg-elevated/50 p-8">
        <UCard class="w-full max-w-lg">
          <template #header><h2 class="text-lg font-semibold text-highlighted">Edit connection type</h2></template>
          <MetatypeDialog v-if="ready" :metatype="metatype()" :fetch-fn="fetchFn" />
        </UCard>
      </div>`,
  }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const composition = await canvas.findByRole('switch', { name: 'Composition' })
    await expect(composition).toHaveAttribute('aria-checked', 'false')
    await userEvent.click(composition)
    await expect(composition).toHaveAttribute('aria-checked', 'true')
  },
}

// removing a mapping that active solutions use asks per solution: apply there, or keep a
// snapshot until the go-live (US-154 AC1; design D12 of us-153-open-issues)
export const SolutionDecisions: Story = {
  render: () => ({
    components: { DeleteDialog },
    setup: () => ({
      run: async (_version: number | undefined, decisions: unknown[]) =>
        decisions.length > 0
          ? { ok: true, value: undefined }
          : {
              ok: false,
              rejection: {
                status: 409,
                problemType: 'solution-decision-required',
                invalidFields: [],
                solutions: [
                  {
                    id: '5d000000-0000-4000-8000-000000000001',
                    name: 'CRM Replacement',
                    status: 'draft',
                    deltaValues: 2,
                    extensionMetatypes: 0,
                    properties: [{ metatypeId: IDS.component, propertyDefId: IDS.owner, label: 'Cost Center', enumValue: null }],
                  },
                  {
                    id: '5d000000-0000-4000-8000-000000000002',
                    name: 'Cloud Migration',
                    status: 'in-progress',
                    deltaValues: 0,
                    extensionMetatypes: 1,
                    properties: [{ metatypeId: IDS.component, propertyDefId: IDS.owner, label: 'Cost Center', enumValue: null }],
                  },
                ],
              },
            },
    }),
    template: `
      <DeleteDialog
        :open="true"
        title="Remove the mapping"
        description="Cost Center is removed from Application Component."
        :version="1"
        :run="run"
      />`,
  }),
  play: async ({ canvasElement }) => {
    const body = within(canvasElement.ownerDocument.body)
    await userEvent.click(await body.findByRole('button', { name: 'Delete' }))
    await expect(await body.findByText('Active solutions use these values')).toBeInTheDocument()
    await expect(body.getByRole('button', { name: 'Delete' })).toBeDisabled()
  },
}

// the solutions that target a plateau are asked once per plateau (US-156; design D6 of
// us-084-plateaus)
export const SolutionDecisionsByPlateau: Story = {
  render: () => ({
    components: { DeleteDialog },
    setup: () => {
      const affected = (id: string, name: string, plateau: { id: string; name: string } | null) => ({
        id,
        name,
        status: 'draft',
        plateau,
        deltaValues: 1,
        extensionMetatypes: 0,
        properties: [{ metatypeId: IDS.component, propertyDefId: IDS.owner, label: 'Cost Center', enumValue: null }],
      })
      const target = { id: 'b1000000-0000-4000-8000-000000000002', name: 'Target Cloud Migration 2027' }
      return {
        run: async (_version: number | undefined, decisions: unknown[]) =>
          decisions.length > 0
            ? { ok: true, value: undefined }
            : {
                ok: false,
                rejection: {
                  status: 409,
                  problemType: 'solution-decision-required',
                  invalidFields: [],
                  solutions: [
                    affected('5d000000-0000-4000-8000-000000000001', 'CRM Replacement', target),
                    affected('5d000000-0000-4000-8000-000000000002', 'ERP Extension', target),
                    affected('5d000000-0000-4000-8000-000000000003', 'Website Relaunch', null),
                  ],
                },
              },
      }
    },
    template: `
      <DeleteDialog
        :open="true"
        title="Remove the mapping"
        description="Cost Center is removed from Application Component."
        :version="1"
        :run="run"
      />`,
  }),
  play: async ({ canvasElement }) => {
    const body = within(canvasElement.ownerDocument.body)
    await userEvent.click(await body.findByRole('button', { name: 'Delete' }))
    await expect(await body.findByText('Plateau Target Cloud Migration 2027')).toBeInTheDocument()
    await expect(body.getByText(/Applies to all its solutions: CRM Replacement, ERP Extension/)).toBeInTheDocument()
    await expect(body.getByText('Website Relaunch')).toBeInTheDocument()
  },
}

/** The seven parts of patterns and reference architectures in the groups "Patterns and reference architectures" and "Governance", with the hint on blueprints (us-109-patterns-reference-architectures). */
export const ContinuumModelPatterns: Story = {
  ...page('continuum'),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('continuum-group-patterns')).toBeInTheDocument()
    await expect(canvas.getByTestId('continuum-select-referenceArchitecture')).toBeInTheDocument()
    await expect(canvas.getByTestId('continuum-select-approvedStatus')).toBeInTheDocument()
    await expect(canvas.getByTestId('continuum-approved-hint')).toHaveTextContent('blueprint')
  },
}

/** The select "Value of a deprecated SBB" below the prohibited value in the group "Governance" (us-118-abb-coverage D5, US-119). */
export const ContinuumModelDeprecated: Story = {
  ...page('continuum'),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const part = await canvas.findByTestId('continuum-part-deprecatedStatus')
    await expect(part).toHaveTextContent('Value of a deprecated SBB')
    await expect(canvas.getByTestId('continuum-select-deprecatedStatus')).toBeInTheDocument()
  },
}
