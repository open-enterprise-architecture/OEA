import type { Meta, StoryObj } from '@storybook/vue3-vite'
import { expect, userEvent, waitFor, within } from 'storybook/test'
import type { Me } from '../shared/api/session'
import AppHeader from '../app/AppHeader.vue'
import MainWindow from '../app/MainWindow.vue'
import PortalEntityPage from '../features/portal/pages/PortalEntityPage.vue'
import { clearSelection, select } from '../shared/state/selection'
import { clearBrowser, clearTree, sidebarTab } from '../shared/state/navigation'
import { session } from '../shared/state/session'
import { withPortalFrame } from '../test/portalFrame'
import { BILLING, connection, CRM, DWH, flowDetails, SAP, SAP_TO_DWH, sapDetails, TYPE_COMPOSITION, TYPE_FLOW, TYPE_SYSTEM } from '../test/entityDetails'
import { ME_PORTAL_READER, portalDocumentationApi, portalEntityApi, portalHistoryLineageApi, type PortalDocumentationApiOptions, type PortalHistoryLineageApiOptions } from '../test/portal'
import { crmState, HISTORY_IDS, restoredVersions } from '../test/history'
import { crmChapters, DIAGRAM_ID, type FakeChapter } from '../test/documentation'
import { diagramView, shape } from '../test/diagrams'

// SCR-051 Entity view, read-only (UC-06; change us-071-portal-entity-view): one entity in the portal with the header
// (name, type, version, last change) and the tabs "Overview", "Connections", for an entity with documents "Documentation"
// (change us-071-portal-entity-documentation), "History" and, for an element, "Lineage" (change us-071-portal-entity-lineage-history); no action changes data
// (docs/screens/SCREENS.md). The first story is the screen image.

const OUTGOING = `${SAP}|${TYPE_FLOW.id}|outgoing`
const INCOMING = `${SAP}|${TYPE_COMPOSITION.id}|incoming`

/** The page of the entity `id` in the frame of the portal for Petra, a portal reader: the entity is selected in the explorer. */
function screen(id: number, options: Parameters<typeof portalEntityApi>[0] = {}): Story {
  return {
    render: () => ({
      components: { MainWindow, PortalEntityPage },
      setup: () => {
        session.me = ME_PORTAL_READER as Me
        session.loaded = true
        clearSelection()
        clearTree()
        clearBrowser()
        sidebarTab.value = 'browser'
        select({ kind: 'entity', entityId: id, name: options.details?.[id]?.name ?? 'SAP ERP' })
        const pageFetch = portalEntityApi(options)
        return { fetchFn: withPortalFrame(pageFetch, { entity: true }), pageFetch, id: String(id) }
      },
      template: `
        <MainWindow :fetch-fn="fetchFn"><PortalEntityPage :id="id" :fetch-fn="pageFetch" /></MainWindow>`,
    }),
  }
}

const meta: Meta<typeof PortalEntityPage> = {
  title: 'Screens/SCR-051 Portal Entity',
  component: PortalEntityPage,
  parameters: { layout: 'fullscreen' },
}

export default meta
type Story = StoryObj<typeof meta>

const DATA = {
  details: { [SAP]: sapDetails({ connectionCounts: [{ metatype: TYPE_COMPOSITION, direction: 'incoming', count: 1 }, { metatype: TYPE_FLOW, direction: 'outgoing', count: 2 }] }), [SAP_TO_DWH]: flowDetails() },
  connections: {
    [OUTGOING]: [connection(301, BILLING, 'Billing'), connection(302, DWH, 'DWH')],
    [INCOMING]: [connection(303, CRM, 'CRM', { name: 'CRM ◇ SAP ERP', metatype: TYPE_COMPOSITION })],
  },
}

/** The header and the tab "Overview": description and the values the reader may read; a restricted value is not shown. */
export const Overview: Story = {
  ...screen(SAP, DATA),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('portal-entity-version')).toHaveTextContent('4')
    await expect(canvas.getAllByRole('heading', { name: 'SAP ERP' }).length).toBeGreaterThan(0)
    // the explorer and the properties panel of the portal frame the page
    await expect(canvas.getByTestId('portal-browser')).toBeInTheDocument()
    await expect(canvas.getByTestId('portal-properties-name')).toHaveTextContent('SAP ERP')
    await expect(canvas.getByTestId('portal-entity-value-Owner')).toHaveTextContent('Finance')
    await expect(within(canvas.getByTestId('work-area')).queryByText('Cost center')).toBeNull()
    await expect(canvas.queryByRole('button', { name: 'Edit' })).toBeNull()
    await expect(canvas.queryByRole('button', { name: 'Open in App' })).toBeNull()
  },
}

/** The prohibited notice and the badge of an imported entity in the portal view; the products are links to their views (US-108 AC2, US-111 AC2). */
export const ProhibitedAndImported: Story = {
  ...screen(SAP, {
    ...DATA,
    details: {
      ...DATA.details,
      [SAP]: sapDetails({
        name: 'Identity Provider',
        prohibitedProducts: [{ id: 9, name: 'Oracle 11g', metatype: TYPE_SYSTEM }],
        prohibitedProductCount: 1,
        sourcePackage: { packageId: 'togaf-10-trm', version: '10.0.0', name: 'TOGAF 10 TRM' },
      }),
    },
  }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('prohibited-notice')).toHaveTextContent('Product in use is prohibited – migration required')
    await expect(canvas.getByTestId('imported-badge')).toHaveTextContent('Imported – TOGAF 10 TRM')
    await expect(canvas.queryByTestId('without-abb-warning')).toBeNull()
  },
}

/** The notice of a deviation from the Technical Reference Model, with the category as a link to its view (US-117). */
export const TrmDeviation: Story = {
  ...screen(SAP, {
    ...DATA,
    details: { ...DATA.details, [SAP]: sapDetails({ name: 'Identity Provider', trmDeviation: { categories: [{ id: 115, name: 'Database', metatype: TYPE_SYSTEM }], categoryCount: 1 } }) },
  }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('trm-deviation-notice')).toBeInTheDocument()
    await expect(canvas.getByTestId('trm-deviation-categories')).toHaveTextContent('Database')
  },
}

/** The tab "Connections": one group per connection type and direction; the other ends are names that select with a click and open their view with a double click. */
export const Connections: Story = {
  ...screen(SAP, DATA),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('tab', { name: 'Connections' }))
    await expect(await canvas.findByText('Data Flow – outgoing (2)')).toBeInTheDocument()
    await expect(await canvas.findByRole('button', { name: 'Billing' })).toBeInTheDocument()
    await expect(canvas.getByRole('button', { name: 'CRM' })).toBeInTheDocument()
  },
}

/** A connection shows its source and target as names in the header. */
export const ConnectionEntity: Story = {
  ...screen(SAP_TO_DWH, DATA),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByRole('heading', { name: 'SAP ERP → DWH' })).toBeInTheDocument()
    await expect(await canvas.findByTestId('portal-entity-source')).toHaveTextContent('SAP ERP')
    await expect(canvas.getByTestId('portal-entity-target')).toHaveTextContent('DWH')
  },
}

/** A deleted or unknown entity shows the notice with a link back to the portal. */
export const NotFound: Story = {
  ...screen(9999, DATA),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('This entity does not exist (anymore).')).toBeInTheDocument()
    await expect(canvas.getByRole('link', { name: 'Back to the portal' })).toHaveAttribute('href', '/portal')
  },
}

/** The page with the documentation of "SAP ERP" for Petra. */
function documented(options: PortalDocumentationApiOptions): Story {
  return {
    render: () => ({
      components: { AppHeader, PortalEntityPage },
      setup: () => {
        session.me = ME_PORTAL_READER as Me
        session.loaded = true
        return { fetchFn: portalDocumentationApi(options), id: String(SAP) }
      },
      template: `
        <AppHeader :fetch-fn="fetchFn" />
        <main><PortalEntityPage :id="id" :fetch-fn="fetchFn" /></main>`,
    }),
  }
}

const withIntroduction = (content: string): FakeChapter[] => crmChapters().map((chapter, index) => (index === 0 ? { ...chapter, content } : chapter))
const CHAPTER = [
  'The CRM serves **all** sales teams and stores its data in [[PostgreSQL#entity:7]]. See {{Context and Scope#chapter:f1000000-0000-4000-8000-000000000003}}.',
  '',
  '```mermaid',
  'graph LR',
  '  CRM --> ERP',
  '```',
  '',
  '```plantuml',
  '@startuml',
  'CRM -> ERP : orders',
  '@enduml',
  '```',
  '',
  '```oea-diagram',
  DIAGRAM_ID,
  '```',
].join('\n')

/** The tab "Documentation": the chapter tree, the selected chapter with a Mermaid and a PlantUML diagram, an embedded OEA diagram, a chapter reference and a mention that links to its portal view; nothing edits. */
export const Documentation: Story = {
  ...documented({
    chapters: withIntroduction(CHAPTER),
    plantuml: true,
    names: { 7: 'PostgreSQL' },
    diagrams: { [DIAGRAM_ID]: diagramView([shape({ id: 'd1000000-0000-4000-8000-000000000001' }), shape({ id: 'd1000000-0000-4000-8000-000000000002', entity: { id: 13, name: 'Salesforce', metatypeId: 'c1000000-0000-4000-8000-000000000001', childCount: 0, parentEntityId: null, imported: false }, x: 400 })], { id: DIAGRAM_ID, name: 'CRM Context' }) },
  }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('tab', { name: 'Documentation' }))
    await expect(await canvas.findByRole('heading', { name: 'Arc42 Architecture' })).toBeInTheDocument()
    await expect(await canvas.findByRole('heading', { name: 'Introduction and Goals' })).toBeInTheDocument()
    await expect(await canvas.findByRole('link', { name: 'PostgreSQL' })).toHaveAttribute('href', '/portal/entities/7')
    await expect(await canvas.findByRole('link', { name: 'Context and Scope' })).toBeInTheDocument()
    await expect(await canvas.findByTestId('plantuml-svg')).toBeInTheDocument()
    await expect(await canvas.findByTestId('oea-diagram-name')).toHaveTextContent('CRM Context')
    await expect(canvas.getByRole('link', { name: 'Open diagram' })).toHaveAttribute('href', expect.stringMatching(/^\/portal\/diagrams\//))
    await expect(canvas.queryByRole('button', { name: 'New chapter' })).toBeNull()
    await expect(canvas.queryByRole('button', { name: 'Save' })).toBeNull()
  },
}

/** The page with the history and the lineage of "SAP ERP" for Petra. */
function traced(options: PortalHistoryLineageApiOptions): Story {
  return {
    render: () => ({
      components: { AppHeader, PortalEntityPage },
      setup: () => {
        session.me = ME_PORTAL_READER as Me
        session.loaded = true
        return { fetchFn: portalHistoryLineageApi(options), id: String(SAP) }
      },
      template: `
        <AppHeader :fetch-fn="fetchFn" />
        <main><PortalEntityPage :id="id" :fetch-fn="fetchFn" /></main>`,
    }),
  }
}

/** The tab "History": the timeline of the change history read-only, a restored version with its marker and reason, the diff of an expanded version; no restore. */
export const History: Story = {
  ...traced({ history: { entities: { [SAP]: { name: 'SAP ERP', versions: restoredVersions(), state: crmState } } } }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('tab', { name: 'History' }))
    await expect(await canvas.findByTestId('history-restored-from-6')).toHaveTextContent('Restored from v3')
    await expect(canvas.getByTestId('history-reason-6')).toHaveTextContent('Wrong lifecycle status reverted')
    await userEvent.click(canvas.getByTestId('history-toggle-5'))
    await expect(await canvas.findByTestId(`history-diff-${HISTORY_IDS.status}`)).toBeInTheDocument()
    await expect(canvas.queryByRole('button', { name: 'Restore this version' })).toBeNull()
    await expect(canvas.queryByRole('button', { name: 'Partially restore' })).toBeNull()
  },
}

/** The tab "Lineage": the graph from the entity with the direction and the depth; a node is no button, its name links to its portal view. */
export const Lineage: Story = {
  ...traced({}),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('tab', { name: 'Lineage' }))
    await expect(await canvas.findByTestId(`lineage-node-${DWH}`)).toBeInTheDocument()
    // the canvas shows a node once it has measured it
    await waitFor(() => expect(within(canvas.getByTestId(`lineage-node-${DWH}`)).getByRole('button', { name: 'DWH' })).toBeInTheDocument())
    await expect(canvas.getByTestId('lineage-direction-both')).toBeChecked()
    await expect(canvas.queryByText('Show lineage from here')).toBeNull()
    await expect(canvas.queryByTestId('lineage-filter')).toBeNull()
  },
}
