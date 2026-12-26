import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defaultGridPrefs, GRID_STORAGE_KEY, gridPrefs, parseGridPrefs, reloadGridPrefs, setGridShown } from './gridPrefs'

// spec diagram/diagram-canvas "Grid of the canvas": the choice is kept on the device (US-121, design D2 of us-121-canvas-grid)
describe('the grid preference', () => {
  beforeEach(() => {
    localStorage.clear()
    reloadGridPrefs()
  })
  afterEach(() => {
    vi.restoreAllMocks()
    localStorage.clear()
    reloadGridPrefs()
  })

  it('shows the grid by default', () => {
    expect(defaultGridPrefs()).toEqual({ shown: true })
    expect(gridPrefs.shown).toBe(true)
  })

  it.each([
    [null, true],
    [undefined, true],
    ['', true],
    ['{"shown":false}', false],
    ['{"shown":true}', true],
    ['{"shown":"no"}', true],
    ['{}', true],
    ['[]', true],
    ['null', true],
    ['{damaged', true],
  ])('reads %s as shown: %s', (raw, shown) => {
    expect(parseGridPrefs(raw).shown).toBe(shown)
  })

  it('keeps the choice and reads it again', () => {
    setGridShown(false)
    expect(localStorage.getItem(GRID_STORAGE_KEY)).toBe('{"shown":false}')
    gridPrefs.shown = true
    reloadGridPrefs()
    expect(gridPrefs.shown).toBe(false)
    setGridShown(true)
    reloadGridPrefs()
    expect(gridPrefs.shown).toBe(true)
  })

  it('works for the page when the storage refuses to write', () => {
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
      throw new Error('blocked')
    })
    expect(() => setGridShown(false)).not.toThrow()
    expect(gridPrefs.shown).toBe(false)
  })

  it('gives the default when the storage refuses to read', () => {
    setGridShown(false)
    vi.spyOn(Storage.prototype, 'getItem').mockImplementation(() => {
      throw new Error('blocked')
    })
    reloadGridPrefs()
    expect(gridPrefs.shown).toBe(true)
  })
})
