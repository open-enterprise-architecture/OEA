import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { createMemoryHistory, createRouter, RouterView } from 'vue-router'
import { defineComponent, h } from 'vue'
import { session } from '../../../shared/state/session'
import { ASSIGNMENT, backend, ME_APPROVER, ME_READER, me, MAPPING, PERMISSION, problem, type Backend, type Request } from '../../../test/approvals'
import ApprovalRequestsPage from './ApprovalRequestsPage.vue'

// spec identity/four-eyes-approval "Listing requests", "Approval by a second administrator", "Rejection and withdrawal" and
// "Screen SCR-071 Approval requests" (design D8 of us-150-four-eyes-approval)
const mounted: VueWrapper[] = []

async function open(api: Backend, path = '/admin/approval-requests') {
  session.me = undefined
  session.loaded = false
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/login', component: { template: '<div />' } },
      { path: '/admin/approval-requests', component: ApprovalRequestsPage, props: { fetchFn: api.fetch } },
    ],
  })
  await router.push(path)
  const wrapper = mount(defineComponent({ render: () => h(RouterView) }), { global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  return { wrapper, router }
}

const id = (value: string) => `[data-testid="${value}"]`
const dialog = () => document.body.querySelector(id('approval-dialog')) as HTMLElement | null

async function type(value: string) {
  const area = document.body.querySelector(`${id('approval-text')}, ${id('approval-text')} textarea`) as HTMLTextAreaElement
  area.value = value
  area.dispatchEvent(new Event('input'))
  await flushPromises()
}

async function confirm() {
  ;(document.body.querySelector(id('approval-confirm')) as HTMLElement).click()
  await flushPromises()
}

const many = (count: number): Request[] =>
  Array.from({ length: count }, (_, index) => ({ ...ASSIGNMENT, id: `a2000000-0000-4000-8000-${String(index).padStart(12, '0')}` }))

beforeEach(() => {
  document.body.innerHTML = ''
})

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  session.me = undefined
})

describe('ApprovalRequestsPage', () => {
  it('lists the pending requests per kind with subject, role, requester, expiry and the SoD warning', async () => {
    const { wrapper } = await open(backend())
    const rows = wrapper.findAll(id('approval-row'))
    expect(rows).toHaveLength(3)
    expect(rows[0]!.text()).toContain('Role assignment')
    expect(rows[0]!.text()).toContain('Erika')
    expect(rows[0]!.text()).toContain('System Admin')
    expect(rows[0]!.text()).toContain('Max')
    expect(rows[0]!.text()).toContain('Takes over the administration')
    expect(rows[1]!.text()).toContain('3f1c2a5e-0000-4000-8000-000000000042')
    expect(rows[2]!.find(id('approval-permissions')).text()).toContain('visibility:configure')
    expect(rows[2]!.find(id('approval-sod')).exists()).toBe(true)
    expect(rows[0]!.find(id('approval-sod')).exists()).toBe(false)
  })

  it('keeps the filters in the URL and loads the filtered list', async () => {
    const api = backend()
    const { wrapper, router } = await open(api)
    expect(api.lists[0]!.get('status')).toBe('pending')
    router.replace({ query: { status: 'rejected' } })
    await flushPromises()
    expect(api.lists.at(-1)!.get('status')).toBe('rejected')
    expect(wrapper.findAll(id('approval-row'))).toHaveLength(1)
    expect(wrapper.get(id('approval-status-badge')).text()).toBe('Rejected')
    expect(wrapper.text()).toContain('Not needed')
    expect(wrapper.find(id('approval-approve')).exists()).toBe(false)
    router.replace({ query: { kind: 'role-permission' } })
    await flushPromises()
    expect(api.lists.at(-1)!.get('kind')).toBe('role-permission')
    expect(wrapper.findAll(id('approval-row'))).toHaveLength(1)
  })

  it('opens with the filters of the URL', async () => {
    const api = backend()
    const { wrapper } = await open(api, '/admin/approval-requests?status=rejected&kind=role-assignment')
    expect(api.lists[0]!.get('status')).toBe('rejected')
    expect(api.lists[0]!.get('kind')).toBe('role-assignment')
    expect(wrapper.findAll(id('approval-row'))).toHaveLength(1)
  })

  it('ignores an unknown status in the URL', async () => {
    const api = backend()
    await open(api, '/admin/approval-requests?status=bogus&kind=bogus')
    expect(api.lists[0]!.get('status')).toBe('pending')
    expect(api.lists[0]!.has('kind')).toBe(false)
  })

  it('shows the empty state', async () => {
    const { wrapper } = await open(backend({ requests: [] }))
    expect(wrapper.get(id('approvals-empty')).text()).toBe('No pending requests.')
    expect(wrapper.find(id('approvals-table')).exists()).toBe(false)
  })

  it.each([
    [20, 20, false],
    [21, 20, true],
  ])('with %i requests the first page shows %i and "Load more" is %s', async (count, shown, more) => {
    const { wrapper } = await open(backend({ requests: many(count) }))
    expect(wrapper.findAll(id('approval-row'))).toHaveLength(shown)
    expect(wrapper.find(id('approvals-more')).exists()).toBe(more)
    if (more) {
      await wrapper.get(id('approvals-more')).trigger('click')
      await flushPromises()
      expect(wrapper.findAll(id('approval-row'))).toHaveLength(count)
      expect(wrapper.find(id('approvals-more')).exists()).toBe(false)
    }
  })

  it('approves with a comment after a confirmation and shows the notice', async () => {
    const api = backend()
    const { wrapper } = await open(api)
    await wrapper.findAll(id('approval-approve'))[0]!.trigger('click')
    await flushPromises()
    expect(dialog()).not.toBeNull()
    await type('Checked with HR')
    await confirm()
    expect(api.decisions).toEqual([{ id: ASSIGNMENT.id, operation: 'approve', body: { reason: 'Checked with HR' } }])
    expect(dialog()).toBeNull()
    expect(wrapper.get(id('approval-notice')).text()).toBe('Approved')
    expect(wrapper.findAll(id('approval-row'))).toHaveLength(2)
  })

  it('approves without a comment with an empty body', async () => {
    const api = backend()
    const { wrapper } = await open(api)
    await wrapper.findAll(id('approval-approve'))[0]!.trigger('click')
    await flushPromises()
    await confirm()
    expect(api.decisions[0]!.body).toEqual({})
  })

  // the comment of an approval: 500 characters are accepted, the field takes no more
  it('limits the comment to 500 characters', async () => {
    const { wrapper } = await open(backend())
    await wrapper.findAll(id('approval-approve'))[0]!.trigger('click')
    await flushPromises()
    const area = document.body.querySelector(`${id('approval-text')}, ${id('approval-text')} textarea`) as HTMLTextAreaElement
    expect(area.getAttribute('maxlength')).toBe('500')
    await type('a'.repeat(500))
    expect(dialog()!.textContent).toContain('500 / 500')
  })

  it('rejects with a required reason and shows the notice', async () => {
    const api = backend()
    const { wrapper } = await open(api)
    await wrapper.findAll(id('approval-reject'))[0]!.trigger('click')
    await flushPromises()
    await type('Not needed')
    await confirm()
    expect(api.decisions).toEqual([{ id: ASSIGNMENT.id, operation: 'reject', body: { reason: 'Not needed' } }])
    expect(wrapper.get(id('approval-notice')).text()).toBe('Rejected')
  })

  // the reason of a rejection: 1 and 500 characters are accepted, an empty or blank one disables "Reject", the field takes no more than 500
  it.each([
    ['a', true],
    ['a'.repeat(500), true],
    ['', false],
    ['   ', false],
  ])('the reason "%s" enables Reject: %s', async (reason, enabled) => {
    const api = backend()
    const { wrapper } = await open(api)
    await wrapper.findAll(id('approval-reject'))[0]!.trigger('click')
    await flushPromises()
    await type(reason)
    const button = document.body.querySelector(id('approval-confirm')) as HTMLButtonElement
    expect(button.disabled).toBe(!enabled)
    await confirm()
    expect(api.decisions).toHaveLength(enabled ? 1 : 0)
  })

  it('limits the reason to 500 characters', async () => {
    const { wrapper } = await open(backend())
    await wrapper.findAll(id('approval-reject'))[0]!.trigger('click')
    await flushPromises()
    const area = document.body.querySelector(`${id('approval-text')}, ${id('approval-text')} textarea`) as HTMLTextAreaElement
    expect(area.getAttribute('maxlength')).toBe('500')
  })

  it('offers "Withdraw" for the own request and disables "Approve" with the hint', async () => {
    const own = me(['role:assign'], 8, 'Max')
    const api = backend({ me: own })
    const { wrapper } = await open(api)
    const rows = wrapper.findAll(id('approval-row'))
    // Max requested the assignment and the mapping
    for (const index of [0, 1]) {
      expect(rows[index]!.get(id('approval-approve')).attributes('disabled')).toBeDefined()
      expect(rows[index]!.get(id('approval-hint')).text()).toBe('You requested this change')
      expect(rows[index]!.get(id('approval-reject')).text()).toBe('Withdraw')
    }
    expect(rows[2]!.get(id('approval-approve')).attributes('disabled')).toBeUndefined()
    expect(rows[2]!.get(id('approval-reject')).text()).toBe('Reject')
    await rows[0]!.get(id('approval-reject')).trigger('click')
    await flushPromises()
    await type('Mistake')
    await confirm()
    expect(api.decisions[0]).toEqual({ id: ASSIGNMENT.id, operation: 'reject', body: { reason: 'Mistake' } })
    expect(wrapper.get(id('approval-notice')).text()).toBe('Withdrawn')
  })

  it('disables "Approve" for the assignee with the hint "This change concerns you"', async () => {
    const { wrapper } = await open(backend({ me: me(['role:assign'], 30, 'Erika') }))
    const row = wrapper.findAll(id('approval-row'))[0]!
    expect(row.get(id('approval-approve')).attributes('disabled')).toBeDefined()
    expect(row.get(id('approval-hint')).text()).toBe('This change concerns you')
  })

  it.each([
    [403, 'self-approval', { reason: 'self-approval' }, 'You cannot approve a change that you requested'],
    [403, 'forbidden', { reason: 'approver-not-person' }, 'The local system admin account cannot decide'],
    [409, 'approval-no-longer-valid', {}, 'The change is no longer valid'],
    [409, 'last-admin-path', {}, 'no usable path to system administration'],
    [409, 'conflict', {}, 'already decided or has expired'],
    [404, 'not-found', {}, 'does not exist'],
  ])('shows the message for %i %s in the dialog and keeps it open', async (status, type_, extra, text) => {
    const api = backend({ decision: problem(status, type_, extra) })
    const { wrapper } = await open(api)
    await wrapper.findAll(id('approval-approve'))[0]!.trigger('click')
    await flushPromises()
    await confirm()
    expect(dialog()).not.toBeNull()
    expect(dialog()!.querySelector(id('approval-dialog-message'))!.textContent).toContain(text)
  })

  it('reloads the list behind the dialog after a 409', async () => {
    const api = backend({ decision: problem(409, 'conflict') })
    const { wrapper } = await open(api)
    const before = api.lists.length
    await wrapper.findAll(id('approval-approve'))[0]!.trigger('click')
    await flushPromises()
    await confirm()
    expect(api.lists.length).toBe(before + 1)
  })

  it('shows a failure to load', async () => {
    const { wrapper } = await open(backend({ listProblem: problem(500, 'internal') }))
    expect(wrapper.find(id('approvals-load-failure')).exists()).toBe(true)
  })

  it('shows nothing and loads nothing without role:assign', async () => {
    const api = backend({ me: ME_READER })
    const { wrapper } = await open(api)
    expect(wrapper.find(id('approvals-no-access')).exists()).toBe(true)
    expect(wrapper.find(id('approvals-table')).exists()).toBe(false)
    expect(api.lists).toHaveLength(0)
  })

  it('has the same list for a holder of role:assign', async () => {
    const { wrapper } = await open(backend({ me: ME_APPROVER, requests: [MAPPING, PERMISSION] }))
    expect(wrapper.findAll(id('approval-row'))).toHaveLength(2)
  })
})
