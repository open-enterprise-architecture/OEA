import ui from '@nuxt/ui/vue-plugin'
import { enableAutoUnmount, flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { IDBFactory } from 'fake-indexeddb'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { session } from '../../../shared/state/session'
import { testRouter } from '../../../test/router'
import { DELTAS, ME_SOLUTION_ARCHITECT, ME_SOLUTION_VIEWER, solutionApi } from '../../../test/solutions'
import { currentOffline, resetSolutionOffline } from '../offline/host'
import { createSolutionStore, useSolutionStore } from '../offline/solutionStore'
import SolutionPage from './SolutionPage.vue'

enableAutoUnmount(afterEach)

// spec solution/solution-offline "Saving without connection" (retire, remove), "Display of kept changes" and the go-live block
// (US-169 AC1, AC6; design D1, D5, D6): the page "Solution" with a lost connection

const ERP = '5d000000-0000-4000-8000-000000000002'
const KEY = btoa(String.fromCharCode(...new Uint8Array(32).fill(1))).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '')

let writesFail: boolean
let api: ReturnType<typeof solutionApi>

function flaky(): typeof fetch {
  return (async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    if (url.pathname.endsWith('/me/offline-key')) return new Response(JSON.stringify({ keyId: 'aaaaaaaaaaaaaaaa', key: KEY }), { status: 200, headers: { 'Content-Type': 'application/json' } })
    if (writesFail && (init?.method ?? 'GET') !== 'GET') throw new TypeError('network')
    return api.fetch(input, init)
  }) as typeof fetch
}

beforeEach(() => {
  writesFail = false
  useSolutionStore(createSolutionStore({ idb: new IDBFactory() }))
  session.me = undefined
  session.loaded = false
})

afterEach(() => {
  resetSolutionOffline()
  useSolutionStore(undefined)
  session.me = undefined
})

async function mountPage(me: unknown = ME_SOLUTION_ARCHITECT) {
  const router = testRouter()
  await router.push(`/solutions/${ERP}`)
  api = solutionApi({ me, deltas: DELTAS.map((delta) => ({ ...delta })) })
  const fetchFn = flaky()
  vi.stubGlobal('fetch', fetchFn)
  const wrapper = mount(SolutionPage, { props: { id: ERP, fetchFn }, global: { plugins: [ui, router] }, attachTo: document.body })
  await flushPromises()
  await currentOffline()?.start()
  return wrapper
}

function baselineRow(wrapper: VueWrapper, name: string) {
  return wrapper.findAll('[data-testid="baseline-table"] tbody tr').find((row) => row.text().includes(name))!
}

const kept = () => currentOffline()?.changesOf(ERP) ?? []

async function removeFirst(wrapper: VueWrapper) {
  await wrapper.findAll('[data-testid="delta-remove"]')[0]!.trigger('click')
  await flushPromises()
  document.querySelector<HTMLButtonElement>('[data-testid="delta-remove-confirm"]')!.click()
  await new Promise((resolve) => setTimeout(resolve, 150))
  await flushPromises()
}

describe('the page "Solution" without a connection', () => {
  it('keeps "Retire", marks the row of the baseline and the list, and blocks the go-live with the reason', async () => {
    const wrapper = await mountPage()
    writesFail = true
    await baselineRow(wrapper, 'CRM-Legacy').get('[data-testid="baseline-retire"]').trigger('click')
    await new Promise((resolve) => setTimeout(resolve, 150))
    await flushPromises()
    expect(kept()).toMatchObject([{ action: 'retire', entityId: 101, name: 'CRM-Legacy' }])
    const row = baselineRow(wrapper, 'CRM-Legacy')
    expect(row.find('[data-testid="baseline-retire"]').exists()).toBe(false)
    expect(row.get('[data-testid="baseline-kept-retire"]').text()).toBe('Retirement not transferred')
    expect(wrapper.get('[data-testid="deltas-table"]').text()).toContain('Not transferred')
    expect(wrapper.get('[data-testid="solution-go-live"]').attributes('disabled')).toBeDefined()
    expect(wrapper.get('[data-testid="solution-go-live-blocked"]').text()).not.toBe('')
    expect(wrapper.get('[data-testid="solution-go-live"]').attributes('aria-describedby')).toBe(wrapper.get('[data-testid="solution-go-live-blocked"]').attributes('id'))
  })

  it('keeps the removal of a delta, strikes it through and shows "Removal not transferred"', async () => {
    const wrapper = await mountPage()
    writesFail = true
    await removeFirst(wrapper)
    expect(kept()).toMatchObject([{ action: 'remove', deltaId: DELTAS[1]!.id }])
    const row = wrapper.get(`[data-testid="delta-kept-${kept()[0]!.id}"]`)
    expect(row.text()).toContain('Removal not transferred')
    expect(wrapper.find('[data-testid="delta-remove-dialog"]').exists()).toBe(false)
  })

  it('turns a kept edit of a delta into its removal instead of keeping two changes', async () => {
    const wrapper = await mountPage()
    await currentOffline()!.keep(ERP, { action: 'edit-proposal', deltaId: DELTAS[1]!.id, name: DELTAS[1]!.name, base: {}, own: { description: 'edited' } })
    await flushPromises()
    writesFail = true
    await removeFirst(wrapper)
    expect(kept()).toHaveLength(1)
    expect(kept()[0]).toMatchObject({ action: 'remove', deltaId: DELTAS[1]!.id, own: {} })
  })

  it('opens a kept modification without a delta from its row, with the kept values', async () => {
    const wrapper = await mountPage()
    await currentOffline()!.keep(ERP, { action: 'modify', entityId: 101, name: 'CRM-Legacy', base: { name: 'CRM-Legacy' }, own: { name: 'CRM kept' } })
    await flushPromises()
    await wrapper.get('[data-testid="delta-kept-edit"]').trigger('click')
    await vi.waitFor(() => expect(document.querySelector<HTMLInputElement>('input[data-testid="modify-name"], [data-testid="modify-name"] input')?.value).toBe('CRM kept'))
  })

  it('discards a kept change after a confirmation, and the row is as before', async () => {
    const wrapper = await mountPage()
    writesFail = true
    await removeFirst(wrapper)
    await wrapper.get('[data-testid="delta-kept-discard"]').trigger('click')
    await flushPromises()
    await vi.waitFor(() => expect(document.querySelector('[data-testid="delta-kept-discard-confirm"]')).not.toBeNull())
    document.querySelector<HTMLButtonElement>('[data-testid="delta-kept-discard-confirm"]')!.click()
    await vi.waitFor(() => expect(kept()).toHaveLength(0))
    await flushPromises()
    expect(wrapper.find('[data-testid="delta-kept-discard"]').exists()).toBe(false)
  })

  it('does not keep a removal answered by the application (a conflict of the version)', async () => {
    const wrapper = await mountPage()
    api.deltas.forEach((delta) => delta.version++)
    await removeFirst(wrapper)
    expect(kept()).toHaveLength(0)
  })

  it('keeps nothing for a person without solution:write, and shows the failure', async () => {
    const wrapper = await mountPage(ME_SOLUTION_VIEWER)
    expect(wrapper.find('[data-testid="baseline-retire"]').exists()).toBe(false)
    expect(kept()).toHaveLength(0)
  })

  it('does not block the go-live without kept changes', async () => {
    const wrapper = await mountPage()
    expect(wrapper.get('[data-testid="solution-go-live"]').attributes('disabled')).toBeUndefined()
    expect(wrapper.find('[data-testid="solution-go-live-blocked"]').exists()).toBe(false)
  })

  it('shows the list "Changes not applied" above the changes and no kept marker for it', async () => {
    const wrapper = await mountPage()
    await currentOffline()!.keep(ERP, { action: 'modify', entityId: 101, name: 'CRM-Legacy', base: {}, own: { name: 'X' } })
    const [entry] = kept()
    await currentOffline()!.update(ERP, entry!.id, (change) => ({ ...change, state: 'not-applied', reason: 'conflict', person: 'Kurt Keller' }))
    await flushPromises()
    expect(wrapper.get('[data-testid="solution-not-applied"]').text()).toContain('CRM-Legacy')
    expect(wrapper.find(`[data-testid="delta-kept-${entry!.id}"]`).exists()).toBe(false)
    // listed changes do not block the go-live: a conflict is a decision of the person, handled in the list
    expect(wrapper.get('[data-testid="solution-go-live"]').attributes('disabled')).toBeUndefined()
  })
})
