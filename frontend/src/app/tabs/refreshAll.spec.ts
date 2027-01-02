import ui from '@nuxt/ui/vue-plugin'
import USelect from '@nuxt/ui/components/Select.vue'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, ref, type Component } from 'vue'
import { createMemoryHistory, createRouter, RouterView } from 'vue-router'
import { session } from '../../shared/state/session'
import ApprovalRequestsPage from '../../features/access/pages/ApprovalRequestsPage.vue'
import { ASSIGNMENT, backend as approvals } from '../../test/approvals'
import { PAGE_IN_VIEW } from '../../shared/workspace/tabContext'
import { REFRESH_MIN_MS } from '../../shared/workspace/refresh'
import { testRouter } from '../../test/router'
import OverrideRolesPage from '../../features/access/pages/OverrideRolesPage.vue'
import PropertyVisibilityPage from '../../features/access/pages/PropertyVisibilityPage.vue'
import AnalysisScopeSelect from '../../features/continuum/components/AnalysisScopeSelect.vue'
import ContinuumAnalysisPage from '../../features/continuum/pages/ContinuumAnalysisPage.vue'
import ContinuumLibraryPage from '../../features/continuum/pages/ContinuumLibraryPage.vue'
import TrmPage from '../../features/continuum/pages/TrmPage.vue'
import DocumentationConflictsPage from '../../features/documentation/pages/DocumentationConflictsPage.vue'
import EntityDocumentationPage from '../../features/documentation/pages/EntityDocumentationPage.vue'
import DeletedEntitiesPage from '../../features/entity/pages/DeletedEntitiesPage.vue'
import ProposedEntityHistoryPage from '../../features/entity/pages/ProposedEntityHistoryPage.vue'
import LineagePage from '../../features/lineage/pages/LineagePage.vue'
import { metamodel } from '../../features/metamodel/state/store'
import MetamodelPage from '../../features/metamodel/pages/MetamodelPage.vue'
import SolutionDiffPage from '../../features/solution/pages/SolutionDiffPage.vue'
import { visibilityApi } from '../../test/visibility'
import { analysisApi, ME_ANALYST } from '../../test/continuumAnalysis'
import { continuumApi, ME_LIBRARY_READER } from '../../test/continuum'
import { ME_OWNER, NODES, node as trmNode, trmApi } from '../../test/trm'
import { conflictsApi } from '../../test/conflictsApi'
import { mergeConflict, SOLUTION_ID } from '../../test/solutionDocumentation'
import { chapterId, DOC_COLLECTION, DOC_ENTITY, documentationApi, ME_DOC_WRITER } from '../../test/documentation'
import { deletedEntitiesApi, ME_DELETED_RESTORER } from '../../test/deletedEntities'
import { DELTAS, DIFF_DELTAS, manyDeltas, ME_SOLUTION_VIEWER, SOLUTIONS, solutionApi } from '../../test/solutions'
import { entityViewApi, ME_DETAILS_READER, TYPE_DATA_OBJECT } from '../../test/entityDetails'
import CatalogsPage from '../../features/catalog/pages/CatalogsPage.vue'
import DashboardsPage from '../../features/dashboard/pages/DashboardsPage.vue'
import DiagramsPage from '../../features/diagram/pages/DiagramsPage.vue'
import PersonPage from '../../features/access/pages/PersonPage.vue'
import PersonsPage from '../../features/access/pages/PersonsPage.vue'
import ServiceAccountsPage from '../../features/access/pages/ServiceAccountsPage.vue'
import AuthorizationRolesPage from '../../features/access/pages/AuthorizationRolesPage.vue'
import { CATALOGS, ME_VIEWER, METATYPES } from '../../test/catalogs'
import { routedFetch } from '../../test/fetch'
import { dashboardApi, FILLED_DASHBOARD, ME_READER as ME_DASHBOARD_READER } from '../../test/dashboards'
import { diagramApi, DIAGRAMS, ME_DIAGRAM_READER } from '../../test/diagrams'
import { personsApi } from '../../test/persons'
import { serviceAccountApi } from '../../test/service-accounts'
import { IDS as METAMODEL_IDS, metamodelApi } from '../../test/metamodel'

// design D8 of us-173-work-area-tabs, through the real pages that read nothing live: a page that comes into view again
// shows what changed meanwhile (1), keeps what it shows when the read fails (2), keeps what the person did (3: per page) and
// shows "not available" for an object that is gone (4: pages of one object). One harness, one table.
const shown = ref(true)
const mounted: VueWrapper[] = []
type Mode = 'ok' | 'rename' | 'fail' | 'gone'

/** A fetch that changes what the backend says after the page has loaded: a renamed value, a failing read or a gone object. */
function tamper(base: typeof fetch) {
  const state = { mode: 'ok' as Mode, from: '', to: '', gate: undefined as Promise<void> | undefined }
  const fetchFn = (async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    const method = (init?.method ?? 'GET').toUpperCase()
    // reads are the GETs and the query of a view (a POST that changes nothing)
    const reads = method === 'GET' || url.pathname.endsWith('/query')
    if (reads && url.pathname !== '/api/v1/me' && state.mode !== 'ok') {
      // an answer that is held: the person acts while the read is on its way
      if (state.gate) {
        // only the read that started first is held; what the person starts meanwhile is answered at once, so the held answer is the older one that arrives last
        const gate = state.gate
        state.gate = undefined
        await gate
      }
      if (state.mode === 'fail') return new Response('{}', { status: 500, headers: { 'Content-Type': 'application/problem+json' } })
      if (state.mode === 'gone') return new Response(JSON.stringify({ type: 'urn:oea:problem:not-found', title: 'x', status: 404 }), { status: 404, headers: { 'Content-Type': 'application/problem+json' } })
      const answer = await base(input, init)
      return new Response((await answer.text()).split(state.from).join(state.to), { status: answer.status, headers: answer.headers })
    }
    return base(input, init)
  }) as typeof fetch
  return Object.assign(fetchFn, { state })
}

async function leaveAndReturn() {
  shown.value = false
  await flushPromises()
  vi.setSystemTime(Date.now() + REFRESH_MIN_MS)
  shown.value = true
  await flushPromises()
  await flushPromises()
}
const text = (view?: (wrapper: VueWrapper) => string, wrapper?: VueWrapper) => (view && wrapper ? view(wrapper) : (document.body.textContent ?? '')).replace(/\s+/g, ' ')
const provide = () => ({ [PAGE_IN_VIEW as symbol]: shown })

async function inRouterView(path: string, page: Component, props: (fetchFn: typeof fetch) => Record<string, unknown>, fetchFn: typeof fetch, pattern = path) {
  const placeholder = { template: '<div />' }
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/login', component: placeholder },
      ...['/admin/property-visibility', '/admin/override-roles'].filter((other) => other !== path).map((other) => ({ path: other, component: placeholder })),
      { path: pattern, component: page, props: () => props(fetchFn) },
    ],
  })
  await router.push(path)
  const wrapper = mount(defineComponent({ render: () => h(RouterView) }), { global: { plugins: [ui, router], provide: provide() }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  await flushPromises()
  return { wrapper, router }
}
async function plain(path: string, page: Component, props: Record<string, unknown>, fetchFn: typeof fetch) {
  const router = testRouter()
  await router.push(path)
  const wrapper = mount(page, { props: { ...props, fetchFn }, global: { plugins: [ui, router], provide: provide() }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  await flushPromises()
  return { wrapper, router }
}

interface Case {
  name: string
  /** the data string that is renamed, and what it is renamed to */
  from: string
  to: string
  open: (fetchFn: typeof fetch) => Promise<{ wrapper: VueWrapper }>
  base: () => typeof fetch
  me?: unknown
  /** what the page shows of its data, when that is not its text (a closed select) */
  view?: (wrapper: VueWrapper) => string
  /** the test ID of what the page shows for an object that is gone; only pages of one object */
  gone?: string
  /** D8: what the page keeps; runs with the page loaded and again after the page was shown again */
  keeps?: { before: () => Promise<void> | void; after: () => Promise<void> | void }
}

const CASES: Case[] = [
  {
    name: 'OverrideRolesPage',
    from: 'Auditor',
    to: 'Auditor2',
    base: () => visibilityApi({ customRoles: true }).fetch,
    open: (fetchFn) => inRouterView('/admin/override-roles', OverrideRolesPage, () => ({ fetchFn }), fetchFn),
  },
  {
    name: 'PropertyVisibilityPage',
    from: 'Investment Cost',
    to: 'Investment Cost2',
    base: () => visibilityApi().fetch,
    open: (fetchFn) => inRouterView('/admin/property-visibility', PropertyVisibilityPage, () => ({ fetchFn }), fetchFn),
  },
  {
    name: 'ContinuumAnalysisPage',
    from: 'Target 2027',
    to: 'Target 2028',
    me: ME_ANALYST,
    view: (wrapper) => JSON.stringify(wrapper.findComponent(AnalysisScopeSelect).props('plateaus')),
    base: () => analysisApi({ recorded: [] }),
    open: async (fetchFn) => {
      session.me = ME_ANALYST as never
      return plain('/continuum/analysis', ContinuumAnalysisPage, {}, fetchFn)
    },
  },
  {
    name: 'ContinuumLibraryPage',
    from: 'Identity Provider',
    to: 'Identity Provider2',
    base: () => continuumApi({ recorded: [] }),
    open: async (fetchFn) => {
      session.me = ME_LIBRARY_READER as never
      return plain('/continuum', ContinuumLibraryPage, {}, fetchFn)
    },
  },
  {
    name: 'TrmPage',
    from: 'PostgreSQL 17',
    to: 'PostgreSQL 18',
    base: () => trmApi({ recorded: [] }),
    open: async (fetchFn) => {
      session.me = ME_OWNER as never
      return plain('/continuum/trm?category=102', TrmPage, {}, fetchFn)
    },
    // the category selected by its ID stays
    keeps: {
      before: () => expect(document.querySelector('[data-testid="trm-detail-name"]')?.textContent).toBe('Cache'),
      after: () => expect(document.querySelector('[data-testid="trm-detail-name"]')?.textContent).toBe('Cache'),
    },
  },
  {
    name: 'DocumentationConflictsPage',
    from: 'Risks',
    to: 'Risks2',
    base: () => conflictsApi([mergeConflict({ chapterTitle: 'Risks' })]).fetch,
    gone: 'conflicts-failed',
    open: (fetchFn) => plain(`/solutions/${SOLUTION_ID}/documentation-conflicts`, DocumentationConflictsPage, { id: SOLUTION_ID }, fetchFn),
  },
  {
    name: 'EntityDocumentationPage',
    from: 'Introduction and Goals',
    to: 'Introduction and Goals2',
    base: () => documentationApi({ me: ME_DOC_WRITER }).fetch,
    gone: 'documentation-none',
    // the chapter selected by its ID stays
    keeps: {
      before: () => expect(document.querySelector<HTMLInputElement>('[data-testid="chapter-title"] input, input[data-testid="chapter-title"]')?.value).toBe('Constraints'),
      after: () => expect(document.querySelector<HTMLInputElement>('[data-testid="chapter-title"] input, input[data-testid="chapter-title"]')?.value).toBe('Constraints'),
    },
    open: (fetchFn) =>
      inRouterView(`/entities/${DOC_ENTITY}/documentation/${DOC_COLLECTION}?chapter=${chapterId(2)}`, EntityDocumentationPage, () => ({ id: String(DOC_ENTITY), collectionId: DOC_COLLECTION, fetchFn }), fetchFn, '/entities/:id/documentation/:collectionId'),
  },
  {
    name: 'DeletedEntitiesPage',
    from: 'ERP Finance',
    to: 'ERP Finance2',
    base: () => deletedEntitiesApi({ me: ME_DELETED_RESTORER, recorded: [] }),
    open: (fetchFn) => plain('/', DeletedEntitiesPage, {}, fetchFn),
  },
  {
    name: 'ProposedEntityHistoryPage',
    from: DELTAS[0]!.name,
    to: `${DELTAS[0]!.name}2`,
    base: () => proposedApi(),
    gone: 'history-not-found',
    open: (fetchFn) => plain(`/solutions/${SOLUTIONS[0]!.id}/deltas/${DELTAS[0]!.id}/history`, ProposedEntityHistoryPage, { solutionId: SOLUTIONS[0]!.id, deltaId: DELTAS[0]!.id }, fetchFn),
  },
  {
    name: 'LineagePage',
    from: 'Customer Master',
    to: 'Customer Master2',
    base: () => entityViewApi({ me: ME_DETAILS_READER, recorded: [], search: [{ id: 500, name: 'Customer Master', metatype: TYPE_DATA_OBJECT }] }),
    gone: 'lineage-gone',
    open: (fetchFn) => plain('/lineage?start=500', LineagePage, {}, fetchFn),
  },
  {
    name: 'MetamodelPage',
    from: 'Network Zone',
    to: 'Network Zone2',
    // the list shows the name of the label bundle first, which the page does not read; the store behind the page is what it reads
    view: () => metamodel.metatypes.map((metatype) => metatype.name).join('|'),
    base: () => metamodelApi().fetch,
    // the metatype of the address stays selected
    keeps: {
      before: () => expect(document.querySelector('[data-testid="metatype-list-panel"] [aria-current="page"]')?.textContent).toContain('Network Zone'),
      after: () => expect(document.querySelector('[data-testid="metatype-list-panel"] [aria-current="page"]')?.textContent).toContain('Network Zone'),
    },
    open: (fetchFn) => inRouterView(`/metamodel/metatypes/${METAMODEL_IDS.zone}`, MetamodelPage, () => ({ fetchFn, section: 'metatypes', id: METAMODEL_IDS.zone }), fetchFn, '/metamodel/:section?/:id?'),
  },
  {
    name: 'SolutionDiffPage',
    from: DIFF_DELTAS[0]!.name,
    to: `${DIFF_DELTAS[0]!.name}2`,
    base: () => solutionApi({ me: ME_SOLUTION_VIEWER, deltas: DIFF_DELTAS }).fetch,
    gone: 'diff-not-found',
    open: (fetchFn) => plain('/solutions/5d000000-0000-4000-8000-000000000002/diff', SolutionDiffPage, { id: '5d000000-0000-4000-8000-000000000002' }, fetchFn),
  },
  {
    name: 'CatalogsPage',
    from: CATALOGS[0]!.name,
    to: `${CATALOGS[0]!.name}2`,
    base: () => routedFetch({ '/api/v1/me': { body: ME_VIEWER }, '/api/v1/catalogs': { body: CATALOGS }, '/api/v1/metamodel/metatypes': { body: METATYPES } }),
    open: (fetchFn) => plain('/catalogs', CatalogsPage, {}, fetchFn),
  },
  {
    name: 'DashboardsPage',
    from: FILLED_DASHBOARD.name,
    to: `${FILLED_DASHBOARD.name}2`,
    base: () => dashboardApi({ me: ME_DASHBOARD_READER, dashboards: [FILLED_DASHBOARD] }),
    open: (fetchFn) => plain('/dashboards', DashboardsPage, {}, fetchFn),
  },
  {
    name: 'DiagramsPage',
    from: DIAGRAMS[0]!.name,
    to: `${DIAGRAMS[0]!.name}2`,
    base: () => diagramApi({ me: ME_DIAGRAM_READER, recorded: [] }),
    open: (fetchFn) => plain('/diagrams', DiagramsPage, {}, fetchFn),
  },
  {
    name: 'ServiceAccountsPage',
    from: 'ci-scanner',
    to: 'ci-scanner2',
    base: () => serviceAccountApi().fetch,
    open: (fetchFn) => inRouterView('/admin/service-accounts', ServiceAccountsPage, () => ({ fetchFn }), fetchFn),
  },
  {
    name: 'PersonsPage',
    from: 'Erika Example',
    to: 'Erika Changed',
    base: () => personsApi().fetch,
    open: (fetchFn) => inRouterView('/admin/persons', PersonsPage, () => ({ fetchFn }), fetchFn),
  },
  {
    name: 'PersonPage',
    from: 'Erika Example',
    to: 'Erika Changed',
    base: () => personsApi().fetch,
    open: (fetchFn) => inRouterView('/admin/persons/1', PersonPage, () => ({ id: '1', fetchFn }), fetchFn, '/admin/persons/:id'),
    gone: 'person-not-found',
  },
  {
    name: 'AuthorizationRolesPage',
    from: 'Auditor',
    to: 'Auditor2',
    base: () => visibilityApi({ customRoles: true }).fetch,
    open: (fetchFn) => inRouterView('/admin/roles', AuthorizationRolesPage, () => ({ fetchFn }), fetchFn),
  },
]

function proposedApi(): typeof fetch {
  const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status, headers: { 'Content-Type': status < 400 ? 'application/json' : 'application/problem+json' } })
  return (async (input: RequestInfo | URL) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    if (url.pathname === '/api/v1/me') return json(ME_SOLUTION_VIEWER)
    if (/\/deltas\/[^/]+$/.test(url.pathname)) return json(DELTAS[0])
    if (/^\/api\/v1\/solutions\/[^/]+$/.test(url.pathname)) return json(SOLUTIONS[0])
    return json({}, 404)
  }) as typeof fetch
}

beforeEach(() => {
  vi.useFakeTimers({ toFake: ['Date'] })
  shown.value = true
  document.body.innerHTML = ''
  session.me = undefined
  session.loaded = false
})
afterEach(() => {
  vi.useRealTimers()
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  session.me = undefined
})

describe.each(CASES)('$name reads again when shown (D8)', (entry) => {
  async function start() {
    const fetchFn = tamper(entry.base())
    const { wrapper } = await entry.open(fetchFn)
    expect(text(entry.view, wrapper), 'the page loads with the data').toContain(entry.from)
    return { fetchFn, wrapper }
  }

  it('shows what changed meanwhile', async () => {
    const { fetchFn, wrapper } = await start()
    Object.assign(fetchFn.state, { mode: 'rename', from: entry.from, to: entry.to })
    await leaveAndReturn()
    await vi.waitFor(() => expect(text(entry.view, wrapper)).toContain(entry.to))
  })

  it.runIf(entry.keeps)('keeps what the person selected', async () => {
    const { fetchFn } = await start()
    await entry.keeps!.before()
    Object.assign(fetchFn.state, { mode: 'rename', from: entry.from, to: entry.to })
    await leaveAndReturn()
    await vi.waitFor(() => expect(text(entry.view)).toContain(entry.to))
    await entry.keeps!.after()
  })

  it('keeps what it shows when the read fails, and says nothing about it', async () => {
    const { fetchFn, wrapper } = await start()
    const before = text(entry.view, wrapper)
    fetchFn.state.mode = 'fail'
    await leaveAndReturn()
    // nothing changes: no message, no empty list in between
    expect(text(entry.view, wrapper)).toBe(before)
  })

  it('does not read while it stays in view', async () => {
    const { fetchFn, wrapper } = await start()
    Object.assign(fetchFn.state, { mode: 'rename', from: entry.from, to: entry.to })
    vi.setSystemTime(Date.now() + 10 * REFRESH_MIN_MS)
    await flushPromises()
    expect(text(entry.view, wrapper)).not.toContain(entry.to)
  })

  it.runIf(entry.gone !== undefined)('shows "not available" when the object is gone', async () => {
    const { fetchFn } = await start()
    fetchFn.state.mode = 'gone'
    await leaveAndReturn()
    expect(document.querySelector(`[data-testid="${entry.gone}"]`), 'the "not available" notice').not.toBeNull()
  })
})

// ── what the person did while the read was on its way (D8): the answer is dropped, nothing is lost ──
describe('an answer that comes after the person acted', () => {
  async function held(entry: Case, act: (wrapper: VueWrapper) => Promise<void>, check: (wrapper: VueWrapper) => void | Promise<void>, rename = true) {
    const fetchFn = tamper(entry.base())
    const { wrapper } = await entry.open(fetchFn)
    let release!: () => void
    fetchFn.state.gate = new Promise<void>((resolve) => (release = resolve))
    Object.assign(fetchFn.state, rename ? { mode: 'rename', from: entry.from, to: entry.to } : { mode: 'rename', from: '\u0000', to: '\u0000' })
    shown.value = false
    await flushPromises()
    vi.setSystemTime(Date.now() + REFRESH_MIN_MS)
    shown.value = true
    await flushPromises()
    await act(wrapper)
    release()
    await flushPromises()
    await flushPromises()
    await check(wrapper)
    return { wrapper, fetchFn }
  }
  const byName = (name: string) => CASES.find((entry) => entry.name === name)!
  const field = (testId: string) => document.querySelector<HTMLInputElement>(`[data-testid="${testId}"] input, input[data-testid="${testId}"]`)

  it('OverrideRolesPage: a role chosen meanwhile is still chosen', async () => {
    const button = (wrapper: VueWrapper) => wrapper.get('[data-testid="override-role-auditor"] button, button[data-testid="override-role-auditor"]')
    await held(
      byName('OverrideRolesPage'),
      async (wrapper) => {
        expect(button(wrapper).attributes('aria-checked')).not.toBe('true')
        await button(wrapper).trigger('click')
      },
      (wrapper) => expect(button(wrapper).attributes('aria-checked')).toBe('true'),
    )
  })

  it('EntityDocumentationPage: a title typed meanwhile is not replaced by the chapter that was read', async () => {
    await held(
      byName('EntityDocumentationPage'),
      async () => {
        const input = field('chapter-title')!
        input.value = 'Typed meanwhile'
        input.dispatchEvent(new Event('input', { bubbles: true }))
        await flushPromises()
      },
      () => expect(field('chapter-title')!.value).toBe('Typed meanwhile'),
    )
  })

  it('DeletedEntitiesPage: rows of the old filter do not show under the new one', async () => {
    const entry = byName('DeletedEntitiesPage')
    await held(
      entry,
      async (wrapper) => {
        await wrapper.get('[data-testid="deleted-entities-filter"]').setValue('fin')
      },
      async () => {
        await vi.waitFor(() => expect(text()).not.toContain('ERP to CRM'))
        expect(text()).toContain('ERP Finance')
      },
    )
  })

  it('ApprovalRequestsPage: the second page loaded meanwhile stays', async () => {
    const many = Array.from({ length: 45 }, (_, index) => ({ ...ASSIGNMENT, id: `a2000000-0000-4000-8000-${String(index).padStart(12, '0')}` }))
    const fetchFn = tamper(approvals({ requests: many }).fetch)
    const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/login', component: { template: '<div />' } }, { path: '/admin/approval-requests', component: ApprovalRequestsPage, props: () => ({ fetchFn }) }] })
    await router.push('/admin/approval-requests')
    const wrapper = mount(defineComponent({ render: () => h(RouterView) }), { global: { plugins: [ui, router], provide: provide() }, attachTo: document.body })
    mounted.push(wrapper)
    await flushPromises()
    await flushPromises()
    const rows = () => wrapper.findAll('[data-testid="approval-row"]').length
    expect(rows()).toBe(20)
    let release!: () => void
    fetchFn.state.gate = new Promise<void>((resolve) => (release = resolve))
    fetchFn.state.mode = 'rename'
    fetchFn.state.from = '\u0000'
    fetchFn.state.to = '\u0000'
    shown.value = false
    await flushPromises()
    vi.setSystemTime(Date.now() + REFRESH_MIN_MS)
    shown.value = true
    await flushPromises()
    fetchFn.state.gate = undefined
    await wrapper.get('[data-testid="approvals-more"]').trigger('click')
    await flushPromises()
    release()
    await flushPromises()
    await flushPromises()
    expect(rows()).toBe(40)
  })

  it('DiagramsPage: the shown pages are read again in place, not only the first one', async () => {
    const fetchFn = tamper(diagramApi({ me: ME_DIAGRAM_READER, recorded: [], pageSize: 2 }))
    const { wrapper } = await plain('/diagrams', DiagramsPage, {}, fetchFn)
    const names = () => wrapper.findAll('[data-testid="diagram-link"]').map((link) => link.find('span').text())
    await wrapper.get('[data-testid="diagrams-load-more"]').trigger('click')
    await flushPromises()
    const before = names()
    expect(before.length).toBe(3)
    const last = before[2]!
    Object.assign(fetchFn.state, { mode: 'rename', from: last, to: `${last}2` })
    await leaveAndReturn()
    await vi.waitFor(() => expect(names()).toEqual([...before.slice(0, 2), `${last}2`]))
  })

  async function heldAt(open: (fetchFn: typeof fetch) => Promise<{ wrapper: VueWrapper }>, base: typeof fetch, act: (wrapper: VueWrapper) => Promise<void>) {
    const fetchFn = tamper(base)
    const { wrapper } = await open(fetchFn)
    let release!: () => void
    fetchFn.state.gate = new Promise<void>((resolve) => (release = resolve))
    Object.assign(fetchFn.state, { mode: 'rename', from: '\u0000', to: '\u0000' })
    shown.value = false
    await flushPromises()
    vi.setSystemTime(Date.now() + REFRESH_MIN_MS)
    shown.value = true
    await flushPromises()
    await act(wrapper)
    fetchFn.state.gate = undefined
    release()
    await flushPromises()
    await flushPromises()
    return { wrapper, fetchFn }
  }

  it('TrmPage: the category selected meanwhile is not replaced by the one that was read', async () => {
    session.me = ME_OWNER as never
    const { wrapper } = await heldAt(
      (fetchFn) => plain('/continuum/trm?category=101', TrmPage, {}, fetchFn),
      trmApi({ recorded: [] }),
      async () => {
        ;(document.querySelector('[data-testid="trm-select-100"]') as HTMLElement).click()
        await flushPromises()
        await flushPromises()
      },
    )
    expect(wrapper.get('[data-testid="trm-detail-name"]').text()).toBe('Platform')
  })

  it('TrmPage: a category that no longer exists leaves the selection, which is kept while it exists (by ID)', async () => {
    session.me = ME_OWNER as never
    let api = trmApi({ recorded: [] })
    const fetchFn = ((input: RequestInfo | URL, init?: RequestInit) => api(input, init)) as typeof fetch
    const { wrapper, router } = await plain('/continuum/trm?category=101', TrmPage, {}, fetchFn)
    expect(wrapper.get('[data-testid="trm-detail-name"]').text()).toBe('Database')
    // another category is added: the selection by ID stays
    api = trmApi({ recorded: [], nodes: [...NODES, trmNode(199, 'Messaging', null, 1)] })
    await leaveAndReturn()
    expect(wrapper.get('[data-testid="trm-detail-name"]').text()).toBe('Database')
    expect(router.currentRoute.value.query.category).toBe('101')
    // it is deleted: the detail goes and the address loses the ID
    api = trmApi({ recorded: [], nodes: NODES.filter((entry) => entry.entityId !== 101) })
    await leaveAndReturn()
    expect(wrapper.find('[data-testid="trm-detail-name"]').exists()).toBe(false)
    expect(router.currentRoute.value.query.category).toBeUndefined()
  })

  it('DocumentationConflictsPage: the merge typed meanwhile is not replaced', async () => {
    const entry = byName('DocumentationConflictsPage')
    const text = () => document.querySelector<HTMLTextAreaElement>('[data-testid="conflict-content"]')!
    await heldAt(
      entry.open,
      entry.base(),
      async () => {
        text().value = 'Typed meanwhile'
        text().dispatchEvent(new Event('input', { bubbles: true }))
        await flushPromises()
      },
    )
    expect(text().value).toBe('Typed meanwhile')
  })

  it('SolutionDiffPage: the entries loaded meanwhile with "Load more" stay', async () => {
    const id = '5d000000-0000-4000-8000-000000000002'
    const api = solutionApi({ me: ME_SOLUTION_VIEWER, deltas: manyDeltas(120) }).fetch
    const { wrapper } = await heldAt(
      (fetchFn) => plain(`/solutions/${id}/diff`, SolutionDiffPage, { id }, fetchFn),
      api,
      async (page) => {
        await page.get('[data-testid="diff-more"]').trigger('click')
        await flushPromises()
      },
    )
    expect(wrapper.findAll('[data-testid^="diff-entry-"]').length).toBe(100)
  })

  it('ApprovalRequestsPage: rows of the old filter do not show under the new one', async () => {
    const api = approvals().fetch
    const { wrapper } = await heldAt(
      async (fetchFn) => {
        const r = createRouter({ history: createMemoryHistory(), routes: [{ path: '/login', component: { template: '<div />' } }, { path: '/admin/approval-requests', component: ApprovalRequestsPage, props: () => ({ fetchFn }) }] })
        await r.push('/admin/approval-requests')
        const w = mount(defineComponent({ render: () => h(RouterView) }), { global: { plugins: [ui, r], provide: provide() }, attachTo: document.body })
        mounted.push(w)
        await flushPromises()
        await flushPromises()
        return { wrapper: w }
      },
      api,
      async (page) => {
        // the person chooses the status "Rejected" while the old read (pending) is on its way
        await page.findAllComponents(USelect)[0]!.setValue('rejected')
        await flushPromises()
      },
    )
    expect(wrapper.findAll('[data-testid="approval-row"]')).toHaveLength(1)
    expect(wrapper.get('[data-testid="approval-status-badge"]').text()).toBe('Rejected')
  })
})
