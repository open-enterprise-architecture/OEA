import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { emitLive } from '../../../shared/live/live'
import { clearSelection, selectionState } from '../../../shared/state/selection'
import { session } from '../../../shared/state/session'
import { DELTAS, ME_PORTAL_READER, ME_SOLUTION_VIEWER, OWNER, SOLUTIONS } from '../../../test/solutions'
import { testRouter } from '../../../test/router'
import type { SolutionDelta } from '../../solution/api/solutions'
import ProposedEntityHistoryPage from './ProposedEntityHistoryPage.vue'
import { fakeTab } from '../../../test/tabTitle'

// spec repository/entity-history "History of a proposed entity" (US-170, design D6 of us-170-main-window)

const SOLUTION = SOLUTIONS[0]!
const PROPOSED: SolutionDelta = {
  ...DELTAS[0]!,
  properties: [
    { propertyDefId: OWNER, propertyName: 'Owner', dataType: 'string', redacted: false, valueText: 'Logistics' },
    { propertyDefId: '7b000000-0000-4000-8000-000000000006', propertyName: 'Cost', dataType: 'string', redacted: true },
  ],
}
const mounted: VueWrapper[] = []

function api(options: { me?: unknown; deltas?: Record<string, SolutionDelta>; solutions?: string[]; calls?: string[] } = {}) {
  const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status, headers: { 'Content-Type': status < 400 ? 'application/json' : 'application/problem+json' } })
  return (async (input: RequestInfo | URL) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    options.calls?.push(url.pathname)
    if (url.pathname === '/api/v1/me') return json(options.me ?? ME_SOLUTION_VIEWER)
    const delta = /^\/api\/v1\/solutions\/([^/]+)\/deltas\/([^/]+)$/.exec(url.pathname)
    if (delta) {
      const found = (options.deltas ?? { [PROPOSED.id]: PROPOSED })[delta[2]!]
      return found && (options.solutions ?? [SOLUTION.id]).includes(delta[1]!) ? json(found) : json({ type: 'urn:oea:problem:not-found', title: 'x', status: 404 }, 404)
    }
    const solution = /^\/api\/v1\/solutions\/([^/]+)$/.exec(url.pathname)
    if (solution) return solution[1] === SOLUTION.id ? json(SOLUTION) : json({ type: 'urn:oea:problem:not-found', title: 'x', status: 404 }, 404)
    return json({}, 404)
  }) as typeof fetch
}

async function open(options: Parameters<typeof api>[0] & { deltaId?: string; query?: Record<string, string> } = {}) {
  const router = testRouter()
  const deltaId = options.deltaId ?? PROPOSED.id
  await router.push({ path: `/solutions/${SOLUTION.id}/deltas/${deltaId}/history`, query: options.query ?? {} })
  const wrapper = mount(ProposedEntityHistoryPage, { props: { solutionId: SOLUTION.id, deltaId, fetchFn: api(options) }, global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  await flushPromises()
  return { wrapper, router }
}

beforeEach(() => {
  clearSelection()
  session.me = undefined
  session.loaded = false
})
afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
})

describe('ProposedEntityHistoryPage', () => {
  it('shows exactly one entry "Proposed on <created> by <person>" and the state on the left, marked "Proposed in <solution>"', async () => {
    const { wrapper } = await open()
    expect(wrapper.findAll('[data-testid="history-versions"] li')).toHaveLength(1)
    expect(wrapper.get('[data-testid="history-proposed-text"]').text()).toMatch(/^Proposed on .+ by Kurt Keller$/)
    expect(wrapper.get('[data-testid="history-proposed-solution"]').text()).toBe(`Proposed in ${SOLUTION.name}`)
    expect(wrapper.get('[data-testid="history-state-heading"]').text()).toBe(`Proposed in ${SOLUTION.name}`)
    expect(wrapper.get('[data-testid="history-proposed-name"]').text()).toBe('Warehouse Cloud')
    expect(wrapper.get('[data-testid="history-proposed-description"]').text()).toBe('Cloud WMS for DACH')
    expect(wrapper.get('[data-testid="history-proposed-value-Owner"]').text()).toBe('Logistics')
    expect(wrapper.get('[data-testid="history-proposed-value-Cost"]').text()).toBe('Restricted')
  })

  it('names the last change when the delta was edited, and not when it was not', async () => {
    const edited = await open({ deltas: { [PROPOSED.id]: { ...PROPOSED, updatedAt: '2026-11-14T08:00:00Z', lastEditedBy: { id: 9, name: 'Olga Ott' } } } })
    expect(edited.wrapper.get('[data-testid="history-proposed-text"]').text()).toMatch(/^Proposed on .+ by Kurt Keller, last changed on .+ by Olga Ott$/)
    const plain = await open()
    expect(plain.wrapper.get('[data-testid="history-proposed-text"]').text()).not.toContain('last changed')
  })

  it('offers no restore, comparison, filter or "Load more"', async () => {
    const { wrapper } = await open()
    for (const testid of ['history-compare', 'history-filters', 'history-more', 'history-person']) {
      expect(wrapper.find(`[data-testid="${testid}"]`).exists(), testid).toBe(false)
    }
    expect(wrapper.find('[data-testid^="history-restore-"]').exists()).toBe(false)
  })

  it('selects the proposed entity in its solution when nothing is selected, and keeps another selection', async () => {
    await open()
    expect(selectionState.current).toMatchObject({ kind: 'entity', deltaId: PROPOSED.id, solution: { id: SOLUTION.id } })
    clearSelection()
    selectionState.current = { kind: 'catalog', id: 'c1', name: 'Applications' }
    await open()
    expect(selectionState.current).toMatchObject({ kind: 'catalog' })
  })

  it('replaces the address of a delta that gained its entity ID with the history of the entity', async () => {
    const { router } = await open({ deltas: { [PROPOSED.id]: { ...PROPOSED, entityId: 42 } }, query: { from: '/solutions/x' } })
    expect(router.currentRoute.value.path).toBe('/entities/42/history')
    expect(router.currentRoute.value.query.from).toBe('/solutions/x')
  })

  it.each([
    ['an unknown delta', { deltaId: 'ae000000-0000-4000-8000-0000000000ff' }],
    ['a removed delta', { deltas: {} }],
    ['a delta of another solution', { solutions: ['5d000000-0000-4000-8000-0000000000ee'] }],
  ])('says "does not exist or is not available" for %s', async (_label, options) => {
    const { wrapper } = await open(options)
    expect(wrapper.get('[data-testid="history-not-found"]').text()).toContain('Proposed entity not found')
    expect(wrapper.get('[data-testid="history-not-found"]').text()).toContain('does not exist or is not available')
    expect(wrapper.find('[data-testid="history-proposed-entry"]').exists()).toBe(false)
  })

  it('says that access is missing without entity:read, and reads no delta', async () => {
    const calls: string[] = []
    const { wrapper } = await open({ me: ME_PORTAL_READER, calls })
    expect(wrapper.get('[data-testid="history-no-access"]').text()).toContain('You may not read entities')
    expect(calls.filter((path) => path.includes('/deltas/'))).toEqual([])
    expect(wrapper.find('[data-testid="history-proposed-entry"]').exists()).toBe(false)
  })

  it('names "Back" for a page that is no catalog, and goes back to the solution without a page named', async () => {
    const named = await open({ query: { from: '/catalogs/c1' } })
    expect(named.wrapper.get('[data-testid="history-back"]').text()).toContain('Back to the catalog')
    const plain = await open()
    expect(plain.wrapper.get('[data-testid="history-back"]').text()).toContain('Back')
    expect(plain.wrapper.get('[data-testid="history-back"]').attributes('href')).toBe(`/solutions/${SOLUTION.id}`)
  })
})

describe('ProposedEntityHistoryPage follows its solution (US-177)', () => {
  const hint = (solutions: string[]) => emitLive({ type: 'changes', entities: [], catalogs: [], dashboards: [], solutions, all: false })

  it('shows an edit of the proposed entity and the tab title follows its name', async () => {
    const tab = fakeTab()
    try {
      const deltas = { [PROPOSED.id]: PROPOSED }
      const { wrapper } = await open({ deltas })
      deltas[PROPOSED.id] = { ...PROPOSED, name: 'Warehouse Cloud 2', updatedAt: '2026-11-14T08:00:00Z', lastEditedBy: { id: 9, name: 'Olga Ott' }, version: 2 }
      hint(['5d000000-0000-4000-8000-0000000000ee'])
      await flushPromises()
      expect(wrapper.get('[data-testid="history-proposed-name"]').text()).toBe('Warehouse Cloud')
      hint([SOLUTION.id])
      await vi.waitFor(() => expect(wrapper.get('[data-testid="history-proposed-name"]').text()).toBe('Warehouse Cloud 2'))
      expect(wrapper.get('[data-testid="history-proposed-text"]').text()).toMatch(/by Kurt Keller, last changed on .+ by Olga Ott$/)
      expect(tab.title).toBe('History: Warehouse Cloud 2')
    } finally {
      tab.restore()
    }
  })

  it('shows "not available" when the proposal was removed meanwhile', async () => {
    const deltas: Record<string, SolutionDelta> = { [PROPOSED.id]: PROPOSED }
    const { wrapper } = await open({ deltas })
    delete deltas[PROPOSED.id]
    hint([SOLUTION.id])
    await vi.waitFor(() => expect(wrapper.find('[data-testid="history-not-found"]').exists()).toBe(true))
    expect(wrapper.find('[data-testid="history-proposed-entry"]').exists()).toBe(false)
  })
})

describe('ProposedEntityHistoryPage names its tab', () => {
  it('"History: <proposed entity>"', async () => {
    const tab = fakeTab()
    try {
      await open()
      expect(tab.title).toBe(`History: ${PROPOSED.name}`)
    } finally {
      tab.restore()
    }
  })
})
