import type { Meta, StoryObj } from '@storybook/vue3-vite'
import { expect, userEvent, waitFor, within } from 'storybook/test'
import { onBeforeUnmount } from 'vue'
import EntityDocumentationPage from '../features/documentation/pages/EntityDocumentationPage.vue'
import { resetDocumentOffline } from '../features/documentation/offline/documentHost'
import { createDocumentStore, useDocumentStore } from '../features/documentation/offline/documentStore'
import { session } from '../shared/state/session'
import { withDeviceKey } from '../test/keptTextsStory'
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
import { ANNA_READING, BEN_WRITING, liveDocument, positionIn, sharedDoc, type LiveDocument } from '../test/sharedDocument'
import { OTHER_PREDECESSOR_DOCUMENT, OTHER_SOLUTION, SOLUTION_DOCUMENT, SOLUTION_ID, solutionDocumentationApi, source, type SolutionDocumentationApiOptions } from '../test/solutionDocumentation'

// SCR-069 Entity documentation (US-071 AC3, US-129, US-130; design D8 of us-071-entity-documentation): the document of one
// entity in one collection. The chapter tree is on the left, the chapter with its guiding question, the editor and
// "Versions" on the right (docs/screens/SCREENS.md). The first story, three people writing together, is the screen image.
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
    if (path.startsWith('/api/v1/rendering/') || path === '/api/v1/documentation/spell-check' || path === '/api/v1/me/preferences/spell-checking') return renderings(input, init)
    return path.includes('/diagrams') ? diagrams(input, init) : documentation(input, init)
  }) as typeof fetch
}

function args(options: DocumentationApiOptions = {}, rendering: RenderingApiOptions = {}) {
  return { id: String(DOC_ENTITY), collectionId: DOC_COLLECTION, fetchFn: api(options, rendering) }
}

const SHARED_CHAPTER = chapterId(1)

/** The page with the shared text (us-178-document-co-editing) on a simulated server; `after` acts as the others do. */
function shared(options: { others?: boolean; offline?: boolean; keep?: boolean; me?: typeof ME_DOC_WRITER; after?: (live: LiveDocument) => void } = {}): Story['render'] {
  return () => ({
    components: { EntityDocumentationPage },
    setup: () => {
      session.me = undefined
      const documentation = documentationApi({ me: options.me ?? ME_DOC_WRITER, collaboration: true })
      // every story starts without the key and the kept texts of the one before; with `keep` the device has a key (US-179)
      resetDocumentOffline()
      useDocumentStore(createDocumentStore({ database: `oea-offline-document-story-${Date.now()}` }))
      const others = options.others ? [{ ...BEN_WRITING, chapter: SHARED_CHAPTER }, { ...ANNA_READING, chapter: chapterId(2) }] : []
      const live = liveDocument(documentation.chapters, { others, offline: () => options.offline === true })
      let done = false
      const timer = setInterval(() => {
        const socket = live.sockets.at(-1)
        const doc = sharedDoc(live.world, SHARED_CHAPTER)
        if (!socket || !doc) return
        if (options.others) {
          socket.say({ type: 'cursor', chapter: SHARED_CHAPTER, participantId: 'ben', anchor: positionIn(doc, 0, 4), head: positionIn(doc, 0, 14) })
          socket.say({ type: 'pointer', chapter: SHARED_CHAPTER, participantId: 'ben', block: 0, position: null, x: 0.6, y: 0.9 })
        }
        if (!done) options.after?.(live)
        done = true
      }, 500)
      onBeforeUnmount(() => {
        clearInterval(timer)
        live.stop()
      })
      return { id: String(DOC_ENTITY), collectionId: DOC_COLLECTION, fetchFn: options.keep ? withDeviceKey(documentation.fetch) : documentation.fetch, createSocket: live.createSocket }
    },
    template: '<EntityDocumentationPage :id="id" :collection-id="collectionId" :fetch-fn="fetchFn" :create-socket="createSocket" />',
  })
}

/** Three people have the document open: Ben writes in the same chapter, Anna reads another one; there is no "Save". */
export const WritingTogether: Story = {
  render: shared({ others: true }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await waitFor(() => expect(canvas.getByTestId('chapter-status')).toHaveTextContent('Live'), { timeout: 5000 })
    await expect(canvas.queryByTestId('chapter-save')).toBeNull()
    await expect(await canvas.findByTestId('document-pointer', {}, { timeout: 5000 })).toHaveTextContent('Ben Beispiel')
    await waitFor(() => expect(canvasElement.querySelector('.ProseMirror')).toHaveTextContent('Ben Beispiel'), { timeout: 5000 })
    await expect(canvas.getByTestId(`chapter-people-${chapterId(2)}`)).toBeInTheDocument()
  },
}

/** What is typed is saved without a button. */
export const SavedContinuously: Story = {
  render: shared(),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await waitFor(() => expect(canvas.getByTestId('chapter-status')).toHaveTextContent('Live'), { timeout: 5000 })
    await userEvent.click(canvasElement.querySelector<HTMLElement>('.ProseMirror p')!)
    await userEvent.keyboard(' Added by a writer.')
    await waitFor(() => expect(canvasElement.querySelector('.ProseMirror')).toHaveTextContent('Added by a writer.'))
    await waitFor(() => expect(canvas.getByTestId('chapter-status')).toHaveTextContent('Saved'), { timeout: 6000 })
  },
}

/** Without a connection the person goes on writing; the page says that it is not saved. */
export const WritingOffline: Story = {
  render: shared({ offline: true }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await waitFor(() => expect(canvas.getByTestId('chapter-status')).toHaveTextContent('Offline – not saved'), { timeout: 5000 })
    await expect(canvas.queryByTestId('chapter-save')).toBeNull()
  },
}

/** Without a connection the typed text is kept on this device, and the page says so (US-179). */
export const KeptOnDevice: Story = {
  render: shared({ offline: true, keep: true }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await waitFor(() => expect(canvas.getByTestId('chapter-status')).toHaveTextContent('Offline'), { timeout: 5000 })
    await userEvent.click(canvasElement.querySelector<HTMLElement>('.ProseMirror p')!)
    await userEvent.keyboard(' Written offline.')
    await waitFor(() => expect(canvas.getByTestId('chapter-status')).toHaveTextContent('Offline – kept on this device'), { timeout: 8000 })
  },
}

/** Above 100,000 characters nothing is saved, and the editor takes only changes that do not make the text longer. */
export const ChapterTooLong: Story = {
  render: shared({ after: (live) => live.world.server.externalWrite(SHARED_CHAPTER, Array.from({ length: 110 }, (_, index) => `${index} ${'word '.repeat(190)}end`).join('\n\n')) }),
  play: async ({ canvasElement }) => {
    const canvas = within(canvasElement)
    await waitFor(() => expect(canvas.getByTestId('chapter-status')).toHaveTextContent('Chapter too long – not saved'), { timeout: 12_000 })
  },
}

const closedBy = (reason: string, person: string | null) => (live: LiveDocument) => live.sockets.at(-1)!.say({ type: 'chapter-closed', chapter: SHARED_CHAPTER, reason, person })
const showsNotice = (text: string): Story['play'] => async ({ canvasElement }) => {
  const canvas = within(canvasElement)
  await expect(await canvas.findByTestId('collab-notice', {}, { timeout: 5000 })).toHaveTextContent(text)
  await expect(canvas.getByTestId('collab-copy')).toBeEnabled()
  await waitFor(() => expect(canvasElement.querySelector('.ProseMirror')).toHaveAttribute('contenteditable', 'false'))
}

/** Another person deleted the chapter: the text stays for copying. */
export const ChapterDeletedByAnother: Story = { render: shared({ after: closedBy('deleted', 'Ben Beispiel') }), play: showsNotice('This chapter was deleted by Ben Beispiel') }

/** The solution went live while the chapter was open. */
export const WentLive: Story = { render: shared({ after: closedBy('went-live', null) }), play: showsNotice('went live') }

/** The right to write was withdrawn while the chapter was open. */
export const WriteAccessWithdrawn: Story = { render: shared({ after: (live) => live.sockets.at(-1)!.say({ type: 'access', writable: false }) }), play: showsNotice('no longer write') }

/** With the collaboration switched off by the operator a writer has "Save": the tree, the guiding question and the editor; typing marks the chapter as changed. */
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

/** The page in the state of a solution (US-158; us-071-solution-documentation): the solution document with its marker, the warning and the changed chapters. */
function solutionArgs(options: SolutionDocumentationApiOptions = {}) {
  return { solutionId: SOLUTION_ID, id: String(DOC_ENTITY), collectionId: DOC_COLLECTION, fetchFn: solutionDocumentationApi(options).fetch }
}

/** Opened from a solution: "Solution: CRM Renewal", a warning naming another solution, "Show repository state" and "Discard changes"; a saved chapter is marked changed. */
export const InSolution: Story = {
  args: solutionArgs({ warnings: [{ solutionId: OTHER_SOLUTION, name: 'Cloud Move' }] }),
  play: async ({ canvasElement }) => {
    session.me = undefined
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('documentation-solution')).toHaveTextContent('Solution: CRM Renewal')
    await expect(canvas.getByTestId('documentation-warnings')).toHaveTextContent('"Cloud Move" revises this documentation too.')
    await expect(canvas.getByTestId('documentation-show-repository')).toHaveTextContent('Show repository state')
    await expect(canvas.getByTestId('documentation-discard')).toBeInTheDocument()
    const title = await canvas.findByTestId('chapter-title')
    await userEvent.clear(title)
    await userEvent.type(title, 'Goals of the renewal')
    await userEvent.click(canvas.getByTestId('chapter-save'))
    await expect(await canvas.findByTestId('documentation-changed')).toHaveTextContent('1 chapters changed')
    await expect(canvasElement.querySelector('[data-testid^="chapter-changed-"]')).not.toBeNull()
  },
}

/** Without a solution document the repository document is read-only, and "Edit in this solution" asks before it copies it. */
export const InSolutionNotStarted: Story = {
  args: solutionArgs({ started: false }),
  play: async ({ canvasElement }) => {
    session.me = undefined
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('documentation-repository-notice')).toBeInTheDocument()
    await expect(canvas.queryByTestId('chapter-save')).toBeNull()
    await userEvent.click(await canvas.findByTestId('documentation-edit-in-solution'))
    await expect(await within(canvasElement.ownerDocument.body).findByTestId('start-solution-dialog')).toBeInTheDocument()
  },
}

/** An entity the solution retires cannot be documented in it: the repository document is read-only with the reason and no "Edit in this solution". */
export const InSolutionRetiring: Story = {
  args: solutionArgs({ started: false, subjectReason: 'retiring' }),
  play: async ({ canvasElement }) => {
    session.me = undefined
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('documentation-repository-notice')).toHaveTextContent('retires this entity')
    await expect(canvas.queryByTestId('documentation-edit-in-solution')).toBeNull()
  },
}

/** The repository page names the active solutions revising the document, with a link each (SCR-069 in the repository). */
export const RevisedInSolutions: Story = {
  args: args({
    me: ME_DOC_READER,
    revisedIn: [
      { solutionId: SOLUTION_ID, name: 'CRM Renewal' },
      { solutionId: OTHER_SOLUTION, name: 'Cloud Move' },
    ],
  }),
  play: async ({ canvasElement }) => {
    session.me = undefined
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('documentation-revised')).toHaveTextContent('Being revised in solution')
    await expect(canvas.getAllByTestId('documentation-revised-link')).toHaveLength(2)
  },
}

/** In a solution that targets a plateau, two solutions of the predecessor plateau have a document: "Edit in this solution" lists them and the choice is required (US-159). */
export const InSolutionSourceChoice: Story = {
  args: solutionArgs({
    started: false,
    sources: [source(), source({ solution: { solutionId: '5a000000-0000-4000-8000-000000000003', name: 'ERP Extension' }, documentId: OTHER_PREDECESSOR_DOCUMENT, changedChapters: 1 })],
  }),
  play: async ({ canvasElement }) => {
    session.me = undefined
    const canvas = within(canvasElement)
    await userEvent.click(await canvas.findByTestId('documentation-edit-in-solution'))
    const dialog = await within(canvasElement.ownerDocument.body).findByTestId('start-solution-sources')
    await expect(dialog).toHaveTextContent('CRM Replacement')
    await expect(dialog).toHaveTextContent('ERP Extension')
    await expect(within(canvasElement.ownerDocument.body).getByTestId('start-solution-confirm')).toBeDisabled()
  },
}

/** The source solution changed the copied document after the copy: the notice names it and the chapters (US-159). */
export const InSolutionSourceChanged: Story = {
  args: solutionArgs({ sourceChanges: { solution: { solutionId: OTHER_SOLUTION, name: 'CRM Replacement' }, chapters: ['Risks', 'Quality Goals'] } }),
  play: async ({ canvasElement }) => {
    session.me = undefined
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('documentation-source-changes')).toHaveTextContent('Changed in CRM Replacement since the copy')
    await expect(canvas.getByTestId('documentation-source-chapters')).toHaveTextContent('Risks, Quality Goals')
  },
}

/** The delta the document belonged to was removed: "No longer in the baseline" with the stored name, "Assign to another entity" and "Discard changes" (US-159). */
export const Orphaned: Story = {
  args: { solutionId: SOLUTION_ID, documentId: SOLUTION_DOCUMENT, fetchFn: solutionDocumentationApi({ orphaned: true }).fetch },
  play: async ({ canvasElement }) => {
    session.me = undefined
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('documentation-orphaned')).toHaveTextContent('No longer in the baseline')
    await expect(canvas.getByTestId('documentation-assign')).toBeInTheDocument()
    await expect(canvas.getByTestId('documentation-discard')).toBeInTheDocument()
    await expect(canvas.queryByTestId('chapter-save')).toBeNull()
  },
}

function withReferences() {
  const chapters = crmChapters()
  chapters[0]!.content = [
    'The solution is described in the {{Building Block View#chapter:' + chapterId(4) + '}} and its parts in the {{Whitebox#chapter:' + chapterId(5) + '}}.',
    '',
    'An earlier version named the {{Deployment View#chapter:0b9f1a52-6d2e-4c1e-9a53-5b6f3c2d7e81}}, which was deleted.',
  ].join('\n')
  return chapters
}

/** Chapter references (US-131): a link with the current title of the chapter, and "[deleted chapter]" in red without a link. */
export const ChapterReferences: Story = {
  args: { ...args({ me: ME_DOC_READER, chapters: withReferences() }) },
  play: async ({ canvasElement }) => {
    session.me = undefined
    const canvas = within(canvasElement)
    const view = await canvas.findByTestId('markdown-view')
    await waitFor(() => expect(within(view).getAllByTestId('chapter-reference')).toHaveLength(2))
    await expect(within(view).getAllByTestId('chapter-reference').map((link) => link.textContent)).toEqual(['Building Block View', 'Whitebox Overall System'])
    await expect(within(view).getByTestId('chapter-reference-deleted')).toHaveTextContent('[deleted chapter]')
    await userEvent.click(within(view).getAllByTestId('chapter-reference')[0]!)
    await expect(await canvas.findByTestId('chapter-heading')).toHaveTextContent('Building Block View')
  },
}

/** Typing `{{` in a chapter opens the list of the chapters of the document, the first one selected. */
export const ChapterReferenceSuggestion: Story = {
  args: { ...args({ me: ME_DOC_WRITER, chapters: withReferences() }) },
  play: async ({ canvasElement }) => {
    session.me = undefined
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('guiding-question')).toBeInTheDocument()
    const editor = canvasElement.querySelector<HTMLElement>('.ProseMirror')!
    await waitFor(() => expect(within(editor).getAllByTestId('chapter-reference')).toHaveLength(3))
    await userEvent.click(editor)
    await userEvent.keyboard(' See {{{{Build')
    const list = await within(document.body).findByTestId('chapter-suggestions')
    await expect(within(list).getAllByTestId('chapter-suggestion')[0]).toHaveTextContent('Building Block View')
    await expect(within(list).getAllByTestId('chapter-suggestion')[0]).toHaveAttribute('aria-selected', 'true')
  },
}

const PORTAL_DELTA = '5a000000-0000-4000-8000-0000000000e2'
const GONE_ENTITY = 9
const MENTIONED = { id: 7, name: 'CRM Cloud' }

/** The endpoints of the entity mentions on top of a documentation API: the names of the IDs and the search of the `[[` list. */
function withMentionApi(base: typeof fetch, planned = false): typeof fetch {
  const respond = (body: unknown) => new Response(JSON.stringify(body), { status: 200, headers: { 'Content-Type': 'application/json' } })
  const application = { id: 'f0000000-0000-4000-8000-000000000001', name: 'Application', abbreviation: 'APP' }
  const logical = { id: 'f0000000-0000-4000-8000-000000000002', name: 'Logical Application', abbreviation: 'LA' }
  return (async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    if (url.pathname === '/api/v1/views/entities/names') {
      const body = JSON.parse(String(init?.body)) as { ids?: number[]; deltaIds?: string[] }
      return respond({
        entities: (body.ids ?? []).filter((id) => id === MENTIONED.id).map(() => ({ id: MENTIONED.id, name: planned ? 'CRM Cloud' : 'CRM-System' })),
        deltas: (body.deltaIds ?? []).filter((id) => planned && id === PORTAL_DELTA).map((deltaId) => ({ deltaId, name: 'Customer Portal', entityId: null })),
      })
    }
    if (url.pathname.endsWith('/mention-targets') || url.pathname === '/api/v1/views/entities') {
      const items = [
        { entityId: 7, deltaId: null, id: 7, name: planned ? 'CRM Cloud' : 'CRM-System', metatype: application, childCount: 0, parentEntityId: null },
        { entityId: null, deltaId: PORTAL_DELTA, id: 0, name: 'Customer Portal', metatype: logical, childCount: 0, parentEntityId: null },
      ].filter((item) => planned || item.entityId !== null)
      return respond({ items, page: { page: 0, pageSize: 10, totalElements: items.length, totalPages: 1 } })
    }
    return base(input, init)
  }) as typeof fetch
}

function withMentions(): ReturnType<typeof crmChapters> {
  const chapters = crmChapters()
  chapters[0]!.content = [
    `The CRM works with [[CRM-System#entity:${MENTIONED.id}]] and the planned [[Customer Portal#delta:${PORTAL_DELTA}]].`,
    '',
    `An earlier version named [[Old Billing#entity:${GONE_ENTITY}]], which was deleted.`,
  ].join('\n')
  return chapters
}

/** Entity mentions (US-073): a button with the current name that opens the details, and "[deleted]" in red without a button. */
export const EntityMentions: Story = {
  args: { id: String(DOC_ENTITY), collectionId: DOC_COLLECTION, fetchFn: withMentionApi(documentationApi({ me: ME_DOC_READER, chapters: withMentions() }).fetch) },
  play: async ({ canvasElement }) => {
    session.me = undefined
    const canvas = within(canvasElement)
    const view = await canvas.findByTestId('markdown-view')
    await waitFor(() => expect(within(view).getAllByTestId('entity-mention')).toHaveLength(1))
    await expect(within(view).getByTestId('entity-mention')).toHaveTextContent('CRM-System')
    await expect(within(view).getAllByTestId('entity-mention-deleted')).toHaveLength(2)
    await expect(within(view).getAllByTestId('entity-mention-deleted')[0]).toHaveTextContent('[deleted]')
  },
}

/** A diagram whose labels name an entity (US-180): a renamed one and a deleted one, chosen with `[[` in the Draw.io editor. */
function withLabelNames(): ReturnType<typeof crmChapters> {
  const chapters = crmChapters()
  const shape = (id: string, label: string, mention: string, y: number) =>
    `<object id="${id}" label="${label}" oeaMentions="${mention}"><mxCell style="html=1" vertex="1" parent="1"><mxGeometry x="20" y="${y}" width="160" height="40" as="geometry"/></mxCell></object>`
  const diagram =
    '<mxGraphModel><root><mxCell id="0"/><mxCell id="1" parent="0"/>' +
    shape('a', 'Legacy CRM (Test)', `[[Legacy CRM#entity:${MENTIONED.id}]]`, 20) +
    shape('b', 'Old Billing', `[[Old Billing#entity:${GONE_ENTITY}]]`, 100) +
    '</root></mxGraphModel>'
  chapters[0]!.content = ['The diagram shows the current names:', '', '```drawio', diagram, '```'].join('\n')
  return chapters
}

/**
 * Names in Draw.io labels (US-180): the preview shows the current name of a renamed entity and the stored name of a deleted one,
 * red and struck through; the frame has no access to either, so the page names the deleted entity for screen readers.
 */
export const DrawioLabelNames: Story = {
  args: { id: String(DOC_ENTITY), collectionId: DOC_COLLECTION, fetchFn: withMentionApi(documentationApi({ me: ME_DOC_READER, chapters: withLabelNames() }).fetch) },
  play: async ({ canvasElement }) => {
    session.me = undefined
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('drawio-preview')).toHaveAttribute('sandbox', 'allow-scripts')
    const deleted = await canvas.findByTestId('drawio-deleted')
    await expect(deleted).toHaveTextContent('Deleted entities in this diagram: Old Billing')
    await expect(deleted).not.toHaveTextContent('Legacy CRM')
    await expect(deleted).toHaveClass('sr-only')
  },
}

/** In the state of a solution the names are the planned ones and a proposed entity is a mention by its delta. */
export const EntityMentionsInSolution: Story = {
  args: {
    solutionId: SOLUTION_ID,
    id: String(DOC_ENTITY),
    collectionId: DOC_COLLECTION,
    fetchFn: withMentionApi(solutionDocumentationApi({ chapters: withMentions(), me: ME_DOC_READER }).fetch, true),
  },
  play: async ({ canvasElement }) => {
    session.me = undefined
    const canvas = within(canvasElement)
    const view = await canvas.findByTestId('markdown-view')
    await waitFor(() => expect(within(view).getAllByTestId('entity-mention')).toHaveLength(2))
    await expect(within(view).getAllByTestId('entity-mention').map((badge) => badge.textContent)).toEqual(['CRM Cloud', 'Customer Portal'])
    await expect(within(view).getAllByTestId('entity-mention-deleted')).toHaveLength(1)
  },
}

/** Typing `[[` in a chapter of a solution opens the list of the entities of its state and its mentionable proposals. */
export const EntityMentionSearch: Story = {
  args: {
    solutionId: SOLUTION_ID,
    id: String(DOC_ENTITY),
    collectionId: DOC_COLLECTION,
    fetchFn: withMentionApi(solutionDocumentationApi({ chapters: withMentions() }).fetch, true),
  },
  play: async ({ canvasElement }) => {
    session.me = undefined
    const canvas = within(canvasElement)
    await expect(await canvas.findByTestId('guiding-question')).toBeInTheDocument()
    const editor = canvasElement.querySelector<HTMLElement>('.ProseMirror')!
    await waitFor(() => expect(within(editor).getAllByTestId('entity-mention')).toHaveLength(3))
    await userEvent.click(editor)
    await userEvent.keyboard(' See [[[[C')
    const list = await within(document.body).findByTestId('mention-suggestions')
    await waitFor(() => expect(within(list).getAllByTestId('mention-suggestion')).toHaveLength(2))
    await expect(within(list).getAllByTestId('mention-suggestion')[0]).toHaveTextContent('CRM Cloud')
    await expect(within(list).getAllByTestId('mention-suggestion')[0]).toHaveAttribute('aria-selected', 'true')
    await expect(within(list).getAllByTestId('mention-suggestion')[1]).toHaveTextContent('proposed')
  },
}

/** A chapter with a spelling mistake, a grammar mistake and a style hint. */
function withMistakes() {
  const chapters = crmChapters()
  chapters[0]!.content = 'Das ist ein Fehlr. Er gehen zur Arbeit, das klingt stilvoll.'
  return chapters
}

/**
 * Spell checking (US-082, change us-082-spell-checking): with a LanguageTool server the editor underlines spelling in red,
 * grammar in blue and style in gray after a pause; a click opens the category, the message and the suggestions; the toolbar
 * has the switch, the menu and, when the server does not answer, the indicator.
 */
export const SpellChecking: Story = {
  args: args({ me: ME_DOC_WRITER, chapters: withMistakes() }, { spellChecking: true }),
  play: async ({ canvasElement }) => {
    session.me = undefined
    const canvas = within(canvasElement)
    await canvas.findByTestId('chapter-tree')
    await canvas.findByTestId('spell-toggle')
    const editor = canvasElement.querySelector<HTMLElement>('.ProseMirror')!
    await waitFor(() => expect(canvasElement.querySelectorAll('.oea-spell')).toHaveLength(3), { timeout: 4000 })
    await expect(editor).toHaveAttribute('spellcheck', 'true')
    await expect(canvasElement.querySelector('.oea-spell-spelling')).toHaveTextContent('Fehlr')
    await expect(canvasElement.querySelector('.oea-spell-grammar')).toHaveTextContent('gehen')
    await expect(canvasElement.querySelector('.oea-spell-style')).toHaveTextContent('stilvoll')
    await expect(canvas.getByTestId('spell-toggle')).toHaveAttribute('aria-pressed', 'true')
    await userEvent.click(canvasElement.querySelector<HTMLElement>('.oea-spell-spelling')!)
    const popover = await within(document.body).findByTestId('spell-popover')
    await expect(within(popover).getByTestId('spell-category')).toHaveTextContent('Spelling')
    await expect(within(popover).getByTestId('spell-suggestion')).toHaveTextContent('Fehler')
  },
}

/** The suggestion replaces the text and the underline is gone. */
export const SpellCheckingSuggestion: Story = {
  args: args({ me: ME_DOC_WRITER, chapters: withMistakes() }, { spellChecking: true }),
  play: async ({ canvasElement }) => {
    session.me = undefined
    const canvas = within(canvasElement)
    await canvas.findByTestId('chapter-tree')
    await waitFor(() => expect(canvasElement.querySelectorAll('.oea-spell-spelling')).toHaveLength(1), { timeout: 4000 })
    await userEvent.click(canvasElement.querySelector<HTMLElement>('.oea-spell-spelling')!)
    await userEvent.click(await within(document.body).findByTestId('spell-suggestion', {}, { timeout: 4000 }))
    const editor = canvasElement.querySelector<HTMLElement>('.ProseMirror')!
    await waitFor(() => expect(editor).toHaveTextContent('Das ist ein Fehler.'))
    await expect(canvasElement.querySelector('.oea-spell-spelling')).toBeNull()
  },
}

/** The server does not answer: no error, the browser check stays, and the toolbar shows the indicator. */
export const SpellCheckingUnavailable: Story = {
  args: args(
    { me: ME_DOC_WRITER, chapters: withMistakes() },
    { spellChecking: true, spellCheck: () => new Response(JSON.stringify({ type: 'urn:oea:problem:spell-checking-failed', title: 'x', status: 502, reason: 'unreachable' }), { status: 502, headers: { 'Content-Type': 'application/problem+json' } }) },
  ),
  play: async ({ canvasElement }) => {
    session.me = undefined
    const canvas = within(canvasElement)
    await canvas.findByTestId('chapter-tree')
    await expect(await canvas.findByTestId('spell-unavailable', {}, { timeout: 4000 })).toHaveAttribute('aria-label', 'Extended spell checking is unavailable')
    await expect(canvasElement.querySelector('.ProseMirror')).toHaveAttribute('spellcheck', 'true')
    await expect(canvasElement.querySelectorAll('.oea-spell')).toHaveLength(0)
  },
}

/** The person switched the check off: no request, no underline, `spellcheck="false"`. */
export const SpellCheckingOff: Story = {
  args: args({ me: { ...ME_DOC_WRITER, spellChecking: { enabled: false, styleHints: true, language: null } }, chapters: withMistakes() }, { spellChecking: true }),
  play: async ({ canvasElement }) => {
    session.me = undefined
    const canvas = within(canvasElement)
    await canvas.findByTestId('chapter-tree')
    await expect(await canvas.findByTestId('spell-toggle')).toHaveAttribute('aria-pressed', 'false')
    await expect(canvasElement.querySelector('.ProseMirror')).toHaveAttribute('spellcheck', 'false')
    await expect(canvasElement.querySelectorAll('.oea-spell')).toHaveLength(0)
  },
}
