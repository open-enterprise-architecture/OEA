import ui from '@nuxt/ui/vue-plugin'
import type { Editor } from '@tiptap/core'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'
import { createMemoryHistory, createRouter, RouterView } from 'vue-router'
import * as Y from 'yjs'
import { session } from '../../../shared/state/session'
import { chapterId, DOC_COLLECTION, DOC_ENTITY, documentationApi, type DocumentationApiOptions } from '../../../test/documentation'
import { FRAGMENT } from '../collab/codec'
import { BEN_WRITING, documentWorld, ME_WRITING, SimSocket } from '../../../test/sharedDocument'
import { DELTA_ID, ME_SOLUTION_DOC_READER, ME_SOLUTION_DOC_WRITER, SOLUTION_DOCUMENT, SOLUTION_ID, solutionDocumentationApi, type SolutionDocumentationApiOptions } from '../../../test/solutionDocumentation'
import EntityDocumentationPage from './EntityDocumentationPage.vue'

// The page with real sessions on the simulated server (design D3, D5 and D9 of us-178-document-co-editing). The page opens
// the editor before the connection answers, so the document of the editor is replaced when the session joins: what is typed
// after that has to reach the server, and nothing may be lost when the page changes around the text.

const CHAPTER = chapterId(1)
const ME = ME_WRITING
const BEN = { ...BEN_WRITING, chapter: CHAPTER }

const mounted: VueWrapper[] = []
let sockets: SimSocket[] = []

const REPOSITORY = `/entities/${DOC_ENTITY}/documentation/${DOC_COLLECTION}`

async function openPage(options: DocumentationApiOptions = {}) {
  const api = documentationApi({ collaboration: true, ...options })
  return openAt(REPOSITORY, api, api.fetch)
}

async function openSolutionPage(target: string, options: SolutionDocumentationApiOptions = {}) {
  const api = solutionDocumentationApi({ collaboration: true, ...options })
  return openAt(target, api.solution, api.fetch)
}

async function openAt(target: string, api: ReturnType<typeof documentationApi>, fetchFn: typeof fetch) {
  const world = documentWorld(api.chapters)
  const placeholder = { template: '<div />' }
  const createSocket = (url: string) => {
    const socket = new SimSocket(world, url)
    sockets.push(socket)
    return socket
  }
  const page = (path: string) => ({ path, component: EntityDocumentationPage, props: (route: { params: Record<string, unknown> }) => ({ ...route.params, fetchFn, createSocket }) })
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/catalogs', component: placeholder },
      page('/entities/:id/documentation/:collectionId'),
      page('/solutions/:solutionId/entities/:id/documentation/:collectionId'),
      page('/solutions/:solutionId/deltas/:deltaId/documentation/:collectionId'),
      page('/solutions/:solutionId/documents/:documentId'),
    ],
  })
  await router.push(target)
  const wrapper = mount(defineComponent({ render: () => h(RouterView) }), { global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  /** Lets the page and the server run for `ms`. */
  const run = async (ms: number) => {
    for (let at = 0; at < ms; at += 50) {
      vi.advanceTimersByTime(50)
      world.time.advance(50)
      await flushPromises()
    }
  }
  const socket = () => sockets[sockets.length - 1]!
  const join = async (others: unknown[] = []) => {
    socket().say({ type: 'welcome', participantId: 'me', participants: [ME, ...others] })
    await run(300)
  }
  const editor = () => (wrapper.findComponent({ name: 'ChapterEditor' }).vm as unknown as { editor: () => Editor }).editor()
  const saved = () => world.server.chapterOf(CHAPTER).content
  return { wrapper, api, world, run, socket, join, editor, saved, router }
}

const testId = (id: string) => document.querySelector<HTMLElement>(`[data-testid="${id}"]`)
const status = () => testId('chapter-status')?.textContent?.trim()
const rowOf = (n: number) => document.querySelector<HTMLElement>(`[data-chapter="${chapterId(n)}"]`)!

beforeEach(() => {
  vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval', 'Date'] })
  session.me = undefined
  session.loaded = false
  sockets = []
})

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
  vi.useRealTimers()
})

describe('the page and the shared text', () => {
  it('saves what is typed after the editor was opened first and the session joined later', async () => {
    const page = await openPage()
    await page.join()
    page.editor().commands.insertContent('typed ')
    await page.run(3000)
    expect(page.saved()).toContain('typed')
    expect(document.querySelector('.ProseMirror')!.textContent).toContain('typed')
    expect(status()).toBe('Saved')
  })

  it('merges what is typed before the connection answered', async () => {
    const page = await openPage()
    page.editor().commands.insertContent('early ')
    await page.run(300)
    await page.join()
    await page.run(3000)
    expect(page.saved()).toContain('early')
  })

  it('keeps the focus and the place of the cursor when the connection answers', async () => {
    const page = await openPage()
    page.editor().commands.setTextSelection(5)
    page.editor().view.focus()
    await page.run(100)
    expect(status()).toBe('Connecting…')
    await page.join()
    expect(status()).toBe('Live')
    expect(document.activeElement).toBe(document.querySelector('.ProseMirror'))
    expect(page.editor().state.selection.from).toBe(5)
  })

  it('draws no cursor of the own person', async () => {
    const page = await openPage()
    await page.join([BEN])
    page.editor().commands.focus('end')
    await page.run(500)
    expect(document.querySelectorAll('[data-testid="remote-caret"]')).toHaveLength(0)
  })

  it('keeps the text for copying when the document becomes read-only and the page reads it again', async () => {
    const page = await openPage()
    await page.join()
    page.editor().commands.insertContent('precious ')
    page.api.state.readOnlyReason = 'solution-completed'
    page.socket().say({ type: 'chapter-closed', chapter: CHAPTER, reason: 'went-live', person: null })
    page.socket().say({ type: 'structure', version: 2, participant: null })
    await page.run(500)
    expect(testId('collab-notice')?.textContent).toContain('went live')
    expect(testId('collab-copy')).not.toBeNull()
    expect(document.querySelector('.ProseMirror')!.textContent).toContain('precious')
  })

  it('sends a title that was just typed when the person opens another chapter', async () => {
    const page = await openPage()
    await page.join()
    const field = testId('chapter-title') as HTMLInputElement
    field.value = 'Aims'
    field.dispatchEvent(new Event('input', { bubbles: true }))
    await page.run(100)
    rowOf(2).click()
    await page.run(500)
    expect(page.socket().sent.filter((message) => message.type === 'rename')).toMatchObject([{ chapter: CHAPTER, title: 'Aims' }])
  })

  it('sends a title that was typed offline after the connection returned', async () => {
    const page = await openPage()
    await page.join()
    page.socket().drop(1006)
    const field = testId('chapter-title') as HTMLInputElement
    field.value = 'Aims'
    field.dispatchEvent(new Event('input', { bubbles: true }))
    await page.run(1500)
    await page.join()
    await page.run(1000)
    expect(page.socket().sent.filter((message) => message.type === 'rename')).toMatchObject([{ chapter: CHAPTER, title: 'Aims' }])
  })

  it('connects again after it was too slow', async () => {
    const page = await openPage()
    await page.join()
    page.socket().drop(1008, 'slow-consumer')
    await page.run(1500)
    expect(sockets).toHaveLength(2)
  })

  it('waits for the server before another chapter opens, and asks after 5 s', async () => {
    const page = await openPage()
    await page.join()
    page.editor().commands.insertContent('typed ')
    await page.run(200)
    page.world.server.handle = () => undefined
    rowOf(2).click()
    await page.run(4950)
    expect(testId('leave-dialog')).toBeNull()
    await page.run(200)
    expect(testId('leave-dialog')).not.toBeNull()
  })

  it('opens another chapter without a question once the text is saved', async () => {
    const page = await openPage()
    await page.join()
    page.editor().commands.insertContent('typed ')
    rowOf(2).click()
    await page.run(1500)
    expect(testId('leave-dialog')).toBeNull()
    expect(page.saved()).toContain('typed')
    expect((testId('chapter-title') as HTMLInputElement).value).toBe('Constraints')
  })

  it('takes no longer text above the limit, but a shorter one, and saves again below it', async () => {
    const page = await openPage()
    await page.join()
    page.editor().commands.insertContent('x'.repeat(100_000))
    await page.run(3000)
    expect(status()).toBe('Chapter too long – not saved')
    const size = page.editor().state.doc.content.size
    page.editor().commands.insertContentAt(1, 'y')
    expect(page.editor().state.doc.content.size).toBe(size)
    page.editor().commands.deleteRange({ from: 1, to: 1001 })
    expect(page.editor().state.doc.content.size).toBe(size - 1000)
    await page.run(3000)
    expect(status()).toBe('Saved')
    page.editor().commands.insertContentAt(1, 'y')
    expect(page.editor().state.doc.content.size).toBe(size - 999)
  })

  it('takes the title of another person into a field that was not changed, and never writes the old one back', async () => {
    const page = await openPage()
    await page.join([BEN])
    const field = testId('chapter-title') as HTMLInputElement
    field.focus()
    page.socket().say({ type: 'renamed', chapter: CHAPTER, title: 'Goals', alias: 'goals', participant: 'ben' })
    await page.run(100)
    expect(field.value).toBe('Goals')
    rowOf(2).click()
    await page.run(1500)
    expect(page.socket().sent.filter((message) => message.type === 'rename')).toEqual([])
  })

  it('keeps the title the person is typing when another person renames the chapter, and sends it', async () => {
    const page = await openPage()
    await page.join([BEN])
    const field = testId('chapter-title') as HTMLInputElement
    field.value = 'Aims'
    field.dispatchEvent(new Event('input', { bubbles: true }))
    await page.run(100)
    page.socket().say({ type: 'renamed', chapter: CHAPTER, title: 'Goals', alias: 'goals', participant: 'ben' })
    await page.run(1500)
    expect(field.value).toBe('Aims')
    // the alias was not touched: the one of the other person is sent with it
    expect(page.socket().sent.filter((message) => message.type === 'rename')).toEqual([{ type: 'rename', chapter: CHAPTER, title: 'Aims', alias: 'goals' }])
  })

  it('sends the mouse pointer with the position of its block in the shared text', async () => {
    const page = await openPage()
    await page.join([BEN])
    await page.run(200)
    document.querySelector('.ProseMirror')!.firstElementChild!.dispatchEvent(new MouseEvent('mousemove', { bubbles: true, clientX: 1, clientY: 1 }))
    const pointer = page.socket().sent.find((message) => message.type === 'pointer')
    expect(pointer).toMatchObject({ chapter: CHAPTER, block: 0, position: expect.any(String) })
  })

  it('stops without removing anything when the shared text holds an element this editor does not know', async () => {
    const page = await openPage()
    await page.join([BEN])
    const ben = page.world.client('ben', CHAPTER, page.saved())
    ben.connect()
    await page.run(500)
    const unknown = new Y.XmlElement('futureBlock')
    unknown.insert(0, [new Y.XmlText('from a newer version')])
    ben.session.doc.getXmlFragment(FRAGMENT).insert(0, [unknown])
    await page.run(1000)
    expect(testId('collab-notice')).not.toBeNull()
    expect(document.querySelector('.ProseMirror')!.getAttribute('contenteditable')).toBe('false')
    page.editor().commands.insertContent('typed ')
    await page.run(3000)
    const text = ben.session.doc.getXmlFragment(FRAGMENT).toString()
    expect(text).toContain('from a newer version')
    expect(text).toContain('sales teams')
    expect(text).not.toContain('typed')
  })
})

describe('the documents of a solution in the shared text', () => {
  const pages: Array<[string, string, SolutionDocumentationApiOptions]> = [
    ['an entity', `/solutions/${SOLUTION_ID}/entities/${DOC_ENTITY}/documentation/${DOC_COLLECTION}`, {}],
    ['a proposed entity', `/solutions/${SOLUTION_ID}/deltas/${DELTA_ID}/documentation/${DOC_COLLECTION}`, { proposed: true }],
    ['the document by its ID', `/solutions/${SOLUTION_ID}/documents/${SOLUTION_DOCUMENT}`, {}],
  ]

  it.each(pages)('opens the socket of the solution document and saves the text for %s', async (_name, target, options) => {
    const page = await openSolutionPage(target, { me: ME_SOLUTION_DOC_WRITER, ...options })
    expect(sockets).toHaveLength(1)
    expect(new URL(page.socket().url).pathname).toContain(`/solutions/${SOLUTION_ID}/documents/${SOLUTION_DOCUMENT}`)
    await page.join()
    expect(testId('chapter-save')).toBeNull()
    page.editor().commands.insertContent('typed ')
    await page.run(3000)
    expect(page.saved()).toContain('typed')
    expect(status()).toBe('Saved')
  })

  it('lets a person without the right to write solutions only read', async () => {
    const page = await openSolutionPage(pages[0]![1], { me: ME_SOLUTION_DOC_READER })
    await page.join()
    expect(testId('chapter-title')).toBeNull()
    expect(page.socket().sent.find((message) => message.type === 'enter')).toMatchObject({ write: false })
  })
})
