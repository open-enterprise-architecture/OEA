import { Editor, type Extensions } from '@tiptap/core'
import { Markdown } from '@tiptap/markdown'
import Code from '@tiptap/extension-code'
import HorizontalRule from '@tiptap/extension-horizontal-rule'
import StarterKit from '@tiptap/starter-kit'
import { diffIndices } from 'node-diff3'
import { updateYFragment, yXmlFragmentToProseMirrorRootNode } from '@tiptap/y-tiptap'
import * as Y from 'yjs'
import { Fragment, type Node as ProseMirrorNode, type Schema } from '@tiptap/pm/model'
import { markdownOptions, starterKitOptions, tableExtensions } from '../state/editor'
import { FRAGMENT, type TextCodec } from './codec'
import { tokenize } from './wordMerge'

// The codec of the session with the schema of the chapter editor (design D3 and D5 of us-178-document-co-editing): the
// Markdown of a shared document is serialized with the Markdown extension of the editor's schema, and Markdown is applied
// word by word (`reconcile`) and then with `updateYFragment` for marks and attributes. No view is mounted; the editor that
// holds the schema is never shown.

/** The extensions that define the schema of the chapter: the formats of the requirement, tables, and the extra nodes. */
export function schemaExtensions(extra: Extensions = []): Extensions {
  // the same list as `UEditor` builds from the page's props (starter kit with the code mark and the rule replaced), so that
  // the schema of the codec and that of the editor are one; ChapterEditor.schema.spec.ts compares them
  return [
    Markdown.configure(markdownOptions()),
    StarterKit.configure({ ...starterKitOptions, undoRedo: false, code: false, horizontalRule: false }),
    Code.extend({ excludes: 'code' }),
    HorizontalRule,
    ...tableExtensions(),
    ...extra,
  ]
}

/** A codec for the schema of `extensions` (default: the formats of the chapter without the optional nodes). */
export function editorCodec(extensions: Extensions = schemaExtensions()): TextCodec {
  let holder: Editor | null = null
  const editor = (): Editor => (holder ??= new Editor({ extensions, content: '' }))
  return {
    toMarkdown(doc: Y.Doc): string {
      const { schema } = editor()
      // the conversion deletes what the schema does not know from the document it reads: it gets a copy
      const copy = new Y.Doc()
      Y.applyUpdate(copy, Y.encodeStateAsUpdate(doc))
      const root = yXmlFragmentToProseMirrorRootNode(copy.getXmlFragment(FRAGMENT), schema)
      copy.destroy()
      return editor().markdown!.serialize(root.toJSON())
    },
    applyMarkdown(doc: Y.Doc, markdown: string): void {
      const instance = editor()
      const { schema } = instance
      const next = filled(schema.nodeFromJSON(instance.markdown!.parse(markdown)))
      const fragment = doc.getXmlFragment(FRAGMENT)
      const old = yXmlFragmentToProseMirrorRootNode(fragment, schema)
      const meta = () => ({ mapping: new Map(), isOMark: new Map() })
      doc.transact(() => {
        reconcile(fragment, old, next, (block) => {
          const scratch = new Y.Doc()
          const target = scratch.getXmlFragment(FRAGMENT)
          // the parent only carries the block; the schema is not checked here
          updateYFragment(scratch, target, schema.topNodeType.create(null, block), meta())
          return (target.get(0) as Y.XmlElement).clone()
        })
        // what the words do not cover: marks, attributes and inline nodes; text that is equal already is not touched
        updateYFragment(doc, fragment, next, meta())
      })
    },
    removeEmptied(doc: Y.Doc): boolean {
      return removeEmptied(doc.getXmlFragment(FRAGMENT), editor().schema)
    },
  }
}

/**
 * Brings the children of `target` to those of `next`, block by block and inside a block word by word.
 *
 * `updateYFragment` alone is not enough for a merge: it replaces everything between the first and the last character
 * that differ in a text, so two changes in one paragraph rewrite the words between them, and a person typing there at
 * the same moment gets the own word cut. Here the words nobody changed keep their identity, in lists and tables too.
 */
function reconcile(target: Y.XmlFragment, old: ProseMirrorNode, next: ProseMirrorNode, build: (block: ProseMirrorNode) => Y.XmlElement): void {
  if (next.isTextblock) {
    replaceWords(target, next)
    return
  }
  const oldBlocks = childrenOf(old)
  const newBlocks = childrenOf(next)
  const mapping = align(oldBlocks, newBlocks)
  const kept = new Set(mapping.filter((index): index is number => index !== null))
  // blocks no new block continues go away, from the end so that the indexes stay
  for (let index = oldBlocks.length - 1; index >= 0; index--) if (!kept.has(index)) target.delete(index, 1)
  newBlocks.forEach((block, index) => {
    const from = mapping[index]
    if (from === null || from === undefined) target.insert(index, [build(block)])
    else if (!oldBlocks[from]!.eq(block)) reconcile(target.get(index) as Y.XmlElement, oldBlocks[from]!, block, build)
  })
}

/** The text with the empty paragraph a node needs, such as a list item without text, which Markdown leaves out. */
function filled(node: ProseMirrorNode): ProseMirrorNode {
  if (node.isLeaf) return node
  if (node.childCount === 0) return node.type.createAndFill(node.attrs) ?? node
  return node.copy(Fragment.fromArray(childrenOf(node).map(filled)))
}

function childrenOf(node: ProseMirrorNode): ProseMirrorNode[] {
  const children: ProseMirrorNode[] = []
  node.forEach((child) => children.push(child))
  return children
}

/** The texts of a text block where they stand between the same inline nodes; otherwise `updateYFragment` does it. */
function replaceWords(target: Y.XmlFragment, next: ProseMirrorNode): void {
  const wanted: string[] = []
  const shape: string[] = []
  next.forEach((child) => {
    if (!child.isText) shape.push(child.type.name)
    else if (shape[shape.length - 1] === '#text') wanted[wanted.length - 1] += child.text!
    else {
      shape.push('#text')
      wanted.push(child.text!)
    }
  })
  const present = target.toArray()
  if (present.length !== shape.length) return
  if (!present.every((child, index) => (child instanceof Y.XmlText ? '#text' : (child as Y.XmlElement).nodeName) === shape[index])) return
  present.filter((child): child is Y.XmlText => child instanceof Y.XmlText).forEach((text, index) => replaceText(text, wanted[index]!))
}

function replaceText(text: Y.XmlText, next: string): void {
  const plain = (text.toDelta() as { insert: unknown }[]).map((part) => (typeof part.insert === 'string' ? part.insert : '')).join('')
  if (plain === next || plain.length !== text.length) return
  // words and single white-space characters: a word keeps its identity when only the space beside it changes
  const units = plain.match(/\s|\S+/g) ?? []
  const wanted = next.match(/\s|\S+/g) ?? []
  const offsets = [0]
  for (const unit of units) offsets.push(offsets[offsets.length - 1]! + unit.length)
  for (const { start, length, insert } of changes(units, wanted).reverse()) {
    const from = offsets[start]!
    const to = offsets[start + length]!
    if (to > from) text.delete(from, to - from)
    if (insert.length > 0) text.insert(from, insert.join(''))
  }
}

interface Change {
  /** first unit replaced */
  start: number
  length: number
  insert: string[]
}

const blank = (unit: string | undefined): boolean => unit !== undefined && /^\s$/.test(unit)

/**
 * The changes from `units` to `wanted`. A word is added or removed with the space behind it, never with the one before
 * it or with none, so that a word another person adds at the same place at the same moment stays apart from it.
 */
function changes(units: string[], wanted: string[]): Change[] {
  const result: Change[] = []
  for (const chunk of diffIndices(units, wanted)) {
    let [start] = chunk.buffer1
    const [, length] = chunk.buffer1
    const [insertStart, insertLength] = chunk.buffer2
    let insert = wanted.slice(insertStart, insertStart + insertLength)
    if (insertLength === 0) {
      while (blank(units[start]) && units[start] === units[start + length]) start++
    } else if (length === 0) {
      while (blank(insert[0]) && insert[0] === units[start]) {
        insert = [...insert.slice(1), insert[0]!]
        start++
      }
      // "a" and " " added around a space that stays is "a " added before it
      const previous = result[result.length - 1]
      if (previous && previous.length === 0 && previous.insert.length > 0) {
        const between = units.slice(previous.start, start)
        const tail = insert.slice(insert.length - between.length)
        if (between.length > 0 && between.length <= insert.length && between.every((unit, index) => blank(unit) && unit === tail[index])) {
          previous.insert.push(...between, ...insert.slice(0, insert.length - between.length))
          continue
        }
      }
    }
    result.push({ start, length, insert })
  }
  return result
}

const text = (node: ProseMirrorNode): string => node.textBetween(0, node.content.size, ' ', ' ')

const wordsIn = (node: ProseMirrorNode): Set<string> => new Set(tokenize(text(node)).map((unit) => unit.trim()).filter(Boolean))

/** How much of the words of two blocks they share; an empty block continues anything, a person may be typing in it. */
function similarity(a: ProseMirrorNode, b: ProseMirrorNode, left: Set<string>, right: Set<string>): number {
  if (a.type !== b.type) return 0
  if (left.size === 0 && right.size === 0) return 1
  if (left.size === 0 || right.size === 0) return THRESHOLD
  let shared = 0
  left.forEach((word) => {
    if (right.has(word)) shared++
  })
  return shared / (left.size + right.size - shared)
}

/** For each new block the old one it continues, or null: equal blocks first, then the most similar ones in order. */
function align(old: ProseMirrorNode[], next: ProseMirrorNode[]): Array<number | null> {
  const result: Array<number | null> = new Array(next.length).fill(null)
  const key = (node: ProseMirrorNode) => JSON.stringify(node.toJSON())
  let o = 0
  let n = 0
  const block = (oldEnd: number, newEnd: number) => {
    const rows = oldEnd - o
    const cols = newEnd - n
    const left = old.slice(o, oldEnd).map(wordsIn)
    const right = next.slice(n, newEnd).map(wordsIn)
    const best: number[][] = Array.from({ length: rows + 1 }, () => new Array<number>(cols + 1).fill(0))
    for (let i = 1; i <= rows; i++) {
      for (let j = 1; j <= cols; j++) {
        const s = similarity(old[o + i - 1]!, next[n + j - 1]!, left[i - 1]!, right[j - 1]!)
        best[i]![j] = Math.max(best[i - 1]![j]!, best[i]![j - 1]!, s >= THRESHOLD ? best[i - 1]![j - 1]! + s : 0)
      }
    }
    let i = rows
    let j = cols
    while (i > 0 && j > 0) {
      const s = similarity(old[o + i - 1]!, next[n + j - 1]!, left[i - 1]!, right[j - 1]!)
      if (s >= THRESHOLD && best[i]![j] === best[i - 1]![j - 1]! + s) {
        result[n + j - 1] = o + i - 1
        i--
        j--
      } else if (best[i]![j] === best[i - 1]![j]) i--
      else j--
    }
    pairRest(o, oldEnd, n, newEnd)
  }
  /**
   * Old and new blocks left over between two that continue each other are paired in order when their type is the same,
   * also without a common word: a block that is changed keeps what another person types in it at the same moment, one
   * that is deleted and built again does not.
   */
  const pairRest = (oldStart: number, oldEnd: number, newStart: number, newEnd: number) => {
    let free = oldStart
    for (let at = newStart; at < newEnd; at++) {
      if (result[at] !== null) {
        free = result[at]! + 1
        continue
      }
      let limit = oldEnd
      for (let later = at + 1; later < newEnd; later++) {
        if (result[later] !== null) {
          limit = result[later]!
          break
        }
      }
      for (let candidate = free; candidate < limit; candidate++) {
        if (old[candidate]!.type === next[at]!.type) {
          result[at] = candidate
          free = candidate + 1
          break
        }
      }
    }
  }
  for (const chunk of diffIndices(old.map(key), next.map(key))) {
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

/** A block of the new text continues an old one that shares at least this part of its words. */
const THRESHOLD = 0.2

/** Bottom-up, so that a table whose rows all lost their cells goes as well; elements the schema does not know stay. */
function removeEmptied(parent: Y.XmlFragment, schema: Schema): boolean {
  let removed = false
  for (let index = parent.length - 1; index >= 0; index--) {
    const child = parent.get(index)
    if (!(child instanceof Y.XmlElement)) continue
    if (removeEmptied(child, schema)) removed = true
    const type = schema.nodes[child.nodeName]
    if (child.length === 0 && type && !type.isLeaf && !type.inlineContent) {
      parent.delete(index, 1)
      removed = true
    }
  }
  return removed
}
