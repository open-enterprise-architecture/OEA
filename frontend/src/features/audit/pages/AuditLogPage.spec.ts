import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import { defineComponent, h } from 'vue'
import { createMemoryHistory, createRouter, RouterView } from 'vue-router'
import { session } from '../../../shared/state/session'
import { ME_ARCHITECT, ME_AUDITOR, ME_AUDITOR_READER, auditLogApi, type AuditLogApi } from '../../../test/auditLog'
import AuditLogPage from './AuditLogPage.vue'

const mounted: VueWrapper[] = []

async function open(options: Parameters<typeof auditLogApi>[0] = {}, query = ''): Promise<{ wrapper: VueWrapper; api: AuditLogApi; router: ReturnType<typeof createRouter> }> {
  const api = auditLogApi(options)
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/admin/audit-log', name: 'audit-log', component: AuditLogPage, props: { fetchFn: api.fetch } },
      { path: '/:other(.*)*', component: { template: '<div />' } },
    ],
  })
  await router.push('/admin/audit-log' + query)
  const wrapper = mount(defineComponent({ render: () => h(RouterView) }), { global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  return { wrapper, api, router }
}

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  session.me = undefined
  session.loaded = false
})

const rows = (wrapper: VueWrapper) => wrapper.findAll('[data-testid="audit-row"]')
const listRequests = (api: AuditLogApi) => api.reads().filter((url) => url.pathname === '/api/v1/audit/events')

async function setInput(wrapper: VueWrapper, testId: string, value: string) {
  const input = wrapper.get(`[data-testid="${testId}"]`)
  const element = (input.element.tagName === 'INPUT' ? input.element : input.element.querySelector('input')) as HTMLInputElement
  element.value = value
  element.dispatchEvent(new Event('input'))
  await flushPromises()
}

describe('the audit log page', () => {
  it('lists the first 50 events latest first with their texts and no IP address', async () => {
    const { wrapper, api } = await open()
    expect(rows(wrapper)).toHaveLength(50)
    expect(rows(wrapper)[0]!.text()).toContain('Access denied')
    expect(rows(wrapper)[0]!.text()).toContain('Role')
    expect(rows(wrapper)[1]!.text()).toContain('Audit checkpoint')
    expect(rows(wrapper)[2]!.text()).toContain('future.unknown-event')
    expect(wrapper.html()).not.toContain('203.0.113.9')
    expect(listRequests(api)[0]!.searchParams.get('pageSize')).toBe('50')
    expect(listRequests(api)[0]!.searchParams.get('cursor')).toBeNull()
  })

  it('renders a stored string as text, not as HTML', async () => {
    const { wrapper } = await open()
    expect(rows(wrapper)[2]!.text()).toContain('<b>Stored</b>')
    expect(rows(wrapper)[2]!.find('b').exists()).toBe(false)
  })

  it('loads more with the cursor and appends until there is none', async () => {
    const { wrapper, api } = await open()
    await wrapper.get('[data-testid="audit-more"]').trigger('click')
    await flushPromises()
    expect(rows(wrapper)).toHaveLength(100)
    expect(listRequests(api)[1]!.searchParams.get('cursor')).toBe(btoa('50'))
    await wrapper.get('[data-testid="audit-more"]').trigger('click')
    await flushPromises()
    expect(rows(wrapper)).toHaveLength(120)
    expect(wrapper.find('[data-testid="audit-more"]').exists()).toBe(false)
  })

  it('keeps the list and names the failure when a further page fails', async () => {
    const { wrapper } = await open({ failSecondPage: true })
    await wrapper.get('[data-testid="audit-more"]').trigger('click')
    await flushPromises()
    expect(rows(wrapper)).toHaveLength(50)
    expect(wrapper.get('[data-testid="audit-more-failure"]').text()).toContain('took too long')
    expect(wrapper.find('[data-testid="audit-more"]').exists()).toBe(true)
  })

  it('refreshes with a new first page', async () => {
    const { wrapper, api } = await open()
    await wrapper.get('[data-testid="audit-more"]').trigger('click')
    await flushPromises()
    await wrapper.get('[data-testid="audit-refresh"]').trigger('click')
    await flushPromises()
    expect(rows(wrapper)).toHaveLength(50)
    expect(listRequests(api).at(-1)!.searchParams.get('cursor')).toBeNull()
  })

  it('shows the empty state without filters and the empty state with filters and a reset', async () => {
    const empty = await open({ empty: true })
    expect(empty.wrapper.get('[data-testid="audit-empty"]').text()).toContain('No events recorded yet.')
    expect(empty.wrapper.find('[data-testid="audit-empty-reset"]').exists()).toBe(false)
    const filtered = await open({}, '?outcome=failure')
    expect(filtered.wrapper.get('[data-testid="audit-empty"]').text()).toContain('No events match the filters.')
    await filtered.wrapper.get('[data-testid="audit-empty-reset"]').trigger('click')
    await flushPromises()
    expect(rows(filtered.wrapper)).toHaveLength(50)
    expect(filtered.router.currentRoute.value.query).toEqual({})
  })

  it('names a failure and the time limit', async () => {
    const failing = await open({ failList: 500 })
    expect(failing.wrapper.get('[data-testid="audit-load-failure"]').text()).toContain('could not be loaded')
    const slow = await open({ failList: 503 })
    expect(slow.wrapper.get('[data-testid="audit-load-failure"]').text()).toBe(
      'The query took too long. Narrow the period or the filters and try again.',
    )
  })

  it('keeps the filters in the route and sends them: period as local days, event types repeated, one actor', async () => {
    const { wrapper, api, router } = await open({}, '?from=2026-11-14&to=2026-11-15&actorType=person&actorRef=11&actorName=Anna%20Meier&eventType=entity.updated&eventType=authz.denied&severity=warning&severity=info&category=change&outcome=success')
    const request = listRequests(api)[0]!.searchParams
    expect(request.get('from')).toBe(new Date(2026, 10, 14, 0, 0, 0, 0).toISOString())
    expect(request.get('to')).toBe(new Date(2026, 10, 15, 23, 59, 59, 999).toISOString())
    expect(request.get('actorType')).toBe('person')
    expect(request.get('actorRef')).toBe('11')
    expect(request.getAll('eventType')).toEqual(['entity.updated', 'authz.denied'])
    expect(request.getAll('severity')).toEqual(['warning', 'info'])
    expect(request.get('category')).toBe('change')
    expect(request.get('outcome')).toBe('success')
    expect(wrapper.get('[data-testid="audit-actor-chosen"]').text()).toContain('Anna Meier')
    const before = listRequests(api).length
    await wrapper.get('[data-testid="audit-reset"]').trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.query).toEqual({})
    expect(listRequests(api).at(-1)!.searchParams.has('from')).toBe(false)
    // the route watcher does not read again for the filters the page has just set
    expect(listRequests(api)).toHaveLength(before + 1)
  })

  it('reads once, not twice, for a filter set after "Reset filters" (the route watcher compares by the route form)', async () => {
    const { wrapper, api, router } = await open({}, '?outcome=denied')
    await wrapper.get('[data-testid="audit-reset"]').trigger('click')
    await flushPromises()
    const before = listRequests(api).length
    wrapper.findAllComponents({ name: 'Select' }).find((select) => select.vm.$attrs['data-testid'] === 'audit-category')!.vm.$emit('update:modelValue', 'security')
    await flushPromises()
    expect(router.currentRoute.value.query).toEqual({ category: 'security' })
    expect(listRequests(api)).toHaveLength(before + 1)
    expect(listRequests(api).at(-1)!.searchParams.get('category')).toBe('security')
  })

  it('writes a changed filter to the route and starts the list again', async () => {
    const { wrapper, api, router } = await open()
    await setInput(wrapper, 'audit-from', '2026-11-01')
    expect(router.currentRoute.value.query.from).toBe('2026-11-01')
    expect(listRequests(api).at(-1)!.searchParams.get('from')).toBe(new Date(2026, 10, 1, 0, 0, 0, 0).toISOString())
    expect(listRequests(api).at(-1)!.searchParams.has('cursor')).toBe(false)
  })

  it('reads nothing for a period that ends before it starts, and says so', async () => {
    const { wrapper, api } = await open({}, '?from=2026-11-15&to=2026-11-14')
    expect(listRequests(api)).toHaveLength(0)
    expect(wrapper.text()).toContain('The period starts after it ends.')
    expect(wrapper.find('[data-testid="audit-table"]').exists()).toBe(false)
  })

  it('accepts the same day for the period (the first and the last millisecond of it)', async () => {
    const { api } = await open({}, '?from=2026-11-14&to=2026-11-14')
    expect(listRequests(api)).toHaveLength(1)
  })

  it('drops filter values it does not know from the route', async () => {
    const { api } = await open({}, '?category=bogus&outcome=bogus&severity=bogus&actorType=bogus&from=14.11.2026')
    const request = listRequests(api)[0]!.searchParams
    expect([...request.keys()].sort()).toEqual(['pageSize'])
  })

  it('searches actors from two characters and chooses one', async () => {
    const { wrapper, api } = await open({}, '?actorType=person')
    await setInput(wrapper, 'audit-actor-search', 'A')
    expect(api.reads().some((url) => url.pathname === '/api/v1/audit/actors')).toBe(false)
    await setInput(wrapper, 'audit-actor-search', 'An')
    const searches = api.reads().filter((url) => url.pathname === '/api/v1/audit/actors')
    expect(searches).toHaveLength(1)
    expect(searches[0]!.searchParams.get('actorType')).toBe('person')
    const results = wrapper.findAll('[data-testid="audit-actor-result"]').map((result) => result.text())
    expect(results).toEqual(['Anna Meier', 'Anton Weber'])
    await wrapper.findAll('[data-testid="audit-actor-result"]')[1]!.trigger('click')
    await flushPromises()
    const request = listRequests(api).at(-1)!.searchParams
    expect(request.get('actorType')).toBe('person')
    expect(request.get('actorRef')).toBe('12')
  })

  it('opens the details of an event beside the list: values, restricted, unreadable, valueless, and the IP address only there', async () => {
    const { wrapper } = await open()
    await rows(wrapper)[3]!.trigger('click')
    await flushPromises()
    const kinds = wrapper.findAll('[data-testid="audit-change"]').map((row) => row.attributes('data-kind'))
    expect(kinds).toEqual(['notRecorded', 'values', 'restricted', 'unreadable'])
    const changes = wrapper.findAll('[data-testid="audit-change"]')
    expect(changes[0]!.text()).toContain('Not recorded')
    expect(changes[1]!.get('[data-testid="audit-change-old"]').text()).toBe('SAP')
    expect(changes[1]!.get('[data-testid="audit-change-new"]').text()).toBe('(empty)')
    expect(changes[2]!.text()).toContain('Restricted')
    expect(changes[3]!.text()).toContain('No longer readable')
    expect(wrapper.get('[data-testid="audit-ip"]').text()).toBe('2001:db8::1')
    expect(wrapper.find('[data-testid="audit-details-history"]').exists()).toBe(false)
  })

  it('shows the technical details with the details list as text', async () => {
    const { wrapper } = await open()
    await rows(wrapper)[0]!.trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-testid="audit-ip"]').text()).toBe('203.0.113.9')
    expect(wrapper.get('[data-testid="audit-detail-list"]').text()).toContain('<script>alert(1)</script>')
    expect(wrapper.find('[data-testid="audit-detail-list"] script').exists()).toBe(false)
    expect(wrapper.find('[data-testid="audit-details-no-changes"]').exists()).toBe(true)
  })

  it('offers the history of the entity only with entity:read', async () => {
    const plain = await open()
    await rows(plain.wrapper)[3]!.trigger('click')
    await flushPromises()
    expect(plain.wrapper.find('[data-testid="audit-details-history"]').exists()).toBe(false)
    const reader = await open({ me: ME_AUDITOR_READER })
    await rows(reader.wrapper)[3]!.trigger('click')
    await flushPromises()
    expect(reader.wrapper.get('[data-testid="audit-details-history"]').attributes('href')).toBe('/entities/217/history')
  })

  it('names a failed or missing event in the details and closes them', async () => {
    const { wrapper } = await open({ failDetails: 404 })
    await rows(wrapper)[3]!.trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-testid="audit-details-failure"]').text()).toContain('does not exist')
    await wrapper.get('[data-testid="audit-details-close"]').trigger('click')
    expect(wrapper.find('[data-testid="audit-details"]').exists()).toBe(false)
  })

  it('moves between rows with the arrow keys and opens the focused row with Enter', async () => {
    const { wrapper } = await open()
    const first = rows(wrapper)[0]!
    expect(first.attributes('tabindex')).toBe('0')
    expect(rows(wrapper)[1]!.attributes('tabindex')).toBe('-1')
    await first.trigger('keydown', { key: 'ArrowDown' })
    expect(document.activeElement).toBe(rows(wrapper)[1]!.element)
    await rows(wrapper)[1]!.trigger('keydown', { key: 'Enter' })
    await flushPromises()
    expect(wrapper.find('[data-testid="audit-details"]').exists()).toBe(true)
  })

  it('has no action that changes anything: only GET requests, and no form action', async () => {
    const calls: string[] = []
    const api = auditLogApi()
    const recording: typeof fetch = (input, init) => {
      calls.push(init?.method ?? 'GET')
      return api.fetch(input, init)
    }
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [{ path: '/admin/audit-log', component: AuditLogPage, props: { fetchFn: recording } }],
    })
    await router.push('/admin/audit-log')
    const wrapper = mount(defineComponent({ render: () => h(RouterView) }), { global: { plugins: [ui, router] }, attachTo: document.body })
    mounted.push(wrapper)
    await flushPromises()
    await wrapper.findAll('[data-testid="audit-row"]')[0]!.trigger('click')
    await flushPromises()
    expect(new Set(calls)).toEqual(new Set(['GET']))
    expect(wrapper.findAll('button').map((button) => button.text()).join(' ')).not.toMatch(/delete|edit|löschen/i)
  })

  it('shows the notice without audit:read and calls nothing of the audit log', async () => {
    const { wrapper, api } = await open({ me: ME_ARCHITECT })
    expect(wrapper.get('[data-testid="no-audit-access"]').text()).toContain('no access')
    expect(api.reads()).toHaveLength(0)
    expect(wrapper.find('[data-testid="audit-filters"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="audit-refresh"]').exists()).toBe(false)
  })

  it('reads for a session whose only permission is audit:read', async () => {
    const { wrapper } = await open({ me: ME_AUDITOR })
    expect(rows(wrapper)).toHaveLength(50)
  })
})
