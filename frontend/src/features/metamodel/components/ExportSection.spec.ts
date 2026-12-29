import ui from '@nuxt/ui/vue-plugin'
import { enableAutoUnmount, flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import ExportSection from './ExportSection.vue'

// spec metamodel/metamodel-export "Export on the metamodel screen" (SCR-030; design D8 of us-078-metamodel-export)

enableAutoUnmount(afterEach)

const FILE = 'oea-metamodel-acme-corp-2026-12-29.yaml'

interface Recorded {
  path: string
  accept: string | null
}

function fakeApi(outcome: 'ok' | number | 'unreachable' = 'ok') {
  const requests: Recorded[] = []
  const fetchFn: typeof fetch = async (input, init) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://fake')
    requests.push({ path: url.pathname + url.search, accept: new Headers(init?.headers).get('Accept') })
    if (outcome === 'unreachable') throw new TypeError('network')
    if (outcome === 'ok') {
      return new Response('format: "oea-metamodel-export"\n', {
        status: 200,
        headers: { 'Content-Type': 'application/yaml', 'Content-Disposition': `attachment; filename="${FILE}"` },
      })
    }
    return new Response(JSON.stringify({ type: 'urn:oea:problem:x', title: 't', status: outcome }), {
      status: outcome,
      headers: { 'Content-Type': 'application/problem+json' },
    })
  }
  return { requests, fetchFn }
}

const saved: string[] = []

async function open(outcome: 'ok' | number | 'unreachable' = 'ok') {
  const api = fakeApi(outcome)
  const wrapper = mount(ExportSection, { props: { fetchFn: api.fetchFn }, global: { plugins: [ui] }, attachTo: document.body })
  await flushPromises()
  return { wrapper, api }
}

async function press(wrapper: VueWrapper) {
  await wrapper.get('[data-testid="export-button"]').trigger('click')
  await flushPromises()
  await flushPromises()
}

/** the radio of a group with the value */
function radio(wrapper: VueWrapper, group: string, value: string) {
  return wrapper.get(`[data-testid="${group}"] button[value="${value}"]`)
}

describe('ExportSection', () => {
  beforeEach(() => {
    saved.length = 0
    URL.createObjectURL = () => 'blob:x'
    URL.revokeObjectURL = () => undefined
    HTMLAnchorElement.prototype.click = function (this: HTMLAnchorElement) {
      saved.push(this.download)
    }
  })

  it('preselects everything and YAML and offers the button', async () => {
    const { wrapper } = await open()
    expect(radio(wrapper, 'export-content', 'all').attributes('aria-checked')).toBe('true')
    expect(radio(wrapper, 'export-content', 'organization').attributes('aria-checked')).toBe('false')
    expect(radio(wrapper, 'export-format', 'yaml').attributes('aria-checked')).toBe('true')
    expect(radio(wrapper, 'export-format', 'json').attributes('aria-checked')).toBe('false')
    expect(wrapper.get('[data-testid="export-button"]').text()).toBe('Export metamodel')
    expect(wrapper.get('[data-testid="export-content"]').text()).toContain('Own content only')
  })

  it('downloads the whole metamodel as YAML with the preselection and names the file', async () => {
    const { wrapper, api } = await open()
    await press(wrapper)
    expect(api.requests).toEqual([{ path: '/api/v1/metamodel/export?format=yaml&content=all', accept: 'application/yaml, application/json, application/problem+json' }])
    expect(saved).toEqual([FILE])
    expect(wrapper.get('[data-testid="export-message"]').text()).toBe(`Exported as ${FILE}.`)
  })

  it.each([
    ['all', 'yaml'],
    ['all', 'json'],
    ['organization', 'yaml'],
    ['organization', 'json'],
  ])('sends the choice content=%s and format=%s', async (content, format) => {
    const { wrapper, api } = await open()
    await radio(wrapper, 'export-content', content).trigger('click')
    await radio(wrapper, 'export-format', format).trigger('click')
    await press(wrapper)
    expect(api.requests.map((request) => request.path)).toEqual([`/api/v1/metamodel/export?format=${format}&content=${content}`])
    expect(saved).toHaveLength(1)
  })

  it('shows a message for a throttled export and downloads nothing', async () => {
    const { wrapper } = await open(429)
    await press(wrapper)
    expect(wrapper.get('[data-testid="export-message"]').text()).toBe('Too many exports. Please try again later.')
    expect(saved).toEqual([])
  })

  it.each([400, 403, 500])('shows the failure for the answer %i and downloads nothing', async (status) => {
    const { wrapper } = await open(status)
    await press(wrapper)
    expect(wrapper.get('[data-testid="export-message"]').text()).toBe('The metamodel could not be exported.')
    expect(saved).toEqual([])
  })

  it('shows that the backend is unreachable and downloads nothing', async () => {
    const { wrapper } = await open('unreachable')
    await press(wrapper)
    expect(wrapper.get('[data-testid="export-message"]').text()).toBe('The backend is not reachable.')
    expect(saved).toEqual([])
  })

  it('removes the message of a failed export when the next one starts', async () => {
    const failing = fakeApi(429).fetchFn
    let finish: (response: Response) => void = () => undefined
    let calls = 0
    const fetchFn: typeof fetch = (input, init) =>
      ++calls === 1 ? failing(input, init) : new Promise<Response>((resolve) => (finish = resolve))
    const wrapper = mount(ExportSection, { props: { fetchFn }, global: { plugins: [ui] }, attachTo: document.body })
    await press(wrapper)
    expect(wrapper.get('[data-testid="export-message"]').text()).toContain('Too many exports')
    await press(wrapper)
    expect(wrapper.find('[data-testid="export-message"]').exists()).toBe(false)
    finish(new Response('x', { status: 200, headers: { 'Content-Disposition': `attachment; filename="${FILE}"` } }))
    await flushPromises()
    await flushPromises()
    expect(wrapper.get('[data-testid="export-message"]').text()).toBe(`Exported as ${FILE}.`)
  })
})
