import ui from '@nuxt/ui/vue-plugin'
import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import ThreadPanel from './ThreadPanel.vue'
import type { CommentThread, ThreadAnchor, ThreadComment, ThreadSummary } from './threadApi'
import { createThreadState } from './threadState'

// spec diagram/comment-threads "Reading and writing threads" and "Mentions" (US-165; design D3, D4, D7 of us-165-diagram-notes-and-threads)
enableAutoUnmount(afterEach)

const DIAGRAM = 'd1000000-0000-4000-8000-000000000001'
const ANNA = { id: 7, name: 'Anna' }
const KURT = { id: 8, name: 'Kurt' }

const comment = (id: string, author = ANNA, text: string | null = `Text ${id}`): ThreadComment => ({ id, author, text, mentions: [], createdAt: '2026-12-18T10:00:00Z', editedAt: null, deleted: text === null })
const summary = (id: string, over: Partial<ThreadSummary> = {}): ThreadSummary => ({
  id,
  anchor: { kind: 'position', x: 1, y: 2 },
  detached: false,
  status: 'open',
  resolvedBy: null,
  resolvedAt: null,
  author: ANNA,
  firstCommentAt: '2026-12-18T10:00:00Z',
  commentCount: 1,
  createdAt: '2026-12-18T10:00:00Z',
  updatedAt: '2026-12-18T10:00:00Z',
  ...over,
})
const thread = (id: string, comments: ThreadComment[], over: Partial<ThreadSummary> = {}): CommentThread => ({ ...summary(id, { commentCount: comments.length, ...over }), comments })

interface Call {
  method: string
  path: string
  body?: unknown
}

/** A fake backend: the answers by "METHOD path", the calls recorded. */
function backend(answers: Record<string, () => { status: number; body?: unknown }>) {
  const calls: Call[] = []
  const fetchFn = (async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    const method = (init?.method ?? 'GET').toUpperCase()
    const path = url.pathname.replace('/api/v1', '') + url.search
    calls.push({ method, path, body: init?.body ? JSON.parse(String(init.body)) : undefined })
    const answer = answers[`${method} ${path}`] ?? answers[`${method} ${url.pathname.replace('/api/v1', '')}`]
    if (!answer) return new Response(JSON.stringify({ type: 'urn:oea:problem:not-found', title: 'x', status: 404 }), { status: 404, headers: { 'Content-Type': 'application/problem+json' } })
    const { status, body } = answer()
    return new Response(status === 204 ? null : JSON.stringify(body), { status, headers: { 'Content-Type': status >= 400 ? 'application/problem+json' : 'application/json' } })
  }) as unknown as typeof fetch
  return { fetchFn, calls }
}

const problem = (status: number, type: string, extra: Record<string, unknown> = {}) => ({ status, body: { type: `urn:oea:problem:${type}`, title: type, status, ...extra } })
const id = (value: string) => `[data-testid="${value}"]`

function panel(fetchFn: typeof fetch, props: { online?: boolean; selfId?: number; newAnchor?: ThreadAnchor; summaries?: ThreadSummary[]; open?: CommentThread } = {}) {
  const state = createThreadState(DIAGRAM, fetchFn)
  for (const entry of props.summaries ?? []) state.put(entry)
  if (props.open) {
    const { comments, ...rest } = props.open
    state.put(rest)
    state.open.value = { summary: state.summaries[rest.id], comments }
  }
  const wrapper = mount(ThreadPanel, {
    props: { diagramId: DIAGRAM, state, fetchFn, online: props.online ?? true, selfId: props.selfId ?? 7, newAnchor: props.newAnchor },
    global: { plugins: [ui] },
    attachTo: document.body,
  })
  return { wrapper, state }
}

beforeEach(() => {
  document.body.innerHTML = ''
})

describe('the thread panel', () => {
  it('hides resolved threads until "Show resolved"', async () => {
    const { wrapper } = panel(backend({}).fetchFn, { summaries: [summary('t1'), summary('t2', { status: 'resolved', createdAt: '2026-12-18T11:00:00Z' })] })
    expect(wrapper.findAll('[data-testid^="thread-item-"]')).toHaveLength(1)
    await wrapper.get(id('threads-show-resolved')).setValue(true)
    expect(wrapper.findAll('[data-testid^="thread-item-"]')).toHaveLength(2)
  })

  it('shows the empty state and the marks Detached and Resolved', async () => {
    expect(panel(backend({}).fetchFn).wrapper.find(id('thread-empty')).exists()).toBe(true)
    const { wrapper } = panel(backend({}).fetchFn, { summaries: [summary('t1', { detached: true })] })
    expect(wrapper.get(id('thread-item-t1')).text()).toContain('Detached')
  })

  it('lets a reader open a thread by comment and sends the text', async () => {
    const created = thread('t9', [comment('c1', ANNA, 'Hello')])
    const api = backend({ [`POST /diagrams/${DIAGRAM}/threads`]: () => ({ status: 201, body: created }) })
    const { wrapper, state } = panel(api.fetchFn, { newAnchor: { kind: 'position', x: 10, y: 20 } })
    await wrapper.get(id('thread-new-input')).setValue('Hello')
    await wrapper.get(id('thread-new-form')).trigger('submit')
    await flushPromises()
    expect(api.calls[0].body).toEqual({ anchor: { kind: 'position', x: 10, y: 20 }, text: 'Hello', mentions: [] })
    expect(wrapper.emitted('new-done')).toHaveLength(1)
    expect(state.open.value?.summary.id).toBe('t9')
  })

  it.each([
    [4000, true],
    [4001, false],
    [1, true],
    [0, false],
  ])('sends a comment of %i characters: %s, with the counter', async (length, sent) => {
    const api = backend({ [`POST /diagrams/${DIAGRAM}/threads`]: () => ({ status: 201, body: thread('t9', [comment('c1')]) }) })
    const { wrapper } = panel(api.fetchFn, { newAnchor: { kind: 'position', x: 0, y: 0 } })
    await wrapper.get(id('thread-new-input')).setValue('a'.repeat(length))
    expect(wrapper.get(id('thread-new-counter')).text()).toBe(`${length} / 4000`)
    await wrapper.get(id('thread-new-form')).trigger('submit')
    await flushPromises()
    expect(api.calls.length).toBe(sent ? 1 : 0)
  })

  it('offers edit and delete on the own comments only', () => {
    const { wrapper } = panel(backend({}).fetchFn, { open: thread('t1', [comment('c1', ANNA), comment('c2', KURT)]), selfId: 7 })
    expect(wrapper.find(id('comment-edit-start-c1')).exists()).toBe(true)
    expect(wrapper.find(id('comment-delete-c1')).exists()).toBe(true)
    expect(wrapper.find(id('comment-edit-start-c2')).exists()).toBe(false)
    expect(wrapper.find(id('comment-delete-c2')).exists()).toBe(false)
  })

  it('shows a deleted comment as a placeholder without text', () => {
    const { wrapper } = panel(backend({}).fetchFn, { open: thread('t1', [comment('c1', ANNA, null)]) })
    expect(wrapper.find(id('comment-deleted')).exists()).toBe(true)
    expect(wrapper.find(id('comment-text-c1')).exists()).toBe(false)
  })

  it('replies, resolves and reopens', async () => {
    const open = thread('t1', [comment('c1')])
    const api = backend({
      [`POST /diagrams/${DIAGRAM}/threads/t1/comments`]: () => ({ status: 201, body: comment('c2', ANNA, 'Reply') }),
      [`GET /diagrams/${DIAGRAM}/threads/t1`]: () => ({ status: 200, body: thread('t1', [comment('c1'), comment('c2', ANNA, 'Reply')]) }),
      [`POST /diagrams/${DIAGRAM}/threads/t1/status`]: () => ({ status: 200, body: summary('t1', { status: 'resolved', updatedAt: '2026-12-18T10:05:00Z' }) }),
    })
    const { wrapper, state } = panel(api.fetchFn, { open })
    await wrapper.get(id('thread-reply-input')).setValue('Reply')
    await wrapper.get(id('thread-reply-form')).trigger('submit')
    await flushPromises()
    expect(state.open.value?.comments.map((entry) => entry.id)).toEqual(['c1', 'c2'])
    await wrapper.get(id('thread-resolve')).trigger('click')
    await flushPromises()
    expect(state.summaries.t1.status).toBe('resolved')
    expect(wrapper.find(id('thread-reopen')).exists()).toBe(true)
  })

  it('disables every action offline and says so', async () => {
    const api = backend({})
    const { wrapper } = panel(api.fetchFn, { open: thread('t1', [comment('c1')]), online: false })
    expect(wrapper.get(id('thread-offline')).text()).toBe('Comments need a connection.')
    expect((wrapper.get(id('thread-resolve')).element as HTMLButtonElement).disabled).toBe(true)
    expect((wrapper.get(id('comment-delete-c1')).element as HTMLButtonElement).disabled).toBe(true)
    expect((wrapper.get(id('thread-reply-input')).element as HTMLTextAreaElement).disabled).toBe(true)
    expect(api.calls).toHaveLength(0)
  })

  it.each([
    [403, 'forbidden', 'You may not do this.'],
    [409, 'invalid-status-transition', 'The thread has this status already.'],
    [400, 'validation-failed', 'The comment is not valid'],
    [422, 'limit-reached', 'The limit of comments or threads is reached.'],
    [422, 'anchor-not-found', 'The shape or connection is not on the diagram any more.'],
  ])('tells a refusal %i %s in words', async (status, type, text) => {
    const api = backend({ [`POST /diagrams/${DIAGRAM}/threads/t1/status`]: () => problem(status, type) })
    const { wrapper } = panel(api.fetchFn, { open: thread('t1', [comment('c1')]) })
    await wrapper.get(id('thread-resolve')).trigger('click')
    await flushPromises()
    expect(wrapper.get(id('thread-error')).text()).toContain(text)
  })

  it('names the persons of a refused mention', async () => {
    const api = backend({ [`POST /diagrams/${DIAGRAM}/threads/t1/comments`]: () => problem(422, 'mention-not-allowed', { persons: [{ id: 5, displayName: 'Erika' }, { id: 6, displayName: 'Paul' }] }) })
    const { wrapper } = panel(api.fetchFn, { open: thread('t1', [comment('c1')]) })
    await wrapper.get(id('thread-reply-input')).setValue('Hi')
    await wrapper.get(id('thread-reply-form')).trigger('submit')
    await flushPromises()
    expect(wrapper.get(id('thread-error')).text()).toContain('Erika, Paul')
  })

  it('closes the thread and reads the list again after a 404', async () => {
    const api = backend({
      [`POST /diagrams/${DIAGRAM}/threads/t1/status`]: () => problem(404, 'not-found'),
      [`GET /diagrams/${DIAGRAM}/threads?status=all`]: () => ({ status: 200, body: { items: [] } }),
    })
    const { wrapper, state } = panel(api.fetchFn, { open: thread('t1', [comment('c1')]) })
    await wrapper.get(id('thread-resolve')).trigger('click')
    await flushPromises()
    expect(state.open.value).toBeUndefined()
    expect(api.calls.some((call) => call.path.startsWith(`/diagrams/${DIAGRAM}/threads?`))).toBe(true)
  })
})

describe('the mention suggestions', () => {
  const persons = [{ id: 11, displayName: 'Erika Muster' }, { id: 12, displayName: 'Erik Beispiel' }]

  beforeEach(() => vi.useFakeTimers())
  afterEach(() => vi.useRealTimers())

  async function typeMention(text: string) {
    const api = backend({
      [`GET /diagrams/${DIAGRAM}/mentionable-persons?q=Eri`]: () => ({ status: 200, body: { items: persons } }),
      [`POST /diagrams/${DIAGRAM}/threads`]: () => ({ status: 201, body: thread('t9', [comment('c1')]) }),
    })
    const { wrapper } = panel(api.fetchFn, { newAnchor: { kind: 'position', x: 0, y: 0 } })
    const input = wrapper.get(id('thread-new-input'))
    const element = input.element as HTMLTextAreaElement
    element.value = text
    element.setSelectionRange(text.length, text.length)
    await input.trigger('input')
    return { api, wrapper, input }
  }

  it('asks after a debounce and not on every key', async () => {
    const { api, wrapper } = await typeMention('Hello @Eri')
    expect(api.calls).toHaveLength(0)
    await vi.advanceTimersByTimeAsync(249)
    expect(api.calls).toHaveLength(0)
    await vi.advanceTimersByTimeAsync(1)
    await flushPromises()
    expect(api.calls).toHaveLength(1)
    expect(wrapper.findAll('[role="option"]')).toHaveLength(2)
  })

  it('does not ask for an @ inside a word', async () => {
    const { api } = await typeMention('mail@Eri')
    await vi.advanceTimersByTimeAsync(300)
    expect(api.calls).toHaveLength(0)
  })

  it('chooses with the arrow keys and Enter and sends the ID of the person', async () => {
    const { api, wrapper, input } = await typeMention('Hello @Eri')
    await vi.advanceTimersByTimeAsync(250)
    await flushPromises()
    await input.trigger('keydown', { key: 'ArrowDown' })
    expect(wrapper.findAll('[role="option"]')[1].attributes('aria-selected')).toBe('true')
    await input.trigger('keydown', { key: 'Enter' })
    expect((input.element as HTMLTextAreaElement).value).toBe('Hello @Erik Beispiel ')
    await wrapper.get(id('thread-new-form')).trigger('submit')
    await flushPromises()
    const post = api.calls.find((call) => call.method === 'POST')
    expect(post?.body).toMatchObject({ mentions: [12] })
  })

  it('closes the list with Escape without choosing', async () => {
    const { wrapper, input } = await typeMention('Hello @Eri')
    await vi.advanceTimersByTimeAsync(250)
    await flushPromises()
    await input.trigger('keydown', { key: 'Escape' })
    expect(wrapper.find('[role="listbox"]').exists()).toBe(false)
    expect((input.element as HTMLTextAreaElement).value).toBe('Hello @Eri')
  })
})
