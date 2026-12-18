import type { Meta, StoryObj } from '@storybook/vue3-vite'
import { expect, userEvent, within } from 'storybook/test'
import DiagramHistoryPanel from '../features/diagram/components/DiagramHistoryPanel.vue'

// SCR-072 Diagram history (UC-24, US-162; design D7 and D8 of us-162-diagram-co-editing): the versions per author of the
// diagram and of the entities changed through it, each expandable to its operations (docs/screens/SCREENS.md). The first story
// is the screen image.

const DIAGRAM = 'd1000000-0000-4000-8000-000000000001'
const KURT = { id: 1, name: 'Kurt' }
const MICHAEL = { id: 2, name: 'Michael' }

const version = (id: number, author: typeof KURT, objectType: 'layout' | 'entity', operationCount: number, openedAt: string, open = false) => ({
  id,
  author,
  openedAt,
  lastOperationAt: openedAt,
  closedAt: open ? null : openedAt,
  objectType,
  objectId: objectType === 'layout' ? null : 5,
  objectName: objectType === 'layout' ? null : 'ERP system',
  operationCount,
  open,
  firstSeq: 1,
  lastSeq: operationCount,
})

const VERSIONS = [
  version(4, MICHAEL, 'layout', 2, '2026-12-17T10:20:00Z', true),
  version(3, KURT, 'entity', 1, '2026-12-17T10:05:00Z'),
  version(2, KURT, 'layout', 3, '2026-12-17T09:55:00Z'),
  version(1, MICHAEL, 'layout', 1, '2026-12-17T09:30:00Z'),
]

const OPERATIONS = [
  { serverSeq: 4, kind: 'shape.set', targetType: 'shape', targetId: 's1', attribute: 'x', oldValue: 10, newValue: 240, appliedAt: '2026-12-17T09:55:10Z', undoOf: null },
  { serverSeq: 5, kind: 'shape.set', targetType: 'shape', targetId: 's1', attribute: 'y', oldValue: 20, newValue: 80, appliedAt: '2026-12-17T09:55:20Z', undoOf: null },
  { serverSeq: 6, kind: 'entity.set', targetType: 'entity', targetId: '5', attribute: 'value:p1', oldValue: { restricted: true }, newValue: { restricted: true }, appliedAt: '2026-12-17T09:56:00Z', undoOf: null },
]

function backend(versions: unknown[]): typeof fetch {
  return (async (input: RequestInfo | URL) => {
    const path = (typeof input === 'string' ? input : input instanceof URL ? input.pathname : input.url).replace(/^.*\/api\/v1/, '')
    const json = (body: unknown) => new Response(JSON.stringify(body), { status: 200, headers: { 'Content-Type': 'application/json' } })
    if (/\/history\/\d+/.test(path)) return json({ version: versions[0], operations: OPERATIONS, nextCursor: null })
    return json({ versions, nextCursor: null })
  }) as typeof fetch
}

const meta: Meta<typeof DiagramHistoryPanel> = {
  title: 'Screens/SCR-072 Diagram History',
  component: DiagramHistoryPanel,
  render: (args) => ({ components: { DiagramHistoryPanel }, setup: () => ({ args }), template: '<main class="mx-auto max-w-4xl p-8"><DiagramHistoryPanel v-bind="args" /></main>' }),
}

export default meta
type Story = StoryObj<typeof meta>

/** The versions of two authors, newest first, one still open. */
export const Versions: Story = {
  args: { diagramId: DIAGRAM, fetchFn: backend(VERSIONS) },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('ERP system')).toBeInTheDocument()
    await expect(canvas.getByText('Open')).toBeInTheDocument()
    await expect(canvas.getAllByText('Kurt')).toHaveLength(2)
  },
}

/** A version expanded to its operations; the restricted value is named, not shown. */
export const Operations: Story = {
  args: { diagramId: DIAGRAM, fetchFn: backend(VERSIONS) },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click((await canvas.findAllByRole('button', { name: 'Show operations' }))[0])
    await expect(await canvas.findByText(/#6/)).toBeInTheDocument()
    await expect(canvas.getAllByText(/restricted/).length).toBeGreaterThan(0)
  },
}

export const Empty: Story = {
  args: { diagramId: DIAGRAM, fetchFn: backend([]) },
  play: async ({ canvasElement }) => {
    await expect(await within(canvasElement).findByText('Nobody has changed this diagram in a session yet.')).toBeInTheDocument()
  },
}
