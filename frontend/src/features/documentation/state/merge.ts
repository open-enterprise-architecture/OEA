import { diff3Merge } from 'node-diff3'

// The three-way merge of the merge window SCR-070 (design D6 of us-071-solution-documentation): a line-based diff3 of the
// copied text, the repository text and the solution text. Changes that do not overlap are merged; an overlapping change
// becomes a block between the marker lines below, which "Accept solution", "Accept repository" and "Accept both" resolve.

export const MARKER_SOLUTION = '<<<<<<< Solution'
export const MARKER_SEPARATOR = '======='
export const MARKER_REPOSITORY = '>>>>>>> Repository'

/** The closing marker for the other side: `Repository`, or the name of the earlier solution of a plateau (SCR-070). */
export function markerEnd(label = 'Repository'): string {
  return `>>>>>>> ${label}`
}

/** The opening marker for the own side: `Solution` in SCR-070, `Own text` in the list of kept texts (SCR-073). */
export function markerStart(ownLabel = 'Solution'): string {
  return `<<<<<<< ${ownLabel}`
}

/** The text with the merged changes of both sides and a conflict block for every overlapping change. */
export function mergeTexts(base: string, repository: string, solution: string, label = 'Repository', ownLabel = 'Solution'): string {
  const regions = diff3Merge(solution.split('\n'), base.split('\n'), repository.split('\n'), { excludeFalseConflicts: true })
  const lines: string[] = []
  for (const region of regions) {
    if (region.ok) {
      lines.push(...region.ok)
    } else {
      lines.push(markerStart(ownLabel), ...region.conflict.a, MARKER_SEPARATOR, ...region.conflict.b, markerEnd(label))
    }
  }
  return lines.join('\n')
}

/** A conflict block of a text: the lines of both sides and its position. */
export interface ConflictBlock {
  /** the index of the line `<<<<<<< Solution` */
  start: number
  /** the index of the line `>>>>>>> Repository` */
  end: number
  solution: string[]
  repository: string[]
}

/** The conflict blocks of the text in order; a marker line without its partners is no block. */
export function conflictBlocks(text: string, label = 'Repository', ownLabel = 'Solution'): ConflictBlock[] {
  const lines = text.split('\n')
  const blocks: ConflictBlock[] = []
  for (let index = 0; index < lines.length; index++) {
    if (lines[index] !== markerStart(ownLabel)) continue
    const separator = lines.indexOf(MARKER_SEPARATOR, index + 1)
    const end = separator < 0 ? -1 : lines.indexOf(markerEnd(label), separator + 1)
    if (end < 0) break
    blocks.push({ start: index, end, solution: lines.slice(index + 1, separator), repository: lines.slice(separator + 1, end) })
    index = end
  }
  return blocks
}

/** Whether a marker line is left in the text. */
export function hasMarkers(text: string, label = 'Repository', ownLabel = 'Solution'): boolean {
  return text.split('\n').some((line) => line === markerStart(ownLabel) || line === MARKER_SEPARATOR || line === markerEnd(label))
}

/** Resolves the block (by its index) with one side or both: the solution lines, then the repository lines. */
export function acceptBlock(text: string, blockIndex: number, side: 'solution' | 'repository' | 'both', label = 'Repository', ownLabel = 'Solution'): string {
  const block = conflictBlocks(text, label, ownLabel)[blockIndex]
  if (!block) return text
  const lines = text.split('\n')
  const kept = side === 'solution' ? block.solution : side === 'repository' ? block.repository : [...block.solution, ...block.repository]
  lines.splice(block.start, block.end - block.start + 1, ...kept)
  return lines.join('\n')
}
