import ui from '@nuxt/ui/vue-plugin'
import USelect from '@nuxt/ui/components/Select.vue'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import { IDS, metamodelApi, type MetamodelApi } from '../../../test/metamodel'
import ContinuumModelSection from './ContinuumModelSection.vue'

// spec continuum/continuum-library "Continuum model on the metamodel configuration" on SCR-030 (us-107-continuum-building-blocks D8)

const mounted: VueWrapper[] = []

async function open(canWrite: boolean, options: Parameters<typeof metamodelApi>[0] = {}): Promise<{ wrapper: VueWrapper; api: MetamodelApi }> {
  const api = metamodelApi(options)
  const wrapper = mount(ContinuumModelSection, { props: { canWrite, fetchFn: api.fetch }, global: { plugins: [ui] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  return { wrapper, api }
}

// the order of the selects: the groups of the section
const PARTS = [
  'abb', 'sbb', 'refines', 'implements', 'instanceOf', 'conformsTo', 'continuumLevel', 'industryLevel', 'industry',
  'pattern', 'referenceArchitecture', 'composedOf', 'relatedTo', 'problem',
  'governanceStatus', 'prohibitedStatus', 'deprecatedStatus', 'architectureGovernanceStatus', 'approvedStatus',
  'trmCategory', 'classifiedIn', 'preferredStandard', 'acceptedAlternative', 'deprecatedOption', 'evaluationCriteria', 'lastReviewed',
]
const selectOf = (wrapper: VueWrapper, part: string) => wrapper.findAllComponents(USelect)[PARTS.indexOf(part)]!
const itemsOf = (wrapper: VueWrapper, part: string) =>
  (selectOf(wrapper, part).vm.$props as unknown as { items: { value: string; label: string }[] }).items

const puts = (api: MetamodelApi) => api.requests.filter((request) => request.path === '/api/v1/metamodel/continuum-model' && request.method === 'PUT')

describe('Continuum model section', () => {
  afterEach(() => {
    mounted.splice(0).forEach((wrapper) => wrapper.unmount())
    document.body.innerHTML = ''
  })

  it('shows a reader the parts as text and offers no save', async () => {
    const { wrapper } = await open(false, { continuum: { abb: IDS.zone, continuumLevel: IDS.status, industryLevel: IDS.active } })
    expect(wrapper.get('[data-testid="continuum-value-abb"]').text()).toBe('Network Zone')
    expect(wrapper.get('[data-testid="continuum-value-continuumLevel"]').text()).toBe('Status')
    expect(wrapper.get('[data-testid="continuum-value-industryLevel"]').text()).toBe('active')
    expect(wrapper.get('[data-testid="continuum-value-sbb"]').text()).toBe('Not set')
    expect(wrapper.find('[data-testid="continuum-save"]').exists()).toBe(false)
    expect(wrapper.findAllComponents(USelect)).toHaveLength(0)
  })

  it('saves the whole setting with the version read after a change', async () => {
    const { wrapper, api } = await open(true)
    expect(wrapper.get('[data-testid="continuum-save"]').attributes('disabled')).toBeDefined()
    await selectOf(wrapper, 'sbb').setValue(IDS.service)
    expect(wrapper.get('[data-testid="continuum-save"]').attributes('disabled')).toBeUndefined()
    await wrapper.get('[data-testid="continuum-save"]').trigger('click')
    await flushPromises()
    expect(puts(api)).toHaveLength(1)
    expect(puts(api)[0]!.ifMatch).toBe('"1"')
    expect(puts(api)[0]!.body).toMatchObject({ sbb: IDS.service, abb: null, refines: null, industryLevel: null })
    expect(wrapper.get('[data-testid="continuum-notice"]').text()).toContain('saved')
    expect(wrapper.get('[data-testid="continuum-save"]').attributes('disabled')).toBeDefined()
  })

  it('offers element types, connection types, enum properties, text properties and the values of the chosen property', async () => {
    const { wrapper } = await open(true, { continuum: { continuumLevel: IDS.status } })
    const labels = (part: string) => itemsOf(wrapper, part).map((item) => item.label)
    expect(labels('abb')).toContain('Network Zone')
    expect(labels('abb')).not.toContain('Data Flow')
    expect(labels('refines')).toContain('Data Flow')
    expect(labels('refines')).not.toContain('Network Zone')
    expect(labels('continuumLevel')).toContain('Status')
    expect(labels('continuumLevel')).not.toContain('Owner')
    expect(labels('industry')).toContain('Owner')
    expect(labels('industry')).not.toContain('Status')
    expect(labels('industryLevel')).toEqual(['Not set', 'planned', 'active'])
  })

  it('shows the seven parts of the patterns in two groups and the hint on blueprints', async () => {
    const { wrapper } = await open(true)
    const patterns = wrapper.get('[data-testid="continuum-group-patterns"]')
    for (const part of ['pattern', 'referenceArchitecture', 'composedOf', 'relatedTo', 'problem']) {
      expect(patterns.find(`[data-testid="continuum-part-${part}"]`).exists(), part).toBe(true)
    }
    const governance = wrapper.get('[data-testid="continuum-group-governance"]')
    for (const part of ['governanceStatus', 'prohibitedStatus', 'deprecatedStatus', 'architectureGovernanceStatus', 'approvedStatus']) {
      expect(governance.find(`[data-testid="continuum-part-${part}"]`).exists(), part).toBe(true)
    }
    expect(governance.get('[data-testid="continuum-approved-hint"]').text()).toContain('blueprint')
    expect(wrapper.findAllComponents(USelect)).toHaveLength(26)
  })

  it('shows a reader the parts of the patterns as text', async () => {
    const { wrapper } = await open(false, { continuum: { referenceArchitecture: IDS.zone } })
    expect(wrapper.get('[data-testid="continuum-value-referenceArchitecture"]').text()).toBe('Network Zone')
    expect(wrapper.get('[data-testid="continuum-value-approvedStatus"]').text()).toBe('Not set')
    expect(wrapper.find('[data-testid="continuum-save"]').exists()).toBe(false)
  })

  it('clears the approved value when the architecture governance status changes and offers the values of the new property', async () => {
    const { wrapper } = await open(true, { governanceProperty: true, continuum: { architectureGovernanceStatus: IDS.governance, approvedStatus: IDS.approved } })
    expect((selectOf(wrapper, 'approvedStatus').vm.$props as { modelValue?: string }).modelValue).toBe(IDS.approved)
    expect(itemsOf(wrapper, 'approvedStatus').map((item) => item.label)).toEqual(['Not set', 'approved', 'prohibited', 'deprecated'])
    await selectOf(wrapper, 'architectureGovernanceStatus').setValue(IDS.status)
    await flushPromises()
    expect((selectOf(wrapper, 'approvedStatus').vm.$props as { modelValue?: string }).modelValue).toBe('none')
    expect(itemsOf(wrapper, 'approvedStatus').map((item) => item.label)).toEqual(['Not set', 'planned', 'active'])
  })

  it('saves all twenty-six parts', async () => {
    const { wrapper, api } = await open(true)
    await selectOf(wrapper, 'pattern').setValue(IDS.service)
    await wrapper.get('[data-testid="continuum-save"]').trigger('click')
    await flushPromises()
    expect(puts(api)).toHaveLength(1)
    expect(Object.keys(puts(api)[0]!.body as object)).toHaveLength(26)
    expect(puts(api)[0]!.body).toMatchObject({ pattern: IDS.service, referenceArchitecture: null, composedOf: null, relatedTo: null, problem: null, architectureGovernanceStatus: null, approvedStatus: null, deprecatedStatus: null })
  })

  it('shows a 422 naming the reference architecture at its select', async () => {
    const { wrapper } = await open(true)
    // a connection type as the reference architecture
    await selectOf(wrapper, 'referenceArchitecture').setValue(IDS.dataFlow)
    await wrapper.get('[data-testid="continuum-save"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-testid="continuum-part-referenceArchitecture"]').text()).toContain('This part does not fit.')
    expect(wrapper.get('[data-testid="continuum-part-pattern"]').text()).not.toContain('This part does not fit.')
  })

  it('shows the seven parts of the TRM in a group of their own with fitting choices only', async () => {
    const { wrapper } = await open(true)
    const trm = wrapper.get('[data-testid="continuum-group-trm"]')
    const parts = trm.findAll('[data-testid^="continuum-part-"]').map((entry) => entry.attributes('data-testid'))
    expect(parts).toEqual(
      ['trmCategory', 'classifiedIn', 'preferredStandard', 'acceptedAlternative', 'deprecatedOption', 'evaluationCriteria', 'lastReviewed'].map((part) => `continuum-part-${part}`),
    )
    expect(trm.get('[data-testid="continuum-part-trmCategory"]').text()).toContain('Entity type of a TRM category')
    // an element type is no connection type and the other way round
    const elements = itemsOf(wrapper, 'trmCategory').map((item) => item.value)
    const connections = itemsOf(wrapper, 'preferredStandard').map((item) => item.value)
    expect(elements).toContain(IDS.service)
    expect(elements).not.toContain(IDS.dataFlow)
    expect(connections).toContain(IDS.dataFlow)
    expect(connections).not.toContain(IDS.service)
    // the evaluation criteria are a text property, the review date a date property (none in the fixture)
    expect(itemsOf(wrapper, 'evaluationCriteria').map((item) => item.label)).toEqual(['Not set', 'Owner'])
    expect(itemsOf(wrapper, 'lastReviewed').map((item) => item.label)).toEqual(['Not set'])
  })

  it('shows a 422 naming a TRM part at its select only', async () => {
    const { wrapper } = await open(true)
    await selectOf(wrapper, 'trmCategory').setValue(IDS.dataFlow)
    await wrapper.get('[data-testid="continuum-save"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-testid="continuum-part-trmCategory"]').text()).toContain('This part does not fit.')
    expect(wrapper.get('[data-testid="continuum-part-classifiedIn"]').text()).not.toContain('This part does not fit.')
  })

  it('offers no value while the property above it is unset', async () => {
    const { wrapper } = await open(true)
    expect(itemsOf(wrapper, 'industryLevel').map((item) => item.label)).toEqual(['Not set'])
    expect(itemsOf(wrapper, 'prohibitedStatus').map((item) => item.label)).toEqual(['Not set'])
  })

  it('clears the industry level when the continuum level changes and offers the values of the new property', async () => {
    const { wrapper } = await open(true, { governanceProperty: true, continuum: { continuumLevel: IDS.status, industryLevel: IDS.active } })
    expect((selectOf(wrapper, 'industryLevel').vm.$props as { modelValue?: string }).modelValue).toBe(IDS.active)
    await selectOf(wrapper, 'continuumLevel').setValue(IDS.governance)
    await flushPromises()
    expect((selectOf(wrapper, 'industryLevel').vm.$props as { modelValue?: string }).modelValue).toBe('none')
    expect(itemsOf(wrapper, 'industryLevel').map((item) => item.label)).toEqual(['Not set', 'approved', 'prohibited', 'deprecated'])
  })

  it('keeps the value when the property is chosen again', async () => {
    const { wrapper } = await open(true, { governanceProperty: true, continuum: { governanceStatus: IDS.governance, prohibitedStatus: IDS.prohibited } })
    await selectOf(wrapper, 'governanceStatus').setValue(IDS.governance)
    await flushPromises()
    expect((selectOf(wrapper, 'prohibitedStatus').vm.$props as { modelValue?: string }).modelValue).toBe(IDS.prohibited)
  })

  it('shows the deprecated value below the prohibited value and offers the values of the SBB governance status', async () => {
    const { wrapper } = await open(true, { governanceProperty: true, continuum: { governanceStatus: IDS.governance } })
    const governance = wrapper.get('[data-testid="continuum-group-governance"]')
    const parts = governance.findAll('[data-testid^="continuum-part-"]').map((entry) => entry.attributes('data-testid'))
    expect(parts.indexOf('continuum-part-deprecatedStatus')).toBe(parts.indexOf('continuum-part-prohibitedStatus') + 1)
    expect(governance.get('[data-testid="continuum-part-deprecatedStatus"]').text()).toContain('Value of a deprecated SBB')
    expect(itemsOf(wrapper, 'deprecatedStatus').map((item) => item.label)).toEqual(['Not set', 'approved', 'prohibited', 'deprecated'])
  })

  it('clears the prohibited and the deprecated value when the SBB governance status changes and keeps them when it is chosen again', async () => {
    const { wrapper } = await open(true, {
      governanceProperty: true,
      continuum: { governanceStatus: IDS.governance, prohibitedStatus: IDS.prohibited, deprecatedStatus: IDS.deprecated },
    })
    const value = (part: string) => (selectOf(wrapper, part).vm.$props as { modelValue?: string }).modelValue
    await selectOf(wrapper, 'governanceStatus').setValue(IDS.governance)
    await flushPromises()
    expect(value('prohibitedStatus')).toBe(IDS.prohibited)
    expect(value('deprecatedStatus')).toBe(IDS.deprecated)
    await selectOf(wrapper, 'governanceStatus').setValue(IDS.status)
    await flushPromises()
    expect(value('prohibitedStatus')).toBe('none')
    expect(value('deprecatedStatus')).toBe('none')
  })

  it('shows a 422 naming the deprecated value at its select, for the same value as the prohibited one', async () => {
    const { wrapper, api } = await open(true, { governanceProperty: true, continuum: { governanceStatus: IDS.governance, prohibitedStatus: IDS.prohibited } })
    await selectOf(wrapper, 'deprecatedStatus').setValue(IDS.prohibited)
    await wrapper.get('[data-testid="continuum-save"]').trigger('click')
    await flushPromises()
    expect(puts(api)[0]!.body).toMatchObject({ prohibitedStatus: IDS.prohibited, deprecatedStatus: IDS.prohibited })
    expect(wrapper.get('[data-testid="continuum-part-deprecatedStatus"]').text()).toContain('This part does not fit.')
    expect(wrapper.get('[data-testid="continuum-part-prohibitedStatus"]').text()).not.toContain('This part does not fit.')
  })

  it('shows a reader the deprecated value as text', async () => {
    const { wrapper } = await open(false, { governanceProperty: true, continuum: { governanceStatus: IDS.governance, deprecatedStatus: IDS.deprecated } })
    expect(wrapper.get('[data-testid="continuum-value-deprecatedStatus"]').text()).toBe('deprecated')
  })

  it('names the part that the server rejects with 422', async () => {
    const { wrapper } = await open(true)
    // a connection type as the ABB
    await selectOf(wrapper, 'abb').setValue(IDS.dataFlow)
    await wrapper.get('[data-testid="continuum-save"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-testid="continuum-failure"]').text()).toContain('Some parts do not fit')
    expect(wrapper.get('[data-testid="continuum-part-abb"]').text()).toContain('This part does not fit.')
    expect(wrapper.get('[data-testid="continuum-part-sbb"]').text()).not.toContain('This part does not fit.')
  })

  it('shows "Changed by someone else meanwhile" with "Reload" on a stale version and changes nothing', async () => {
    const { wrapper, api } = await open(true)
    // someone else saves first
    await api.fetch('/api/v1/metamodel/continuum-model', { method: 'PUT', headers: { 'If-Match': '"1"', 'Content-Type': 'application/json' }, body: JSON.stringify({ abb: IDS.zone }) })
    await selectOf(wrapper, 'sbb').setValue(IDS.service)
    await wrapper.get('[data-testid="continuum-save"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-testid="continuum-stale"]').text()).toContain('Changed by someone else meanwhile')
    expect(wrapper.find('[data-testid="continuum-notice"]').exists()).toBe(false)
    await wrapper.get('[data-testid="continuum-reload"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-testid="continuum-stale"]').exists()).toBe(false)
    expect((selectOf(wrapper, 'abb').vm.$props as { modelValue?: string }).modelValue).toBe(IDS.zone)
    expect((selectOf(wrapper, 'sbb').vm.$props as { modelValue?: string }).modelValue).toBe('none')
  })
})
