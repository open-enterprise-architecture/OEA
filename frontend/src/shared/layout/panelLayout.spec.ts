import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import {
  clampLogHeight,
  clampWidth,
  defaultPrefs,
  layout,
  limitedLogHeight,
  limitedWidth,
  LOG_LIMITS,
  LOG_STRIP,
  logHeightLimit,
  setBodyHeight,
  setLogCollapsed,
  setLogHeight,
  shownLogHeight,
  WORK_AREA_MIN_HEIGHT,
  parsePrefs,
  PANEL_LIMITS,
  reloadLayout,
  setCollapsed,
  setWidth,
  shownWidths,
  STORAGE_KEY,
  WORK_AREA_MIN,
  widthLimit,
  type LayoutPrefs,
} from './panelLayout'

function prefs(explorer: number, properties: number, collapsed: { explorer?: boolean; properties?: boolean } = {}, log: LayoutPrefs['log'] = { height: 200, collapsed: true }): LayoutPrefs {
  return {
    explorer: { width: explorer, collapsed: collapsed.explorer === true },
    properties: { width: properties, collapsed: collapsed.properties === true },
    log,
  }
}

describe('widths of the panels', () => {
  it.each([
    ['explorer', 199, 200],
    ['explorer', 200, 200],
    ['explorer', 480, 480],
    ['explorer', 481, 480],
    ['properties', 259, 260],
    ['properties', 260, 260],
    ['properties', 560, 560],
    ['properties', 561, 560],
  ] as const)('%s %i becomes %i', (panel, wanted, expected) => {
    expect(clampWidth(panel, wanted)).toBe(expected)
  })

  it.each([['text'], [-1], [Number.NaN], [undefined], [null]])('falls back to the default for %s', (value) => {
    expect(clampWidth('explorer', value)).toBe(288)
    expect(clampWidth('properties', value)).toBe(320)
  })
})

describe('the work area', () => {
  const widths = (panel: 'explorer' | 'properties') => [PANEL_LIMITS[panel].min, PANEL_LIMITS[panel].default, PANEL_LIMITS[panel].max]
  const combinations = widths('explorer').flatMap((explorer) => widths('properties').map((properties) => [explorer, properties] as const))

  it.each(combinations.flatMap(([explorer, properties]) => [1024, 1100, 1280, 1920].map((window) => [explorer, properties, window] as const)))(
    'is never below 480 with %i and %i at %i px',
    (explorer, properties, window) => {
      const result = shownWidths(window, prefs(explorer, properties))
      expect(result.workArea).toBeGreaterThanOrEqual(WORK_AREA_MIN)
      expect(result.explorer).toBeGreaterThanOrEqual(200)
      expect(result.properties).toBeGreaterThanOrEqual(260)
    },
  )

  it('shows 284 and 260 px at 1,024 px with both maxima, the work area at its minimum', () => {
    expect(shownWidths(1024, prefs(480, 560))).toEqual({ explorer: 284, properties: 260, workArea: 480 })
  })

  it('shrinks the properties first and leaves the explorer at its chosen width while that suffices', () => {
    expect(shownWidths(1050, prefs(288, 320))).toEqual({ explorer: 288, properties: 282, workArea: 480 })
  })

  it('shows the chosen widths again in a wider window', () => {
    expect(shownWidths(1024, prefs(480, 560)).explorer).toBe(284)
    expect(shownWidths(1920, prefs(480, 560))).toEqual({ explorer: 480, properties: 560, workArea: 880 })
  })

  it('counts the strip of a collapsed panel and shrinks nothing of it', () => {
    expect(shownWidths(1024, prefs(480, 560, { properties: true }))).toEqual({ explorer: 480, properties: 40, workArea: 504 })
    expect(shownWidths(1024, prefs(480, 560, { explorer: true, properties: true })).workArea).toBe(944)
  })

  it('limits a drag where the work area reaches its minimum and leaves the other panel', () => {
    const current = prefs(288, 320)
    // 1,100 - 480 - 320 = 300 for the explorer; the properties panel keeps its 320
    expect(widthLimit('explorer', 1100, current)).toBe(300)
    expect(limitedWidth('explorer', 400, 1100, current)).toBe(300)
    expect(limitedWidth('explorer', 300, 1100, current)).toBe(300)
    expect(limitedWidth('explorer', 301, 1100, current)).toBe(300)
    expect(limitedWidth('explorer', 299, 1100, current)).toBe(299)
    expect(limitedWidth('explorer', 150, 1100, current)).toBe(200)
    expect(limitedWidth('explorer', 600, 1920, current)).toBe(480)
    // at 1,024 px the properties panel is shown at its minimum, so the explorer may take 284
    expect(widthLimit('explorer', 1024, current)).toBe(284)
    expect(current.properties.width).toBe(320)
  })
})

describe('storage', () => {
  beforeEach(() => localStorage.clear())
  afterEach(() => vi.unstubAllGlobals())

  it('reads what was stored', () => {
    expect(parsePrefs(JSON.stringify({ explorer: { width: 400, collapsed: false }, properties: { width: 300, collapsed: true } }))).toEqual(prefs(400, 300, { properties: true }))
  })

  it.each([
    ['damaged JSON', '{"explorer":'],
    ['no JSON object', '42'],
    ['null', 'null'],
    ['empty', ''],
  ])('falls back to the default for %s', (_name, raw) => {
    expect(parsePrefs(raw)).toEqual(defaultPrefs())
  })

  it('falls back for missing keys, text and negative values, per panel', () => {
    expect(parsePrefs(JSON.stringify({ explorer: { width: 'wide', collapsed: 'yes' }, properties: { width: -5 } }))).toEqual(defaultPrefs())
    expect(parsePrefs(JSON.stringify({ explorer: { width: 400 } }))).toEqual({ ...defaultPrefs(), explorer: { width: 400, collapsed: false } })
  })

  it('takes out-of-range widths into the limits', () => {
    expect(parsePrefs(JSON.stringify({ explorer: { width: 9000 }, properties: { width: 1 } }))).toEqual(prefs(480, 260))
  })

  it('keeps width and collapsed state on the device and reads them again', () => {
    setWidth('explorer', 400)
    setCollapsed('properties', true)
    expect(JSON.parse(localStorage.getItem(STORAGE_KEY)!)).toEqual({ explorer: { width: 400, collapsed: false }, properties: { width: 320, collapsed: true }, log: { height: 200, collapsed: true } })
    layout.explorer.width = 1
    reloadLayout()
    expect(layout.explorer.width).toBe(400)
    expect(layout.properties.collapsed).toBe(true)
    setCollapsed('properties', false)
    setWidth('explorer', 288)
  })

  it('does not break the page when the storage throws', () => {
    vi.stubGlobal('localStorage', {
      getItem: () => {
        throw new Error('blocked')
      },
      setItem: () => {
        throw new Error('full')
      },
    })
    expect(() => reloadLayout()).not.toThrow()
    expect(() => setWidth('explorer', 300)).not.toThrow()
    expect(layout.explorer.width).toBe(300)
    setWidth('explorer', 288)
  })
})

// US-172, design D5 of us-172-message-log
describe('the message log', () => {
  beforeEach(() => localStorage.clear())

  it.each([
    [119, 120],
    [120, 120],
    [480, 480],
    [481, 480],
  ])('takes a height of %i into the limits: %i', (wanted, expected) => {
    expect(clampLogHeight(wanted)).toBe(expected)
  })

  it.each([['text'], [-1], [Number.NaN], [undefined], [null]])('falls back to the default height for %s', (value) => {
    expect(clampLogHeight(value)).toBe(200)
  })

  it('is collapsed with a height of 200 px until the person opens it', () => {
    expect(defaultPrefs().log).toEqual({ height: 200, collapsed: true })
  })

  it.each([
    // body height, chosen height, expected shown height: the work area keeps 240 px
    [900, 200, 200],
    [440, 200, 200],
    [439, 200, 199],
    [400, 480, 160],
    [376, 200, 136],
    [360, 200, 120],
    [300, 200, 60],
    [276, 200, 36],
    [100, 200, 36],
  ])('shows in a body of %i px the chosen %i px as %i px', (body, chosen, expected) => {
    const current = prefs(288, 320, {}, { height: chosen, collapsed: false })
    expect(shownLogHeight(body, current)).toBe(expected)
    // the work area above keeps 240 px, unless the strip alone is left
    if (expected > LOG_STRIP) expect(body - expected).toBeGreaterThanOrEqual(WORK_AREA_MIN_HEIGHT)
  })

  it('keeps 240 px for the work area at the edge of the rule (440 and 439 px)', () => {
    const current = prefs(288, 320, {}, { height: 200, collapsed: false })
    expect(shownLogHeight(440, current)).toBe(200)
    expect(440 - shownLogHeight(440, current)).toBe(240)
    // one px less of body: the log gives up one px, so that the work area stays at 240 and never reaches 239
    expect(shownLogHeight(439, current)).toBe(199)
    expect(439 - shownLogHeight(439, current)).toBe(240)
  })

  it('shows the strip when collapsed, and the chosen height again in a taller body', () => {
    const open = prefs(288, 320, {}, { height: 300, collapsed: false })
    expect(shownLogHeight(500, open)).toBe(260)
    expect(shownLogHeight(900, open)).toBe(300)
    expect(shownLogHeight(900, { ...open, log: { height: 300, collapsed: true } })).toBe(LOG_STRIP)
  })

  it.each([
    [900, 480],
    [721, 480],
    [720, 480],
    [719, 479],
    [360, 120],
    [200, 120],
  ])('lets the edge enlarge the log in a body of %i px to at most %i px', (body, max) => {
    expect(logHeightLimit(body)).toBe(max)
    expect(limitedLogHeight(10_000, body)).toBe(max)
    expect(limitedLogHeight(1, body)).toBe(LOG_LIMITS.min)
  })

  it('keeps height and state on the device and reads them again; the side panels stay', () => {
    setLogHeight(320)
    setLogCollapsed(false)
    expect(JSON.parse(localStorage.getItem(STORAGE_KEY)!).log).toEqual({ height: 320, collapsed: false })
    layout.log.height = 1
    reloadLayout()
    expect(layout.log).toEqual({ height: 320, collapsed: false })
    expect(layout.explorer.width).toBe(288)
    setLogHeight(200)
    setLogCollapsed(true)
  })

  it.each([
    ['a missing entry', { explorer: { width: 400 } }],
    ['text', { explorer: { width: 400 }, log: 'open' }],
    ['null', { explorer: { width: 400 }, log: null }],
  ])('gives the default for %s and keeps the entries of the side panels', (_name, stored) => {
    const parsed = parsePrefs(JSON.stringify(stored))
    expect(parsed.log).toEqual({ height: 200, collapsed: true })
    expect(parsed.explorer.width).toBe(400)
  })

  it('takes damaged values of the entry into the limits and keeps the rest', () => {
    expect(parsePrefs(JSON.stringify({ log: { height: 9000, collapsed: false } })).log).toEqual({ height: 480, collapsed: false })
    expect(parsePrefs(JSON.stringify({ log: { height: 'tall', collapsed: 'yes' } })).log).toEqual({ height: 200, collapsed: true })
    expect(parsePrefs(JSON.stringify({ log: { height: 50 } })).log).toEqual({ height: 120, collapsed: true })
  })

  it('ignores a body height that is no positive number', () => {
    setBodyHeight(500)
    setBodyHeight(0)
    setBodyHeight(Number.NaN)
    expect(shownLogHeight(500, prefs(288, 320, {}, { height: 480, collapsed: false }))).toBe(260)
  })
})
