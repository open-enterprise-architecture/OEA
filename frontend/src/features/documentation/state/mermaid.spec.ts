import { beforeEach, describe, expect, it, vi } from 'vitest'

// spec repository/documentation-rendering "Mermaid diagrams" (design D7 of us-071-entity-documentation; REQ-068 AC1,
// REQ-180 AC1 AC5). Mermaid itself needs a browser (it measures the text), so these specs replace it and check what
// OEA does around it: the configuration, the directives and the sanitizing; the stories render real diagrams.
const mermaid = vi.hoisted(() => ({
  initialize: vi.fn(),
  parse: vi.fn(async () => ({ diagramType: 'flowchart' })),
  render: vi.fn(async (_id: string, text: string) => ({ svg: `<svg><text>${text.length}</text></svg>` })),
}))
vi.mock('mermaid', () => ({ default: mermaid }))

import { MERMAID_MAX_TEXT_SIZE, renderMermaid, sanitizeSvg, withoutDirectives } from './mermaid'

describe('renderMermaid', () => {
  beforeEach(() => {
    mermaid.parse.mockClear()
    mermaid.render.mockClear()
    mermaid.render.mockImplementation(async (_id: string, text: string) => ({ svg: `<svg><text>${text.length}</text></svg>` }))
  })

  it('renders a block as SVG with the security level strict and without HTML labels', async () => {
    const result = await renderMermaid('graph LR; A-->B; B-->C;')
    expect(result.svg).toContain('<svg')
    expect(result.error).toBeUndefined()
    expect(mermaid.initialize).toHaveBeenCalledOnce()
    expect(mermaid.initialize).toHaveBeenCalledWith(expect.objectContaining({ securityLevel: 'strict', startOnLoad: false, htmlLabels: false }))
  })

  it('removes init directives before rendering', async () => {
    await renderMermaid('%%{init: {"securityLevel": "loose"}}%%\ngraph LR; A-->B;')
    const text = mermaid.render.mock.calls[0]![1]
    expect(text).not.toContain('%%{')
    expect(text).not.toContain('loose')
    expect(text).toContain('graph LR; A-->B;')
  })

  it('removes a multi-line directive', () => {
    expect(withoutDirectives('%%{\n init: {\n "theme": "dark" }\n}%%\ngraph LR')).toBe('\ngraph LR')
    expect(withoutDirectives('graph LR\n%% a comment\nA-->B')).toBe('graph LR\n%% a comment\nA-->B')
  })

  it('shows the message of the parser for invalid Mermaid and renders nothing', async () => {
    mermaid.parse.mockRejectedValueOnce(new Error('Parse error on line 1'))
    const result = await renderMermaid('this is not mermaid')
    expect(result).toEqual({ error: 'Parse error on line 1' })
    expect(mermaid.render).not.toHaveBeenCalled()
  })

  it('shows the error of the renderer', async () => {
    mermaid.render.mockRejectedValueOnce(new Error('render failed'))
    expect(await renderMermaid('graph LR; A-->B;')).toEqual({ error: 'render failed' })
  })

  it('renders a block of exactly 50000 characters and rejects one of 50001', async () => {
    const limit = 'x'.repeat(MERMAID_MAX_TEXT_SIZE)
    expect((await renderMermaid(limit)).svg).toBeDefined()
    const over = await renderMermaid(`${limit}x`)
    expect(over.svg).toBeUndefined()
    expect(over.error).toContain('50000')
  })
})

describe('sanitizeSvg', () => {
  it('removes scripts, event handlers and foreignObject', () => {
    const svg = sanitizeSvg(
      '<svg onload="alert(1)"><script>alert(2)</script><foreignObject><body onload="alert(3)"><div>x</div></body></foreignObject><g onclick="alert(4)"><rect width="1" height="1" onmouseover="alert(5)"/></g></svg>',
    )
    expect(svg).toContain('<rect')
    expect(svg).not.toMatch(/script|foreignObject|onload|onclick|onmouseover|alert/i)
  })

  it('makes a click callback link inert', () => {
    const svg = sanitizeSvg('<svg><a xlink:href="javascript:alert(1)" href="javascript:alert(1)"><text>x</text></a></svg>')
    expect(svg).not.toContain('javascript:')
  })

  it('keeps the style of the diagram', () => {
    expect(sanitizeSvg('<svg><style>.node{fill:red}</style><rect width="1" height="1"/></svg>')).toContain('.node{fill:red}')
  })
})
