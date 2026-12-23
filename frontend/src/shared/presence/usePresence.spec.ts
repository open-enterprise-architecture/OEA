import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, defineComponent, h, nextTick, ref } from 'vue'
import { usePresence } from './usePresence'
import type { SocketLike } from './presenceClient'

class FakeSocket implements SocketLike {
  readyState = 1
  closed?: number
  onopen = null
  onmessage: SocketLike['onmessage'] = null
  onclose: SocketLike['onclose'] = null
  onerror = null
  readonly url: string
  constructor(url: string) {
    this.url = url
  }
  send() {}
  close(code?: number) {
    this.closed = code
  }
}

function visibility(state: 'visible' | 'hidden') {
  Object.defineProperty(document, 'visibilityState', { configurable: true, get: () => state })
  document.dispatchEvent(new Event('visibilitychange'))
}

describe('usePresence', () => {
  let sockets: FakeSocket[]
  let path: ReturnType<typeof ref<string | undefined>>
  let api: ReturnType<typeof usePresence>
  let unmount: () => void

  beforeEach(() => {
    vi.useFakeTimers()
    sockets = []
    path = ref<string | undefined>('/entities/1/presence')
    const app = createApp(
      defineComponent({
        setup() {
          api = usePresence({
            path: () => path.value,
            hiddenMs: 60_000,
            location: { protocol: 'http:', host: 'h' },
            createSocket: (url) => {
              const socket = new FakeSocket(url)
              sockets.push(socket)
              return socket
            },
          })
          return () => h('div')
        },
      }),
    )
    const root = document.createElement('div')
    app.mount(root)
    unmount = () => app.unmount()
  })
  afterEach(() => {
    unmount?.()
    visibility('visible')
    vi.useRealTimers()
  })

  it('joins the object of the view', () => {
    expect(sockets.map((s) => s.url)).toEqual(['ws://h/api/v1/entities/1/presence'])
  })

  it('leaves the old object and joins the new one when the object changes in the same component', async () => {
    path.value = '/entities/2/presence'
    await nextTick()
    expect(sockets[0].closed).toBe(1000)
    expect(sockets[1].url).toContain('/entities/2/')
  })

  it('does not join without an object', async () => {
    path.value = undefined
    await nextTick()
    expect(sockets[0].closed).toBe(1000)
    expect(sockets).toHaveLength(1)
  })

  it('stays in a tab hidden for 59,999 ms and leaves at 60,000 ms, and joins again when visible', () => {
    visibility('hidden')
    vi.advanceTimersByTime(59_999)
    expect(sockets[0].closed).toBeUndefined()
    vi.advanceTimersByTime(1)
    expect(sockets[0].closed).toBe(1000)
    visibility('visible')
    expect(sockets).toHaveLength(2)
  })

  it('leaves an object that changed after the tab had left, after the same time', async () => {
    visibility('hidden')
    vi.advanceTimersByTime(60_000)
    expect(sockets[0].closed).toBe(1000)
    path.value = '/entities/2/presence'
    await nextTick()
    expect(sockets).toHaveLength(2)
    vi.advanceTimersByTime(59_999)
    expect(sockets[1].closed).toBeUndefined()
    vi.advanceTimersByTime(1)
    expect(sockets[1].closed).toBe(1000)
    visibility('visible')
    expect(sockets[2].url).toContain('/entities/2/')
  })

  it('stays when the tab is visible again before the time is over', () => {
    visibility('hidden')
    vi.advanceTimersByTime(30_000)
    visibility('visible')
    vi.advanceTimersByTime(60_000)
    expect(sockets).toHaveLength(1)
    expect(sockets[0].closed).toBeUndefined()
  })

  it('leaves with the view and opens no reconnect afterwards', () => {
    sockets[0].onclose?.({ code: 1006, reason: '' })
    unmount()
    vi.advanceTimersByTime(60_000)
    expect(sockets).toHaveLength(1)
    expect(api.people.value).toEqual([])
  })
})
