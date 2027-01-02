import type { Meta, StoryObj } from '@storybook/vue3-vite'
import { expect, userEvent, waitFor, within } from 'storybook/test'
import { onBeforeMount } from 'vue'
import { useRouter } from 'vue-router'
import CatalogPage from '../features/catalog/pages/CatalogPage.vue'
import CatalogsPage from '../features/catalog/pages/CatalogsPage.vue'
import { setLanguage } from '../i18n'
import { loadLabels } from '../i18n/labels'
import {
  ACTIVE_SYSTEMS,
  APPLICATION_WITH_DOMAIN,
  APPLICATIONS,
  CATALOG,
  CATALOGS,
  catalogApi,
  catalogUse,
  COMPACT_VIEW,
  FLOW_CATALOG,
  FLOWS,
  FULL_VIEW,
  INTERFACES_JOIN,
  LEGACY_CRM,
  manyApplications,
  METATYPES,
  METATYPES_WITH_FLOWS,
  SAP_ONLY,
  ME_ARCHITECT,
  ME_RESTORER,
  ME_VIEWER,
  STATUS_DEFINITION,
  VENDOR_DEFINITION,
  type Application,
} from '../test/catalogs'
import { routedFetch } from '../test/fetch'
import { clearTree } from '../shared/state/navigation'
import { showDetails } from '../test/showDetails'
import { navigationApi } from '../test/navigation'
import { emitLive, live } from '../shared/live/live'

// SCR-020 Catalog Browser (UC-06, US-046, US-049): a catalog with its entity table and the
// catalog overview (docs/screens/SCREENS.md). The first story is the screen image.
function overviewApi(me: unknown, catalogs: unknown[]): typeof fetch {
  return routedFetch({
    '/api/v1/me': { body: me },
    '/api/v1/catalogs': { body: catalogs },
    '/api/v1/metamodel/metatypes': { body: METATYPES },
  })
}

/** The catalog page with the applications; `query` is the view state in the URL (ADR-044). */
function catalog(
  applications: Application[],
  query: Record<string, string | string[]> = {},
  options: { catalog?: { id: string; [key: string]: unknown }; metatypes?: unknown[]; me?: unknown; staleOnce?: boolean; type?: unknown; rejectPatch?: NonNullable<Parameters<typeof catalogApi>[1]>['rejectPatch']; shownBy?: ReturnType<typeof catalogUse> } = {},
): Story {
  return {
    render: () => ({
      components: { CatalogPage },
      setup: () => {
        const router = useRouter()
        onBeforeMount(() => router.replace({ query }))
        return { fetchFn: catalogApi(applications, options), id: options.catalog?.id ?? CATALOG.id }
      },
      template: '<CatalogPage :id="id" :fetch-fn="fetchFn" />',
    }),
  }
}

const meta: Meta<typeof CatalogsPage> = {
  title: 'Screens/SCR-020 Catalog Browser',
  component: CatalogsPage,
}

export default meta
type Story = StoryObj<typeof meta>

export const CatalogTable: Story = catalog(APPLICATIONS)

export const SortedDescending: Story = catalog(APPLICATIONS, { sort: 'name:desc' })

export const SeveralPages: Story = catalog(manyApplications(120), { page: '1' })

export const SortByClicking: Story = {
  ...catalog(APPLICATIONS),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const name = await canvas.findByTestId('sort-name')
    await userEvent.click(name)
    await expect(await canvas.findByText('↑')).toBeInTheDocument()
    await userEvent.click(name)
    await expect(await canvas.findByText('↓')).toBeInTheDocument()
    const rows = canvasElement.querySelectorAll('[data-testid="catalog-table"] tbody tr')
    await expect(rows[0]?.textContent).toContain('Intranet')
  },
}

/** US-181: "Export as CSV" downloads the shown view; a status message names the file. */
export const ExportAsCsv: Story = {
  ...catalog(APPLICATIONS),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const original = HTMLAnchorElement.prototype.click
    HTMLAnchorElement.prototype.click = () => undefined
    try {
      await userEvent.click(await canvas.findByTestId('catalog-export-button'))
      await expect(await canvas.findByTestId('catalog-export-message')).toHaveTextContent('application-inventory-2026-12-30.csv')
    } finally {
      HTMLAnchorElement.prototype.click = original
    }
  },
}

export const EmptyCatalog: Story = catalog([])

// an entity with open issues of a solution is marked next to "History" (US-153 AC5)
export const OpenIssues: Story = {
  ...catalog(APPLICATIONS.map((application, index) => (index === 0 ? { ...application, openIssues: true } : application))),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByRole('img', { name: /Open issues/ })).toBeInTheDocument()
    await expect(canvas.getAllByRole('img', { name: /Open issues/ })).toHaveLength(1)
  },
}

// US-167: a change of another person appears highlighted without a reload, and the page says when live updates are interrupted
let liveFetch: typeof fetch = catalogApi(APPLICATIONS)
export const LiveUpdate: Story = {
  render: () => ({
    components: { CatalogPage },
    setup: () => {
      liveFetch = catalogApi(APPLICATIONS)
      live.interrupted = false
      return { fetchFn: ((input, init) => liveFetch(input, init)) as typeof fetch, id: CATALOG.id }
    },
    template: '<CatalogPage :id="id" :fetch-fn="fetchFn" />',
  }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await canvas.findByText('CRM System')
    liveFetch = catalogApi([...APPLICATIONS, { name: 'SAP S/4HANA', status: 'active' }])
    emitLive({ type: 'changes', entities: [{ id: 99, metatypeId: CATALOG.primaryMetatypeId }], catalogs: [], dashboards: [], solutions: [], all: false })
    const added = await canvas.findByText('SAP S/4HANA', undefined, { timeout: 3000 })
    await expect(added.closest('tr')?.classList.contains('oea-live-changed')).toBe(true)
  },
}

export const LiveInterrupted: Story = {
  ...catalog(APPLICATIONS),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await canvas.findByText('CRM System')
    live.interrupted = true
    try {
      await expect(await canvas.findByText('Live updates are interrupted')).toBeInTheDocument()
    } finally {
      live.interrupted = false
    }
  },
}

export const CatalogList: Story = { args: { fetchFn: overviewApi(ME_ARCHITECT, CATALOGS) } }

export const EmptyOverview: Story = { args: { fetchFn: overviewApi(ME_VIEWER, []) } }

// US-140 AC1: the catalog in German with the labels of the starter package
export const GermanLabels: Story = {
  render: () => ({
    components: { CatalogPage },
    setup: () => {
      const fetchFn = catalogApi(APPLICATIONS, { me: { ...ME_ARCHITECT, uiLanguage: 'de' } })
      setLanguage('de')
      void loadLabels('de', fetchFn)
      return { fetchFn, id: CATALOG.id }
    },
    template: '<CatalogPage :id="id" :fetch-fn="fetchFn" />',
  }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('Anwendungskomponente')).toBeInTheDocument()
    await expect(await canvas.findAllByText('Aktiv')).toHaveLength(2)
  },
}

// US-047: the dialog "Configure columns" with the status first under its own header
export const ColumnConfiguration: Story = {
  ...catalog(APPLICATIONS),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'Configure columns' }))
    const dialog = within(canvasElement.ownerDocument.body)
    await expect(await dialog.findByText('External ID')).toBeInTheDocument()
    await userEvent.click(dialog.getByRole('button', { name: 'Move Status up' }))
    await expect(dialog.getAllByTestId('column-name')[5]).toHaveTextContent('Status')
  },
}

/** The new row (US-069): Tab through the columns, the required fields in the panel, Enter saves and opens the next empty row. */
export const NewRow: Story = {
  ...catalog(APPLICATIONS, {}, { type: APPLICATION_WITH_DOMAIN }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const body = within(canvasElement.ownerDocument.body)
    await userEvent.click(await canvas.findByRole('button', { name: 'New entity: Application Component' }))
    const name = await canvas.findByTestId('new-entity-name')
    await waitFor(() => expect(name).toHaveFocus())
    await userEvent.type(name, 'Treasury')
    await userEvent.tab()
    await expect(canvas.getByTestId('new-cell-status')).toContainElement(canvasElement.ownerDocument.activeElement as HTMLElement)
    await userEvent.tab({ shift: true })
    await expect(name).toHaveFocus()
    await userEvent.keyboard('{Enter}')
    const panel = within(canvas.getByTestId('new-entity-panel'))
    const owner = within(panel.getByTestId('new-panel-field-Owner')).getByRole('textbox')
    await waitFor(() => expect(owner).toHaveFocus())
    await userEvent.type(owner, 'Maria')
    await userEvent.click(within(panel.getByTestId('new-panel-connection')).getByRole('button', { name: 'Belongs To → Domain' }))
    await userEvent.click(await body.findByRole('option', { name: 'Sales' }))
    await waitFor(() => expect(body.queryByRole('listbox')).toBeNull())
    await userEvent.click(name)
    await userEvent.keyboard('{Enter}')
    await expect(await canvas.findByText('“Treasury” was saved.')).toBeInTheDocument()
    await waitFor(() => expect(canvas.getByTestId('new-entity-name')).toHaveValue(''))
  },
}

/** Editing in the cells (US-190): arrow keys and F2, Tab to the next cell, a value of a list, and the reason of a cell that is locked. */
export const EditCells: Story = {
  ...catalog(APPLICATIONS, {}, { catalog: { ...CATALOG, columns: [{ field: 'name' }, { field: 'externalId' }, { propertyDefId: STATUS_DEFINITION.id }, { propertyDefId: VENDOR_DEFINITION.id }] } }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const body = within(canvasElement.ownerDocument.body)
    const name = (await canvas.findAllByTestId('entity-name')).find((element) => element.textContent === 'ERP')!
    name.focus()
    await userEvent.keyboard('{ArrowRight}{F2}')
    await expect(await canvas.findByText('The system sets this field; it cannot be changed here.')).toBeInTheDocument()
    await userEvent.keyboard('{ArrowRight}{Enter}')
    const status = await canvas.findByRole('combobox', { name: 'Status of ERP' })
    await waitFor(() => expect(status).toHaveFocus())
    await userEvent.keyboard('{Enter}')
    await waitFor(() => expect(body.getByRole('option', { name: 'active' })).toHaveFocus())
    await userEvent.keyboard('{ArrowUp}{Enter}')
    await waitFor(() => expect(body.queryByRole('listbox')).toBeNull())
    await expect(status).toHaveTextContent('planned')
    await waitFor(() => expect(status).toHaveFocus())
    await userEvent.tab()
    const vendor = await canvas.findByRole('textbox', { name: 'Vendor of ERP' })
    await waitFor(() => expect(vendor).toHaveFocus())
    await expect(canvas.getByText('Status of “ERP” was saved.')).toBeInTheDocument()
    await userEvent.keyboard('Oracle')
    await expect(vendor).toHaveValue('Oracle')
  },
}

/** A rejected cell keeps the input and names the reason (US-190). */
export const EditCellRejected: Story = {
  ...catalog(APPLICATIONS, {}, { rejectPatch: { status: 422, errors: [{ field: 'name', message: 'The name must not be blank', code: 'REQUIRED' }] } }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const name = (await canvas.findAllByTestId('entity-name')).find((element) => element.textContent === 'ERP')!
    name.focus()
    await userEvent.keyboard('{F2}')
    const input = await canvas.findByRole('textbox', { name: 'Name of ERP' })
    await waitFor(() => expect(input).toHaveFocus())
    await userEvent.clear(input)
    await userEvent.click(canvas.getByTestId('catalog-title'))
    await expect(await canvas.findByText('The name must not be blank')).toBeInTheDocument()
  },
}

/** A row with an existing name: it is saved only with "Create anyway". */
export const NewRowExistingName: Story = {
  ...catalog(APPLICATIONS),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'New entity: Application Component' }))
    await userEvent.type(await canvas.findByTestId('new-entity-name'), 'crm system{Enter}')
    await expect(await canvas.findByText(/has this name: CRM System/)).toBeInTheDocument()
    await expect(canvas.getByRole('button', { name: 'Create anyway' })).toBeInTheDocument()
  },
}

// A save of the columns for a catalog that someone else changed meanwhile (ADR-052): the dialog says so and offers "Reload".
export const StaleVersion: Story = {
  ...catalog(APPLICATIONS, {}, { staleOnce: true }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'Configure columns' }))
    const dialog = within(canvasElement.ownerDocument.body)
    await userEvent.click(await dialog.findByRole('button', { name: 'Move Status up' }))
    await userEvent.click(dialog.getByTestId('columns-save'))
    await expect(await dialog.findByTestId('stale-version-notice')).toHaveTextContent('Changed by someone else meanwhile')
    await expect(dialog.getByRole('button', { name: 'Reload' })).toBeInTheDocument()
  },
}

// US-047: a configured catalog with its own headers
export const ConfiguredColumns: Story = {
  render: () => ({
    components: { CatalogPage },
    setup: () => ({
      fetchFn: catalogApi(APPLICATIONS, {
        catalog: {
          ...CATALOG,
          columns: [
            { propertyDefId: STATUS_DEFINITION.id, displayLabel: 'Operational Status' },
            { field: 'name' },
            { propertyDefId: VENDOR_DEFINITION.id },
            { field: 'description' },
          ],
        },
      }),
      id: CATALOG.id,
    }),
    template: '<CatalogPage :id="id" :fetch-fn="fetchFn" />',
  }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('Operational Status')).toBeInTheDocument()
    await expect(await canvas.findByText('Salesforce')).toBeInTheDocument()
  },
}


// US-126: a column whose property the reader may not see, with a lock and empty cells
export const RestrictedColumn: Story = {
  render: () => ({
    components: { CatalogPage },
    setup: () => ({
      fetchFn: catalogApi(APPLICATIONS, {
        catalog: { ...CATALOG, columns: [{ field: 'name' }, { propertyDefId: VENDOR_DEFINITION.id }] },
        unreadable: ['vendor'],
      }),
      id: CATALOG.id,
    }),
    template: '<CatalogPage :id="id" :fetch-fn="fetchFn" />',
  }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('restricted-vendor')).toBeInTheDocument()
    await expect(canvas.queryByText('Salesforce')).toBeNull()
  },
}

// US-048: the dialog "Joins" with the join "Interfaces" and the steps of a new join
export const Joins: Story = {
  ...catalog(APPLICATIONS, {}, { catalog: { ...CATALOG, joinDefinitions: [INTERFACES_JOIN] } }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('REST API')).toBeInTheDocument()
    await userEvent.click(await canvas.findByRole('button', { name: 'Joins' }))
    const dialog = within(canvasElement.ownerDocument.body)
    await expect(await dialog.findByTestId('join-name')).toHaveTextContent('Interfaces')
    await userEvent.click(dialog.getByTestId('join-add'))
    await expect(await dialog.findByText('Step 1 of 4')).toBeInTheDocument()
  },
}

// US-050: the join "Interfaces" in rows mode, one row per interface
export const JoinRows: Story = {
  ...catalog(APPLICATIONS, { mode: `${INTERFACES_JOIN.id}:rows` }, { catalog: { ...CATALOG, joinDefinitions: [INTERFACES_JOIN] } }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('SFTP Export')).toBeInTheDocument()
    const rows = canvasElement.querySelectorAll('[data-testid="catalog-table"] tbody tr')
    await expect(rows).toHaveLength(4)
  },
}

// US-080: a catalog of information flows with the source and the target of each flow
export const ConnectionCatalog: Story = {
  ...catalog(FLOWS, {}, { catalog: FLOW_CATALOG, metatypes: METATYPES_WITH_FLOWS }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('Invoices')).toBeInTheDocument()
    await expect(canvas.getByTestId('sort-source.name')).toHaveTextContent('Source')
    await expect(canvas.getByTestId('sort-target.name')).toHaveTextContent('Target')
  },
}

// US-051: the filter bar with a filter on the status and one on a join column, combined with OR
export const Filters: Story = {
  ...catalog(
    APPLICATIONS,
    { filter: ['status:eq:planned', `${INTERFACES_JOIN.id}.protocol:eq:REST`], filterMode: 'or' },
    { catalog: { ...CATALOG, joinDefinitions: [INTERFACES_JOIN] } },
  ),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('Status equals planned')).toBeInTheDocument()
    await expect(canvas.getByText('Interfaces · Protocol equals REST')).toBeInTheDocument()
    const rows = canvasElement.querySelectorAll('[data-testid="catalog-table"] tbody tr')
    await expect(rows).toHaveLength(2)
    await userEvent.click(canvas.getByRole('button', { name: 'Add filter' }))
    await expect(await within(canvasElement.ownerDocument.body).findByTestId('filter-form')).toBeInTheDocument()
  },
}

// US-052: the quick selection of the saved filters, one of them no longer available
export const SavedFilters: Story = {
  ...catalog(APPLICATIONS, { filter: 'status:eq:active' }, { catalog: { ...CATALOG, savedFilters: [ACTIVE_SYSTEMS, SAP_ONLY] } }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('Status equals active')).toBeInTheDocument()
    await userEvent.click(canvas.getByRole('button', { name: 'Save filter' }))
    const dialog = within(canvasElement.ownerDocument.body)
    await expect(await dialog.findByTestId('filter-save-form')).toBeInTheDocument()
  },
}

// US-053: the default view "Compact view" applied on opening, with the view selection
export const Views: Story = {
  ...catalog(APPLICATIONS, {}, { catalog: { ...CATALOG, savedViews: [{ ...COMPACT_VIEW, isDefault: true }, FULL_VIEW] } }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('Status equals active')).toBeInTheDocument()
    const rows = canvasElement.querySelectorAll('[data-testid="catalog-table"] tbody tr')
    await expect(rows).toHaveLength(2)
    await userEvent.click(canvas.getByRole('button', { name: 'Views' }))
    await expect(await within(canvasElement.ownerDocument.body).findByText('Make default')).toBeInTheDocument()
  },
}

// US-053: "Save view" with the columns of the table, filters, join modes and sort
export const SaveView: Story = {
  ...catalog(APPLICATIONS, { filter: 'status:eq:active', sort: 'name:desc' }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'Save view' }))
    const dialog = within(canvasElement.ownerDocument.body)
    await expect(await dialog.findByTestId('view-save-form')).toBeInTheDocument()
    await expect(dialog.getAllByTestId('view-column')).toHaveLength(2)
  },
}


/** "Place in navigation" (US-054): the folders as paths and the display label. */
export const PlaceInNavigation: Story = {
  render: () => ({
    components: { CatalogPage },
    setup: () => {
      clearTree()
      return { fetchFn: navigationApi({ fallback: catalogApi(APPLICATIONS) }), id: CATALOG.id }
    },
    template: '<CatalogPage :id="id" :fetch-fn="fetchFn" />',
  }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'Place in navigation' }))
    const dialog = within(canvasElement.ownerDocument.body)
    await expect(await dialog.findByTestId('place-form')).toBeInTheDocument()
    await userEvent.type(dialog.getByTestId('place-label'), 'System Inventory')
    await userEvent.click(dialog.getByTestId('place-submit'))
    await expect(await canvas.findByText('Placed in Repository.')).toBeVisible()
  },
}

/** "Place in navigation" on a row (US-095): the entity goes to the folder chosen as a path. */
export const PlaceEntityInNavigation: Story = {
  render: () => ({
    components: { CatalogPage },
    setup: () => {
      clearTree()
      return { fetchFn: navigationApi({ fallback: catalogApi(APPLICATIONS) }), id: CATALOG.id }
    },
    template: '<CatalogPage :id="id" :fetch-fn="fetchFn" />',
  }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'Place in navigation: CRM System' }))
    const dialog = within(canvasElement.ownerDocument.body)
    await expect(await dialog.findByText('Place CRM System in the navigation')).toBeInTheDocument()
    await userEvent.click(dialog.getByTestId('place-submit'))
    await expect(await canvas.findByText('Placed in Repository.')).toBeVisible()
  },
}

/** A reader sees no "Place in navigation" on the rows (design D7 of us-095). */
export const NoPlaceActionForReader: Story = {
  render: () => ({
    components: { CatalogPage },
    setup: () => ({ fetchFn: navigationApi({ fallback: catalogApi(APPLICATIONS, { me: ME_VIEWER }) }), id: CATALOG.id }),
    template: '<CatalogPage :id="id" :fetch-fn="fetchFn" />',
  }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('CRM System')).toBeInTheDocument()
    await expect(canvas.queryByRole('button', { name: /^Place in navigation/ })).toBeNull()
  },
}

/** A holder of `entity:restore`: "Show deleted" is on, the deleted row is greyed and marked, with "Restore". */
export const ShowDeleted: Story = {
  ...catalog([...APPLICATIONS, LEGACY_CRM], { deleted: '1' }, { me: ME_RESTORER }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByRole('switch', { name: 'Show deleted' })).toBeChecked()
    await expect(await canvas.findByText('Legacy CRM')).toBeInTheDocument()
    await expect(canvas.getByText('Deleted')).toBeInTheDocument()
    await expect(canvas.getByRole('button', { name: 'Restore Legacy CRM' })).toBeInTheDocument()
  },
}

/** Without `entity:restore` the switch is not offered. */
export const NoShowDeletedForArchitect: Story = {
  ...catalog([...APPLICATIONS, LEGACY_CRM], {}, { me: ME_ARCHITECT }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('CRM System')).toBeInTheDocument()
    await expect(canvas.queryByRole('switch', { name: 'Show deleted' })).toBeNull()
    await expect(canvas.queryByText('Legacy CRM')).toBeNull()
  },
}

/** "Show details" on the name of a row: a right click opens the details modal (SCR-012, us-066-lineage-view). */
export const ShowDetails: Story = {
  ...catalog(APPLICATIONS),
  play: async ({ canvasElement }) => {
    await within(canvasElement).findByText('CRM System')
    await showDetails(canvasElement, 'CRM System')
  },
}

async function confirmDeletion(canvasElement: HTMLElement) {
  await userEvent.click(await within(canvasElement).findByRole('button', { name: 'Delete' }))
  const dialog = within(await within(canvasElement.ownerDocument.body).findByTestId('catalog-delete-dialog'))
  await userEvent.click(dialog.getByRole('button', { name: 'Delete' }))
  return dialog
}

/** "Delete" while two dashboards show the catalog: they are named and can be deleted with it (US-184 AC4). */
export const DeleteWithDashboards: Story = {
  ...catalog(APPLICATIONS, {}, { shownBy: catalogUse([{ name: 'IT Investment Planning' }, { name: 'My analysis', scope: 'personal' }]) }),
  play: async ({ canvasElement }) => {
    const dialog = await confirmDeletion(canvasElement)
    await expect(await dialog.findByText('IT Investment Planning')).toBeInTheDocument()
    await expect(dialog.getByRole('button', { name: 'Delete catalog and 2 dashboards' })).toBeInTheDocument()
  },
}

/** A personal dashboard of somebody else keeps the catalog; only the number is told (owner decision 2027-01-01). */
export const KeptByOthers: Story = {
  ...catalog(APPLICATIONS, {}, { shownBy: catalogUse([], { otherPersonalDashboards: 2 }) }),
  play: async ({ canvasElement }) => {
    const dialog = await confirmDeletion(canvasElement)
    await expect(await dialog.findByText(/2 personal dashboards of others/)).toBeInTheDocument()
    await expect(dialog.queryByRole('button', { name: /Delete/ })).toBeNull()
  },
}

/** "Share with everyone" makes a personal catalog shared (US-184 AC7). */
export const SharePersonalCatalog: Story = {
  ...catalog(APPLICATIONS, {}, { catalog: { ...CATALOG, scope: 'personal' } }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'Share with everyone' }))
    const dialog = within(await within(canvasElement.ownerDocument.body).findByTestId('catalog-share-dialog'))
    await userEvent.click(dialog.getByRole('button', { name: 'Share with everyone' }))
    await expect(await canvas.findByText('Shared')).toBeInTheDocument()
  },
}
