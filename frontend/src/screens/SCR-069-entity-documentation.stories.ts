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
function api(options: DocumentationApiOptions = {}): typeof fetch {
  const documentation = documentationApi(options).fetch
  const diagrams = diagramApi({ me: ME_DIAGRAM_READER, diagrams: [DIAGRAM], shapes: [shape()] })
  return ((input: RequestInfo | URL, init?: RequestInit) => {
    const path = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost').pathname
    return path.includes('/diagrams') ? diagrams(input, init) : documentation(input, init)
  }) as typeof fetch
}

function args(options: DocumentationApiOptions = {}) {
  return { id: String(DOC_ENTITY), collectionId: DOC_COLLECTION, fetchFn: api(options) }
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
