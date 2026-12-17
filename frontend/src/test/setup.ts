import { config } from '@vue/test-utils'
import { afterEach, beforeEach } from 'vitest'
import { i18n, setLanguage } from '../i18n'
import { clearLabels } from '../i18n/labels'
import { resetCapabilities } from '../features/documentation/state/rendering/capabilities'
import { resetSpellScheduler } from '../features/documentation/state/spellScheduler'

// jsdom has no layout: the canvas library (Vue Flow, SCR-021) observes the size of its elements and reads the
// transform of its viewport, which stay at their start values here
class ResizeObserverStub {
  observe() {}
  unobserve() {}
  disconnect() {}
}
globalThis.ResizeObserver ??= ResizeObserverStub
// jsdom has no layout either for ranges: the editor of the documentation (ProseMirror, SCR-069) scrolls the cursor into view
const noRects = { length: 0, item: () => null, [Symbol.iterator]: function* () {} } as unknown as DOMRectList
Range.prototype.getClientRects ??= () => noRects
Range.prototype.getBoundingClientRect ??= () => new DOMRect()
const text = Text.prototype as unknown as { getClientRects?: () => DOMRectList }
text.getClientRects ??= () => noRects
globalThis.DOMMatrixReadOnly ??= class {
  m22 = 1
} as unknown as typeof DOMMatrixReadOnly

// jsdom opens real sockets: the collaboration session of a diagram page (US-161) stays at its first connection attempt in the specs,
// which give the session their own socket where they test it
class WebSocketStub {
  static readonly CONNECTING = 0
  static readonly OPEN = 1
  static readonly CLOSING = 2
  static readonly CLOSED = 3
  readyState = 0
  onopen = null
  onmessage = null
  onclose = null
  onerror = null
  send() {}
  close() {}
}
globalThis.WebSocket = WebSocketStub as unknown as typeof WebSocket

// Every spec mounts with the static texts in English unless it switches the language itself
config.global.plugins.push(i18n)

beforeEach(() => {
  setLanguage('en')
})

afterEach(() => {
  clearLabels()
  resetCapabilities()
  resetSpellScheduler()
})
