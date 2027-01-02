import ui from '@nuxt/ui/vue-plugin'
import { enableAutoUnmount, flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import type { Router } from 'vue-router'
import { i18n, setLanguage } from '../../../i18n'
import { session } from '../../../shared/state/session'
import { ME_AUDIT_READER, ME_PERSON_MANAGER, personsApi, PERSONS } from '../../../test/persons'
import { testRouter } from '../../../test/router'
import PersonsPage from './PersonsPage.vue'

enableAutoUnmount(afterEach)

// spec identity/personal-data-export "Page for persons" and "Persons without an account" (US-185)
describe('PersonsPage', () => {
  const saved: string[] = []
  const original = { create: URL.createObjectURL, revoke: URL.revokeObjectURL, click: HTMLAnchorElement.prototype.click }

  beforeEach(() => {
    saved.length = 0
    session.me = undefined
    session.loaded = false
    setLanguage('en')
    URL.createObjectURL = () => 'blob:file'
    URL.revokeObjectURL = () => undefined
    HTMLAnchorElement.prototype.click = function (this: HTMLAnchorElement) {
      saved.push(this.download)
    }
  })

  afterEach(() => {
    URL.createObjectURL = original.create
    URL.revokeObjectURL = original.revoke
    HTMLAnchorElement.prototype.click = original.click
  })

  async function open(options: Parameters<typeof personsApi>[0] = {}) {
    const api = personsApi(options)
    const router: Router = testRouter()
    const wrapper = mount(PersonsPage, { props: { fetchFn: api.fetch }, global: { plugins: [ui, i18n, router] }, attachTo: document.body })
    await flushPromises()
    return { wrapper, api, router }
  }

  const id = (testId: string) => `[data-testid="${testId}"]`
  const rows = (wrapper: VueWrapper) => wrapper.findAll(id('person-row'))
  const input = (wrapper: VueWrapper, testId: string) => wrapper.get(`${id(testId)} input, input${id(testId)}`)

  it('lists the accounts of people by name with their status, without service accounts', async () => {
    const { wrapper } = await open()
    expect(rows(wrapper).map((row) => row.find('td').text())).toEqual(['Erika Example', 'Ines Paused', 'Ivo Invited', 'Kurt Sample', 'Olga Former'])
    expect(rows(wrapper).map((row) => row.findAll('td')[2]!.text())).toEqual(['Active', 'Inactive', 'Invited', 'Active', 'Offboarded'])
  })

  it('filters by name and by e-mail address', async () => {
    const { wrapper } = await open()
    await input(wrapper, 'persons-filter').setValue('ERI')
    expect(rows(wrapper)).toHaveLength(1)
    await input(wrapper, 'persons-filter').setValue('ivo@')
    expect(rows(wrapper)[0]!.text()).toContain('Ivo Invited')
    await input(wrapper, 'persons-filter').setValue('nobody')
    expect(wrapper.find(id('persons-empty')).exists()).toBe(true)
  })

  it.each([
    [100, 100, false],
    [101, 100, true],
  ])('of %s accounts shows %s', async (count, shown, cut) => {
    const persons = Array.from({ length: count }, (_, index) => ({ ...PERSONS[0]!, id: index + 1, name: `Person ${index}` }))
    const { wrapper } = await open({ persons })
    expect(rows(wrapper)).toHaveLength(shown)
    expect(wrapper.find(id('persons-cut')).exists()).toBe(cut)
  })

  it('exports the data of an account and names the file', async () => {
    const { wrapper, api } = await open()
    await input(wrapper, 'persons-filter').setValue('eri')
    const button = rows(wrapper)[0]!.get(id('personal-data-export-button'))
    expect(button.attributes('aria-label')).toBe('Export data: Erika Example')
    await button.trigger('click')
    await flushPromises()
    expect(api.requests).toContain('/api/v1/admin/persons/1/personal-data')
    expect(saved).toEqual(['personal-data-1-2027-01-01.json'])
    expect(rows(wrapper)[0]!.get(id('personal-data-export-message')).text()).toBe('The file personal-data-1-2027-01-01.json was downloaded.')
  })

  it.each([
    [403, 'You may not export this data.'],
    [404, 'This person no longer exists.'],
    [429, 'Too many exports. Try again in 7 seconds.'],
    [503, 'The export took too long. Try again later.'],
    [500, 'The export failed.'],
  ])('says why there is no file for status %s', async (exportStatus, message) => {
    const { wrapper } = await open({ exportStatus })
    await rows(wrapper)[0]!.get(id('personal-data-export-button')).trigger('click')
    await flushPromises()
    expect(saved).toEqual([])
    expect(wrapper.get(id('personal-data-export-message')).text()).toBe(message)
  })

  it('offers neither the export nor the search without audit:read and says what is missing', async () => {
    const { wrapper } = await open({ me: ME_PERSON_MANAGER })
    expect(rows(wrapper)).toHaveLength(5)
    expect(wrapper.get(id('persons-no-export')).text()).toContain('audit:read')
    expect(wrapper.find(id('personal-data-export-button')).exists()).toBe(false)
    expect(wrapper.find(id('person-elements')).exists()).toBe(false)
  })

  it('reads nothing without person:manage', async () => {
    const { wrapper, api } = await open({ me: ME_AUDIT_READER })
    expect(wrapper.find(id('no-persons-access')).exists()).toBe(true)
    expect(api.requests.filter((path) => path.includes('/admin/'))).toEqual([])
  })

  it('says that the persons could not be loaded', async () => {
    const { wrapper } = await open({ listStatus: 500 })
    expect(wrapper.get(id('persons-load-failure')).text()).toBe('The persons could not be loaded.')
  })

  it.each([
    ['a', false],
    [' a ', false],
    ['an', true],
  ])('searches for "%s": %s', async (text, allowed) => {
    const { wrapper, api } = await open()
    await input(wrapper, 'person-elements-query').setValue(text)
    expect(wrapper.get(id('person-elements-search')).attributes('disabled') === undefined).toBe(allowed)
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(api.requests.filter((path) => path.includes('person-elements'))).toEqual(allowed ? ['/api/v1/admin/person-elements?q=an'] : [])
    expect(input(wrapper, 'person-elements-query').attributes('maxlength')).toBe('100')
  })

  it('finds persons without an account, marks deleted ones and exports them', async () => {
    const { wrapper, api } = await open({ more: true })
    await input(wrapper, 'person-elements-query').setValue('muster')
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    const found = wrapper.findAll(id('person-element-row'))
    expect(found.map((row) => row.text().includes('Deleted'))).toEqual([false, true])
    expect(wrapper.find(id('person-elements-more')).exists()).toBe(true)
    await found[0]!.get(id('personal-data-export-button')).trigger('click')
    await flushPromises()
    expect(api.requests).toContain('/api/v1/admin/person-elements/71/personal-data')
    expect(saved).toEqual(['personal-data-element-71-2027-01-01.json'])
  })

  it('says when no person was found and when the search failed', async () => {
    const { wrapper } = await open()
    await input(wrapper, 'person-elements-query').setValue('zzz')
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(wrapper.find(id('person-elements-empty')).exists()).toBe(true)
    const failing = await open({ searchStatus: 500 })
    await input(failing.wrapper, 'person-elements-query').setValue('zzz')
    await failing.wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(failing.wrapper.get(id('person-elements-failure')).text()).toBe('The search failed.')
  })

  // spec identity/person-administration "Create a person on the page" (US-191)
  const inDialog = (testId: string) => document.querySelector<HTMLElement>(id(testId))!
  async function enter(testId: string, text: string) {
    const element = document.querySelector<HTMLInputElement>(`${id(testId)} input, input${id(testId)}`)!
    element.value = text
    element.dispatchEvent(new Event('input'))
    await flushPromises()
  }
  async function openDialog(options: Parameters<typeof personsApi>[0] = {}) {
    const page = await open(options)
    await page.wrapper.get(id('person-new')).trigger('click')
    await flushPromises()
    return page
  }
  async function submit() {
    inDialog('person-create-dialog').dispatchEvent(new Event('submit', { cancelable: true }))
    await flushPromises()
    await flushPromises()
  }

  it('creates a person, opens the page of the person and has the person in the list', async () => {
    const { wrapper, api, router } = await openDialog()
    await enter('person-create-name', ' Nora New ')
    await enter('person-create-email', 'nora@example.org')
    await submit()
    expect(api.changes).toEqual([{ method: 'POST', path: '/persons', body: { name: 'Nora New', email: 'nora@example.org' }, ifMatch: null }])
    expect(router.currentRoute.value.path).toBe('/admin/persons/50')
    expect(rows(wrapper).some((row) => row.text().includes('Nora New') && row.text().includes('Invited'))).toBe(true)
    expect(inDialog('person-create-dialog')).toBeNull()
  })

  it('keeps the input when the address is taken', async () => {
    const { router, api } = await openDialog()
    await enter('person-create-name', 'Erika Again')
    await enter('person-create-email', 'erika@example.org')
    await submit()
    expect(inDialog('person-create-failure').textContent).toContain('already exists')
    expect(document.querySelector<HTMLInputElement>(`${id('person-create-name')} input, input${id('person-create-name')}`)!.value).toBe('Erika Again')
    expect(router.currentRoute.value.path).toBe('/')
    expect(api.persons).toHaveLength(PERSONS.length)
  })

  const long = (length: number) => `${'a'.repeat(length - 12)}@example.org`
  it.each([
    ['a name of 1 character', 'N', 'n@example.org', true],
    ['a name of 200 characters', 'n'.repeat(200), 'n@example.org', true],
    ['a name of 201 characters', 'n'.repeat(201), 'n@example.org', false],
    ['a blank name', '  ', 'n@example.org', false],
    ['an address of 254 characters', 'Nora', long(254), true],
    ['an address of 255 characters', 'Nora', long(255), false],
    ['an address without @', 'Nora', 'example.org', false],
  ])('%s: accepted %s', async (_case, name, email, accepted) => {
    const { api } = await openDialog()
    await enter('person-create-name', name)
    await enter('person-create-email', email)
    expect(inDialog('person-create-save').hasAttribute('disabled')).toBe(!accepted)
    await submit()
    expect(api.changes).toHaveLength(accepted ? 1 : 0)
  })

  it('leads from every name to the page of the person, and offers no new person without person:manage', async () => {
    const { wrapper } = await open()
    expect(rows(wrapper)[0]!.get(id('person-open')).attributes('href')).toBe('/admin/persons/1')
    const reader = await open({ me: ME_AUDIT_READER })
    expect(reader.wrapper.find(id('person-new')).exists()).toBe(false)
  })
})
