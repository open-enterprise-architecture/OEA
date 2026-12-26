import UApp from '@nuxt/ui/components/App.vue'
import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { userEvent } from 'vitest/browser'
import { defineComponent, h } from 'vue'
import '../../../style.css'
import { i18n, setLanguage } from '../../../i18n'
import { session } from '../../../shared/state/session'
import { chapterId, DOC_COLLECTION, DOC_ENTITY, documentationApi, ME_DOC_WRITER, type DocumentationApi } from '../../../test/documentation'
import { withDeviceKey } from '../../../test/keptTextsStory'
import { testRouter } from '../../../test/router'
import { BEN_WRITING, liveDocument, ME_WRITING, type LiveDocument } from '../../../test/sharedDocument'
import { currentDocumentKeeper, resetDocumentOffline } from '../offline/documentHost'
import { createDocumentStore, useDocumentStore } from '../offline/documentStore'
import { createDocumentRunner, resetDocumentTransfer } from '../offline/runner'
import EntityDocumentationPage from './EntityDocumentationPage.vue'

// Writing offline in a real browser (task 4.2 of us-179-offline-document-text, Chromium and Firefox): real typing, the real device store
// (IndexedDB, Web Locks and the Web Crypto key) and the real editor on one simulated server. The connection is lost, a person types,
// the page is closed and opened again, the connection comes back: the text is merged with the text another person wrote meanwhile.
const CHAPTER = chapterId(1)
const START = 'The CRM serves all sales teams.'
let wrappers: VueWrapper[] = []
let api: DocumentationApi
let fetchFn: typeof fetch
let first: LiveDocument
let second: LiveDocument
let offline = false
let counter = 0

async function openPage(name: string, live: LiveDocument, connected = true): Promise<{ host: HTMLElement; close: () => void }> {
  const router = testRouter()
  await router.push('/')
  const host = document.createElement('div')
  host.dataset.page = name
  document.body.appendChild(host)
  const Page = defineComponent({
    render: () => h(UApp, null, { default: () => h(EntityDocumentationPage, { id: String(DOC_ENTITY), collectionId: DOC_COLLECTION, fetchFn, createSocket: live.createSocket }) }),
  })
  const wrapper = mount(Page, { global: { plugins: [ui, i18n, router] }, attachTo: host })
  wrappers.push(wrapper)
  await flushPromises()
  // a chapter another page saved meanwhile opens as "Saved"
  if (connected) await vi.waitFor(() => expect(['Live', 'Saved']).toContain(status(host)), 8000)
  return { host, close: () => wrapper.unmount() }
}

const editorOf = (host: HTMLElement) => host.querySelector<HTMLElement>('.ProseMirror')!
const textOf = (host: HTMLElement) => editorOf(host).textContent ?? ''
const status = (host: HTMLElement) => host.querySelector('[data-testid="chapter-status"]')?.textContent?.trim()
const saved = () => first.world.server.chapterOf(CHAPTER).content
const records = async () => (await currentDocumentKeeper(() => fetchFn)!.list()).map((entry) => entry.content)

async function caret(host: HTMLElement, key: 'Home' | 'End') {
  editorOf(host).focus()
  await userEvent.keyboard(`{${key}}`)
}

/** Michael loses the connection, types in front of the text, and his page is closed: what is left is the record on the device. */
async function writeOfflineAndClose(): Promise<void> {
  const michael = await openPage('michael', first)
  offline = true
  first.sockets.at(-1)!.drop(1006)
  await vi.waitFor(() => expect(status(michael.host)).toMatch(/^Offline/), 5000)
  await caret(michael.host, 'Home')
  await userEvent.keyboard('Offline: ')
  await vi.waitFor(() => expect(status(michael.host)).toBe('Offline – kept on this device'), 8000)
  michael.close()
  await vi.waitFor(async () => expect(await records()).toHaveLength(1), 5000)
}

beforeEach(async () => {
  await setLanguage('en')
  session.me = ME_DOC_WRITER as unknown as typeof session.me
  session.loaded = true
  resetDocumentOffline()
  resetDocumentTransfer()
  useDocumentStore(createDocumentStore({ database: `oea-offline-document-browser-${++counter}-${Date.now()}` }))
  offline = false
  api = documentationApi({ collaboration: true, me: ME_DOC_WRITER })
  fetchFn = withDeviceKey(api.fetch)
  first = liveDocument(api.chapters, { offline: () => offline })
  second = liveDocument(api.chapters, { world: first.world, person: 'Ben Beispiel', me: BEN_WRITING, others: [{ ...ME_WRITING, chapter: CHAPTER }] })
})

afterEach(() => {
  wrappers.forEach((wrapper) => wrapper.unmount())
  wrappers = []
  first.stop()
  resetDocumentOffline()
  useDocumentStore(undefined)
  document.body.innerHTML = ''
})

describe('writing offline', () => {
  it('keeps the text over a reload and merges it with the text of another person when the connection is back', async () => {
    // open before a record exists: both pages share one window, so one opened later would take Michael's record
    const ben = await openPage('ben', second)
    await writeOfflineAndClose()
    // somebody else writes meanwhile
    await caret(ben.host, 'End')
    await userEvent.keyboard(' Meanwhile.')
    await vi.waitFor(() => expect(saved()).toContain('Meanwhile.'), 8000)
    expect(saved()).not.toContain('Offline: ')

    // the page is opened again without a connection: the kept text is there
    const again = await openPage('michael-again', first, false)
    await vi.waitFor(() => expect(textOf(again.host)).toContain('Offline: '), 8000)
    expect(await records()).toHaveLength(1)

    // the connection is back: the two texts are merged and the record is deleted
    offline = false
    first.sockets.at(-1)!.drop(1006)
    const expected = `Offline: ${START} Meanwhile.`
    await vi.waitFor(() => expect([textOf(again.host), textOf(ben.host)]).toEqual([expected, expected]), 20_000)
    await vi.waitFor(() => expect(saved()).toBe('Offline: The CRM serves **all** sales teams. Meanwhile.'), 8000)
    await vi.waitFor(async () => expect(await records()).toHaveLength(0), 8000)
  })

  it('merges a kept chapter that is not opened again, in the background', async () => {
    const ben = await openPage('ben', second)
    await writeOfflineAndClose()
    await caret(ben.host, 'End')
    await userEvent.keyboard(' Meanwhile.')
    await vi.waitFor(() => expect(saved()).toContain('Meanwhile.'), 8000)
    expect(saved()).not.toContain('Offline: ')
    offline = false
    const runner = createDocumentRunner({
      keeper: currentDocumentKeeper(() => fetchFn)!,
      fetchFn: () => fetchFn,
      createSocket: first.createSocket,
      location: { protocol: 'http:', host: 'localhost' },
    })
    await runner.trigger()
    await vi.waitFor(() => expect(saved()).toBe('Offline: The CRM serves **all** sales teams. Meanwhile.'), 20_000)
    await vi.waitFor(async () => expect(await records()).toHaveLength(0), 8000)
    await vi.waitFor(() => expect(textOf(ben.host)).toBe(`Offline: ${START} Meanwhile.`), 8000)
    runner.stop()
  })

  it('lists the text of a chapter that was deleted meanwhile, with its words', async () => {
    await writeOfflineAndClose()
    api.chapters.splice(0, 1)
    offline = false
    const runner = createDocumentRunner({
      keeper: currentDocumentKeeper(() => fetchFn)!,
      fetchFn: () => fetchFn,
      createSocket: first.createSocket,
      location: { protocol: 'http:', host: 'localhost' },
    })
    await runner.trigger()
    await vi.waitFor(async () => expect(await records()).toMatchObject([{ kind: 'listed', reason: 'deleted' }]), 20_000)
    const [entry] = (await records()) as { own: string }[]
    expect(entry!.own).toContain('Offline: ')
    runner.stop()
  })
})
