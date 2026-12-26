import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, ref } from 'vue'
import { createMemoryHistory, createRouter, RouterView } from 'vue-router'
import DiagramCanvas from '../components/DiagramCanvas.vue'
import PlaceInNavigation from '../../../shared/components/PlaceInNavigation.vue'
import { clearSelection } from '../../../shared/state/selection'
import { session } from '../../../shared/state/session'
import { editingSession } from '../../../test/collaboration'
import { diagram, diagramApi, METATYPE_PROCESS, ME_DIAGRAM_MANAGER, ME_DIAGRAM_READER, ME_DIAGRAM_WRITER, shape, VIEWPOINT_INTEGRATION, viewpointConfigs, type DiagramApiOptions, saveCanvas } from '../../../test/diagrams'
import { PAGE_IN_VIEW, TAB_CONTEXT, type UnsavedHandle } from '../../../shared/workspace/tabContext'
import DiagramPage from './DiagramPage.vue'
import { placeStencil } from '../../../test/stencils'

const ID = diagram().id

const mounted: { unmount: () => void }[] = []

async function mountPage(me: unknown, id = ID, options: Partial<DiagramApiOptions> = {}, query = '', threads?: (path: string) => Response | undefined, startsInView = true) {
  const presence = editingSession()
  const base = diagramApi({ me, diagrams: [diagram({ description: 'From order to payment.' })], shapes: [shape()], ...options })
  const fetchFn = Object.assign(async (input: RequestInfo | URL, init?: RequestInit) => {
    const path = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost').pathname
    return (path.includes('/threads') ? threads?.(path) : undefined) ?? base(input, init)
  }, base) as typeof base
  // the page runs in a router view, as in the application (its guard for unsaved changes needs the route)
  const placeholder = { template: '<div />' }
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/diagrams', component: placeholder },
      { path: '/diagrams/:id', component: DiagramPage, props: (route) => ({ id: route.params.id, fetchFn, startSession: () => presence }) },
    ],
  })
  await router.push(`/diagrams/${id}${query}`)
  // a tab as in the work area: it keeps what the page registers as unsaved and says whether the page is in view
  const handles: UnsavedHandle[] = []
  const titles: string[] = []
  const inView = ref(startsInView)
  const wrapper = mount(defineComponent({ render: () => h(RouterView) }), {
    global: { plugins: [ui, router], provide: { [TAB_CONTEXT as symbol]: { register: (handle: UnsavedHandle) => (handles.push(handle), () => handles.splice(handles.indexOf(handle), 1)), setTitle: (title: string) => titles.push(title) }, [PAGE_IN_VIEW as symbol]: inView } },
    attachTo: document.body,
  })
  mounted.push(wrapper)
  await flushPromises()
  return { wrapper, router, fetchFn, presence, handles, inView, titles }
}

/** A new process with a name and a missing required value: its input stays on the page, the only change a leave can lose. */
async function holdInput(wrapper: ReturnType<typeof mount>) {
  await placeStencil(wrapper, METATYPE_PROCESS, 'Order Entry')
}

// spec diagram/diagrams "Diagrams page": the page of a diagram shows name, description and viewpoint (SCR-067)
describe('DiagramPage', () => {
  beforeEach(() => {
    session.me = undefined
    session.loaded = false
  })

  afterEach(() => {
    mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  })

  it('shows name, description, viewpoint with its notation and the canvas with the shapes', async () => {
    const { wrapper } = await mountPage(ME_DIAGRAM_WRITER)
    expect(wrapper.get('[data-testid="diagram-title"]').text()).toBe('Order to Cash')
    expect(wrapper.get('[data-testid="diagram-description-text"]').text()).toBe('From order to payment.')
    expect(wrapper.get('[data-testid="diagram-viewpoint-name"]').text()).toContain('Process Model (BPMN 2.0)')
    expect(wrapper.get('[data-testid="diagram-viewpoint-name"]').text()).toContain('bpmn2')
    expect(wrapper.find('[data-testid="diagram-canvas"]').exists()).toBe(true)
    expect(wrapper.get('[data-testid="shape-d1000000-0000-4000-8000-000000000001"]').text()).toContain('SAP ERP')
  })

  it('offers "Rename" and "Delete" only for entity:write', async () => {
    const writer = await mountPage(ME_DIAGRAM_WRITER)
    expect(writer.wrapper.find('[data-testid="diagram-rename"]').exists()).toBe(true)
    expect(writer.wrapper.find('[data-testid="diagram-delete"]').exists()).toBe(true)
    session.me = undefined
    session.loaded = false
    const reader = await mountPage(ME_DIAGRAM_READER)
    expect(reader.wrapper.find('[data-testid="diagram-rename"]').exists()).toBe(false)
    expect(reader.wrapper.find('[data-testid="diagram-delete"]').exists()).toBe(false)
  })

  it('offers "Place in navigation" only with viewpoint:manage and entity:read', async () => {
    const writer = await mountPage(ME_DIAGRAM_WRITER)
    expect(writer.wrapper.findComponent(PlaceInNavigation).exists()).toBe(false)
    session.me = undefined
    session.loaded = false
    const manager = await mountPage(ME_DIAGRAM_MANAGER)
    expect(manager.wrapper.findComponent(PlaceInNavigation).props('placement')).toEqual({ itemType: 'diagram', referenceId: ID, name: 'Order to Cash' })
  })

  // spec diagram/diagram-viewpoint-change "Viewpoint changed": the page shows the new viewpoint, the canvas its conflicts
  it('shows the new viewpoint and the conflicts after "Change viewpoint"', async () => {
    const { wrapper, fetchFn } = await mountPage(ME_DIAGRAM_WRITER, ID, { viewpoints: viewpointConfigs(), shapes: [shape(), shape({ id: 'd1000000-0000-4000-8000-000000000002', entity: { id: 14, name: 'Invoice Approval', metatypeId: 'c1000000-0000-4000-8000-000000000002', childCount: 0, parentEntityId: null, imported: false } })] })
    expect(wrapper.find('[data-testid="conflicts-panel"]').exists()).toBe(false)
    await wrapper.get('[data-testid="canvas-change-viewpoint"]').trigger('click')
    await vi.waitFor(() => expect(document.body.querySelector(`[data-testid="viewpoint-change-choice"] [value="${VIEWPOINT_INTEGRATION}"]`)).not.toBeNull())
    ;(document.body.querySelector(`[data-testid="viewpoint-change-choice"] [value="${VIEWPOINT_INTEGRATION}"]`) as HTMLElement).click()
    await flushPromises()
    ;(document.body.querySelector('[data-testid="viewpoint-change-submit"]') as HTMLElement).click()
    await flushPromises()
    await vi.waitFor(() => expect(wrapper.get('[data-testid="diagram-viewpoint-name"]').text()).toContain('Integration View'))
    expect(wrapper.get('[data-testid="conflicts-title"]').text()).toBe('Conflicts (1)')
    expect(fetchFn.state.diagrams[0]!.version).toBe(2)
  })

  it('shows an unknown or deleted diagram as not found', async () => {
    const { wrapper } = await mountPage(ME_DIAGRAM_WRITER, 'a1000000-0000-4000-8000-0000000000ff')
    expect(wrapper.find('[data-testid="diagram-not-found"]').exists()).toBe(true)
    expect(wrapper.find('[data-testid="diagram-title"]').exists()).toBe(false)
  })

  it('renames the diagram and shows the new name', async () => {
    const { wrapper } = await mountPage(ME_DIAGRAM_WRITER)
    await wrapper.get('[data-testid="diagram-rename"]').trigger('click')
    await flushPromises()
    const name = document.body.querySelector<HTMLInputElement>('[data-testid="diagram-name"]')!
    name.value = 'Order to Cash (2026)'
    name.dispatchEvent(new Event('input'))
    document.body.querySelector<HTMLButtonElement>('[data-testid="diagram-submit"]')!.click()
    await vi.waitFor(() => expect(wrapper.get('[data-testid="diagram-title"]').text()).toBe('Order to Cash (2026)'))
  })

  it('shows a reader the canvas read-only', async () => {
    const { wrapper } = await mountPage(ME_DIAGRAM_READER)
    expect(wrapper.findComponent(DiagramCanvas).props('editable')).toBe(false)
    expect(wrapper.find('[data-testid="canvas-save"]').exists()).toBe(false)
  })

  it('does not show the canvas of a principal without entity:read', async () => {
    const { wrapper } = await mountPage({ ...ME_DIAGRAM_READER, permissions: [] })
    expect(wrapper.find('[data-testid="diagram-canvas"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="no-diagram-access"]').exists()).toBe(true)
  })

  it('sends each change of the layout at once as operations, without a "Save"', async () => {
    const { wrapper, presence } = await mountPage(ME_DIAGRAM_WRITER)
    const node = wrapper.get('[data-testid="shape-d1000000-0000-4000-8000-000000000001"]').element.closest('.vue-flow__node')!
    node.dispatchEvent(new FocusEvent('focusin', { bubbles: true }))
    await wrapper.get('[data-testid="canvas-surface"]').trigger('keydown', { key: 'ArrowRight' })
    await saveCanvas(wrapper.getComponent(DiagramCanvas))
    await wrapper.get('[data-testid="canvas-surface"]').trigger('keydown', { key: 'ArrowRight' })
    await saveCanvas(wrapper.getComponent(DiagramCanvas))
    expect(presence.sent).toEqual([
      [{ kind: 'shape.set', target: 'd1000000-0000-4000-8000-000000000001', x: 105 }],
      [{ kind: 'shape.set', target: 'd1000000-0000-4000-8000-000000000001', x: 110 }],
    ])
    expect(wrapper.find('[data-testid="canvas-save"]').exists()).toBe(false)
  })

  it('reads the view again when the server asks for it and tells the session where the view stands', async () => {
    const { wrapper, presence } = await mountPage(ME_DIAGRAM_WRITER)
    const read = vi.spyOn(presence, 'viewRead')
    presence.handlers.resync?.()
    await flushPromises()
    expect(read).toHaveBeenCalledTimes(1)
    expect(wrapper.find('[data-testid="diagram-canvas"]').exists()).toBe(true)
  })

  // spec diagram/collaboration-editing "Structural changes of others without reload" (US-163, design D5)
  it('shows a shape added by another person through a background read: the page is not loaded again and the session keeps its position', async () => {
    const recorded: { path: string; init?: RequestInit }[] = []
    const { wrapper, presence, fetchFn } = await mountPage(ME_DIAGRAM_WRITER, ID, { recorded })
    const read = vi.spyOn(presence, 'viewRead')
    const views = () => recorded.filter((entry) => entry.path === `/api/v1/views/diagrams/${ID}` && (entry.init?.method ?? 'GET') === 'GET').length
    const before = views()
    const added = shape({ id: 'd1000000-0000-4000-8000-0000000000a1', entity: { id: 40, name: 'CRM Cloud', metatypeId: METATYPE_PROCESS, childCount: 0, parentEntityId: null, imported: false }, x: 300, y: 50 })
    fetchFn.state.shapes.push(added)
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] })
    try {
      presence.handlers.applied?.({ serverSeq: 3, diagramVersion: 3, author: { participantId: 'p', personId: 2, displayName: 'Michael Meier' }, op: { kind: 'shape.add', target: added.id, entityId: 40 } })
      await vi.advanceTimersByTimeAsync(250)
    } finally {
      vi.useRealTimers()
    }
    await flushPromises()
    expect(views()).toBe(before + 1)
    expect(wrapper.text()).toContain('CRM Cloud')
    expect(read).not.toHaveBeenCalled()
    expect(wrapper.find('[data-testid="diagram-canvas"]').exists()).toBe(true)
  })

  it('makes the canvas read-only while the session reconnects or the write access is gone', async () => {
    const { wrapper, presence } = await mountPage(ME_DIAGRAM_WRITER)
    expect(wrapper.findComponent(DiagramCanvas).props('editable')).toBe(true)
    ;(presence.state as { canEdit: boolean }).canEdit = false
    await flushPromises()
    expect(wrapper.findComponent(DiagramCanvas).props('editable')).toBe(false)
    expect(wrapper.find('[data-testid="canvas-no-access"]').text()).toBe('You can no longer edit this diagram.')
    ;(presence.state as { canEdit: boolean }).canEdit = true
    ;(presence.state as { status: string }).status = 'reconnecting'
    await flushPromises()
    expect(wrapper.findComponent(DiagramCanvas).props('editable')).toBe(false)
    expect(wrapper.get('[data-testid="canvas-reconnecting"]').text()).toBe('Reconnecting…')
  })

  // spec diagram/stencil-list "Stencil list for writers" (US-171, design D2 of us-171-stencil-list): the list stays, disabled, and is not removed
  it('shows the stencil list to a writer, disabled while the session reconnects or the write access is gone, and none to a reader', async () => {
    const { wrapper, presence } = await mountPage(ME_DIAGRAM_WRITER)
    const list = () => wrapper.find('[data-testid="stencil-list"]')
    expect(list().exists()).toBe(true)
    expect(list().attributes('data-disabled')).toBeUndefined()
    ;(presence.state as { canEdit: boolean }).canEdit = false
    await flushPromises()
    expect(list().exists()).toBe(true)
    expect(list().attributes('data-disabled')).toBe('true')
    ;(presence.state as { canEdit: boolean }).canEdit = true
    ;(presence.state as { status: string }).status = 'reconnecting'
    await flushPromises()
    expect(list().attributes('data-disabled')).toBe('true')
    const reader = await mountPage(ME_DIAGRAM_READER)
    expect(reader.wrapper.find('[data-testid="stencil-list"]').exists()).toBe(false)
  })

  // the inputs of an incomplete entity are the only change a leave can lose (design D11 of us-162-diagram-co-editing); the tab asks (design D6 of us-173)
  it('registers the inputs that are not saved yet with its tab, by name and without a save, and none after a change', async () => {
    const { wrapper, handles } = await mountPage(ME_DIAGRAM_WRITER)
    expect(handles).toHaveLength(1)
    expect(handles[0]!.dirty()).toBe(false)
    await holdInput(wrapper)
    expect(handles[0]!.dirty()).toBe(true)
    expect(handles[0]!.names()).toEqual(['Order Entry: Name'])
    expect(handles[0]!.save).toBeUndefined()
  })

  it('leaves the page without asking itself, also with inputs that are not saved yet', async () => {
    const { wrapper, router } = await mountPage(ME_DIAGRAM_WRITER)
    await holdInput(wrapper)
    await router.push('/diagrams')
    expect(document.body.querySelector('[data-testid="diagram-leave"]')).toBeNull()
    expect(router.currentRoute.value.path).toBe('/diagrams')
  })

  it('leaves the page without asking after a change: it is applied at once', async () => {
    const { wrapper, router, handles } = await mountPage(ME_DIAGRAM_WRITER)
    const node = wrapper.get('[data-testid="shape-d1000000-0000-4000-8000-000000000001"]').element.closest('.vue-flow__node')!
    node.dispatchEvent(new FocusEvent('focusin', { bubbles: true }))
    await wrapper.get('[data-testid="canvas-surface"]').trigger('keydown', { key: 'ArrowRight' })
    await saveCanvas(wrapper.getComponent(DiagramCanvas))
    expect(handles[0]!.dirty()).toBe(false)
    await router.push('/diagrams')
    expect(router.currentRoute.value.path).toBe('/diagrams')
  })

  it('leaves the warning of the browser to the work area: the page adds no `beforeunload` itself', async () => {
    const { wrapper } = await mountPage(ME_DIAGRAM_WRITER)
    await holdInput(wrapper)
    const event = new Event('beforeunload', { cancelable: true })
    window.dispatchEvent(event)
    expect(event.defaultPrevented).toBe(false)
  })

  // task 2.2 of us-173-work-area-tabs: 59 s out of view connected, 60 s paused
  it('names its tab after the diagram', async () => {
    const { titles } = await mountPage(ME_DIAGRAM_WRITER)
    expect(titles[titles.length - 1]).toBe('Order to Cash')
  })

  describe('in the background', () => {
    beforeEach(() => vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval'] }))
    afterEach(() => vi.useRealTimers())

    it.each([
      [59_999, false],
      [60_000, true],
    ])('pauses its session after %d ms out of view: %s', async (ms, paused) => {
      const { presence, inView } = await mountPage(ME_DIAGRAM_WRITER)
      const pause = vi.spyOn(presence, 'pause')
      inView.value = false
      await flushPromises()
      vi.advanceTimersByTime(ms)
      expect(pause).toHaveBeenCalledTimes(paused ? 1 : 0)
    })

    it('pauses a page that left the view while it was loading, once it has its session', async () => {
      const { presence } = await mountPage(ME_DIAGRAM_WRITER, ID, {}, '', undefined, false)
      const pause = vi.spyOn(presence, 'pause')
      vi.advanceTimersByTime(59_999)
      expect(pause).not.toHaveBeenCalled()
      vi.advanceTimersByTime(1)
      expect(pause).toHaveBeenCalledTimes(1)
    })

    it('resumes when shown, and does not pause when it is shown again within the 60 s', async () => {
      const { presence, inView } = await mountPage(ME_DIAGRAM_WRITER)
      const pause = vi.spyOn(presence, 'pause')
      const resume = vi.spyOn(presence, 'resume')
      inView.value = false
      await flushPromises()
      vi.advanceTimersByTime(30_000)
      inView.value = true
      await flushPromises()
      vi.advanceTimersByTime(120_000)
      expect(pause).not.toHaveBeenCalled()
      expect(resume).toHaveBeenCalledTimes(1)
    })

    it('stays in the session with a pending input, and leaves it when the last of these ends', async () => {
      const { wrapper, presence, inView } = await mountPage(ME_DIAGRAM_WRITER)
      await holdInput(wrapper)
      const pause = vi.spyOn(presence, 'pause')
      inView.value = false
      await flushPromises()
      vi.advanceTimersByTime(61_000)
      expect(pause).not.toHaveBeenCalled()
      // the input is discarded: the next check pauses
      ;(wrapper.getComponent(DiagramCanvas).vm as unknown as { $emit: (name: string, ...args: unknown[]) => void }).$emit('pending', 0, [])
      // the properties panel does not show the canvas any more
      clearSelection()
      await flushPromises()
      vi.advanceTimersByTime(1000)
      expect(pause).toHaveBeenCalledTimes(1)
    })

    it('does not pause while the properties panel shows its canvas, and does after the selection moved away', async () => {
      const { presence, inView, wrapper } = await mountPage(ME_DIAGRAM_WRITER)
      const canvas = wrapper.getComponent(DiagramCanvas).vm as unknown as { ownsPanels: () => boolean }
      const node = wrapper.get('[data-testid="shape-d1000000-0000-4000-8000-000000000001"]').element.closest('.vue-flow__node')!
      node.dispatchEvent(new FocusEvent('focusin', { bubbles: true }))
      await flushPromises()
      expect(canvas.ownsPanels()).toBe(true)
      const pause = vi.spyOn(presence, 'pause')
      inView.value = false
      await flushPromises()
      vi.advanceTimersByTime(90_000)
      expect(pause).not.toHaveBeenCalled()
      clearSelection()
      await flushPromises()
      expect(canvas.ownsPanels()).toBe(false)
      vi.advanceTimersByTime(1000)
      expect(pause).toHaveBeenCalledTimes(1)
    })

    it('stays in the session while changes are on their way or kept offline', async () => {
      const { presence, inView } = await mountPage(ME_DIAGRAM_WRITER)
      const hold = vi.spyOn(presence, 'holdsChanges').mockReturnValue(true)
      const pause = vi.spyOn(presence, 'pause')
      inView.value = false
      await flushPromises()
      vi.advanceTimersByTime(90_000)
      expect(pause).not.toHaveBeenCalled()
      hold.mockReturnValue(false)
      vi.advanceTimersByTime(1000)
      expect(pause).toHaveBeenCalledTimes(1)
    })
  })

  it('joins no session when it is gone before its first read has answered', async () => {
    let answer!: () => void
    const held = new Promise<void>((resolve) => (answer = resolve))
    const base = diagramApi({ me: ME_DIAGRAM_WRITER, diagrams: [diagram({})], shapes: [shape()] })
    const startSession = vi.fn(() => editingSession())
    const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/:all(.*)', component: { template: '<div />' } }] })
    const wrapper = mount(DiagramPage, { props: { id: ID, startSession, fetchFn: (async (input: RequestInfo | URL, init?: RequestInit) => (await held, base(input, init))) as typeof fetch }, global: { plugins: [ui, router] } })
    wrapper.unmount()
    answer()
    await flushPromises()
    await flushPromises()
    expect(startSession).not.toHaveBeenCalled()
  })

  it('deletes the diagram and returns to the list', async () => {
    const { wrapper, router, fetchFn } = await mountPage(ME_DIAGRAM_WRITER)
    await wrapper.get('[data-testid="diagram-delete"]').trigger('click')
    await flushPromises()
    document.body.querySelector<HTMLButtonElement>('[data-testid="diagram-delete-confirm"]')!.click()
    await vi.waitFor(() => expect(router.currentRoute.value.path).toBe('/diagrams'))
    expect(fetchFn.state.diagrams).toHaveLength(0)
    expect(fetchFn.state.deleted).toHaveLength(1)
  })

  // spec diagram/comment-threads "Thread links": the query `thread` of a notification opens the panel with the thread (US-165, design D7)
  describe('comment threads', () => {
    const thread = {
      id: 't1000000-0000-4000-8000-000000000002',
      anchor: { kind: 'position', x: 1, y: 2 },
      detached: false,
      status: 'open',
      resolvedBy: null,
      resolvedAt: null,
      author: { id: 1, name: 'Anna' },
      firstCommentAt: '2026-12-18T10:00:00Z',
      commentCount: 1,
      createdAt: '2026-12-18T10:00:00Z',
      updatedAt: '2026-12-18T10:00:00Z',
    }
    const json = (body: unknown) => new Response(JSON.stringify(body), { status: 200, headers: { 'Content-Type': 'application/json' } })
    const answers = (path: string) =>
      path.endsWith(`/threads/${thread.id}`)
        ? json({ ...thread, comments: [{ id: 'c1', author: { id: 1, name: 'Anna' }, text: 'Please check', mentions: [], createdAt: '2026-12-18T10:00:00Z', editedAt: null, deleted: false }] })
        : path.endsWith('/threads')
          ? json({ items: [thread] })
          : undefined

    it('opens the thread of the query in the panel', async () => {
      const { wrapper } = await mountPage(ME_DIAGRAM_READER, ID, {}, `?thread=${thread.id}`, answers)
      expect(wrapper.find('[data-testid="thread-panel"]').exists()).toBe(true)
      expect(wrapper.get('[data-testid="comment-text-c1"]').text()).toBe('Please check')
    })

    // spec diagram/collaboration-session "A diagram in the background leaves the session": the messages of the pause are missing
    it('reads the threads again after the pause of a page in the background, and not while it connects', async () => {
      let reads = 0
      const { presence } = await mountPage(ME_DIAGRAM_READER, ID, {}, '', (path) => {
        if (path.endsWith('/threads')) reads += 1
        return answers(path)
      })
      const before = reads
      const state = presence.state as { status: string }
      state.status = 'paused'
      await flushPromises()
      state.status = 'connecting'
      await flushPromises()
      expect(reads).toBe(before)
      state.status = 'live'
      await flushPromises()
      expect(reads).toBe(before + 1)
    })

    it('shows no panel without the query, and the marker opens the thread', async () => {
      const { wrapper } = await mountPage(ME_DIAGRAM_READER, ID, {}, '', answers)
      expect(wrapper.find('[data-testid="thread-panel"]').exists()).toBe(false)
      await wrapper.get(`[data-testid="thread-marker-${thread.id}"]`).trigger('click')
      await flushPromises()
      expect(wrapper.get('[data-testid="comment-text-c1"]').text()).toBe('Please check')
    })

    it('lets a reader start a comment on the canvas', async () => {
      const { wrapper } = await mountPage(ME_DIAGRAM_READER, ID, {}, '', answers)
      await wrapper.get('[data-testid="canvas-comment"]').trigger('click')
      expect(wrapper.find('[data-testid="canvas-commenting"]').exists()).toBe(true)
    })

    it('shows a thread that is gone without a panel content', async () => {
      const { wrapper } = await mountPage(ME_DIAGRAM_READER, ID, {}, '?thread=t1000000-0000-4000-8000-0000000000ff', (path) => (path.endsWith('/threads') ? json({ items: [] }) : undefined))
      expect(wrapper.find('[data-testid="thread-panel"]').exists()).toBe(true)
      expect(wrapper.find('[data-testid="thread-comments"]').exists()).toBe(false)
    })
  })
})
