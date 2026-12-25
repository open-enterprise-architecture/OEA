import ui from '@nuxt/ui/vue-plugin'
import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { IDBFactory } from 'fake-indexeddb'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { session } from '../../../shared/state/session'
import { ME_SOLUTION_ARCHITECT, solutionApi } from '../../../test/solutions'
import type { KeptChange } from '../offline/changes'
import { currentOffline, resetSolutionOffline } from '../offline/host'
import { createSolutionStore, useSolutionStore } from '../offline/solutionStore'
import SolutionNotApplied from './SolutionNotApplied.vue'

enableAutoUnmount(afterEach)

// spec solution/solution-offline "Changes not applied in a solution" (US-169 AC3, AC4; design D5)

const SOLUTION = '5d000000-0000-4000-8000-000000000002'

beforeEach(() => {
  useSolutionStore(createSolutionStore({ idb: new IDBFactory() }))
  session.me = ME_SOLUTION_ARCHITECT as unknown as typeof session.me
})

afterEach(() => {
  resetSolutionOffline()
  useSolutionStore(undefined)
  session.me = undefined
})

async function listed(change: Partial<KeptChange>, count = 1) {
  const offline = currentOffline()!
  for (let index = 0; index < count; index++) {
    await offline.keep(SOLUTION, { action: 'modify', entityId: 100 + index, name: `Entity ${index}`, labels: { description: 'Description' }, base: {}, own: { description: `Mine ${index}` } })
  }
  for (const entry of offline.changesOf(SOLUTION)) {
    await offline.update(SOLUTION, entry.id, (current) => ({ ...current, state: 'not-applied', reason: 'conflict', person: 'Kurt Keller', ...change }))
  }
}

async function list() {
  const wrapper = mount(SolutionNotApplied, { props: { solutionId: SOLUTION, fetchFn: solutionApi({}).fetch }, attachTo: document.body, global: { plugins: [ui] } })
  await flushPromises()
  return wrapper
}

describe('SolutionNotApplied', () => {
  it('shows nothing without entries, and not the kept changes', async () => {
    const offline = currentOffline()!
    await offline.keep(SOLUTION, { action: 'modify', entityId: 1, name: 'x', base: {}, own: { name: 'y' } })
    expect((await list()).find('[data-testid="solution-not-applied"]').exists()).toBe(false)
  })

  it('lists each entry with entity, reason with the person, own and current value, and the title with the count', async () => {
    await listed({ conflicts: [{ key: 'description', mine: 'Mine 0', theirs: 'Theirs', person: 'Kurt Keller' }] }, 2)
    const wrapper = await list()
    expect(wrapper.get('[data-testid="solution-not-applied-title"]').text()).toBe('Changes not applied (2)')
    const [entry] = currentOffline()!.changesOf(SOLUTION)
    expect(wrapper.get(`[data-testid="not-applied-reason-${entry!.id}"]`).text()).toContain('Kurt Keller')
    expect(wrapper.get(`[data-testid="not-applied-line-${entry!.id}-0"]`).text()).toBe('Description: yours “Mine 0”, now “Theirs”')
  })

  it('shows the title for one entry in the singular', async () => {
    await listed({}, 1)
    expect((await list()).get('[data-testid="solution-not-applied-title"]').text()).toBe('Changes not applied (1)')
  })

  it('names no current value that was not readable', async () => {
    await listed({ conflicts: [{ key: 'description', mine: 'Mine 0' }] })
    const [entry] = currentOffline()!.changesOf(SOLUTION)
    expect((await list()).get(`[data-testid="not-applied-line-${entry!.id}-0"]`).text()).toBe('Description: yours “Mine 0”')
  })

  it.each([
    ['conflict', 'modify', ['apply', 'discard']],
    ['exists', 'propose', ['edit', 'discard']],
    ['rejected', 'modify', ['apply', 'edit', 'discard']],
    ['completed', 'modify', ['discard']],
  ] as const)('offers for %s of %s the actions %j', async (reason, action, offered) => {
    await listed({ reason, action })
    const [entry] = currentOffline()!.changesOf(SOLUTION)
    const wrapper = await list()
    const present = ['apply', 'edit', 'discard'].filter((name) => wrapper.find(`[data-testid="not-applied-${name}-${entry!.id}"]`).exists())
    expect(present).toEqual(offered)
  })

  it('discards an entry after asking nothing more, announces it and puts the focus on the heading', async () => {
    await listed({}, 2)
    const [entry] = currentOffline()!.changesOf(SOLUTION)
    const wrapper = await list()
    await wrapper.get(`[data-testid="not-applied-discard-${entry!.id}"]`).trigger('click')
    await vi.waitFor(() => expect(currentOffline()!.changesOf(SOLUTION)).toHaveLength(1))
    await vi.waitFor(() => expect(wrapper.get('[data-testid="solution-not-applied-announcement"]').text()).toContain('Entity 0'))
    await flushPromises()
    expect(document.activeElement).toBe(wrapper.get('[data-testid="solution-not-applied-title"]').element)
    expect(wrapper.emitted('changed')).toHaveLength(1)
  })

  it('hands an entry to the dialog on Edit', async () => {
    await listed({ reason: 'rejected' })
    const [entry] = currentOffline()!.changesOf(SOLUTION)
    const wrapper = await list()
    await wrapper.get(`[data-testid="not-applied-edit-${entry!.id}"]`).trigger('click')
    expect(wrapper.emitted('edit')?.[0]?.[0]).toMatchObject({ id: entry!.id })
  })

  it('has accessible names with the entity on every action', async () => {
    await listed({ reason: 'rejected' })
    const [entry] = currentOffline()!.changesOf(SOLUTION)
    const wrapper = await list()
    for (const name of ['apply', 'edit', 'discard']) expect(wrapper.get(`[data-testid="not-applied-${name}-${entry!.id}"]`).attributes('aria-label')).toContain('Entity 0')
  })
})
