import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { plainCodec } from './plainCodec'
import { BACKOFF_SECONDS, DocumentConnection, FULL_RETRY_SECONDS, type SocketLike } from './connection'

class FakeSocket implements SocketLike {
  static all: FakeSocket[] = []

  readyState = 1

  sent: Array<Record<string, unknown>> = []

  onopen: SocketLike['onopen'] = null

  onmessage: SocketLike['onmessage'] = null

  onclose: SocketLike['onclose'] = null

  onerror: SocketLike['onerror'] = null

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

  close() {
    this.readyState = 3
  }

  receive(message: unknown) {
    this.onmessage?.({ data: JSON.stringify(message) })
  }

  drop(code: number) {
    this.readyState = 3
    this.onclose?.({ code, reason: '' })
  }
}

const welcome = { type: 'welcome', participantId: 'me', participants: [{ participantId: 'other', personId: 2, displayName: 'Ben', colour: 1, writer: true, chapter: null }] }

function make() {
  const connection = new DocumentConnection({
    path: '/entities/5/documentation/c/collaboration',
    location: { protocol: 'https:', host: 'oea.test' },
    createSocket: (url, protocols) => new FakeSocket(url, protocols),
  })
  connection.open()
  return { connection, socket: () => FakeSocket.all[FakeSocket.all.length - 1]! }
}

describe('the connection of a document', () => {
  beforeEach(() => {
    vi.useFakeTimers()
    FakeSocket.all = []
  })
  afterEach(() => vi.useRealTimers())

  it('opens one socket with the subprotocol and enters the chapters after the welcome', () => {
    const { connection, socket } = make()
    expect(socket().url).toBe('wss://oea.test/api/v1/entities/5/documentation/c/collaboration')
    expect(socket().protocols).toEqual(['oea.documentation.v1'])
    connection.session({ chapter: 'a', codec: plainCodec, initialMarkdown: 'x', writer: true, schema: 1 })
    connection.session({ chapter: 'b', codec: plainCodec, initialMarkdown: 'y', writer: true, schema: 1 })
    connection.read('c', {})
    expect(socket().sent).toHaveLength(0)
    socket().receive(welcome)
    expect(connection.state.status).toBe('live')
    expect(connection.state.participants.map((participant) => participant.displayName)).toEqual(['Ben'])
    const enters = socket().sent.filter((message) => message.type === 'enter')
    expect(enters.map((message) => [message.chapter, message.write])).toEqual([['a', true], ['b', true], ['c', false]])
    // one connection for all chapters
    expect(FakeSocket.all).toHaveLength(1)
  })

  it('reconnects with growing waits, the last one repeating, and resets after a welcome', () => {
    const { socket } = make()
    const waits = [...BACKOFF_SECONDS, BACKOFF_SECONDS[BACKOFF_SECONDS.length - 1]!]
    waits.forEach((seconds, index) => {
      socket().drop(1006)
      const count = FakeSocket.all.length
      vi.advanceTimersByTime(seconds * 1000 - 1)
      expect(FakeSocket.all.length, `before ${seconds} s (${index})`).toBe(count)
      vi.advanceTimersByTime(1)
      expect(FakeSocket.all.length, `after ${seconds} s`).toBe(count + 1)
    })
    socket().receive(welcome)
    socket().drop(1006)
    const count = FakeSocket.all.length
    vi.advanceTimersByTime(1000)
    expect(FakeSocket.all.length).toBe(count + 1)
  })

  it.each([
    [4401, 'login'],
    [4403, 'access-withdrawn'],
    [4404, 'document-deleted'],
    [4409, 'reload-required'],
    [1008, 'invalid-messages'],
  ])('ends for good with the close code %i (%s)', (code, reason) => {
    const { connection, socket } = make()
    socket().receive(welcome)
    socket().drop(code)
    expect(connection.state.status).toBe('ended')
    expect(connection.state.endReason).toBe(reason)
    vi.advanceTimersByTime(120_000)
    expect(FakeSocket.all).toHaveLength(1)
  })

  it('waits 30 s after "full" and keeps trying', () => {
    const { connection, socket } = make()
    socket().drop(1013)
    expect(connection.state.status).toBe('full')
    vi.advanceTimersByTime(FULL_RETRY_SECONDS * 1000 - 1)
    expect(FakeSocket.all).toHaveLength(1)
    vi.advanceTimersByTime(1)
    expect(FakeSocket.all).toHaveLength(2)
  })

  it('never opened: says so, and keeps trying', () => {
    const { connection, socket } = make()
    socket().drop(1006)
    expect(connection.state.everLive).toBe(false)
    expect(connection.state.status).toBe('reconnecting')
  })

  it('tells the session the end of its chapter and a reader the saved text', () => {
    const { connection, socket } = make()
    const session = connection.session({ chapter: 'a', codec: plainCodec, initialMarkdown: 'x', writer: true, schema: 1 })
    const seen: string[] = []
    connection.read('r', { saved: (message) => seen.push(message.content ?? ''), closed: (reason) => seen.push(`closed:${reason}`) })
    socket().receive(welcome)
    socket().receive({ type: 'chapter-closed', chapter: 'a', reason: 'went-live', person: null })
    expect(session.closedReason).toBe('went-live')
    socket().receive({ type: 'saved', chapter: 'r', epoch: 'e', version: 3, seq: 1, participant: null, content: 'text' })
    socket().receive({ type: 'chapter-closed', chapter: 'r', reason: 'deleted', person: 'Ben' })
    expect(seen).toEqual(['text', 'closed:deleted'])
  })

  it('leaves and joins again; the session goes on offline in between', () => {
    const { connection, socket } = make()
    const session = connection.session({ chapter: 'a', codec: plainCodec, initialMarkdown: 'x', writer: true, schema: 1 })
    socket().receive(welcome)
    connection.leave()
    expect(connection.state.status).toBe('left')
    expect(session.connected).toBe(false)
    vi.advanceTimersByTime(120_000)
    expect(FakeSocket.all).toHaveLength(1)
    connection.open()
    expect(FakeSocket.all).toHaveLength(2)
  })

  it('updates the chapter of a participant and removes one that left', () => {
    const { connection, socket } = make()
    socket().receive(welcome)
    socket().receive({ type: 'placed', participantId: 'other', chapter: 'a' })
    expect(connection.state.where.other).toBe('a')
    socket().receive({ type: 'left', participant: 'other' })
    expect(connection.state.participants).toHaveLength(0)
  })
})
