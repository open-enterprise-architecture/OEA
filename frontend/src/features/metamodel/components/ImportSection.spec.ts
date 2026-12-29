import ui from '@nuxt/ui/vue-plugin'
import { enableAutoUnmount, flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import type { MetamodelFileEntry, MetamodelFilePreview } from '../api/metamodel'
import ImportSection from './ImportSection.vue'

// spec metamodel/metamodel-file-import "Import on the metamodel screen" (SCR-030; design D10 of us-033-metamodel-file-import)

enableAutoUnmount(afterEach)

function entry(key: string, name: string, status: MetamodelFileEntry['status'], extra: Partial<MetamodelFileEntry> = {}): MetamodelFileEntry {
  return {
    key,
    kind: key.startsWith('property') ? 'propertyDefinition' : key.startsWith('package') ? 'package' : 'metatype',
    id: null,
    name,
    status,
    reason: null,
    message: null,
    changedFields: [],
    requires: [],
    selected: status === 'new' || (key.startsWith('package') && status === 'changed'),
    version: null,
    installedVersion: null,
    losses: null,
    ...extra,
  }
}

function previewOf(entries: MetamodelFileEntry[], fingerprint = 'f1'): MetamodelFilePreview {
  const count = (status: string) => entries.filter((each) => each.status === status).length
  return {
    kind: 'export',
    sourceInstance: 'acme',
    exportedAt: '2026-12-29T10:00:00Z',
    oeaVersion: '1.0',
    content: 'organization',
    fingerprint,
    counts: { new: count('new'), changed: count('changed'), unchanged: count('unchanged'), blocked: count('blocked') },
    entries,
  }
}

const THREE = [entry('metatype:a', 'Alpha', 'new'), entry('metatype:b', 'Beta', 'new'), entry('metatype:c', 'Gamma', 'new')]

type Answer = { status: number; body?: unknown; headers?: Record<string, string> }

interface Recorded {
  path: string
  form?: FormData
}

/** The preview answers come one after the other, the last one stays; the import has its answer. */
function fakeApi(previews: (Answer | MetamodelFilePreview)[], imported: Answer | 'unreachable' = { status: 200, body: { batchId: 'b1', counts: [{ kind: 'metatype', created: 3, updated: 0 }], entitiesWithRemovedValues: 0, entitiesMarked: 0, viewpointsDeleted: 0, diagramsDeleted: 0 } }) {
  const requests: Recorded[] = []
  let call = 0
  const fetchFn: typeof fetch = async (input, init) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://fake')
    requests.push({ path: url.pathname + url.search, form: init?.body instanceof FormData ? init.body : undefined })
    const respond = (answer: Answer) =>
      new Response(JSON.stringify(answer.body ?? {}), {
        status: answer.status,
        headers: { 'Content-Type': answer.status >= 400 ? 'application/problem+json' : 'application/json', ...answer.headers },
      })
    if (url.pathname.endsWith('/import/file/preview')) {
      const next = previews[Math.min(call++, previews.length - 1)]
      return respond('status' in next ? next : { status: 200, body: next })
    }
    if (url.pathname.endsWith('/import/file')) {
      if (imported === 'unreachable') throw new TypeError('network')
      return respond(imported)
    }
    return respond({ status: 200, body: [] })
  }
  return { requests, fetchFn }
}

async function open(api: ReturnType<typeof fakeApi>) {
  const wrapper = mount(ImportSection, { props: { fetchFn: api.fetchFn }, global: { plugins: [ui] }, attachTo: document.body })
  await flushPromises()
  return wrapper
}

async function upload(wrapper: VueWrapper, name = 'metamodel.yaml') {
  const input = wrapper.get('[data-testid="import-file"]').element as HTMLInputElement
  Object.defineProperty(input, 'files', { value: [new File(['x'], name)], configurable: true })
  input.dispatchEvent(new Event('change', { bubbles: true }))
  await flushPromises()
  await flushPromises()
}

async function press(wrapper: VueWrapper, testid: string) {
  await wrapper.get(`[data-testid="${testid}"]`).trigger('click')
  await flushPromises()
  await flushPromises()
}

const checkbox = (wrapper: VueWrapper, key: string) => wrapper.get(`[data-testid="import-check-${key}"]`)
const isChecked = (wrapper: VueWrapper, key: string) => checkbox(wrapper, key).attributes('aria-checked') === 'true' || checkbox(wrapper, key).attributes('data-state') === 'checked'

async function flip(wrapper: VueWrapper, key: string) {
  await checkbox(wrapper, key).trigger('click')
  await flushPromises()
}

const entriesSent = (api: ReturnType<typeof fakeApi>) => {
  const form = api.requests.find((request) => request.form && !request.path.includes('preview'))?.form
  const part = form?.get('entries')
  return part instanceof Blob ? part.text().then((text) => JSON.parse(text) as string[]) : Promise.resolve(undefined)
}

describe('ImportSection', () => {
  it('loads the preview at once with the new entries chosen and the import button naming their number', async () => {
    const api = fakeApi([previewOf(THREE)])
    const wrapper = await open(api)
    expect(wrapper.find('[data-testid="import-preview"]').exists()).toBe(false)

    await upload(wrapper)

    expect(api.requests[0].path).toBe('/api/v1/metamodel/import/file/preview')
    expect(wrapper.get('[data-testid="import-counts"]').text()).toContain('3 new')
    expect(wrapper.get('[data-testid="import-run"]').text()).toContain('Import 3 entries')
    expect(isChecked(wrapper, 'metatype:a')).toBe(true)
  })

  it('imports exactly the chosen entries with the fingerprint and shows the numbers', async () => {
    const api = fakeApi([previewOf(THREE, 'abc')])
    const wrapper = await open(api)
    await upload(wrapper)
    await flip(wrapper, 'metatype:c')

    await press(wrapper, 'import-run')

    const request = api.requests.find((each) => each.form?.get('entries'))
    expect(request?.path).toBe('/api/v1/metamodel/import/file')
    expect(request?.form?.get('fingerprint')).toBe('abc')
    expect(await entriesSent(api)).toEqual(['metatype:a', 'metatype:b'])
    expect(wrapper.get('[data-testid="import-result-metatype"]').text()).toContain('3')
    expect(wrapper.get('[data-testid="import-done"]').text()).toContain('b1')
    expect(wrapper.find('[data-testid="import-preview"]').exists()).toBe(false)
  })

  it('disables the import with nothing chosen and enables it with one entry', async () => {
    const wrapper = await open(fakeApi([previewOf([entry('metatype:a', 'Alpha', 'new', { selected: false })])]))
    await upload(wrapper)
    expect(wrapper.get('[data-testid="import-run"]').attributes('disabled')).toBeDefined()
    expect(wrapper.get('[data-testid="import-run"]').text()).toContain('Import 0 entries')

    await flip(wrapper, 'metatype:a')

    expect(wrapper.get('[data-testid="import-run"]').attributes('disabled')).toBeUndefined()
    expect(wrapper.get('[data-testid="import-run"]').text()).toContain('Import 1 entry')
    await flip(wrapper, 'metatype:a')
    expect(wrapper.get('[data-testid="import-run"]').attributes('disabled')).toBeDefined()
  })

  it('chooses what an entry needs and removes what needs a removed entry, and says so', async () => {
    const list = [
      entry('metatype:a', 'Alpha', 'new', { requires: ['property:p'], selected: false }),
      entry('property:p', 'Prop', 'new', { selected: false }),
    ]
    const wrapper = await open(fakeApi([previewOf(list)]))
    await upload(wrapper)

    await flip(wrapper, 'metatype:a')
    expect(isChecked(wrapper, 'property:p')).toBe(true)
    expect(wrapper.get('[data-testid="import-choice-note"]').text()).toContain('Prop was chosen as well')

    await flip(wrapper, 'property:p')
    expect(isChecked(wrapper, 'metatype:a')).toBe(false)
    expect(wrapper.get('[data-testid="import-choice-note"]').text()).toContain('Alpha was removed from the choice as well')
    expect(wrapper.get('[data-testid="import-run"]').attributes('disabled')).toBeDefined()
  })

  it('shows the status as text with an icon and the reason of a blocked entry, which cannot be chosen', async () => {
    const list = [
      entry('metatype:a', 'Alpha', 'new'),
      entry('metatype:b', 'Beta', 'blocked', { reason: 'other-package', message: 'Application Component belongs to oea-starter-togaf-classic' }),
      entry('metatype:c', 'Gamma', 'unchanged'),
      entry('metatype:d', 'Delta', 'changed', { changedFields: ['abbreviation', 'description'] }),
    ]
    const wrapper = await open(fakeApi([previewOf(list)]))
    await upload(wrapper)

    expect(wrapper.get('[data-testid="import-status-metatype:a"]').text()).toBe('New')
    expect(wrapper.get('[data-testid="import-status-metatype:b"]').text()).toBe('Not importable')
    expect(wrapper.get('[data-testid="import-status-metatype:c"]').text()).toBe('Unchanged')
    expect(wrapper.get('[data-testid="import-status-metatype:d"]').text()).toBe('Changed')
    expect(wrapper.get('[data-testid="import-status-metatype:a"]').find('[class*="lucide"]').exists()).toBe(true)
    expect(wrapper.get('[data-testid="import-reason-metatype:b"]').text()).toContain('Belongs to another package')
    expect(wrapper.get('[data-testid="import-reason-metatype:b"]').text()).toContain('Application Component')
    expect(wrapper.get('[data-testid="import-fields-metatype:d"]').text()).toContain('Abbreviation, Description')
    expect(checkbox(wrapper, 'metatype:b').attributes('disabled')).toBeDefined()
    expect(checkbox(wrapper, 'metatype:c').attributes('disabled')).toBeDefined()
    expect(checkbox(wrapper, 'metatype:d').attributes('disabled')).toBeUndefined()
    expect(isChecked(wrapper, 'metatype:d')).toBe(false)
  })

  it('does not let an entry be chosen that needs one that cannot be imported', async () => {
    const list = [entry('metatype:a', 'Alpha', 'new', { requires: ['metatype:x'] }), entry('metatype:x', 'Blocked', 'blocked', { reason: 'built-in' })]
    const wrapper = await open(fakeApi([previewOf(list)]))
    await upload(wrapper)

    expect(checkbox(wrapper, 'metatype:a').attributes('disabled')).toBeDefined()
    expect(wrapper.get('[data-testid="import-needs-metatype:a"]').text()).toContain('needs Blocked')
    expect(isChecked(wrapper, 'metatype:a')).toBe(false)
  })

  it('filters by status and chooses or removes a whole kind', async () => {
    const list = [...THREE, entry('metatype:d', 'Delta', 'changed')]
    const wrapper = await open(fakeApi([previewOf(list)]))
    await upload(wrapper)

    await press(wrapper, 'import-none-metatype')
    expect(wrapper.get('[data-testid="import-run"]').text()).toContain('Import 0 entries')
    await press(wrapper, 'import-all-metatype')
    expect(wrapper.get('[data-testid="import-run"]').text()).toContain('Import 4 entries')
    expect(wrapper.get('[data-testid="import-all-metatype"]').attributes('aria-label')).toContain('Entity types')
  })

  it('names the line of every error of a rejected file and offers no preview', async () => {
    const errors = [
      { line: 12, field: '/metatypes/0/name', code: 'CONTRACT_VIOLATION', message: 'size must be between 1 and 100' },
      { line: null, field: '/format', code: 'UNKNOWN_FILE', message: 'not a metamodel file' },
    ]
    const wrapper = await open(fakeApi([{ status: 422, body: { type: 'urn:oea:problem:invalid-metamodel-file', title: 'Invalid', status: 422, errors, truncated: true } }]))

    await upload(wrapper)

    expect(wrapper.get('[data-testid="import-error-0"]').text()).toContain('12')
    expect(wrapper.get('[data-testid="import-error-0"]').text()).toContain('/metatypes/0/name')
    expect(wrapper.get('[data-testid="import-error-1"]').text()).toContain('/format')
    expect(wrapper.get('[data-testid="import-truncated"]').text()).toContain('100')
    expect(wrapper.find('[data-testid="import-preview"]').exists()).toBe(false)
  })

  it('names the limit when the file is too large', async () => {
    const wrapper = await open(fakeApi([{ status: 413, body: { type: 'urn:oea:problem:package-too-large', title: 'Too large', status: 413 } }]))
    await upload(wrapper)
    expect(wrapper.get('[data-testid="import-message"]').text()).toContain('larger than the limit of the import')
    expect(wrapper.find('[data-testid="import-preview"]').exists()).toBe(false)
  })

  it('names the waiting time of a throttled upload', async () => {
    const wrapper = await open(fakeApi([{ status: 429, body: { type: 'urn:oea:problem:too-many-requests', title: 'Too many', status: 429 }, headers: { 'Retry-After': '30' } }]))
    await upload(wrapper)
    expect(wrapper.get('[data-testid="import-message"]').text()).toMatch(/30/)
  })

  it('refuses a file that is neither YAML nor JSON without a request', async () => {
    const api = fakeApi([previewOf(THREE)])
    const wrapper = await open(api)
    await upload(wrapper, 'metamodel.txt')
    expect(wrapper.get('[data-testid="import-message"]').text()).toContain('Only YAML and JSON')
    expect(api.requests).toHaveLength(0)
  })

  it.each(['metamodel.yaml', 'metamodel.YML', 'metamodel.json'])('accepts the file %s', async (name) => {
    const api = fakeApi([previewOf(THREE)])
    const wrapper = await open(api)
    await upload(wrapper, name)
    expect(api.requests).toHaveLength(1)
  })

  it('tells that the backend is unreachable', async () => {
    const fetchFn: typeof fetch = async () => {
      throw new TypeError('network')
    }
    const wrapper = mount(ImportSection, { props: { fetchFn }, global: { plugins: [ui] }, attachTo: document.body })
    await upload(wrapper)
    expect(wrapper.get('[data-testid="import-message"]').text().length).toBeGreaterThan(0)
  })

  it('asks for a confirmation naming the numbers when a chosen package deletes data, and imports only after it', async () => {
    const losses = { entitiesWithRemovedValues: 12, viewpointsDeleted: 1, diagramsDeleted: 3, organizationMappingsRemoved: 0, layerAssignmentsCleared: 0 }
    const list = [entry('package:oea', 'oea', 'changed', { version: '1.0.0', installedVersion: '1.2.0', losses })]
    const api = fakeApi([previewOf(list)])
    const wrapper = await open(api)
    await upload(wrapper)
    expect(wrapper.get('[data-testid="import-version-package:oea"]').text()).toContain('Version 1.0.0 replaces version 1.2.0')
    expect(wrapper.get('[data-testid="import-losses-package:oea"]').text()).toContain('12 entities')

    await press(wrapper, 'import-run')

    const dialog = document.body.querySelector('[data-testid="import-confirm"]')
    expect(dialog?.textContent).toContain('The values of 12 entities are deleted.')
    expect(dialog?.textContent).toContain('3 diagrams are deleted.')
    expect(dialog?.textContent).not.toContain('assignment')
    expect(api.requests.filter((request) => request.form?.get('entries'))).toHaveLength(0)

    ;(document.body.querySelector('[data-testid="import-confirm-run"]') as HTMLElement).click()
    await flushPromises()
    await flushPromises()
    expect(api.requests.filter((request) => request.form?.get('entries'))).toHaveLength(1)
    expect(wrapper.find('[data-testid="import-done"]').exists()).toBe(true)
  })

  it('cancels the confirmation without an import', async () => {
    const losses = { entitiesWithRemovedValues: 1, viewpointsDeleted: 0, diagramsDeleted: 0, organizationMappingsRemoved: 0, layerAssignmentsCleared: 0 }
    const api = fakeApi([previewOf([entry('package:oea', 'oea', 'changed', { losses })])])
    const wrapper = await open(api)
    await upload(wrapper)
    await press(wrapper, 'import-run')

    ;(document.body.querySelector('[data-testid="import-confirm-cancel"]') as HTMLElement).click()
    await flushPromises()

    expect(api.requests.filter((request) => request.form?.get('entries'))).toHaveLength(0)
    expect(wrapper.find('[data-testid="import-preview"]').exists()).toBe(true)
  })

  it('asks for no confirmation when the numbers of the losses are zero', async () => {
    const zero = { entitiesWithRemovedValues: 0, viewpointsDeleted: 0, diagramsDeleted: 0, organizationMappingsRemoved: 0, layerAssignmentsCleared: 0 }
    const api = fakeApi([previewOf([entry('package:oea', 'oea', 'changed', { losses: zero })])])
    const wrapper = await open(api)
    await upload(wrapper)

    await press(wrapper, 'import-run')

    expect(document.body.querySelector('[data-testid="import-confirm"]')).toBeNull()
    expect(wrapper.find('[data-testid="import-done"]').exists()).toBe(true)
  })

  it('shows a message and the new preview after an outdated preview and keeps the choice that is still possible', async () => {
    const second = previewOf([entry('metatype:a', 'Alpha', 'new'), entry('metatype:b', 'Beta', 'unchanged'), entry('metatype:c', 'Gamma', 'new', { selected: false })], 'f2')
    const api = fakeApi([previewOf(THREE, 'f1'), second], { status: 409, body: { type: 'urn:oea:problem:preview-outdated', title: 'Outdated', status: 409 } })
    const wrapper = await open(api)
    await upload(wrapper)
    expect(wrapper.get('[data-testid="import-run"]').text()).toContain('Import 3 entries')

    await press(wrapper, 'import-run')

    expect(wrapper.get('[data-testid="import-message"]').text()).toContain('changed since the preview')
    expect(wrapper.get('[data-testid="import-status-metatype:b"]').text()).toBe('Unchanged')
    expect(isChecked(wrapper, 'metatype:a')).toBe(true)
    expect(isChecked(wrapper, 'metatype:b')).toBe(false)
    expect(isChecked(wrapper, 'metatype:c')).toBe(true)
    expect(wrapper.get('[data-testid="import-run"]').text()).toContain('Import 2 entries')
  })

  it('lists the errors of a choice the server rejects', async () => {
    const body = { type: 'urn:oea:problem:invalid-metamodel-file', title: 'Invalid', status: 422, errors: [{ line: null, field: 'metatype:a', code: 'INVALID_CHOICE', message: 'needs property:p' }], truncated: false }
    const wrapper = await open(fakeApi([previewOf(THREE)], { status: 422, body }))
    await upload(wrapper)

    await press(wrapper, 'import-run')

    expect(wrapper.get('[data-testid="import-error-0"]').text()).toContain('INVALID_CHOICE')
  })

  it('starts again with another file after the result', async () => {
    const wrapper = await open(fakeApi([previewOf(THREE)]))
    await upload(wrapper)
    await press(wrapper, 'import-run')

    await press(wrapper, 'import-another')

    expect(wrapper.find('[data-testid="import-result"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="import-preview"]').exists()).toBe(false)
  })

  it('shows what a package file is', async () => {
    const preview = { ...previewOf([entry('package:p', 'p', 'new', { version: '1.0.0' })]), kind: 'package' as const, sourceInstance: null, exportedAt: null, oeaVersion: null, content: null }
    const wrapper = await open(fakeApi([preview]))
    await upload(wrapper)
    expect(wrapper.get('[data-testid="import-source"]').text()).toBe('Metamodel package')
    expect(wrapper.get('[data-testid="import-version-package:p"]').text()).toContain('not installed yet')
  })

  it('has no entries to show for an empty file', async () => {
    const wrapper = await open(fakeApi([previewOf([])]))
    await upload(wrapper)
    expect(wrapper.find('[data-testid="import-empty"]').exists()).toBe(true)
    expect(wrapper.get('[data-testid="import-run"]').attributes('disabled')).toBeDefined()
  })
})
