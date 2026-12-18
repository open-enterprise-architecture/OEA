import { describe, expect, it } from 'vitest'
import type { WireOperation } from '../collab/session'
import type { CanvasShape } from '../state/canvasModel'
import { applyPlan, describeChanges, entryOf, type NotAppliedEntry, type World } from './offlineContent'

// design D5 of us-164-offline-diagram-editing: "Apply" adapts the own operations of an entry to the current state

const own: CanvasShape = { id: 's1', entityId: 12, name: 'SAP ERP', metatypeId: 'm1', x: 101, y: 50, width: 120, height: 40, missingMandatory: [] }

function entry(ops: unknown[], extra: Partial<NotAppliedEntry> = {}): NotAppliedEntry {
  return { id: 'n1', element: 'SAP ERP', reason: 'conflict', changes: [], ops: ops as WireOperation[], shapes: [own], entityId: 12, ...extra }
}

function world(extra: Partial<World> = {}): World {
  let counter = 0
  return { shapes: new Set(['s1']), edges: new Set(['e1']), lines: new Set(['l1']), gone: new Set(), newId: () => `new-${++counter}`, ...extra }
}

const kinds = (ops: WireOperation[]) => ops.map((op) => (op as unknown as { kind: string }).kind)

describe('applyPlan', () => {
  it('sends the own operations unchanged while their elements exist', () => {
    const ops = [{ kind: 'shape.set', target: 's1', x: 101 }, { kind: 'edge.set', target: 'e1', points: [] }, { kind: 'entity.set', target: '12', attribute: 'name', value: 'X' }]
    expect(applyPlan(entry(ops), world())).toEqual(ops)
  })

  it('adds a shape removed meanwhile again with a new ID and the own geometry plus the own change', () => {
    const [add] = applyPlan(entry([{ kind: 'shape.set', target: 's1', x: 300 }]), world({ shapes: new Set() })) as unknown as Record<string, unknown>[]
    expect(add).toMatchObject({ kind: 'shape.add', entityId: 12, x: 300, y: 50, width: 120, height: 40 })
    expect(add!.target).toBe('new-1')
  })

  it.each(['shape.remove', 'edge.remove', 'edge.set', 'line.remove'])('leaves out %s for an element that is gone', (kind) => {
    const targets: Record<string, string> = { 'shape.remove': 's1', 'edge.remove': 'e1', 'edge.set': 'e1', 'line.remove': 'l1' }
    const gone = world({ shapes: new Set(), edges: new Set(), lines: new Set() })
    expect(applyPlan(entry([{ kind, target: targets[kind] }]), gone)).toEqual([])
    expect(applyPlan(entry([{ kind, target: targets[kind] }]), world())).toHaveLength(1)
  })

  it('keeps a shape.add whose ID is free, and gives one whose ID is taken a new ID', () => {
    expect(applyPlan(entry([{ kind: 'shape.add', target: 's1' }]), world({ shapes: new Set() }))).toEqual([{ kind: 'shape.add', target: 's1' }])
    const [again] = applyPlan(entry([{ kind: 'shape.add', target: 's1' }]), world()) as unknown as Record<string, unknown>[]
    expect(again!.target).toBe('new-1')
  })

  it('creates an entity deleted from the repository anew with the values of its last version and the own changes', () => {
    const last = { metatypeId: 'm1', name: 'Legacy CRM', description: 'Old', values: [{ propertyDefId: 'p1', value: 'Retired' }, { propertyDefId: 'p2', value: 'x' }] }
    const ops = [{ kind: 'entity.set', target: '12', attribute: 'name', value: 'Renamed' }, { kind: 'entity.set', target: '12', attribute: 'value:p2', value: null }, { kind: 'entity.set', target: '12', attribute: 'value:p3', value: 'new' }]
    const out = applyPlan(entry(ops), world({ gone: new Set([12]), lastVersion: () => last })) as unknown as Record<string, unknown>[]
    expect(out.map((op) => op.kind)).toEqual(['entity.create', 'shape.add'])
    expect(out[0]).toMatchObject({ name: 'Renamed', description: 'Old', metatypeId: 'm1', values: [{ propertyDefId: 'p1', value: 'Retired' }, { propertyDefId: 'p3', value: 'new' }] })
    expect(out[1]).toMatchObject({ newEntityKey: out[0]!.newEntityKey, x: 101, y: 50 })
  })

  it('creates the deleted entity from the entry alone when its last version is unknown', () => {
    const out = applyPlan(entry([]), world({ gone: new Set([12]) })) as unknown as Record<string, unknown>[]
    expect(out[0]).toMatchObject({ kind: 'entity.create', name: 'SAP ERP', metatypeId: 'm1' })
  })

  it('does not create an entity that still exists', () => {
    expect(kinds(applyPlan(entry([{ kind: 'shape.set', target: 's1', x: 1 }]), world({ gone: new Set([99]) })))).toEqual(['shape.set'])
  })
})

describe('describeChanges and entryOf', () => {
  it('describes a move with the own and the current value, and a removal as "removed"', () => {
    expect(describeChanges([{ kind: 'shape.set', target: 's1', x: 5, y: 6 }] as unknown as WireOperation[], { 'shape:s1': { x: 300, y: 50 } })).toEqual([expect.objectContaining({ what: 'moved', own: '5, 6' })])
    expect(describeChanges([{ kind: 'shape.set', target: 's1', x: 5, y: 6 }] as unknown as WireOperation[], { 'shape:s1': null })[0]!.current).toBeDefined()
  })

  it('builds an entry with the element name, the reason and the person', () => {
    const made = entryOf('n9', [{ kind: 'shape.set', target: 's1', x: 5 }] as unknown as WireOperation[], { outcome: 'conflict', person: 'Kurt', current: {} }, { element: 'SAP ERP', entityId: 12, shapes: [own] })
    expect(made).toMatchObject({ id: 'n9', element: 'SAP ERP', reason: 'conflict', person: 'Kurt', entityId: 12 })
    expect(entryOf('n8', [], { outcome: 'limit' }, { element: 'X', shapes: [] }).reason).toBe('limit')
  })
})

describe('notes in the list and in "Apply" (US-165)', () => {
  const ownNote = { id: 'n1', text: 'Own text', color: 'blue', hiddenInExport: false, x: 1, y: 2, width: 160, height: 100, z: 3, links: ['s1', 'x'] }
  const noteEntry = (ops: unknown[]) => entry(ops, { element: 'Own text', shapes: [], entityId: undefined, notes: [ownNote as never] })

  it('describes a text change with the own and the current text, and a removed note as removed meanwhile', () => {
    const ops = [{ kind: 'note.set', target: 'n1', text: 'Own text', color: 'blue' }] as unknown as WireOperation[]
    expect(describeChanges(ops, { 'note:n1': { text: 'Theirs', color: 'green' } })).toEqual([
      { what: 'noteText', own: 'Own text', current: 'Theirs' },
      { what: 'noteColor', own: 'blue', current: 'green' },
    ])
    expect(describeChanges(ops, { 'note:n1': null })).toEqual([
      { what: 'noteText', own: 'Own text', current: '' },
      { what: 'noteColor', own: 'blue', current: '' },
    ])
  })

  it('sends the operations of a note that still exists unchanged', () => {
    const ops = [{ kind: 'note.set', target: 'n1', color: 'blue' }]
    expect(applyPlan(noteEntry(ops), world({ notes: new Set(['n1']) }))).toEqual(ops)
  })

  it('adds a note removed meanwhile again with its own state and the links of shapes that exist', () => {
    const plan = applyPlan(noteEntry([{ kind: 'note.set', target: 'n1', color: 'blue' }, { kind: 'note.link', target: 'n1', shapeId: 's1' }]), world({ notes: new Set() })) as unknown as Record<string, unknown>[]
    expect(plan.map((op) => op.kind)).toEqual(['note.add', 'note.link'])
    expect(plan[0]).toMatchObject({ target: 'n1', text: 'Own text', color: 'blue', z: 3 })
    expect(plan[1]).toMatchObject({ shapeId: 's1' })
  })

  it('names a note by its text: the first 40 characters are used by the list', () => {
    const named = entryOf('x', [{ kind: 'note.set', target: 'n1', color: 'blue' } as unknown as WireOperation], { outcome: 'conflict', person: 'Michael', current: {} }, { element: 'Own text', shapes: [] })
    expect(named.element).toBe('Own text')
    expect(named.reason).toBe('conflict')
  })
})