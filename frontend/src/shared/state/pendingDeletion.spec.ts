import { describe, expect, it } from 'vitest'
import { isDeletionPending, setPendingDeletions } from './pendingDeletion'

describe('pending deletions', () => {
  it('knows the entities set and not others, and replaces the set', () => {
    setPendingDeletions([1, 2])
    expect(isDeletionPending(1)).toBe(true)
    expect(isDeletionPending(2)).toBe(true)
    expect(isDeletionPending(3)).toBe(false)
    expect(isDeletionPending(undefined)).toBe(false)
    setPendingDeletions([3])
    expect(isDeletionPending(1)).toBe(false)
    expect(isDeletionPending(3)).toBe(true)
  })
})
