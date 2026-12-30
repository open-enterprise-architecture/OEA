import { PNG } from 'pngjs'
import { describe, expect, it } from 'vitest'
import { visiblyDifferent } from './screen-image.mjs'

/** A gray image whose first pixels are brighter by the levels. */
function image(pixels = 0, levels = 0, width = 40, height = 20): Buffer {
  const png = new PNG({ width, height })
  png.data.fill(100)
  for (let pixel = 0; pixel < pixels; pixel++) {
    png.data[pixel * 4] = 100 + levels
  }
  return PNG.sync.write(png)
}

describe('visiblyDifferent', () => {
  it('is false for the same image', () => {
    expect(visiblyDifferent(image(), image())).toBe(false)
  })

  it.each([
    { pixels: 50, levels: 1, expected: false },
    { pixels: 51, levels: 1, expected: true },
    { pixels: 50, levels: 8, expected: false },
    { pixels: 5, levels: 9, expected: false },
    { pixels: 6, levels: 9, expected: true },
    { pixels: 6, levels: 8, expected: false },
  ])('is $expected for $pixels pixels that differ by $levels levels', ({ pixels, levels, expected }) => {
    expect(visiblyDifferent(image(), image(pixels, levels))).toBe(expected)
  })

  it.each([
    { width: 41, height: 20 },
    { width: 40, height: 21 },
  ])('is true for another size ($width × $height)', ({ width, height }) => {
    expect(visiblyDifferent(image(), image(0, 0, width, height))).toBe(true)
  })
})
