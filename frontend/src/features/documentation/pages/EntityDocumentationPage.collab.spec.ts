import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { defineComponent, h } from 'vue'
import { createMemoryHistory, createRouter, RouterView } from 'vue-router'
import { session } from '../../../shared/state/session'
import { chapterId, DOC_COLLECTION, DOC_ENTITY, documentationApi, ME_DOC_READER, type DocumentationApiOptions } from '../../../test/documentation'
import type { SocketLike } from '../collab/connection'
import EntityDocumentationPage from './EntityDocumentationPage.vue'

// spec repository/documentation-collaboration "Page with the shared text" (design D8, D9 and D11 of us-178-document-co-editing):
// the page of a document with the socket scripted by the spec. Only `documentCollaboration: false` shows "Save".
class ScriptedSocket implements SocketLike {
  static all: ScriptedSocket[] = []

  readyState = 1

  sent: Array<Record<string, unknown>> = []

  onopen: SocketLike['onopen'] = null

  onmessage: SocketLike['onmessage'] = null

  onclose: SocketLike['onclose'] = null

  onerror: SocketLike['onerror'] = null

  constructor() {
    ScriptedSocket.all.push(this)
  }

  send(data: string) {
    this.sent.push(JSON.parse(data))
  }

  close() {
    this.readyState = 3
  }

  say(message: unknown) {
    this.onmessage?.({ data: JSON.stringify(message) })
  }

  drop(code: number) {
    this.readyState = 3
    this.onclose?.({ code, reason: '' })
  }
}

const mounted: VueWrapper[] = []
const ME = { participantId: 'me', personId: 12, displayName: 'Michael', colour: 0, writer: true, chapter: null }
const BEN = { participantId: 'ben', personId: 7, displayName: 'Ben Beispiel', colour: 2, writer: true, chapter: null }
const welcome = (others: unknown[] = []) => ({ type: 'welcome', participantId: 'me', participants: [ME, ...others] })

async function mountPage(options: DocumentationApiOptions = {}) {
  const api = documentationApi(options)
  const placeholder = { template: '<div />' }
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/catalogs', component: placeholder },
      {
        path: '/entities/:id/documentation/:collectionId',
        component: EntityDocumentationPage,
        props: (route) => ({ id: route.params.id, collectionId: route.params.collectionId, fetchFn: api.fetch, createSocket: () => new ScriptedSocket() }),
      },
    ],
  })
  await router.push(`/entities/${DOC_ENTITY}/documentation/${DOC_COLLECTION}`)
  const wrapper = mount(defineComponent({ render: () => h(RouterView) }), { global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  const socket = () => ScriptedSocket.all[ScriptedSocket.all.length - 1]
  return { wrapper, api, router, socket }
}

const testId = (id: string) => document.querySelector<HTMLElement>(`[data-testid="${id}"]`)
const titles = () => [...document.querySelectorAll('[data-testid="tree-title"]')].map((element) => element.textContent)
const rowOf = (n: number) => document.querySelector<HTMLElement>(`[data-chapter="${chapterId(n)}"]`)!
const text = (id: string) => testId(id)?.textContent?.replace(/\s+/g, ' ').trim()

beforeEach(() => {
  session.me = undefined
  session.loaded = false
  ScriptedSocket.all = []
})

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
})

describe('the mode of the page', () => {
  it('shows "Save" when the instance switched the collaboration off, and opens no socket', async () => {
    await mountPage({ collaboration: false })
    expect(testId('chapter-save')).not.toBeNull()
    expect(testId('chapter-status')).toBeNull()
    expect(ScriptedSocket.all).toHaveLength(0)
  })

  it.each([[true], ['unreadable' as const]])('shows no "Save" with the capability %s, and opens the socket of the document', async (collaboration) => {
    await mountPage({ collaboration })
    expect(testId('chapter-save')).toBeNull()
    expect(ScriptedSocket.all).toHaveLength(1)
    expect(testId('chapter-status')).not.toBeNull()
  })

  it('never offers "Save" after a failed upgrade, but says that the collaboration is not available', async () => {
    const { socket } = await mountPage({ collaboration: true })
    socket()!.drop(1006)
    await flushPromises()
    expect(testId('chapter-save')).toBeNull()
    expect(text('collab-unavailable')).toBe('Live collaboration is not available.')
    expect(text('chapter-status')).toBe('Offline – not saved')
  })

  it('never offers "Save" when the document is full', async () => {
    const { socket } = await mountPage({ collaboration: true })
    socket()!.drop(1013)
    await flushPromises()
    expect(testId('chapter-save')).toBeNull()
  })
})

describe('the page in the shared text', () => {
  it('enters the open chapter after the welcome, still connecting until the shared text is there', async () => {
    const { socket } = await mountPage({ collaboration: true })
    expect(text('chapter-status')).toBe('Connecting…')
    socket()!.say(welcome())
    await flushPromises()
    expect(socket()!.sent.find((message) => message.type === 'enter')).toMatchObject({ chapter: chapterId(1), write: true })
    expect(text('chapter-status')).toBe('Connecting…')
    expect(testId('collab-unavailable')).toBeNull()
  })

  it('shows the people of the document and in the tree the chapter each of them is in', async () => {
    const { socket } = await mountPage({ collaboration: true })
    socket()!.say(welcome([{ ...BEN, chapter: chapterId(2) }]))
    await flushPromises()
    expect(testId('presence-participants')).not.toBeNull()
    const marker = testId(`chapter-people-${chapterId(2)}`)!
    expect(marker.querySelectorAll('[data-testid="chapter-person"]')).toHaveLength(1)
    expect(marker.querySelector('[data-testid="chapter-person"]')!.getAttribute('aria-label')).toBe('Ben Beispiel is in this chapter')
    socket()!.say({ type: 'placed', participantId: 'ben', chapter: chapterId(3) })
    await flushPromises()
    expect(testId(`chapter-people-${chapterId(2)}`)).toBeNull()
    expect(testId(`chapter-people-${chapterId(3)}`)).not.toBeNull()
  })

  it('shows up to 3 people in a chapter and "+N" for the rest', async () => {
    const { socket } = await mountPage({ collaboration: true })
    const others = [1, 2, 3, 4, 5].map((n) => ({ ...BEN, participantId: `p${n}`, personId: 100 + n, displayName: `Person ${n}`, chapter: chapterId(2) }))
    socket()!.say(welcome(others))
    await flushPromises()
    expect(testId(`chapter-people-${chapterId(2)}`)!.querySelectorAll('[data-testid="chapter-person"]')).toHaveLength(3)
    expect(testId(`chapter-people-${chapterId(2)}`)!.textContent).toContain('+2')
  })

  it('follows a rename of another person and a change of the structure', async () => {
    const { socket, api } = await mountPage({ collaboration: true })
    socket()!.say(welcome())
    await flushPromises()
    socket()!.say({ type: 'renamed', chapter: chapterId(1), title: 'Goals', alias: 'goals', participant: 'ben' })
    await flushPromises()
    expect((testId('chapter-title') as HTMLInputElement).value).toBe('Goals')
    expect(titles()[0]).toBe('Goals')
    api.chapters.find((chapter) => chapter.id === chapterId(2))!.title = 'Limits'
    socket()!.say({ type: 'structure', version: 2, participant: 'ben' })
    await flushPromises()
    expect(titles()[1]).toBe('Limits')
  })

  it('sends the title as a rename after a pause and nothing for an empty title', async () => {
    const { socket } = await mountPage({ collaboration: true })
    socket()!.say(welcome())
    await flushPromises()
    const field = testId('chapter-title') as HTMLInputElement
    field.value = 'Aims'
    field.dispatchEvent(new Event('input', { bubbles: true }))
    await new Promise((resolve) => setTimeout(resolve, 700))
    expect(socket()!.sent.filter((message) => message.type === 'rename')).toEqual([{ type: 'rename', chapter: chapterId(1), title: 'Aims', alias: null }])
    field.value = ''
    field.dispatchEvent(new Event('input', { bubbles: true }))
    await new Promise((resolve) => setTimeout(resolve, 700))
    expect(socket()!.sent.filter((message) => message.type === 'rename')).toHaveLength(1)
  })

  it('shows what the server rejected for a rename', async () => {
    const { socket } = await mountPage({ collaboration: true })
    socket()!.say(welcome())
    await flushPromises()
    socket()!.say({ type: 'rename-rejected', chapter: chapterId(1), field: 'alias', reason: 'taken' })
    await flushPromises()
    expect(document.body.textContent).toContain('Another chapter of the document has this alias.')
  })

  it('keeps the text and offers to copy it when the chapter was deleted by another person', async () => {
    const { socket } = await mountPage({ collaboration: true })
    socket()!.say(welcome())
    await flushPromises()
    socket()!.say({ type: 'chapter-closed', chapter: chapterId(1), reason: 'deleted', person: 'Ben Beispiel' })
    await flushPromises()
    expect(text('collab-notice')).toContain('deleted by Ben Beispiel')
    expect(testId('collab-copy')).not.toBeNull()
    expect(document.querySelector('.ProseMirror')!.textContent).toContain('The CRM serves')
    expect(document.querySelector('.ProseMirror')!.getAttribute('contenteditable')).toBe('false')
  })

  it.each([
    ['went-live', 'went live'],
    ['read-only', 'no longer write'],
  ])('names the reason %s of a closed chapter', async (reason, wording) => {
    const { socket } = await mountPage({ collaboration: true })
    socket()!.say(welcome())
    await flushPromises()
    socket()!.say({ type: 'chapter-closed', chapter: chapterId(1), reason, person: null })
    await flushPromises()
    expect(text('collab-notice')).toContain(wording)
  })

  it('says read-only when the right to write was withdrawn', async () => {
    const { socket } = await mountPage({ collaboration: true })
    socket()!.say(welcome())
    await flushPromises()
    socket()!.say({ type: 'access', writable: false })
    await flushPromises()
    expect(text('collab-notice')).toContain('no longer write')
    expect(text('chapter-status')).toBe('Read-only')
  })

  it('repeats a change of the structure once on the current version after a 412', async () => {
    const { socket, api } = await mountPage({ collaboration: true })
    socket()!.say(welcome())
    await flushPromises()
    api.state.version = 3
    rowOf(1).dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', altKey: true, bubbles: true }))
    await flushPromises()
    expect(testId('stale-dialog')).toBeNull()
    expect(titles()[0]).toBe('Constraints')
    expect(titles()[1]).toBe('Introduction and Goals')
  })
})

describe('the page of a reader', () => {
  it('enters without writing, follows the saved text and shows the pointers, not the cursors', async () => {
    const { socket } = await mountPage({ collaboration: true, me: ME_DOC_READER })
    socket()!.say(welcome([{ ...BEN, chapter: chapterId(1) }]))
    await flushPromises()
    expect(socket()!.sent.find((message) => message.type === 'enter')).toMatchObject({ chapter: chapterId(1), write: false })
    expect(testId('chapter-save')).toBeNull()
    expect(testId('chapter-status')).toBeNull()
    socket()!.say({ type: 'saved', chapter: chapterId(1), epoch: 'e', version: 4, seq: 1, participant: 'ben', content: 'New **saved** text.' })
    await flushPromises()
    expect(testId('markdown-view')!.textContent).toContain('New saved text.')
    socket()!.say({ type: 'pointer', chapter: chapterId(1), participantId: 'ben', block: 0, position: null, x: 0.5, y: 0.5 })
    await flushPromises()
    expect(testId('pointer-surface')).not.toBeNull()
  })
})

describe('leaving a chapter with a text that is not saved', () => {
  const type = async (wrapper: VueWrapper, text: string) => {
    const editor = (wrapper.findComponent({ name: 'ChapterEditor' }).vm as unknown as { editor: () => { commands: { insertContent: (text: string) => void } } }).editor()
    editor.commands.insertContent(text)
    await flushPromises()
  }

  it('asks at once without a connection, and stays on request', async () => {
    const { wrapper, socket } = await mountPage({ collaboration: true })
    socket()!.say(welcome())
    await flushPromises()
    socket()!.drop(1006)
    await type(wrapper, ' typed')
    rowOf(2).click()
    await flushPromises()
    expect(testId('leave-dialog')).not.toBeNull()
    testId('leave-stay')!.click()
    await flushPromises()
    expect(document.querySelector('.ProseMirror')!.textContent).toContain('typed')
    expect(text('chapter-status')).toBe('Offline – not saved')
  })
})
