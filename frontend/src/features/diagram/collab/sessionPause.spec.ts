import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createCollaborationSession, type SocketLike } from './session'

// spec diagram/collaboration-session "A diagram in the background leaves the session"; task 2.2 of us-173-work-area-tabs
// (the timing of the 60 s belongs to the page and is tested in DiagramPagePause.spec.ts)

class FakeSocket implements SocketLike {
  static all: FakeSocket[] = []
  readyState = 0
  sent: Record<string, unknown>[] = []
  onopen: ((event: unknown) => void) | null = null
  onmessage: ((event: { data: unknown }) => void) | null = null
  onclose: ((event: { code: number; reason: string }) => void) | null = null
  onerror: ((event: unknown) => void) | null = null
  closedWith?: number
  readonly url: string
  constructor(url: string) {
    this.url = url
    FakeSocket.all.push(this)
  }
  send(data: string) {
    this.sent.push(JSON.parse(data))
  }
  close(code?: number) {
    this.closedWith = code
  }
  open() {
    this.readyState = 1
    this.onopen?.({})
  }
  message(body: object) {
    this.onmessage?.({ data: JSON.stringify(body) })
  }
  end(code: number) {
    this.readyState = 3
    this.onclose?.({ code, reason: '' })
  }
}

const ME = { participantId: 'p-me', personId: 1, displayName: 'Kurt', colour: 3 }
const last = () => FakeSocket.all[FakeSocket.all.length - 1]!

function start() {
  const session = createCollaborationSession({ diagramId: 'd1', location: { protocol: 'http:', host: 'x' }, createSocket: (url) => new FakeSocket(url) })
  return session
}

function welcome(operationSeq = 7, canEdit = true) {
  last().open()
  last().message({ type: 'welcome', self: ME, participants: [], canEdit, operationSeq })
}

beforeEach(() => {
  FakeSocket.all = []
  vi.useFakeTimers()
})
afterEach(() => vi.useRealTimers())

describe('pause and resume', () => {
  it('closes the socket without a notice, without offline editing and without a reconnect', () => {
    const session = start()
    welcome()
    expect(session.state.status).toBe('live')
    session.pause()
    expect(last().closedWith).toBe(1000)
    expect(session.state.status).toBe('paused')
    expect(session.state.canEdit).toBe(false)
    expect(session.state.offlineEditing).toBe(false)
    // the close that follows is ignored: no `reconnecting`, no timer for a new socket
    last().end(1000)
    vi.advanceTimersByTime(120_000)
    expect(session.state.status).toBe('paused')
    expect(session.state.offlineEditing).toBe(false)
    expect(FakeSocket.all).toHaveLength(1)
  })

  it('connects again at once on resume, also before the old socket has closed, and the page is read-only until the welcome', () => {
    const session = start()
    welcome()
    const first = last()
    session.pause()
    session.resume()
    expect(FakeSocket.all).toHaveLength(2)
    expect(session.state.status).toBe('connecting')
    expect(session.state.canEdit).toBe(false)
    // the late close of the first socket changes nothing
    first.end(1000)
    expect(session.state.status).toBe('connecting')
    welcome()
    expect(session.state.status).toBe('live')
    expect(session.state.canEdit).toBe(true)
  })

  it('asks for a new read when operations were missed, and for none when there was none since the last read', () => {
    const session = start()
    const resync = vi.fn()
    session.handlers.resync = resync
    welcome(7)
    session.viewRead(7)
    session.pause()
    session.resume()
    welcome(7)
    expect(resync).not.toHaveBeenCalled()
    session.pause()
    session.resume()
    welcome(9)
    expect(resync).toHaveBeenCalledTimes(1)
  })

  it('shows an edit access withdrawn meanwhile, and a diagram that became full', () => {
    const session = start()
    welcome(1, true)
    session.pause()
    session.resume()
    welcome(1, false)
    expect(session.state.canEdit).toBe(false)
    session.pause()
    session.resume()
    last().end(1013)
    expect(session.state.status).toBe('full')
    vi.advanceTimersByTime(30_000)
    expect(FakeSocket.all.length).toBeGreaterThanOrEqual(4)
  })

  it('does nothing when already paused, after close, or when nothing is paused', () => {
    const session = start()
    welcome()
    session.resume()
    expect(FakeSocket.all).toHaveLength(1)
    session.pause()
    session.pause()
    expect(session.state.status).toBe('paused')
    session.close()
    session.resume()
    expect(FakeSocket.all).toHaveLength(1)
  })

  it('holds changes on their way: the session reports them', async () => {
    const session = start()
    welcome()
    expect(session.holdsChanges()).toBe(false)
    const result = session.submit([{ kind: 'shape.remove', shapeId: 's1' } as never])
    expect(session.holdsChanges()).toBe(true)
    session.pause()
    await expect(result).resolves.toMatchObject({ ok: false })
  })
})
