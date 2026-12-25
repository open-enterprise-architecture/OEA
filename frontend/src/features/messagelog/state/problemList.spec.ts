import { describe, expect, it } from 'vitest'
import { RetryLater } from '../../../shared/live/useLiveView'
import { messageLogApi, problem, problems } from '../../../test/messageLog'
import { useProblemList, problemKey } from './problemList'

// The list "Validation" (US-172, design D6 and D7 of us-172-message-log): paging by 50, at most 1,000 rows, the live read in pages of 200.
function listOf(count: number, filter: { severity?: 'error' | 'warning'; metatypeId?: string } = {}) {
  const backend = messageLogApi({ problems: problems(count) })
  const list = useProblemList(() => ({ ...filter, scope: {} }), () => backend.fetchFn)
  return { backend, list }
}

const requests = (backend: ReturnType<typeof messageLogApi>) => backend.recorded.map((entry) => entry.path)

describe('reading and paging', () => {
  it('reads the first 50 rows with the number of all', async () => {
    const { backend, list } = listOf(120)
    await list.load()
    expect(list.rows.value).toHaveLength(50)
    expect(list.total.value).toBe(120)
    expect(list.state.value).toBe('ready')
    expect(list.hasMore.value).toBe(true)
    expect(requests(backend)).toEqual(['/api/v1/data-problems?page=0&pageSize=50'])
  })

  it.each([
    [49, 49, false],
    [50, 50, false],
    [51, 50, true],
  ])('with %i problems the first page holds %i and "Load more" is %s', async (count, rows, more) => {
    const { list } = listOf(count)
    await list.load()
    expect(list.rows.value).toHaveLength(rows)
    expect(list.hasMore.value).toBe(more)
  })

  it('adds the next 50 rows with "Load more" until all are shown', async () => {
    const { list } = listOf(120)
    await list.load()
    await list.more()
    expect(list.rows.value).toHaveLength(100)
    await list.more()
    expect(list.rows.value).toHaveLength(120)
    expect(list.hasMore.value).toBe(false)
    await list.more()
    expect(list.rows.value).toHaveLength(120)
    expect(new Set(list.rows.value.map(problemKey)).size).toBe(120)
  })

  it.each([
    [1000, 1000, false],
    [1001, 1000, true],
  ])('with %i problems the log shows %i rows and asks to filter: %s', async (count, shown, ask) => {
    const { list } = listOf(count)
    await list.load()
    for (let i = 0; i < 25; i += 1) await list.more()
    expect(list.rows.value).toHaveLength(shown)
    expect(list.total.value).toBe(count)
    expect(list.hasMore.value).toBe(false)
    expect(list.askToFilter.value).toBe(ask)
  })

  it('sends the filters, and a new filter reads from the first page', async () => {
    const { backend, list } = listOf(100, { severity: 'error' })
    await list.load()
    expect(list.total.value).toBe(50)
    expect(list.rows.value.every((row) => row.severity === 'error')).toBe(true)
    expect(requests(backend)[0]).toContain('severity=error')
  })

  it('says that the read failed and offers to try again', async () => {
    const { backend, list } = listOf(10)
    backend.failWith(500)
    await list.load()
    expect(list.state.value).toBe('failed')
    expect(list.failure.value).toBe('The data problems could not be read.')
    backend.failWith(undefined)
    await list.load()
    expect(list.state.value).toBe('ready')
    expect(list.rows.value).toHaveLength(10)
  })

  it('names the wait of a 429', async () => {
    const { backend, list } = listOf(10)
    backend.failWith(429)
    await list.load()
    expect(list.failure.value).toBe('Too many requests. Try again in 7 seconds.')
  })
})

describe('the live read', () => {
  it('reads the 50 rows shown again as one request of 200 and keeps the count', async () => {
    const { backend, list } = listOf(120)
    await list.load()
    backend.recorded.length = 0
    expect(await list.refresh()).toBe(1)
    expect(requests(backend)).toEqual(['/api/v1/data-problems?page=0&pageSize=200'])
    expect(list.rows.value).toHaveLength(50)
    expect(list.total.value).toBe(120)
  })

  it.each([
    // rows shown, requests of 200
    [200, 1],
    [250, 2],
    [400, 2],
    [450, 3],
  ])('reads %i shown rows in %i request(s) of 200', async (shown, expected) => {
    const { list } = listOf(600)
    await list.load()
    while (list.rows.value.length < shown) await list.more()
    expect(list.rows.value).toHaveLength(shown)
    expect(await list.refresh()).toBe(expected)
    expect(list.rows.value).toHaveLength(shown)
  })

  it('shows a solved problem as gone, a new one in its place, and the new number', async () => {
    const { backend, list } = listOf(10)
    await list.load()
    const first = problemKey(list.rows.value[0]!)
    backend.set(problems(10).slice(1))
    await list.refresh()
    expect(list.total.value).toBe(9)
    expect(list.rows.value.map(problemKey)).not.toContain(first)
    backend.set([problem(99), ...problems(10).slice(1)])
    await list.refresh()
    expect(list.total.value).toBe(10)
    expect(list.rows.value[0]!.entityName).toBe('Entity 0099')
  })

  it('keeps the rows shown when the read fails, and asks the cycle to wait after a 429', async () => {
    const { backend, list } = listOf(10)
    await list.load()
    backend.failWith(500)
    await expect(list.refresh()).rejects.toThrow('data problems not read')
    expect(list.rows.value).toHaveLength(10)
    backend.failWith(429)
    await expect(list.refresh()).rejects.toBeInstanceOf(RetryLater)
    expect(list.rows.value).toHaveLength(10)
    expect(list.state.value).toBe('ready')
  })

  it('shows a request without an answer as a failure, and can read again', async () => {
    const backend = messageLogApi({ problems: problems(60) })
    let offline = true
    const list = useProblemList(() => ({ scope: {} }), () => (async (...args: Parameters<typeof fetch>) => {
      if (offline) throw new TypeError('Failed to fetch')
      return backend.fetchFn(...args)
    }) as typeof fetch)
    await list.load()
    expect(list.state.value).toBe('failed')
    expect(list.failure.value).toBe('The data problems could not be read.')
    offline = false
    await list.load()
    expect(list.failure.value).toBeUndefined()
    offline = true
    await list.more()
    // the rows stay, the failure is told and "Load more" works again
    expect(list.state.value).toBe('ready')
    expect(list.rows.value).toHaveLength(50)
    expect(list.failure.value).toBe('The data problems could not be read.')
    offline = false
    await list.more()
    expect(list.rows.value).toHaveLength(60)
    expect(list.failure.value).toBeUndefined()
  })
})
