import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { IDBFactory } from 'fake-indexeddb'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { connection } from '../../../shared/offline/connection'
import { session } from '../../../shared/state/session'
import { testRouter } from '../../../test/router'
import { chapterId, documentationApi, ME_DOC_WRITER, type DocumentationApi } from '../../../test/documentation'
import { fakeTab } from '../../../test/tabTitle'
import { unsavedTab } from '../../../test/unsavedTab'
import { currentDocumentKeeper, resetDocumentOffline } from '../offline/documentHost'
import { ENTITY_DOCUMENT, fakeLocks, SOLUTION, SOLUTION_DOCUMENT, SOLUTION_DOCUMENT_REF } from '../../../test/documentOfflineHarness'
import { createDocumentStore, useDocumentStore, type DocumentStore } from '../offline/documentStore'
import type { DocumentRef, KeptListed, ListedReason } from '../offline/keptContent'
import KeptTextsPage from './KeptTextsPage.vue'

// spec documentation-co-editing "List of texts not applied" and "Resolving a text not applied" (US-179, design D5 of
// us-179-offline-document-text, tasks 3.3 and 3.4; SCR-073)

const mounted: VueWrapper[] = []
let store: DocumentStore
let held: Set<string>
let api: DocumentationApi
let tab: ReturnType<typeof unsavedTab>
const keyBytes = btoa(String.fromCharCode(...new Uint8Array(32).fill(1))).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '')
let requests: { method: string; path: string; held: boolean; body?: Record<string, unknown> }[] = []
let solutionChapter: { title: string; alias: string | null; content: string; version: number } | undefined

const respond = (status: number, body: unknown) => new Response(JSON.stringify(body), { status, headers: { 'Content-Type': status >= 400 ? 'application/problem+json' : 'application/json' } })
const withoutWrite = { ...ME_DOC_WRITER, permissions: ME_DOC_WRITER.permissions.filter((entry) => entry.permission !== 'entity:write') }
let meNow: unknown = ME_DOC_WRITER

function fetchFn(): typeof fetch {
  return (async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    const method = (init?.method ?? 'GET').toUpperCase()
    if (url.pathname === '/api/v1/me/offline-key') return respond(200, { keyId: url.searchParams.get('keyId') ?? 'aaaaaaaaaaaaaaaa', key: keyBytes })
    if (url.pathname === '/api/v1/me') return respond(200, meNow)
    requests.push({ method, path: url.pathname, held: held.size > 0 && [...held].some((name) => name.startsWith('oea-offline-document:')), body: init?.body ? JSON.parse(String(init.body)) : undefined })
    const mine = new RegExp(`^/api/v1/solutions/${SOLUTION}/documents/${SOLUTION_DOCUMENT}/chapters/([^/]+)$`).exec(url.pathname)
    if (mine) {
      if (!solutionChapter) return respond(404, { type: 'urn:oea:problem:not-found', status: 404 })
      if (method === 'GET') return respond(200, { id: mine[1], documentVersion: 1, parentId: null, position: 0, written: true, templateId: null, prompt: null, ...solutionChapter })
      const body = JSON.parse(String(init?.body))
      solutionChapter = { ...body, version: solutionChapter.version + 1 }
      return respond(200, { id: mine[1], documentVersion: 1, parentId: null, position: 0, written: true, templateId: null, prompt: null, ...solutionChapter })
    }
    return api.fetch(input, init)
  }) as typeof fetch
}

function listed(reason: ListedReason, extra: Partial<KeptListed> = {}, document: DocumentRef = ENTITY_DOCUMENT, chapter = chapterId(1)): KeptListed {
  return {
    version: 1,
    kind: 'listed',
    reason,
    recordId: '',
    chapterId: chapter,
    document,
    names: { document: 'Arc42 Architecture', chapter: 'Introduction and Goals', subject: 'CRM' },
    own: 'The CRM serves **all** sales teams.\nMine',
    base: 'The CRM serves **all** sales teams.',
    ...extra,
  }
}

/** Puts a listed record on the device the way the runner does. */
async function put(content: KeptListed): Promise<string> {
  const keeper = currentDocumentKeeper(() => fetchFn())!
  await keeper.start()
  const id = keeper.newRecordId()
  await keeper.hold(id)
  await keeper.leave(id, { ...content, recordId: id })
  return id
}

async function mountPage() {
  const router = testRouter()
  await router.push('/documentation/kept-texts')
  const wrapper = mount(KeptTextsPage, { props: { fetchFn: fetchFn() }, global: { plugins: [ui, router], provide: tab.provide }, attachTo: document.body })
  mounted.push(wrapper)
  await waitFor(() => !document.body.textContent?.includes('Reading the texts'))
  return wrapper
}

const testId = (id: string) => document.querySelector<HTMLElement>(`[data-testid="${id}"]`)
const waitFor = async (condition: () => boolean | Promise<boolean>, ms = 4000) => {
  for (let spent = 0; spent < ms; spent += 20) {
    if (await condition()) return
    await new Promise((resolve) => setTimeout(resolve, 20))
    await flushPromises()
  }
  throw new Error('the condition did not become true')
}
const click = async (id: string) => {
  testId(id)!.click()
  await flushPromises()
}
const records = async () => (await currentDocumentKeeper(() => fetchFn())!.list()).map((entry) => entry.content)
const area = () => testId('conflict-content') as HTMLTextAreaElement
async function setArea(value: string) {
  area().value = value
  area().dispatchEvent(new Event('input', { bubbles: true }))
  await flushPromises()
}
async function setInput(id: string, value: string) {
  const field = testId(id) as HTMLInputElement
  field.value = value
  field.dispatchEvent(new Event('input', { bubbles: true }))
  await flushPromises()
}

beforeEach(() => {
  session.me = ME_DOC_WRITER as unknown as typeof session.me
  session.loaded = true
  meNow = ME_DOC_WRITER
  held = new Set()
  requests = []
  solutionChapter = undefined
  connection.online = true
  tab = unsavedTab()
  api = documentationApi({})
  store = createDocumentStore({ idb: new IDBFactory(), locks: fakeLocks(held) })
  useDocumentStore(store)
})

afterEach(async () => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
  await new Promise((resolve) => setTimeout(resolve, 50))
  resetDocumentOffline()
  useDocumentStore(undefined)
  vi.restoreAllMocks()
  session.me = undefined
})

describe('the list', () => {
  it('says that nothing is waiting', async () => {
    await mountPage()
    expect(testId('kept-empty')).not.toBeNull()
    expect(testId('kept-list')).toBeNull()
  })

  it('lists the entries with their names from the record, and only the listed ones (a text that waits for the runner is no entry)', async () => {
    await put(listed('deleted'))
    await put(listed('renamed', { names: { document: 'Arc42 Architecture', chapter: 'Constraints', subject: 'CRM' } }, ENTITY_DOCUMENT, chapterId(2)))
    const keeper = currentDocumentKeeper(() => fetchFn())!
    const waiting = keeper.newRecordId()
    await keeper.hold(waiting)
    await keeper.leave(waiting, { version: 1, kind: 'session', recordId: waiting, chapterId: chapterId(3), document: ENTITY_DOCUMENT, names: { document: 'a', chapter: 'Waiting', subject: 'b' }, snapshot: {} as never })
    await mountPage()
    expect(document.querySelectorAll('[data-testid^="kept-entry-"]')).toHaveLength(2)
    expect(testId('kept-list')!.textContent).toContain('Constraints')
    expect(testId('kept-list')!.textContent).not.toContain('Waiting')
    expect(requests).toEqual([])
  })

  it.each([
    ['deleted', { resolve: false, copy: true }],
    ['read-only', { resolve: false, copy: true }],
    ['renamed', { resolve: true, copy: false }],
    ['too-long', { resolve: true, copy: true }],
    ['merge-too-large', { resolve: true, copy: true }],
    ['other-version', { resolve: true, copy: true }],
  ] as [ListedReason, { resolve: boolean; copy: boolean }][])('offers the actions of the reason %s', async (reason, actions) => {
    await put(listed(reason, reason === 'renamed' ? { title: { own: 'Aims', base: 'Goals' } } : {}))
    await mountPage()
    expect(testId('kept-resolve') !== null).toBe(actions.resolve)
    expect(testId('kept-copy') !== null).toBe(actions.copy)
    expect(testId('kept-discard')).not.toBeNull()
    expect(testId('kept-reason')!.textContent).toMatch(/\w/)
  })

  it('names the reason of a read-only document', async () => {
    await put(listed('read-only', { detail: 'archived' }))
    await mountPage()
    expect(testId('kept-reason')!.textContent).toContain('the collection is archived')
  })

  it('copies the own text', async () => {
    await put(listed('deleted'))
    const write = vi.fn(async () => undefined)
    Object.defineProperty(navigator, 'clipboard', { value: { writeText: write }, configurable: true })
    await mountPage()
    await click('kept-copy')
    expect(write).toHaveBeenCalledWith('The CRM serves **all** sales teams.\nMine')
  })

  it('works without a connection and disables "Resolve" with the reason', async () => {
    await put(listed('too-long'))
    connection.online = false
    await mountPage()
    expect((testId('kept-resolve') as HTMLButtonElement).disabled).toBe(true)
    expect(testId('kept-resolve-offline')!.textContent).toContain('needs a connection')
    expect(testId('kept-copy')).not.toBeNull()
    connection.online = true
    await flushPromises()
    expect((testId('kept-resolve') as HTMLButtonElement).disabled).toBe(false)
    expect(testId('kept-resolve-offline')).toBeNull()
  })

  it('removes an entry that is gone without an error and selects the next', async () => {
    const first = await put(listed('deleted'))
    const second = await put(listed('read-only', { names: { document: 'D', chapter: 'Second', subject: 'S' } }))
    await mountPage()
    const keeper = currentDocumentKeeper(() => fetchFn())!
    const open = (testId('kept-list')!.querySelector('[aria-current="true"]') as HTMLElement).dataset.testid
    const gone = open === `kept-entry-${first}` ? first : second
    await keeper.acquire(gone, 0)
    await keeper.discard(gone)
    await waitFor(() => document.querySelectorAll('[data-testid^="kept-entry-"]').length === 1)
    expect(testId('kept-detail')).not.toBeNull()
    expect(document.body.querySelector('[color="error"]')).toBeNull()
  })
})

describe('discarding', () => {
  it('asks first, keeps the record on "Keep" and deletes it on "Discard text"', async () => {
    await put(listed('deleted'))
    await mountPage()
    await click('kept-discard')
    expect(testId('kept-discard-ask')).not.toBeNull()
    await click('kept-discard-cancel')
    expect(await records()).toHaveLength(1)
    await click('kept-discard')
    await click('kept-discard-confirm')
    await waitFor(async () => (await records()).length === 0)
    await waitFor(() => testId('kept-empty') !== null)
  })

  it('moves the focus to the next entry, and to the heading after the last', async () => {
    await put(listed('deleted'))
    await put(listed('deleted', { names: { document: 'D', chapter: 'Second', subject: 'S' } }))
    await mountPage()
    await click('kept-discard')
    await click('kept-discard-confirm')
    await waitFor(() => document.querySelectorAll('[data-testid^="kept-entry-"]').length === 1)
    await waitFor(() => (document.activeElement as HTMLElement | null)?.dataset.testid?.startsWith('kept-entry-') === true)
    await click('kept-discard')
    await click('kept-discard-confirm')
    await waitFor(() => testId('kept-empty') !== null)
    await waitFor(() => document.activeElement === testId('kept-texts-title'))
  })

  it('does not delete a record another tab holds', async () => {
    const id = await put(listed('deleted'))
    await mountPage()
    held.add(`oea-offline-document:${id}`)
    await click('kept-discard')
    await click('kept-discard-confirm')
    await flushPromises()
    expect(await records()).toHaveLength(1)
    expect(testId('kept-notice')!.textContent).toContain('another tab')
  })
})

describe('resolving a text', () => {
  const open = async (content: KeptListed) => {
    const id = await put(content)
    await mountPage()
    await click('kept-resolve')
    await waitFor(() => testId('kept-resolve-loading') === null)
    return id
  }
  const chapterNow = () => api.chapters.find((chapter) => chapter.id === chapterId(1))!

  it.each([
    ['my text', 'accept-solution', 'The CRM serves **all** sales teams.\nMine'],
    ['the current text', 'accept-repository', 'The CRM serves **all** sales teams.\nTheirs'],
    ['both', 'accept-both', 'The CRM serves **all** sales teams.\nMine\nTheirs'],
  ])('takes %s of a conflict, saves with the version read and deletes the record', async (_name, button, expected) => {
    chapterNow().content = 'The CRM serves **all** sales teams.\nTheirs'
    const id = await open(listed('merge-too-large'))
    expect(area().value).toContain('<<<<<<< Your text')
    expect((testId('kept-resolve-save') as HTMLButtonElement).disabled).toBe(true)
    expect(testId('kept-resolve-markers-left')).not.toBeNull()
    await click(button)
    expect(area().value).toBe(expected)
    await click('kept-resolve-save')
    await waitFor(async () => (await records()).length === 0)
    expect(chapterNow().content).toBe(expected)
    const put = requests.find((request) => request.method === 'PUT')!
    expect(put.held).toBe(true)
    expect(held.has(`oea-offline-document:${id}`)).toBe(false)
    await waitFor(() => testId('kept-empty') !== null)
    expect(testId('kept-notice')!.textContent).toContain('was saved')
  })

  it('saves a text edited by hand', async () => {
    chapterNow().content = 'The CRM serves **all** sales teams.\nTheirs'
    await open(listed('merge-too-large'))
    await setArea('Written by hand')
    await click('kept-resolve-save')
    await waitFor(async () => (await records()).length === 0)
    expect(chapterNow().content).toBe('Written by hand')
  })

  it('merges without a conflict when the current text did not change', async () => {
    await open(listed('too-long'))
    expect(area().value).toBe('The CRM serves **all** sales teams.\nMine')
    expect((testId('kept-resolve-save') as HTMLButtonElement).disabled).toBe(false)
  })

  it('counts an unsaved resolution as an unsaved input of the tab', async () => {
    await open(listed('too-long'))
    expect(tab.dirty()).toBe(false)
    await setArea('changed')
    expect(tab.dirty()).toBe(true)
    expect(tab.names()).toEqual(['Resolution of a kept text'])
  })

  const text = (units: number) => 'x'.repeat(units)
  it.each([
    [100_000, true],
    [100_001, false],
  ])('checks the length only when resolving: %i characters, may be saved: %s', async (length, ok) => {
    await open(listed('too-long'))
    await setArea(text(length))
    expect((testId('kept-resolve-save') as HTMLButtonElement).disabled).toBe(!ok)
    expect(testId('kept-resolve-too-long') !== null).toBe(!ok)
    if (!ok) expect(testId('kept-resolve-too-long')!.textContent).toContain('1 too long')
  })

  it.each([
    [50_000, true],
    [100_000, true],
    [100_001, false],
  ])('counts characters outside the BMP once: %i of them', async (count, ok) => {
    await open(listed('too-long'))
    await setArea('\u{1F600}'.repeat(count))
    expect((testId('kept-resolve-save') as HTMLButtonElement).disabled).toBe(!ok)
  })

  it.each([
    ['title', 'kept-resolve-title', 'x'.repeat(200), true],
    ['title', 'kept-resolve-title', 'x'.repeat(201), false],
    ['title', 'kept-resolve-title', '   ', false],
    ['alias', 'kept-resolve-alias', 'a'.repeat(60), true],
    ['alias', 'kept-resolve-alias', 'a'.repeat(61), false],
    ['alias', 'kept-resolve-alias', 'Not Valid', false],
    ['alias', 'kept-resolve-alias', '', true],
  ])('checks the %s %j', async (_field, id, value, ok) => {
    await open(listed('too-long'))
    await setInput(id, value)
    expect((testId('kept-resolve-save') as HTMLButtonElement).disabled).toBe(!ok)
  })

  it('answers a taken alias with a message and keeps the record', async () => {
    await open(listed('too-long'))
    api.reject(409, ['alias'])
    await click('kept-resolve-save')
    await waitFor(() => testId('kept-resolve-message') !== null)
    expect(testId('kept-resolve-message')!.textContent).toContain('alias is used')
    expect(await records()).toHaveLength(1)
  })

  it('reads the chapter again on 412 and keeps the previous merge visible', async () => {
    await open(listed('too-long'))
    await setArea('My merged words')
    api.reject(412)
    chapterNow().version = 2
    chapterNow().content = 'Changed by somebody else'
    await click('kept-resolve-save')
    await waitFor(() => testId('conflict-previous') !== null)
    expect(testId('conflict-previous')!.textContent).toContain('My merged words')
    expect(testId('kept-resolve-message')!.textContent).toContain('changed meanwhile')
    expect(await records()).toHaveLength(1)
  })

  it('turns the reason into "deleted" on 404 and "read-only" on a read-only document, and the text stays', async () => {
    await open(listed('too-long'))
    api.reject(404)
    await click('kept-resolve-save')
    await waitFor(async () => (await records()).some((content) => (content as KeptListed).reason === 'deleted'))
    await waitFor(() => testId('kept-detail') !== null && testId('kept-notice') !== null)
    expect(testId('kept-notice')!.textContent).toContain('deleted')
    await click('kept-discard')
    await click('kept-discard-confirm')
    await waitFor(async () => (await records()).length === 0)
    await put(listed('too-long'))
    await waitFor(() => testId('kept-resolve') !== null)
    await click('kept-resolve')
    await waitFor(() => testId('kept-resolve-save') !== null)
    api.reject(409, ['readOnlyReason'])
    await click('kept-resolve-save')
    await waitFor(async () => (await records()).some((content) => (content as KeptListed).reason === 'read-only'))
  })

  it('on 403 deletes the text when the write permission is gone, else lists it as read-only', async () => {
    await open(listed('too-long'))
    meNow = withoutWrite
    api.reject(403)
    await click('kept-resolve-save')
    await waitFor(async () => (await records()).length === 0)
    expect(testId('kept-notice')!.textContent).toContain('may no longer change')
    session.me = ME_DOC_WRITER as unknown as typeof session.me
    meNow = ME_DOC_WRITER
    await put(listed('too-long'))
    await waitFor(() => testId('kept-resolve') !== null)
    await click('kept-resolve')
    await waitFor(() => testId('kept-resolve-save') !== null)
    api.reject(403)
    await click('kept-resolve-save')
    await waitFor(async () => (await records()).some((content) => (content as KeptListed).reason === 'read-only'))
    expect(await records()).toMatchObject([{ reason: 'read-only', detail: 'forbidden' }])
  })

  it('does not save a record another tab holds', async () => {
    const id = await open(listed('too-long'))
    held.add(`oea-offline-document:${id}`)
    await click('kept-resolve-save')
    await flushPromises()
    expect(testId('kept-resolve-message')!.textContent).toContain('another tab')
    expect(requests.some((request) => request.method === 'PUT')).toBe(false)
  })

  it('shows only title and alias for a changed name, with both values, and saves the current text', async () => {
    chapterNow().title = 'Targets'
    chapterNow().content = 'Current words'
    const id = await open(listed('renamed', { title: { own: 'Aims', base: 'Goals' } }))
    expect(testId('conflict-content')).toBeNull()
    expect((testId('kept-resolve-title') as HTMLInputElement).value).toBe('Aims')
    await click('kept-title-current')
    expect((testId('kept-resolve-title') as HTMLInputElement).value).toBe('Targets')
    await click('kept-title-own')
    await click('kept-resolve-save')
    await waitFor(async () => (await records()).length === 0)
    expect(chapterNow().title).toBe('Aims')
    expect(chapterNow().content).toBe('Current words')
    expect(held.has(`oea-offline-document:${id}`)).toBe(false)
  })

  it('resolves a text of a solution document', async () => {
    solutionChapter = { title: 'Goals', alias: null, content: 'Their line', version: 3 }
    await open(listed('merge-too-large', { base: 'Base line', own: 'Own line' }, SOLUTION_DOCUMENT_REF))
    await click('accept-both')
    await click('kept-resolve-save')
    await waitFor(async () => (await records()).length === 0)
    expect(solutionChapter!.content).toBe('Own line\nTheir line')
    expect(requests.find((request) => request.method === 'PUT')!.path).toContain(`/solutions/${SOLUTION}/documents/${SOLUTION_DOCUMENT}/chapters/`)
  })

  it('leaves the pane with "Back to the list" and keeps the record', async () => {
    await open(listed('too-long'))
    await click('kept-resolve-cancel')
    expect(testId('kept-detail')).not.toBeNull()
    expect(await records()).toHaveLength(1)
  })
})

describe('KeptTextsPage names its tab', () => {
  it('"Texts not applied"', async () => {
    tab = { ...tab, provide: {} }
    const named = fakeTab()
    try {
      await mountPage()
      expect(named.title).toBe('Texts not applied')
    } finally {
      named.restore()
    }
  })
})
