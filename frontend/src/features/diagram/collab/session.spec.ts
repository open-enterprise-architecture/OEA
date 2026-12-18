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

// spec diagram/collaboration-session "Drag positions" (US-163; design D1, D3 of us-163-live-shape-movement): the own drag is sent at
// most every 50 ms and repeated every second; the drags of the others are kept per participant

describe('drag positions', () => {
  const welcomedEditor = () => {
    const session = start()
    last().open()
    last().message({ type: 'welcome', self: ME, participants: [MICHAEL], operationSeq: 0, canEdit: true })
    return session
  }
  const shape = (x: number, extra: Record<string, number> = {}) => ({ id: 's1', x, y: 20, width: 100, height: 40, ...extra })
  const drags = () => last().sent.filter((message) => message.type === 'drag')

  it('sends the first message at once and the next after 50 ms with the latest geometry: changes at 0, 30 and 49 ms', () => {
    const session = welcomedEditor()
    session.dragMoved([shape(1)])
    expect(drags()).toHaveLength(1)
    vi.advanceTimersByTime(30)
    session.dragMoved([shape(2)])
    vi.advanceTimersByTime(19)
    session.dragMoved([shape(3)])
    // 49 ms: nothing yet
    expect(drags()).toHaveLength(1)
    vi.advanceTimersByTime(1)
    expect(drags()).toHaveLength(2)
    expect((drags()[1]!.shapes as { x: number }[])[0]!.x).toBe(3)
  })

  it('sends a change after exactly 50 ms at once with its geometry, and one after 49 ms only at 50 ms', () => {
    const session = welcomedEditor()
    session.dragMoved([shape(1)])
    vi.advanceTimersByTime(50)
    session.dragMoved([shape(2)])
    expect(drags()).toHaveLength(2)
    expect((drags()[1]!.shapes as { x: number }[])[0]!.x).toBe(2)
    vi.advanceTimersByTime(49)
    session.dragMoved([shape(3)])
    expect(drags()).toHaveLength(2)
    vi.advanceTimersByTime(1)
    expect(drags()).toHaveLength(3)
    expect((drags()[2]!.shapes as { x: number }[])[0]!.x).toBe(3)
  })

  it('sends one message per 50 ms at most while the geometry changes every millisecond', () => {
    const session = welcomedEditor()
    for (let i = 0; i < 500; i++) {
      session.dragMoved([shape(i)])
      vi.advanceTimersByTime(1)
    }
    // 500 ms: the messages at 0, 50, ..., 450 and the one waiting for 500
    expect(drags().length).toBeLessThanOrEqual(11)
    expect(drags().length).toBeGreaterThanOrEqual(10)
  })

  it('rounds to two decimals and cuts the list at 100 shapes', () => {
    const session = welcomedEditor()
    session.dragMoved(Array.from({ length: 101 }, (_, i) => ({ id: `s${i}`, x: 12.3456, y: -0.004, width: 99.995, height: 1 })))
    const message = drags()[0]!.shapes as { id: string; x: number; y: number; width: number }[]
    expect(message).toHaveLength(100)
    expect(message[0]).toMatchObject({ x: 12.35, y: 0, width: 100 })
  })

  it('repeats the last geometry at 1000 ms and at 2000 ms after the last message, not at 999 ms, and dragEnded stops it', () => {
    const session = welcomedEditor()
    session.dragMoved([shape(1)])
    vi.advanceTimersByTime(999)
    expect(drags()).toHaveLength(1)
    vi.advanceTimersByTime(1)
    expect(drags()).toHaveLength(2)
    expect(drags()[1]).toEqual(drags()[0])
    vi.advanceTimersByTime(999)
    expect(drags()).toHaveLength(2)
    vi.advanceTimersByTime(1)
    expect(drags()).toHaveLength(3)
    session.dragEnded()
    expect(drags()).toHaveLength(4)
    expect(drags()[3]).toEqual({ type: 'drag', shapes: [] })
    vi.advanceTimersByTime(5000)
    expect(drags()).toHaveLength(4)
  })

  it('restarts the repetition after a message of a change', () => {
    const session = welcomedEditor()
    session.dragMoved([shape(1)])
    vi.advanceTimersByTime(600)
    session.dragMoved([shape(2)])
    vi.advanceTimersByTime(600)
    // 1200 ms after the first message, 600 ms after the second
    expect(drags()).toHaveLength(2)
    vi.advanceTimersByTime(400)
    expect(drags()).toHaveLength(3)
  })

  it('sends the end only after a message and drops a message that waits for its window', () => {
    const session = welcomedEditor()
    session.dragEnded()
    expect(drags()).toHaveLength(0)
    session.dragMoved([shape(1)])
    session.dragMoved([shape(2)])
    session.dragEnded()
    // the waiting message is not sent after the end
    vi.advanceTimersByTime(200)
    expect(drags().map((message) => (message.shapes as unknown[]).length)).toEqual([1, 0])
  })

  it('sends the last geometry at once when asked to', () => {
    const session = welcomedEditor()
    session.dragMoved([shape(1)])
    session.dragMoved([shape(2)], true)
    expect(drags()).toHaveLength(2)
    expect((drags()[1]!.shapes as { x: number }[])[0]!.x).toBe(2)
  })

  it('sends nothing without edit access or without shapes', () => {
    const session = start()
    last().open()
    last().message({ type: 'welcome', self: ME, participants: [], operationSeq: 0, canEdit: false })
    session.dragMoved([shape(1)])
    expect(drags()).toHaveLength(0)
    last().message({ type: 'access', canEdit: true })
    session.dragMoved([])
    expect(drags()).toHaveLength(0)
    session.dragMoved([shape(1)])
    expect(drags()).toHaveLength(1)
  })

  it('stops the repetition when the connection is lost', () => {
    const session = welcomedEditor()
    session.dragMoved([shape(1)])
    const socket = last()
    socket.end(1006)
    vi.advanceTimersByTime(900)
    expect(socket.sent.filter((message) => message.type === 'drag')).toHaveLength(1)
  })

  it('keeps the relayed drag of a participant with the time of the message, and replaces it with the next one', () => {
    const session = welcomedEditor()
    last().message({ type: 'drag', participantId: 'p-michael', shapes: [shape(10)] })
    const first = session.state.drags['p-michael']!
    expect(first.shapes).toEqual([shape(10)])
    expect(first.at).toBe(Date.now())
    vi.advanceTimersByTime(500)
    last().message({ type: 'drag', participantId: 'p-michael', shapes: [shape(20)] })
    expect(session.state.drags['p-michael']!.shapes).toEqual([shape(20)])
    expect(session.state.drags['p-michael']!.at).toBe(Date.now())
  })

  it('clears the drag at the end message, at left and at welcome, per participant', () => {
    const session = welcomedEditor()
    const other = { participantId: 'p-franz', personId: 3, displayName: 'Franz', colour: 8 }
    last().message({ type: 'joined', participant: other })
    last().message({ type: 'drag', participantId: 'p-michael', shapes: [shape(1)] })
    last().message({ type: 'drag', participantId: 'p-franz', shapes: [shape(2)] })
    last().message({ type: 'drag', participantId: 'p-michael', shapes: [] })
    expect(Object.keys(session.state.drags)).toEqual(['p-franz'])
    last().message({ type: 'drag', participantId: 'p-michael', shapes: [shape(1)] })
    last().message({ type: 'left', participantId: 'p-franz' })
    expect(Object.keys(session.state.drags)).toEqual(['p-michael'])
    last().message({ type: 'welcome', self: ME, participants: [MICHAEL], operationSeq: 0, canEdit: true })
    expect(session.state.drags).toEqual({})
  })

  it('ignores a message of an unknown type and a drag without a participant', () => {
    const session = welcomedEditor()
    last().message({ type: 'drag', participantId: 'p-michael', shapes: [shape(1)] })
    const before = JSON.stringify(session.state)
    last().message({ type: 'wave', participantId: 'p-michael' })
    last().message({ type: 'drag', shapes: [shape(5)] })
    expect(JSON.stringify(session.state)).toBe(before)
  })
})
