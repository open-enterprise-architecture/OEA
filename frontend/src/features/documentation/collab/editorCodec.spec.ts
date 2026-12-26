import * as Y from 'yjs'
import { describe, expect, it } from 'vitest'
import { editorCodec } from './editorCodec'

const codec = editorCodec()

function docOf(markdown: string): Y.Doc {
  const doc = new Y.Doc()
  codec.applyMarkdown(doc, markdown)
  return doc
}

describe('the codec of the chapter editor', () => {
  it.each([
    ['a paragraph', 'Hello world'],
    ['headings', '# One\n\n## Two'],
    ['a bullet list', '- one\n- two'],
    ['an ordered list', '1. one\n2. two'],
    ['a code block', '```mermaid\ngraph LR\n  A --> B\n```'],
    ['a table', '| Name | Value |\n| ---- | ----- |\n| a    | 1     |'],
    ['marks', 'A **bold** and *italic* word and `code` here.'],
  ])('keeps %s through the shared document', (_name, markdown) => {
    const doc = docOf(markdown)
    expect(codec.toMarkdown(doc).trim()).toBe(markdown)
  })

  it('changes only the words that differ, so an edit of another person in the same paragraph stays', () => {
    const base = docOf('alpha beta gamma')
    const left = new Y.Doc()
    Y.applyUpdate(left, Y.encodeStateAsUpdate(base))
    const right = new Y.Doc()
    Y.applyUpdate(right, Y.encodeStateAsUpdate(base))
    codec.applyMarkdown(left, 'alpha one beta gamma')
    codec.applyMarkdown(right, 'alpha beta gamma two')
    Y.applyUpdate(left, Y.encodeStateAsUpdate(right))
    Y.applyUpdate(right, Y.encodeStateAsUpdate(left))
    const text = codec.toMarkdown(left)
    expect(text).toBe(codec.toMarkdown(right))
    expect(text).toContain('one')
    expect(text).toContain('two')
    expect(text.match(/alpha/g)).toHaveLength(1)
  })

  it('normalizes the notation of a list mark', () => {
    expect(codec.toMarkdown(docOf('* a\n* b')).trim()).toBe('- a\n- b')
  })
})
