import ui from '@nuxt/ui/vue-plugin'
import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'
import { documentTransfer, resetDocumentTransfer } from '../features/documentation/offline/runner'
import { session } from '../shared/state/session'
import { ME_SOLUTION_ARCHITECT } from '../test/solutions'
import DocumentOfflineStatus from './DocumentOfflineStatus.vue'
import OfflineStatus from './OfflineStatus.vue'

enableAutoUnmount(afterEach)

// spec documentation-co-editing "Display of kept chapters" (US-179 AC6, design D6 of us-179-offline-document-text): text, one line each, one polite region

beforeEach(() => {
  resetDocumentTransfer()
  session.me = ME_SOLUTION_ARCHITECT as unknown as typeof session.me
})
afterEach(() => {
  resetDocumentTransfer()
  session.me = undefined
})

async function show(component: typeof DocumentOfflineStatus | typeof OfflineStatus = DocumentOfflineStatus) {
  const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/:p(.*)*', component: { template: '<div />' } }] })
  const wrapper = mount(component, { global: { plugins: [ui, router] } })
  await flushPromises()
  return wrapper
}
const line = (wrapper: Awaited<ReturnType<typeof show>>, id: string) => wrapper.find(`[data-testid="document-offline-${id}"]`)

describe('DocumentOfflineStatus', () => {
  it('shows nothing when nothing is kept', async () => {
    expect((await show()).find('[data-testid="document-offline-status"]').exists()).toBe(false)
  })

  it.each([
    [1, 'Offline – 1 chapter kept on this device'],
    [3, 'Offline – 3 chapters kept on this device'],
  ])('says in words for %i chapters waiting: %s', async (count, text) => {
    documentTransfer.waiting = count
    const wrapper = await show()
    expect(line(wrapper, 'waiting').text()).toBe(text)
    expect(wrapper.get('[role="status"]').attributes('aria-live')).toBe('polite')
  })

  it('says "Session ended" with "Log in again" while chapters wait for a login', async () => {
    documentTransfer.waiting = 2
    documentTransfer.sessionEnded = true
    const wrapper = await show()
    expect(line(wrapper, 'session-ended').text()).toBe('Session ended – 2 chapters kept on this device')
    expect(wrapper.find('[data-testid="document-offline-login"]').text()).toBe('Log in again')
    expect(wrapper.find('[data-testid="document-offline-dismiss"]').exists()).toBe(false)
  })

  it('says "Session ended" also when the session is gone, and nothing when no chapter waits (after a logout)', async () => {
    documentTransfer.waiting = 2
    session.me = undefined
    expect(line(await show(), 'session-ended').text()).toBe('Session ended – 2 chapters kept on this device')
    documentTransfer.waiting = 0
    documentTransfer.notApplied = 1
    expect((await show()).find('[data-testid="document-offline-status"]').exists()).toBe(false)
  })

  it('says "merging" instead of the waiting chapters', async () => {
    documentTransfer.waiting = 2
    documentTransfer.merging = true
    const wrapper = await show()
    expect(line(wrapper, 'merging').text()).toBe('Merging kept chapters…')
    expect(line(wrapper, 'waiting').exists()).toBe(false)
  })

  it('names the merged chapters and the texts not applied, with the link to their list, one line each', async () => {
    documentTransfer.transferred = 2
    documentTransfer.notApplied = 1
    const wrapper = await show()
    expect(line(wrapper, 'transferred').text()).toBe('2 chapters merged')
    expect(line(wrapper, 'not-applied').text()).toBe('1 text not applied')
    expect(wrapper.get('[data-testid="document-offline-link"]').attributes('href')).toBe('/documentation/kept-texts')
    expect(wrapper.findAll('p')).toHaveLength(2)
  })

  it('names the deleted records with their number and the reason, and the unreadable ones', async () => {
    documentTransfer.withdrawn = { count: 2, reason: 'permission' }
    documentTransfer.unreadable = 1
    const wrapper = await show()
    expect(line(wrapper, 'withdrawn').text()).toContain('2 kept chapters deleted, because you may no longer change this kind of document.')
    expect(line(wrapper, 'unreadable').text()).toContain('1 kept chapter could not be read')
  })

  it('can be closed once only news is left, and keeps what is still to do', async () => {
    documentTransfer.transferred = 1
    const wrapper = await show()
    await wrapper.get('[data-testid="document-offline-dismiss"]').trigger('click')
    expect(wrapper.find('[data-testid="document-offline-status"]').exists()).toBe(false)
    documentTransfer.notApplied = 1
    const again = await show()
    expect(again.find('[data-testid="document-offline-dismiss"]').exists()).toBe(false)
  })
})

describe('OfflineStatus', () => {
  it('has one polite live region around the status of the solutions and of the chapters', async () => {
    documentTransfer.waiting = 1
    const wrapper = await show(OfflineStatus)
    expect(wrapper.findAll('[role="status"]')).toHaveLength(1)
    expect(wrapper.get('[role="status"]').attributes('aria-live')).toBe('polite')
    expect(wrapper.get('[role="status"]').text()).toContain('1 chapter kept on this device')
  })
})
