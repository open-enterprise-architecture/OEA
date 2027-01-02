import type { Meta, StoryObj } from '@storybook/vue3-vite'
import { DOMAIN_LABEL, withDomainRule } from '../test/mandatoryConnections'
import { expect, userEvent, waitFor, within } from 'storybook/test'
import NewParentDialog from '../features/diagram/components/NewParentDialog.vue'
import DiagramPage from '../features/diagram/pages/DiagramPage.vue'
import { allowedDataConnections, assignment, assignmentTargets, bpmnEdge, entityStatesOf, bpmnShape, bpmnViewpoint, orgShape, organizationMetatypes, organizationModel, organizationViewpoint, withAssignments } from '../test/bpmn'
import { editingSession, fakeSession, PEOPLE, waitingSession } from '../test/collaboration'
import { underlineOffset, underlineOnFirstLine } from '../test/spellStory'
import { CHECKPOINT_BEFORE, withCheckpoints } from '../test/checkpoints'
import { comment, thread, withThreads } from '../test/threads'
import { diagram, diagramApi, edge, ENTITIES, FINANCE_SUITE, METATYPE_CARRIES, METATYPE_COMPONENT, METATYPE_FLOW, METATYPE_PROCESS, METATYPE_SECURITY, ME_DIAGRAM_ARCHITECT, ME_DIAGRAM_READER, ME_DIAGRAM_WRITER, PROP_INVESTMENT, PROP_STATUS, shape, viewpointConfigs } from '../test/diagrams'

// SCR-021 Diagram editor (UC-10, US-074; design D6 of us-074-diagram-canvas and D3 of
// us-074-diagram-entity-details and D5 of us-074-diagram-connections): the canvas of a diagram with the
// stencil list of its viewpoint and its pop-up, "Add existing", moving, resizing and removing shapes, the edges between
// them, the offer of existing connections, "Add connected element", "Undo", the details panel of the
// selected shape or edge and the read-only view of a reader (docs/screens/SCREENS.md). The first story
// is the screen image.
const meta: Meta<typeof DiagramPage> = {
  title: 'Screens/SCR-021 Diagram editor',
  component: DiagramPage,
  // a session that accepts every change: the canvas sends its operations at once, there is no "Save"
  args: { startSession: () => editingSession() },
}

export default meta
type Story = StoryObj<typeof meta>

const ID = diagram().id

const SHAPES = [
  shape({ id: 'd1000000-0000-4000-8000-000000000001', entity: { id: 12, name: 'SAP ERP', metatypeId: METATYPE_COMPONENT, childCount: 0, parentEntityId: null, imported: false }, x: 60, y: 60 }),
  shape({ id: 'd1000000-0000-4000-8000-000000000002', entity: { id: 13, name: 'Salesforce', metatypeId: METATYPE_COMPONENT, childCount: 0, parentEntityId: null, imported: false }, x: 300, y: 60 }),
  shape({ id: 'd1000000-0000-4000-8000-000000000003', entity: { id: 14, name: 'Invoice Approval', metatypeId: METATYPE_PROCESS, childCount: 0, parentEntityId: null, imported: false }, x: 180, y: 180, width: 90, height: 30, missingMandatory: ['Process Owner'] }),
]

/** The connection "SAP ERP → Salesforce" with a bend point, shown as an edge between the two shapes. */
const EDGES = [edge({ points: [{ x: 200, y: 120 }] })]

/** A holder of `entity:write`: the stencil list, "Add existing", "Remove from diagram" and "Undo" around the shapes and edges. */
export const Canvas: Story = {
  args: { id: ID, fetchFn: diagramApi({ me: ME_DIAGRAM_WRITER, shapes: SHAPES, edges: EDGES }) },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('SAP ERP')).toBeInTheDocument()
    await expect(canvas.getByRole('button', { name: 'Application Component' })).toBeInTheDocument()
    await expect(canvas.getByRole('button', { name: 'Add existing' })).toBeInTheDocument()
    await expect(canvas.getByRole('button', { name: 'Undo' })).toBeDisabled()
    await expect(canvas.queryByRole('button', { name: 'Save' })).toBeNull()
    // the grid of 5 pt is shown to a person who may edit, and its button is pressed (US-121)
    await expect(canvasElement.querySelector('[data-testid="canvas-grid"]')).not.toBeNull()
    await expect(canvas.getByRole('button', { name: 'Grid' })).toHaveAttribute('aria-pressed', 'true')
    await expect(canvas.getByRole('button', { name: 'Connection SAP ERP → Salesforce' })).toBeInTheDocument()
    await expect(canvas.getByText('Incomplete: Process Owner')).toBeInTheDocument()
    // the details panel of the selected shape names the missing value
    await userEvent.click(canvas.getByText('Invoice Approval'))
    await expect(await canvas.findByText('Required values missing: Process Owner')).toBeInTheDocument()
  },
}

/** "Grid" or the key G hides the lines of the grid: the button is not pressed any more, and shapes still snap (US-121). */
export const GridHidden: Story = {
  args: { id: ID, fetchFn: diagramApi({ me: ME_DIAGRAM_WRITER, shapes: SHAPES, edges: EDGES }) },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('SAP ERP')).toBeInTheDocument()
    await userEvent.click(canvas.getByRole('button', { name: 'Grid' }))
    await expect(canvas.getByRole('button', { name: 'Grid' })).toHaveAttribute('aria-pressed', 'false')
    await expect(canvasElement.querySelector('[data-testid="canvas-grid"]')).toBeNull()
    // the key G shows the lines again while the focus is in the canvas
    await userEvent.click(canvas.getByRole('region', { name: /^Diagram canvas/ }))
    await userEvent.keyboard('g')
    await waitFor(() => expect(canvasElement.querySelector('[data-testid="canvas-grid"]')).not.toBeNull())
    await expect(canvas.getByRole('button', { name: 'Grid' })).toHaveAttribute('aria-pressed', 'true')
    await userEvent.click(canvas.getByRole('button', { name: 'Grid' }))
  },
}

/** A diagram without shapes: the stencil list places the first ones. */
export const Empty: Story = {
  args: { id: ID, fetchFn: diagramApi({ me: ME_DIAGRAM_WRITER, shapes: [] }) },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByRole('button', { name: 'Business Process' })).toBeInTheDocument()
    await expect(canvas.getByRole('region', { name: /^Diagram canvas/ })).toBeInTheDocument()
  },
}

/** A new element with a missing required value keeps its inputs on the page: "Not saved yet", and nothing is sent until the value is filled. */
export const PendingInput: Story = {
  args: { id: ID, fetchFn: diagramApi({ me: ME_DIAGRAM_WRITER, shapes: SHAPES }) },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'Business Process' }))
    await userEvent.type(await canvas.findByRole('combobox', { name: 'Name' }), 'Order Entry{Enter}')
    // the name is in the shape and in the details panel of the new entity
    await expect((await canvas.findAllByText('Order Entry')).length).toBeGreaterThan(0)
    await expect(await canvas.findByText('Not saved yet – fill the required fields')).toBeInTheDocument()
    await expect(canvas.queryByRole('button', { name: 'Save' })).toBeNull()
  },
}

/** A new element without required values is sent as soon as it is named: the shape is not marked, "Undo" takes it back. */
export const NewElementSent: Story = {
  // the server numbers the new entity: the undo of the creation deletes it again
  args: { id: ID, fetchFn: diagramApi({ me: ME_DIAGRAM_WRITER, shapes: SHAPES }), startSession: () => editingSession(undefined, { numbering: true }) },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'Application Component' }))
    await userEvent.type(await canvas.findByRole('combobox', { name: 'Name' }), 'CRM Cloud{Enter}')
    await expect((await canvas.findAllByText('CRM Cloud')).length).toBeGreaterThan(0)
    await waitFor(() => expect(canvas.getByRole('button', { name: 'Undo' })).toBeEnabled())
  },
}

/** An operation the server refuses marks the shape with the reason and keeps the input. */
export const RejectedShape: Story = {
  args: {
    id: ID,
    fetchFn: diagramApi({ me: ME_DIAGRAM_WRITER, shapes: SHAPES }),
    startSession: () =>
      editingSession((ops) => ({ ok: false, code: 'invalid', target: (ops[0] as unknown as { target: string }).target, index: 0, message: 'The entity does not exist or is deleted.' })),
  },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'Application Component' }))
    await userEvent.type(await canvas.findByRole('combobox', { name: 'Name' }), 'CRM Cloud{Enter}')
    await waitFor(() => expect(canvas.getByText('The entity does not exist or is deleted.')).toBeInTheDocument())
    await expect(canvas.getByText(/Some shapes were rejected/)).toBeInTheDocument()
  },
}

/** A reader sees the shapes, can pan and zoom, and has no stencil list, no "Add existing" and no "Undo". */
export const ReadOnly: Story = {
  args: { id: ID, fetchFn: diagramApi({ me: ME_DIAGRAM_READER, shapes: SHAPES }) },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('SAP ERP')).toBeInTheDocument()
    await expect(canvas.getByText('Read-only')).toBeInTheDocument()
    await expect(canvas.queryByRole('button', { name: 'Add existing' })).toBeNull()
    await expect(canvas.queryByRole('button', { name: 'Undo' })).toBeNull()
    await expect(canvas.getByRole('button', { name: 'Zoom in' })).toBeInTheDocument()
    // a reader sees no grid and has no button for it, and the key G does nothing (US-121)
    await expect(canvasElement.querySelector('[data-testid="canvas-grid"]')).toBeNull()
    await expect(canvas.queryByRole('button', { name: 'Grid' })).toBeNull()
    await userEvent.click(canvas.getByRole('region', { name: /^Diagram canvas/ }))
    await userEvent.keyboard('g')
    await expect(canvasElement.querySelector('[data-testid="canvas-grid"]')).toBeNull()
  },
}

/** The details panel of a shape shows the values in the form of the metatype; changing one is sent when the typing pauses. */
export const DetailsEditing: Story = {
  args: { id: ID, fetchFn: diagramApi({ me: ME_DIAGRAM_WRITER, shapes: SHAPES }) },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByText('SAP ERP'))
    await expect(await canvas.findByRole('complementary', { name: 'Details of the selected entity' })).toBeInTheDocument()
    await expect(await canvas.findByText(/Version 4/)).toBeInTheDocument()
    const description = await canvas.findByDisplayValue('Core ERP for finance and logistics')
    await userEvent.clear(description)
    await userEvent.type(description, 'Core ERP, retiring in 2028')
    await waitFor(() => expect(canvas.getByRole('button', { name: 'Undo' })).toBeEnabled())
  },
}

/**
 * An imported entity (US-111 AC2, ADR-049): the badge "Imported – TOGAF 10 TRM", no input for its name and description, and
 * inputs only for the organization's own properties; the context menu offers no "Delete from repository".
 */
export const ImportedShapeReadOnly: Story = {
  args: {
    id: ID,
    fetchFn: diagramApi({
      me: ME_DIAGRAM_WRITER,
      shapes: [shape({ entity: { id: 12, name: 'SAP ERP', metatypeId: METATYPE_COMPONENT, childCount: 0, parentEntityId: null, imported: true } }), ...SHAPES.slice(1)],
      imported: { entityIds: [12], organizationProperties: [PROP_STATUS] },
    }),
  },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByText('SAP ERP'))
    const panel = await canvas.findByRole('complementary', { name: 'Details of the selected entity' })
    await expect(await within(panel).findByTestId('imported-badge')).toHaveTextContent('Imported – TOGAF 10 TRM')
    await expect(within(panel).queryByTestId('details-name')).toBeNull()
    await expect(within(panel).getByTestId('details-imported-hint')).toHaveTextContent('Imported – read-only')
  },
}

/**
 * Spell checking in the details panel (US-082, change us-082-spell-checking-text-fields): with a LanguageTool server the
 * description is underlined after a pause, the underline lies under its word, and a click opens the suggestions in the field.
 */
export const DetailsSpellChecking: Story = {
  // the description stays in the field while it is sent: the server has not answered yet
  args: { id: ID, fetchFn: diagramApi({ me: ME_DIAGRAM_WRITER, shapes: SHAPES, spellChecking: true }), startSession: () => waitingSession() },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByText('SAP ERP'))
    await canvas.findByRole('complementary', { name: 'Details of the selected entity' })
    const description = (await canvas.findByDisplayValue('Core ERP for finance and logistics')) as HTMLTextAreaElement
    await userEvent.clear(description)
    await userEvent.type(description, 'Das ist ein Fehlr hier')
    await waitFor(() => expect(canvasElement.querySelector('.oea-spell-spelling')).toHaveTextContent('Fehlr'), { timeout: 4000 })
    const underline = canvasElement.querySelector('.oea-spell-spelling')!
    // the underline lies under its word
    await expect(underlineOffset(description, underline, 'Das ist ein ')).toBeLessThan(2)
    await expect(underlineOnFirstLine(description, underline)).toBe(true)
    description.setSelectionRange(14, 14)
    description.click()
    const panel = await canvas.findByTestId('spell-popover')
    await expect(within(panel).getByTestId('spell-category')).toHaveTextContent('Spelling')
    await expect(within(panel).getByTestId('spell-suggestion')).toHaveTextContent('Fehler')
  },
}

/** An incomplete entity: the required value is marked and named, and entering it removes the mark. */
export const DetailsIncomplete: Story = {
  args: { id: ID, fetchFn: diagramApi({ me: ME_DIAGRAM_WRITER, shapes: SHAPES }) },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByText('Invoice Approval'))
    await expect(await canvas.findByText('Required values missing: Process Owner')).toBeInTheDocument()
    await userEvent.type(await canvas.findByLabelText(/Process Owner/), 'Anna')
    await waitFor(() => expect(canvas.queryByText('Required values missing: Process Owner')).toBeNull())
    await waitFor(() => expect(canvas.getByRole('button', { name: 'Undo' })).toBeEnabled())
  },
}

/** A reader sees the values without input fields, and a value the reader may not read as "Restricted". */
/** An entity without its mandatory connection (US-069): the panel offers the candidates, and "Add connection" removes the mark. */
export const DetailsMissingConnection: Story = {
  args: { id: ID, fetchFn: withDomainRule(diagramApi({ me: ME_DIAGRAM_WRITER, shapes: [{ ...SHAPES[0]!, missingMandatory: [DOMAIN_LABEL] }] }), { connected: false, posts: [] }) },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const body = within(canvasElement.ownerDocument.body)
    await userEvent.click(await canvas.findByText('SAP ERP'))
    const connection = within(await canvas.findByTestId('missing-connection'))
    await userEvent.click(connection.getByRole('button', { name: DOMAIN_LABEL }))
    await userEvent.click(await body.findByRole('option', { name: 'Sales' }))
    await waitFor(() => expect(body.queryByRole('listbox')).toBeNull())
    await userEvent.click(connection.getByRole('button', { name: 'Add connection' }))
    await waitFor(() => expect(canvas.queryByTestId('missing-connection')).toBeNull())
    await expect(canvas.queryByText(/Required values missing/)).toBeNull()
  },
}

export const DetailsReadOnly: Story = {
  args: { id: ID, fetchFn: diagramApi({ me: ME_DIAGRAM_READER, shapes: SHAPES, redactedProperties: [PROP_INVESTMENT] }) },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByText('SAP ERP'))
    await expect(await canvas.findByText('You may view the values, but not change them.')).toBeInTheDocument()
    await expect(canvas.getByText('Restricted')).toBeInTheDocument()
    await expect(canvas.queryByDisplayValue('Core ERP for finance and logistics')).toBeNull()
  },
}

/** Someone else changed the entity meanwhile: the change is taken back and the reason names the person. */
export const VersionConflict: Story = {
  args: {
    id: ID,
    fetchFn: diagramApi({ me: ME_DIAGRAM_WRITER, shapes: SHAPES }),
    startSession: () => editingSession(() => ({ ok: false, code: 'entity-version-conflict', target: '12', index: 0, message: 'x', person: 'Michael Meier' })),
  },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByText('SAP ERP'))
    const description = await canvas.findByDisplayValue('Core ERP for finance and logistics')
    await userEvent.type(description, ' (mine)')
    await expect(await canvas.findByText('Michael Meier changed it meanwhile.')).toBeInTheDocument()
  },
}

/** An edge is reached with Tab or a click; its details show the connection with its type, version and values. */
export const EdgeDetails: Story = {
  args: { id: ID, fetchFn: diagramApi({ me: ME_DIAGRAM_WRITER, shapes: SHAPES, edges: EDGES }) },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'Connection SAP ERP → Salesforce' }))
    await expect(await canvas.findByRole('complementary', { name: 'Details of the selected entity' })).toBeInTheDocument()
    await expect(await canvas.findByText(/Version 2/)).toBeInTheDocument()
    await expect(await canvas.findByDisplayValue('Orders to the CRM')).toBeInTheDocument()
    await expect(canvas.getByRole('button', { name: 'Remove from diagram' })).toBeEnabled()
  },
}

/** The colour of an element as red, green and blue between 0 and 1, whatever notation the computed style uses (the theme colours are oklch). */
function rgbOf(color: string): [number, number, number] {
  const context = document.createElement('canvas').getContext('2d')!
  context.fillStyle = '#000'
  context.fillStyle = color
  context.fillRect(0, 0, 1, 1)
  const [r, g, b] = context.getImageData(0, 0, 1, 1).data
  return [r! / 255, g! / 255, b! / 255]
}

/** The contrast ratio of two colours (WCAG 2.x); axe does not judge the text of an SVG. */
function contrastOf(foreground: string, background: string): number {
  const luminance = (rgb: [number, number, number]) => {
    const [r, g, b] = rgb.map((value) => (value <= 0.03928 ? value / 12.92 : ((value + 0.055) / 1.055) ** 2.4)) as [number, number, number]
    return 0.2126 * r + 0.7152 * g + 0.0722 * b
  }
  const [a, b] = [luminance(rgbOf(foreground)), luminance(rgbOf(background))]
  return (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05)
}

/**
 * Bend points (US-123): a click on the selected line sets a point on the grid, a click on a point removes it, and a point is a button that
 * the arrow keys move; the name of the connection is drawn in the text colour, readable in light and dark.
 */
export const BendPoints: Story = {
  args: { id: ID, fetchFn: diagramApi({ me: ME_DIAGRAM_WRITER, shapes: SHAPES, edges: EDGES }) },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const line = await canvas.findByRole('button', { name: 'Connection SAP ERP → Salesforce' })
    // the first click only selects: the bend point of the edge shows as a button with its place in the line
    await userEvent.click(line)
    const handle = await canvas.findByRole('button', { name: 'Bend point 1 of 1, SAP ERP → Salesforce' })
    await expect(handle).toHaveAttribute('tabindex', '0')
    await expect(canvas.getAllByTestId(/^edge-bend-/)).toHaveLength(1)
    const before = handle.getAttribute('transform')
    handle.focus()
    await userEvent.keyboard('{ArrowRight}')
    await waitFor(() => expect(canvas.getByTestId(/^edge-bend-/).getAttribute('transform')).not.toBe(before))
    // the name of the connection reads at 4.5:1 against the background, in light and in dark
    const root = document.documentElement
    const label = canvas.getByTestId('edge-label')
    for (const dark of [false, true]) {
      root.classList.toggle('dark', dark)
      try {
        const style = getComputedStyle(label)
        const probe = document.body.appendChild(document.createElement('div'))
        probe.style.backgroundColor = 'var(--ui-bg)'
        const background = getComputedStyle(probe).backgroundColor
        probe.remove()
        await expect(contrastOf(style.fill, background)).toBeGreaterThanOrEqual(4.5)
      } finally {
        root.classList.remove('dark')
      }
    }
    // a click on the point removes it, and the focus goes to the line
    await userEvent.click(canvas.getByTestId(/^edge-bend-/))
    await waitFor(() => expect(canvas.queryAllByTestId(/^edge-bend-/)).toHaveLength(0))
    await waitFor(() => expect(line).toHaveFocus())
  },
}

/**
 * The course of a connection (US-122): right-angled, straight and curved lines side by side; where a right-angled line crosses another one it
 * makes a small arc. The toolbar and the context menu of a selected line offer "Right-angled", "Straight" and "Curved".
 */
const COURSE_SHAPES = [
  ...SHAPES,
  shape({ id: 'd1000000-0000-4000-8000-000000000004', entity: { id: 15, name: 'Reporting', metatypeId: METATYPE_PROCESS, childCount: 0, parentEntityId: null, imported: false }, x: 180, y: 0, width: 90, height: 30 }),
]
const COURSE_EDGES = [
  edge({ id: 'f1000000-0000-4000-8000-000000000001', routing: 'orthogonal', points: [] }),
  edge({
    id: 'f1000000-0000-4000-8000-000000000002',
    connection: { id: 22, name: 'Invoice Approval → Reporting', metatypeId: METATYPE_FLOW, imported: false },
    sourceShapeId: 'd1000000-0000-4000-8000-000000000003',
    targetShapeId: 'd1000000-0000-4000-8000-000000000004',
    routing: 'orthogonal',
  }),
  edge({
    id: 'f1000000-0000-4000-8000-000000000003',
    connection: { id: 23, name: 'SAP ERP → Invoice Approval', metatypeId: METATYPE_FLOW, imported: false },
    sourceShapeId: 'd1000000-0000-4000-8000-000000000001',
    targetShapeId: 'd1000000-0000-4000-8000-000000000003',
    routing: 'curved',
    points: [{ x: 90, y: 160 }],
  }),
  edge({
    id: 'f1000000-0000-4000-8000-000000000004',
    connection: { id: 24, name: 'Salesforce → Invoice Approval', metatypeId: METATYPE_FLOW, imported: false },
    sourceShapeId: 'd1000000-0000-4000-8000-000000000002',
    targetShapeId: 'd1000000-0000-4000-8000-000000000003',
    routing: 'straight',
  }),
]

export const ConnectionCourses: Story = {
  args: { id: ID, fetchFn: diagramApi({ me: ME_DIAGRAM_WRITER, shapes: COURSE_SHAPES, edges: COURSE_EDGES }) },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const line = await canvas.findByRole('button', { name: 'Connection SAP ERP → Salesforce' })
    // the right-angled lines cross once: the line with the greater ID makes the arc
    await waitFor(() => expect([...canvasElement.querySelectorAll('g[data-testid^="edge-f"]')].filter((group) => group.querySelector('path[d*=" A"]')).map((group) => group.getAttribute('data-testid'))).toEqual(['edge-f1000000-0000-4000-8000-000000000002']))
    await expect(canvasElement.querySelector('[data-testid="edge-f1000000-0000-4000-8000-000000000003"] path')!.getAttribute('d')).toContain('C')
    // a selected line shows its course in the toolbar
    await userEvent.click(line)
    const group = await canvas.findByRole('group', { name: 'Course of the connection' })
    await expect(within(group).getAllByRole('button').map((button) => button.textContent?.trim())).toEqual(['Right-angled', 'Straight', 'Curved'])
    await expect(within(group).getByRole('button', { name: 'Right-angled' })).toHaveAttribute('aria-pressed', 'true')
    await userEvent.click(within(group).getByRole('button', { name: 'Curved' }))
    await waitFor(() => expect(within(group).getByRole('button', { name: 'Curved' })).toHaveAttribute('aria-pressed', 'true'))
  },
}

/** Placing the second end of a connection offers it; nothing is added until "Show all" or "Choose…". */
export const OfferedConnections: Story = {
  args: {
    id: ID,
    fetchFn: diagramApi({
      me: ME_DIAGRAM_WRITER,
      shapes: [SHAPES[1]!],
      offers: [{ connection: { id: 21, name: 'SAP ERP → Salesforce', metatypeId: METATYPE_FLOW, imported: false }, sourceEntityId: 12, targetEntityId: 13 }],
    }),
  },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'Add existing' }))
    const dialog = within(await within(document.body).findByTestId('add-existing-dialog'))
    await userEvent.type(await dialog.findByRole('textbox'), 'SAP ERP')
    await userEvent.click(await dialog.findByRole('button', { name: /SAP ERP/ }, { timeout: 4000 }))
    await expect(await canvas.findByText('1 connection available')).toBeInTheDocument()
    await expect(canvas.queryByRole('button', { name: 'Connection SAP ERP → Salesforce' })).toBeNull()
    // the dialog has closed: while it fades out, the page does not take pointer input
    await waitFor(() => expect(getComputedStyle((canvas.getByRole('button', { name: 'Show all' }))).pointerEvents).not.toBe('none'))
    await userEvent.click(await canvas.findByRole('button', { name: 'Show all' }))
    await expect(await canvas.findByRole('button', { name: 'Connection SAP ERP → Salesforce' })).toBeInTheDocument()
  },
}

/** "Add connected element" places a new element at the default length of the connection type, joined by a new connection. */
export const ConnectedElement: Story = {
  args: { id: ID, fetchFn: diagramApi({ me: ME_DIAGRAM_WRITER, shapes: SHAPES, edges: EDGES }) },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByText('SAP ERP'))
    await userEvent.click(canvas.getByRole('button', { name: 'Add connected element' }))
    const dialog = within(await within(document.body).findByTestId('connected-dialog'))
    await waitFor(() => expect(dialog.getByRole('button', { name: 'Add' })).toBeEnabled())
    await userEvent.click(dialog.getByRole('button', { name: 'Add' }))
    await userEvent.type(await canvas.findByRole('textbox', { name: /Name of the new/ }), 'Billing{Enter}')
    await expect(await canvas.findByRole('button', { name: 'Connection SAP ERP → Billing' })).toBeInTheDocument()
  },
}

/** A reader sees the edges and their details, but cannot draw, move or remove them. */
export const EdgesReadOnly: Story = {
  args: { id: ID, fetchFn: diagramApi({ me: ME_DIAGRAM_READER, shapes: SHAPES, edges: EDGES }) },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'Connection SAP ERP → Salesforce' }))
    await expect(await canvas.findByText('You may view the values, but not change them.')).toBeInTheDocument()
    await expect(canvas.queryByRole('button', { name: 'Add connected element' })).toBeNull()
  },
}

/** "Delete from repository" shows what the deletion takes along: children, connections and the active solutions (s17-entity-delete). */
export const DeleteFromRepository: Story = {
  args: {
    id: ID,
    fetchFn: diagramApi({
      me: ME_DIAGRAM_ARCHITECT,
      shapes: SHAPES,
      edges: EDGES,
      deletion: { previews: { 12: { childCount: 3, connectionCount: 4, solutions: [{ id: 's1', name: 'Finance Upgrade', deltaCount: 2 }] } } },
    }),
  },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByText('SAP ERP'))
    await userEvent.keyboard('{Control>}{Delete}{/Control}')
    const dialog = within(await within(document.body).findByTestId('repository-delete-dialog'))
    await expect(await dialog.findByText('3 children are deleted with it, on all levels.')).toBeInTheDocument()
    await expect(dialog.getByText('4 connections are deleted with it.')).toBeInTheDocument()
    await expect(dialog.getByText('Finance Upgrade: 2 changes')).toBeInTheDocument()
    await userEvent.click(dialog.getByRole('button', { name: 'Delete from repository' }))
    await waitFor(() => expect(canvas.queryByText('SAP ERP')).toBeNull())
  },
}

/** "Finance Suite" holds its children "Billing" and "Invoicing" as nested shapes: the container grew with them (US-074 nesting). */
const NESTED = [
  shape({ id: 'd1000000-0000-4000-8000-000000000015', entity: { id: 15, name: 'Finance Suite', metatypeId: METATYPE_COMPONENT, childCount: 2, parentEntityId: null, imported: false }, x: 40, y: 40, width: 330, height: 120 }),
  shape({ id: 'd1000000-0000-4000-8000-000000000016', entity: { id: 16, name: 'Billing', metatypeId: METATYPE_COMPONENT, childCount: 0, parentEntityId: 15, imported: false }, parentShapeId: 'd1000000-0000-4000-8000-000000000015', x: 50, y: 74, width: 120, height: 40 }),
  shape({ id: 'd1000000-0000-4000-8000-000000000017', entity: { id: 17, name: 'Invoicing', metatypeId: METATYPE_COMPONENT, childCount: 0, parentEntityId: 15, imported: false }, parentShapeId: 'd1000000-0000-4000-8000-000000000015', x: 180, y: 74, width: 120, height: 40 }),
  shape({ id: 'd1000000-0000-4000-8000-000000000012', entity: { id: 12, name: 'SAP ERP', metatypeId: METATYPE_COMPONENT, childCount: 0, parentEntityId: null, imported: false }, x: 460, y: 74 }),
]

/** Nested shapes: the children lie in their container, which holds them and carries its name above them. */
export const NestedShapes: Story = {
  args: { id: ID, fetchFn: diagramApi({ me: ME_DIAGRAM_WRITER, shapes: NESTED, entities: [...ENTITIES, FINANCE_SUITE] }) },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('Finance Suite')).toBeInTheDocument()
    await expect(canvas.getByText('Billing')).toBeInTheDocument()
    await expect(canvas.getByText('Invoicing')).toBeInTheDocument()
    await expect(canvas.getByRole('button', { name: 'Undo' })).toBeDisabled()
  },
}

/** Placing an entity with children asks whether they are shown; "Show children" nests them in a grid and grows the entity. */
export const ShowChildren: Story = {
  // every shape takes children in a viewpoint of another notation than `bpmn2` (design D5 of us-074-bpmn-process-diagrams)
  args: { id: ID, fetchFn: diagramApi({ me: ME_DIAGRAM_WRITER, shapes: [], entities: [...ENTITIES, FINANCE_SUITE], viewpoint: { ...viewpointConfigs()[0]!, notation: 'generic' } }) },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'Add existing' }))
    const dialog = within(await within(document.body).findByTestId('add-existing-dialog'))
    await userEvent.type(await dialog.findByRole('textbox'), 'Finance')
    await userEvent.click(await dialog.findByRole('button', { name: /Finance Suite/ }, { timeout: 4000 }))
    const question = within(await within(document.body).findByTestId('children-dialog'))
    await userEvent.click(question.getByRole('button', { name: 'Show children' }))
    await expect(await canvas.findByText('Billing')).toBeInTheDocument()
    await expect(canvas.getByText('Invoicing')).toBeInTheDocument()
    // a child of a type the viewpoint does not allow is named, not placed
    await expect(canvas.getByText(/Not placed, because the viewpoint does not allow their type: Ledger/)).toBeInTheDocument()
  },
}

/** A child shown elsewhere is not nested twice: a hierarchy line runs from its parent to it. */
export const HierarchyLine: Story = {
  args: {
    id: ID,
    fetchFn: diagramApi({
      me: ME_DIAGRAM_WRITER,
      shapes: [NESTED[0]!, NESTED[3]!],
      lines: [{ id: 'a0000000-0000-4000-8000-000000000001', parentShapeId: NESTED[0]!.id, childShapeId: NESTED[3]!.id }],
      entities: [...ENTITIES, FINANCE_SUITE],
    }),
  },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByRole('button', { name: 'Hierarchy line Finance Suite → SAP ERP' })).toBeInTheDocument()
    await expect(canvas.getByText('SAP ERP')).toBeInTheDocument()
  },
}

/** Moving a shape into a container or out of it asks "New parent?"; "No" changes only the picture. */
export const NewParentQuestion: Story = {
  render: () => ({
    components: { NewParentDialog },
    template: '<NewParentDialog :open="true" name="SAP ERP" parent="Finance Suite" />',
  }),
  play: async ({ canvasElement }) => {
    const body = within(canvasElement.ownerDocument.body)
    await expect(await body.findByText('Make Finance Suite the parent of SAP ERP?')).toBeInTheDocument()
    await expect(body.getByRole('button', { name: 'Yes' })).toBeInTheDocument()
    await expect(body.getByRole('button', { name: 'No' })).toBeInTheDocument()
  },
}

/** After a viewpoint change: the shape and edge of types the viewpoint does not allow are conflicts, marked with a text, listed, and removed from the diagram. */
const CONFLICT_SHAPES = [SHAPES[0]!, SHAPES[1]!, { ...SHAPES[2]!, missingMandatory: [], conflict: true }]
const CONFLICT_EDGES = [edge({ points: [{ x: 200, y: 120 }], conflict: true })]

export const Conflicts: Story = {
  args: { id: ID, fetchFn: diagramApi({ me: ME_DIAGRAM_WRITER, shapes: CONFLICT_SHAPES, edges: CONFLICT_EDGES }) },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('Conflicts (2)')).toBeInTheDocument()
    await expect(canvas.getAllByText('Conflict: type not allowed in this viewpoint').length).toBeGreaterThan(0)
    await expect(canvas.getByRole('button', { name: 'Select shape Invoice Approval' })).toBeInTheDocument()
    await expect(canvas.getByRole('button', { name: 'Remove from diagram: Invoice Approval' })).toBeInTheDocument()
    await userEvent.click(canvas.getByRole('button', { name: 'Remove all conflicts' }))
    await waitFor(() => expect(canvas.queryByText(/^Conflicts \(/)).toBeNull())
  },
}

/** A change refused because conflicts are left: the list stays and says what to do. */
export const ConflictsBlockSave: Story = {
  args: {
    id: ID,
    fetchFn: diagramApi({ me: ME_DIAGRAM_WRITER, shapes: CONFLICT_SHAPES, edges: CONFLICT_EDGES }),
    startSession: () => editingSession(() => ({ ok: false, code: 'diagram-conflicts', target: SHAPES[2]!.id, index: 0, message: 'conflict' })),
  },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'Remove from diagram: Invoice Approval' }))
    await expect(await canvas.findByText(/The diagram was not saved: it still has conflicts/)).toBeInTheDocument()
  },
}

/** A reader sees the marks and the list of conflicts without the actions. */
export const ConflictsReadOnly: Story = {
  args: { id: ID, fetchFn: diagramApi({ me: ME_DIAGRAM_READER, shapes: CONFLICT_SHAPES, edges: CONFLICT_EDGES }) },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('Conflicts (2)')).toBeInTheDocument()
    await expect(canvas.queryByRole('button', { name: 'Remove all conflicts' })).toBeNull()
    await expect(canvas.queryByRole('button', { name: /^Remove from diagram: / })).toBeNull()
  },
}

/** "Change viewpoint": the viewpoints to choose from, and before the change the shapes and edges that become conflicts. */
export const ChangeViewpoint: Story = {
  args: { id: ID, fetchFn: diagramApi({ me: ME_DIAGRAM_WRITER, shapes: SHAPES, edges: EDGES, viewpoints: viewpointConfigs() }) },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'Change viewpoint' }))
    const body = within(canvasElement.ownerDocument.body)
    const dialog = within(await body.findByTestId('viewpoint-change-form'))
    await userEvent.click(await dialog.findByRole('radio', { name: /Integration View/ }))
    await expect(await dialog.findByText('1 shape becomes a conflict.')).toBeInTheDocument()
    await expect(dialog.getByText('1 edge becomes a conflict.')).toBeInTheDocument()
    await expect(dialog.getByRole('button', { name: 'Change viewpoint' })).toBeEnabled()
  },
}

/**
 * A BPMN process (us-074-bpmn-process-diagrams): two pools, the first with the lanes "Sales" and "Back office",
 * tasks, events, gateway, sub-process, text annotation and group drawn with their BPMN symbols, the flows with
 * their lines, and the sequence flow from "Ship order" to "Deliver goods" across the pool boundary marked with a
 * warning. The stencil list is grouped.
 */
const PROCESS = [
  bpmnShape('p-customer', 'Customer', 'pool', 0, 0, 820, 360),
  bpmnShape('p-sales', 'Sales', 'lane', 30, 0, 790, 180, 'p-customer'),
  bpmnShape('p-office', 'Back office', 'lane', 30, 180, 790, 180, 'p-customer'),
  bpmnShape('p-start', 'Order received', 'messageStart', 60, 70, 27, 27, 'p-sales'),
  bpmnShape('p-check', 'Check order', 'userTask', 140, 50, 90, 60, 'p-sales'),
  bpmnShape('p-valid', 'Valid?', 'gateway', 280, 60, 38, 38, 'p-sales'),
  bpmnShape('p-ship', 'Ship order', 'task', 380, 50, 90, 60, 'p-sales'),
  bpmnShape('p-note', 'Pays within 14 days', 'textAnnotation', 600, 50, 120, 45, 'p-sales'),
  bpmnShape('p-sub', 'Pack items', 'subProcess', 100, 200, 270, 140, 'p-office'),
  bpmnShape('p-pack', 'Scan item', 'task', 120, 245, 90, 60, 'p-sub'),
  bpmnShape('p-wait', 'Payment received', 'catchEvent', 420, 250, 27, 27, 'p-office'),
  bpmnShape('p-end', 'Order closed', 'endEvent', 540, 250, 27, 27, 'p-office'),
  bpmnShape('p-group', 'Billing steps', 'group', 620, 200, 170, 140, 'p-office'),
  bpmnShape('p-supplier', 'Supplier', 'pool', 0, 440, 820, 160),
  bpmnShape('p-deliver', 'Deliver goods', 'task', 380, 490, 90, 60, 'p-supplier'),
]
const PROCESS_EDGES = [
  bpmnEdge('f-1', 'sequenceFlow', 'p-start', 'p-check', 'Order received → Check order'),
  bpmnEdge('f-2', 'sequenceFlow', 'p-check', 'p-valid', 'Check order → Valid?'),
  bpmnEdge('f-3', 'sequenceFlow', 'p-valid', 'p-ship', 'Valid? → Ship order'),
  bpmnEdge('f-4', 'messageFlow', 'p-customer', 'p-supplier', 'Customer → Supplier'),
  bpmnEdge('f-5', 'sequenceFlow', 'p-ship', 'p-deliver', 'Ship order → Deliver goods'),
  bpmnEdge('f-6', 'association', 'p-note', 'p-check', 'Pays within 14 days → Check order'),
]

export const BpmnProcess: Story = {
  args: { id: ID, fetchFn: diagramApi({ me: ME_DIAGRAM_WRITER, shapes: PROCESS, edges: PROCESS_EDGES, viewpoint: bpmnViewpoint() }) },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByRole('group', { name: 'User Task: Check order' })).toBeInTheDocument()
    await expect(canvas.getByRole('group', { name: 'Exclusive Gateway: Valid?' })).toBeInTheDocument()
    await expect(canvas.getByRole('group', { name: 'Pool: Customer' })).toBeInTheDocument()
    // the stencil list is grouped
    await expect(canvas.getByRole('group', { name: 'Pools and lanes' })).toBeInTheDocument()
    await expect(canvas.getByRole('group', { name: 'Activities' })).toBeInTheDocument()
    // the flow across the pool boundary is marked, the others are not
    await expect(canvas.getByRole('button', { name: '1 BPMN warning' })).toBeInTheDocument()
    await expect(canvas.getAllByText(/Sequence flow crosses a pool boundary/).length).toBeGreaterThan(0)
    await expect(canvas.getByRole('button', { name: 'Connection Order received → Check order' })).toBeInTheDocument()
  },
}

// lanes that stack in a pool, nested lanes and a collapsed sub-process (us-074-bpmn-pools-and-lanes)
const LANES = [
  bpmnShape('l-pool', 'Customer', 'pool', 0, 0, 760, 400),
  bpmnShape('l-sales', 'Sales', 'lane', 30, 0, 730, 160, 'l-pool'),
  bpmnShape('l-office', 'Back office', 'lane', 30, 160, 730, 240, 'l-pool'),
  bpmnShape('l-billing', 'Billing', 'lane', 60, 160, 700, 110, 'l-office'),
  bpmnShape('l-shipping', 'Shipping', 'lane', 60, 270, 700, 130, 'l-office'),
  bpmnShape('l-check', 'Check order', 'userTask', 100, 50, 90, 60, 'l-sales'),
  bpmnShape('l-invoice', 'Send invoice', 'task', 120, 190, 90, 60, 'l-billing'),
  { ...bpmnShape('l-pack', 'Pack items', 'subProcess', 120, 290, 270, 100, 'l-shipping'), collapsed: true },
  bpmnShape('l-scan', 'Scan item', 'task', 140, 320, 90, 60, 'l-pack'),
]

/** Lanes stack in a pool, nested lanes stack in their lane, and a collapsed sub-process hides its content. */
export const StackedLanes: Story = {
  args: { id: ID, fetchFn: diagramApi({ me: ME_DIAGRAM_WRITER, shapes: LANES, viewpoint: bpmnViewpoint() }) },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByRole('group', { name: 'Lane: Billing' })).toBeInTheDocument()
    await expect(canvas.getByRole('group', { name: 'Lane: Shipping' })).toBeInTheDocument()
    // the sub-process is collapsed: its task is hidden and the button expands it
    await expect(canvas.queryByRole('group', { name: 'Task: Scan item' })).toBeNull()
    await userEvent.click(canvas.getByRole('button', { name: 'Expand sub-process Pack items' }))
    await waitFor(() => expect(canvas.getByRole('button', { name: 'Collapse sub-process Pack items' })).toBeInTheDocument())
    await expect(canvas.getByText('Scan item')).toBeInTheDocument()
    // and collapses again: real pointer clicks reach the toggle although Vue Flow selects the node on the same click
    await userEvent.click(canvas.getByRole('button', { name: 'Collapse sub-process Pack items' }))
    await waitFor(() => expect(canvas.getByRole('button', { name: 'Expand sub-process Pack items' })).toBeInTheDocument())
    await expect(canvas.queryByText('Scan item')).toBeNull()
  },
}

/** A selected lane offers the icons to insert a lane next to it; a reader sees none. */
export const InsertLane: Story = {
  args: { id: ID, fetchFn: diagramApi({ me: ME_DIAGRAM_WRITER, shapes: LANES, viewpoint: bpmnViewpoint() }) },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('group', { name: 'Lane: Sales' }))
    await expect(await canvas.findByRole('button', { name: 'Insert lane above' })).toBeInTheDocument()
    await userEvent.click(canvas.getByRole('button', { name: 'Insert lane below' }))
    await expect(await canvas.findByRole('textbox', { name: /Name of the new/ })).toBeInTheDocument()
  },
}

export const InsertLaneReadOnly: Story = {
  args: { id: ID, fetchFn: diagramApi({ me: ME_DIAGRAM_READER, shapes: LANES, viewpoint: bpmnViewpoint() }) },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('group', { name: 'Lane: Sales' }))
    await expect(canvas.queryByRole('button', { name: 'Insert lane below' })).toBeNull()
  },
}

// a vertical pool: the label band at the top and the lanes side by side
const VERTICAL = [
  { ...bpmnShape('v-pool', 'Customer', 'pool', 0, 0, 420, 420), orientation: 'vertical' as const },
  bpmnShape('v-sales', 'Sales', 'lane', 0, 30, 200, 390, 'v-pool'),
  bpmnShape('v-office', 'Back office', 'lane', 200, 30, 220, 390, 'v-pool'),
  bpmnShape('v-check', 'Check order', 'userTask', 50, 90, 90, 60, 'v-sales'),
  bpmnShape('v-ship', 'Ship order', 'task', 250, 200, 90, 60, 'v-office'),
]

/** A vertical pool with lanes side by side; its lane offers the icons "Insert lane left" and "Insert lane right". */
export const VerticalPool: Story = {
  args: { id: ID, fetchFn: diagramApi({ me: ME_DIAGRAM_WRITER, shapes: VERTICAL, viewpoint: bpmnViewpoint() }) },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('group', { name: 'Lane: Sales' }))
    await expect(await canvas.findByRole('button', { name: 'Insert lane left' })).toBeInTheDocument()
    await expect(canvas.getByRole('button', { name: 'Insert lane right' })).toBeInTheDocument()
  },
}

// assignments of lanes, pools and tasks (us-075-lane-assignments): the badge and chips of a lane, the avatar of a user task,
// the assignment search and the lanes of roles that assign instead of nest
const ASSIGNED = [
  bpmnShape('a-pool', 'Customer', 'pool', 0, 0, 760, 300),
  withAssignments(bpmnShape('a-lane', 'Purchasing', 'lane', 30, 0, 730, 150, 'a-pool'), { orgUnits: [assignment('Purchasing Department', 701)], roles: [assignment('Approver', 711), assignment('Reviewer', 712)] }),
  bpmnShape('a-clerk', 'Sales', 'lane', 30, 150, 730, 150, 'a-pool'),
  withAssignments(bpmnShape('a-task', 'Approve order', 'userTask', 120, 40, 90, 60, 'a-lane'), { persons: [assignment('Maria Müller', 721)] }),
  bpmnShape('a-plain', 'Check order', 'task', 300, 40, 90, 60, 'a-lane'),
]

const ASSIGNMENT_ARGS = {
  organization: organizationModel(),
  metatypes: organizationMetatypes(),
  assignmentTargets: assignmentTargets(),
  viewpoint: bpmnViewpoint(),
}

/** A lane shows the badge of its organizational unit and the chips of its roles, a user task the avatar of its person. */
export const LaneAssignments: Story = {
  // the assignment shows while it is sent: the server has not answered yet
  args: { id: ID, fetchFn: diagramApi({ me: ME_DIAGRAM_WRITER, shapes: ASSIGNED, ...ASSIGNMENT_ARGS }), startSession: () => waitingSession() },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('Purchasing Department')).toBeInTheDocument()
    await expect(canvas.getByText('Approver')).toBeInTheDocument()
    await expect(canvas.getByText('Reviewer')).toBeInTheDocument()
    // a real right click opens the context menu of the lane without an entry for the saved unit (replacing it needs entity:delete)
    const sales = await canvas.findByRole('group', { name: 'Lane: Sales' })
    await userEvent.pointer({ keys: '[MouseRight]', target: sales })
    await userEvent.click(await within(document.body).findByRole('menuitem', { name: 'Assign organizational unit' }))
    const dialog = within(await within(document.body).findByRole('dialog'))
    await userEvent.click(await dialog.findByRole('button', { name: /Sales Division/ }))
    await waitFor(() => expect(canvas.getByText('Sales Division')).toBeInTheDocument())
  },
}

/** The details panel of a user task lists its responsible person; "Add" searches the persons. */
export const UserTaskPerson: Story = {
  args: { id: ID, fetchFn: diagramApi({ me: ME_DIAGRAM_WRITER, shapes: ASSIGNED, entityStates: entityStatesOf(ASSIGNED), ...ASSIGNMENT_ARGS }) },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTitle('Maria Müller')).toHaveTextContent('MM')
    await userEvent.click(await canvas.findByRole('group', { name: 'User Task: Approve order' }))
    await expect(await canvas.findByText('Responsible person')).toBeInTheDocument()
    await userEvent.click(await canvas.findByTestId('details-assignment-add-person'))
    const dialog = within(await within(document.body).findByRole('dialog'))
    await userEvent.click(await dialog.findByRole('button', { name: /Kurt Weber/ }))
    await expect(await canvas.findByText('More than one responsible person')).toBeInTheDocument()
  },
}

/** A reader sees the badge, chips and avatar without a menu entry or "×". */
export const LaneAssignmentsReadOnly: Story = {
  args: { id: ID, fetchFn: diagramApi({ me: ME_DIAGRAM_READER, shapes: ASSIGNED, ...ASSIGNMENT_ARGS }) },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('Purchasing Department')).toBeInTheDocument()
    await expect(canvas.queryByRole('button', { name: /^Remove / })).toBeNull()
    await userEvent.pointer({ keys: '[MouseRight]', target: await canvas.findByRole('group', { name: 'Lane: Purchasing' }) })
    await expect(within(document.body).queryByRole('menuitem', { name: 'Assign role' })).toBeNull()
  },
}

// the viewpoint maps "Role" to a lane and "Organizational Unit" to a pool: a task in a role lane is assigned to the role
const ROLE_LANES = [
  bpmnShape('r-pool', 'Order handling', 'pool', 0, 0, 760, 320),
  orgShape('r-approver', 'Approver', 'role', 30, 0, 730, 160, 'r-pool'),
  orgShape('r-clerk', 'Clerk', 'role', 30, 160, 730, 160, 'r-pool'),
  withAssignments(bpmnShape('r-task', 'Approve order', 'userTask', 120, 40, 90, 60, 'r-approver'), { roles: [assignment('Approver', 0)] }),
]

/** A task dragged from one role lane to the other is assigned to the new role instead of nested; the question "New parent?" does not come. */
export const RoleLanes: Story = {
  args: { id: ID, fetchFn: diagramApi({ me: ME_DIAGRAM_ARCHITECT, shapes: ROLE_LANES, ...ASSIGNMENT_ARGS, viewpoint: organizationViewpoint() }) },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const task = await canvas.findByRole('group', { name: 'User Task: Approve order' })
    const box = task.getBoundingClientRect()
    const from = { clientX: box.x + box.width / 2, clientY: box.y + box.height / 2 }
    // a real pointer drag: press, move down by a lane, release
    await userEvent.pointer([
      { keys: '[MouseLeft>]', target: task, coords: from },
      { target: task, coords: { clientX: from.clientX, clientY: from.clientY + 60 } },
      { target: task, coords: { clientX: from.clientX, clientY: from.clientY + 140 } },
      { keys: '[/MouseLeft]', target: task, coords: { clientX: from.clientX, clientY: from.clientY + 140 } },
    ])
    await expect(within(document.body).queryByRole('button', { name: 'Yes' })).toBeNull()
  },
}

export const RoleLanesReadOnly: Story = {
  args: { id: ID, fetchFn: diagramApi({ me: ME_DIAGRAM_READER, shapes: ROLE_LANES, ...ASSIGNMENT_ARGS, viewpoint: organizationViewpoint() }) },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByRole('group', { name: 'Role: Approver' })).toBeInTheDocument()
  },
}

// data objects and data stores (us-083-bpmn-data-objects): the symbols, a data association drawn with the pointer, its
// transformation and the elements that realize a data store
const DATA = [
  bpmnShape('x-order', 'Order', 'dataObject', 60, 60, 36, 50),
  { ...bpmnShape('x-orders', 'Orders', 'dataObject', 60, 180, 36, 50), collection: true },
  bpmnShape('x-review', 'Review order', 'userTask', 320, 50, 90, 60),
  withAssignments(bpmnShape('x-db', 'Order DB', 'dataStore', 620, 55, 50, 50), { realizedBy: [assignment('PostgreSQL', 801)] }),
]

const DATA_ARGS = {
  ...ASSIGNMENT_ARGS,
  shapes: DATA,
  entityStates: entityStatesOf(DATA),
  allowed: allowedDataConnections,
  assignmentTargets: { ...assignmentTargets(), realizer: [{ id: 802, name: 'Redis', metatype: { id: 'c2000000-0000-4000-8000-000000000012', name: 'System Software', abbreviation: 'SS' }, childCount: 0, parentEntityId: null }] },
}

/** The pointer centre of a handle of a shape. */
function handleOf(canvasElement: HTMLElement, shape: string, side: 'left' | 'right') {
  const node = canvasElement.querySelector(`[data-testid="shape-${shape}"]`)!.closest('.vue-flow__node')!
  const box = node.querySelector(`.vue-flow__handle[data-handleid="${side}"]`)!.getBoundingClientRect()
  return { handle: node.querySelector(`.vue-flow__handle[data-handleid="${side}"]`)!, coords: { clientX: box.x + box.width / 2, clientY: box.y + box.height / 2 } }
}

/** A data object is a document, with three bars for a collection, a data store a cylinder with the badge of its realizing element. */
export const DataObjects: Story = {
  args: { id: ID, fetchFn: diagramApi({ me: ME_DIAGRAM_WRITER, ...DATA_ARGS }) },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByRole('group', { name: 'BPMN Data Object: Order' })).toBeInTheDocument()
    await expect(canvas.getByRole('group', { name: 'BPMN Data Store: Order DB' })).toBeInTheDocument()
    await expect(canvasElement.querySelectorAll('[data-testid="collection-marker"]')).toHaveLength(1)
    await expect(canvas.getByTestId('realizer-badge')).toHaveTextContent('PostgreSQL')
    await expect(canvas.getByRole('group', { name: 'Data' })).toBeInTheDocument()
    // a real pointer drag from the task to the data object draws the output association and opens its details
    const from = handleOf(canvasElement, 'x-review', 'left')
    const to = handleOf(canvasElement, 'x-order', 'right')
    await userEvent.pointer([
      { keys: '[MouseLeft>]', target: from.handle, coords: from.coords },
      { target: to.handle, coords: { clientX: (from.coords.clientX + to.coords.clientX) / 2, clientY: (from.coords.clientY + to.coords.clientY) / 2 } },
      { target: to.handle, coords: to.coords },
      { keys: '[/MouseLeft]', target: to.handle, coords: to.coords },
    ])
    await expect(await canvas.findByRole('button', { name: 'Connection Review order → Order' })).toBeInTheDocument()
    await expect(await canvas.findByText('Transformation type')).toBeInTheDocument()
    const attributes = within(await canvas.findByTestId('tag-input'))
    await userEvent.type(attributes.getByRole('textbox'), 'status{Enter}reviewedBy{Enter}')
    await expect(await canvas.findByText('reviewedBy')).toBeInTheDocument()
  },
}

/** "Realized by…" on the context menu of a data store searches any element and shows it as a badge; a reader sees the badge only. */
export const RealizedBy: Story = {
  // the badge shows while the realization is sent: the server has not answered yet
  args: { id: ID, fetchFn: diagramApi({ me: ME_DIAGRAM_WRITER, ...DATA_ARGS }), startSession: () => waitingSession() },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.pointer({ keys: '[MouseRight]', target: await canvas.findByRole('group', { name: 'BPMN Data Store: Order DB' }) })
    await userEvent.click(await within(document.body).findByRole('menuitem', { name: 'Realized by…' }))
    const dialog = within(await within(document.body).findByRole('dialog'))
    await expect(dialog.queryByRole('button', { name: /Create new/ })).toBeNull()
    await userEvent.click(await dialog.findByRole('button', { name: /Redis/ }))
    await waitFor(() => expect(canvas.getAllByTestId('realizer-badge')).toHaveLength(2))
  },
}

export const RealizedByReadOnly: Story = {
  args: { id: ID, fetchFn: diagramApi({ me: ME_DIAGRAM_READER, ...DATA_ARGS }) },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('realizer-badge')).toHaveTextContent('PostgreSQL')
    await expect(canvas.queryByRole('button', { name: /^Remove / })).toBeNull()
    await expect(within(document.body).queryByRole('menuitem', { name: 'Realized by…' })).toBeNull()
  },
}

/**
 * The edge of a data flow carries three further connections (n-connections, US-066, US-067): an indicator with the count
 * opens the panel with a double click; it lists the connections per type, "Add" searches the targets and "×" removes one.
 */
export const NConnections: Story = {
  args: {
    id: ID,
    fetchFn: diagramApi({
      me: ME_DIAGRAM_ARCHITECT,
      shapes: SHAPES,
      edges: EDGES,
      nEntries: [
        { id: 103, edgeConnectionId: 21, metatypeId: METATYPE_CARRIES, metatypeName: 'Carries Data', targetId: 42, targetName: 'Customer Master', targetMetatypeName: 'Data Object' },
        { id: 104, edgeConnectionId: 21, metatypeId: METATYPE_CARRIES, metatypeName: 'Carries Data', targetId: 43, targetName: 'Invoice', targetMetatypeName: 'Data Object' },
        { id: 105, edgeConnectionId: 21, metatypeId: METATYPE_SECURITY, metatypeName: 'Security Control', targetId: 44, targetName: 'Firewall', targetMetatypeName: 'Control' },
      ],
      nTargets: [{ id: 77, name: 'Order Item', metatype: { id: 'c1000000-0000-4000-8000-0000000000a2', name: 'Data Object', abbreviation: 'DO' }, childCount: 0, parentEntityId: null }],
    }),
  },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    // a real double click on the indicator opens the panel and adds no bend point
    await userEvent.dblClick(await canvas.findByRole('button', { name: '3 further connections' }))
    const panel = await canvas.findByTestId('n-panel')
    await expect(within(panel).getByText('Carries Data (2)')).toBeInTheDocument()
    await expect(within(panel).getByText('Security Control (1)')).toBeInTheDocument()
    await expect(await within(panel).findAllByTestId('n-entry')).toHaveLength(3)
    // only the bend point the edge has already: the double click on the indicator added none
    await expect(canvas.queryAllByTestId(/^edge-bend-/)).toHaveLength(1)
    // a chip keeps only its connections while all are active
    await userEvent.click(within(panel).getByRole('button', { name: 'Security Control (1)' }))
    await expect(within(panel).getAllByTestId('n-entry')).toHaveLength(1)
    await userEvent.click(within(panel).getByRole('button', { name: 'Security Control (1)' }))
    await expect(await within(panel).findAllByTestId('n-entry')).toHaveLength(3)
    // "Add": the target is searched, the new connection is marked unsaved
    await userEvent.click(within(panel).getByRole('button', { name: 'Add' }))
    await userEvent.type(await within(panel).findByTestId('n-add-search'), 'order')
    await userEvent.click(await within(panel).findByTestId('n-add-option'))
    await expect(await within(panel).findByTestId('n-entry-added')).toHaveTextContent('Carries Data → Order Item')
  },
}

/** Live collaboration (US-161): three participants, the pointer of one and the selection of another on the canvas. */
export const Collaboration: Story = {
  args: {
    id: ID,
    fetchFn: diagramApi({ me: ME_DIAGRAM_WRITER, shapes: SHAPES, edges: EDGES }),
    startSession: () =>
      fakeSession({
        participants: PEOPLE.slice(0, 3),
        pointers: { 'p-michael': { x: 150, y: 110 } },
        selections: { 'p-franz': [SHAPES[1].id] },
      }),
  },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('SAP ERP')).toBeInTheDocument()
    await expect(await canvas.findByRole('list', { name: 'Participants (3)' })).toBeInTheDocument()
    await expect(canvas.getByRole('img', { name: 'Kurt Keller (you)' })).toBeInTheDocument()
    await expect(canvas.getByRole('status')).toHaveTextContent('Live')
    await expect(await canvas.findByTestId('presence-pointer-p-michael')).toBeInTheDocument()
    await expect(canvas.getAllByTestId(/^presence-outline-/)).toHaveLength(1)
  },
}

/** Another person moves a shape (US-163): it is drawn at the relayed place with an outline in the colour of the person; the saved place is unchanged. */
export const RemoteDrag: Story = {
  args: {
    id: ID,
    fetchFn: diagramApi({ me: ME_DIAGRAM_WRITER, shapes: SHAPES, edges: EDGES }),
    startSession: () =>
      fakeSession({
        participants: PEOPLE.slice(0, 2),
        // the drag does not time out while the story is shown
        drags: { 'p-michael': { shapes: [{ id: SHAPES[1].id, x: 300, y: 260, width: 120, height: 40 }], at: Date.now() + 3_600_000 } },
      }),
  },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    const moved = (await canvas.findByText('Salesforce')).closest('[data-remote-drag]') as HTMLElement
    await expect(moved).not.toBeNull()
    await expect(moved).toHaveAttribute('data-remote-drag', 'true')
    // the other shapes are not marked
    await expect(canvas.getByTestId(`shape-${SHAPES[0].id}`)).not.toHaveAttribute('data-remote-drag')
  },
}

const ADDED_SHAPE = shape({ id: 'd1000000-0000-4000-8000-0000000000a1', entity: { id: 40, name: 'CRM Cloud', metatypeId: METATYPE_COMPONENT, childCount: 0, parentEntityId: null, imported: false }, x: 420, y: 180 })
const addedApi = diagramApi({ me: ME_DIAGRAM_WRITER, shapes: SHAPES, edges: EDGES })
const addedSession = fakeSession({ participants: PEOPLE.slice(0, 2) })

/** Another person adds a shape (US-163): it appears without a reload while the details panel stays open with the input typed so far. */
export const RemoteShapeAdded: Story = {
  args: { id: ID, fetchFn: addedApi, startSession: () => addedSession },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByText('SAP ERP'))
    const input = await canvas.findByTestId('details-name')
    await userEvent.clear(input)
    await userEvent.type(input, 'SAP ERP 2')
    await expect(canvas.queryByText('CRM Cloud')).toBeNull()
    addedApi.state.shapes.push(structuredClone(ADDED_SHAPE))
    addedSession.handlers.applied?.({ serverSeq: 3, diagramVersion: 3, author: { participantId: 'p-michael', personId: 2, displayName: 'Michael Meier' }, op: { kind: 'shape.add', target: ADDED_SHAPE.id, entityId: 40 } })
    await expect(await canvas.findByText('CRM Cloud')).toBeInTheDocument()
    await expect(canvas.getByTestId('details-name')).toHaveValue('SAP ERP 2')
  },
}

/** "Undo" takes back the last own gesture; the button names the shortcut. */
export const Undo: Story = {
  args: {
    id: ID,
    fetchFn: diagramApi({ me: ME_DIAGRAM_WRITER, shapes: SHAPES }),
    startSession: () => editingSession((ops) => ((ops[0] as unknown as { undoOf?: number }).undoOf === undefined ? { ok: true, serverSeq: 3, lastServerSeq: 3, diagramVersion: 3, old: ops.map(() => ({ x: 60 })), created: {} } : undefined)),
  },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByRole('button', { name: 'Undo' })).toBeDisabled()
    await userEvent.click(await canvas.findByText('SAP ERP'))
    await userEvent.keyboard('{ArrowRight}')
    await waitFor(() => expect(canvas.getByRole('button', { name: 'Undo' })).toBeEnabled())
    await userEvent.click(canvas.getByRole('button', { name: 'Undo' }))
    await waitFor(() => expect(canvas.getByRole('button', { name: 'Undo' })).toBeDisabled())
  },
}

/** The undo of a change another person changed since is refused and says who changed it. */
export const UndoSuperseded: Story = {
  args: {
    id: ID,
    fetchFn: diagramApi({ me: ME_DIAGRAM_WRITER, shapes: SHAPES }),
    startSession: () =>
      editingSession((ops) =>
        (ops[0] as unknown as { undoOf?: number }).undoOf === undefined
          ? { ok: true, serverSeq: 3, lastServerSeq: 3, diagramVersion: 3, old: ops.map(() => ({ x: 60 })), created: {} }
          : { ok: false, code: 'undo-superseded', target: null, index: 0, message: 'x', person: 'Michael Meier' },
      ),
  },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByText('SAP ERP'))
    await userEvent.keyboard('{ArrowRight}')
    await waitFor(() => expect(canvas.getByRole('button', { name: 'Undo' })).toBeEnabled())
    await userEvent.click(canvas.getByRole('button', { name: 'Undo' }))
    await expect(await canvas.findByText('Not undone: Michael Meier changed it since.')).toBeInTheDocument()
  },
}

/** The connection dropped: the canvas is read-only and says "Reconnecting…". */
export const Reconnecting: Story = {
  args: {
    id: ID,
    fetchFn: diagramApi({ me: ME_DIAGRAM_WRITER, shapes: SHAPES }),
    startSession: () => fakeSession({ status: 'reconnecting', participants: PEOPLE.slice(0, 1) }),
  },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('SAP ERP')).toBeInTheDocument()
    await expect((await canvas.findAllByText('Reconnecting…')).length).toBeGreaterThan(0)
    await expect(canvas.queryByRole('button', { name: 'Undo' })).toBeNull()
  },
}

/** Changes that were on the way when the connection dropped are named after the reconnect. */
export const ChangesNotSaved: Story = {
  args: {
    id: ID,
    fetchFn: diagramApi({ me: ME_DIAGRAM_WRITER, shapes: SHAPES }),
    startSession: () => editingSession(() => ({ ok: false, code: 'connection-lost', target: null, index: null, message: '' })),
  },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByText('SAP ERP'))
    await userEvent.keyboard('{ArrowRight}')
    await expect(await canvas.findByText('1 changes were not saved: SAP ERP.')).toBeInTheDocument()
  },
}

/** The write access ended: the canvas becomes read-only and says so. */
export const WriteAccessEnded: Story = {
  args: {
    id: ID,
    fetchFn: diagramApi({ me: ME_DIAGRAM_WRITER, shapes: SHAPES }),
    startSession: () => {
      const session = fakeSession({ participants: PEOPLE.slice(0, 1) })
      setTimeout(() => ((session.state as { canEdit: boolean }).canEdit = false), 300)
      return session
    },
  },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('You can no longer edit this diagram.')).toBeInTheDocument()
    await expect(canvas.queryByRole('button', { name: 'Undo' })).toBeNull()
  },
}

/** The API of the diagram with the key of the device store of offline changes (US-164). */
function withOfflineKey(api: ReturnType<typeof diagramApi>): ReturnType<typeof diagramApi> {
  const wrapped = (async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    if (url.pathname === '/api/v1/me/offline-key') {
      const key = btoa(String.fromCharCode(...new Uint8Array(32).fill(1))).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '')
      return new Response(JSON.stringify({ keyId: 'aaaaaaaaaaaaaaaa', key }), { status: 200, headers: { 'Content-Type': 'application/json' } })
    }
    return api(input, init)
  }) as typeof api
  wrapped.state = api.state
  return wrapped
}

const FIRST = 'd1000000-0000-4000-8000-000000000001'

/** The session is lost: the stencil list stays, a move is kept on this device and the status counts the changes. */
export const OfflineEditing: Story = {
  args: {
    id: ID,
    fetchFn: withOfflineKey(diagramApi({ me: ME_DIAGRAM_WRITER, shapes: SHAPES })),
    startSession: () => {
      const presence = editingSession()
      setTimeout(() => {
        presence.state.canEdit = false
        presence.state.offlineEditing = true
        presence.state.status = 'reconnecting'
      }, 300)
      return presence
    },
  },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('SAP ERP')).toBeInTheDocument()
    await waitFor(() => expect(canvas.getByTestId('collaboration-status')).toHaveTextContent('Offline'))
    await expect(canvas.getByRole('button', { name: 'Application Component' })).toBeInTheDocument()
    await userEvent.click(await canvas.findByText('SAP ERP'))
    await userEvent.keyboard('{ArrowRight}')
    await expect(await canvas.findByText('Offline – 1 change kept on this device')).toBeInTheDocument()
  },
}

/** The connection returned and one change was not applied, because another person moved the element meanwhile. */
export const ChangesNotApplied: Story = {
  args: {
    id: ID,
    fetchFn: withOfflineKey(diagramApi({ me: ME_DIAGRAM_WRITER, shapes: SHAPES })),
    startSession: () => {
      const presence = editingSession()
      presence.handle.answerReplay = (_base, groups) => ({
        ok: true,
        results: groups.map((_, index) => ({ index, outcome: 'conflict' as const, person: 'Kurt Keller', current: { [`shape:${FIRST}`]: { x: 300, y: 60, width: 120, height: 40 } } })),
      })
      setTimeout(() => {
        presence.state.canEdit = false
        presence.state.offlineEditing = true
        presence.state.status = 'reconnecting'
      }, 300)
      setTimeout(() => {
        presence.state.status = 'live'
        presence.state.canEdit = true
        presence.state.offlineEditing = false
        presence.handlers.resync?.()
      }, 3000)
      return presence
    },
  },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await waitFor(() => expect(canvas.getByTestId('collaboration-status')).toHaveTextContent('Offline'))
    await userEvent.click(await canvas.findByText('SAP ERP'))
    await userEvent.keyboard('{ArrowRight}')
    await expect(await canvas.findByText('Changes not applied (1)', undefined, { timeout: 8000 })).toBeInTheDocument()
    await expect(canvas.getByText('Kurt Keller changed it meanwhile')).toBeInTheDocument()
    await expect(canvas.getByRole('button', { name: 'Apply SAP ERP' })).toBeInTheDocument()
    await expect(canvas.getByRole('button', { name: 'Discard SAP ERP' })).toBeInTheDocument()
  },
}

// ---- sticky notes and comment threads (US-165, design D7 of us-165-diagram-notes-and-threads) ----

const NOTE_AUTHOR = { id: 21, name: 'Anna Alt' }
const stickyNote = (id: string, text: string, color: 'yellow' | 'blue' | 'green' | 'pink' | 'grey', x: number, y: number, linkedShapeIds: string[] = []) => ({
  id,
  text,
  color,
  hiddenInExport: false,
  x,
  y,
  width: 150,
  height: 70,
  z: 0,
  linkedShapeIds,
  createdBy: NOTE_AUTHOR,
  createdAt: '2026-12-18T10:00:00Z',
  updatedBy: NOTE_AUTHOR,
  updatedAt: '2026-12-18T10:00:00Z',
})
const NOTES = [
  stickyNote('e1000000-0000-4000-8000-000000000001', 'Interface to be **replaced** in Q3', 'yellow', 20, 260, [SHAPES[0].id]),
  stickyNote('e1000000-0000-4000-8000-000000000002', 'Owner: Finance', 'blue', 260, 260),
  stickyNote('e1000000-0000-4000-8000-000000000003', 'Decided in the board', 'green', 500, 260),
  stickyNote('e1000000-0000-4000-8000-000000000004', 'Open question', 'pink', 20, 380),
  stickyNote('e1000000-0000-4000-8000-000000000005', 'For the appendix', 'grey', 260, 380),
]
/** The diagram view of the stories with notes: the fake of the diagram gives them to the page. */
const withNotes = (me = ME_DIAGRAM_WRITER) => diagramApi({ me, shapes: SHAPES, edges: EDGES, notes: NOTES })

/** Sticky notes in the five colours, one linked to a shape with a dashed line; an editor adds a note, which appears at once. */
export const StickyNotes: Story = {
  args: { id: ID, fetchFn: withNotes() },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('note-text-e1000000-0000-4000-8000-000000000001')).toHaveTextContent('Interface to be replaced in Q3')
    await expect(canvas.getByTestId('note-link-e1000000-0000-4000-8000-000000000001-' + SHAPES[0].id)).toBeInTheDocument()
    await expect(canvas.getAllByRole('group', { name: /^Note: / })).toHaveLength(5)
    await userEvent.click(canvas.getByTestId('canvas-add-note'))
    await expect(await canvas.findByText('New note')).toBeInTheDocument()
  },
}

/** A reader sees the notes and gets no actions on them. */
export const StickyNotesReadOnly: Story = {
  args: { id: ID, fetchFn: withNotes(ME_DIAGRAM_READER) },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('note-text-e1000000-0000-4000-8000-000000000002')).toHaveTextContent('Owner: Finance')
    await expect(canvas.queryByTestId('canvas-add-note')).toBeNull()
    await expect(canvas.queryByTestId('note-actions-e1000000-0000-4000-8000-000000000002')).toBeNull()
  },
}

const THREAD_OPEN = 't1000000-0000-4000-8000-000000000001'
const THREAD_DETACHED = 't1000000-0000-4000-8000-000000000002'
const THREAD_RESOLVED = 't1000000-0000-4000-8000-000000000003'
const threadFixtures = () => [
  thread(THREAD_OPEN, [comment('c1', 'Is this interface still in use?'), comment('c2', 'Yes, until Q3.')], { anchor: { kind: 'shape', targetId: SHAPES[0].id, x: 180, y: 60 }, commentCount: 2 }),
  thread(THREAD_DETACHED, [comment('c3', 'This connection was removed.')], { anchor: { kind: 'shape', targetId: 'd1000000-0000-4000-8000-0000000000ff', x: 400, y: 100 }, detached: true }),
  thread(THREAD_RESOLVED, [comment('c4', 'Name fixed.')], { anchor: { kind: 'position', x: 300, y: 200 }, status: 'resolved' }),
]

/** Markers with the count of comments on the canvas, one marked Detached; resolved threads stay hidden until "Show resolved". */
export const CommentThreads: Story = {
  args: { id: ID, fetchFn: withThreads(diagramApi({ me: ME_DIAGRAM_READER, shapes: SHAPES, edges: EDGES }), threadFixtures()).fetch },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('thread-marker-' + THREAD_OPEN)).toHaveTextContent('2')
    await expect(canvas.getByTestId('thread-marker-' + THREAD_DETACHED)).toHaveAccessibleName(/Detached/)
    await expect(canvas.queryByTestId('thread-marker-' + THREAD_RESOLVED)).toBeNull()
    await userEvent.click(canvas.getByTestId('thread-marker-' + THREAD_OPEN))
    await userEvent.click(await canvas.findByTestId('thread-back'))
    await userEvent.click(await canvas.findByTestId('threads-show-resolved'))
    await expect(await canvas.findByTestId('thread-item-' + THREAD_RESOLVED)).toBeInTheDocument()
  },
}

/** The panel of a thread: the comments, a reply with a mention suggestion, "Resolve". A reader may comment. */
export const ThreadPanel: Story = {
  args: { id: ID, fetchFn: withThreads(diagramApi({ me: ME_DIAGRAM_READER, shapes: SHAPES, edges: EDGES }), threadFixtures()).fetch },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByTestId('thread-marker-' + THREAD_OPEN))
    await expect(await canvas.findByTestId('comment-text-c1')).toHaveTextContent('Is this interface still in use?')
    await userEvent.type(canvas.getByTestId('thread-reply-input'), 'Thanks @Eri')
    await expect(await canvas.findByRole('option', { name: 'Erika Muster' }, { timeout: 3000 })).toBeInTheDocument()
    await userEvent.keyboard('{Enter}')
    await userEvent.click(canvas.getByTestId('thread-reply-submit'))
    await expect(await canvas.findByText(/Thanks @Erika Muster/)).toBeInTheDocument()
    await userEvent.click(canvas.getByTestId('thread-resolve'))
    await expect(await canvas.findByTestId('thread-reopen')).toBeInTheDocument()
  },
}

const withHistory = (me = ME_DIAGRAM_WRITER) => withCheckpoints(diagramApi({ me, shapes: SHAPES, edges: EDGES }), ID)

/** The comparison with a checkpoint (US-166): read-only canvas, marks with icon and text, the list of the differences, "Close comparison". */
export const Comparison: Story = {
  args: { id: ID, fetchFn: withHistory() },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByTestId('diagram-history-toggle'))
    await userEvent.click(await canvas.findByTestId('checkpoint-compare-' + CHECKPOINT_BEFORE))
    await expect(await canvas.findByTestId('comparison-panel')).toHaveTextContent('Compared with Before the merge')
    await expect(canvas.getByTestId('comparison-mark-shapes-d1000000-0000-4000-8000-000000000009')).toHaveAccessibleName('Ledger: removed')
    await expect(canvas.getByTestId('comparison-mark-shapes-d1000000-0000-4000-8000-000000000001')).toHaveTextContent('Moved')
    await expect(canvas.queryByRole('button', { name: 'Add existing' })).toBeNull()
    await userEvent.click(canvas.getByTestId('comparison-item-entities-13'))
    await expect(canvas.getByTestId('comparison-item-entities-13')).toHaveAttribute('aria-pressed', 'true')
    await userEvent.click(canvas.getByTestId('comparison-close'))
    await waitFor(() => expect(canvas.queryByTestId('comparison-panel')).toBeNull())
  },
}

/** The restore dialog (US-166): the preview in sections and "Restore" as the primary action. */
export const RestorePreview: Story = {
  args: { id: ID, fetchFn: withHistory() },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByTestId('diagram-history-toggle'))
    await userEvent.click(await canvas.findByTestId('checkpoint-restore-' + CHECKPOINT_BEFORE))
    const dialog = within(canvasElement.ownerDocument.body)
    await expect(await dialog.findByTestId('restore-section-attributes')).toHaveTextContent('Invoicing → Billing')
    await expect(dialog.getByTestId('restore-section-deletions')).toHaveTextContent('Archive')
    await expect(dialog.getByTestId('restore-section-restorations')).toHaveTextContent('Ledger')
    await expect(dialog.getByTestId('restore-section-others')).toHaveTextContent('Landscape')
    await expect(dialog.getByTestId('restore-section-skipped')).toHaveTextContent('changed elsewhere since')
    await expect(dialog.getByTestId('restore-submit')).toBeEnabled()
  },
}

// the stencil list and its pop-up (US-171, us-171-stencil-list): the names of the entities are those of ENTITIES

/** A stencil asks for the name in a pop-up that offers the existing entities of the type; nothing is placed before the choice. */
export const StencilPopup: Story = {
  args: { id: ID, fetchFn: diagramApi({ me: ME_DIAGRAM_WRITER, shapes: SHAPES }) },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'Application Component' }))
    const name = await canvas.findByRole('combobox', { name: 'Name' })
    await expect(name).toHaveFocus()
    await userEvent.type(name, 'sap')
    await expect(await canvas.findByRole('option', { name: /SAP BW/ })).toBeInTheDocument()
    await expect(canvas.getByRole('listbox', { name: 'Existing entities of the type Application Component' })).toBeInTheDocument()
    await expect(await canvas.findByText('2 existing entities match.')).toBeInTheDocument()
    await expect(canvas.queryByRole('button', { name: 'Undo' })).toBeDisabled()
  },
}

/** The name of an existing entity of the type is not created without a question: "Use existing" or "Create anyway". */
export const StencilSameName: Story = {
  args: { id: ID, fetchFn: diagramApi({ me: ME_DIAGRAM_WRITER, shapes: SHAPES }) },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'Application Component' }))
    await userEvent.type(await canvas.findByRole('combobox', { name: 'Name' }), 'sap bw{Enter}')
    await expect(await canvas.findByText('\u201csap bw\u201d exists already.')).toBeInTheDocument()
    await expect(canvas.getByRole('button', { name: /Use existing/ })).toHaveFocus()
    await expect(canvas.getByRole('button', { name: 'Create anyway' })).toBeInTheDocument()
  },
}

/** An entity that is on the diagram already is shown, or placed a second time on request. */
export const StencilOnDiagram: Story = {
  args: { id: ID, fetchFn: diagramApi({ me: ME_DIAGRAM_WRITER, shapes: SHAPES }) },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'Application Component' }))
    await userEvent.type(await canvas.findByRole('combobox', { name: 'Name' }), 'sap erp')
    await userEvent.click(await canvas.findByRole('option', { name: /SAP ERP/ }))
    await expect(await canvas.findByText('\u201cSAP ERP\u201d is on the diagram already.')).toBeInTheDocument()
    await expect(canvas.getByRole('button', { name: 'Show' })).toHaveFocus()
    await expect(canvas.getByRole('button', { name: 'Place a second time' })).toBeInTheDocument()
  },
}

/** Without a connection the repository cannot be searched: the pop-up says so and still creates a new entity. */
export const StencilPopupOffline: Story = {
  args: {
    id: ID,
    fetchFn: ((input: RequestInfo | URL, init?: RequestInit) => {
      const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
      if (url.searchParams.has('q')) return Promise.reject(new TypeError('Failed to fetch'))
      return diagramApi({ me: ME_DIAGRAM_WRITER, shapes: SHAPES })(input, init)
    }) as typeof fetch,
  },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByRole('button', { name: 'Application Component' }))
    await userEvent.type(await canvas.findByRole('combobox', { name: 'Name' }), 'sap')
    await expect(await canvas.findByText(/cannot be searched now/)).toBeInTheDocument()
    await userEvent.type(canvas.getByRole('combobox', { name: 'Name' }), ' Cloud{Enter}')
    await expect((await canvas.findAllByText('sap Cloud')).length).toBeGreaterThan(0)
  },
}

/** The list collapses to a strip, and the search narrows it. */
export const StencilListCollapsed: Story = {
  args: { id: ID, fetchFn: diagramApi({ me: ME_DIAGRAM_WRITER, shapes: SHAPES }) },
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await userEvent.type(await canvas.findByRole('textbox', { name: 'Search stencils' }), 'process')
    await expect(canvas.queryByRole('button', { name: 'Application Component' })).toBeNull()
    await expect(canvas.getByRole('button', { name: 'Business Process' })).toBeInTheDocument()
    await userEvent.click(canvas.getAllByRole('button', { name: 'Collapse the stencils' })[0]!)
    await expect(await canvas.findByRole('button', { name: 'Show the stencils' })).toBeInTheDocument()
    await expect(canvas.queryByRole('textbox', { name: 'Search stencils' })).toBeNull()
  },
}
