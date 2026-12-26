import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { MentionItem, MentionResolver, MentionSearch } from '../../../shared/state/entityMention'
import { labelledShape, labelOf } from '../../../test/rendering'
import { resetCapabilities, capabilities } from '../state/rendering/capabilities'
import DrawioEditorModal from './DrawioEditorModal.vue'

// spec repository/documentation-rendering "Draw.io editor" (design D6 of us-078-plantuml-drawio; REQ-180 AC3): the bridge
// with a fake frame
const ORIGIN = 'https://drawio.example.org'
const MODEL = '<mxGraphModel><root><mxCell id="0"/></root></mxGraphModel>'
const mounted: VueWrapper[] = []

async function modal(props: { xml?: string; accept?: (xml: string) => boolean; open?: boolean; search?: MentionSearch; mentions?: MentionResolver } = {}) {
  const wrapper = mount(DrawioEditorModal, {
    props: { editorUrl: ORIGIN, xml: props.xml ?? MODEL, accept: props.accept, search: props.search, mentions: props.mentions, open: props.open ?? true, 'onUpdate:open': (value: boolean) => void wrapper.setProps({ open: value }) },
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
  resetCapabilities()
  vi.useRealTimers()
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

// spec repository/documentation-rendering "Entity search in Draw.io labels" (design D4 and D5 of us-077-drawio-entity-search)
describe('DrawioEditorModal entity search', () => {
  const item = (name: string, metatype = 'Application'): MentionItem => ({ entityId: 1, deltaId: null, name, metatype })
  const search = (items: MentionItem[] = [item('CRM-System')]) => vi.fn<MentionSearch>(async () => items)
  const query = (seq: number, q: string) => ({ event: 'oea-entity-search', seq, q })
  const answers = (post: { mock: { calls: unknown[][] } } | undefined) =>
    (post?.mock.calls ?? []).map((call) => JSON.parse(String(call[0])) as { action: string }).filter((message) => message.action === 'oea-entity-results')

  it('keeps the URL of us-078 and ignores a search with the setting off', async () => {
    const run = search()
    const { frame, say, post } = await modal({ search: run })
    expect(frame()!.getAttribute('src')).toContain('offline=1')
    expect(frame()!.getAttribute('src')).not.toContain('p=rnd')
    say(query(1, 'CR'))
    say({ event: 'oea-entity-search-ready', protocol: 1 })
    await flushPromises()
    expect(run).not.toHaveBeenCalled()
    expect(answers(post)).toEqual([])
  })

  it('loads the plugin without offline mode with the setting on', async () => {
    capabilities.drawioEntitySearch = true
    const { frame } = await modal()
    const url = new URL(frame()!.getAttribute('src')!)
    expect(url.searchParams.get('p')).toBe('rnd')
    expect(url.searchParams.get('oeaOrigin')).toBe(window.location.origin)
    expect(url.searchParams.has('offline')).toBe(false)
    expect(url.searchParams.get('stealth')).toBe('1')
  })

  it('runs a search of 255 characters and answers with names to the editor origin only', async () => {
    capabilities.drawioEntitySearch = true
    const items = Array.from({ length: 12 }, (_, index) => item(`Entity ${index}`, 'Capability'))
    const run = search(items)
    const { say, post } = await modal({ search: run })
    say(query(7, 'x'.repeat(255)))
    await flushPromises()
    expect(run).toHaveBeenCalledWith('x'.repeat(255), expect.any(AbortSignal))
    const sent = post!.mock.calls.filter((call) => String(call[0]).includes('oea-entity-results'))
    expect(sent).toHaveLength(1)
    expect(sent[0]![1]).toBe(ORIGIN)
    const reply = JSON.parse(String(sent[0]![0])) as { seq: number; items: { name: string; metatype: string; mention?: string }[] }
    expect(reply.seq).toBe(7)
    expect(reply.items).toHaveLength(10)
        // names, metatypes and the mention of the entity (design D2 of us-180-drawio-label-names): no bare ID, no delta
    expect(Object.keys(reply.items[0]!).sort()).toEqual(['mention', 'metatype', 'name'])
    expect(reply.items[0]).toEqual({ name: 'Entity 0', metatype: 'Capability', mention: '[[Entity 0#entity:1]]' })
  })

  it('answers an empty query and ignores 256 characters', async () => {
    capabilities.drawioEntitySearch = true
    const run = search()
    const { say, post } = await modal({ search: run })
    say(query(1, ''))
    await flushPromises()
    expect(run).toHaveBeenCalledWith('', expect.any(AbortSignal))
    say(query(2, 'x'.repeat(256)))
    await flushPromises()
    expect(run).toHaveBeenCalledTimes(1)
    expect(answers(post)).toHaveLength(1)
  })

  it.each([
    ['another origin', 'https://evil.example.org', undefined],
    ['another window', ORIGIN, window],
  ])('ignores a search from %s', async (_name, origin, source) => {
    capabilities.drawioEntitySearch = true
    const run = search()
    const { say, post } = await modal({ search: run })
    say(query(1, 'CR'), origin, source)
    await flushPromises()
    expect(run).not.toHaveBeenCalled()
    expect(answers(post)).toEqual([])
  })

  it.each([
    ['a non-numeric seq', { event: 'oea-entity-search', seq: '1', q: 'a' }],
    ['a missing query', { event: 'oea-entity-search', seq: 1 }],
    ['a query that is no string', { event: 'oea-entity-search', seq: 1, q: 5 }],
  ])('ignores a search with %s', async (_name, message) => {
    capabilities.drawioEntitySearch = true
    const run = search()
    const { say } = await modal({ search: run })
    say(message)
    await flushPromises()
    expect(run).not.toHaveBeenCalled()
  })

  it('drops a pending search when a newer one comes', async () => {
    capabilities.drawioEntitySearch = true
    const resolvers: ((items: MentionItem[]) => void)[] = []
    const signals: AbortSignal[] = []
    const run = vi.fn<MentionSearch>((_query, signal) => {
      signals.push(signal)
      return new Promise<MentionItem[]>((resolve) => resolvers.push(resolve))
    })
    const { say, post } = await modal({ search: run })
    say(query(1, 'a'))
    say(query(2, 'ab'))
    expect(signals[0]!.aborted).toBe(true)
    resolvers[0]!([item('Old')])
    resolvers[1]!([item('New')])
    await flushPromises()
    const replies = answers(post) as unknown as { seq: number; items: { name: string }[] }[]
    expect(replies).toHaveLength(1)
    expect(replies[0]!.seq).toBe(2)
    expect(replies[0]!.items[0]!.name).toBe('New')
  })

  it('answers a failed search with an empty list and the error flag', async () => {
    capabilities.drawioEntitySearch = true
    const { say, post } = await modal({ search: vi.fn<MentionSearch>(async () => Promise.reject(new Error('failed'))) })
    say(query(3, 'a'))
    await flushPromises()
    expect(answers(post)).toEqual([{ action: 'oea-entity-results', seq: 3, items: [], error: true }])
  })

  it('answers with an empty list when the page provides no search', async () => {
    capabilities.drawioEntitySearch = true
    const { say, post } = await modal()
    say(query(1, 'a'))
    await flushPromises()
    expect(answers(post)).toEqual([{ action: 'oea-entity-results', seq: 1, items: [] }])
  })

  describe('the plugin notice', () => {
    it('shows after 10 s without ready, and not at 9.9 s', async () => {
      capabilities.drawioEntitySearch = true
      vi.useFakeTimers()
      const { say } = await modal()
      say({ event: 'init' })
      await vi.advanceTimersByTimeAsync(9_999)
      expect(document.querySelector('[data-testid="drawio-plugin-missing"]')).toBeNull()
      await vi.advanceTimersByTimeAsync(1)
      expect(document.querySelector('[data-testid="drawio-plugin-missing"]')!.textContent).toContain('Entity search in labels is not available')
    })

    it('stays away when the plugin announced itself, before or after init', async () => {
      capabilities.drawioEntitySearch = true
      vi.useFakeTimers()
      const { say } = await modal()
      say({ event: 'oea-entity-search-ready', protocol: 1 })
      say({ event: 'init' })
      await vi.advanceTimersByTimeAsync(20_000)
      expect(document.querySelector('[data-testid="drawio-plugin-missing"]')).toBeNull()
    })

    it('is withdrawn when the plugin announces itself late', async () => {
      capabilities.drawioEntitySearch = true
      vi.useFakeTimers()
      const { say } = await modal()
      say({ event: 'init' })
      await vi.advanceTimersByTimeAsync(10_000)
      expect(document.querySelector('[data-testid="drawio-plugin-missing"]')).not.toBeNull()
      say({ event: 'oea-entity-search-ready', protocol: 1 })
      await flushPromises()
      expect(document.querySelector('[data-testid="drawio-plugin-missing"]')).toBeNull()
    })

    it('does not show with the setting off', async () => {
      vi.useFakeTimers()
      const { say } = await modal()
      say({ event: 'init' })
      await vi.advanceTimersByTimeAsync(20_000)
      expect(document.querySelector('[data-testid="drawio-plugin-missing"]')).toBeNull()
    })
  })
})

// spec repository/documentation-rendering "Names of Draw.io labels in the editor" (design D5 of us-180-drawio-label-names)
describe('DrawioEditorModal names in labels', () => {
  const CRM = '[[CRM-System#entity:12]]'
  const renamed: MentionResolver = (key) => (key === 'entity:12' ? { status: 'resolved', name: 'Salesforce CRM', entityId: 12, deltaId: null } : { status: 'pending' })
  const deleted: MentionResolver = (key) => (key === 'entity:12' ? { status: 'deleted' } : { status: 'pending' })
  const loaded = (post: { mock: { calls: unknown[][] } } | undefined) =>
    (post?.mock.calls ?? []).map((call) => JSON.parse(String(call[0])) as { action: string; xml: string }).filter((message) => message.action === 'load')

  it('opens with the current names', async () => {
    const { say, post } = await modal({ xml: labelledShape('CRM-System (Test)', CRM), mentions: renamed })
    say({ event: 'init' })
    expect(labelOf(loaded(post)[0]!.xml)).toBe('Salesforce CRM (Test)')
    expect(loaded(post)[0]!.xml).toContain('[[Salesforce CRM#entity:12]]')
  })

  it('opens a label without html=1 with the name as text, not escaped', async () => {
    const known: MentionResolver = () => ({ status: 'resolved', name: 'A & B', entityId: 12, deltaId: null })
    const { say, post } = await modal({ xml: labelledShape('CRM-System', CRM, false), mentions: known })
    say({ event: 'init' })
    expect(labelOf(loaded(post)[0]!.xml)).toBe('A & B')
  })

  it.each([
    ['of a deleted entity, without a mark', deleted],
    ['without a resolver', undefined],
  ])('opens the stored XML as it is: %s', async (_name, mentions) => {
    const xml = labelledShape('CRM-System', CRM)
    const { say, post } = await modal({ xml, mentions })
    say({ event: 'init' })
    expect(loaded(post)[0]!.xml).toBe(xml)
  })

  it('stores nothing when the editor is left, and the opened model is not saved on its own', async () => {
    const { wrapper, say } = await modal({ xml: labelledShape('CRM-System', CRM), mentions: renamed })
    say({ event: 'init' })
    say({ event: 'exit' })
    await flushPromises()
    expect(wrapper.emitted('save')).toBeUndefined()
  })

  it.each([
    ['the name edited by hand', 'CRM', false],
    ['a letter after the name', 'CRM-Systeme', false],
    ['a digit after the name', 'CRM-System2', false],
    ['text around the name', 'old CRM-System (Test)', true],
    ['the name as it is', 'CRM-System', true],
  ])('on saving, %s keeps its mention: %s', async (_name, label, kept) => {
    const { wrapper, say } = await modal({ mentions: renamed })
    say({ event: 'save', xml: labelledShape(label, CRM), exit: true })
    await flushPromises()
    const saved = wrapper.emitted('save')![0]![0] as string
    expect(labelOf(saved)).toBe(label)
    expect(saved.includes('oeaMentions')).toBe(kept)
  })

  it('saves the names of the label and keeps a deleted entity with its mention', async () => {
    const { wrapper, say } = await modal({ mentions: deleted })
    const xml = labelledShape('CRM-System', CRM)
    say({ event: 'save', xml, exit: true })
    await flushPromises()
    expect(wrapper.emitted('save')![0]![0]).toBe(xml)
  })

  it('removes the mentions on saving also with the entity search off', async () => {
    capabilities.drawioEntitySearch = false
    const { wrapper, say } = await modal()
    say({ event: 'save', xml: labelledShape('CRM', CRM), exit: true })
    await flushPromises()
    expect((wrapper.emitted('save')![0]![0] as string).includes('oeaMentions')).toBe(false)
  })

  describe('the limit of the chapter, checked on the XML that is stored', () => {
    const xml = labelledShape('CRM', CRM)
    const stored = xml.replace(` oeaMentions="${CRM}"`, '')

    it.each([
      ['the last length accepted', stored.length, 1],
      ['one more refused', stored.length - 1, 0],
    ])('%s', async (_name, limit, saves) => {
      expect(stored.length).toBeLessThan(xml.length)
      const { wrapper, say } = await modal({ accept: (value) => value.length <= limit })
      say({ event: 'save', xml, exit: true })
      await flushPromises()
      expect(wrapper.emitted('save') ?? []).toHaveLength(saves)
      if (saves === 0) expect(document.querySelector('[data-testid="drawio-editor-message"]')!.textContent).toContain('100,000')
    })
  })
})
