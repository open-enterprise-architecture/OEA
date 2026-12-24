import ui from '@nuxt/ui/vue-plugin'
import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import { CRM_VERSIONS, HISTORY_IDS, crmState, historyApi, restoredVersions } from '../../../test/history'
import { testRouter } from '../../../test/router'
import { workHistoryReader } from '../api/history'
import EntityHistoryView from './EntityHistoryView.vue'

// design D3 of us-071-portal-entity-lineage-history: the timeline with an injected reader and the switch for the actions
enableAutoUnmount(afterEach)

const issue = {
  id: '0e000000-0000-4000-8000-000000000001',
  field: 'fd000000-0000-4000-8000-000000000009',
  label: 'Contact',
  kind: 'mandatory-missing' as const,
  solutionId: '5d000000-0000-4000-8000-000000000001',
  solutionName: 'CRM Renewal',
}

async function view(props: { actions: boolean; canRestore?: boolean }) {
  const api = historyApi({ entities: { [HISTORY_IDS.crm]: { name: 'CRM System', versions: restoredVersions(), state: crmState, openIssues: [issue] } } })
  const router = testRouter()
  const wrapper = mount(EntityHistoryView, {
    props: { entityId: HISTORY_IDS.crm, reader: workHistoryReader(api.fetch), ...props },
    global: { plugins: [ui, router] },
  })
  await flushPromises()
  return wrapper
}

describe('EntityHistoryView', () => {
  it('offers the restore, the partial restore and names the open issues with the actions and the permission', async () => {
    const wrapper = await view({ actions: true, canRestore: true })
    expect(wrapper.find('[data-testid="history-restore-3"]').exists()).toBe(true)
    expect(wrapper.find('[data-testid="history-partial-restore-3"]').exists()).toBe(true)
    // the current version has none
    expect(wrapper.find('[data-testid="history-restore-6"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="history-open-issues"]').exists()).toBe(true)
    await wrapper.get('[data-testid="history-restore-3"]').trigger('click')
    await wrapper.get('[data-testid="history-partial-restore-4"]').trigger('click')
    expect(wrapper.emitted('restore')).toEqual([[3]])
    expect(wrapper.emitted('partialRestore')).toEqual([[4]])
    expect(wrapper.emitted('loaded')).toHaveLength(1)
  })

  it('offers no restore with the actions but without the permission', async () => {
    const wrapper = await view({ actions: true, canRestore: false })
    expect(wrapper.find('[data-testid="history-restore-3"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="history-partial-restore-3"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="history-open-issues"]').exists()).toBe(true)
  })

  it.each([true, false])('is read-only without the actions, also with the permission (%s)', async (canRestore) => {
    const wrapper = await view({ actions: false, canRestore })
    expect(wrapper.find('[data-testid="history-restore-3"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="history-partial-restore-3"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="history-open-issues"]').exists()).toBe(false)
    expect(wrapper.text()).not.toContain('CRM Renewal')
    // the markers of restored versions stay
    expect(wrapper.get('[data-testid="history-restored-from-6"]').text()).toBe('Restored from v3')
    expect(wrapper.get('[data-testid="history-reason-6"]').text()).toContain('Wrong lifecycle status reverted')
  })

  it('reloads on request and keeps the model of the filter local without a parent', async () => {
    const wrapper = await view({ actions: false })
    await wrapper.get('[data-testid="history-from"]').setValue('2026-11-02')
    await flushPromises()
    expect((wrapper.get('[data-testid="history-from"]').element as HTMLInputElement).value).toBe('2026-11-02')
    await (wrapper.vm as unknown as { reload: () => Promise<void> }).reload()
    expect(wrapper.emitted('loaded')!.length).toBeGreaterThan(1)
  })

  // spec diagram/diagram-co-editing "History of an entity groups session versions" (US-162; design D7)
  it('shows the versions of one diagram session as one entry that expands to the single versions', async () => {
    const group = { id: 9, versionCount: 3, diagramId: 'd1000000-0000-4000-8000-000000000001', diagramName: 'CRM migration' }
    const versions = CRM_VERSIONS.map((version) => (version.version >= 3 && version.version <= 5 ? { ...version, sessionGroup: group } : version))
    const api = historyApi({ entities: { [HISTORY_IDS.crm]: { name: 'CRM System', versions, state: crmState, openIssues: [] } } })
    const wrapper = mount(EntityHistoryView, {
      props: { entityId: HISTORY_IDS.crm, reader: workHistoryReader(api.fetch), actions: true, canRestore: true },
      global: { plugins: [ui, testRouter()] },
    })
    await flushPromises()
    expect(wrapper.get('[data-testid="history-group-9"]').text()).toContain('One of 3 versions from one editing session in the diagram "CRM migration"')
    // the newest of the group is shown, the other two are hidden until "Show all"
    const visible = (number: number) => (wrapper.get(`[data-testid="history-version-${number}"]`).element.closest('li') as HTMLElement).style.display !== 'none'
    expect([visible(5), visible(4), visible(3)]).toEqual([true, false, false])
    await wrapper.get('[data-testid="history-group-toggle-9"]').trigger('click')
    expect([visible(5), visible(4), visible(3)]).toEqual([true, true, true])
    // the single versions can still be restored
    expect(wrapper.find('[data-testid="history-restore-4"]').exists()).toBe(true)
  })

  it('shows no group line for a version without a session or for a group of one', async () => {
    const wrapper = await view({ actions: true, canRestore: true })
    expect(wrapper.find('[data-testid^="history-group-"]').exists()).toBe(false)
  })

  // design D6 of us-170-main-window: the layout of the portal tab stays, and it calls only what it called before
  it('keeps the timeline layout without a second column and reads no state before it is asked for', async () => {
    const api = historyApi({ entities: { [HISTORY_IDS.crm]: { name: 'CRM System', versions: CRM_VERSIONS, state: crmState } } })
    const wrapper = mount(EntityHistoryView, {
      props: { entityId: HISTORY_IDS.crm, reader: workHistoryReader(api.fetch), actions: false },
      global: { plugins: [ui, testRouter()] },
    })
    await flushPromises()
    expect(wrapper.find('[data-testid="history-frame"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="history-state-region"]').exists()).toBe(false)
    expect(api.states).toEqual([])
    expect(api.diffs).toEqual([])
    // a click on an entry selects nothing and reads nothing
    await wrapper.get('[data-testid="history-version-3"]').trigger('click')
    await flushPromises()
    expect(api.states).toEqual([])
    expect(wrapper.find('[data-testid="history-version-3"]').attributes('aria-current')).toBeUndefined()
    // "Show complete state" reads it once, as before
    await wrapper.get('[data-testid="history-toggle-3"]').trigger('click')
    await wrapper.get('[data-testid="history-show-state-3"]').trigger('click')
    await flushPromises()
    expect(api.states).toEqual([3])
    expect(api.diffs).toEqual(['from=2&to=3'])
    expect(wrapper.emitted('update:selectedVersion')).toBeUndefined()
  })

  it('reads the state of the shown version once in the two-column layout and not for a filter without versions', async () => {
    const api = historyApi({ entities: { [HISTORY_IDS.crm]: { name: 'CRM System', versions: CRM_VERSIONS, state: crmState } } })
    const wrapper = mount(EntityHistoryView, {
      props: { entityId: HISTORY_IDS.crm, reader: workHistoryReader(api.fetch), actions: false, layout: 'split' },
      global: { plugins: [ui, testRouter()] },
    })
    await flushPromises()
    expect(wrapper.find('[data-testid="history-frame"]').exists()).toBe(true)
    expect(api.states).toEqual([5])
    expect(wrapper.find('[data-testid="history-show-state-5"]').exists()).toBe(false)
  })
})
