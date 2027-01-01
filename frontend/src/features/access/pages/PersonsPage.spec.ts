import ui from '@nuxt/ui/vue-plugin'
import { enableAutoUnmount, flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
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
    const wrapper = mount(PersonsPage, { props: { fetchFn: api.fetch }, global: { plugins: [ui, i18n, testRouter()] } })
    await flushPromises()
    return { wrapper, api }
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
})
