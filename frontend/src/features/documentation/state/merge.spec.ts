import { describe, expect, it } from 'vitest'
import { acceptBlock, conflictBlocks, hasMarkers, markerEnd, mergeTexts, MARKER_REPOSITORY, MARKER_SEPARATOR, MARKER_SOLUTION } from './merge'

// spec solution/solution-go-live "Merge window for documentation conflicts" (design D6 of us-071-solution-documentation)
const BASE = 'First paragraph.\n\nSecond paragraph.\n\nThird paragraph.'

describe('mergeTexts', () => {
  it('merges separate changes without a marker', () => {
    const merged = mergeTexts(BASE, 'First paragraph.\n\nSecond paragraph.\n\nThird paragraph, extended in the repository.', 'First paragraph, changed in the solution.\n\nSecond paragraph.\n\nThird paragraph.')
    expect(merged).toBe('First paragraph, changed in the solution.\n\nSecond paragraph.\n\nThird paragraph, extended in the repository.')
    expect(hasMarkers(merged)).toBe(false)
    expect(conflictBlocks(merged)).toEqual([])
  })

  it('gives an overlapping change as one block between the markers', () => {
    const merged = mergeTexts(BASE, 'First paragraph.\n\nSecond, repository.\n\nThird paragraph.', 'First paragraph.\n\nSecond, solution.\n\nThird paragraph.')
    expect(merged).toBe(['First paragraph.', '', MARKER_SOLUTION, 'Second, solution.', MARKER_SEPARATOR, 'Second, repository.', MARKER_REPOSITORY, '', 'Third paragraph.'].join('\n'))
    const blocks = conflictBlocks(merged)
    expect(blocks).toHaveLength(1)
    expect(blocks[0]).toMatchObject({ solution: ['Second, solution.'], repository: ['Second, repository.'] })
  })

  it('takes a change of one side alone and an identical change of both sides once', () => {
    expect(mergeTexts(BASE, BASE, 'Only the solution.')).toBe('Only the solution.')
    expect(mergeTexts(BASE, 'Only the repository.', BASE)).toBe('Only the repository.')
    expect(mergeTexts(BASE, 'Same change.', 'Same change.')).toBe('Same change.')
  })

  it('keeps an empty text and a text without a trailing newline', () => {
    expect(mergeTexts('', '', '')).toBe('')
    expect(mergeTexts('a\n', 'a\n', 'a\nb\n')).toBe('a\nb\n')
  })
})

describe('acceptBlock', () => {
  const conflicted = ['Before', MARKER_SOLUTION, 'solution 1', 'solution 2', MARKER_SEPARATOR, 'repository 1', MARKER_REPOSITORY, 'Between', MARKER_SOLUTION, 'solution B', MARKER_SEPARATOR, 'repository B', MARKER_REPOSITORY, 'After'].join('\n')

  it.each([
    ['solution', 'Before\nsolution 1\nsolution 2\nBetween'],
    ['repository', 'Before\nrepository 1\nBetween'],
    ['both', 'Before\nsolution 1\nsolution 2\nrepository 1\nBetween'],
  ] as const)('accepts %s for the first block and keeps the second', (side, expected) => {
    const result = acceptBlock(conflicted, 0, side)
    expect(result.startsWith(expected)).toBe(true)
    expect(conflictBlocks(result)).toHaveLength(1)
    expect(result.endsWith(['Between', MARKER_SOLUTION, 'solution B', MARKER_SEPARATOR, 'repository B', MARKER_REPOSITORY, 'After'].join('\n'))).toBe(true)
  })

  it('removes the last marker with the last block, and ignores an unknown block', () => {
    const once = acceptBlock(conflicted, 0, 'solution')
    const twice = acceptBlock(once, 0, 'repository')
    expect(hasMarkers(twice)).toBe(false)
    expect(twice).toBe('Before\nsolution 1\nsolution 2\nBetween\nrepository B\nAfter')
    expect(acceptBlock(conflicted, 5, 'solution')).toBe(conflicted)
  })
})

describe('hasMarkers', () => {
  it.each([
    ['no marker', 'plain text', false],
    [MARKER_SOLUTION, `a\n${MARKER_SOLUTION}\nb`, true],
    [MARKER_SEPARATOR, `a\n${MARKER_SEPARATOR}\nb`, true],
    [MARKER_REPOSITORY, `a\n${MARKER_REPOSITORY}\nb`, true],
    ['a marker inside a line', `text ${MARKER_SEPARATOR} text`, false],
  ])('%s -> %s', (_name, text, expected) => {
    expect(hasMarkers(text)).toBe(expected)
  })

  it('finds no block in an unfinished marker', () => {
    expect(conflictBlocks(`${MARKER_SOLUTION}\nonly one side`)).toEqual([])
  })
})

describe('a merge against an earlier solution of a plateau', () => {
  const merged = mergeTexts(BASE, 'First paragraph.\n\nSecond, earlier solution.\n\nThird paragraph.', 'First paragraph.\n\nSecond, solution.\n\nThird paragraph.', 'CRM Replacement')

  it('closes the block with the name of the earlier solution', () => {
    expect(merged).toContain('>>>>>>> CRM Replacement')
    expect(merged).not.toContain(MARKER_REPOSITORY)
    expect(markerEnd('CRM Replacement')).toBe('>>>>>>> CRM Replacement')
  })

  it('finds, accepts and counts the markers by that name only', () => {
    expect(conflictBlocks(merged, 'CRM Replacement')).toHaveLength(1)
    expect(conflictBlocks(merged)).toEqual([])
    expect(hasMarkers(merged, 'CRM Replacement')).toBe(true)
    expect(hasMarkers(merged)).toBe(true)
    const accepted = acceptBlock(merged, 0, 'repository', 'CRM Replacement')
    expect(accepted).toBe('First paragraph.\n\nSecond, earlier solution.\n\nThird paragraph.')
    expect(hasMarkers(accepted, 'CRM Replacement')).toBe(false)
  })
})

describe('the label of the own side (SCR-073)', () => {
  it('writes and reads the markers with both labels', () => {
    const merged = mergeTexts('a\nb', 'a\nTheirs', 'a\nMine', 'Current text', 'Your text')
    expect(merged).toBe(['a', '<<<<<<< Your text', 'Mine', MARKER_SEPARATOR, 'Theirs', '>>>>>>> Current text'].join('\n'))
    expect(conflictBlocks(merged, 'Current text', 'Your text')).toHaveLength(1)
    expect(hasMarkers(merged, 'Current text', 'Your text')).toBe(true)
    expect(acceptBlock(merged, 0, 'both', 'Current text', 'Your text')).toBe('a\nMine\nTheirs')
  })

  it('does not take the markers of the other labels for blocks', () => {
    const merged = mergeTexts('a\nb', 'a\nTheirs', 'a\nMine', 'Current text', 'Your text')
    expect(conflictBlocks(merged)).toHaveLength(0)
    expect(hasMarkers(merged, 'Current text', 'Your text')).toBe(true)
    expect(hasMarkers('a\nb', 'Current text', 'Your text')).toBe(false)
  })
})
