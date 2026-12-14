import { describe, expect, it } from 'vitest'
import type { TrmCategoryNode } from '../api/trm'
import { descendantsOf, dropVerdict, heightOf, indexOf, reviewFilter } from './trmTree'

// the rules of the tree (us-115-trm-categories task 4.2): the review filter keeps stale nodes with their ancestors, a drop is
// blocked for itself, a descendant, a subtree passing the fifth level and an imported category; the fifth level itself is allowed

function node(entityId: number, parentEntityId: number | null, level: number, extra: Partial<TrmCategoryNode> = {}): TrmCategoryNode {
  return {
    entityId,
    name: `Category ${entityId}`,
    parentEntityId,
    level,
    sourcePackage: null,
    preferredStandard: null,
    acceptedAlternativeCount: 0,
    deprecatedOptionCount: 0,
    classifiedEntityCount: 0,
    lastReviewed: null,
    lastReviewedRestricted: false,
    stale: false,
    ...extra,
  }
}

/** a chain 1 > 2 > 3 (levels 1 to 3), a second root 4 with the child 5, and a lone root 6 */
const NODES = [node(1, null, 1), node(2, 1, 2), node(3, 2, 3), node(4, null, 1), node(5, 4, 2), node(6, null, 1)]
const index = indexOf(NODES)

/** a chain of the given length: the IDs 10, 11, ... on the levels 1, 2, ... */
function chain(length: number) {
  return indexOf(Array.from({ length }, (_, i) => node(10 + i, i === 0 ? null : 9 + i, i + 1)))
}

describe('Tree of the TRM categories', () => {
  it('knows the descendants and the height of a subtree', () => {
    expect([...descendantsOf(index, 1)].sort()).toEqual([2, 3])
    expect(heightOf(index, 1)).toBe(3)
    expect(heightOf(index, 6)).toBe(1)
  })

  it('keeps the stale nodes with all their ancestors under the review filter', () => {
    const nodes = [node(1, null, 1), node(2, 1, 2), node(3, 2, 3, { stale: true }), node(4, null, 1), node(5, 4, 2)]
    expect([...reviewFilter(indexOf(nodes), nodes)].sort()).toEqual([1, 2, 3])
  })

  it('keeps nothing when no node is stale', () => {
    expect(reviewFilter(index, NODES).size).toBe(0)
  })

  it('blocks a drop on itself and below a descendant', () => {
    expect(dropVerdict(index, 1, 1)).toEqual({ allowed: false, reason: 'self' })
    expect(dropVerdict(index, 1, 3)).toEqual({ allowed: false, reason: 'descendant' })
  })

  it('blocks a drop onto the parent it already has, at the top level too', () => {
    expect(dropVerdict(index, 2, 1)).toEqual({ allowed: false, reason: 'unchanged' })
    expect(dropVerdict(index, 1, null)).toEqual({ allowed: false, reason: 'unchanged' })
  })

  it('allows a move to another category and to the top level', () => {
    expect(dropVerdict(index, 3, 6)).toEqual({ allowed: true })
    expect(dropVerdict(index, 3, null)).toEqual({ allowed: true })
  })

  it('allows the fifth level and blocks the sixth', () => {
    // a lone node under the fourth level ends on the fifth, under the fifth on the sixth
    const four = indexOf([...chain(4).byId.values(), node(30, null, 1)])
    const five = indexOf([...chain(5).byId.values(), node(30, null, 1)])
    expect(dropVerdict(four, 30, 13)).toEqual({ allowed: true })
    expect(dropVerdict(five, 30, 14)).toEqual({ allowed: false, reason: 'depth' })
  })

  it('blocks a subtree whose last level would be the sixth although its root fits', () => {
    const nodes = [...chain(3).byId.values(), node(40, null, 1), node(41, 40, 2), node(42, 41, 3)]
    // under level 3 the root is on level 4 and its grandchild on level 6
    expect(dropVerdict(indexOf(nodes), 40, 12)).toEqual({ allowed: false, reason: 'depth' })
    // under level 2 the grandchild ends on level 5
    expect(dropVerdict(indexOf(nodes), 40, 11)).toEqual({ allowed: true })
  })

  it('never lets an imported category be dropped', () => {
    const nodes = [node(1, null, 1, { sourcePackage: { packageId: 'togaf', version: '10', name: 'TOGAF' } as never }), node(2, null, 1)]
    expect(dropVerdict(indexOf(nodes), 1, 2)).toEqual({ allowed: false, reason: 'imported' })
  })
})
