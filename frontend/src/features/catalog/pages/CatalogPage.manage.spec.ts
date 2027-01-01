import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { createMemoryHistory, createRouter, RouterView } from 'vue-router'
import { defineComponent, h } from 'vue'
import { setLanguage } from '../../../i18n'
import { APPLICATIONS, CATALOG, catalogApi, catalogUse, ME_ARCHITECT, ME_VIEWER, type CatalogRequest } from '../../../test/catalogs'
import CatalogPage from './CatalogPage.vue'

// spec catalog/catalog-definition "Deleting and sharing on the catalog page" (US-184, design D6 of us-184-delete-catalog)
const PERSONAL = { ...CATALOG, scope: 'personal' }
let wrapper: VueWrapper | undefined

async function open(options: NonNullable<Parameters<typeof catalogApi>[1]> = {}) {
  const recorded: CatalogRequest[] = []
  const fetchFn = catalogApi(APPLICATIONS, { recorded, ...options })
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/catalogs', component: { render: () => h('div') } },
      { path: '/catalogs/:id', component: CatalogPage, props: (route) => ({ id: route.params.id, fetchFn }) },
      { path: '/entities/:id/history', component: { render: () => h('div') } },
    ],
  })
  await router.push(`/catalogs/${CATALOG.id}`)
  wrapper = mount(defineComponent({ render: () => h(RouterView) }), { attachTo: document.body, global: { plugins: [ui, router] } })
  await flushPromises()
  const writes = () => recorded.filter((request) => request.method !== 'GET')
  return { router, writes }
}

const at = (testId: string) => document.body.querySelector(`[data-testid="${testId}"]`) as HTMLElement | null
const texts = (testId: string) => [...document.body.querySelectorAll(`[data-testid="${testId}"]`)].map((element) => element.textContent?.trim())
async function press(testId: string) {
  at(testId)!.click()
  await flushPromises()
}

beforeEach(() => setLanguage('en'))
afterEach(() => {
  wrapper?.unmount()
  wrapper = undefined
  document.body.innerHTML = ''
})

describe('CatalogPage deletes a catalog', () => {
  it('after the confirmation, with the version read, and opens the overview', async () => {
    const { router, writes } = await open()
    await press('delete-catalog')
    expect(at('catalog-delete-dialog')!.textContent).toContain('This cannot be undone')
    await press('catalog-delete-cancel')
    expect(at('catalog-delete-dialog')).toBeNull()
    expect(writes()).toEqual([])
    await press('delete-catalog')
    await press('catalog-delete-ok')
    expect(writes()).toMatchObject([{ method: 'DELETE', path: `/api/v1/catalogs/${CATALOG.id}`, query: {}, ifMatch: `"3"` }])
    expect(router.currentRoute.value.path).toBe('/catalogs')
  })

  it.each([
    [[{ name: 'Planning' }], ['Planning'], 'Delete catalog and 1 dashboard'],
    [[{ name: 'Planning' }, { name: 'Mine', scope: 'personal' as const }], ['Planning', 'Mine (personal, Kurt Keller)'], 'Delete catalog and 2 dashboards'],
  ])('names the dashboards and deletes them with it (%#)', async (dashboards, listed, label) => {
    const shownBy = catalogUse(dashboards)
    const { router, writes } = await open({ shownBy })
    await press('delete-catalog')
    await press('catalog-delete-ok')
    expect(texts('catalog-dashboard')).toEqual(listed)
    expect(texts('catalog-delete-obstacle')).toEqual([])
    expect(at('catalog-delete-ok')!.textContent).toContain(label)
    expect(router.currentRoute.value.path).toBe(`/catalogs/${CATALOG.id}`)
    await press('catalog-delete-ok')
    expect(writes()).toHaveLength(2)
    expect(router.currentRoute.value.path).toBe('/catalogs')
  })

  it.each([
    ['one personal dashboard of others', catalogUse([], { otherPersonalDashboards: 1 }), '1 personal dashboard of somebody else'],
    ['two personal dashboards of others', catalogUse([{ name: 'Planning' }], { otherPersonalDashboards: 2 }), '2 personal dashboards of others'],
    ['a dashboard without the right', catalogUse([{ name: 'Planning', canDelete: false }, { name: 'Mine' }]), 'You may not delete all of these dashboards'],
    ['one dashboard more than listed', catalogUse([{ name: 'Planning' }], { dashboardCount: 2 }), '1 more dashboard shows'],
    ['several dashboards more than listed', catalogUse([{ name: 'Planning' }], { dashboardCount: 4 }), '3 more dashboards show'],
  ])('says what stands in the way and offers no deletion: %s', async (_, shownBy, text) => {
    await open({ shownBy })
    await press('delete-catalog')
    await press('catalog-delete-ok')
    expect(texts('catalog-delete-obstacle')).toHaveLength(1)
    expect(at('catalog-delete-obstacle')!.textContent).toContain(text)
    expect(at('catalog-delete-ok')).toBeNull()
    expect(at('catalog-delete-cancel')).not.toBeNull()
  })

  it.each([
    [403, 'You may not delete this catalog'],
    [429, 'Too many requests'],
    [500, 'could not be deleted'],
  ])('keeps the dialog open after %i', async (rejectCatalog, text) => {
    const { router } = await open({ rejectCatalog })
    await press('delete-catalog')
    await press('catalog-delete-ok')
    expect(at('catalog-delete-failure')!.textContent).toContain(text)
    expect(router.currentRoute.value.path).toBe(`/catalogs/${CATALOG.id}`)
  })

  it('opens the overview when somebody else deleted it meanwhile (404)', async () => {
    const { router } = await open({ rejectCatalog: 404 })
    await press('delete-catalog')
    await press('catalog-delete-ok')
    expect(router.currentRoute.value.path).toBe('/catalogs')
  })

  it('reads the catalog again after a change by someone else (412)', async () => {
    const { router } = await open({ staleOnce: true })
    await press('delete-catalog')
    await press('catalog-delete-ok')
    expect(at('stale-version-notice')).not.toBeNull()
    await press('stale-version-reload')
    expect(at('stale-version-notice')).toBeNull()
    await press('catalog-delete-ok')
    expect(router.currentRoute.value.path).toBe('/catalogs')
  })
})

describe('CatalogPage shares a personal catalog', () => {
  it('after the confirmation, with the scope instance', async () => {
    const { writes } = await open({ catalog: PERSONAL })
    expect(at('catalog-scope')!.textContent).toContain('Personal')
    await press('share-catalog')
    await press('catalog-share-cancel')
    expect(writes()).toEqual([])
    await press('share-catalog')
    expect(at('catalog-share-dialog')!.textContent).toContain('cannot become personal again')
    await press('catalog-share-ok')
    expect(writes()).toMatchObject([{ method: 'PUT', body: { name: CATALOG.name, scope: 'instance' } }])
    expect(at('catalog-share-dialog')).toBeNull()
    expect(at('catalog-scope')!.textContent).toContain('Shared')
    expect(at('share-catalog')).toBeNull()
  })

  it.each([
    [{ rejectCatalog: 403 }, 'You may not share this catalog.'],
    [{ rejectCatalog: 500 }, 'could not be shared'],
    [{ staleOnce: true }, 'changed meanwhile'],
  ])('keeps the dialog open after a rejection (%o)', async (options, text) => {
    await open({ catalog: PERSONAL, ...options })
    await press('share-catalog')
    await press('catalog-share-ok')
    expect(at('catalog-share-failure')!.textContent).toContain(text)
    expect(at('catalog-scope')!.textContent).toContain('Personal')
  })

  it.each([
    ['a reader and a shared catalog', ME_VIEWER, CATALOG, false, false],
    ['a reader and the own personal catalog', ME_VIEWER, PERSONAL, true, false],
    ['a manager and a shared catalog', ME_ARCHITECT, CATALOG, true, false],
    ['a manager and the own personal catalog', ME_ARCHITECT, PERSONAL, true, true],
  ])('offers the actions by the rights: %s', async (_, me, catalog, canDelete, canShare) => {
    await open({ me, catalog })
    expect(at('delete-catalog') !== null).toBe(canDelete)
    expect(at('share-catalog') !== null).toBe(canShare)
  })
})
