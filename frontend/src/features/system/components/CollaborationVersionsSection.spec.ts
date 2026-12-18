import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import { backend, problem, type Backend } from '../../../test/systemSettings'
import CollaborationVersionsSection from './CollaborationVersionsSection.vue'

// spec diagram/diagram-co-editing "Section Versions of the diagram history on SCR-038" (US-162; design D7 of
// us-162-diagram-co-editing): both windows with their limits and the stale version
const mounted: VueWrapper[] = []
async function section(api: Backend) {
  const wrapper = mount(CollaborationVersionsSection, { props: { fetchFn: api.fetch }, global: { plugins: [ui] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  return wrapper
}

const id = (value: string) => `[data-testid="${value}"]`
const puts = (api: Backend) => api.recorded.filter((request) => request.init?.method === 'PUT')

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
})

describe('CollaborationVersionsSection', () => {
  it('shows the windows 2 and 15 and no save before a change', async () => {
    const wrapper = await section(backend())
    expect((wrapper.get(id('collaboration-versions-idle')).element as HTMLInputElement).value).toBe('2')
    expect((wrapper.get(id('collaboration-versions-max')).element as HTMLInputElement).value).toBe('15')
    expect(wrapper.get(id('collaboration-versions-save')).attributes('disabled')).toBeDefined()
  })

  it('saves both windows with the version of the ETag', async () => {
    const api = backend()
    const wrapper = await section(api)
    await wrapper.get(id('collaboration-versions-idle')).setValue('5')
    await wrapper.get(id('collaboration-versions-max')).setValue('30')
    await wrapper.get(id('collaboration-versions-save')).trigger('click')
    await flushPromises()
    expect(JSON.parse(String(puts(api)[0]!.init!.body))).toEqual({ idleMinutes: 5, maxMinutes: 30 })
    expect((puts(api)[0]!.init!.headers as Record<string, string>)['If-Match']).toBe('"1"')
    expect(api.versionsStored()).toEqual({ idleMinutes: 5, maxMinutes: 30 })
    expect(wrapper.find(id('collaboration-versions-saved')).exists()).toBe(true)
  })

  // the last valid value saves, the first invalid one keeps "Save" disabled and sends nothing
  it.each([
    ['1', '15', true],
    ['60', '60', true],
    ['0', '15', false],
    ['61', '240', false],
    ['2', '5', true],
    ['2', '4', false],
    ['2', '240', true],
    ['2', '241', false],
    ['10', '9', false],
  ])('idle %s and maximum %s: save is %s', async (idle, max, allowed) => {
    const api = backend()
    const wrapper = await section(api)
    await wrapper.get(id('collaboration-versions-idle')).setValue(idle)
    await wrapper.get(id('collaboration-versions-max')).setValue(max)
    const disabled = wrapper.get(id('collaboration-versions-save')).attributes('disabled') !== undefined
    expect(disabled).toBe(!allowed)
    if (!allowed) {
      expect(puts(api)).toHaveLength(0)
    }
  })

  it('opens the dialog with Reload for a stale version and keeps the entered values unsaved', async () => {
    const api = backend({ versionsPutProblem: problem(412, 'stale-version') })
    const wrapper = await section(api)
    await wrapper.get(id('collaboration-versions-idle')).setValue('5')
    await wrapper.get(id('collaboration-versions-save')).trigger('click')
    await flushPromises()
    expect(document.body.querySelector(id('collaboration-versions-stale'))).not.toBeNull()
    expect(api.versionsStored()).toEqual({ idleMinutes: 2, maxMinutes: 15 })
  })
})
