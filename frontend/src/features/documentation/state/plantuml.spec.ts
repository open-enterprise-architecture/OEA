import { describe, expect, it } from 'vitest'
import { looksLikeSvg, sanitizePlantumlSvg } from './plantuml'

describe('sanitizePlantumlSvg', () => {
  it.each([
    ['<svg xmlns="http://www.w3.org/2000/svg"><script>alert(1)</script></svg>', 'script'],
    ['<svg xmlns="http://www.w3.org/2000/svg"><foreignObject><p>x</p></foreignObject></svg>', 'foreignObject'],
    ['<svg xmlns="http://www.w3.org/2000/svg" onload="alert(1)"></svg>', 'onload'],
    ['<svg xmlns="http://www.w3.org/2000/svg"><a href="javascript:alert(1)"><text>x</text></a></svg>', 'javascript'],
    ['<svg xmlns="http://www.w3.org/2000/svg"><image href="data:image/png;base64,AAAA"/></svg>', 'data:'],
    ['<svg xmlns="http://www.w3.org/2000/svg"><rect style="fill:url(http://evil/x)"/></svg>', 'evil'],
  ])('removes %s', (svg, forbidden) => {
    expect(sanitizePlantumlSvg(svg)).not.toContain(forbidden)
  })

  it('keeps a fragment reference and a style that refers to a fragment', () => {
    const clean = sanitizePlantumlSvg('<svg xmlns="http://www.w3.org/2000/svg"><rect id="r" style="fill:url(#g)" width="1" height="1"/><a href="#r"><text>x</text></a></svg>')
    expect(clean).toContain('href="#r"')
    expect(clean).toContain('url(#g)')
  })

  it('recognizes an SVG', () => {
    expect(looksLikeSvg('<?xml version="1.0"?><svg xmlns="http://www.w3.org/2000/svg"/>')).toBe(true)
    expect(looksLikeSvg('<html></html>')).toBe(false)
  })
})
