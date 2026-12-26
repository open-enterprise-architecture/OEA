import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { resetCapabilities } from '../state/rendering/capabilities'
import { createDocumentRunner, documentTransfer, resetDocumentTransfer, type DocumentRunner } from './runner'
import { createDocumentKeeper, MAX_RECORDS } from './documentKeeper'
import { chapterOf, createHarness, PERSON, ENTITY_DOCUMENT, SOLUTION_DOCUMENT_REF, type Harness } from '../../../test/documentOfflineHarness'

// spec documentation-co-editing "Transfer of kept chapters" (US-179, design D4 and D5 of us-179-offline-document-text, task 3.2)

let h: Harness
let runner: DocumentRunner
let hiddenNow = false
let onlineNow = true

function newRunner(overrides: Partial<Parameters<typeof createDocumentRunner>[0]> = {}) {
  runner = createDocumentRunner({
    keeper: h.keeper,
    fetchFn: () => h.fetchFn,
    createSocket: h.farm.createSocket,
    location: { protocol: 'http:', host: 'localhost' },
    permissions: () => h.permissions,
    clock: h.time,
    hidden: () => hiddenNow,
    online: () => onlineNow,
    ...overrides,
  })
  return runner
}

beforeEach(() => {
  h = createHarness()
  hiddenNow = false
  onlineNow = true
  resetDocumentTransfer()
  resetCapabilities()
  newRunner()
})

afterEach(() => runner.stop())

describe('a kept text of a chapter that is not open', () => {
  it('is transferred, deleted when saved, and counted; the person is a background reader', async () => {
    await h.keep({ base: 'Alpha\n\nBeta', own: 'Alpha\n\nBeta\n\nGamma typed offline' })
    expect((await h.records()).length).toBe(1)
    await h.pump(runner.trigger())
    expect(h.serverText(chapterOf(1))).toContain('Gamma typed offline')
    expect(await h.records()).toHaveLength(0)
    expect(documentTransfer.transferred).toBe(1)
    expect(documentTransfer.waiting).toBe(0)
    // every request of the runner is a background read, and the socket asks for `background=true`
    expect(h.requests.filter((request) => request.path.includes('/documentation/')).every((request) => request.background)).toBe(true)
    expect(h.farm.created.map((socket) => socket.url)).toEqual([expect.stringContaining('/collaboration?background=true')])
  })
})

const contentOf = async (recordId?: string) => {
  const entries = await h.records()
  return recordId ? entries.find((entry) => entry.recordId === recordId)?.content : entries[0]?.content
}

describe('documents and records', () => {
  it('transfers two documents one after the other, each on a connection of its own', async () => {
    await h.keep({ base: 'Alpha', own: 'Alpha one' })
    await h.keep({ base: 'Beta', own: 'Beta two', document: SOLUTION_DOCUMENT_REF })
    await h.pump(runner.trigger())
    expect(h.farm.created).toHaveLength(2)
    expect(h.farm.created.map((socket) => socket.url).sort()).toEqual([expect.stringContaining('/entities/'), expect.stringContaining('/solutions/')].sort())
    expect(await h.records()).toHaveLength(0)
    expect(documentTransfer.transferred).toBe(2)
  })

  it('leaves a chapter that is open in another tab, and takes it when the lock is free', async () => {
    const id = await h.keep({ base: 'Alpha', own: 'Alpha typed' })
    // the page of another tab: its keeper holds the lock of the record
    const other = createDocumentKeeper({ personId: PERSON, fetchFn: () => h.fetchFn, store: () => h.store, clock: h.time, end: () => () => undefined })
    expect(await other.hold(id)).toBe(true)
    await h.pump(runner.trigger())
    expect(h.farm.created).toHaveLength(0)
    expect(await h.records()).toHaveLength(1)
    other.letGo(id)
    await h.pump(runner.trigger())
    expect(await h.records()).toHaveLength(0)
    expect(h.serverText(chapterOf(1))).toContain('typed')
  })

  it('leaves a chapter that is open in this tab, which the shared keeper holds', async () => {
    const id = await h.keep({ base: 'Alpha', own: 'Alpha typed' })
    expect(await h.keeper.hold(id)).toBe(true)
    await h.pump(runner.trigger())
    expect(h.farm.created).toHaveLength(0)
    expect(await h.records()).toHaveLength(1)
  })

  it('does nothing without records, while hidden and while offline', async () => {
    const reads = () => h.requests.filter((request) => request.path.includes('/documentation/') || request.path.includes('/documents/'))
    await h.pump(runner.trigger())
    expect(reads()).toHaveLength(0)
    await h.keep({ base: 'Alpha', own: 'Alpha typed' })
    hiddenNow = true
    await h.pump(runner.trigger())
    onlineNow = false
    hiddenNow = false
    await h.pump(runner.trigger())
    expect(h.farm.created).toHaveLength(0)
    expect(await h.records()).toHaveLength(1)
  })

  it('does not touch a record that is listed already', async () => {
    const id = await h.keep({ base: 'Alpha', own: 'Alpha typed' })
    await h.keeper.hold(id)
    const content = await contentOf(id)
    await h.keeper.leave(id, { ...content!, kind: 'listed', reason: 'too-long', own: 'x', base: 'y', snapshot: undefined } as never)
    await h.pump(runner.trigger())
    expect(h.farm.created).toHaveLength(0)
    expect((await contentOf(id))?.kind).toBe('listed')
  })
})

describe('the wait for a chapter to be saved (30 s)', () => {
  const lateSave = (offsetMs: number) => {
    h.farm.extraDelay = (message) => (message.type === 'saved' ? Math.max(0, h.farm.created[0]!.at + offsetMs - h.farm.delay - h.time.now()) : 0)
  }

  it('is 30 s', async () => {
    const { TRANSFER_MS } = await import('./transfer')
    expect(TRANSFER_MS).toBe(30_000)
  })

  it('deletes a record that is saved 29,999 ms after the start', async () => {
    await h.keep({ base: 'Alpha', own: 'Alpha typed' })
    lateSave(29_999)
    await h.pump(runner.trigger())
    expect(await h.records()).toHaveLength(0)
  })

  it('keeps a record that is saved 30,001 ms after the start, with its new state, and tries it again', async () => {
    await h.keep({ base: 'Alpha', own: 'Alpha typed' })
    lateSave(30_001)
    await h.pump(runner.trigger())
    const kept = await contentOf()
    expect(kept?.kind).toBe('session')
    expect(documentTransfer.waiting).toBe(1)
    h.farm.extraDelay = undefined
    await h.pump(runner.trigger())
    expect(await h.records()).toHaveLength(0)
  })
})

describe('what the document read says (step 1 and 2)', () => {
  it('lists the records as deleted for a document that is gone (404), with both sides as Markdown', async () => {
    await h.keep({ base: 'Alpha', own: 'Alpha typed' })
    h.documents.entity.status = 404
    await h.pump(runner.trigger())
    const kept = await contentOf()
    expect(kept).toMatchObject({ kind: 'listed', reason: 'deleted', own: expect.stringContaining('typed'), base: 'Alpha' })
    expect(h.farm.created).toHaveLength(0)
    expect(documentTransfer.listed).toBe(1)
  })

  it('lists a chapter that is not in the document any more as deleted, and transfers the others', async () => {
    await h.keep({ base: 'Alpha', own: 'Alpha one', chapter: chapterOf(1) })
    await h.keep({ base: 'Beta', own: 'Beta two', chapter: chapterOf(2) })
    h.documents.entity.chapters = h.documents.entity.chapters.filter((chapter) => chapter.id !== chapterOf(2))
    await h.pump(runner.trigger())
    const left = await h.records()
    expect(left).toHaveLength(1)
    expect(left[0]!.content).toMatchObject({ kind: 'listed', reason: 'deleted', chapterId: chapterOf(2) })
    expect(h.serverText(chapterOf(1))).toContain('one')
  })

  it.each([
    ['entity', 'archived'],
    ['entity', 'not-assigned'],
    ['entity', 'retiring'],
    ['entity', 'solution-completed'],
    ['entity', 'not-in-baseline'],
    ['solution', 'archived'],
    ['solution', 'not-assigned'],
    ['solution', 'retiring'],
    ['solution', 'solution-completed'],
    ['solution', 'not-in-baseline'],
  ] as const)('lists the records of a %s document that is read-only (%s)', async (kind, reason) => {
    await h.keep({ base: 'Alpha', own: 'Alpha typed', document: kind === 'entity' ? ENTITY_DOCUMENT : SOLUTION_DOCUMENT_REF })
    h.documents[kind].readOnlyReason = reason
    await h.pump(runner.trigger())
    expect(await contentOf()).toMatchObject({ kind: 'listed', reason: 'read-only', detail: reason })
    expect(h.farm.created).toHaveLength(0)
  })

  it('stops after a 401 until the next login of the same person, and keeps the record', async () => {
    await h.keep({ base: 'Alpha', own: 'Alpha typed' })
    h.documents.entity.status = 401
    await h.pump(runner.trigger())
    expect(documentTransfer.sessionEnded).toBe(true)
    expect(await h.records()).toHaveLength(1)
    const before = h.requests.length
    await h.pump(runner.trigger())
    await h.advance(200_000)
    expect(h.requests.length).toBe(before)
    h.documents.entity.status = undefined
    await h.pump(runner.resume())
    expect(documentTransfer.sessionEnded).toBe(false)
    expect(await h.records()).toHaveLength(0)
  })

  it('lists the records as read-only for a 403 when the person still reads, without a right it deletes them', async () => {
    await h.keep({ base: 'Alpha', own: 'Alpha typed' })
    h.documents.entity.status = 403
    await h.pump(runner.trigger())
    expect(await contentOf()).toMatchObject({ kind: 'listed', reason: 'read-only' })
    expect(h.requests.some((request) => request.path === '/api/v1/me')).toBe(true)
  })

  it('deletes the records of a document the person may not read any more (403 without entity:read)', async () => {
    await h.keep({ base: 'Alpha', own: 'Alpha typed' })
    h.documents.entity.status = 403
    h.permissions.delete('entity:read')
    await h.pump(runner.trigger())
    expect(await h.records()).toHaveLength(0)
    expect(documentTransfer.withdrawn).toEqual({ count: 1, reason: 'permission' })
  })

  it('keeps the record when the read fails for another reason, and tries again', async () => {
    await h.keep({ base: 'Alpha', own: 'Alpha typed' })
    h.documents.entity.status = 503
    await h.pump(runner.trigger())
    expect(await h.records()).toHaveLength(1)
    expect(documentTransfer.waiting).toBe(1)
    expect(documentTransfer.sessionEnded).toBe(false)
  })

  it('deletes only the records of the kind whose write permission is lost', async () => {
    await h.keep({ base: 'Alpha', own: 'Alpha one' })
    await h.keep({ base: 'Beta', own: 'Beta two', document: SOLUTION_DOCUMENT_REF, chapter: chapterOf(2) })
    h.permissions.delete('entity:write')
    await h.pump(runner.trigger())
    expect(await h.records()).toHaveLength(0)
    expect(documentTransfer.withdrawn).toEqual({ count: 1, reason: 'permission' })
    expect(h.serverText(chapterOf(1))).toBe('Alpha')
    expect(h.serverText(chapterOf(2))).toContain('two')
    expect(h.farm.created.map((socket) => socket.url)).toEqual([expect.stringContaining('/solutions/')])
  })

  it('deletes the records of solution documents when `solution:write` is lost, and transfers the repository ones', async () => {
    await h.keep({ base: 'Alpha', own: 'Alpha one' })
    await h.keep({ base: 'Beta', own: 'Beta two', document: SOLUTION_DOCUMENT_REF, chapter: chapterOf(2) })
    h.permissions.delete('solution:write')
    await h.pump(runner.trigger())
    expect(await h.records()).toHaveLength(0)
    expect(documentTransfer.withdrawn).toEqual({ count: 1, reason: 'permission' })
    expect(h.farm.created.map((socket) => socket.url)).toEqual([expect.stringContaining('/entities/')])
  })

  it('keeps the records and opens nothing when the instance switched the collaboration off', async () => {
    await h.keep({ base: 'Alpha', own: 'Alpha typed' })
    h.collaboration = false
    await h.pump(runner.trigger())
    expect(h.farm.created).toHaveLength(0)
    expect(await h.records()).toHaveLength(1)
  })
})

describe('during the transfer (step 3)', () => {
  /** The saved message of the first connection never comes, so the record is still open when the spec speaks for the server. */
  const open = async () => {
    h.farm.extraDelay = (message) => (message.type === 'saved' && h.farm.created.length === 1 ? 1e9 : 0)
    const run = runner.trigger()
    await h.until(() => h.farm.messages('enter').length > 0)
    return { run }
  }

  it.each([
    ['deleted', 'deleted', undefined],
    ['went-live', 'read-only', 'went-live'],
    ['read-only', 'read-only', 'read-only'],
  ])('lists the chapter when the server closes it as %s', async (closed, reason, detail) => {
    await h.keep({ base: 'Alpha', own: 'Alpha typed' })
    const { run } = await open()
    h.farm.created[0]!.deliver({ type: 'chapter-closed', chapter: chapterOf(1), reason: closed, person: null } as never)
    await h.pump(run)
    expect(await contentOf()).toMatchObject({ kind: 'listed', reason, ...(detail ? { detail } : {}), own: expect.stringContaining('typed') })
    expect(documentTransfer.listed).toBe(1)
  })

  it('lists the chapter as deleted when the socket closes with 4404', async () => {
    await h.keep({ base: 'Alpha', own: 'Alpha typed' })
    const { run } = await open()
    h.farm.created[0]!.drop(4404)
    await h.pump(run)
    expect(await contentOf()).toMatchObject({ kind: 'listed', reason: 'deleted' })
  })

  it('stops until the next login when the socket closes with 4401, and keeps the record with its state', async () => {
    await h.keep({ base: 'Alpha', own: 'Alpha typed' })
    const { run } = await open()
    h.farm.created[0]!.drop(4401)
    await h.pump(run)
    expect(documentTransfer.sessionEnded).toBe(true)
    expect((await contentOf())?.kind).toBe('session')
    await h.pump(runner.trigger())
    expect(h.farm.created).toHaveLength(1)
    h.farm.extraDelay = undefined
    await h.pump(runner.resume())
    expect(await h.records()).toHaveLength(0)
  })

  it.each([
    ['4403', (socket: { drop(code: number): void }) => socket.drop(4403)],
    ['access without the right to write', (socket: { deliver(message: never): void }) => socket.deliver({ type: 'access', writable: false } as never)],
  ])('reads /me and goes on as in step 1 after %s', async (_name, say) => {
    await h.keep({ base: 'Alpha', own: 'Alpha typed' })
    const { run } = await open()
    const meBefore = h.requests.filter((request) => request.path === '/api/v1/me').length
    say(h.farm.created[0] as never)
    await h.pump(run)
    expect(h.requests.filter((request) => request.path === '/api/v1/me').length).toBe(meBefore + 1)
    // the right is still there: the document is read again and transferred on a new connection
    expect(h.farm.created).toHaveLength(2)
    expect(await h.records()).toHaveLength(0)
  })

  it('deletes the record when `/me` says that the right to write is gone after 4403', async () => {
    await h.keep({ base: 'Alpha', own: 'Alpha typed' })
    const { run } = await open()
    h.permissions.delete('entity:write')
    h.farm.created[0]!.drop(4403)
    await h.pump(run)
    expect(await h.records()).toHaveLength(0)
    expect(documentTransfer.withdrawn).toEqual({ count: 1, reason: 'permission' })
  })

  it('goes on over a connection that is lost: the connection returns by itself and the text is saved', async () => {
    await h.keep({ base: 'Alpha', own: 'Alpha typed' })
    const { run } = await open()
    h.farm.created[0]!.drop(1006)
    await h.pump(run, 40_000)
    expect(h.farm.created.length).toBeGreaterThan(1)
    expect(await h.records()).toHaveLength(0)
  })
})

describe('a text that is too long or cannot be merged (D5)', () => {
  const sentUpdates = () => h.farm.messages('update').length + h.farm.messages('merge').length

  it('lists a text of 100,001 characters, sends nothing, and leaves the text of the server', async () => {
    await h.keep({ base: 'Alpha', own: 'a'.repeat(100_001) })
    await h.pump(runner.trigger())
    expect(await contentOf()).toMatchObject({ kind: 'listed', reason: 'too-long' })
    expect(sentUpdates()).toBe(0)
    expect(h.serverText(chapterOf(1))).toBe('Alpha')
  })

  it('transfers a text of exactly 100,000 characters', async () => {
    await h.keep({ base: 'Alpha', own: 'a'.repeat(100_000) })
    await h.pump(runner.trigger())
    expect(await h.records()).toHaveLength(0)
    expect(Array.from(h.serverText(chapterOf(1))).length).toBe(100_000)
  })
})

describe('the title and the alias (step 4)', () => {
  it('sends a rename when the online value is still the one the person started from, and deletes the record after it', async () => {
    await h.keep({ base: 'Alpha', own: 'Alpha typed', title: { own: 'Aims', base: 'Goals' } })
    await h.pump(runner.trigger())
    expect(h.farm.messages('rename')).toEqual([{ type: 'rename', chapter: chapterOf(1), title: 'Aims', alias: null }])
    expect(await h.records()).toHaveLength(0)
  })

  it('sends the alias with the online title when only the alias was changed', async () => {
    await h.keep({ base: 'Alpha', own: 'Alpha typed', alias: { own: 'goals', base: null } })
    await h.pump(runner.trigger())
    expect(h.farm.messages('rename')).toEqual([{ type: 'rename', chapter: chapterOf(1), title: 'Goals', alias: 'goals' }])
    expect(await h.records()).toHaveLength(0)
  })

  it('lists the changed name at the limit of 200 records: the record is overwritten, nothing is lost and nothing is doubled', async () => {
    await h.keep({ base: 'Alpha', own: 'Alpha typed', title: { own: 'Aims', base: 'Targets' } })
    for (let index = 0; index < MAX_RECORDS - 1; index++) {
      const id = h.keeper.newRecordId()
      await h.keeper.hold(id)
      await h.keeper.write(id, { version: 1, kind: 'listed', reason: 'deleted', recordId: id, chapterId: `filler-${index}`, document: ENTITY_DOCUMENT, names: { document: 'a', chapter: 'b', subject: 'c' }, own: 'x', base: 'x' }, { immediate: true })
      h.keeper.letGo(id)
    }
    expect(await h.records()).toHaveLength(MAX_RECORDS)
    await h.pump(runner.trigger())
    expect(h.serverText(chapterOf(1))).toContain('typed')
    const left = await h.records()
    expect(left).toHaveLength(MAX_RECORDS)
    expect(left.filter((entry) => entry.content.kind === 'listed' && entry.content.reason === 'renamed')).toHaveLength(1)
    expect(left.filter((entry) => entry.content.kind === 'session')).toHaveLength(0)
  })

  it('sends nothing when the online value is the own one already', async () => {
    await h.keep({ base: 'Alpha', own: 'Alpha typed', title: { own: 'Goals', base: 'Aims' } })
    await h.pump(runner.trigger())
    expect(h.farm.messages('rename')).toHaveLength(0)
    expect(await h.records()).toHaveLength(0)
  })

  it('keeps the online value and lists the own one when the online value is another one, after the text was transferred', async () => {
    await h.keep({ base: 'Alpha', own: 'Alpha typed', title: { own: 'Aims', base: 'Targets' } })
    await h.pump(runner.trigger())
    expect(h.farm.messages('rename')).toHaveLength(0)
    expect(h.serverText(chapterOf(1))).toContain('typed')
    const left = await h.records()
    expect(left).toHaveLength(1)
    expect(left[0]!.content).toMatchObject({ kind: 'listed', reason: 'renamed', title: { own: 'Aims', base: 'Targets' } })
    expect(documentTransfer.listed).toBe(1)
    expect(documentTransfer.transferred).toBe(1)
  })

  it('lists the alias when the server refuses it', async () => {
    await h.keep({ base: 'Alpha', own: 'Alpha typed', alias: { own: 'taken', base: null } })
    h.farm.takenAliases.add('taken')
    await h.pump(runner.trigger())
    expect(h.farm.messages('rename')).toHaveLength(1)
    const left = await h.records()
    expect(left).toHaveLength(1)
    expect(left[0]!.content).toMatchObject({ kind: 'listed', reason: 'renamed', alias: { own: 'taken', base: null } })
  })
})

describe('the probes', () => {
  const reads = () => h.requests.filter((request) => request.path.includes('/documentation/')).length

  async function failing() {
    await h.keep({ base: 'Alpha', own: 'Alpha typed' })
    h.documents.entity.status = 503
    await h.pump(runner.trigger())
    return reads()
  }

  it('come after 5, 10, 20, 40 and then every 60 seconds', async () => {
    const delays: number[] = []
    newRunner({ clock: { now: () => h.time.now(), setTimeout: (fn, ms) => (delays.push(ms), h.time.setTimeout(fn, ms)), clearTimeout: (handle) => h.time.clearTimeout(handle) } })
    await failing()
    // each probe fails and arms the next one
    const probes = () => delays.filter((ms) => ms >= 5000).length
    for (let seconds = 0; seconds < 260 && probes() < 7; seconds += 5) await h.advance(5000, 1000)
    expect(delays.filter((ms) => ms >= 5000).slice(0, 7)).toEqual([5000, 10_000, 20_000, 40_000, 60_000, 60_000, 60_000])
    expect(reads()).toBeGreaterThanOrEqual(6)
  }, 30_000)

  it('wait the whole pause: no probe before it (about 4.9 s), one after it (about 5.1 s)', async () => {
    await failing()
    const before = reads()
    h.time.advance(4000)
    await h.advance(900)
    expect(reads()).toBe(before)
    await h.advance(200)
    expect(reads()).toBe(before + 1)
  })

  it('do not run while the tab is hidden, and go on when it is shown', async () => {
    await failing()
    hiddenNow = true
    await h.advance(5000)
    expect(reads()).toBe(1)
    await h.advance(120_000)
    expect(reads()).toBe(1)
    hiddenNow = false
    runner.shown()
    await h.advance(20_000)
    expect(reads()).toBeGreaterThanOrEqual(2)
  })

  it('stop when no record waits any more', async () => {
    await failing()
    h.documents.entity.status = undefined
    await h.advance(20_000)
    expect(await h.records()).toHaveLength(0)
    const settled = reads()
    await h.advance(300_000)
    expect(reads()).toBe(settled)
  })
})

describe('a failing step does not hold locks or stop the others', () => {
  const lockNames = () => [...h.held].filter((name) => name.startsWith('oea-offline-document:'))

  it('lets go of the locks when the chunk of the transfer cannot be loaded, and goes on at the next try', async () => {
    await h.keep({ base: 'Alpha', own: 'Alpha typed' })
    let fail = true
    const real = await import('./transfer')
    newRunner({ loadTransfer: async () => (fail ? Promise.reject(new Error('chunk not reachable')) : real) })
    await h.pump(runner.trigger())
    expect(lockNames()).toEqual([])
    expect(await h.records()).toHaveLength(1)
    fail = false
    await h.pump(runner.trigger())
    expect(await h.records()).toHaveLength(0)
  })

  it('lets go of the locks and closes the socket when the transfer throws, and transfers the next document', async () => {
    await h.keep({ base: 'Alpha', own: 'Alpha one' })
    await h.keep({ base: 'Beta', own: 'Beta two', document: SOLUTION_DOCUMENT_REF, chapter: chapterOf(2) })
    const real = await import('./transfer')
    let calls = 0
    newRunner({
      loadTransfer: async () => ({
        ...real,
        transferChapters: async (params) => {
          if (calls++ === 0) {
            throw new Error('does not apply')
          }
          return real.transferChapters(params)
        },
      }),
    })
    await h.pump(runner.trigger())
    expect(lockNames()).toEqual([])
    // the document that failed stays, the other one is transferred
    const left = await h.records()
    expect(left).toHaveLength(1)
    const stayed = (left[0]!.content as { chapterId: string }).chapterId
    const moved = stayed === chapterOf(1) ? chapterOf(2) : chapterOf(1)
    expect(h.serverText(moved)).toMatch(/one|two/)
    expect(h.serverText(stayed)).toMatch(/^(Alpha|Beta)$/)
  })

  it('lists a record that does not restore and transfers the other chapters of its document', async () => {
    const bad = await h.keep({ base: 'Alpha', own: 'Alpha typed', chapter: chapterOf(1) })
    await h.keep({ base: 'Beta', own: 'Beta two', chapter: chapterOf(2) })
    // Yjs data that does not apply
    const entry = (await h.records()).find((each) => each.recordId === bad)!
    const content = entry.content as import('./keptContent').KeptSession
    await h.keeper.hold(bad)
    await h.keeper.write(bad, { ...content, snapshot: { ...content.snapshot, confirmed: btoa('not a yjs update') } }, { immediate: true })
    h.keeper.letGo(bad)
    await h.advance(10)
    await h.pump(runner.trigger())
    const left = await h.records()
    expect(left).toHaveLength(1)
    expect(left[0]!.content).toMatchObject({ kind: 'listed', reason: 'other-version', chapterId: chapterOf(1) })
    expect(h.serverText(chapterOf(2))).toContain('two')
    expect([...h.held].filter((name) => name.startsWith('oea-offline-document:'))).toEqual([])
    expect(h.farm.created.every((socket) => socket.readyState === 3)).toBe(true)
  })
})

describe('the counts follow the records of this window', () => {
  it('counts waiting and listed texts apart, and arms a probe for a record that a page left, also without a run', async () => {
    onlineNow = false
    await h.keep({ base: 'Alpha', own: 'Alpha typed' })
    h.keeper.watch(() => void runner.notify())
    // a page leaves a chapter: the record is written and the lock let go
    const id = h.keeper.newRecordId()
    await h.keeper.hold(id)
    await h.keeper.write(id, { ...((await h.records())[0]!.content as import('./keptContent').KeptSession), recordId: id, chapterId: chapterOf(2) }, { immediate: true })
    h.keeper.letGo(id)
    await h.until(() => documentTransfer.waiting === 2, 5000)
    expect(documentTransfer.waiting).toBe(2)
    expect(documentTransfer.notApplied).toBe(0)
    onlineNow = true
    await h.advance(6000)
    await h.until(() => documentTransfer.waiting === 0, 60_000)
    expect(documentTransfer.transferred).toBeGreaterThanOrEqual(1)
  })

  it('counts a listed record separately', async () => {
    await h.keep({ base: 'Alpha', own: 'Alpha typed' })
    h.documents.entity.status = 404
    await h.pump(runner.trigger())
    expect(documentTransfer.waiting).toBe(0)
    expect(documentTransfer.notApplied).toBe(1)
  })
})
