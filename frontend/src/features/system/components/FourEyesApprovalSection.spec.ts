import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import { backend, problem, type Backend } from '../../../test/systemSettings'
import FourEyesApprovalSection from './FourEyesApprovalSection.vue'

// spec identity/four-eyes-approval "Setting Four-eyes approval", "Enabling needs two administrators" and "Section Four-eyes
// approval on SCR-038" (design D1 and D8 of us-150-four-eyes-approval)
const mounted: VueWrapper[] = []
async function section(api: Backend) {
  const wrapper = mount(FourEyesApprovalSection, { props: { fetchFn: api.fetch }, global: { plugins: [ui] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  return wrapper
}

const id = (value: string) => `[data-testid="${value}"]`
const puts = (api: Backend) => api.recorded.filter((request) => request.init?.method === 'PUT')

async function setTimeout(wrapper: VueWrapper, value: string) {
  await wrapper.get(id('four-eyes-timeout')).setValue(value)
}

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
})

describe('FourEyesApprovalSection', () => {
  it('shows the switch off, the timeout 7 and the pending count', async () => {
    const wrapper = await section(backend({ fourEyes: { pendingCount: 3 } }))
    expect(wrapper.get('h2').text()).toBe('Four-eyes approval')
    expect((wrapper.get(id('four-eyes-timeout')).element as HTMLInputElement).value).toBe('7')
    expect(wrapper.get(id('four-eyes-pending')).text()).toBe('3 pending requests.')
    expect(wrapper.get(id('four-eyes-save')).attributes('disabled')).toBeDefined()
    expect(wrapper.get(id('four-eyes-manual')).attributes('href')).toContain('four-eyes-approval')
  })

  it('saves the switch and the timeout with the version of the ETag', async () => {
    const api = backend()
    const wrapper = await section(api)
    await wrapper.get(id('four-eyes-enabled')).trigger('click')
    await setTimeout(wrapper, '14')
    await wrapper.get(id('four-eyes-save')).trigger('click')
    await flushPromises()
    expect(JSON.parse(String(puts(api)[0]!.init!.body))).toEqual({ enabled: true, timeoutDays: 14 })
    expect((puts(api)[0]!.init!.headers as Record<string, string>)['If-Match']).toBe('"1"')
    expect(api.fourEyesStored()).toEqual({ enabled: true, timeoutDays: 14 })
    expect(wrapper.find(id('four-eyes-saved')).exists()).toBe(true)
  })

  // the timeout: 1 and 30 are saved, 0 and 31 are not (and neither is a fraction or an empty value)
  it.each([
    ['1', true],
    ['30', true],
    ['0', false],
    ['31', false],
    ['7.5', false],
    ['', false],
  ])('the timeout %s is saved: %s', async (value, accepted) => {
    const api = backend()
    const wrapper = await section(api)
    await setTimeout(wrapper, value)
    const save = wrapper.get(id('four-eyes-save'))
    if (accepted) {
      await save.trigger('click')
      await flushPromises()
      expect(puts(api)).toHaveLength(1)
      expect(api.fourEyesStored().timeoutDays).toBe(Number(value))
    } else {
      expect(save.attributes('disabled')).toBeDefined()
      expect(wrapper.text()).toContain('Use a whole number from 1 to 30.')
      await save.trigger('click')
      expect(puts(api)).toHaveLength(0)
    }
  })

  it('shows the message for fewer than two administrators and keeps the setting', async () => {
    const api = backend({ fourEyesPutProblem: problem(422, 'approval-needs-two-administrators') })
    const wrapper = await section(api)
    await wrapper.get(id('four-eyes-enabled')).trigger('click')
    await wrapper.get(id('four-eyes-save')).trigger('click')
    await flushPromises()
    expect(wrapper.get(id('four-eyes-message')).text()).toBe('Four-eyes approval needs at least two administrators.')
    expect(api.fourEyesStored().enabled).toBe(false)
  })

  it('asks before switching off with pending requests and reports the cancelled ones', async () => {
    const api = backend({ fourEyes: { enabled: true, pendingCount: 3 } })
    const wrapper = await section(api)
    await wrapper.get(id('four-eyes-enabled')).trigger('click')
    await wrapper.get(id('four-eyes-save')).trigger('click')
    await flushPromises()
    expect(document.querySelector(id('four-eyes-confirm'))!.textContent).toContain('3 pending requests will be cancelled.')
    expect(puts(api)).toHaveLength(0)
    ;(document.querySelector(id('four-eyes-confirm-cancel')) as HTMLElement).click()
    await flushPromises()
    expect(puts(api)).toHaveLength(0)
    await wrapper.get(id('four-eyes-save')).trigger('click')
    await flushPromises()
    ;(document.querySelector(id('four-eyes-confirm-ok')) as HTMLElement).click()
    await flushPromises()
    expect(puts(api)).toHaveLength(1)
    expect(api.fourEyesStored().enabled).toBe(false)
    expect(wrapper.get(id('four-eyes-saved')).text()).toBe('Saved. 3 requests were cancelled.')
  })

  it('does not ask without pending requests, and not when switching on', async () => {
    const off = backend({ fourEyes: { enabled: true, pendingCount: 0 } })
    const wrapper = await section(off)
    await wrapper.get(id('four-eyes-enabled')).trigger('click')
    await wrapper.get(id('four-eyes-save')).trigger('click')
    await flushPromises()
    expect(document.querySelector(id('four-eyes-confirm'))).toBeNull()
    expect(puts(off)).toHaveLength(1)
    const on = backend({ fourEyes: { enabled: false, pendingCount: 2 } })
    const other = await section(on)
    await other.get(id('four-eyes-enabled')).trigger('click')
    await other.get(id('four-eyes-save')).trigger('click')
    await flushPromises()
    expect(document.querySelector(id('four-eyes-confirm'))).toBeNull()
    expect(puts(on)).toHaveLength(1)
  })

  it('offers the dialog for a stale version and reloads the current setting', async () => {
    const api = backend({ fourEyesPutProblem: problem(412, 'stale-version', { currentVersion: 2 }) })
    const wrapper = await section(api)
    await setTimeout(wrapper, '10')
    await wrapper.get(id('four-eyes-save')).trigger('click')
    await flushPromises()
    expect(document.querySelector(id('four-eyes-stale'))).not.toBeNull()
    const reads = () => api.recorded.filter((request) => request.path.endsWith('privileged-change-approval') && request.init?.method === undefined).length
    const before = reads()
    ;(document.querySelector(id('four-eyes-stale-reload')) as HTMLElement).click()
    await flushPromises()
    expect(reads()).toBe(before + 1)
    expect(document.querySelector(id('four-eyes-stale'))).toBeNull()
  })

  it('shows a failure to load', async () => {
    const wrapper = await section({ ...backend(), fetch: (async () => problem(500, 'internal')) as typeof fetch })
    expect(wrapper.find(id('four-eyes-load-failed')).exists()).toBe(true)
  })
})
