import { mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it } from 'vitest'
import PanelResizer, { type EdgeSpec } from './PanelResizer.vue'
import { LOG_LIMITS } from './panelLayout'

// The upper edge of the message log (US-172, design D5 of us-172-message-log): the horizontal variant of the edge.
let height = 200
const spec = (): EdgeSpec => ({
  now: height,
  min: LOG_LIMITS.min,
  max: LOG_LIMITS.max,
  default: LOG_LIMITS.default,
  set: (value) => {
    height = value
  },
  valueText: (value) => `${value} px`,
})

function mountEdge() {
  const wrapper = mount(PanelResizer, { props: { orientation: 'horizontal', edge: spec(), controls: 'panel-log', label: 'Resize the log', testId: 'resizer-log' }, attachTo: document.body })
  const refresh = () => wrapper.setProps({ edge: spec() })
  return { wrapper, refresh, edge: wrapper.get('[role=separator]') }
}

function pointer(type: string, y: number, id = 1): PointerEvent {
  const event = new MouseEvent(type, { clientY: y, button: 0, bubbles: true }) as unknown as PointerEvent
  Object.defineProperty(event, 'pointerId', { value: id })
  return event
}

beforeEach(() => {
  height = 200
})

describe('the horizontal edge', () => {
  it('is a horizontal separator with the height as its values', () => {
    const { edge } = mountEdge()
    expect(edge.attributes()).toMatchObject({
      'aria-orientation': 'horizontal',
      'aria-valuenow': '200',
      'aria-valuemin': '120',
      'aria-valuemax': '480',
      'aria-valuetext': '200 px',
      'aria-controls': 'panel-log',
    })
  })

  it('enlarges by 16 px with ArrowUp and reduces by 16 px with ArrowDown', async () => {
    const { edge, refresh } = mountEdge()
    await edge.trigger('keydown', { key: 'ArrowUp' })
    expect(height).toBe(216)
    await refresh()
    await edge.trigger('keydown', { key: 'ArrowDown' })
    await refresh()
    await edge.trigger('keydown', { key: 'ArrowDown' })
    expect(height).toBe(184)
  })

  it.each([
    ['ArrowDown', 128, 120, 120],
    ['ArrowDown', 120, 120, 120],
    ['ArrowUp', 464, 480, 480],
    ['ArrowUp', 480, 480, 480],
  ])('%s from %i gives %i, a further step stays at %i', async (key, from, once, twice) => {
    height = from
    const { edge, refresh } = mountEdge()
    await edge.trigger('keydown', { key })
    expect(height).toBe(once)
    await refresh()
    await edge.trigger('keydown', { key })
    expect(height).toBe(twice)
  })

  it('does not take the keys of the vertical edge or other keys', async () => {
    const { edge } = mountEdge()
    for (const key of ['ArrowLeft', 'ArrowRight', 'a']) await edge.trigger('keydown', { key })
    expect(height).toBe(200)
  })

  it('sets the limits with Home and End and restores the default with a double click', async () => {
    const { edge } = mountEdge()
    await edge.trigger('keydown', { key: 'End' })
    expect(height).toBe(480)
    await edge.trigger('keydown', { key: 'Home' })
    expect(height).toBe(120)
    await edge.trigger('dblclick')
    expect(height).toBe(200)
  })

  it('enlarges when dragged up and reduces when dragged down, within the limits', () => {
    const { edge } = mountEdge()
    edge.element.dispatchEvent(pointer('pointerdown', 500))
    edge.element.dispatchEvent(pointer('pointermove', 450))
    expect(height).toBe(250)
    edge.element.dispatchEvent(pointer('pointermove', 100))
    expect(height).toBe(480)
    edge.element.dispatchEvent(pointer('pointermove', 900))
    expect(height).toBe(120)
    edge.element.dispatchEvent(pointer('pointerup', 900))
    edge.element.dispatchEvent(pointer('pointermove', 300))
    expect(height).toBe(120)
  })

  it('ignores the horizontal movement of the pointer', () => {
    const { edge } = mountEdge()
    edge.element.dispatchEvent(pointer('pointerdown', 500))
    const move = new MouseEvent('pointermove', { clientX: 900, clientY: 500, button: 0, bubbles: true }) as unknown as PointerEvent
    Object.defineProperty(move, 'pointerId', { value: 1 })
    edge.element.dispatchEvent(move)
    expect(height).toBe(200)
  })
})
