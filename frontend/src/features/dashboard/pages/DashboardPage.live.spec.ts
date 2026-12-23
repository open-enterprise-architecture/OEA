import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { emitLive } from '../../../shared/live/live'
import { detailsState } from '../../../shared/state/entityDetails'
import type { LiveEvent } from '../../../shared/live/sse'
import { dashboardApi, FILLED_DASHBOARD, ME_MANAGER, TABLE_WIDGET } from '../../../test/dashboards'
import { testRouter } from '../../../test/router'
import DashboardPage from './DashboardPage.vue'

// Spec platform/live-views (US-167, design D7): the open dashboard follows the changes of others.
interface Call {
  path: string
  background: boolean
}

const calls: Call[] = []
let wrapped: ReturnType<typeof dashboardApi>
let dataTweak: ((body: { widgets: Array<Record<string, unknown>> }) => void) | undefined

const fetchFn = (async (input: RequestInfo | URL, init?: RequestInit) => {
  const headers = (init?.headers ?? {}) as Record<string, string>
  const path = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost').pathname
  calls.push({ path, background: headers['OEA-Background'] === 'true' })
  const response = await wrapped(input, init)
  if (path.endsWith('/data') && dataTweak && response.ok) {
    const body = (await response.json()) as { widgets: Array<Record<string, unknown>> }
    dataTweak(body)
    return new Response(JSON.stringify(body), { status: 200, headers: { 'Content-Type': 'application/json' } })
  }
  return response
}) as typeof fetch

const hint = (metatypeId = 'm', id = 1): LiveEvent => ({ type: 'changes', entities: [{ id, metatypeId }], catalogs: [], dashboards: [], solutions: [], all: false })
const own = (): LiveEvent => ({ type: 'changes', entities: [], catalogs: [], dashboards: [FILLED_DASHBOARD.id], solutions: [], all: false })

async function open(canEdit = true) {
  wrapped = dashboardApi({ me: ME_MANAGER, dashboards: [{ ...FILLED_DASHBOARD, canEdit }] })
  const router = testRouter()
  await router.push(`/dashboards/${FILLED_DASHBOARD.id}`)
  const wrapper = mount(DashboardPage, { props: { id: FILLED_DASHBOARD.id, fetchFn }, global: { plugins: [ui, router] }, attachTo: document.body })
  await flushPromises()
  vi.spyOn(wrapper.get('[data-testid="dashboard-grid"]').element, 'getBoundingClientRect').mockReturnValue({ width: 1188 } as DOMRect)
  return wrapper
}

const dataReads = () => calls.filter((call) => call.path.endsWith('/data') && call.path.includes('/dashboards/')).length
const definitionReads = () => calls.filter((call) => call.path === `/api/v1/views/dashboards/${FILLED_DASHBOARD.id}`).length

async function settle(ms = 400) {
  await vi.advanceTimersByTimeAsync(ms)
  await flushPromises()
}

beforeEach(() => {
  calls.length = 0
  dataTweak = undefined
  detailsState.stack = []
  vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval', 'Date'] })
})

afterEach(() => {
  vi.useRealTimers()
  document.body.innerHTML = ''
})

describe('DashboardPage live update', () => {
  it('reads the figures again in the background for an entity hint', async () => {
    const wrapper = await open()
    const before = dataReads()
    emitLive(hint())
    await settle()
    expect(dataReads()).toBe(before + 1)
    expect(calls.filter((call) => call.path.endsWith('/data')).at(-1)!.background).toBe(true)
    // the definition is read again only for a hint for the dashboard
    expect(definitionReads()).toBe(1)
    wrapper.unmount()
  })

  it('tints the widget whose figures changed and says so', async () => {
    const wrapper = await open()
    dataTweak = (body) => {
      body.widgets[1] = { ...body.widgets[1], status: 'error', error: { code: 'catalog-gone' } }
    }
    emitLive(hint())
    await settle()
    expect(wrapper.find('.oea-live-changed').exists()).toBe(true)
    expect(wrapper.get('[data-testid="live-announcement"]').text()).toBe('Updated: one figure')
    wrapper.unmount()
  })

  it('reads the definition again for a hint for the dashboard', async () => {
    const wrapper = await open()
    wrapped.state.dashboards[0]!.name = 'Renamed by Kurt'
    emitLive(own())
    await settle()
    expect(wrapper.get('[data-testid="dashboard-title"]').text()).toBe('Renamed by Kurt')
    expect(calls.filter((call) => call.path === `/api/v1/views/dashboards/${FILLED_DASHBOARD.id}`).at(-1)!.background).toBe(true)
    wrapper.unmount()
  })

  it('reads again for a hint for the catalog of a widget', async () => {
    const wrapper = await open()
    const before = dataReads()
    emitLive({ type: 'changes', entities: [], catalogs: [TABLE_WIDGET.config.catalogId!], dashboards: [], solutions: [], all: false })
    await settle()
    expect(dataReads()).toBe(before + 1)
    wrapper.unmount()
  })

  it('ignores a hint for another dashboard or another catalog', async () => {
    const wrapper = await open()
    const before = dataReads()
    emitLive({ type: 'changes', entities: [], catalogs: ['c0000000-0000-4000-8000-0000000000aa'], dashboards: ['d0000000-0000-4000-8000-0000000000aa'], solutions: [], all: false })
    await settle(5000)
    expect(dataReads()).toBe(before)
    wrapper.unmount()
  })

  it('shows that the dashboard no longer exists after it was deleted', async () => {
    const wrapper = await open()
    wrapped.state.dashboards = []
    emitLive(own())
    await settle()
    expect(wrapper.find('[data-testid="dashboard-not-found"]').exists()).toBe(true)
    wrapper.unmount()
  })

  it('keeps the arrangement while the edit mode is on and reads once after "Done"', async () => {
    const wrapper = await open()
    await wrapper.get('[data-testid="edit-dashboard"]').trigger('click')
    const before = dataReads()
    emitLive(hint())
    emitLive(hint())
    await settle(5000)
    expect(dataReads()).toBe(before)
    await wrapper.get('[data-testid="done-editing"]').trigger('click')
    await settle()
    expect(dataReads()).toBe(before + 1)
    wrapper.unmount()
  })

  it('keeps the shown figures when the background read fails', async () => {
    const wrapper = await open()
    const original = wrapped
    wrapped = (async () => new Response('', { status: 500 })) as unknown as typeof wrapped
    emitLive(hint())
    await settle()
    expect(wrapper.find('[data-testid="dashboard-grid"]').exists()).toBe(true)
    expect(wrapper.find('[data-testid="dashboard-failure"]').exists()).toBe(false)
    wrapped = original
    wrapper.unmount()
  })

  it('shows "Live updates are interrupted" and removes it again', async () => {
    const { live } = await import('../../../shared/live/live')
    const wrapper = await open()
    live.interrupted = true
    await flushPromises()
    expect(wrapper.get('[data-testid="live-interrupted"]').text()).toContain('Live updates are interrupted')
    live.interrupted = false
    await flushPromises()
    expect(wrapper.find('[data-testid="live-interrupted"]').exists()).toBe(false)
    wrapper.unmount()
  })

  it('keeps the definition an arrangement started with when the edit mode begins during the read', async () => {
    const wrapper = await open()
    const working = wrapped
    let finish: () => void = () => undefined
    const waiting = new Promise<void>((resolve) => (finish = resolve))
    wrapped = Object.assign(
      (async (input: RequestInfo | URL, init?: RequestInit) => {
        await waiting
        return working(input, init)
      }) as typeof fetch,
      { state: working.state },
    ) as typeof wrapped
    const name = wrapper.get('[data-testid="dashboard-title"]').text()
    working.state.dashboards[0]!.name = 'Renamed by Kurt'
    emitLive(own())
    await settle()
    await wrapper.get('[data-testid="edit-dashboard"]').trigger('click')
    finish()
    await settle()
    expect(wrapper.text()).not.toContain('Renamed by Kurt')
    expect(name).not.toBe('Renamed by Kurt')
    await wrapper.get('[data-testid="done-editing"]').trigger('click')
    await settle(2500)
    expect(wrapper.get('[data-testid="dashboard-title"]').text()).toBe('Renamed by Kurt')
    wrapper.unmount()
  })
})
