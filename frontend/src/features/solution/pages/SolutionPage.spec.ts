import ui from '@nuxt/ui/vue-plugin'
import { enableAutoUnmount, flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import type { Solution, SolutionDelta, SolutionDeltaConflict, SolutionLandscapeEntry } from '../api/solutions'
import { jumpState, requestIssue } from '../../../shared/state/jump'
import { session } from '../../../shared/state/session'
import { clearTree } from '../../../shared/state/navigation'
import { navigationApi, ROOT_ID, type TreeRequest } from '../../../test/navigation'
import { testRouter } from '../../../test/router'
import {
  APPLICATION,
  CONFLICT_KURT,
  CONFLICT_MARIA,
  DELTAS,
  ME_CATALOG_WRITER,
  ME_PORTAL_READER,
  ME_SOLUTION_ARCHITECT,
  ME_SOLUTION_VIEWER,
  MODIFIED_ERP,
  SOLUTIONS,
  manyApplications,
  manyDeltas,
  goLiveConflict,
  OPEN_ISSUES,
  solutionApi,
} from '../../../test/solutions'
import SolutionPage from './SolutionPage.vue'
import { fakeTab } from '../../../test/tabTitle'

// a page that stays mounted keeps its live view and rendering busy through every later test
enableAutoUnmount(afterEach)

// spec solution/solution-overview "Page \"Solution\"" (US-038 AC1; design D4 of
// us-038-create-solution)
async function mountPage(
  id: string,
  me: unknown = ME_SOLUTION_VIEWER,
  landscape?: SolutionLandscapeEntry[],
  rejectCursors = false,
) {
  const router = testRouter()
  await router.push(`/solutions/${id}`)
  const api = solutionApi({ me, landscape, rejectCursors })
  const wrapper = mount(SolutionPage, {
    props: { id, fetchFn: api.fetch },
    global: { plugins: [ui, router] },
  })
  await flushPromises()
  return Object.assign(wrapper, { api })
}

const ERP = '5d000000-0000-4000-8000-000000000002'

function baselineNames(wrapper: VueWrapper) {
  return wrapper.findAll('[data-testid="baseline-table"] tbody tr').map((row) => row.findAll('td')[0]!.text())
}

async function toPage(wrapper: VueWrapper, label: string) {
  const button = wrapper.get('[data-testid="baseline-pagination"]').findAll('button').find((candidate) => candidate.text() === label)
  await button!.trigger('click')
  await flushPromises()
}

async function search(wrapper: VueWrapper, term: string) {
  const field = wrapper.get('[data-testid="baseline-search"]')
  await (field.element.tagName === 'INPUT' ? field : field.get('input')).setValue(term)
  await new Promise((resolve) => setTimeout(resolve, 350))
  await flushPromises()
}

describe('SolutionPage', () => {
  beforeEach(() => {
    session.me = undefined
    session.loaded = false
  })

  it('shows name, status, owner, creation time and the vision with its line breaks', async () => {
    const wrapper = await mountPage('5d000000-0000-4000-8000-000000000002')
    expect(wrapper.get('[data-testid="solution-title"]').text()).toBe('ERP Extension Logistics')
    expect(wrapper.get('[data-testid="solution-status"]').text()).toBe('Draft')
    expect(wrapper.get('[data-testid="solution-owner"]').text()).toBe('Michael')
    expect(wrapper.get('[data-testid="solution-created"]').text()).toContain('2026')
    const vision = wrapper.get('[data-testid="solution-vision"]')
    expect(vision.text()).toContain('Goal: warehouse logistics in the ERP.\nScope:')
    expect(vision.classes()).toContain('whitespace-pre-line')
  })

  it('says when a solution has no vision yet', async () => {
    const wrapper = await mountPage('5d000000-0000-4000-8000-000000000003')
    expect(wrapper.find('[data-testid="solution-no-vision"]').exists()).toBe(true)
  })

  // "Unknown solution page"
  it('shows that an unknown solution was not found', async () => {
    const wrapper = await mountPage('5d000000-0000-4000-8000-0000000000ff')
    expect(wrapper.find('[data-testid="solution-not-found"]').exists()).toBe(true)
    expect(wrapper.find('[data-testid="solution-title"]').exists()).toBe(false)
  })

  it('reads nothing without entity:read', async () => {
    const wrapper = await mountPage('5d000000-0000-4000-8000-000000000002', ME_PORTAL_READER)
    expect(wrapper.find('[data-testid="solutions-no-access"]').exists()).toBe(true)
  })

  // spec solution/solution-baseline "Area \"Baseline\" on the page \"Solution\"" (US-039; design D5
  // of us-039-solution-baseline)

  describe('baseline', () => {
    it('lists the landscape with name and metatype', async () => {
      const wrapper = await mountPage(ERP)
      expect(baselineNames(wrapper)).toEqual([
        'CRM-Legacy',
        'Customer Portal',
        'Data Warehouse',
        'ERP-Core',
        'Message Broker',
        'PostgreSQL Cluster',
        'Warehouse Management',
      ])
      const crm = wrapper.findAll('[data-testid="baseline-table"] tbody tr')[0]!
      expect(crm.findAll('td')[1]!.text()).toBe('Application')
      expect(wrapper.get('[data-testid="baseline-page-info"]').text()).toContain('7 entities')
    })

    it('offers element metatypes only and reloads with the chosen one', async () => {
      const wrapper = await mountPage(ERP)
      const select = wrapper.findAllComponents({ name: 'Select' }).find((component) => Array.isArray(component.props('items')))!
      const values = (select.props('items') as { value: string; label: string }[]).map((item) => item.label)
      expect(values).toEqual(['All metatypes', 'Application', 'Technology Component'])
      select.vm.$emit('update:modelValue', APPLICATION)
      await flushPromises()
      expect(wrapper.api.landscapeQueries.at(-1)!.get('metatypeId')).toBe(APPLICATION)
      expect(baselineNames(wrapper)).not.toContain('Message Broker')
      expect(baselineNames(wrapper)).toHaveLength(5)
    })

    it('searches after the delay', async () => {
      const wrapper = await mountPage(ERP)
      await search(wrapper, 'erp')
      expect(wrapper.api.landscapeQueries.at(-1)!.get('q')).toBe('erp')
      expect(baselineNames(wrapper)).toEqual(['ERP-Core'])
    })

    it('loads the next page with the cursor and jumps without it', async () => {
      const wrapper = await mountPage(ERP, ME_SOLUTION_VIEWER, manyApplications(120))
      expect(baselineNames(wrapper)).toHaveLength(50)
      expect(wrapper.api.landscapeQueries.at(-1)!.has('cursor')).toBe(false)
      await toPage(wrapper, '2')
      expect(wrapper.api.landscapeQueries.at(-1)!.get('cursor')).toBe('cursor-1')
      expect(baselineNames(wrapper)[0]).toBe('Application 051')
      await toPage(wrapper, '1')
      await toPage(wrapper, '3')
      expect(wrapper.api.landscapeQueries.at(-1)!.has('cursor')).toBe(false)
      expect(wrapper.get('[data-testid="baseline-page-info"]').text()).toContain('Page 3 of 3')
    })

    it('repeats the query without the cursor when the cursor is rejected', async () => {
      const wrapper = await mountPage(ERP, ME_SOLUTION_VIEWER, manyApplications(120), true)
      await toPage(wrapper, '2')
      const [rejected, repeated] = wrapper.api.landscapeQueries.slice(-2)
      expect(rejected!.get('cursor')).toBe('cursor-1')
      expect(repeated!.has('cursor')).toBe(false)
      expect(repeated!.get('page')).toBe('1')
      expect(baselineNames(wrapper)[0]).toBe('Application 051')
      expect(wrapper.find('[data-testid="baseline-failure"]').exists()).toBe(false)
    })

    // "Empty landscape"
    it('shows the notice of the empty landscape', async () => {
      const wrapper = await mountPage(ERP, ME_SOLUTION_VIEWER, [])
      expect(wrapper.get('[data-testid="baseline-empty-landscape"]').text()).toBe(
        'No entities in the current landscape – you can only create new entities',
      )
      expect(wrapper.find('[data-testid="baseline-no-match"]').exists()).toBe(false)
    })

    // "No match"
    it('says that no entity matches, without the notice of the empty landscape', async () => {
      const wrapper = await mountPage(ERP)
      await search(wrapper, 'no such system')
      expect(wrapper.find('[data-testid="baseline-no-match"]').exists()).toBe(true)
      expect(wrapper.find('[data-testid="baseline-empty-landscape"]').exists()).toBe(false)
    })
  })

  // spec solution/solution-deltas "Area \"Changes\" on the page \"Solution\"", "Write actions on the
  // page \"Solution\"" and "Action \"Retire\" in the baseline" (US-040, US-042; design D9 of
  // us-040-entity-deltas)

  describe('deltas', () => {
    async function mountWith(
      options: {
        me?: unknown
        deltas?: SolutionDelta[]
        solutions?: Solution[]
        completeOnWrite?: boolean
        conflicts?: Record<number, SolutionDeltaConflict[]>
        parallelChangeMetatypes?: string[]
        staleOnce?: boolean
        answer428?: boolean
      } = {},
    ) {
      const router = testRouter()
      await router.push(`/solutions/${ERP}`)
      // copies: the fake changes the version of a delta
      const api = solutionApi({ me: ME_SOLUTION_ARCHITECT, deltas: DELTAS.map((delta) => ({ ...delta })), ...options })
      const wrapper = mount(SolutionPage, {
        props: { id: ERP, fetchFn: api.fetch },
        global: { plugins: [ui, router] },
        attachTo: document.body,
      })
      await flushPromises()
      return Object.assign(wrapper, { api })
    }

    function deltaRows(wrapper: VueWrapper) {
      return wrapper.findAll('[data-testid="deltas-table"] tbody tr').map((row) =>
        row
          .findAll('td')
          .slice(0, 3)
          .map((cell) => cell.text()),
      )
    }

    function baselineRow(wrapper: VueWrapper, name: string) {
      return wrapper.findAll('[data-testid="baseline-table"] tbody tr').find((row) => row.findAll('td')[0]!.text() === name)!
    }

    afterEach(() => {
      document.body.innerHTML = ''
    })

    it('lists the deltas with type, name and metatype', async () => {
      const wrapper = await mountWith()
      expect(deltaRows(wrapper)).toEqual([
        ['New', 'Scanner Gateway', 'Technology Component'],
        ['New', 'Warehouse Cloud', 'Application'],
        ['Retiring', 'Warehouse Management', 'Application'],
      ])
      wrapper.unmount()
    })

    // spec solution/solution-deltas "Edit a proposed entity" (US-177): "Edit" of a new entity opens its dialog, a retiring one has none
    it('offers "Edit" for a new and a modified entity, not for a retiring one, and saves a proposed entity through its dialog', async () => {
      const wrapper = await mountWith({ deltas: [...DELTAS.map((delta) => ({ ...delta })), { ...MODIFIED_ERP }] })
      const edits = wrapper.findAll('[data-testid="deltas-table"] tbody tr').map((row) => row.find('[data-testid="delta-edit"]').exists())
      expect(edits).toEqual([true, true, true, false])
      const row = wrapper.findAll('[data-testid="deltas-table"] tbody tr').find((candidate) => candidate.text().includes('Scanner Gateway'))!
      await row.get('[data-testid="delta-edit"]').trigger('click')
      await flushPromises()
      expect(document.body.textContent).toContain('Edit proposed entity')
      const name = document.body.querySelector<HTMLInputElement>('[data-testid="delta-name"]')!
      expect(name.value).toBe('Scanner Gateway')
      name.value = 'Scanner Gateway 2'
      name.dispatchEvent(new Event('input'))
      await flushPromises()
      document.body.querySelector<HTMLFormElement>('[data-testid="delta-dialog"]')!.dispatchEvent(new Event('submit'))
      await flushPromises()
      expect(wrapper.api.deltaPuts).toHaveLength(1)
      await flushPromises()
      expect(deltaRows(wrapper).map((cells) => cells[1])).toContain('Scanner Gateway 2')
      expect(document.body.querySelector('[data-testid="delta-dialog"]')).toBeNull()
      wrapper.unmount()
    })

    it('says that there are no changes yet', async () => {
      const wrapper = await mountWith({ deltas: [] })
      expect(wrapper.get('[data-testid="deltas-empty"]').text()).toBe('No changes yet.')
      wrapper.unmount()
    })

    it('retires an entity of the baseline and then marks its row', async () => {
      const wrapper = await mountWith({ deltas: [] })
      await baselineRow(wrapper, 'CRM-Legacy').get('[data-testid="baseline-retire"]').trigger('click')
      await flushPromises()
      expect(wrapper.api.deltaPosts).toEqual([{ deltaType: 'retiring', entityId: 101 }])
      expect(deltaRows(wrapper)).toEqual([['Retiring', 'CRM-Legacy', 'Application']])
      const row = baselineRow(wrapper, 'CRM-Legacy')
      expect(row.find('[data-testid="baseline-retire"]').exists()).toBe(false)
      expect(row.get('[data-testid="baseline-retiring"]').text()).toBe('Retiring')
      wrapper.unmount()
    })

    it('creates a new entity through the dialog and lists it', async () => {
      const wrapper = await mountWith({ deltas: [] })
      await wrapper.get('[data-testid="delta-new"]').trigger('click')
      await flushPromises()
      expect(document.querySelector('[data-testid="delta-dialog"]')).not.toBeNull()
      wrapper.findComponent({ name: 'SolutionDeltaDialog' }).vm.$emit('created', DELTAS[1])
      await flushPromises()
      expect(document.querySelector('[data-testid="delta-dialog"]')).toBeNull()
      wrapper.unmount()
    })

    // spec solution/solution-documentation "Proposed entities of a predecessor" (US-159): the removal confirmation names the
    // documents of other solutions that stay as orphaned documents
    it.each([
      [1, 'Remove the change for Scanner Gateway from this solution?', '1 document of another solution stays as "No longer in the baseline".'],
      [3, 'Remove the change for Scanner Gateway from this solution?', '3 documents of other solutions stay as "No longer in the baseline".'],
      [0, 'Remove the change for Scanner Gateway from this solution?', undefined],
    ])('names %i documents of other solutions in the removal confirmation', async (count, confirmation, notice) => {
      const wrapper = await mountWith({ deltas: DELTAS.map((delta, index) => (index === 1 ? { ...delta, documentsInOtherSolutions: count } : delta)) })
      await wrapper.findAll('[data-testid="delta-remove"]')[0]!.trigger('click')
      await flushPromises()
      expect(document.body.textContent).toContain(confirmation)
      const warning = document.querySelector('[data-testid="delta-remove-documents"]')
      if (notice) expect(warning!.textContent).toContain(notice)
      else expect(warning).toBeNull()
      // the removal is not blocked
      document.querySelector<HTMLButtonElement>('[data-testid="delta-remove-confirm"]')!.click()
      await flushPromises()
      expect(wrapper.api.deltaDeletes).toEqual([DELTAS[1]!.id])
      wrapper.unmount()
    })

    // spec platform/optimistic-locking "Deleting with a stale version", "Conflict on the screen"
    it('sends the version of the delta as If-Match when it is removed', async () => {
      const wrapper = await mountWith({ deltas: DELTAS.map((delta, index) => (index === 1 ? { ...delta, version: 5 } : delta)) })
      await wrapper.findAll('[data-testid="delta-remove"]')[0]!.trigger('click')
      await flushPromises()
      document.querySelector<HTMLButtonElement>('[data-testid="delta-remove-confirm"]')!.click()
      await flushPromises()
      expect(wrapper.api.ifMatches).toEqual(['"5"'])
      expect(wrapper.api.deltaDeletes).toEqual([DELTAS[1]!.id])
      wrapper.unmount()
    })

    it('keeps the delta and shows the notice when it was changed meanwhile, and reads the list again on "Reload"', async () => {
      const wrapper = await mountWith({ staleOnce: true })
      await wrapper.findAll('[data-testid="delta-remove"]')[0]!.trigger('click')
      await flushPromises()
      document.querySelector<HTMLButtonElement>('[data-testid="delta-remove-confirm"]')!.click()
      await flushPromises()
      expect(document.querySelector('[data-testid="stale-version-notice"]')?.textContent).toContain('Changed by someone else meanwhile')
      expect(wrapper.api.deltaDeletes).toEqual([])
      expect(deltaRows(wrapper)).toHaveLength(3)
      const listReads = wrapper.api.deltaQueries.length
      ;(document.querySelector('[data-testid="stale-version-reload"]') as HTMLElement).click()
      await flushPromises()
      expect(document.querySelector('[data-testid="stale-version-notice"]')).toBeNull()
      expect(wrapper.api.deltaQueries.length).toBeGreaterThan(listReads)
      wrapper.unmount()
    })

    it('shows the generic error, not the notice, when the removal is answered with 428', async () => {
      const wrapper = await mountWith({ answer428: true })
      await wrapper.findAll('[data-testid="delta-remove"]')[0]!.trigger('click')
      await flushPromises()
      document.querySelector<HTMLButtonElement>('[data-testid="delta-remove-confirm"]')!.click()
      await flushPromises()
      expect(document.querySelector('[data-testid="stale-version-notice"]')).toBeNull()
      expect(document.body.textContent).toContain('could not be removed')
      wrapper.unmount()
    })

    it('removes a delta only after the confirmation', async () => {
      const wrapper = await mountWith()
      await wrapper.findAll('[data-testid="delta-remove"]')[2]!.trigger('click')
      await flushPromises()
      expect(document.body.textContent).toContain('Remove the change for Warehouse Management from this solution?')
      document.querySelector<HTMLButtonElement>('[data-testid="delta-remove-cancel"]')!.click()
      await flushPromises()
      expect(wrapper.api.deltaDeletes).toEqual([])
      expect(deltaRows(wrapper)).toHaveLength(3)
      await wrapper.findAll('[data-testid="delta-remove"]')[2]!.trigger('click')
      await flushPromises()
      document.querySelector<HTMLButtonElement>('[data-testid="delta-remove-confirm"]')!.click()
      await flushPromises()
      expect(wrapper.api.deltaDeletes).toEqual(['ae000000-0000-4000-8000-000000000003'])
      expect(deltaRows(wrapper).map((row) => row[1])).toEqual(['Scanner Gateway', 'Warehouse Cloud'])
      expect(baselineRow(wrapper, 'Warehouse Management').find('[data-testid="baseline-retire"]').exists()).toBe(true)
      wrapper.unmount()
    })

    it.each([
      ['without solution:write', { me: ME_SOLUTION_VIEWER }],
      [
        'for an implemented solution',
        { solutions: SOLUTIONS.map((candidate) => (candidate.id === ERP ? { ...candidate, status: 'implemented' as const } : candidate)) },
      ],
    ])('shows the list without write actions %s', async (_, options) => {
      const wrapper = await mountWith(options)
      expect(deltaRows(wrapper)).toHaveLength(3)
      expect(wrapper.find('[data-testid="delta-new"]').exists()).toBe(false)
      expect(wrapper.find('[data-testid="delta-remove"]').exists()).toBe(false)
      expect(wrapper.find('[data-testid="baseline-retire"]').exists()).toBe(false)
      expect(baselineRow(wrapper, 'Warehouse Management').find('[data-testid="baseline-retiring"]').exists()).toBe(true)
      wrapper.unmount()
    })

    // spec solution/solution-deltas "Load more deltas on the page \"Solution\"" and
    // solution/solution-baseline "Delta type of a baseline entry" (design D0 of us-043-diff-view)
    it('shows 50 of 60 deltas with the total and loads the rest with "Load more"', async () => {
      const wrapper = await mountWith({ deltas: manyDeltas(60) })
      expect(deltaRows(wrapper)).toHaveLength(50)
      expect(wrapper.get('[data-testid="deltas-total"]').text()).toBe('50 of 60 changes')
      await wrapper.get('[data-testid="deltas-more"]').trigger('click')
      await flushPromises()
      expect(deltaRows(wrapper)).toHaveLength(60)
      expect(new Set(deltaRows(wrapper).map((row) => row[1])).size).toBe(60)
      expect(wrapper.api.deltaQueries.at(-1)!.get('cursor')).toBe('dcursor-1')
      expect(wrapper.find('[data-testid="deltas-more"]').exists()).toBe(false)
      wrapper.unmount()
    })

    it('offers no "Load more" for exactly one page of 50 deltas', async () => {
      const wrapper = await mountWith({ deltas: manyDeltas(50) })
      expect(deltaRows(wrapper)).toHaveLength(50)
      expect(wrapper.find('[data-testid="deltas-more"]').exists()).toBe(false)
      wrapper.unmount()
    })

    it('loads the first page again after a capture', async () => {
      const wrapper = await mountWith({ deltas: manyDeltas(60) })
      await wrapper.get('[data-testid="deltas-more"]').trigger('click')
      await flushPromises()
      await baselineRow(wrapper, 'CRM-Legacy').get('[data-testid="baseline-retire"]').trigger('click')
      await flushPromises()
      expect(deltaRows(wrapper)).toHaveLength(50)
      expect(wrapper.get('[data-testid="deltas-total"]').text()).toBe('50 of 61 changes')
      expect(wrapper.api.deltaQueries.at(-1)!.get('cursor')).toBeNull()
      wrapper.unmount()
    })

    it('marks a baseline row whose delta is not on the loaded page', async () => {
      // 60 new deltas sort before the modification of ERP-Core, which is on the second page
      const wrapper = await mountWith({ deltas: [...manyDeltas(60), MODIFIED_ERP] })
      expect(deltaRows(wrapper).some((row) => row[1] === 'ERP-Core')).toBe(false)
      expect(baselineRow(wrapper, 'ERP-Core').get('[data-testid="baseline-modified"]').text()).toBe('Modified')
      wrapper.unmount()
    })

    it('links to the comparison when the solution has deltas, and not without', async () => {
      const wrapper = await mountWith()
      expect(wrapper.get('[data-testid="delta-compare"]').attributes('href')).toBe(`/solutions/${ERP}/diff`)
      wrapper.unmount()
      const empty = await mountWith({ deltas: [] })
      expect(empty.find('[data-testid="delta-compare"]').exists()).toBe(false)
      empty.unmount()
    })

    // spec solution/solution-conflicts "Warnings on the screen \"Solution\"", "Warning after saving"
    // and "Marker in the baseline" (US-044 AC1, AC3, AC5; design D4 of us-044-conflict-warning)
    describe('conflicts', () => {
      // Warehouse Management (103) is retired by the solution; CRM-Legacy (101) is not changed by it
      function conflictLines(wrapper: VueWrapper, name: string) {
        const row = wrapper
          .findAll('[data-testid="deltas-table"] tbody tr')
          .find((candidate) => candidate.findAll('td')[1]!.text().startsWith(name))!
        return row.findAll('[data-testid="delta-conflict"]').map((line) => line.text())
      }

      it('names one conflict on the entry, links to the solution and counts it in the header', async () => {
        const wrapper = await mountWith({ conflicts: { 103: [CONFLICT_MARIA] } })
        expect(conflictLines(wrapper, 'Warehouse Management')).toEqual(["Also changed in 'Solution A' (owner: Maria)"])
        expect(wrapper.get('[data-testid="delta-conflict-link"]').attributes('href')).toBe(`/solutions/${CONFLICT_MARIA.solutionId}`)
        expect(conflictLines(wrapper, 'Warehouse Cloud')).toEqual([])
        expect(wrapper.get('[data-testid="solution-conflicts"]').text()).toBe(
          '1 change also concerns other active solutions. Please coordinate with their owners.',
        )
        wrapper.unmount()
      })

      it('names two conflicts and counts two changes', async () => {
        const wrapper = await mountWith({
          deltas: [...DELTAS, MODIFIED_ERP],
          conflicts: { 103: [CONFLICT_MARIA, CONFLICT_KURT], 102: [CONFLICT_KURT] },
        })
        expect(conflictLines(wrapper, 'Warehouse Management')).toEqual([
          "Also changed in 'Solution A' (owner: Maria)",
          "Also changed in 'Integration Platform' (owner: Kurt)",
        ])
        expect(wrapper.get('[data-testid="solution-conflicts"]').text()).toBe(
          '2 changes also concern other active solutions. Please coordinate with their owners.',
        )
        wrapper.unmount()
      })

      it('shows no conflict warning without conflicts', async () => {
        const wrapper = await mountWith({ conflicts: { 101: [CONFLICT_MARIA] } })
        expect(wrapper.find('[data-testid="solution-conflicts"]').exists()).toBe(false)
        expect(wrapper.find('[data-testid="delta-conflict"]').exists()).toBe(false)
        wrapper.unmount()
      })

      it('warns after saving a conflicting delta and keeps the warning on the entry', async () => {
        const wrapper = await mountWith({ deltas: [], conflicts: { 101: [CONFLICT_MARIA] } })
        await baselineRow(wrapper, 'CRM-Legacy').get('[data-testid="baseline-retire"]').trigger('click')
        await flushPromises()
        expect(wrapper.get('[data-testid="delta-saved-conflict"]').text()).toContain(
          'Saved. CRM-Legacy is also changed in: Solution A. Please coordinate with their owners.',
        )
        expect(conflictLines(wrapper, 'CRM-Legacy')).toEqual(["Also changed in 'Solution A' (owner: Maria)"])
        wrapper.unmount()
      })

      it('shows no warning after saving a delta without conflicts', async () => {
        const wrapper = await mountWith({ deltas: [] })
        await baselineRow(wrapper, 'CRM-Legacy').get('[data-testid="baseline-retire"]').trigger('click')
        await flushPromises()
        expect(wrapper.find('[data-testid="delta-saved-conflict"]').exists()).toBe(false)
        wrapper.unmount()
      })

      it('marks a baseline entry with one and with two other solutions', async () => {
        const wrapper = await mountWith({
          deltas: [],
          conflicts: { 101: [CONFLICT_MARIA], 102: [CONFLICT_MARIA, CONFLICT_KURT] },
          parallelChangeMetatypes: [APPLICATION],
        })
        const crm = wrapper.findAll('[data-testid="baseline-table"] tbody tr').find((row) => row.text().includes('CRM-Legacy'))!
        expect(crm.get('[data-testid="baseline-parallel"]').text()).toContain('Changed in 1 other solution')
        expect(crm.get('[data-testid="baseline-parallel-names"]').text()).toBe('Solution A')
        const erp = wrapper.findAll('[data-testid="baseline-table"] tbody tr').find((row) => row.text().includes('ERP-Core'))!
        expect(erp.get('[data-testid="baseline-parallel"] [data-testid="baseline-parallel-names"]').text()).toBe(
          'Solution A, Integration Platform',
        )
        expect(erp.get('[data-testid="baseline-parallel"]').text()).toContain('Changed in 2 other solutions')
        expect(wrapper.findAll('[data-testid="baseline-parallel"]')).toHaveLength(2)
        wrapper.unmount()
      })

      it('marks no baseline entry when the metatype does not show parallel changes', async () => {
        const wrapper = await mountWith({ deltas: [], conflicts: { 101: [CONFLICT_MARIA] } })
        expect(wrapper.find('[data-testid="baseline-parallel"]').exists()).toBe(false)
        wrapper.unmount()
      })
    })

    it('hides the write actions after a 409', async () => {
      const wrapper = await mountWith({ completeOnWrite: true })
      await baselineRow(wrapper, 'CRM-Legacy').get('[data-testid="baseline-retire"]').trigger('click')
      await flushPromises()
      expect(wrapper.get('[data-testid="deltas-failure"]').text()).toBe('This solution is completed and can no longer be changed.')
      expect(wrapper.find('[data-testid="delta-new"]').exists()).toBe(false)
      expect(wrapper.find('[data-testid="baseline-retire"]').exists()).toBe(false)
      wrapper.unmount()
    })
  })

  // spec solution/solution-go-live "Go-live on the page \"Solution\"" (US-152; design D6 of us-152-solution-go-live)

  async function mountGoLive(options: Parameters<typeof solutionApi>[0] = {}, me: unknown = ME_SOLUTION_ARCHITECT) {
    const router = testRouter()
    await router.push(`/solutions/${SOLUTIONS[0]!.id}`)
    const api = solutionApi({ me, deltas: [MODIFIED_ERP], ...options })
    const wrapper = mount(SolutionPage, {
      props: { id: SOLUTIONS[0]!.id, fetchFn: api.fetch },
      global: { plugins: [ui, router] },
      attachTo: document.body,
    })
    await flushPromises()
    return Object.assign(wrapper, { api })
  }

  function body(testId: string): HTMLElement | null {
    return document.body.querySelector(`[data-testid="${testId}"]`)
  }

  it('offers "Go live" only with solution:write while the solution is not completed', async () => {
    const architect = await mountGoLive()
    expect(architect.find('[data-testid="solution-go-live"]').exists()).toBe(true)
    architect.unmount()
    const viewer = await mountGoLive({}, ME_SOLUTION_VIEWER)
    expect(viewer.find('[data-testid="solution-go-live"]').exists()).toBe(false)
    viewer.unmount()
    const implemented = await mountGoLive({ solutions: [{ ...SOLUTIONS[0]!, status: 'implemented' }] })
    expect(implemented.find('[data-testid="solution-go-live"]').exists()).toBe(false)
    implemented.unmount()
    document.body.innerHTML = ''
  })

  it('confirms the go-live with the counts and shows the result', async () => {
    const wrapper = await mountGoLive({ openIssues: OPEN_ISSUES })
    await wrapper.get('[data-testid="solution-go-live"]').trigger('click')
    await flushPromises()
    expect(body('go-live-counts')!.textContent).toContain('1 entity is changed')
    expect(body('go-live-violations')!.textContent).toContain('2 values do not fit the current metamodel')
    ;(body('go-live-confirm-button') as HTMLButtonElement).click()
    await flushPromises()
    expect(wrapper.api.goLives).toEqual([SOLUTIONS[0]!.id])
    expect(wrapper.get('[data-testid="solution-status"]').text()).toBe('Implemented')
    expect(wrapper.get('[data-testid="solution-open-issues"]').text()).toContain('Mandatory value missing')
    expect(wrapper.find('[data-testid="solution-go-live"]').exists()).toBe(false)
    wrapper.unmount()
    document.body.innerHTML = ''
  })

  // spec solution/solution-go-live "Deltas on deleted entities" (s17-entity-delete)
  it('marks a delta of a deleted entity, names it in the confirmation and blocks the go-live', async () => {
    const wrapper = await mountGoLive({ deletedEntities: [MODIFIED_ERP.entityId!] })
    expect(wrapper.find(`[data-testid="delta-entity-deleted-${MODIFIED_ERP.id}"]`).exists()).toBe(true)
    expect(wrapper.get('[data-testid="solution-deletion-conflicts"]').text()).toContain('1 change concerns a deleted entity')
    await wrapper.get('[data-testid="solution-go-live"]').trigger('click')
    await flushPromises()
    expect(body('go-live-deletion-conflicts')!.textContent).toContain('1 change concerns a deleted entity (ERP-Core)')
    expect(body('go-live-confirm-button')!.hasAttribute('disabled')).toBe(true)
    wrapper.unmount()
    document.body.innerHTML = ''
  })

  it('marks no delta and offers the go-live when no entity is deleted', async () => {
    const wrapper = await mountGoLive()
    expect(wrapper.find('[data-testid^="delta-entity-deleted-"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="solution-deletion-conflicts"]').exists()).toBe(false)
    await wrapper.get('[data-testid="solution-go-live"]').trigger('click')
    await flushPromises()
    expect(body('go-live-deletion-conflicts')).toBeNull()
    expect(body('go-live-confirm-button')!.hasAttribute('disabled')).toBe(false)
    wrapper.unmount()
    document.body.innerHTML = ''
  })

  it('shows the message of the 409 entity-deleted when the entity was deleted after the preview', async () => {
    const wrapper = await mountGoLive()
    await wrapper.get('[data-testid="solution-go-live"]').trigger('click')
    await flushPromises()
    wrapper.api.deletedEntities.push(MODIFIED_ERP.entityId!)
    ;(body('go-live-confirm-button') as HTMLButtonElement).click()
    await flushPromises()
    expect(document.body.textContent).toContain('An entity of a change is deleted')
    wrapper.unmount()
    document.body.innerHTML = ''
  })

  it('opens the merge dialog first when conflicts exist, then the confirmation', async () => {
    const wrapper = await mountGoLive({ goLiveConflicts: [goLiveConflict(MODIFIED_ERP.id)] })
    await wrapper.get('[data-testid="solution-go-live"]').trigger('click')
    await flushPromises()
    expect(body('merge-dialog')).not.toBeNull()
    expect(body('go-live-confirm')).toBeNull()
    const radio = [...document.body.querySelectorAll('[data-testid^="merge-choice-"] button[role="radio"], [data-testid^="merge-choice-"] input[type="radio"]')].find(
      (candidate) => candidate.getAttribute('value') === 'delta',
    ) as HTMLElement
    radio.click()
    await flushPromises()
    ;(body('merge-apply') as HTMLButtonElement).click()
    await flushPromises()
    expect(wrapper.api.resolutions).toHaveLength(1)
    expect(body('go-live-confirm')).not.toBeNull()
    wrapper.unmount()
    document.body.innerHTML = ''
  })

  // spec solution/solution-go-live "Resolve open issues on the page \"Solution\"" and "Snapshot
  // values at the go-live" (US-153 AC2, US-154 AC4; design D7 of us-153-open-issues)
  describe('open issues', () => {
    const IMPLEMENTED = { ...SOLUTIONS[0]!, status: 'implemented' as const, openIssueCount: 2 }

    async function mountImplemented(me: unknown, issues = OPEN_ISSUES) {
      const router = testRouter()
      await router.push(`/solutions/${IMPLEMENTED.id}`)
      const api = solutionApi({ me, solutions: [IMPLEMENTED], openIssues: issues })
      const wrapper = mount(SolutionPage, {
        props: { id: IMPLEMENTED.id, fetchFn: api.fetch },
        global: { plugins: [ui, router] },
        attachTo: document.body,
      })
      await flushPromises()
      return Object.assign(wrapper, { api })
    }

    afterEach(() => {
      document.body.innerHTML = ''
    })

    it('shows the status of every issue', async () => {
      const resolved = { ...OPEN_ISSUES[1]!, status: 'resolved' as const, resolution: 'automatic' as const }
      const wrapper = await mountImplemented(ME_SOLUTION_VIEWER, [OPEN_ISSUES[0]!, resolved])
      expect(wrapper.get(`[data-testid="open-issue-status-${OPEN_ISSUES[0]!.id}"]`).text()).toBe('Open')
      expect(wrapper.get(`[data-testid="open-issue-status-${resolved.id}"]`).text()).toBe('Resolved by the metamodel')
      wrapper.unmount()
    })

    it.each([
      ['solution:write', ME_SOLUTION_ARCHITECT, true],
      ['entity:write', ME_CATALOG_WRITER, true],
      ['only entity:read', ME_SOLUTION_VIEWER, false],
    ])('offers "Resolve" with %s: %s', async (_label, me, offered) => {
      const wrapper = await mountImplemented(me)
      expect(wrapper.find('[data-testid="open-issues-resolve"]').exists()).toBe(offered)
      wrapper.unmount()
    })

    it('offers no "Resolve" when every issue is resolved', async () => {
      const resolved = OPEN_ISSUES.map((issue) => ({ ...issue, status: 'resolved' as const, resolution: 'value' as const }))
      const wrapper = await mountImplemented(ME_SOLUTION_ARCHITECT, resolved)
      expect(wrapper.find('[data-testid="open-issues-resolve"]').exists()).toBe(false)
      wrapper.unmount()
    })

    it('resolves the issues in the dialog and shows them as resolved', async () => {
      const wrapper = await mountImplemented(ME_SOLUTION_ARCHITECT)
      await wrapper.get('[data-testid="open-issues-resolve"]').trigger('click')
      await flushPromises()
      const input = (issue: string) =>
        document.body.querySelector<HTMLInputElement>(`input[data-testid="open-issue-value-${issue}"], [data-testid="open-issue-value-${issue}"] input`)!
      input(OPEN_ISSUES[0]!.id).value = 'sales@example.com'
      input(OPEN_ISSUES[0]!.id).dispatchEvent(new Event('input'))
      input(OPEN_ISSUES[1]!.id).value = '100'
      input(OPEN_ISSUES[1]!.id).dispatchEvent(new Event('input'))
      await flushPromises()
      document.body.querySelector<HTMLButtonElement>('[data-testid="open-issues-apply"]')!.click()
      await flushPromises()
      expect(wrapper.api.issueResolutions).toHaveLength(1)
      expect(wrapper.get(`[data-testid="open-issue-status-${OPEN_ISSUES[0]!.id}"]`).text()).toBe('Resolved')
      expect(wrapper.find('[data-testid="open-issues-resolve"]').exists()).toBe(false)
      wrapper.unmount()
    })

    // spec platform/message-log "Jump to an open issue" (US-172 AC4, design D8 of us-172-message-log)
    describe('the request of the message log', () => {
      beforeEach(() => {
        jumpState.issue = undefined
      })

      it('opens the dialog with the cursor in the input of the issue for a person who may resolve it, and ends the request', async () => {
        const first = OPEN_ISSUES[1]!
        requestIssue({ solutionId: IMPLEMENTED.id, issueId: first.id })
        const wrapper = await mountImplemented(ME_SOLUTION_ARCHITECT)
        expect(document.body.querySelector('[data-testid="open-issues-dialog"]')).not.toBeNull()
        const input = document.body.querySelector<HTMLInputElement>(`[data-testid="open-issue-entry-${first.id}"] input`)!
        expect(document.activeElement).toBe(input)
        expect(jumpState.issue).toBeUndefined()
        wrapper.unmount()
      })

      it('shows the list and focuses the row of the issue without solution:write and entity:write: no dialog', async () => {
        const target = OPEN_ISSUES[0]!
        requestIssue({ solutionId: IMPLEMENTED.id, issueId: target.id })
        const wrapper = await mountImplemented(ME_SOLUTION_VIEWER)
        expect(document.body.querySelector('[data-testid="open-issues-dialog"]')).toBeNull()
        expect(document.activeElement).toBe(wrapper.get(`[data-testid="open-issue-${target.id}"]`).element)
        expect(jumpState.issue).toBeUndefined()
        wrapper.unmount()
      })

      it('shows the list with the state of the issue when it is not pending any more', async () => {
        const resolved = { ...OPEN_ISSUES[0]!, status: 'resolved' as const, resolution: 'value' as const }
        requestIssue({ solutionId: IMPLEMENTED.id, issueId: resolved.id })
        const wrapper = await mountImplemented(ME_SOLUTION_ARCHITECT, [resolved, OPEN_ISSUES[1]!])
        expect(document.body.querySelector('[data-testid="open-issues-dialog"]')).toBeNull()
        expect(document.activeElement).toBe(wrapper.get(`[data-testid="open-issue-${resolved.id}"]`).element)
        expect(wrapper.get(`[data-testid="open-issue-status-${resolved.id}"]`).text()).toBe('Resolved')
        wrapper.unmount()
      })

      it('leaves the request of another solution alone, and the page without a request unchanged', async () => {
        requestIssue({ solutionId: '5d000000-0000-4000-8000-0000000000ff', issueId: OPEN_ISSUES[0]!.id })
        const wrapper = await mountImplemented(ME_SOLUTION_ARCHITECT)
        expect(document.body.querySelector('[data-testid="open-issues-dialog"]')).toBeNull()
        expect(jumpState.issue).toBeDefined()
        jumpState.issue = undefined
        wrapper.unmount()
      })
    })

    it('shows values only a snapshot keeps once in the merge dialog, then the confirmation', async () => {
      const kept = goLiveConflict(MODIFIED_ERP.id, { kind: 'not-in-metamodel', label: 'Cost Center', before: null, current: null, after: 'CC-100' })
      const wrapper = await mountGoLive({ goLiveConflicts: [kept] })
      await wrapper.get('[data-testid="solution-go-live"]').trigger('click')
      await flushPromises()
      expect(body('merge-dialog')).not.toBeNull()
      ;(body('merge-apply') as HTMLButtonElement).click()
      await flushPromises()
      expect(body('merge-dialog')).toBeNull()
      expect(body('go-live-confirm')).not.toBeNull()
      expect(body('go-live-not-in-metamodel')!.textContent).toContain('1 value only this solution keeps becomes an open issue')
      wrapper.unmount()
    })
  })

  // navigation/navigation-tree "Place a solution" (US-097; design D5 of us-095-navigation-tree-items)
  describe('Place in navigation', () => {
    const ID = '5d000000-0000-4000-8000-000000000002'
    const withPermissions = (...permissions: string[]) => ({
      ...ME_SOLUTION_VIEWER,
      permissions: permissions.map((permission) => ({ permission, grantedBy: [] })),
    })

    async function placeable(me: unknown) {
      clearTree()
      const recorded: TreeRequest[] = []
      const router = testRouter()
      await router.push(`/solutions/${ID}`)
      const api = solutionApi({ me })
      const wrapper = mount(SolutionPage, {
        props: { id: ID, fetchFn: navigationApi({ recorded, fallback: api.fetch }) },
        global: { plugins: [ui, router] },
        attachTo: document.body,
      })
      await flushPromises()
      return { wrapper, recorded }
    }

    it('places the solution, and the request carries referenceId', async () => {
      const { wrapper, recorded } = await placeable(withPermissions('portal:read', 'entity:read', 'viewpoint:manage'))
      await wrapper.get('[data-testid="place-in-navigation"]').trigger('click')
      await flushPromises()
      expect(document.body.querySelector('[role="dialog"]')?.textContent).toContain('Place ERP Extension Logistics in the navigation')
      document.body.querySelector<HTMLElement>('[data-testid="place-submit"]')!.click()
      await flushPromises()
      expect(recorded.at(-1)).toEqual({
        path: `/api/v1/tree-nodes/${ROOT_ID}/items`,
        method: 'POST',
        body: { itemType: 'solution', referenceId: ID, displayLabel: null },
      })
      expect(document.body.querySelector('[data-testid="place-error"]')?.textContent ?? null).toBeNull()
      expect(wrapper.get('[data-testid="place-done"]').text()).toBe('Placed in Repository.')
      wrapper.unmount()
    })

    it.each([
      ['a reader', ['portal:read', 'entity:read']],
      ['viewpoint:manage without entity:read', ['portal:read', 'viewpoint:manage']],
    ])('offers no placing to %s', async (_name, permissions) => {
      const { wrapper } = await placeable(withPermissions(...permissions))
      expect(wrapper.find('[data-testid="place-in-navigation"]').exists()).toBe(false)
      wrapper.unmount()
    })
  })
})

describe('SolutionPage names its tab', () => {
  it('after the name of the solution', async () => {
    const tab = fakeTab()
    try {
      await mountPage(SOLUTIONS[0]!.id)
      expect(tab.title).toBe(SOLUTIONS[0]!.name)
    } finally {
      tab.restore()
    }
  })
})
