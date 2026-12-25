import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import { defineComponent, h, provide } from 'vue'
import { detailsState } from '../state/entityDetails'
import { clearSelection, selectionState } from '../state/selection'
import { session } from '../state/session'
import { testRouter } from '../../test/router'
import EntityName, { ENTITY_DETAILS_ENABLED, PORTAL_ENTITY_LINK } from './EntityName.vue'

const mounted: VueWrapper[] = []
let router: ReturnType<typeof testRouter>

async function mountName(props: Record<string, unknown>, injected?: boolean, portalLink?: boolean) {
  router = testRouter()
  await router.push('/')
  const Host = defineComponent({
    setup() {
      if (injected !== undefined) provide(ENTITY_DETAILS_ENABLED, injected)
      if (portalLink !== undefined) provide(PORTAL_ENTITY_LINK, portalLink)
      return () => h(EntityName, { name: 'SAP ERP', ...props })
    },
  })
  const wrapper = mount(Host, { global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  return wrapper
}

const menu = () => [...document.querySelectorAll('[role="menuitem"]')].map((item) => item.textContent?.trim())

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
  detailsState.stack = []
})

describe('EntityName', () => {
  it('shows the plain name where the portal turns the menu off, and for no entity', async () => {
    const portal = await mountName({ entityId: 1 }, false)
    expect(portal.find('[data-testid="entity-name"]').exists()).toBe(false)
    expect(portal.text()).toBe('SAP ERP')
    portal.get('[data-testid="entity-name-plain"]').element.dispatchEvent(new MouseEvent('contextmenu', { bubbles: true, cancelable: true }))
    await flushPromises()
    expect(menu()).toEqual([])
    mounted.splice(0).forEach((wrapper) => wrapper.unmount())
    expect((await mountName({ entityId: 1, details: false })).find('[data-testid="entity-name"]').exists()).toBe(false)
    expect((await mountName({})).find('[data-testid="entity-name"]').exists()).toBe(false)
  })

  // spec portal/portal-main-window "Select and open in the portal" (US-175, design D5 of us-175-portal-frame)
  it('makes the name a control where the portal provides the key: a link of the portal is no link any more', async () => {
    const wrapper = await mountName({ entityId: 7 }, false, true)
    const name = wrapper.get('[data-testid="entity-name"]')
    expect(name.text()).toBe('SAP ERP')
    expect(name.attributes('role')).toBe('button')
    expect(name.attributes('tabindex')).toBe('0')
    expect(name.attributes('href')).toBeUndefined()
    expect(wrapper.find('[data-testid="entity-name-link"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="entity-name-plain"]').exists()).toBe(false)
  })

  it('selects with a click and with Space and keeps the page, in the portal', async () => {
    clearSelection()
    const wrapper = await mountName({ entityId: 7 }, false, true)
    const name = wrapper.get('[data-testid="entity-name"]')
    await name.trigger('click')
    expect(selectionState.current).toMatchObject({ kind: 'entity', entityId: 7, name: 'SAP ERP' })
    expect(name.attributes('aria-current')).toBe('true')
    expect(router.currentRoute.value.fullPath).toBe('/')
    clearSelection()
    await name.trigger('keydown', { key: ' ' })
    expect(selectionState.current).toMatchObject({ kind: 'entity', entityId: 7 })
    expect(router.currentRoute.value.fullPath).toBe('/')
  })

  it.each([
    ['a double click', (name: ReturnType<VueWrapper['get']>) => name.trigger('dblclick')],
    ['Enter', (name: ReturnType<VueWrapper['get']>) => name.trigger('keydown', { key: 'Enter' })],
  ])('opens the portal view with the overview, without a page to go back to, with %s', async (_label, act) => {
    clearSelection()
    const wrapper = await mountName({ entityId: 7 }, false, true)
    await act(wrapper.get('[data-testid="entity-name"]'))
    await flushPromises()
    expect(router.currentRoute.value.fullPath).toBe('/portal/entities/7')
    expect(selectionState.current).toMatchObject({ kind: 'entity', entityId: 7 })
  })

  it('opens the portal view and not the history for a person with entity:read on a portal page', async () => {
    session.me = { permissions: [{ permission: 'entity:read' }, { permission: 'portal:read' }] } as unknown as typeof session.me
    const wrapper = await mountName({ entityId: 7 }, false, true)
    await wrapper.get('[data-testid="entity-name"]').trigger('dblclick')
    await flushPromises()
    expect(router.currentRoute.value.fullPath).toBe('/portal/entities/7')
    session.me = undefined
  })

  it('opens no menu on a right click, Shift+F10 or the context menu key in the portal', async () => {
    const wrapper = await mountName({ entityId: 7 }, false, true)
    const name = wrapper.get('[data-testid="entity-name"]')
    name.element.dispatchEvent(new MouseEvent('contextmenu', { bubbles: true, cancelable: true, clientX: 1, clientY: 1 }))
    await name.trigger('keydown', { key: 'F10', shiftKey: true })
    await name.trigger('keydown', { key: 'ContextMenu' })
    await flushPromises()
    expect(menu()).toEqual([])
    expect(document.body.textContent).not.toContain('Show details')
    expect(document.body.textContent).not.toContain('Show lineage')
  })

  it('takes no control where the slot is the control (focusable false) in the portal', async () => {
    const wrapper = await mountName({ entityId: 7, focusable: false }, false, true)
    const name = wrapper.get('[data-testid="entity-name"]')
    expect(name.attributes('role')).toBeUndefined()
    expect(name.attributes('tabindex')).toBeUndefined()
    await name.trigger('click')
    await name.trigger('dblclick')
    expect(router.currentRoute.value.fullPath).toBe('/')
  })

  it('shows the plain name without the key, with the key set to false and for no entity or a delta', async () => {
    // the plain name has no control: only the name of the portal key and of the client is one
    expect((await mountName({ entityId: 7 }, false)).find('[data-testid="entity-name"]').exists()).toBe(false)
    mounted.splice(0).forEach((wrapper) => wrapper.unmount())
    expect((await mountName({ entityId: 7 }, false, false)).find('[data-testid="entity-name"]').exists()).toBe(false)
    mounted.splice(0).forEach((wrapper) => wrapper.unmount())
    expect((await mountName({}, false, true)).find('[data-testid="entity-name"]').exists()).toBe(false)
    mounted.splice(0).forEach((wrapper) => wrapper.unmount())
    expect((await mountName({ deltaId: 'd1' }, false, true)).find('[data-testid="entity-name"]').exists()).toBe(false)
    mounted.splice(0).forEach((wrapper) => wrapper.unmount())
    // without any key the menu stays as before
    expect((await mountName({ entityId: 7 })).find('[data-testid="entity-name"]').exists()).toBe(true)
  })

  it('offers the extra entries of the caller after "Show details" and "Show lineage"', async () => {
    let chosen = false
    const wrapper = await mountName({ entityId: 1, extra: [{ label: 'Show lineage from here', onSelect: () => (chosen = true) }] })
    wrapper.get('[data-testid="entity-name"]').element.dispatchEvent(new MouseEvent('contextmenu', { bubbles: true, cancelable: true, clientX: 1, clientY: 1 }))
    await flushPromises()
    expect(menu()).toEqual(['Show details', 'Show lineage', 'Show lineage from here'])
    const entry = [...document.querySelectorAll<HTMLElement>('[role="menuitem"]')].at(-1)!
    entry.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true, button: 0 }))
    entry.click()
    expect(chosen).toBe(true)
  })

  it('leaves "Show lineage" out where the page has its own entry', async () => {
    const wrapper = await mountName({ entityId: 1, lineage: false })
    wrapper.get('[data-testid="entity-name"]').element.dispatchEvent(new MouseEvent('contextmenu', { bubbles: true, cancelable: true, clientX: 1, clientY: 1 }))
    await flushPromises()
    expect(menu()).toEqual(['Show details'])
  })

  it('is focusable itself unless the slot holds a link', async () => {
    expect((await mountName({ entityId: 1 })).get('[data-testid="entity-name"]').attributes('tabindex')).toBe('0')
    mounted.splice(0).forEach((wrapper) => wrapper.unmount())
    expect((await mountName({ entityId: 1, focusable: false })).get('[data-testid="entity-name"]').attributes('tabindex')).toBeUndefined()
  })
})
