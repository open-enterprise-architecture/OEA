import UApp from '@nuxt/ui/components/App.vue'
import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { page } from 'vitest/browser'
import { defineComponent, h } from 'vue'
import '../../../style.css'
import { i18n, setLanguage } from '../../../i18n'
import { answerLogout, confirmLogout, logoutAsk, registerLogoutStores } from '../../../shared/offline/logout'
import { session } from '../../../shared/state/session'
import { testRouter } from '../../../test/router'
import { DELTAS, ME_SOLUTION_ARCHITECT, solutionApi } from '../../../test/solutions'
import { offlineStore } from '../../diagram/offline/offlineStore'
import SolutionPage from '../pages/SolutionPage.vue'
import { KURT, MICHAEL, SOLUTION as WORLD, world } from '../../../test/solutionServer'
import { applyEntry } from './notApplied'
import { createRunner } from './runner'
import { createSolutionOffline } from './solutionOffline'
import { currentOffline, currentRunner, resetSolutionOffline } from './host'
import { createSolutionStore, solutionStore, useSolutionStore } from './solutionStore'

// Saving a change of a solution without a connection with the real IndexedDB, Web Crypto and Web Locks of the browser (task 5.2 of
// us-169-offline-solution-saving, REQ-199 AC4, REQ-203): kept and encrypted on the device, still there after a reload, merged when the
// connection is back, and the question when logging out. Runs in Chromium and in Firefox.

const SOLUTION = '5d000000-0000-4000-8000-000000000002'
const KEY = btoa(String.fromCharCode(...new Uint8Array(32).fill(7))).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '')
const DATABASE = `oea-offline-solution-browser-${Date.now()}`

let offlineNow: boolean
let api: ReturnType<typeof solutionApi>
let wrapper: VueWrapper | undefined

function connection(): typeof fetch {
  return (async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, location.href)
    if (url.pathname.endsWith('/me/offline-key')) return new Response(JSON.stringify({ keyId: 'bbbbbbbbbbbbbbbb', key: KEY }), { status: 200, headers: { 'Content-Type': 'application/json' } })
    if (offlineNow && url.pathname.startsWith('/api/v1/solutions') && (init?.method ?? 'GET') !== 'GET') throw new TypeError('network')
    return api.fetch(input, init)
  }) as typeof fetch
}

async function open() {
  const router = testRouter()
  await router.push(`/solutions/${SOLUTION}`)
  const fetchFn = connection()
  window.fetch = fetchFn
  wrapper = mount(
    defineComponent({ render: () => h(UApp, null, { default: () => h(SolutionPage, { id: SOLUTION, fetchFn }) }) }),
    { global: { plugins: [ui, i18n, router] }, attachTo: document.body },
  )
  await flushPromises()
  await currentOffline()?.start()
  return fetchFn
}

const text = () => document.body.textContent ?? ''
const row = (name: string) => [...(wrapper?.element as HTMLElement).querySelectorAll('[data-testid="baseline-table"] tbody tr')].find((entry) => entry.textContent?.includes(name))

beforeEach(async () => {
  await page.viewport(1400, 900)
  document.body.innerHTML = ''
  localStorage.clear()
  setLanguage('en')
  offlineNow = true
  api = solutionApi({ me: ME_SOLUTION_ARCHITECT, deltas: DELTAS.map((delta) => ({ ...delta })) })
  session.me = ME_SOLUTION_ARCHITECT as never
  session.loaded = true
  resetSolutionOffline()
  useSolutionStore(createSolutionStore({ database: DATABASE }))
})

afterEach(() => {
  wrapper?.unmount()
  wrapper = undefined
  resetSolutionOffline()
  useSolutionStore(undefined)
  document.body.innerHTML = ''
})

describe('a change saved without a connection', () => {
  it('stays on the device through a reload, is merged when the connection is back, and asks before a logout', async () => {
    const fetchFn = await open()
    await vi.waitFor(() => expect(row('CRM-Legacy')).toBeDefined(), { timeout: 5000 })
    ;(row('CRM-Legacy')!.querySelector('[data-testid="baseline-retire"]') as HTMLButtonElement).click()
    await vi.waitFor(() => expect(row('CRM-Legacy')!.textContent).toContain('Retirement not transferred'), { timeout: 5000 })
    expect(api.deltaPosts).toEqual([])
    // the page shows the change before it is on the device
    const recordsNow = () => solutionStore().allOf(currentOffline()!.personId)
    await vi.waitFor(async () => expect(await recordsNow()).toHaveLength(1), { timeout: 5000 })
    // encrypted on the device: the plain record holds no name
    const records = await recordsNow()
    expect(JSON.stringify({ ...records[0], iv: undefined, ciphertext: undefined })).not.toContain('CRM')

    // the reload: the window forgets its memory, the device keeps the record
    wrapper!.unmount()
    resetSolutionOffline()
    useSolutionStore(createSolutionStore({ database: DATABASE }))
    await open()
    await vi.waitFor(() => expect(row('CRM-Legacy')!.textContent).toContain('Retirement not transferred'), { timeout: 5000 })

    // the question when logging out: 1 change of a solution
    registerLogoutStores([() => offlineStore(), () => solutionStore()])
    const pending = confirmLogout(currentOffline()!.personId)
    await vi.waitFor(() => expect(logoutAsk.open).toBe(true))
    expect(logoutAsk.count).toBe(1)
    answerLogout(false)
    expect(await pending).toBe(false)
    expect(await solutionStore().countOf(currentOffline()!.personId)).toBe(1)

    // the connection is back: the retirement is sent and the record is deleted
    offlineNow = false
    currentRunner(() => fetchFn)?.trigger()
    await vi.waitFor(() => expect(api.deltaPosts).toEqual([{ deltaType: 'retiring', entityId: 101 }]), { timeout: 10000 })
    await vi.waitFor(async () => expect(await solutionStore().countOf(currentOffline()!.personId)).toBe(0), { timeout: 5000 })
    expect(text()).not.toContain('Retirement not transferred')
  })
})

describe('a conflict of the merge', () => {
  it('lists the attribute both changed, saves the other one, and applies the own value on request', async () => {
    const w = world()
    const key = (async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, location.href)
      if (url.pathname.endsWith('/me/offline-key')) return new Response(JSON.stringify({ keyId: 'bbbbbbbbbbbbbbbb', key: KEY }), { status: 200, headers: { 'Content-Type': 'application/json' } })
      return w.fetch(input, init)
    }) as typeof fetch
    const offline = createSolutionOffline({ personId: MICHAEL.id, fetchFn: () => key, store: () => createSolutionStore({ database: `${DATABASE}-conflict` }) })
    await offline.start()
    const delta = w.add({ type: 'modified', name: 'SAP ERP', entityId: 102, fields: { description: { before: 'Old', after: 'D1', by: KURT } } })
    expect(await offline.keep(WORLD, { action: 'modify', entityId: 102, deltaId: delta.id, baseVersion: 1, name: 'SAP ERP', base: { description: 'D1' }, own: { description: 'Mine', name: 'SAP S/4' } })).toBe('kept')
    w.kurtSets(delta.id, 'description', 'D2')
    await createRunner({ offline, fetchFn: () => key, hidden: () => false }).run()
    expect(delta.fields.name?.after).toBe('SAP S/4')
    expect(delta.fields.description?.after).toBe('D2')
    const [entry] = offline.changesOf(WORLD)
    expect(entry).toMatchObject({ state: 'not-applied', reason: 'conflict', person: 'Kurt Keller', conflicts: [{ key: 'description', mine: 'Mine', theirs: 'D2' }] })
    expect(await applyEntry(offline, WORLD, entry!, key, MICHAEL.id)).toBe('applied')
    expect(delta.fields.description?.after).toBe('Mine')
    expect(offline.changesOf(WORLD)).toHaveLength(0)
    offline.close()
  })
})
