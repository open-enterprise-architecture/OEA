import { mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, provide, ref } from 'vue'
import { PAGE_IN_VIEW } from '../workspace/tabContext'
import { usePresence } from '../presence/usePresence'
import { useLiveView } from './useLiveView'

// design D7 of us-173-work-area-tabs: a page in the background reads nothing and is away like a hidden browser tab

function inTab(setup: () => void, shown = ref(true)) {
  return mount(
    defineComponent({
      setup() {
        provide(PAGE_IN_VIEW, shown)
        return () => h(defineComponent({ setup: () => (setup(), () => h('div')) }))
      },
    }),
  )
}

beforeEach(() => vi.useFakeTimers())
afterEach(() => vi.useRealTimers())

describe('useLiveView in the background', () => {
  it('reads nothing while the page is out of view, and once when it is shown', async () => {
    const shown = ref(true)
    const reload = vi.fn(async () => 1)
    let view!: ReturnType<typeof useLiveView>
    inTab(() => {
      view = useLiveView({ concerns: () => true, reload, random: () => 0, now: () => Date.now() })
    }, shown)
    shown.value = false
    await Promise.resolve()
    view.touch()
    view.touch()
    await vi.advanceTimersByTimeAsync(10_000)
    expect(reload).not.toHaveBeenCalled()
    shown.value = true
    await Promise.resolve()
    await vi.advanceTimersByTimeAsync(300)
    expect(reload).toHaveBeenCalledTimes(1)
  })

  it('reads at once while it is in view', async () => {
    const reload = vi.fn(async () => 1)
    let view!: ReturnType<typeof useLiveView>
    inTab(() => {
      view = useLiveView({ concerns: () => true, reload, random: () => 0 })
    })
    view.touch()
    await vi.advanceTimersByTimeAsync(0)
    expect(reload).toHaveBeenCalledTimes(1)
  })
})

describe('usePresence in the background', () => {
  it.each([
    [59_999, 0],
    [60_000, 1],
  ])('leaves after %d ms out of view: %d close(s), and joins again when shown', async (ms, closes) => {
    const close = vi.fn()
    const sockets: { close: () => void }[] = []
    const shown = ref(true)
    inTab(() => {
      usePresence({
        path: () => '/entities/1',
        createSocket: () => {
          const socket = { readyState: 0, send() {}, close, onopen: null, onmessage: null, onclose: null, onerror: null }
          sockets.push(socket)
          return socket as never
        },
        location: { protocol: 'http:', host: 'x' },
      })
    }, shown)
    expect(sockets).toHaveLength(1)
    shown.value = false
    await Promise.resolve()
    vi.advanceTimersByTime(ms)
    expect(close).toHaveBeenCalledTimes(closes)
    shown.value = true
    await Promise.resolve()
    expect(sockets).toHaveLength(closes === 1 ? 2 : 1)
  })
})
