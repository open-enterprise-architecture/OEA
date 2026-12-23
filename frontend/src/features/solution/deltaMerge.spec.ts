import { describe, expect, it } from 'vitest'
import { mergeDelta, type Values } from './deltaMerge'

// spec solution/solution-deltas, "Merge of a concurrent edit" (US-168 AC2, AC3; design D6): a table over base, own and theirs.
type Row = [string, Values, Values, Values, Values, string[]]

const rows: Row[] = [
  ['nothing changed', { a: '1' }, { a: '1' }, { a: '1' }, { a: '1' }, []],
  ['the person did not touch it: the server value comes in', { a: '1' }, { a: '1' }, { a: '2' }, { a: '2' }, []],
  ['only the person changed it: it stays', { a: '1' }, { a: '5' }, { a: '1' }, { a: '5' }, []],
  ['both changed it to the same value: no conflict', { a: '1' }, { a: '5' }, { a: '5' }, { a: '5' }, []],
  ['both changed it differently: the own value stays and is reported', { a: '1' }, { a: '5' }, { a: '2' }, { a: '5' }, ['a']],
  ['the other added an attribute: it comes in', {}, {}, { a: '2' }, { a: '2' }, []],
  ['the person added an attribute: it stays', {}, { a: '5' }, {}, { a: '5' }, []],
  ['both added the attribute with different values: conflict', {}, { a: '5' }, { a: '2' }, { a: '5' }, ['a']],
  ['the other took the attribute out and the person did not touch it: it leaves', { a: '1' }, { a: '1' }, {}, {}, []],
  ['the other took the attribute out and the person changed it: the own value stays and is reported', { a: '1' }, { a: '5' }, {}, { a: '5' }, ['a']],
  ['the person took the attribute out and the other did not touch it: it stays out', { a: '1' }, {}, { a: '1' }, {}, []],
  ['the person took it out and the other changed it: removed, reported', { a: '1' }, {}, { a: '2' }, {}, ['a']],
  ['both took it out: nothing', { a: '1' }, {}, {}, {}, []],
  ['an empty value is a value: the person cleared, the other changed', { a: '1' }, { a: '' }, { a: '2' }, { a: '' }, ['a']],
  [
    'other fields merge independently',
    { name: 'A', description: 'D', x: '1' },
    { name: 'B', description: 'D', x: '1' },
    { name: 'A', description: 'E', x: '2' },
    { name: 'B', description: 'E', x: '2' },
    [],
  ],
]

describe('merge of a delta', () => {
  it.each(rows)('%s', (_name, base, own, theirs, expected, conflicts) => {
    const merged = mergeDelta(base, own, theirs)
    expect(merged.values).toEqual(expected)
    expect(merged.conflicts.map((conflict) => conflict.key)).toEqual(conflicts)
    expect(merged.base).toEqual(theirs)
  })

  it('reports both values of a conflict', () => {
    const [conflict] = mergeDelta({ a: '1' }, { a: '5' }, { a: '2' }).conflicts
    expect(conflict).toEqual({ key: 'a', theirs: '2', mine: '5' })
  })

  it('does not change its input', () => {
    const base = { a: '1' }
    const own = { a: '5' }
    const theirs = { a: '2' }
    mergeDelta(base, own, theirs)
    expect([base, own, theirs]).toEqual([{ a: '1' }, { a: '5' }, { a: '2' }])
  })

  it('is stable: merging the result again against the same server state changes nothing', () => {
    const first = mergeDelta({ a: '1', b: '1' }, { a: '5', b: '1' }, { a: '2', b: '3' })
    const second = mergeDelta(first.base, first.values, { a: '2', b: '3' })
    expect(second.values).toEqual(first.values)
    expect(second.conflicts).toEqual([])
  })
})
