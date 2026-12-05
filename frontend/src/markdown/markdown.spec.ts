import { describe, expect, it } from 'vitest'
import { renderDocument, renderMarkdown, sanitize } from './markdown'

// spec repository/documentation-rendering "Sanitized output", "Other code blocks" and "Embedded OEA diagrams"
// (design D7 of us-071-entity-documentation; REQ-180 AC1)
function dom(html: string): HTMLElement {
  const element = document.createElement('div')
  element.innerHTML = html
  return element
}

// the payloads of the XSS corpus of REQ-180 AC1
const PAYLOADS = [
  '<img src=x onerror=alert(1)>',
  '[x](javascript:alert(1))',
  '<script>alert(1)</script>',
  '<svg onload=alert(1)>',
  '<iframe src="https://example.org"></iframe>',
  '<a href="javascript:alert(1)">x</a>',
  '[x](data:text/html;base64,PHNjcmlwdD4=)',
]

describe('renderDocument', () => {
  it.each(PAYLOADS)('renders the payload %s without script, event handler or active link', (payload) => {
    const { html } = renderDocument(`Text\n\n${payload}\n\nEnd`)
    const element = dom(html)
    expect(element.querySelector('script, img, svg, iframe')).toBeNull()
    expect(element.querySelector('a[href^="javascript"], a[href^="data"]')).toBeNull()
    expect([...element.querySelectorAll('*')].some((node) => [...node.attributes].some((attribute) => attribute.name.startsWith('on')))).toBe(false)
  })

  it('shows the HTML payload as text', () => {
    const { html } = renderDocument('<img src=x onerror=alert(1)>')
    expect(dom(html).textContent).toContain('<img src=x onerror=alert(1)>')
  })

  it('renders headings, a list, a table and a link', () => {
    const { html } = renderDocument('# One\n\n## Two\n\n- a\n- b\n\n| h | i |\n|---|---|\n| 1 | 2 |\n\n[guide](https://example.org/guide)')
    const element = dom(html)
    expect(element.querySelector('h1')?.textContent).toBe('One')
    expect(element.querySelector('h2')?.textContent).toBe('Two')
    expect([...element.querySelectorAll('li')].map((item) => item.textContent)).toEqual(['a', 'b'])
    expect(element.querySelector('table th')?.textContent).toBe('h')
    expect(element.querySelector('a')?.getAttribute('rel')).toBe('noopener noreferrer')
  })

  it('replaces mermaid and oea-diagram fences by placeholders and keeps their source out of the DOM', () => {
    const diagram = '1b4e28ba-2fa1-11d2-883f-0016d3cca427'
    const { html, blocks } = renderDocument(`Before\n\n\`\`\`mermaid\ngraph LR; A-->B;\n\`\`\`\n\n\`\`\`oea-diagram\n${diagram}\n\`\`\`\n\nAfter`)
    expect(blocks).toEqual([
      { kind: 'mermaid', source: 'graph LR; A-->B;\n' },
      { kind: 'oea-diagram', source: `${diagram}\n` },
    ])
    const placeholders = [...dom(html).querySelectorAll('div[data-oea-block]')]
    expect(placeholders.map((node) => node.getAttribute('data-oea-block'))).toEqual(['0', '1'])
    expect(placeholders.every((node) => node.textContent === '')).toBe(true)
    expect(html).not.toContain('graph LR')
    expect(html).not.toContain(diagram)
  })

  it.each(['plantuml', 'drawio', 'js', 'sql'])('keeps a %s block as code', (language) => {
    const { html, blocks } = renderDocument(`\`\`\`${language}\nsome code\n\`\`\``)
    expect(blocks).toEqual([])
    const code = dom(html).querySelector('pre > code')
    expect(code?.textContent).toBe('some code\n')
    expect(code?.getAttribute('class')).toBe(`language-${language}`)
    expect(dom(html).querySelector('div[data-oea-block]')).toBeNull()
  })

  it('does not turn a data-oea-block of the source into a placeholder', () => {
    const { html, blocks } = renderDocument('<div data-oea-block="0"></div>\n\ntext <div data-oea-block="1">x</div>')
    expect(blocks).toEqual([])
    expect(dom(html).querySelector('div')).toBeNull()
    expect(dom(html).textContent).toContain('<div data-oea-block="0"></div>')
  })

  it('renders an empty content as nothing', () => {
    expect(renderDocument('')).toEqual({ html: '', blocks: [] })
  })
})

describe('sanitize', () => {
  it('keeps the class language-mermaid on code and drops other classes', () => {
    expect(sanitize('<pre><code class="language-mermaid">x</code></pre>')).toContain('class="language-mermaid"')
    expect(sanitize('<pre><code class="language-a1-b">x</code></pre>')).toContain('class="language-a1-b"')
    for (const bad of ['x onclick', 'language-x onclick', 'language-', 'Language-x', 'language-X', 'language-a b']) {
      expect(sanitize(`<pre><code class="${bad}">x</code></pre>`)).not.toContain('class=')
    }
  })

  it('drops the class from every element but code', () => {
    expect(sanitize('<p class="language-mermaid">x</p>')).not.toContain('class')
    expect(sanitize('<table class="language-x"><tr><td>1</td></tr></table>')).not.toContain('class')
  })

  it('keeps data-oea-block only on a div, and only where blocks are allowed, with a number', () => {
    expect(sanitize('<div data-oea-block="3"></div>', true)).toContain('data-oea-block="3"')
    expect(sanitize('<div data-oea-block="3"></div>', false)).not.toContain('div')
    expect(sanitize('<div data-oea-block="x"></div>', true)).not.toContain('data-oea-block')
    expect(sanitize('<div data-oea-block="12345"></div>', true)).not.toContain('data-oea-block')
    expect(sanitize('<p data-oea-block="3">x</p>', true)).not.toContain('data-oea-block')
  })
})

describe('renderMarkdown for the text widget', () => {
  it('keeps every fence as code, also mermaid', () => {
    const html = renderMarkdown('```mermaid\ngraph LR; A-->B;\n```')
    expect(dom(html).querySelector('pre > code')?.textContent).toBe('graph LR; A-->B;\n')
    expect(dom(html).querySelector('div')).toBeNull()
  })
})
