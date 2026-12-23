import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { effectScope } from 'vue'
import { changedKeys, useLiveHighlight } from './highlight'

beforeEach(() => vi.useFakeTimers())
afterEach(() => vi.useRealTimers())

describe('changedKeys', () => {
  it('names new and changed keys, not unchanged or removed ones', () => {
    const before = new Map([
      ['a', '1'],
      ['b', '1'],
      ['c', '1'],
    ])
    const after = new Map([
      ['a', '1'],
      ['b', '2'],
      ['d', '1'],
    ])
    expect(changedKeys(before, after)).toEqual(['b', 'd'])
  })

  it('names nothing when nothing changed', () => {
    const same = new Map([['a', '1']])
    expect(changedKeys(same, new Map(same))).toEqual([])
  })
})

describe('useLiveHighlight', () => {
  function make(now = () => Date.now()) {
    return effectScope().run(() => useLiveHighlight(now))!
  }

  it('tints for 3 s: shown at 2,999 ms, gone at 3,000 ms', () => {
    const highlight = make()
    highlight.mark(['1'])
    vi.advanceTimersByTime(2999)
    expect(highlight.isMarked('1')).toBe(true)
    vi.advanceTimersByTime(1)
    expect(highlight.isMarked('1')).toBe(false)
  })

  it('marks nothing for no keys', () => {
    const highlight = make()
    highlight.mark([])
    expect(highlight.marked.size).toBe(0)
  })

  it('announces at most every 10 s: suppressed at 9,999 ms, made at 10,000 ms', () => {
    vi.setSystemTime(0)
    const highlight = make()
    expect(highlight.announce('first')).toBe(true)
    vi.setSystemTime(9999)
    expect(highlight.announce('second')).toBe(false)
    expect(highlight.announcement.value).toBe('first')
    vi.setSystemTime(10_000)
    expect(highlight.announce('third')).toBe(true)
    expect(highlight.announcement.value).toBe('third')
  })
})
