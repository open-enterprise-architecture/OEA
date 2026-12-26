import ui from '@nuxt/ui/vue-plugin'
import { getSchema, type Editor } from '@tiptap/core'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { Awareness } from 'y-protocols/awareness'
import * as Y from 'yjs'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { diagram, diagramApi, ME_DIAGRAM_READER } from '../../../test/diagrams'
import { testRouter } from '../../../test/router'
import { FRAGMENT } from '../collab/codec'
import { schemaExtensions } from '../collab/editorCodec'
import { World, type SimClient } from '../collab/simulation'
import { schemaNodes, sharedCodec } from '../state/sharedCodec'
import ChapterEditor from './ChapterEditor.vue'

// spec repository/documentation-collaboration "shared text in the editor" (design D3 and D10 of us-178-document-co-editing):
// the editor holds the Yjs document of the session; the schema of the editor is that of the codec; two real editors on one
// simulated server converge.
vi.mock('../state/mermaid', () => ({ renderMermaid: async (source: string) => ({ svg: `<svg><text>${source.trim()}</text></svg>` }) }))

const mounted: VueWrapper[] = []

async function mountShared(client: SimClient) {
  const router = testRouter()
  await router.push('/')
  const fetchFn = diagramApi({ me: ME_DIAGRAM_READER, diagrams: [diagram({ name: 'CRM Context' })], shapes: [] })
  const host = document.createElement('div')
  document.body.appendChild(host)
  const wrapper = mount(ChapterEditor, { props: { editable: true, fetchFn, session: client.session }, global: { plugins: [ui, router] }, attachTo: host })
  mounted.push(wrapper)
  await flushPromises()
  const editor = () => (wrapper.vm as unknown as { editor: () => Editor }).editor()
  return { wrapper, editor }
}

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
})

/** What makes two schemas the same: the nodes and marks with their content rules, groups, attributes and exclusions. */
function describeSchema(schema: ReturnType<typeof getSchema>) {
  const nodes = Object.entries(schema.nodes).map(([name, type]) => ({
    name,
    content: type.spec.content ?? null,
    group: type.spec.group ?? null,
    marks: type.spec.marks ?? null,
    inline: type.isInline,
    atom: type.isAtom,
    code: type.spec.code ?? false,
    attrs: Object.keys(type.spec.attrs ?? {}).sort(),
  }))
  const marks = Object.entries(schema.marks).map(([name, type]) => ({ name, excludes: type.spec.excludes ?? null, attrs: Object.keys(type.spec.attrs ?? {}).sort() }))
  const byName = (a: { name: string }, b: { name: string }) => a.name.localeCompare(b.name)
  return { nodes: nodes.sort(byName), marks: marks.sort(byName) }
}

describe('ChapterEditor with a shared text', () => {
  it('has the schema of the codec, including the extra nodes', async () => {
    const world = new World({ seed: 1, codec: sharedCodec(), delay: [0, 0] })
    const client = world.client('ada', 'c1', 'Some text')
    const { editor } = await mountShared(client)
    expect(describeSchema(editor().schema)).toEqual(describeSchema(getSchema(schemaExtensions(schemaNodes()))))
    expect(Object.keys(editor().schema.nodes)).toEqual(expect.arrayContaining(['chapterReference', 'entityMention', 'table', 'codeBlock']))
    expect(editor().schema.marks.code!.spec.excludes).toBe('code')
  })

  it('shows the text of the session without a v-model and keeps its own undo history off', async () => {
    const world = new World({ seed: 2, codec: sharedCodec(), delay: [0, 0] })
    const client = world.client('ada', 'c1', 'Some text')
    const { editor } = await mountShared(client)
    expect(document.querySelector('.ProseMirror')!.textContent).toBe('Some text')
    expect(editor().extensionManager.extensions.some((extension) => extension.name === 'undoRedo')).toBe(false)
  })

  it('sends what is typed into the shared text', async () => {
    const world = new World({ seed: 3, codec: sharedCodec(), delay: [0, 0] })
    world.server.chapterOf('c1').content = 'Some text'
    const client = world.client('ada', 'c1', 'Some text')
    client.connect()
    world.settle()
    const { editor } = await mountShared(client)
    editor().commands.focus('end')
    editor().commands.insertContent(' more')
    world.settle()
    expect(client.session.text()).toBe('Some text more')
    expect(serverMarkdown(world)).toBe('Some text more')
  })
})

function serverMarkdown(world: World): string {
  const state = world.server.states.get('c1')!
  const doc = new Y.Doc()
  if (state.snapshot) Y.applyUpdate(doc, state.snapshot)
  for (const row of state.rows) Y.applyUpdate(doc, row.bytes)
  return sharedCodec().toMarkdown(doc)
}

describe('two real editors on one simulated server', () => {
  async function pair(initial: string, seed = 11) {
    const world = new World({ seed, codec: sharedCodec(), delay: [0, 120] })
    world.server.chapterOf('c1').content = initial
    const ada = world.client('ada', 'c1', initial)
    const ben = world.client('ben', 'c1', initial)
    ada.connect()
    ben.connect()
    world.settle()
    const a = await mountShared(ada)
    const b = await mountShared(ben)
    return { world, ada, ben, a, b }
  }

  const TABLE = 'Lead\n\n| a | b |\n| --- | --- |\n| c | d |\n\nEnd'
  const LIST = '- one\n- two\n\nEnd'
  const element = (client: SimClient, tag: string) =>
    client.session.doc.getXmlFragment(FRAGMENT).toArray().find((node) => (node as Y.XmlElement).nodeName === tag) as Y.XmlElement
  const removeColumn = (index: number) => (client: SimClient) => element(client, 'table').toArray().forEach((row) => (row as Y.XmlElement).delete(index, 1))
  const removeChild = (tag: string, index: number) => (client: SimClient) => element(client, tag).delete(index, 1)

  it.each([
    ['both columns of a table', TABLE, removeColumn(0), removeColumn(1), 'Lead\n\nEnd'],
    ['both rows of a table', TABLE, removeChild('table', 0), removeChild('table', 1), 'Lead\n\nEnd'],
    ['both items of a list', LIST, removeChild('bulletList', 0), removeChild('bulletList', 1), 'End'],
  ])('goes on when two people delete %s at once', async (_name, initial, first, second, expected) => {
    const { world, ada, ben, a, b } = await pair(initial)
    first(ada)
    second(ben)
    world.settle()
    await flushPromises()
    for (const text of [ada.session.text(), ben.session.text(), serverMarkdown(world)]) expect(text).toBe(expected)
    expect(a.wrapper.emitted('contentError')).toBeUndefined()
    a.editor().commands.insertContentAt(a.editor().state.doc.content.size - 1, ' ada')
    b.editor().commands.insertContentAt(1, 'ben ')
    world.settle()
    await flushPromises()
    expect(ada.session.text()).toBe(ben.session.text())
    expect(serverMarkdown(world)).toBe(ada.session.text())
    expect(ada.session.text()).toMatch(/ben/)
    expect(ada.session.text()).toMatch(/ada/)
  })

  it('converges when two people type in the same paragraph', async () => {
    const { world, ada, ben, a, b } = await pair('alpha beta gamma')
    a.editor().commands.focus('start')
    a.editor().commands.insertContent('one ')
    b.editor().commands.focus('end')
    b.editor().commands.insertContent(' two')
    world.settle()
    await flushPromises()
    const expected = 'one alpha beta gamma two'
    expect(ada.session.text()).toBe(expected)
    expect(ben.session.text()).toBe(expected)
    expect(serverMarkdown(world)).toBe(expected)
    expect(document.querySelectorAll('.ProseMirror')[0]!.textContent).toBe(expected)
    expect(document.querySelectorAll('.ProseMirror')[1]!.textContent).toBe(expected)
  })

  it('keeps what a person types while a change of another arrives', async () => {
    const { world, ada, ben, a, b } = await pair('alpha beta gamma')
    b.editor().commands.focus('end')
    for (const word of [' x1', ' x2', ' x3']) {
      b.editor().commands.insertContent(word)
      a.editor().commands.focus('start')
      a.editor().commands.insertContent('y ')
      world.time.advance(60)
    }
    world.settle()
    await flushPromises()
    expect(ada.session.text()).toBe(ben.session.text())
    expect(ada.session.text()).toBe(serverMarkdown(world))
    for (const word of ['x1', 'x2', 'x3', 'alpha', 'beta', 'gamma']) expect(ada.session.text()).toContain(word)
    expect(ada.session.text().match(/y /g)).toHaveLength(3)
  })

  it('undoes the own changes only', async () => {
    const { world, ada, ben, a, b } = await pair('alpha beta gamma')
    a.editor().commands.focus('start')
    a.editor().commands.insertContent('one ')
    world.settle()
    b.editor().commands.focus('end')
    b.editor().commands.insertContent(' two')
    world.settle()
    await flushPromises()
    expect(ada.session.text()).toBe('one alpha beta gamma two')
    // `undo` of the binding: Ada's change goes, Ben's stays
    a.editor().commands.undo()
    world.settle()
    await flushPromises()
    expect(ada.session.text()).toBe('alpha beta gamma two')
    expect(ben.session.text()).toBe('alpha beta gamma two')
    b.editor().commands.undo()
    world.settle()
    expect(ada.session.text()).toBe('alpha beta gamma')
    expect(serverMarkdown(world)).toBe('alpha beta gamma')
  })

  it('keeps a table whose rows both people added', async () => {
    const table = '| h1 | h2 |\n| -- | -- |\n| a1 | b1 |'
    const { world, ada, ben, a, b } = await pair(table)
    const addRow = (editor: Editor, where: 'start' | 'end') => {
      editor.commands.focus(where)
      // a cell of the last row for the end, the first row for the start
      editor.chain().focus().addRowAfter().run()
    }
    addRow(a.editor(), 'end')
    addRow(b.editor(), 'end')
    world.settle()
    await flushPromises()
    expect(ada.session.text()).toBe(ben.session.text())
    expect(ada.session.text()).toBe(serverMarkdown(world))
    const rows = ada.session.text().split('\n').filter((line) => line.startsWith('|'))
    // header, rule and the first row stay; each person added a row (empty cells are Markdown-safe)
    expect(rows.length).toBe(5)
    expect(rows[0]).toContain('h1')
    expect(rows.join('\n')).toContain('a1')
  })
})

describe('Draw.io in the shared text', () => {
  const XML = '<mxfile>one</mxfile>'
  type Exposed = { holdBlock: (index: number) => void; insertDrawio: () => void; saveInserted: (xml: string) => void; replaceBlock: (index: number, xml: string) => void; blockOf: (position: Y.RelativePosition) => number | undefined }
  const exposed = (wrapper: VueWrapper) => wrapper.vm as unknown as Exposed
  async function pair(initial: string) {
    const world = new World({ seed: 21, codec: sharedCodec(), delay: [0, 40] })
    world.server.chapterOf('c1').content = initial
    const ada = world.client('ada', 'c1', initial)
    const ben = world.client('ben', 'c1', initial)
    ada.connect()
    ben.connect()
    world.settle()
    return { world, ada, ben, a: await mountShared(ada), b: await mountShared(ben) }
  }

  it('replaces a block of the preview as a transaction and keeps the editor mounted behind it', async () => {
    const { world, ada, ben, a } = await pair(`Intro\n\n\`\`\`drawio\n${XML}\n\`\`\`\n\nOutro`)
    const toggle = a.wrapper.find('[data-testid="editor-preview-toggle"]')
    await toggle.trigger('click')
    await flushPromises()
    expect(document.querySelectorAll('.ProseMirror').length).toBeGreaterThanOrEqual(2)
    exposed(a.wrapper).replaceBlock(0, '<mxfile>two</mxfile>')
    world.settle()
    await flushPromises()
    expect(ada.session.text()).toContain('<mxfile>two</mxfile>')
    expect(ben.session.text()).toBe(ada.session.text())
    expect(ada.session.text()).toContain('Intro')
    expect(ada.session.text()).toContain('Outro')
    // the editor behind the preview is still the same one
    expect(a.editor()).toBeDefined()
  })

  it('writes an inserted drawing into its block, also after another person typed above it', async () => {
    const { world, ada, ben, a, b } = await pair('Intro')
    a.editor().commands.focus('end')
    exposed(a.wrapper).insertDrawio()
    world.settle()
    b.editor().commands.focus('start')
    b.editor().commands.insertContent('Lead ')
    world.settle()
    await flushPromises()
    exposed(a.wrapper).saveInserted(XML)
    world.settle()
    await flushPromises()
    expect(ada.session.text()).toBe(ben.session.text())
    expect(ada.session.text()).toContain(`\`\`\`drawio\n${XML}\n\`\`\``)
    expect(ada.session.text()).toContain('Lead Intro')
  })

  it('writes into the block the window was opened for when another person adds one above it', async () => {
    const { world, ada, ben, a, b } = await pair(`Intro\n\n\`\`\`drawio\n${XML}\n\`\`\`\n\nOutro`)
    await a.wrapper.find('[data-testid="editor-preview-toggle"]').trigger('click')
    await flushPromises()
    exposed(a.wrapper).holdBlock(0)
    b.editor().commands.insertContentAt(0, { type: 'codeBlock', attrs: { language: 'drawio' }, content: [{ type: 'text', text: '<mxfile>ben</mxfile>' }] })
    world.settle()
    await flushPromises()
    exposed(a.wrapper).replaceBlock(0, '<mxfile>ada</mxfile>')
    world.settle()
    await flushPromises()
    expect(ada.session.text()).toBe(ben.session.text())
    expect(ada.session.text()).toContain('<mxfile>ben</mxfile>')
    expect(ada.session.text()).toContain('<mxfile>ada</mxfile>')
    expect(ada.session.text()).not.toContain(XML)
  })

  it('replaces a block that changed meanwhile only when the person says so', async () => {
    const { world, ada, ben, a, b } = await pair(`Intro\n\n\`\`\`drawio\n${XML}\n\`\`\`\n\nOutro`)
    exposed(a.wrapper).holdBlock(0)
    let at = -1
    b.editor().state.doc.descendants((node, pos) => {
      if (node.type.name === 'codeBlock') at = pos
    })
    b.editor().commands.insertContentAt(at + 1, 'changed ')
    world.settle()
    await flushPromises()
    exposed(a.wrapper).replaceBlock(0, '<mxfile>ada</mxfile>')
    await flushPromises()
    expect(ada.session.text()).toContain('changed ')
    ;(document.querySelector('[data-testid="drawio-replace"]') as HTMLElement).click()
    world.settle()
    await flushPromises()
    expect(ada.session.text()).toBe(ben.session.text())
    expect(ada.session.text()).not.toContain('changed ')
    expect(ada.session.text().match(/```drawio/g)).toHaveLength(1)
    expect(ada.session.text()).toContain('<mxfile>ada</mxfile>')
  })

  it('asks when the block changed meanwhile, and inserts the own drawing below on request', async () => {
    const { world, ada, ben, a, b } = await pair('Intro')
    a.editor().commands.focus('end')
    exposed(a.wrapper).insertDrawio()
    world.settle()
    await flushPromises()
    // Ben writes into the block
    const block = (() => {
      let found = -1
      b.editor().state.doc.descendants((node, pos) => {
        if (node.type.name === 'codeBlock') found = pos
      })
      return found
    })()
    b.editor().commands.insertContentAt(block + 1, 'other drawing')
    world.settle()
    await flushPromises()
    exposed(a.wrapper).saveInserted(XML)
    await flushPromises()
    expect(document.querySelector('[data-testid="drawio-below"]')).not.toBeNull()
    expect(ada.session.text()).toContain('other drawing')
    ;(document.querySelector('[data-testid="drawio-below"]') as HTMLElement).click()
    world.settle()
    await flushPromises()
    expect(ada.session.text()).toBe(ben.session.text())
    expect(ada.session.text()).toContain('other drawing')
    expect(ada.session.text()).toContain(XML)
  })
})

describe('the position of a pointer', () => {
  it('moves with an insertion above and does not resolve for an unknown position', async () => {
    const world = new World({ seed: 31, codec: sharedCodec(), delay: [0, 40] })
    world.server.chapterOf('c1').content = 'one\n\ntwo\n\nthree'
    const ada = world.client('ada', 'c1', 'one\n\ntwo\n\nthree')
    const ben = world.client('ben', 'c1', 'one\n\ntwo\n\nthree')
    ada.connect()
    ben.connect()
    world.settle()
    const a = await mountShared(ada)
    const b = await mountShared(ben)
    const fragment = ada.session.doc.getXmlFragment('default')
    const position = Y.createRelativePositionFromTypeIndex(fragment.get(1) as Y.XmlElement, 0)
    const wire = Y.relativePositionToJSON(position)
    expect(exposed2(a.wrapper).blockOf(Y.createRelativePositionFromJSON(wire))).toBe(1)
    b.editor().commands.focus('start')
    b.editor().commands.insertContentAt(0, { type: 'paragraph', content: [{ type: 'text', text: 'zero' }] })
    world.settle()
    await flushPromises()
    expect(exposed2(a.wrapper).blockOf(Y.createRelativePositionFromJSON(wire))).toBe(2)
    // a position of a state this document does not know
    const unknown = Y.createRelativePositionFromJSON({ item: { client: 999_999, clock: 5 } })
    expect(exposed2(a.wrapper).blockOf(unknown)).toBeUndefined()
  })
})

const exposed2 = (wrapper: VueWrapper) => wrapper.vm as unknown as { blockOf: (position: Y.RelativePosition) => number | undefined }

describe('cursors and a content the schema refuses', () => {
  it('draws the cursor and the selection of another writer from the awareness', async () => {
    const world = new World({ seed: 41, codec: sharedCodec(), delay: [0, 0] })
    world.server.chapterOf('c1').content = 'alpha beta gamma'
    const ada = world.client('ada', 'c1', 'alpha beta gamma')
    ada.connect()
    world.settle()
    const awareness = new Awareness(ada.session.doc)
    const router = testRouter()
    await router.push('/')
    const host = document.createElement('div')
    document.body.appendChild(host)
    const wrapper = mount(ChapterEditor, { props: { editable: true, session: ada.session, awareness }, global: { plugins: [ui, router] }, attachTo: host })
    mounted.push(wrapper)
    await flushPromises()
    const paragraph = ada.session.doc.getXmlFragment('default').get(0) as Y.XmlElement
    const text = paragraph.get(0) as Y.XmlText
    const at = (index: number) => Y.relativePositionToJSON(Y.createRelativePositionFromTypeIndex(text, index))
    awareness.states.set(4242, { user: { name: 'Wolf', color: '#ff0000' }, cursor: { anchor: at(6), head: at(10) } })
    awareness.emit('change', [{ added: [4242], updated: [], removed: [] }, 'remote'])
    // the plugin hands the update to the editor in the next macrotask
    await new Promise((resolve) => setTimeout(resolve, 20))
    expect(document.querySelector('[data-testid="remote-caret"]')!.textContent).toBe('Wolf')
    expect(document.querySelector('.oea-selection')).not.toBeNull()
    awareness.states.delete(4242)
    awareness.emit('change', [{ added: [], updated: [], removed: [4242] }, 'remote'])
    await new Promise((resolve) => setTimeout(resolve, 20))
    expect(document.querySelector('[data-testid="remote-caret"]')).toBeNull()
  })

  it('says so when the shared text holds a node the schema does not know', async () => {
    const world = new World({ seed: 42, codec: sharedCodec(), delay: [0, 0] })
    const client = world.client('ada', 'c1', '')
    client.session.doc.getXmlFragment('default').insert(0, [new Y.XmlElement('bogusNode')])
    const { wrapper } = await mountShared(client)
    expect(wrapper.emitted('contentError')).toBeDefined()
  })
})
