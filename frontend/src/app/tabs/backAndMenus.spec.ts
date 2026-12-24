import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import { defineComponent, h, ref } from 'vue'
import { createMemoryHistory, createRouter, useRouter, type Router } from 'vue-router'
import UDropdownMenu from '@nuxt/ui/components/DropdownMenu.vue'
import UModal from '@nuxt/ui/components/Modal.vue'
import UButton from '@nuxt/ui/components/Button.vue'
import type { Me } from '../../shared/api/session'
import { clearBrowser, clearTree } from '../../shared/state/navigation'
import { useEntityDetails } from '../../shared/state/entityDetails'
import { session } from '../../shared/state/session'
import { ME_TREE_READER, navigationApi } from '../../test/navigation'
import MainWindow from '../MainWindow.vue'
import { tabsController } from './tabController'

// spec platform/work-area-tabs "Back and forward with a dialog" and design D6/D7 of us-173-work-area-tabs, task 2.6: "Back" keeps page
// and dialog while a modal dialog is open; with a menu open the menu closes and the page changes; a menu closes when its page leaves the view

const open = ref(false)
const Catalogs = defineComponent({
  setup() {
    const router = useRouter()
    return () =>
      h('div', { 'data-testid': 'catalogs-page' }, [
        h(UButton, { 'data-testid': 'open-dialog', label: 'Dialog', onClick: () => (open.value = true) }),
        h(UModal, { open: open.value, 'onUpdate:open': (value: boolean) => (open.value = value), title: 'Own dialog' }, { body: () => h('p', 'In the dialog') }),
        // a dialog that opens another page itself closes before it navigates (the details modal)
        h(UButton, { 'data-testid': 'navigate-from-dialog', label: 'Go', onClick: () => { open.value = false; void router.push('/dashboards') } }),
        h(UDropdownMenu, { items: [[{ label: 'First item' }, { label: 'Second item' }]], 'data-testid': 'menu' }, { default: () => h(UButton, { 'data-testid': 'open-menu', label: 'Menu' }) }),
      ])
  },
})
const placeholder = defineComponent({ setup: () => () => h('div') })

let router: Router
const wrappers: VueWrapper[] = []
const addresses = () => tabsController(router).state.value.tabs.map((tab) => tab.address)

async function start() {
  sessionStorage.clear()
  open.value = false
  router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/', component: placeholder },
      { path: '/catalogs', component: Catalogs, meta: { title: 'catalogs.title' } },
      { path: '/dashboards', component: placeholder, meta: { title: 'dashboards.title' } },
      { path: '/login', component: placeholder },
    ],
  })
  session.me = ME_TREE_READER as unknown as Me
  session.loaded = true
  await router.push('/catalogs')
  const wrapper = mount(MainWindow, { props: { fetchFn: navigationApi({}) }, global: { plugins: [ui, router] }, attachTo: document.body })
  wrappers.push(wrapper)
  await flushPromises()
  await router.push('/dashboards')
  await flushPromises()
  await tabsController(router).activate(tabsController(router).state.value.tabs[0]!.id)
  await flushPromises()
  return wrapper
}

afterEach(() => {
  wrappers.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
  sessionStorage.clear()
  clearBrowser()
  clearTree()
  session.me = undefined
})

describe('"Back" with an overlay', () => {
  it('keeps page and modal dialog', async () => {
    await start()
    await router.push('/dashboards')
    await flushPromises()
    const before = router.currentRoute.value.fullPath
    open.value = true
    await flushPromises()
    expect(document.querySelector('[role="dialog"]')).not.toBeNull()
    router.back()
    await flushPromises()
    expect(router.currentRoute.value.fullPath).toBe(before)
    expect(document.querySelector('[role="dialog"]')).not.toBeNull()
    expect(open.value).toBe(true)
  })

  it('keeps page and details modal, whose own navigation still opens the page', async () => {
    await start()
    await router.push('/dashboards')
    await flushPromises()
    const details = useEntityDetails()
    details.state.fetchFn = async () => new Response('{}', { status: 404, headers: { 'Content-Type': 'application/problem+json' } })
    details.open({ entityId: 12, name: 'SAP ERP' })
    await flushPromises()
    expect(document.querySelector('[role="dialog"]')).not.toBeNull()
    router.back()
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/dashboards')
    expect(details.state.stack).toHaveLength(1)
    // as the modal opens the page of a diagram: it navigates first and closes then
    await router.push('/catalogs')
    details.close()
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/catalogs')
    expect(details.state.stack).toHaveLength(0)
    details.state.fetchFn = undefined
  })

  it('goes back once the dialog is closed', async () => {
    await start()
    await router.push('/dashboards')
    await flushPromises()
    open.value = true
    await flushPromises()
    open.value = false
    await flushPromises()
    await new Promise((resolve) => setTimeout(resolve, 400))
    router.back()
    await flushPromises()
    expect(router.currentRoute.value.path).not.toBe('/dashboards')
  })

  it('a dialog that opens a page itself closes and the page changes', async () => {
    const wrapper = await start()
    open.value = true
    await flushPromises()
    document.querySelector<HTMLElement>('[data-testid="navigate-from-dialog"]')?.click()
    await flushPromises()
    expect(open.value).toBe(false)
    expect(router.currentRoute.value.path).toBe('/dashboards')
    expect(addresses()).toContain('/dashboards')
    void wrapper
  })

  it('with a menu open: the menu closes and the page changes', async () => {
    await start()
    await router.push('/dashboards')
    await flushPromises()
    await tabsController(router).activate(tabsController(router).state.value.tabs[0]!.id)
    await flushPromises()
    const trigger = document.querySelector<HTMLElement>('[data-testid="open-menu"]')!
    trigger.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true, button: 0, pointerType: 'mouse' }))
    trigger.click()
    await flushPromises()
    await new Promise((resolve) => setTimeout(resolve, 50))
    expect(document.querySelector('[role="menu"]')).not.toBeNull()
    router.back()
    await flushPromises()
    await new Promise((resolve) => setTimeout(resolve, 400))
    expect(router.currentRoute.value.path).not.toBe('/catalogs')
    expect(document.querySelector('[role="menu"][data-state="open"]')).toBeNull()
  })
})

describe('a menu of a page that leaves the view', () => {
  it('closes when another tab is chosen', async () => {
    await start()
    const trigger = document.querySelector<HTMLElement>('[data-testid="open-menu"]')!
    trigger.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true, button: 0, pointerType: 'mouse' }))
    trigger.click()
    await flushPromises()
    await new Promise((resolve) => setTimeout(resolve, 50))
    expect(document.querySelector('[role="menu"]')).not.toBeNull()
    const tabs = tabsController(router).state.value.tabs
    await tabsController(router).activate(tabs[1]!.id)
    await flushPromises()
    await new Promise((resolve) => setTimeout(resolve, 400))
    expect(document.querySelector('[role="menu"][data-state="open"]')).toBeNull()
  })
})
