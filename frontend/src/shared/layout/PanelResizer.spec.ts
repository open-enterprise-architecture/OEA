import { mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import PanelResizer from './PanelResizer.vue'
import { layout, measureWindow, setCollapsed, setWidth } from './panelLayout'

function setWindow(width: number) {
  Object.defineProperty(window, 'innerWidth', { value: width, configurable: true, writable: true })
  measureWindow()
}

function mountResizer(panel: 'explorer' | 'properties') {
  return mount(PanelResizer, { props: { panel, controls: `panel-${panel}`, label: panel }, attachTo: document.body })
}

function pointer(type: string, x: number, id = 1): PointerEvent {
  const event = new MouseEvent(type, { clientX: x, button: 0, bubbles: true }) as unknown as PointerEvent
  Object.defineProperty(event, 'pointerId', { value: id })
  return event
}

beforeEach(() => {
  localStorage.clear()
  setWidth('explorer', 288)
  setWidth('properties', 320)
  setCollapsed('explorer', false)
  setCollapsed('properties', false)
  setWindow(1920)
})
afterEach(() => setWindow(1280))

describe('PanelResizer', () => {
  it('shows the width of its panel as ARIA values', async () => {
    const wrapper = mountResizer('explorer')
    const edge = wrapper.get('[role=separator]')
    expect(edge.attributes()).toMatchObject({ 'aria-valuenow': '288', 'aria-valuemin': '200', 'aria-valuemax': '480', 'aria-controls': 'panel-explorer', 'aria-orientation': 'vertical' })
    setWidth('explorer', 400)
    await wrapper.vm.$nextTick()
    expect(edge.attributes('aria-valuenow')).toBe('400')
  })

  it.each([
    ['explorer', 'ArrowRight', 'ArrowLeft'],
    ['properties', 'ArrowLeft', 'ArrowRight'],
  ] as const)('%s: %s widens by 16 px and %s narrows', async (panel, towards, away) => {
    const wrapper = mountResizer(panel)
    const start = layout[panel].width
    await wrapper.get('[role=separator]').trigger('keydown', { key: towards })
    await wrapper.get('[role=separator]').trigger('keydown', { key: towards })
    expect(layout[panel].width).toBe(start + 32)
    await wrapper.get('[role=separator]').trigger('keydown', { key: away })
    expect(layout[panel].width).toBe(start + 16)
  })

  it.each([
    ['explorer', 'ArrowLeft', 208, 200, 200],
    ['explorer', 'ArrowRight', 464, 480, 480],
    ['properties', 'ArrowRight', 268, 260, 260],
    ['properties', 'ArrowLeft', 544, 560, 560],
  ] as const)('%s with %s: from %i one step gives %i and a further step stays at %i', async (panel, key, from, once, twice) => {
    setWidth(panel, from)
    const wrapper = mountResizer(panel)
    // 208 -> 192 is below the minimum, 464 -> 480 is the maximum itself
    await wrapper.get('[role=separator]').trigger('keydown', { key })
    expect(layout[panel].width).toBe(once)
    await wrapper.get('[role=separator]').trigger('keydown', { key })
    expect(layout[panel].width).toBe(twice)
  })

  it('does not take other keys', async () => {
    const wrapper = mountResizer('explorer')
    await wrapper.get('[role=separator]').trigger('keydown', { key: 'a' })
    expect(layout.explorer.width).toBe(288)
  })

  it('sets the limits with Home and End and restores the default with a double click', async () => {
    const wrapper = mountResizer('explorer')
    const edge = wrapper.get('[role=separator]')
    await edge.trigger('keydown', { key: 'End' })
    expect(layout.explorer.width).toBe(480)
    await edge.trigger('keydown', { key: 'Home' })
    expect(layout.explorer.width).toBe(200)
    await edge.trigger('dblclick')
    expect(layout.explorer.width).toBe(288)
  })

  it('stops the keys where the work area is 480 px wide', async () => {
    setWindow(1100)
    const wrapper = mountResizer('explorer')
    const edge = wrapper.get('[role=separator]')
    await edge.trigger('keydown', { key: 'End' })
    expect(layout.explorer.width).toBe(300)
    expect(edge.attributes('aria-valuemax')).toBe('300')
    expect(layout.properties.width).toBe(320)
  })

  it('drags wider and narrower, past the limits and back', async () => {
    const wrapper = mountResizer('explorer')
    const edge = wrapper.get('[role=separator]')
    edge.element.dispatchEvent(pointer('pointerdown', 300))
    edge.element.dispatchEvent(pointer('pointermove', 400))
    expect(layout.explorer.width).toBe(388)
    edge.element.dispatchEvent(pointer('pointermove', 100))
    expect(layout.explorer.width).toBe(200)
    edge.element.dispatchEvent(pointer('pointermove', 900))
    expect(layout.explorer.width).toBe(480)
    edge.element.dispatchEvent(pointer('pointerup', 900))
    edge.element.dispatchEvent(pointer('pointermove', 300))
    expect(layout.explorer.width).toBe(480)
  })

  it('drags the properties panel to the left to widen it', () => {
    const wrapper = mountResizer('properties')
    const edge = wrapper.get('[role=separator]')
    edge.element.dispatchEvent(pointer('pointerdown', 1500))
    edge.element.dispatchEvent(pointer('pointermove', 1400))
    expect(layout.properties.width).toBe(420)
    edge.element.dispatchEvent(pointer('pointermove', 1600))
    expect(layout.properties.width).toBe(260)
  })

  it('stops a drag where the work area reaches 480 px and leaves the other panel', () => {
    setWindow(1100)
    const wrapper = mountResizer('explorer')
    const edge = wrapper.get('[role=separator]')
    edge.element.dispatchEvent(pointer('pointerdown', 300))
    edge.element.dispatchEvent(pointer('pointermove', 330))
    expect(layout.explorer.width).toBe(300)
    edge.element.dispatchEvent(pointer('pointermove', 700))
    expect(layout.explorer.width).toBe(300)
    expect(layout.properties.width).toBe(320)
  })

  it('ends a cancelled pointer and ignores another pointer', () => {
    const wrapper = mountResizer('explorer')
    const edge = wrapper.get('[role=separator]')
    edge.element.dispatchEvent(pointer('pointerdown', 300, 7))
    edge.element.dispatchEvent(pointer('pointermove', 350, 8))
    expect(layout.explorer.width).toBe(288)
    edge.element.dispatchEvent(pointer('pointermove', 350, 7))
    expect(layout.explorer.width).toBe(338)
    edge.element.dispatchEvent(pointer('pointercancel', 350, 7))
    edge.element.dispatchEvent(pointer('pointermove', 450, 7))
    expect(layout.explorer.width).toBe(338)
    expect(edge.attributes('data-dragging')).toBeUndefined()
  })
})
