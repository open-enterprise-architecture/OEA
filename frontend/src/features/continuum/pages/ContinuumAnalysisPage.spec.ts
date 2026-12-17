import ui from '@nuxt/ui/vue-plugin'
import USelect from '@nuxt/ui/components/Select.vue'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import {
  ABBS,
  BASELINE,
  CATEGORIES,
  DRIFT,
  ME_ANALYST,
  ME_ANALYST_ADMIN,
  SOLUTION_IAM,
  TARGET_2027,
  analysisApi,
  detailOf,
  driftEntry,
  trmEntry,
  type AnalysisOptions,
  type FakeAbb,
} from '../../../test/continuumAnalysis'
import type { RecordedRequest } from '../../../test/fetch'
import { testRouter } from '../../../test/router'
import { router as appRouter } from '../../../router'
import { detailsState } from '../../../shared/state/entityDetails'
import { session } from '../../../shared/state/session'
import AnalysisScopeSelect from '../components/AnalysisScopeSelect.vue'
import ContinuumAnalysisPage from './ContinuumAnalysisPage.vue'

// spec continuum/abb-coverage (screen requirement "Screen \"Conformance analysis\" with the ABB coverage", coverage detail) and
// continuum/standards-drift (section "Standards drift") on SCR-036 (us-118-abb-coverage D9)

const mounted: VueWrapper[] = []

async function open(query = '', options: AnalysisOptions = {}) {
  const recorded: RecordedRequest[] = options.recorded ?? []
  session.me = (options.me ?? ME_ANALYST) as never
  const router = testRouter()
  await router.push(`/continuum/analysis${query}`)
  const wrapper = mount(ContinuumAnalysisPage, { props: { fetchFn: analysisApi({ ...options, recorded }) }, global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  await flushPromises()
  return { wrapper, router, recorded }
}

const byId = (testid: string) => document.querySelector<HTMLElement>(`[data-testid="${testid}"]`)
const all = (testid: string) => [...document.querySelectorAll<HTMLElement>(`[data-testid="${testid}"]`)]
const text = (testid: string) => byId(testid)?.textContent?.replace(/\s+/g, ' ').trim()
const coverageCalls = (recorded: RecordedRequest[]) => recorded.filter((request) => request.path.startsWith('/api/v1/continuum/coverage?'))
const driftCalls = (recorded: RecordedRequest[]) => recorded.filter((request) => request.path.startsWith('/api/v1/continuum/drift?'))
const queryOf = (path: string | undefined) => Object.fromEntries(new URL(path ?? '', 'http://fake').searchParams)

async function type(testid: string, value: string) {
  const input = byId(testid) as HTMLInputElement
  input.value = value
  input.dispatchEvent(new Event('input'))
  await new Promise((resolve) => setTimeout(resolve, 350))
  await flushPromises()
}

const manyAbbs = (count: number, uncovered: number): FakeAbb[] =>
  Array.from({ length: count }, (_, index) => ({ entityId: 1000 + index, name: `ABB ${String(index).padStart(2, '0')}`, level: 'organization', conforming: index < uncovered ? 0 : 1 }))

beforeEach(() => {
  detailsState.stack = []
})

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
})

describe('the summary and the table of the coverage (US-118 AC1)', () => {
  it('shows 5 approved ABBs, 2 without coverage and the gap rate 40% and marks the two gaps', async () => {
    await open()
    expect(text('coverage-approved')).toBe('5')
    expect(text('coverage-uncovered')).toBe('2')
    expect(text('coverage-rate')).toBe('40%')
    const rows = all('coverage-row')
    expect(rows).toHaveLength(5)
    const gaps = rows.filter((row) => row.querySelector('[data-testid="coverage-badge"]')?.textContent?.trim() === 'Gap')
    expect(gaps.map((row) => row.querySelector('[data-testid="entity-link"]')?.textContent?.trim())).toEqual(['Message Broker', 'Reporting Platform'])
    expect(rows.filter((row) => row.querySelector('[data-testid="coverage-badge"]')?.textContent?.trim() === 'Covered')).toHaveLength(3)
    expect(text('coverage-hint')).toBe('Counts include only values you may read.')
  })

  it('shows the counts of the conforming entities and of the entities via SBB apart', async () => {
    await open()
    const iam = all('coverage-row').find((row) => row.textContent?.includes('Enterprise IAM'))!
    expect(iam.querySelector('[data-testid="coverage-conforming"]')?.textContent).toBe('0')
    expect(iam.querySelector('[data-testid="coverage-via"]')?.textContent).toBe('1')
    expect(iam.querySelector('[data-testid="coverage-sbbs"]')?.textContent?.trim()).toBe('Keycloak')
    expect(iam.querySelector('[data-testid="coverage-level"]')?.textContent?.trim()).toBe('organization')
  })

  // the number of implementing SBBs and the text of the cell: 5 are named, a 6th is counted
  it.each([
    { count: 5, shown: 'SBB 1, SBB 2, SBB 3, SBB 4, SBB 5' },
    { count: 6, shown: 'SBB 1, SBB 2, SBB 3, SBB 4, SBB 5 +1' },
  ])('names 5 implementing SBBs and counts the rest ($count SBBs)', async ({ count, shown }) => {
    const sbbs = Array.from({ length: count }, (_, index) => `SBB ${index + 1}`)
    await open('', { abbs: [{ entityId: 810, name: 'Wide ABB', level: 'organization', conforming: 1, sbbs: sbbs }] })
    expect(all('coverage-row')[0]!.querySelector('[data-testid="coverage-sbbs"]')?.textContent?.trim()).toBe(shown)
  })

  // the share of the ABBs without coverage and its text: the rate as answered, "–" without approved ABBs
  it.each([
    { abbs: manyAbbs(52, 14), rate: '26.9%' },
    { abbs: manyAbbs(8, 1), rate: '12.5%' },
    { abbs: manyAbbs(4, 0), rate: '0%' },
    { abbs: manyAbbs(4, 4), rate: '100%' },
  ])('shows the gap rate $rate', async ({ abbs, rate }) => {
    await open('', { abbs })
    expect(text('coverage-rate')).toBe(rate)
  })

  it('shows "–" for the gap rate without approved ABBs', async () => {
    await open('', { abbs: [], abbCount: 3 })
    expect(text('coverage-rate')).toBe('–')
    expect(text('coverage-approved')).toBe('0')
  })

  it('marks a restricted level and leaves the level of the others', async () => {
    await open('', { abbs: [{ entityId: 820, name: 'Hidden Level', levelRestricted: true, conforming: 1 }, { entityId: 821, name: 'Open Level', level: 'organization', conforming: 1 }] })
    const levels = all('coverage-level').map((cell) => cell.textContent?.trim())
    expect(levels).toEqual(['Restricted', 'organization'])
  })
})

describe('the detail of an ABB (US-118 AC2)', () => {
  it('opens a panel with the implementing SBBs, the conforming entities and the entities via SBB as links', async () => {
    await open('', { abbs: [{ entityId: 830, name: 'Enterprise IAM', level: 'organization', conforming: 1, via: 1, sbbs: ['Keycloak', 'Okta'] }] })
    byId('coverage-show')!.click()
    await flushPromises()
    await flushPromises()
    expect(document.body.textContent).toContain('Coverage of Enterprise IAM')
    const sbbs = all('coverage-detail-sbb')
    expect(sbbs.map((entry) => entry.querySelector('[data-testid="entity-link"]')?.textContent?.trim())).toEqual(['Keycloak', 'Okta'])
    expect(sbbs[0]!.querySelector('[data-testid="coverage-detail-sbb-status"]')?.textContent?.trim()).toBe('approved')
    expect(all('coverage-detail-entity').map((entry) => entry.querySelector('[data-testid="entity-link"]')?.textContent?.trim())).toEqual(['Conformer 1'])
    const instance = byId('coverage-detail-instance')!
    expect(instance.querySelector('[data-testid="entity-link"]')?.textContent?.trim()).toBe('Instance 1')
    expect(instance.textContent).toContain('via Keycloak')
    expect(byId('coverage-detail-approval')?.textContent?.trim()).toBe('Approved')
  })

  it('opens the details of an entity chosen in the panel', async () => {
    await open('', { abbs: [{ entityId: 830, name: 'Enterprise IAM', conforming: 1, via: 0 }] })
    byId('coverage-show')!.click()
    await flushPromises()
    await flushPromises()
    ;(byId('coverage-detail-entity')!.querySelector('[data-testid="entity-link"]') as HTMLElement).click()
    await flushPromises()
    expect(detailsState.stack).toHaveLength(1)
    expect(detailsState.stack[0]).toMatchObject({ entityId: 1000, name: 'Conformer 1' })
  })

  // the number of conforming entities, the number listed and "+n more"
  it.each([
    { count: 200, more: false },
    { count: 201, more: true },
  ])('writes "+1 more" only beyond the 200 listed ($count conforming entities)', async ({ count, more }) => {
    const abb: FakeAbb = { entityId: 831, name: 'API Gateway', conforming: count }
    await open('', { abbs: [abb] })
    byId('coverage-show')!.click()
    await flushPromises()
    await flushPromises()
    expect(all('coverage-detail-entity')).toHaveLength(200)
    expect(Boolean(byId('coverage-detail-conforming-more'))).toBe(more)
    if (more) expect(text('coverage-detail-conforming-more')).toBe('+1 more')
    expect(byId('coverage-detail-conforming')!.querySelector('h3')?.textContent).toContain(`(${count})`)
  })

  it('shows "Restricted" for the restricted status of an SBB and no badge', async () => {
    const abb: FakeAbb = { entityId: 832, name: 'Secret ABB', conforming: 1, sbbs: ['Hidden SBB'] }
    const detail = detailOf(abb)
    detail.implementingSbbs = [{ entityId: 8320, name: 'Hidden SBB', governanceStatus: null, governanceStatusRestricted: true, instanceCount: 0 }]
    await open('', { abbs: [abb], details: { 832: detail } })
    byId('coverage-show')!.click()
    await flushPromises()
    await flushPromises()
    expect(text('coverage-detail-sbb-restricted')).toBe('Restricted')
    expect(byId('coverage-detail-sbb-status')).toBeNull()
  })

  it('shows the failure when the detail cannot be loaded', async () => {
    session.me = ME_ANALYST as never
    const router = testRouter()
    await router.push('/continuum/analysis')
    const known = analysisApi({ abbs: [{ entityId: 833, name: 'Gone', conforming: 1 }] })
    const failing: typeof fetch = async (input, init) => {
      const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://fake')
      return /\/coverage\/\d+$/.test(url.pathname) ? new Response('{}', { status: 404, headers: { 'Content-Type': 'application/problem+json' } }) : known(input, init)
    }
    const wrapper = mount(ContinuumAnalysisPage, { props: { fetchFn: failing }, global: { plugins: [ui, router] }, attachTo: document.body })
    mounted.push(wrapper)
    await flushPromises()
    await flushPromises()
    byId('coverage-show')!.click()
    await flushPromises()
    await flushPromises()
    expect(byId('coverage-detail-failure')).not.toBeNull()
  })
})

describe('empty states (US-118 AC3)', () => {
  it('shows the text for no ABB and "Open library" to the library', async () => {
    await open('', { abbs: [], abbCount: 0 })
    expect(text('coverage-empty')).toContain('No architecture building blocks yet. Create them in the Enterprise Continuum library first.')
    const link = byId('coverage-open-library')!
    expect(link.textContent?.trim()).toBe('Open library')
    expect(link.getAttribute('href')).toBe('/continuum')
    expect(byId('coverage-table')).toBeNull()
  })

  it('shows "No approved ABBs" when ABBs exist but none is approved', async () => {
    await open('', { abbs: [], abbCount: 3 })
    expect(text('coverage-no-approved')).toBe('No approved ABBs. The coverage counts approved architecture building blocks only.')
    expect(byId('coverage-empty')).toBeNull()
  })

  it('shows "No ABB matches the filters." for a name that matches nothing', async () => {
    await open('?q=zzz')
    expect(text('coverage-no-match')).toBe('No ABB matches the filters.')
    expect(text('coverage-approved')).toBe('5')
  })
})

describe('the scope', () => {
  it('offers the repository, the plateaus that are not realized and the active solutions, also with entity:read only', async () => {
    await open('', { plateaus: [BASELINE, TARGET_2027, { id: 'b1000000-0000-4000-8000-0000000000a2', name: 'Phase 1', status: 'transition' }], solutions: [SOLUTION_IAM, { id: 's1000000-0000-4000-8000-0000000000a2', name: 'Old', status: 'implemented' }, { id: 's1000000-0000-4000-8000-0000000000a3', name: 'Dropped', status: 'archived' }] })
    const wrapper = mounted[0]!
    const items = ((wrapper.findComponent(USelect).vm.$props as unknown as { items: { label: string; type?: string }[] }).items).map((item) => (item.type === 'label' ? `# ${item.label}` : item.label))
    expect(items).toEqual(['Whole repository', '# Plateaus', 'Baseline 2026', 'Target 2027', 'Phase 1', '# Solutions', 'IAM Cleanup'])
  })

  it('loads both sections with the plateau as scope and keeps it in the URL', async () => {
    const { router, recorded } = await open(`?plateau=${TARGET_2027.id}`)
    expect(queryOf(coverageCalls(recorded)[0]?.path)).toMatchObject({ plateauId: TARGET_2027.id })
    expect(queryOf(driftCalls(recorded)[0]?.path)).toMatchObject({ plateauId: TARGET_2027.id })
    expect(router.currentRoute.value.query.plateau).toBe(TARGET_2027.id)
  })

  it('reloads both sections with plateauId and keeps it in the URL when a plateau is chosen, and solutionId for a solution', async () => {
    const { wrapper, router, recorded } = await open()
    const select = wrapper.findComponent(AnalysisScopeSelect)
    select.vm.$emit('update:modelValue', `plateau:${TARGET_2027.id}`)
    await flushPromises()
    await flushPromises()
    expect(queryOf(coverageCalls(recorded).at(-1)?.path).plateauId).toBe(TARGET_2027.id)
    expect(queryOf(driftCalls(recorded).at(-1)?.path).plateauId).toBe(TARGET_2027.id)
    expect(router.currentRoute.value.query).toMatchObject({ plateau: TARGET_2027.id })
    select.vm.$emit('update:modelValue', `solution:${SOLUTION_IAM.id}`)
    await flushPromises()
    await flushPromises()
    expect(queryOf(coverageCalls(recorded).at(-1)?.path)).toMatchObject({ solutionId: SOLUTION_IAM.id })
    expect(queryOf(coverageCalls(recorded).at(-1)?.path).plateauId).toBeUndefined()
    expect(router.currentRoute.value.query.plateau).toBeUndefined()
    expect(router.currentRoute.value.query.solution).toBe(SOLUTION_IAM.id)
    select.vm.$emit('update:modelValue', 'repository')
    await flushPromises()
    expect(router.currentRoute.value.query.solution).toBeUndefined()
  })

  it('falls back to the repository with the message when the server answers 422 for the scope', async () => {
    const { router, recorded } = await open('?plateau=b1000000-0000-4000-8000-0000000000ff')
    expect(byId('analysis-scope-unavailable')?.textContent).toContain('The selected plateau or solution is no longer available')
    expect(router.currentRoute.value.query.plateau).toBeUndefined()
    expect(queryOf(coverageCalls(recorded).at(-1)?.path).plateauId).toBeUndefined()
    expect(text('coverage-approved')).toBe('5')
  })
})

describe('filters, sort and paging of the coverage', () => {
  it('sends the filter and the sort and keeps them in the URL', async () => {
    const { wrapper, router, recorded } = await open()
    // the selects of the page in order: the scope, the filter and the sort of the coverage
    const selects = wrapper.findAllComponents(USelect)
    const filter = selects[1]!
    const sort = selects[2]!
    await filter.setValue('uncovered')
    await flushPromises()
    expect(queryOf(coverageCalls(recorded).at(-1)?.path)).toMatchObject({ coverage: 'uncovered' })
    expect(all('coverage-row')).toHaveLength(2)
    await sort.setValue('gaps')
    await flushPromises()
    expect(queryOf(coverageCalls(recorded).at(-1)?.path)).toMatchObject({ coverage: 'uncovered', sort: 'gaps' })
    expect(router.currentRoute.value.query).toMatchObject({ coverage: 'uncovered', sort: 'gaps' })
    // the summary keeps the figures of all approved ABBs
    expect(text('coverage-approved')).toBe('5')
    expect(text('coverage-rate')).toBe('40%')
  })

  it('takes the filter, the sort and the name from the URL', async () => {
    const { recorded } = await open('?coverage=covered&sort=gaps&q=iam')
    expect(queryOf(coverageCalls(recorded)[0]?.path)).toMatchObject({ coverage: 'covered', sort: 'gaps', q: 'iam' })
    expect(all('coverage-row')).toHaveLength(1)
  })

  it('queries the name after a pause and refuses a 101st character', async () => {
    const { router, recorded } = await open()
    const input = byId('coverage-name') as HTMLInputElement
    expect(input.getAttribute('maxlength')).toBe('100')
    await type('coverage-name', 'x'.repeat(101))
    // the input is rendered again with the shortened text
    expect((byId('coverage-name') as HTMLInputElement).value).toHaveLength(100)
    expect(queryOf(coverageCalls(recorded).at(-1)?.path).q).toHaveLength(100)
    expect(router.currentRoute.value.query.q).toHaveLength(100)
  })

  it('sends the cursor with "Load more" and appends the next page', async () => {
    const { recorded } = await open('', { abbs: manyAbbs(3, 1), pageSize: 2 })
    expect(all('coverage-row')).toHaveLength(2)
    byId('coverage-more')!.click()
    await flushPromises()
    expect(queryOf(coverageCalls(recorded).at(-1)?.path).cursor).toBe('2')
    expect(all('coverage-row')).toHaveLength(3)
    expect(byId('coverage-more')).toBeNull()
  })

  it('shows the failure of the coverage and keeps the drift', async () => {
    await open('', { failCoverage: true })
    expect(byId('coverage-failure')).not.toBeNull()
    expect(all('drift-row').length).toBeGreaterThan(0)
  })
})

describe('the incomplete continuum model', () => {
  it('names the missing parts and links to SCR-030 only for metamodel:write', async () => {
    await open('', { abbs: [], abbCount: 0, missingParts: ['approvedStatus'], me: ME_ANALYST_ADMIN })
    expect(text('coverage-incomplete')).toContain('The continuum model is incomplete')
    expect(text('coverage-incomplete')).toContain('approvedStatus')
    expect(byId('coverage-incomplete-link')?.getAttribute('href')).toBe('/metamodel/continuum')
    expect(byId('coverage-empty')).toBeNull()
    expect(byId('coverage-no-approved')).toBeNull()
  })

  it('shows the notice without the link to a reader', async () => {
    await open('', { abbs: [], abbCount: 0, missingParts: ['approvedStatus'] })
    expect(byId('coverage-incomplete')).not.toBeNull()
    expect(byId('coverage-incomplete-link')).toBeNull()
  })

  it('names the missing part of the drift', async () => {
    await open('', { driftMissingParts: ['deprecatedStatus'] })
    expect(text('drift-incomplete')).toContain('deprecatedStatus')
  })
})

describe('the standards drift (US-119 AC1, AC3)', () => {
  it('shows the counts as two figures and the entities with their type and products', async () => {
    await open()
    expect(text('drift-prohibited-count')).toBe('3')
    expect(text('drift-deprecated-count')).toBe('2')
    const rows = all('drift-row')
    expect(rows).toHaveLength(4)
    expect(rows[0]!.querySelector('[data-testid="entity-link"]')?.textContent?.trim()).toBe('CRM')
    expect(rows[0]!.querySelector('[data-testid="drift-type"]')?.textContent).toBe('Application Component')
    const hr = rows.find((row) => row.textContent?.includes('HR Portal'))!
    expect(hr.querySelector('[data-testid="drift-badge-prohibited"]')?.textContent?.trim()).toBe('Prohibited')
    expect(hr.querySelector('[data-testid="drift-badge-deprecated"]')?.textContent?.trim()).toBe('Deprecated')
  })

  it('shows "Prohibited" in red and "Deprecated" in amber', async () => {
    await open()
    expect(byId('drift-badge-prohibited')!.className).toMatch(/error/)
    expect(byId('drift-badge-deprecated')!.className).toMatch(/warning/)
  })

  it('sends the status when a figure is chosen and shows both again when it is chosen twice', async () => {
    const { router, recorded } = await open()
    byId('drift-prohibited')!.click()
    await flushPromises()
    expect(queryOf(driftCalls(recorded).at(-1)?.path).status).toBe('prohibited')
    expect(all('drift-row').map((row) => row.querySelector('[data-testid="entity-link"]')?.textContent?.trim())).toEqual(['HR Portal', 'Intranet', 'Payroll'])
    expect(byId('drift-prohibited')!.getAttribute('aria-pressed')).toBe('true')
    expect(router.currentRoute.value.query.drift).toBe('prohibited')
    byId('drift-deprecated')!.click()
    await flushPromises()
    expect(queryOf(driftCalls(recorded).at(-1)?.path).status).toBe('deprecated')
    byId('drift-deprecated')!.click()
    await flushPromises()
    expect(queryOf(driftCalls(recorded).at(-1)?.path).status).toBeUndefined()
    expect(all('drift-row')).toHaveLength(4)
  })

  // the number of products of an entity and "+n" behind the 20 listed
  it.each([
    { count: 20, more: false },
    { count: 21, more: true },
  ])('writes "+1" behind the 20 listed products only beyond 20 ($count products)', async ({ count, more }) => {
    const products = Array.from({ length: Math.min(count, 20) }, (_, index) => ({ name: `Product ${index}`, status: 'prohibited' as const }))
    await open('', { drift: [driftEntry(910, 'Many', products, count)] })
    expect(all('drift-product')).toHaveLength(20)
    expect(Boolean(byId('drift-more'))).toBe(more)
    if (more) expect(text('drift-more')).toBe('+1')
  })

  it('opens the details of an entity chosen in the table', async () => {
    await open()
    ;(all('drift-row')[0]!.querySelector('[data-testid="entity-link"]') as HTMLElement).click()
    await flushPromises()
    expect(detailsState.stack[0]).toMatchObject({ entityId: 904, name: 'CRM' })
  })

  it('shows the empty text without drift', async () => {
    await open('', { drift: [] })
    expect(text('drift-empty')).toBe('No entity uses a prohibited or deprecated product.')
    expect(byId('drift-table')).toBeNull()
  })

  it('queries the name of the entity and keeps it in the URL', async () => {
    const { router, recorded } = await open()
    await type('drift-name', 'pay')
    expect(queryOf(driftCalls(recorded).at(-1)?.path).q).toBe('pay')
    expect(router.currentRoute.value.query.dq).toBe('pay')
    expect(all('drift-row')).toHaveLength(1)
  })

  it('sends the cursor with "Load more"', async () => {
    const { recorded } = await open('', { drift: DRIFT, pageSize: 3 })
    expect(all('drift-row')).toHaveLength(3)
    byId('drift-load-more')!.click()
    await flushPromises()
    expect(queryOf(driftCalls(recorded).at(-1)?.path).cursor).toBe('3')
    expect(all('drift-row')).toHaveLength(4)
  })

  it('shows the failure of the drift and keeps the coverage', async () => {
    await open('', { failDrift: true })
    expect(byId('drift-failure')).not.toBeNull()
    expect(all('coverage-row')).toHaveLength(5)
  })
})

const diversityCalls = (recorded: RecordedRequest[]) => recorded.filter((request) => request.path.startsWith('/api/v1/continuum/diversity'))
const rowOf = (name: string) => all('diversity-row').find((row) => row.querySelector('[data-testid="entity-link"]')?.textContent?.trim() === name)!

describe('the technology diversity (US-120 AC1, AC2)', () => {
  it('shows the figures of the scope and one row per category with the badge on the leaf category with potential only', async () => {
    await open()
    expect(text('diversity-category-count')).toBe('4')
    expect(text('diversity-potential-count')).toBe('1')
    expect(text('diversity-missing-count')).toBe('2')
    expect(all('diversity-row')).toHaveLength(4)
    expect(rowOf('Relational').querySelector('[data-testid="diversity-badge"]')).not.toBeNull()
    expect(rowOf('Data Management').querySelector('[data-testid="diversity-badge"]')).toBeNull()
    expect(rowOf('Document').querySelector('[data-testid="diversity-badge"]')).toBeNull()
  })

  it('shows the preferred standard, "No standard" and the counts of a category', async () => {
    await open()
    expect(rowOf('Relational').querySelector('[data-testid="diversity-preferred"]')?.textContent?.trim()).toBe('PostgreSQL')
    expect(rowOf('Document').querySelector('[data-testid="diversity-preferred"]')?.textContent?.trim()).toBe('No standard')
    expect(rowOf('Relational').querySelector('[data-testid="diversity-sbbs"]')?.textContent).toBe('3')
    expect(rowOf('Relational').querySelector('[data-testid="diversity-entities"]')?.textContent).toBe('4')
  })

  it('indents a subcategory by its level', async () => {
    await open()
    const indent = (name: string) => parseFloat((rowOf(name).querySelector('td') as HTMLElement).style.paddingInlineStart)
    expect(indent('Document')).toBeGreaterThan(indent('Data Management'))
  })

  it('sends view and filter only when they are not the defaults, keeps them in the URL and shows the count of all categories without standard', async () => {
    const { wrapper, router, recorded } = await open()
    expect(queryOf(diversityCalls(recorded)[0]?.path)).toEqual({})
    // the selects of the page in order: the scope, the filter and the sort of the coverage, the view and the filter of the diversity
    const selects = wrapper.findAllComponents(USelect)
    await selects[3]!.setValue('potential')
    await flushPromises()
    expect(queryOf(diversityCalls(recorded).at(-1)?.path).view).toBe('potential')
    expect(router.currentRoute.value.query.view).toBe('potential')
    expect(all('diversity-row')).toHaveLength(1)
    await selects[4]!.setValue('all')
    await flushPromises()
    expect(queryOf(diversityCalls(recorded).at(-1)?.path).missingStandards).toBe('all')
    expect(router.currentRoute.value.query.missing).toBe('all')
    expect(text('diversity-missing-count')).toBe('3')
  })

  it('takes the view and the filter from the URL', async () => {
    const { recorded } = await open('?view=missing-standards&missing=all')
    const query = queryOf(diversityCalls(recorded)[0]?.path)
    expect(query.view).toBe('missing-standards')
    expect(query.missingStandards).toBe('all')
  })

  it('ignores a view in the URL that is not a view', async () => {
    const { recorded } = await open('?view=nonsense&missing=nonsense')
    expect(queryOf(diversityCalls(recorded)[0]?.path)).toEqual({})
  })

  it('queries the name after a pause, refuses a 101st character and sends the scope', async () => {
    const { recorded } = await open(`?plateau=${TARGET_2027.id}`)
    expect(queryOf(diversityCalls(recorded)[0]?.path).plateauId).toBe(TARGET_2027.id)
    await type('diversity-name', 'rel')
    expect(queryOf(diversityCalls(recorded).at(-1)?.path).q).toBe('rel')
    await type('diversity-name', 'a'.repeat(100))
    expect(queryOf(diversityCalls(recorded).at(-1)?.path).q).toHaveLength(100)
    await type('diversity-name', 'a'.repeat(101))
    expect(queryOf(diversityCalls(recorded).at(-1)?.path).q).toHaveLength(100)
  })

  it('shows "No category matches the filters." for a name that matches nothing', async () => {
    await open()
    await type('diversity-name', 'zzz')
    expect(byId('diversity-no-match')).not.toBeNull()
  })

  it('shows the empty text without TRM categories', async () => {
    await open('', { categories: [] })
    expect(byId('diversity-empty')).not.toBeNull()
    expect(byId('diversity-table')).toBeNull()
  })

  it('names the missing part of the diversity', async () => {
    await open('', { diversityMissingParts: ['trmCategory'] })
    expect(byId('diversity-incomplete')?.textContent).toContain('trmCategory')
  })

  it('shows the failure of the diversity and keeps the coverage and the drift', async () => {
    await open('', { failDiversity: true })
    expect(byId('diversity-failure')).not.toBeNull()
    expect(all('coverage-row')).toHaveLength(5)
    expect(all('drift-row')).toHaveLength(4)
  })

  it('falls back to the repository when the server answers 422 for the scope', async () => {
    const { router } = await open('?plateau=unknown')
    expect(byId('analysis-scope-unavailable')).not.toBeNull()
    expect(router.currentRoute.value.query.plateau).toBeUndefined()
  })

  it('opens the detail of a category with its SBBs, their role and entities and the entities without product', async () => {
    await open()
    ;(rowOf('Relational').querySelector('[data-testid="diversity-show"]') as HTMLElement).click()
    await flushPromises()
    await flushPromises()
    const sbbs = all('diversity-detail-sbb')
    expect(sbbs).toHaveLength(2)
    expect(sbbs[0]!.textContent).toContain('PostgreSQL')
    expect(sbbs[0]!.querySelector('[data-testid="diversity-detail-role"]')?.textContent?.trim()).toBe('Preferred standard')
    expect(sbbs[0]!.querySelectorAll('[data-testid="diversity-detail-entity"]')).toHaveLength(2)
    expect(sbbs[1]!.textContent).toContain('Restricted')
    expect(text('diversity-detail-without-product')).toContain('Orphan')
  })

  it('shows the failure when the detail cannot be loaded', async () => {
    await open('', { failDiversityDetail: true })
    ;(rowOf('Relational').querySelector('[data-testid="diversity-show"]') as HTMLElement).click()
    await flushPromises()
    await flushPromises()
    expect(byId('diversity-detail-failure')).not.toBeNull()
  })

  it('keeps the categories of the fake in step with the figures used above', () => {
    expect(CATEGORIES.filter((category) => category.standardizationPotential)).toHaveLength(1)
    expect(CATEGORIES.filter((category) => category.missingStandard)).toHaveLength(3)
  })
})

describe('the TRM filters of the drift (US-120 AC3)', () => {
  const deviations = [trmEntry(910, 'Billing', ['Database', 'Messaging'], [], 25)]
  const orphans = [trmEntry(920, 'Orphan App', ['Database'])]

  it('shows the four figures and the categories of an entity, with "+n more" beyond the listed ones', async () => {
    await open('?drift=trm-deviation', { trmDeviations: deviations, withoutProduct: orphans })
    expect(text('drift-trm-deviation-count')).toBe('1')
    expect(text('drift-classified-without-product-count')).toBe('1')
    const row = all('drift-row')[0]!
    expect(row.textContent).toContain('Billing')
    expect(row.querySelectorAll('[data-testid="drift-category"]')).toHaveLength(2)
    expect(row.querySelector('[data-testid="drift-categories-more"]')?.textContent?.trim()).toBe('+23 more')
  })

  it('sends the status of a TRM figure and shows no "+n more" for an entity with all categories listed', async () => {
    const { recorded } = await open('', { trmDeviations: deviations, withoutProduct: orphans })
    byId('drift-classified-without-product')!.click()
    await flushPromises()
    expect(queryOf(driftCalls(recorded).at(-1)?.path).status).toBe('classified-without-product')
    expect(all('drift-row')).toHaveLength(1)
    expect(byId('drift-categories-more')).toBeNull()
    expect(byId('drift-classified-without-product')!.getAttribute('aria-pressed')).toBe('true')
  })

  it('shows the empty text only when all four counts are zero', async () => {
    await open('', { drift: [] })
    expect(byId('drift-empty')).not.toBeNull()
    await open('', { drift: [], withoutProduct: orphans })
    expect(all('drift-empty').length).toBe(1)
  })

  it('ignores a status in the URL that is none', async () => {
    const { recorded } = await open('?drift=nonsense')
    expect(queryOf(driftCalls(recorded)[0]?.path).status).toBeUndefined()
  })
})

describe('the export menu (US-119 AC2, US-120)', () => {
  const urls: string[] = []
  const clicked: string[] = []

  beforeEach(() => {
    urls.length = 0
    clicked.length = 0
    URL.createObjectURL = () => {
      urls.push('blob:x')
      return 'blob:x'
    }
    URL.revokeObjectURL = () => undefined
    HTMLAnchorElement.prototype.click = function (this: HTMLAnchorElement) {
      clicked.push(this.download)
    }
  })

  async function choose(index: number) {
    byId('export-button')!.click()
    await flushPromises()
    const items = [...document.querySelectorAll<HTMLElement>('[role="menuitem"]')]
    items[index]!.click()
    await flushPromises()
    await flushPromises()
  }

  const exportCalls = (recorded: RecordedRequest[]) => recorded.filter((request) => request.path.startsWith('/api/v1/continuum/analysis/export'))

  it('offers the PDF report and the CSV of the three sections', async () => {
    await open()
    byId('export-button')!.click()
    await flushPromises()
    const labels = [...document.querySelectorAll('[role="menuitem"]')].map((item) => item.textContent?.trim())
    expect(labels).toEqual(['PDF report', 'CSV: ABB coverage', 'CSV: standards drift', 'CSV: technology diversity'])
  })

  it.each([
    { index: 0, query: { format: 'pdf' }, file: 'conformance-report-2026-12-16.pdf' },
    { index: 1, query: { format: 'csv', section: 'coverage' }, file: 'conformance-coverage-2026-12-16.csv' },
    { index: 2, query: { format: 'csv', section: 'drift' }, file: 'conformance-drift-2026-12-16.csv' },
    { index: 3, query: { format: 'csv', section: 'diversity' }, file: 'conformance-diversity-2026-12-16.csv' },
  ])('downloads $file for the whole repository in the language of the interface', async ({ index, query, file }) => {
    const { recorded } = await open()
    await choose(index)
    const call = queryOf(exportCalls(recorded).at(-1)?.path)
    expect(call).toMatchObject(query)
    expect(call.locale).toMatch(/^(de|en|fr|it)$/)
    expect(call.plateauId).toBeUndefined()
    expect(clicked).toEqual([file])
    expect(text('export-message')).toContain(file)
  })

  it('sends the scope of the analysis with the export', async () => {
    const { recorded } = await open(`?plateau=${TARGET_2027.id}`)
    await choose(0)
    expect(queryOf(exportCalls(recorded).at(-1)?.path).plateauId).toBe(TARGET_2027.id)
  })

  it('shows the message of the throttle for a 429 and downloads nothing', async () => {
    await open('', { exportStatus: 429 })
    await choose(0)
    expect(text('export-message')).toBe('Too many exports. Please try again in a minute.')
    expect(clicked).toEqual([])
  })

  it('shows the failure for another rejection and downloads nothing', async () => {
    await open('', { exportStatus: 500 })
    await choose(2)
    expect(text('export-message')).toBe('The export failed.')
    expect(clicked).toEqual([])
  })
})

describe('navigation', () => {
  it('shows the tabs "Library" and "Conformance analysis" and marks the analysis', async () => {
    await open()
    expect(byId('continuum-tab-continuum')?.textContent?.trim()).toBe('Library')
    expect(byId('continuum-tab-continuum')?.getAttribute('href')).toBe('/continuum')
    expect(byId('continuum-tab-continuum-analysis')?.textContent?.trim()).toBe('Conformance analysis')
    expect(byId('continuum-tab-continuum-analysis')?.getAttribute('href')).toBe('/continuum/analysis')
  })

  it('is no route of the web portal', () => {
    const paths = appRouter.getRoutes().map((route) => route.path)
    expect(paths).toContain('/continuum/analysis')
    expect(paths.filter((path) => path.startsWith('/portal') && path.includes('continuum'))).toEqual([])
  })

  it('keeps the abbs of the fake in step with the figures used above', () => {
    expect(ABBS.filter((abb) => (abb.conforming ?? 0) + (abb.via ?? 0) === 0)).toHaveLength(2)
  })
})
