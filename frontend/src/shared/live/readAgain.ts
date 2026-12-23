// Reading a list again that the reader extended page by page (design D7 of us-167-live-views): the new list is as long as
// the shown one, so that the scroll position stays.
import type { Outcome } from '../api/client'

interface ListPage<T> {
  items: T[]
  nextCursor?: string | null
  page: { page: number; totalElements?: number }
}

export interface ReadAgain<T> {
  /** false if a page could not be read; the shown list then stays */
  ok: boolean
  items: T[]
  next?: string | null
  page: number
  /** the number of items over all pages, as the last page read tells it */
  total?: number
  requests: number
}

/** Reads from the first page until at least `shown` items are there or the list ends. */
export async function readAgain<T>(
  shown: number,
  read: (page: number, cursor?: string | null) => Promise<Outcome<ListPage<T>>>,
): Promise<ReadAgain<T>> {
  const result: ReadAgain<T> = { ok: false, items: [], page: 0, requests: 0 }
  for (;;) {
    let outcome: Outcome<ListPage<T>>
    result.requests += 1
    try {
      outcome = await read(result.requests - 1, result.next)
    } catch {
      return result
    }
    if (!outcome.ok) {
      return result
    }
    const { items, nextCursor, page } = outcome.value
    result.items = [...result.items, ...items]
    result.next = nextCursor
    result.page = page.page
    result.total = page.totalElements
    if (result.items.length >= shown || !nextCursor || items.length === 0) {
      return { ...result, ok: true }
    }
  }
}
