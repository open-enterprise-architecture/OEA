import ui from '@nuxt/ui/vue-plugin'
import { enableAutoUnmount, flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { dropDraft } from '../../../shared/editing/panelInputs'
import { announceJump, jumpState, requestField } from '../../../shared/state/jump'
import { detailsState } from '../../../shared/state/entityDetails'
import { clearSelection, selectionState, type EntitySelection } from '../../../shared/state/selection'
import { session } from '../../../shared/state/session'
import { knownPrincipal } from '../../../shared/state/principal'
import { SAP, ME_DETAILS_ARCHITECT } from '../../../test/entityDetails'
import { PROPERTY_COST, PROPERTY_OWNER, panelBackend, type PanelBackendOptions } from '../../../test/entityPanel'
import { testRouter } from '../../../test/router'
import EntityProperties from './EntityProperties.vue'

// spec platform/message-log "Jump to the field" (US-172 AC4, design D8 of us-172-message-log): the part of the properties panel
enableAutoUnmount(afterEach)
const ERP: EntitySelection = { kind: 'entity', entityId: SAP, name: 'SAP ERP' }

async function show(options: PanelBackendOptions = {}, before?: () => void, subject: EntitySelection = ERP) {
  const backend = panelBackend(options)
  const router = testRouter()
  await router.push('/catalogs')
  before?.()
  const wrapper = mount(EntityProperties, { props: { subject, visible: true, fetchFn: backend.fetchFn }, global: { plugins: [ui, router] }, attachTo: document.body })
  await flushPromises()
  return { wrapper, backend }
}
const live = (wrapper: VueWrapper) => wrapper.get('[data-testid="properties-jump"]').text()

beforeEach(() => {
  session.me = ME_DETAILS_ARCHITECT as never
  knownPrincipal.key = 'user:11'
  jumpState.field = undefined
  jumpState.announcement = ''
  clearSelection()
  selectionState.current = ERP
})
afterEach(() => {
  session.me = undefined
  detailsState.stack = []
  dropDraft()
  knownPrincipal.key = undefined
})

describe('the cursor in the field', () => {
  it.each([
    ['a property', PROPERTY_OWNER, `[data-field="${PROPERTY_OWNER}"] input`],
    ['the name', 'name', '[data-testid="properties-name-input"]'],
    ['the description', 'description', '[data-testid="properties-description-input"]'],
  ])('is in the input of %s once the panel has read the entity, and the request ends', async (_name, field, selector) => {
    const { wrapper } = await show({}, () => requestField({ entityId: SAP, field }))
    expect(document.activeElement).toBe(wrapper.get(selector).element)
    expect(jumpState.field).toBeUndefined()
    expect(live(wrapper)).toBe('')
  })

  it('waits for the panel to read the entity, also when the request comes after the panel was shown', async () => {
    const { wrapper } = await show()
    expect(document.activeElement).not.toBe(wrapper.get(`[data-field="${PROPERTY_OWNER}"] input`).element)
    requestField({ entityId: SAP, field: PROPERTY_OWNER })
    await flushPromises()
    expect(document.activeElement).toBe(wrapper.get(`[data-field="${PROPERTY_OWNER}"] input`).element)
  })

  it('focuses the group of a field without write access and says why', async () => {
    const { wrapper } = await show({ writable: [] }, () => requestField({ entityId: SAP, field: PROPERTY_OWNER }))
    const group = wrapper.get(`[data-field="${PROPERTY_OWNER}"]`)
    expect(document.activeElement).toBe(group.element)
    expect(group.attributes('tabindex')).toBe('-1')
    expect(live(wrapper)).toBe('You cannot change this field.')
    expect(jumpState.field).toBeUndefined()
  })

  it('focuses the group of a restricted field in the same way', async () => {
    const { wrapper } = await show({}, () => requestField({ entityId: SAP, field: PROPERTY_COST }))
    expect(document.activeElement).toBe(wrapper.get(`[data-field="${PROPERTY_COST}"]`).element)
    expect(live(wrapper)).toBe('You cannot change this field.')
  })

  it('focuses the value in a panel without a form (nothing writable)', async () => {
    const { wrapper } = await show({ writable: [], nameWritable: false, unreadable: [] }, () => requestField({ entityId: SAP, field: 'name' }))
    expect(document.activeElement?.getAttribute('data-field') ?? document.activeElement?.closest('[data-field]')?.getAttribute('data-field')).toBe('name')
    expect(live(wrapper)).toBe('You cannot change this field.')
  })

  it('focuses the panel itself when the field is no longer there, and says so', async () => {
    const { wrapper } = await show({}, () => requestField({ entityId: SAP, field: 'a1000000-0000-4000-8000-0000000000ff' }))
    expect(document.activeElement).toBe(wrapper.get('[data-testid="entity-properties"]').element)
    expect(live(wrapper)).toBe('The field is no longer there.')
    expect(jumpState.field).toBeUndefined()
  })

  it('shows a deleted entity as not available and takes no field', async () => {
    const backend = panelBackend()
    backend.state.deleted = true
    const router = testRouter()
    await router.push('/catalogs')
    requestField({ entityId: SAP, field: PROPERTY_OWNER })
    const wrapper = mount(EntityProperties, { props: { subject: ERP, visible: true, fetchFn: backend.fetchFn }, global: { plugins: [ui, router] }, attachTo: document.body })
    await flushPromises()
    expect(live(wrapper)).toBe('The entity is not available.')
    expect(document.activeElement).toBe(wrapper.get('[data-testid="entity-properties"]').element)
    expect(wrapper.find(`[data-field="${PROPERTY_OWNER}"] input:not([disabled])`).exists()).toBe(false)
  })

  it('takes no focus for a late answer after another entity was selected', async () => {
    const backend = panelBackend()
    const router = testRouter()
    await router.push('/catalogs')
    requestField({ entityId: SAP, field: PROPERTY_OWNER })
    selectionState.current = { kind: 'entity', entityId: SAP + 1, name: 'Other' }
    const wrapper = mount(EntityProperties, { props: { subject: ERP, visible: true, fetchFn: backend.fetchFn }, global: { plugins: [ui, router] }, attachTo: document.body })
    await flushPromises()
    expect(jumpState.field).toBeUndefined()
    expect(document.activeElement).not.toBe(wrapper.get(`[data-field="${PROPERTY_OWNER}"] input`).element)
    expect(live(wrapper)).toBe('')
  })

  it('ignores a request for another entity, a proposed entity or another solution', async () => {
    const { wrapper } = await show({}, () => {
      selectionState.current = { kind: 'entity', entityId: SAP + 1, name: 'Other' }
      requestField({ entityId: SAP + 1, field: PROPERTY_OWNER })
    })
    expect(document.activeElement).not.toBe(wrapper.get(`[data-field="${PROPERTY_OWNER}"] input`).element)
    expect(jumpState.field).toMatchObject({ entityId: SAP + 1 })
  })

  it('shows what the log announced, politely, in a live region', async () => {
    const { wrapper } = await show()
    announceJump('Something')
    await flushPromises()
    expect(live(wrapper)).toBe('Something')
  })
})
