import ui from '@nuxt/ui/vue-plugin'
import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { IDBFactory } from 'fake-indexeddb'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'
import { currentOffline, knownSolutions, resetSolutionOffline } from '../features/solution/offline/host'
import { mergeStatus } from '../features/solution/offline/runner'
import { createSolutionStore, useSolutionStore } from '../features/solution/offline/solutionStore'
import { session } from '../shared/state/session'
import { ME_SOLUTION_ARCHITECT } from '../test/solutions'
import SolutionOfflineStatus from './SolutionOfflineStatus.vue'

enableAutoUnmount(afterEach)

// spec solution/solution-offline "Display of kept changes" (US-169 AC6; design D6): the status in the main window is text, a polite live region

const A = '5d000000-0000-4000-8000-000000000002'
const B = '5d000000-0000-4000-8000-000000000003'

beforeEach(() => {
  useSolutionStore(createSolutionStore({ idb: new IDBFactory() }))
  session.me = ME_SOLUTION_ARCHITECT as unknown as typeof session.me
})

afterEach(() => {
  resetSolutionOffline()
  useSolutionStore(undefined)
  session.me = undefined
})

async function show() {
  const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/:p(.*)*', component: { template: '<div />' } }] })
  const wrapper = mount(SolutionOfflineStatus, { global: { plugins: [ui, router] } })
  await flushPromises()
  return wrapper
}

async function keep(solutionId: string, count: number) {
  for (let index = 0; index < count; index++) await currentOffline()!.keep(solutionId, { action: 'retire', entityId: index + 1, name: 'n', base: {}, own: {} })
}

describe('SolutionOfflineStatus', () => {
  it('shows nothing without kept changes', async () => {
    expect((await show()).find('[data-testid="solution-offline-status"]').exists()).toBe(false)
  })

  it.each([
    [1, 'Offline – 1 change kept on this device'],
    [3, 'Offline – 3 changes kept on this device'],
  ])('says in words for %i kept changes: %s', async (count, text) => {
    await currentOffline()!.start()
    await keep(A, count)
    const wrapper = await show()
    expect(wrapper.get('[role="status"]').attributes('aria-live')).toBe('polite')
    expect(wrapper.get('[data-testid="solution-offline-text"]').text()).toBe(text)
  })

  it('links the solutions that hold kept changes, by name where it is known', async () => {
    knownSolutions[A] = { name: 'Cloud migration', completed: false }
    await keep(A, 1)
    await keep(B, 1)
    const wrapper = await show()
    expect(wrapper.get(`[data-testid="solution-offline-link-${A}"]`).text()).toContain('Cloud migration')
    expect(wrapper.get(`[data-testid="solution-offline-link-${B}"]`).text()).not.toBe('')
  })

  it('says "Merging" while the merge runs, and the result afterwards in words, with a close button', async () => {
    mergeStatus.merging = true
    expect((await show()).get('[data-testid="solution-offline-text"]').text()).toBe('Merging…')
    mergeStatus.merging = false
    mergeStatus.saved = 2
    await flushPromises()
    const wrapper = await show()
    expect(wrapper.get('[data-testid="solution-offline-text"]').text()).toContain('2')
    await wrapper.get('[data-testid="solution-offline-dismiss"]').trigger('click')
    expect(wrapper.find('[data-testid="solution-offline-status"]').exists()).toBe(false)
  })

  it('names the ended session and offers to log in again', async () => {
    await keep(A, 2)
    mergeStatus.sessionEnded = true
    const wrapper = await show()
    expect(wrapper.get('[data-testid="solution-offline-text"]').text()).toContain('Session ended')
    expect(wrapper.get('[data-testid="solution-offline-login"]').text()).toBe('Log in again')
  })

  it('says how many changes were deleted when access was withdrawn, and that a change is only held in memory', async () => {
    mergeStatus.withdrawn = { count: 2, reason: 'permission' }
    const wrapper = await show()
    expect(wrapper.get('[data-testid="solution-offline-withdrawn"]').text()).toContain('2')
    mergeStatus.withdrawn = undefined
    await keep(A, 1)
    currentOffline()!.state.memoryOnly = true
    await flushPromises()
    expect((await show()).get('[data-testid="solution-offline-memory"]').text()).not.toBe('')
  })

  it('says that a change was deleted because it could not be read', async () => {
    currentOffline()!.state.unreadable = 1
    expect((await show()).get('[data-testid="solution-offline-unreadable"]').text()).not.toBe('')
  })

  it('stays after the session ended, with "Log in again", and shows nothing after a logout', async () => {
    await keep(A, 1)
    const wrapper = await show()
    session.me = undefined
    await flushPromises()
    expect(wrapper.get('[data-testid="solution-offline-text"]').text()).toContain('Session ended')
    expect(wrapper.find('[data-testid="solution-offline-login"]').exists()).toBe(true)
    resetSolutionOffline()
    expect((await show()).find('[data-testid="solution-offline-status"]').exists()).toBe(false)
  })
})
