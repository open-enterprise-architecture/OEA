import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import { BLOCKED, IMPORTED, ME_ADMIN, ME_READER, OWN, REJECTION, SHIPPED, UPDATABLE, packageApi, previewOf, type PackageApiOptions } from '../../../test/continuumPackages'
import type { RecordedRequest } from '../../../test/fetch'
import { testRouter } from '../../../test/router'
import { session } from '../../../shared/state/session'
import ContinuumImportPage from './ContinuumImportPage.vue'

// spec continuum/content-packages, screen "Import package" (SCR-035, design D7 of us-112-continuum-content-import)

const mounted: VueWrapper[] = []

async function open(options: PackageApiOptions = {}, me: unknown = ME_ADMIN) {
  const recorded: RecordedRequest[] = options.recorded ?? []
  session.me = me as never
  const router = testRouter()
  await router.push('/continuum/import')
  const wrapper = mount(ContinuumImportPage, { props: { fetchFn: packageApi({ ...options, recorded }) }, global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  return { recorded }
}

const byId = (testid: string) => document.querySelector<HTMLElement>(`[data-testid="${testid}"]`)
const text = (testid: string) => byId(testid)?.textContent?.replace(/\s+/g, ' ').trim()

async function click(testid: string) {
  byId(testid)?.click()
  await flushPromises()
  await flushPromises()
}

async function choose(testid: string, value: string) {
  const select = byId(testid) as HTMLSelectElement
  select.value = value
  select.dispatchEvent(new Event('change', { bubbles: true }))
  await flushPromises()
}

async function upload(name: string) {
  const input = byId('import-file') as HTMLInputElement
  const file = new File(['{}'], name)
  Object.defineProperty(input, 'files', { value: [file], configurable: true })
  input.dispatchEvent(new Event('change', { bubbles: true }))
  await flushPromises()
  await flushPromises()
}

const importBody = (recorded: RecordedRequest[]) => {
  const request = recorded.find((entry) => entry.path.endsWith('/import'))
  return typeof request?.init?.body === 'string' ? (JSON.parse(request.init.body) as { update: string[] }) : undefined
}

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
  session.me = undefined as never
})

describe('Import package page', () => {
  it('shows the shipped package with its counts and the state', async () => {
    await open()
    expect(text('import-counts-oea-trm')).toContain('40 building blocks')
    expect(text('import-counts-oea-trm')).toContain('43 categories')
    expect(text('import-state-oea-trm')).toContain('Not imported yet')
  })

  it('names the imported version of an imported package', async () => {
    await open({ packages: [IMPORTED] })
    expect(text('import-state-oea-trm')).toBe('Already imported – version 0.9.0')
  })

  it.each([
    ['package.json', true],
    ['package.yaml', true],
    ['package.yml', true],
    ['package.txt', false],
    ['package.json.txt', false],
  ])('the file %s is sent: %s', async (name, sent) => {
    const { recorded } = await open()
    await upload(name)
    expect(recorded.some((entry) => entry.path === '/api/v1/continuum/packages/preview')).toBe(sent)
    expect(byId('import-message') !== null).toBe(!sent)
  })

  it('shows the preview without conflicts and imports with an empty update list', async () => {
    const { recorded } = await open()
    await click('import-preview-oea-trm')
    expect(text('import-count-abb')).toBe('40')
    expect(byId('import-no-conflicts')).not.toBeNull()
    await click('import-run')
    expect(importBody(recorded)).toEqual({ update: [] })
    expect(byId('import-done')).not.toBeNull()
    expect(text('import-kind-abb')).toContain('38')
    expect(text('import-skipped')).toContain('Conflict, skipped')
  })

  it('skips every conflict by default and disables the update of a conflict that is not updatable', async () => {
    const { recorded } = await open({ preview: previewOf([UPDATABLE, OWN, BLOCKED]) })
    await click('import-preview-oea-trm')
    expect((byId(`import-action-${UPDATABLE.id}`) as HTMLSelectElement).value).toBe('skip')
    expect(byId(`import-action-${OWN.id}`)?.querySelector<HTMLOptionElement>('option[value="update"]')?.disabled).toBe(true)
    expect(text(`import-reason-${OWN.id}`)).toBe('Another type')
    expect(text(`import-reason-${BLOCKED.id}`)).toContain('Blocked')
    await click('import-run')
    expect(importBody(recorded)).toEqual({ update: [] })
  })

  it('sends exactly the chosen IDs and offers Update all updatable and Skip all', async () => {
    const { recorded } = await open({ preview: previewOf([UPDATABLE, OWN]) })
    await click('import-preview-oea-trm')
    await click('import-update-all')
    expect((byId(`import-action-${UPDATABLE.id}`) as HTMLSelectElement).value).toBe('update')
    expect((byId(`import-action-${OWN.id}`) as HTMLSelectElement).value).toBe('skip')
    await click('import-skip-all')
    expect((byId(`import-action-${UPDATABLE.id}`) as HTMLSelectElement).value).toBe('skip')
    await choose(`import-action-${UPDATABLE.id}`, 'update')
    await click('import-run')
    expect(importBody(recorded)).toEqual({ update: [UPDATABLE.id] })
  })

  it('names the elements no longer in the package', async () => {
    await open({ preview: previewOf([], { noLongerInPackageCount: 2, noLongerInPackage: ['Old A', 'Old B'] }) })
    await click('import-preview-oea-trm')
    expect(text('import-no-longer')).toContain('2 imported elements are no longer')
    expect(text('import-no-longer')).toContain('Old A, Old B')
  })

  it('shows the error table of a rejected upload with line, field and message and lets choose another file', async () => {
    await open({ rejection: { status: 422, body: REJECTION } })
    await upload('package.json')
    expect(text('import-error-0')).toContain('12')
    expect(text('import-error-0')).toContain('/elements/3/name')
    expect(text('import-error-1')).toContain('UNKNOWN_ID')
    expect(byId('import-truncated')).toBeNull()
    await click('import-choose-other')
    expect(byId('import-file')).not.toBeNull()
  })

  it('says that more errors exist when the list is truncated', async () => {
    await open({ rejection: { status: 422, body: { ...REJECTION, truncated: true } } })
    await upload('package.json')
    expect(text('import-truncated')).toContain('100')
  })

  it('shows a 422 of the import as the error table', async () => {
    await open({ importRejection: { status: 422, body: REJECTION } })
    await click('import-preview-oea-trm')
    await click('import-run')
    expect(text('import-error-1')).toContain('/connections/1/targetId')
    expect(byId('import-done')).toBeNull()
  })

  it('shows the message of a 409 at the import and stays on the preview', async () => {
    await open({ importRejection: { status: 409, body: { type: 'urn:oea:problem:conflict' } } })
    await click('import-preview-oea-trm')
    await click('import-run')
    expect(text('import-message')).toContain('Nothing was stored')
    expect(byId('import-run')).not.toBeNull()
  })

  it.each([
    [409, 'conflict', 'Nothing was stored'],
    [413, 'package-too-large', 'larger than the limit'],
  ])('shows the message of %i', async (status, type, fragment) => {
    await open({ rejection: { status, body: { type: `urn:oea:problem:${type}` } } })
    await upload('package.json')
    expect(text('import-message')).toContain(fragment)
  })

  it('offers no action without metamodel:write and shows the permission message', async () => {
    const { recorded } = await open({}, ME_READER)
    expect(byId('import-no-permission')).not.toBeNull()
    expect(byId('import-file')).toBeNull()
    expect(recorded).toHaveLength(0)
  })

  it('keeps the data of the shipped package unchanged', () => {
    expect(SHIPPED.importedVersion).toBeNull()
  })
})
