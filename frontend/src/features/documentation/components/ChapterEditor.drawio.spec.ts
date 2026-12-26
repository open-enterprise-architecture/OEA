import ui from '@nuxt/ui/vue-plugin'
import type { Editor } from '@tiptap/core'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, ref } from 'vue'
import { session } from '../../../shared/state/session'
import { DRAWIO_URL, renderingApi, TWO_SHAPES } from '../../../test/rendering'
import { testRouter } from '../../../test/router'
import { savedXml } from '../state/drawio/labelNames'
import ChapterEditor from './ChapterEditor.vue'

// spec repository/documentation-rendering "Draw.io editor" (design D6 of us-078-plantuml-drawio): the block of the preview, the
// insertion of a new block, the content limit and who is offered what
vi.mock('../state/mermaid', () => ({ renderMermaid: async () => ({ svg: '<svg/>' }) }))

const mounted: VueWrapper[] = []
const fence = (xml: string) => `\`\`\`drawio\n${xml}\n\`\`\``
const MODEL = '<mxGraphModel/>'

function me(permissions: string[]) {
  session.me = {
    principal: { principalType: 'person', id: 12, displayName: 'Michael' },
    mfaSatisfied: true,
    spellChecking: { enabled: true, styleHints: true, language: null },
    roles: [],
    permissions: permissions.map((permission) => ({ permission, grantedBy: [] })),
    csrfToken: 'csrf',
  } as unknown as typeof session.me
}

async function mountEditor(initial: string, options: { editable?: boolean; url?: string | null } = {}) {
  const content = ref(initial)
  const router = testRouter()
  await router.push('/')
  const fetchFn = renderingApi({ drawioEditorUrl: options.url === undefined ? DRAWIO_URL : options.url })
  const Host = defineComponent({
    setup: () => () =>
      h(ChapterEditor, { modelValue: content.value, 'onUpdate:modelValue': (value: string) => (content.value = value), editable: options.editable ?? true, fetchFn }),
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

function save(xml: string) {
  const frame = testId('drawio-editor-frame') as HTMLIFrameElement
  window.dispatchEvent(
    new MessageEvent('message', { data: JSON.stringify({ event: 'save', xml, exit: true }), origin: DRAWIO_URL, source: frame.contentWindow }),
  )
  return flushPromises()
}

/** A valid model of exactly this length. */
const model = (length: number) => `<mxGraphModel a="${'x'.repeat(length - 20)}"/>`

afterEach(() => {
  session.me = undefined
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
})

describe('ChapterEditor with Draw.io', () => {
  it('edits a block of the preview and writes the XML into the chapter', async () => {
    me(['entity:read', 'entity:write'])
    const { content } = await mountEditor(`Before\n\n${fence(MODEL)}\n\nAfter`)
    await click('editor-preview-toggle')
    await click('drawio-open')
    await save(TWO_SHAPES)
    expect(content.value).toBe(`Before\n\n${fence(TWO_SHAPES)}\n\nAfter`)
    expect(testId('drawio-editor-frame')).toBeNull()
  })

  it('accepts a chapter of exactly 100 000 characters and refuses 100 001', async () => {
    me(['entity:read', 'entity:write'])
    const { content } = await mountEditor(fence(MODEL))
    await click('editor-preview-toggle')
    await click('drawio-open')
    // the fences take 14 characters
    await save(model(100_000 - 14 + 1))
    expect(content.value).toBe(fence(MODEL))
    expect(testId('drawio-editor-message')!.textContent).toContain('100,000')
    expect(testId('drawio-editor-frame')).not.toBeNull()
    await save(model(100_000 - 14))
    expect(content.value).toHaveLength(100_000)
    expect(content.value.startsWith('```drawio\n<mxGraphModel a="xxx')).toBe(true)
    expect(testId('drawio-editor-frame')).toBeNull()
  })

  it('checks the limit on the XML after a mention without its name was removed (design D5 of us-180-drawio-label-names)', async () => {
    me(['entity:read', 'entity:write'])
    const { content } = await mountEditor(fence(MODEL))
    await click('editor-preview-toggle')
    await click('drawio-open')
    const withMention = (padding: number) =>
      `<mxGraphModel a="${'x'.repeat(padding)}"><root><object id="a" label="CRM" oeaMentions="[[CRM-System#entity:12]]"><mxCell/></object></root></mxGraphModel>`
    // the stored XML is shorter than the saved one by the mention; a padding makes it exactly the limit, or one more
    const padding = 100_000 - 14 - savedXml(withMention(0)).length
    expect(withMention(padding).length).toBeGreaterThan(100_000 - 14)
    await save(withMention(padding + 1))
    expect(content.value).toBe(fence(MODEL))
    expect(testId('drawio-editor-message')!.textContent).toContain('100,000')
    await save(withMention(padding))
    expect(content.value).toHaveLength(100_000)
    expect(content.value).not.toContain('oeaMentions')
  })

  it('inserts an empty block, opens the editor with an empty canvas and writes the saved XML into the block', async () => {
    me(['entity:read', 'entity:write'])
    const { content, editor } = await mountEditor('Intro\n\n```drawio\n<mxGraphModel/>\n```')
    editor().commands.focus('end')
    await click('editor-insert-drawio')
    const frame = testId('drawio-editor-frame') as HTMLIFrameElement
    expect(content.value).toContain('```drawio')
    const post = vi.spyOn(frame.contentWindow!, 'postMessage')
    window.dispatchEvent(new MessageEvent('message', { data: '{"event":"init"}', origin: DRAWIO_URL, source: frame.contentWindow }))
    expect(post).toHaveBeenCalledWith(JSON.stringify({ action: 'load', xml: '<mxGraphModel/>', autosave: 0 }), DRAWIO_URL)
    await save(TWO_SHAPES)
    const blocks = content.value.split('```drawio').length - 1
    expect(blocks).toBe(2)
    expect(content.value).toContain(fence(TWO_SHAPES))
    expect(content.value.startsWith('Intro')).toBe(true)
  })

  it('keeps the inserted block empty when the editor exits', async () => {
    me(['entity:read', 'entity:write'])
    const { content, editor } = await mountEditor('Intro')
    editor().commands.focus('end')
    await click('editor-insert-drawio')
    const frame = testId('drawio-editor-frame') as HTMLIFrameElement
    window.dispatchEvent(new MessageEvent('message', { data: '{"event":"exit"}', origin: DRAWIO_URL, source: frame.contentWindow }))
    await flushPromises()
    expect(testId('drawio-editor-frame')).toBeNull()
    expect(content.value).toContain('```drawio')
    expect(content.value).not.toContain('mxGraphModel')
  })

  it.each([
    ['without the editor URL', ['entity:read', 'entity:write'], true, null],
    ['without entity:write', ['entity:read'], true, DRAWIO_URL],
    ['for a read-only document', ['entity:read', 'entity:write'], false, DRAWIO_URL],
  ])('does not offer "Insert Draw.io diagram" %s', async (_name, permissions, editable, url) => {
    me(permissions)
    await mountEditor('Text', { editable, url })
    expect(testId('editor-insert-drawio')).toBeNull()
  })

  it('offers "Insert Draw.io diagram" with the editor URL, entity:write and a writable document', async () => {
    me(['entity:read', 'entity:write'])
    await mountEditor('Text')
    expect(testId('editor-insert-drawio')).not.toBeNull()
  })
})
