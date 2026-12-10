import ui from '@nuxt/ui/vue-plugin'
import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import { HISTORY_IDS, crmState, historyApi, restoredVersions } from '../../../test/history'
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
})
