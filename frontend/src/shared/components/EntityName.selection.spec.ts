import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { defineComponent, h, provide } from 'vue'
import { testRouter } from '../../test/router'
import { detailsState } from '../state/entityDetails'
import { clearSelection, selectionState } from '../state/selection'
import EntityName, { ENTITY_DETAILS_ENABLED, SELECT_ON_CLICK } from './EntityName.vue'

// Selecting and opening (US-170 AC2, AC7; design D4 of us-170-main-window)

const mounted: VueWrapper[] = []

async function mountName(props: Record<string, unknown>, options: { select?: boolean; details?: boolean; slot?: () => unknown } = {}) {
  const router = testRouter()
  await router.push('/catalogs/7?page=3')
  const Host = defineComponent({
    setup() {
      if (options.select !== undefined) provide(SELECT_ON_CLICK, options.select)
      if (options.details !== undefined) provide(ENTITY_DETAILS_ENABLED, options.details)
      return () => h(EntityName, { name: 'SAP ERP', entityId: 5, ...props }, options.slot ? { default: options.slot } : undefined)
    },
  })
  const wrapper = mount(Host, { global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  return { wrapper, router, name: wrapper.get('[data-testid="entity-name"]') }
}

beforeEach(() => clearSelection())
afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
  detailsState.stack = []
})

describe('EntityName selects and opens', () => {
  it('selects with a click and keeps the page', async () => {
    const { name, router } = await mountName({})
    await name.trigger('click')
    expect(selectionState.current).toEqual({ kind: 'entity', entityId: 5, name: 'SAP ERP' })
    expect(router.currentRoute.value.fullPath).toBe('/catalogs/7?page=3')
    expect(name.attributes('aria-current')).toBe('true')
    expect(name.attributes('role')).toBe('button')
  })

  it('selects with Space without scrolling', async () => {
    const { name } = await mountName({})
    const event = new KeyboardEvent('keydown', { key: ' ', bubbles: true, cancelable: true })
    name.element.dispatchEvent(event)
    expect(event.defaultPrevented).toBe(true)
    expect(selectionState.current).toMatchObject({ entityId: 5 })
  })

  it('opens the change history with a double click, selects it, and passes the page as "from"', async () => {
    const { name, router } = await mountName({})
    await name.trigger('click')
    await name.trigger('dblclick')
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/entities/5/history')
    expect(router.currentRoute.value.query.from).toBe('/catalogs/7?page=3')
    expect(selectionState.current).toMatchObject({ entityId: 5 })
    expect(detailsState.stack).toEqual([])
  })

  it('opens with Enter and selects without a click before', async () => {
    const { name, router } = await mountName({})
    await name.trigger('keydown', { key: 'Enter' })
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/entities/5/history')
    expect(selectionState.current).toMatchObject({ entityId: 5 })
  })

  it('opens once for a double click and does not open the context menu', async () => {
    const { name, router } = await mountName({})
    const before = router.currentRoute.value.fullPath
    await name.trigger('click')
    await name.trigger('click')
    await name.trigger('dblclick')
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/entities/5/history')
    expect(router.currentRoute.value.fullPath).not.toBe(before)
    expect(document.querySelector('[role="menu"]')).toBeNull()
  })

  it('reads nothing for a second click on the name shown: the selection stays the same object', async () => {
    const { name } = await mountName({})
    await name.trigger('click')
    const first = selectionState.current
    await name.trigger('click')
    expect(selectionState.current).toBe(first)
  })

  it('does not select with a right click, and a right click does not open', async () => {
    const { name, router } = await mountName({})
    await name.trigger('click', { button: 2 })
    await name.trigger('contextmenu')
    expect(selectionState.current).toBeUndefined()
    expect(router.currentRoute.value.path).toBe('/catalogs/7')
  })

  it('does not select on a click on a control inside the name', async () => {
    const { wrapper } = await mountName({}, { slot: () => h('button', { 'data-testid': 'inner' }, 'Action') })
    await wrapper.get('[data-testid="inner"]').trigger('click')
    expect(selectionState.current).toBeUndefined()
    await wrapper.get('[data-testid="inner"]').trigger('dblclick')
    expect(wrapper.vm.$router.currentRoute.value.path).toBe('/catalogs/7')
  })

  it('selects in a solution by its state and opens the history of a proposed entity by its delta', async () => {
    const { name, router } = await mountName({ entityId: undefined, deltaId: 'delta-1', solution: { id: 's1', name: 'CRM Migration' } })
    await name.trigger('click')
    expect(selectionState.current).toEqual({ kind: 'entity', deltaId: 'delta-1', name: 'SAP ERP', solution: { id: 's1', name: 'CRM Migration' } })
    await name.trigger('dblclick')
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/solutions/s1/deltas/delta-1/history')
  })

  it('opens the repository history of an entity of a solution and keeps the state of the solution selected', async () => {
    const { name, router } = await mountName({ solution: { id: 's1', name: 'CRM Migration' } })
    await name.trigger('dblclick')
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/entities/5/history')
    expect(selectionState.current).toMatchObject({ entityId: 5, solution: { id: 's1' } })
  })

  it('does not select where the name sits in the properties panel, but opens', async () => {
    const { name, router } = await mountName({}, { select: false })
    await name.trigger('click')
    expect(selectionState.current).toBeUndefined()
    await name.trigger('keydown', { key: ' ' })
    expect(selectionState.current).toBeUndefined()
    await name.trigger('dblclick')
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/entities/5/history')
  })

  it('handles no click or key where the slot is the control (focusable false)', async () => {
    const { name, router } = await mountName({ focusable: false })
    await name.trigger('click')
    await name.trigger('dblclick')
    await name.trigger('keydown', { key: 'Enter' })
    expect(selectionState.current).toBeUndefined()
    expect(router.currentRoute.value.path).toBe('/catalogs/7')
    expect(name.attributes('role')).toBeUndefined()
  })

  it('selects nothing where the portal turns the details off', async () => {
    const router = testRouter()
    await router.push('/')
    const Host = defineComponent({
      setup() {
        provide(ENTITY_DETAILS_ENABLED, false)
        return () => h(EntityName, { name: 'SAP ERP', entityId: 5 })
      },
    })
    const wrapper = mount(Host, { global: { plugins: [ui, router] }, attachTo: document.body })
    mounted.push(wrapper)
    const plain = wrapper.get('[data-testid="entity-name-plain"]')
    await plain.trigger('click')
    await plain.trigger('dblclick')
    expect(selectionState.current).toBeUndefined()
    expect(router.currentRoute.value.path).toBe('/')
  })

  it('marks only the selected name', async () => {
    const { wrapper } = await mountName({})
    selectionState.current = { kind: 'entity', entityId: 9, name: 'Other' }
    await flushPromises()
    expect(wrapper.get('[data-testid="entity-name"]').attributes('aria-current')).toBeUndefined()
  })
})
