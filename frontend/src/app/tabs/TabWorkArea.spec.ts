import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, reactive } from 'vue'
import { createMemoryHistory, createRouter, type Router } from 'vue-router'
import type { Me } from '../../shared/api/session'
import { clearBrowser, clearTree } from '../../shared/state/navigation'
import { clearSelection } from '../../shared/state/selection'
import { closeOverlay, measureWindow, setCollapsed, setWidth } from '../../shared/layout/panelLayout'
import { session } from '../../shared/state/session'
import { useUnsavedInputs } from '../../shared/workspace/unsaved'
import { ME_TREE_READER, navigationApi } from '../../test/navigation'
import MainWindow from '../MainWindow.vue'
import { tabsController } from './tabController'
import { TABS_STORAGE_KEY } from './tabStorage'

// spec platform/work-area-tabs; tasks 1.3, 1.4, 3.1 to 3.3 of us-173-work-area-tabs

const mounts: string[] = []
/** the inputs the test pages report as unsaved, by path */
const unsaved = reactive<Record<string, boolean>>({})
const saves: string[] = []
let saveResult = true

const TITLES: Record<string, string> = { '/portal': 'portal.title', '/catalogs': 'catalogs.title', '/dashboards': 'dashboards.title', '/diagrams': 'diagrams.title', '/solutions': 'solutions.title' }

function page(path: string) {
  return defineComponent({
    setup() {
      mounts.push(path)
      useUnsavedInputs({ dirty: () => unsaved[path] === true, names: () => [`input of ${path}`], save: () => (saves.push(path), saveResult) })
      return () => h('div', { 'data-testid': `content-${path}` }, path)
    },
  })
}

const PATHS = ['/', '/portal', '/portal/x', '/catalogs', '/dashboards', '/diagrams', '/solutions', '/plateaus', '/lineage', '/admin/roles', '/admin/settings', '/admin/override-roles', '/admin/approval-requests', '/entities/deleted']
const wrappers: VueWrapper[] = []
let router: Router

function setWindowWork(width: number) {
  // the work area is the window less the two panels at their default widths
  Object.defineProperty(window, 'innerWidth', { value: width + 288 + 320, configurable: true, writable: true })
  window.dispatchEvent(new Event('resize'))
  measureWindow()
}

async function start(path = '/catalogs') {
  router = createRouter({ history: createMemoryHistory(), routes: [...PATHS.map((p) => ({ path: p, component: page(p), meta: { title: TITLES[p] ?? 'tabs.route.start' } })), { path: '/login', component: page('/login'), meta: { title: 'tabs.route.login' } }] })
  session.me = ME_TREE_READER as unknown as Me
  session.loaded = true
  await router.push(path)
  const wrapper = mount(MainWindow, { props: { fetchFn: navigationApi({}) }, global: { plugins: [ui, router] }, attachTo: document.body })
  wrappers.push(wrapper)
  await flushPromises()
  return wrapper
}

async function openAll(paths: string[]) {
  for (const path of paths) {
    await router.push(path)
    await flushPromises()
  }
}

const tabs = (wrapper: VueWrapper) => wrapper.findAll('[data-tab-bar] [role="tab"]')
const active = (wrapper: VueWrapper) => wrapper.findAll('[data-tab-bar] [role="tab"][aria-selected="true"]').map((entry) => entry.attributes('title'))
const pages = (wrapper: VueWrapper) => wrapper.findAll('[data-tab-page]')
const inView = (wrapper: VueWrapper) => pages(wrapper).filter((entry) => entry.attributes('data-in-view') === 'true')

const dialog = () => document.body.querySelector<HTMLElement>('[data-testid="unsaved-inputs"]')
const click = async (id: string) => {
  document.body.querySelector<HTMLButtonElement>(`[data-testid="${id}"]`)!.click()
  await flushPromises()
}

beforeEach(() => {
  localStorage.clear()
  sessionStorage.clear()
  clearTree()
  clearBrowser()
  clearSelection()
  setWidth('explorer', 288)
  setWidth('properties', 320)
  setCollapsed('explorer', false)
  setCollapsed('properties', false)
  closeOverlay()
  mounts.length = 0
  saves.length = 0
  saveResult = true
  Object.keys(unsaved).forEach((key) => delete unsaved[key])
  setWindowWork(1000)
})

afterEach(() => {
  wrappers.splice(0).forEach((wrapper) => {
    tabsController(router).dispose()
    wrapper.unmount()
  })
  document.body.innerHTML = ''
  session.me = undefined
  session.loaded = false
})

describe('the tab bar (D3)', () => {
  it('is a tablist named "Open pages" with the page as the tabpanel of each tab', async () => {
    const wrapper = await start()
    await openAll(['/dashboards'])
    const list = wrapper.get('[data-tab-bar] [role="tablist"]')
    expect(list.attributes('aria-label')).toBe('Open pages')
    const selected = tabs(wrapper).find((entry) => entry.attributes('aria-selected') === 'true')!
    const panel = wrapper.get(`#${selected.attributes('aria-controls')}`)
    expect(panel.attributes('role')).toBe('tabpanel')
    expect(panel.attributes('aria-labelledby')).toBe(selected.attributes('id'))
    // roving tabindex: only one tab is in the tab order
    expect(tabs(wrapper).filter((entry) => entry.attributes('tabindex') === '0')).toHaveLength(1)
  })

  it('shows one tab for the start page and never a close button for it', async () => {
    const wrapper = await start('/')
    expect(tabs(wrapper)).toHaveLength(1)
    expect(wrapper.find('[data-testid^="tab-close-"]').exists()).toBe(false)
    await tabs(wrapper)[0]!.trigger('keydown', { key: 'Delete' })
    await flushPromises()
    expect(tabs(wrapper)).toHaveLength(1)
  })

  it('moves the focus with the arrow keys, Home and End, and activates with Enter and Space only', async () => {
    const wrapper = await start('/catalogs')
    await openAll(['/dashboards', '/diagrams'])
    const [first, second, third] = tabs(wrapper)
    await first!.trigger('focus')
    await first!.trigger('keydown', { key: 'ArrowRight' })
    await flushPromises()
    expect(document.activeElement).toBe(second!.element)
    // moving the focus activates nothing
    expect(active(wrapper)).toEqual(['Diagrams'])
    expect(router.currentRoute.value.path).toBe('/diagrams')
    await second!.trigger('keydown', { key: 'End' })
    await flushPromises()
    expect(document.activeElement).toBe(third!.element)
    await third!.trigger('keydown', { key: 'ArrowRight' })
    await flushPromises()
    expect(document.activeElement).toBe(first!.element)
    await first!.trigger('keydown', { key: 'ArrowLeft' })
    await flushPromises()
    expect(document.activeElement).toBe(third!.element)
    await third!.trigger('keydown', { key: 'Home' })
    await flushPromises()
    expect(document.activeElement).toBe(first!.element)
    await first!.trigger('keydown', { key: 'Enter' })
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/catalogs')
    await second!.trigger('keydown', { key: ' ' })
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/dashboards')
    await third!.trigger('keydown', { key: 'a' })
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/dashboards')
  })

  it.each([
    ['the first', 0],
    ['a middle', 1],
    ['the last', 2],
  ])('puts the focus on the tab that becomes active after Delete on %s tab', async (_name, index) => {
    const wrapper = await start('/catalogs')
    await openAll(['/dashboards', '/diagrams'])
    // the tab to close is the active one, the one used last before it follows
    const target = tabs(wrapper)[index]!
    await target.trigger('keydown', { key: 'Enter' })
    await flushPromises()
    ;(target.element as HTMLElement).focus()
    await target.trigger('keydown', { key: 'Delete' })
    await flushPromises()
    expect(tabs(wrapper)).toHaveLength(2)
    const focused = document.activeElement as HTMLElement
    expect(focused.getAttribute('role')).toBe('tab')
    expect(focused.getAttribute('aria-selected')).toBe('true')
    const selected = tabsController(router).state.value.tabs.find((entry) => `tab-${entry.id}` === focused.id)!
    expect(router.currentRoute.value.path).toBe(selected.address)
  })

  it('closes with the middle mouse button and with the close button, not with the left button on the title', async () => {
    const wrapper = await start('/catalogs')
    await openAll(['/dashboards', '/diagrams'])
    await tabs(wrapper)[0]!.trigger('auxclick', { button: 1 })
    await flushPromises()
    expect(tabs(wrapper)).toHaveLength(2)
    await tabs(wrapper)[0]!.trigger('auxclick', { button: 0 })
    await flushPromises()
    expect(tabs(wrapper)).toHaveLength(2)
    await wrapper.get('[data-testid^="tab-close-"]').trigger('click')
    await flushPromises()
    expect(tabs(wrapper)).toHaveLength(1)
  })

  it('has a search field in the list of open pages from 10 tabs on, and none at 9', async () => {
    const wrapper = await start(PATHS[1]!)
    await openAll(PATHS.slice(2, 9))
    expect(tabs(wrapper)).toHaveLength(8)
    await wrapper.get('[data-testid="tab-list"]').trigger('click')
    await flushPromises()
    expect(document.body.querySelector('[data-testid="tab-list-search"]')).toBeNull()
    await wrapper.get('[data-testid="tab-list"]').trigger('click')
    await openAll([PATHS[9]!])
    expect(tabs(wrapper)).toHaveLength(9)
    await openAll([PATHS[10]!])
    expect(tabs(wrapper)).toHaveLength(10)
    await wrapper.get('[data-testid="tab-list"]').trigger('click')
    await flushPromises()
    expect(document.body.querySelector('[data-testid="tab-list-search"]')).not.toBeNull()
  })
})

describe('pages in the background (D1)', () => {
  it('mounts only what is in view, keeps the page mounted and hidden, and never mounts it again', async () => {
    const wrapper = await start('/catalogs')
    await openAll(['/dashboards', '/catalogs', '/dashboards'])
    expect(mounts).toEqual(['/catalogs', '/dashboards'])
    const hidden = pages(wrapper).find((entry) => entry.attributes('data-in-view') === 'false')!
    expect(hidden.attributes('inert')).toBeDefined()
    expect(hidden.attributes('aria-hidden')).toBe('true')
    expect(hidden.classes()).toContain('invisible')
    expect(hidden.attributes('style')).toContain('content-visibility: hidden')
    expect(inView(wrapper)).toHaveLength(1)
    expect(inView(wrapper)[0]!.attributes('inert')).toBeUndefined()
  })

  it('does not ask when changing tabs and marks the tab with unsaved inputs', async () => {
    const wrapper = await start('/catalogs')
    unsaved['/catalogs'] = true
    await openAll(['/dashboards'])
    expect(wrapper.find('[data-testid="unsaved-inputs"]').exists()).toBe(false)
    expect(document.body.querySelector('[data-testid="unsaved-inputs"]')).toBeNull()
    const mark = wrapper.get('[role="img"][aria-label="unsaved inputs"]')
    expect(mark.element).toBeTruthy()
    unsaved['/catalogs'] = false
    await flushPromises()
    expect(wrapper.find('[role="img"][aria-label="unsaved inputs"]').exists()).toBe(false)
  })
})

describe('unsaved inputs (D6)', () => {
  it('closes a tab without inputs at once', async () => {
    const wrapper = await start('/catalogs')
    await openAll(['/dashboards'])
    await tabs(wrapper)[0]!.trigger('keydown', { key: 'Delete' })
    await flushPromises()
    expect(dialog()).toBeNull()
    expect(tabs(wrapper)).toHaveLength(1)
  })

  it('asks with the names, and "Stay" keeps tab and input', async () => {
    const wrapper = await start('/catalogs')
    await openAll(['/dashboards'])
    unsaved['/catalogs'] = true
    await tabs(wrapper)[0]!.trigger('keydown', { key: 'Delete' })
    await flushPromises()
    expect(dialog()?.textContent).toContain('input of /catalogs')
    await click('unsaved-stay')
    expect(tabs(wrapper)).toHaveLength(2)
    expect(saves).toEqual([])
  })

  it('"Discard" closes, and "Save" saves and then closes', async () => {
    const wrapper = await start('/catalogs')
    await openAll(['/dashboards', '/diagrams'])
    unsaved['/catalogs'] = true
    unsaved['/dashboards'] = true
    await tabs(wrapper)[0]!.trigger('keydown', { key: 'Delete' })
    await flushPromises()
    await click('unsaved-discard')
    expect(tabs(wrapper)).toHaveLength(2)
    expect(saves).toEqual([])
    await tabs(wrapper)[0]!.trigger('keydown', { key: 'Delete' })
    await flushPromises()
    await click('unsaved-save')
    expect(saves).toEqual(['/dashboards'])
    expect(tabs(wrapper)).toHaveLength(1)
  })

  it('keeps the tab when the save fails', async () => {
    const wrapper = await start('/catalogs')
    await openAll(['/dashboards'])
    unsaved['/catalogs'] = true
    saveResult = false
    await tabs(wrapper)[0]!.trigger('keydown', { key: 'Delete' })
    await flushPromises()
    await click('unsaved-save')
    expect(saves).toEqual(['/catalogs'])
    expect(tabs(wrapper)).toHaveLength(2)
  })

  it('"Close others" closes the clean ones and asks for the dirty one', async () => {
    const wrapper = await start('/catalogs')
    await openAll(['/dashboards', '/diagrams', '/solutions'])
    unsaved['/dashboards'] = true
    const controller = tabsController(router)
    const keep = controller.state.value.tabs.find((entry) => entry.address === '/solutions')!.id
    const done = controller.closeOthers(keep)
    await flushPromises()
    expect(tabs(wrapper)).toHaveLength(2)
    expect(dialog()?.textContent).toContain('input of /dashboards')
    await click('unsaved-stay')
    await done
    expect(tabs(wrapper).map((entry) => entry.attributes('title'))).toEqual(['Dashboards', 'Solutions'])
  })

  it.each([[true, true], [false, false]])('closing the browser tab asks when an input is unsaved: %s -> prevented %s', async (dirty, prevented) => {
    await start('/catalogs')
    await openAll(['/dashboards'])
    unsaved['/dashboards'] = dirty
    const event = new Event('beforeunload', { cancelable: true })
    window.dispatchEvent(event)
    expect(event.defaultPrevented).toBe(prevented)
  })

  it('asks before a logout through confirmInputsLost, and only about tabs with inputs', async () => {
    const { confirmInputsLost } = await import('../../shared/workspace/unsaved')
    await start('/catalogs')
    await openAll(['/dashboards'])
    await expect(confirmInputsLost()).resolves.toBe(true)
    unsaved['/catalogs'] = true
    const answer = confirmInputsLost()
    await flushPromises()
    expect(dialog()?.textContent).toContain('input of /catalogs')
    await click('unsaved-stay')
    await expect(answer).resolves.toBe(false)
    const again = confirmInputsLost()
    await flushPromises()
    await click('unsaved-discard')
    await expect(again).resolves.toBe(true)
  })
})

describe('logout with a later "Cancel" (D6, US-164)', () => {
  it('keeps the tab and its input after "Discard" when the logout does not go ahead, and forgets them when it does', async () => {
    const { confirmInputsLost, announceLoggedOut } = await import('../../shared/workspace/unsaved')
    await start('/catalogs')
    await openAll(['/dashboards'])
    unsaved['/dashboards'] = true
    const answer = confirmInputsLost()
    await flushPromises()
    await click('unsaved-discard')
    await expect(answer).resolves.toBe(true)
    // the next question (changes kept offline) is answered with "Cancel": the logout does not go ahead, nothing was discarded
    expect(tabsController(router).state.value.tabs.map((entry) => entry.address)).toEqual(['/catalogs', '/dashboards'])
    expect(unsaved['/dashboards']).toBe(true)
    expect(tabsController(router).isDirty(tabsController(router).state.value.tabs[1]!.id)).toBe(true)
    // a logout that goes ahead forgets the tabs
    announceLoggedOut()
    await flushPromises()
    expect(tabsController(router).state.value.tabs).toHaveLength(0)
  })
})

describe('two sides (D5)', () => {
  const move = (_wrapper: VueWrapper, title: string) => tabsController(router).move(tabsController(router).state.value.tabs.find((entry) => entry.address === title)!.id, 1)

  it.each([
    [719, 1],
    [720, 2],
  ])('a work area of %d px shows %d bar(s), the inputs unchanged', async (width, bars) => {
    const wrapper = await start('/catalogs')
    await openAll(['/dashboards'])
    unsaved['/dashboards'] = true
    move(wrapper, '/dashboards')
    await flushPromises()
    setWindowWork(width)
    await flushPromises()
    expect(wrapper.findAll('[data-tab-bar] [role="tablist"]')).toHaveLength(bars)
    expect(unsaved['/dashboards']).toBe(true)
    expect(mounts).toEqual(['/catalogs', '/dashboards'])
  })

  it('draws the border between the sides at rest and marks the active side in its bar by more than color', async () => {
    const wrapper = await start('/catalogs')
    expect(wrapper.find('[data-testid="tab-side-border"]').exists()).toBe(false)
    expect(wrapper.find('[data-side-active]').exists()).toBe(false)
    await openAll(['/dashboards'])
    move(wrapper, '/dashboards')
    await flushPromises()
    const border = wrapper.get('[data-testid="tab-side-border"]')
    expect(border.classes()).toEqual(expect.arrayContaining(['w-px', 'bg-accented']))
    expect(border.classes()).not.toContain('opacity-0')
    const active = () => wrapper.findAll('[data-tab-bar]').map((bar) => bar.attributes('data-side-active') === 'true')
    expect(active().filter(Boolean)).toHaveLength(1)
    // the selected tab of the active side is underlined (a shape, not a color); the other side's selected tab is not
    const underlined = () => wrapper.findAll('[data-tab-bar] [role="tab"][aria-selected="true"]').map((tab) => tab.classes().includes('underline'))
    expect(underlined().filter(Boolean)).toHaveLength(1)
    // another side becomes the active one with a click in it
    const before = active()
    await wrapper.findAll('[data-tab-bar] [role="tab"]')[before[0] ? 1 : 0]!.trigger('pointerdown')
    await flushPromises()
    expect(active()).toEqual(before.map((value) => !value))
    expect(underlined().filter(Boolean)).toHaveLength(1)
  })

  it('shows both sides, names the bars, and brings them back as they were after a narrow phase, mounting nothing again', async () => {
    const wrapper = await start('/catalogs')
    await openAll(['/dashboards'])
    move(wrapper, '/dashboards')
    await flushPromises()
    expect(wrapper.findAll('[data-tab-bar] [role="tablist"]').map((entry) => entry.attributes('aria-label'))).toEqual(['Open pages, left', 'Open pages, right'])
    expect(inView(wrapper)).toHaveLength(2)
    tabsController(router).setRatio(0.4)
    setWindowWork(500)
    await flushPromises()
    expect(wrapper.findAll('[data-tab-bar] [role="tablist"]')).toHaveLength(1)
    expect(tabs(wrapper)).toHaveLength(2)
    expect(inView(wrapper)).toHaveLength(1)
    setWindowWork(1000)
    await flushPromises()
    expect(wrapper.findAll('[data-tab-bar] [role="tablist"]')).toHaveLength(2)
    expect(tabsController(router).state.value.ratio).toBe(0.4)
    expect(mounts).toEqual(['/catalogs', '/dashboards'])
  })

  it('a side without tabs disappears and "Move to the side" is disabled with one tab', async () => {
    const wrapper = await start('/catalogs')
    await openAll(['/dashboards'])
    const controller = tabsController(router)
    move(wrapper, '/dashboards')
    await flushPromises()
    controller.move(controller.state.value.tabs.find((entry) => entry.address === '/dashboards')!.id, 0)
    await flushPromises()
    expect(wrapper.findAll('[data-tab-bar] [role="tablist"]')).toHaveLength(1)
    await controller.close(controller.state.value.tabs[1]!.id)
    const before = controller.state.value
    controller.move(controller.state.value.tabs[0]!.id, 1)
    expect(controller.state.value).toBe(before)
  })

  it('makes the side active by a click and follows with the address, without a history entry', async () => {
    const wrapper = await start('/catalogs')
    await openAll(['/dashboards'])
    move(wrapper, '/dashboards')
    await flushPromises()
    const history = router.options.history
    const push = vi.spyOn(history, 'push')
    await wrapper.get('[data-testid="tab-page-t1"]').trigger('pointerdown')
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/catalogs')
    expect(push).not.toHaveBeenCalled()
    await wrapper.get('[data-testid="tab-page-t2"]').trigger('pointerdown')
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/dashboards')
    expect(push).not.toHaveBeenCalled()
    // pages opened go to the active side
    await router.push('/diagrams')
    await flushPromises()
    expect(tabsController(router).state.value.tabs.find((entry) => entry.address === '/diagrams')?.side).toBe(1)
  })

  describe('the border', () => {
    const edge = (wrapper: VueWrapper) => wrapper.get('[data-testid="resizer-sides"]')
    const key = async (wrapper: VueWrapper, name: string) => {
      await edge(wrapper).trigger('keydown', { key: name })
      await flushPromises()
    }
    const left = (wrapper: VueWrapper) => Number(edge(wrapper).attributes('aria-valuenow'))

    it('moves by 16 px, to the limits with Home and End, and to the middle by a double click', async () => {
      const wrapper = await start('/catalogs')
      await openAll(['/dashboards'])
      move(wrapper, '/dashboards')
      await flushPromises()
      expect(left(wrapper)).toBe(500)
      await key(wrapper, 'ArrowRight')
      expect(left(wrapper)).toBe(516)
      await key(wrapper, 'ArrowLeft')
      await key(wrapper, 'ArrowLeft')
      expect(left(wrapper)).toBe(484)
      await key(wrapper, 'Home')
      expect(left(wrapper)).toBe(360)
      await key(wrapper, 'End')
      expect(left(wrapper)).toBe(640)
      await edge(wrapper).trigger('dblclick')
      await flushPromises()
      expect(left(wrapper)).toBe(500)
    })

    it('takes a side of 360 px and refuses 359 px, on both sides', async () => {
      const wrapper = await start('/catalogs')
      await openAll(['/dashboards'])
      move(wrapper, '/dashboards')
      await flushPromises()
      const controller = tabsController(router)
      const width = () => Number(edge(wrapper).attributes('aria-valuenow'))
      expect(Number(edge(wrapper).attributes('aria-valuemin'))).toBe(360)
      expect(Number(edge(wrapper).attributes('aria-valuemax'))).toBe(640)
      // keys cannot go past the limits
      for (let at = 0; at < 30; at++) await key(wrapper, 'ArrowLeft')
      expect(width()).toBe(360)
      for (let at = 0; at < 30; at++) await key(wrapper, 'ArrowRight')
      expect(width()).toBe(640)
      // a drag to 359 and to 361 on the left, 639 and 641 on the right
      const spec = [
        [359 / 1000, 360],
        [361 / 1000, 361],
        [639 / 1000, 639],
        [641 / 1000, 640],
      ] as const
      for (const [ratio, expected] of spec) {
        controller.setRatio(ratio)
        await flushPromises()
        expect(width()).toBe(expected)
      }
    })
  })
})

describe('dragging (D5)', () => {
  const dataTransfer = (id?: string) => ({ types: id ? ['application/x-oea-tab'] : ['text/plain'], getData: () => id ?? '', setData() {}, effectAllowed: '' })

  it('puts a tab on a side by dropping it on the outer third, and shows no drop area with one tab', async () => {
    const wrapper = await start('/catalogs')
    await tabs(wrapper)[0]!.trigger('dragstart', { dataTransfer: dataTransfer('t1') })
    await new Promise((resolve) => setTimeout(resolve, 30))
    expect(wrapper.find('[data-testid="tab-drop-areas"]').exists()).toBe(false)
    await tabs(wrapper)[0]!.trigger('dragend')
    await openAll(['/dashboards'])
    const dragged = tabs(wrapper)[1]!
    await dragged.trigger('dragstart', { dataTransfer: dataTransfer('t2') })
    await vi.waitFor(() => expect(wrapper.find('[data-testid="tab-drop-areas"]').exists()).toBe(true))
    // a drop on the middle third changes nothing
    await wrapper.get('[data-testid="tab-drop-areas"]').trigger('drop', { dataTransfer: dataTransfer('t2') })
    expect(tabsController(router).state.value.tabs.every((entry) => entry.side === 0)).toBe(true)
    await dragged.trigger('dragstart', { dataTransfer: dataTransfer('t2') })
    await vi.waitFor(() => expect(wrapper.find('[data-testid="tab-drop-right"]').exists()).toBe(true))
    await wrapper.get('[data-testid="tab-drop-right"]').trigger('drop', { dataTransfer: dataTransfer('t2') })
    await flushPromises()
    expect(tabsController(router).state.value.tabs.find((entry) => entry.id === 't2')?.side).toBe(1)
  })

  it('ignores a drag that is not a tab (an entity of the explorer) and Escape: the drag ends without a drop', async () => {
    const wrapper = await start('/catalogs')
    await openAll(['/dashboards'])
    const before = tabsController(router).state.value
    await wrapper.get('[data-tab-bar] [role="tablist"]').trigger('drop', { dataTransfer: dataTransfer() })
    await tabs(wrapper)[1]!.trigger('dragstart', { dataTransfer: dataTransfer('t2') })
    await tabs(wrapper)[1]!.trigger('dragend')
    // also after the moment at which the areas of a drag that goes on appear: they would cover the pages for good
    await new Promise((resolve) => setTimeout(resolve, 30))
    expect(wrapper.find('[data-testid="tab-drop-areas"]').exists()).toBe(false)
    expect(tabsController(router).state.value).toBe(before)
  })

  it('reorders inside a bar by dropping on a tab', async () => {
    const wrapper = await start('/catalogs')
    await openAll(['/dashboards', '/diagrams'])
    await tabs(wrapper)[2]!.trigger('dragstart', { dataTransfer: dataTransfer('t3') })
    await tabs(wrapper)[0]!.trigger('drop', { dataTransfer: dataTransfer('t3') })
    await flushPromises()
    expect(tabs(wrapper).map((entry) => entry.attributes('title'))).toEqual(['Diagrams', 'Catalogs', 'Dashboards'])
  })
})

describe('reload (D4)', () => {
  it('restores order, side and the active tab, and mounts only what is in view', async () => {
    await start('/catalogs')
    await openAll(['/dashboards', '/diagrams'])
    const controller = tabsController(router)
    controller.move(controller.state.value.tabs[2]!.id, 1)
    await router.push('/dashboards')
    await flushPromises()
    await vi.waitFor(() => expect(sessionStorage.getItem(TABS_STORAGE_KEY)).toContain('/diagrams'))
    wrappers.splice(0).forEach((entry) => {
      controller.dispose()
      entry.unmount()
    })
    mounts.length = 0
    const again = await start('/dashboards')
    const state = tabsController(router).state.value
    expect(state.tabs.map((entry) => [entry.address, entry.side])).toEqual([['/catalogs', 0], ['/dashboards', 0], ['/diagrams', 1]])
    expect(inView(again).map((entry) => entry.attributes('data-testid'))).toHaveLength(2)
    expect(mounts.sort()).toEqual(['/dashboards', '/diagrams'])
  })
})

describe('"Back" and focus (D6, D7)', () => {
  it('keeps page and dialog when "Back" is used while a modal dialog is open', async () => {
    const wrapper = await start('/catalogs')
    await openAll(['/dashboards'])
    const dialog = document.createElement('div')
    dialog.setAttribute('role', 'dialog')
    dialog.setAttribute('data-state', 'open')
    document.body.appendChild(dialog)
    router.back()
    await new Promise((resolve) => setTimeout(resolve, 0))
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/dashboards')
    dialog.remove()
    router.back()
    await new Promise((resolve) => setTimeout(resolve, 0))
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/catalogs')
    expect(tabs(wrapper)).toHaveLength(2)
  })

  it('puts the focus on the page shown after "Back" when the page that held it left the view', async () => {
    const wrapper = await start('/catalogs')
    await openAll(['/dashboards'])
    const input = document.createElement('input')
    wrapper.get('[data-testid="content-/dashboards"]').element.appendChild(input)
    input.focus()
    expect(document.activeElement).toBe(input)
    router.back()
    await new Promise((resolve) => setTimeout(resolve, 0))
    await flushPromises()
    const shown = wrapper.findAll('[data-tab-page]').find((entry) => entry.attributes('data-in-view') === 'true')!
    expect(document.activeElement).toBe(shown.element)
  })
})

describe('switching tabs (D9, task 4.1)', () => {
  it('sends no request before the page shows and mounts nothing again', async () => {
    const calls: string[] = []
    const fetchFn = navigationApi({})
    router = createRouter({ history: createMemoryHistory(), routes: PATHS.map((p) => ({ path: p, component: page(p), meta: { title: 'tabs.route.start' } })) })
    session.me = ME_TREE_READER as unknown as Me
    session.loaded = true
    await router.push('/catalogs')
    const spy = ((input: RequestInfo | URL, init?: RequestInit) => (calls.push(String(input)), fetchFn(input, init))) as typeof fetch
    const wrapper = mount(MainWindow, { props: { fetchFn: spy }, global: { plugins: [ui, router] }, attachTo: document.body })
    wrappers.push(wrapper)
    await flushPromises()
    await openAll(['/dashboards', '/diagrams'])
    const requests = calls.length
    const mounted = mounts.length
    const controller = tabsController(router)
    for (const entry of [...controller.state.value.tabs, ...controller.state.value.tabs]) {
      controller.activate(entry.id)
      await flushPromises()
    }
    expect(calls.length).toBe(requests)
    expect(mounts.length).toBe(mounted)
  })
})

describe('findings of the review of us-173', () => {
  const menuItems = () => [...document.body.querySelectorAll<HTMLElement>('[role="menuitem"]')]
  const item = (name: string) => menuItems().find((entry) => entry.textContent?.includes(name))
  const closeMenu = async () => {
    document.body.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }))
    await flushPromises()
  }

  it('opens the menu of a tab with the menu key and with Shift+F10', async () => {
    const wrapper = await start('/catalogs')
    await openAll(['/dashboards'])
    for (const keys of [{ key: 'ContextMenu' }, { key: 'F10', shiftKey: true }]) {
      await tabs(wrapper)[0]!.trigger('keydown', keys)
      await vi.waitFor(() => expect(item('Close others')).toBeDefined())
      expect(item('Move to the side')).toBeDefined()
      await closeMenu()
      await vi.waitFor(() => expect(menuItems()).toHaveLength(0))
    }
  })

  it('"Close others" counts the tabs of both sides, so one tab on each side may close the other', async () => {
    const wrapper = await start('/catalogs')
    await openAll(['/dashboards'])
    const controller = tabsController(router)
    controller.move(controller.state.value.tabs[1]!.id, 1)
    await flushPromises()
    expect(wrapper.findAll('[data-tab-bar] [role="tablist"]')).toHaveLength(2)
    await tabs(wrapper)[1]!.trigger('contextmenu')
    await vi.waitFor(() => expect(item('Close others')).toBeDefined())
    expect(item('Close others')!.getAttribute('aria-disabled')).not.toBe('true')
    expect(item('Close others')!.hasAttribute('data-disabled')).toBe(false)
    await closeMenu()
  })

  it('"Close others" is disabled with one tab in all', async () => {
    const wrapper = await start('/catalogs')
    await tabs(wrapper)[0]!.trigger('contextmenu')
    await vi.waitFor(() => expect(item('Close others')).toBeDefined())
    expect(item('Close others')!.hasAttribute('data-disabled')).toBe(true)
    await closeMenu()
  })

  it('settles a second question instead of overwriting the first: it is refused and the first keeps its answer', async () => {
    await start('/catalogs')
    await openAll(['/dashboards'])
    unsaved['/dashboards'] = true
    const controller = tabsController(router)
    const dashboards = controller.state.value.tabs[1]!.id
    const first = controller.close(dashboards)
    await flushPromises()
    expect(dialog()).not.toBeNull()
    expect(await controller.close(dashboards)).toBe(false)
    expect(dialog()).not.toBeNull()
    await click('unsaved-discard')
    expect(await first).toBe(true)
    expect(controller.state.value.tabs).toHaveLength(1)
  })

  it('brings the active tab of a scrolling bar into view', async () => {
    const scroll = vi.fn()
    Object.defineProperty(Element.prototype, 'scrollIntoView', { value: scroll, configurable: true, writable: true })
    const wrapper = await start('/catalogs')
    await openAll(['/dashboards', '/diagrams'])
    scroll.mockClear()
    await tabs(wrapper)[0]!.trigger('click')
    await flushPromises()
    await vi.waitFor(() => expect(scroll).toHaveBeenCalled())
    expect((scroll.mock.contexts[0] as HTMLElement).getAttribute('title')).toBe('Catalogs')
    delete (Element.prototype as unknown as Record<string, unknown>).scrollIntoView
  })

  it('puts the drop areas over the pages only, never over the bars', async () => {
    const wrapper = await start('/catalogs')
    await openAll(['/dashboards'])
    await tabs(wrapper)[1]!.trigger('dragstart', { dataTransfer: { types: ['application/x-oea-tab'], getData: () => 't2', setData() {}, effectAllowed: '' } })
    await vi.waitFor(() => expect(wrapper.find('[data-testid="tab-drop-areas"]').exists()).toBe(true))
    const cover = wrapper.get('[data-testid="tab-drop-areas"]').classes()
    // the cover is a grid item of the second row and spans the columns; it is not absolutely positioned over the whole area
    expect(cover).toContain('row-start-2')
    expect(cover).not.toContain('inset-0')
    expect(cover).not.toContain('absolute')
  })

  it('does not insert the drop areas inside the dragstart event', async () => {
    const wrapper = await start('/catalogs')
    await openAll(['/dashboards'])
    await tabs(wrapper)[1]!.trigger('dragstart', { dataTransfer: { types: ['application/x-oea-tab'], getData: () => 't2', setData() {}, effectAllowed: '' } })
    expect(wrapper.find('[data-testid="tab-drop-areas"]').exists()).toBe(false)
    await vi.waitFor(() => expect(wrapper.find('[data-testid="tab-drop-areas"]').exists()).toBe(true))
  })

  describe('the link to the login (design D6)', () => {
    it('asks about unsaved inputs before it leaves for the login, and leaves after "Discard"', async () => {
      const wrapper = await start('/catalogs')
      await openAll(['/dashboards'])
      unsaved['/dashboards'] = true
      // the session ended meanwhile: the tabs stay and the header offers the login
      session.me = undefined
      session.loaded = true
      await flushPromises()
      await wrapper.get('[data-testid="header-login"]').trigger('click')
      await flushPromises()
      expect(dialog()?.textContent).toContain('input of /dashboards')
      await click('unsaved-stay')
      expect(router.currentRoute.value.path).toBe('/dashboards')
      await wrapper.get('[data-testid="header-login"]').trigger('click')
      await flushPromises()
      await click('unsaved-discard')
      await vi.waitFor(() => expect(router.currentRoute.value.path).toBe('/login'))
    })

    it('leaves for the login at once without unsaved inputs', async () => {
      const wrapper = await start('/catalogs')
      session.me = undefined
      session.loaded = true
      await flushPromises()
      await wrapper.get('[data-testid="header-login"]').trigger('click')
      await vi.waitFor(() => expect(router.currentRoute.value.path).toBe('/login'))
      expect(dialog()).toBeNull()
    })

    it('does not ask on a redirect of a guard', async () => {
      await start('/catalogs')
      await openAll(['/dashboards'])
      unsaved['/dashboards'] = true
      await router.push('/login')
      await flushPromises()
      expect(dialog()).toBeNull()
    })
  })
})

describe('one source for the properties panel (frame)', () => {
  it.each([
    [['/portal', '/portal/x'], false],
    [['/portal', '/catalogs'], true],
    [['/catalogs', '/portal'], true],
  ])('with the pages %j side by side the panel shows: %s', async (paths, shows) => {
    const wrapper = await start(paths[0]!)
    await openAll([paths[1]!])
    const controller = tabsController(router)
    controller.move(controller.state.value.tabs[1]!.id, 1)
    await flushPromises()
    expect(wrapper.find('[data-testid="panel-properties"]').exists()).toBe(shows)
    // the button of the menu bar reads the same value
    Object.defineProperty(window, 'innerWidth', { value: 900, configurable: true, writable: true })
    window.dispatchEvent(new Event('resize'))
    measureWindow()
    await flushPromises()
    expect(wrapper.find('[data-testid="header-properties"]').exists()).toBe(shows)
  })
})
