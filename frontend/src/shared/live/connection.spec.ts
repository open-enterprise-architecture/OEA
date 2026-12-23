import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { backoffMs, connect, SILENCE_TIMEOUT_MS, type ConnectionOptions } from './connection'
import type { LiveEvent } from './sse'

function stream(chunks: string[], keepOpen = false): Response {
  const encoder = new TextEncoder()
  return new Response(
    new ReadableStream({
      start(controller) {
        chunks.forEach((chunk) => controller.enqueue(encoder.encode(chunk)))
        if (!keepOpen) {
          controller.close()
        }
      },
    }),
    { status: 200, headers: { 'Content-Type': 'text/event-stream' } },
  )
}

function handlers() {
  const log: string[] = []
  const events: LiveEvent[] = []
  const options: Omit<ConnectionOptions, 'fetchFn'> = {
    onOpen: () => log.push('open'),
    onClose: () => log.push('close'),
    onEvent: (event) => events.push(event),
    onHeartbeat: () => log.push('beat'),
    onEnd: (reason) => log.push(`end:${reason}`),
    random: () => 0,
  }
  return { log, events, options }
}

beforeEach(() => vi.useFakeTimers())
afterEach(() => vi.useRealTimers())

describe('backoffMs', () => {
  it.each([
    [0, 1000],
    [1, 2000],
    [2, 4000],
    [3, 8000],
    [4, 16_000],
    [5, 30_000],
    [6, 30_000],
    [20, 30_000],
  ])('waits %i attempts: %i ms (never 32 s)', (attempt, wait) => {
    expect(backoffMs(attempt, 0)).toBe(wait)
  })

  it('is up to 20 % shorter with jitter', () => {
    expect(backoffMs(4, 1)).toBe(12_800)
  })
})

describe('connect', () => {
  it('sends the background header and reads events and heartbeats', async () => {
    const { log, events, options } = handlers()
    const fetchFn = vi.fn(async () =>
      stream([': hb\n\n', 'event: metamodel_updated\ndata: {"type":"metamodel_updated"}\n\n'], true),
    ) as unknown as typeof fetch
    const connection = connect({ ...options, fetchFn })
    await vi.advanceTimersByTimeAsync(0)
    const [url, init] = vi.mocked(fetchFn).mock.calls[0]!
    expect(url).toBe('/api/v1/events/stream')
    expect((init!.headers as Record<string, string>)['OEA-Background']).toBe('true')
    expect(log).toEqual(['open', 'beat'])
    expect(events).toEqual([{ type: 'metamodel_updated' }])
    connection.stop()
  })

  it('reconnects after 1, 2, 4, 8, 16 and then 30 s', async () => {
    const { log, options } = handlers()
    const fetchFn = vi.fn(async () => new Response(null, { status: 502 })) as unknown as typeof fetch
    const connection = connect({ ...options, fetchFn })
    await vi.advanceTimersByTimeAsync(0)
    let calls = 1
    for (const wait of [1000, 2000, 4000, 8000, 16_000, 30_000, 30_000]) {
      await vi.advanceTimersByTimeAsync(wait - 1)
      expect(fetchFn).toHaveBeenCalledTimes(calls)
      await vi.advanceTimersByTimeAsync(1)
      calls += 1
      expect(fetchFn).toHaveBeenCalledTimes(calls)
    }
    // every failed attempt counts as a lost stream, also before the first one opened
    expect(log).toEqual(Array(8).fill('close'))
    connection.stop()
  })

  it('reconnects after the stream ended and starts the wait again after an opened stream', async () => {
    const { log, options } = handlers()
    const fetchFn = vi.fn(async () => stream([': hb\n\n'])) as unknown as typeof fetch
    const connection = connect({ ...options, fetchFn })
    await vi.advanceTimersByTimeAsync(0)
    expect(log).toEqual(['open', 'beat', 'close'])
    await vi.advanceTimersByTimeAsync(999)
    expect(fetchFn).toHaveBeenCalledTimes(1)
    await vi.advanceTimersByTimeAsync(1)
    expect(fetchFn).toHaveBeenCalledTimes(2)
    connection.stop()
  })

  it.each([
    [401, 'end:unauthorized'],
    [403, 'end:unavailable'],
    [404, 'end:unavailable'],
  ])('stops for status %i', async (status, ended) => {
    const { log, options } = handlers()
    const fetchFn = vi.fn(async () => new Response(null, { status })) as unknown as typeof fetch
    connect({ ...options, fetchFn })
    await vi.advanceTimersByTimeAsync(60_000)
    expect(fetchFn).toHaveBeenCalledTimes(1)
    expect(log).toEqual([ended])
  })

  it.each([429, 503])('waits for Retry-After of %i', async (status) => {
    const { log, options } = handlers()
    const fetchFn = vi.fn(async () => new Response(null, { status, headers: { 'Retry-After': '30' } })) as unknown as typeof fetch
    const connection = connect({ ...options, fetchFn })
    await vi.advanceTimersByTimeAsync(29_999)
    expect(fetchFn).toHaveBeenCalledTimes(1)
    expect(log).toEqual(['close'])
    await vi.advanceTimersByTimeAsync(1)
    expect(fetchFn).toHaveBeenCalledTimes(2)
    connection.stop()
  })

  it('ends for good with session_ended and does not reconnect', async () => {
    const { log, events, options } = handlers()
    const fetchFn = vi.fn(async () =>
      stream(['data: {"type":"session_ended","reason":"revoked","purgeLocalData":true}\n\n']),
    ) as unknown as typeof fetch
    connect({ ...options, fetchFn })
    await vi.advanceTimersByTimeAsync(120_000)
    expect(fetchFn).toHaveBeenCalledTimes(1)
    expect(events[0]!.type).toBe('session_ended')
    expect(log).toContain('end:session-ended')
  })

  it('does not reconnect after stop', async () => {
    const { options } = handlers()
    const fetchFn = vi.fn(async () => new Response(null, { status: 502 })) as unknown as typeof fetch
    const connection = connect({ ...options, fetchFn })
    await vi.advanceTimersByTimeAsync(0)
    connection.stop()
    await vi.advanceTimersByTimeAsync(60_000)
    expect(fetchFn).toHaveBeenCalledTimes(1)
  })

  it('keeps a stream that is silent for 34,999 ms and gives it up at 35,000 ms', async () => {
    const { log, options } = handlers()
    const fetchFn = vi.fn(async () => stream([': hb\n\n'], true)) as unknown as typeof fetch
    const connection = connect({ ...options, fetchFn })
    await vi.advanceTimersByTimeAsync(SILENCE_TIMEOUT_MS - 1)
    expect(log).toEqual(['open', 'beat'])
    await vi.advanceTimersByTimeAsync(1)
    expect(log).toEqual(['open', 'beat', 'close'])
    await vi.advanceTimersByTimeAsync(1000)
    expect(fetchFn).toHaveBeenCalledTimes(2)
    connection.stop()
  })
})
