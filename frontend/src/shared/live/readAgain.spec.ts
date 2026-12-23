import { describe, expect, it, vi } from 'vitest'
import type { Outcome } from '../api/client'
import { readAgain } from './readAgain'

type Page = { items: number[]; nextCursor: string | null; page: { page: number } }

/** A list of `total` numbers in pages of two. */
function list(total: number) {
  return vi.fn(async (page: number): Promise<Outcome<Page>> => {
    const all = Array.from({ length: total }, (_, index) => index)
    const more = (page + 1) * 2 < total
    return { ok: true, value: { items: all.slice(page * 2, page * 2 + 2), nextCursor: more ? `c${page + 1}` : null, page: { page } } }
  })
}

describe('readAgain', () => {
  it.each([
    [0, 1, 2],
    [2, 1, 2],
    [3, 2, 4],
    [4, 2, 4],
    [5, 3, 6],
  ])('for %i shown items it reads %i pages and returns %i items', async (shown, requests, items) => {
    const read = list(9)
    const result = await readAgain(shown, read)
    expect(result).toMatchObject({ ok: true, requests, page: requests - 1, next: `c${requests}` })
    expect(result.items).toHaveLength(items)
  })

  it('stops at the end of a list that became shorter', async () => {
    const result = await readAgain(6, list(3))
    expect(result).toMatchObject({ ok: true, items: [0, 1, 2], requests: 2, next: null })
  })

  it('passes the cursor of the page before', async () => {
    const read = list(9)
    await readAgain(4, read)
    expect(read.mock.calls).toEqual([[0, undefined], [1, 'c1']])
  })

  it('reports a refused and a failed page', async () => {
    const refused = async (): Promise<Outcome<Page>> => ({ ok: false, rejection: { status: 500 } as never })
    const failed = async (): Promise<Outcome<Page>> => Promise.reject(new Error('offline'))
    expect((await readAgain(1, refused)).ok).toBe(false)
    expect((await readAgain(1, failed)).ok).toBe(false)
  })
})
