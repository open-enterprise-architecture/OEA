import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { detailsState } from '../../../shared/state/entityDetails'
import { clearSelection, selectionState } from '../../../shared/state/selection'
import { session } from '../../../shared/state/session'
import {
  BILLING,
  connection,
  CRM,
  DWH,
  flowDetails,
  ME_DETAILS_READER,
  SAP,
  SAP_TO_DWH,
  sapDetails,
  TYPE_FLOW,
  TYPE_SYSTEM,
} from '../../../test/entityDetails'
import { portalEntityApi } from '../../../test/portal'
import { testRouter } from '../../../test/router'
import PortalEntityPage from './PortalEntityPage.vue'
import { fakeTab } from '../../../test/tabTitle'

async function mountPage(fetchFn: typeof fetch, id: string | number = SAP, query = '') {
  const router = testRouter()
  await router.push(`/portal/entities/${id}${query}`)
  const wrapper = mount(PortalEntityPage, { props: { id: String(id), fetchFn }, global: { plugins: [ui, router] }, attachTo: document.body })
  await flushPromises()
  return { wrapper, router }
}

async function selectTab(label: string) {
  const trigger = [...document.querySelectorAll<HTMLElement>('[role="tab"]')].find((element) => element.textContent?.trim() === label)
  expect(trigger, label).toBeDefined()
  trigger!.dispatchEvent(new MouseEvent('mousedown', { bubbles: true, button: 0 }))
  trigger!.click()
  trigger!.focus()
  await flushPromises()
}

const flows = (count: number) => Array.from({ length: count }, (_, index) => connection(1000 + index, 2000 + index, `System ${String(index).padStart(3, '0')}`))

// spec portal/portal-entity-view "Page SCR-051"
describe('PortalEntityPage', () => {
  beforeEach(() => {
    session.me = undefined
    session.loaded = false
    detailsState.stack = []
  })
  afterEach(() => {
    document.body.innerHTML = ''
  })

  it('shows the header with name, type, version and last change, and the values the reader may read', async () => {
    const recorded: string[] = []
    const { wrapper } = await mountPage(portalEntityApi({ details: { [SAP]: sapDetails() }, recorded }))
    expect(wrapper.get('[data-testid="portal-entity-name"]').text()).toBe('SAP ERP')
    expect(wrapper.get('[data-testid="portal-entity-metatype"]').text()).toContain('Application Component')
    expect(wrapper.get('[data-testid="portal-entity-version"]').text()).toBe('4')
    expect(wrapper.get('[data-testid="portal-entity-changed"]').text()).toBe(
      new Intl.DateTimeFormat('en', { dateStyle: 'medium' }).format(new Date('2026-11-27T09:30:00Z')),
    )
    expect(wrapper.get('[data-testid="portal-entity-description"]').text()).toBe('The enterprise resource planning system')
    expect(wrapper.get('[data-testid="portal-entity-value-Owner"]').text()).toBe('Finance')
    expect(recorded).toContain(`/api/v1/portal/entities/${SAP}`)
  })

  it('shows no redacted value, no "Incomplete" marker and no action that changes data', async () => {
    const details = sapDetails({ missingMandatory: ['Owner'] })
    const { wrapper } = await mountPage(portalEntityApi({ details: { [SAP]: details } }))
    expect(wrapper.find('[data-testid="portal-entity-value-Cost center"]').exists()).toBe(false)
    expect(wrapper.text()).not.toContain('Cost center')
    expect(wrapper.text()).not.toContain('Restricted')
    expect(wrapper.text()).not.toContain('Incomplete')
    const buttons = wrapper.findAll('button').map((button) => button.text())
    for (const forbidden of ['Edit', 'Delete', 'Save', 'Start']) expect(buttons).not.toContain(forbidden)
    expect(wrapper.find('[data-testid="portal-entity-open-in-app"]').exists()).toBe(false)
  })

  it('offers "Open in App" only with entity:read, and it opens the details of the work area', async () => {
    const reader = await mountPage(portalEntityApi({ details: { [SAP]: sapDetails() } }))
    expect(reader.wrapper.find('[data-testid="portal-entity-open-in-app"]').exists()).toBe(false)
    reader.wrapper.unmount()
    session.me = undefined
    session.loaded = false
    const { wrapper } = await mountPage(portalEntityApi({ details: { [SAP]: sapDetails() }, me: ME_DETAILS_READER }))
    await wrapper.get('[data-testid="portal-entity-open-in-app"]').trigger('click')
    expect(detailsState.stack).toMatchObject([{ entityId: SAP, name: 'SAP ERP' }])
  })

  it('shows source and target of a connection entity as names that select and open their portal views', async () => {
    clearSelection()
    const { wrapper, router } = await mountPage(portalEntityApi({ details: { [SAP_TO_DWH]: flowDetails() } }), SAP_TO_DWH)
    const source = wrapper.get('[data-testid="portal-entity-source"] [data-testid="entity-name"]')
    expect(source.text()).toBe('SAP ERP')
    expect(wrapper.get('[data-testid="portal-entity-target"] [data-testid="entity-name"]').text()).toBe('DWH')
    // a click selects and keeps the page, a double click opens the portal view of the target
    await source.trigger('click')
    expect(selectionState.current).toMatchObject({ kind: 'entity', entityId: SAP })
    expect(router.currentRoute.value.path).toBe(`/portal/entities/${SAP_TO_DWH}`)
    await wrapper.get('[data-testid="portal-entity-target"] [data-testid="entity-name"]').trigger('dblclick')
    await flushPromises()
    expect(router.currentRoute.value.fullPath).toBe(`/portal/entities/${DWH}`)
    // an element has neither
    const element = await mountPage(portalEntityApi({ details: { [SAP]: sapDetails() } }))
    expect(element.wrapper.find('[data-testid="portal-entity-source"]').exists()).toBe(false)
  })

  it('lists the connections per type and direction, the first page of 50, "Load more" and the names of the other ends', async () => {
    const recorded: string[] = []
    const api = portalEntityApi({
      details: { [SAP]: sapDetails() },
      connections: {
        [`${SAP}|${TYPE_FLOW.id}|outgoing`]: flows(51),
        [`${SAP}|c1000000-0000-4000-8000-0000000000b2|incoming`]: [connection(900, CRM, 'CRM', { metatype: { ...TYPE_FLOW, id: 'c1000000-0000-4000-8000-0000000000b2' } })],
      },
      recorded,
    })
    const { wrapper, router } = await mountPage(api, SAP, '?tab=connections')
    const groups = wrapper.findAll('[data-testid="portal-entity-group"]')
    expect(groups).toHaveLength(2)
    expect(groups[0]!.text()).toContain('Composition – incoming (1)')
    expect(groups[1]!.text()).toContain('Data Flow – outgoing (3)')
    expect(groups[0]!.findAll('[data-testid="portal-entity-connection"]')).toHaveLength(1)
    expect(groups[1]!.findAll('[data-testid="portal-entity-connection"]')).toHaveLength(50)
    expect(recorded.some((path) => path.includes('/connections?') && path.includes('pageSize=50') && path.includes('direction=outgoing'))).toBe(true)
    const other = groups[0]!.get('[data-testid="portal-entity-connection"] [data-testid="entity-name"]')
    expect(other.text()).toBe('CRM')
    await other.trigger('dblclick')
    await flushPromises()
    expect(router.currentRoute.value.fullPath).toBe(`/portal/entities/${CRM}`)
    await router.push(`/portal/entities/${SAP}?tab=connections`)
    await flushPromises()
    expect(groups[0]!.find('[data-testid="portal-entity-group-more"]').exists()).toBe(false)
    await groups[1]!.get('[data-testid="portal-entity-group-more"]').trigger('click')
    await flushPromises()
    const after = wrapper.findAll('[data-testid="portal-entity-group"]')[1]!
    expect(after.findAll('[data-testid="portal-entity-connection"]')).toHaveLength(51)
    expect(after.find('[data-testid="portal-entity-group-more"]').exists()).toBe(false)
  })

  it('says that there are no connections', async () => {
    const { wrapper } = await mountPage(portalEntityApi({ details: { [BILLING]: sapDetails({ id: BILLING, connectionCounts: [] }) } }), BILLING, '?tab=connections')
    expect(wrapper.get('[data-testid="portal-entity-no-connections"]').text()).toBe('No connections')
  })

  it('keeps the selected tab in the URL and restores it from there', async () => {
    const api = portalEntityApi({ details: { [SAP]: sapDetails() } })
    const { wrapper, router } = await mountPage(api)
    expect(wrapper.find('[data-testid="portal-entity-overview"]').exists()).toBe(true)
    await selectTab('Connections')
    expect(router.currentRoute.value.query.tab).toBe('connections')
    expect(wrapper.find('[data-testid="portal-entity-connections"]').exists()).toBe(true)
    await selectTab('Overview')
    expect(router.currentRoute.value.query.tab).toBeUndefined()
    // from the URL, and an unknown tab shows the overview
    expect((await mountPage(api, SAP, '?tab=connections')).wrapper.find('[data-testid="portal-entity-connections"]').exists()).toBe(true)
    expect((await mountPage(api, SAP, '?tab=unknown')).wrapper.find('[data-testid="portal-entity-overview"]').exists()).toBe(true)
  })

  it('shows the notice with a link to the portal for a deleted or unknown entity', async () => {
    const { wrapper } = await mountPage(portalEntityApi({ details: {} }), 9999)
    expect(wrapper.get('[data-testid="portal-entity-not-found"]').text()).toContain('This entity does not exist (anymore).')
    expect(wrapper.get('[data-testid="portal-entity-not-found"] a').attributes('href')).toBe('/portal')
    expect(wrapper.find('[data-testid="portal-entity-name"]').exists()).toBe(false)
  })

  it.each([['0'], ['-1'], ['abc'], ['1.5']])('shows the notice without a request for the ID %s', async (id) => {
    const recorded: string[] = []
    const { wrapper } = await mountPage(portalEntityApi({ details: {}, recorded }), id)
    expect(wrapper.find('[data-testid="portal-entity-not-found"]').exists()).toBe(true)
    expect(recorded.filter((path) => path.startsWith('/api/v1/portal/entities'))).toEqual([])
  })

  it('reads the entity with the ID 1', async () => {
    const recorded: string[] = []
    const { wrapper } = await mountPage(portalEntityApi({ details: { 1: sapDetails({ id: 1 }) }, recorded }), 1)
    expect(wrapper.find('[data-testid="portal-entity-name"]').exists()).toBe(true)
    expect(recorded).toContain('/api/v1/portal/entities/1')
  })

  it('shows a failure notice when the entity cannot be loaded', async () => {
    const failing: typeof fetch = async (input) => {
      const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
      if (url.pathname === '/api/v1/me') return new Response(JSON.stringify(ME_DETAILS_READER), { status: 200, headers: { 'Content-Type': 'application/json' } })
      return new Response(JSON.stringify({ title: 'Internal error', status: 500 }), { status: 500, headers: { 'Content-Type': 'application/problem+json' } })
    }
    const { wrapper } = await mountPage(failing)
    expect(wrapper.find('[data-testid="portal-entity-failure"]').exists()).toBe(true)
    expect(wrapper.find('[data-testid="portal-entity-not-found"]').exists()).toBe(false)
  })

  it('goes back to the portal when the page was opened directly', async () => {
    const { wrapper, router } = await mountPage(portalEntityApi({ details: { [SAP]: sapDetails() } }))
    await wrapper.get('[data-testid="portal-entity-back"]').trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/portal')
  })
})

// spec continuum/sbb-governance and continuum/imported-building-blocks (us-108-sbb-governance-protection D1, D7)
describe('PortalEntityPage notices and badge', () => {
  beforeEach(() => {
    session.me = undefined
    session.loaded = false
    detailsState.stack = []
  })
  afterEach(() => {
    document.body.innerHTML = ''
  })

  it('shows the prohibited notice with links to the portal view of the products and the badge, and never the warning', async () => {
    const product = { id: 9, name: 'Oracle 11g', metatype: TYPE_SYSTEM }
    const { wrapper, router } = await mountPage(
      portalEntityApi({
        details: {
          [SAP]: sapDetails({
            prohibitedProducts: [product],
            prohibitedProductCount: 1,
            withoutAbbReference: true,
            sourcePackage: { packageId: 'togaf-10-trm', version: '10.0.0', name: 'TOGAF 10 TRM' },
          }),
        },
      }),
    )
    expect(wrapper.get('[data-testid="prohibited-notice"]').text()).toContain('Product in use is prohibited – migration required')
    const productName = wrapper.get('[data-testid="prohibited-products"] [data-testid="entity-name"]')
    expect(productName.text()).toBe('Oracle 11g')
    await productName.trigger('dblclick')
    await flushPromises()
    expect(router.currentRoute.value.fullPath).toBe('/portal/entities/9')
    expect(wrapper.get('[data-testid="imported-badge"]').text()).toContain('Imported – TOGAF 10 TRM')
    expect(wrapper.find('[data-testid="without-abb-warning"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="without-composition-warning"]').exists()).toBe(false)
  })

  it('shows the deviation notice of the TRM with the links to the portal view of the categories', async () => {
    const category = { id: 31, name: 'Database Management', metatype: TYPE_SYSTEM }
    const { wrapper, router } = await mountPage(
      portalEntityApi({ details: { [SAP]: sapDetails({ trmDeviation: { categories: [category], categoryCount: 1 } }) } }),
    )
    expect(wrapper.get('[data-testid="trm-deviation-notice"]').text()).toContain('Entity deviates from the standard of a TRM category')
    const categoryName = wrapper.get('[data-testid="trm-deviation-categories"] [data-testid="entity-name"]')
    expect(categoryName.text()).toBe('Database Management')
    await categoryName.trigger('keydown', { key: 'Enter' })
    await flushPromises()
    expect(router.currentRoute.value.fullPath).toBe('/portal/entities/31')
  })

  it('shows neither notice nor badge for an own entity without a prohibited product', async () => {
    const { wrapper } = await mountPage(portalEntityApi({ details: { [SAP]: sapDetails() } }))
    expect(wrapper.find('[data-testid="prohibited-notice"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="imported-badge"]').exists()).toBe(false)
  })
})

// keeps the unused fixture import honest: the type of an end shown in the page
void TYPE_SYSTEM

describe('PortalEntityPage names its tab', () => {
  it('after the name of the entity', async () => {
    const tab = fakeTab()
    try {
      const details = sapDetails()
      await mountPage(portalEntityApi({ details: { [SAP]: details } }))
      expect(tab.title).toBe(details.name)
    } finally {
      tab.restore()
    }
  })
})
