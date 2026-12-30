import ui from '@nuxt/ui/vue-plugin'
import { enableAutoUnmount, flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { session } from '../../../shared/state/session'
import { ME_ARCHITECT, ME_READER } from '../../../test/metamodel'
import { mountWithMetamodel } from '../../../test/metamodelMount'
import type { ViewpointFilePreview } from '../api/metamodel'
import ViewpointImportDialog from './ViewpointImportDialog.vue'
import ViewpointsSection from './ViewpointsSection.vue'

// spec metamodel/viewpoint-exchange "Exchange on SCR-031" (US-079, REQ-059; design D6 of us-079-viewpoint-exchange)

enableAutoUnmount(afterEach)

const EXISTING_ID = 'b0000000-0000-4000-8000-000000000001'
const FILE_NAME = 'oea-viewpoint-application-landscape-2026-12-30.yaml'

type Answer = { status: number; body?: unknown; headers?: Record<string, string> }

function type(id: string, name: string, extra: Partial<ViewpointFilePreview['types'][number]> = {}): ViewpointFilePreview['types'][number] {
  return {
    id,
    name,
    isConnection: false,
    scope: 'organization',
    packageId: null,
    packageVersion: null,
    match: { id, name, missing: false, byName: false },
    ...extra,
  }
}

function previewOf(extra: Partial<ViewpointFilePreview> = {}): ViewpointFilePreview {
  return {
    sourceInstance: 'acme-corp',
    exportedAt: '2026-12-30T10:00:00Z',
    oeaVersion: '1.0',
    viewpoint: {
      id: 'c0000000-0000-4000-8000-000000000001',
      name: 'Cloud View',
      description: 'The cloud applications.',
      notation: 'archimate3',
      scope: 'organization',
      packageId: null,
      metatypeCount: 2,
      connectionTypeCount: 1,
      mappingCount: 1,
      sizeCount: 0,
    },
    importable: true,
    message: null,
    types: [type('t1', 'Application Component'), type('t2', 'Application Service'), type('t3', 'Data Flow', { isConnection: true })],
    existing: null,
    suggestedName: null,
    ...extra,
  }
}

function existing(extra: Partial<NonNullable<ViewpointFilePreview['existing']>> = {}): NonNullable<ViewpointFilePreview['existing']> {
  return {
    id: EXISTING_ID,
    name: 'Cloud View',
    version: 3,
    packageId: null,
    diagramCount: 5,
    changedFields: ['description', 'metatypeIds'],
    overwritable: true,
    reason: null,
    message: null,
    ...extra,
  }
}

const STORED = { id: 'd0000000-0000-4000-8000-000000000009', name: 'Cloud View (2)', version: 1 }

interface Recorded {
  method: string
  path: string
  form?: FormData
}

/** The preview answers come one after the other, the last one stays; the import has its answer. */
function fakeApi(previews: (Answer | ViewpointFilePreview)[], imported: Answer | 'unreachable' = { status: 201, body: STORED }) {
  const requests: Recorded[] = []
  let call = 0
  const fetchFn: typeof fetch = async (input, init) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://fake')
    requests.push({ method: init?.method ?? 'GET', path: url.pathname + url.search, form: init?.body instanceof FormData ? init.body : undefined })
    const respond = (answer: Answer) =>
      new Response(JSON.stringify(answer.body ?? {}), {
        status: answer.status,
        headers: { 'Content-Type': answer.status >= 400 ? 'application/problem+json' : 'application/json', ...answer.headers },
      })
    if (url.pathname.endsWith('/import/preview')) {
      const next = previews[Math.min(call++, previews.length - 1)]
      return respond('status' in next ? next : { status: 200, body: next })
    }
    if (url.pathname.endsWith('/import')) {
      if (imported === 'unreachable') throw new TypeError('network')
      return respond(imported)
    }
    return respond({ status: 200, body: [] })
  }
  return { requests, fetchFn }
}

async function open(api: ReturnType<typeof fakeApi>) {
  const wrapper = mount(ViewpointImportDialog, { props: { fetchFn: api.fetchFn }, global: { plugins: [ui] }, attachTo: document.body })
  await flushPromises()
  return wrapper
}

async function upload(wrapper: VueWrapper, name = 'viewpoint.yaml') {
  const input = wrapper.get('[data-testid="viewpoint-import-file"]').element as HTMLInputElement
  Object.defineProperty(input, 'files', { value: [new File(['x'], name)], configurable: true })
  input.dispatchEvent(new Event('change', { bubbles: true }))
  await flushPromises()
  await flushPromises()
}

function radio(wrapper: VueWrapper, value: string) {
  return wrapper.get(`[data-testid="viewpoint-import-choice"] button[value="${value}"]`)
}

async function pick(wrapper: VueWrapper, value: string) {
  await radio(wrapper, value).trigger('click')
  await flushPromises()
}

async function typeName(wrapper: VueWrapper, value: string) {
  const input = wrapper.get('[data-testid="viewpoint-import-new-name"]').element as HTMLInputElement
  input.value = value
  input.dispatchEvent(new Event('input'))
  await flushPromises()
}

function run(wrapper: VueWrapper) {
  return wrapper.get('[data-testid="viewpoint-import-run"]')
}

function parts(request: Recorded): Record<string, string> {
  const out: Record<string, string> = {}
  request.form?.forEach((value, key) => {
    if (key !== 'file') out[key] = String(value)
  })
  return out
}

describe('ViewpointImportDialog', () => {
  it('previews a file without a conflict and imports it as a new viewpoint without a name part', async () => {
    const api = fakeApi([previewOf()])
    const wrapper = await open(api)
    await upload(wrapper)
    expect(wrapper.get('[data-testid="viewpoint-import-name"]').text()).toContain('Cloud View')
    expect(wrapper.get('[data-testid="viewpoint-import-counts"]').text()).toContain('2 entity types, 1 connection types')
    expect(wrapper.get('[data-testid="viewpoint-import-source"]').text()).toContain('acme-corp')
    expect(wrapper.findAll('[data-testid="viewpoint-import-types"] li')).toHaveLength(3)
    expect(wrapper.find('[data-testid="viewpoint-import-choice"]').exists()).toBe(false)
    expect(run(wrapper).attributes('disabled')).toBeUndefined()
    await run(wrapper).trigger('click')
    await flushPromises()
    const post = api.requests.find((request) => request.path === '/api/v1/admin/viewpoints/import')!
    expect(parts(post)).toEqual({ mode: 'create' })
    expect(wrapper.emitted('imported')).toEqual([[{ viewpoint: STORED, created: true }]])
  })

  it('reports an overwrite (200) as not created', async () => {
    const api = fakeApi([previewOf({ existing: existing() })], { status: 200, body: STORED })
    const wrapper = await open(api)
    await upload(wrapper)
    await pick(wrapper, 'overwrite')
    await run(wrapper).trigger('click')
    await flushPromises()
    expect(wrapper.emitted('imported')).toEqual([[{ viewpoint: STORED, created: false }]])
  })

  it('shows a type found by its name and sends nothing before the choice', async () => {
    const api = fakeApi([previewOf({ types: [type('t1', 'Application Component', { match: { id: 'x1', name: 'App Component', missing: false, byName: true } })] })])
    const wrapper = await open(api)
    await upload(wrapper)
    expect(wrapper.get('[data-testid="viewpoint-import-by-name"]').text()).toContain('App Component')
    expect(api.requests.map((request) => request.path)).toEqual(['/api/v1/admin/viewpoints/import/preview'])
  })

  it('lists the missing types with their packages and disables the import', async () => {
    const wrapper = await open(
      fakeApi([
        previewOf({
          importable: false,
          types: [
            type('t1', 'Application Component'),
            type('t2', 'Pool', { scope: 'imported', packageId: 'oea-starter-bpmn', packageVersion: '1.2.0', match: { id: null, name: null, missing: true, byName: false } }),
          ],
        }),
      ]),
    )
    await upload(wrapper)
    expect(wrapper.findAll('[data-testid="viewpoint-import-missing"]')).toHaveLength(1)
    expect(wrapper.get('[data-testid="viewpoint-import-missing-note"]').text()).toContain('Pool (oea-starter-bpmn 1.2.0)')
    expect(run(wrapper).attributes('disabled')).toBeDefined()
  })

  it('names the rule of a viewpoint that is not valid and disables the import', async () => {
    const wrapper = await open(fakeApi([previewOf({ importable: false, message: 'A viewpoint allows at most 500 element types.' })]))
    await upload(wrapper)
    expect(wrapper.get('[data-testid="viewpoint-import-invalid"]').text()).toContain('at most 500')
    expect(run(wrapper).attributes('disabled')).toBeDefined()
  })

  describe('on a conflict', () => {
    const conflict = () => previewOf({ existing: existing(), suggestedName: 'Cloud View (2)' })

    it('preselects no choice and disables the import until one is made', async () => {
      const wrapper = await open(fakeApi([conflict()]))
      await upload(wrapper)
      expect(radio(wrapper, 'overwrite').attributes('aria-checked')).toBe('false')
      expect(radio(wrapper, 'rename').attributes('aria-checked')).toBe('false')
      expect(run(wrapper).attributes('disabled')).toBeDefined()
      expect(wrapper.find('[data-testid="viewpoint-import-new-name"]').exists()).toBe(false)
    })

    it('names the changed fields and the diagrams of overwriting', async () => {
      const wrapper = await open(fakeApi([conflict()]))
      await upload(wrapper)
      const text = wrapper.get('[data-testid="viewpoint-import-choice"]').text()
      expect(text).toContain('description, entity types')
      expect(text).toContain('Its 5 diagrams stay.')
    })

    it('prefills the proposed name for another name and imports under it', async () => {
      const api = fakeApi([conflict()])
      const wrapper = await open(api)
      await upload(wrapper)
      await pick(wrapper, 'rename')
      expect((wrapper.get('[data-testid="viewpoint-import-new-name"]').element as HTMLInputElement).value).toBe('Cloud View (2)')
      await run(wrapper).trigger('click')
      await flushPromises()
      const post = api.requests.find((request) => request.path === '/api/v1/admin/viewpoints/import')!
      expect(parts(post)).toEqual({ mode: 'create', name: 'Cloud View (2)' })
    })

    it('overwrites the existing viewpoint with its ID and version', async () => {
      const api = fakeApi([conflict()], { status: 200, body: STORED })
      const wrapper = await open(api)
      await upload(wrapper)
      await pick(wrapper, 'overwrite')
      await run(wrapper).trigger('click')
      await flushPromises()
      const post = api.requests.find((request) => request.path === '/api/v1/admin/viewpoints/import')!
      expect(parts(post)).toEqual({ mode: 'overwrite', targetId: EXISTING_ID, targetVersion: '3' })
    })

    it('does not offer overwriting an identical viewpoint and says that both are the same', async () => {
      const wrapper = await open(fakeApi([previewOf({ existing: existing({ changedFields: [] }), suggestedName: 'Cloud View (2)' })]))
      await upload(wrapper)
      expect(wrapper.find('[data-testid="viewpoint-import-choice"] button[value="overwrite"]').exists()).toBe(false)
      expect(wrapper.get('[data-testid="viewpoint-import-conflict"]').text()).toContain('is the same')
      await pick(wrapper, 'rename')
      expect(run(wrapper).attributes('disabled')).toBeUndefined()
    })

    it('offers only another name for a viewpoint of a package and gives the reason', async () => {
      const wrapper = await open(
        fakeApi([previewOf({ existing: existing({ overwritable: false, reason: 'read-only', packageId: 'oea-starter-bpmn', message: null }), suggestedName: 'Cloud View (2)' })]),
      )
      await upload(wrapper)
      expect(wrapper.find('[data-testid="viewpoint-import-choice"] button[value="overwrite"]').exists()).toBe(false)
      expect(wrapper.get('[data-testid="viewpoint-import-conflict"]').text()).toContain('read-only')
    })

    it.each([
      ['name-taken', 'Another viewpoint has the name', "The viewpoint 'X' has the name of the file."],
      ['invalid', 'mapping of Node does not fit', 'The mapping of Node does not fit the notation.'],
    ] as const)('gives the reason %s in the language of the screen', async (reason, expected, message) => {
      const wrapper = await open(fakeApi([previewOf({ existing: existing({ overwritable: false, reason, message }), suggestedName: 'Cloud View (2)' })]))
      await upload(wrapper)
      const text = wrapper.get('[data-testid="viewpoint-import-conflict"]').text()
      expect(text).toContain(expected)
      if (reason === 'name-taken') expect(text).not.toContain(message)
    })

    it.each([
      ['', true, false],
      ['   ', true, false],
      ['a', false, true],
      ['a'.repeat(255), false, true],
    ])('the name %j disables the import: %s', async (name, disabled) => {
      const wrapper = await open(fakeApi([conflict()]))
      await upload(wrapper)
      await pick(wrapper, 'rename')
      await typeName(wrapper, name)
      expect(run(wrapper).attributes('disabled') !== undefined).toBe(disabled)
    })

    it('limits the name field to 255 characters, so 256 cannot be entered', async () => {
      const wrapper = await open(fakeApi([conflict()]))
      await upload(wrapper)
      await pick(wrapper, 'rename')
      expect(wrapper.get('[data-testid="viewpoint-import-new-name"]').attributes('maxlength')).toBe('255')
    })

    it('can be operated with the keyboard: the choice, the field and the buttons are focusable controls', async () => {
      const wrapper = await open(fakeApi([conflict()]))
      await upload(wrapper)
      await pick(wrapper, 'rename')
      for (const control of [radio(wrapper, 'rename'), wrapper.get('[data-testid="viewpoint-import-new-name"]'), run(wrapper), wrapper.get('[data-testid="viewpoint-import-cancel"]')]) {
        expect((control.element as HTMLElement).tabIndex).toBeGreaterThanOrEqual(-1)
        expect(['BUTTON', 'INPUT']).toContain(control.element.tagName)
      }
    })
  })

  describe('rejections', () => {
    it('lists the errors of a file with their line and stores nothing', async () => {
      const wrapper = await open(
        fakeApi([
          {
            status: 422,
            body: {
              type: 'urn:oea:problem:invalid-metamodel-file',
              title: 'Invalid',
              status: 422,
              errors: [{ line: 7, field: '/viewpoint/name', code: 'REQUIRED', message: 'The name is required.' }],
              truncated: false,
            },
          },
        ]),
      )
      await upload(wrapper)
      expect(wrapper.get('[data-testid="viewpoint-import-error-0"]').text()).toContain('7')
      expect(wrapper.get('[data-testid="viewpoint-import-error-0"]').text()).toContain('/viewpoint/name')
      expect(wrapper.find('[data-testid="viewpoint-import-preview"]').exists()).toBe(false)
    })

    it('says that the viewpoints changed on 409 and shows a new preview', async () => {
      const api = fakeApi([previewOf({ existing: existing(), suggestedName: 'Cloud View (2)' }), previewOf({ existing: existing({ version: 4 }), suggestedName: 'Cloud View (2)' })], {
        status: 409,
        body: { type: 'urn:oea:problem:preview-outdated', title: 'Outdated', status: 409 },
      })
      const wrapper = await open(api)
      await upload(wrapper)
      await pick(wrapper, 'overwrite')
      await run(wrapper).trigger('click')
      await flushPromises()
      await flushPromises()
      expect(wrapper.get('[data-testid="viewpoint-import-message"]').text()).toContain('changed since the preview')
      expect(api.requests.filter((request) => request.path.endsWith('/import/preview'))).toHaveLength(2)
      expect(radio(wrapper, 'overwrite').attributes('aria-checked')).toBe('false')
      expect(wrapper.emitted('imported')).toBeUndefined()
    })

    it('names the limit on 413', async () => {
      const wrapper = await open(fakeApi([{ status: 413, body: { type: 'urn:oea:problem:package-too-large', title: 'Too large', status: 413 } }]))
      await upload(wrapper)
      expect(wrapper.get('[data-testid="viewpoint-import-message"]').text()).toContain('larger than the limit')
    })

    it('names the waiting time of a throttled request (429)', async () => {
      const wrapper = await open(fakeApi([{ status: 429, body: { type: 'urn:oea:problem:too-many-requests', title: 'Too many', status: 429 }, headers: { 'Retry-After': '30' } }]))
      await upload(wrapper)
      expect(wrapper.get('[data-testid="viewpoint-import-message"]').text()).toMatch(/30/)
    })

    it('says that the backend is unreachable on the preview and on the import', async () => {
      const failing: typeof fetch = async () => {
        throw new TypeError('network')
      }
      const wrapper = mount(ViewpointImportDialog, { props: { fetchFn: failing }, global: { plugins: [ui] }, attachTo: document.body })
      await upload(wrapper)
      expect(wrapper.get('[data-testid="viewpoint-import-message"]').text()).toBe('The backend is not reachable.')
      const api = fakeApi([previewOf()], 'unreachable')
      const second = await open(api)
      await upload(second)
      await run(second).trigger('click')
      await flushPromises()
      expect(second.get('[data-testid="viewpoint-import-message"]').text()).toBe('The backend is not reachable.')
    })

    it('refuses a file that is neither YAML nor JSON without a request', async () => {
      const api = fakeApi([previewOf()])
      const wrapper = await open(api)
      await upload(wrapper, 'viewpoint.txt')
      expect(wrapper.get('[data-testid="viewpoint-import-message"]').text()).toContain('Only YAML and JSON')
      expect(api.requests).toHaveLength(0)
    })

    it.each(['viewpoint.yaml', 'viewpoint.YML', 'viewpoint.json'])('accepts the file %s', async (name) => {
      const api = fakeApi([previewOf()])
      const wrapper = await open(api)
      await upload(wrapper, name)
      expect(api.requests).toHaveLength(1)
    })
  })
})

describe('ViewpointsSection exchange', () => {
  const saved: string[] = []

  beforeEach(() => {
    saved.length = 0
    session.me = undefined
    document.body.innerHTML = ''
    URL.createObjectURL = () => 'blob:x'
    URL.revokeObjectURL = () => undefined
    HTMLAnchorElement.prototype.click = function (this: HTMLAnchorElement) {
      saved.push(this.download)
    }
  })

  /** The fake metamodel API with the export and the import added. */
  async function mountSection(canManage: boolean, outcome: 'ok' | number = 'ok') {
    const holder: { requests: string[] } = { requests: [] }
    const mounted = await mountWithMetamodel(ViewpointsSection, { canManage }, { me: canManage ? ME_ARCHITECT : ME_READER })
    function wrapped(input: RequestInfo | URL, init?: RequestInit) {
      const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://fake')
      holder.requests.push(`${init?.method ?? 'GET'} ${url.pathname}${url.search}`)
      if (url.pathname.endsWith('/export')) {
        if (outcome === 'ok') {
          return Promise.resolve(new Response('format: x\n', { status: 200, headers: { 'Content-Disposition': `attachment; filename="${FILE_NAME}"` } }))
        }
        return Promise.resolve(new Response('{}', { status: outcome, headers: { 'Content-Type': 'application/problem+json' } }))
      }
      if (url.pathname.endsWith('/import/preview')) return Promise.resolve(new Response(JSON.stringify(previewOf()), { status: 200, headers: { 'Content-Type': 'application/json' } }))
      if (url.pathname.endsWith('/import')) return Promise.resolve(new Response(JSON.stringify(STORED), { status: 201, headers: { 'Content-Type': 'application/json' } }))
      return mounted.api.fetch(input, init)
    }
    await mounted.wrapper.setProps({ fetchFn: wrapped })
    return { ...mounted, holder }
  }

  it('shows the export menu at every viewpoint and "Import viewpoint" to a holder of viewpoint:manage', async () => {
    const { wrapper } = await mountSection(true)
    const rows = wrapper.findAll('[data-testid="viewpoint-row"]')
    expect(rows.length).toBeGreaterThan(1)
    for (const row of rows) expect(row.find('[data-testid="viewpoint-export"]').exists()).toBe(true)
    expect(rows.some((row) => row.attributes('data-viewpoint-type') === 'system-defined')).toBe(true)
    expect(wrapper.get('[data-testid="viewpoint-import"]').text()).toBe('Import viewpoint')
  })

  it('shows neither the export menu nor the import to a reader', async () => {
    const { wrapper } = await mountSection(false)
    expect(wrapper.find('[data-testid="viewpoint-export"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="viewpoint-import"]').exists()).toBe(false)
  })

  it('names the viewpoint in the label of its export button', async () => {
    const { wrapper } = await mountSection(true)
    expect(wrapper.get('[data-testid="viewpoint-list"] [data-testid="viewpoint-export"]').attributes('aria-label')).toBe('Export Application Landscape')
  })

  async function chooseFormat(wrapper: VueWrapper, format: string) {
    await wrapper.get('[data-testid="viewpoint-list"] [data-testid="viewpoint-export"]').trigger('keydown', { key: 'Enter' })
    await flushPromises()
    const item = [...document.querySelectorAll<HTMLElement>('[role="menuitem"]')].find((candidate) => candidate.textContent?.trim() === format)
    expect(item, `menu item ${format}`).toBeDefined()
    item!.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true, button: 0 }))
    item!.click()
    await flushPromises()
    await flushPromises()
  }

  it.each([
    ['YAML', 'yaml'],
    ['JSON', 'json'],
  ])('downloads the viewpoint as %s from the menu and names the file', async (label, format) => {
    const { wrapper, holder } = await mountSection(true)
    await chooseFormat(wrapper, label)
    expect(holder.requests).toContain(`GET /api/v1/admin/viewpoints/b0000000-0000-4000-8000-000000000001/export?format=${format}`)
    expect(saved).toEqual([FILE_NAME])
    expect(wrapper.get('[data-testid="viewpoint-notice"]').text()).toContain(FILE_NAME)
  })

  it.each([
    [429, 'Too many requests'],
    [500, 'could not be exported'],
  ])('shows a message and downloads nothing for the answer %i', async (status, text) => {
    const { wrapper } = await mountSection(true, status)
    await chooseFormat(wrapper, 'YAML')
    expect(wrapper.get('[data-testid="viewpoint-notice"]').text()).toContain(text)
    expect(saved).toEqual([])
  })

  it('closes the dialog after an import, loads the list again and names the viewpoint', async () => {
    const { wrapper, holder } = await mountSection(true)
    await wrapper.get('[data-testid="viewpoint-import"]').trigger('click')
    await flushPromises()
    const input = document.querySelector<HTMLInputElement>('[data-testid="viewpoint-import-file"]')!
    Object.defineProperty(input, 'files', { value: [new File(['x'], 'viewpoint.yaml')], configurable: true })
    input.dispatchEvent(new Event('change', { bubbles: true }))
    await flushPromises()
    await flushPromises()
    const before = holder.requests.filter((request) => request === 'GET /api/v1/admin/viewpoints').length
    document.querySelector<HTMLButtonElement>('[data-testid="viewpoint-import-run"]')!.click()
    await flushPromises()
    await flushPromises()
    expect(document.querySelector('[data-testid="viewpoint-import-file"]')).toBeNull()
    expect(holder.requests.filter((request) => request === 'GET /api/v1/admin/viewpoints').length).toBe(before + 1)
    expect(wrapper.get('[data-testid="viewpoint-notice"]').text()).toBe('The viewpoint Cloud View (2) was imported.')
  })

  it('opens the dialog of the import', async () => {
    const { wrapper } = await mountSection(true)
    await wrapper.get('[data-testid="viewpoint-import"]').trigger('click')
    await flushPromises()
    expect(document.querySelector('[data-testid="viewpoint-import-file"]')).not.toBeNull()
  })
})
