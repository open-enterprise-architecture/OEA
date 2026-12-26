import { diffIndices } from 'node-diff3'
import * as Y from 'yjs'
import { FRAGMENT, type TextCodec } from './codec'
import { tokenize } from './wordMerge'

/**
 * A plain text codec for tests of the session: the document holds paragraphs (`Y.XmlElement` of name `p` with one
 * `Y.XmlText`), the Markdown separates them by an empty line. Tests with the editor use `editorCodec`.
 */
/** A paragraph of the new text continues an old one that shares at least this part of its words. */
const THRESHOLD = 0.2

function similarity(a: string, b: string): number {
  const left = new Set(tokenize(a).map((unit) => unit.trim()).filter(Boolean))
  const right = new Set(tokenize(b).map((unit) => unit.trim()).filter(Boolean))
  // an empty paragraph is reused: a person may be typing into it
  if (left.size === 0 || right.size === 0) return 1
  let shared = 0
  left.forEach((word) => {
    if (right.has(word)) shared++
  })
  return shared / (left.size + right.size - shared)
}

/** For each new paragraph the old one it continues, or null; equal paragraphs first, then the most similar ones in order. */
function align(old: string[], next: string[]): Array<number | null> {
  const result: Array<number | null> = new Array(next.length).fill(null)
  let o = 0
  let n = 0
  const block = (oldEnd: number, newEnd: number) => {
    const rows = oldEnd - o
    const cols = newEnd - n
    if (rows === cols) {
      // as many paragraphs as before: each one continues its predecessor, so what a person types in one is kept
      for (let index = 0; index < rows; index++) result[n + index] = o + index
      return
    }
    // best[i][j]: the highest total similarity of the first i old and j new paragraphs of the block
    const best: number[][] = Array.from({ length: rows + 1 }, () => new Array<number>(cols + 1).fill(0))
    for (let i = 1; i <= rows; i++) {
      for (let j = 1; j <= cols; j++) {
        const s = similarity(old[o + i - 1]!, next[n + j - 1]!)
        best[i]![j] = Math.max(best[i - 1]![j]!, best[i]![j - 1]!, s >= THRESHOLD ? best[i - 1]![j - 1]! + s : 0)
      }
    }
    let i = rows
    let j = cols
    while (i > 0 && j > 0) {
      const s = similarity(old[o + i - 1]!, next[n + j - 1]!)
      if (s >= THRESHOLD && best[i]![j] === best[i - 1]![j - 1]! + s) {
        result[n + j - 1] = o + i - 1
        i--
        j--
      } else if (best[i]![j] === best[i - 1]![j]) i--
      else j--
    }
  }
  for (const chunk of diffIndices(old, next)) {
    const [oldStart, oldLength] = chunk.buffer1
    const [newStart, newLength] = chunk.buffer2
    for (; o < oldStart; o++, n++) result[n] = o
    o = oldStart
    n = newStart
    block(oldStart + oldLength, newStart + newLength)
    o = oldStart + oldLength
    n = newStart + newLength
  }
  for (; o < old.length; o++, n++) result[n] = o
  return result
}

export const plainCodec: TextCodec = {
  toMarkdown(doc) {
    const fragment = doc.getXmlFragment(FRAGMENT)
    return fragment
      .toArray()
      .map((node) => (node instanceof Y.XmlElement ? node.toArray().map((child) => child.toString()).join('') : node.toString()))
      .join('\n\n')
  },
  applyMarkdown(doc, markdown) {
    const fragment = doc.getXmlFragment(FRAGMENT)
    const wanted = markdown === '' ? [] : markdown.split('\n\n')
    doc.transact(() => {
      const existing = fragment.toArray() as Y.XmlElement[]
      const old = existing.map((node) => node.toArray().map((child) => child.toString()).join(''))
      const mapping = align(old, wanted)
      const kept = new Set(mapping.filter((index): index is number => index !== null))
      for (let index = existing.length - 1; index >= 0; index--) if (!kept.has(index)) fragment.delete(index, 1)
      wanted.forEach((text, index) => {
        const from = mapping[index]
        if (from === null || from === undefined) {
          const paragraph = new Y.XmlElement('p')
          const content = new Y.XmlText()
          paragraph.insert(0, [content])
          fragment.insert(index, [paragraph])
          content.insert(0, text)
          return
        }
        const node = fragment.get(index) as Y.XmlElement
        const content = node.get(0) as Y.XmlText
        if (old[from] !== text) replaceText(content, old[from]!, text)
      })
    })
  },
}

/** Replaces the text by the new one with the smallest word edits, so words nobody changed keep their identity. */
function replaceText(text: Y.XmlText, old: string, next: string): void {
  const chunks = diffIndices(tokenize(old), tokenize(next))
  const oldTokens = tokenize(old)
  const offsets: number[] = []
  let sum = 0
  for (const token of oldTokens) {
    offsets.push(sum)
    sum += token.length
  }
  offsets.push(sum)
  for (const chunk of [...chunks].reverse()) {
    const [start, length] = chunk.buffer1
    const from = offsets[start]!
    const to = offsets[start + length]!
    if (to > from) text.delete(from, to - from)
    const inserted = chunk.buffer2Content.join('')
    if (inserted) text.insert(from, inserted)
  }
}
