import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { defineComponent, h, provide } from 'vue'
import { ENTITY_DETAILS_ENABLED, PORTAL_ENTITY_LINK } from '../../../shared/components/EntityName.vue'
import type { Me } from '../../../shared/api/session'
import type { CatalogQueryResult } from '../api/catalogs'
import { clearSelection, selectionState } from '../../../shared/state/selection'
import { session } from '../../../shared/state/session'
import { ME_PORTAL_ONLY, ME_HISTORY_READER } from '../../../test/history'
import { testRouter } from '../../../test/router'
import CatalogTable from './CatalogTable.vue'

// spec repository/entity-history "Opening the history from the catalog" (design D5 of
// us-098-entity-history): every entity row of a catalog and of the portal catalog has the action
// "History" with an icon and a text, back to the catalog it was opened from.

const RESULT: CatalogQueryResult = {
  columns: [{ key: 'name', label: 'Name', sortable: true, filterType: 'text' }],
  rows: [
    { entityId: 101, openIssues: true, values: { name: 'CRM System' } },
    { entityId: 102, openIssues: false, values: { name: 'Billing' } },
  ],
  page: { page: 0, pageSize: 50, totalElements: 2, totalPages: 1 },
} as unknown as CatalogQueryResult

const mounted: VueWrapper[] = []

/** Keeps the wrapper, so that every test unmounts what it mounted. */
function track<T extends VueWrapper>(wrapper: T): T {
  mounted.push(wrapper)
  return wrapper
}

async function mountTable(me: unknown, path: string, readOnly = false) {
  session.me = me as Me
  const router = testRouter()
  await router.push(path)
  const wrapper = track(mount(CatalogTable, { props: { result: RESULT, readOnly }, global: { plugins: [ui, router] } }))
  await flushPromises()
  return { wrapper, router }
}

describe('CatalogTable', () => {
  beforeEach(() => {
    session.me = undefined
  })

  afterEach(() => {
    mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  })

  it.each([
    ['/catalogs/c0000000-0000-4000-8000-000000000001?page=1', false],
    ['/portal/catalogs/c0000000-0000-4000-8000-000000000001', true],
  ])('gives each entity row of %s the action "History"', async (path, readOnly) => {
    const { wrapper } = await mountTable(ME_HISTORY_READER, path, readOnly)
    for (const id of [101, 102]) {
      const action = wrapper.get(`[data-testid="history-${id}"]`)
      expect(action.text()).toBe('History')
      expect(action.find('.iconify, svg, [class*="i-lucide-history"]').exists()).toBe(true)
      const href = new URL(action.attributes('href')!, 'http://localhost')
      expect(href.pathname).toBe(`/entities/${id}/history`)
      expect(href.searchParams.get('from')).toBe(path)
    }
  })

  it('opens the change history of the row', async () => {
    const { wrapper, router } = await mountTable(ME_HISTORY_READER, '/catalogs/c0000000-0000-4000-8000-000000000001')
    await wrapper.get('[data-testid="history-101"]').trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/entities/101/history')
    expect(router.currentRoute.value.query.from).toBe('/catalogs/c0000000-0000-4000-8000-000000000001')
  })

  it('offers no history without entity:read', async () => {
    const { wrapper } = await mountTable(ME_PORTAL_ONLY, '/portal/catalogs/c0000000-0000-4000-8000-000000000001', true)
    expect(wrapper.find('[data-testid="history-101"]').exists()).toBe(false)
  })

  // spec catalog/catalog-query "Entities with open issues in the catalog" (US-153 AC5)
  it('marks a row whose entity has open issues of a solution', async () => {
    const { wrapper } = await mountTable(ME_HISTORY_READER, '/catalogs/1')
    expect(wrapper.find('[data-testid="open-issues-101"]').attributes('aria-label')).toContain('Open issues')
    expect(wrapper.find('[data-testid="open-issues-102"]').exists()).toBe(false)
  })

  // spec portal/portal-catalogs "Entity links in portal catalogs" (design D4 of us-071-portal-entity-view)
  it('makes the name of a row and of a joined entity a control of the portal view where the portal provides the key', async () => {
    const join = { id: 'e0000000-0000-4000-8000-000000000001', name: 'Interfaces', mode: 'aggregate', columns: [{ key: 'name', label: 'Name', sortable: false, filterType: 'text' }] }
    const result = {
      ...RESULT,
      joins: [join],
      rows: [{ entityId: 101, openIssues: false, values: { name: 'CRM System' }, joinResults: { [join.id]: [{ entityId: 301, values: { name: 'PostgreSQL' } }] } }],
    } as unknown as CatalogQueryResult
    session.me = ME_HISTORY_READER as unknown as Me
    const router = testRouter()
    await router.push('/portal/catalogs/1')
    const Host = defineComponent({
      setup() {
        provide(ENTITY_DETAILS_ENABLED, false)
        provide(PORTAL_ENTITY_LINK, true)
        return () => h(CatalogTable, { result, readOnly: true })
      },
    })
    const wrapper = mount(Host, { global: { plugins: [ui, router] }, attachTo: document.body })
    await flushPromises()
    expect(wrapper.find('[data-testid="entity-name-link"]').exists()).toBe(false)
    const names = wrapper.findAll('[data-testid="entity-name"]')
    expect(names.map((name) => name.text())).toEqual(['CRM System', 'PostgreSQL'])
    // a double click opens the portal view of the joined entity
    await names[1]!.trigger('dblclick')
    await flushPromises()
    expect(router.currentRoute.value.fullPath).toBe('/portal/entities/301')
  })

  it('keeps the names that open "Show details" where the portal does not provide the key', async () => {
    const { wrapper } = await mountTable(ME_HISTORY_READER, '/catalogs/1')
    expect(wrapper.find('[data-testid="entity-name-link"]').exists()).toBe(false)
    expect(wrapper.findAll('[data-testid="entity-name"]')).toHaveLength(2)
  })

  // spec platform/main-window "Selecting and opening" (US-170, design D4 and D6 of us-170-main-window)
  it('selects the entity of a row with a click and opens its history with a double click, back to the catalog', async () => {
    clearSelection()
    const { wrapper, router } = await mountTable(ME_HISTORY_READER, '/catalogs/c0000000-0000-4000-8000-000000000001?page=1')
    const name = wrapper.findAll('[data-testid="entity-name"]')[0]!
    await name.trigger('click')
    expect(selectionState.current).toMatchObject({ kind: 'entity', entityId: 101, name: 'CRM System' })
    expect(router.currentRoute.value.path).toBe('/catalogs/c0000000-0000-4000-8000-000000000001')
    await name.trigger('dblclick')
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/entities/101/history')
    expect(router.currentRoute.value.query.from).toBe('/catalogs/c0000000-0000-4000-8000-000000000001?page=1')
  })

  // spec repository/entity-details "Show details on every entity name" (us-066-lineage-view D2)
  it('offers "Show details" on the name of a row and of a joined entity, and no lineage for a connection catalog', async () => {
    const join = {
      id: 'e0000000-0000-4000-8000-000000000001',
      name: 'Interfaces',
      mode: 'aggregate',
      columns: [{ key: 'name', label: 'Name', sortable: false, filterType: 'text' }],
    }
    const result = {
      ...RESULT,
      joins: [join],
      rows: [{ entityId: 101, openIssues: false, values: { name: 'CRM System' }, joinResults: { [join.id]: [{ entityId: 301, values: { name: 'Billing API' } }] } }],
    } as unknown as CatalogQueryResult
    session.me = ME_HISTORY_READER as unknown as Me
    const router = testRouter()
    await router.push('/catalogs/1')
    const wrapper = track(mount(CatalogTable, { props: { result }, global: { plugins: [ui, router] }, attachTo: document.body }))
    await flushPromises()
    const names = wrapper.findAll('[data-testid="entity-name"]').map((name) => name.text())
    expect(names).toEqual(['CRM System', 'Billing API'])
    wrapper.findAll('[data-testid="entity-name"]')[0]!.element.dispatchEvent(new MouseEvent('contextmenu', { bubbles: true, cancelable: true, clientX: 2, clientY: 2 }))
    await flushPromises()
    expect([...document.querySelectorAll('[role="menuitem"]')].map((item) => item.textContent?.trim())).toEqual(['Show details', 'Show lineage'])
    wrapper.unmount()
    document.body.innerHTML = ''
    // the rows of a connection catalog are connections: no lineage
    const connections = { ...RESULT, columns: [{ key: 'source.name', label: 'Source', sortable: true, filterType: 'text' }, { key: 'name', label: 'Name', sortable: true, filterType: 'text' }], rows: [{ entityId: 201, openIssues: false, values: { 'source.name': 'SAP ERP', name: 'SAP ERP → DWH' } }] } as unknown as CatalogQueryResult
    const second = mount(CatalogTable, { props: { result: connections }, global: { plugins: [ui, router] }, attachTo: document.body })
    await flushPromises()
    second.get('[data-testid="entity-name"]').element.dispatchEvent(new MouseEvent('contextmenu', { bubbles: true, cancelable: true, clientX: 2, clientY: 2 }))
    await flushPromises()
    expect([...document.querySelectorAll('[role="menuitem"]')].map((item) => item.textContent?.trim())).toEqual(['Show details'])
    second.unmount()
    document.body.innerHTML = ''
  })

  // spec continuum/sbb-governance, requirement "Prohibited marker in catalogs" (us-108-sbb-governance-protection D1)
  it.each([
    ['/catalogs/c0000000-0000-4000-8000-000000000001', false],
    ['/portal/catalogs/c0000000-0000-4000-8000-000000000001', true],
  ])('marks the row of %s that uses a prohibited product with the text of the notice as its label', async (path, readOnly) => {
    session.me = ME_HISTORY_READER as unknown as Me
    const router = testRouter()
    await router.push(path)
    const result = {
      ...RESULT,
      rows: [
        { entityId: 101, openIssues: false, prohibitedProductInUse: true, trmDeviation: false, values: { name: 'HR Portal' } },
        { entityId: 102, openIssues: true, prohibitedProductInUse: false, trmDeviation: false, values: { name: 'CRM' } },
      ],
    } as unknown as CatalogQueryResult
    const wrapper = track(mount(CatalogTable, { props: { result, readOnly }, global: { plugins: [ui, router] } }))
    await flushPromises()
    const marker = wrapper.get('[data-testid="prohibited-product-101"]')
    expect(marker.attributes('aria-label')).toBe('Product in use is prohibited – migration required')
    expect(marker.attributes('role')).toBe('img')
    expect(wrapper.find('[data-testid="prohibited-product-102"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="open-issues-101"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="open-issues-102"]').exists()).toBe(true)
  })

  // spec continuum/trm-deviation, requirement "Deviation marker in catalogs" (us-115-trm-categories D5)
  it.each([
    [true, 'true'],
    [false, 'false'],
  ])('marks a row with trmDeviation %s with the text of the notice, or not', async (deviates) => {
    session.me = ME_HISTORY_READER as unknown as Me
    const router = testRouter()
    await router.push('/catalogs/c0000000-0000-4000-8000-000000000001')
    const result = {
      ...RESULT,
      rows: [{ entityId: 301, openIssues: false, prohibitedProductInUse: false, trmDeviation: deviates, values: { name: 'Billing' } }],
    } as unknown as CatalogQueryResult
    const wrapper = track(mount(CatalogTable, { props: { result, readOnly: false }, global: { plugins: [ui, router] } }))
    await flushPromises()
    const marker = wrapper.find('[data-testid="trm-deviation-301"]')
    expect(marker.exists()).toBe(deviates)
    if (deviates) {
      expect(marker.attributes('aria-label')).toBe('Deviates from the standard of a TRM category')
      expect(marker.attributes('role')).toBe('img')
    }
  })
})
