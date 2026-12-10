import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it } from 'vitest'
import { session } from '../../../shared/state/session'
import { routedFetch, type RecordedRequest } from '../../../test/fetch'
import { testRouter } from '../../../test/router'
import type { Me } from '../../../shared/api/session'
import ChangePasswordPage from './ChangePasswordPage.vue'

const ME: Me = {
  principal: { principalType: 'person', displayName: 'Anna' },
  mfaSatisfied: false,
  spellChecking: { enabled: true, styleHints: true, language: null },
  roles: [],
  permissions: [],
  csrfToken: 'csrf-1',
}

const problem = (status: number, type: string) => ({
  status,
  contentType: 'application/problem+json',
  body: { type: `urn:oea:problem:${type}`, title: type, status },
})

async function mountPage(fetchFn: typeof fetch) {
  const router = testRouter()
  await router.push('/me/password')
  const wrapper = mount(ChangePasswordPage, { props: { fetchFn }, global: { plugins: [ui, router] } })
  await flushPromises()
  return { wrapper, router }
}

async function fill(wrapper: Awaited<ReturnType<typeof mountPage>>['wrapper'], current: string, next: string, repeated = next) {
  await wrapper.get('input[data-testid="currentPassword"], [data-testid="currentPassword"] input').setValue(current)
  await wrapper.get('input[data-testid="newPassword"], [data-testid="newPassword"] input').setValue(next)
  await wrapper.get('input[data-testid="repeated"], [data-testid="repeated"] input').setValue(repeated)
  await wrapper.get('form').trigger('submit')
  await flushPromises()
}

// SCR-004 (REQ-173 AC2; design D8 of us-011-local-password, D7 of us-027-password-administration)
describe('ChangePasswordPage', () => {
  beforeEach(() => {
    session.me = { ...ME, requiredAction: 'change-password' }
  })

  it('explains the required change and checks the input before sending', async () => {
    const recorded: RecordedRequest[] = []
    const { wrapper } = await mountPage(routedFetch({}, recorded))
    expect(wrapper.find('[data-testid="password-change-required"]').exists()).toBe(true)
    await fill(wrapper, 'initial-password-123', 'chosen-password-456', 'other-password-789')
    expect(wrapper.get('[data-testid="password-failure"]').text()).toContain('differ')
    await fill(wrapper, 'initial-password-123', 'short')
    expect(wrapper.get('[data-testid="password-failure"]').text()).toContain('at least 12 characters')
    expect(recorded.filter((request) => request.path === '/api/v1/me/password')).toHaveLength(0)
  })

  it('sends a new password of 12 and of 128 characters but not of 11 or 129', async () => {
    const recorded: RecordedRequest[] = []
    const changes = () => recorded.filter((request) => request.path === '/api/v1/me/password')
    const fetchFn = routedFetch({ '/api/v1/me/password': problem(403, 'invalid-credentials') }, recorded)
    const { wrapper } = await mountPage(fetchFn)
    for (const length of [11, 129]) {
      await fill(wrapper, 'initial-password-123', 'p'.repeat(length))
      expect(wrapper.get('[data-testid="password-failure"]').text()).toMatch(/at least 12 characters|longer than 128/)
    }
    expect(changes()).toHaveLength(0)
    for (const length of [12, 128]) {
      await fill(wrapper, 'initial-password-123', 'p'.repeat(length))
    }
    expect(changes().map((request) => JSON.parse(request.init!.body as string).newPassword.length)).toEqual([12, 128])
  })

  it('shows a wrong current password', async () => {
    const { wrapper } = await mountPage(routedFetch({ '/api/v1/me/password': problem(403, 'invalid-credentials') }))
    await fill(wrapper, 'wrong-password-000', 'chosen-password-456')
    expect(wrapper.get('[data-testid="password-failure"]').text()).toContain('current password is not correct')
  })

  it('changes the password and opens the profile', async () => {
    const recorded: RecordedRequest[] = []
    const fetchFn = routedFetch(
      { '/api/v1/me/password': { status: 204, body: null }, '/api/v1/me': { body: { ...ME, requiredAction: null } } },
      recorded,
    )
    const { wrapper, router } = await mountPage(fetchFn)
    await fill(wrapper, 'initial-password-123', 'chosen-password-456')
    const sent = recorded.find((request) => request.path === '/api/v1/me/password')!
    expect(JSON.parse(sent.init!.body as string)).toEqual({
      currentPassword: 'initial-password-123',
      newPassword: 'chosen-password-456',
    })
    expect(router.currentRoute.value.path).toBe('/me')
    expect(session.me?.requiredAction).toBeNull()
  })

  it('lists every unmet rule of the password policy', async () => {
    const fetchFn = routedFetch({
      '/api/v1/me/password': {
        status: 422,
        contentType: 'application/problem+json',
        body: {
          type: 'urn:oea:problem:password-policy-violation',
          title: 'Password policy not met',
          status: 422,
          invalidFields: ['requireDigits', 'historyCount'],
        },
      },
    })
    const { wrapper } = await mountPage(fetchFn)
    await fill(wrapper, 'initial-password-123', 'chosen-password-abc')
    const rules = wrapper.findAll('[data-testid="unmet-rules"] li').map((rule) => rule.text())
    expect(rules).toEqual([
      'It needs a digit.',
      'You used it recently; choose a password you have not used before.',
    ])
  })

  it('suggests a password and uses it as the new password', async () => {
    const recorded: RecordedRequest[] = []
    const fetchFn = routedFetch(
      {
        '/api/v1/me/password/suggestion': { body: { password: 'k#8Qz!r2Lw$9pXa4' } },
        '/api/v1/me/password': { status: 204, body: null },
        '/api/v1/me': { body: { ...ME, requiredAction: null } },
      },
      recorded,
    )
    const { wrapper } = await mountPage(fetchFn)
    await wrapper.get('[data-testid="suggest-password"]').trigger('click')
    await flushPromises()
    const shown = wrapper.get('input[data-testid="suggestion"], [data-testid="suggestion"] input')
    expect((shown.element as HTMLInputElement).value).toBe('k#8Qz!r2Lw$9pXa4')
    expect(shown.attributes('readonly')).toBeDefined()
    await wrapper.get('[data-testid="use-suggestion"]').trigger('click')
    await wrapper.get('input[data-testid="currentPassword"], [data-testid="currentPassword"] input').setValue('initial-password-123')
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    const sent = recorded.find((request) => request.path === '/api/v1/me/password')!
    expect(JSON.parse(sent.init!.body as string).newPassword).toBe('k#8Qz!r2Lw$9pXa4')
  })

  it('offers the TOTP enrollment after the required change of a person without a second factor', async () => {
    const fetchFn = routedFetch({
      '/api/v1/me/password': { status: 204, body: null },
      '/api/v1/me': { body: { ...ME, requiredAction: null } },
      '/api/v1/me/second-factors': { body: [] },
    })
    const { wrapper, router } = await mountPage(fetchFn)
    await fill(wrapper, 'initial-password-123', 'chosen-password-456')
    expect(router.currentRoute.value.fullPath).toBe('/me/second-factor?offer=1')
  })

  it('opens the enrollment after the change when the organization requires a second factor (US-031)', async () => {
    const fetchFn = routedFetch({
      '/api/v1/me/password': { status: 204, body: null },
      '/api/v1/me': { body: { ...ME, requiredAction: 'enroll-second-factor' } },
    })
    const { wrapper, router } = await mountPage(fetchFn)
    await fill(wrapper, 'initial-password-123', 'chosen-password-456')
    expect(router.currentRoute.value.fullPath).toBe('/me/second-factor')
  })

  // issue #262 API-6 (design D5 of s13-issue-fixes): the rules of the current policy

  const RULES_14 = {
    minLength: 14,
    maxLength: 128,
    requireUppercase: false,
    requireLowercase: false,
    requireDigits: true,
    requireSpecialChars: false,
  }

  it('checks the minimum length of the policy: 14 characters are sent, 13 are not', async () => {
    const recorded: RecordedRequest[] = []
    const changes = () => recorded.filter((request) => request.path === '/api/v1/me/password')
    const fetchFn = routedFetch(
      { '/api/v1/me/password/rules': { body: RULES_14 }, '/api/v1/me/password': problem(403, 'invalid-credentials') },
      recorded,
    )
    const { wrapper } = await mountPage(fetchFn)
    await fill(wrapper, 'initial-password-123', '1'.repeat(13))
    expect(wrapper.get('[data-testid="unmet-rules"]').text()).toContain('at least 14 characters')
    expect(changes()).toHaveLength(0)
    await fill(wrapper, 'initial-password-123', '1'.repeat(14))
    expect(changes()).toHaveLength(1)
  })

  it('names a missing digit and sends nothing', async () => {
    const recorded: RecordedRequest[] = []
    const { wrapper } = await mountPage(routedFetch({ '/api/v1/me/password/rules': { body: RULES_14 } }, recorded))
    await fill(wrapper, 'initial-password-123', 'p'.repeat(20))
    expect(wrapper.get('[data-testid="unmet-rules"]').text()).toContain('It needs a digit.')
    expect(recorded.filter((request) => request.path === '/api/v1/me/password')).toHaveLength(0)
  })

  it('still checks the repetition with the rules of the policy', async () => {
    const { wrapper } = await mountPage(routedFetch({ '/api/v1/me/password/rules': { body: RULES_14 } }))
    await fill(wrapper, 'initial-password-123', '1'.repeat(14), '2'.repeat(14))
    expect(wrapper.get('[data-testid="password-failure"]').text()).toContain('differ')
  })

  it('shows the minimum length of the policy as help', async () => {
    const { wrapper } = await mountPage(routedFetch({ '/api/v1/me/password/rules': { body: RULES_14 } }))
    expect(wrapper.text()).toContain('14 to 128 characters')
  })
})
