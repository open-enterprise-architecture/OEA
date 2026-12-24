import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, enableAutoUnmount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { diagramView } from '../../../test/diagrams'
import { reloadStencilPrefs, STENCIL_STORAGE_KEY, stencilPrefs } from '../state/stencilLayout'
import { stencilGroups } from '../state/stencils'
import StencilList from './StencilList.vue'

// spec diagram/stencil-list "Stencil list beside the canvas" and "Collapse and resize the stencil list" (US-171, design D2 and D3 of us-171-stencil-list)
enableAutoUnmount(afterEach)

const generic = () => {
  const view = diagramView()
  return { ...view, viewpoint: { ...view.viewpoint, notation: 'generic' as const } }
}
const COMPONENT = 'c1000000-0000-4000-8000-000000000001'
const PROCESS = 'c1000000-0000-4000-8000-000000000002'

function mountList(props: Partial<InstanceType<typeof StencilList>['$props']> = {}) {
  return mount(StencilList, {
    props: { groups: stencilGroups(generic()), dragType: 'application/x-oea-stencil-test', controls: 'canvas-1', ...props },
    global: { plugins: [ui] },
    attachTo: document.body,
  })
}
const row = (wrapper: VueWrapper, id: string) => wrapper.get(`[data-testid="stencil-${id}"]`)
const names = (wrapper: VueWrapper) => wrapper.findAll('[data-testid="stencil-name"]').map((entry) => entry.text())

beforeEach(() => {
  localStorage.clear()
  reloadStencilPrefs()
})
afterEach(() => {
  localStorage.clear()
  reloadStencilPrefs()
})

describe('the types of the list', () => {
  it('shows the name of every allowed type with its symbol', () => {
    const wrapper = mountList()
    expect(names(wrapper)).toEqual(['Application Component', 'Business Process'])
    // a name that is cut off can be read in the tooltip
    expect(row(wrapper, COMPONENT).attributes('title')).toBe('Application Component')
    // a box with the abbreviation where the notation has no symbol
    expect(row(wrapper, COMPONENT).get('[data-testid="stencil-symbol"]').text()).toBe('AC')
    expect(row(wrapper, COMPONENT).get('[data-testid="stencil-symbol"]').attributes('aria-hidden')).toBe('true')
  })

  it('searches ignoring case and spaces, and says so when no type matches', async () => {
    const wrapper = mountList()
    await wrapper.get('[data-testid="stencil-search"]').setValue('  PROC ')
    expect(names(wrapper)).toEqual(['Business Process'])
    expect(wrapper.get('[data-testid="stencil-count"]').text()).toBe('1 stencil matches.')
    await wrapper.get('[data-testid="stencil-search"]').setValue('xyz')
    expect(names(wrapper)).toEqual([])
    expect(wrapper.get('[data-testid="stencil-none"]').text()).toContain('xyz')
    expect(wrapper.get('[data-testid="stencil-count"]').text()).toBe('No stencil matches.')
    await wrapper.get('[data-testid="stencil-search"]').setValue('')
    expect(names(wrapper)).toHaveLength(2)
  })

  it('shows the groups of a BPMN diagram as headings and leaves a group without a match out', async () => {
    const view = diagramView()
    const wrapper = mountList({ groups: stencilGroups(view) })
    expect(wrapper.findAll('h3').map((heading) => heading.text())).toEqual(['Other'])
    await wrapper.get('[data-testid="stencil-search"]').setValue('xyz')
    expect(wrapper.findAll('h3')).toHaveLength(0)
  })

  it('has one tab stop and moves with the arrow keys, Home and End', async () => {
    const wrapper = mountList()
    const tabStops = () => wrapper.findAll('[data-testid^="stencil-c"]').filter((button) => button.attributes('tabindex') === '0')
    expect(tabStops()).toHaveLength(1)
    await row(wrapper, COMPONENT).trigger('keydown', { key: 'ArrowDown' })
    await flushPromises()
    expect(document.activeElement).toBe(row(wrapper, PROCESS).element)
    expect(tabStops().map((button) => button.attributes('data-testid'))).toEqual([`stencil-${PROCESS}`])
    await row(wrapper, PROCESS).trigger('keydown', { key: 'ArrowDown' })
    expect(document.activeElement).toBe(row(wrapper, PROCESS).element)
    await row(wrapper, PROCESS).trigger('keydown', { key: 'ArrowUp' })
    await flushPromises()
    expect(document.activeElement).toBe(row(wrapper, COMPONENT).element)
    await row(wrapper, COMPONENT).trigger('keydown', { key: 'End' })
    await flushPromises()
    expect(document.activeElement).toBe(row(wrapper, PROCESS).element)
    await row(wrapper, PROCESS).trigger('keydown', { key: 'Home' })
    await flushPromises()
    expect(document.activeElement).toBe(row(wrapper, COMPONENT).element)
  })

  it('chooses a type by click and by Enter, which a button turns into a click', async () => {
    const wrapper = mountList()
    await row(wrapper, PROCESS).trigger('click')
    expect(wrapper.emitted('choose')).toEqual([[PROCESS]])
  })

  it('starts a drag with the type in the data of this canvas, and leaves no drag while it is disabled', async () => {
    const wrapper = mountList()
    const data = new Map<string, string>()
    const dataTransfer = { setData: (type: string, value: string) => data.set(type, value), effectAllowed: '' }
    await row(wrapper, COMPONENT).trigger('dragstart', { dataTransfer })
    expect(data.get('application/x-oea-stencil-test')).toBe(COMPONENT)
    expect(dataTransfer.effectAllowed).toBe('move')
    await wrapper.setProps({ disabled: true })
    const blocked = new Map<string, string>()
    await row(wrapper, COMPONENT).trigger('dragstart', { dataTransfer: { setData: (type: string, value: string) => blocked.set(type, value), effectAllowed: '' } })
    expect(blocked.size).toBe(0)
  })

  it('stays, disabled, while editing is impossible: choosing does nothing, the search is off', async () => {
    const wrapper = mountList({ disabled: true })
    expect(wrapper.get('[data-testid="stencil-list"]').attributes('data-disabled')).toBe('true')
    expect(row(wrapper, COMPONENT).attributes('aria-disabled')).toBe('true')
    expect(row(wrapper, COMPONENT).attributes('disabled')).toBeUndefined()
    await row(wrapper, COMPONENT).trigger('click')
    expect(wrapper.emitted('choose')).toBeUndefined()
    expect(wrapper.get('[data-testid="stencil-search"]').attributes('disabled')).toBeDefined()
  })
})

describe('collapse and width', () => {
  it('collapses to a strip with a button to expand it, kept on the device', async () => {
    const wrapper = mountList({ space: 1000 })
    await wrapper.get('[data-testid="stencil-toggle"]').trigger('click')
    expect(wrapper.find('[data-testid="stencil-panel"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="stencil-strip"]').exists()).toBe(true)
    expect(JSON.parse(localStorage.getItem(STENCIL_STORAGE_KEY)!).collapsed).toBe(true)
    // another diagram on this device starts collapsed as well
    const other = mountList({ space: 1000 })
    expect(other.find('[data-testid="stencil-panel"]').exists()).toBe(false)
    expect(other.get('[data-testid="stencil-toggle"]').attributes('aria-label')).toBe('Show the stencils')
    expect(other.get('[data-testid="stencil-toggle"]').attributes('aria-expanded')).toBe('false')
    await other.get('[data-testid="stencil-toggle"]').trigger('click')
    expect(other.find('[data-testid="stencil-panel"]').exists()).toBe(true)
    expect(stencilPrefs.collapsed).toBe(false)
  })

  it('shows the chosen width, 168 px of 200 px at 448 px, and its edge stops at the space minus 280 px', async () => {
    const wrapper = mountList({ space: 448 })
    expect((wrapper.get('[data-testid="stencil-panel"]').element as HTMLElement).style.width).toBe('168px')
    const edge = wrapper.get('[data-testid="resizer-stencils"]')
    expect(edge.attributes('aria-valuenow')).toBe('168')
    expect(edge.attributes('aria-valuemax')).toBe('168')
    expect(edge.attributes('aria-valuemin')).toBe('160')
    await edge.trigger('keydown', { key: 'ArrowRight' })
    expect(stencilPrefs.width).toBe(168)
  })

  it.each([
    ['ArrowRight', 216],
    ['ArrowLeft', 184],
    ['Home', 160],
    ['End', 360],
  ])('changes the width with %s from 200 px to %i px', async (key, expected) => {
    const wrapper = mountList({ space: 1000 })
    await wrapper.get('[data-testid="resizer-stencils"]').trigger('keydown', { key })
    expect(stencilPrefs.width).toBe(expected)
    expect((wrapper.get('[data-testid="stencil-panel"]').element as HTMLElement).style.width).toBe(`${expected}px`)
  })

  it.each([
    [159, 160],
    [160, 160],
    [360, 360],
    [361, 360],
  ])('stops the width at the limits: %i px becomes %i px', async (wanted, expected) => {
    const wrapper = mountList({ space: 1000 })
    const edge = wrapper.get('[data-testid="resizer-stencils"]')
    // the pointer drags the edge from 200 px to the wanted width
    const down = new MouseEvent('pointerdown', { clientX: 0, button: 0, bubbles: true, cancelable: true })
    Object.assign(down, { pointerId: 1 })
    edge.element.dispatchEvent(down)
    const move = new MouseEvent('pointermove', { clientX: wanted - 200, bubbles: true })
    Object.assign(move, { pointerId: 1 })
    edge.element.dispatchEvent(move)
    await flushPromises()
    expect(stencilPrefs.width).toBe(expected)
  })

  it('restores 200 px with a double click', async () => {
    const wrapper = mountList({ space: 1000 })
    await wrapper.get('[data-testid="resizer-stencils"]').trigger('keydown', { key: 'End' })
    expect(stencilPrefs.width).toBe(360)
    await wrapper.get('[data-testid="resizer-stencils"]').trigger('dblclick')
    expect(stencilPrefs.width).toBe(200)
  })

  it('falls back to 200 px when the stored value is damaged', () => {
    localStorage.setItem(STENCIL_STORAGE_KEY, '{"width":"wide"')
    reloadStencilPrefs()
    const wrapper = mountList({ space: 1000 })
    expect((wrapper.get('[data-testid="stencil-panel"]').element as HTMLElement).style.width).toBe('200px')
  })

  it('stands beside the canvas at 440 px and lies over it, closed, at 439 px', async () => {
    const beside = mountList({ space: 440 })
    expect(beside.get('[data-testid="stencil-list"]').attributes('data-mode')).toBe('beside')
    expect(beside.find('[data-testid="stencil-panel"]').exists()).toBe(true)
    expect(beside.find('[data-testid="resizer-stencils"]').exists()).toBe(true)
    const over = mountList({ space: 439 })
    expect(over.get('[data-testid="stencil-list"]').attributes('data-mode')).toBe('over')
    expect(over.find('[data-testid="stencil-panel"]').exists()).toBe(false)
    expect(over.find('[data-testid="stencil-strip"]').exists()).toBe(true)
    expect(over.find('[data-testid="resizer-stencils"]').exists()).toBe(false)
  })
})

describe('the list over a narrow canvas', () => {
  it('is opened by the button of the strip, closed by Escape with the focus on that button, and changes no stored state', async () => {
    const wrapper = mountList({ space: 328 })
    await wrapper.get('[data-testid="stencil-toggle"]').trigger('click')
    expect(wrapper.find('[data-testid="stencil-panel"]').exists()).toBe(true)
    expect(wrapper.get('[data-testid="stencil-toggle"]').attributes('aria-expanded')).toBe('true')
    await row(wrapper, COMPONENT).trigger('keydown', { key: 'Escape' })
    await flushPromises()
    expect(wrapper.find('[data-testid="stencil-panel"]').exists()).toBe(false)
    expect(document.activeElement).toBe(wrapper.get('[data-testid="stencil-toggle"]').element)
    expect(localStorage.getItem(STENCIL_STORAGE_KEY)).toBeNull()
  })

  it('is closed by the button, and after a type was chosen the canvas closes it', async () => {
    const wrapper = mountList({ space: 328 })
    await wrapper.get('[data-testid="stencil-toggle"]').trigger('click')
    await wrapper.get('[data-testid="stencil-toggle"]').trigger('click')
    expect(wrapper.find('[data-testid="stencil-panel"]').exists()).toBe(false)
    await wrapper.get('[data-testid="stencil-toggle"]').trigger('click')
    await row(wrapper, PROCESS).trigger('click')
    expect(wrapper.emitted('choose')).toEqual([[PROCESS]])
    ;(wrapper.vm as unknown as { closeOver: (focus?: boolean) => void }).closeOver(true)
    await flushPromises()
    expect(wrapper.find('[data-testid="stencil-panel"]').exists()).toBe(false)
    expect(document.activeElement).toBe(wrapper.get('[data-testid="stencil-toggle"]').element)
  })

  it('closes after a drag ended, without taking the focus', async () => {
    const wrapper = mountList({ space: 328 })
    await wrapper.get('[data-testid="stencil-toggle"]').trigger('click')
    await row(wrapper, COMPONENT).trigger('dragend')
    expect(wrapper.find('[data-testid="stencil-panel"]').exists()).toBe(false)
  })

  it('puts the focus on the stencil of a type, or on the button of the strip when the list is closed', async () => {
    const wrapper = mountList({ space: 1000 })
    const list = wrapper.vm as unknown as { focusType: (id: string | undefined) => void }
    list.focusType(PROCESS)
    expect(document.activeElement).toBe(row(wrapper, PROCESS).element)
    await wrapper.get('[data-testid="stencil-toggle"]').trigger('click')
    list.focusType(PROCESS)
    await flushPromises()
    expect(document.activeElement).toBe(wrapper.get('[data-testid="stencil-toggle"]').element)
  })
})
