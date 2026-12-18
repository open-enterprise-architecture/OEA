import { reactive } from 'vue'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { DiagramView, DiagramViewWrite } from '../api/diagramView'
import type { ReplayResult, WireOperation } from '../collab/session'
import { replayFrameBytes, MAX_REPLAY_BYTES } from './replayGroups'
import type { CanvasShape } from '../state/canvasModel'
import { MAX_KEPT_OPERATIONS, type KeptDeletion, type ShownState } from './offlineContent'
import type { OfflineKeeper } from './offlineKeeper'
import { useOfflineEditing, WRITE_DELAY_MS, type OfflineContext, type OfflineSession } from './useOfflineEditing'

// spec diagram/collaboration-editing "Editing without connection" and "Limit of changes kept offline" (US-164 AC8, design D1 and D2 of
// us-164-offline-diagram-editing): the counter, the limit of 5,000 on both sides, and the write 500 ms after a change.

const TOTAL = MAX_KEPT_OPERATIONS + 2

const shape = (index: number, x: number): CanvasShape => ({ id: `s${index}`, entityId: index + 1, name: `E${index}`, metatypeId: 'm', x, y: 0, width: 10, height: 10, missingMandatory: [] })
const confirmedShapes = Array.from({ length: TOTAL }, (_, index) => shape(index, 0))

/** The shown state with the first `moved` shapes moved. */
function stateWith(moved: number, kept: KeptDeletion[] = []): ShownState {
  return {
    shapes: confirmedShapes.map((entry, index) => (index < moved ? { ...entry, x: 5 } : entry)),
    edges: [],
    lines: [],
    edits: {},
    parents: {},
    assignmentEdits: { added: [], removed: [], created: [] },
    nEdits: { added: [], removed: [] },
    incomplete: {},
    kept,
  }
}

function requestOf(shapes: CanvasShape[]): DiagramViewWrite {
  return { shapes: shapes.map((entry) => ({ id: entry.id, entityId: entry.entityId, x: entry.x, y: entry.y, width: entry.width, height: entry.height })), edges: [], hierarchyLines: [] } as unknown as DiagramViewWrite
}

function keeperStub(records = true) {
  const writes: { text: string; count: number }[] = []
  const loads: number[] = []
  const keeper = {
    start: async () => undefined,
    write: async (text: string, count: number) => {
      writes.push({ text, count })
      return 'kept' as const
    },
    flushed: async () => undefined,
    clear: async () => undefined,
    discard: async () => undefined,
    load: async () => {
      loads.push(1)
      return { others: [], discarded: 0 }
    },
    hasRecords: async () => records,
    hasKey: () => true,
  } satisfies OfflineKeeper
  return { keeper, writes, loads }
}

function setup(options: { confirmed?: DiagramViewWrite; candidate?: DiagramViewWrite; shapes?: CanvasShape[]; answer?: (groups: WireOperation[][]) => ReplayResult; records?: boolean } = {}) {
  let current = options.shapes ? { ...stateWith(0), shapes: options.shapes } : stateWith(0)
  const replays: WireOperation[][][] = []
  const delays: number[] = []
  const clock = { t: 0 }
  const told: (string | undefined)[] = []
  const undo: ShownState[] = []
  const state = reactive({ status: 'live' as 'live' | 'reconnecting', canEdit: true, offlineEditing: false, operationSeq: 7 })
  const session = {
    state,
    replay: async (_base: number, groups: WireOperation[][]): Promise<ReplayResult> => {
      replays.push(groups)
      return options.answer ? options.answer(groups) : { ok: true, results: groups.map((_, index) => ({ index, outcome: 'applied' as const, serverSeq: index })) }
    },
    viewRead: () => undefined,
  }
  const { keeper, writes, loads } = keeperStub(options.records ?? true)
  const ctx: OfflineContext = {
    diagramId: 'd1',
    personId: () => 3,
    session: () => session as unknown as OfflineSession,
    shown: () => current,
    setShown: (next) => void (current = next),
    confirmed: () => ({ shapes: options.shapes ?? confirmedShapes, edges: [], lines: [] }),
    setConfirmed: () => undefined,
    candidate: () => options.candidate ?? requestOf(current.shapes),
    confirmedRequest: () => options.confirmed ?? requestOf(confirmedShapes),
    requestsOf: () => ({ base: requestOf(confirmedShapes), candidate: requestOf(current.shapes) }),
    readView: async () => ({ operationSeq: 11 }) as unknown as DiagramView,
    takeView: () => {
      // the view read is the new confirmed state
      if (options.confirmed) options.candidate = options.confirmed
    },
    hideKept: () => undefined,
    showAgain: () => undefined,
    deliver: () => undefined,
    withUploads: async (ops) => ops,
    reload: () => undefined,
    tell: (key) => void told.push(key),
    recordUndo: (before) => void undo.push(before),
    dropUndo: () => undefined,
    createKeeper: () => keeper,
    now: () => clock.t,
    sleep: async (ms) => {
      delays.push(ms)
      clock.t += ms
    },
  }
  const offline = useOfflineEditing(ctx)
  return {
    offline,
    loads,
    told,
    undo,
    writes,
    state,
    replays,
    delays,
    shownNow: () => current,
    show: (next: ShownState) => void (current = next),
    async goOffline() {
      await offline.open()
      state.status = 'reconnecting'
      state.offlineEditing = true
      await Promise.resolve()
    },
  }
}

describe('opening the canvas', () => {
  it('does not block editing when the device holds no record, and reads none', async () => {
    const t = setup({ records: false })
    const seen: boolean[] = []
    const opening = t.offline.open()
    seen.push(t.offline.restoring.value)
    await opening
    seen.push(t.offline.restoring.value)
    expect(seen).toEqual([false, false])
    expect(t.loads).toHaveLength(0)
  })

  it('blocks editing while a kept record is read back, and not after it', async () => {
    const t = setup({ records: true })
    const opening = t.offline.open()
    await Promise.resolve()
    await Promise.resolve()
    expect(t.offline.restoring.value).toBe(true)
    await opening
    expect(t.offline.restoring.value).toBe(false)
    expect(t.loads).toHaveLength(1)
  })
})

describe('offline editing without a connection', () => {
  beforeEach(() => vi.useFakeTimers())
  afterEach(() => vi.useRealTimers())

  it.each([
    [0, 0],
    [1, 1],
    [MAX_KEPT_OPERATIONS - 1, MAX_KEPT_OPERATIONS - 1],
    [MAX_KEPT_OPERATIONS, MAX_KEPT_OPERATIONS],
  ])('keeps a gesture that makes %i changes and counts them', async (moved, count) => {
    const t = setup()
    await t.goOffline()
    t.show(stateWith(moved))
    t.offline.gesture()
    expect(t.offline.count.value).toBe(count)
    expect(t.told).not.toContain('diagrams.offline.limit')
    expect(t.offline.limitReached.value).toBe(false)
  })

  it('takes back a gesture that would make 5,001 changes, with the notice, and keeps the 5,000 before it', async () => {
    const t = setup()
    await t.goOffline()
    t.show(stateWith(MAX_KEPT_OPERATIONS))
    t.offline.gesture()
    const before = t.shownNow()
    t.show(stateWith(MAX_KEPT_OPERATIONS + 1))
    t.offline.gesture()
    expect(t.told).toContain('diagrams.offline.limit')
    expect(t.offline.limitReached.value).toBe(true)
    expect(t.offline.count.value).toBe(MAX_KEPT_OPERATIONS)
    expect(t.shownNow().shapes.filter((entry) => entry.x === 5)).toHaveLength(MAX_KEPT_OPERATIONS)
    expect(t.shownNow().shapes).toEqual(before.shapes)
  })

  it('counts a kept deletion as one change, also at the limit', async () => {
    const t = setup()
    await t.goOffline()
    const entry: KeptDeletion = { kind: 'repository', entityId: 99, name: 'X', version: 2, shapes: [], edges: [], lines: [] }
    t.show(stateWith(MAX_KEPT_OPERATIONS - 1))
    t.offline.gesture()
    expect(t.offline.keep(entry, stateWith(MAX_KEPT_OPERATIONS - 1))).toBe(true)
    expect(t.offline.count.value).toBe(MAX_KEPT_OPERATIONS)
    const second: KeptDeletion = { ...entry, entityId: 100 }
    expect(t.offline.keep(second, stateWith(MAX_KEPT_OPERATIONS - 1))).toBe(false)
    expect(t.offline.count.value).toBe(MAX_KEPT_OPERATIONS)
    expect(t.offline.kept.value).toHaveLength(1)
    expect(t.told).toContain('diagrams.offline.limit')
  })

  it.each([
    [MAX_KEPT_OPERATIONS - 1, true],
    [MAX_KEPT_OPERATIONS, false],
  ])('does an undo of one operation at %i kept changes: %s', async (kept, done) => {
    const t = setup()
    await t.goOffline()
    t.show(stateWith(kept))
    t.offline.gesture()
    t.show(stateWith(kept + 1))
    expect(t.offline.changed(false)).toBe(done)
  })

  it('writes the record 500 ms after a change, not at 499 ms', async () => {
    const t = setup()
    await t.goOffline()
    t.writes.length = 0
    t.show(stateWith(1))
    t.offline.gesture()
    await vi.advanceTimersByTimeAsync(WRITE_DELAY_MS - 1)
    expect(t.writes).toHaveLength(0)
    await vi.advanceTimersByTimeAsync(1)
    expect(t.writes).toHaveLength(1)
    expect(t.writes[0]!.count).toBe(1)
  })

  it('writes at once at the loss of the session, without the pause', async () => {
    const t = setup()
    await t.offline.open()
    // two changes were not confirmed when the connection dropped
    t.show(stateWith(2))
    t.state.status = 'reconnecting'
    t.state.offlineEditing = true
    await Promise.resolve()
    await Promise.resolve()
    expect(t.writes).toHaveLength(1)
    expect(t.writes[0]!.count).toBe(2)
    expect(t.offline.holding.value).toBe(true)
    expect(t.offline.count.value).toBe(2)
  })

  it('records the state before each gesture for the undo', async () => {
    const t = setup()
    await t.goOffline()
    t.show(stateWith(1))
    t.offline.gesture()
    t.show(stateWith(2))
    t.offline.gesture()
    expect(t.undo).toHaveLength(2)
    expect(t.undo[0]!.shapes.filter((entry) => entry.x === 5)).toHaveLength(0)
    expect(t.undo[1]!.shapes.filter((entry) => entry.x === 5)).toHaveLength(1)
  })

  it('does not count or write anything without a gesture that changed the state', async () => {
    const t = setup()
    await t.goOffline()
    t.offline.gesture()
    expect(t.offline.count.value).toBe(0)
    expect(t.undo).toHaveLength(0)
  })

  it.each([
    ['withdrawn', 3],
    ['deleted', 3],
  ] as const)('deletes the record and names the number of changes and the reason when the access ends (%s)', async (reason, changes) => {
    const t = setup()
    await t.goOffline()
    t.show(stateWith(changes))
    t.offline.gesture()
    await t.offline.accessEnded(reason)
    expect(t.offline.lost.value).toEqual({ count: changes, reason })
    expect(t.offline.holding.value).toBe(false)
    expect(t.offline.count.value).toBe(0)
  })

  it('does nothing when the access ends without changes kept', async () => {
    const t = setup()
    await t.offline.open()
    await t.offline.accessEnded('withdrawn')
    expect(t.offline.lost.value).toBeUndefined()
  })
})

describe('the replay in messages', () => {
  const entity = (index: number) => ({ id: `s${index}`, entityId: index + 1, x: 0, y: 0, width: 10, height: 10 })
  /** a request with `count` shapes of entities 1..count, moved when `moved` */
  const shapesRequest = (count: number, moved: boolean) => ({ shapes: Array.from({ length: count }, (_, index) => ({ ...entity(index), x: moved ? 5 : 0 })), edges: [], hierarchyLines: [] }) as unknown as DiagramViewWrite
  const sizes = (replays: WireOperation[][][]) => replays.map((message) => message.reduce((sum, group) => sum + group.length, 0))

  async function replayWith(setupOptions: Parameters<typeof setup>[0]) {
    const t = setup(setupOptions)
    await t.goOffline()
    t.state.status = 'live'
    t.state.canEdit = true
    t.state.offlineEditing = false
    await t.offline.whenLive()
    return t
  }

  it('sends 1,200 operations as three messages of 500, 500 and 200, paced to the rate of 500 operations per second', async () => {
    const t = await replayWith({ confirmed: shapesRequest(1200, false), candidate: shapesRequest(1200, true) })
    expect(sizes(t.replays)).toEqual([500, 500, 200])
    // the first message goes at once, each following one waits for the window of one second
    expect(t.delays).toHaveLength(2)
    expect(t.delays.every((ms) => ms > 0 && ms <= 1_050)).toBe(true)
    expect(t.offline.summary.value).toEqual({ saved: 1200, notApplied: 0 })
  })

  it('sends exactly 500 operations in one message, and 501 operations in two', async () => {
    expect(sizes((await replayWith({ confirmed: shapesRequest(500, false), candidate: shapesRequest(500, true) })).replays)).toEqual([500])
    expect(sizes((await replayWith({ confirmed: shapesRequest(501, false), candidate: shapesRequest(501, true) })).replays)).toEqual([500, 1])
  })

  it.each([
    [500, false],
    [501, true],
  ])('puts a group of %i operations in the list as "limit": %s', async (count, limited) => {
    // one entity with `count` shapes: one element, one group
    const request = (moved: boolean) => ({ shapes: Array.from({ length: count }, (_, index) => ({ id: `s${index}`, entityId: 1, x: moved ? 5 : 0, y: 0, width: 10, height: 10 })), edges: [], hierarchyLines: [] }) as unknown as DiagramViewWrite
    const shapes = Array.from({ length: count }, (_, index) => ({ ...shape(index, 0), id: `s${index}`, entityId: 1 }))
    const t = await replayWith({ confirmed: request(false), candidate: request(true), shapes })
    expect(t.replays.length).toBe(limited ? 0 : 1)
    expect(t.offline.list.value.map((entry) => entry.reason)).toEqual(limited ? ['limit'] : [])
    expect(t.offline.summary.value).toEqual({ saved: limited ? 0 : 1, notApplied: limited ? 1 : 0 })
  })

  it.each([
    [0, false],
    [1, true],
  ])('puts a group of %i bytes over the frame limit of 262,144 in the list', async (over, limited) => {
    const update = (name: string) => ({ shapes: [], edges: [], hierarchyLines: [], entityUpdates: [{ entityId: 1, version: 1, name }] }) as unknown as DiagramViewWrite
    const empty = { shapes: [], edges: [], hierarchyLines: [] } as unknown as DiagramViewWrite
    const room = MAX_REPLAY_BYTES - replayFrameBytes(7, [[{ kind: 'entity.set', target: '1', attribute: 'name', value: '' } as unknown as WireOperation]])
    const t = await replayWith({ confirmed: empty, candidate: update('a'.repeat(room + over)) })
    expect(t.replays.length).toBe(limited ? 0 : 1)
    expect(t.offline.list.value.map((entry) => entry.reason)).toEqual(limited ? ['limit'] : [])
  })

  it('does not read the view over the page and deletes the record when nothing is left', async () => {
    const t = await replayWith({ confirmed: shapesRequest(2, false), candidate: shapesRequest(2, true) })
    expect(t.offline.holding.value).toBe(false)
    expect(t.offline.count.value).toBe(0)
    expect(t.offline.list.value).toEqual([])
  })

  it('replays the undo of a creation as entity.delete with undoOf, and a repository deletion with the version of its preview', async () => {
    const t = setup()
    await t.goOffline()
    const shown = stateWith(0)
    const undoOfCreation: KeptDeletion = { kind: 'undo-creation', entityId: 40, name: 'Billing', undoOf: 42, shapes: [], edges: [], lines: [] }
    const repository: KeptDeletion = { kind: 'repository', entityId: 41, name: 'CRM', version: 5, shapes: [], edges: [], lines: [] }
    expect(t.offline.keep(undoOfCreation, shown)).toBe(true)
    expect(t.offline.keep(repository, shown)).toBe(true)
    t.state.status = 'live'
    t.state.canEdit = true
    t.state.offlineEditing = false
    await t.offline.whenLive()
    expect(t.replays.flat(2)).toEqual([
      { kind: 'entity.delete', target: '40', undoOf: 42 },
      { kind: 'entity.delete', target: '41', expectedVersion: 5 },
    ])
  })
})
