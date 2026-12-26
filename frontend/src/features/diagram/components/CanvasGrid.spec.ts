import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import CanvasGrid from './CanvasGrid.vue'

// spec diagram/diagram-canvas "Grid of the canvas" (US-121, design D2 of us-121-canvas-grid): the lines follow pan and zoom; lines closer than 4 px are left out
const draw = (zoom: number, x = 0, y = 0) => mount(CanvasGrid, { props: { viewport: { x, y, zoom } } })

describe('CanvasGrid', () => {
  it('draws thin lines every 5 pt and stronger ones every 25 pt: 4 thin lines between two stronger ones', () => {
    const wrapper = draw(1)
    const thin = Number(wrapper.get('[data-testid="canvas-grid-thin"]').attributes('data-step'))
    const major = Number(wrapper.get('[data-testid="canvas-grid-major"]').attributes('data-step'))
    expect(thin).toBeCloseTo(20 / 3)
    expect(major).toBeCloseTo(100 / 3)
    expect(major / thin).toBeCloseTo(5)
  })

  it.each([
    [1, true, true],
    [0.6, true, true],
    [0.59, false, true],
    [0.12, false, true],
    [0.11, false, false],
    [0.1, false, false],
    [4, true, true],
  ])('at zoom %f the thin lines are shown: %s, the stronger lines: %s', (zoom, thin, major) => {
    const wrapper = draw(zoom)
    expect(wrapper.find('[data-testid="canvas-grid-thin"]').exists()).toBe(thin)
    expect(wrapper.find('[data-testid="canvas-grid-major"]').exists()).toBe(major)
  })

  it('follows the pan: the patterns start at the origin of the canvas', () => {
    const wrapper = draw(2, 30, -12)
    const patterns = wrapper.findAll('pattern')
    expect(patterns).toHaveLength(2)
    for (const pattern of patterns) {
      expect(pattern.attributes('x')).toBe('30')
      expect(pattern.attributes('y')).toBe('-12')
    }
    expect(Number(patterns[0]!.attributes('width'))).toBeCloseTo(40 / 3)
  })

  it('uses the colours of the theme for light and dark, the stronger line more visible than the thin one', () => {
    const strokes = draw(1).findAll('pattern path').map((path) => ({ stroke: path.attributes('stroke'), opacity: path.attributes('stroke-opacity') }))
    expect(strokes[0]!.stroke).toBe('var(--ui-border)')
    expect(strokes[1]!.stroke).toBe('var(--ui-border-accented)')
  })

  it('is decoration: hidden from assistive technology and without pointer events', () => {
    const svg = draw(1).get('svg')
    expect(svg.attributes('aria-hidden')).toBe('true')
    expect(svg.classes()).toContain('pointer-events-none')
  })
})
