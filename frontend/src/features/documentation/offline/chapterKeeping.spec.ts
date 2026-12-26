import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { sharedCodec } from '../state/sharedCodec'
import { SimClient } from '../collab/simulation'
import { SCHEMA_NUMBER } from '../collab/protocol'
import { createChapterKeeping, type ChapterKeeping, type KeepRename, type KeepTarget } from './chapterKeeping'
import { createDocumentKeeper, MAX_RECORDS, WRITE_INTERVAL_MS } from './documentKeeper'
import { chapterOf, createHarness, ENTITY_DOCUMENT, PERSON, type Harness } from '../../../test/documentOfflineHarness'
import type { KeptSession } from './keptContent'

// spec documentation-co-editing "Keeping the open chapter" and "Resuming a kept chapter" (US-179, design D1, D3 and D6 of us-179-offline-document-text,
// tasks 2.1 and 2.2): the decisions of the page, on a session of the simulated server and the keeper on virtual time.

let h: Harness
let client: SimClient
let keeping: ChapterKeeping
let live = false
let hiddenNow = false
let renameNow: KeepRename | undefined
let taken = 0
let handedOver = 0
let stopListening: (() => void) | undefined

const target = (chapter = chapterOf(1)): KeepTarget => ({ chapterId: chapter, document: ENTITY_DOCUMENT, schema: SCHEMA_NUMBER, names: () => ({ document: 'Arc42', chapter: 'Goals', subject: 'CRM' }) })

function newKeeping(): ChapterKeeping {
  return createChapterKeeping({ keeper: () => h.keeper, live: () => live, rename: () => renameNow, hidden: () => hiddenNow, clock: h.time, taken: () => void taken++, handOver: () => void handedOver++ })
}

/** A page: a session of the chapter, offline unless `live`, watched by the keeping. */
async function openPage(markdown = 'Alpha') {
  h.world.server.chapters.set(chapterOf(1), { content: markdown, version: 1 })
  client = h.world.client('me', chapterOf(1), markdown)
  // the page claims the record of the chapter first, also when there is none
  await keeping.claim(target(), { title: 'Goals', alias: null })
  keeping.attach(client.session)
  return client
}

const type = (text: string) => {
  sharedCodec().applyMarkdown(client.session.doc, text)
  keeping.evaluate()
}

/** Waits in real time, the virtual time standing still, until the write of the keeping has ended. */
const wrote = async () => {
  for (let index = 0; index < 400 && keeping.state.kept === undefined; index++) await new Promise((resolve) => setTimeout(resolve, 0))
}

const stored = async () => (await h.records()).map((entry) => entry.content)
const snapshotDoc = async () => ((await stored())[0] as KeptSession | undefined)?.snapshot.doc

beforeEach(async () => {
  h = createHarness()
  // the page fetches the key when it opens, long before a record is written
  await h.keeper.start()
  live = false
  hiddenNow = false
  renameNow = undefined
  taken = 0
  handedOver = 0
  keeping = newKeeping()
})

afterEach(() => stopListening?.())

describe('keeping (D1)', () => {
  it('writes at once when the connection is lost with unsaved changes, and says so', async () => {
    await openPage()
    type('Alpha typed offline')
    await wrote()
    expect(await stored()).toHaveLength(1)
    expect(keeping.state.kept).toBe(true)
    expect(keeping.protectedNow()).toBe(true)
  })

  it('writes nothing for a chapter without changes', async () => {
    await openPage()
    keeping.evaluate()
    await h.advance(5000)
    expect(await stored()).toHaveLength(0)
    expect(keeping.state.kept).toBeUndefined()
  })

  it('online: nothing at 999 ms without confirmation, the record at 1,000 ms', async () => {
    live = true
    await openPage()
    type('Alpha typed')
    await h.advance(999)
    expect(await stored()).toHaveLength(0)
    await h.advance(1)
    expect(await stored()).toHaveLength(1)
  })

  it('writes at most once a second: a change after 500 ms waits, one after 1,000 ms is written', async () => {
    await openPage()
    type('Alpha one')
    await wrote()
    const first = await snapshotDoc()
    await h.advance(500)
    type('Alpha one two')
    await h.advance(499)
    expect(await snapshotDoc()).toBe(first)
    await h.advance(1)
    const second = await snapshotDoc()
    expect(second).not.toBe(first)
    // the next change: not before the second is over again
    type('Alpha one two three')
    await h.advance(WRITE_INTERVAL_MS - 1)
    expect(await snapshotDoc()).toBe(second)
    await h.advance(1)
    expect(await snapshotDoc()).not.toBe(second)
  })

  it('writes at once when the tab is hidden', async () => {
    live = true
    await openPage()
    type('Alpha typed')
    await h.advance(100)
    expect(await stored()).toHaveLength(0)
    hiddenNow = true
    keeping.evaluate()
    await wrote()
    expect(await stored()).toHaveLength(1)
  })

  it('keeps the record while the text is only confirmed, and deletes it when it is saved', async () => {
    await openPage()
    type('Alpha typed offline')
    await wrote()
    expect(await stored()).toHaveLength(1)
    live = true
    client.connect()
    // confirmed by the server, not yet saved to the chapter
    await h.until(() => (keeping.evaluate(), client.session.unsaved && !client.session.unconfirmed))
    expect(client.session.saved).toBe(false)
    expect(await stored()).toHaveLength(1)
    await h.until(() => (keeping.evaluate(), client.session.saved))
    await h.advance(100)
    expect(await stored()).toHaveLength(0)
    expect(keeping.state.kept).toBeUndefined()
    expect(h.serverText(chapterOf(1))).toContain('typed offline')
  })

  it('keeps title and alias not confirmed', async () => {
    await openPage()
    renameNow = { title: { own: 'Aims', base: 'Goals' }, alias: { own: 'aims', base: null } }
    keeping.evaluate()
    await wrote()
    expect(await stored()).toMatchObject([{ title: { own: 'Aims', base: 'Goals' }, alias: { own: 'aims', base: null } }])
  })

  it('deletes the record when the rename is confirmed and the text saved', async () => {
    await openPage()
    renameNow = { title: { own: 'Aims', base: 'Goals' } }
    keeping.evaluate()
    await wrote()
    expect(await stored()).toHaveLength(1)
    renameNow = undefined
    keeping.evaluate()
    await h.advance(100)
    expect(await stored()).toHaveLength(0)
  })

  it('does not keep the 201st chapter and says so', async () => {
    for (let index = 0; index < MAX_RECORDS; index++) {
      const id = h.keeper.newRecordId()
      await h.keeper.hold(id)
      const content: KeptSession = { version: 1, kind: 'session', recordId: id, chapterId: `c-${index}`, document: ENTITY_DOCUMENT, names: { document: 'a', chapter: 'b', subject: 'c' }, snapshot: {} as never }
      expect(await h.keeper.write(id, content, { immediate: true })).toBe('kept')
      h.keeper.letGo(id)
    }
    await openPage()
    type('Alpha typed')
    await wrote()
    expect(keeping.state.limit).toBe(true)
    expect(keeping.state.kept).toBe(false)
    expect(keeping.protectedNow()).toBe(false)
  })

  it('keeps nothing without a keeper (a reader, "Save", no key)', async () => {
    keeping = createChapterKeeping({ keeper: () => undefined, live: () => false, rename: () => undefined, clock: h.time })
    await openPage()
    type('Alpha typed')
    await h.advance(2000)
    expect(await stored()).toHaveLength(0)
    expect(keeping.protectedNow()).toBe(false)
  })
})

describe('resuming on opening the chapter (D3)', () => {
  async function keptRecord() {
    await openPage()
    type('Alpha typed offline')
    await wrote()
    await keeping.leave()
    expect(await stored()).toHaveLength(1)
  }

  it('restores the session from the record of the chapter, connects, and deletes the record when saved', async () => {
    await keptRecord()
    keeping = newKeeping()
    const claimed = await keeping.claim(target(), { title: 'Goals', alias: null })
    expect(claimed?.snapshot).toBeDefined()
    client.restoreFrom(claimed!.snapshot)
    keeping.attach(client.session, claimed)
    live = true
    client.connect()
    await h.until(() => (keeping.evaluate(), client.session.saved))
    await h.advance(100)
    expect(h.serverText(chapterOf(1))).toContain('typed offline')
    expect(await stored()).toHaveLength(0)
  })

  it('takes no time for a chapter without a record', async () => {
    const before = h.time.now()
    expect(await keeping.claim(target(chapterOf(2)), { title: 'Goals', alias: null })).toBeUndefined()
    expect(h.time.now()).toBe(before)
  })

  it('takes the record of another document or chapter never', async () => {
    await keptRecord()
    keeping = newKeeping()
    expect(await keeping.claim(target(chapterOf(2)), { title: 'Limits', alias: null })).toBeUndefined()
    expect(await keeping.claim({ ...target(), document: { kind: 'entity', entityId: 1, collectionId: 'x' } }, { title: 'Goals', alias: null })).toBeUndefined()
  })

  it('leaves a record made with another schema to the runner', async () => {
    await keptRecord()
    keeping = newKeeping()
    expect(await keeping.claim({ ...target(), schema: SCHEMA_NUMBER + 1 }, { title: 'Goals', alias: null })).toBeUndefined()
    expect(await stored()).toHaveLength(1)
  })

  it.each([
    ['released after 1,999 ms', 1999, true],
    ['released after 2,000 ms', 2000, true],
    ['held for 2,001 ms', 2001, false],
  ])('takes the record whose lock is %s: %s', async (_name, releaseAt, taken) => {
    await keptRecord()
    const other = createDocumentKeeper({ personId: PERSON, fetchFn: () => h.fetchFn, store: () => h.store, clock: h.time, end: () => () => undefined })
    const id = ((await stored())[0] as KeptSession).recordId
    expect(await other.hold(id)).toBe(true)
    h.time.setTimeout(() => other.letGo(id), releaseAt)
    keeping = newKeeping()
    const claim = keeping.claim(target(), { title: 'Goals', alias: null })
    // the record is read from the device first (real time); the wait for the lock then runs on the virtual time
    for (let round = 0; round < 40; round++) await new Promise((resolve) => setTimeout(resolve, 0))
    const claimed = await h.pump(claim)
    expect(claimed !== undefined).toBe(taken)
  })

  it('applies a kept title and alias when the online values are those the person started from', async () => {
    await openPage()
    renameNow = { title: { own: 'Aims', base: 'Goals' }, alias: { own: 'aims', base: null } }
    type('Alpha typed')
    await wrote()
    await keeping.leave()
    keeping = newKeeping()
    const claimed = await keeping.claim(target(), { title: 'Goals', alias: null })
    expect(claimed).toMatchObject({ title: 'Aims', alias: 'aims' })
    expect(claimed?.renamed).toBeUndefined()
  })

  it('applies nothing when the online values are the own ones already', async () => {
    await openPage()
    renameNow = { title: { own: 'Aims', base: 'Goals' } }
    type('Alpha typed')
    await wrote()
    await keeping.leave()
    keeping = newKeeping()
    const claimed = await keeping.claim(target(), { title: 'Aims', alias: null })
    expect(claimed?.title).toBeUndefined()
    expect(claimed?.renamed).toBeUndefined()
  })

  it('keeps the online value and lists the own one when somebody renamed the chapter meanwhile', async () => {
    await openPage()
    renameNow = { title: { own: 'Aims', base: 'Goals' } }
    type('Alpha typed')
    await wrote()
    await keeping.leave()
    keeping = newKeeping()
    const claimed = await keeping.claim(target(), { title: 'Targets', alias: null })
    expect(claimed?.title).toBeUndefined()
    expect(claimed?.renamed?.title).toEqual({ own: 'Aims', base: 'Goals' })
    client.restoreFrom(claimed!.snapshot)
    keeping.attach(client.session, claimed)
    await h.advance(100)
    const listed = (await stored()).filter((content) => content.kind === 'listed')
    expect(listed).toMatchObject([{ reason: 'renamed', title: { own: 'Aims', base: 'Goals' } }])
  })
})

describe('leaving a chapter (D3, D6)', () => {
  it('writes the last second, lets go of the lock and leaves an unsaved record for the runner', async () => {
    await openPage()
    type('Alpha one')
    await wrote()
    const id = ((await stored())[0] as KeptSession).recordId
    await h.advance(100)
    type('Alpha one two')
    const first = await snapshotDoc()
    await keeping.leave()
    expect(await snapshotDoc()).not.toBe(first)
    expect(h.keeper.isHeld(id)).toBe(false)
    expect(h.held.has(`oea-offline-document:${id}`)).toBe(false)
    expect(await stored()).toHaveLength(1)
  })

  it('deletes the record of a chapter that is saved when the page leaves', async () => {
    await openPage()
    type('Alpha typed')
    await wrote()
    live = true
    client.connect()
    await h.until(() => client.session.saved)
    await keeping.leave()
    expect(await stored()).toHaveLength(0)
  })

  it('drops a text the person chose to discard', async () => {
    await openPage()
    type('Alpha typed')
    await wrote()
    await keeping.leave(client.session, true)
    expect(await stored()).toHaveLength(0)
  })

  it('does not keep a change that is neither kept nor asked about when it leaves online', async () => {
    live = true
    await openPage()
    type('Alpha typed')
    await h.advance(100)
    await keeping.leave()
    expect(await stored()).toHaveLength(0)
  })
})

describe('the chapter ends for the person', () => {
  it('lists the text as deleted when the chapter was deleted, and keeps nothing more', async () => {
    await openPage()
    type('Alpha typed')
    await wrote()
    client.session.close('deleted')
    keeping.evaluate()
    await h.advance(100)
    expect(await stored()).toMatchObject([{ kind: 'listed', reason: 'deleted', own: expect.stringContaining('typed'), base: 'Alpha' }])
  })

  it('lists the text as read-only with the reason when the chapter is closed for a read-only document', async () => {
    await openPage()
    type('Alpha typed')
    await wrote()
    client.session.close('archived')
    keeping.evaluate()
    await h.advance(100)
    expect(await stored()).toMatchObject([{ kind: 'listed', reason: 'read-only', detail: 'archived', own: expect.stringContaining('typed') }])
  })

  it.each([['access'], ['forbidden']])('hands the record to the runner when the chapter is closed with the permission reason %s, and never deletes it', async (reason) => {
    await openPage()
    type('Alpha typed')
    await wrote()
    client.session.close(reason)
    keeping.evaluate()
    await h.until(() => handedOver > 0, 2000)
    const records = await stored()
    expect(records).toMatchObject([{ kind: 'session' }])
    expect(h.keeper.isHeld((records[0] as KeptSession).recordId)).toBe(false)
    expect(handedOver).toBe(1)
  })

  it('hands the record over when the session is not writable and gave no reason (a refused write)', async () => {
    await openPage()
    type('Alpha typed')
    await wrote()
    client.session.setWritable(false)
    keeping.evaluate()
    await h.until(() => handedOver > 0, 2000)
    expect(await stored()).toMatchObject([{ kind: 'session' }])
  })

  it('keeps what is typed after the right returned in a record of its own, and does not call it kept before', async () => {
    await openPage()
    type('Alpha typed')
    await wrote()
    client.session.setWritable(false)
    keeping.evaluate()
    await h.until(() => handedOver > 0, 2000)
    const former = ((await stored())[0] as KeptSession).recordId
    client.session.setWritable(true)
    type('Alpha typed again')
    expect(keeping.protectedNow()).toBe(false)
    await wrote()
    expect(keeping.protectedNow()).toBe(true)
    const records = (await stored()) as KeptSession[]
    expect(records).toHaveLength(2)
    const own = records.find((record) => record.recordId !== former)!
    expect(h.keeper.isHeld(own.recordId)).toBe(true)
    expect(h.keeper.isHeld(former)).toBe(false)
  })
})

describe('the back-forward cache and the closing page (D3, D6)', () => {
  const event = (type: string, persisted: boolean) => Object.assign(new Event(type), { persisted })

  it('writes and lets go of the lock on pagehide, and goes on when the record is unchanged', async () => {
    stopListening = keeping.listen()
    await openPage()
    type('Alpha typed')
    await wrote()
    const id = ((await stored())[0] as KeptSession).recordId
    window.dispatchEvent(event('pagehide', true))
    await h.until(() => !h.keeper.isHeld(id))
    await h.advance(200)
    expect(h.keeper.isHeld(id)).toBe(false)
    window.dispatchEvent(event('pageshow', true))
    await h.until(() => h.keeper.isHeld(id), 2000)
    await h.advance(200)
    expect(h.keeper.isHeld(id)).toBe(true)
    expect(taken).toBe(0)
  })

  it('reads the chapter again when another owner changed the record meanwhile', async () => {
    stopListening = keeping.listen()
    await openPage()
    type('Alpha typed')
    await wrote()
    const id = ((await stored())[0] as KeptSession).recordId
    window.dispatchEvent(event('pagehide', true))
    await h.until(() => !h.keeper.isHeld(id))
    await h.advance(200)
    // the runner of another tab transferred it and deleted it
    const other = createDocumentKeeper({ personId: PERSON, fetchFn: () => h.fetchFn, store: () => h.store, clock: h.time, end: () => () => undefined })
    expect(await other.acquire(id, 0)).toBe(true)
    await other.discard(id)
    window.dispatchEvent(event('pageshow', true))
    await h.until(() => taken > 0, 2000)
    expect(taken).toBe(1)
  })

  it('reads the chapter again when the lock is held by another owner', async () => {
    stopListening = keeping.listen()
    await openPage()
    type('Alpha typed')
    await wrote()
    const id = ((await stored())[0] as KeptSession).recordId
    window.dispatchEvent(event('pagehide', true))
    await h.until(() => !h.keeper.isHeld(id))
    await h.advance(200)
    const other = createDocumentKeeper({ personId: PERSON, fetchFn: () => h.fetchFn, store: () => h.store, clock: h.time, end: () => () => undefined })
    expect(await other.acquire(id, 0)).toBe(true)
    window.dispatchEvent(event('pageshow', true))
    await h.until(() => taken > 0, 2000)
    expect(taken).toBe(1)
  })

  it('writes on pagehide without the cache, so closing the tab keeps the last second', async () => {
    live = true
    stopListening = keeping.listen()
    await openPage()
    type('Alpha typed')
    await h.advance(100)
    expect(await stored()).toHaveLength(0)
    window.dispatchEvent(event('pagehide', false))
    await h.advance(100)
    expect(await stored()).toHaveLength(1)
  })

  it('ignores pageshow without the cache', async () => {
    stopListening = keeping.listen()
    await openPage()
    window.dispatchEvent(event('pageshow', false))
    await h.advance(100)
    expect(taken).toBe(0)
  })
})

describe('one owner of a record in one window', () => {
  it('refuses a second taker of a lock, also in the same keeper, until it is let go', async () => {
    const id = h.keeper.newRecordId()
    expect(await h.keeper.hold(id)).toBe(true)
    expect(await h.keeper.hold(id)).toBe(false)
    expect(await h.keeper.acquire(id, 0)).toBe(false)
    h.keeper.letGo(id)
    await h.advance(10)
    expect(await h.keeper.hold(id)).toBe(true)
  })

  it('lets a claim wait for the holder in the same window up to 2 s, as for another tab', async () => {
    await openPage()
    type('Alpha typed')
    await wrote()
    const id = ((await stored())[0] as KeptSession).recordId
    // the record is held by this chapter (the page, or the runner): a second page does not get it
    const second = newKeeping()
    const claim = second.claim(target(), { title: 'Goals', alias: null })
    for (let round = 0; round < 40; round++) await new Promise((resolve) => setTimeout(resolve, 0))
    expect(await h.pump(claim)).toBeUndefined()
    expect(h.keeper.isHeld(id)).toBe(true)
    // the owner is not disturbed: its record is still written by it
    type('Alpha typed more')
    await h.advance(1000)
    expect(await snapshotDoc()).toBeDefined()
  })

  it('gives a claim that waits for a leave under way the last word of that leave', async () => {
    await openPage()
    type('Alpha one')
    await wrote()
    await h.advance(100)
    // typed within the second, so the write waits; the page leaves and opens the same chapter in the same turn (the connection was replaced)
    type('Alpha one lastword')
    const leaving = keeping.leave()
    const claim = keeping.claim(target(), { title: 'Goals', alias: null })
    await leaving
    const claimed = await h.pump(claim)
    expect(claimed).toBeDefined()
    client.restoreFrom(claimed!.snapshot)
    expect(client.session.text()).toContain('lastword')
  })

  it('two pages of one chapter: the second one does not take the record of the first', async () => {
    await openPage()
    type('Alpha first page')
    await wrote()
    const other = newKeeping()
    const claim = other.claim(target(), { title: 'Goals', alias: null })
    for (let round = 0; round < 40; round++) await new Promise((resolve) => setTimeout(resolve, 0))
    expect(await h.pump(claim)).toBeUndefined()
    expect(await stored()).toHaveLength(1)
  })

  it('pageshow reads the chapter again when another owner of this window took the lock meanwhile', async () => {
    stopListening = keeping.listen()
    await openPage()
    type('Alpha typed')
    await wrote()
    const id = ((await stored())[0] as KeptSession).recordId
    window.dispatchEvent(Object.assign(new Event('pagehide'), { persisted: true }))
    await h.until(() => !h.keeper.isHeld(id))
    await h.advance(200)
    // the runner of this window takes it
    expect(await h.keeper.acquire(id, 0)).toBe(true)
    window.dispatchEvent(Object.assign(new Event('pageshow'), { persisted: true }))
    await h.until(() => taken > 0, 2000)
    expect(taken).toBe(1)
    expect(h.keeper.isHeld(id)).toBe(true)
  })
})

describe('a name at the limit of 200 records', () => {
  const fill = async (count: number) => {
    for (let index = 0; index < count; index++) {
      const id = h.keeper.newRecordId()
      await h.keeper.hold(id)
      const content: KeptSession = { version: 1, kind: 'session', recordId: id, chapterId: `c-${index}`, document: ENTITY_DOCUMENT, names: { document: 'a', chapter: 'b', subject: 'c' }, snapshot: {} as never }
      await h.keeper.write(id, content, { immediate: true })
      h.keeper.letGo(id)
    }
  }

  it('keeps the name that changed meanwhile in the session record when the list record is refused', async () => {
    await openPage()
    renameNow = { title: { own: 'Aims', base: 'Goals' } }
    type('Alpha typed')
    await wrote()
    await keeping.leave()
    // 199 more records: the chapter's own makes 200
    await fill(MAX_RECORDS - 1)
    keeping = newKeeping()
    renameNow = undefined
    const claimed = await keeping.claim(target(), { title: 'Targets', alias: null })
    expect(claimed?.renamed?.title).toBeDefined()
    client.restoreFrom(claimed!.snapshot)
    keeping.attach(client.session, claimed)
    await h.advance(200)
    // the list record would be the 201st: refused; the name is still in the record of the chapter
    expect((await stored()).filter((content) => content.kind === 'listed')).toHaveLength(0)
    type(`${client.session.text()} more`)
    await wrote()
    await h.advance(1200)
    const session = (await stored()).find((content) => content.kind === 'session' && content.chapterId === chapterOf(1)) as KeptSession
    expect(session.title).toEqual({ own: 'Aims', base: 'Goals' })
  })
})
