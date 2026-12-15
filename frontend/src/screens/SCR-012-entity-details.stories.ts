import type { Meta, StoryObj } from '@storybook/vue3-vite'
import { expect, userEvent, waitFor, within } from 'storybook/test'
import { onBeforeMount } from 'vue'
import EntityDetailsModal from '../features/entity/components/EntityDetailsModal.vue'
import EntityName from '../shared/components/EntityName.vue'
import { documentationApi, DOC_ENTITY, ME_DOC_WRITER, OFFERED_COLLECTION } from '../test/documentation'
import { detailsState } from '../shared/state/entityDetails'
import {
  BILLING,
  CRM,
  connection,
  DWH,
  entityViewApi,
  flowDetails,
  SAP,
  SAP_TO_DWH,
  sapDetails,
  solutionDetails,
  SOLUTION_ID,
  TYPE_FLOW,
  usage,
} from '../test/entityDetails'

// SCR-012 Entity details (owner decision 2026-11-28, UC-06, REQ-160; design D2 and D5 of us-066-lineage-view): a large modal
// over the current view that "Show details" opens by a right click on an entity name. It shows the values, the connections
// per connection type and direction, the diagrams that show the entity, the lineage and the history; opened from a
// solution it shows the entity in the state of the solution (docs/screens/SCREENS.md). The first story is the screen image.
const meta: Meta<typeof EntityDetailsModal> = {
  title: 'Screens/SCR-012 Entity details',
  component: EntityDetailsModal,
}

export default meta
type Story = StoryObj<typeof meta>

const documentation = documentationApi({
  me: ME_DOC_WRITER,
  offered: [{ collectionId: OFFERED_COLLECTION, name: 'Security Review', templateCount: 8 }],
}).fetch
const FLOWS = [connection(211, BILLING, 'Billing'), connection(212, CRM, 'CRM'), connection(213, DWH, 'DWH')]

function api(overrides: Parameters<typeof entityViewApi>[0] = {}) {
  return entityViewApi({
    details: { [SAP]: sapDetails(), [DWH]: sapDetails({ id: DWH, name: 'DWH', description: 'The data warehouse', properties: [], connectionCounts: [], diagramCount: 0 }), [SAP_TO_DWH]: flowDetails() },
    connections: { [`${SAP}|${TYPE_FLOW.id}|outgoing`]: FLOWS },
    usages: { [SAP]: [usage('Landscape', 2, 'd1000000-0000-4000-8000-0000000000f1'), usage('Order process', 1, 'd1000000-0000-4000-8000-0000000000f2')] },
    ...overrides,
  })
}

const details = api()

/** A list with one entity name under the modal: the stories open the modal from it, as the lists of the work area do. */
function host(fetchFn: typeof fetch, names: { id: number; name: string; connection?: boolean; solution?: { id: string; name: string } }[]) {
  return () => ({
    components: { EntityName },
    setup() {
      onBeforeMount(() => {
        detailsState.fetchFn = fetchFn
      })
      return { names }
    },
    template: `<ul class="flex flex-col gap-2 p-6">
      <li v-for="entry in names" :key="entry.id"><EntityName :entity-id="entry.id" :name="entry.name" :connection="entry.connection" :solution="entry.solution" /></li>
    </ul>`,
  })
}

async function open(canvasElement: HTMLElement, name: string) {
  const target = [...canvasElement.querySelectorAll<HTMLElement>('[data-testid="entity-name"]')].find((element) => element.textContent?.trim() === name)!
  // a real right click: the pointer events and the context menu event of the browser
  await userEvent.pointer({ keys: '[MouseRight]', target })
  const body = within(canvasElement.ownerDocument.body)
  await userEvent.click(await body.findByRole('menuitem', { name: 'Show details' }))
  return within(await body.findByRole('dialog'))
}

/** "SAP ERP": the values, "Restricted" for a value the reader may not read, and the tabs. */
export const EntityDetails: Story = {
  render: host(api(), [{ id: SAP, name: 'SAP ERP' }]),
  play: async ({ canvasElement }) => {
    const dialog = await open(canvasElement, 'SAP ERP')
    await expect(await dialog.findByTestId('details-value-Owner')).toHaveTextContent('Finance')
    await expect(dialog.getByTestId('details-value-Cost center')).toHaveTextContent('Restricted')
    await expect(dialog.getAllByRole('tab').map((tab) => tab.textContent?.trim())).toEqual(['Overview', 'Connections', 'Diagrams', 'Lineage', 'History'])
    // the connections per type and direction, and a name inside opens its details with "Back"
    await userEvent.click(dialog.getByRole('tab', { name: 'Connections' }))
    await userEvent.click(await dialog.findByRole('button', { name: /Data Flow – outgoing \(3\)/ }))
    await expect(await dialog.findAllByTestId('details-connection')).toHaveLength(3)
    await userEvent.click(dialog.getAllByTestId('details-connection-end')[2]!)
    await expect(await dialog.findByText('The data warehouse')).toBeInTheDocument()
    await userEvent.click(dialog.getByTestId('details-back'))
    await expect(await dialog.findByTestId('details-value-Owner')).toBeInTheDocument()
    await userEvent.click(dialog.getByRole('tab', { name: 'Diagrams' }))
    await expect(await dialog.findByRole('button', { name: 'Landscape' })).toBeInTheDocument()
    // the screen image shows the overview
    await userEvent.click(dialog.getByRole('tab', { name: 'Overview' }))
    await expect(await dialog.findByTestId('details-value-Owner')).toBeInTheDocument()
  },
}

/** The tab "Documentation" (us-071-entity-documentation): the documents with their progress and the collections offered for the entity. */
export const EntityDetailsDocumentation: Story = {
  render: host(
    ((input: RequestInfo | URL, init?: RequestInit) => {
      const path = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost').pathname
      return path.includes('/documentation') || path === `/api/v1/entities/${DOC_ENTITY}/details` ? documentation(input, init) : details(input, init)
    }) as typeof fetch,
    [{ id: CRM, name: 'CRM' }],
  ),
  play: async ({ canvasElement }) => {
    const dialog = await open(canvasElement, 'CRM')
    await expect(await dialog.findByRole('tab', { name: 'Documentation' })).toBeInTheDocument()
    await userEvent.click(dialog.getByRole('tab', { name: 'Documentation' }))
    await expect(await dialog.findByTestId('details-document-progress')).toHaveTextContent('2 / 5 written')
    await expect(dialog.getByTestId('details-offered')).toHaveTextContent('Security Review')
  },
}

/** A connection: its source and target, and no tab "Lineage". */
export const EntityDetailsConnection: Story = {
  render: host(api(), [{ id: SAP_TO_DWH, name: 'SAP ERP → DWH', connection: true }]),
  play: async ({ canvasElement }) => {
    const dialog = await open(canvasElement, 'SAP ERP → DWH')
    await expect(await dialog.findByTestId('details-source')).toHaveTextContent('SAP ERP')
    await expect(dialog.getByTestId('details-target')).toHaveTextContent('DWH')
    await expect(dialog.getAllByRole('tab').map((tab) => tab.textContent?.trim())).toEqual(['Overview', 'Connections', 'Diagrams', 'History'])
  },
}

/** "HR Portal" uses the prohibited product "Oracle 11g": the notice "Product in use is prohibited – migration required" with the product (US-108 AC2). */
export const EntityDetailsProhibitedProduct: Story = {
  render: host(
    api({
      details: {
        [SAP]: sapDetails({
          name: 'HR Portal',
          prohibitedProducts: [{ id: 9, name: 'Oracle 11g', metatype: { id: 'c1000000-0000-4000-8000-0000000000e1', name: 'Solution Building Block', abbreviation: 'SBB' } }],
          prohibitedProductCount: 1,
        }),
      },
    }),
    [{ id: SAP, name: 'HR Portal' }],
  ),
  play: async ({ canvasElement }) => {
    const dialog = await open(canvasElement, 'HR Portal')
    await expect(await dialog.findByTestId('prohibited-notice')).toHaveTextContent('Product in use is prohibited – migration required')
    await expect(dialog.getByTestId('prohibited-products')).toHaveTextContent('Oracle 11g')
  },
}

/** "HR Portal" is classified in "Database" but implemented by a block that is not a standard of the category: the notice "Deviates from the Technical Reference Model" with the category (US-117). */
export const EntityDetailsTrmDeviation: Story = {
  render: host(
    api({ details: { [SAP]: sapDetails({ name: 'HR Portal', trmDeviation: { categories: [{ id: 101, name: 'Database', metatype: { id: 'c1000000-0000-4000-8000-0000000000e2', name: 'TRM Category', abbreviation: 'TRM' } }], categoryCount: 1 } }) } }),
    [{ id: SAP, name: 'HR Portal' }],
  ),
  play: async ({ canvasElement }) => {
    const dialog = await open(canvasElement, 'HR Portal')
    await expect(await dialog.findByTestId('trm-deviation-notice')).toBeInTheDocument()
    await expect(dialog.getByTestId('trm-deviation-categories')).toHaveTextContent('Database')
  },
}

/** An SBB without an implemented ABB: the permanent warning "SBB without ABB reference is only a product catalog entry" (US-108 AC3). */
export const EntityDetailsSbbWithoutAbb: Story = {
  render: host(api({ details: { [SAP]: sapDetails({ name: 'Legacy FTP Server', withoutAbbReference: true }) } }), [{ id: SAP, name: 'Legacy FTP Server' }]),
  play: async ({ canvasElement }) => {
    const dialog = await open(canvasElement, 'Legacy FTP Server')
    await expect(await dialog.findByTestId('without-abb-warning')).toHaveTextContent('SBB without ABB reference is only a product catalog entry')
  },
}

/** An imported entity: the badge "Imported – TOGAF 10 TRM" with the package version as its tooltip (US-111 AC2). */
export const EntityDetailsImported: Story = {
  render: host(
    api({ details: { [SAP]: sapDetails({ name: 'Identity Provider', sourcePackage: { packageId: 'togaf-10-trm', version: '10.0.0', name: 'TOGAF 10 TRM' } }) } }),
    [{ id: SAP, name: 'Identity Provider' }],
  ),
  play: async ({ canvasElement }) => {
    const dialog = await open(canvasElement, 'Identity Provider')
    await expect(await dialog.findByTestId('imported-badge')).toHaveTextContent('Imported – TOGAF 10 TRM')
    await expect(dialog.getByTestId('imported-badge')).toHaveAttribute('title', 'Package version 10.0.0')
  },
}

/** A deleted entity, read by a holder of `entity:restore`: marked with the time of its deletion. */
export const EntityDetailsDeleted: Story = {
  render: host(api({ details: { [SAP]: sapDetails({ deleted: true, deletedAt: '2026-11-20T10:00:00Z', missingMandatory: ['Owner'] }) } }), [{ id: SAP, name: 'SAP ERP' }]),
  play: async ({ canvasElement }) => {
    const dialog = await open(canvasElement, 'SAP ERP')
    await expect(await dialog.findByTestId('details-deleted')).toBeInTheDocument()
    await expect(dialog.getByTestId('details-incomplete')).toHaveTextContent('Owner')
  },
}

/** Opened from a solution: "Solution: CRM Replacement", "State of the solution", and the repository on the tabs without the changes. */
export const EntityDetailsSolution: Story = {
  render: host(
    api({
      solutionDetails: { [`e${SAP}`]: solutionDetails(), [`e${DWH}`]: solutionDetails({ id: DWH, name: 'Data Platform', lifecycle: 'active', connectionCounts: [] }) },
      connections: { [`${SAP}|${TYPE_FLOW.id}|outgoing`]: [connection(213, DWH, 'Data Platform', { lifecycle: 'retiring' })] },
    }),
    [{ id: SAP, name: 'ERP-Core', solution: { id: SOLUTION_ID, name: 'CRM Replacement' } }],
  ),
  play: async ({ canvasElement }) => {
    const dialog = await open(canvasElement, 'ERP-Core')
    await expect(await dialog.findByTestId('details-solution-badge')).toHaveTextContent('Solution: CRM Replacement')
    await expect(dialog.getByTestId('details-solution-state')).toHaveTextContent('State of the solution')
    await expect(dialog.getByTestId('details-lifecycle')).toHaveTextContent('Modified by the solution')
    await userEvent.click(dialog.getByRole('tab', { name: 'Lineage' }))
    await expect(await dialog.findByTestId('details-lineage-notice')).toHaveTextContent('Lineage of the repository; the changes of this solution are not applied')
    await userEvent.click(dialog.getByTestId('details-repository'))
    await waitFor(() => expect(dialog.queryByTestId('details-solution-badge')).toBeNull())
  },
}

/** A reference architecture without ABBs and patterns: the permanent warning "Reference architecture without ABBs and patterns is an empty blueprint" (US-110 AC2). */
export const EntityDetailsEmptyReferenceArchitecture: Story = {
  render: host(api({ details: { [SAP]: sapDetails({ name: 'Draft Platform', withoutComposition: true }) } }), [{ id: SAP, name: 'Draft Platform' }]),
  play: async ({ canvasElement }) => {
    const dialog = await open(canvasElement, 'Draft Platform')
    await expect(await dialog.findByTestId('without-composition-warning')).toHaveTextContent('Reference architecture without ABBs and patterns is an empty blueprint')
  },
}
