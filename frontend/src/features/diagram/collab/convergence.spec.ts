import { describe, expect, it } from 'vitest'
import { applyInPlace, cloneState, sameState, type CollabState } from './apply'
import type { AppliedMessage, DroppedMessage, Operation, OperationDraft } from './operations'
import { Participant } from './rebase'
import { diagramOf } from './testing'

// Spec diagram/collaboration-operations, scenario "Randomized convergence" (US-160 AC1, REQ-202 AC5; design D7 of
// us-160-collaboration-spike): 20 simulated participants, 150 shapes, 500 random operations of all five kinds per run (invalid
// values and stale targets included), random delivery delays and 200 fixed seeds. The seed of a failing run is in the message.

const CLIENTS = 20
const SHAPES = 150
const EXTRA_ENTITIES = 50
const OPERATIONS = 500
const RUNS = 200

/** mulberry32: a small seeded generator. */
function random(seed: number): () => number {
  let state = seed >>> 0
  return () => {
    state = (state + 0x6d2b79f5) >>> 0
    let t = state
    t = Math.imul(t ^ (t >>> 15), t | 1)
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61)
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296
  }
}

type Down = { applied: AppliedMessage } | { dropped: DroppedMessage }

interface Run {
  server: CollabState
  log: AppliedMessage[]
  participants: Participant[]
  submitted: number
  dropped: number
}

function pick<T>(rnd: () => number, list: readonly T[]): T {
  return list[Math.floor(rnd() * list.length)]!
}

/** A random draft: mostly valid, some with invalid values, stale or unknown targets. */
function draft(rnd: () => number, shapeIds: string[], newId: () => string): OperationDraft {
  const coordinate = () => (rnd() < 0.05 ? 100000.01 : Math.round((rnd() * 2000 - 1000) * 100) / 100)
  const extent = () => (rnd() < 0.05 ? 0.99 : Math.round((1 + rnd() * 400) * 100) / 100)
  const shapeId = () => (rnd() < 0.03 ? 'ghost' : pick(rnd, shapeIds))
  const kind = rnd()
  if (kind < 0.4) return { kind: 'shape.move', shapeId: shapeId(), x: coordinate(), y: coordinate() }
  if (kind < 0.6) return { kind: 'shape.resize', shapeId: shapeId(), width: extent(), height: extent() }
  if (kind < 0.75) return { kind: 'entity.rename', entityId: 1 + Math.floor(rnd() * (SHAPES + EXTRA_ENTITIES + 2)), name: rnd() < 0.05 ? '   ' : `Name ${Math.floor(rnd() * 1000)}` }
  if (kind < 0.9) {
    const id = newId()
    shapeIds.push(id)
    return { kind: 'shape.add', shapeId: rnd() < 0.05 ? pick(rnd, shapeIds) : id, entityId: 1 + Math.floor(rnd() * (SHAPES + EXTRA_ENTITIES)), x: coordinate(), y: coordinate(), width: extent(), height: extent() }
  }
  return { kind: 'shape.delete', shapeId: shapeId() }
}

/** The state an independent last-writer fold of the accepted operations gives, to compare with the state the application produced. */
function expected(initial: CollabState, log: AppliedMessage[]): CollabState {
  const position = new Map<string, [number, number]>()
  const size = new Map<string, [number, number]>()
  const entity = new Map<string, number>()
  const tombstone = new Set<string>()
  const names = new Map(initial.names)
  for (const shape of initial.shapes.values()) {
    position.set(shape.id, [shape.x, shape.y])
    size.set(shape.id, [shape.width, shape.height])
    entity.set(shape.id, shape.entityId)
  }
  for (const { op } of log) {
    switch (op.kind) {
      case 'shape.add':
        position.set(op.shapeId, [op.x, op.y])
        size.set(op.shapeId, [op.width, op.height])
        entity.set(op.shapeId, op.entityId)
        break
      case 'shape.move':
        position.set(op.shapeId, [op.x, op.y])
        break
      case 'shape.resize':
        size.set(op.shapeId, [op.width, op.height])
        break
      case 'shape.delete':
        tombstone.add(op.shapeId)
        break
      case 'entity.rename':
        names.set(op.entityId, op.name)
        break
    }
  }
  const state = { shapes: new Map(), names } as CollabState
  for (const [id, [x, y]] of position) {
    const [width, height] = size.get(id)!
    state.shapes.set(id, { id, entityId: entity.get(id)!, x, y, width, height, deleted: tombstone.has(id) })
  }
  return state
}

function simulate(seed: number): Run {
  const rnd = random(seed)
  const initial = diagramOf(SHAPES, EXTRA_ENTITIES)
  const participants = Array.from({ length: CLIENTS }, (_, index) => new Participant(`c${index}`, initial))
  const uplinks: Operation[][] = participants.map(() => [])
  const downlinks: Down[][] = participants.map(() => [])
  const server = cloneState(initial)
  const log: AppliedMessage[] = []
  const shapeIds = [...initial.shapes.keys()]
  let created = 0
  const newId = () => `n${created++}`
  let submitted = 0
  let dropped = 0

  // random interleaving of three kinds of steps; every channel stays first in, first out
  for (;;) {
    const open = [
      ...(submitted < OPERATIONS ? ['submit'] : []),
      ...uplinks.flatMap((queue, index) => (queue.length ? [`up${index}`] : [])),
      ...downlinks.flatMap((queue, index) => (queue.length ? [`down${index}`] : [])),
    ]
    if (open.length === 0) break
    const step = rnd() < 0.34 && submitted < OPERATIONS ? 'submit' : pick(rnd, open)
    if (step === 'submit') {
      const index = Math.floor(rnd() * CLIENTS)
      uplinks[index]!.push(participants[index]!.submit(draft(rnd, shapeIds, newId)))
      submitted++
    } else if (step.startsWith('up')) {
      const index = Number(step.slice(2))
      const operation = uplinks[index]!.shift()!
      const reason = applyInPlace(server, operation)
      if (reason) {
        dropped++
        downlinks[index]!.push({ dropped: { clientSeq: operation.clientSeq, reason } })
      } else {
        const message = { serverSeq: log.length + 1, op: operation }
        log.push(message)
        for (const queue of downlinks) queue.push({ applied: message })
      }
    } else {
      const index = Number(step.slice(4))
      const message = downlinks[index]!.shift()!
      if ('applied' in message) participants[index]!.receiveApplied(message.applied)
      else participants[index]!.receiveDropped(message.dropped.clientSeq, message.dropped.reason)
    }
  }
  return { server, log, participants, submitted, dropped }
}

describe('randomized convergence of 20 participants', () => {
  it(`${RUNS} seeded runs of ${OPERATIONS} operations on ${SHAPES} shapes end with identical states equal to the server state`, () => {
    let accepted = 0
    let dropped = 0
    for (let seed = 1; seed <= RUNS; seed++) {
      const run = simulate(seed)
      const where = `seed ${seed}`
      expect(run.log.map((message) => message.serverSeq), `${where}: gap-free serverSeq`).toEqual(run.log.map((_, index) => index + 1))
      expect(run.log.length + run.dropped, `${where}: every operation accepted or dropped`).toBe(run.submitted)
      const final = expected(diagramOf(SHAPES, EXTRA_ENTITIES), run.log)
      expect(sameState(run.server, final), `${where}: server state equals the last-writer fold`).toBe(true)
      for (const participant of run.participants) {
        expect(participant.pending, `${where}: ${participant.clientId} has no pending operation`).toHaveLength(0)
        expect(sameState(participant.displayed, run.server), `${where}: ${participant.clientId} displays the server state`).toBe(true)
        expect(sameState(participant.confirmed, run.server), `${where}: ${participant.clientId} confirmed the server state`).toBe(true)
      }
      accepted += run.log.length
      dropped += run.dropped
    }
    // the generator produces accepted and dropped operations alike, so that the run is not trivially convergent
    expect(accepted).toBeGreaterThan(RUNS * OPERATIONS * 0.5)
    expect(dropped).toBeGreaterThan(RUNS * 5)
  }, 120_000)

  it('detects a participant that misses an operation', () => {
    const run = simulate(7)
    const lagging = new Participant('x', diagramOf(SHAPES, EXTRA_ENTITIES))
    for (const message of run.log.slice(0, -1)) lagging.receiveApplied(message)
    expect(sameState(lagging.displayed, run.server)).toBe(false)
  })
})
