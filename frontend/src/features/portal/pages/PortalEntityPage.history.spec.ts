import ui from '@nuxt/ui/vue-plugin'
import { enableAutoUnmount, flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { flowDetails, SAP, SAP_TO_DWH } from '../../../test/entityDetails'
import { CRM_VERSIONS, HISTORY_IDS, ME_RESTORER, MICHAEL, crmState, manyVersions, restoredVersions } from '../../../test/history'
import { portalHistoryLineageApi } from '../../../test/portal'
import { testRouter } from '../../../test/router'
import { detailsState } from '../../../shared/state/entityDetails'
import { session } from '../../../shared/state/session'
import PortalEntityPage from './PortalEntityPage.vue'

// spec portal/portal-entity-lineage-history "Tab History of the portal view": the timeline of SCR-026 read-only, the filters and
// the expanded version in the URL, only portal operations
enableAutoUnmount(afterEach)

const mounted: VueWrapper[] = []
const ENTITY = { [SAP]: { name: 'SAP ERP', versions: restoredVersions(), state: crmState } }

async function mountPage(fetchFn: typeof fetch, query = '?tab=history', id: string | number = SAP) {
  const router = testRouter()
  await router.push(`/portal/entities/${id}${query}`)
  const wrapper = mount(PortalEntityPage, { props: { id: String(id), fetchFn }, global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  await flushPromises()
  return { wrapper, router }
}

async function selectTab(label: string) {
  const trigger = [...document.querySelectorAll<HTMLElement>('[role="tab"]')].find((element) => element.textContent?.trim() === label)
  expect(trigger, label).toBeDefined()
  trigger!.dispatchEvent(new MouseEvent('mousedown', { bubbles: true, button: 0 }))
  trigger!.click()
  trigger!.focus()
  await flushPromises()
}

const tabs = () => [...document.querySelectorAll('[role="tab"]')].map((element) => element.textContent?.trim())
const versions = (wrapper: VueWrapper) => wrapper.findAll('[data-testid^="history-version-"]').map((article) => Number(article.attributes('data-testid')!.replace('history-version-', '')))

beforeEach(() => {
  session.me = undefined
  session.loaded = false
  detailsState.stack = []
})
afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
})

describe('PortalEntityPage, tab "History"', () => {
  it('is offered for an element and for a connection', async () => {
    const element = await mountPage(portalHistoryLineageApi({ history: { entities: ENTITY } }), '')
    expect(tabs()).toEqual(['Overview', 'Connections', 'History', 'Lineage'])
    element.wrapper.unmount()
    const flow = await mountPage(portalHistoryLineageApi({ details: { [SAP_TO_DWH]: flowDetails() } }), '', SAP_TO_DWH)
    expect(tabs()).toEqual(['Overview', 'Connections', 'History'])
    // a requested "Lineage" of a connection shows the overview
    flow.wrapper.unmount()
    const requested = await mountPage(portalHistoryLineageApi({ details: { [SAP_TO_DWH]: flowDetails() } }), '?tab=lineage', SAP_TO_DWH)
    expect(requested.wrapper.find('[data-testid="portal-entity-overview"]').exists()).toBe(true)
  })

  it('shows the versions newest first read-only, with the restore marker and the reason as text', async () => {
    const recorded: string[] = []
    const { wrapper } = await mountPage(portalHistoryLineageApi({ history: { entities: ENTITY }, recorded }))
    expect(versions(wrapper)).toEqual([6, 5, 4, 3, 2, 1])
    expect(wrapper.get('[data-testid="history-restored-from-6"]').text()).toBe('Restored from v3')
    expect(wrapper.get('[data-testid="history-reason-6"]').text()).toBe('Reason: Wrong lifecycle status reverted')
    expect(wrapper.get('[data-testid="history-version-4"] [data-testid="history-actor"]').text()).toBe('Michael')
    expect(wrapper.get(`[data-testid="history-change-${HISTORY_IDS.cost}"] [data-testid="history-restricted"]`).text()).toContain('Restricted')
    // no restore, no partial restore, no solution links
    expect(wrapper.findAll('[data-testid^="history-restore-"]').filter((element) => /^history-restore-\d+$/.test(element.attributes('data-testid')!))).toHaveLength(0)
    expect(wrapper.findAll('[data-testid^="history-partial-restore-"]')).toHaveLength(0)
    const buttons = wrapper.findAll('button').map((button) => button.text())
    expect(buttons.some((text) => /restore/i.test(text) && !/^Restored/.test(text))).toBe(false)
    expect(recorded.filter((path) => path.includes('/history'))).toEqual([`/api/v1/portal/entities/${SAP}/history?pageSize=50`])
  })

  it('offers no restore and shows no open issues even for a reader who may restore and an answer that names an issue', async () => {
    const issue = {
      id: '0e000000-0000-4000-8000-000000000001',
      field: 'fd000000-0000-4000-8000-000000000009',
      label: 'Contact',
      kind: 'mandatory-missing' as const,
      solutionId: '5d000000-0000-4000-8000-000000000001',
      solutionName: 'CRM Renewal',
    }
    const { wrapper } = await mountPage(
      portalHistoryLineageApi({ me: ME_RESTORER, history: { me: ME_RESTORER, entities: { [SAP]: { name: 'SAP ERP', versions: CRM_VERSIONS, state: crmState, openIssues: [issue] } } } }),
    )
    expect(wrapper.find('[data-testid="history-open-issues"]').exists()).toBe(false)
    expect(wrapper.text()).not.toContain('CRM Renewal')
    expect(wrapper.find('[data-testid="history-restore-4"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="history-partial-restore-4"]').exists()).toBe(false)
  })

  it('expands a version to its diff and its state, and compares two versions', async () => {
    const api = portalHistoryLineageApi({ history: { entities: ENTITY } })
    const { wrapper } = await mountPage(api)
    await wrapper.get('[data-testid="history-toggle-3"]').trigger('click')
    await flushPromises()
    expect(api.history.diffs).toEqual(['from=2&to=3'])
    expect(wrapper.find('[data-testid="history-details-3"]').exists()).toBe(true)
    await wrapper.get('[data-testid="history-show-state-3"]').trigger('click')
    await flushPromises()
    expect(api.history.states).toEqual([3])
    await wrapper.get('[data-testid="history-compare"]').trigger('click')
    for (const version of [2, 5]) {
      const root = wrapper.get(`[data-testid="history-select-${version}"]`)
      await (root.attributes('role') === 'checkbox' ? root : root.get('[role="checkbox"]')).trigger('click')
    }
    await flushPromises()
    expect(api.history.diffs.at(-1)).toBe('from=2&to=5')
    expect(wrapper.find('[data-testid="history-compare-panel"]').exists()).toBe(true)
  })

  it('keeps the tab, the filters and the expanded version in the URL', async () => {
    const { wrapper, router } = await mountPage(portalHistoryLineageApi({ history: { entities: ENTITY } }), '')
    await selectTab('History')
    expect(router.currentRoute.value.query.tab).toBe('history')
    await wrapper.get('[data-testid="history-from"]').setValue('2026-11-02')
    await wrapper.get('[data-testid="history-to"]').setValue('2026-11-03')
    wrapper.getComponent({ name: 'Select' }).vm.$emit('update:modelValue', String(MICHAEL.id))
    await flushPromises()
    expect(router.currentRoute.value.query).toMatchObject({ tab: 'history', from: '2026-11-02', to: '2026-11-03', actor: String(MICHAEL.id) })
    await wrapper.get('[data-testid="history-toggle-4"]').trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.query.version).toBe('4')
    // the person "everyone" and an empty day leave the URL
    wrapper.getComponent({ name: 'Select' }).vm.$emit('update:modelValue', '-')
    await flushPromises()
    await wrapper.get('[data-testid="history-from"]').setValue('')
    await flushPromises()
    expect(router.currentRoute.value.query.actor).toBeUndefined()
    expect(router.currentRoute.value.query.from).toBeUndefined()
    expect(router.currentRoute.value.query.to).toBe('2026-11-03')
  })

  it('restores the filters and the expanded version from the URL', async () => {
    const api = portalHistoryLineageApi({ history: { entities: ENTITY } })
    const { wrapper } = await mountPage(api, `?tab=history&actor=${MICHAEL.id}&from=2026-11-02&to=2026-11-02&version=4`)
    const query = api.history.queries[0]!
    expect(query.get('actorId')).toBe(String(MICHAEL.id))
    expect(query.get('from')).toBe(new Date('2026-11-02T00:00:00').toISOString())
    expect(query.get('to')).toBe(new Date('2026-11-02T23:59:59.999').toISOString())
    expect((wrapper.get('[data-testid="history-from"]').element as HTMLInputElement).value).toBe('2026-11-02')
    expect(wrapper.find('[data-testid="history-details-4"]').exists()).toBe(true)
    expect(api.history.diffs).toEqual(['from=3&to=4'])
  })

  it.each([
    ['from=yesterday'],
    ['from=2026-13-01'],
    ['from=2026-02-30'],
    ['to=2026-1-1'],
    ['actor=0'],
    ['actor=-3'],
    ['actor=x'],
    ['actor=1.5'],
    ['version=0'],
    ['version=-1'],
    ['version=x'],
  ])('ignores the invalid value %s in the URL', async (parameter) => {
    const api = portalHistoryLineageApi({ history: { entities: ENTITY } })
    const { wrapper } = await mountPage(api, `?tab=history&${parameter}`)
    const query = api.history.queries[0]!
    expect(query.get('actorId')).toBeNull()
    expect(query.get('from')).toBeNull()
    expect(query.get('to')).toBeNull()
    expect(versions(wrapper)).toHaveLength(6)
    expect(wrapper.find('[data-testid^="history-details-"]').exists()).toBe(false)
  })

  it('accepts the last valid day and the first valid version, and ignores a version the timeline does not hold', async () => {
    const api = portalHistoryLineageApi({ history: { entities: ENTITY } })
    const { wrapper } = await mountPage(api, '?tab=history&to=2026-12-31&version=1')
    expect(api.history.queries[0]!.get('to')).toBe(new Date('2026-12-31T23:59:59.999').toISOString())
    expect(wrapper.find('[data-testid="history-details-1"]').exists()).toBe(true)
    wrapper.unmount()
    const unknown = await mountPage(portalHistoryLineageApi({ history: { entities: ENTITY } }), '?tab=history&version=99')
    expect(unknown.wrapper.find('[data-testid^="history-details-"]').exists()).toBe(false)
  })

  it('removes the parameters of the tab when another tab is selected', async () => {
    const { router } = await mountPage(portalHistoryLineageApi({ history: { entities: ENTITY } }), `?tab=history&actor=${MICHAEL.id}&from=2026-11-02&to=2026-11-03&version=4&direction=upstream&depth=3`)
    await selectTab('Connections')
    expect(router.currentRoute.value.query).toEqual({ tab: 'connections' })
    await selectTab('History')
    expect(router.currentRoute.value.query).toEqual({ tab: 'history' })
  })

  it('shows the paging of a long history with "Load more"', async () => {
    const api = portalHistoryLineageApi({ history: { entities: { [SAP]: { name: 'SAP ERP', versions: manyVersions(51) } } } })
    const { wrapper } = await mountPage(api)
    expect(versions(wrapper)).toHaveLength(50)
    await wrapper.get('[data-testid="history-more"]').trigger('click')
    await flushPromises()
    expect(versions(wrapper).at(-1)).toBe(1)
    expect(api.history.queries.at(-1)!.get('cursor')).toBe('hcursor-1')
  })

  it('shows that the entity is gone for a 404', async () => {
    const { wrapper } = await mountPage(portalHistoryLineageApi({ history: { entities: {} } }))
    expect(wrapper.find('[data-testid="history-not-found"]').exists()).toBe(true)
  })

  it('calls no operation outside /portal, /me and /i18n', async () => {
    const recorded: string[] = []
    const api = portalHistoryLineageApi({ history: { entities: ENTITY }, recorded })
    const { wrapper } = await mountPage(api)
    await wrapper.get('[data-testid="history-toggle-3"]').trigger('click')
    await wrapper.get('[data-testid="history-show-state-3"]').trigger('click')
    await flushPromises()
    expect(recorded.length).toBeGreaterThan(2)
    expect(recorded.filter((path) => !/^\/api\/v1\/(portal\/|me$|i18n)/.test(path))).toEqual([])
  })
})
