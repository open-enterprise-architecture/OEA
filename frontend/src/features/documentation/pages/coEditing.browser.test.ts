import UApp from '@nuxt/ui/components/App.vue'
import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { userEvent } from 'vitest/browser'
import { defineComponent, h } from 'vue'
import '../../../style.css'
import { i18n, setLanguage } from '../../../i18n'
import { session } from '../../../shared/state/session'
import { chapterId, DOC_COLLECTION, DOC_ENTITY, documentationApi, ME_DOC_WRITER } from '../../../test/documentation'
import { testRouter } from '../../../test/router'
import { BEN_WRITING, liveDocument, ME_WRITING, type LiveDocument } from '../../../test/sharedDocument'
import EntityDocumentationPage from './EntityDocumentationPage.vue'

// Two pages of a document in one browser on one simulated server (task 3.7 of us-178-document-co-editing): real typing, real
// focus and the real editor in Chromium and in Firefox.
const CHAPTER = chapterId(1)
const START = 'The CRM serves all sales teams.'
let wrappers: VueWrapper[] = []
let first: LiveDocument
let second: LiveDocument
let offline = false

async function openPage(name: string, live: LiveDocument, fetchFn: typeof fetch): Promise<HTMLElement> {
  const router = testRouter()
  await router.push('/')
  const host = document.createElement('div')
  host.dataset.page = name
  document.body.appendChild(host)
  const Page = defineComponent({
    render: () => h(UApp, null, { default: () => h(EntityDocumentationPage, { id: String(DOC_ENTITY), collectionId: DOC_COLLECTION, fetchFn, createSocket: live.createSocket }) }),
  })
  wrappers.push(mount(Page, { global: { plugins: [ui, i18n, router] }, attachTo: host }))
  await flushPromises()
  await vi.waitFor(() => expect(host.querySelector('[data-testid="chapter-status"]')?.textContent?.trim()).toBe('Live'), 5000)
  return host
}

const editorOf = (host: HTMLElement) => host.querySelector<HTMLElement>('.ProseMirror')!
const textOf = (host: HTMLElement) => editorOf(host).textContent ?? ''
const status = (host: HTMLElement) => host.querySelector('[data-testid="chapter-status"]')?.textContent?.trim()
const saved = () => first.world.server.chapterOf(CHAPTER).content

async function caret(host: HTMLElement, key: 'Home' | 'End') {
  // not by a click: its locator is made of the text, which changes while the other person writes
  editorOf(host).focus()
  await userEvent.keyboard(`{${key}}`)
}

/** Moves the cursor of the browser to the end of the paragraph; the browser reports it to the editor a moment later. */
function moveCaretToEnd(host: HTMLElement) {
  const texts = document.createTreeWalker(editorOf(host).querySelector('p')!, NodeFilter.SHOW_TEXT)
  while (texts.nextNode());
  const last = texts.currentNode
  window.getSelection()!.collapse(last, last.textContent!.length)
}

async function both(): Promise<[HTMLElement, HTMLElement]> {
  const api = documentationApi({ collaboration: true, me: ME_DOC_WRITER })
  first = liveDocument(api.chapters, { others: [{ ...BEN_WRITING, chapter: CHAPTER }], offline: () => offline })
  second = liveDocument(api.chapters, { world: first.world, person: 'Ben Beispiel', me: BEN_WRITING, others: [{ ...ME_WRITING, chapter: CHAPTER }] })
  return [await openPage('michael', first, api.fetch), await openPage('ben', second, api.fetch)]
}

beforeEach(async () => {
  await setLanguage('en')
  session.me = undefined
  session.loaded = false
  offline = false
})

afterEach(() => {
  wrappers.forEach((wrapper) => wrapper.unmount())
  wrappers = []
  first.stop()
  document.body.innerHTML = ''
})

describe('two people in one chapter', () => {
  it('shows both what both type into the same paragraph, saves it, and undoes only the own change', async () => {
    const [michael, ben] = await both()
    await caret(michael, 'Home')
    await userEvent.keyboard('Michael: ')
    await caret(ben, 'End')
    await userEvent.keyboard(' Ben agrees.')
    const expected = `Michael: ${START} Ben agrees.`
    await vi.waitFor(() => expect([textOf(michael), textOf(ben)]).toEqual([expected, expected]), 5000)
    await vi.waitFor(() => expect(saved()).toBe('Michael: The CRM serves **all** sales teams. Ben agrees.'), 5000)
    await vi.waitFor(() => expect([status(michael), status(ben)]).toEqual(['Saved', 'Saved']), 5000)

    await caret(michael, 'Home')
    await userEvent.keyboard('{Control>}z{/Control}')
    await vi.waitFor(() => expect([textOf(michael), textOf(ben)]).toEqual([`${START} Ben agrees.`, `${START} Ben agrees.`]), 5000)
  })

  it('keeps the cursor a person moves in the moment the text of the other arrives', async () => {
    const [michael, ben] = await both()
    await caret(ben, 'Home')
    const socket = second.sockets.at(-1)!
    const receive = socket.onmessage!
    let moved = 0
    socket.onmessage = (event) => {
      if (moved === 0 && (JSON.parse(event.data as string) as { type: string }).type === 'update') {
        moved++
        moveCaretToEnd(ben)
      }
      receive(event)
    }
    // without the focus, which stays with Ben
    first.world.server.externalWrite(CHAPTER, 'Restored. The CRM serves **all** sales teams.')
    await vi.waitFor(() => expect(textOf(ben)).toBe(`Restored. ${START}`), 10_000)
    expect(moved).toBe(1)
    await userEvent.keyboard(' End.')
    const expected = `Restored. ${START} End.`
    await vi.waitFor(() => expect([textOf(michael), textOf(ben)]).toEqual([expected, expected]), 5000)
  })

  it('merges what was typed while the connection was lost', async () => {
    const [michael, ben] = await both()
    offline = true
    first.sockets.at(-1)!.drop(1006)
    await vi.waitFor(() => expect(status(michael)).toBe('Offline – not saved'), 3000)
    await caret(michael, 'Home')
    await userEvent.keyboard('Offline: ')
    await caret(ben, 'End')
    await userEvent.keyboard(' Meanwhile.')
    offline = false
    const expected = `Offline: ${START} Meanwhile.`
    await vi.waitFor(() => expect([textOf(michael), textOf(ben)]).toEqual([expected, expected]), 15_000)
    await vi.waitFor(() => expect(saved()).toContain('Offline: '), 5000)
  })

  it('brings a restored version into the text a person is typing in', async () => {
    const [michael, ben] = await both()
    await caret(michael, 'End')
    await userEvent.keyboard(' Typed')
    first.world.server.externalWrite(CHAPTER, 'Restored. The CRM serves **all** sales teams.')
    await userEvent.keyboard(' now.')
    const expected = `Restored. ${START} Typed now.`
    await vi.waitFor(() => expect([textOf(michael), textOf(ben)]).toEqual([expected, expected]), 10_000)
  })
})
