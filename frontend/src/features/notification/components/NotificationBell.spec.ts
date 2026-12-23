import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { setLanguage } from '../../../i18n'
import { session } from '../../../shared/state/session'
import { testRouter } from '../../../test/router'
import { backend, ME_PERSON, ME_SYSTEM_ADMIN, notification, type Backend } from '../../../test/notifications'
import NotificationBell from './NotificationBell.vue'

// spec identity/notifications "Notification bell" (design D7 and D8 of us-150-four-eyes-approval)
const mounted: VueWrapper[] = []

async function bell(api: Backend, me: object = ME_PERSON) {
  session.me = me as never
  session.loaded = true
  const router = testRouter()
  await router.push('/')
  const wrapper = mount(NotificationBell, { props: { fetchFn: api.fetch }, global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  return wrapper
}

const id = (value: string) => `[data-testid="${value}"]`
const items = () => Array.from(document.body.querySelectorAll(id('notification-item'))).map((item) => item.textContent ?? '')

function visibility(state: 'visible' | 'hidden') {
  Object.defineProperty(document, 'visibilityState', { configurable: true, get: () => state })
  document.dispatchEvent(new Event('visibilitychange'))
}

beforeEach(() => {
  document.body.innerHTML = ''
  visibility('visible')
})

afterEach(() => {
  vi.useRealTimers()
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  session.me = undefined
})

describe('NotificationBell', () => {
  it('shows the number of unread notifications, loaded at the start', async () => {
    const api = backend()
    const wrapper = await bell(api)
    expect(wrapper.get(id('notification-count')).text()).toBe('2')
    expect(wrapper.get(id('notification-bell')).attributes('aria-label')).toBe('Notifications, 2 unread')
    expect(api.lists[0]!.get('unreadOnly')).toBe('true')
  })

  it('shows no count without unread notifications', async () => {
    const wrapper = await bell(backend({ items: [] }))
    expect(wrapper.find(id('notification-count')).exists()).toBe(false)
    expect(wrapper.get(id('notification-bell')).attributes('aria-label')).toBe('Notifications')
  })

  it('is not shown for the system admin account and loads nothing for it', async () => {
    const api = backend({ me: ME_SYSTEM_ADMIN })
    const wrapper = await bell(api, ME_SYSTEM_ADMIN)
    expect(wrapper.find(id('notification-bell')).exists()).toBe(false)
    expect(api.lists).toHaveLength(0)
  })

  it('polls every 60 s while the window is visible', async () => {
    vi.useFakeTimers()
    const api = backend()
    await bell(api)
    const before = api.lists.length
    await vi.advanceTimersByTimeAsync(59_999)
    expect(api.lists.length).toBe(before)
    await vi.advanceTimersByTimeAsync(1)
    expect(api.lists.length).toBe(before + 1)
    await vi.advanceTimersByTimeAsync(60_000)
    expect(api.lists.length).toBe(before + 2)
  })

  it('does not poll while the window is hidden and loads again when it is visible', async () => {
    vi.useFakeTimers()
    const api = backend()
    await bell(api)
    visibility('hidden')
    const before = api.lists.length
    await vi.advanceTimersByTimeAsync(180_000)
    expect(api.lists.length).toBe(before)
    visibility('visible')
    await vi.advanceTimersByTimeAsync(0)
    expect(api.lists.length).toBe(before + 1)
  })

  it('stops polling when the header is gone', async () => {
    vi.useFakeTimers()
    const api = backend()
    const wrapper = await bell(api)
    wrapper.unmount()
    const before = api.lists.length
    await vi.advanceTimersByTimeAsync(180_000)
    expect(api.lists.length).toBe(before)
  })

  it('lists the latest notifications localized per kind, with the reason and the cause', async () => {
    const wrapper = await bell(backend())
    await wrapper.get(id('notification-bell')).trigger('click')
    await flushPromises()
    expect(items()[0]).toContain('Max asks for your approval: System Admin for Erika.')
    expect(items()[1]).toContain('Paul approved your request: System Admin for Erika. Reason: Checked')
    expect(items()[2]).toContain('Your request was cancelled: the mapping of the group g-1 to Security Admin. The mapping was deleted.')
  })

  it('localizes the texts in German', async () => {
    setLanguage('de')
    const wrapper = await bell(backend())
    await wrapper.get(id('notification-bell')).trigger('click')
    await flushPromises()
    expect(items()[0]).toContain('Max bittet um deine Genehmigung: System Admin für Erika.')
    expect(wrapper.get(id('notification-bell')).attributes('aria-label')).toBe('Benachrichtigungen, 2 ungelesen')
  })

  it('links each notification to SCR-071 and marks it read when it is opened', async () => {
    const api = backend()
    const wrapper = await bell(api)
    await wrapper.get(id('notification-bell')).trigger('click')
    await flushPromises()
    const link = document.body.querySelector(`${id('notification-item')} a`) as HTMLAnchorElement
    expect(link.getAttribute('href')).toBe('/admin/approval-requests')
    link.click()
    await flushPromises()
    expect(api.marked).toEqual([{ ids: [3] }])
    expect(wrapper.get(id('notification-count')).text()).toBe('1')
  })

  // US-165: the four kinds of the comment threads, localized, linking to the diagram with the thread
  const THREAD_PAYLOAD = { actor: 'Anna', diagram: 'Billing', diagramId: 'd1000000-0000-4000-8000-000000000001', threadId: 't1000000-0000-4000-8000-000000000002' }
  const threadItems = () => [
    notification(14, 'comment-mentioned', THREAD_PAYLOAD),
    notification(15, 'comment-replied', THREAD_PAYLOAD),
    notification(16, 'thread-resolved', THREAD_PAYLOAD),
    notification(17, 'thread-reopened', THREAD_PAYLOAD),
  ]

  it.each([
    [0, 'Anna mentioned you in a comment on the diagram Billing.'],
    [1, 'Anna replied in a thread you took part in on the diagram Billing.'],
    [2, 'Anna resolved a thread you took part in on the diagram Billing.'],
    [3, 'Anna reopened a thread you took part in on the diagram Billing.'],
  ])('localizes the thread notification %i in English', async (index, text) => {
    const wrapper = await bell(backend({ items: threadItems() }))
    await wrapper.get(id('notification-bell')).trigger('click')
    await flushPromises()
    expect(items()[index]).toContain(text)
  })

  it('localizes a thread notification in German', async () => {
    setLanguage('de')
    const wrapper = await bell(backend({ items: threadItems() }))
    await wrapper.get(id('notification-bell')).trigger('click')
    await flushPromises()
    expect(items()[0]).toContain('Anna hat dich in einem Kommentar im Diagramm Billing erwähnt.')
  })

  it('links a thread notification to the diagram with the thread and an approval notification to SCR-071', async () => {
    const wrapper = await bell(backend({ items: [...threadItems(), notification(18, 'approval-requested', { actor: 'Max' })] }))
    await wrapper.get(id('notification-bell')).trigger('click')
    await flushPromises()
    const links = Array.from(document.body.querySelectorAll(`${id('notification-item')} a`)).map((link) => link.getAttribute('href'))
    expect(links[0]).toBe('/diagrams/d1000000-0000-4000-8000-000000000001?thread=t1000000-0000-4000-8000-000000000002')
    expect(links[4]).toBe('/admin/approval-requests')
  })

  it('does not mark an already read notification again', async () => {
    const api = backend()
    const wrapper = await bell(api)
    await wrapper.get(id('notification-bell')).trigger('click')
    await flushPromises()
    ;(document.body.querySelectorAll(`${id('notification-item')} a`)[2] as HTMLAnchorElement).click()
    await flushPromises()
    expect(api.marked).toEqual([])
  })

  it('marks all as read and shows no count afterwards', async () => {
    const api = backend()
    const wrapper = await bell(api)
    await wrapper.get(id('notification-bell')).trigger('click')
    await flushPromises()
    ;(document.body.querySelector(id('notification-mark-all')) as HTMLElement).click()
    await flushPromises()
    expect(api.marked).toEqual([{ all: true }])
    expect(wrapper.find(id('notification-count')).exists()).toBe(false)
    expect((document.body.querySelector(id('notification-mark-all')) as HTMLButtonElement).disabled).toBe(true)
  })

  it('shows the empty state', async () => {
    const wrapper = await bell(backend({ items: [] }))
    await wrapper.get(id('notification-bell')).trigger('click')
    await flushPromises()
    expect(document.body.querySelector(id('notification-empty'))!.textContent).toBe('No notifications.')
  })

  it('shows a failure to load the list', async () => {
    const wrapper = await bell(backend({ failList: true }))
    await wrapper.get(id('notification-bell')).trigger('click')
    await flushPromises()
    expect(document.body.querySelector(id('notification-failed'))).not.toBeNull()
  })

  // spec identity/sessions "Background reads" (US-167, design D5): the poll is no activity of the session, the user's actions are
  it('sends OEA-Background on the poll and on a window that becomes visible, not on the first load or on opening the bell', async () => {
    vi.useFakeTimers()
    const api = backend()
    const headers: Array<string | undefined> = []
    const recording = { ...api, fetch: (async (input: RequestInfo | URL, init?: RequestInit) => {
      if (String(input).includes('/me/notifications')) headers.push((init?.headers as Record<string, string> | undefined)?.['OEA-Background'])
      return api.fetch(input, init)
    }) as typeof fetch }
    session.me = ME_PERSON as never
    session.loaded = true
    const router = testRouter()
    await router.push('/')
    const wrapper = mount(NotificationBell, { props: { fetchFn: recording.fetch }, global: { plugins: [ui, router] }, attachTo: document.body })
    mounted.push(wrapper)
    await flushPromises()
    expect(headers).toEqual([undefined])
    await vi.advanceTimersByTimeAsync(60_000)
    expect(headers).toEqual([undefined, 'true'])
    visibility('hidden')
    visibility('visible')
    await vi.advanceTimersByTimeAsync(0)
    expect(headers).toEqual([undefined, 'true', 'true'])
    await wrapper.get(id('notification-bell')).trigger('click')
    await flushPromises()
    expect(headers.at(-1)).toBeUndefined()
  })
})
