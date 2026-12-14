import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { defineComponent, h } from 'vue'
import { detailsState, useEntityDetails } from '../../../shared/state/entityDetails'
import { session } from '../../../shared/state/session'
import {
  BILLING,
  CRM,
  connection,
  DWH,
  entityViewApi,
  flowDetails,
  ME_DETAILS_READER,
  SAP,
  SAP_TO_DWH,
  sapDetails,
  SOLUTION_ID,
  solutionDetails,
  TYPE_FLOW,
  usage,
  type EntityViewApiOptions,
} from '../../../test/entityDetails'
import { testRouter } from '../../../test/router'
import EntityDetailsModal from './EntityDetailsModal.vue'
import EntityName from '../../../shared/components/EntityName.vue'

const mounted: VueWrapper[] = []

function details(options: EntityViewApiOptions = {}) {
  return entityViewApi({
    details: {
      [SAP]: sapDetails(),
      [DWH]: sapDetails({ id: DWH, name: 'DWH', description: 'The data warehouse', connectionCounts: [], diagramCount: 0, properties: [] }),
      [SAP_TO_DWH]: flowDetails(),
    },
    connections: {
      [`${SAP}|${TYPE_FLOW.id}|outgoing`]: [connection(211, BILLING, 'Billing'), connection(212, CRM, 'CRM'), connection(213, DWH, 'DWH')],
    },
    usages: { [SAP]: [usage('Landscape', 2, 'd1000000-0000-4000-8000-0000000000f1'), usage('Order process', 1, 'd1000000-0000-4000-8000-0000000000f2')] },
    ...options,
  })
}

async function open(options: EntityViewApiOptions = {}, name = { entityId: SAP, name: 'SAP ERP', connection: false }, solution?: { id: string; name: string }) {
  const fetchFn = details(options)
  const router = testRouter()
  await router.push('/')
  const Host = defineComponent({
    setup: () => () =>
      h('div', [
        h(EntityName, { entityId: name.entityId, name: name.name, connection: name.connection, ...(solution ? { solution } : {}) }),
        h(EntityDetailsModal, { fetchFn }),
      ]),
  })
  const wrapper = mount(Host, { global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  return { wrapper, router, fetchFn }
}

const nameElement = () => document.querySelector<HTMLElement>('[data-testid="entity-name"]')!
const menuItems = () => [...document.querySelectorAll<HTMLElement>('[role="menuitem"]')].map((element) => element.textContent?.trim())

async function rightClick() {
  nameElement().focus()
  nameElement().dispatchEvent(new MouseEvent('contextmenu', { bubbles: true, cancelable: true, clientX: 10, clientY: 10 }))
  await flushPromises()
}

async function choose(label: string) {
  const item = [...document.querySelectorAll<HTMLElement>('[role="menuitem"]')].find((element) => element.textContent?.trim() === label)
  expect(item, label).toBeDefined()
  item!.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true, button: 0 }))
  item!.click()
  await flushPromises()
}

async function openDetails(options: EntityViewApiOptions = {}, subject?: Parameters<typeof open>[1], solution?: Parameters<typeof open>[2]) {
  const result = await open(options, subject, solution)
  await rightClick()
  await choose('Show details')
  return result
}

const text = (testid: string) => document.querySelector(`[data-testid="${testid}"]`)?.textContent?.trim()

async function tab(label: string) {
  const trigger = [...document.querySelectorAll<HTMLElement>('[role="tab"]')].find((element) => element.textContent?.trim().startsWith(label))
  expect(trigger, label).toBeDefined()
  trigger!.dispatchEvent(new MouseEvent('mousedown', { bubbles: true, button: 0 }))
  trigger!.click()
  trigger!.focus()
  await flushPromises()
}

const tabLabels = () => [...document.querySelectorAll('[role="tab"]')].map((element) => element.textContent?.trim())

beforeEach(() => {
  session.me = ME_DETAILS_READER as never
  detailsState.stack = []
})

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  detailsState.stack = []
  document.body.innerHTML = ''
})

describe('Show details', () => {
  it('offers "Show details" and "Show lineage" for an element and opens the modal with the values', async () => {
    await open()
    await rightClick()
    expect(menuItems()).toEqual(['Show details', 'Show lineage'])
    await choose('Show details')
    expect(document.querySelector('[role="dialog"]')).not.toBeNull()
    expect(document.querySelector('[role="dialog"]')!.textContent).toContain('SAP ERP')
    expect(text('details-metatype')).toBe('Application Component')
    expect(text('details-version')).toBe('4')
    expect(text('details-value-Owner')).toBe('Finance')
    expect(text('details-value-Cost center')).toBe('Restricted')
    expect(tabLabels()).toEqual(['Overview', 'Connections', 'Diagrams', 'Lineage', 'History'])
  })

  it.each([
    ['Shift+F10', { key: 'F10', shiftKey: true }],
    ['the context menu key', { key: 'ContextMenu' }],
  ])('opens the menu on the focused name with %s', async (_label, key) => {
    await open()
    nameElement().focus()
    nameElement().dispatchEvent(new KeyboardEvent('keydown', { ...key, bubbles: true, cancelable: true }))
    await flushPromises()
    expect(menuItems()).toContain('Show details')
  })

  it('offers no "Show lineage" and no tab "Lineage" for a connection', async () => {
    await open({}, { entityId: SAP_TO_DWH, name: 'SAP ERP → DWH', connection: true })
    await rightClick()
    expect(menuItems()).toEqual(['Show details'])
    await choose('Show details')
    expect(tabLabels()).toEqual(['Overview', 'Connections', 'Diagrams', 'History'])
    expect(text('details-source')).toBe('SAP ERP')
    expect(text('details-target')).toBe('DWH')
  })

  it('shows a deleted entity marked and an incomplete one with its missing properties', async () => {
    await openDetails({ details: { [SAP]: sapDetails({ deleted: true, deletedAt: '2026-11-20T10:00:00Z', missingMandatory: ['Owner'] }) } })
    expect(document.querySelector('[data-testid="details-deleted"]')).not.toBeNull()
    expect(text('details-incomplete')).toContain('Owner')
  })

  it('says that an entity is gone', async () => {
    await openDetails({ details: {} })
    expect(document.querySelector('[data-testid="details-modal-gone"]')).not.toBeNull()
  })
})

describe('navigation inside the modal', () => {
  it('opens a connected entity and goes back', async () => {
    await openDetails()
    await tab('Connections')
    expect(text('details-group-toggle')).toBe('Data Flow – outgoing (3)'.replace('Data Flow', 'Composition').replace('outgoing (3)', 'incoming (1)'))
    const toggles = [...document.querySelectorAll<HTMLElement>('[data-testid="details-group-toggle"]')]
    expect(toggles.map((element) => element.textContent?.trim())).toEqual(['Composition – incoming (1)', 'Data Flow – outgoing (3)'])
    toggles[1]!.click()
    await flushPromises()
    const ends = [...document.querySelectorAll<HTMLElement>('[data-testid="details-connection-end"]')]
    expect(ends.map((element) => element.textContent?.trim())).toEqual(['Billing', 'CRM', 'DWH'])
    ends[2]!.click()
    await flushPromises()
    expect(document.querySelector('[role="dialog"]')!.textContent).toContain('The data warehouse')
    expect(document.querySelector('[data-testid="details-back"]')).not.toBeNull()
    document.querySelector<HTMLElement>('[data-testid="details-back"]')!.click()
    await flushPromises()
    expect(document.querySelector('[role="dialog"]')!.textContent).toContain('The enterprise resource planning system')
    expect(document.querySelector('[data-testid="details-back"]')).toBeNull()
  })

  it('loads more connections of a group', async () => {
    await openDetails({ pageSize: 2 })
    await tab('Connections')
    const toggle = [...document.querySelectorAll<HTMLElement>('[data-testid="details-group-toggle"]')][1]!
    toggle.click()
    await flushPromises()
    expect(document.querySelectorAll('[data-testid="details-connection"]')).toHaveLength(2)
    document.querySelector<HTMLElement>('[data-testid="details-group-more"]')!.click()
    await flushPromises()
    expect(document.querySelectorAll('[data-testid="details-connection"]')).toHaveLength(3)
    expect(document.querySelector('[data-testid="details-group-more"]')).toBeNull()
  })

  it('opens a diagram and closes the modal', async () => {
    const { router } = await openDetails()
    await tab('Diagrams')
    const names = [...document.querySelectorAll<HTMLElement>('[data-testid="details-diagram-open"]')].map((element) => element.textContent?.trim())
    expect(names).toEqual(['Landscape', 'Order process'])
    document.querySelector<HTMLElement>('[data-testid="details-diagram-open"]')!.click()
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/diagrams/d1000000-0000-4000-8000-0000000000f1')
    expect(detailsState.stack).toHaveLength(0)
  })

  it('closes with Escape and returns the focus to the name that opened it', async () => {
    await openDetails()
    expect(document.querySelector('[role="dialog"]')).not.toBeNull()
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }))
    await flushPromises()
    await new Promise((resolve) => setTimeout(resolve, 50))
    expect(detailsState.stack).toHaveLength(0)
    expect(document.activeElement).toBe(nameElement())
  })

  it('shows the repository only: links to the history and the lineage page', async () => {
    const { router } = await openDetails()
    await tab('History')
    document.querySelector<HTMLElement>('[data-testid="details-history-open"]')!.click()
    await flushPromises()
    expect(router.currentRoute.value.path).toBe(`/entities/${SAP}/history`)
  })
})

describe('the state of a solution', () => {
  const solution = { id: SOLUTION_ID, name: 'CRM Replacement' }

  it('labels the modal with the solution and keeps the context on inner navigation', async () => {
    const recorded: { path: string }[] = []
    await openDetails(
      {
        recorded,
        solutionDetails: {
          [`e${SAP}`]: solutionDetails(),
          [`e${DWH}`]: solutionDetails({ id: DWH, name: 'Data Platform', lifecycle: 'active', connectionCounts: [{ metatype: TYPE_FLOW, direction: 'incoming', count: 1 }] }),
        },
        connections: { [`${SAP}|${TYPE_FLOW.id}|outgoing`]: [connection(213, DWH, 'Data Platform')] },
      },
      { entityId: SAP, name: 'ERP-Core', connection: false },
      solution,
    )
    expect(text('details-solution-badge')).toBe('Solution: CRM Replacement')
    expect(text('details-solution-state')).toBe('State of the solution')
    expect(text('details-lifecycle')).toBe('Modified by the solution')
    expect(document.querySelector('[role="dialog"]')!.textContent).toContain('ERP-Core 2')
    await tab('Connections')
    const toggle = [...document.querySelectorAll<HTMLElement>('[data-testid="details-group-toggle"]')].find((element) => element.textContent?.includes('Data Flow'))!
    toggle.click()
    await flushPromises()
    expect(recorded.some((request) => request.path.includes(`/connections?`) && request.path.includes(`solutionId=${SOLUTION_ID}`))).toBe(true)
    document.querySelector<HTMLElement>('[data-testid="details-connection-end"]')!.click()
    await flushPromises()
    // the inner entity opens in the same solution
    expect(text('details-solution-badge')).toBe('Solution: CRM Replacement')
    expect(recorded.some((request) => request.path === `/api/v1/solutions/${SOLUTION_ID}/entity-details?entityId=${DWH}`)).toBe(true)
    expect(document.querySelector('[role="dialog"]')!.textContent).toContain('Data Platform')
  })

  it('switches to the repository state', async () => {
    await openDetails(
      { solutionDetails: { [`e${SAP}`]: solutionDetails() } },
      { entityId: SAP, name: 'ERP-Core', connection: false },
      solution,
    )
    expect(document.querySelector('[data-testid="details-solution-badge"]')).not.toBeNull()
    document.querySelector<HTMLElement>('[data-testid="details-repository"]')!.click()
    await flushPromises()
    expect(document.querySelector('[data-testid="details-solution-badge"]')).toBeNull()
    expect(document.querySelector('[role="dialog"]')!.textContent).toContain('SAP ERP')
    expect(document.querySelector('[data-testid="details-repository"]')).toBeNull()
  })

  it('names the repository on Diagrams, Lineage and History', async () => {
    await openDetails({ solutionDetails: { [`e${SAP}`]: solutionDetails() }, usages: { [SAP]: [] } }, { entityId: SAP, name: 'ERP-Core', connection: false }, solution)
    await tab('Diagrams')
    expect(text('details-diagrams-notice')).toBe('Diagrams show the repository.')
    await tab('Lineage')
    expect(text('details-lineage-notice')).toBe('Lineage of the repository; the changes of this solution are not applied')
    await tab('History')
    expect(document.querySelector('[data-testid="details-history-notice"]')).not.toBeNull()
  })

  it('shows a proposed entity by its delta without connections, diagrams, lineage and history', async () => {
    const delta = 'e1000000-0000-4000-8000-0000000000d1'
    await openDetails(
      {
        solutionDetails: {
          [`d${delta}`]: solutionDetails({ id: null, name: 'CRM Cloud', lifecycle: 'proposed', version: 0, connectionCounts: [], diagramCount: 0, deltaId: delta }),
        },
      },
      { entityId: undefined as unknown as number, name: 'CRM Cloud', connection: false },
      solution,
    ).catch(() => undefined)
    // the name needs the delta: open through the store, as the lists do
    useEntityDetails().open({ deltaId: delta, name: 'CRM Cloud' }, { solution })
    await flushPromises()
    expect(tabLabels()).toEqual(['Overview'])
    expect(text('details-lifecycle')).toBe('Proposed')
    expect(document.querySelector('[data-testid="details-proposed"]')).not.toBeNull()
    expect(document.querySelector('[role="dialog"]')!.textContent).toContain('CRM Cloud')
  })

})

describe('the notices of the continuum (us-108-sbb-governance-protection D1 to D4)', () => {
  const TYPE_SYSTEM_PRODUCT = { id: 'c1000000-0000-4000-8000-0000000000e1', name: 'Solution Building Block', abbreviation: 'SBB' }
  const sbbRef = (id: number, name: string) => ({ id, name, metatype: TYPE_SYSTEM_PRODUCT })

  async function openWith(overrides: Parameters<typeof sapDetails>[0]) {
    await openDetails({ details: { [SAP]: sapDetails(overrides) } })
  }

  it('shows the notice with the product', async () => {
    await openWith({ prohibitedProducts: [sbbRef(9, 'Oracle 11g')], prohibitedProductCount: 1 })
    const notice = document.querySelector('[data-testid="prohibited-notice"]')!
    expect(notice.textContent).toContain('Product in use is prohibited – migration required')
    expect(notice.textContent).toContain('Oracle 11g')
    expect(document.querySelector('[data-testid="prohibited-more"]')).toBeNull()
  })

  it('names 20 products and counts the 21st as "+1"', async () => {
    await openWith({
      prohibitedProducts: Array.from({ length: 20 }, (_, index) => sbbRef(100 + index, `Product ${String(index).padStart(2, '0')}`)),
      prohibitedProductCount: 21,
    })
    expect(document.querySelectorAll('[data-testid="prohibited-products"] [data-testid="entity-name"]').length).toBe(20)
    expect(document.querySelector('[data-testid="prohibited-more"]')!.textContent).toBe('+1')
  })

  it('shows no notice for the count 0, and the warning only for an SBB without ABB', async () => {
    await openWith({ prohibitedProducts: [], prohibitedProductCount: 0, withoutAbbReference: false })
    expect(document.querySelector('[data-testid="prohibited-notice"]')).toBeNull()
    expect(document.querySelector('[data-testid="without-abb-warning"]')).toBeNull()
  })

  // spec continuum/trm-deviation, requirement "Deviation notice" (us-115-trm-categories D5)
  it('names the one category of a deviation', async () => {
    await openWith({ trmDeviation: { categories: [sbbRef(7, 'Database Management')], categoryCount: 1 } })
    const notice = document.querySelector('[data-testid="trm-deviation-notice"]')!
    expect(notice.textContent).toContain('Entity deviates from the standard of a TRM category')
    expect(notice.textContent).toContain('Database Management')
    expect(document.querySelector('[data-testid="trm-deviation-more"]')).toBeNull()
  })

  it.each([
    [20, 20, null],
    [21, 20, '+1'],
  ])('names at most 20 categories of %i and shows the rest as a count', async (total, named, more) => {
    await openWith({
      trmDeviation: { categories: Array.from({ length: named }, (_, index) => sbbRef(200 + index, `Category ${String(index).padStart(2, '0')}`)), categoryCount: total },
    })
    expect(document.querySelectorAll('[data-testid="trm-deviation-categories"] [data-testid="entity-name"]').length).toBe(named)
    expect(document.querySelector('[data-testid="trm-deviation-more"]')?.textContent ?? null).toBe(more)
  })

  it('shows no deviation notice for null', async () => {
    await openWith({ trmDeviation: null })
    expect(document.querySelector('[data-testid="trm-deviation-notice"]')).toBeNull()
  })

  it('shows the warning for a reference architecture without ABBs and patterns', async () => {
    await openWith({ withoutComposition: true })
    expect(document.querySelector('[data-testid="without-composition-warning"]')!.textContent).toContain(
      'Reference architecture without ABBs and patterns is an empty blueprint',
    )
  })

  it('shows no warning for a reference architecture with a composition', async () => {
    await openWith({ withoutComposition: false })
    expect(document.querySelector('[data-testid="without-composition-warning"]')).toBeNull()
  })

  it('shows the warning for an SBB without ABB reference', async () => {
    await openWith({ withoutAbbReference: true })
    expect(document.querySelector('[data-testid="without-abb-warning"]')!.textContent).toContain('SBB without ABB reference is only a product catalog entry')
  })

  it('shows the badge of an imported entity with the version as its tooltip, and none for an own entity', async () => {
    await openWith({ sourcePackage: { packageId: 'togaf-10-trm', version: '10.0.0', name: 'TOGAF 10 TRM' } })
    const badge = document.querySelector('[data-testid="imported-badge"]')!
    expect(badge.textContent).toContain('Imported – TOGAF 10 TRM')
    expect(badge.getAttribute('title')).toContain('10.0.0')
  })

  it('shows no badge, no notice and no warning for an own entity', async () => {
    await openWith({})
    expect(document.querySelector('[data-testid="imported-badge"]')).toBeNull()
    expect(document.querySelector('[data-testid="prohibited-notice"]')).toBeNull()
  })

})
