import ui from '@nuxt/ui/vue-plugin'
import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { emitLive } from '../../../shared/live/live'
import { clearSelection, select, selectionState } from '../../../shared/state/selection'
import { session } from '../../../shared/state/session'
import { CRM_VERSIONS, crmState, HISTORY_IDS, historyApi, KURT, manyVersions, ME_PORTAL_ONLY, ME_RESTORER, ME_WRITER, MICHAEL, partiallyRestoredVersions, restoredVersions } from '../../../test/history'
import { testRouter } from '../../../test/router'
import EntityHistoryPage from './EntityHistoryPage.vue'
import { fakeTab } from '../../../test/tabTitle'

// a page that stays mounted reacts to every later test and slows it down
enableAutoUnmount(afterEach)

// spec repository/entity-history "Page \"Change history\"", "Paging and empty state of the page"
// and "Opening the history from the catalog" (US-098 AC1–AC3; design D5 of us-098-entity-history),
// and spec repository/entity-versions "Diff and state on the page \"Change history\"" and "Compare
// mode on the page \"Change history\"" (US-099, US-100; design D5 of us-099-version-diff)
// and spec repository/entity-restore "Restore action on the history" and repository/entity-history
// "Restore marker in the history" (US-101, US-102; design D5 of us-101-entity-restore)

async function mountPage(
  options: {
    id?: number
    from?: string
    version?: string
    me?: unknown
    entities?: NonNullable<Parameters<typeof historyApi>[0]>['entities']
    wrap?: (fetchFn: typeof fetch) => typeof fetch
  } = {},
) {
  const router = testRouter()
  const id = options.id ?? HISTORY_IDS.crm
  await router.push({ path: `/entities/${id}/history`, query: { ...(options.from ? { from: options.from } : {}), ...(options.version !== undefined ? { version: options.version } : {}) } })
  const api = historyApi({ me: options.me, entities: options.entities })
  const fetchFn = options.wrap ? options.wrap(api.fetch) : api.fetch
  const wrapper = mount(EntityHistoryPage, { props: { id: String(id), fetchFn }, global: { plugins: [ui, router] } })
  await flushPromises()
  return Object.assign(wrapper, { api, router })
}

function numbers(wrapper: Awaited<ReturnType<typeof mountPage>>): number[] {
  return wrapper.findAll('[data-testid^="history-version-"]').map((article) => Number(article.attributes('data-testid')!.replace('history-version-', '')))
}

describe('EntityHistoryPage', () => {
  beforeEach(() => {
    session.me = undefined
    session.loaded = false
  })

  it('shows the versions newest first, with version 1 as "Created"', async () => {
    const wrapper = await mountPage()
    expect(wrapper.get('[data-testid="history-title"]').text()).toBe('Change history: CRM System')
    expect(numbers(wrapper)).toEqual([5, 4, 3, 2, 1])
    expect(wrapper.get('[data-testid="history-version-1"] h2').text()).toBe('Created')
    expect(wrapper.get('[data-testid="history-version-4"] h2').text()).toBe('Version 4')
    expect(wrapper.get('[data-testid="history-version-4"] [data-testid="history-actor"]').text()).toBe('Michael')
    expect(wrapper.get('[data-testid="history-version-4"] [data-testid="history-change-name"]').text()).toBe('Name')
  })

  it('shows a restricted field with the badge "Restricted" and no value', async () => {
    const wrapper = await mountPage()
    const restricted = wrapper.get(`[data-testid="history-version-4"] [data-testid="history-change-${HISTORY_IDS.cost}"]`)
    expect(restricted.get('[data-testid="history-restricted"]').text()).toBe('Investment Cost · Restricted')
    expect(wrapper.findAll('[data-testid="history-restricted"]')).toHaveLength(1)
  })

  it('filters by person and by period', async () => {
    const wrapper = await mountPage()
    wrapper.getComponent({ name: 'Select' }).vm.$emit('update:modelValue', String(MICHAEL.id))
    await flushPromises()
    expect(wrapper.api.queries.at(-1)!.get('actorId')).toBe(String(MICHAEL.id))
    expect(numbers(wrapper)).toEqual([5, 4, 2])

    await wrapper.get('[data-testid="history-from"]').setValue('2026-11-02')
    await wrapper.get('[data-testid="history-to"]').setValue('2026-11-02')
    await flushPromises()
    const query = wrapper.api.queries.at(-1)!
    expect(query.get('from')).toBe(new Date('2026-11-02T00:00:00').toISOString())
    expect(query.get('to')).toBe(new Date('2026-11-02T23:59:59.999').toISOString())
  })

  it('does not send a period whose start is after its end', async () => {
    const wrapper = await mountPage()
    const before = wrapper.api.queries.length
    await wrapper.get('[data-testid="history-from"]').setValue('2026-11-03')
    await wrapper.get('[data-testid="history-to"]').setValue('2026-11-02')
    await flushPromises()
    expect(wrapper.text()).toContain('The start must not be after the end.')
    // only the change of the start was sent, while the end was still empty
    expect(wrapper.api.queries.length).toBe(before + 1)
  })

  // spec repository/entity-history "Entity never edited": version 1 is the entry "Created" (US-098 AC3, design D9 of us-177)
  it('shows version 1 of an entity without changes as the entry "Created" with its state, and offers no comparison', async () => {
    const wrapper = await mountPage({ id: HISTORY_IDS.billing })
    expect(numbers(wrapper)).toEqual([1])
    expect(wrapper.get('[data-testid="history-version-1"] h2').text()).toBe('Created')
    expect(wrapper.get('[data-testid="history-version-1"]').text()).toContain(KURT.name)
    expect(wrapper.get('[data-testid="history-shown"]').text()).toBe('1 of 1 versions')
    expect(wrapper.text()).not.toContain('No changes since creation')
    expect(wrapper.find('[data-testid="history-unchanged"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="history-compare"]').exists()).toBe(false)
    // the page shows the state of version 1 on the left; there is nothing to compare it with
    expect(wrapper.find('[data-testid="history-toggle-1"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="history-state-heading"]').exists()).toBe(true)
  })

  it('offers the comparison from version 2 on, also when the filter lists one version only', async () => {
    const wrapper = await mountPage()
    expect(wrapper.find('[data-testid="history-compare"]').exists()).toBe(true)
    await wrapper.get('[data-testid="history-from"]').setValue('2026-11-05')
    await flushPromises()
    expect(wrapper.find('[data-testid="history-compare"]').exists()).toBe(true)
  })

  it.each([
    [51, 50, true],
    [50, 50, false],
  ])('with %i versions shows %i and "Load more" %s', async (count, shown, more) => {
    const wrapper = await mountPage({ id: 7, entities: { 7: { name: 'Large System', versions: manyVersions(count) } } })
    expect(numbers(wrapper)).toHaveLength(shown)
    expect(wrapper.find('[data-testid="history-more"]').exists()).toBe(more)
    if (more) {
      await wrapper.get('[data-testid="history-more"]').trigger('click')
      await flushPromises()
      expect(numbers(wrapper).at(-1)).toBe(1)
      expect(wrapper.api.queries.at(-1)!.get('cursor')).toBe('hcursor-1')
      expect(wrapper.find('[data-testid="history-more"]').exists()).toBe(false)
    }
  })

  it('links back to the catalog it was opened from', async () => {
    const wrapper = await mountPage({ from: '/catalogs/c0000000-0000-4000-8000-000000000001?page=2' })
    expect(wrapper.get('[data-testid="history-back"]').attributes('href')).toBe('/catalogs/c0000000-0000-4000-8000-000000000001?page=2')
  })

  it.each(['https://evil.example.org', '//evil.example.org', undefined])('falls back to the catalogs for the back link %s', async (from) => {
    const wrapper = await mountPage({ from })
    expect(wrapper.get('[data-testid="history-back"]').attributes('href')).toBe('/catalogs')
  })

  it('shows "Entity not found" for an unknown entity', async () => {
    const wrapper = await mountPage({ id: 999 })
    expect(wrapper.get('[data-testid="history-not-found"]').text()).toContain('Entity not found')
  })

  it('reads nothing without entity:read', async () => {
    const wrapper = await mountPage({ me: ME_PORTAL_ONLY })
    expect(wrapper.find('[data-testid="history-no-access"]').exists()).toBe(true)
    expect(wrapper.api.queries).toHaveLength(0)
  })

  describe('values of the versions', () => {
    async function select(wrapper: Awaited<ReturnType<typeof mountPage>>, version: number) {
      const root = wrapper.get(`[data-testid="history-select-${version}"]`)
      const box = root.attributes('role') === 'checkbox' ? root : root.get('[role="checkbox"]')
      await box.trigger('click')
      await flushPromises()
    }

    it('expands a version to its diff, loading it once', async () => {
      const wrapper = await mountPage()
      expect(wrapper.find('[data-testid="history-details-5"]').exists()).toBe(false)
      const toggle = wrapper.get('[data-testid="history-toggle-5"]')
      expect(toggle.attributes('aria-expanded')).toBe('false')
      await toggle.trigger('click')
      await flushPromises()
      expect(toggle.attributes('aria-expanded')).toBe('true')
      const row = wrapper.get(`[data-testid="history-details-5"] [data-testid="history-diff-${HISTORY_IDS.status}"]`)
      expect(row.text()).toContain('Lifecycle Status')
      expect(row.get('[data-testid="history-diff-old"]').text()).toBe('before: Active')
      expect(row.get('[data-testid="history-diff-old"]').classes()).toContain('line-through')
      expect(row.get('[data-testid="history-diff-new"]').text()).toBe('after: Retiring')
      expect(row.get('[data-testid="history-diff-new"]').classes()).toContain('text-success')
      expect(wrapper.findAll('[data-testid="history-details-5"] [data-testid^="history-diff-fd"]')).toHaveLength(1)
      // collapse and expand again: no second request
      await toggle.trigger('click')
      await toggle.trigger('click')
      await flushPromises()
      expect(wrapper.api.diffs).toEqual(['from=4&to=5'])
    })

    it('shows a restricted field of the diff without values', async () => {
      const wrapper = await mountPage()
      await wrapper.get('[data-testid="history-toggle-4"]').trigger('click')
      await flushPromises()
      const row = wrapper.get(`[data-testid="history-details-4"] [data-testid="history-diff-${HISTORY_IDS.cost}"]`)
      expect(row.find('[data-testid="history-diff-restricted"]').text()).toBe('Restricted')
      expect(row.find('[data-testid="history-diff-old"]').exists()).toBe(false)
      expect(wrapper.get('[data-testid="history-details-4"] [data-testid="history-diff-name"]').text()).toContain('CRM System')
    })

    it('shows the complete state of "Created" on the left, and no diff', async () => {
      const wrapper = await mountPage()
      // version 1 has nothing to show changes of: no button, the entry itself selects it (design D9 of us-177)
      expect(wrapper.find('[data-testid="history-toggle-1"]').exists()).toBe(false)
      await wrapper.get('[data-testid="history-version-1"]').trigger('click')
      await flushPromises()
      expect(wrapper.api.diffs).toEqual([])
      expect(wrapper.find('[data-testid="history-details-1"] [data-testid="history-diff"]').exists()).toBe(false)
      expect(wrapper.get('[data-testid="history-state-heading"]').text()).toContain('Version 1 of')
      expect(wrapper.get('[data-testid="history-state-kind"]').text()).toBe('Earlier version')
      // the page has no "Show complete state" in the entries: the left column shows it
      expect(wrapper.find('[data-testid="history-show-state-1"]').exists()).toBe(false)
    })

    it('shows the complete state with "—" for an empty property, once per version', async () => {
      const wrapper = await mountPage()
      await wrapper.get('[data-testid="history-toggle-4"]').trigger('click')
      await flushPromises()
      const state = wrapper.get('[data-testid="history-state-4"]')
      expect(state.get(`[data-testid="history-state-${HISTORY_IDS.owner}"]`).text()).toBe('—')
      expect(state.get(`[data-testid="history-state-${HISTORY_IDS.status}"]`).text()).toBe('Active')
      expect(state.get('[data-testid="history-state-isLogical"]').text()).toBe('Yes')
      expect(state.get(`[data-testid="history-state-${HISTORY_IDS.cost}"]`).text()).toBe('Restricted')
      // the newest was read at first, version 4 on the click, and a second visit of version 5 reads nothing
      await wrapper.get('[data-testid="history-version-5"] h2').trigger('click')
      await flushPromises()
      expect(wrapper.api.states).toEqual([5, 4])
    })

    it('compares two selected versions from the earlier to the later one', async () => {
      const wrapper = await mountPage()
      expect(wrapper.find('[data-testid="history-select-5"]').exists()).toBe(false)
      await wrapper.get('[data-testid="history-compare"]').trigger('click')
      await flushPromises()
      expect(wrapper.get('[data-testid="history-compare-hint"]').text()).toBe('Select two versions to compare.')
      await select(wrapper, 5)
      await select(wrapper, 2)
      expect(wrapper.api.diffs).toEqual(['from=2&to=5'])
      const panel = wrapper.get('[data-testid="history-compare-panel"]')
      expect(panel.text()).toContain('Version 2 → Version 5')
      expect(panel.find('[data-testid="history-diff-name"]').exists()).toBe(true)
      expect(panel.find('[data-testid="history-diff-description"]').exists()).toBe(true)
    })

    it('replaces the version selected first with a third one', async () => {
      const wrapper = await mountPage()
      await wrapper.get('[data-testid="history-compare"]').trigger('click')
      await flushPromises()
      await select(wrapper, 5)
      await select(wrapper, 2)
      await select(wrapper, 3)
      expect(wrapper.api.diffs.at(-1)).toBe('from=2&to=3')
      expect(wrapper.get('[data-testid="history-compare-panel"]').text()).toContain('Version 2 → Version 3')
    })

    it('closes the panel when leaving the compare mode', async () => {
      const wrapper = await mountPage()
      await wrapper.get('[data-testid="history-compare"]').trigger('click')
      await flushPromises()
      await select(wrapper, 5)
      await select(wrapper, 4)
      await wrapper.get('[data-testid="history-compare"]').trigger('click')
      await flushPromises()
      expect(wrapper.find('[data-testid="history-compare-panel"]').exists()).toBe(false)
      expect(wrapper.find('[data-testid="history-select-5"]').exists()).toBe(false)
      // entering again starts without a selection
      await wrapper.get('[data-testid="history-compare"]').trigger('click')
      await flushPromises()
      expect(wrapper.find('[data-testid="history-compare-hint"]').exists()).toBe(true)
    })

    it('shows an error when the diff of a version cannot be loaded', async () => {
      const wrapper = await mountPage({
        wrap: (fetchFn) => async (input, init) => {
          const url = typeof input === 'string' ? input : input instanceof URL ? input.href : input.url
          if (url.includes('/diff')) {
            return new Response(JSON.stringify({ type: 'urn:oea:problem:not-found', title: 'Not found', status: 404 }), {
              status: 404,
              headers: { 'Content-Type': 'application/problem+json' },
            })
          }
          return fetchFn(input, init)
        },
      })
      await wrapper.get('[data-testid="history-toggle-3"]').trigger('click')
      await flushPromises()
      expect(wrapper.get('[data-testid="history-details-3"] [data-testid="history-detail-failure"]').text()).toContain(
        'The values of this version could not be loaded.',
      )
    })
  })
  it('offers "Restore this version" on every version but the current one', async () => {
    const wrapper = await mountPage({ me: ME_RESTORER })
    expect(wrapper.find('[data-testid="history-restore-5"]').exists()).toBe(false)
    expect([4, 3, 2, 1].every((version) => wrapper.find(`[data-testid="history-restore-${version}"]`).exists())).toBe(true)
  })

  it('offers no restore without entity:restore or with entity:read only', async () => {
    for (const me of [ME_WRITER, undefined]) {
      const wrapper = await mountPage({ me })
      expect(wrapper.findAll('[data-testid^="history-restore-"]')).toHaveLength(0)
      wrapper.unmount()
    }
  })

  it('opens the modal for the version and reloads the timeline after the restore', async () => {
    const wrapper = await mountPage({ me: ME_RESTORER })
    await wrapper.get('[data-testid="history-restore-3"]').trigger('click')
    await flushPromises()
    expect(wrapper.api.previews).toEqual([3])
    ;(document.body.querySelector('[data-testid="restore-confirm"]') as HTMLButtonElement).click()
    await flushPromises()
    expect(numbers(wrapper)[0]).toBe(6)
    expect(wrapper.get('[data-testid="history-restored-from-6"]').text()).toBe('Restored from v3')
    expect(wrapper.get('[data-testid="history-restored"]').text()).toContain('Version 6 restores the state of version 3.')
    wrapper.unmount()
  })

  it('shows the state of the new version after a restore, also when an earlier one was selected', async () => {
    const wrapper = await mountPage({ me: ME_RESTORER })
    await wrapper.get('[data-testid="history-version-3"]').trigger('click')
    await flushPromises()
    await wrapper.get('[data-testid="history-restore-3"]').trigger('click')
    await flushPromises()
    ;(document.body.querySelector('[data-testid="restore-confirm"]') as HTMLButtonElement).click()
    await vi.waitFor(() => expect(wrapper.get('[data-testid="history-state-heading"]').text()).toContain('Version 6'))
    expect(wrapper.get('[data-testid="history-state-kind"]').text()).toBe('Current version')
    wrapper.unmount()
  })

  it('marks a restored version with its target and reason', async () => {
    const wrapper = await mountPage({
      me: ME_RESTORER,
      entities: { [HISTORY_IDS.crm]: { name: 'CRM System', versions: restoredVersions(), state: crmState } },
    })
    expect(wrapper.get('[data-testid="history-restored-from-6"]').text()).toBe('Restored from v3')
    expect(wrapper.get('[data-testid="history-reason-6"]').text()).toBe('Reason: Wrong lifecycle status reverted')
    expect(wrapper.find('[data-testid="history-restored-from-5"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="history-restore-6"]').exists()).toBe(false)
  })
  it('offers "Partially restore" with the same permissions as the restore', async () => {
    const restorer = await mountPage({ me: ME_RESTORER })
    expect(restorer.find('[data-testid="history-partial-restore-5"]').exists()).toBe(false)
    expect(restorer.find('[data-testid="history-partial-restore-4"]').exists()).toBe(true)
    restorer.unmount()
    const writer = await mountPage({ me: ME_WRITER })
    expect(writer.findAll('[data-testid^="history-partial-restore-"]')).toHaveLength(0)
  })

  it('marks a partially restored version with its fields', async () => {
    const wrapper = await mountPage({
      me: ME_RESTORER,
      entities: { [HISTORY_IDS.crm]: { name: 'CRM System', versions: partiallyRestoredVersions(), state: crmState } },
    })
    expect(wrapper.get('[data-testid="history-restored-from-6"]').text()).toBe('Partially restored from v4 (Description, Owner)')
  })

  // spec repository/entity-history "Open issues on the history of an entity" (US-153 AC5)
  it('names the open issues of the entity with a link to their solution', async () => {
    const issue = {
      id: '0e000000-0000-4000-8000-000000000001',
      field: 'fd000000-0000-4000-8000-000000000009',
      label: 'Contact',
      kind: 'mandatory-missing' as const,
      solutionId: '5d000000-0000-4000-8000-000000000001',
      solutionName: 'CRM Replacement',
    }
    const wrapper = await mountPage({
      entities: { [HISTORY_IDS.crm]: { name: 'CRM System', versions: manyVersions(2), openIssues: [issue] } },
    })
    const notice = wrapper.get('[data-testid="history-open-issues"]')
    expect(notice.text()).toContain('Contact')
    expect(notice.text()).toContain('Mandatory value missing')
    expect(notice.get('a').attributes('href')).toBe(`/solutions/${issue.solutionId}`)
  })

  it('shows no notice without open issues', async () => {
    const wrapper = await mountPage()
    expect(wrapper.find('[data-testid="history-open-issues"]').exists()).toBe(false)
  })
})

describe('EntityHistoryPage with two columns (US-170, design D6 of us-170-main-window)', () => {
  beforeEach(() => {
    session.me = undefined
    session.loaded = false
    clearSelection()
  })

  const heading = (wrapper: Awaited<ReturnType<typeof mountPage>>) => wrapper.get('[data-testid="history-state-heading"]').text()
  const kind = (wrapper: Awaited<ReturnType<typeof mountPage>>) => wrapper.get('[data-testid="history-state-kind"]').text()

  it('selects the newest listed version at first and labels it "Current version", with the state on the left of the timeline', async () => {
    const wrapper = await mountPage()
    expect(heading(wrapper)).toContain('Version 5 of')
    expect(heading(wrapper)).toContain('Michael')
    expect(kind(wrapper)).toBe('Current version')
    expect(wrapper.find('[data-testid="history-state-5"]').exists()).toBe(true)
    expect(wrapper.get('[data-testid="history-version-5"]').attributes('aria-current')).toBe('true')
    expect(wrapper.get('[data-testid="history-state-region"]').attributes('aria-label')).toContain('Version 5 of')
    // the timeline comes first in the document, CSS puts the state on the left
    const frame = wrapper.get('[data-testid="history-frame"]').element
    expect(frame.querySelector('[data-testid="history-timeline"]')!.compareDocumentPosition(frame.querySelector('[data-testid="history-state-region"]')!) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
    expect(wrapper.api.states).toEqual([5])
  })

  it('selects an earlier version with a click on its entry, shows its state, marks it "Earlier version" and expands its diff', async () => {
    const wrapper = await mountPage()
    await wrapper.get('[data-testid="history-version-3"]').trigger('click')
    await flushPromises()
    expect(heading(wrapper)).toContain('Version 3 of')
    expect(kind(wrapper)).toBe('Earlier version')
    expect(wrapper.get('[data-testid="history-version-3"]').attributes('aria-current')).toBe('true')
    expect(wrapper.find('[data-testid="history-version-5"]').attributes('aria-current')).toBeUndefined()
    expect(wrapper.find('[data-testid="history-details-3"]').exists()).toBe(true)
    expect(wrapper.api.diffs).toEqual(['from=2&to=3'])
    expect(wrapper.router.currentRoute.value.query.version).toBe('3')
  })

  it('does not select with a click on a control inside the entry, and the control keeps its meaning', async () => {
    const wrapper = await mountPage({ me: ME_RESTORER })
    await wrapper.get('[data-testid="history-restore-3"]').trigger('click')
    await flushPromises()
    expect(heading(wrapper)).toContain('Version 5 of')
  })

  it.each([
    ['1', 1, 'Earlier version'],
    ['5', 5, 'Current version'],
    ['0', 5, 'Current version'],
    ['6', 5, 'Current version'],
    ['abc', 5, 'Current version'],
    ['-1', 5, 'Current version'],
  ])('shows version=%s as version %i (%s)', async (value, shown, label) => {
    const wrapper = await mountPage({ version: value })
    expect(heading(wrapper)).toContain(`Version ${shown} of`)
    expect(kind(wrapper)).toBe(label)
    expect(wrapper.router.currentRoute.value.query.version).toBe(String(shown))
  })

  // spec platform/work-area-tabs "Pages read again when shown"; design D8 of us-173-work-area-tabs: a new version of someone else shows, the choice and the loaded entries stay
  it('shows a new version by someone else while the selected earlier version and the loaded entries stay', async () => {
    const versions = manyVersions(51)
    const wrapper = await mountPage({ id: 7, version: '20', entities: { 7: { name: 'Large System', versions } } })
    await wrapper.get('[data-testid="history-more"]').trigger('click')
    await flushPromises()
    expect(numbers(wrapper)).toHaveLength(51)
    expect(heading(wrapper)).toContain('Version 20 of')
    versions.unshift(...manyVersions(52).slice(0, 1))
    emitLive({ type: 'changes', entities: [{ id: 7, metatypeId: '1' }], catalogs: [], dashboards: [], solutions: [], all: false })
    await vi.waitFor(() => expect(numbers(wrapper)[0]).toBe(52))
    await flushPromises()
    expect(numbers(wrapper)).toHaveLength(52)
    expect(numbers(wrapper).at(-1)).toBe(1)
    expect(heading(wrapper)).toContain('Version 20 of')
    expect(wrapper.router.currentRoute.value.query.version).toBe('20')
  })

  it('does not read again for a change of another entity', async () => {
    const wrapper = await mountPage({ id: 7, entities: { 7: { name: 'Large System', versions: manyVersions(3) } } })
    const reads = wrapper.api.queries.length
    emitLive({ type: 'changes', entities: [{ id: 8, metatypeId: '1' }], catalogs: [], dashboards: [], solutions: [], all: false })
    await flushPromises()
    expect(wrapper.api.queries.length).toBe(reads)
  })

  it('keeps the version in the URL for a reload and keeps "from"', async () => {
    const wrapper = await mountPage({ version: '2', from: '/lineage' })
    expect(heading(wrapper)).toContain('Version 2 of')
    expect(wrapper.router.currentRoute.value.query).toEqual({ from: '/lineage', version: '2' })
  })

  it('selects the newest listed version when the filter no longer lists the selected one, and says so when it lists none', async () => {
    const wrapper = await mountPage({ version: '1' })
    expect(heading(wrapper)).toContain('Version 1 of')
    // only Michael's versions remain: version 1 is by someone else
    wrapper.getComponent({ name: 'Select' }).vm.$emit('update:modelValue', String(MICHAEL.id))
    await flushPromises()
    const shown = numbers(wrapper)
    expect(shown.length).toBeGreaterThan(0)
    expect(heading(wrapper)).toContain(`Version ${shown[0]} of`)
    expect(wrapper.find('[data-testid="history-state-none"]').exists()).toBe(false)
  })

  it('shows "No version in this filter" when the filter lists none', async () => {
    const wrapper = await mountPage()
    await wrapper.get('[data-testid="history-from"]').setValue('2000-01-01')
    await wrapper.get('[data-testid="history-to"]').setValue('2000-01-02')
    await flushPromises()
    expect(wrapper.get('[data-testid="history-state-none"]').text()).toBe('No version in this filter')
    expect(wrapper.find('[data-testid="history-state-heading"]').exists()).toBe(false)
  })

  it('shows the comparison in the left column in the compare mode, and the state again after leaving it', async () => {
    const wrapper = await mountPage()
    await wrapper.get('[data-testid="history-compare"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-testid="history-state-heading"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="history-state-region"] [data-testid="history-compare-hint"]').exists()).toBe(true)
    for (const version of [5, 2]) {
      const root = wrapper.get(`[data-testid="history-select-${version}"]`)
      await (root.attributes('role') === 'checkbox' ? root : root.get('[role="checkbox"]')).trigger('click')
      await flushPromises()
    }
    // selecting for the comparison does not select a version nor expand it
    expect(wrapper.api.diffs).toEqual(['from=2&to=5'])
    expect(wrapper.get('[data-testid="history-state-region"] [data-testid="history-compare-panel"]').text()).toContain('Version 2 → Version 5')
    await wrapper.get('[data-testid="history-compare"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-testid="history-compare-panel"]').exists()).toBe(false)
    expect(heading(wrapper)).toContain('Version 5 of')
  })

  it('selects the newest version of a group with a click on the group entry', async () => {
    const grouped = CRM_VERSIONS.map((entry) => (entry.version >= 3 && entry.version <= 5 ? { ...entry, sessionGroup: { id: 9, diagramName: 'Landscape', versionCount: 3 } as never } : entry))
    const wrapper = await mountPage({ version: '1', entities: { [HISTORY_IDS.crm]: { name: 'CRM System', versions: grouped, state: crmState } } })
    expect(heading(wrapper)).toContain('Version 1 of')
    await wrapper.get('[data-testid="history-group-toggle-9"]').trigger('click')
    await flushPromises()
    // the group holds versions 3 to 5: its newest is 5
    expect(heading(wrapper)).toContain('Version 5 of')
  })

  it('says that the state of a version could not be read, and shows the entry list', async () => {
    const wrapper = await mountPage({
      wrap: (fetchFn) => async (input, init) => {
        const url = typeof input === 'string' ? input : input instanceof URL ? input.href : input.url
        if (/\/versions\/\d+$/.test(url)) return new Response(JSON.stringify({ type: 'urn:oea:problem:not-found', title: 'x', status: 404 }), { status: 404, headers: { 'Content-Type': 'application/problem+json' } })
        return fetchFn(input, init)
      },
    })
    expect(wrapper.get('[data-testid="history-state-failure"]').text()).toContain('could not be loaded')
    expect(numbers(wrapper)).toEqual([5, 4, 3, 2, 1])
  })

  it('names "Back" for a page that is no catalog and "Back to the catalog" for a catalog and without a page', async () => {
    expect((await mountPage({ from: '/lineage?start=1' })).get('[data-testid="history-back"]').text()).toContain('Back')
    expect((await mountPage({ from: '/lineage?start=1' })).get('[data-testid="history-back"]').text()).not.toContain('catalog')
    expect((await mountPage({ from: '/catalogs/c1' })).get('[data-testid="history-back"]').text()).toContain('Back to the catalog')
    expect((await mountPage()).get('[data-testid="history-back"]').text()).toContain('Back to the catalog')
  })

  it('selects the entity when the page is opened by its address, and keeps another selection', async () => {
    const opened = await mountPage()
    expect(selectionState.current).toMatchObject({ kind: 'entity', entityId: HISTORY_IDS.crm, name: 'CRM System' })
    opened.unmount()
    select({ kind: 'entity', entityId: 999, name: 'Other' })
    await mountPage()
    expect(selectionState.current).toMatchObject({ entityId: 999 })
  })

  it('reads the state of no version without entity:read', async () => {
    const wrapper = await mountPage({ me: ME_PORTAL_ONLY })
    expect(wrapper.api.states).toEqual([])
    expect(selectionState.current).toBeUndefined()
  })
})

describe('EntityHistoryPage names its tab', () => {
  it('"History: <entity>"', async () => {
    const tab = fakeTab()
    try {
      const wrapper = await mountPage()
      const name = wrapper.get('[data-testid="history-title"]').text().replace(/^[^:]*: /, '')
      expect(name).not.toBe('')
      expect(tab.title).toBe(`History: ${name}`)
    } finally {
      tab.restore()
    }
  })

  it('"Historie: <entity>" in German, and "History: <entity>" again in English', async () => {
    const { setLanguage } = await import('../../../i18n')
    const tab = fakeTab()
    try {
      const wrapper = await mountPage({ me: { ...ME_RESTORER, uiLanguage: 'de' } })
      const name = wrapper.get('[data-testid="history-title"]').text().replace(/^[^:]*: /, '')
      expect(tab.title).toBe(`Historie: ${name}`)
      setLanguage('en')
      const again = await mountPage()
      expect(again.exists()).toBe(true)
      expect(tab.title).toBe(`History: ${name}`)
    } finally {
      setLanguage('en')
      tab.restore()
    }
  })
})
