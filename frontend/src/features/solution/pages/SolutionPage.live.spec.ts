import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { emitLive } from '../../../shared/live/live'
import { testRouter } from '../../../test/router'
import { ME_SOLUTION_ARCHITECT, ME_SOLUTION_VIEWER, MODIFIED_ERP, solutionApi } from '../../../test/solutions'
import SolutionPage from './SolutionPage.vue'

// spec platform/event-stream and solution/solution-overview: the page reads the deltas again on a hint for its solution (US-168 AC2, AC4; design D5)
const ERP = '5d000000-0000-4000-8000-000000000002'

async function mountPage(me: unknown = ME_SOLUTION_ARCHITECT) {
  const router = testRouter()
  await router.push(`/solutions/${ERP}`)
  const api = solutionApi({ me, deltas: [structuredClone(MODIFIED_ERP)] })
  const wrapper = mount(SolutionPage, { props: { id: ERP, fetchFn: api.fetch }, global: { plugins: [ui, router] }, attachTo: document.body })
  await flushPromises()
  return Object.assign(wrapper, { api })
}

// real timers: the waits of the view apply
const WAIT = { timeout: 8000, interval: 20 }

async function settle() {
  await new Promise((resolve) => setTimeout(resolve, 20))
  await flushPromises()
}

async function hint(solutions: string[], all = false) {
  emitLive({ type: 'changes', entities: [], catalogs: [], dashboards: [], solutions, all })
  await settle()
}

describe('the page "Solution" on hints', () => {
  beforeEach(() => {
    vi.spyOn(Math, 'random').mockReturnValue(0)
  })
  afterEach(() => {
    vi.restoreAllMocks()
    document.body.innerHTML = ''
  })

  it('reads the deltas again for a hint naming the solution', async () => {
    const wrapper = await mountPage()
    const before = wrapper.api.deltaQueries.length
    await hint([ERP])
    expect(wrapper.api.deltaQueries.length).toBe(before + 1)
    wrapper.unmount()
  })

  it('reads again for "all" and not for another solution', async () => {
    const wrapper = await mountPage()
    const before = wrapper.api.deltaQueries.length
    await hint(['5d000000-0000-4000-8000-0000000000ff'])
    expect(wrapper.api.deltaQueries.length).toBe(before)
    await hint([], true)
    expect(wrapper.api.deltaQueries.length).toBe(before + 1)
    wrapper.unmount()
  })

  it('waits while the dialog "Modify entity" is open and reads once when it closes', async () => {
    const wrapper = await mountPage()
    wrapper.findComponent({ name: 'SolutionDeltas' }).vm.$emit('edit', structuredClone(MODIFIED_ERP))
    await flushPromises()
    expect(document.body.querySelector('[data-testid="modify-dialog"]')).not.toBeNull()
    const before = wrapper.api.deltaQueries.length
    await hint([ERP])
    await hint([ERP])
    expect(wrapper.api.deltaQueries.length).toBe(before)
    wrapper.findComponent({ name: 'SolutionModifyDialog' }).vm.$emit('cancel')
    await new Promise((resolve) => setTimeout(resolve, 20))
    await flushPromises()
    expect(wrapper.api.deltaQueries.length).toBe(before + 1)
    wrapper.unmount()
  })

  it('reads again for an entity the page shows, e.g. after the go-live of another solution, and not for another one', async () => {
    const wrapper = await mountPage()
    const before = wrapper.api.deltaQueries.length
    const landscape = wrapper.api.landscapeQueries.length
    emitLive({ type: 'changes', entities: [{ id: 999_999, metatypeId: 'm' }], catalogs: [], dashboards: [], solutions: [], all: false })
    await settle()
    expect(wrapper.api.deltaQueries.length).toBe(before)
    emitLive({ type: 'changes', entities: [{ id: 102, metatypeId: 'm' }], catalogs: [], dashboards: [], solutions: [], all: false })
    await settle()
    expect(wrapper.api.deltaQueries.length).toBe(before + 1)
    expect(wrapper.api.landscapeQueries.length).toBe(landscape + 1)
    wrapper.unmount()
  })

  it.each([{ type: 'metamodel_updated' }, { type: 'access_changed' }])('reads again for %o', async (event) => {
    const wrapper = await mountPage()
    const before = wrapper.api.deltaQueries.length
    emitLive(event as never)
    await settle()
    expect(wrapper.api.deltaQueries.length).toBe(before + 1)
    wrapper.unmount()
  })

  it('keeps the search of the baseline and as many deltas as were shown, and tints only a new one', async () => {
    const wrapper = await mountPage()
    const search = wrapper.get('[data-testid="baseline-search"]')
    const field = search.element.tagName === 'INPUT' ? search : search.get('input')
    await field.setValue('ERP')
    await vi.waitFor(() => expect(wrapper.api.landscapeQueries.at(-1)!.get('q')).toBe('ERP'), WAIT)
    for (let i = 0; i < 60; i++) {
      wrapper.api.deltas.push({ ...structuredClone(MODIFIED_ERP), id: `ae000000-0000-4000-8000-0000000010${String(i).padStart(2, '0')}`, entityId: 2000 + i, name: `App ${String(i).padStart(2, '0')}` })
    }
    const list = () => wrapper.findComponent({ name: 'SolutionDeltas' })
    await hint([ERP])
    await vi.waitFor(() => expect(list().props('deltas')).toHaveLength(50), WAIT)
    list().vm.$emit('more')
    await vi.waitFor(() => expect(list().props('deltas')).toHaveLength(61), WAIT)
    // the original delta was there from the start and "App 59" came with "Load more": neither is tinted
    const untouched = (list().props('deltas') as { id: string }[]).at(-2)!.id
    const tinted = () => list().props('highlighted') as Set<string>
    expect([tinted().has(MODIFIED_ERP.id), tinted().has(untouched)]).toEqual([false, false])
    wrapper.api.deltas[0]!.version += 1
    const queries = wrapper.api.landscapeQueries.length
    // the next read follows after the cycle of 2 s
    await hint([ERP])
    await vi.waitFor(() => expect(tinted().has(MODIFIED_ERP.id)).toBe(true), WAIT)
    expect(tinted().has(untouched)).toBe(false)
    expect(list().props('deltas')).toHaveLength(61)
    await vi.waitFor(() => expect(wrapper.api.landscapeQueries.length).toBe(queries + 1), WAIT)
    expect((field.element as HTMLInputElement).value).toBe('ERP')
    expect(wrapper.api.landscapeQueries.at(-1)!.get('q')).toBe('ERP')
    wrapper.unmount()
  }, 20_000)

  it('does not read for a person who may not read entities', async () => {
    const wrapper = await mountPage({ ...(ME_SOLUTION_VIEWER as object), permissions: [] })
    const before = wrapper.api.deltaQueries.length
    await hint([ERP])
    expect(wrapper.api.deltaQueries.length).toBe(before)
    wrapper.unmount()
  })
})
