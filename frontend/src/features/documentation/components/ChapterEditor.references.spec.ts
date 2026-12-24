import ui from '@nuxt/ui/vue-plugin'
import type { Editor } from '@tiptap/core'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import { defineComponent, h, ref } from 'vue'
import { PAGE_IN_VIEW } from '../../../shared/workspace/tabContext'
import type { ChapterReferenceTarget } from '../../../shared/state/chapterReference'
import { testRouter } from '../../../test/router'
import ChapterEditor from './ChapterEditor.vue'

// spec repository/documentation-rendering "Chapter cross-references" (design D2 of us-131-chapter-cross-references): the
// `{{` list of the chapters of the document, the inserted reference and what the node shows
const mounted: VueWrapper[] = []

function target(title: string, alias: string | null = null, n = 0): ChapterReferenceTarget {
  const suffix = String(n).padStart(12, '0')
  return { referenceId: `00000000-0000-4000-8000-${suffix}`, id: `chapter-${n}`, title, alias }
}

const CELL = '{{Context#chapter:00000000-0000-4000-8000-000000000001}}'
const CHAPTERS = [target('Context', null, 1), target('Building block view', 'bbv', 2), target('Runtime of the building blocks', 'runtime', 3)]

async function mountEditor(initial = '', chapters: ChapterReferenceTarget[] = CHAPTERS) {
  const content = ref(initial)
  const shown = ref(true)
  const targets = ref(chapters)
  const router = testRouter()
  await router.push('/')
  const Host = defineComponent({
    setup: () => () =>
      h(ChapterEditor, { modelValue: content.value, 'onUpdate:modelValue': (value: string) => (content.value = value), editable: true, chapters: targets.value }),
  })
  const wrapper = mount(Host, { global: { plugins: [ui, router], provide: { [PAGE_IN_VIEW as symbol]: shown } }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  const editor = () => (wrapper.findComponent(ChapterEditor).vm as unknown as { editor: () => Editor }).editor()
  return { content, targets, editor, shown }
}

const items = () => [...document.querySelectorAll('[data-testid="chapter-suggestion"]')]
const titles = () => items().map((item) => item.firstChild?.textContent)
const key = async (name: string) => {
  document.querySelector('.ProseMirror')!.dispatchEvent(new KeyboardEvent('keydown', { key: name, bubbles: true, cancelable: true }))
  await flushPromises()
}

async function type(editor: () => Editor, text: string) {
  editor().commands.focus('end')
  editor().commands.insertContent(text)
  await flushPromises()
}

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
})

describe('chapter references in the editor', () => {
  it('lists the chapters on {{ with the matching one first and preselected', async () => {
    const { editor } = await mountEditor()
    await type(editor, '{{Buil')
    expect(titles()).toEqual(['Building block view', 'Runtime of the building blocks'])
    expect(items().map((item) => item.getAttribute('aria-selected'))).toEqual(['true', 'false'])
    expect(document.querySelector('[data-testid="chapter-suggestions"]')!.getAttribute('role')).toBe('listbox')
    // a fixed overlay sits in the body, not in the work area that is a container (US-170, design D1 of us-170-main-window)
    const list = document.querySelector<HTMLElement>('[data-testid="chapter-suggestions"]')!
    expect(list.parentElement).toBe(document.body)
    expect(list.style.left).toMatch(/px$/)
    expect(list.style.top).toMatch(/px$/)
  })

  it('closes the list when the page leaves the view, and it stays closed when the page is shown again', async () => {
    const { editor, shown } = await mountEditor()
    await type(editor, '{{')
    expect(items().length).toBeGreaterThan(0)
    shown.value = false
    await flushPromises()
    expect(items()).toHaveLength(0)
    shown.value = true
    await flushPromises()
    // closed, not hidden: it opens again with the next `{{`
    expect(items()).toHaveLength(0)
  })

  it('finds a chapter by its alias', async () => {
    const { editor } = await mountEditor()
    await type(editor, '{{bbv')
    expect(titles()).toEqual(['Building block view'])
  })

  it('lists every chapter, the current one included, for an empty query', async () => {
    const { editor } = await mountEditor()
    await type(editor, '{{')
    expect(titles()).toEqual(['Context', 'Building block view', 'Runtime of the building blocks'])
  })

  it('moves the selection with the arrow keys', async () => {
    const { editor } = await mountEditor()
    await type(editor, '{{o')
    expect(items()[0]!.getAttribute('aria-selected')).toBe('true')
    await key('ArrowDown')
    expect(items().map((item) => item.getAttribute('aria-selected'))).toEqual(['false', 'true', 'false'])
    await key('ArrowUp')
    await key('ArrowUp')
    expect(items().map((item) => item.getAttribute('aria-selected'))).toEqual(['false', 'false', 'true'])
  })

  it('inserts the reference with Enter and shows the current title', async () => {
    const { content, editor } = await mountEditor()
    await type(editor, 'See {{Buil')
    await key('Enter')
    expect(content.value).toBe('See {{Building block view#chapter:00000000-0000-4000-8000-000000000002}}')
    expect(document.querySelector('[data-testid="chapter-suggestions"]')).toBeNull()
    expect(document.querySelector('.ProseMirror [data-testid="chapter-reference"]')!.textContent).toBe('Building block view')
  })

  it('inserts the reference of the clicked chapter', async () => {
    const { content, editor } = await mountEditor()
    await type(editor, '{{o')
    items()[2]!.dispatchEvent(new MouseEvent('mousedown', { bubbles: true, cancelable: true }))
    await flushPromises()
    expect(content.value).toBe('{{Runtime of the building blocks#chapter:00000000-0000-4000-8000-000000000003}}')
  })

  it('writes a title with | and { into the name with spaces in their place', async () => {
    const { content, editor } = await mountEditor('', [target('A|B {C}', null, 4)])
    await type(editor, '{{A')
    await key('Enter')
    expect(content.value).toBe('{{A B  C #chapter:00000000-0000-4000-8000-000000000004}}')
  })

  it('leaves the typed text on Escape and closes the list', async () => {
    const { content, editor } = await mountEditor()
    await type(editor, '{{Buil')
    await key('Escape')
    expect(document.querySelector('[data-testid="chapter-suggestions"]')).toBeNull()
    expect(content.value).toBe('{{Buil')
  })

  it('shows no list without a matching chapter', async () => {
    const { editor } = await mountEditor()
    await type(editor, '{{zzz')
    expect(document.querySelector('[data-testid="chapter-suggestions"]')).toBeNull()
  })

  it.each([
    [19, 19],
    [20, 20],
    [21, 20],
  ])('shows at most 20 chapters: %i matching show %i', async (count, shown) => {
    const many = Array.from({ length: count }, (_value, index) => target(`Chapter ${index}`, null, index))
    const { editor } = await mountEditor('', many)
    await type(editor, '{{Chap')
    expect(items()).toHaveLength(shown)
  })

  it('inserts the plain title in a Mermaid block, also after [', async () => {
    const { content, editor } = await mountEditor('```mermaid\ngraph LR\n  A[\n```')
    editor().commands.focus()
    editor().commands.setTextSelection(editor().state.doc.content.size - 1)
    editor().commands.insertContent('{{Buil')
    await flushPromises()
    expect(titles()[0]).toBe('Building block view')
    await key('Enter')
    expect(content.value).toBe('```mermaid\ngraph LR\n  A[Building block view\n```')
  })

  it('inserts the plain title in inline code', async () => {
    const { content, editor } = await mountEditor('`code`')
    editor().commands.focus('end')
    editor().commands.insertContent('{{Buil')
    await flushPromises()
    expect(editor().isActive('code')).toBe(true)
    await key('Enter')
    expect(content.value).toBe('`codeBuilding block view`')
    expect(content.value).not.toContain('#chapter:')
  })

  it('shows the new title of a renamed chapter while the saved Markdown stays', async () => {
    const markdown = '{{Building block view#chapter:00000000-0000-4000-8000-000000000002}}'
    const { content, targets, editor } = await mountEditor(markdown)
    const node = () => document.querySelector('.ProseMirror [data-testid="chapter-reference"]')!
    expect(node().textContent).toBe('Building block view')
    targets.value = [target('Context', null, 1), target('Components', 'bbv', 2)]
    await flushPromises()
    expect(node().textContent).toBe('Components')
    expect(editor().getMarkdown()).toBe(markdown)
    expect(content.value).toBe(markdown)
  })

  it('shows "[deleted chapter]" in red for a reference without a chapter', async () => {
    const { editor } = await mountEditor('{{Gone#chapter:00000000-0000-4000-8000-0000000000ff}}')
    const node = document.querySelector('.ProseMirror [data-testid="chapter-reference"]')!
    expect(node.textContent).toBe('[deleted chapter]')
    expect(node.classList.contains('text-error')).toBe(true)
    expect(editor().getMarkdown()).toBe('{{Gone#chapter:00000000-0000-4000-8000-0000000000ff}}')
  })

  it.each([
    ['in a paragraph', 'See {{Building block view#chapter:00000000-0000-4000-8000-000000000002}} and more.'],
    ['two in a line', '{{A#chapter:00000000-0000-4000-8000-000000000001}} {{B#chapter:00000000-0000-4000-8000-000000000002}}'],
    ['in a list', '- {{Context#chapter:00000000-0000-4000-8000-000000000001}}'],
    ['in a table cell', `| ${'h'.padEnd(CELL.length)} |\n| ${'-'.repeat(CELL.length)} |\n| ${CELL} |`],
    ['with an upper-case ID', '{{A#chapter:ABCDEF00-0000-4000-8000-000000000001}}'],
    ['with a # in the name', '{{Part #2#chapter:00000000-0000-4000-8000-000000000001}}'],
  ])('writes a chapter with a reference %s back as the same Markdown', async (_label, markdown) => {
    const { editor } = await mountEditor(markdown)
    expect(document.querySelectorAll('.ProseMirror [data-testid="chapter-reference"]').length).toBeGreaterThan(0)
    expect(editor().getMarkdown().trim()).toBe(markdown)
  })

  it.each([
    ['a name of 201 characters', `{{${'n'.repeat(201)}#chapter:00000000-0000-4000-8000-000000000001}}`],
    ['a name with a |', '{{a|b#chapter:00000000-0000-4000-8000-000000000001}}'],
    ['inline code', '`{{A#chapter:00000000-0000-4000-8000-000000000001}}`'],
    ['a code block', '```\n{{A#chapter:00000000-0000-4000-8000-000000000001}}\n```'],
  ])('keeps %s as text', async (_label, markdown) => {
    const { editor } = await mountEditor(markdown)
    expect(document.querySelector('.ProseMirror [data-testid="chapter-reference"]')).toBeNull()
    expect(editor().getMarkdown().trim()).toBe(markdown)
  })

  it('shows a name of 200 characters as a reference', async () => {
    const markdown = `{{${'n'.repeat(200)}#chapter:00000000-0000-4000-8000-000000000001}}`
    const { editor } = await mountEditor(markdown)
    expect(document.querySelector('.ProseMirror [data-testid="chapter-reference"]')).not.toBeNull()
    expect(editor().getMarkdown().trim()).toBe(markdown)
  })

  it('reports a click on the reference of the preview as navigation to the chapter', async () => {
    const markdown = '{{Building block view#chapter:00000000-0000-4000-8000-000000000002}}'
    const navigated: string[] = []
    const content = ref(markdown)
    const router = testRouter()
    await router.push('/')
    const Host = defineComponent({
      setup: () => () =>
        h(ChapterEditor, {
          modelValue: content.value,
          'onUpdate:modelValue': (value: string) => (content.value = value),
          editable: true,
          chapters: CHAPTERS,
          onNavigate: (id: string) => navigated.push(id),
        }),
    })
    mounted.push(mount(Host, { global: { plugins: [ui, router] }, attachTo: document.body }))
    await flushPromises()
    ;(document.querySelector('[data-testid="editor-preview-toggle"]') as HTMLElement).click()
    await flushPromises()
    ;(document.querySelector('[data-testid="markdown-view"] a') as HTMLElement).click()
    await flushPromises()
    expect(navigated).toEqual(['chapter-2'])
  })
})
