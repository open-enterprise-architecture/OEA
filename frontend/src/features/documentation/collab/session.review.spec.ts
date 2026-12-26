import * as Y from 'yjs'
import { describe, expect, it } from 'vitest'
import type { TextCodec } from './codec'
import { plainCodec } from './plainCodec'
import { ChapterSession, type SessionEvent } from './session'
import { fromBase64, toBase64, type ClientMessage, type ServerMessage } from './protocol'
import { VirtualTime } from './simulation'

// Findings B1 to B8 of review 1 of us-178-document-co-editing, driven message by message against one session.

const CHAPTER = 'c1'
const EPOCH = 'e1'

interface Fixture {
  session: ChapterSession
  sent: ClientMessage[]
  events: SessionEvent[]
  time: VirtualTime
  receive(message: ServerMessage): void
}

/** A session that joined epoch `e1` with the text `initial` (the server seq is 1, its saved text covers it). */
function joined(initial = 'alpha beta', codec: TextCodec = plainCodec): Fixture {
  const sent: ClientMessage[] = []
  const events: SessionEvent[] = []
  const time = new VirtualTime()
  const session = new ChapterSession({
    chapter: CHAPTER,
    codec,
    initialMarkdown: initial,
    writer: true,
    schema: 1,
    senderId: 7,
    clock: time,
    send: (message) => sent.push(message),
    onEvent: (event) => events.push(event),
  })
  const seed = new Y.Doc()
  codec.applyMarkdown(seed, initial)
  const receive = (message: ServerMessage) => session.receive(message)
  session.connect()
  receive({
    type: 'state',
    chapter: CHAPTER,
    epoch: EPOCH,
    schema: 1,
    seq: 1,
    snapshotSeq: 0,
    snapshot: null,
    updates: [{ seq: 1, client: 1, counter: 1, data: toBase64(Y.encodeStateAsUpdate(seed)) }],
    writer: true,
    savedSeq: 1,
    savedVersion: 1,
  })
  sent.length = 0
  return { session, sent, events, time, receive }
}

function typeWord(session: ChapterSession, word: string): void {
  const paragraph = session.doc.getXmlFragment('default').get(0) as unknown as { get(index: number): { insert(at: number, text: string): void } }
  paragraph.get(0).insert(0, `${word} `)
}

const ofType = (sent: ClientMessage[], type: string) => sent.filter((message) => message.type === type)

describe('review 1, client core', () => {
  it('B1: a merge on its way is not folded into an update by a resync', () => {
    const f = joined('alpha beta')
    f.receive({ type: 'merge-request', chapter: CHAPTER, epoch: EPOCH, version: 5, base: 'alpha beta', content: 'alpha beta gamma' })
    expect(ofType(f.sent, 'merge')).toHaveLength(1)
    expect(f.session.editable).toBe(true)
    f.sent.length = 0
    // a resync after a gap: the same state again
    f.receive({ type: 'state', chapter: CHAPTER, epoch: EPOCH, schema: 1, seq: 1, snapshotSeq: 0, snapshot: null, updates: [], writer: true, savedSeq: 1, savedVersion: 1 })
    expect(ofType(f.sent, 'update')).toHaveLength(0)
    expect(f.session.text()).toBe('alpha beta')
  })

  it('B1: a merge is asked for again after the resync', () => {
    const f = joined('alpha beta')
    f.receive({ type: 'merge-request', chapter: CHAPTER, epoch: EPOCH, version: 5, base: 'alpha beta', content: 'alpha beta gamma' })
    f.receive({ type: 'state', chapter: CHAPTER, epoch: EPOCH, schema: 1, seq: 1, snapshotSeq: 0, snapshot: null, updates: [], writer: true, savedSeq: 1, savedVersion: 1 })
    f.sent.length = 0
    f.receive({ type: 'merge-request', chapter: CHAPTER, epoch: EPOCH, version: 5, base: 'alpha beta', content: 'alpha beta gamma' })
    expect(ofType(f.sent, 'merge')).toHaveLength(1)
  })

  it('B2: an acknowledgement of an update that is not pending but above the applied seq asks for the state again', () => {
    const f = joined()
    f.receive({ type: 'ack', chapter: CHAPTER, epoch: EPOCH, seq: 4, client: 7, counter: 99 })
    const enters = ofType(f.sent, 'enter')
    expect(enters).toHaveLength(1)
    expect(enters[0]).toMatchObject({ epoch: EPOCH, seq: 1 })
  })

  it('B2: an acknowledgement at or below the applied seq changes nothing', () => {
    const f = joined()
    f.receive({ type: 'ack', chapter: CHAPTER, epoch: EPOCH, seq: 1, client: 7, counter: 99 })
    expect(f.sent).toHaveLength(0)
  })

  it('B3: taking back an oversized change does not apply a merge that is not acknowledged', () => {
    const f = joined('alpha beta')
    f.receive({ type: 'merge-request', chapter: CHAPTER, epoch: EPOCH, version: 5, base: 'alpha beta', content: 'alpha beta gamma' })
    expect(ofType(f.sent, 'merge')).toHaveLength(1)
    typeWord(f.session, 'x'.repeat(600_000))
    f.time.advance(1000)
    expect(f.events.some((event) => event.type === 'oversized')).toBe(true)
    expect(f.session.text()).toBe('alpha beta')
  })

  it('B4: a saved message of another epoch does not mark text as saved', () => {
    const f = joined()
    typeWord(f.session, 'one')
    f.time.advance(200)
    f.receive({ type: 'saved', chapter: CHAPTER, epoch: 'old', version: 9, seq: 50, participant: null })
    expect(f.session.savedSeq).toBe(1)
    f.receive({ type: 'saved', chapter: CHAPTER, epoch: EPOCH, version: 2, seq: 1, participant: null })
    expect(f.session.savedVersion).toBe(2)
  })

  it('B4: the saved seq of a state of another epoch is not taken before the join', () => {
    const f = joined()
    const seed = new Y.Doc()
    plainCodec.applyMarkdown(seed, 'other text')
    f.receive({
      type: 'state', chapter: CHAPTER, epoch: 'e2', schema: 1, seq: 1, snapshotSeq: 0, snapshot: null,
      updates: [{ seq: 1, client: 3, counter: 1, data: toBase64(Y.encodeStateAsUpdate(seed)) }],
      writer: true, savedSeq: 0, savedVersion: 8,
    })
    // joined epoch e2 with its own saved seq (0), not the 1 of the old epoch
    expect(f.session.epoch).toBe('e2')
    expect(f.session.savedSeq).toBe(0)
  })

  it('B5: a text that was lost on the wire is sent again after the reconnect', () => {
    const f = joined()
    typeWord(f.session, 'one')
    f.time.advance(100)
    const update = ofType(f.sent, 'update')[0] as Extract<ClientMessage, { type: 'update' }>
    f.receive({ type: 'ack', chapter: CHAPTER, epoch: EPOCH, seq: 2, client: 7, counter: update.counter })
    f.time.advance(2500)
    expect(ofType(f.sent, 'text')).toHaveLength(1)
    f.session.disconnect()
    f.session.connect()
    f.receive({ type: 'state', chapter: CHAPTER, epoch: EPOCH, schema: 1, seq: 2, snapshotSeq: 0, snapshot: null, updates: [], writer: true, savedSeq: 1, savedVersion: 1 })
    f.time.advance(2500)
    expect(ofType(f.sent, 'text')).toHaveLength(2)
  })

  it('B6: a seed that does not fit a frame stops the join with the text kept', () => {
    const f = joined('alpha beta')
    f.session.disconnect()
    typeWord(f.session, 'mine')
    f.time.advance(1000)
    f.session.connect()
    f.sent.length = 0
    f.receive({ type: 'state', chapter: CHAPTER, epoch: 'e2', schema: 1, seq: 0, snapshotSeq: 0, snapshot: null, updates: [], writer: true, savedSeq: 0, savedVersion: 2 })
    f.receive({ type: 'seed-request', chapter: CHAPTER, version: 2, content: 'z'.repeat(800_000) })
    expect(f.events.some((event) => event.type === 'join-failed')).toBe(true)
    expect(ofType(f.sent, 'seed')).toHaveLength(0)
    expect(f.session.text()).toContain('mine')
  })

  it('B6: a refused merge is not joined again without end', () => {
    const f = joined('alpha beta')
    f.session.disconnect()
    typeWord(f.session, 'mine')
    f.time.advance(1000)
    f.session.connect()
    const other = new Y.Doc()
    plainCodec.applyMarkdown(other, 'completely different')
    const state = (epoch: string): ServerMessage => ({
      type: 'state', chapter: CHAPTER, epoch, schema: 1, seq: 1, snapshotSeq: 0, snapshot: null,
      updates: [{ seq: 1, client: 3, counter: 1, data: toBase64(Y.encodeStateAsUpdate(other)) }],
      writer: true, savedSeq: 1, savedVersion: 2,
    })
    let enters = 0
    for (let round = 0; round < 12 && !f.events.some((event) => event.type === 'join-failed'); round++) {
      f.sent.length = 0
      f.receive(state('e2'))
      const merge = ofType(f.sent, 'update')[0] as Extract<ClientMessage, { type: 'update' }> | undefined
      if (merge) f.receive({ type: 'reject', chapter: CHAPTER, epoch: 'e2', client: 7, counter: merge.counter, reason: 'state-full' })
      enters += ofType(f.sent, 'enter').length
    }
    expect(f.events.some((event) => event.type === 'join-failed')).toBe(true)
    expect(enters).toBeLessThan(12)
  })

  it('B7: a snapshot that does not fit a frame is not sent', () => {
    const f = joined('alpha beta')
    const big = new Y.Doc()
    plainCodec.applyMarkdown(big, 'z'.repeat(800_000))
    const update = Y.encodeStateAsUpdate(big)
    expect(update.length).toBeGreaterThan(784_896)
    f.receive({ type: 'update', chapter: CHAPTER, epoch: EPOCH, seq: 2, client: 3, counter: 1, data: toBase64(update) })
    f.sent.length = 0
    f.receive({ type: 'snapshot-request', chapter: CHAPTER, epoch: EPOCH })
    expect(ofType(f.sent, 'snapshot')).toHaveLength(0)
  })

  it('B7: a snapshot that fits is sent', () => {
    const f = joined('alpha beta')
    f.receive({ type: 'snapshot-request', chapter: CHAPTER, epoch: EPOCH })
    expect(ofType(f.sent, 'snapshot')).toHaveLength(1)
    expect(fromBase64((ofType(f.sent, 'snapshot')[0] as Extract<ClientMessage, { type: 'snapshot' }>).data).length).toBeLessThanOrEqual(784_896)
  })

  it('B8: base and content go through the codec, so other list marks are no change of a person', () => {
    // a codec that writes list items with a dash, as the editor does
    const dashes: TextCodec = {
      applyMarkdown: (doc, markdown) => plainCodec.applyMarkdown(doc, markdown),
      toMarkdown: (doc) => plainCodec.toMarkdown(doc).replace(/^\* /gm, '- '),
    }
    const f = joined('- a', dashes)
    f.receive({ type: 'merge-request', chapter: CHAPTER, epoch: EPOCH, version: 5, base: '* a', content: '* a\n* b' })
    const merge = ofType(f.sent, 'merge')[0] as Extract<ClientMessage, { type: 'merge' }>
    expect(merge).toBeDefined()
    const doc = new Y.Doc()
    Y.applyUpdate(doc, Y.encodeStateAsUpdate(f.session.confirmed))
    Y.applyUpdate(doc, fromBase64(merge.data))
    const text = dashes.toMarkdown(doc)
    expect(text.match(/\ba\b/g)).toHaveLength(1)
    expect(text.match(/\bb\b/g)).toHaveLength(1)
  })

  it('B8: table padding of the server text is no change of a person', () => {
    const padded: TextCodec = {
      applyMarkdown: (doc, markdown) => plainCodec.applyMarkdown(doc, markdown),
      toMarkdown: (doc) => plainCodec.toMarkdown(doc).replace(/\|\s+/g, '| ').replace(/\s+\|/g, ' |'),
    }
    const f = joined('| a | b |', padded)
    f.receive({ type: 'merge-request', chapter: CHAPTER, epoch: EPOCH, version: 5, base: '|  a  |  b  |', content: '|  a  |  b  |\n|  c  |  d  |' })
    const merge = ofType(f.sent, 'merge')[0] as Extract<ClientMessage, { type: 'merge' }>
    const doc = new Y.Doc()
    Y.applyUpdate(doc, Y.encodeStateAsUpdate(f.session.confirmed))
    Y.applyUpdate(doc, fromBase64(merge.data))
    const text = padded.toMarkdown(doc)
    expect(text.match(/\ba\b/g)).toHaveLength(1)
    expect(text.match(/\bc\b/g)).toHaveLength(1)
  })
})
