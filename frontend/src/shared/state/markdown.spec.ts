import { describe, expect, it } from 'vitest'
import { renderDocument, replaceBlockSource, renderMarkdown, sanitize } from './markdown'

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
      { kind: 'mermaid', source: 'graph LR; A-->B;\n', lines: [2, 5] },
      { kind: 'oea-diagram', source: `${diagram}\n`, lines: [6, 9] },
    ])
    const placeholders = [...dom(html).querySelectorAll('div[data-oea-block]')]
    expect(placeholders.map((node) => node.getAttribute('data-oea-block'))).toEqual(['0', '1'])
    expect(placeholders.every((node) => node.textContent === '')).toBe(true)
    expect(html).not.toContain('graph LR')
    expect(html).not.toContain(diagram)
  })

  it.each(['js', 'sql'])('keeps a %s block as code', (language) => {
    const { html, blocks } = renderDocument(`\`\`\`${language}\nsome code\n\`\`\``)
    expect(blocks).toEqual([])
    const code = dom(html).querySelector('pre > code')
    expect(code?.textContent).toBe('some code\n')
    expect(code?.getAttribute('class')).toBe(`language-${language}`)
    expect(dom(html).querySelector('div[data-oea-block]')).toBeNull()
  })

  it.each(['plantuml', 'drawio'])('turns a %s fence into a placeholder with its lines', (language) => {
    const { html, blocks } = renderDocument(`Text\n\n\`\`\`${language}\nsome code\n\`\`\`\n`)
    expect(blocks).toEqual([{ kind: language, source: 'some code\n', lines: [2, 5] }])
    expect(dom(html).querySelector('div[data-oea-block="0"]')).not.toBeNull()
    expect(html).not.toContain('some code')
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

describe('replaceBlockSource', () => {
  const text = (body: string) => `Before\n\n\`\`\`drawio\n${body}\n\`\`\`\n\nAfter`

  it('puts the source between the fences and keeps the rest', () => {
    const original = text('<mxGraphModel/>')
    const block = renderDocument(original).blocks[0]!
    expect(replaceBlockSource(original, block, '<mxGraphModel><root/></mxGraphModel>')).toBe(text('<mxGraphModel><root/></mxGraphModel>'))
  })

  it('fills an empty block and empties a filled one', () => {
    const empty = 'A\n\n```drawio\n```\n\nB'
    expect(replaceBlockSource(empty, renderDocument(empty).blocks[0]!, 'x')).toBe('A\n\n```drawio\nx\n```\n\nB')
    const filled = text('x\ny')
    expect(replaceBlockSource(filled, renderDocument(filled).blocks[0]!, '')).toBe('Before\n\n```drawio\n```\n\nAfter')
  })

  it('replaces a block that the document does not close', () => {
    const open = 'A\n\n```drawio\nold'
    expect(replaceBlockSource(open, renderDocument(open).blocks[0]!, 'new')).toBe('A\n\n```drawio\nnew')
  })

  it('replaces only the chosen of two blocks', () => {
    const two = `${text('one')}\n\n\`\`\`drawio\ntwo\n\`\`\``
    const blocks = renderDocument(two).blocks
    expect(replaceBlockSource(two, blocks[1]!, 'second')).toBe(`${text('one')}\n\n\`\`\`drawio\nsecond\n\`\`\``)
  })

  it('refuses a source that holds a fence line', () => {
    const original = text('x')
    expect(replaceBlockSource(original, renderDocument(original).blocks[0]!, 'a\n```\nb')).toBeUndefined()
  })
})

// spec repository/documentation-rendering "Chapter cross-references" (design D1 and D3 of us-131-chapter-cross-references)
describe('chapter references', () => {
  const ID = '0b9f1a52-6d2e-4c1e-9a53-5b6f3c2d7e81'
  const ref = (name: string, id = ID) => `{{${name}#chapter:${id}}}`
  const placeholders = (source: string) => [...dom(renderDocument(source).html).querySelectorAll('[data-oea-chapter]')]

  it('renders a reference as a placeholder that holds the reference ID and never the name', () => {
    const { html } = renderDocument(`See ${ref('Building block view')} for details.`)
    expect(html).toContain(`<span data-oea-chapter="${ID}"></span>`)
    expect(html).not.toContain('Building block view')
  })

  it.each([
    ['a name of 1 character', 'A', 1],
    ['a name of 200 characters', 'n'.repeat(200), 1],
    ['a name of 201 characters', 'n'.repeat(201), 0],
    ['a name with a #', 'Part #2', 1],
    ['a name with |', 'a|b', 0],
    ['a name with {', 'a{b', 0],
    ['a name with }', 'a}b', 0],
    ['a name with a line break', 'a\nb', 0],
  ])('%s: %i placeholder(s)', (_label, name, count) => {
    expect(placeholders(ref(name))).toHaveLength(count)
  })

  it.each([
    ['an upper-case UUID', ID.toUpperCase(), 1],
    ['an ID of 35 characters', ID.slice(0, -1), 0],
    ['an ID that is not hexadecimal', ID.replace('0b9f', '0bzf'), 0],
  ])('%s: %i placeholder(s)', (_label, id, count) => {
    expect(placeholders(ref('A', id))).toHaveLength(count)
  })

  it('writes the reference ID in lower case', () => {
    expect(placeholders(ref('A', ID.toUpperCase()))[0]!.getAttribute('data-oea-chapter')).toBe(ID)
  })

  it('renders two references in one line', () => {
    const other = '11111111-2222-4333-8444-555555555555'
    expect(placeholders(`${ref('A')} and ${ref('B', other)}`).map((node) => node.getAttribute('data-oea-chapter'))).toEqual([ID, other])
  })

  it('renders a reference in a table cell', () => {
    const element = dom(renderDocument(`| h | i |\n|---|---|\n| ${ref('A')} | 2 |`).html)
    expect(element.querySelector('td [data-oea-chapter]')).not.toBeNull()
  })

  it.each([
    ['inline code', `\`${ref('A')}\``],
    ['a code block', `\`\`\`\n${ref('A')}\n\`\`\``],
    ['a mermaid block', `\`\`\`mermaid\ngraph LR; A[${ref('A')}]\n\`\`\``],
    ['a link label', `[${ref('A')}](https://example.org)`],
    ['an escaped brace', `\\${ref('A')}`],
  ])('keeps a reference in %s as text', (_label, source) => {
    expect(placeholders(source)).toHaveLength(0)
  })

  it('leaves a reference as text in the text widget', () => {
    const html = renderMarkdown(`See ${ref('A')}`)
    expect(html).not.toContain('data-oea-chapter')
    expect(dom(html).textContent).toContain(ref('A'))
  })

  it.each([
    ['a non-UUID value', '<span data-oea-chapter="x"></span>'],
    ['another element', `<div data-oea-chapter="${ID}"></div>`],
    ['a UUID with a quote', `<span data-oea-chapter='${ID}" onclick="x'></span>`],
  ])('drops data-oea-chapter with %s from the sanitized HTML', (_label, html) => {
    expect(sanitize(html, true)).not.toContain('data-oea-chapter')
  })

  it('keeps data-oea-chapter on a span with a UUID', () => {
    expect(sanitize(`<span data-oea-chapter="${ID}"></span>`, true)).toContain('data-oea-chapter')
  })

  it('shows markup of the name as text only where the name is no part of the HTML', () => {
    const { html } = renderDocument(ref('<script>x</script>'))
    expect(html).not.toContain('script')
  })
})

// spec repository/documentation-rendering "Entity mentions" (design D1 of us-073-entity-mentions)
describe('entity mentions', () => {
  const DELTA = '0b9f1a52-6d2e-4c1e-9a53-5b6f3c2d7e81'
  const mention = (name: string, target = 'entity:7') => `[[${name}#${target}]]`
  const placeholders = (source: string) => [...dom(renderDocument(source).html).querySelectorAll('[data-oea-entity], [data-oea-delta]')]

  it('renders a mention as a placeholder that holds the ID and never the name', () => {
    const { html } = renderDocument(`See ${mention('CRM-System')} for details.`)
    expect(html).toContain('<span data-oea-entity="7"></span>')
    expect(html).not.toContain('CRM-System')
  })

  it('renders a mention of a proposed entity with the delta in lower case', () => {
    const { html } = renderDocument(mention('Portal', `delta:${DELTA.toUpperCase()}`))
    expect(html).toContain(`<span data-oea-delta="${DELTA}"></span>`)
  })

  it.each([
    ['a name of 1 character', 'A', 1],
    ['a name of 255 characters', 'n'.repeat(255), 1],
    ['a name of 256 characters', 'n'.repeat(256), 0],
    ['a name with a #', 'Part #2', 1],
    ['a name with [', 'a[b', 0],
    ['a name with ]', 'a]b', 0],
    ['a name with |', 'a|b', 0],
    ['a name with a line break', 'a\nb', 0],
  ])('%s: %i placeholder(s)', (_label, name, count) => {
    expect(placeholders(mention(name))).toHaveLength(count)
  })

  it.each([
    ['1', 1],
    ['2147483647', 1],
    ['0', 0],
    ['01', 0],
    ['2147483648', 0],
  ])('the entity ID %s: %i placeholder(s)', (id, count) => {
    expect(placeholders(mention('A', `entity:${id}`))).toHaveLength(count)
  })

  it.each([
    ['an upper-case UUID', DELTA.toUpperCase(), 1],
    ['an ID of 35 characters', DELTA.slice(0, -1), 0],
    ['an ID that is not hexadecimal', DELTA.replace('0b9f', '0bzf'), 0],
  ])('the delta: %s: %i placeholder(s)', (_label, id, count) => {
    expect(placeholders(mention('A', `delta:${id}`))).toHaveLength(count)
  })

  it('renders two mentions in one line and one in a table cell', () => {
    expect(placeholders(`${mention('A')} and ${mention('B', 'entity:9')}`).map((node) => node.getAttribute('data-oea-entity'))).toEqual(['7', '9'])
    expect(dom(renderDocument(`| h | i |\n|---|---|\n| ${mention('A')} | 2 |`).html).querySelector('td [data-oea-entity]')).not.toBeNull()
  })

  it.each([
    ['inline code', `\`${mention('A')}\``],
    ['a code block', `\`\`\`\n${mention('A')}\n\`\`\``],
  ])('leaves a mention in %s as text', (_label, source) => {
    const { html } = renderDocument(source)
    expect(dom(html).querySelector('[data-oea-entity]')).toBeNull()
    expect(dom(html).textContent).toContain(mention('A'))
  })

  it('leaves a mention in a link label as text and keeps the link', () => {
    for (const source of [`[${mention('A')}](https://example.org)`, `[see ${mention('A')} here](https://example.org)`]) {
      const element = dom(renderDocument(source).html)
      expect(element.querySelector('[data-oea-entity]')).toBeNull()
      expect(element.querySelector('a')?.getAttribute('href')).toBe('https://example.org')
      expect(element.querySelector('a')?.textContent).toContain(mention('A'))
    }
  })

  it('keeps a Mermaid subroutine node and a PlantUML link as code, never as a mention', () => {
    const { html, blocks } = renderDocument('```mermaid\ngraph LR\n  A[[Check order#entity:7]]\n```\n\n```plantuml\n[[https://example.org#entity:3]]\n```')
    expect(blocks.map((block) => block.source)).toEqual(['graph LR\n  A[[Check order#entity:7]]\n', '[[https://example.org#entity:3]]\n'])
    expect(dom(html).querySelector('[data-oea-entity]')).toBeNull()
  })

  it('keeps a mention in the text of the dashboard widget as text', () => {
    const html = renderMarkdown(mention('A'))
    expect(dom(html).querySelector('[data-oea-entity]')).toBeNull()
    expect(dom(html).textContent).toContain(mention('A'))
  })

  it('drops the placeholder attributes with an invalid value or on another element', () => {
    expect(sanitize('<span data-oea-entity="7"></span>', true)).toContain('data-oea-entity="7"')
    for (const bad of ['0', '07', '2147483648', 'x', '7 onclick']) {
      expect(sanitize(`<span data-oea-entity="${bad}"></span>`, true)).not.toContain('data-oea-entity')
    }
    expect(sanitize('<p data-oea-entity="7">x</p>', true)).not.toContain('data-oea-entity')
    expect(sanitize(`<span data-oea-delta="${DELTA}"></span>`, true)).toContain('data-oea-delta')
    expect(sanitize('<span data-oea-delta="x"></span>', true)).not.toContain('data-oea-delta')
    expect(sanitize(`<p data-oea-delta="${DELTA}">x</p>`, true)).not.toContain('data-oea-delta')
  })
})
