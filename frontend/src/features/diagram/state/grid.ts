// The grid of the canvas (US-121, design D1 of us-121-canvas-grid): pure functions in pt. Shapes snap to a grid of 5 pt; every
// fifth line (25 pt) is drawn stronger. The limits of the contract (position +-100 000, size at most 10 000) are multiples of 5,
// so a snapped value stays within them.

/** The distance of the grid lines in pt. */
export const GRID = 5
/** The distance of the stronger lines in pt. */
export const GRID_MAJOR = 25

const POSITION_LIMIT = 100_000
const SIZE_LIMIT = 10_000

/** `value` without a negative zero. */
const plain = (value: number): number => value + 0

/** The nearest grid line; a value exactly between two lines goes to the larger one (2.5 to 5, -2.5 to 0). */
export function snap(value: number): number {
  return plain(Math.round(value / GRID) * GRID)
}

/** The box with all four edges on the grid; width and height are at least one grid step. */
export function snapBox(box: { x: number; y: number; width: number; height: number }): { x: number; y: number; width: number; height: number } {
  const x = snap(box.x)
  const y = snap(box.y)
  const width = Math.min(SIZE_LIMIT, Math.max(GRID, snap(box.x + box.width) - x))
  const height = Math.min(SIZE_LIMIT, Math.max(GRID, snap(box.y + box.height) - y))
  return { x, y, width, height }
}

/**
 * The next line of a grid of `step` pt (the grid or the stronger lines) beyond `value` in the direction, within the limits of the
 * position; on a line the next one is `step` away.
 */
export function nextLine(value: number, direction: 'before' | 'after', step: number = GRID): number {
  const line = direction === 'after' ? (Math.floor(value / step) + 1) * step : (Math.ceil(value / step) - 1) * step
  return plain(Math.min(POSITION_LIMIT, Math.max(-POSITION_LIMIT, line)))
}

const rounded = (value: number): number => plain(Math.round(value * 100) / 100)

/** The grid line nearest to `value` of a grid shifted by `offset` pt (a vertical pool is laid out in a frame whose lines lie shifted). */
export function snapAt(value: number, offset: number): number {
  return rounded(snap(value - offset) + offset)
}

/** The last line of the shifted grid at or before `value`. */
export function lineBefore(value: number, offset = 0): number {
  return rounded(Math.floor(rounded(value - offset) / GRID) * GRID + offset)
}

/** The first line of the shifted grid at or after `value`. */
export function lineAfter(value: number, offset = 0): number {
  return rounded(Math.ceil(rounded(value - offset) / GRID) * GRID + offset)
}
