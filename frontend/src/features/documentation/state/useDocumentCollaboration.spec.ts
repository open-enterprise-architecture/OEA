import { mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, nextTick } from 'vue'
import { HIDDEN_LEAVE_MS, type SocketLike } from '../collab/connection'
import { useDocumentCollaboration } from './useDocumentCollaboration'

// spec repository/documentation-collaboration "Leaving in a background tab" (design D9 of us-178-document-co-editing)
class Socket implements SocketLike {
  static all: Socket[] = []

  readyState = 1

  closed = false

  onopen: SocketLike['onopen'] = null

  onmessage: SocketLike['onmessage'] = null

  onclose: SocketLike['onclose'] = null

  onerror: SocketLike['onerror'] = null

  constructor() {
    Socket.all.push(this)
  }

  send() {}

  close() {
    this.closed = true
  }
}

function visibility(state: 'hidden' | 'visible') {
  Object.defineProperty(document, 'visibilityState', { configurable: true, get: () => state })
  document.dispatchEvent(new Event('visibilitychange'))
}

const wrappers: Array<{ unmount: () => void }> = []

function setup(path: string | null = '/x') {
  let api!: ReturnType<typeof useDocumentCollaboration>
  const wrapper = mount(
    defineComponent({
      setup() {
        api = useDocumentCollaboration({ path: () => path ?? undefined, createSocket: () => new Socket(), location: { protocol: 'http:', host: 'h' } })
        return () => h('div')
      },
    }),
  )
  wrappers.push(wrapper)
  return { wrapper, api }
}

beforeEach(() => {
  vi.useFakeTimers()
  Socket.all = []
})

afterEach(() => {
  wrappers.splice(0).forEach((wrapper) => wrapper.unmount())
  visibility('visible')
  vi.useRealTimers()
})

describe('the connection of the page', () => {
  it('opens with a path and none without', () => {
    setup('/x')
    expect(Socket.all).toHaveLength(1)
    Socket.all = []
    setup(null)
    expect(Socket.all).toHaveLength(0)
  })

  it('leaves exactly 60 s after the tab went to the background, not before', async () => {
    const { api } = setup()
    visibility('hidden')
    vi.advanceTimersByTime(HIDDEN_LEAVE_MS - 1)
    expect(Socket.all[0]!.closed).toBe(false)
    vi.advanceTimersByTime(1)
    expect(Socket.all[0]!.closed).toBe(true)
    expect(api.connection.value!.state.status).toBe('left')
  })

  it('keeps the connection while own changes are not saved, and leaves when they are', () => {
    const { api } = setup()
    const unsaved = vi.spyOn(api.connection.value!, 'unsaved').mockReturnValue(true)
    visibility('hidden')
    vi.advanceTimersByTime(HIDDEN_LEAVE_MS * 3)
    expect(Socket.all[0]!.closed).toBe(false)
    unsaved.mockReturnValue(false)
    vi.advanceTimersByTime(HIDDEN_LEAVE_MS)
    expect(Socket.all[0]!.closed).toBe(true)
  })

  it('joins again when the tab is shown, and does not leave when it is shown in time', async () => {
    const { api } = setup()
    visibility('hidden')
    vi.advanceTimersByTime(HIDDEN_LEAVE_MS - 1000)
    visibility('visible')
    vi.advanceTimersByTime(HIDDEN_LEAVE_MS * 2)
    expect(Socket.all[0]!.closed).toBe(false)
    visibility('hidden')
    vi.advanceTimersByTime(HIDDEN_LEAVE_MS)
    expect(api.connection.value!.state.status).toBe('left')
    visibility('visible')
    await nextTick()
    expect(Socket.all).toHaveLength(2)
  })

  it('leaves with the page', () => {
    const { wrapper } = setup()
    wrapper.unmount()
    expect(Socket.all[0]!.closed).toBe(true)
  })
})
