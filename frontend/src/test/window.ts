import { measureWindow } from '../shared/layout/panelLayout'

// Stories and specs that need a window of another width: the layout reads `window.innerWidth`. The width is set by an own
// property of `window`, which the next story removes again (`restoreWindowWidth`), so that no story sees the width of another.

const original = Object.getOwnPropertyDescriptor(window, 'innerWidth')

export function setWindowWidth(width: number): void {
  Object.defineProperty(window, 'innerWidth', { value: width, configurable: true, writable: true })
  window.dispatchEvent(new Event('resize'))
  measureWindow()
}

export function restoreWindowWidth(): void {
  if (original) Object.defineProperty(window, 'innerWidth', original)
  measureWindow()
}
