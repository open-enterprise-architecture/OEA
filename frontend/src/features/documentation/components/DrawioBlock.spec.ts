import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { session } from '../../../shared/state/session'
import { reactive } from 'vue'
import type { MentionResolution, MentionResolver } from '../../../shared/state/entityMention'
import { DRAWIO_URL, labelledShape, labelOf, renderingApi, TWO_SHAPES } from '../../../test/rendering'
import DrawioBlock from './DrawioBlock.vue'

// spec repository/documentation-rendering "Draw.io preview" and "Draw.io editor" (design D5 and D6 of us-078-plantuml-drawio)
const mounted: VueWrapper[] = []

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

async function block(props: { source: string; editable?: boolean; drawioEditorUrl?: string | null; mentions?: MentionResolver }) {
  const wrapper = mount(DrawioBlock, {
    props: { source: props.source, editable: props.editable, mentions: props.mentions, fetchFn: renderingApi({ drawioEditorUrl: props.drawioEditorUrl === undefined ? DRAWIO_URL : props.drawioEditorUrl }) },
    global: { plugins: [ui] },
    attachTo: document.body,
  })
  mounted.push(wrapper)
  await flushPromises()
  return wrapper
}

function frameOf(wrapper: VueWrapper): HTMLIFrameElement {
  return wrapper.get('[data-testid="drawio-preview"]').element as HTMLIFrameElement
}

function say(data: unknown, source: Window | null) {
  window.dispatchEvent(new MessageEvent('message', { data, source }))
}

afterEach(() => {
  session.me = undefined
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
})

describe('DrawioBlock', () => {
  it('previews a diagram in a sandboxed frame without allow-same-origin', async () => {
    const wrapper = await block({ source: TWO_SHAPES })
    const frame = frameOf(wrapper)
    expect(frame.getAttribute('src')).toBe('/drawio-viewer/index.html')
    expect(frame.getAttribute('sandbox')).toBe('allow-scripts')
    expect(wrapper.find('[data-testid="drawio-error"]').exists()).toBe(false)
  })

  it('posts the XML to the frame when it has loaded and when the source changes', async () => {
    const wrapper = await block({ source: TWO_SHAPES })
    const post = vi.spyOn(frameOf(wrapper).contentWindow!, 'postMessage')
    frameOf(wrapper).dispatchEvent(new Event('load'))
    expect(post).toHaveBeenCalledWith({ xml: TWO_SHAPES }, '*')
    await wrapper.setProps({ source: '<mxGraphModel/>' })
    expect(post).toHaveBeenLastCalledWith({ xml: '<mxGraphModel/>' }, '*')
  })

  it.each([
    ['text that is no XML', 'hello'],
    ['XML that is not well formed', '<mxGraphModel>'],
    ['a root other than mxGraphModel', '<mxfile><diagram/></mxfile>'],
  ])('shows the code with an error mark for %s', async (_name, source) => {
    const wrapper = await block({ source })
    expect(wrapper.get('[data-testid="drawio-error"]').text()).toContain('not valid XML')
    expect(wrapper.get('[data-testid="drawio-error"] pre code').text()).toBe(source)
    expect(wrapper.find('[data-testid="drawio-preview"]').exists()).toBe(false)
  })

  it.each(['', '  \n'])('shows "Add Draw.io diagram" for an empty block (%j)', async (source) => {
    const wrapper = await block({ source })
    expect(wrapper.get('[data-testid="drawio-empty"]').text()).toBe('Add Draw.io diagram')
    expect(wrapper.find('[data-testid="drawio-preview"]').exists()).toBe(false)
  })

  describe('the height of the frame', () => {
    it.each([
      [39, 40],
      [40, 40],
      [2000, 2000],
      [2001, 2000],
      [300, 300],
    ])('clamps %s to %s', async (height, expected) => {
      const wrapper = await block({ source: TWO_SHAPES })
      say({ height }, frameOf(wrapper).contentWindow)
      await flushPromises()
      expect(frameOf(wrapper).style.height).toBe(`${expected}px`)
    })

    it.each([{ height: '300' }, { height: null }, { other: 1 }, 'text'])('ignores a message that is no number (%j)', async (data) => {
      const wrapper = await block({ source: TWO_SHAPES })
      const before = frameOf(wrapper).style.height
      say(data, frameOf(wrapper).contentWindow)
      await flushPromises()
      expect(frameOf(wrapper).style.height).toBe(before)
    })

    it('ignores a message of a window other than the frame', async () => {
      const wrapper = await block({ source: TWO_SHAPES })
      const before = frameOf(wrapper).style.height
      say({ height: 700 }, window)
      say({ height: 700 }, null)
      await flushPromises()
      expect(frameOf(wrapper).style.height).toBe(before)
    })
  })

  describe('"Open in Draw.io"', () => {
    it('is offered with the editor URL, entity:write and a writable document', async () => {
      me(['entity:read', 'entity:write'])
      const wrapper = await block({ source: TWO_SHAPES, editable: true })
      expect(wrapper.find('[data-testid="drawio-open"]').exists()).toBe(true)
      await wrapper.get('[data-testid="drawio-open"]').trigger('click')
      await flushPromises()
      expect(document.querySelector('[data-testid="drawio-editor-frame"]')!.getAttribute('src')).toContain(`${DRAWIO_URL}/?embed=1`)
    })

    it('is offered for an empty block as "Add Draw.io diagram"', async () => {
      me(['entity:read', 'entity:write'])
      const wrapper = await block({ source: '', editable: true })
      expect(wrapper.find('[data-testid="drawio-add"]').exists()).toBe(true)
    })

    it.each([
      ['without the editor URL', ['entity:read', 'entity:write'], true, null],
      ['without entity:write', ['entity:read'], true, DRAWIO_URL],
      ['for a read-only document', ['entity:read', 'entity:write'], false, DRAWIO_URL],
    ])('is not offered %s', async (_name, permissions, editable, url) => {
      me(permissions)
      const wrapper = await block({ source: TWO_SHAPES, editable, drawioEditorUrl: url })
      expect(wrapper.find('[data-testid="drawio-preview"]').exists()).toBe(true)
      expect(wrapper.find('[data-testid="drawio-open"]').exists()).toBe(false)
      const empty = await block({ source: '', editable, drawioEditorUrl: url })
      expect(empty.find('[data-testid="drawio-add"]').exists()).toBe(false)
    })
  })
})

// spec repository/documentation-rendering "Current names in Draw.io labels" (design D4 of us-180-drawio-label-names)
describe('DrawioBlock names in labels', () => {
  const CRM = '[[CRM-System#entity:12]]'
  const names = () => reactive(new Map<string, MentionResolution>())
  const resolver = (known: Map<string, MentionResolution>): MentionResolver => (key) => known.get(key) ?? { status: 'pending' }
  const renamed: MentionResolution = { status: 'resolved', name: 'Salesforce CRM', entityId: 12, deltaId: null }
  const posted = (spy: ReturnType<typeof vi.spyOn>) => (spy.mock.calls.at(-1)![0] as { xml: string }).xml

  async function shown(source: string, known: Map<string, MentionResolution>) {
    const wrapper = await block({ source, mentions: resolver(known) })
    const post = vi.spyOn(frameOf(wrapper).contentWindow!, 'postMessage')
    frameOf(wrapper).dispatchEvent(new Event('load'))
    return { wrapper, post }
  }

  it('posts the current name, and the stored XML does not change', async () => {
    const known = names().set('entity:12', renamed)
    const source = labelledShape('CRM-System (Test)', CRM)
    const { wrapper, post } = await shown(source, known)
    expect(labelOf(posted(post))).toBe('Salesforce CRM (Test)')
    expect(wrapper.props('source')).toBe(source)
  })

  it('posts the stored name while the name is not resolved, and again when it arrives', async () => {
    const known = names()
    const { wrapper, post } = await shown(labelledShape('CRM-System', CRM), known)
    expect(labelOf(posted(post))).toBe('CRM-System')
    known.set('entity:12', renamed)
    await flushPromises()
    expect(labelOf(posted(post))).toBe('Salesforce CRM')
    expect(wrapper.find('[data-testid="drawio-deleted"]').exists()).toBe(false)
  })

  it('posts the stored name red and struck through for a deleted entity, and names it for screen readers', async () => {
    const known = names().set('entity:12', { status: 'deleted' })
    const { wrapper, post } = await shown(labelledShape('CRM-System', CRM), known)
    expect(labelOf(posted(post))).toMatch(/^<span style="color:#[0-9a-f]{6};text-decoration:line-through">CRM-System<\/span>$/)
    const text = wrapper.get('[data-testid="drawio-deleted"]')
    expect(text.text()).toBe('Deleted entities in this diagram: CRM-System')
    expect(text.classes()).toContain('sr-only')
    // after a restore the name is shown normally and the text is gone
    known.set('entity:12', { status: 'resolved', name: 'CRM-System', entityId: 12, deltaId: null })
    await flushPromises()
    expect(labelOf(posted(post))).toBe('CRM-System')
    expect(wrapper.find('[data-testid="drawio-deleted"]').exists()).toBe(false)
  })

  it.each([
    ['with html=1', true],
    ['without html=1', false],
  ])('posts a name with markup as typed %s', async (_name, html) => {
    const known = names().set('entity:12', { status: 'resolved', name: '<b>A & B</b>', entityId: 12, deltaId: null })
    const { post } = await shown(labelledShape('CRM-System', CRM, html), known)
    expect(labelOf(posted(post))).toBe('&lt;b&gt;A &amp; B&lt;/b&gt;')
  })

  it('posts the source unchanged without a resolver and for a diagram without names', async () => {
    const wrapper = await block({ source: TWO_SHAPES })
    const post = vi.spyOn(frameOf(wrapper).contentWindow!, 'postMessage')
    frameOf(wrapper).dispatchEvent(new Event('load'))
    expect(post).toHaveBeenCalledWith({ xml: TWO_SHAPES }, '*')
    const { post: again } = await shown(TWO_SHAPES, names().set('entity:12', renamed))
    expect(again).toHaveBeenCalledWith({ xml: TWO_SHAPES }, '*')
  })
})
