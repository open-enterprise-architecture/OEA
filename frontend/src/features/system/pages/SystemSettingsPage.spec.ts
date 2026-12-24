import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { session } from '../../../shared/state/session'
import { backend, problem, type Backend } from '../../../test/systemSettings'
import { testRouter } from '../../../test/router'
import SystemSettingsPage from './SystemSettingsPage.vue'

// spec platform/diagram-rendering-settings "Section Diagram rendering" (design D9 of us-078-plantuml-drawio)
const mounted: VueWrapper[] = []
async function page(api: Backend, props: Record<string, unknown> = {}) {
  session.me = undefined
  const router = testRouter()
  await router.push('/')
  const wrapper = mount(SystemSettingsPage, { props: { fetchFn: api.fetch, ...props }, global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  return wrapper
}

const id = (value: string) => `[data-testid="${value}"]`

afterEach(() => {
  session.me = undefined
  vi.useRealTimers()
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
})

describe('SystemSettingsPage', () => {
  it('shows the section with both URLs, the allowed hosts and a test for each', async () => {
    const wrapper = await page(backend({ settings: { plantumlServerUrl: 'http://plantuml:8080', allowedHosts: ['plantuml'], drawioEditorUrl: 'https://drawio.example.org' } }))
    expect(wrapper.get('h2').text()).toBe('Diagram rendering')
    expect((wrapper.get(id('plantuml-url')).element as HTMLInputElement).value).toBe('http://plantuml:8080')
    expect((wrapper.get(id('drawio-url')).element as HTMLInputElement).value).toBe('https://drawio.example.org')
    expect(wrapper.findAll(id('host-item')).map((item) => item.text())).toEqual(['plantuml'])
    expect(wrapper.find(id('plantuml-test')).exists()).toBe(true)
    expect(wrapper.find(id('drawio-test')).exists()).toBe(true)
  })

  it('shows nothing to a person without settings:manage', async () => {
    const api = backend({ permissions: ['entity:read'] })
    const wrapper = await page(api)
    expect(wrapper.find(id('rendering-section')).exists()).toBe(false)
    expect(wrapper.find(id('settings-no-access')).exists()).toBe(true)
    expect(api.recorded.some((request) => request.path === '/api/v1/admin/diagram-rendering')).toBe(false)
  })

  it('saves the payload with the version of the ETag', async () => {
    const api = backend()
    const wrapper = await page(api)
    expect(wrapper.get(id('settings-save')).attributes('disabled')).toBeDefined()
    await wrapper.get(id('plantuml-url')).setValue('http://plantuml:8080')
    await wrapper.get(id('host-input')).setValue('plantuml')
    await wrapper.get(id('host-add')).trigger('click')
    await wrapper.get(id('settings-save')).trigger('click')
    await flushPromises()
    const put = api.recorded.find((request) => request.init?.method === 'PUT')!
    expect(JSON.parse(String(put.init!.body))).toEqual({ plantumlServerUrl: 'http://plantuml:8080', allowedHosts: ['plantuml'], drawioEditorUrl: '', drawioEntitySearch: false })
    expect((put.init!.headers as Record<string, string>)['If-Match']).toBe('"1"')
    expect(wrapper.find(id('settings-saved')).exists()).toBe(true)
  })

  it('offers the dialog for a stale version and reloads the current settings', async () => {
    const api = backend({ putProblem: problem(412, 'stale-version', { currentVersion: 2 }) })
    const wrapper = await page(api)
    await wrapper.get(id('plantuml-url')).setValue('https://plantuml.example.org')
    await wrapper.get(id('settings-save')).trigger('click')
    await flushPromises()
    expect(document.querySelector(id('settings-stale'))).not.toBeNull()
    const before = api.recorded.filter((request) => request.path === '/api/v1/admin/diagram-rendering' && request.init?.method === undefined).length
    ;(document.querySelector(id('settings-stale-reload')) as HTMLElement).click()
    await flushPromises()
    expect(api.recorded.filter((request) => request.path === '/api/v1/admin/diagram-rendering' && request.init?.method === undefined).length).toBe(before + 1)
    expect(document.querySelector(id('settings-stale'))).toBeNull()
  })

  it.each([
    ['plantumlServerUrl', 'must be an absolute https URL'],
    ['drawioEditorUrl', 'must be an origin'],
    ['allowedHosts', 'is a host name or IP address'],
  ])('names the field of a 422 (%s)', async (field, text) => {
    const wrapper = await page(backend({ putProblem: problem(422, 'validation-failed', { invalidFields: [field] }) }))
    await wrapper.get(id('plantuml-url')).setValue('http://x')
    await wrapper.get(id('settings-save')).trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain(text)
  })

  describe('after a save', () => {
    it('reloads the page when the Draw.io URL changed', async () => {
      const reload = vi.fn()
      const wrapper = await page(backend(), { reload })
      await wrapper.get(id('drawio-url')).setValue('https://drawio.example.org')
      await wrapper.get(id('settings-save')).trigger('click')
      await flushPromises()
      expect(reload).toHaveBeenCalledTimes(1)
    })

    it.each([
      [true, 1],
      [false, 0],
    ])('asks about the inputs of other tabs before it reloads (answer "go on": %s)', async (goOn, reloads) => {
      const { setInputsConfirmer } = await import('../../../shared/workspace/unsaved')
      const reload = vi.fn()
      setInputsConfirmer(async () => goOn)
      try {
        const wrapper = await page(backend(), { reload })
        await wrapper.get(id('drawio-url')).setValue('https://drawio.example.org')
        await wrapper.get(id('settings-save')).trigger('click')
        await flushPromises()
        expect(reload).toHaveBeenCalledTimes(reloads)
      } finally {
        setInputsConfirmer(undefined)
      }
    })

    it('does not reload when only another value changed', async () => {
      const reload = vi.fn()
      const wrapper = await page(backend(), { reload })
      await wrapper.get(id('plantuml-url')).setValue('https://plantuml.example.org')
      await wrapper.get(id('settings-save')).trigger('click')
      await flushPromises()
      expect(reload).not.toHaveBeenCalled()
    })
  })

  describe('the allowed hosts', () => {
    const twenty = Array.from({ length: 20 }, (_, index) => `host${index + 1}`)

    it('accepts the 20th host and disables adding a 21st', async () => {
      const wrapper = await page(backend({ settings: { allowedHosts: twenty.slice(0, 19) } }))
      await wrapper.get(id('host-input')).setValue('host20')
      expect(wrapper.get(id('host-add')).attributes('disabled')).toBeUndefined()
      await wrapper.get(id('host-add')).trigger('click')
      expect(wrapper.findAll(id('host-item'))).toHaveLength(20)
      expect(wrapper.find(id('hosts-full')).exists()).toBe(true)
      expect((wrapper.get(id('host-input')).element as HTMLInputElement).disabled).toBe(true)
      expect(wrapper.get(id('host-add')).attributes('disabled')).toBeDefined()
    })

    it('adds a host once and removes it again', async () => {
      const wrapper = await page(backend())
      await wrapper.get(id('host-input')).setValue('plantuml')
      await wrapper.get(id('host-add')).trigger('click')
      await wrapper.get(id('host-input')).setValue('PlantUML')
      await wrapper.get(id('host-add')).trigger('click')
      expect(wrapper.findAll(id('host-item'))).toHaveLength(1)
      await wrapper.get(id('host-remove')).trigger('click')
      expect(wrapper.find(id('host-item')).exists()).toBe(false)
      expect(wrapper.find(id('hosts-empty')).exists()).toBe(true)
    })
  })

  describe('the PlantUML test', () => {
    it('sends the unsaved value and reports success', async () => {
      const api = backend()
      const wrapper = await page(api)
      await wrapper.get(id('plantuml-url')).setValue('https://plantuml.example.org')
      await wrapper.get(id('plantuml-test')).trigger('click')
      await flushPromises()
      const test = api.recorded.find((request) => request.path.endsWith('/plantuml-test'))!
      expect(JSON.parse(String(test.init!.body))).toEqual({ plantumlServerUrl: 'https://plantuml.example.org', allowedHosts: [] })
      expect(wrapper.get(id('plantuml-test-result')).text()).toBe('The connection works.')
    })

    it.each([
      ['address-not-allowed', 'The address of the server is not allowed.'],
      ['unreachable', 'The server is not reachable.'],
      ['timeout', 'The server did not answer in time.'],
      ['invalid-response', 'The server answered, but not as a PlantUML or Draw.io server does.'],
      ['not-https', 'The server could not be reached securely'],
    ])('reports %s', async (reason, text) => {
      const wrapper = await page(backend({ test: { ok: false, reason } }))
      await wrapper.get(id('plantuml-url')).setValue('https://plantuml.example.org')
      await wrapper.get(id('plantuml-test')).trigger('click')
      await flushPromises()
      expect(wrapper.get(id('plantuml-test-result')).text()).toContain(text)
    })

    it('is disabled without a URL', async () => {
      const wrapper = await page(backend())
      expect(wrapper.get(id('plantuml-test')).attributes('disabled')).toBeDefined()
    })
  })

  describe('the Draw.io test', () => {
    it('tests the saved URL and shows the result', async () => {
      const drawioTest = vi.fn(async () => ({ ok: true as const }))
      const wrapper = await page(backend({ settings: { drawioEditorUrl: 'https://drawio.example.org' } }), { drawioTest })
      await wrapper.get(id('drawio-test')).trigger('click')
      await flushPromises()
      expect(drawioTest).toHaveBeenCalledWith('https://drawio.example.org', false)
      expect(wrapper.get(id('drawio-test-result')).text()).toBe('The connection works.')
    })

    it.each([
      ['timeout', 'The server did not answer in time.'],
      ['invalid-response', 'The server answered, but not as a PlantUML or Draw.io server does.'],
      ['plugin-missing', 'The editor answered, but the OEA plugin for the entity search is not loaded.'],
    ] as const)('reports %s', async (reason, text) => {
      const drawioTest = vi.fn(async () => ({ ok: false as const, reason }))
      const wrapper = await page(backend({ settings: { drawioEditorUrl: 'https://drawio.example.org' } }), { drawioTest })
      await wrapper.get(id('drawio-test')).trigger('click')
      await flushPromises()
      expect(wrapper.get(id('drawio-test-result')).text()).toContain(text)
    })

    it('is disabled while the field holds an unsaved change, and without a saved URL', async () => {
      const wrapper = await page(backend({ settings: { drawioEditorUrl: 'https://drawio.example.org' } }))
      expect(wrapper.get(id('drawio-test')).attributes('disabled')).toBeUndefined()
      await wrapper.get(id('drawio-url')).setValue('https://other.example.org')
      expect(wrapper.get(id('drawio-test')).attributes('disabled')).toBeDefined()
      expect(wrapper.get(id('drawio-save-first')).text()).toBe('Save first')
      const none = await page(backend())
      expect(none.get(id('drawio-test')).attributes('disabled')).toBeDefined()
    })
  })

  describe('the entity search switch', () => {
    const switchOf = (wrapper: VueWrapper) => wrapper.get('[data-testid="drawio-entity-search"] button, button[data-testid="drawio-entity-search"]')

    it('is off by default and disabled without a Draw.io URL', async () => {
      const wrapper = await page(backend())
      expect(switchOf(wrapper).attributes('aria-checked')).toBe('false')
      expect(switchOf(wrapper).attributes('disabled')).toBeDefined()
      const configured = await page(backend({ settings: { drawioEditorUrl: 'https://drawio.example.org' } }))
      expect(switchOf(configured).attributes('disabled')).toBeUndefined()
    })

    it('saves the switch with the other settings and tests the plugin with it on', async () => {
      const drawioTest = vi.fn(async () => ({ ok: true as const }))
      const api = backend({ settings: { drawioEditorUrl: 'https://drawio.example.org' } })
      const wrapper = await page(api, { drawioTest })
      await switchOf(wrapper).trigger('click')
      expect(switchOf(wrapper).attributes('aria-checked')).toBe('true')
      // an unsaved change of the switch disables the test like one of the URL
      expect(wrapper.get(id('drawio-test')).attributes('disabled')).toBeDefined()
      await wrapper.get(id('settings-save')).trigger('click')
      await flushPromises()
      const put = api.recorded.find((request) => request.init?.method === 'PUT')!
      expect(JSON.parse(String(put.init!.body))).toMatchObject({ drawioEditorUrl: 'https://drawio.example.org', drawioEntitySearch: true })
      await wrapper.get(id('drawio-test')).trigger('click')
      await flushPromises()
      expect(drawioTest).toHaveBeenCalledWith('https://drawio.example.org', true)
    })

    it('goes off when the URL is cleared', async () => {
      const wrapper = await page(backend({ settings: { drawioEditorUrl: 'https://drawio.example.org', drawioEntitySearch: true } }))
      expect(switchOf(wrapper).attributes('aria-checked')).toBe('true')
      await wrapper.get(id('drawio-url')).setValue('')
      expect(switchOf(wrapper).attributes('aria-checked')).toBe('false')
      expect(switchOf(wrapper).attributes('disabled')).toBeDefined()
    })

    it('shows the error of a rejected switch', async () => {
      const wrapper = await page(backend({ settings: { drawioEditorUrl: 'https://drawio.example.org' }, putProblem: problem(422, 'validation-failed', { invalidFields: ['drawioEntitySearch'] }) }))
      await switchOf(wrapper).trigger('click')
      await wrapper.get(id('settings-save')).trigger('click')
      await flushPromises()
      expect(wrapper.text()).toContain('The entity search needs a Draw.io editor URL.')
    })
  })
})
