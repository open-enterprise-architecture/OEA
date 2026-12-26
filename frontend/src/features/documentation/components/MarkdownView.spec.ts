import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { diagram, diagramApi, ME_DIAGRAM_READER } from '../../../test/diagrams'
import { labelledShape, labelOf } from '../../../test/rendering'
import { testRouter } from '../../../test/router'

// spec repository/documentation-rendering "Mermaid diagrams", "Embedded OEA diagrams", "Other code blocks" and
// "Sanitized output" (design D7 of us-071-entity-documentation). Mermaid needs a browser, so the specs replace the
// renderer; the stories draw real diagrams.
const rendering = vi.hoisted(() => ({
  renderMermaid: vi.fn(async (source: string) =>
    source.includes('invalid') ? { error: 'Parse error on line 1' } : { svg: `<svg data-testid="drawn"><text>${source.trim()}</text></svg>` },
  ),
}))
vi.mock('../state/mermaid', () => rendering)

import type { ChapterReferenceTarget } from '../../../shared/state/chapterReference'
import { detailsState } from '../../../shared/state/entityDetails'
import type { MentionResolution, MentionResolver } from '../../../shared/state/entityMention'
import MarkdownView from './MarkdownView.vue'

const mounted: VueWrapper[] = []

async function view(source: string, fetchFn?: typeof fetch, chapters?: ChapterReferenceTarget[], mentions?: MentionResolver, mentionContext?: { id: string; name: string }) {
  const router = testRouter()
  await router.push('/')
  const wrapper = mount(MarkdownView, { props: { source, fetchFn, chapters, mentions, mentionContext }, global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  return wrapper
}

const DIAGRAM = diagram()
const fence = (language: string, body: string) => `\`\`\`${language}\n${body}\n\`\`\``

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
  rendering.renderMermaid.mockClear()
})

describe('MarkdownView', () => {
  it('renders Markdown around a Mermaid block, which is drawn as SVG', async () => {
    const wrapper = await view(`# Title\n\n${fence('mermaid', 'graph LR; A-->B;')}\n\nAfter the diagram.`)
    expect(wrapper.find('h1').text()).toBe('Title')
    expect(wrapper.find('[data-testid="mermaid-svg"] svg').exists()).toBe(true)
    expect(wrapper.find('[data-testid="mermaid-svg"]').text()).toContain('graph LR; A-->B;')
    expect(wrapper.text()).toContain('After the diagram.')
    expect(rendering.renderMermaid).toHaveBeenCalledWith('graph LR; A-->B;\n')
  })

  it('shows the code of an invalid Mermaid block with an error mark and renders the rest', async () => {
    const wrapper = await view(`${fence('mermaid', 'invalid')}\n\nStill here.`)
    const error = wrapper.get('[data-testid="mermaid-error"]')
    expect(error.text()).toContain('The Mermaid diagram could not be rendered: Parse error on line 1')
    expect(error.get('pre code').text()).toBe('invalid')
    expect(wrapper.text()).toContain('Still here.')
  })

  it('draws every block of a chapter and none for another language', async () => {
    const wrapper = await view(`${fence('mermaid', 'one')}\n\n${fence('java', 'class A {}')}\n\n${fence('mermaid', 'two')}`)
    expect(wrapper.findAll('[data-testid="mermaid-block"]')).toHaveLength(2)
    expect(wrapper.findAll('[data-testid="mermaid-svg"]').map((block) => block.text())).toEqual(['one', 'two'])
    expect(wrapper.find('pre code').text()).toContain('class A {}')
  })

  it.each(['java', 'sql'])('shows a %s block as code and sends no request', async (language) => {
    const fetchFn = vi.fn() as unknown as typeof fetch
    const wrapper = await view(fence(language, 'content'), fetchFn)
    expect(wrapper.find('pre code').text()).toBe('content')
    expect(wrapper.find('[data-testid="mermaid-block"], [data-testid="oea-diagram-block"]').exists()).toBe(false)
    expect(fetchFn).not.toHaveBeenCalled()
  })

  it('gives a Draw.io block the resolver of the names, so that its labels show the current names (design D4 of us-180-drawio-label-names)', async () => {
    const mentions: MentionResolver = (key) => (key === 'entity:12' ? { status: 'resolved', name: 'Salesforce CRM', entityId: 12, deltaId: null } : { status: 'pending' })
    const wrapper = await view(fence('drawio', labelledShape('CRM-System (Test)', '[[CRM-System#entity:12]]')), undefined, undefined, mentions)
    const frame = wrapper.get('[data-testid="drawio-preview"]').element as HTMLIFrameElement
    const post = vi.spyOn(frame.contentWindow!, 'postMessage')
    frame.dispatchEvent(new Event('load'))
    expect(labelOf((post.mock.calls[0]![0] as { xml: string }).xml)).toBe('Salesforce CRM (Test)')
  })

  it('mounts a block for plantuml and drawio fences', async () => {
    const fetchFn = (async () => new Response(JSON.stringify({ plantuml: false, drawioEditorUrl: null }), { status: 200, headers: { 'Content-Type': 'application/json' } })) as typeof fetch
    const wrapper = await view(`${fence('plantuml', '@startuml\nA -> B\n@enduml')}\n\n${fence('drawio', '<mxGraphModel/>')}`, fetchFn)
    expect(wrapper.find('[data-testid="plantuml-block"]').exists()).toBe(true)
    expect(wrapper.find('[data-testid="drawio-block"]').exists()).toBe(true)
    expect(wrapper.find('pre code').exists()).toBe(true)
  })

  it('renders an embedded OEA diagram read-only with its name and a link that opens it', async () => {
    const fetchFn = diagramApi({ me: ME_DIAGRAM_READER, diagrams: [DIAGRAM], shapes: [] })
    const wrapper = await view(fence('oea-diagram', DIAGRAM.id), fetchFn)
    await vi.waitFor(() => expect(wrapper.find('[data-testid="oea-diagram-name"]').exists()).toBe(true))
    expect(wrapper.get('[data-testid="oea-diagram-name"]').text()).toBe('Order to Cash')
    expect(wrapper.get('[data-testid="oea-diagram-open"]').attributes('href')).toBe(`/diagrams/${DIAGRAM.id}`)
    expect(wrapper.get('[data-testid="oea-diagram-canvas"]').classes()).toContain('h-[400px]')
  })

  it.each([
    ['a deleted or unknown diagram', 'a1000000-0000-4000-8000-0000000000ff'],
    ['text that is no ID', 'not-an-id'],
    ['an empty block', ''],
  ])('shows "Diagram not available" for %s', async (_name, source) => {
    const fetchFn = diagramApi({ me: ME_DIAGRAM_READER, diagrams: [DIAGRAM], shapes: [] })
    const wrapper = await view(fence('oea-diagram', source), fetchFn)
    await vi.waitFor(() => expect(wrapper.find('[data-testid="oea-diagram-missing"]').exists()).toBe(true))
    expect(wrapper.get('[data-testid="oea-diagram-missing"]').text()).toBe('Diagram not available')
    expect(wrapper.find('[data-testid="oea-diagram-name"]').exists()).toBe(false)
  })

  it('shows "Diagram not available" when the diagram cannot be read', async () => {
    const fetchFn = (async () => new Response('{}', { status: 500, headers: { 'Content-Type': 'application/problem+json' } })) as typeof fetch
    const wrapper = await view(fence('oea-diagram', DIAGRAM.id), fetchFn)
    await vi.waitFor(() => expect(wrapper.find('[data-testid="oea-diagram-missing"]').exists()).toBe(true))
  })

  it('draws the blocks of a changed chapter and drops those of the old one', async () => {
    const wrapper = await view(fence('mermaid', 'first'))
    expect(wrapper.find('[data-testid="mermaid-svg"]').text()).toBe('first')
    await wrapper.setProps({ source: `${fence('mermaid', 'second')}\n\n${fence('mermaid', 'third')}` })
    await flushPromises()
    expect(wrapper.findAll('[data-testid="mermaid-svg"]').map((block) => block.text())).toEqual(['second', 'third'])
    await wrapper.setProps({ source: 'plain text' })
    await flushPromises()
    expect(wrapper.find('[data-testid="mermaid-block"]').exists()).toBe(false)
  })

  it('shows the payloads of the XSS corpus without a script, handler or active link', async () => {
    const wrapper = await view('<img src=x onerror=alert(1)>\n\n[x](javascript:alert(1))\n\n```mermaid\ninvalid <script>alert(1)</script>\n```')
    expect(wrapper.find('img, script').exists()).toBe(false)
    expect(wrapper.find('a[href^="javascript"]').exists()).toBe(false)
    expect(document.body.querySelector('[onerror], [onclick]')).toBeNull()
    expect(wrapper.text()).toContain('<img src=x onerror=alert(1)>')
  })

  // spec repository/documentation-rendering "Chapter cross-references" (design D3 of us-131-chapter-cross-references)
  describe('chapter references', () => {
    const REFERENCE = '0b9f1a52-6d2e-4c1e-9a53-5b6f3c2d7e81'
    const reference = (name: string, id = REFERENCE) => `{{${name}#chapter:${id}}}`
    const target = (title: string, id = 'chapter-7'): ChapterReferenceTarget => ({ referenceId: REFERENCE, id, title, alias: null })

    it('shows the current title of the target as a link to the same page that selects the chapter', async () => {
      const wrapper = await view(`See ${reference('Old name')} for details.`, undefined, [target('Building block view')])
      const link = wrapper.get('[data-testid="chapter-reference"]')
      expect(link.text()).toBe('Building block view')
      expect(link.attributes('href')).toBe('/?chapter=chapter-7')
      expect(link.attributes('target')).toBeUndefined()
      expect(wrapper.text()).not.toContain('Old name')
      await link.trigger('click')
      expect(wrapper.emitted('navigate')).toEqual([['chapter-7']])
    })

    it('shows the new title after the target was renamed, without a change of the text', async () => {
      const wrapper = await view(reference('Building block view'), undefined, [target('Building block view')])
      await wrapper.setProps({ chapters: [target('Components')] })
      expect(wrapper.get('[data-testid="chapter-reference"]').text()).toBe('Components')
    })

    it.each([
      ['a deleted target', [] as ChapterReferenceTarget[]],
      ['a target of another document', [{ referenceId: '11111111-2222-4333-8444-555555555555', id: 'other', title: 'Other', alias: null }]],
      ['a view without chapters', undefined],
    ])('shows "[deleted chapter]" in red without a link for %s', async (_label, chapters) => {
      const wrapper = await view(reference('Building block view'), undefined, chapters)
      const deleted = wrapper.get('[data-testid="chapter-reference-deleted"]')
      expect(deleted.text()).toBe('[deleted chapter]')
      expect(deleted.classes()).toContain('text-error')
      expect(wrapper.find('a').exists()).toBe(false)
    })

    it('matches the reference ID ignoring case', async () => {
      const wrapper = await view(reference('A', REFERENCE.toUpperCase()), undefined, [target('Building block view')])
      expect(wrapper.get('[data-testid="chapter-reference"]').text()).toBe('Building block view')
    })

    it('never lets a markup in the name reach the page', async () => {
      const wrapper = await view(reference('<script>x</script>'), undefined, [target('Context')])
      expect(wrapper.get('[data-testid="chapter-reference"]').text()).toBe('Context')
      expect(wrapper.find('script').exists()).toBe(false)
      expect(wrapper.html()).not.toContain('script')
    })

    it('sets a title with markup as text', async () => {
      const wrapper = await view(reference('A'), undefined, [target('<img src=x onerror=alert(1)>')])
      expect(wrapper.find('img').exists()).toBe(false)
      expect(wrapper.get('[data-testid="chapter-reference"]').text()).toBe('<img src=x onerror=alert(1)>')
    })

    it('shows two references to different chapters and a reference in a table cell', async () => {
      const other = '11111111-2222-4333-8444-555555555555'
      const chapters = [target('One'), { referenceId: other, id: 'chapter-8', title: 'Two', alias: null }]
      const wrapper = await view(`${reference('a')} ${reference('b', other)}\n\n| h |\n|---|\n| ${reference('c')} |`, undefined, chapters)
      expect(wrapper.findAll('[data-testid="chapter-reference"]').map((link) => link.text())).toEqual(['One', 'Two', 'One'])
      expect(wrapper.find('td [data-testid="chapter-reference"]').exists()).toBe(true)
    })

    it('leaves a reference in code as text', async () => {
      const wrapper = await view(`\`${reference('A')}\``, undefined, [target('Context')])
      expect(wrapper.find('[data-testid="chapter-reference"]').exists()).toBe(false)
      expect(wrapper.find('code').text()).toBe(reference('A'))
    })
  })

  // spec repository/documentation-rendering "Entity mentions" (design D3 of us-073-entity-mentions)
  describe('entity mentions', () => {
    const DELTA = '0b9f1a52-6d2e-4c1e-9a53-5b6f3c2d7e81'
    const mention = (name: string, target = 'entity:7') => `[[${name}#${target}]]`
    const resolver = (known: Record<string, MentionResolution>): MentionResolver => (key) => known[key] ?? { status: 'pending' }
    const resolved = (name: string, entityId: number | null = 7, deltaId: string | null = null): MentionResolution => ({ status: 'resolved', name, entityId, deltaId })

    it('shows the current name of the entity as a button and not the name of the source', async () => {
      const wrapper = await view(`See ${mention('CRM-System')}.`, undefined, undefined, resolver({ 'entity:7': resolved('Salesforce CRM') }))
      expect(wrapper.get('[data-testid="entity-mention"]').text()).toBe('Salesforce CRM')
      expect(wrapper.get('[data-testid="entity-mention"]').element.tagName).toBe('BUTTON')
      expect(wrapper.text()).not.toContain('CRM-System')
    })

    it('opens the details of the entity with the button as opener on a click', async () => {
      detailsState.stack = []
      const wrapper = await view(mention('CRM-System'), undefined, undefined, resolver({ 'entity:7': resolved('Salesforce CRM') }))
      const button = wrapper.get('[data-testid="entity-mention"]')
      await button.trigger('click')
      expect(detailsState.stack).toEqual([{ entityId: 7, name: 'Salesforce CRM' }])
      expect(detailsState.opener).toBe(button.element)
      detailsState.stack = []
    })

    it('opens the details in the state of the solution, a proposed entity by its delta', async () => {
      detailsState.stack = []
      const context = { id: 'solution-1', name: 'CRM Renewal' }
      const wrapper = await view(
        `${mention('A')} ${mention('Portal', `delta:${DELTA.toUpperCase()}`)}`,
        undefined,
        undefined,
        resolver({ 'entity:7': resolved('CRM Cloud'), [`delta:${DELTA}`]: resolved('Customer Portal', null, DELTA) }),
        context,
      )
      const buttons = wrapper.findAll('[data-testid="entity-mention"]')
      expect(buttons.map((button) => button.text())).toEqual(['CRM Cloud', 'Customer Portal'])
      await buttons[0]!.trigger('click')
      expect(detailsState.stack).toEqual([{ entityId: 7, name: 'CRM Cloud', solution: context }])
      await buttons[1]!.trigger('click')
      expect(detailsState.stack).toEqual([{ deltaId: DELTA, name: 'Customer Portal', solution: context }])
      detailsState.stack = []
    })

    it('opens a proposed entity that went live by its entity', async () => {
      detailsState.stack = []
      const wrapper = await view(mention('Portal', `delta:${DELTA}`), undefined, undefined, resolver({ [`delta:${DELTA}`]: resolved('Customer Portal', 12, null) }))
      await wrapper.get('[data-testid="entity-mention"]').trigger('click')
      expect(detailsState.stack).toEqual([{ entityId: 12, name: 'Customer Portal' }])
      detailsState.stack = []
    })

    it.each([
      ['a deleted target', { 'entity:7': { status: 'deleted' } as MentionResolution }],
    ])('shows "[deleted]" in red without a button for %s', async (_label, known) => {
      const wrapper = await view(mention('CRM-System'), undefined, undefined, resolver(known))
      const deleted = wrapper.get('[data-testid="entity-mention-deleted"]')
      expect(deleted.text()).toBe('[deleted]')
      expect(deleted.classes()).toContain('text-error')
      expect(wrapper.find('button').exists()).toBe(false)
      expect(wrapper.text()).not.toContain('CRM-System')
    })

    it('shows the name of the source in muted style without an action while the name is pending', async () => {
      const wrapper = await view(`${mention('CRM-System')} ${mention('CRM-System')}`, undefined, undefined, resolver({}))
      const pending = wrapper.findAll('[data-testid="entity-mention-pending"]')
      expect(pending.map((item) => item.text())).toEqual(['CRM-System', 'CRM-System'])
      expect(pending[0]!.classes()).toContain('text-muted')
      expect(wrapper.find('button').exists()).toBe(false)
    })

    it('shows the name of the source for a view without resolution', async () => {
      const wrapper = await view(mention('CRM-System'))
      expect(wrapper.get('[data-testid="entity-mention-pending"]').text()).toBe('CRM-System')
    })

    it('never puts markup of the name into the page', async () => {
      const wrapper = await view(mention('<script>x</script>'), undefined, undefined, resolver({ 'entity:7': resolved('CRM-System') }))
      expect(wrapper.get('[data-testid="entity-mention"]').text()).toBe('CRM-System')
      expect(wrapper.html()).not.toContain('<script')
      const pending = await view(mention('<img src=x onerror=alert(1)>'), undefined, undefined, resolver({}))
      expect(pending.get('[data-testid="entity-mention-pending"]').text()).toBe('<img src=x onerror=alert(1)>')
      expect(pending.find('img').exists()).toBe(false)
    })

    it('shows two mentions, one in a table cell, and the new name after the resolution changes', async () => {
      const known: Record<string, MentionResolution> = { 'entity:7': resolved('One'), 'entity:9': resolved('Two', 9) }
      const wrapper = await view(`${mention('a')} ${mention('b', 'entity:9')}\n\n| h |\n|---|\n| ${mention('c')} |`, undefined, undefined, resolver(known))
      expect(wrapper.findAll('[data-testid="entity-mention"]').map((button) => button.text())).toEqual(['One', 'Two', 'One'])
      expect(wrapper.find('td [data-testid="entity-mention"]').exists()).toBe(true)
      await wrapper.setProps({ mentions: resolver({ 'entity:7': resolved('Renamed') }) })
      expect(wrapper.findAll('[data-testid="entity-mention"]').map((button) => button.text())).toEqual(['Renamed', 'Renamed'])
    })

    it('leaves a mention in code as text', async () => {
      const wrapper = await view(`\`${mention('A')}\``, undefined, undefined, resolver({ 'entity:7': resolved('Never') }))
      expect(wrapper.find('[data-testid="entity-mention"]').exists()).toBe(false)
      expect(wrapper.find('code').text()).toBe(mention('A'))
    })
  })
})
