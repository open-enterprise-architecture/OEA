import ui from '@nuxt/ui/vue-plugin'
import USelect from '@nuxt/ui/components/Select.vue'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import { VISIBILITY_IDS, visibilityApi } from '../../../test/visibility'
import { unsavedTab } from '../../../test/unsavedTab'
import PersonLinkMappingSection from './PersonLinkMappingSection.vue'

// spec identity/person-entity-link "Account mapping" on SCR-032 (us-075-lane-assignments D5)

const mounted: VueWrapper[] = []

let tab = unsavedTab()

async function open(options: Parameters<typeof visibilityApi>[0] = {}) {
  tab = unsavedTab()
  const api = visibilityApi(options)
  const wrapper = mount(PersonLinkMappingSection, { props: { fetchFn: api.fetch }, global: { plugins: [ui], provide: tab.provide }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  return { wrapper, api }
}

describe('Account mapping section', () => {
  afterEach(() => {
    mounted.splice(0).forEach((wrapper) => wrapper.unmount())
    document.body.innerHTML = ''
  })

  // design D6 of us-173-work-area-tabs
  it('is dirty after a choice, clean when it is taken back, and clean after saving', async () => {
    const { wrapper, api } = await open()
    expect(tab.dirty()).toBe(false)
    await wrapper.findAllComponents(USelect)[0]!.setValue(VISIBILITY_IDS.accountId)
    await wrapper.findAllComponents(USelect)[1]!.setValue('idp-subject')
    expect(tab.dirty()).toBe(true)
    expect(tab.names()).toEqual(['Person link mapping'])
    await wrapper.findAllComponents(USelect)[0]!.setValue('none')
    await wrapper.findAllComponents(USelect)[1]!.setValue('none')
    await flushPromises()
    await wrapper.findAllComponents(USelect)[0]!.setValue(VISIBILITY_IDS.accountId)
    await wrapper.findAllComponents(USelect)[1]!.setValue('idp-subject')
    await wrapper.get('[data-testid="person-link-mapping-save"]').trigger('click')
    await flushPromises()
    expect(api.mappingPuts.length).toBe(1)
    expect(tab.dirty()).toBe(false)
  })

  it('shows no mapping at first and offers the save after a choice', async () => {
    const { wrapper, api } = await open()
    expect(wrapper.get('[data-testid="person-link-mapping-save"]').attributes('disabled')).toBeDefined()
    await wrapper.findAllComponents(USelect)[0]!.setValue(VISIBILITY_IDS.accountId)
    await wrapper.findAllComponents(USelect)[1]!.setValue('idp-subject')
    await wrapper.get('[data-testid="person-link-mapping-save"]').trigger('click')
    await flushPromises()
    expect(api.mappingPuts).toEqual([{ propertyDefId: VISIBILITY_IDS.accountId, accountAttribute: 'idp-subject' }])
    expect(wrapper.get('[data-testid="person-link-mapping-notice"]').text()).toContain('saved')
  })

  // spec platform/optimistic-locking "Conflict on the screen"
  it('shows the notice for a 412, keeps the choice, and sends the current version after "Reload"', async () => {
    const { wrapper, api } = await open({ staleOn: 'mapping' })
    await wrapper.findAllComponents(USelect)[0]!.setValue(VISIBILITY_IDS.accountId)
    await wrapper.get('[data-testid="person-link-mapping-save"]').trigger('click')
    await flushPromises()
    expect(api.ifMatches).toEqual([{ resource: 'mapping', header: '"5"' }])
    expect(wrapper.find('[data-testid="stale-version-notice"]').exists()).toBe(true)
    expect(api.mappingPuts).toEqual([])

    await wrapper.get('[data-testid="stale-version-reload"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-testid="stale-version-notice"]').exists()).toBe(false)
    await wrapper.findAllComponents(USelect)[0]!.setValue(VISIBILITY_IDS.accountId)
    await wrapper.get('[data-testid="person-link-mapping-save"]').trigger('click')
    await flushPromises()
    expect(api.ifMatches.at(-1)).toEqual({ resource: 'mapping', header: '"6"' })
    expect(api.mappingPuts).toHaveLength(1)
  })

  it('shows the generic error for a 428', async () => {
    const { wrapper } = await open({ answer428: true })
    await wrapper.findAllComponents(USelect)[0]!.setValue(VISIBILITY_IDS.accountId)
    await wrapper.get('[data-testid="person-link-mapping-save"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-testid="stale-version-notice"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="person-link-mapping-failure"]').exists()).toBe(true)
  })

  it('offers only the string properties', async () => {
    const { wrapper } = await open()
    const options = (wrapper.findAllComponents(USelect)[0]!.vm.$props as unknown as { items: { label: string }[] }).items.map((item) => item.label)
    expect(options).toEqual(expect.arrayContaining(['Account ID', 'Classification']))
    expect(options).not.toContain('Investment Cost')
  })

  it('clears the mapping with a null property', async () => {
    const { wrapper, api } = await open({ mapping: { propertyDefId: VISIBILITY_IDS.accountId, accountAttribute: 'email' } })
    await wrapper.findAllComponents(USelect)[0]!.setValue('none')
    await wrapper.get('[data-testid="person-link-mapping-save"]').trigger('click')
    await flushPromises()
    expect(api.mappingPuts).toEqual([{ propertyDefId: null, accountAttribute: null }])
  })

  it('names a rejected property', async () => {
    const { wrapper } = await open({ rejectMapping: true })
    await wrapper.findAllComponents(USelect)[0]!.setValue(VISIBILITY_IDS.classification)
    await wrapper.get('[data-testid="person-link-mapping-save"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-testid="person-link-mapping-failure"]').text()).toContain('restricted to roles')
  })

  it('shows nothing when the mapping cannot be read', async () => {
    const wrapper = mount(PersonLinkMappingSection, { props: { fetchFn: async () => new Response('{}', { status: 403 }) }, global: { plugins: [ui] } })
    mounted.push(wrapper)
    await flushPromises()
    expect(wrapper.find('[data-testid="person-link-mapping"]').exists()).toBe(false)
  })
})
