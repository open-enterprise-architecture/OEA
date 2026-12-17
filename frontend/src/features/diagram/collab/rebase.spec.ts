import { describe, expect, it } from 'vitest'
import { applyInPlace, cloneState } from './apply'
import { Participant } from './rebase'
import { diagramOf, op } from './testing'

// Spec diagram/collaboration-operations, requirement "Client rebase and convergence" (design D3 and D7 of us-160-collaboration-spike).

function setup() {
  return new Participant('me', diagramOf(3, 1))
}

describe('own operations', () => {
  it('is displayed at once and removed from pending when confirmed', () => {
    const me = setup()
    const sent = me.submit({ kind: 'shape.move', shapeId: 's1', x: 1, y: 2 })
    expect(me.displayed.shapes.get('s1')).toMatchObject({ x: 1, y: 2 })
    expect(me.confirmed.shapes.get('s1')).toMatchObject({ x: 10, y: 5 })
    expect(me.pending).toHaveLength(1)
    me.receiveApplied({ serverSeq: 1, op: sent })
    expect(me.pending).toHaveLength(0)
    expect(me.confirmed.shapes.get('s1')).toMatchObject({ x: 1, y: 2 })
    expect(me.displayed.shapes.get('s1')).toMatchObject({ x: 1, y: 2 })
  })

  it('numbers its operations from 1', () => {
    const me = setup()
    expect(me.submit({ kind: 'shape.delete', shapeId: 's1' }).clientSeq).toBe(1)
    expect(me.submit({ kind: 'shape.delete', shapeId: 's2' }).clientSeq).toBe(2)
  })

  it('an operation the server drops falls back to the confirmed value and is reported', () => {
    const me = setup()
    const sent = me.submit({ kind: 'shape.move', shapeId: 's1', x: 1, y: 2 })
    me.receiveDropped(sent.clientSeq, 'invalid')
    expect(me.pending).toHaveLength(0)
    expect(me.displayed.shapes.get('s1')).toMatchObject({ x: 10, y: 5 })
    expect(me.reports).toEqual([{ clientSeq: 1, op: sent, reason: 'invalid' }])
  })

  it('a dropped message for an operation no longer pending changes nothing', () => {
    const me = setup()
    const sent = me.submit({ kind: 'shape.move', shapeId: 's1', x: 1, y: 2 })
    me.receiveApplied({ serverSeq: 1, op: sent })
    me.receiveDropped(sent.clientSeq, 'deleted')
    me.receiveDropped(99, 'unknown')
    expect(me.reports).toHaveLength(0)
    expect(me.displayed.shapes.get('s1')).toMatchObject({ x: 1, y: 2 })
  })
})

describe('remote operations', () => {
  it('on another attribute keep the pending value displayed', () => {
    const me = setup()
    me.submit({ kind: 'shape.move', shapeId: 's1', x: 1, y: 2 })
    me.receiveApplied({ serverSeq: 1, op: op({ kind: 'shape.resize', shapeId: 's1', width: 50, height: 20 }, 'other', 1) })
    expect(me.displayed.shapes.get('s1')).toMatchObject({ x: 1, y: 2, width: 50, height: 20 })
  })

  it('on the same attribute are overridden by the pending one, which wins when the server orders it after', () => {
    const me = setup()
    const mine = me.submit({ kind: 'shape.move', shapeId: 's1', x: 1, y: 2 })
    me.receiveApplied({ serverSeq: 1, op: op({ kind: 'shape.move', shapeId: 's1', x: 77, y: 88 }, 'other', 1) })
    expect(me.confirmed.shapes.get('s1')).toMatchObject({ x: 77, y: 88 })
    expect(me.displayed.shapes.get('s1')).toMatchObject({ x: 1, y: 2 })
    me.receiveApplied({ serverSeq: 2, op: mine })
    expect(me.displayed.shapes.get('s1')).toMatchObject({ x: 1, y: 2 })
  })

  it('on the same attribute show their value once the server orders the own operation before them', () => {
    const me = setup()
    const mine = me.submit({ kind: 'shape.move', shapeId: 's1', x: 1, y: 2 })
    me.receiveApplied({ serverSeq: 1, op: mine })
    me.receiveApplied({ serverSeq: 2, op: op({ kind: 'shape.move', shapeId: 's1', x: 77, y: 88 }, 'other', 1) })
    expect(me.displayed.shapes.get('s1')).toMatchObject({ x: 77, y: 88 })
  })

  it('a delete drops the pending moves of the shape and reports them', () => {
    const me = setup()
    const move = me.submit({ kind: 'shape.move', shapeId: 's1', x: 1, y: 2 })
    me.submit({ kind: 'shape.move', shapeId: 's2', x: 3, y: 4 })
    me.receiveApplied({ serverSeq: 1, op: op({ kind: 'shape.delete', shapeId: 's1' }, 'other', 1) })
    expect(me.pending.map((pending) => pending.clientSeq)).toEqual([2])
    expect(me.reports).toEqual([{ clientSeq: 1, op: move, reason: 'deleted' }])
    expect(me.displayed.shapes.get('s1')?.deleted).toBe(true)
    // the later dropped of the server for it finds nothing pending
    me.receiveDropped(1, 'deleted')
    expect(me.reports).toHaveLength(1)
  })

  it('concurrent rename and move end with both values (US-160 AC2)', () => {
    const franz = new Participant('franz', diagramOf(1))
    const kurt = new Participant('kurt', diagramOf(1))
    const rename = franz.submit({ kind: 'entity.rename', entityId: 1, name: 'ERP' })
    const move = kurt.submit({ kind: 'shape.move', shapeId: 's1', x: 200, y: 100 })
    for (const [serverSeq, sent] of [[1, rename], [2, move]] as const) {
      franz.receiveApplied({ serverSeq, op: sent })
      kurt.receiveApplied({ serverSeq, op: sent })
    }
    for (const participant of [franz, kurt]) {
      expect(participant.displayed.names.get(1)).toBe('ERP')
      expect(participant.displayed.shapes.get('s1')).toMatchObject({ x: 200, y: 100 })
    }
  })

  it('an operation already applied (serverSeq not above the confirmed one) is ignored', () => {
    const me = setup()
    const remote = op({ kind: 'shape.move', shapeId: 's1', x: 5, y: 5 }, 'other', 1)
    me.receiveApplied({ serverSeq: 1, op: remote })
    const before = cloneState(me.confirmed)
    applyInPlace(before, remote)
    me.receiveApplied({ serverSeq: 1, op: op({ kind: 'shape.move', shapeId: 's1', x: 9, y: 9 }, 'other', 2) })
    expect(me.confirmed.shapes.get('s1')).toMatchObject({ x: 5, y: 5 })
    expect(me.serverSeq).toBe(1)
  })
})
