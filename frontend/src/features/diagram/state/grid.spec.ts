import { describe, expect, it } from 'vitest'
import { GRID, GRID_MAJOR, nextLine, snap, snapBox } from './grid'

// spec diagram/diagram-canvas "Shapes snap to the grid" (US-121, design D1 of us-121-canvas-grid)
describe('the grid', () => {
  it('has the lines of the design', () => {
    expect(GRID).toBe(5)
    expect(GRID_MAJOR).toBe(25)
  })

  it.each([
    [0, 0],
    [2.49, 0],
    [2.5, 5],
    [2.51, 5],
    [7.4, 5],
    [302.4, 300],
    [302.5, 305],
    [82.4, 80],
    [82.5, 85],
    [-2.49, 0],
    [-2.5, 0],
    [-2.51, -5],
    [99_997.5, 100_000],
    [99_997.49, 99_995],
    [-99_997.5, -99_995],
    [-99_997.51, -100_000],
    [100_000, 100_000],
    [-100_000, -100_000],
  ])('snaps %f to %f', (value, expected) => {
    expect(snap(value)).toBe(expected)
  })

  it('never gives a negative zero', () => {
    expect(Object.is(snap(-2.5), 0)).toBe(true)
    expect(Object.is(snap(-1), 0)).toBe(true)
  })

  it.each([
    [{ x: 12, y: 13, width: 106, height: 48 }, { x: 10, y: 15, width: 110, height: 45 }],
    [{ x: 10, y: 15, width: 0, height: 0 }, { x: 10, y: 15, width: 5, height: 5 }],
    [{ x: 10, y: 15, width: 2.4, height: 2.4 }, { x: 10, y: 15, width: 5, height: 5 }],
    [{ x: 10, y: 15, width: 5, height: 5 }, { x: 10, y: 15, width: 5, height: 5 }],
    [{ x: 10, y: 15, width: 7.4, height: 7.5 }, { x: 10, y: 15, width: 5, height: 10 }],
    [{ x: 9_990, y: 0, width: 10_010, height: 1 }, { x: 9_990, y: 0, width: 10_000, height: 5 }],
    [{ x: -3, y: -3, width: 90, height: 30 }, { x: -5, y: -5, width: 90, height: 30 }],
  ])('snaps the box %j', (box, expected) => {
    expect(snapBox(box)).toEqual(expected)
  })

  it.each([
    [7, 'after', 5, 10],
    [7, 'before', 5, 5],
    [10, 'after', 5, 15],
    [10, 'before', 5, 5],
    [-7, 'after', 5, -5],
    [-7, 'before', 5, -10],
    [-5, 'after', 5, 0],
    [0, 'before', 5, -5],
    [7, 'after', 25, 25],
    [7, 'before', 25, 0],
    [25, 'after', 25, 50],
    [25, 'before', 25, 0],
    [-7, 'after', 25, 0],
    [-7, 'before', 25, -25],
    [99_995, 'after', 5, 100_000],
    [100_000, 'after', 5, 100_000],
    [100_000, 'after', 25, 100_000],
    [-100_000, 'before', 5, -100_000],
    [-99_995, 'before', 25, -100_000],
  ] as const)('goes from %f %s by %i to %f', (value, direction, step, expected) => {
    expect(nextLine(value, direction, step)).toBe(expected)
  })

  it('goes one grid step by default and never gives a negative zero', () => {
    expect(nextLine(7, 'after')).toBe(10)
    expect(Object.is(nextLine(-5, 'after'), 0)).toBe(true)
  })
})
