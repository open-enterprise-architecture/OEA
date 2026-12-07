import { Editor } from '@tiptap/core'
import { Markdown } from '@tiptap/markdown'
import StarterKit from '@tiptap/starter-kit'
import { afterEach, describe, expect, it } from 'vitest'
import { isAllowedLink, markdownOptions, starterKitOptions, tableExtensions } from './editor'

// spec repository/documentation-rendering "WYSIWYG editor" (design D7 of us-071-entity-documentation; REQ-068, REQ-180)
let editor: Editor | undefined

function load(markdown: string): Editor {
  editor = new Editor({
    element: document.createElement('div'),
    extensions: [Markdown.configure(markdownOptions()), StarterKit.configure(starterKitOptions), ...tableExtensions()],
    content: markdown,
    contentType: 'markdown',
  })
  return editor
}

afterEach(() => {
  editor?.destroy()
  editor = undefined
})

describe('the chapter editor', () => {
  it.each([
    ['a heading of each level', '# One\n\n## Two\n\n### Three\n\n#### Four'],
    ['a bullet list', '- one\n- two\n- three'],
    ['an ordered list', '1. one\n2. two\n3. three'],
    ['bold, italic and inline code', 'A **bold** and *italic* word and `code` here.'],
    ['a link', 'See [the guide](https://example.org/guide) now.'],
    ['a code block with a language', '```mermaid\ngraph LR\n  A --> B\n```'],
    ['a code block without a language', '```\nplain\n```'],
    // the editor aligns the columns of a table; the aligned form is stable
    ['a table', '| Name | Value |\n| ---- | ----- |\n| a    | 1     |\n| b    | 2     |'],
  ])('keeps %s through a round trip', (_name, markdown) => {
    const first = load(markdown).getMarkdown()
    expect(first.trim()).toBe(markdown)
    editor!.destroy()
    // a second round trip changes nothing more
    expect(load(first).getMarkdown()).toBe(first)
  })

  it('shows a table with a header row, a row and a cell per column', () => {
    const dom = load('| Name | Value |\n| --- | --- |\n| a | 1 |').view.dom
    expect([...dom.querySelectorAll('th')].map((cell) => cell.textContent)).toEqual(['Name', 'Value'])
    expect([...dom.querySelectorAll('td')].map((cell) => cell.textContent)).toEqual(['a', '1'])
  })

  it('keeps the language of a code block', () => {
    const current = load('```oea-diagram\n1b4e28ba-2fa1-11d2-883f-0016d3cca427\n```')
    expect(current.state.doc.firstChild?.type.name).toBe('codeBlock')
    expect(current.state.doc.firstChild?.attrs.language).toBe('oea-diagram')
  })

  it.each([
    '<img src=x onerror=alert(1)>',
    '<script>alert(1)</script>',
    '<b onclick="x()">bold</b>',
    '<iframe src="https://example.org"></iframe>',
  ])('keeps the raw HTML %s as text', (html) => {
    const current = load(`Before\n\n${html}\n\nAfter`)
    const dom = current.view.dom
    expect(dom.querySelector('img, script, iframe, b')).toBeNull()
    expect(current.getText()).toContain(html)
  })

  it('keeps inline raw HTML as text', () => {
    const current = load('A <img src=x onerror=alert(1)> inline')
    expect(current.view.dom.querySelector('img')).toBeNull()
    expect(current.getText()).toContain('<img src=x onerror=alert(1)>')
  })

  it('makes a javascript link inert and keeps an https link', () => {
    const dom = load('[bad](javascript:alert(1)) and [good](https://example.org/)').view.dom
    expect(dom.querySelector('a[href^="javascript"]')).toBeNull()
    expect(dom.querySelector('a[href="https://example.org/"]')).not.toBeNull()
  })

  it.each([
    ['https://example.org', true],
    ['http://example.org', true],
    ['mailto:kurt@example.org', true],
    ['HTTPS://example.org', true],
    [' https://example.org ', true],
    ['javascript:alert(1)', false],
    ['data:text/html;base64,PHNjcmlwdD4=', false],
    ['vbscript:x', false],
    ['ftp://example.org', false],
    ['//example.org', false],
    ['', false],
  ])('allows the link target %j: %s', (url, allowed) => {
    expect(isAllowedLink(url)).toBe(allowed)
  })
})
