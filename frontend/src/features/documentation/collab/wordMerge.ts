import { diffIndices } from 'node-diff3'

// The three-way merge of the session (design D7 of us-178-document-co-editing): per word, not per line like the merge
// window SCR-070. Changes of the two sides that do not touch each other are both applied. Where both sides changed the
// same words, both stay, and words both sides wrote are kept once, so a merge never loses typed text and never repeats
// a change that both sides made.
//
// The text is cut into units: a word with the spaces after it, and every run of white space with a line break as a unit
// of its own, so deleting the last word of a paragraph never deletes the break behind it. Units are compared by their
// word; a change of the white space alone is applied as a change of that unit.

interface Edit {
  /** first base unit replaced */
  start: number
  /** end (exclusive) of the replaced base units; equal to start for an insertion */
  end: number
  replacement: string[]
  own: boolean
  /** a change of the white space after a word that stays */
  spacing?: boolean
}

/** The text as units; joining them gives the text again. */
export function tokenize(text: string): string[] {
  return text.match(/\s*\n\s*|[^\S\n]*\S+[^\S\n]*|[^\S\n]+/g) ?? []
}

/**
 * What a unit is compared by: its word, or the kind of white space (a line break is not a space). The rule below the
 * head of a table is as long as the column is wide; its length is no change by a person.
 */
const word = (unit: string): string =>
  unit.trim().replace(/^(:?)-{2,}(:?)$/, '$1---$2') || (unit.includes('\n') ? '\n' : ' ')

function edits(base: string[], side: string[], own: boolean): Edit[] {
  const result: Edit[] = []
  let b = 0
  let s = 0
  const common = (length: number) => {
    for (let index = 0; index < length; index++) {
      // the same word with other white space: the unit is changed
      if (base[b + index] !== side[s + index]) {
        result.push({ start: b + index, end: b + index + 1, replacement: [side[s + index]!], own, spacing: true })
      }
    }
  }
  for (const chunk of diffIndices(base.map(word), side.map(word))) {
    const [baseStart, baseLength] = chunk.buffer1
    const [sideStart, sideLength] = chunk.buffer2
    common(baseStart - b)
    result.push({ start: baseStart, end: baseStart + baseLength, replacement: side.slice(sideStart, sideStart + sideLength), own })
    b = baseStart + baseLength
    s = sideStart + sideLength
  }
  common(base.length - b)
  return result
}

function same(a: Edit, b: Edit): boolean {
  return a.start === b.start && a.end === b.end && a.replacement.length === b.replacement.length
    && a.replacement.every((unit, index) => word(unit) === word(b.replacement[index]!))
}

/** The text of the units; where the merge put two words next to each other, a space keeps them apart. */
function join(units: string[]): string {
  let text = ''
  for (const unit of units) {
    if (unit === '') continue
    if (text !== '' && /\S$/.test(text) && /^\S/.test(unit)) text += ' '
    text += unit
  }
  return text
}

const isLineBreak = (unit: string): boolean => unit.includes('\n')

const hasWord = (unit: string): boolean => /[\p{L}\p{N}]/u.test(unit)

/** The units as lines: every line ends with its line-break unit, the last one may lack it. */
function toLines(units: string[]): string[][] {
  const lines: string[][] = []
  let current: string[] = []
  for (const unit of units) {
    current.push(unit)
    if (isLineBreak(unit)) {
      lines.push(current)
      current = []
    }
  }
  if (current.length > 0) lines.push(current)
  return lines
}

const lineKey = (line: string[]): string => line.map(word).join(' ')

/**
 * Both unit lists as one, the words they share once, the others of `a` before those of `b` at the same place. Where a
 * side holds whole lines (a list item, a table row, a heading) the lines are the unit of comparison: two different lines
 * inserted at one place stay two lines, and the punctuation of a line is never shared with another one.
 */
function union(a: string[], b: string[]): string[] {
  if (a.some(isLineBreak) || b.some(isLineBreak)) return unionLines(toLines(a), toLines(b))
  const out: string[] = []
  let ai = 0
  let bi = 0
  const chunks = diffIndices(a.map(word), b.map(word))
  const push = (aEnd: number, bEnd: number) => {
    out.push(...a.slice(ai, aEnd))
    out.push(...b.slice(bi, bEnd))
    ai = aEnd
    bi = bEnd
  }
  chunks.forEach((chunk) => {
    const [aStart, aLength] = chunk.buffer1
    const [bStart, bLength] = chunk.buffer2
    let shared = aStart - ai
    // a mark (a list dash, a quote sign) in front of two different texts belongs to each of them, not to both
    if (shared > 0 && aLength > 0 && bLength > 0  && !hasWord(a[aStart - 1]!)) shared -= 1
    // the common units before the chunk: kept once (the units of `a` stand for both)
    out.push(...a.slice(ai, ai + shared))
    ai += shared
    bi += shared
    push(aStart + aLength, bStart + bLength)
  })
  out.push(...a.slice(ai))
  return out
}

/** Whether the shorter line has more than half of its words in the other one: both are the same line, one of them longer. */
function sameLine(a: string[], b: string[]): boolean {
  const left = new Set(a.filter(hasWord).map(word))
  const right = new Set(b.filter(hasWord).map(word))
  const shorter = Math.min(left.size, right.size)
  return shorter > 0 && [...left].filter((one) => right.has(one)).length > shorter / 2
}

/**
 * Lines that differ, in one order: a line both sides hold, one of them with more words (it was added here, reached the
 * others, and one side went on writing in it), is one line with the words of both; the other lines stay as they are.
 */
function pairLines(a: string[][], b: string[][]): string[][] {
  const out: string[][] = []
  let ai = 0
  let bi = 0
  while (ai < a.length || bi < b.length) {
    let am = -1
    let bm = -1
    search: for (let i = ai; i < a.length; i++) {
      for (let j = bi; j < b.length; j++) {
        if (sameLine(a[i]!, b[j]!)) {
          am = i
          bm = j
          break search
        }
      }
    }
    if (am < 0) break
    out.push(...a.slice(ai, am), ...b.slice(bi, bm))
    const ends = [a[am]!, b[bm]!].map((line) => line.filter(isLineBreak))
    const words = union(a[am]!.filter((unit) => !isLineBreak(unit)), b[bm]!.filter((unit) => !isLineBreak(unit)))
    out.push([...words, ...(ends[0]!.length > 0 ? ends[0]! : ends[1]!)])
    ai = am + 1
    bi = bm + 1
  }
  out.push(...a.slice(ai), ...b.slice(bi))
  return out
}

function unionLines(a: string[][], b: string[][]): string[] {
  const out: string[][] = []
  let ai = 0
  for (const chunk of diffIndices(a.map(lineKey), b.map(lineKey))) {
    const [aStart, aLength] = chunk.buffer1
    const [bStart, bLength] = chunk.buffer2
    out.push(...a.slice(ai, aStart))
    out.push(...pairLines(a.slice(aStart, aStart + aLength), b.slice(bStart, bStart + bLength)))
    ai = aStart + aLength
  }
  out.push(...a.slice(ai))
  const result: string[] = []
  out.forEach((line, index) => {
    result.push(...line)
    // a line that was the last one of its side and is followed by others ends here
    if (index < out.length - 1 && !isLineBreak(line[line.length - 1]!)) result.push('\n')
  })
  return result
}

/**
 * The merge of `theirs` (the text of the others) and `mine` (the own text), both derived from `base`.
 * Identical changes are applied once; where both changed the same words, both stay.
 */
export function mergeWords(base: string, theirs: string, mine: string): string {
  if (theirs === mine) return theirs
  if (base === mine) return theirs
  if (base === theirs) return mine
  const baseUnits = tokenize(base)
  const theirEdits = edits(baseUnits, tokenize(theirs), false)
  const rest = edits(baseUnits, tokenize(mine), true)
  const all: Edit[] = []
  // an edit that both sides made is applied once
  for (const edit of theirEdits) {
    const twin = rest.findIndex((candidate) => same(candidate, edit))
    if (twin >= 0) rest.splice(twin, 1)
    all.push(edit)
  }
  all.push(...rest)
  // a change of the white space after a word does not bring back a word the other side removed or changed
  const kept = all.filter((edit) => !edit.spacing || !all.some((other) => !other.spacing && other.own !== edit.own && other.start <= edit.start && edit.start < other.end))
  all.length = 0
  all.push(...kept)
  all.sort((a, b) => a.start - b.start || a.end - b.end || Number(a.own) - Number(b.own))

  // clusters of edits that touch each other: they replace the same units or insert at the same place
  const clusters: Edit[][] = []
  let clusterEnd = -1
  let clusterStart = -1
  for (const edit of all) {
    const current = clusters[clusters.length - 1]
    if (current && (edit.start < clusterEnd || edit.start === clusterStart)) {
      current.push(edit)
      clusterEnd = Math.max(clusterEnd, edit.end)
    } else {
      clusters.push([edit])
      clusterStart = edit.start
      clusterEnd = edit.end
    }
  }

  const out: string[] = []
  let position = 0
  for (const cluster of clusters) {
    const start = cluster[0]!.start
    const end = Math.max(...cluster.map((edit) => edit.end))
    out.push(...baseUnits.slice(position, start))
    const others = cluster.filter((edit) => !edit.own).flatMap((edit) => edit.replacement)
    const own = cluster.filter((edit) => edit.own).flatMap((edit) => edit.replacement)
    out.push(...(others.length > 0 && own.length > 0 ? union(others, own) : [...others, ...own]))
    // base units that no edit of the cluster replaced stay
    const covered = new Array<boolean>(Math.max(0, end - start)).fill(false)
    for (const edit of cluster) for (let index = edit.start; index < edit.end; index++) covered[index - start] = true
    for (let index = start; index < end; index++) if (!covered[index - start]) out.push(baseUnits[index]!)
    position = end
  }
  out.push(...baseUnits.slice(position))
  return repairTables(join(out))
}

const cellsOf = (line: string): string[] => {
  const cells = line.trim().replace(/^\|/, '').split(/(?<!\\)\|/)
  if (cells.length > 1 && cells[cells.length - 1]!.trim() === '') cells.pop()
  return cells.map((cell) => cell.trim())
}

const RULE = /^:?-{2,}:?(?:\s+:?-{2,}:?)*$/

/**
 * Both sides may add a column to one table. The rows then have more cells than the rule below the head, and Markdown
 * shows the table as text. Every row gets the cells of the widest one; no cell is dropped.
 */
function repairTables(text: string): string {
  const lines = text.split('\n')
  let fence: string | null = null
  for (let at = 0; at < lines.length; at++) {
    const mark = /^\s*(```+|~~~+)/.exec(lines[at]!)?.[1]
    if (mark && (fence === null || mark.startsWith(fence))) fence = fence === null ? mark : null
    if (fence !== null || at === 0 || !lines[at]!.startsWith('|') || !lines[at - 1]!.startsWith('|')) continue
    const rule = cellsOf(lines[at]!)
    if (!rule.every((cell) => RULE.test(cell))) continue
    let end = at + 1
    while (end < lines.length && lines[end]!.startsWith('|')) end++
    const rows = [lines[at - 1]!, ...lines.slice(at + 1, end)].map(cellsOf)
    const width = Math.max(...rows.map((row) => row.length))
    if (rule.length !== width || rule.some((cell) => /\s/.test(cell)) || rows.some((row) => row.length !== width)) {
      const line = (row: string[], fill: string) => `| ${Array.from({ length: width }, (_unused, index) => row[index] ?? fill).join(' | ')} |`
      lines[at - 1] = line(rows[0]!, '')
      lines[at] = line(rule.map((cell) => cell.split(/\s+/)[0]!), '---')
      for (let row = at + 1; row < end; row++) lines[row] = line(rows[row - at]!, '')
    }
    at = end - 1
  }
  return lines.join('\n')
}
