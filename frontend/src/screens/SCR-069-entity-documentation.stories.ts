import type { Meta, StoryObj } from '@storybook/vue3-vite'
import { expect, userEvent, waitFor, within } from 'storybook/test'
import EntityDocumentationPage from '../pages/EntityDocumentationPage.vue'
import { session } from '../session/store'
import {
  chapterId,
  crmChapters,
  DIAGRAM_ID,
  DOC_COLLECTION,
  DOC_ENTITY,
  documentationApi,
  ME_DOC_READER,
  ME_DOC_WRITER,
  type DocumentationApiOptions,
} from '../test/documentation'
import { diagram, diagramApi, ME_DIAGRAM_READER, shape } from '../test/diagrams'
import { renderingApi, TWO_SHAPES, type RenderingApiOptions } from '../test/rendering'

// SCR-069 Entity documentation (US-071 AC3, US-129, US-130; design D8 of us-071-entity-documentation): the document of one
// entity in one collection. The chapter tree is on the left, the chapter with its guiding question, the editor, "Save" and
// "Versions" on the right (docs/screens/SCREENS.md). The first story is the screen image.
const meta: Meta<typeof EntityDocumentationPage> = {
  title: 'Screens/SCR-069 Entity documentation',
  component: EntityDocumentationPage,
}

export default meta
type Story = StoryObj<typeof meta>

const DIAGRAM = diagram({ id: DIAGRAM_ID, name: 'CRM Context' })

/** The documentation API with the diagram API behind it, for the chapters that embed a diagram. */
function api(options: DocumentationApiOptions = {}, rendering: RenderingApiOptions = {}): typeof fetch {
  const documentation = documentationApi(options).fetch
  const diagrams = diagramApi({ me: ME_DIAGRAM_READER, diagrams: [DIAGRAM], shapes: [shape()] })
  const renderings = renderingApi(rendering)
  return ((input: RequestInfo | URL, init?: RequestInit) => {
    const path = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost').pathname
    if (path.startsWith('/api/v1/rendering/')) return renderings(input, init)
    return path.includes('/diagrams') ? diagrams(input, init) : documentation(input, init)
  }) as typeof fetch
}

function args(options: DocumentationApiOptions = {}, rendering: RenderingApiOptions = {}) {
  return { id: String(DOC_ENTITY), collectionId: DOC_COLLECTION, fetchFn: api(options, rendering) }
}

/** A writer: the tree, the guiding question and the editor with its toolbar; typing marks the chapter as changed. */
export const Editor: Story = {
  args: args({ me: ME_DOC_WRITER }),
  play: async ({ canvasElement }) => {
    session.me = undefined
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('guiding-question')).toHaveTextContent('What is the goal, and who are the stakeholders?')
    await expect(canvas.getByTestId('documentation-progress')).toHaveTextContent('2 / 5 written')
    await expect(canvas.getByTestId('editor-toolbar')).toBeInTheDocument()
    const editor = canvasElement.querySelector<HTMLElement>('.ProseMirror')!
    await waitFor(() => expect(editor).toHaveTextContent('The CRM serves all sales teams.'))
    await userEvent.click(editor)
    await userEvent.keyboard(' Added by a writer.')
    await expect(await canvas.findByTestId('chapter-unsaved')).toBeInTheDocument()
    await expect(canvas.getByTestId('chapter-save')).toBeEnabled()
  },
}

/** A reader with `entity:read`: the content rendered, no action. */
export const Reader: Story = {
  args: args({ me: ME_DOC_READER }),
  play: async ({ canvasElement }) => {
    session.me = undefined
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('chapter-heading')).toHaveTextContent('Introduction and Goals')
    await expect(canvas.getByTestId('markdown-view')).toHaveTextContent('The CRM serves all sales teams.')
    await expect(canvas.queryByTestId('chapter-save')).toBeNull()
    await expect(canvas.queryByTestId('tree-new-chapter')).toBeNull()
    await expect(canvas.getByTestId('documentation-reader')).toBeInTheDocument()
  },
}

/** The collection is archived: the document stays readable and is marked with the reason, whoever the reader is. */
export const ReadOnlyArchived: Story = {
  args: args({ me: ME_DOC_WRITER, readOnlyReason: 'archived' }),
  play: async ({ canvasElement }) => {
    session.me = undefined
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('documentation-readonly')).toHaveTextContent('Read-only: the collection is archived')
    await expect(await canvas.findByTestId('markdown-view')).toBeInTheDocument()
    await expect(canvas.queryByTestId('chapter-save')).toBeNull()
    await expect(canvas.queryByTestId('tree-new-chapter')).toBeNull()
  },
}

function withDiagrams() {
  const chapters = crmChapters()
  chapters[2]!.content = [
    'The CRM exchanges data with the ERP.',
    '',
    '```mermaid',
    'graph LR',
    '  CRM[CRM] --> ERP[ERP]',
    '  ERP --> DWH[Data warehouse]',
    '```',
    '',
    '```oea-diagram',
    DIAGRAM_ID,
    '```',
    '',
    '```oea-diagram',
    'a1000000-0000-4000-8000-0000000000ff',
    '```',
  ].join('\n')
  return chapters
}

/** A chapter with a Mermaid diagram, an embedded OEA diagram (read-only, with its link) and one that is deleted. */
export const WithDiagrams: Story = {
  args: { ...args({ me: ME_DOC_READER, chapters: withDiagrams() }) },
  play: async ({ canvasElement }) => {
    session.me = undefined
    const canvas = within(canvasElement)
    await canvas.findByTestId('chapter-tree')
    await userEvent.click(canvasElement.querySelector<HTMLElement>(`[data-chapter="${chapterId(3)}"]`)!)
    await waitFor(() => expect(canvasElement.querySelector('[data-testid="mermaid-svg"], [data-testid="mermaid-error"]'), canvasElement.innerHTML.slice(0, 3000)).not.toBeNull(), { timeout: 10000 })
    await expect(canvas.queryByTestId('mermaid-error')?.textContent ?? '').toBe('')
    await expect(canvasElement.querySelector('[data-testid="mermaid-svg"] svg')).not.toBeNull()
    await expect(canvasElement.querySelector('[data-testid="mermaid-svg"] foreignObject')).toBeNull()
    await expect(await canvas.findByTestId('oea-diagram-name', {}, { timeout: 4000 })).toHaveTextContent('CRM Context')
    await expect(canvas.getByTestId('oea-diagram-open')).toHaveAttribute('href', `/diagrams/${DIAGRAM_ID}`)
    await expect(await canvas.findByText('Diagram not available')).toBeInTheDocument()
  },
}

/** "Versions": the versions newest first, one rendered, and "Restore this version". */
export const Versions: Story = {
  args: args({ me: ME_DOC_WRITER }),
  play: async ({ canvasElement }) => {
    session.me = undefined
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByTestId('chapter-versions'))
    const body = within(canvasElement.ownerDocument.body)
    await expect(await body.findByTestId('versions-panel')).toBeInTheDocument()
    await expect(await body.findByTestId('version-1')).toHaveTextContent('Current')
  },
}

/** Without a document: a writer starts it, a reader sees "Not documented yet". */
export const NotDocumented: Story = {
  args: args({ me: ME_DOC_WRITER, document: false }),
  play: async ({ canvasElement }) => {
    session.me = undefined
    const canvas = within(canvasElement)
    await expect(await canvas.findByText('Not documented yet')).toBeInTheDocument()
    await expect(canvas.getByTestId('documentation-start')).toBeInTheDocument()
  },
}

function withBlocks(drawio = TWO_SHAPES) {
  const chapters = crmChapters()
  chapters[2]!.content = [
    'The CRM talks to the ERP:',
    '',
    '```plantuml',
    '@startuml',
    'CRM -> ERP: order',
    '@enduml',
    '```',
    '',
    '```drawio',
    drawio,
    '```',
  ].join('\n')
  return chapters
}

/** A chapter with a PlantUML diagram rendered by the server and a Draw.io diagram previewed in its own frame. */
export const WithPlantumlAndDrawio: Story = {
  args: args({ me: ME_DOC_READER, chapters: withBlocks() }, { plantuml: true, drawioEditorUrl: 'https://drawio.example.org' }),
  play: async ({ canvasElement }) => {
    session.me = undefined
    const canvas = within(canvasElement)
    await canvas.findByTestId('chapter-tree')
    await userEvent.click(canvasElement.querySelector<HTMLElement>(`[data-chapter="${chapterId(3)}"]`)!)
    await expect(await canvas.findByTestId('plantuml-svg', {}, { timeout: 4000 })).toHaveTextContent('Alice')
    const frame = await canvas.findByTestId('drawio-preview')
    await expect(frame).toHaveAttribute('sandbox', 'allow-scripts')
    await expect(frame).toHaveAttribute('src', '/drawio-viewer/index.html')
    // a reader does not edit
    await expect(canvas.queryByTestId('drawio-open')).toBeNull()
  },
}

/** Without a PlantUML server the block shows its code with a warning; Draw.io still shows its preview, without the editor. */
export const WithoutRenderingServices: Story = {
  args: args({ me: ME_DOC_WRITER, chapters: withBlocks() }, { plantuml: false, drawioEditorUrl: null }),
  play: async ({ canvasElement }) => {
    session.me = undefined
    const canvas = within(canvasElement)
    await canvas.findByTestId('chapter-tree')
    await userEvent.click(canvasElement.querySelector<HTMLElement>(`[data-chapter="${chapterId(3)}"]`)!)
    await userEvent.click(await canvas.findByTestId('editor-preview-toggle'))
    await expect(await canvas.findByTestId('plantuml-reason', {}, { timeout: 4000 })).toHaveTextContent('PlantUML rendering is not configured')
    await expect(await canvas.findByTestId('drawio-preview')).toBeInTheDocument()
    await expect(canvas.queryByTestId('drawio-open')).toBeNull()
  },
}

/** The round trip with a stand-in editor on its own origin: open the block, the editor saves one more shape into it. */
export const DrawioRoundTrip: Story = {
  args: args({ me: ME_DOC_WRITER, chapters: withBlocks() }, { plantuml: true, drawioEditorUrl: 'http://127.0.0.1:1' }),
  loaders: [
    async () => {
      const stub = (await (await fetch('/__drawio-stub')).json()) as { origin: string }
      return { fetchFn: api({ me: ME_DOC_WRITER, chapters: withBlocks() }, { plantuml: true, drawioEditorUrl: stub.origin }) }
    },
  ],
  render: (storyArgs, { loaded }) => ({
    components: { EntityDocumentationPage },
    setup: () => ({ storyArgs, fetchFn: loaded.fetchFn as typeof fetch }),
    template: '<EntityDocumentationPage :id="storyArgs.id" :collection-id="storyArgs.collectionId" :fetch-fn="fetchFn" />',
  }),
  play: async ({ canvasElement }) => {
    session.me = undefined
    const canvas = within(canvasElement)
    await canvas.findByTestId('chapter-tree')
    await userEvent.click(canvasElement.querySelector<HTMLElement>(`[data-chapter="${chapterId(3)}"]`)!)
    await userEvent.click(await canvas.findByTestId('editor-preview-toggle'))
    await userEvent.click(await canvas.findByTestId('drawio-open'))
    // the editor says init, receives the model, adds a shape and saves: the modal closes and the chapter has unsaved changes
    await waitFor(() => expect(within(canvasElement.ownerDocument.body).queryByTestId('drawio-editor-frame')).toBeNull(), { timeout: 8000 })
    await expect(await canvas.findByTestId('chapter-unsaved')).toBeInTheDocument()
    await userEvent.click(canvas.getByTestId('editor-preview-toggle'))
    await expect(canvasElement.querySelector('.ProseMirror')).toHaveTextContent('Added in the editor')
  },
}
