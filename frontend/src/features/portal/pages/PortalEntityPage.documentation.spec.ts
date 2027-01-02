import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

// Mermaid needs a browser: the spec replaces the renderer (as the one of MarkdownView), the stories draw real diagrams
vi.mock('../../documentation/state/mermaid', () => ({
  renderMermaid: vi.fn(async (source: string) => ({ svg: `<svg data-testid="drawn"><text>${source.trim()}</text></svg>` })),
}))

import { chapterId, crmChapters, DIAGRAM_ID, type FakeChapter } from '../../../test/documentation'
import { diagramView, shape } from '../../../test/diagrams'
import { flowDetails, SAP, SAP_TO_DWH } from '../../../test/entityDetails'
import { PORTAL_DOCUMENT, PORTAL_DOCUMENT_SECOND, portalDocumentationApi, portalEntityApi } from '../../../test/portal'
import { testRouter } from '../../../test/router'
import { resetCapabilities } from '../../documentation/state/rendering/capabilities'
import { detailsState } from '../../../shared/state/entityDetails'
import { session } from '../../../shared/state/session'
import PortalEntityPage from './PortalEntityPage.vue'

// spec portal/portal-entity-documentation "Tab Documentation on SCR-051", "Documentation in the portal", "Mentions and rendering
// in the portal" and "Embedded OEA diagrams in the portal"
const mounted: VueWrapper[] = []

async function mountPage(fetchFn: typeof fetch, query = '?tab=documentation', id: string | number = SAP) {
  const router = testRouter()
  await router.push(`/portal/entities/${id}${query}`)
  const wrapper = mount(PortalEntityPage, { props: { id: String(id), fetchFn }, global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  return { wrapper, router }
}

async function selectTab(label: string) {
  const trigger = [...document.querySelectorAll<HTMLElement>('[role="tab"]')].find((element) => element.textContent?.trim() === label)
  expect(trigger, label).toBeDefined()
  trigger!.dispatchEvent(new MouseEvent('mousedown', { bubbles: true, button: 0 }))
  trigger!.click()
  trigger!.focus()
  await flushPromises()
}

const fence = (language: string, body: string) => `\`\`\`${language}\n${body}\n\`\`\``
const withContent = (content: string): FakeChapter[] => crmChapters().map((entry, index) => (index === 0 ? { ...entry, content } : entry))
const MODEL = '<mxGraphModel><root><mxCell id="0"/><mxCell id="1" parent="0"/></root></mxGraphModel>'
const VIEW = diagramView([shape()], { id: DIAGRAM_ID, name: 'Context View' })

beforeEach(() => {
  session.me = undefined
  session.loaded = false
  detailsState.stack = []
  resetCapabilities()
})
afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
})

describe('PortalEntityPage, tab "Documentation"', () => {
  it('has no tab without documents and none for a connection', async () => {
    const none = await mountPage(portalDocumentationApi({ noDocuments: true }), '')
    expect([...document.querySelectorAll('[role="tab"]')].map((element) => element.textContent?.trim())).toEqual(['Overview', 'Connections', 'History', 'Lineage'])
    expect(none.wrapper.find('[data-testid="portal-entity-documentation"]').exists()).toBe(false)
    none.wrapper.unmount()
    // a requested tab that does not exist shows the overview
    const requested = await mountPage(portalDocumentationApi({ noDocuments: true }), '?tab=documentation')
    expect(requested.wrapper.find('[data-testid="portal-entity-overview"]').exists()).toBe(true)
    requested.wrapper.unmount()
    // a connection is never documented: the list is not even read
    const recorded: string[] = []
    const api = portalEntityApi({ details: { [SAP_TO_DWH]: flowDetails() }, recorded })
    const flow = await mountPage(api, '', SAP_TO_DWH)
    expect(flow.wrapper.find('[role="tab"]').exists()).toBe(true)
    expect([...document.querySelectorAll('[role="tab"]')].map((element) => element.textContent?.trim())).toEqual(['Overview', 'Connections', 'History'])
    expect(recorded.some((path) => path.includes('/documentation'))).toBe(false)
  })

  it('shows the tab with the chapter tree and the first chapter, read-only', async () => {
    const recorded: string[] = []
    const { wrapper } = await mountPage(portalDocumentationApi({ recorded }), '')
    expect([...document.querySelectorAll('[role="tab"]')].map((element) => element.textContent?.trim())).toEqual(['Overview', 'Connections', 'Documentation', 'History', 'Lineage'])
    await selectTab('Documentation')
    expect(wrapper.get('[data-testid="portal-document-name"]').text()).toBe('Arc42 Architecture')
    expect(wrapper.findAll('[data-testid="tree-title"]').map((item) => item.text())).toEqual(['Introduction and Goals', 'Constraints', 'Context and Scope', 'Building Block View', 'Whitebox Overall System'])
    expect(wrapper.get('[data-testid="portal-chapter-heading"]').text()).toBe('Introduction and Goals')
    expect(wrapper.get('[data-testid="markdown-view"]').text()).toContain('The CRM serves all sales teams.')
    // nothing edits, moves or deletes
    const buttons = wrapper.findAll('button').map((button) => button.text())
    for (const forbidden of ['New chapter', 'New subchapter', 'Rename', 'Delete', 'Save', 'Versions', 'Start documentation']) expect(buttons).not.toContain(forbidden)
    expect(wrapper.find('[draggable="true"]').exists()).toBe(false)
    expect(recorded.filter((path) => path.includes('/documentation'))).toEqual([
      `/api/v1/portal/entities/${SAP}/documentation?locale=en`,
      `/api/v1/portal/entities/${SAP}/documentation/${PORTAL_DOCUMENT}?locale=en`,
      `/api/v1/portal/entities/${SAP}/documentation/${PORTAL_DOCUMENT}/chapters/${chapterId(1)}?locale=en`,
    ])
  })

  it('keeps tab, document and chapter in the URL and restores them from there', async () => {
    const api = portalDocumentationApi({ secondDocument: true })
    const { wrapper, router } = await mountPage(api, '')
    await selectTab('Documentation')
    expect(router.currentRoute.value.query.tab).toBe('documentation')
    // select a chapter in the tree
    await wrapper.get(`[data-testid="chapter-${chapterId(2)}"] [data-chapter]`).trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.query.chapter).toBe(chapterId(2))
    expect(wrapper.get('[data-testid="portal-chapter-heading"]').text()).toBe('Constraints')
    // another document drops the chapter of the first
    const second = wrapper.findAll('[data-testid="portal-document"]').find((button) => button.text() === 'Runbook')
    await second!.trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.query).toMatchObject({ tab: 'documentation', document: PORTAL_DOCUMENT_SECOND })
    expect(router.currentRoute.value.query.chapter).toBeUndefined()
    expect(wrapper.get('[data-testid="portal-chapter-heading"]').text()).toBe('Overview')
    // leaving the tab leaves document and chapter out of the URL
    await selectTab('Overview')
    expect(router.currentRoute.value.query).toEqual({})

    // from the URL: document and chapter; an unknown chapter and an unknown document fall back to the first
    const restored = await mountPage(api, `?tab=documentation&document=${PORTAL_DOCUMENT}&chapter=${chapterId(3)}`)
    expect(restored.wrapper.get('[data-testid="portal-chapter-heading"]').text()).toBe('Context and Scope')
    const unknownChapter = await mountPage(api, `?tab=documentation&chapter=${chapterId(99)}`)
    expect(unknownChapter.wrapper.get('[data-testid="portal-chapter-heading"]').text()).toBe('Introduction and Goals')
    const unknownDocument = await mountPage(api, '?tab=documentation&document=e9999999-0000-4000-8000-000000000000')
    expect(unknownDocument.wrapper.find('[data-testid="portal-document-name"], [data-testid="portal-documents"]').exists()).toBe(true)
    expect(unknownDocument.wrapper.get('[data-testid="portal-chapter-heading"]').text()).toBe('Introduction and Goals')
  })

  it('selects the chapter of a chapter reference', async () => {
    const api = portalDocumentationApi({ chapters: withContent(`See {{Context#chapter:${chapterId(3)}}}.`) })
    const { wrapper, router } = await mountPage(api)
    const link = wrapper.get('[data-testid="chapter-reference"]')
    expect(link.text()).toBe('Context and Scope')
    await link.trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.query).toMatchObject({ tab: 'documentation', chapter: chapterId(3) })
    expect(wrapper.get('[data-testid="portal-chapter-heading"]').text()).toBe('Context and Scope')
  })

  it.each([
    [404, 'portal-documentation-not-found'],
    [500, 'portal-documentation-failure'],
  ])('shows a notice when the document answers %i', async (status, testid) => {
    const failing: typeof fetch = async (input, init) => {
      const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
      if (/\/documentation\/[^/]+$/.test(url.pathname)) return new Response(JSON.stringify({ title: 'x', status }), { status, headers: { 'Content-Type': 'application/problem+json' } })
      return portalDocumentationApi()(input, init)
    }
    const { wrapper } = await mountPage(failing)
    expect(wrapper.find(`[data-testid="${testid}"]`).exists()).toBe(true)
    expect(wrapper.find('[data-testid="portal-documentation-chapter"]').exists()).toBe(false)
  })

  it('renders every kind of block through the portal operations and sends no request outside /portal and /rendering', async () => {
    const recorded: string[] = []
    const content = [
      'Intro with [[PostgreSQL#entity:7]] and [[Old#entity:9]] and {{Context#chapter:' + chapterId(3) + '}}.',
      fence('mermaid', 'graph LR; A-->B;'),
      fence('plantuml', '@startuml\nA -> B\n@enduml'),
      fence('drawio', MODEL),
      fence('oea-diagram', DIAGRAM_ID),
    ].join('\n\n')
    const api = portalDocumentationApi({ chapters: withContent(content), plantuml: true, names: { 7: 'PostgreSQL' }, diagrams: { [DIAGRAM_ID]: VIEW }, recorded })
    const { wrapper } = await mountPage(api)
    await vi.waitFor(() => expect(wrapper.find('[data-testid="oea-diagram-name"]').exists()).toBe(true))
    await vi.waitFor(() => expect(wrapper.find('[data-testid="plantuml-svg"] svg').exists()).toBe(true))
    expect(wrapper.find('[data-testid="mermaid-svg"] svg').exists()).toBe(true)
    expect(wrapper.find('[data-testid="drawio-block"]').exists()).toBe(true)
    expect(wrapper.get('[data-testid="oea-diagram-name"]').text()).toBe('Context View')
    expect(wrapper.get('[data-testid="chapter-reference"]').text()).toBe('Context and Scope')
    // the mention of a living entity is a link, that of a deleted one "[deleted]" without an action
    expect(wrapper.get('[data-testid="entity-mention"]').text()).toBe('PostgreSQL')
    expect(wrapper.get('[data-testid="entity-mention-deleted"]').text()).toBe('[deleted]')
    // the Draw.io preview offers no editor, the OEA diagram links to its page in the portal
    expect(wrapper.text()).not.toContain('Open in Draw.io')
    expect(wrapper.find('[data-testid="drawio-edit"], [data-testid="drawio-add"]').exists()).toBe(false)
    expect(wrapper.get('[data-testid="oea-diagram-open"]').attributes('href')).toBe(`/portal/diagrams/${DIAGRAM_ID}`)
    // the session and the translated labels are no repository data and no operation of the work area
    const outside = recorded.filter((path) => !/^\/api\/v1\/(portal|rendering)\//.test(path) && path !== '/api/v1/me' && !path.startsWith('/api/v1/i18n/'))
    expect(outside).toEqual([])
    expect(recorded).toContain('/api/v1/rendering/plantuml')
    expect(recorded).toContain('/api/v1/portal/entity-names')
    expect(recorded).toContain(`/api/v1/portal/diagrams/${DIAGRAM_ID}`)
  })

  it('links a mention to the portal view of its entity and opens no details', async () => {
    const api = portalDocumentationApi({ chapters: withContent('Uses [[PostgreSQL#entity:7]].'), names: { 7: 'PostgreSQL' } })
    const { wrapper, router } = await mountPage(api)
    const link = wrapper.get('a[data-testid="entity-mention"]')
    expect(link.attributes('href')).toBe('/portal/entities/7')
    await link.trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/portal/entities/7')
    expect(detailsState.stack).toEqual([])
  })

  it('shows "Diagram not available" for an OEA diagram that is unknown or deleted', async () => {
    const api = portalDocumentationApi({ chapters: withContent(fence('oea-diagram', DIAGRAM_ID)), diagrams: {} })
    const { wrapper } = await mountPage(api)
    await vi.waitFor(() => expect(wrapper.find('[data-testid="oea-diagram-missing"]').exists()).toBe(true))
    expect(wrapper.get('[data-testid="oea-diagram-missing"]').text()).toBe('Diagram not available')
    expect(wrapper.find('[data-testid="oea-diagram-open"]').exists()).toBe(false)
  })

  it('shows the source of a PlantUML block when no server is configured', async () => {
    const api = portalDocumentationApi({ chapters: withContent(fence('plantuml', '@startuml\nA -> B\n@enduml')), plantuml: false })
    const { wrapper } = await mountPage(api)
    await vi.waitFor(() => expect(wrapper.find('[data-testid="plantuml-block"]').text()).toContain('A -> B'))
    expect(wrapper.find('[data-testid="plantuml-svg"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="plantuml-fallback"]').exists()).toBe(true)
  })
})
