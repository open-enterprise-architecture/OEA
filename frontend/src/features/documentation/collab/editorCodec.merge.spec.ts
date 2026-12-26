import * as Y from 'yjs'
import { describe, expect, it } from 'vitest'
import { editorCodec } from './editorCodec'
import { mergeWords } from './wordMerge'

// What the random runs found in merges of the editor's text: tables that fell apart and words that were cut.

const codec = editorCodec()

function docOf(markdown: string): Y.Doc {
  const doc = new Y.Doc()
  codec.applyMarkdown(doc, markdown)
  return doc
}

function copyOf(doc: Y.Doc): Y.Doc {
  const copy = new Y.Doc()
  Y.applyUpdate(copy, Y.encodeStateAsUpdate(doc))
  return copy
}

/** Two people change the same text at the same moment; returns the text both end up with. */
function together(start: string, first: string, second: string): string {
  const a = docOf(start)
  const b = copyOf(a)
  codec.applyMarkdown(a, first)
  codec.applyMarkdown(b, second)
  const fromA = Y.encodeStateAsUpdate(a)
  Y.applyUpdate(a, Y.encodeStateAsUpdate(b))
  Y.applyUpdate(b, fromA)
  expect(codec.toMarkdown(a)).toBe(codec.toMarkdown(b))
  return codec.toMarkdown(a)
}

/** The cells of the only table of the text, row by row; empty when the text shows no table. */
function table(markdown: string): string[][] {
  const lines = codec.toMarkdown(docOf(markdown)).split('\n').filter((line) => line.startsWith('|'))
  expect(lines[1]).toMatch(/^\|(?: -+ \|)+$/)
  return lines.filter((_line, index) => index !== 1).map((line) => line.split('|').slice(1, -1).map((cell) => cell.trim()))
}

describe('a table changed on both sides of a merge', () => {
  const base = '| h1  | h2  |\n| --- | --- |\n| a1  | b1  |'

  it('stays a table when both changed the width of a column', () => {
    const theirs = '| h1          | h2  |\n| ----------- | --- |\n| a1 by Alice | b1  |'
    const mine = '| h1 of the head   | h2  |\n| ---------------- | --- |\n| a1               | b1  |'
    expect(table(mergeWords(base, theirs, mine))).toEqual([['h1 of the head', 'h2'], ['a1 by Alice', 'b1']])
  })

  it('keeps the rows of both', () => {
    const merged = mergeWords(base, `${base}\n| their row | x   |`, `${base}\n| my row | y   |`)
    expect(table(merged)).toEqual([['h1', 'h2'], ['a1', 'b1'], ['their row', 'x'], ['my row', 'y']])
  })

  it('keeps the columns of both and stays a table', () => {
    const theirs = '| h1  | h2  | theirs |\n| --- | --- | ------ |\n| a1  | b1  | t1     |'
    const mine = '| h1  | h2  | mine |\n| --- | --- | ---- |\n| a1  | b1  | m1   |'
    const rows = table(mergeWords(base, theirs, mine))
    const words = rows.flat().join(' ').split(/\s+/)
    for (const word of ['h1', 'h2', 'a1', 'b1', 'theirs', 't1', 'mine', 'm1']) expect(words.filter((one) => one === word)).toHaveLength(1)
    expect(new Set(rows.map((row) => row.length)).size).toBe(1)
  })

  it('keeps the alignment of a column', () => {
    const aligned = '| h1  | h2  |\n| :-- | --: |\n| a1  | b1  |'
    expect(mergeWords(aligned, aligned.replace('a1', 'a1 x'), aligned.replace('b1', 'b1 y'))).toMatch(/\| :-+ \| -+: \|/)
  })

  it('leaves a table in a code block alone', () => {
    const code = '```\n| a | b | c |\n| -- | -- |\n```'
    expect(mergeWords(code, `${code}\n\ntheirs`, `mine\n\n${code}`)).toContain(code)
  })
})

describe('changes at the same moment', () => {
  it.each([
    ['two changes in one paragraph and a word between them', 'one two three four', 'ONE two three FOUR', 'one two and three four', 'ONE two and three FOUR'],
    ['words with the same beginning at one place', 'c0w9 end', 'c0w11 c0w9 end', 'c1w1 c0w9 end', null],
    ['a list item changed beside a new one', '- a one\n- b two', '- new\n- a one\n- b two', '- a one\n- b two more', '- new\n- a one\n- b two more'],
    ['a cell changed beside another cell', '| h1 | h2 |\n| -- | -- |\n| a1 | b1 |', '| h1 | h2 |\n| -- | -- |\n| a1 x | b1 |', '| h1 | h2 |\n| -- | -- |\n| a1 | b1 y |', null],
  ])('%s', (_name, start, first, second, expected) => {
    const result = together(start, first, second)
    if (expected !== null) expect(result).toBe(expected)
    const count = (text: string, word: string) => text.split(/[\s|]+/).filter((one) => one === word).length
    const typed = [...first.split(/[\s|]+/), ...second.split(/[\s|]+/)].filter((word) => /\w/.test(word) && count(start, word) === 0)
    for (const word of typed) expect(count(result, word), word).toBe(1)
  })

  it('a word typed into a paragraph that is rewritten stays', () => {
    expect(together('beta', 'something else', 'beta typed')).toContain('typed')
  })

  it('a word typed into a list item that loses its text stays', () => {
    expect(together('- first\n- delta\n- epsilon', '- first\n- \n- epsilon', '- first\n- typed delta\n- epsilon')).toContain('typed')
  })
})
