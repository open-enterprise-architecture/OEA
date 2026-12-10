import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import { defineComponent, h, provide } from 'vue'
import { detailsState } from '../state/entityDetails'
import { testRouter } from '../../test/router'
import EntityName, { ENTITY_DETAILS_ENABLED, PORTAL_ENTITY_LINK } from './EntityName.vue'

const mounted: VueWrapper[] = []

async function mountName(props: Record<string, unknown>, injected?: boolean, portalLink?: boolean) {
  const router = testRouter()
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

  it('links the name to the portal view of the entity where the portal provides the key', async () => {
    const wrapper = await mountName({ entityId: 7 }, false, true)
    const link = wrapper.get('[data-testid="entity-name-link"]')
    expect(link.attributes('href')).toBe('/portal/entities/7')
    expect(link.text()).toBe('SAP ERP')
    expect(wrapper.find('[data-testid="entity-name"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="entity-name-plain"]').exists()).toBe(false)
  })

  it('shows the plain name without the key, with the key set to false and for no entity or a delta', async () => {
    expect((await mountName({ entityId: 7 }, false)).find('[data-testid="entity-name-link"]').exists()).toBe(false)
    mounted.splice(0).forEach((wrapper) => wrapper.unmount())
    expect((await mountName({ entityId: 7 }, false, false)).find('[data-testid="entity-name-link"]').exists()).toBe(false)
    mounted.splice(0).forEach((wrapper) => wrapper.unmount())
    expect((await mountName({}, false, true)).find('[data-testid="entity-name-link"]').exists()).toBe(false)
    mounted.splice(0).forEach((wrapper) => wrapper.unmount())
    expect((await mountName({ deltaId: 'd1' }, false, true)).find('[data-testid="entity-name-link"]').exists()).toBe(false)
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
