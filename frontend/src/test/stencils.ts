import { flushPromises, type VueWrapper } from '@vue/test-utils'

// Helpers of the specs that place a shape through the stencil list and its pop-up (US-171, design D4 of us-171-stencil-list): the name of a new
// shape is entered in the pop-up, not in the shape. Every spec that places a shape goes through these helpers.

/** A data transfer as the browser gives it to the events of one drag. */
function transfer() {
  const data = new Map<string, string>()
  return {
    setData: (type: string, value: string) => void data.set(type.toLowerCase(), value),
    getData: (type: string) => data.get(type.toLowerCase()) ?? '',
    get types() {
      return [...data.keys()]
    },
    effectAllowed: 'all',
    dropEffect: 'none',
  }
}

/** Starts the drag of a stencil: the data transfer the canvas reads on the drop. */
export function dragStart(wrapper: VueWrapper, typeId: string) {
  const dataTransfer = transfer()
  const start = new Event('dragstart', { bubbles: true, cancelable: true })
  Object.assign(start, { dataTransfer })
  wrapper.get(`[data-testid="stencil-${typeId}"]`).element.dispatchEvent(start)
  return dataTransfer
}

/** Drags the stencil of a type onto the canvas (or the element of `target`, e.g. a note on it) at the client point (px) and lets the pop-up open. */
export async function dropStencil(wrapper: VueWrapper, typeId: string, x: number, y: number, target = '[data-testid="canvas-surface"]') {
  const dataTransfer = dragStart(wrapper, typeId)
  const event = new Event('drop', { bubbles: true, cancelable: true })
  Object.assign(event, { clientX: x, clientY: y, dataTransfer })
  wrapper.get(target).element.dispatchEvent(event)
  await flushPromises()
}

/** Clicks the stencil of a type: the pop-up opens for the center of the visible canvas. */
export async function clickStencil(wrapper: VueWrapper, typeId: string) {
  await wrapper.get(`[data-testid="stencil-${typeId}"]`).trigger('click')
  await flushPromises()
}

/**
 * Types the name into the pop-up and confirms with Enter. A name that exists already stops at the question of the pop-up; with `anyway` the
 * helper answers "Create anyway", so that a spec can use the names of the fakes.
 */
export async function nameInPopup(wrapper: VueWrapper, name: string, anyway = true) {
  const input = wrapper.get('[data-testid="stencil-popup-name"]')
  await input.setValue(name)
  await input.trigger('keydown', { key: 'Enter' })
  await flushPromises()
  // without a connection the first Enter shows the text about it, the second one creates
  if (wrapper.find('[data-testid="stencil-popup-offline"]').exists() && wrapper.find('[data-testid="stencil-popup-create"]').exists()) {
    await input.trigger('keydown', { key: 'Enter' })
    await flushPromises()
  }
  const again = wrapper.find('[data-testid="stencil-popup-create-anyway"]')
  if (anyway && again.exists()) {
    await again.trigger('click')
    await flushPromises()
  }
}

/** Places a new shape by a click on its stencil and the name in the pop-up. */
export async function placeStencil(wrapper: VueWrapper, typeId: string, name: string) {
  await clickStencil(wrapper, typeId)
  await nameInPopup(wrapper, name)
}
