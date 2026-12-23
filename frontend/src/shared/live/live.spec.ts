import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { FakeChannels, FakeLocks } from './fakes'
import { HEARTBEAT_TIMEOUT_MS, INTERRUPTED_AFTER_MS, live, onLive, startLive, stopLive } from './live'
import type { LiveEvent } from './sse'

function stream(chunks: string[]): Response {
  const encoder = new TextEncoder()
  return new Response(
    new ReadableStream({
      start(controller) {
        chunks.forEach((chunk) => controller.enqueue(encoder.encode(chunk)))
      },
    }),
    { status: 200 },
  )
}

const hint = 'data: {"type":"metamodel_updated"}\n\n'

/** A tab is a module state in the app; the spec runs the tabs one after the other by switching the active one. */
beforeEach(() => vi.useFakeTimers())
afterEach(() => {
  stopLive()
  vi.useRealTimers()
})

async function tick(ms = 0) {
  await vi.advanceTimersByTimeAsync(ms)
}

describe('live', () => {
  it('opens one stream for the first tab and dispatches its events', async () => {
    const locks = new FakeLocks()
    const channels = new FakeChannels()
    const fetchFn = vi.fn(async () => stream([hint])) as unknown as typeof fetch
    const seen: LiveEvent[] = []
    onLive((event) => seen.push(event))
    startLive({ principalKey: 'p1', fetchFn, locks: locks.manager, channelFactory: channels.factory })
    await tick()
    expect(fetchFn).toHaveBeenCalledTimes(1)
    expect(seen).toEqual([{ type: 'metamodel_updated' }])
  })

  it('shows the interruption after 10 s without a stream, not before', async () => {
    const locks = new FakeLocks()
    const channels = new FakeChannels()
    const failing = vi.fn(async () => {
      throw new Error('offline')
    }) as unknown as typeof fetch
    startLive({ principalKey: 'p2', fetchFn: failing, locks: locks.manager, channelFactory: channels.factory })
    await tick(INTERRUPTED_AFTER_MS - 1)
    expect(live.interrupted).toBe(false)
    await tick(1)
    expect(live.interrupted).toBe(true)
  })

  it('clears the interruption and tells the views to read again when the stream returns', async () => {
    const locks = new FakeLocks()
    const channels = new FakeChannels()
    let online = false
    const fetchFn = vi.fn(async () => {
      if (!online) {
        throw new Error('offline')
      }
      return stream([': hb\n\n'])
    }) as unknown as typeof fetch
    const seen: LiveEvent[] = []
    onLive((event) => seen.push(event))
    // the first open is the first one: no resync is sent for it, the views load on their own
    startLive({ principalKey: 'p3', fetchFn, locks: locks.manager, channelFactory: channels.factory })
    await tick(INTERRUPTED_AFTER_MS)
    expect(live.interrupted).toBe(true)
    online = true
    await tick(30_000)
    expect(live.interrupted).toBe(false)
    expect(seen).toContainEqual({ type: 'resync' })
  })

  it('ends the stream and calls onEnd for session_ended', async () => {
    const locks = new FakeLocks()
    const channels = new FakeChannels()
    const fetchFn = vi.fn(async () =>
      stream(['data: {"type":"session_ended","reason":"revoked","purgeLocalData":true}\n\n']),
    ) as unknown as typeof fetch
    const onEnd = vi.fn()
    startLive({ principalKey: 'p4', fetchFn, locks: locks.manager, channelFactory: channels.factory, onEnd })
    await tick(60_000)
    expect(fetchFn).toHaveBeenCalledTimes(1)
    expect(onEnd).toHaveBeenCalledWith('session-ended')
  })

  it('a start for the same principal changes nothing, another principal opens a new stream', async () => {
    const locks = new FakeLocks()
    const channels = new FakeChannels()
    const fetchFn = vi.fn(async () => stream([': hb\n\n'])) as unknown as typeof fetch
    const options = { fetchFn, locks: locks.manager, channelFactory: channels.factory }
    startLive({ principalKey: 'a', ...options })
    await tick()
    startLive({ principalKey: 'a', ...options })
    await tick()
    expect(fetchFn).toHaveBeenCalledTimes(1)
    startLive({ principalKey: 'b', ...options })
    await tick()
    expect(fetchFn).toHaveBeenCalledTimes(2)
    expect(locks.holder('oea-live-a')).toBe(false)
  })

  it('stopLive releases the lock', async () => {
    const locks = new FakeLocks()
    const channels = new FakeChannels()
    const fetchFn = vi.fn(async () => stream([': hb\n\n'])) as unknown as typeof fetch
    startLive({ principalKey: 'p5', fetchFn, locks: locks.manager, channelFactory: channels.factory })
    await tick()
    stopLive()
    await tick()
    expect(locks.holder('oea-live-p5')).toBe(false)
  })
})

describe('leader election of several tabs', () => {
  /** Runs `startLive` as if in tab `n`: module state is shared, so a tab is simulated by calling the internals of a fresh module. */
  async function tab(locks: FakeLocks, channels: FakeChannels, fetchFn: typeof fetch, key = 'shared') {
    vi.resetModules()
    const module = await import('./live')
    module.startLive({ principalKey: key, fetchFn, locks: locks.manager, channelFactory: channels.factory })
    return module
  }

  it('three tabs open one stream; the others receive its events', async () => {
    const locks = new FakeLocks()
    const channels = new FakeChannels()
    let push: (text: string) => void = () => undefined
    const fetchFn = vi.fn(
      async () =>
        new Response(
          new ReadableStream({
            start(controller) {
              push = (text) => controller.enqueue(new TextEncoder().encode(text))
            },
          }),
          { status: 200 },
        ),
    ) as unknown as typeof fetch
    const modules = []
    const seen: string[] = []
    for (let i = 0; i < 3; i++) {
      const module = await tab(locks, channels, fetchFn)
      module.onLive((event) => seen.push(`${i}:${event.type}`))
      modules.push(module)
      await tick()
    }
    expect(fetchFn).toHaveBeenCalledTimes(1)
    push(hint)
    await tick()
    expect(seen.sort()).toEqual(['0:metamodel_updated', '1:metamodel_updated', '2:metamodel_updated'].sort())
    modules.forEach((module) => module.stopLive())
  })

  it('tabs of another principal key do not receive the events', async () => {
    const locks = new FakeLocks()
    const channels = new FakeChannels()
    const fetchFn = vi.fn(async () => stream([': hb\n\n'])) as unknown as typeof fetch
    const one = await tab(locks, channels, fetchFn, 'person-1')
    const other = await tab(locks, channels, fetchFn, 'person-2')
    const seen: string[] = []
    other.onLive((event) => seen.push(event.type))
    await tick()
    expect(fetchFn).toHaveBeenCalledTimes(2)
    expect(seen).toEqual([])
    one.stopLive()
    other.stopLive()
  })

  it('another tab leads after the leader closed', async () => {
    const locks = new FakeLocks()
    const channels = new FakeChannels()
    const fetchFn = vi.fn(async () => stream([': hb\n\n'])) as unknown as typeof fetch
    const first = await tab(locks, channels, fetchFn)
    await tick()
    const second = await tab(locks, channels, fetchFn)
    await tick()
    expect(fetchFn).toHaveBeenCalledTimes(1)
    first.stopLive()
    await tick()
    expect(fetchFn).toHaveBeenCalledTimes(2)
    second.stopLive()
  })

  it('a tab without a heartbeat for 39,999 ms waits, for 40,000 ms it takes the lock', async () => {
    const locks = new FakeLocks()
    const channels = new FakeChannels()
    // the leader hangs: its request gets no answer, so no message reaches the other tab
    const silent = vi.fn(() => new Promise<Response>(() => undefined)) as unknown as typeof fetch
    const fetchSecond = vi.fn(
      async () => new Response(new ReadableStream({ start() {} }), { status: 200 }),
    ) as unknown as typeof fetch
    const first = await tab(locks, channels, silent)
    await tick()
    const second = await tab(locks, channels, fetchSecond)
    await tick(HEARTBEAT_TIMEOUT_MS - 1)
    expect(fetchSecond).not.toHaveBeenCalled()
    await tick(1)
    expect(fetchSecond).toHaveBeenCalledTimes(1)
    first.stopLive()
    second.stopLive()
  })

  it('a waiting tab that was stopped does not open a stream when the lock becomes free', async () => {
    const locks = new FakeLocks()
    const channels = new FakeChannels()
    const fetchFn = vi.fn(async () => stream([': hb\n\n'])) as unknown as typeof fetch
    const fetchSecond = vi.fn(async () => stream([': hb\n\n'])) as unknown as typeof fetch
    const first = await tab(locks, channels, fetchFn)
    await tick()
    const second = await tab(locks, channels, fetchSecond)
    await tick()
    expect(locks.waiting('oea-live-shared')).toBe(1)
    second.stopLive()
    first.stopLive()
    await tick()
    expect(fetchSecond).not.toHaveBeenCalled()
    expect(locks.holder('oea-live-shared')).toBe(false)
  })

  it('a page that leaves closes its stream and frees the lock; it reads and queues up again when it returns', async () => {
    const locks = new FakeLocks()
    const channels = new FakeChannels()
    let closed = 0
    const fetchFn = vi.fn(async (_: unknown, init?: RequestInit) => {
      init?.signal?.addEventListener('abort', () => (closed += 1))
      return stream([': hb\n\n'])
    }) as unknown as typeof fetch
    const module = await tab(locks, channels, fetchFn)
    const seen: string[] = []
    module.onLive((event) => seen.push(event.type))
    await tick()
    window.dispatchEvent(new Event('pagehide'))
    await tick()
    expect(closed).toBe(1)
    expect(locks.holder('oea-live-shared')).toBe(false)
    await tick(HEARTBEAT_TIMEOUT_MS)
    expect(fetchFn).toHaveBeenCalledTimes(1)
    window.dispatchEvent(new Event('pageshow'))
    await tick()
    expect(fetchFn).toHaveBeenCalledTimes(2)
    expect(seen).toContain('resync')
    module.stopLive()
  })

  it('reads again after the first attempts were refused, and says so after 10 s', async () => {
    const locks = new FakeLocks()
    const channels = new FakeChannels()
    let full = true
    const fetchFn = vi.fn(async () =>
      full ? new Response(null, { status: 503, headers: { 'Retry-After': '30' } }) : stream([': hb\n\n']),
    ) as unknown as typeof fetch
    const module = await tab(locks, channels, fetchFn)
    const seen: string[] = []
    module.onLive((event) => seen.push(event.type))
    await tick(INTERRUPTED_AFTER_MS)
    expect(module.live.interrupted).toBe(true)
    full = false
    await tick(20_000)
    expect(module.live.interrupted).toBe(false)
    expect(seen).toEqual(['resync'])
    module.stopLive()
  })
})
