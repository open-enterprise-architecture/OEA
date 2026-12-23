import { describe, expect, it } from 'vitest'
import { familyOf } from './metatypes'

const types = [
  { id: 'a' },
  { id: 'b', baseMetatypeId: 'a' },
  { id: 'c', baseMetatypeId: 'b' },
  { id: 'd', baseMetatypeId: null },
  { id: 'e', baseMetatypeId: 'd' },
]

describe('familyOf', () => {
  it('contains the root and every derived type, direct or indirect', () => {
    expect([...familyOf(['a'], types)].sort()).toEqual(['a', 'b', 'c'])
  })

  it('does not contain base types or unrelated ones', () => {
    expect(familyOf(['b'], types).has('a')).toBe(false)
    expect(familyOf(['b'], types).has('d')).toBe(false)
  })

  it('keeps a root that the list does not know', () => {
    expect([...familyOf(['x'], types)]).toEqual(['x'])
  })

  it('joins several roots', () => {
    expect([...familyOf(['a', 'd'], types)].sort()).toEqual(['a', 'b', 'c', 'd', 'e'])
  })
})
