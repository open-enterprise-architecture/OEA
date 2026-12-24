import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, ref } from 'vue'
import { createMemoryHistory, createRouter, RouterView } from 'vue-router'
import { session } from '../../shared/state/session'
import { PAGE_IN_VIEW } from '../../shared/workspace/tabContext'
import { REFRESH_MIN_MS } from '../../shared/workspace/refresh'
import ApprovalRequestsPage from '../../features/access/pages/ApprovalRequestsPage.vue'
import SystemSettingsPage from '../../features/system/pages/SystemSettingsPage.vue'
import { ASSIGNMENT, backend as approvals, type Request } from '../../test/approvals'
import { backend as settings } from '../../test/systemSettings'
import { testRouter } from '../../test/router'

// design D8 of us-173-work-area-tabs, through real pages: a page that comes into view reads again, keeps what the person did and
// keeps what it shows when the read fails. The unit of the rule is in `shared/workspace/workspace.spec.ts`.
const mounted: VueWrapper[] = []
const shown = ref(true)
const id = (value: string) => `[data-testid="${value}"]`
const many = (count: number): Request[] => Array.from({ length: count }, (_, index) => ({ ...ASSIGNMENT, id: `a2000000-0000-4000-8000-${String(index).padStart(12, '0')}` }))

/** The page leaves the view and comes back after `wait` ms. */
async function leaveAndReturn(wait = REFRESH_MIN_MS) {
  shown.value = false
  await flushPromises()
  vi.setSystemTime(Date.now() + wait)
  shown.value = true
  await flushPromises()
}

beforeEach(() => {
  vi.useFakeTimers({ toFake: ['Date'] })
  shown.value = true
  document.body.innerHTML = ''
  session.me = undefined
})
afterEach(() => {
  vi.useRealTimers()
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  session.me = undefined
})

describe('the list of approval requests reads again when shown', () => {
  async function open(first: ReturnType<typeof approvals>) {
    const state = { current: first, failing: false }
    const fetchFn = ((input: RequestInfo | URL, init?: RequestInit) => {
      const url = typeof input === 'string' ? input : input instanceof URL ? input.href : input.url
      if (state.failing && url.includes('/approval-requests')) return Promise.resolve(new Response('{}', { status: 500 }))
      return state.current.fetch(input, init)
    }) as typeof fetch
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        { path: '/login', component: { template: '<div />' } },
        { path: '/admin/approval-requests', component: ApprovalRequestsPage, props: { fetchFn } },
      ],
    })
    await router.push('/admin/approval-requests')
    const wrapper = mount(defineComponent({ render: () => h(RouterView) }), { global: { plugins: [ui, router], provide: { [PAGE_IN_VIEW as symbol]: shown } }, attachTo: document.body })
    mounted.push(wrapper)
    await flushPromises()
    return { wrapper, state }
  }

  it('shows a new request, keeps the second page that was loaded, and keeps the list when the read fails', async () => {
    const { wrapper, state } = await open(approvals({ requests: many(25) }))
    await wrapper.get(id('approvals-more')).trigger('click')
    await flushPromises()
    expect(wrapper.findAll(id('approval-row'))).toHaveLength(25)

    state.current = approvals({ requests: many(26) })
    await leaveAndReturn()
    expect(wrapper.findAll(id('approval-row'))).toHaveLength(26)

    state.failing = true
    await leaveAndReturn()
    expect(wrapper.findAll(id('approval-row'))).toHaveLength(26)
    expect(wrapper.find(id('approvals-load-failure')).exists()).toBe(false)
  })

  it('does not read again within 2 s (1,999 ms) and reads at 2,000 ms', async () => {
    const { wrapper, state } = await open(approvals({ requests: many(3) }))
    state.current = approvals({ requests: many(4) })
    await leaveAndReturn(REFRESH_MIN_MS - 1)
    expect(wrapper.findAll(id('approval-row'))).toHaveLength(3)
    await leaveAndReturn(REFRESH_MIN_MS)
    expect(wrapper.findAll(id('approval-row'))).toHaveLength(4)
  })
})

describe('the system settings read again when shown', () => {
  async function open(api: ReturnType<typeof settings>) {
    const router = testRouter()
    await router.push('/')
    const wrapper = mount(SystemSettingsPage, { props: { fetchFn: api.fetch }, global: { plugins: [ui, router], provide: { [PAGE_IN_VIEW as symbol]: shown } }, attachTo: document.body })
    mounted.push(wrapper)
    await flushPromises()
    return wrapper
  }
  const url = (wrapper: VueWrapper) => (wrapper.get(id('plantuml-url')).element as HTMLInputElement).value

  it('does not replace what is typed, and reads the saved value when the input is gone', async () => {
    const api = settings({ settings: { plantumlServerUrl: 'http://old:8080', allowedHosts: ['old'] } })
    const wrapper = await open(api)
    await wrapper.get(id('plantuml-url')).setValue('http://typed:8080')
    const reads = () => (api.recorded as { path: string }[]).filter((entry) => entry.path === '/api/v1/admin/diagram-rendering').length
    const before = reads()
    await leaveAndReturn()
    expect(url(wrapper)).toBe('http://typed:8080')
    expect(reads()).toBe(before)
    // the person takes the input back: the next time the page is shown it reads
    await wrapper.get(id('plantuml-url')).setValue('http://old:8080')
    await leaveAndReturn()
    expect(reads()).toBeGreaterThan(before)
  })
})
