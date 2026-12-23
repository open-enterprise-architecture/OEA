import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { BACKOFF_SECONDS, FULL_RETRY_SECONDS, openPresence, persons, socketUrl, type PresenceParticipant, type SocketLike } from './presenceClient'

class FakeSocket implements SocketLike {
  readyState = 1
  sent: string[] = []
  closed?: number
  onopen: SocketLike['onopen'] = null
  onmessage: SocketLike['onmessage'] = null
  onclose: SocketLike['onclose'] = null
  onerror: SocketLike['onerror'] = null
  readonly url: string
  readonly protocols: string[]
  constructor(url: string, protocols: string[]) {
    this.url = url
    this.protocols = protocols
  }
  send(data: string) {
    this.sent.push(data)
  }
  close(code?: number) {
    this.closed = code
  }
  say(message: unknown) {
    this.onmessage?.({ data: JSON.stringify(message) })
  }
  drop(code: number) {
    this.onclose?.({ code, reason: '' })
  }
}

function person(id: string, personId: number | null, name: string, colour = 0): PresenceParticipant {
  return { participantId: id, personId, displayName: name, colour, focus: null }
}

describe('presence client', () => {
  let sockets: FakeSocket[]
  const create = (url: string, protocols: string[]) => {
    const socket = new FakeSocket(url, protocols)
    sockets.push(socket)
    return socket
  }
  const open = (path = '/entities/5/presence') => openPresence({ path, createSocket: create, location: { protocol: 'https:', host: 'oea.test' } })

  beforeEach(() => {
    vi.useFakeTimers()
    sockets = []
  })
  afterEach(() => vi.useRealTimers())

  it('opens the socket of the object with the subprotocol on the own host', () => {
    open()
    expect(sockets[0].url).toBe('wss://oea.test/api/v1/entities/5/presence')
    expect(sockets[0].protocols).toEqual(['oea.presence.v1'])
    expect(socketUrl('/catalogs/x/presence', { protocol: 'http:', host: 'h' })).toBe('ws://h/api/v1/catalogs/x/presence')
  })

  it('follows welcome, joined, focus and left', () => {
    const connection = open()
    sockets[0].say({ type: 'welcome', self: person('a', 1, 'Kurt'), participants: [person('b', 2, 'Anna')] })
    expect(connection.state.status).toBe('live')
    expect(connection.state.participants.map((p) => p.displayName)).toEqual(['Kurt', 'Anna'])
    sockets[0].say({ type: 'joined', participant: person('c', 3, 'Franz') })
    sockets[0].say({ type: 'joined', participant: person('c', 3, 'Franz') })
    expect(connection.state.participants).toHaveLength(3)
    sockets[0].say({ type: 'focus', participantId: 'b', field: 'name' })
    expect(connection.state.participants.find((p) => p.participantId === 'b')?.focus).toBe('name')
    sockets[0].say({ type: 'focus', participantId: 'b', field: null })
    expect(connection.state.participants.find((p) => p.participantId === 'b')?.focus).toBeNull()
    sockets[0].say({ type: 'left', participantId: 'c' })
    expect(connection.state.participants).toHaveLength(2)
    sockets[0].say({ type: 'unknown' })
    expect(connection.state.participants).toHaveLength(2)
  })

  it('shows one entry per person for several tabs', () => {
    const list = persons([person('a', 1, 'Kurt', 3), person('b', 2, 'Anna', 4), person('c', 2, 'Anna', 4), person('d', null, 'admin', 5)], 'a')
    expect(list.map((p) => p.displayName)).toEqual(['Kurt', 'Anna', 'admin'])
    expect(list[0].self).toBe(true)
    expect(list[1].self).toBe(false)
  })

  it.each(BACKOFF_SECONDS.map((seconds, index) => [index, seconds]))('reconnects after the wait %i of %is', (index, seconds) => {
    const connection = open()
    for (let i = 0; i < index; i++) {
      sockets[sockets.length - 1].drop(1006)
      vi.advanceTimersByTime(BACKOFF_SECONDS[i] * 1000)
    }
    const before = sockets.length
    sockets[sockets.length - 1].drop(1006)
    expect(connection.state.status).toBe('reconnecting')
    vi.advanceTimersByTime(seconds * 1000 - 1)
    expect(sockets).toHaveLength(before)
    vi.advanceTimersByTime(1)
    expect(sockets).toHaveLength(before + 1)
  })

  it('repeats the last wait of 30 s', () => {
    open()
    for (let i = 0; i < BACKOFF_SECONDS.length + 2; i++) {
      sockets[sockets.length - 1].drop(1006)
      vi.advanceTimersByTime(30_000)
    }
    const count = sockets.length
    sockets[count - 1].drop(1006)
    vi.advanceTimersByTime(29_999)
    expect(sockets).toHaveLength(count)
    vi.advanceTimersByTime(1)
    expect(sockets).toHaveLength(count + 1)
  })

  it('starts again with 1 s after a welcome', () => {
    const connection = open()
    sockets[0].drop(1006)
    vi.advanceTimersByTime(1000)
    sockets[1].drop(1006)
    vi.advanceTimersByTime(2000)
    sockets[2].say({ type: 'welcome', self: person('a', 1, 'Kurt'), participants: [] })
    sockets[2].drop(1006)
    expect(connection.state.participants).toEqual([])
    vi.advanceTimersByTime(1000)
    expect(sockets).toHaveLength(4)
  })

  it.each([4401, 4403, 4404])('stops on %i', (code) => {
    const connection = open()
    sockets[0].say({ type: 'welcome', self: person('a', 1, 'Kurt'), participants: [person('b', 2, 'Anna')] })
    sockets[0].drop(code)
    expect(connection.state.status).toBe('ended')
    expect(connection.state.participants).toEqual([])
    vi.advanceTimersByTime(120_000)
    expect(sockets).toHaveLength(1)
  })

  it('tries again after 30 s when the object is full', () => {
    const connection = open()
    sockets[0].drop(1013)
    expect(connection.state.status).toBe('full')
    vi.advanceTimersByTime(FULL_RETRY_SECONDS * 1000 - 1)
    expect(sockets).toHaveLength(1)
    vi.advanceTimersByTime(1)
    expect(sockets).toHaveLength(2)
  })

  it('has no stale participants after a reconnect and ignores a late message of the old socket', () => {
    const connection = open()
    sockets[0].say({ type: 'welcome', self: person('a', 1, 'Kurt'), participants: [person('b', 2, 'Anna')] })
    sockets[0].drop(1006)
    expect(connection.state.participants).toEqual([])
    sockets[0].say({ type: 'joined', participant: person('z', 9, 'Ghost') })
    expect(connection.state.participants).toEqual([])
    vi.advanceTimersByTime(1000)
    sockets[1].say({ type: 'welcome', self: person('a2', 1, 'Kurt'), participants: [] })
    expect(connection.state.participants.map((p) => p.participantId)).toEqual(['a2'])
  })

  it('tells a focus set before the welcome after it, and again after a reconnect, but not one that was left', () => {
    const connection = open()
    connection.focus('name')
    sockets[0].say({ type: 'welcome', self: person('a', 1, 'Kurt'), participants: [] })
    expect(sockets[0].sent.map((text) => JSON.parse(text))).toEqual([{ type: 'focus', field: 'name' }])
    sockets[0].drop(1006)
    vi.advanceTimersByTime(1000)
    sockets[1].say({ type: 'welcome', self: person('a2', 1, 'Kurt'), participants: [] })
    expect(sockets[1].sent.map((text) => JSON.parse(text))).toEqual([{ type: 'focus', field: 'name' }])
    connection.focus(null)
    sockets[1].drop(1006)
    vi.advanceTimersByTime(1000)
    sockets[2].say({ type: 'welcome', self: person('a3', 1, 'Kurt'), participants: [] })
    expect(sockets[2].sent).toEqual([])
  })

  it('sends focus only while live and records the own focus', () => {
    const connection = open()
    connection.focus('name')
    expect(sockets[0].sent).toEqual([])
    sockets[0].say({ type: 'welcome', self: person('a', 1, 'Kurt'), participants: [] })
    connection.focus('name')
    expect(JSON.parse(sockets[0].sent.at(-1)!)).toEqual({ type: 'focus', field: 'name' })
  })

  it('does not reconnect after close, not even from a timer that was set', () => {
    const connection = open()
    sockets[0].drop(1006)
    connection.close()
    vi.advanceTimersByTime(60_000)
    expect(sockets).toHaveLength(1)
  })

  it('closes the socket on close and leaves nothing behind', () => {
    const connection = open()
    sockets[0].say({ type: 'welcome', self: person('a', 1, 'Kurt'), participants: [] })
    connection.close()
    expect(sockets[0].closed).toBe(1000)
    sockets[0].say({ type: 'joined', participant: person('b', 2, 'Anna') })
    expect(connection.state.participants).toEqual([])
  })
})
