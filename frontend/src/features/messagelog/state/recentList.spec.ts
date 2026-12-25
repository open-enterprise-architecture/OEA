import { describe, expect, it, vi } from 'vitest'
import { RetryLater } from '../../../shared/live/useLiveView'
import { change, messageLogApi } from '../../../test/messageLog'
import { changeKey, useRecentList } from './recentList'

// The list "Recent changes" (US-172, design D4 of us-172-message-log)
const many = (count: number) => Array.from({ length: count }, (_, index) => change(index))

function listOf(count: number) {
  const backend = messageLogApi({ changes: many(count) })
  return { backend, list: useRecentList(() => backend.fetchFn) }
}

describe('recent changes', () => {
  it('reads the first 100, and "Load more" follows the cursor to the end', async () => {
    const { backend, list } = listOf(250)
    await list.load()
    expect(list.rows.value).toHaveLength(100)
    expect(list.next.value).not.toBeNull()
    expect(backend.recorded[0]!.path).toBe('/api/v1/recent-changes?pageSize=100')
    await list.more()
    await list.more()
    expect(list.rows.value).toHaveLength(250)
    expect(list.next.value).toBeNull()
    expect(new Set(list.rows.value.map(changeKey)).size).toBe(250)
  })

  it.each([
    [100, false],
    [101, true],
  ])('with %i changes there is a next page: %s', async (count, next) => {
    const { list } = listOf(count)
    await list.load()
    expect(list.next.value !== null).toBe(next)
  })

  it('has no rows and no cursor without changes', async () => {
    const { list } = listOf(0)
    await list.load()
    expect(list.state.value).toBe('ready')
    expect(list.rows.value).toEqual([])
  })

  it('reads the rows shown again from the start, with the page size of the cursor', async () => {
    const { backend, list } = listOf(450)
    await list.load()
    backend.recorded.length = 0
    expect(await list.refresh()).toBe(1)
    expect(backend.recorded.map((entry) => entry.path)).toEqual(['/api/v1/recent-changes?pageSize=100'])
    await list.more()
    await list.more()
    expect(list.rows.value).toHaveLength(300)
    backend.recorded.length = 0
    expect(await list.refresh()).toBe(3)
    expect(list.rows.value).toHaveLength(300)
    await list.more()
    expect(list.rows.value).toHaveLength(400)
  })

  it('shows a new change at the top after a live read', async () => {
    const { backend, list } = listOf(5)
    await list.load()
    backend.setChanges([change(77), ...many(5)])
    await list.refresh()
    expect(list.rows.value[0]!.entityName).toBe('Changed 77')
    expect(list.rows.value).toHaveLength(6)
  })

  it('says that the read failed, and keeps the rows when a live read fails or asks to wait', async () => {
    const failing: typeof fetch = async () => new Response(JSON.stringify({ type: 'urn:oea:problem:x', title: 'x', status: 500 }), { status: 500, headers: { 'Content-Type': 'application/problem+json' } })
    const broken = useRecentList(() => failing)
    await broken.load()
    expect(broken.state.value).toBe('failed')
    expect(broken.failure.value).toBe('The recent changes could not be read.')

    const { list } = listOf(5)
    await list.load()
    const limited: typeof fetch = async () => new Response(JSON.stringify({ type: 'urn:oea:problem:x', title: 'x', status: 429 }), { status: 429, headers: { 'Content-Type': 'application/problem+json', 'Retry-After': '3' } })
    const again = useRecentList(() => limited)
    await expect(again.refresh()).rejects.toBeInstanceOf(RetryLater)
    expect(list.rows.value).toHaveLength(5)
  })

  it('shows a request without an answer as a failure', async () => {
    const list = useRecentList(() => async () => {
      throw new TypeError('Failed to fetch')
    })
    await list.load()
    expect(list.state.value).toBe('failed')
    expect(list.failure.value).toBe('The recent changes could not be read.')
  })

  it('leaves no gap when a live read takes other rows while "Load more" is on its way', async () => {
    const backend = messageLogApi({ changes: many(250) })
    let release: (() => void) | undefined
    const list = useRecentList(() => (async (...args: Parameters<typeof fetch>) => {
      const answer = await backend.fetchFn(...args)
      if (String(args[0]).includes('cursor=100') && !release) await new Promise<void>((resolve) => (release = resolve))
      return answer
    }) as typeof fetch)
    await list.load()
    const slow = list.more()
    await vi.waitFor(() => expect(release).toBeDefined())
    list.next.value = 'other'
    release!()
    await slow
    expect(list.rows.value).toHaveLength(100)
    expect(list.next.value).toBe('other')
    expect(list.loadingMore.value).toBe(false)
  })
})
