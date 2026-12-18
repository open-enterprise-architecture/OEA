import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createCollaborationSession, type SocketLike, type WireOperation } from './session'

// spec diagram/collaboration-editing, "Editing without connection" (US-164, design D1 and D4 of us-164-offline-diagram-editing)

class FakeSocket implements SocketLike {
  static all: FakeSocket[] = []
  readyState = 0
  sent: Record<string, unknown>[] = []
  onopen: ((event: unknown) => void) | null = null
  onmessage: ((event: { data: unknown }) => void) | null = null
  onclose: ((event: { code: number; reason: string }) => void) | null = null
  onerror: ((event: unknown) => void) | null = null
  constructor() {
    FakeSocket.all.push(this)
  }
  send(data: string) {
    this.sent.push(JSON.parse(data))
  }
  close() {}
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
const op = (id: string): WireOperation => ({ kind: 'shape.set', target: id, x: 1, y: 1 }) as unknown as WireOperation

function reply(status: number): typeof fetch {
  return vi.fn(async () => new Response(status === 200 ? '{}' : JSON.stringify({ type: 'urn:oea:problem:x', status }), { status, headers: { 'Content-Type': 'application/json' } })) as unknown as typeof fetch
}

function start(canEdit: boolean, fetchFn: typeof fetch = reply(200)) {
  const session = createCollaborationSession({
    diagramId: 'd1',
    location: { protocol: 'http:', host: 'h' },
    fetchFn,
    createSocket: () => new FakeSocket(),
  })
  const socket = FakeSocket.all.at(-1)!
  socket.open()
  socket.message({ type: 'welcome', self: ME, participants: [], canEdit, operationSeq: 5 })
  return { session, socket }
}

describe('the session without connection', () => {
  beforeEach(() => {
    FakeSocket.all = []
    vi.useFakeTimers()
  })
  afterEach(() => vi.useRealTimers())

  it.each([1006, 4401])('keeps editing offline after a loss with %i', (code) => {
    const { session, socket } = start(true)
    expect(session.state.offlineEditing).toBe(false)
    socket.end(code)
    expect(session.state.offlineEditing).toBe(true)
  })

  it.each([4403, 4404])('does not keep editing after the end %i', (code) => {
    const { session, socket } = start(true)
    socket.end(code)
    expect(session.state.offlineEditing).toBe(false)
  })

  it('does not keep editing for a reader', () => {
    const { session, socket } = start(false)
    socket.end(1006)
    expect(session.state.offlineEditing).toBe(false)
  })

  it('keeps editing after a refused handshake whose diagram read answers 401, not after 403 or 404', async () => {
    const outcomes: [number, boolean][] = [[401, true], [403, false], [404, false]]
    for (const [status, offline] of outcomes) {
      FakeSocket.all = []
      const { session, socket } = start(true, reply(status))
      socket.end(1006)
      for (let i = 0; i < 3; i++) {
        await vi.advanceTimersByTimeAsync(40_000)
        FakeSocket.all.at(-1)!.end(1006)
      }
      await vi.advanceTimersByTimeAsync(0)
      expect(session.state.offlineEditing, String(status)).toBe(offline)
      session.close()
    }
  })

  it('ends the offline state with the welcome', () => {
    const { session, socket } = start(true)
    socket.end(1006)
    vi.advanceTimersByTime(1000)
    const next = FakeSocket.all.at(-1)!
    next.open()
    next.message({ type: 'welcome', self: ME, participants: [], canEdit: true, operationSeq: 7 })
    expect(session.state.offlineEditing).toBe(false)
  })
})

describe('replay', () => {
  beforeEach(() => {
    FakeSocket.all = []
  })

  it('sends the groups with the base and resolves with the results of the matching replayed', async () => {
    const { session, socket } = start(true)
    const answer = session.replay(5, [[op('a')], [op('b'), op('c')]])
    const sent = socket.sent.at(-1)!
    expect(sent).toMatchObject({ type: 'replay', baseSeq: 5, groups: [{ ops: [{ target: 'a' }] }, { ops: [{ target: 'b' }, { target: 'c' }] }] })
    socket.message({ type: 'replayed', clientSeq: sent.clientSeq, results: [{ index: 0, outcome: 'applied', serverSeq: 6 }, { index: 1, outcome: 'conflict', person: 'Franz' }] })
    expect(await answer).toEqual({ ok: true, results: [{ index: 0, outcome: 'applied', serverSeq: 6 }, { index: 1, outcome: 'conflict', person: 'Franz' }] })
  })

  it('resolves a reject of the whole message', async () => {
    const { session, socket } = start(true)
    const answer = session.replay(5, [[op('a')]])
    socket.message({ type: 'reject', clientSeq: socket.sent.at(-1)!.clientSeq, code: 'rate-limited', message: 'm' })
    expect(await answer).toEqual({ ok: false, code: 'rate-limited', message: 'm' })
  })

  it('resolves connection-lost when the connection ends during the replay', async () => {
    const { session, socket } = start(true)
    const answer = session.replay(5, [[op('a')]])
    socket.end(1006)
    expect(await answer).toMatchObject({ ok: false, code: 'connection-lost' })
  })

  it('answers connection-lost without sending when the connection is not open', async () => {
    const { session, socket } = start(true)
    socket.readyState = 3
    expect(await session.replay(5, [[op('a')]])).toMatchObject({ ok: false, code: 'connection-lost' })
  })

  it.each([
    ['500 operations in 500 groups', 500, 1, true],
    ['501 groups', 501, 1, false],
    ['500 operations in one group', 1, 500, true],
    ['501 operations in one group', 1, 501, false],
  ])('%s', async (_name, groups, perGroup, accepted) => {
    const { session, socket } = start(true)
    const list = Array.from({ length: groups }, () => Array.from({ length: perGroup }, () => op('a')))
    const answer = session.replay(5, list)
    if (accepted) {
      expect(socket.sent.at(-1)).toMatchObject({ type: 'replay' })
      socket.end(1006)
    } else {
      expect(await answer).toMatchObject({ ok: false, code: 'invalid' })
      expect(socket.sent.some((message) => message.type === 'replay')).toBe(false)
    }
  })

  it('refuses an empty replay and a reader', async () => {
    const { session } = start(true)
    expect(await session.replay(5, [])).toMatchObject({ ok: false, code: 'invalid' })
    const reader = start(false).session
    expect(await reader.replay(5, [[op('a')]])).toMatchObject({ ok: false, code: 'forbidden' })
  })
})
