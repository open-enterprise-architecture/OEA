import { IDBFactory } from 'fake-indexeddb'
import { watch } from 'vue'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { COST, KURT, MICHAEL, SOLUTION, world, type World } from '../../../test/solutionServer'
import { onLive } from '../../../shared/live/live'
import type { ChangeInput } from './changes'
import { applyEntry } from './notApplied'
import { createRunner, mergeStatus, PROBE_SECONDS, REQUESTS_PER_SECOND, type Runner } from './runner'
import { createSolutionOffline, type SolutionOffline } from './solutionOffline'
import { createSolutionStore, type SolutionStore } from './solutionStore'

// spec solution/solution-offline "Merge of kept changes" (two tabs, saved again, connection drops), "Completed solution and withdrawn access"
// (US-169 AC2, AC7, AC9; design D4)

const retire = (entityId: number): ChangeInput => ({ action: 'retire', entityId, name: `Entity ${entityId}`, base: {}, own: {} })
const rename = (entityId: number, name: string): ChangeInput => ({ action: 'modify', entityId, name: 'x', base: { name: 'SAP ERP' }, own: { name } })

let w: World
let store: SolutionStore
let offline: SolutionOffline
let clock: number
let slept: number[]
let timers: { ms: number; callback: () => void }[]

function runnerFor(target: SolutionOffline = offline, extra: Partial<Parameters<typeof createRunner>[0]> = {}): Runner {
  return createRunner({
    offline: target,
    fetchFn: () => w.fetch as typeof fetch,
    now: () => clock,
    sleep: async (ms) => {
      slept.push(ms)
      clock += ms
    },
    setTimer: (callback, ms) => {
      const entry = { ms, callback }
      timers.push(entry)
      return entry
    },
    clearTimer: (handle) => {
      timers = timers.filter((entry) => entry !== handle)
    },
    hidden: () => false,
    locks: { request: async (_name, _options, callback) => callback({}) },
    ...extra,
  })
}

function newOffline(): SolutionOffline {
  return createSolutionOffline({ personId: MICHAEL.id, fetchFn: () => w.fetch as typeof fetch, store: () => store, channel: () => ({ postMessage: () => undefined, close: () => undefined, onmessage: null }) as never })
}

beforeEach(() => {
  w = world()
  store = createSolutionStore({ idb: new IDBFactory() })
  offline = newOffline()
  clock = 0
  slept = []
  timers = []
  Object.assign(mergeStatus, { merging: false, saved: 0, listed: 0, sessionEnded: false, withdrawn: undefined })
})

const kept = () => offline.changesOf(SOLUTION).filter((change) => change.state === 'kept')
const listed = () => offline.changesOf(SOLUTION).filter((change) => change.state === 'not-applied')

describe('the order and the requests', () => {
  it('transfers the changes in the order they were made, each once, and deletes the records', async () => {
    await offline.keep(SOLUTION, retire(104))
    await offline.keep(SOLUTION, rename(102, 'SAP S/4'))
    await offline.keep(SOLUTION, retire(103))
    await runnerFor().run()
    expect(w.seen.filter((entry) => entry.startsWith('POST'))).toEqual(Array(3).fill(`POST /solutions/${SOLUTION}/deltas`))
    expect(Object.values(w.deltas).map((delta) => delta.type)).toEqual(['retiring', 'modified', 'retiring'])
    expect(kept()).toHaveLength(0)
    expect(await store.allOf(MICHAEL.id)).toHaveLength(0)
    expect(mergeStatus.saved).toBe(3)
  })

  it('marks every request, the writes too, as background', async () => {
    await offline.keep(SOLUTION, retire(104))
    await offline.keep(SOLUTION, rename(102, 'SAP S/4'))
    w.seen.length = 0
    w.headers.length = 0
    await runnerFor().run()
    expect(w.seen.length).toBeGreaterThan(2)
    expect(w.seen.some((entry) => entry.startsWith('POST'))).toBe(true)
    for (const headers of w.headers) expect(headers['oea-background']).toBe('true')
  })

  it('reads the solution first', async () => {
    await offline.keep(SOLUTION, retire(104))
    w.seen.length = 0
    await runnerFor().run()
    expect(w.seen[0]).toBe(`GET /solutions/${SOLUTION}`)
  })

  it('does nothing when nothing is kept', async () => {
    w.seen.length = 0
    await runnerFor().run()
    expect(w.seen).toEqual([])
  })

  it('sends the 5th request within a second at once and lets the 6th wait', async () => {
    for (const entity of [201, 202, 203, 204, 205]) await offline.keep(SOLUTION, retire(entity))
    // 1 read of the solution and 5 writes: the 6th request waits for the first to be a second old
    await runnerFor().run()
    expect(REQUESTS_PER_SECOND).toBe(5)
    expect(slept).toEqual([1000])
    expect(w.seen.filter((entry) => entry.startsWith('POST'))).toHaveLength(5)
  })

  it('does not wait for 5 requests', async () => {
    for (const entity of [201, 202, 203]) await offline.keep(SOLUTION, retire(entity))
    await runnerFor().run()
    expect(slept).toEqual([])
  })
})

describe('what ends a run', () => {
  it('keeps the rest when the connection drops after the first change was saved', async () => {
    for (const entity of [201, 202, 203]) await offline.keep(SOLUTION, retire(entity))
    const original = w.fetch
    let posts = 0
    w.fetch = async (input, init) => {
      if ((init?.method ?? 'GET') === 'POST' && ++posts > 1) throw new TypeError('network')
      return original(input, init)
    }
    await runnerFor().run()
    expect(kept()).toHaveLength(2)
    expect(await store.countOf(MICHAEL.id)).toBe(2)
  })

  it('waits for Retry-After of a 429 and goes on', async () => {
    await offline.keep(SOLUTION, retire(104))
    w.force.push({ part: '/deltas', method: 'POST', status: 429, problem: 'too-many-requests' })
    await runnerFor().run()
    expect(slept).toContain(60_000)
    expect(kept()).toHaveLength(0)
  })

  it('stops after a 401 and goes on only when the same person logged in again', async () => {
    await offline.keep(SOLUTION, retire(104))
    w.force.push({ part: `/solutions/${SOLUTION}`, method: 'GET', status: 401, problem: 'unauthorized' })
    const runner = runnerFor()
    await runner.run()
    expect(mergeStatus.sessionEnded).toBe(true)
    expect(kept()).toHaveLength(1)
    w.seen.length = 0
    await runner.run()
    expect(w.seen).toEqual([])
    expect(timers).toEqual([])
    runner.resume()
    await vi.waitFor(() => expect(kept()).toHaveLength(0))
    expect(mergeStatus.sessionEnded).toBe(false)
  })

  it('lists every kept change of a solution that was taken live meanwhile, writing nothing', async () => {
    await offline.keep(SOLUTION, retire(104))
    await offline.keep(SOLUTION, rename(102, 'SAP S/4'))
    w.status = 'implemented'
    await runnerFor().run()
    expect(w.seen.some((entry) => entry.startsWith('POST') || entry.startsWith('PUT'))).toBe(false)
    expect(listed().map((change) => change.reason)).toEqual(['completed', 'completed'])
    expect(kept()).toHaveLength(0)
  })

  it('lists every kept change when a write is answered with 409 solution-completed', async () => {
    await offline.keep(SOLUTION, retire(104))
    await offline.keep(SOLUTION, retire(103))
    w.force.push({ part: '/deltas', method: 'POST', status: 409, problem: 'solution-completed' })
    await runnerFor().run()
    expect(listed().map((change) => change.reason)).toEqual(['completed', 'completed'])
  })

  it('deletes the records of a solution that does not exist any more and says how many', async () => {
    await offline.keep(SOLUTION, retire(104))
    await offline.keep(SOLUTION, retire(103))
    w.force.push({ part: `/solutions/${SOLUTION}`, method: 'GET', status: 404 })
    await runnerFor().run()
    expect(await store.allOf(MICHAEL.id)).toHaveLength(0)
    expect(mergeStatus.withdrawn).toEqual({ count: 2, reason: 'gone' })
  })

  it.each([
    ['solution:write', ['entity:read']],
    ['entity:read', ['solution:write']],
  ])('deletes the records of the person when the answer is 403 and %s is gone', async (_lost, permissions) => {
    await offline.keep(SOLUTION, retire(104))
    await offline.keep(SOLUTION, retire(103))
    w.permissions = permissions
    w.force.push({ part: '/deltas', method: 'POST', status: 403, problem: 'forbidden' })
    await runnerFor().run()
    expect(await store.allOf(MICHAEL.id)).toHaveLength(0)
    expect(mergeStatus.withdrawn).toEqual({ count: 2, reason: 'permission' })
    expect(w.seen.filter((entry) => entry.startsWith('POST'))).toHaveLength(1)
  })

  it('lists the change with the message when the person holds both permissions (a value they may not write)', async () => {
    await offline.keep(SOLUTION, rename(102, 'SAP S/4'))
    await offline.keep(SOLUTION, retire(103))
    w.force.push({ part: '/deltas', method: 'POST', status: 403, problem: 'forbidden' })
    await runnerFor().run()
    expect(listed()).toHaveLength(1)
    expect(listed()[0]).toMatchObject({ reason: 'rejected', entityId: 102 })
    // the other change was transferred
    expect(Object.values(w.deltas).map((delta) => delta.entityId)).toEqual([103])
  })

  it('leaves a change kept for the next run when the delta changed three times', async () => {
    const delta = w.add({ type: 'modified', name: 'SAP ERP', entityId: 102, fields: { description: { before: 'Old', after: 'D1', by: KURT } } })
    await offline.keep(SOLUTION, { action: 'modify', entityId: 102, deltaId: delta.id, name: 'x', baseVersion: 1, base: { description: 'D1' }, own: { description: 'D1', name: 'SAP S/4' } })
    w.stale = 3
    await runnerFor().run()
    expect(kept()).toHaveLength(1)
    // the next run sends it
    await runnerFor().run()
    expect(kept()).toHaveLength(0)
  })

  it('does not send a value of a property the person may not read', async () => {
    const delta = w.add({ type: 'modified', name: 'SAP ERP', entityId: 102, fields: { name: { before: 'SAP ERP', after: 'X', by: KURT } } })
    delta.fields[COST] = { before: '5', after: '6', by: KURT, redacted: true }
    delta.version++
    await offline.keep(SOLUTION, { action: 'modify', entityId: 102, deltaId: delta.id, name: 'x', base: { name: 'X', [COST]: '6' }, own: { name: 'X', [COST]: '9' } })
    await runnerFor().run()
    expect(w.seen.some((entry) => entry.startsWith('PUT'))).toBe(false)
    expect(listed()[0]).toMatchObject({ reason: 'conflict', own: { [COST]: '9' } })
  })
})

describe('saved again during the merge', () => {
  it('keeps the record with the state just written as its base and transfers the second save in the same run', async () => {
    await offline.keep(SOLUTION, rename(102, 'SAP S/4'))
    const original = w.fetch
    let saved = false
    w.fetch = async (input, init) => {
      const response = await original(input, init)
      if (!saved && (init?.method ?? 'GET') === 'POST') {
        saved = true
        // the person saves another attribute of the same target before the answer is handled
        await offline.keep(SOLUTION, { action: 'modify', entityId: 102, name: 'x', base: { name: 'ignored' }, own: { description: 'Second' } })
      }
      return response
    }
    await runnerFor().run()
    const delta = Object.values(w.deltas)[0]!
    expect(delta.fields.name?.after).toBe('SAP S/4')
    expect(delta.fields.description?.after).toBe('Second')
    expect(w.seen.filter((entry) => entry.startsWith('POST'))).toHaveLength(1)
    expect(w.seen.filter((entry) => entry.startsWith('PUT'))).toHaveLength(1)
    expect(kept()).toHaveLength(0)
  })
})

describe('saved again during a merge that finds a conflict', () => {
  it('lists the conflict and still saves the later input', async () => {
    const delta = w.add({ type: 'modified', name: 'SAP ERP', entityId: 102, fields: { description: { before: 'Old', after: 'D1', by: KURT } } })
    w.kurtSets(delta.id, 'description', 'D2')
    const edit = { action: 'modify' as const, entityId: 102, deltaId: delta.id, name: 'x' }
    await offline.keep(SOLUTION, { ...edit, base: { name: 'SAP ERP', description: 'D1' }, own: { name: 'SAP S/4', description: 'Mine' } })
    const original = w.fetch
    let saved = false
    w.fetch = async (input, init) => {
      const response = await original(input, init)
      if (!saved && init?.method === 'PUT') {
        saved = true
        await offline.keep(SOLUTION, { ...edit, base: { [COST]: '5' }, own: { [COST]: '9' } })
      }
      return response
    }
    await runnerFor().run()
    expect(delta.fields.name?.after).toBe('SAP S/4')
    expect(delta.fields[COST]?.after).toBe('9')
    expect(delta.fields.description?.after).toBe('D2')
    expect(kept()).toHaveLength(0)
    expect(listed()).toMatchObject([{ reason: 'conflict', own: { description: 'Mine' }, conflicts: [{ key: 'description', theirs: 'D2' }] }])
  })
})

describe('"Apply" of a conflict found before the first capture', () => {
  it('saves the own value with one click', async () => {
    await offline.keep(SOLUTION, { action: 'modify', entityId: 102, name: 'x', base: { name: 'SAP ERP', description: 'Old' }, own: { name: 'SAP S/4', description: 'Mine' } })
    w.entity(102).description = 'Kurt changed it'
    await runnerFor().run()
    expect(listed()).toHaveLength(1)
    expect(await applyEntry(offline, SOLUTION, listed()[0]!, w.fetch as typeof fetch, MICHAEL.id)).toBe('applied')
    expect(Object.values(w.deltas)[0]!.fields.description?.after).toBe('Mine')
    expect(listed()).toHaveLength(0)
  })
})

describe('a probe without a connection', () => {
  it('tells the views nothing and never says that it merges', async () => {
    await offline.keep(SOLUTION, retire(104))
    w.down.push(`/solutions/${SOLUTION}`)
    const seen: boolean[] = []
    const stop = watch(() => mergeStatus.merging, (value) => seen.push(value), { flush: 'sync' })
    let hints = 0
    const off = onLive(() => hints++)
    await runnerFor().run()
    expect([seen, hints]).toEqual([[], 0])
    w.down = []
    await runnerFor().run()
    expect([seen, hints]).toEqual([[true, false], 1])
    stop()
    off()
  })

  it('waits longer each time when the server answers a write with an error', async () => {
    await offline.keep(SOLUTION, retire(104))
    w.force.push({ part: '/deltas', method: 'POST', status: 500, times: 5 })
    const runner = runnerFor()
    await runner.run()
    await runner.run()
    expect(timers.map((entry) => entry.ms)).toEqual([20_000])
  })
})

describe('probes and triggers', () => {
  it('probes after 5 seconds, and then after 10, 20, 40 and every 60 seconds while runs fail', async () => {
    await offline.keep(SOLUTION, retire(104))
    w.down.push(`/solutions/${SOLUTION}`)
    const runner = runnerFor()
    runner.schedule()
    expect(timers.map((entry) => entry.ms / 1000)).toEqual([5])
    const waits: number[] = []
    for (let index = 0; index < 7; index++) {
      await runner.run()
      waits.push(timers[0]!.ms / 1000)
    }
    expect(PROBE_SECONDS).toEqual([5, 10, 20, 40, 60])
    expect(waits).toEqual([10, 20, 40, 60, 60, 60, 60])
  })

  it('starts the probes again from the beginning after a trigger', async () => {
    await offline.keep(SOLUTION, retire(104))
    w.down.push(`/solutions/${SOLUTION}`)
    const runner = runnerFor()
    for (let index = 0; index < 4; index++) await runner.run()
    expect(timers.map((entry) => entry.ms)).toEqual([60_000])
    runner.trigger()
    await vi.waitFor(() => expect(timers.map((entry) => entry.ms)).toEqual([10_000]))
  })

  it('schedules no probe when nothing is kept, and none while the session ended', async () => {
    await runnerFor().run()
    expect(timers).toEqual([])
    await offline.keep(SOLUTION, retire(104))
    mergeStatus.sessionEnded = true
    runnerFor().schedule()
    expect(timers).toEqual([])
  })

  it('does not run a probe while the tab is hidden, and tries again later', async () => {
    await offline.keep(SOLUTION, retire(104))
    let hidden = true
    const runner = runnerFor(offline, { hidden: () => hidden })
    runner.schedule()
    w.seen.length = 0
    timers.shift()!.callback()
    expect(w.seen).toEqual([])
    expect(timers).toHaveLength(1)
    hidden = false
    timers.shift()!.callback()
    await vi.waitFor(() => expect(kept()).toHaveLength(0))
  })
})

describe('two tabs', () => {
  it('sends every change once when two tabs reconnect at the same time', async () => {
    for (const entity of [201, 202, 203]) await offline.keep(SOLUTION, retire(entity))
    const second = newOffline()
    const held = new Set<string>()
    const locks = {
      request: async (name: string, _options: { ifAvailable: true }, callback: (lock: object | null) => Promise<void>) => {
        if (held.has(name)) return callback(null)
        held.add(name)
        try {
          await callback({})
        } finally {
          held.delete(name)
        }
      },
    }
    await Promise.all([runnerFor(offline, { locks }).run(), runnerFor(second, { locks }).run()])
    expect(w.seen.filter((entry) => entry.startsWith('POST'))).toHaveLength(3)
    expect(Object.keys(w.deltas)).toHaveLength(3)
  })
})
void KURT
