import { describe, expect, it } from 'vitest'
import type { KeptListed } from './keptContent'
import { canSave, characterCount, checkResolution, OTHER_LABEL, OWN_LABEL, prepareResolution, withReason } from './keptTexts'

// spec documentation-co-editing "Resolving a text not applied" (US-179, design D5): the rules of the resolve pane

const entry = (extra: Partial<KeptListed> = {}): KeptListed => ({
  version: 1,
  kind: 'listed',
  reason: 'too-long',
  recordId: 'r',
  chapterId: 'c',
  document: { kind: 'entity', entityId: 1, collectionId: 'x' },
  names: { document: 'D', chapter: 'C', subject: 'S' },
  own: 'a\nMine',
  base: 'a\nb',
  ...extra,
})

describe('characterCount', () => {
  it.each([
    ['', 0],
    ['abc', 3],
    ['\u{1F600}', 1],
    ['a\u{1F600}b', 3],
    ['\uD83D', 1],
    ['\u00e4', 1],
  ])('counts %j as %i characters', (text, count) => expect(characterCount(text)).toBe(count))
})

describe('prepareResolution', () => {
  it('merges the own text into the current one and takes the own names', () => {
    const merged = prepareResolution(entry({ title: { own: 'Aims', base: 'Goals' }, alias: { own: 'aims', base: null } }), { title: 'Targets', alias: null, content: 'a\nTheirs', version: 2 })
    expect(merged.title).toBe('Aims')
    expect(merged.alias).toBe('aims')
    expect(merged.content).toBe(['a', `<<<<<<< ${OWN_LABEL}`, 'Mine', '=======', 'Theirs', `>>>>>>> ${OTHER_LABEL}`].join('\n'))
  })

  it('takes the names of the chapter when none was changed, and the current text for a name', () => {
    expect(prepareResolution(entry(), { title: 'Targets', alias: 'x', content: 'a\nb', version: 2 })).toEqual({ title: 'Targets', alias: 'x', content: 'a\nMine' })
    expect(prepareResolution(entry({ reason: 'renamed' }), { title: 'T', alias: null, content: 'Current', version: 2 }).content).toBe('Current')
  })
})

describe('checkResolution', () => {
  const draft = (content: string, title = 'T', alias = '') => ({ title, alias, content })
  it.each([
    [100_000, false],
    [100_001, true],
  ])('%i characters: too long %s', (length, tooLong) => {
    const checks = checkResolution(entry(), draft('x'.repeat(length)))
    expect(checks.tooLong).toBe(tooLong)
    expect(checks.excess).toBe(tooLong ? 1 : 0)
    expect(canSave(checks)).toBe(!tooLong)
  })

  it('checks no length for a name', () => {
    expect(checkResolution(entry({ reason: 'renamed' }), draft('x'.repeat(100_001))).tooLong).toBe(false)
  })

  it('does not save with a marker left', () => {
    const checks = checkResolution(entry(), draft(`a\n<<<<<<< ${OWN_LABEL}\nb`))
    expect(checks.markersLeft).toBe(true)
    expect(canSave(checks)).toBe(false)
  })
})

describe('withReason', () => {
  it('replaces the reason and the detail', () => {
    expect(withReason(entry({ reason: 'read-only', detail: 'archived' }), 'deleted')).not.toHaveProperty('detail')
    expect(withReason(entry(), 'read-only', 'forbidden')).toMatchObject({ reason: 'read-only', detail: 'forbidden' })
  })
})
