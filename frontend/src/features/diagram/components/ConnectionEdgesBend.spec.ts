import { mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import { i18n, setLanguage } from '../../../i18n'
import ConnectionEdges, { type EdgeDraw } from './ConnectionEdges.vue'
import { straightRoute } from '../state/routing'

// The gestures on a line and on its bend points (US-123, design D2 to D4 of us-123-bend-points), on the component alone

const ID = 'e1'
const OTHER = 'e2'

function draw(overrides: Partial<EdgeDraw> = {}, id = ID): EdgeDraw {
  return {
    id,
    label: 'SAP ERP → CRM Cloud',
    route: straightRoute([{ x: 0, y: 0 }, { x: 100, y: 0 }, { x: 200, y: 0 }]),
    bends: [{ x: 100, y: 0 }],
    selected: true,
    unsaved: false,
    incomplete: [],
    ...overrides,
  }
}

const mounted: VueWrapper[] = []
function mountEdges(edges: EdgeDraw[], props: Record<string, unknown> = {}) {
  setLanguage('en')
  const wrapper = mount(ConnectionEdges, { props: { edges, editable: true, toFlow: (x: number, y: number) => ({ x, y }), ...props }, global: { plugins: [i18n] }, attachTo: document.body })
  mounted.push(wrapper)
  return wrapper
}
afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
})

const hit = (wrapper: VueWrapper, id = ID) => wrapper.get(`[data-testid="edge-hit-${id}"]`)
const bend = (wrapper: VueWrapper, index = 0, id = ID) => wrapper.get(`[data-testid="edge-bend-${id}-${index}"]`)
const emitted = (wrapper: VueWrapper, name: string) => wrapper.emitted(name) ?? []

async function press(target: ReturnType<typeof hit>, init: MouseEventInit = {}) {
  await target.trigger('pointerdown', { button: 0, clientX: 40, clientY: 10, ...init })
}
async function click(target: ReturnType<typeof hit>, init: MouseEventInit = {}) {
  await target.trigger('click', { button: 0, clientX: 40, clientY: 10, ...init })
}

describe('a click on a line', () => {
  it('sets a bend point on a selected line', async () => {
    const wrapper = mountEdges([draw()])
    await press(hit(wrapper))
    await click(hit(wrapper))
    expect(emitted(wrapper, 'bendAdded')).toEqual([[ID, { x: 40 * 0.75, y: 10 * 0.75 }]])
    expect(emitted(wrapper, 'select')).toEqual([[ID]])
  })

  it('only selects a line that was not selected when the pointer went down', async () => {
    const wrapper = mountEdges([draw({ selected: false })])
    await press(hit(wrapper))
    await click(hit(wrapper))
    expect(emitted(wrapper, 'bendAdded')).toHaveLength(0)
    expect(emitted(wrapper, 'select')).toEqual([[ID]])
  })

  it('sets a point on the second click of a line that the first one selected', async () => {
    const wrapper = mountEdges([draw({ selected: false })])
    await press(hit(wrapper))
    await click(hit(wrapper))
    await wrapper.setProps({ edges: [draw({ selected: true })] })
    await press(hit(wrapper))
    await click(hit(wrapper))
    expect(emitted(wrapper, 'bendAdded')).toHaveLength(1)
  })

  it.each([
    [0, 0, true],
    [3, 0, true],
    [2, 2, true],
    [4, 0, false],
    [0, 4, false],
    [3, 3, false],
  ])('moved by %i and %i px between press and release sets a point: %s', async (dx, dy, sets) => {
    const wrapper = mountEdges([draw()])
    await press(hit(wrapper))
    await click(hit(wrapper), { clientX: 40 + dx, clientY: 10 + dy })
    expect(emitted(wrapper, 'bendAdded')).toHaveLength(sets ? 1 : 0)
  })

  it.each([
    ['the right button', { button: 2 }],
    ['the middle button', { button: 1 }],
    ['Ctrl', { ctrlKey: true }],
    ['Alt', { altKey: true }],
    ['Meta', { metaKey: true }],
  ])('sets no point with %s', async (_name, init) => {
    const wrapper = mountEdges([draw()])
    await press(hit(wrapper), init)
    await click(hit(wrapper), init)
    expect(emitted(wrapper, 'bendAdded')).toHaveLength(0)
  })

  it('sets a point with Shift held', async () => {
    const wrapper = mountEdges([draw()])
    await press(hit(wrapper), { shiftKey: true })
    await click(hit(wrapper), { shiftKey: true })
    expect(emitted(wrapper, 'bendAdded')).toHaveLength(1)
  })

  it('sets no point when the press was on another line', async () => {
    const wrapper = mountEdges([draw(), draw({}, OTHER)])
    await press(hit(wrapper, OTHER))
    await click(hit(wrapper))
    expect(emitted(wrapper, 'bendAdded')).toHaveLength(0)
  })

  it('only selects at a click without a press, as an assistive technology makes it', async () => {
    const wrapper = mountEdges([draw()])
    await click(hit(wrapper))
    expect(emitted(wrapper, 'bendAdded')).toHaveLength(0)
    expect(emitted(wrapper, 'select')).toEqual([[ID]])
  })

  it('counts a press while the context menu is open as on an unselected line', async () => {
    const wrapper = mountEdges([draw()], { menuOpen: true })
    await press(hit(wrapper))
    await click(hit(wrapper))
    expect(emitted(wrapper, 'bendAdded')).toHaveLength(0)
  })

  it('sets no point on a hierarchy line, for a reader and on a line that is not interactive', async () => {
    const hierarchy = mountEdges([draw({ hierarchy: true })])
    await press(hit(hierarchy))
    await click(hit(hierarchy))
    const reader = mountEdges([draw()], { editable: false })
    await press(hit(reader))
    await click(hit(reader))
    expect(emitted(hierarchy, 'bendAdded')).toHaveLength(0)
    expect(emitted(reader, 'bendAdded')).toHaveLength(0)
    expect(reader.findAll('[data-testid^="edge-bend-"]')).toHaveLength(0)
    const plain = mountEdges([draw()], { interactive: false })
    expect(plain.find('[data-testid^="edge-hit-"]').exists()).toBe(false)
  })

  it('counts a double click once, a triple click once, and a double click on an unselected line sets one', async () => {
    const wrapper = mountEdges([draw()])
    await press(hit(wrapper))
    await click(hit(wrapper), { detail: 1 })
    await press(hit(wrapper))
    await click(hit(wrapper), { detail: 2 })
    await press(hit(wrapper))
    await click(hit(wrapper), { detail: 3 })
    expect(emitted(wrapper, 'bendAdded')).toHaveLength(1)
    // the double click on a line that is not selected: the first click selects, the second sets
    const fresh = mountEdges([draw({ selected: false })])
    await press(hit(fresh))
    await click(hit(fresh), { detail: 1 })
    await fresh.setProps({ edges: [draw({ selected: true })] })
    await press(hit(fresh))
    await click(hit(fresh), { detail: 2 })
    expect(emitted(fresh, 'bendAdded')).toHaveLength(1)
  })

  it('has no listener for a double click on the line or the handle', async () => {
    const wrapper = mountEdges([draw()])
    await hit(wrapper).trigger('dblclick', { clientX: 40, clientY: 10 })
    await bend(wrapper).trigger('dblclick')
    expect(emitted(wrapper, 'bendAdded')).toHaveLength(0)
    expect(emitted(wrapper, 'bendRemoved')).toHaveLength(0)
  })

  it('selects on a click of the indicator and sets no point, also on a selected line', async () => {
    const wrapper = mountEdges([draw({ nCount: 2 })])
    const indicator = wrapper.get(`[data-testid="edge-indicator-${ID}"]`)
    await indicator.trigger('pointerdown', { button: 0 })
    await indicator.trigger('click', { button: 0 })
    await indicator.trigger('dblclick')
    expect(emitted(wrapper, 'bendAdded')).toHaveLength(0)
    expect(emitted(wrapper, 'select')).toEqual([[ID]])
    expect(emitted(wrapper, 'indicator')).toEqual([[ID]])
  })

  it('stops the click, so that the pane does not clear the selection', async () => {
    const wrapper = mountEdges([draw()])
    let reached = false
    document.body.addEventListener('click', () => (reached = true), { once: true })
    await click(hit(wrapper))
    expect(reached).toBe(false)
  })
})

describe('a click on a bend point', () => {
  it('removes it, selects the edge and puts the focus on the line', async () => {
    const wrapper = mountEdges([draw()])
    await bend(wrapper).trigger('pointerdown', { button: 0, clientX: 5, clientY: 5 })
    window.dispatchEvent(new MouseEvent('pointerup', { clientX: 5, clientY: 5 }))
    await click(bend(wrapper), { clientX: 5, clientY: 5 })
    await wrapper.vm.$nextTick()
    await wrapper.vm.$nextTick()
    expect(emitted(wrapper, 'bendRemoved')).toEqual([[ID, 0]])
    expect(emitted(wrapper, 'bendDrag')).toHaveLength(0)
    expect(document.activeElement).toBe(hit(wrapper).element)
  })

  it.each([
    [3, 0, true],
    [4, 0, false],
  ])('moved by %i and %i px it is a click: %s', async (dx, dy, isClick) => {
    const wrapper = mountEdges([draw()])
    await bend(wrapper).trigger('pointerdown', { button: 0, clientX: 5, clientY: 5 })
    window.dispatchEvent(new MouseEvent('pointermove', { clientX: 5 + dx, clientY: 5 + dy }))
    window.dispatchEvent(new MouseEvent('pointerup', { clientX: 5 + dx, clientY: 5 + dy }))
    await click(bend(wrapper), { clientX: 5 + dx, clientY: 5 + dy })
    expect(emitted(wrapper, 'bendRemoved')).toHaveLength(isClick ? 1 : 0)
    expect(emitted(wrapper, 'bendDrag')).toHaveLength(isClick ? 0 : 1)
    expect(emitted(wrapper, 'bendDrop')).toHaveLength(isClick ? 0 : 1)
  })

  it('removes one point for a double click and adds none', async () => {
    const wrapper = mountEdges([draw()])
    await bend(wrapper).trigger('pointerdown', { button: 0 })
    window.dispatchEvent(new MouseEvent('pointerup'))
    await click(bend(wrapper), { detail: 1 })
    // the second press hits the line, as the handle is gone
    await press(hit(wrapper))
    await click(hit(wrapper), { detail: 2 })
    expect(emitted(wrapper, 'bendRemoved')).toHaveLength(1)
    expect(emitted(wrapper, 'bendAdded')).toHaveLength(0)
  })

  it('removes a point at a click without a press, as a screen reader activates the button', async () => {
    const wrapper = mountEdges([draw()])
    await click(bend(wrapper))
    expect(emitted(wrapper, 'bendRemoved')).toEqual([[ID, 0]])
  })

  it('does not start a drag with the right button or with Ctrl', async () => {
    const wrapper = mountEdges([draw()])
    await bend(wrapper).trigger('pointerdown', { button: 2 })
    await bend(wrapper).trigger('pointerdown', { button: 0, ctrlKey: true })
    window.dispatchEvent(new MouseEvent('pointermove', { clientX: 90, clientY: 90 }))
    expect(emitted(wrapper, 'bendDrag')).toHaveLength(0)
  })

  it('shows no handle to a reader or on an edge that is not selected', () => {
    expect(mountEdges([draw()], { editable: false }).findAll('[data-testid^="edge-bend-"]')).toHaveLength(0)
    expect(mountEdges([draw({ selected: false })]).findAll('[data-testid^="edge-bend-"]')).toHaveLength(0)
  })
})

describe('a drag of a bend point', () => {
  it('sends the places while it moves and the end once, and the click that follows removes nothing', async () => {
    const wrapper = mountEdges([draw()])
    await bend(wrapper).trigger('pointerdown', { button: 0, clientX: 100, clientY: 0 })
    window.dispatchEvent(new MouseEvent('pointermove', { clientX: 104, clientY: 0 }))
    window.dispatchEvent(new MouseEvent('pointermove', { clientX: 150, clientY: 40 }))
    window.dispatchEvent(new MouseEvent('pointerup', { clientX: 150, clientY: 40 }))
    await click(bend(wrapper), { clientX: 150, clientY: 40 })
    expect(emitted(wrapper, 'bendDrag')).toEqual([[ID, 0, { x: 78, y: 0 }], [ID, 0, { x: 112.5, y: 30 }]])
    expect(emitted(wrapper, 'bendDrop')).toEqual([[ID, 0]])
    expect(emitted(wrapper, 'bendRemoved')).toHaveLength(0)
  })

  it('ends without a result on pointercancel', async () => {
    const wrapper = mountEdges([draw()])
    await bend(wrapper).trigger('pointerdown', { button: 0, clientX: 100, clientY: 0 })
    window.dispatchEvent(new MouseEvent('pointermove', { clientX: 150, clientY: 40 }))
    window.dispatchEvent(new MouseEvent('pointercancel'))
    window.dispatchEvent(new MouseEvent('pointermove', { clientX: 190, clientY: 80 }))
    expect(emitted(wrapper, 'bendCancel')).toHaveLength(1)
    expect(emitted(wrapper, 'bendDrop')).toHaveLength(0)
    expect(emitted(wrapper, 'bendDrag')).toHaveLength(1)
  })

  it('ends when the canvas drops its draft, when write access is lost, and when it is unmounted', async () => {
    const wrapper = mountEdges([draw()], { dragging: false })
    await bend(wrapper).trigger('pointerdown', { button: 0, clientX: 100, clientY: 0 })
    await wrapper.setProps({ dragging: true })
    window.dispatchEvent(new MouseEvent('pointermove', { clientX: 150, clientY: 40 }))
    await wrapper.setProps({ dragging: false })
    window.dispatchEvent(new MouseEvent('pointermove', { clientX: 190, clientY: 80 }))
    window.dispatchEvent(new MouseEvent('pointerup'))
    expect(emitted(wrapper, 'bendDrag')).toHaveLength(1)
    expect(emitted(wrapper, 'bendDrop')).toHaveLength(0)

    const readOnly = mountEdges([draw()])
    await bend(readOnly).trigger('pointerdown', { button: 0, clientX: 100, clientY: 0 })
    await readOnly.setProps({ editable: false })
    window.dispatchEvent(new MouseEvent('pointermove', { clientX: 150, clientY: 40 }))
    expect(emitted(readOnly, 'bendDrag')).toHaveLength(0)

    const gone = mountEdges([draw()])
    await bend(gone).trigger('pointerdown', { button: 0, clientX: 100, clientY: 0 })
    gone.unmount()
    mounted.splice(mounted.indexOf(gone), 1)
    window.dispatchEvent(new MouseEvent('pointermove', { clientX: 150, clientY: 40 }))
    expect(emitted(gone, 'bendDrag')).toHaveLength(0)
  })
})

describe('the keyboard on a bend point', () => {
  const key = (wrapper: VueWrapper, name: string, init: KeyboardEventInit = {}) => {
    const event = new KeyboardEvent('keydown', { key: name, bubbles: true, cancelable: true, ...init })
    let reached = false
    document.body.addEventListener('keydown', () => (reached = true), { once: true })
    bend(wrapper).element.dispatchEvent(event)
    return { event, reached }
  }

  it('is a button with a name, after its line and indicator in the tab order', () => {
    const wrapper = mountEdges([draw({ nCount: 2, bends: [{ x: 100, y: 0 }, { x: 150, y: 10 }] })])
    const handle = bend(wrapper, 1)
    expect(handle.attributes('role')).toBe('button')
    expect(handle.attributes('tabindex')).toBe('0')
    expect(handle.attributes('aria-label')).toBe('Bend point 2 of 2, SAP ERP → CRM Cloud')
    const order = [...wrapper.element.querySelectorAll('[tabindex="0"]')].map((element) => element.getAttribute('data-testid'))
    expect(order).toEqual([`edge-hit-${ID}`, `edge-indicator-${ID}`, `edge-bend-${ID}-0`, `edge-bend-${ID}-1`])
  })

  it.each([
    ['ArrowLeft', false],
    ['ArrowRight', true],
    ['ArrowUp', false],
    ['ArrowDown', true],
  ])('moves with %s (Shift: %s), prevents scrolling and stops the key', async (name, shift) => {
    const wrapper = mountEdges([draw()])
    const { event, reached } = key(wrapper, name, { shiftKey: shift })
    expect(emitted(wrapper, 'bendNudged')).toEqual([[ID, 0, name, shift]])
    expect(event.defaultPrevented).toBe(true)
    expect(reached).toBe(false)
  })

  it.each(['Delete', 'Enter', ' '])('removes the point with %j without reaching the canvas, and the focus goes to the line', async (name) => {
    const wrapper = mountEdges([draw()])
    const { reached } = key(wrapper, name)
    await wrapper.vm.$nextTick()
    await wrapper.vm.$nextTick()
    expect(emitted(wrapper, 'bendRemoved')).toEqual([[ID, 0]])
    expect(reached).toBe(false)
    expect(document.activeElement).toBe(hit(wrapper).element)
  })

  it('lets Ctrl+Delete, Escape, Ctrl+Z and G go on to the canvas', () => {
    const wrapper = mountEdges([draw()])
    for (const [name, init] of [['Delete', { ctrlKey: true }], ['Escape', {}], ['z', { ctrlKey: true }], ['g', {}]] as const) {
      expect(key(wrapper, name, init).reached).toBe(true)
    }
    expect(emitted(wrapper, 'bendRemoved')).toHaveLength(0)
    expect(emitted(wrapper, 'bendNudged')).toHaveLength(0)
  })

  it.each([
    ['ContextMenu', {}],
    ['F10', { shiftKey: true }],
  ])('opens the menu of the handle with %s and stops the key', (name, init) => {
    const wrapper = mountEdges([draw()])
    const { reached } = key(wrapper, name, init)
    expect(emitted(wrapper, 'bendMenu')).toHaveLength(1)
    expect(emitted(wrapper, 'bendMenu')[0]!.slice(0, 2)).toEqual([ID, 0])
    expect(reached).toBe(false)
  })

  it('does not open the menu with F10 alone', () => {
    const wrapper = mountEdges([draw()])
    key(wrapper, 'F10')
    expect(emitted(wrapper, 'bendMenu')).toHaveLength(0)
  })

  it('puts the focus on the line when the focused handle is removed by another person', async () => {
    const wrapper = mountEdges([draw({ bends: [{ x: 100, y: 0 }, { x: 150, y: 10 }] })])
    bend(wrapper, 1).element.dispatchEvent(new FocusEvent('focus'))
    ;(bend(wrapper, 1).element as unknown as SVGElement).focus()
    await wrapper.setProps({ edges: [draw({ bends: [{ x: 100, y: 0 }] })] })
    await wrapper.vm.$nextTick()
    await wrapper.vm.$nextTick()
    expect(document.activeElement).toBe(hit(wrapper).element)
  })
})

describe('the colours', () => {
  it('draws the name of the connection and the number of the indicator in the text colour, the handle with the colour of the background', () => {
    const wrapper = mountEdges([draw({ nCount: 3 })])
    expect(wrapper.get('[data-testid="edge-label"]').attributes('fill')).toBe('var(--ui-text)')
    expect(wrapper.get('[data-testid="edge-indicator-count"]').attributes('fill')).toBe('var(--ui-text)')
    expect(wrapper.get('[data-testid="edge-label"]').classes()).not.toContain('fill-default')
    expect(bend(wrapper).get('circle.bend-dot').attributes('fill')).toBe('var(--ui-bg)')
    expect(bend(wrapper).get('circle.bend-dot').attributes('stroke')).toBe('var(--ui-primary)')
  })

  it('keeps the size of a handle on the screen at any zoom and gives it a target area of 24 px', () => {
    const wrapper = mountEdges([draw()], { zoom: 0.5 })
    expect(bend(wrapper).attributes('transform')).toBe('translate(133.33333333333331 0) scale(2)')
    expect(Number(bend(wrapper).get('circle').attributes('r')) * 2).toBe(24)
  })
})

// the arcs at crossings (US-122, design D4 of us-122-connection-routing), drawn on the line with the greater ID
describe('the crossing of two lines', () => {
  const across = [draw({ id: 'a', selected: false, route: straightRoute([{ x: 100, y: 0 }, { x: 100, y: 100 }]), bends: [] }), draw({ id: 'b', selected: false, route: straightRoute([{ x: 0, y: 50 }, { x: 200, y: 50 }]), bends: [] })]
  const pathOf = (wrapper: VueWrapper, id: string) => wrapper.get(`[data-testid="edge-${id}"] path`).attributes('d')

  it('draws a small arc on the line with the greater ID only', () => {
    const wrapper = mountEdges(across)
    expect(pathOf(wrapper, 'b')).toMatch(/ A\d/)
    expect(pathOf(wrapper, 'a')).not.toMatch(/ A\d/)
  })

  it('draws no arc for lines that do not cross', () => {
    const wrapper = mountEdges([across[0]!, draw({ id: 'b', selected: false, route: straightRoute([{ x: 0, y: 150 }, { x: 200, y: 150 }]), bends: [] })])
    expect(pathOf(wrapper, 'b')).not.toMatch(/ A\d/)
  })

  it('draws the hierarchy line without an arc', () => {
    const wrapper = mountEdges([across[0]!, { ...across[1]!, hierarchy: true }])
    expect(pathOf(wrapper, 'b')).not.toMatch(/ A\d/)
  })
})
