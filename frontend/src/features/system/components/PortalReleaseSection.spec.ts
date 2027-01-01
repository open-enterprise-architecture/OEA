import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import { backend, problem, type Backend } from '../../../test/systemSettings'
import PortalReleaseSection from './PortalReleaseSection.vue'

// spec portal/portal-release, requirement "Section Web portal on SCR-038" (US-186)
const mounted: VueWrapper[] = []
async function section(api: Backend) {
  const wrapper = mount(PortalReleaseSection, { props: { fetchFn: api.fetch }, global: { plugins: [ui] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  return wrapper
}

const id = (value: string) => `[data-testid="${value}"]`
const puts = (api: Backend) => api.recorded.filter((request) => request.init?.method === 'PUT')
const on = (wrapper: VueWrapper, name: string) => wrapper.get(id(name)).attributes('aria-checked') === 'true'
const disabled = (wrapper: VueWrapper, name: string) => wrapper.get(id(name)).attributes('disabled') !== undefined

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
})

describe('PortalReleaseSection', () => {
  it('shows the repository released, the notes not, and no save before a change', async () => {
    const wrapper = await section(backend())
    expect(on(wrapper, 'portal-release-repository')).toBe(true)
    expect(on(wrapper, 'portal-release-notes')).toBe(false)
    expect(disabled(wrapper, 'portal-release-save')).toBe(true)
    const hint = wrapper.get(id('portal-release-notes')).attributes('aria-describedby')!
    expect(document.getElementById(hint)!.textContent).toContain('Comments never appear in the portal')
  })

  it('saves both switches with the version of the ETag', async () => {
    const api = backend()
    const wrapper = await section(api)
    await wrapper.get(id('portal-release-notes')).trigger('click')
    await wrapper.get(id('portal-release-save')).trigger('click')
    await flushPromises()
    expect(JSON.parse(String(puts(api)[0]!.init!.body))).toEqual({ repositoryReleased: true, notesReleased: true })
    expect((puts(api)[0]!.init!.headers as Record<string, string>)['If-Match']).toBe('"1"')
    expect(wrapper.find(id('portal-release-saved')).exists()).toBe(true)
    expect(disabled(wrapper, 'portal-release-save')).toBe(true)
  })

  it('disables the notes while the repository is not released and keeps their value', async () => {
    const api = backend({ portalRelease: { notesReleased: true } })
    const wrapper = await section(api)
    await wrapper.get(id('portal-release-repository')).trigger('click')
    expect(disabled(wrapper, 'portal-release-notes')).toBe(true)
    await wrapper.get(id('portal-release-save')).trigger('click')
    await flushPromises()
    expect(api.portalReleaseStored()).toEqual({ repositoryReleased: false, notesReleased: true })
    await wrapper.get(id('portal-release-repository')).trigger('click')
    expect(disabled(wrapper, 'portal-release-notes')).toBe(false)
  })

  it('opens the dialog with Reload for a stale version and shows the stored values again', async () => {
    const api = backend({ portalReleasePutProblem: problem(412, 'stale-version') })
    const wrapper = await section(api)
    await wrapper.get(id('portal-release-repository')).trigger('click')
    await wrapper.get(id('portal-release-save')).trigger('click')
    await flushPromises()
    document.body.querySelector<HTMLElement>(id('portal-release-stale-reload'))!.click()
    await flushPromises()
    expect(on(wrapper, 'portal-release-repository')).toBe(true)
    expect(api.portalReleaseStored()).toEqual({ repositoryReleased: true, notesReleased: false })
  })

  it('says that the save failed and keeps the change', async () => {
    const wrapper = await section(backend({ portalReleasePutProblem: problem(500, 'internal') }))
    await wrapper.get(id('portal-release-repository')).trigger('click')
    await wrapper.get(id('portal-release-save')).trigger('click')
    await flushPromises()
    expect(wrapper.get(id('portal-release-message')).text()).toContain('The setting could not be saved.')
    expect(on(wrapper, 'portal-release-repository')).toBe(false)
    expect(disabled(wrapper, 'portal-release-save')).toBe(false)
  })
})
