import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import { session } from '../../../shared/state/session'
import { backend, problem, type Backend } from '../../../test/systemSettings'
import { testRouter } from '../../../test/router'
import SystemSettingsPage from '../pages/SystemSettingsPage.vue'

// spec platform/spell-checking "Section Spell checking" and "Spell checking settings" (design D1 of us-082-spell-checking):
// the section of SCR-038 with the URL, the allowed hosts, the test, the save with the version and the stale dialog
const mounted: VueWrapper[] = []
async function page(api: Backend) {
  session.me = undefined
  const router = testRouter()
  await router.push('/')
  const wrapper = mount(SystemSettingsPage, { props: { fetchFn: api.fetch }, global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  return wrapper
}

const id = (value: string) => `[data-testid="${value}"]`
const spellRequests = (api: Backend) => api.recorded.filter((request) => request.path.startsWith('/api/v1/admin/spell-checking'))

afterEach(() => {
  session.me = undefined
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
})

describe('SpellCheckingSection', () => {
  it('shows the URL, the allowed hosts, the test and the notice that chapter text is sent to the server', async () => {
    const wrapper = await page(backend({ spell: { languageToolUrl: 'http://languagetool:8010', allowedHosts: ['languagetool'] } }))
    const section = wrapper.get(id('spell-checking-section'))
    expect(section.get('h2').text()).toBe('Spell checking')
    expect((section.get(id('spell-url')).element as HTMLInputElement).value).toBe('http://languagetool:8010')
    expect(section.findAll(id('spell-host-item')).map((item) => item.text())).toEqual(['languagetool'])
    expect(section.find(id('spell-test')).exists()).toBe(true)
    expect(section.get(id('spell-notice')).text()).toContain('descriptions and free-text properties you enter is sent to this server')
    expect(section.get(id('spell-manual')).attributes('href')).toContain('/administration/spell-checking')
  })

  it('shows nothing and reads nothing for a person without settings:manage', async () => {
    const api = backend({ permissions: ['entity:read'] })
    const wrapper = await page(api)
    expect(wrapper.find(id('spell-checking-section')).exists()).toBe(false)
    expect(spellRequests(api)).toHaveLength(0)
  })

  it('saves both values with the version of the ETag and leaves the PlantUML settings alone', async () => {
    const api = backend()
    const wrapper = await page(api)
    expect(wrapper.get(id('spell-save')).attributes('disabled')).toBeDefined()
    await wrapper.get(id('spell-url')).setValue('http://languagetool:8010')
    await wrapper.get(id('spell-host-input')).setValue('languagetool')
    await wrapper.get(id('spell-host-add')).trigger('click')
    await wrapper.get(id('spell-save')).trigger('click')
    await flushPromises()
    const put = spellRequests(api).find((request) => request.init?.method === 'PUT')!
    expect(JSON.parse(String(put.init!.body))).toEqual({ languageToolUrl: 'http://languagetool:8010', allowedHosts: ['languagetool'] })
    expect((put.init!.headers as Record<string, string>)['If-Match']).toBe('"1"')
    expect(wrapper.find(id('spell-saved')).exists()).toBe(true)
    expect(api.spellStored().languageToolUrl).toBe('http://languagetool:8010')
    expect(api.recorded.some((request) => request.path === '/api/v1/admin/diagram-rendering' && request.init?.method === 'PUT')).toBe(false)
  })

  it('offers the dialog for a stale version and reloads the current settings', async () => {
    const api = backend({ spellPutProblem: problem(412, 'stale-version', { currentVersion: 2 }) })
    const wrapper = await page(api)
    await wrapper.get(id('spell-url')).setValue('https://languagetool.example.org')
    await wrapper.get(id('spell-save')).trigger('click')
    await flushPromises()
    expect(document.querySelector(id('spell-stale'))).not.toBeNull()
    const reads = () => spellRequests(api).filter((request) => request.init?.method === undefined).length
    const before = reads()
    ;(document.querySelector(id('spell-stale-reload')) as HTMLElement).click()
    await flushPromises()
    expect(reads()).toBe(before + 1)
    expect(document.querySelector(id('spell-stale'))).toBeNull()
  })

  it.each([
    ['languageToolUrl', 'must be an absolute https URL'],
    ['allowedHosts', 'is a host name or IP address'],
  ])('names the field of a 422 (%s)', async (field, text) => {
    const wrapper = await page(backend({ spellPutProblem: problem(422, 'validation-failed', { invalidFields: [field] }) }))
    await wrapper.get(id('spell-url')).setValue('ftp://x')
    await wrapper.get(id('spell-save')).trigger('click')
    await flushPromises()
    expect(wrapper.get(id('spell-checking-section')).text()).toContain(text)
  })

  it.each([
    ['address-not-allowed', 'The address of the server is not allowed'],
    ['unreachable', 'The server is not reachable'],
    ['timeout', 'The server did not answer in time'],
    ['invalid-response', 'not as a LanguageTool server'],
    ['not-https', 'could not be reached securely'],
  ])('shows the reason %s of a failed test as text and stores nothing', async (reason, text) => {
    const api = backend({ spellTest: { ok: false, reason } })
    const wrapper = await page(api)
    await wrapper.get(id('spell-url')).setValue('https://lt.example.org')
    await wrapper.get(id('spell-test')).trigger('click')
    await flushPromises()
    expect(wrapper.get(id('spell-test-result')).text()).toContain(text)
    expect(spellRequests(api).some((request) => request.init?.method === 'PUT')).toBe(false)
    expect(JSON.parse(String(spellRequests(api).find((request) => request.path.endsWith('/test'))!.init!.body))).toEqual({ languageToolUrl: 'https://lt.example.org', allowedHosts: [] })
  })

  it('shows success of the test and needs a URL to test', async () => {
    const wrapper = await page(backend())
    expect(wrapper.get(id('spell-test')).attributes('disabled')).toBeDefined()
    await wrapper.get(id('spell-url')).setValue('https://lt.example.org')
    await wrapper.get(id('spell-test')).trigger('click')
    await flushPromises()
    expect(wrapper.get(id('spell-test-result')).text()).toBe('The connection works.')
  })

  it('allows the 20th host and no 21st, and no empty or duplicate host', async () => {
    const hosts = Array.from({ length: 19 }, (_, index) => `host${index + 1}`)
    const wrapper = await page(backend({ spell: { languageToolUrl: null, allowedHosts: hosts } }))
    const add = async (host: string) => {
      await wrapper.get(id('spell-host-input')).setValue(host)
      await wrapper.get(id('spell-host-add')).trigger('click')
    }
    // 19 hosts: the 20th is added
    expect(wrapper.find(id('spell-hosts-full')).exists()).toBe(false)
    await add('host20')
    expect(wrapper.findAll(id('spell-host-item'))).toHaveLength(20)
    expect(wrapper.find(id('spell-hosts-full')).exists()).toBe(true)
    // the 21st is refused: the input and the button are disabled
    expect(wrapper.get(id('spell-host-input')).attributes('disabled')).toBeDefined()
    expect(wrapper.get(id('spell-host-add')).attributes('disabled')).toBeDefined()
    await wrapper.get(id('spell-host-add')).trigger('click')
    expect(wrapper.findAll(id('spell-host-item'))).toHaveLength(20)
    // removing one makes room again; a duplicate ignoring case is not added
    await wrapper.findAll(id('spell-host-remove'))[0]!.trigger('click')
    await add('HOST2')
    expect(wrapper.findAll(id('spell-host-item'))).toHaveLength(19)
    await add('')
    expect(wrapper.findAll(id('spell-host-item'))).toHaveLength(19)
  })

  it.each([
    [253, true],
    [254, false],
  ])('adds a host of %i characters: %s (the input holds at most 253)', async (length, accepted) => {
    const wrapper = await page(backend())
    const host = 'a'.repeat(length)
    await wrapper.get(id('spell-host-input')).setValue(host)
    const input = wrapper.get(id('spell-host-input')).element as HTMLInputElement
    expect(input.getAttribute('maxlength')).toBe('253')
    // the maxlength attribute does not cut a value set from a script: the button is what refuses the 254th
    expect(wrapper.get(id('spell-host-add')).attributes('disabled') === undefined).toBe(accepted)
  })
})
