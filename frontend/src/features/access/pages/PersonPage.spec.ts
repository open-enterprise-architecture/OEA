import ui from '@nuxt/ui/vue-plugin'
import { enableAutoUnmount, flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { i18n, setLanguage } from '../../../i18n'
import { session } from '../../../shared/state/session'
import { ELEMENTS, GENERATED, ME_AUDIT_READER, ME_DATA_PROTECTION, PERSONS, personsApi, PROVIDERS } from '../../../test/persons'
import { testRouter } from '../../../test/router'
import { fakeTab } from '../../../test/tabTitle'
import type { Person } from '../api/persons'
import PersonPage from './PersonPage.vue'

enableAutoUnmount(afterEach)

// spec identity/person-administration (US-191)
describe('PersonPage', () => {
  beforeEach(() => {
    document.body.innerHTML = ''
    session.me = undefined
    session.loaded = false
    setLanguage('en')
  })

  async function open(id: string | number, options: Parameters<typeof personsApi>[0] = {}) {
    const api = personsApi(options)
    const wrapper = mount(PersonPage, { props: { id: String(id), fetchFn: api.fetch }, global: { plugins: [ui, i18n, testRouter()] }, attachTo: document.body })
    await flushPromises()
    await flushPromises()
    return { wrapper, api }
  }

  const id = (testId: string) => `[data-testid="${testId}"]`
  const find = (testId: string) => document.querySelector<HTMLElement>(id(testId))
  const text = (testId: string) => find(testId)?.textContent?.replace(/\s+/g, ' ').trim()
  async function click(testId: string) {
    find(testId)!.click()
    await flushPromises()
    await flushPromises()
  }
  async function enter(testId: string, value: string) {
    const element = document.querySelector<HTMLInputElement>(`${id(testId)} input, input${id(testId)}`)!
    element.value = value
    element.dispatchEvent(new Event('input'))
    await flushPromises()
  }
  async function submit(testId: string) {
    find(testId)!.dispatchEvent(new Event('submit', { cancelable: true }))
    await flushPromises()
    await flushPromises()
  }
  const actions = (wrapper: VueWrapper) =>
    ['activate', 'deactivate', 'offboard', 'bind', 'initial-password', 'reset-password', 'reset-factors', 'link', 'unlink'].filter((name) => wrapper.find(id(`person-${name}`)).exists())
  const as = (change: Partial<Person>): Person[] => PERSONS.map((entry) => (entry.id === 1 ? { ...entry, ...change } : entry))

  it('PersonPage names its tab', async () => {
    const tab = fakeTab()
    try {
      await open(1)
      expect(tab.title).toBe('Erika Example')
    } finally {
      tab.restore()
    }
  })

  // ---- what the page shows and offers ----

  it('shows account, identity, password, factors and element', async () => {
    const { wrapper } = await open(1)
    expect(wrapper.get('h1').text()).toBe('Erika Example')
    expect(text('person-status')).toBe('Active')
    expect(text('person-open-sessions')).toBe('2')
    expect(text('person-role-assignments')).toBe('1')
    expect(text('person-identity')).toContain('Corporate IdP')
    expect(text('person-identity')).toContain('7f2c9a10-erika')
    expect(text('person-password')).toBe('Chosen by the person')
    expect(text('person-second-factors')).toBe('2')
    expect(text('person-element-name')).toBe('No element is linked.')
  })

  it.each<[string, Person['status'], Parameters<typeof personsApi>[0], string[]]>([
    ['active with password', 'active', {}, ['deactivate', 'offboard', 'bind', 'reset-password', 'reset-factors', 'link']],
    ['invited without password', 'invited', { access: { password: 'none', secondFactors: 0 } }, ['offboard', 'bind', 'initial-password', 'link']],
    ['inactive without password', 'inactive', { access: { password: 'none', secondFactors: 0 } }, ['activate', 'offboard', 'bind', 'link']],
    ['offboarded', 'offboarded', { access: { password: 'none', secondFactors: 0 } }, ['link']],
    ['administrator', 'active', { access: { resetRestricted: true } }, ['deactivate', 'offboard', 'bind', 'link']],
    ['password login off', 'active', { access: { passwordLoginPossible: false } }, ['deactivate', 'offboard', 'bind', 'reset-factors', 'link']],
    ['no provider', 'active', { providers: [] }, ['deactivate', 'offboard', 'reset-password', 'reset-factors', 'link']],
  ])('offers only what is possible: %s', async (_case, status, options, expected) => {
    const { wrapper } = await open(1, { ...options, persons: as({ status }) })
    expect(actions(wrapper)).toEqual(expected)
  })

  it.each([
    [{ resetRestricted: true }, 'Only the local system admin account'],
    [{ passwordLoginPossible: false }, 'switched off'],
  ])('says why there is no password action: %s', async (access, reason) => {
    await open(1, { access })
    expect(text('person-password-hint')).toContain(reason)
  })

  it('offers no change of the own account but its identities, and says why', async () => {
    const { wrapper } = await open(1, { me: { ...ME_DATA_PROTECTION, principal: { principalType: 'person', id: 1, displayName: 'Erika' } } })
    expect(actions(wrapper)).toEqual(['bind'])
    expect(text('person-own')).toContain('your own account')
  })

  it('does not take the system admin account for the person with the same number', async () => {
    const { wrapper } = await open(1, { me: { ...ME_DATA_PROTECTION, principal: { principalType: 'system-admin-account', id: 1, displayName: 'admin' } } })
    expect(wrapper.find(id('person-own')).exists()).toBe(false)
  })

  it('reads nothing without person:manage', async () => {
    const { wrapper, api } = await open(1, { me: ME_AUDIT_READER })
    expect(wrapper.find(id('no-person-access')).exists()).toBe(true)
    expect(api.requests.filter((path) => path.includes('/admin/'))).toEqual([])
  })

  it.each([['999'], ['abc'], ['6']])('says that the person %s does not exist (unknown, no number, service account)', async (person) => {
    const { wrapper } = await open(person)
    expect(wrapper.find(id('person-not-found')).exists()).toBe(true)
    expect(wrapper.find(id('person-account')).exists()).toBe(false)
  })

  it('says that the person could not be loaded', async () => {
    await open(1, { personStatus: 500 })
    expect(text('person-load-failure')).toBe('The person could not be loaded.')
  })

  // ---- status ----

  it('names what ends before offboarding, and offers no further status afterwards', async () => {
    const { wrapper, api } = await open(1)
    await click('person-offboard')
    expect(text('person-change-ends')).toBe('2 open sessions end1 assigned role ends')
    expect(text('person-change-dialog')).toContain('cannot be undone')
    expect(api.changes).toEqual([])
    await enter('person-change-reason', ' left the company ')
    await submit('person-change-dialog')
    expect(api.changes).toEqual([{ method: 'POST', path: '/persons/1/status', body: { status: 'offboarded', reason: 'left the company' }, ifMatch: '"1"' }])
    expect(text('person-status')).toBe('Offboarded')
    expect(actions(wrapper)).toEqual(['link'])
    expect(find('person-change-dialog')).toBeNull()
  })

  it('sets a person inactive and active again, each with the current version', async () => {
    const { api } = await open(1)
    await click('person-deactivate')
    await submit('person-change-dialog')
    expect(text('person-status')).toBe('Inactive')
    await click('person-activate')
    expect(find('person-change-ends')).toBeNull()
    await submit('person-change-dialog')
    expect(text('person-status')).toBe('Active')
    expect(api.changes.map((change) => [change.body, change.ifMatch])).toEqual([
      [{ status: 'inactive', reason: null }, '"1"'],
      [{ status: 'active', reason: null }, '"2"'],
    ])
  })

  it('changes nothing when the confirmation is cancelled', async () => {
    const { api } = await open(1)
    await click('person-offboard')
    await click('person-change-cancel')
    expect(api.changes).toEqual([])
    expect(text('person-status')).toBe('Active')
  })

  it.each([
    [500, true],
    [501, false],
  ])('accepts a reason of %s characters: %s', async (length, accepted) => {
    const { api } = await open(1)
    await click('person-deactivate')
    await enter('person-change-reason', 'r'.repeat(length))
    await submit('person-change-dialog')
    expect(api.changes).toHaveLength(accepted ? 1 : 0)
  })

  it('offers to reload when someone else changed the person, and then uses the new version', async () => {
    const { api } = await open(1)
    api.persons.find((entry) => entry.id === 1)!.version = 7
    await click('person-deactivate')
    await submit('person-change-dialog')
    expect(find('stale-version-notice')).not.toBeNull()
    expect(text('person-status')).toBe('Active')
    await click('stale-version-reload')
    expect(find('person-change-dialog')).toBeNull()
    await click('person-deactivate')
    await submit('person-change-dialog')
    expect(api.changes.at(-1)!.ifMatch).toBe('"7"')
    expect(text('person-status')).toBe('Inactive')
  })

  it.each([
    ['last-admin-path', 409, {}, 'last account that can administer'],
    ['invalid-status-transition', 409, {}, 'not possible any more'],
    ['forbidden', 403, { reason: 'self-administration' }, 'your own account'],
    ['forbidden', 403, {}, 'person:manage'],
    ['not-found', 404, {}, 'does not exist any more'],
    ['internal', 500, {}, 'Nothing was changed'],
  ])('explains the rejection %s (%s) of a status change', async (type, status, more, message) => {
    await open(1, { reject: { status, type, ...more } })
    await click('person-offboard')
    await submit('person-change-dialog')
    expect(text('person-change-failure')).toContain(message)
    expect(text('person-status')).toBe('Active')
  })

  // ---- identities ----

  it('binds an identity and removes it after a confirmation', async () => {
    const { api } = await open(2, { providers: [PROVIDERS[0]!] })
    expect(find('person-no-identity')).not.toBeNull()
    await click('person-bind')
    await enter('person-identity-subject', ' abc ')
    await submit('person-identity-dialog')
    expect(text('person-identity')).toContain('abc')
    expect(text('person-identity')).toContain('Never logged in')
    await click('person-unbind')
    expect(text('person-change-dialog')).toContain('Corporate IdP')
    await submit('person-change-dialog')
    expect(find('person-no-identity')).not.toBeNull()
    expect(api.changes.map((change) => [change.method, change.path, change.ifMatch])).toEqual([
      ['POST', '/persons/2/identities', null],
      ['DELETE', '/persons/2/identities/bb000000-0000-4000-8000-000000000009', '"1"'],
    ])
    expect(api.changes[0]!.body).toEqual({ authProviderId: PROVIDERS[0]!.id, subject: 'abc' })
  })

  it('keeps the dialog when the subject is bound already', async () => {
    await open(2, { providers: [PROVIDERS[0]!] })
    await click('person-bind')
    await enter('person-identity-subject', '7f2c9a10-erika')
    await submit('person-identity-dialog')
    expect(text('person-identity-failure')).toContain('already bound')
  })

  it('explains the missing second factor during the setup', async () => {
    await open(2, { providers: [PROVIDERS[0]!], reject: { status: 403, type: 'second-factor-required' } })
    await click('person-bind')
    await enter('person-identity-subject', 'abc')
    await submit('person-identity-dialog')
    expect(text('person-identity-failure')).toContain('Set up a second factor')
  })

  it.each([
    [0, false],
    [1, true],
    [255, true],
    [256, false],
  ])('accepts a subject of %s characters: %s', async (length, accepted) => {
    const { api } = await open(2, { providers: [PROVIDERS[0]!] })
    await click('person-bind')
    await enter('person-identity-subject', 's'.repeat(length))
    await submit('person-identity-dialog')
    expect(api.changes).toHaveLength(accepted ? 1 : 0)
  })

  it('needs a provider when there are several', async () => {
    const { api } = await open(2)
    await click('person-bind')
    await enter('person-identity-subject', 'abc')
    await submit('person-identity-dialog')
    expect(api.changes).toEqual([])
  })

  // ---- password and second factors ----

  it('shows a generated initial password once', async () => {
    const { api } = await open(2)
    await click('person-initial-password')
    await submit('person-password-dialog')
    expect(api.changes[0]!.body).toEqual({ generate: true })
    expect(document.querySelector<HTMLInputElement>(`${id('person-shown-password-value')} input, input${id('person-shown-password-value')}`)!.value).toBe(GENERATED)
    expect(text('person-shown-password')).toContain('Ivo Invited')
    await click('person-shown-password-close')
    expect(find('person-shown-password')).toBeNull()
    expect(document.body.innerHTML).not.toContain(GENERATED)
    expect(text('person-password')).toContain('Temporary, valid until')
  })

  it('sets an entered initial password and shows none', async () => {
    const { api } = await open(2)
    await click('person-initial-password')
    document.querySelectorAll<HTMLElement>(`${id('person-password-kind')} [role="radio"]`)[1]!.click()
    await flushPromises()
    await submit('person-password-dialog')
    expect(api.changes, 'an empty password is not sent').toEqual([])
    await enter('person-password-input', 'correct horse battery')
    await submit('person-password-dialog')
    expect(api.changes[0]!.body).toEqual({ password: 'correct horse battery', generate: false })
    expect(find('person-shown-password')).toBeNull()
  })

  it('names the rules an entered password does not meet', async () => {
    await open(2, { reject: { status: 422, type: 'password-policy-violation', invalidFields: ['minLength', 'requireDigits'] } })
    await click('person-initial-password')
    await submit('person-password-dialog')
    expect(text('person-password-failure')).toContain('It is too short.')
    expect(text('person-password-failure')).toContain('It needs a digit.')
  })

  it('resets the password after naming the sessions that end, and shows the new one once', async () => {
    const { api } = await open(1)
    await click('person-reset-password')
    expect(text('person-change-ends')).toBe('2 open sessions end')
    await submit('person-change-dialog')
    expect(api.changes).toEqual([{ method: 'POST', path: '/persons/1/password/reset', body: {}, ifMatch: null }])
    expect(document.querySelector<HTMLInputElement>(`${id('person-shown-password-value')} input, input${id('person-shown-password-value')}`)!.value).toBe(GENERATED)
    expect(text('person-open-sessions')).toBe('0')
  })

  it('resets the second factors', async () => {
    const { api, wrapper } = await open(1)
    await click('person-reset-factors')
    expect(text('person-change-ends')).toBe('2 second factors are removed2 open sessions end')
    await enter('person-change-reason', 'phone lost')
    await submit('person-change-dialog')
    expect(api.changes).toEqual([{ method: 'POST', path: '/persons/1/second-factors/reset', body: { reason: 'phone lost' }, ifMatch: null }])
    expect(text('person-second-factors')).toBe('None')
    expect(wrapper.find(id('person-reset-factors')).exists()).toBe(false)
  })

  it.each([
    ['person-reset-password', 403, 'Only the local system admin account'],
    ['person-reset-password', 409, 'no password'],
    ['person-reset-factors', 409, 'no second factor'],
  ])('explains the rejection of %s with %s', async (button, status, message) => {
    await open(1, { reject: { status, type: status === 403 ? 'forbidden' : 'conflict' } })
    await click(button)
    await submit('person-change-dialog')
    expect(text('person-change-failure')).toContain(message)
  })

  // ---- element ----

  it('links an element found by name and removes the link', async () => {
    const { api } = await open(1)
    await click('person-link')
    await enter('person-element-query', 'an')
    find('person-element-query')!.closest('form')!.dispatchEvent(new Event('submit', { cancelable: true }))
    await flushPromises()
    const found = document.querySelectorAll<HTMLElement>(id('person-element-candidate'))
    expect([...found].map((item) => item.textContent)).toEqual([expect.stringContaining('Anna Muster')])
    found[0]!.querySelector('button')!.click()
    await flushPromises()
    await flushPromises()
    expect(text('person-element-name')).toBe('Anna Muster')
    await click('person-unlink')
    expect(text('person-change-dialog')).toContain('Anna Muster')
    await submit('person-change-dialog')
    expect(text('person-element-name')).toBe('No element is linked.')
    expect(api.changes.map((change) => [change.body, change.ifMatch])).toEqual([
      [{ entityId: ELEMENTS[0]!.entityId }, '"1"'],
      [{ entityId: null }, '"2"'],
    ])
  })

  it.each([
    [409, 'conflict', 'Another account'],
    [422, 'validation-failed', 'cannot be linked'],
  ])('explains the rejection of a link with %s', async (status, type, message) => {
    await open(1, { reject: { status, type } })
    await click('person-link')
    await enter('person-element-query', 'anna')
    find('person-element-query')!.closest('form')!.dispatchEvent(new Event('submit', { cancelable: true }))
    await flushPromises()
    find('person-element-candidate')!.querySelector('button')!.click()
    await flushPromises()
    expect(text('person-element-failure')).toContain(message)
  })

  it('searches from two characters on', async () => {
    const { api } = await open(1)
    await click('person-link')
    await enter('person-element-query', ' a ')
    expect(find('person-element-search')!.hasAttribute('disabled')).toBe(true)
    await enter('person-element-query', 'zz')
    find('person-element-query')!.closest('form')!.dispatchEvent(new Event('submit', { cancelable: true }))
    await flushPromises()
    expect(find('person-element-empty')).not.toBeNull()
    expect(api.requests.filter((path) => path.includes('link-candidates'))).toEqual(['/api/v1/admin/person-link-candidates?q=zz'])
  })

  it('names a link of the account mapping and offers no removal', async () => {
    const { wrapper } = await open(1, { persons: as({ linkSource: 'mapping', mappedEntityId: 71 }), access: { element: { entityId: 71, name: 'Anna Muster', deleted: false } } })
    expect(text('person-element-name')).toContain('Linked through the account mapping')
    expect(wrapper.find(id('person-unlink')).exists()).toBe(false)
  })

  it('marks a deleted element and names a conflict of the mapping', async () => {
    await open(1, { persons: as({ linkSource: 'manual', entityId: 72, mappingConflict: { entityIds: [71, 72], accountCount: 1 } }), access: { element: { entityId: 72, name: 'Andreas Muster', deleted: true } } })
    expect(text('person-element-name')).toContain('Deleted')
    expect(find('person-mapping-conflict')).not.toBeNull()
  })
})
