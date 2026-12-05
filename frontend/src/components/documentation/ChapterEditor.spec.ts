import ui from '@nuxt/ui/vue-plugin'
import type { Editor } from '@tiptap/core'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, ref } from 'vue'
import { diagram, diagramApi, ME_DIAGRAM_READER } from '../../test/diagrams'
import { testRouter } from '../../test/router'
import ChapterEditor from './ChapterEditor.vue'

// spec repository/documentation-rendering "WYSIWYG editor", "Mermaid diagrams" and "Embedded OEA diagrams" (design D7
// of us-071-entity-documentation): the toolbar, the Mermaid and diagram blocks and the preview
vi.mock('../../markdown/mermaid', () => ({ renderMermaid: async (source: string) => ({ svg: `<svg><text>${source.trim()}</text></svg>` }) }))

const mounted: VueWrapper[] = []
const DIAGRAM = diagram({ name: 'CRM Context' })

async function mountEditor(initial = '', editable = true) {
  const content = ref(initial)
  const router = testRouter()
  await router.push('/')
  const fetchFn = diagramApi({ me: ME_DIAGRAM_READER, diagrams: [DIAGRAM], shapes: [] })
  const Host = defineComponent({
    setup: () => () => h(ChapterEditor, { modelValue: content.value, 'onUpdate:modelValue': (value: string) => (content.value = value), editable, fetchFn }),
  })
  const wrapper = mount(Host, { global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  const editor = () => (wrapper.findComponent(ChapterEditor).vm as unknown as { editor: () => Editor }).editor()
  return { wrapper, content, editor }
}

const testId = (id: string) => document.querySelector<HTMLElement>(`[data-testid="${id}"]`)
const click = async (id: string) => {
  testId(id)!.click()
  await flushPromises()
}

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
})

describe('ChapterEditor', () => {
  it('edits the Markdown of the chapter', async () => {
    const { content, editor } = await mountEditor('Some text')
    expect(document.querySelector('.ProseMirror')!.textContent).toBe('Some text')
    editor().commands.focus('end')
    editor().commands.insertContent(' more')
    await flushPromises()
    expect(content.value).toBe('Some text more')
  })

  it('offers no toolbar and no editing to a read-only editor', async () => {
    await mountEditor('Some text', false)
    expect(testId('editor-toolbar')).toBeNull()
    expect(document.querySelector('.ProseMirror')!.getAttribute('contenteditable')).toBe('false')
  })

  it.each([
    ['editor-h1', '# '],
    ['editor-h2', '## '],
    ['editor-h3', '### '],
    ['editor-h4', '#### '],
    ['editor-bold', '**'],
    ['editor-italic', '*'],
    ['editor-code', '`'],
    ['editor-bullet-list', '- '],
    ['editor-ordered-list', '1. '],
    ['editor-code-block', '```'],
  ])('formats with %s as Markdown starting %j', async (button, marker) => {
    const { content, editor } = await mountEditor('word')
    editor().commands.selectAll()
    await click(button)
    await vi.waitFor(() => expect(content.value).toContain(marker))
    expect(content.value).toContain('word')
    // the button is pressed while the format is active, and pressing it again removes the format
    await vi.waitFor(() => expect(testId(button)!.getAttribute('aria-pressed')).toBe('true'))
    await click(button)
    await vi.waitFor(() => expect(content.value).toBe('word'))
  })

  it('inserts a table with a header row', async () => {
    const { content } = await mountEditor('')
    await click('editor-table')
    expect(content.value).toMatch(/^\n?\|.*\|\n\| -+ \| -+ \| -+ \|\n/)
    expect(document.querySelectorAll('.ProseMirror th')).toHaveLength(3)
    expect(document.querySelectorAll('.ProseMirror tr')).toHaveLength(3)
  })

  it('inserts a Mermaid block as a code block with the language mermaid', async () => {
    const { content } = await mountEditor('')
    await click('editor-mermaid')
    expect(content.value).toContain('```mermaid\ngraph LR')
  })

  it('shows the language of a code block and changes it', async () => {
    const { content } = await mountEditor('```mermaid\ngraph LR\n```')
    document.querySelector('.ProseMirror')!.dispatchEvent(new Event('focus'))
    // the cursor is in the code block of the document
    await click('editor-code-block')
    expect(content.value.trim()).toBe('graph LR')
  })

  describe('links', () => {
    async function link(url: string) {
      const result = await mountEditor('guide')
      result.editor().commands.selectAll()
      await click('editor-link')
      const input = testId('editor-link-url') as HTMLInputElement
      input.value = url
      input.dispatchEvent(new Event('input', { bubbles: true }))
      await flushPromises()
      return result
    }

    it.each(['https://example.org/guide', 'http://example.org', 'mailto:kurt@example.org'])('applies the link %s', async (url) => {
      const { content } = await link(url)
      expect(testId('editor-link-invalid')).toBeNull()
      await click('editor-link-apply')
      expect(content.value).toBe(`[guide](${url})`)
      expect(testId('editor-link-form')).toBeNull()
    })

    it.each(['javascript:alert(1)', 'data:text/html;base64,PHNjcmlwdD4=', 'ftp://example.org', 'example.org'])('refuses the link %s', async (url) => {
      const { content } = await link(url)
      expect(testId('editor-link-invalid')!.textContent).toBe('Only https, http and mailto links are allowed.')
      expect(testId('editor-link-apply')!.hasAttribute('disabled')).toBe(true)
      testId('editor-link-form')!.dispatchEvent(new Event('submit', { cancelable: true }))
      await flushPromises()
      expect(content.value).toBe('guide')
    })

    it('removes a link with an empty address', async () => {
      const { content, editor } = await mountEditor('[guide](https://example.org/)')
      editor().commands.selectAll()
      await click('editor-link')
      expect((testId('editor-link-url') as HTMLInputElement).value).toBe('https://example.org/')
      const input = testId('editor-link-url') as HTMLInputElement
      input.value = ''
      input.dispatchEvent(new Event('input', { bubbles: true }))
      await flushPromises()
      await click('editor-link-apply')
      expect(content.value).toBe('guide')
    })
  })

  describe('"Insert diagram"', () => {
    it('searches the diagrams and inserts an oea-diagram block with the ID of the chosen one', async () => {
      const { content } = await mountEditor('Text')
      await click('editor-insert-diagram')
      await vi.waitFor(() => expect(document.querySelectorAll('[data-testid="insert-diagram-item"]').length).toBeGreaterThan(0))
      const item = [...document.querySelectorAll<HTMLElement>('[data-testid="insert-diagram-item"]')].find((entry) => entry.textContent?.includes('CRM Context'))!
      item.click()
      await flushPromises()
      expect(content.value).toContain(`\`\`\`oea-diagram\n${DIAGRAM.id}\n\`\`\``)
      expect(testId('insert-diagram')).toBeNull()
    })

    it('says so when no diagram matches', async () => {
      await mountEditor('')
      await click('editor-insert-diagram')
      const search = testId('insert-diagram-search') as HTMLInputElement
      search.value = 'no such diagram'
      search.dispatchEvent(new Event('input', { bubbles: true }))
      await vi.waitFor(() => expect(testId('insert-diagram-empty')).not.toBeNull(), { timeout: 2000 })
    })
  })

  it('switches between the editor and the preview with the rendered blocks', async () => {
    const { content } = await mountEditor('# Title\n\n```mermaid\ngraph LR\n```')
    expect(document.querySelector('.ProseMirror')).not.toBeNull()
    await click('editor-preview-toggle')
    expect(document.querySelector('.ProseMirror')).toBeNull()
    expect(testId('markdown-view')!.querySelector('h1')!.textContent).toBe('Title')
    expect(testId('mermaid-svg')!.textContent).toBe('graph LR')
    expect(testId('editor-h1')).toBeNull()
    await click('editor-preview-toggle')
    expect(document.querySelector('.ProseMirror')).not.toBeNull()
    expect(content.value).toContain('# Title')
  })
})
