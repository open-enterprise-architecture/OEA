import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { IDBFactory } from 'fake-indexeddb'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { defineComponent, h } from 'vue'
import { createMemoryHistory, createRouter, RouterView } from 'vue-router'
import { session } from '../../../shared/state/session'
import { TAB_CONTEXT, type UnsavedHandle } from '../../../shared/workspace/tabContext'
import { chapterId, crmChapters, DOC_COLLECTION, DOC_ENTITY, documentationApi, ME_DOC_READER, type DocumentationApiOptions } from '../../../test/documentation'
import de from '../../../i18n/de.json'
import en from '../../../i18n/en.json'
import type { SocketLike } from '../collab/connection'
import { resetDocumentOffline } from '../offline/documentHost'
import { fakeLocks, PERSON } from '../../../test/documentOfflineHarness'
import { createDocumentStore, useDocumentStore, type DocumentStore } from '../offline/documentStore'
import EntityDocumentationPage from './EntityDocumentationPage.vue'

// spec documentation-co-editing "Keeping the open chapter" and "Resuming a kept chapter" on the page (US-179, design D1, D3 and D6 of
// us-179-offline-document-text, tasks 2.1 to 2.3): the socket is scripted by the spec, the device store is on fake-indexeddb with Web Locks.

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
let store: DocumentStore
let keyStatus = 200
let keyRequests = 0
let handles: UnsavedHandle[] = []
const ME = { participantId: 'me', personId: 12, displayName: 'Michael', colour: 0, writer: true, chapter: null }
const welcome = () => ({ type: 'welcome', participantId: 'me', participants: [ME] })
const keyBytes = btoa(String.fromCharCode(...new Uint8Array(32).fill(1))).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '')

async function mountPage(options: DocumentationApiOptions = {}) {
  const api = documentationApi(options)
  const fetchFn = (async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    if (url.pathname === '/api/v1/me/offline-key') {
      keyRequests++
      return keyStatus === 200
        ? new Response(JSON.stringify({ keyId: url.searchParams.get('keyId') ?? 'aaaaaaaaaaaaaaaa', key: keyBytes }), { status: 200, headers: { 'Content-Type': 'application/json' } })
        : new Response(JSON.stringify({ type: 'urn:oea:problem:x', status: keyStatus }), { status: keyStatus, headers: { 'Content-Type': 'application/problem+json' } })
    }
    return api.fetch(input, init)
  }) as typeof fetch
  const placeholder = { template: '<div />' }
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/catalogs', component: placeholder },
      {
        path: '/entities/:id/documentation/:collectionId',
        component: EntityDocumentationPage,
        props: (route) => ({ id: route.params.id, collectionId: route.params.collectionId, fetchFn, createSocket: () => new ScriptedSocket() }),
      },
    ],
  })
  await router.push(`/entities/${DOC_ENTITY}/documentation/${DOC_COLLECTION}`)
  const tab = { register: (handle: UnsavedHandle) => (handles.push(handle), () => (handles = handles.filter((each) => each !== handle))), setTitle: () => undefined }
  const wrapper = mount(defineComponent({ render: () => h(RouterView) }), { global: { plugins: [ui, router], provide: { [TAB_CONTEXT as symbol]: tab } }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  const socket = () => ScriptedSocket.all[ScriptedSocket.all.length - 1]
  return { wrapper, api, router, socket }
}

const testId = (id: string) => document.querySelector<HTMLElement>(`[data-testid="${id}"]`)
const rowOf = (n: number) => document.querySelector<HTMLElement>(`[data-chapter="${chapterId(n)}"]`)!
const text = (id: string) => testId(id)?.textContent?.replace(/\s+/g, ' ').trim()
const waitFor = async (condition: () => boolean | Promise<boolean>, ms = 4000) => {
  for (let spent = 0; spent < ms; spent += 20) {
    if (await condition()) return
    await new Promise((resolve) => setTimeout(resolve, 20))
    await flushPromises()
  }
  throw new Error('the condition did not become true')
}
const type = async (wrapper: VueWrapper, words: string) => {
  // the editor comes when the kept record of the chapter is decided
  await waitFor(() => wrapper.findComponent({ name: 'ChapterEditor' }).exists())
  const editor = (wrapper.findComponent({ name: 'ChapterEditor' }).vm as unknown as { editor: () => { commands: { insertContent: (text: string) => void } } }).editor()
  editor.commands.insertContent(words)
  await flushPromises()
}
const records = () => store.countOf(PERSON)

beforeEach(() => {
  session.me = undefined
  session.loaded = false
  ScriptedSocket.all = []
  keyStatus = 200
  keyRequests = 0
  handles = []
  store = createDocumentStore({ idb: new IDBFactory(), locks: fakeLocks(new Set()) })
  useDocumentStore(store)
})

afterEach(async () => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
  // the page writes what it holds when it leaves: before the next spec has its own store
  await new Promise((resolve) => setTimeout(resolve, 150))
  resetDocumentOffline()
  useDocumentStore(undefined)
})

describe('keeping the chapter', () => {
  it('keeps the text typed while the connection is down, and says so', async () => {
    const { wrapper, socket } = await mountPage({ collaboration: true })
    socket()!.say(welcome())
    await flushPromises()
    socket()!.drop(1006)
    await type(wrapper, ' typed offline')
    await waitFor(() => text('chapter-status') === 'Offline – kept on this device')
    expect(await records()).toBe(1)
  })

  it('says "Offline – not saved" when nothing can be kept (no key), and asks before it leaves', async () => {
    keyStatus = 404
    const { wrapper, socket } = await mountPage({ collaboration: true })
    socket()!.say(welcome())
    await flushPromises()
    socket()!.drop(1006)
    await type(wrapper, ' typed offline')
    await new Promise((resolve) => setTimeout(resolve, 100))
    expect(text('chapter-status')).toBe('Offline – not saved')
    expect(await records()).toBe(0)
    expect(handles.some((handle) => handle.dirty())).toBe(true)
    rowOf(2).click()
    await flushPromises()
    expect(testId('leave-dialog')).not.toBeNull()
  })

  it('leaves a chapter that is kept without asking, and the record stays', async () => {
    const { wrapper, socket } = await mountPage({ collaboration: true })
    socket()!.say(welcome())
    await flushPromises()
    socket()!.drop(1006)
    await type(wrapper, ' typed offline')
    await waitFor(() => text('chapter-status') === 'Offline – kept on this device')
    expect(handles.some((handle) => handle.dirty())).toBe(false)
    rowOf(2).click()
    const second = crmChapters()[1]!.title
    await waitFor(() => (testId('chapter-title') as HTMLInputElement | null)?.value === second)
    expect(testId('leave-dialog')).toBeNull()
    await waitFor(async () => (await records()) === 1)
  })

  it('keeps nothing and fetches no key for a reader', async () => {
    const { socket } = await mountPage({ collaboration: true, me: ME_DOC_READER })
    socket()?.say(welcome())
    await flushPromises()
    expect(keyRequests).toBe(0)
    expect(await records()).toBe(0)
  })

  it('keeps nothing in the mode "Save"', async () => {
    const { wrapper } = await mountPage({ collaboration: false })
    const field = testId('chapter-title') as HTMLInputElement
    field.value = 'Aims'
    field.dispatchEvent(new Event('input', { bubbles: true }))
    await flushPromises()
    await new Promise((resolve) => setTimeout(resolve, 1300))
    expect(await records()).toBe(0)
    expect(text('chapter-status')).toBeUndefined()
    expect(handles.some((handle) => handle.dirty())).toBe(true)
    expect(wrapper.exists()).toBe(true)
  })
})

describe('resuming the chapter', () => {
  it('shows the kept text when the chapter is opened again, before it connects', async () => {
    const first = await mountPage({ collaboration: true })
    first.socket()!.say(welcome())
    await flushPromises()
    first.socket()!.drop(1006)
    await type(first.wrapper, ' typed offline')
    await waitFor(() => text('chapter-status') === 'Offline – kept on this device')
    // the tab is closed: the record stays
    first.wrapper.unmount()
    mounted.pop()
    resetDocumentOffline()
    await waitFor(async () => (await records()) === 1)
    document.body.innerHTML = ''
    ScriptedSocket.all = []
    const second = await mountPage({ collaboration: true })
    await waitFor(() => document.querySelector('.ProseMirror')?.textContent?.includes('typed offline') === true)
    second.socket()!.say(welcome())
    await flushPromises()
    expect(second.socket()!.sent.find((message) => message.type === 'enter')).toMatchObject({ chapter: chapterId(1), write: true })
  })

  it('applies a kept title when the chapter is opened again', async () => {
    const first = await mountPage({ collaboration: true })
    first.socket()!.say(welcome())
    await flushPromises()
    first.socket()!.drop(1006)
    await waitFor(() => first.wrapper.findComponent({ name: 'ChapterEditor' }).exists())
    const field = testId('chapter-title') as HTMLInputElement
    field.value = 'Aims kept offline'
    field.dispatchEvent(new Event('input', { bubbles: true }))
    await waitFor(async () => (await records()) === 1)
    first.wrapper.unmount()
    mounted.pop()
    resetDocumentOffline()
    document.body.innerHTML = ''
    ScriptedSocket.all = []
    await mountPage({ collaboration: true })
    await waitFor(() => (testId('chapter-title') as HTMLInputElement | null)?.value === 'Aims kept offline')
  })

  it('opens a chapter without a record as before', async () => {
    const { socket } = await mountPage({ collaboration: true })
    await waitFor(() => document.querySelector('.ProseMirror')?.textContent?.includes('The CRM serves') === true)
    socket()!.say(welcome())
    await flushPromises()
    expect(await records()).toBe(0)
  })
})

describe('the status texts (2.3)', () => {
  it('are there in English and German', () => {
    expect(en.documentation.collab.status.offlineKept).toBe('Offline – kept on this device')
    expect(en.documentation.collab.status.offline).toBe('Offline – not saved')
    expect(de.documentation.collab.status.offlineKept).toBe('Offline – auf diesem Gerät gesichert')
    expect(de.documentation.collab.status.offline).toBe('Offline – nicht gespeichert')
    expect(en.documentation.collab.status.keepLimit).toContain('200')
    expect(de.documentation.collab.status.keepLimit).toContain('200')
  })
})
