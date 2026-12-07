import { describe, expect, it } from 'vitest'
import {
  CHAPTER_REFERENCE_AT_START,
  matchChapterReference,
  referenceName,
  REFERENCE_SUGGESTIONS,
  suggestChapters,
  type ChapterReferenceTarget,
} from './chapterReference'

// spec repository/documentation-rendering "Chapter cross-references" (design D1 and D2 of us-131-chapter-cross-references)
const ID = '0b9f1a52-6d2e-4c1e-9a53-5b6f3c2d7e81'
const reference = (name: string, id = ID) => `{{${name}#chapter:${id}}}`

describe('matchChapterReference', () => {
  it.each([
    ['a name of 1 character', 'A', true],
    ['a name of 200 characters', 'n'.repeat(200), true],
    ['a name of 0 characters', '', false],
    ['a name of 201 characters', 'n'.repeat(201), false],
    ['a name with a #', 'Part #2', true],
    ['a name with a {', 'a{b', false],
    ['a name with a }', 'a}b', false],
    ['a name with a |', 'a|b', false],
    ['a name with a line break', 'a\nb', false],
    ['a name with markup', '<script>x</script>', true],
  ])('%s: %s', (_label, name, recognized) => {
    expect(matchChapterReference(reference(name), 0)?.name).toBe(recognized ? name : undefined)
  })

  it.each([
    ['an upper-case UUID', ID.toUpperCase(), true],
    ['a lower-case UUID', ID, true],
    ['an ID of 35 characters', ID.slice(0, -1), false],
    ['an ID of 37 characters', `${ID}0`, false],
    ['an ID that is not hexadecimal', ID.replace('0b9f', '0bzf'), false],
  ])('%s', (_label, id, recognized) => {
    expect(matchChapterReference(reference('A', id), 0)?.referenceId).toBe(recognized ? id : undefined)
  })

  it('matches at the position only', () => {
    const text = `see ${reference('A')} here`
    expect(matchChapterReference(text, 0)).toBeUndefined()
    expect(matchChapterReference(text, 4)?.raw).toBe(reference('A'))
  })

  it('anchors the editor pattern at the start', () => {
    expect(CHAPTER_REFERENCE_AT_START.test(reference('A'))).toBe(true)
    expect(CHAPTER_REFERENCE_AT_START.test(` ${reference('A')}`)).toBe(false)
  })
})

describe('referenceName', () => {
  it.each([
    ['Building block view', 'Building block view'],
    ['a|b{c}d', 'a b c d'],
    ['two\nlines', 'two lines'],
  ])('writes %s as %s', (title, name) => {
    expect(referenceName(title)).toBe(name)
  })
})

function target(title: string, alias: string | null = null, n = 0): ChapterReferenceTarget {
  return { referenceId: `00000000-0000-4000-8000-${String(n).padStart(12, '0')}`, id: `id-${n}`, title, alias }
}

describe('suggestChapters', () => {
  const chapters = [target('Context', null, 1), target('Building block view', 'bbv', 2), target('Runtime of the building blocks', 'runtime', 3)]

  it('lists the chapters whose title starts with the query before those containing it, each in the order given', () => {
    expect(suggestChapters(chapters, 'buil').map((entry) => entry.title)).toEqual(['Building block view', 'Runtime of the building blocks'])
    expect(suggestChapters(chapters, 'block').map((entry) => entry.title)).toEqual(['Building block view', 'Runtime of the building blocks'])
    expect(suggestChapters(chapters, 'o').map((entry) => entry.title)).toEqual(['Context', 'Building block view', 'Runtime of the building blocks'])
    expect(suggestChapters(chapters, 'ru').map((entry) => entry.title)).toEqual(['Runtime of the building blocks'])
  })

  it('puts a prefix match ahead of an earlier chapter that only contains the query', () => {
    const list = [target('Appendix of Runtime', null, 1), target('Runtime', null, 2)]
    expect(suggestChapters(list, 'run').map((entry) => entry.title)).toEqual(['Runtime', 'Appendix of Runtime'])
  })

  it('finds a chapter by its alias, ignoring case', () => {
    expect(suggestChapters(chapters, 'BBV').map((entry) => entry.title)).toEqual(['Building block view'])
  })

  it('lists every chapter for an empty query and none for a query that matches nothing', () => {
    expect(suggestChapters(chapters, '')).toHaveLength(3)
    expect(suggestChapters(chapters, 'zzz')).toEqual([])
  })

  it.each([
    [REFERENCE_SUGGESTIONS - 1, REFERENCE_SUGGESTIONS - 1],
    [REFERENCE_SUGGESTIONS, REFERENCE_SUGGESTIONS],
    [REFERENCE_SUGGESTIONS + 1, REFERENCE_SUGGESTIONS],
  ])('lists at most 20 chapters: %i matching show %i', (count, shown) => {
    const many = Array.from({ length: count }, (_value, index) => target(`Chapter ${index}`, null, index))
    expect(suggestChapters(many, 'chap')).toHaveLength(shown)
  })
})
