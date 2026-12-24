import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import {
  clampStencilWidth,
  CANVAS_MIN,
  defaultStencilPrefs,
  overStencilWidth,
  parseStencilPrefs,
  reloadStencilPrefs,
  setStencilsCollapsed,
  setStencilWidth,
  shownStencilWidth,
  STENCIL_LIMITS,
  STENCIL_OVER_BELOW,
  STENCIL_STORAGE_KEY,
  stencilPrefs,
  stencilsBeside,
  stencilWidthLimit,
} from './stencilLayout'

// spec diagram/stencil-list "Collapse and resize the stencil list" (US-171, design D3 of us-171-stencil-list)
describe('the width of the stencil list', () => {
  it.each([
    [159, 160],
    [160, 160],
    [200, 200],
    [360, 360],
    [361, 360],
    [100, 160],
    [500, 360],
  ])('takes %i px as %i px', (wanted, expected) => {
    expect(clampStencilWidth(wanted)).toBe(expected)
  })

  it.each([['text'], [-1], [Number.NaN], [undefined], [null]])('gives the default for %s', (value) => {
    expect(clampStencilWidth(value)).toBe(200)
  })

  it('has the limits and the default of the design', () => {
    expect(STENCIL_LIMITS).toEqual({ default: 200, min: 160, max: 360 })
    expect(CANVAS_MIN).toBe(280)
    expect(STENCIL_OVER_BELOW).toBe(440)
  })
})

describe('the space for list and canvas', () => {
  it.each([
    [undefined, true],
    [1000, true],
    [440, true],
    [439, false],
    [328, false],
    [0, false],
  ])('stands beside the canvas at %s px: %s', (space, beside) => {
    expect(stencilsBeside(space)).toBe(beside)
  })

  it.each([
    [undefined, 360],
    [1000, 360],
    [640, 360],
    [641, 360],
    [639, 359],
    [448, 168],
    [441, 161],
    [440, 160],
  ])('lets the edge go to %i - 280 px at most (space %s)', (space, limit) => {
    expect(stencilWidthLimit(space)).toBe(limit)
  })

  it('shows 168 px of a chosen width of 200 px at 448 px: the canvas keeps its 280 px', () => {
    expect(shownStencilWidth(448, 200)).toBe(168)
    expect(448 - shownStencilWidth(448, 200)).toBe(CANVAS_MIN)
  })

  it('shows the chosen width where the space allows it', () => {
    expect(shownStencilWidth(1000, 200)).toBe(200)
    expect(shownStencilWidth(undefined, 300)).toBe(300)
  })

  it('lets the list over the canvas keep room for the strip beside it', () => {
    expect(overStencilWidth(328, 200)).toBe(200)
    expect(overStencilWidth(200, 200)).toBe(152)
    expect(overStencilWidth(undefined, 200)).toBe(200)
  })
})

describe('the stored entry', () => {
  it('has a default of 200 px, expanded', () => {
    expect(defaultStencilPrefs()).toEqual({ width: 200, collapsed: false })
  })

  it.each([
    ['', { width: 200, collapsed: false }],
    ['{', { width: 200, collapsed: false }],
    ['"text"', { width: 200, collapsed: false }],
    ['null', { width: 200, collapsed: false }],
    ['{"width":"wide","collapsed":"yes"}', { width: 200, collapsed: false }],
    ['{"width":-5}', { width: 200, collapsed: false }],
    ['{"width":100,"collapsed":true}', { width: 160, collapsed: true }],
    ['{"width":999}', { width: 360, collapsed: false }],
    ['{"width":240.4,"collapsed":true}', { width: 240, collapsed: true }],
  ])('reads %j as %j', (raw, expected) => {
    expect(parseStencilPrefs(raw)).toEqual(expected)
  })

  it('reads a missing entry as the default', () => {
    expect(parseStencilPrefs(null)).toEqual(defaultStencilPrefs())
    expect(parseStencilPrefs(undefined)).toEqual(defaultStencilPrefs())
  })
})

describe('the state of the device', () => {
  beforeEach(() => {
    localStorage.clear()
    reloadStencilPrefs()
  })
  afterEach(() => {
    localStorage.clear()
    reloadStencilPrefs()
  })

  it('keeps width and collapsed state on the device, for every diagram', () => {
    setStencilWidth(250)
    setStencilsCollapsed(true)
    expect(JSON.parse(localStorage.getItem(STENCIL_STORAGE_KEY)!)).toEqual({ width: 250, collapsed: true })
    stencilPrefs.width = 1
    stencilPrefs.collapsed = false
    reloadStencilPrefs()
    expect(stencilPrefs).toEqual({ width: 250, collapsed: true })
  })

  it('takes a width into the limits when it is set', () => {
    setStencilWidth(100)
    expect(stencilPrefs.width).toBe(160)
    setStencilWidth(500)
    expect(stencilPrefs.width).toBe(360)
  })

  it('falls back to the default when the stored value is damaged', () => {
    localStorage.setItem(STENCIL_STORAGE_KEY, '{"width":')
    reloadStencilPrefs()
    expect(stencilPrefs).toEqual({ width: 200, collapsed: false })
  })
})
