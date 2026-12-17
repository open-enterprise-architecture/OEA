import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { BACKOFF_SECONDS, createCollaborationSession, SUBPROTOCOL, socketUrl, type SocketLike } from './session'

// spec diagram/collaboration-session, "Presence of participants" and "Display of presence" (US-161; design D7 of
// us-161-collaboration-presence): the client of the session with a fake WebSocket and fake timers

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
  readonly protocols: string[]
  constructor(url: string, protocols: string[]) {
    this.url = url
    this.protocols = protocols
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
  /** the server (or the network) ends the connection */
  end(code: number) {
    this.readyState = 3
    this.onclose?.({ code, reason: '' })
  }
  get pointers() {
    return this.sent.filter((message) => message.type === 'pointer')
  }
}

const ME = { participantId: 'p-me', personId: 1, displayName: 'Kurt', colour: 3 }
const MICHAEL = { participantId: 'p-michael', personId: 2, displayName: 'Michael', colour: 4 }
const DIAGRAM = 'd1000000-0000-4000-8000-000000000001'

function reply(status: number): typeof fetch {
  return vi.fn(async () => new Response(status === 200 ? '{}' : JSON.stringify({ type: 'urn:oea:problem:x', status }), { status, headers: { 'Content-Type': 'application/json' } })) as unknown as typeof fetch
}

function start(fetchFn: typeof fetch = reply(200), location = { protocol: 'http:', host: 'oea.example.org' }) {
  return createCollaborationSession({
    diagramId: DIAGRAM,
    location,
    fetchFn,
    createSocket: (url, protocols) => new FakeSocket(url, protocols),
  })
}

function last(): FakeSocket {
  return FakeSocket.all[FakeSocket.all.length - 1]
}

function welcomed(session = start()) {
  last().open()
  last().message({ type: 'welcome', self: ME, participants: [] })
  return session
}

beforeEach(() => {
  FakeSocket.all = []
  vi.useFakeTimers()
})

afterEach(() => {
  vi.useRealTimers()
})

describe('the address of the session', () => {
  it.each([
    ['https:', 'wss:'],
    ['http:', 'ws:'],
  ])('uses %s of the page for %s and offers the subprotocol', (protocol, scheme) => {
    start(reply(200), { protocol, host: 'oea.example.org:8443' })
    expect(last().url).toBe(`${scheme}//oea.example.org:8443/api/v1/diagrams/${DIAGRAM}/collaboration`)
    expect(last().protocols).toEqual([SUBPROTOCOL])
  })

  it('encodes the diagram ID', () => {
    expect(socketUrl('a/b', { protocol: 'https:', host: 'h' })).toBe('wss://h/api/v1/diagrams/a%2Fb/collaboration')
  })
})

describe('reconnecting', () => {
  it('waits 1, 2, 4, 8, 16, 30 and 30 seconds, to the millisecond', async () => {
    start()
    const sockets = () => FakeSocket.all.length
    for (const [index, seconds] of [...BACKOFF_SECONDS, 30].entries()) {
      expect(sockets()).toBe(index + 1)
      last().open()
      last().end(1006)
      await vi.advanceTimersByTimeAsync(seconds * 1000 - 1)
      expect(sockets(), `${seconds} s: not yet`).toBe(index + 1)
      await vi.advanceTimersByTimeAsync(1)
      expect(sockets(), `${seconds} s: reconnected`).toBe(index + 2)
    }
  })

  it('starts again with 1 second after a welcome', async () => {
    const session = start()
    last().open()
    last().end(1006)
    await vi.advanceTimersByTimeAsync(1000)
    last().open()
    last().end(1006)
    await vi.advanceTimersByTimeAsync(2000)
    expect(FakeSocket.all).toHaveLength(3)
    welcomed(session)
    last().end(1001)
    expect(session.state.status).toBe('reconnecting')
    await vi.advanceTimersByTimeAsync(999)
    expect(FakeSocket.all).toHaveLength(3)
    await vi.advanceTimersByTimeAsync(1)
    expect(FakeSocket.all).toHaveLength(4)
  })

  it.each([
    [4401, 'session-ended'],
    [4403, 'withdrawn'],
    [4404, 'deleted'],
  ])('does not reconnect after %i and shows %s', async (code, status) => {
    const session = welcomed()
    last().end(code)
    await vi.advanceTimersByTimeAsync(3_600_000)
    expect(FakeSocket.all).toHaveLength(1)
    expect(session.state.status).toBe(status)
    expect(session.state.participants).toEqual([])
  })

  it('retries after 30 seconds when the diagram is full', async () => {
    const session = start()
    last().open()
    last().end(1013)
    expect(session.state.status).toBe('full')
    await vi.advanceTimersByTimeAsync(29_999)
    expect(FakeSocket.all).toHaveLength(1)
    await vi.advanceTimersByTimeAsync(1)
    expect(FakeSocket.all).toHaveLength(2)
    last().open()
    last().end(1013)
    await vi.advanceTimersByTimeAsync(30_000)
    expect(FakeSocket.all).toHaveLength(3)
  })
})

describe('a handshake that fails', () => {
  async function fail(times: number) {
    for (let i = 0; i < times; i++) {
      last().end(1006)
      await vi.advanceTimersByTimeAsync(BACKOFF_SECONDS[Math.min(i, BACKOFF_SECONDS.length - 1)] * 1000)
    }
  }

  it('reads nothing after two failures', async () => {
    const fetchFn = reply(403)
    const session = start(fetchFn)
    await fail(2)
    expect(fetchFn).not.toHaveBeenCalled()
    expect(session.state.status).toBe('reconnecting')
    expect(FakeSocket.all).toHaveLength(3)
  })

  it.each([
    [401, 'session-ended'],
    [403, 'withdrawn'],
    [404, 'deleted'],
  ])('reads the diagram after three failures and stops on %i', async (status, expected) => {
    const fetchFn = reply(status)
    const session = start(fetchFn)
    await fail(2)
    last().end(1006)
    await vi.advanceTimersByTimeAsync(0)
    expect(fetchFn).toHaveBeenCalledTimes(1)
    expect(vi.mocked(fetchFn).mock.calls[0][0]).toBe(`/api/v1/diagrams/${DIAGRAM}`)
    expect(session.state.status).toBe(expected)
    await vi.advanceTimersByTimeAsync(3_600_000)
    expect(FakeSocket.all).toHaveLength(3)
  })

  it('shows that live collaboration is not available when the diagram can be read, and keeps retrying', async () => {
    const fetchFn = reply(200)
    const session = start(fetchFn)
    await fail(2)
    last().end(1006)
    await vi.advanceTimersByTimeAsync(0)
    expect(session.state.status).toBe('unavailable')
    expect(FakeSocket.all).toHaveLength(3)
    await vi.advanceTimersByTimeAsync(29_999)
    expect(FakeSocket.all).toHaveLength(3)
    await vi.advanceTimersByTimeAsync(1)
    expect(FakeSocket.all).toHaveLength(4)
    last().end(1006)
    await vi.advanceTimersByTimeAsync(0)
    expect(session.state.status).toBe('unavailable')
    expect(fetchFn).toHaveBeenCalledTimes(2)
  })
})

describe('the own pointer', () => {
  it('sends 20 moves within one second and the 21st in the next second', async () => {
    const session = welcomed()
    for (let i = 1; i <= 21; i++) {
      session.pointerMoved(i, i)
    }
    expect(last().pointers).toHaveLength(20)
    await vi.advanceTimersByTimeAsync(999)
    expect(last().pointers).toHaveLength(20)
    await vi.advanceTimersByTimeAsync(1)
    expect(last().pointers).toHaveLength(21)
    expect(last().pointers[20]).toEqual({ type: 'pointer', x: 21, y: 21 })
  })

  it('sends only the latest of several waiting moves', async () => {
    const session = welcomed()
    for (let i = 1; i <= 25; i++) {
      session.pointerMoved(i, i)
    }
    await vi.advanceTimersByTimeAsync(1000)
    expect(last().pointers).toHaveLength(21)
    expect(last().pointers[20]).toEqual({ type: 'pointer', x: 25, y: 25 })
  })

  it('does not send an unchanged pointer and rounds to two decimals', () => {
    const session = welcomed()
    session.pointerMoved(1.234, 5.678)
    session.pointerMoved(1.2349, 5.6781)
    session.pointerMoved(1.234, 5.678)
    expect(last().pointers).toEqual([{ type: 'pointer', x: 1.23, y: 5.68 }])
    session.pointerMoved(1.24, 5.68)
    expect(last().pointers).toHaveLength(2)
  })

  it('sends null once when the pointer leaves the canvas', () => {
    const session = welcomed()
    session.pointerMoved(3, 4)
    session.pointerLeft()
    session.pointerLeft()
    expect(last().pointers).toEqual([
      { type: 'pointer', x: 3, y: 4 },
      { type: 'pointer', x: null, y: null },
    ])
  })

  it('sends nothing while the socket is not open', () => {
    const session = start()
    session.pointerMoved(1, 1)
    expect(last().sent).toEqual([])
  })
})

describe('the own selection', () => {
  it('sends a changed selection, not an unchanged one, and at most 100 shapes', () => {
    const session = welcomed()
    session.selectionChanged(['a'])
    session.selectionChanged(['a'])
    session.selectionChanged([])
    session.selectionChanged(Array.from({ length: 101 }, (_, index) => `s${index}`))
    const selections = last().sent.filter((message) => message.type === 'selection')
    expect(selections.map((message) => (message.shapeIds as string[]).length)).toEqual([1, 0, 100])
  })

  it('sends the selection again after a reconnect', async () => {
    const session = welcomed()
    session.selectionChanged(['a', 'b'])
    last().end(1001)
    await vi.advanceTimersByTimeAsync(1000)
    welcomed(session)
    expect(last().sent).toEqual([{ type: 'selection', shapeIds: ['a', 'b'] }])
  })
})

describe('the state', () => {
  it('follows welcome, joined, left, pointer and selection, the own participant first', () => {
    const session = welcomed(start())
    expect(session.state.status).toBe('live')
    expect(session.state.participants).toEqual([ME])
    last().message({ type: 'joined', participant: MICHAEL })
    expect(session.state.participants).toEqual([ME, MICHAEL])
    last().message({ type: 'pointer', participantId: 'p-michael', x: 12.5, y: 7 })
    expect(session.state.pointers['p-michael']).toEqual({ x: 12.5, y: 7 })
    last().message({ type: 'pointer', participantId: 'p-michael', x: null, y: null })
    expect(session.state.pointers['p-michael']).toBeNull()
    last().message({ type: 'selection', participantId: 'p-michael', shapeIds: ['s1'] })
    expect(session.state.selections['p-michael']).toEqual(['s1'])
    last().message({ type: 'left', participantId: 'p-michael' })
    expect(session.state.participants).toEqual([ME])
    expect(session.state.pointers['p-michael']).toBeUndefined()
    expect(session.state.selections['p-michael']).toBeUndefined()
  })

  it('lists the participants of the welcome after the own one and ignores unknown or broken messages', () => {
    const session = start()
    last().open()
    last().message({ type: 'welcome', self: ME, participants: [MICHAEL] })
    last().message({ type: 'unknown' })
    last().onmessage?.({ data: 'not json' })
    last().onmessage?.({ data: new ArrayBuffer(1) })
    expect(session.state.participants).toEqual([ME, MICHAEL])
  })

  it('is cleared and closed when the page leaves, and does not reconnect', async () => {
    const session = welcomed()
    const socket = last()
    session.close()
    expect(socket.closedWith).toBe(1000)
    expect(session.state.participants).toEqual([])
    socket.end(1006)
    await vi.advanceTimersByTimeAsync(3_600_000)
    expect(FakeSocket.all).toHaveLength(1)
  })

  it('is cleared when the connection is lost', () => {
    const session = welcomed()
    last().message({ type: 'joined', participant: MICHAEL })
    last().end(1006)
    expect(session.state.participants).toEqual([])
    expect(session.state.status).toBe('reconnecting')
  })
})
