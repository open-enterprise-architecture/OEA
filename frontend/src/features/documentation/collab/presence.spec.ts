import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import * as Y from 'yjs'
import { DocumentConnection, type SocketLike } from './connection'
import { awarenessId, chapterPresence, CURSOR_PER_SECOND, decodePosition, encodePosition } from './presence'
import { toBase64 } from './protocol'

// spec repository/documentation-collaboration "Cursors and selections" (design D8 of us-178-document-co-editing)
class Socket implements SocketLike {
  readyState = 1

  sent: Array<Record<string, unknown>> = []

  onopen: SocketLike['onopen'] = null

  onmessage: SocketLike['onmessage'] = null

  onclose: SocketLike['onclose'] = null

  onerror: SocketLike['onerror'] = null

  send(data: string) {
    this.sent.push(JSON.parse(data))
  }

  close() {}

  say(message: unknown) {
    this.onmessage?.({ data: JSON.stringify(message) })
  }
}

const person = (id: string, writer: boolean) => ({ participantId: id, personId: 5, displayName: id, colour: 1, writer, chapter: 'c1' })

function setup() {
  const socket = new Socket()
  const connection = new DocumentConnection({ path: '/x', location: { protocol: 'http:', host: 'h' }, createSocket: () => socket })
  connection.open()
  socket.say({ type: 'welcome', participantId: 'me', participants: [person('me', true), person('wolf', true), person('rita', false)] })
  const doc = new Y.Doc()
  const text = doc.getXmlFragment('default')
  const presence = chapterPresence({ doc, chapter: 'c1', connection, self: () => ({ name: 'Me', colour: 0 }) })
  const position = (index: number) => toBase64(Y.encodeRelativePosition(Y.createRelativePositionFromTypeIndex(text, index)))
  return { socket, connection, doc, presence, position }
}

beforeEach(() => vi.useFakeTimers())
afterEach(() => vi.useRealTimers())

describe('the cursors of the others', () => {
  it('shows the cursor of a writer with its name and colour', () => {
    const { socket, presence, position } = setup()
    socket.say({ type: 'cursor', chapter: 'c1', participantId: 'wolf', anchor: position(0), head: position(0) })
    const state = presence.awareness.states.get(awarenessId('wolf')) as { user: { name: string; color: string; colour: number }; cursor: unknown }
    expect(state.user.name).toBe('wolf')
    expect(state.user).toMatchObject({ color: '#000000', colour: 1 })
    expect(state.cursor).toBeDefined()
  })

  it('shows no text cursor of a reader, and none of another chapter', () => {
    const { socket, presence, position } = setup()
    socket.say({ type: 'cursor', chapter: 'c1', participantId: 'rita', anchor: position(0), head: position(0) })
    socket.say({ type: 'cursor', chapter: 'c2', participantId: 'wolf', anchor: position(0), head: position(0) })
    expect(presence.awareness.states.has(awarenessId('rita'))).toBe(false)
    expect(presence.awareness.states.has(awarenessId('wolf'))).toBe(false)
  })

  it('removes the cursor of a person who left and ignores a position that cannot be read', () => {
    const { socket, presence, position } = setup()
    socket.say({ type: 'cursor', chapter: 'c1', participantId: 'wolf', anchor: position(0), head: position(0) })
    socket.say({ type: 'cursor', chapter: 'c1', participantId: 'wolf', anchor: '!!!', head: position(0) })
    expect(presence.awareness.states.has(awarenessId('wolf'))).toBe(false)
    socket.say({ type: 'cursor', chapter: 'c1', participantId: 'wolf', anchor: position(0), head: position(0) })
    socket.say({ type: 'left', participant: 'wolf' })
    expect(presence.awareness.states.has(awarenessId('wolf'))).toBe(false)
  })

  it('sends the own cursor at most ten times a second and never sends awareness', () => {
    const { socket, presence, doc } = setup()
    const text = doc.getXmlFragment('default')
    const set = (index: number) => {
      const position = Y.createRelativePositionFromTypeIndex(text, index)
      presence.awareness.setLocalStateField('cursor', { anchor: Y.relativePositionToJSON(position), head: Y.relativePositionToJSON(position) })
    }
    for (let step = 0; step < 25; step++) {
      set(0)
      vi.advanceTimersByTime(20)
    }
    vi.advanceTimersByTime(200)
    const cursors = socket.sent.filter((message) => message.type === 'cursor')
    // 25 changes in 500 ms: one every 100 ms at most
    expect(cursors.length).toBeLessThanOrEqual(Math.ceil(0.5 * CURSOR_PER_SECOND) + 1)
    expect(cursors.length).toBeGreaterThan(0)
    expect(socket.sent.every((message) => message.type === 'cursor')).toBe(true)
  })

  it('accepts a position of exactly 256 bytes and refuses 257', () => {
    const named = (length: number) => Y.createRelativePositionFromJSON({ type: null, tname: 'x'.repeat(length), item: null, assoc: 0 })
    const size = (length: number) => Y.encodeRelativePosition(named(length)).length
    // a name of n characters takes n + 3 bytes; find the one that fills 256 exactly
    let length = 1
    while (size(length) < 256) length++
    expect(size(length)).toBe(256)
    expect(encodePosition(named(length))).toBeDefined()
    expect(size(length + 1)).toBe(257)
    expect(encodePosition(named(length + 1))).toBeUndefined()
  })

  it('does not read what is not a position', () => {
    expect(decodePosition('')).toBeUndefined()
    expect(decodePosition(null)).toBeUndefined()
    expect(decodePosition('@@@@')).toBeUndefined()
  })
})
