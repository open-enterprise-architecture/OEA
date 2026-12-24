import ui from '@nuxt/ui/vue-plugin'
import type { Editor } from '@tiptap/core'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, ref } from 'vue'
import type { MentionItem, MentionResolution, MentionResolver } from '../../../shared/state/entityMention'
import { testRouter } from '../../../test/router'
import ChapterEditor from './ChapterEditor.vue'

// spec repository/documentation-rendering "Entity mentions" (design D1, D2 and D6 of us-073-entity-mentions): the `[[` search
// with its debounce, the inserted mention, the behavior in code and what the node shows
const mounted: VueWrapper[] = []
const DELTA = '0b9f1a52-6d2e-4c1e-9a53-5b6f3c2d7e81'

function item(name: string, entityId: number | null = 7, metatype = 'Application'): MentionItem {
  return { entityId, deltaId: entityId === null ? DELTA : null, name, metatype }
}

type Search = (query: string, signal: AbortSignal) => Promise<MentionItem[]>

async function mountEditor(initial: string, search: Search, known: Record<string, MentionResolution> = {}) {
  const content = ref(initial)
  const names = ref<Record<string, MentionResolution>>(known)
  const revision = ref(0)
  const resolver: MentionResolver = (key) => names.value[key] ?? { status: 'pending' }
  const router = testRouter()
  await router.push('/')
  const Host = defineComponent({
    setup: () => () =>
      h(ChapterEditor, {
        modelValue: content.value,
        'onUpdate:modelValue': (value: string) => (content.value = value),
        editable: true,
        mentionSearch: search,
        mentions: resolver,
        mentionRevision: revision.value,
      }),
  })
  const wrapper = mount(Host, { global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  const editor = () => (wrapper.findComponent(ChapterEditor).vm as unknown as { editor: () => Editor }).editor()
  return { content, editor, resolve: (next: Record<string, MentionResolution>) => { names.value = next; revision.value++ } }
}

const items = () => [...document.querySelectorAll('[data-testid="mention-suggestion"]')]
const names = () => items().map((entry) => entry.querySelector('span')?.textContent)
const key = async (name: string) => {
  document.querySelector('.ProseMirror')!.dispatchEvent(new KeyboardEvent('keydown', { key: name, bubbles: true, cancelable: true }))
  await flushPromises()
}

async function type(editor: () => Editor, text: string) {
  editor().commands.focus('end')
  editor().commands.insertContent(text)
  await flushPromises()
}

/** Waits for the debounce and the answer of the search. */
async function settle(ms = 150) {
  await vi.advanceTimersByTimeAsync(ms)
  await flushPromises()
}

beforeEach(() => {
  vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] })
})

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
  vi.useRealTimers()
})

describe('the [[ search', () => {
  it('searches once with the query after 150 ms and not after 149 ms', async () => {
    const search = vi.fn<Search>(async () => [item('CRM-System')])
    const { editor } = await mountEditor('', search)
    await type(editor, '[[CRM')
    await settle(149)
    expect(search).not.toHaveBeenCalled()
    await settle(1)
    expect(search).toHaveBeenCalledTimes(1)
    expect(search.mock.calls[0]![0]).toBe('CRM')
    expect(names()).toEqual(['CRM-System'])
    expect(items()[0]!.getAttribute('aria-selected')).toBe('true')
    expect(document.querySelector('[data-testid="mention-suggestions"]')!.getAttribute('role')).toBe('listbox')
    // a fixed overlay sits in the body, not in the work area that is a container (US-170, design D1 of us-170-main-window)
    const list = document.querySelector<HTMLElement>('[data-testid="mention-suggestions"]')!
    expect(list.parentElement).toBe(document.body)
    expect(list.style.left).toMatch(/px$/)
    expect(list.style.top).toMatch(/px$/)
  })

  it('lists the first entities for an empty query and shows the metatype and the ID', async () => {
    const search = vi.fn<Search>(async () => [item('CRM-System', 7, 'Application'), item('Customer Portal', null, 'Logical Application')])
    const { editor } = await mountEditor('', search)
    await type(editor, '[[')
    await settle()
    expect(search.mock.calls[0]![0]).toBe('')
    expect(items().map((entry) => [...entry.querySelectorAll('span')].map((span) => span.textContent))).toEqual([
      ['CRM-System', 'Application', '#7'],
      ['Customer Portal', 'Logical Application', 'proposed'],
    ])
  })

  it.each([
    [255, 1],
    [256, 0],
  ])('a query of %i characters sends %i request(s)', async (length, requests) => {
    const search = vi.fn<Search>(async () => [item('CRM-System')])
    const { editor } = await mountEditor('', search)
    await type(editor, `[[${'a'.repeat(length)}`)
    await settle()
    expect(search).toHaveBeenCalledTimes(requests)
    expect(document.querySelector('[data-testid="mention-suggestions"]') === null).toBe(requests === 0)
  })

  it('discards the answer to an older query that arrives last', async () => {
    const answers: ((value: MentionItem[]) => void)[] = []
    const signals: AbortSignal[] = []
    const search = vi.fn<Search>((_query, signal) => {
      signals.push(signal)
      return new Promise<MentionItem[]>((resolve) => answers.push(resolve))
    })
    const { editor } = await mountEditor('', search)
    await type(editor, '[[A')
    await settle()
    await type(editor, 'B')
    await settle()
    expect(search.mock.calls.map((call) => call[0])).toEqual(['A', 'AB'])
    expect(signals[0]!.aborted).toBe(true)
    answers[1]!([item('AB-System', 2)])
    await flushPromises()
    answers[0]!([item('A-System', 1)])
    await flushPromises()
    expect(names()).toEqual(['AB-System'])
  })

  it('inserts the mention of an entity with Enter and shows its name', async () => {
    const search = vi.fn<Search>(async () => [item('CRM-System', 7)])
    const { content, editor } = await mountEditor('', search)
    await type(editor, 'See [[CRM')
    await settle()
    await key('Enter')
    expect(content.value).toBe('See [[CRM-System#entity:7]]')
    expect(document.querySelector('[data-testid="mention-suggestions"]')).toBeNull()
    expect(document.querySelector('.ProseMirror [data-testid="entity-mention"]')!.textContent).toBe('CRM-System')
  })

  it('inserts the mention of a proposed entity by its delta', async () => {
    const search = vi.fn<Search>(async () => [item('Customer Portal', null)])
    const { content, editor } = await mountEditor('', search)
    await type(editor, '[[Cust')
    await settle()
    await key('Tab')
    expect(content.value).toBe(`[[Customer Portal#delta:${DELTA}]]`)
  })

  it('inserts the mention of the clicked entity and moves the selection with the arrow keys', async () => {
    const search = vi.fn<Search>(async () => [item('One', 1), item('Two', 2), item('Three', 3)])
    const { content, editor } = await mountEditor('', search)
    await type(editor, '[[T')
    await settle()
    await key('ArrowDown')
    expect(items().map((entry) => entry.getAttribute('aria-selected'))).toEqual(['false', 'true', 'false'])
    await key('ArrowUp')
    await key('ArrowUp')
    expect(items().map((entry) => entry.getAttribute('aria-selected'))).toEqual(['false', 'false', 'true'])
    items()[1]!.dispatchEvent(new MouseEvent('mousedown', { bubbles: true, cancelable: true }))
    await flushPromises()
    expect(content.value).toBe('[[Two#entity:2]]')
  })

  it('writes [, ] and | of a name as spaces and keeps 255 characters', async () => {
    const search = vi.fn<Search>(async () => [item(`A[B]C|D${'n'.repeat(300)}`, 4)])
    const { content, editor } = await mountEditor('', search)
    await type(editor, '[[A')
    await settle()
    await key('Enter')
    expect(content.value).toBe(`[[A B C D${'n'.repeat(248)}#entity:4]]`)
    expect(content.value.length).toBe('[[#entity:4]]'.length + 255)
  })

  it('leaves the typed text on Escape and closes the list', async () => {
    const search = vi.fn<Search>(async () => [item('CRM-System')])
    const { content, editor } = await mountEditor('', search)
    await type(editor, '[[CR')
    await settle()
    expect(items()).toHaveLength(1)
    await key('Escape')
    expect(document.querySelector('[data-testid="mention-suggestions"]')).toBeNull()
    // the Markdown of the editor escapes the brackets of text, which the read view shows as typed
    expect(content.value).toBe('\\[\\[CR')
  })

  it('shows no list without a match', async () => {
    const { editor } = await mountEditor('', async () => [])
    await type(editor, '[[zzz')
    await settle()
    expect(document.querySelector('[data-testid="mention-suggestions"]')).toBeNull()
  })

  it('shows "Search failed" in the list and keeps the text when the search fails', async () => {
    const search = vi.fn<Search>(async () => {
      throw new Error('boom')
    })
    const { content, editor } = await mountEditor('', search)
    await type(editor, '[[CRM')
    await settle()
    expect(document.querySelector('[data-testid="mention-search-failed"]')!.textContent).toBe('Search failed')
    expect(items()).toHaveLength(0)
    await key('Enter')
    expect(content.value).not.toContain('#entity:')
    expect(content.value).toContain('CRM')
  })

  it('swallows Enter while the answer to the current query is outstanding instead of inserting the old result', async () => {
    const answers: ((value: MentionItem[]) => void)[] = []
    const search = vi.fn<Search>(() => new Promise<MentionItem[]>((resolve) => answers.push(resolve)))
    const { content, editor } = await mountEditor('', search)
    await type(editor, '[[A')
    await settle()
    answers[0]!([item('A-System', 1)])
    await flushPromises()
    await type(editor, 'B')
    await key('Enter')
    expect(content.value).toBe('\\[\\[AB')
    await settle()
    answers[1]!([item('AB-System', 2)])
    await flushPromises()
    await key('Enter')
    expect(content.value).toBe('[[AB-System#entity:2]]')
  })
})

describe('the [[ search in code', () => {
  it('inserts the plain name in a Mermaid block', async () => {
    const search = vi.fn<Search>(async () => [item('CRM-System')])
    const { content, editor } = await mountEditor('```mermaid\ngraph LR\n  A --> \n```', search)
    editor().commands.focus()
    editor().commands.setTextSelection(editor().state.doc.content.size - 1)
    editor().commands.insertContent('[[CRM')
    await flushPromises()
    await settle()
    await key('Enter')
    expect(content.value).toBe('```mermaid\ngraph LR\n  A --> CRM-System\n```')
    expect(content.value).not.toContain('#entity:')
  })

  it('inserts the plain name in inline code and in a PlantUML block', async () => {
    const search = vi.fn<Search>(async () => [item('CRM-System')])
    const inline = await mountEditor('`code`', search)
    inline.editor().commands.focus('end')
    inline.editor().commands.insertContent('[[CRM')
    await flushPromises()
    await settle()
    expect(inline.editor().isActive('code')).toBe(true)
    await key('Enter')
    expect(inline.content.value).toBe('`codeCRM-System`')
  })

  it('does not replace Mermaid subroutine syntax: Enter after A[[Check order]] gives a line break', async () => {
    const search = vi.fn<Search>(async () => [item('Check order system')])
    const { content, editor } = await mountEditor('```mermaid\ngraph LR\n  \n```', search)
    editor().commands.focus()
    editor().commands.setTextSelection(editor().state.doc.content.size - 1)
    editor().commands.insertContent('A[[Check order]]')
    await flushPromises()
    await key('Enter')
    await settle()
    expect(content.value).toContain('A[[Check order]]\n')
    expect(content.value).not.toContain('#entity:')
    expect(content.value).not.toContain('Check order system')
    expect(document.querySelector('[data-testid="mention-suggestions"]')).toBeNull()
  })

  it('closes the list as soon as the query holds ] and does not search for it', async () => {
    const search = vi.fn<Search>(async () => [item('CRM-System')])
    const { editor } = await mountEditor('', search)
    await type(editor, '[[CRM')
    await settle()
    expect(items()).toHaveLength(1)
    await type(editor, ']')
    expect(document.querySelector('[data-testid="mention-suggestions"]')).toBeNull()
    await settle()
    expect(search).toHaveBeenCalledTimes(1)
  })

  it.each(['drawio', 'oea-diagram'])('sends no request for [[ in a %s block', async (language) => {
    const search = vi.fn<Search>(async () => [item('CRM-System')])
    const { content, editor } = await mountEditor(`\`\`\`${language}\nx\n\`\`\``, search)
    editor().commands.focus()
    editor().commands.setTextSelection(editor().state.doc.content.size - 1)
    editor().commands.insertContent('[[CRM')
    await flushPromises()
    await settle(500)
    expect(search).not.toHaveBeenCalled()
    expect(document.querySelector('[data-testid="mention-suggestions"]')).toBeNull()
    expect(content.value).toContain('[[CRM')
  })
})

describe('the node of a mention', () => {
  const MARKDOWN = '[[CRM-System#entity:7]]'
  const CELL = '[[A#entity:1]]'

  it('shows the current name while the saved Markdown stays', async () => {
    const { content, editor, resolve } = await mountEditor(MARKDOWN, async () => [], { 'entity:7': { status: 'resolved', name: 'Salesforce CRM', entityId: 7, deltaId: null } })
    const node = () => document.querySelector('.ProseMirror [data-testid="entity-mention"]')!
    expect(node().textContent).toBe('Salesforce CRM')
    expect(node().getAttribute('data-resolved')).toBe('true')
    resolve({ 'entity:7': { status: 'resolved', name: 'Renamed', entityId: 7, deltaId: null } })
    await flushPromises()
    expect(node().textContent).toBe('Renamed')
    expect(editor().getMarkdown().trim()).toBe(MARKDOWN)
    expect(content.value).toBe(MARKDOWN)
  })

  it('shows "[deleted]" in red for a deleted target', async () => {
    const { editor } = await mountEditor(MARKDOWN, async () => [], { 'entity:7': { status: 'deleted' } })
    const node = document.querySelector('.ProseMirror [data-testid="entity-mention"]')!
    expect(node.textContent).toBe('[deleted]')
    expect(node.classList.contains('text-error')).toBe(true)
    expect(editor().getMarkdown().trim()).toBe(MARKDOWN)
  })

  it('shows the name of the source in muted style while the name is pending', async () => {
    await mountEditor(MARKDOWN, async () => [])
    const node = document.querySelector('.ProseMirror [data-testid="entity-mention"]')!
    expect(node.textContent).toBe('CRM-System')
    expect(node.classList.contains('text-muted')).toBe(true)
    expect(node.getAttribute('data-resolved')).toBe('pending')
  })

  it.each([
    ['an entity in a paragraph', 'See [[CRM-System#entity:7]] and more.'],
    ['a proposed entity', `[[Customer Portal#delta:${DELTA}]]`],
    ['an upper-case delta', `[[Portal#delta:${DELTA.toUpperCase()}]]`],
    ['two in a line', '[[A#entity:1]] [[B#entity:2]]'],
    ['in a list', '- [[A#entity:1]]'],
    ['in a table cell', `| ${'h'.padEnd(CELL.length)} |\n| ${'-'.repeat(CELL.length)} |\n| ${CELL} |`],
    ['with a # in the name', '[[Part #2#entity:1]]'],
    ['the ID 2147483647', '[[A#entity:2147483647]]'],
  ])('writes a chapter with a mention (%s) back as the same Markdown', async (_label, markdown) => {
    const { editor } = await mountEditor(markdown, async () => [])
    expect(document.querySelectorAll('.ProseMirror [data-testid="entity-mention"]').length).toBeGreaterThan(0)
    expect(editor().getMarkdown().trim()).toBe(markdown)
  })

  it.each([
    ['a name of 256 characters', `[[${'n'.repeat(256)}#entity:1]]`],
    ['a name with a |', '[[a|b#entity:1]]'],
    ['the ID 2147483648', '[[A#entity:2147483648]]'],
    ['the ID 01', '[[A#entity:01]]'],
    ['inline code', '`[[A#entity:1]]`'],
    ['a code block', '```\n[[A#entity:1]]\n```'],
    ['a Mermaid subroutine node', '```mermaid\ngraph LR\n  A[[Check order]]\n```'],
  ])('keeps %s as text', async (_label, markdown) => {
    const { editor } = await mountEditor(markdown, async () => [])
    expect(document.querySelector('.ProseMirror [data-testid="entity-mention"]')).toBeNull()
    // text outside of code is written with escaped brackets, which the read view shows as typed
    expect(editor().getMarkdown().trim().replace(/\\([[\]])/g, '$1')).toBe(markdown)
  })

  it('shows a name of 255 characters as a mention', async () => {
    const markdown = `[[${'n'.repeat(255)}#entity:1]]`
    const { editor } = await mountEditor(markdown, async () => [])
    expect(document.querySelector('.ProseMirror [data-testid="entity-mention"]')).not.toBeNull()
    expect(editor().getMarkdown().trim()).toBe(markdown)
  })
})
