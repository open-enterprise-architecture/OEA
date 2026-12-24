import ui from '@nuxt/ui/vue-plugin'
import USelect from '@nuxt/ui/components/Select.vue'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import { defineComponent, h, type Component } from 'vue'
import { createMemoryHistory, createRouter, RouterView } from 'vue-router'
import { session } from '../../../shared/state/session'
import { IDS, ME_METAMODEL_ADMIN, metamodelApi } from '../../../test/metamodel'
import { unsavedTab } from '../../../test/unsavedTab'
import ContinuumModelSection from './ContinuumModelSection.vue'
import LineageModelSection from './LineageModelSection.vue'
import OrganizationModelSection from './OrganizationModelSection.vue'
import MetamodelPage from '../pages/MetamodelPage.vue'

// design D6 of us-173-work-area-tabs, one behavior test per registered form of the metamodel: a change makes the tab dirty, the stored
// value set back makes it clean, and saved is clean
const mounted: VueWrapper[] = []
afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
})

describe.each([
  { name: 'lineage model', names: 'Lineage model', component: LineageModelSection, save: 'lineage-save', selects: [0, 1], values: [IDS.zone, IDS.dataFlow] },
  { name: 'organization model', names: 'Organization model', component: OrganizationModelSection, save: 'organization-save', selects: [0, 3], values: [IDS.zone, IDS.dataFlow] },
  { name: 'continuum model', names: 'Continuum model', component: ContinuumModelSection, save: 'continuum-save', selects: [0, 1], values: [IDS.zone, IDS.service] },
] as { name: string; names: string; component: Component; save: string; selects: number[]; values: string[] }[])('the $name section', (form) => {
  it('is dirty after a change, clean when it is taken back, and clean after saving', async () => {
    const tab = unsavedTab()
    const api = metamodelApi()
    const wrapper = mount(form.component, { props: { canWrite: true, fetchFn: api.fetch }, global: { plugins: [ui], provide: tab.provide }, attachTo: document.body })
    mounted.push(wrapper)
    await flushPromises()
    const select = (index: number) => wrapper.findAllComponents(USelect)[index]!
    expect(tab.dirty()).toBe(false)
    for (const [position, index] of form.selects.entries()) await select(index).setValue(form.values[position])
    expect(tab.dirty()).toBe(true)
    expect(tab.names()).toEqual([form.names])
    for (const index of form.selects) await select(index).setValue('none')
    await flushPromises()
    expect(tab.dirty()).toBe(false)
    for (const [position, index] of form.selects.entries()) await select(index).setValue(form.values[position])
    await wrapper.get(`[data-testid="${form.save}"]`).trigger('click')
    await flushPromises()
    expect(api.requests.some((request) => request.method === 'PUT')).toBe(true)
    expect(tab.dirty()).toBe(false)
  })
})

describe('the translations section', () => {
  it('is dirty after a change, clean when the stored text is set back, and clean after saving', async () => {
    const tab = unsavedTab()
    session.me = undefined
    session.loaded = false
    const api = metamodelApi({ me: { ...ME_METAMODEL_ADMIN, uiLanguage: 'de' } })
    const placeholder = { template: '<div />' }
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [{ path: '/', component: placeholder }, { path: '/login', component: placeholder }, { path: '/metamodel/:section?/:id?', component: MetamodelPage, props: (route) => ({ ...route.params, fetchFn: api.fetch }) }],
    })
    await router.push('/metamodel/translations')
    const wrapper = mount(defineComponent({ render: () => h(RouterView) }), { global: { plugins: [ui, router], provide: tab.provide }, attachTo: document.body })
    mounted.push(wrapper)
    await flushPromises()
    const input = () => wrapper.get('[data-testid="translation-input-Network Zone"] input, input[data-testid="translation-input-Network Zone"]')
    const stored = (input().element as HTMLInputElement).value
    expect(tab.dirty()).toBe(false)
    await input().setValue('Netzwerkzone')
    expect(tab.dirty()).toBe(true)
    expect(tab.names()).toEqual(['Übersetzungen'])
    await input().setValue(stored)
    expect(tab.dirty()).toBe(false)
    await input().setValue('Netzwerkzone')
    await wrapper.get('[data-testid="translation-save"]').trigger('click')
    await flushPromises()
    expect(tab.dirty()).toBe(false)
  })
})
