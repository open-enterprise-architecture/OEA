import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import DrawioEditorModal from './DrawioEditorModal.vue'

// spec repository/documentation-rendering "Draw.io editor" (design D6 of us-078-plantuml-drawio; REQ-180 AC3): the bridge
// with a fake frame
const ORIGIN = 'https://drawio.example.org'
const MODEL = '<mxGraphModel><root><mxCell id="0"/></root></mxGraphModel>'
const mounted: VueWrapper[] = []

async function modal(props: { xml?: string; accept?: (xml: string) => boolean; open?: boolean } = {}) {
  const wrapper = mount(DrawioEditorModal, {
    props: { editorUrl: ORIGIN, xml: props.xml ?? MODEL, accept: props.accept, open: props.open ?? true, 'onUpdate:open': (value: boolean) => void wrapper.setProps({ open: value }) },
    global: { plugins: [ui] },
    attachTo: document.body,
  })
  mounted.push(wrapper)
  await flushPromises()
  const frame = () => document.querySelector<HTMLIFrameElement>('[data-testid="drawio-editor-frame"]')
  const post = frame() ? vi.spyOn(frame()!.contentWindow!, 'postMessage') : undefined
  const say = (data: unknown, origin = ORIGIN, source: Window | null | undefined = frame()?.contentWindow) =>
    window.dispatchEvent(new MessageEvent('message', { data: typeof data === 'string' ? data : JSON.stringify(data), origin, source: source ?? null }))
  return { wrapper, frame, post, say }
}

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
})

describe('DrawioEditorModal', () => {
  it('opens the editor of the configured origin in a sandboxed frame', async () => {
    const { frame } = await modal()
    expect(frame()!.getAttribute('src')).toMatch(new RegExp(`^${ORIGIN}/\\?embed=1&proto=json&spin=1&ui=min&stealth=1&offline=1&noSaveBtn=1&saveAndExit=1&lang=en$`))
    expect(frame()!.getAttribute('sandbox')).toBe('allow-scripts allow-same-origin allow-downloads allow-popups')
    expect(frame()!.getAttribute('referrerpolicy')).toBe('no-referrer')
  })

  it('answers init with load of the XML of the block, to the origin of the editor only', async () => {
    const { say, post } = await modal()
    say({ event: 'init' })
    expect(post).toHaveBeenCalledWith(JSON.stringify({ action: 'load', xml: MODEL, autosave: 0 }), ORIGIN)
  })

  it('loads an empty model for a new block', async () => {
    const { say, post } = await modal({ xml: '' })
    say({ event: 'init' })
    expect(post).toHaveBeenCalledWith(JSON.stringify({ action: 'load', xml: '<mxGraphModel/>', autosave: 0 }), ORIGIN)
  })

  it('saves the model into the block and closes', async () => {
    const { wrapper, say } = await modal()
    const next = '<mxGraphModel><root><mxCell id="0"/><mxCell id="1" parent="0"/></root></mxGraphModel>'
    say({ event: 'save', xml: next, exit: true })
    await flushPromises()
    expect(wrapper.emitted('save')).toEqual([[next]])
    expect(wrapper.props('open')).toBe(false)
  })

  it('unwraps an uncompressed file and refuses a compressed one', async () => {
    const { wrapper, say } = await modal()
    say({ event: 'save', xml: '<mxfile><diagram id="a">jZJNb4MwDIb</diagram></mxfile>', exit: true })
    await flushPromises()
    expect(wrapper.emitted('save')).toBeUndefined()
    expect(document.querySelector('[data-testid="drawio-editor-message"]')!.textContent).toContain('compressed')
    expect(wrapper.props('open')).toBe(true)
    say({ event: 'save', xml: `<mxfile><diagram id="a">${MODEL}</diagram></mxfile>`, exit: true })
    await flushPromises()
    expect(wrapper.emitted('save')).toEqual([[MODEL]])
  })

  it.each(['<svg/>', '<mxGraphModel>', 'text'])('refuses XML that is no model (%s)', async (xml) => {
    const { wrapper, say } = await modal()
    say({ event: 'save', xml })
    await flushPromises()
    expect(wrapper.emitted('save')).toBeUndefined()
    expect(wrapper.props('open')).toBe(true)
    expect(document.querySelector('[data-testid="drawio-editor-message"]')).not.toBeNull()
  })

  it('closes on exit without a change', async () => {
    const { wrapper, say } = await modal()
    say({ event: 'exit' })
    await flushPromises()
    expect(wrapper.emitted('save')).toBeUndefined()
    expect(wrapper.props('open')).toBe(false)
  })

  it('stays open with the limit message when the chapter cannot hold the XML', async () => {
    const accept = vi.fn(() => false)
    const { wrapper, say } = await modal({ accept })
    say({ event: 'save', xml: MODEL, exit: true })
    await flushPromises()
    expect(accept).toHaveBeenCalledWith(MODEL)
    expect(wrapper.emitted('save')).toBeUndefined()
    expect(wrapper.props('open')).toBe(true)
    expect(document.querySelector('[data-testid="drawio-editor-message"]')!.textContent).toContain('100,000')
  })

  it('ignores a message of a foreign origin, of another window and one that is not JSON', async () => {
    const { wrapper, say, post } = await modal()
    say({ event: 'save', xml: MODEL, exit: true }, 'https://evil.example.org')
    say({ event: 'save', xml: MODEL, exit: true }, ORIGIN, window)
    say({ event: 'init' }, 'https://evil.example.org')
    say('not json')
    say('{"event":"save"}')
    await flushPromises()
    expect(wrapper.emitted('save')).toBeUndefined()
    expect(post).not.toHaveBeenCalled()
    expect(wrapper.props('open')).toBe(true)
  })

  it('listens only while it is open', async () => {
    const { wrapper, say } = await modal({ open: false })
    expect(document.querySelector('[data-testid="drawio-editor-frame"]')).toBeNull()
    say({ event: 'save', xml: MODEL, exit: true })
    await flushPromises()
    expect(wrapper.emitted('save')).toBeUndefined()
  })
})
