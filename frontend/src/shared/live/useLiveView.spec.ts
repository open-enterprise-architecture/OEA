import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { effectScope, ref } from 'vue'
import { emitLive, onLive, startLive, stopLive } from './live'
import { cycleMs, RetryLater, useLiveView, type LiveViewOptions } from './useLiveView'
import { FakeChannels, FakeLocks } from './fakes'
import type { LiveEvent } from './sse'

let push: (event: LiveEvent) => void = () => undefined

beforeEach(() => {
  vi.useFakeTimers()
  vi.setSystemTime(0)
  // events are fed through the real hub: a stream that is written by the test
  const fetchFn = vi.fn(
    async () =>
      new Response(
        new ReadableStream({
          start(controller) {
            push = (event) => controller.enqueue(new TextEncoder().encode(`data: ${JSON.stringify(event)}\n\n`))
          },
        }),
        { status: 200 },
      ),
  ) as unknown as typeof fetch
  startLive({ principalKey: 'view', fetchFn, locks: new FakeLocks().manager, channelFactory: new FakeChannels().factory })
})

afterEach(() => {
  stopLive()
  vi.useRealTimers()
})

const hint = (id: number): LiveEvent => ({ type: 'changes', entities: [{ id, metatypeId: 'm' }], catalogs: [], dashboards: [], solutions: [], all: false })

function view(overrides: Partial<LiveViewOptions> = {}) {
  const reload = vi.fn(async () => 1 as number | void)
  const scope = effectScope()
  const api = scope.run(() =>
    useLiveView({ concerns: (event) => event.type === 'changes' && event.entities.some((e) => e.id === 1), reload, random: () => 0, ...overrides }),
  )!
  return { reload, api, scope }
}

async function send(event: LiveEvent, ms = 0) {
  await vi.advanceTimersByTimeAsync(0)
  push(event)
  await vi.advanceTimersByTimeAsync(ms)
}

describe('cycleMs', () => {
  it.each([
    [1, 2000],
    [5, 2000],
    [6, 4000],
    [10, 4000],
    [11, 6000],
  ])('%i requests wait %i ms', (requests, wait) => {
    expect(cycleMs(requests)).toBe(wait)
  })
})

describe('useLiveView', () => {
  it('reads once for a hint that concerns the view, none for another', async () => {
    const { reload, scope } = view()
    await send(hint(2), 5000)
    expect(reload).not.toHaveBeenCalled()
    await send(hint(1), 0)
    expect(reload).toHaveBeenCalledTimes(1)
    scope.stop()
  })

  it('waits a random 0 to 300 ms before the first read (299 not yet, 300 read)', async () => {
    const { reload, scope } = view({ random: () => 0.9999 })
    await send(hint(1), 298)
    expect(reload).not.toHaveBeenCalled()
    await vi.advanceTimersByTimeAsync(1)
    expect(reload).toHaveBeenCalledTimes(1)
    scope.stop()
  })

  it('a hint at 1,999 ms after a read waits for 2,000 ms', async () => {
    const { reload, scope } = view()
    await send(hint(1), 0)
    expect(reload).toHaveBeenCalledTimes(1)
    await vi.advanceTimersByTimeAsync(1999)
    await send(hint(1), 0)
    expect(reload).toHaveBeenCalledTimes(1)
    await vi.advanceTimersByTimeAsync(1)
    expect(reload).toHaveBeenCalledTimes(2)
    scope.stop()
  })

  it('many hints in the window lead to one further read', async () => {
    const { reload, scope } = view()
    await send(hint(1), 0)
    for (let i = 0; i < 20; i++) {
      await send(hint(1), 50)
    }
    await vi.advanceTimersByTimeAsync(1000)
    expect(reload).toHaveBeenCalledTimes(2)
    scope.stop()
  })

  it('a hint at 2,000 ms starts a new cycle and reads at once', async () => {
    const { reload, scope } = view()
    await send(hint(1), 0)
    await vi.advanceTimersByTimeAsync(2000)
    await send(hint(1), 0)
    expect(reload).toHaveBeenCalledTimes(2)
    scope.stop()
  })

  it('a read of 6 requests waits 4 s, one of 5 requests 2 s', async () => {
    let requests = 6
    const read = vi.fn(async () => requests)
    const scope = effectScope()
    scope.run(() => useLiveView({ concerns: () => true, reload: read, random: () => 0 }))
    await send(hint(1), 0)
    expect(read).toHaveBeenCalledTimes(1)
    await vi.advanceTimersByTimeAsync(3999)
    await send(hint(1), 0)
    expect(read).toHaveBeenCalledTimes(1)
    requests = 5
    await vi.advanceTimersByTimeAsync(1)
    expect(read).toHaveBeenCalledTimes(2)
    await vi.advanceTimersByTimeAsync(1999)
    await send(hint(1), 0)
    expect(read).toHaveBeenCalledTimes(2)
    await vi.advanceTimersByTimeAsync(1)
    expect(read).toHaveBeenCalledTimes(3)
    scope.stop()
  })

  it('does not read while busy and reads once when it ends', async () => {
    const busy = ref(true)
    const { reload, scope } = view({ busy: () => busy.value })
    await send(hint(1), 10_000)
    expect(reload).not.toHaveBeenCalled()
    busy.value = false
    await vi.advanceTimersByTimeAsync(300)
    expect(reload).toHaveBeenCalledTimes(1)
    scope.stop()
  })

  it('does not read while hidden and reads once when visible again', async () => {
    const visibility = vi.spyOn(document, 'visibilityState', 'get').mockReturnValue('hidden')
    const { reload, scope } = view()
    await send(hint(1), 10_000)
    expect(reload).not.toHaveBeenCalled()
    visibility.mockReturnValue('visible')
    document.dispatchEvent(new Event('visibilitychange'))
    await vi.advanceTimersByTimeAsync(300)
    expect(reload).toHaveBeenCalledTimes(1)
    visibility.mockRestore()
    scope.stop()
  })

  it('keeps going after a failure and tries again after 30 s (29,999 ms not yet)', async () => {
    const { reload, scope } = view()
    reload.mockRejectedValueOnce(new Error('offline'))
    await send(hint(1), 0)
    expect(reload).toHaveBeenCalledTimes(1)
    await vi.advanceTimersByTimeAsync(29_999)
    expect(reload).toHaveBeenCalledTimes(1)
    await vi.advanceTimersByTimeAsync(1)
    expect(reload).toHaveBeenCalledTimes(2)
    scope.stop()
  })

  it('waits as long as a 429 asks', async () => {
    const { reload, scope } = view()
    reload.mockRejectedValueOnce(new RetryLater(45_000))
    await send(hint(1), 0)
    await vi.advanceTimersByTimeAsync(44_999)
    expect(reload).toHaveBeenCalledTimes(1)
    await vi.advanceTimersByTimeAsync(1)
    expect(reload).toHaveBeenCalledTimes(2)
    scope.stop()
  })

  it('reads for a resync whatever the view shows, and not after it was stopped', async () => {
    const { reload, api, scope } = view()
    emitLive({ type: 'resync' })
    await vi.advanceTimersByTimeAsync(0)
    expect(reload).toHaveBeenCalledTimes(1)
    api.stop()
    emitLive({ type: 'resync' })
    await vi.advanceTimersByTimeAsync(10_000)
    expect(reload).toHaveBeenCalledTimes(1)
    scope.stop()
  })

  it('listeners are removed when the scope ends', async () => {
    const seen = vi.fn()
    const off = onLive(seen)
    off()
    await send(hint(1), 0)
    expect(seen).not.toHaveBeenCalled()
  })
})
