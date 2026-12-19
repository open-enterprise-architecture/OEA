import { describe, expect, it, vi } from 'vitest'
import { createCollaborationSession, MAX_BATCH, type SocketLike, type WireOperation } from './session'

// spec diagram/diagram-co-editing (US-162; design D2 of us-162-diagram-co-editing): the editing messages of the session client

class FakeSocket implements SocketLike {
  readyState = 1
  sent: Record<string, unknown>[] = []
  onopen: ((event: unknown) => void) | null = null
  onmessage: ((event: { data: unknown }) => void) | null = null
  onclose: ((event: { code: number; reason: string }) => void) | null = null
  onerror: ((event: unknown) => void) | null = null
  send(data: string) {
    this.sent.push(JSON.parse(data))
  }
  close() {}
  message(body: object) {
    this.onmessage?.({ data: JSON.stringify(body) })
  }
}

function start(canEdit = true, operationSeq = 0) {
  const socket = new FakeSocket()
  const session = createCollaborationSession({ diagramId: 'd1', location: { protocol: 'http:', host: 'x' }, createSocket: () => socket })
  socket.message({ type: 'welcome', self: { participantId: 'me', personId: 1, displayName: 'Kurt', colour: 1 }, participants: [], canEdit, operationSeq })
  return { socket, session }
}

const move = (x: number) => ({ kind: 'shape.set', target: 's1', x }) as unknown as WireOperation

describe('editing messages', () => {
  it('resolves a submitted operation with the ack and numbers the messages from 1', async () => {
    const { socket, session } = start()
    const first = session.submit([move(1)])
    socket.message({ type: 'ack', clientSeq: 1, serverSeq: 5, lastServerSeq: 5, diagramVersion: 3, old: [{ x: 0 }], created: {} })
    expect(await first).toMatchObject({ ok: true, serverSeq: 5 })
    void session.submit([move(2)])
    expect(socket.sent.map((message) => message.clientSeq)).toEqual([1, 2])
  })

  it('sends a batch as ops and resolves a reject with its code and person', async () => {
    const { socket, session } = start()
    const result = session.submit([move(1), move(2)])
    expect(socket.sent[0].type).toBe('ops')
    socket.message({ type: 'reject', clientSeq: 1, code: 'undo-superseded', target: 's1', index: 0, message: 'x', person: 'Michael' })
    expect(await result).toMatchObject({ ok: false, code: 'undo-superseded', person: 'Michael' })
  })

  it('accepts a batch of 500 operations and refuses 501 without sending', async () => {
    const { socket, session } = start()
    void session.submit(Array.from({ length: MAX_BATCH }, (_, index) => move(index)))
    expect(socket.sent).toHaveLength(1)
    expect(await session.submit(Array.from({ length: MAX_BATCH + 1 }, (_, index) => move(index)))).toMatchObject({ ok: false, code: 'invalid' })
    expect(socket.sent).toHaveLength(1)
  })

  it('does not send for a reader and follows the access message', async () => {
    const { socket, session } = start(false)
    expect(await session.submit([move(1)])).toMatchObject({ ok: false, code: 'forbidden' })
    expect(socket.sent).toHaveLength(0)
    socket.message({ type: 'access', canEdit: true })
    expect(session.state.canEdit).toBe(true)
  })

  it('hands over applied operations in order, skips those of the view and asks for a resync at a gap', () => {
    const { socket, session } = start(true, 4)
    const applied = vi.fn()
    const resync = vi.fn()
    session.handlers.applied = applied
    session.handlers.resync = resync
    const author = { participantId: 'p', personId: 2, displayName: 'Michael' }
    socket.message({ type: 'applied', serverSeq: 4, diagramVersion: 1, author, op: {} })
    expect(applied).not.toHaveBeenCalled()
    socket.message({ type: 'applied', serverSeq: 5, diagramVersion: 1, author, op: {} })
    expect(applied).toHaveBeenCalledTimes(1)
    socket.message({ type: 'applied', serverSeq: 7, diagramVersion: 1, author, op: {} })
    expect(resync).toHaveBeenCalledTimes(1)
    socket.message({ type: 'resync' })
    expect(resync).toHaveBeenCalledTimes(2)
  })

  it('answers a submission that waits for an answer with connection-lost when the connection ends', async () => {
    const { socket, session } = start()
    const waiting = session.submit([move(1)])
    socket.readyState = 3
    socket.onclose?.({ code: 1006, reason: '' })
    expect(await waiting).toMatchObject({ ok: false, code: 'connection-lost' })
  })
})

// spec diagram/diagram-checkpoints "Apply a restore" (US-166; design D5 of us-166-diagram-checkpoints): the `restored` message
describe('restored message', () => {
  const restored = (serverSeq: number) => ({ type: 'restored', serverSeq, person: { personId: 2, displayName: 'Michael' }, checkpointName: 'Before the merge', versionId: null })

  it('sets the number, keeps the restore and tells the canvas', () => {
    const { socket, session } = start(true, 3)
    const handler = vi.fn()
    session.handlers.restored = handler
    socket.message(restored(40))
    expect(session.state.operationSeq).toBe(40)
    expect(session.state.lastRestore).toMatchObject({ serverSeq: 40, checkpointName: 'Before the merge' })
    expect(handler).toHaveBeenCalledOnce()
  })

  it('lets the next applied operation through without a resync, and ignores one at or below the restore', () => {
    const { socket, session } = start(true, 3)
    const applied = vi.fn()
    const resync = vi.fn()
    session.handlers.applied = applied
    session.handlers.resync = resync
    socket.message(restored(40))
    socket.message({ type: 'applied', serverSeq: 41, op: { kind: 'shape.set', target: 's1', x: 1 }, person: { personId: 2, displayName: 'Michael' } })
    socket.message({ type: 'applied', serverSeq: 40, op: { kind: 'shape.set', target: 's1', x: 2 }, person: { personId: 2, displayName: 'Michael' } })
    expect(applied).toHaveBeenCalledOnce()
    expect(resync).not.toHaveBeenCalled()
    expect(session.state.operationSeq).toBe(41)
  })

  it('does not lower the number for an older restore', () => {
    const { socket, session } = start(true, 50)
    socket.message(restored(40))
    expect(session.state.operationSeq).toBe(50)
  })
})
