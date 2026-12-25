import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { defineComponent, h } from 'vue'
import AddExistingDialog from '../features/diagram/components/AddExistingDialog.vue'
import AssignmentDialog from '../features/diagram/components/AssignmentDialog.vue'
import ConflictsPanel from '../features/diagram/components/ConflictsPanel.vue'
import EntityLink from '../features/continuum/components/EntityLink.vue'
import EntityDetailsModal from '../features/entity/components/EntityDetailsModal.vue'
import PortalProperties from '../features/portal/components/PortalProperties.vue'
import EntityName from '../shared/components/EntityName.vue'
import { detailsState, useEntityDetails } from '../shared/state/entityDetails'
import { clearSelection, selectionState } from '../shared/state/selection'
import { session } from '../shared/state/session'
import { DWH, entityViewApi, flowDetails, ME_DETAILS_READER, SAP, SAP_TO_DWH, sapDetails } from './entityDetails'
import { portalEntityApi } from './portal'
import { testRouter } from './router'

// spec platform/main-window "Where a click selects": the controls below keep their own behavior and select nothing,
// because their name is the control, a dialog result or a link of the portal (US-170, design D4 of us-170-main-window)

const mounted: VueWrapper[] = []
const entity = (id: number, name: string) => ({ id, name, metatype: { id: 'm1', name: 'Application Component', abbreviation: 'AC' }, childCount: 0, parentEntityId: null })
const page = (items: unknown[]) => (async () => new Response(JSON.stringify({ items, page: { page: 0, pageSize: 20, totalElements: items.length, totalPages: 1 } }), { status: 200, headers: { 'Content-Type': 'application/json' } })) as unknown as typeof fetch

async function click(element: Element | null, double = false) {
  expect(element).not.toBeNull()
  element!.dispatchEvent(new MouseEvent('click', { bubbles: true, cancelable: true, button: 0 }))
  if (double) element!.dispatchEvent(new MouseEvent('dblclick', { bubbles: true, cancelable: true, button: 0 }))
  await flushPromises()
}

beforeEach(() => {
  clearSelection()
  detailsState.stack = []
  session.me = ME_DETAILS_READER as never
})
afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
  session.me = undefined
  detailsState.stack = []
})

describe('places where a click selects nothing', () => {
  it('ConflictsPanel: the button of the name selects the shape of the canvas, not the main window', async () => {
    const wrapper = mount(ConflictsPanel, { props: { items: [{ id: 's1', kind: 'shape', name: 'SAP ERP', entityId: SAP }], editable: true }, global: { plugins: [ui, testRouter()] }, attachTo: document.body })
    mounted.push(wrapper)
    await click(wrapper.get('[data-testid="conflict-select-s1"]').element, true)
    expect(wrapper.emitted('select')).toHaveLength(1)
    expect(selectionState.current).toBeUndefined()
    expect(wrapper.findAll('[role="button"][data-testid="entity-name"]')).toHaveLength(0)
  })

  it('EntityLink: the link opens the details and selects nothing', async () => {
    const wrapper = mount(EntityLink, { props: { entityId: SAP, name: 'SAP ERP' }, global: { plugins: [ui, testRouter()] }, attachTo: document.body })
    mounted.push(wrapper)
    await click(wrapper.get('[data-testid="entity-link"]').element, true)
    expect(detailsState.stack).toMatchObject([{ entityId: SAP }])
    expect(selectionState.current).toBeUndefined()
  })

  it('"Add existing": a result is picked and nothing is selected', async () => {
    const wrapper = mount(AddExistingDialog, { props: { diagramId: 'd1', fetchFn: page([entity(20, 'Billing')]), known: [], open: false }, global: { plugins: [ui, testRouter()] }, attachTo: document.body })
    mounted.push(wrapper)
    await wrapper.setProps({ open: true })
    await flushPromises()
    const input = document.querySelector<HTMLInputElement>('[data-testid="add-existing-query"]')!
    input.value = 'bil'
    input.dispatchEvent(new Event('input', { bubbles: true }))
    await vi_waitFor(() => document.querySelector('[data-testid="add-existing-results"] li') !== null)
    await click(document.querySelector('[data-testid="add-existing-results"] li [data-testid="entity-name"]'), true)
    expect(selectionState.current).toBeUndefined()
  })

  it('the assignments dialog: a result is picked and nothing is selected', async () => {
    const wrapper = mount(AssignmentDialog, { props: { diagramId: 'd1', part: 'role', title: 'Assign role', types: [{ id: 'm1', name: 'Role' }], open: true, fetchFn: page([entity(21, 'Approver')]) }, global: { plugins: [ui, testRouter()] }, attachTo: document.body })
    mounted.push(wrapper)
    await flushPromises()
    const input = document.querySelector<HTMLInputElement>('[data-testid="assignment-query"] input') ?? document.querySelector<HTMLInputElement>('input[data-testid="assignment-query"]')!
    input.value = 'app'
    input.dispatchEvent(new Event('input', { bubbles: true }))
    await vi_waitFor(() => document.querySelector('[data-testid="assignment-21"]') !== null)
    await click(document.querySelector('[data-testid="assignment-21"] [data-testid="entity-name"]'), true)
    expect(selectionState.current).toBeUndefined()
  })

  it('the details modal: the name of an end opens the next entity and selects nothing', async () => {
    const fetchFn = entityViewApi({ details: { [SAP]: sapDetails(), [DWH]: sapDetails({ id: DWH, name: 'DWH' }), [SAP_TO_DWH]: flowDetails() } })
    const router = testRouter()
    await router.push('/')
    const Host = defineComponent({ setup: () => () => h(EntityDetailsModal, { fetchFn }) })
    const wrapper = mount(Host, { global: { plugins: [ui, router] }, attachTo: document.body })
    mounted.push(wrapper)
    await flushPromises()
    useEntityDetails().open({ entityId: SAP_TO_DWH, name: 'SAP ERP → DWH', connection: true })
    await vi_waitFor(() => document.querySelector('[data-testid="details-source"]') !== null)
    await click(document.querySelector('[data-testid="details-source"]'), true)
    expect(detailsState.stack.at(-1)).toMatchObject({ entityId: SAP })
    expect(selectionState.current).toBeUndefined()
  })

  it('the portal: a name of the properties panel selects nothing and opens the portal view with a double click', async () => {
    clearSelection()
    session.me = undefined
    const router = testRouter()
    await router.push('/portal')
    const subject = { kind: 'entity' as const, entityId: SAP_TO_DWH, name: 'SAP to DWH', connection: true }
    const fetchFn = portalEntityApi({ details: { [SAP_TO_DWH]: flowDetails() } })
    const wrapper = mount(PortalProperties, { props: { subject, visible: true, fetchFn }, global: { plugins: [ui, router] }, attachTo: document.body })
    mounted.push(wrapper)
    await flushPromises()
    const source = wrapper.get('[data-testid="portal-properties-entity"] [data-testid="entity-name"]')
    await click(source.element)
    expect(selectionState.current).toBeUndefined()
    await source.trigger('dblclick')
    await flushPromises()
    expect(router.currentRoute.value.path).toBe(`/portal/entities/${SAP}`)
  })

  it('a name that is not the control selects, as the contrast', async () => {
    const wrapper = mount(EntityName, { props: { entityId: SAP, name: 'SAP ERP' }, global: { plugins: [ui, testRouter()] }, attachTo: document.body })
    mounted.push(wrapper)
    await click(wrapper.get('[data-testid="entity-name"]').element)
    expect(selectionState.current).toMatchObject({ kind: 'entity', entityId: SAP })
  })
})

async function vi_waitFor(check: () => boolean) {
  const { vi } = await import('vitest')
  await vi.waitFor(() => expect(check()).toBe(true), { timeout: 3000 })
}
