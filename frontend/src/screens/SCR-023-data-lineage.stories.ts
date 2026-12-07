import type { Meta, StoryObj } from '@storybook/vue3-vite'
import { expect, userEvent, waitFor, within } from 'storybook/test'
import { defineComponent, h, onBeforeMount, ref } from 'vue'
import { useRouter } from 'vue-router'
import LineagePage from '../features/lineage/pages/LineagePage.vue'
import { session } from '../shared/state/session'
import { DWH, entityViewApi, lineageChain, ME_DETAILS_ARCHITECT, SAP, TYPE_DATA_OBJECT, TYPE_SYSTEM, type EntityViewApiOptions } from '../test/entityDetails'
import type { LineageEdge, LineageNode } from '../features/lineage/api/lineage'

// SCR-023 Data lineage (UC-08, US-065, REQ-062; design D3 of us-066-lineage-view): the start entity is searched by name,
// the direction, the depth and a filter are chosen, and the lineage is drawn in layers from left to right: systems as boxes,
// tasks as rounded boxes, data flows as arrows named by the data they carry, origins, sinks and cycles marked in text. A
// right click on a node offers "Show details" and "Show lineage from here" (docs/screens/SCREENS.md). The first story is the
// screen image.
const meta: Meta<typeof LineagePage> = {
  title: 'Screens/SCR-023 Data lineage',
  component: LineagePage,
}

export default meta
type Story = StoryObj<typeof meta>

const SEARCH = [
  { id: 500, name: 'Customer Master', metatype: TYPE_DATA_OBJECT },
  { id: SAP, name: 'SAP ERP', metatype: TYPE_SYSTEM },
]

/** The page at `/lineage?start=500&…`: the URL carries the choice, as the menu and the modal open it. */
function page(options: EntityViewApiOptions = {}, query = 'start=500&direction=downstream') {
  const fetchFn = entityViewApi({ search: SEARCH, ...options })
  return {
    args: { fetchFn },
    render: (args: { fetchFn?: typeof fetch }) => ({
      components: {
        Host: defineComponent({
          setup() {
            const router = useRouter()
            const ready = ref(false)
            onBeforeMount(() => {
              session.me = (options.me ?? ME_DETAILS_ARCHITECT) as never
              void router.replace(`/lineage?${query}`).then(() => (ready.value = true))
            })
            return () => (ready.value ? h(LineagePage, { fetchFn: args.fetchFn }) : null)
          },
        }),
      },
      template: '<Host />',
    }),
  } satisfies Partial<Story>
}

/** The chain "SAP ERP → DWH → BI Tool": every arrow is named "Customer Master", "SAP ERP" is an origin and "BI Tool" a sink. */
export const Lineage: Story = {
  ...page(),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const origin = await canvas.findByTestId(`lineage-node-${SAP}`)
    await expect(origin).toHaveTextContent('Origin')
    await expect(canvas.getByTestId('lineage-node-105')).toHaveTextContent('Sink')
    await expect(canvas.getByTestId('lineage-edge-301')).toHaveTextContent('Customer Master')
    // keyboard focus moves over the nodes in reading order and Enter selects one
    const nodes = [...canvasElement.querySelectorAll<HTMLElement>('[data-testid^="lineage-node-"]')]
    await expect(nodes.map((node) => node.getAttribute('data-testid'))).toEqual([`lineage-node-${SAP}`, `lineage-node-${DWH}`, 'lineage-node-105'])
    // the canvas shows a node once it has measured it, so the focus is tried until it is taken
    await waitFor(() => {
      canvas.getByTestId(`lineage-node-${SAP}`).focus()
      expect(canvasElement.ownerDocument.activeElement).toBe(canvas.getByTestId(`lineage-node-${SAP}`))
    })
    await userEvent.keyboard('{Enter}')
    await waitFor(() => expect(canvas.getByTestId(`lineage-node-${SAP}`)).toHaveAttribute('aria-pressed', 'true'))
  },
}

/** A cycle: the notice "Cycle detected" and the edges of the cycle marked in text. */
export const LineageCycle: Story = (() => {
  const chain = lineageChain()
  const back: LineageEdge = { ...chain.edges[0]!, id: 303, sourceId: DWH, targetId: SAP }
  return {
    ...page({ lineage: { ...chain, cycleDetected: true, edges: [...chain.edges, back] } }),
    play: async ({ canvasElement }: { canvasElement: HTMLElement }) => {
      const canvas = within(canvasElement)
      await expect(await canvas.findByTestId('lineage-cycle')).toHaveTextContent('Cycle detected')
      await expect(canvas.getByTestId('lineage-edge-301')).toHaveTextContent('Cycle')
    },
  }
})()

/** More nodes than the query returns, and more than 500: the notices and the table of the nodes that are not drawn. */
export const LineageTruncated: Story = (() => {
  const nodes: LineageNode[] = Array.from({ length: 503 }, (_, index) => ({ id: 1000 + index, name: `System ${String(index).padStart(3, '0')}`, metatypeId: TYPE_SYSTEM.id, roles: ['intermediate'], depth: 1, impact: false }))
  return {
    ...page({ lineage: lineageChain({ truncated: true, nodes, edges: [], paths: [] }) }),
    play: async ({ canvasElement }: { canvasElement: HTMLElement }) => {
      const canvas = within(canvasElement)
      await expect(await canvas.findByTestId('lineage-truncated')).toHaveTextContent('incomplete')
      await expect(canvas.getByTestId('lineage-capped')).toHaveTextContent('Only the first 500 nodes are drawn; 3 more are listed below.')
      await waitFor(() => expect(canvas.getAllByTestId('lineage-rest-row')).toHaveLength(3))
    },
  }
})()

/** No flow carries the start. */
export const LineageEmpty: Story = {
  ...page({ lineage: lineageChain({ nodes: [], edges: [], paths: [] }) }),
  play: async ({ canvasElement }) => {
    await expect(await within(canvasElement).findByText('No lineage for this entity')).toBeInTheDocument()
  },
}

/** The data-flow part of the lineage model is unset: the page says so, with a link for a metamodel administrator. */
export const LineageModelIncomplete: Story = {
  ...page({ lineageRejection: { status: 422, invalidFields: ['lineageModel'], errors: [{ field: 'lineageModel', code: 'LINEAGE_MODEL_INCOMPLETE', message: 'The lineage model is incomplete' }] } }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('The lineage model is incomplete')).toBeInTheDocument()
    await expect(canvas.getByRole('link', { name: 'Open the lineage model' })).toBeInTheDocument()
  },
}

