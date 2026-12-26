import * as Y from 'yjs'
import { describe, expect, it } from 'vitest'
import { plainCodec } from './plainCodec'
import { toBase64 } from './protocol'
import { ChapterSession, type SessionSnapshot } from './session'
import { World, type SimClient } from './simulation'

// A session restored from the snapshot of a former one (design D1 and D3 of us-179-offline-document-text, task 1.1), against the
// simulated server of the other session specs.

const CHAPTER = 'c1'
const TEXT = 'alpha beta gamma'

function setup(seed = 11) {
  const world = new World({ seed, delay: [10, 30], server: { compactAfter: 500 } })
  world.server.chapterOf(CHAPTER).content = TEXT
  return world
}

const md = (client: SimClient) => plainCodec.toMarkdown(client.session.doc)
const count = (text: string, word: string) => text.split(/\s+/).filter((candidate) => candidate === word).length

/** Types a word at the start of the first paragraph (every word ends with a space). */
function type(client: SimClient, word: string): void {
  const paragraph = client.session.doc.getXmlFragment('default').get(0) as unknown as { get(index: number): { insert(at: number, text: string): void } }
  paragraph.get(0).insert(0, `${word} `)
}

/** What a device holds: the snapshot as JSON, read back. */
function kept(client: SimClient): SessionSnapshot {
  return JSON.parse(JSON.stringify(client.session.snapshot())) as SessionSnapshot
}

function twoClients(world: World) {
  const a = world.client('a', CHAPTER, TEXT)
  const b = world.client('b', CHAPTER, TEXT)
  a.connect()
  b.connect()
  world.settle(5000)
  return { a, b }
}

function everywhereOnce(world: World, clients: SimClient[], words: string[]) {
  world.settle()
  for (const client of clients) {
    expect(md(client), client.name).toBe(md(clients[0]!))
    for (const word of words) expect(count(md(client), word), `${client.name}: ${word}`).toBe(1)
  }
  expect(world.server.chapterOf(CHAPTER).content).toBe(md(clients[0]!))
}

describe('a restored session', () => {
  it('has a new sender ID, counters from 1 and new Yjs client IDs', () => {
    const world = setup()
    const { a } = twoClients(world)
    a.drop()
    type(a, 'one')
    const snapshot = kept(a)
    const former = { sender: a.session.senderId, client: a.session.doc.clientID, confirmed: a.session.confirmed.clientID }
    a.restoreFrom(snapshot)
    expect(a.session.senderId).not.toBe(former.sender)
    expect(a.session.doc.clientID).not.toBe(former.client)
    expect(a.session.confirmed.clientID).not.toBe(former.confirmed)
    expect(a.session.doc.clientID).not.toBe(a.session.confirmed.clientID === former.client ? -1 : former.client)
    // the update of the former sender keeps its number, what the doc held beyond it is one update of the new sender with counter 1
    const again = a.session.snapshot()
    expect(again.pending.map((entry) => entry.sender)).toEqual(snapshot.pending.map((entry) => entry.sender))
    expect(md(a)).toContain('one')
  })

  it('rejects a snapshot of another schema and a sender that is not new', () => {
    const world = setup()
    const { a } = twoClients(world)
    a.drop()
    type(a, 'one')
    const snapshot = kept(a)
    const options = { chapter: CHAPTER, codec: plainCodec, send: () => undefined, writer: true, schema: 1 }
    expect(() => ChapterSession.restore({ ...options, schema: 2, senderId: 99 }, snapshot)).toThrow(RangeError)
    expect(() => ChapterSession.restore({ ...options, senderId: a.session.senderId }, snapshot)).toThrow(RangeError)
    expect(ChapterSession.restore({ ...options, senderId: 99 }, snapshot).epoch).toBe(snapshot.epoch)
  })

  it('same epoch: the words typed without a connection reach everybody once', () => {
    const world = setup()
    const { a, b } = twoClients(world)
    type(a, 'one')
    a.drop()
    type(a, 'two')
    type(b, 'three')
    world.time.advance(300)
    const snapshot = kept(a)
    expect(snapshot.epoch).not.toBeNull()
    a.restoreFrom(snapshot)
    expect(md(a)).toContain('two')
    a.connect()
    everywhereOnce(world, [a, b], ['one', 'two', 'three'])
  })

  it('other epoch: everybody had left, the text is merged into the saved one', () => {
    const world = setup()
    const { a, b } = twoClients(world)
    type(a, 'one')
    world.time.advance(1500)
    a.drop()
    type(a, 'two')
    type(b, 'three')
    world.settle()
    b.leaveChapter()
    b.drop()
    world.time.advance(1000)
    expect(world.server.states.has(CHAPTER)).toBe(false)
    a.restoreFrom(kept(a))
    a.connect()
    world.settle()
    for (const word of ['one', 'two', 'three']) expect(count(md(a), word), word).toBe(1)
    expect(world.server.chapterOf(CHAPTER).content).toBe(md(a))
  })

  it('never joined: the text of a page that had no connection is merged', () => {
    const world = setup()
    const b = world.client('b', CHAPTER, TEXT)
    b.connect()
    world.settle(5000)
    const a = world.client('a', CHAPTER, TEXT)
    type(a, 'one')
    const snapshot = kept(a)
    expect(snapshot.epoch).toBeNull()
    expect(snapshot.detached).toBe(true)
    a.restoreFrom(snapshot)
    expect(a.session.unsaved).toBe(true)
    expect(a.session.saved).toBe(false)
    type(b, 'two')
    a.connect()
    everywhereOnce(world, [a, b], ['one', 'two'])
    expect(a.session.saved).toBe(true)
  })

  it('a page that never joined and wrote nothing restores as unchanged and saved', () => {
    const world = setup()
    const a = world.client('a', CHAPTER, TEXT)
    const snapshot = kept(a)
    expect(snapshot.detached).toBe(false)
    a.restoreFrom(snapshot)
    expect(a.session.unsaved).toBe(false)
    expect(a.session.saved).toBe(true)
  })

  it('forced after a rejection: the next join merges', () => {
    const world = setup()
    const { a, b } = twoClients(world)
    a.drop()
    type(a, 'one')
    world.time.advance(300)
    const counter = a.session.snapshot().pending[0]!.counter
    a.session.receive({ type: 'reject', chapter: CHAPTER, epoch: a.session.epoch!, client: a.session.senderId, counter, reason: 'stale-epoch' })
    type(a, 'two')
    const snapshot = kept(a)
    expect(snapshot.forced).toBe(true)
    type(b, 'three')
    a.restoreFrom(snapshot)
    expect(a.session.saved).toBe(false)
    a.connect()
    everywhereOnce(world, [a, b], ['one', 'two', 'three'])
  })

  it('a snapshot while joining records forced and merges again', () => {
    const world = setup()
    const { a, b } = twoClients(world)
    type(a, 'one')
    world.settle()
    a.drop()
    b.leaveChapter()
    b.drop()
    world.time.advance(1000)
    expect(world.server.states.has(CHAPTER)).toBe(false)
    type(a, 'two')
    // the new epoch has no text yet: the join waits for the seed
    a.connect()
    for (let step = 0; step < 400 && !(a.session.connected && !a.session.joined); step++) world.time.advance(2)
    expect(a.session.joined).toBe(false)
    const snapshot = kept(a)
    expect(snapshot.forced).toBe(true)
    a.restoreFrom(snapshot)
    expect(a.session.saved).toBe(false)
    a.connect()
    const c = world.client('c', CHAPTER, TEXT)
    type(c, 'three')
    c.connect()
    everywhereOnce(world, [a, c], ['one', 'two', 'three'])
  })

  it('a merge that the server did not acknowledge is merged again, once', () => {
    const world = setup()
    const { a, b } = twoClients(world)
    type(a, 'one')
    world.settle()
    a.drop()
    b.leaveChapter()
    b.drop()
    world.time.advance(1000)
    type(a, 'two')
    // another person starts the new epoch with a text of their own
    const c = world.client('c', CHAPTER, TEXT)
    c.connect()
    world.settle(5000)
    type(c, 'three')
    world.time.advance(300)
    a.connect()
    // a joins the new epoch and sends its merge; the connection breaks before it is acknowledged
    let snapshot: SessionSnapshot | undefined
    for (let step = 0; step < 600 && snapshot === undefined; step++) {
      world.time.advance(1)
      if (a.session.joined && !a.session.editable) snapshot = kept(a)
    }
    expect(snapshot, 'the merge was waiting for its acknowledgement at some moment').toBeDefined()
    expect(snapshot!.pending).toHaveLength(1)
    expect(snapshot!.forced).toBe(false)
    a.restoreFrom(snapshot!)
    // the merge is a pending update of the former sender; the session is not read-only for it
    expect(a.session.editable).toBe(true)
    a.connect()
    everywhereOnce(world, [a, c], ['one', 'two', 'three'])
  })

  it('an acknowledgement lost before the snapshot: the word is in the chapter once', () => {
    const world = setup()
    const { a, b } = twoClients(world)
    type(a, 'one')
    // the update reaches the server, the acknowledgement is on its way when the connection breaks
    world.time.advance(100 + 15)
    a.drop()
    const snapshot = kept(a)
    expect(snapshot.pending.length).toBe(1)
    a.restoreFrom(snapshot)
    a.connect()
    everywhereOnce(world, [a, b], ['one'])
    expect(a.session.saved).toBe(true)
  })

  it('an acknowledgement lost, and the epoch changed meanwhile: once', () => {
    const world = setup()
    const { a, b } = twoClients(world)
    type(a, 'one')
    world.time.advance(100 + 15)
    a.drop()
    const snapshot = kept(a)
    b.drop()
    world.time.advance(6000)
    world.server.restart()
    b.restoreFrom(kept(b))
    b.connect()
    a.restoreFrom(snapshot)
    a.connect()
    everywhereOnce(world, [a, b], ['one'])
  })

  it('an update sent after the last snapshot reaches the chapter once', () => {
    const world = setup()
    const { a, b } = twoClients(world)
    type(a, 'one')
    world.time.advance(1500)
    const snapshot = kept(a)
    // after the snapshot a writes on, the server takes it, then the page is closed
    type(a, 'two')
    world.time.advance(400)
    a.drop()
    a.restoreFrom(snapshot)
    a.connect()
    // the words after the snapshot are in the chapter once (the server holds them), those before are not doubled
    world.settle()
    expect(count(md(a), 'one')).toBe(1)
    expect(count(md(a), 'two')).toBe(1)
    expect(md(a)).toBe(md(b))
    expect(world.server.chapterOf(CHAPTER).content).toBe(md(a))
  })

  it('one pending update of the former sender followed by a new one: neither is taken for a repeat', () => {
    const world = setup()
    const { a, b } = twoClients(world)
    // the former sender used counters up to 3 and the server knows them
    for (const word of ['x1', 'x2', 'x3']) {
      type(a, word)
      world.time.advance(400)
    }
    world.settle()
    expect(a.session.saved).toBe(true)
    // one more update that never reaches the server
    a.drop()
    type(a, 'one')
    world.time.advance(300)
    const snapshot = kept(a)
    expect(snapshot.pending).toHaveLength(1)
    const formerCounter = snapshot.pending[0]!.counter
    expect(formerCounter).toBeGreaterThan(1)
    a.restoreFrom(snapshot)
    // the new sender writes a new update before the catch-up
    a.connect()
    type(a, 'two')
    world.time.advance(150)
    // nothing was sent under the old sender
    const sent = world.server.states.get(CHAPTER)!.rows
    expect(sent.some((row) => row.client === snapshot.pending[0]!.sender && row.counter === formerCounter)).toBe(false)
    everywhereOnce(world, [a, b], ['one', 'two', 'x1', 'x2', 'x3'])
    // the server stored both under the new sender
    const rows = world.server.states.get(CHAPTER)?.rows ?? []
    expect(rows.filter((row) => row.client === a.session.senderId).length).toBeGreaterThan(0)
  })

  it('a pending update of a former sender is sent as one update of the new sender, also when it is the only one', () => {
    const world = setup()
    const { a, b } = twoClients(world)
    for (const word of ['x1', 'x2', 'x3']) {
      type(a, word)
      world.time.advance(400)
    }
    world.settle()
    a.drop()
    type(a, 'one')
    world.time.advance(300)
    const snapshot = kept(a)
    const former = snapshot.pending[0]!
    a.restoreFrom(snapshot)
    const sentMessages: Array<{ client: number; counter: number }> = []
    const original = a.session
    expect(original.snapshot().pending[0]!.sender).toBe(former.sender)
    a.connect()
    world.settle()
    for (const row of world.server.states.get(CHAPTER)?.rows ?? []) sentMessages.push({ client: row.client, counter: row.counter })
    expect(sentMessages.filter((row) => row.client === former.sender && row.counter === former.counter)).toHaveLength(0)
    expect(count(md(b), 'one')).toBe(1)
  })

  it('confirmed but not saved: the restored session hands the text in and nothing is deleted before', () => {
    const world = setup()
    const { a, b } = twoClients(world)
    type(a, 'one')
    // the server confirmed the update, the text was not handed in yet, the connection breaks
    world.time.advance(300)
    expect(a.session.snapshot().pending).toHaveLength(0)
    expect(a.session.unsaved).toBe(true)
    expect(a.session.saved).toBe(false)
    a.drop()
    const snapshot = kept(a)
    expect(snapshot.ownSeq).toBeGreaterThan(snapshot.savedSeq)
    a.restoreFrom(snapshot)
    expect(a.session.unsaved).toBe(true)
    expect(a.session.saved).toBe(false)
    a.connect()
    world.time.advance(10)
    expect(a.session.saved).toBe(false)
    everywhereOnce(world, [a, b], ['one'])
    expect(a.session.saved).toBe(true)
    expect(world.server.saves.length).toBeGreaterThan(0)
  })

  it('a snapshot flushes the batch of the changes into a pending update', () => {
    const world = setup()
    const { a } = twoClients(world)
    a.drop()
    type(a, 'one')
    // within the 100 ms of the batch
    const snapshot = a.session.snapshot()
    expect(snapshot.pending).toHaveLength(1)
    expect(plainCodec.toMarkdown(restored(snapshot).doc)).toContain('one')
  })

  it('changes of the document outside the confirmed copy and the pending updates become a pending update of the new sender', () => {
    const world = setup()
    const { a } = twoClients(world)
    a.drop()
    // the reject discards the pending updates, the text stays in the editor
    type(a, 'one')
    world.time.advance(300)
    a.session.receive({ type: 'reject', chapter: CHAPTER, epoch: a.session.epoch!, client: a.session.senderId, counter: a.session.snapshot().pending[0]!.counter, reason: 'refused' })
    expect(a.session.snapshot().pending).toHaveLength(0)
    const snapshot = kept(a)
    const session = restored(snapshot)
    expect(session.snapshot().pending).toHaveLength(1)
    expect(session.snapshot().pending[0]!.sender).toBe(session.senderId)
    expect(session.snapshot().pending[0]!.counter).toBe(1)
    expect(session.unsaved).toBe(true)
  })

  it('a snapshot of a settled session restores as saved', () => {
    const world = setup()
    const { a, b } = twoClients(world)
    type(a, 'one')
    world.settle()
    expect(a.session.saved).toBe(true)
    const snapshot = kept(a)
    a.restoreFrom(snapshot)
    expect(a.session.unsaved).toBe(false)
    expect(a.session.saved).toBe(true)
    a.connect()
    everywhereOnce(world, [a, b], ['one'])
  })

  it('the Yjs documents of the snapshot hold the same text as the session', () => {
    const world = setup()
    const { a } = twoClients(world)
    a.drop()
    type(a, 'one')
    const session = restored(kept(a))
    expect(plainCodec.toMarkdown(session.doc)).toBe(md(a))
    expect(plainCodec.toMarkdown(session.confirmed)).toBe(plainCodec.toMarkdown(a.session.confirmed))
    expect(Y.encodeStateVector(session.doc).length).toBeGreaterThan(0)
  })
})

/** A restored session driven by hand: the messages it sends are collected, the server's are fed in. */
function driven(snapshot: SessionSnapshot, senderId = 4242) {
  const sent: Array<Record<string, unknown>> = []
  const session = ChapterSession.restore({ chapter: CHAPTER, codec: plainCodec, send: (message) => sent.push(message as unknown as Record<string, unknown>), writer: true, schema: 1, senderId }, snapshot)
  return { session, sent, updates: () => sent.filter((message) => message.type === 'update') }
}

function stateOf(session: ChapterSession, updates: Array<{ seq: number; client: number; counter: number; data: string }>) {
  return { type: 'state' as const, chapter: CHAPTER, epoch: session.epoch!, schema: 1, seq: updates.at(-1)?.seq ?? session.applied, snapshotSeq: 0, snapshot: null, updates, writer: true, savedSeq: 0, savedVersion: 1 }
}

/** The snapshot of a session that held one update of the former sender 7 with counter 4 that the server may know. */
function formerSnapshot() {
  const world = setup()
  const { a } = twoClients(world)
  a.drop()
  type(a, 'one')
  world.time.advance(300)
  const snapshot = kept(a)
  snapshot.pending = snapshot.pending.map((entry) => ({ ...entry, sender: 7, counter: 4 }))
  return { snapshot, base: a.session.applied }
}

function restored(snapshot: SessionSnapshot): ChapterSession {
  return ChapterSession.restore({ chapter: CHAPTER, codec: plainCodec, send: () => undefined, writer: true, schema: 1, senderId: 4242 }, snapshot)
}

describe('sender and counter of a restored session', () => {
  it('sends a pending update of a former sender as one update of the new sender, counter 1, after the catch-up', () => {
    const { snapshot } = formerSnapshot()
    const { session, updates } = driven(snapshot)
    session.connect()
    // a connection that is there but not caught up sends nothing of the former sender
    expect(updates()).toHaveLength(0)
    // the server holds a later update of sender 7 (counter 6) that does not contain the pending one
    session.receive(stateOf(session, [{ seq: session.applied + 1, client: 7, counter: 6, data: toBase64(Y.encodeStateAsUpdate(new Y.Doc())) }]))
    expect(updates()).toHaveLength(1)
    expect(updates()[0]).toMatchObject({ client: 4242, counter: 1 })
    expect(session.unsaved).toBe(true)
  })

  it('an acknowledgement of the former sender with the same counter does not drop the update of the new sender', () => {
    const { snapshot } = formerSnapshot()
    const { session, updates } = driven(snapshot)
    session.connect()
    session.receive(stateOf(session, []))
    expect(updates()).toHaveLength(1)
    const epoch = session.epoch!
    session.receive({ type: 'ack', chapter: CHAPTER, epoch, seq: session.applied + 1, client: 7, counter: 1 })
    expect(session.unsaved).toBe(true)
    expect(session.snapshot().pending).toHaveLength(1)
    session.receive({ type: 'ack', chapter: CHAPTER, epoch, seq: session.applied + 1, client: 4242, counter: 1 })
    expect(session.snapshot().pending).toHaveLength(0)
  })

  it('a rejection of the former sender with the same counter does not discard the pending updates', () => {
    const { snapshot } = formerSnapshot()
    const { session, updates } = driven(snapshot)
    session.connect()
    session.receive(stateOf(session, []))
    expect(updates()).toHaveLength(1)
    session.receive({ type: 'reject', chapter: CHAPTER, epoch: session.epoch!, client: 7, counter: 1, reason: 'stale-epoch' })
    expect(session.snapshot().pending).toHaveLength(1)
    expect(session.snapshot().forced).toBe(false)
    session.receive({ type: 'reject', chapter: CHAPTER, epoch: session.epoch!, client: 4242, counter: 1, reason: 'stale-epoch' })
    expect(session.snapshot().pending).toHaveLength(0)
    expect(session.snapshot().forced).toBe(true)
  })

  it('an update of the server under the former sender and counter drops the pending update of that sender, and one with another counter does not', () => {
    const { snapshot } = formerSnapshot()
    const pending = snapshot.pending[0]!
    const { session } = driven(snapshot)
    session.connect()
    const other = session.applied + 1
    session.receive(stateOf(session, [{ seq: other, client: 7, counter: 5, data: pending.data }]))
    // not the pending update (counter 4): it stays, as a pending update of the new sender
    expect(session.snapshot().pending).toHaveLength(1)
    expect(session.snapshot().pending[0]!.sender).toBe(4242)
    const second = driven(snapshot)
    second.session.connect()
    second.session.receive(stateOf(second.session, [{ seq: second.session.applied + 1, client: 7, counter: 4, data: pending.data }]))
    expect(second.session.snapshot().pending).toHaveLength(0)
    expect(second.session.unsaved).toBe(true)
    expect(second.updates()).toHaveLength(0)
  })
})
