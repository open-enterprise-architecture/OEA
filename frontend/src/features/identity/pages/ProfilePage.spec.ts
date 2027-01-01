import ui from '@nuxt/ui/vue-plugin'
import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { setInputsConfirmer } from '../../../shared/workspace/unsaved'
import { currentLanguage } from '../../../i18n'
import { label } from '../../../i18n/labels'
import { currentCsrfToken } from '../../../shared/api/session'
import { session } from '../../../shared/state/session'
import { routedFetch, type RecordedRequest } from '../../../test/fetch'
import { testRouter } from '../../../test/router'
import ProfilePage from './ProfilePage.vue'

// the spell checking of the text fields measures on the next tick; unmounting ends it with the test
enableAutoUnmount(afterEach)

const ME = {
  principal: { principalType: 'system-admin-account', displayName: 'admin' },
  mfaSatisfied: false,
  spellChecking: { enabled: true, styleHints: true, language: null },
  roles: [{ role: { id: 'system-admin', name: 'System Admin', privileged: true }, source: 'system-admin-account', effective: true }],
  permissions: [{ permission: 'role:assign', grantedBy: [] }, { permission: 'person:manage', grantedBy: [] }],
  csrfToken: 'csrf-9',
}

function byMethod(recorded: RecordedRequest[], method: string): string | undefined {
  return recorded.find((request) => request.init?.method === method)?.path
}

async function mountPage(fetchFn: typeof fetch) {
  const router = testRouter()
  await router.push('/me')
  const wrapper = mount(ProfilePage, { props: { fetchFn }, global: { plugins: [ui, router] } })
  await flushPromises()
  return { wrapper, router }
}

describe('ProfilePage', () => {
  beforeEach(() => {
    session.me = undefined
    session.loaded = false
  })

  it('shows the principal, its second-factor state and its permissions', async () => {
    const { wrapper } = await mountPage(routedFetch({ '/api/v1/me': { body: ME } }))
    expect(wrapper.get('[data-testid="display-name"]').text()).toBe('admin')
    expect(wrapper.get('[data-testid="mfa"]').text()).toContain('Not confirmed')
    expect(wrapper.get('[data-testid="roles"]').text()).toBe('System Admin')
    expect(wrapper.get('[data-testid="permissions"]').findAll('li')).toHaveLength(2)
    expect(wrapper.find('[data-testid="set-up-second-factor"]').exists()).toBe(true)
  })

  // design D6 of us-173-work-area-tabs: the logout of the profile asks about the inputs of the tabs first
  it.each([
    [false, 0, '/me'],
    [true, 1, '/login'],
  ])('asks about the inputs of the tabs before it logs out (answer "go on": %s)', async (goOn, requests, path) => {
    const recorded: RecordedRequest[] = []
    const asked: string[] = []
    setInputsConfirmer(async () => (asked.push('inputs'), goOn))
    try {
      const { wrapper, router } = await mountPage(routedFetch({ '/api/v1/me': { body: ME }, '/api/v1/auth/logout': { body: {} } }, recorded))
      await router.push('/me')
      await wrapper.get('[data-testid="logout"]').trigger('click')
      await flushPromises()
      expect(asked).toEqual(['inputs'])
      expect(recorded.filter((request) => request.path === '/api/v1/auth/logout')).toHaveLength(requests)
      expect(router.currentRoute.value.path).toBe(path)
    } finally {
      setInputsConfirmer(undefined)
    }
  })

  it('logs out with the CSRF token and forgets the session', async () => {
    const recorded: RecordedRequest[] = []
    const { wrapper, router } = await mountPage(
      routedFetch({ '/api/v1/me': { body: ME }, '/api/v1/auth/logout': { body: {} } }, recorded),
    )
    await wrapper.get('[data-testid="logout"]').trigger('click')
    await flushPromises()
    const logout = recorded.find((request) => request.path === '/api/v1/auth/logout')!
    expect((logout.init!.headers as Record<string, string>)['X-XSRF-TOKEN']).toBe('csrf-9')
    expect(session.me).toBeUndefined()
    expect(currentCsrfToken()).toBeUndefined()
    expect(router.currentRoute.value.path).toBe('/login')
  })

  it('offers the login without a session', async () => {
    const { wrapper } = await mountPage(
      routedFetch({
        '/api/v1/me': {
          status: 401,
          contentType: 'application/problem+json',
          body: { type: 'urn:oea:problem:unauthenticated', status: 401 },
        },
      }),
    )
    expect(wrapper.get('[data-testid="not-logged-in"]').text()).toContain('not logged in')
  })

  it('shows roles from the identity provider and a role that needs a second factor', async () => {
    const { wrapper } = await mountPage(
      routedFetch({
        '/api/v1/me': {
          body: {
            ...ME,
            principal: { principalType: 'person', displayName: 'Dev Admin' },
            roles: [
              { role: { id: 'viewer', name: 'Viewer', privileged: false }, source: 'idp', effective: true },
              {
                role: { id: 'system-admin', name: 'System Admin', privileged: true },
                source: 'idp',
                effective: false,
                notEffectiveReason: 'mfa-required',
              },
            ],
          },
        },
      }),
    )
    expect(wrapper.get('[data-testid="roles"]').text()).toBe(
      'Viewer (identity provider), System Admin (identity provider) – needs a second factor',
    )
    expect(wrapper.find('[data-testid="no-role"]').exists()).toBe(false)
  })

  it('tells a person without an effective role that no role is assigned (REQ-003)', async () => {
    const { wrapper } = await mountPage(
      routedFetch({ '/api/v1/me': { body: { ...ME, roles: [], permissions: [] } } }),
    )
    expect(wrapper.get('[data-testid="no-role"]').text()).toContain('No role assigned')
  })

  // US-029 AC3; design D7 of us-021-person-totp
  const FACTORS = [
    { credentialId: 'c1', type: 'totp', label: 'Phone', createdAt: '2026-10-30T08:00:00Z', lastUsedAt: null },
    { credentialId: 'c2', type: 'totp', label: 'Backup phone', createdAt: '2026-10-30T09:00:00Z', lastUsedAt: null },
  ]

  it('lists the own authenticator apps and removes one', async () => {
    const recorded: RecordedRequest[] = []
    let listed = FACTORS
    const routes = routedFetch(
      {
        '/api/v1/me': { body: ME },
        '/api/v1/me/second-factors/c1': { status: 204, body: null },
      },
      recorded,
    )
    const fetchFn: typeof fetch = async (input, init) => {
      if (input === '/api/v1/me/second-factors') {
        return new Response(JSON.stringify(listed), { headers: { 'Content-Type': 'application/json' } })
      }
      const response = await routes(input, init)
      if (input === '/api/v1/me/second-factors/c1') {
        listed = [FACTORS[1]!]
      }
      return response
    }
    const { wrapper } = await mountPage(fetchFn)
    expect(wrapper.findAll('[data-testid="factor-label"]').map((label) => label.text())).toEqual(['Phone', 'Backup phone'])
    await wrapper.findAll('[data-testid="remove-factor"]')[0]!.trigger('click')
    await flushPromises()
    expect(byMethod(recorded, 'DELETE')).toBe('/api/v1/me/second-factors/c1')
    expect(wrapper.findAll('[data-testid="factor-label"]').map((label) => label.text())).toEqual(['Backup phone'])
  })

  it('asks for a new login before a removal in an old session', async () => {
    const fetchFn = routedFetch({
      '/api/v1/me': { body: ME },
      '/api/v1/me/second-factors': { body: FACTORS },
      '/api/v1/me/second-factors/c1': {
        status: 401,
        contentType: 'application/problem+json',
        body: { type: 'urn:oea:problem:reauthentication-required', status: 401 },
      },
    })
    const { wrapper } = await mountPage(fetchFn)
    await wrapper.findAll('[data-testid="remove-factor"]')[0]!.trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-testid="reauthentication-required"]').text()).toContain('Log in again')
  })

  // US-140 AC1; design D6 of us-140-dynamic-labels
  it('switches the language of the user interface', async () => {
    const recorded: RecordedRequest[] = []
    const person = {
      ...ME,
      principal: { principalType: 'person', id: 7, displayName: 'Anna' },
      uiLanguage: null,
    }
    const { wrapper } = await mountPage(
      routedFetch(
        {
          '/api/v1/me': { body: person },
          '/api/v1/me/second-factors': { body: [] },
          '/api/v1/me/preferences': { status: 204, body: null },
          '/api/v1/i18n/de': { body: { 'metatype.m1.name': 'Anwendungskomponente' }, headers: { ETag: 'W/"de"' } },
        },
        recorded,
      ),
    )
    expect(wrapper.text()).toContain('Profile')
    const select = wrapper.findAllComponents({ name: 'Select' }).find((component) => Array.isArray(component.props('items')))!
    expect(select.props('modelValue')).toBe('browser')
    select.vm.$emit('update:modelValue', 'de')
    await flushPromises()
    const preferences = recorded.find((request) => request.path === '/api/v1/me/preferences')!
    expect(preferences.init?.method).toBe('PUT')
    expect(JSON.parse(String(preferences.init?.body))).toEqual({ uiLanguage: 'de' })
    expect(currentLanguage()).toBe('de')
    expect(wrapper.get('h1').text()).toBe('Profil')
    expect(label('metatype.m1.name', 'Application Component')).toBe('Anwendungskomponente')
  })

  // spec identity/personal-data-export "Own export" (US-185 AC7)
  it('exports the own data of a person without a role, and offers it to no system admin account', async () => {
    const person = { ...ME, principal: { principalType: 'person', id: 7, displayName: 'Erika' }, roles: [], permissions: [] }
    const recorded: RecordedRequest[] = []
    const original = { create: URL.createObjectURL, revoke: URL.revokeObjectURL, click: HTMLAnchorElement.prototype.click }
    const saved: string[] = []
    URL.createObjectURL = () => 'blob:file'
    URL.revokeObjectURL = () => undefined
    HTMLAnchorElement.prototype.click = function (this: HTMLAnchorElement) {
      saved.push(this.download)
    }
    try {
      const { wrapper } = await mountPage(
        routedFetch(
          {
            '/api/v1/me': { body: person },
            '/api/v1/me/second-factors': { body: [] },
            '/api/v1/me/personal-data': { body: {}, headers: { 'Content-Disposition': 'attachment; filename="personal-data-7-2027-01-01.json"' } },
          },
          recorded,
        ),
      )
      await wrapper.get('[data-testid="personal-data-export-button"]').trigger('click')
      await flushPromises()
      expect(recorded.filter((request) => request.path === '/api/v1/me/personal-data')).toHaveLength(1)
      expect(saved).toEqual(['personal-data-7-2027-01-01.json'])
      expect(wrapper.get('[data-testid="personal-data-export-message"]').text()).toBe('The file personal-data-7-2027-01-01.json was downloaded.')
    } finally {
      URL.createObjectURL = original.create
      URL.revokeObjectURL = original.revoke
      HTMLAnchorElement.prototype.click = original.click
    }
    const admin = await mountPage(routedFetch({ '/api/v1/me': { body: ME } }))
    expect(admin.wrapper.find('[data-testid="personal-data-section"]').exists()).toBe(false)
  })
})
