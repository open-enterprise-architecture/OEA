import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { i18n, setLanguage } from '../../../i18n'
import type { Outcome } from '../../../shared/api/client'
import type { CatalogFile } from '../../../shared/api/download'
import CatalogExportButton from './CatalogExportButton.vue'

// spec catalog/catalog-export "Export button" (US-181)
const FILE: CatalogFile = { blob: new Blob(['x']), filename: 'applications-2026-12-30.csv', truncated: false }

function rejected(status: number, problemType = 'unknown', retryAfterSeconds?: number): Outcome<CatalogFile> {
  return { ok: false, rejection: { status, problemType, invalidFields: [], retryAfterSeconds, errors: [] } }
}

describe('CatalogExportButton', () => {
  const saved: string[] = []
  const original = { create: URL.createObjectURL, revoke: URL.revokeObjectURL, click: HTMLAnchorElement.prototype.click }

  beforeEach(() => {
    saved.length = 0
    setLanguage('en')
    URL.createObjectURL = () => 'blob:file'
    URL.revokeObjectURL = () => undefined
    HTMLAnchorElement.prototype.click = function (this: HTMLAnchorElement) {
      saved.push(this.download)
    }
  })

  afterEach(() => {
    URL.createObjectURL = original.create
    URL.revokeObjectURL = original.revoke
    HTMLAnchorElement.prototype.click = original.click
  })

  function mountWith(run: (locale: string) => Promise<Outcome<CatalogFile>>) {
    return mount(CatalogExportButton, { props: { run: run as never }, global: { plugins: [ui, i18n] } })
  }

  async function press(wrapper: ReturnType<typeof mountWith>) {
    await wrapper.get('[data-testid="catalog-export-button"]').trigger('click')
    await flushPromises()
  }

  it('downloads the file under the name of the server and names it in a status message', async () => {
    const wrapper = mountWith(async () => ({ ok: true, value: FILE }))
    await press(wrapper)
    expect(saved).toEqual(['applications-2026-12-30.csv'])
    const message = wrapper.get('[data-testid="catalog-export-message"]')
    expect(message.attributes('role')).toBe('status')
    expect(message.text()).toBe('The file applications-2026-12-30.csv was downloaded.')
  })

  it('asks for the language of the interface', async () => {
    const locales: string[] = []
    const wrapper = mountWith(async (locale) => {
      locales.push(locale)
      return { ok: true, value: FILE }
    })
    await press(wrapper)
    setLanguage('de')
    await press(wrapper)
    expect(locales).toEqual(['en', 'de'])
    expect(wrapper.get('[data-testid="catalog-export-message"]').text()).toBe('Die Datei applications-2026-12-30.csv wurde heruntergeladen.')
  })

  it('is busy while the file is built and takes no second click', async () => {
    let finish: (outcome: Outcome<CatalogFile>) => void = () => undefined
    let calls = 0
    const wrapper = mountWith(() => {
      calls += 1
      return new Promise((resolve) => (finish = resolve))
    })
    await wrapper.get('[data-testid="catalog-export-button"]').trigger('click')
    expect(wrapper.get('[data-testid="catalog-export-button"]').attributes('disabled')).toBeDefined()
    await wrapper.get('[data-testid="catalog-export-button"]').trigger('click')
    expect(calls).toBe(1)
    finish({ ok: true, value: FILE })
    await flushPromises()
    expect(wrapper.get('[data-testid="catalog-export-button"]').attributes('disabled')).toBeUndefined()
  })

  it('says that the file does not hold all rows only when the server cut it', async () => {
    const wrapper = mountWith(async () => ({ ok: true, value: { ...FILE, truncated: true } }))
    await press(wrapper)
    expect(saved).toHaveLength(1)
    expect(wrapper.get('[data-testid="catalog-export-message"]').text()).toBe(
      'The file applications-2026-12-30.csv was downloaded, but does not hold all rows: a file is cut at 50,000 rows or 50 MB.',
    )
  })

  it.each([
    [429, 'too-many-requests', 5, 'Too many exports. Try again in 5 seconds.'],
    [429, 'too-many-requests', undefined, 'Too many exports. Try again in 60 seconds.'],
    [503, 'query-timeout', undefined, 'The export took too long. Narrow the filters or the joins and try again.'],
    [500, 'unknown', undefined, 'The export failed.'],
    [404, 'not-found', undefined, 'The export failed.'],
  ])('downloads nothing for status %s (%s) and says why', async (status, type, retry, text) => {
    const wrapper = mountWith(async () => rejected(status, type, retry))
    await press(wrapper)
    expect(saved).toEqual([])
    const message = wrapper.get('[data-testid="catalog-export-message"]')
    expect(message.text()).toBe(text)
    expect(message.classes()).toContain('text-error')
  })

  it('says that the export failed when the request throws', async () => {
    const wrapper = mountWith(async () => {
      throw new TypeError('offline')
    })
    await press(wrapper)
    expect(saved).toEqual([])
    expect(wrapper.get('[data-testid="catalog-export-message"]').text()).toBe('The export failed.')
    expect(wrapper.get('[data-testid="catalog-export-button"]').attributes('disabled')).toBeUndefined()
  })
})
