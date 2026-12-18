import { describe, expect, it } from 'vitest'
import { createUndoStack, inverseOf } from '../collab/undo'
import type { SubmitResult, WireOperation } from '../collab/session'
import { applyOperation, codePoints, fromView, inverseOfNote, linkOperations, nameOf, noteOperationsBetween, validText, type NoteModel } from './noteModel'

// spec diagram/diagram-notes "Sticky notes as co-edited elements" and "Log, versions, undo and offline of notes" (US-165, design D1)
const note = (overrides: Partial<NoteModel> = {}): NoteModel => ({ id: 'n1', text: 'Check', color: 'yellow', hiddenInExport: false, x: 10, y: 20, width: 160, height: 100, z: 0, links: [], ...overrides })

describe('note texts', () => {
  it.each([
    [1, true],
    [4000, true],
    [0, false],
    [4001, false],
  ])('a text of %i characters is valid: %s', (length, valid) => {
    expect(validText('a'.repeat(length))).toBe(valid)
  })

  it('counts code points and not UTF-16 units: 4000 emoji are valid and 4001 are not', () => {
    expect(codePoints('😀'.repeat(4000))).toBe(4000)
    expect(validText('😀'.repeat(4000))).toBe(true)
    expect(validText('😀'.repeat(4001))).toBe(false)
  })

  it('refuses white space only', () => {
    expect(validText('   \n ')).toBe(false)
  })

  it('names a note by the first 40 characters', () => {
    expect(nameOf('a'.repeat(40))).toBe('a'.repeat(40))
    expect(nameOf('a'.repeat(41))).toBe(`${'a'.repeat(40)}…`)
  })
})

describe('applying operations to the notes', () => {
  it('adds a note once and sets the default drawing order above the others', () => {
    const added = applyOperation([note({ z: 4 })], { kind: 'note.add', target: 'n2', text: 'New', x: 1, y: 2, width: 3, height: 4 })
    expect(added.map((entry) => [entry.id, entry.z, entry.color])).toEqual([['n1', 4, 'yellow'], ['n2', 5, 'yellow']])
    expect(applyOperation(added, { kind: 'note.add', target: 'n2', text: 'Again', x: 1, y: 2, width: 3, height: 4 })).toHaveLength(2)
  })

  it('merges attributes of two operations: a colour of one person and a text of another both stay', () => {
    let notes = [note()]
    notes = applyOperation(notes, { kind: 'note.set', target: 'n1', color: 'pink' })
    notes = applyOperation(notes, { kind: 'note.set', target: 'n1', text: 'Changed' })
    expect(notes[0]).toMatchObject({ color: 'pink', text: 'Changed', x: 10 })
  })

  it('links and unlinks a shape once', () => {
    let notes = applyOperation([note()], { kind: 'note.link', target: 'n1', shapeId: 's1' })
    notes = applyOperation(notes, { kind: 'note.link', target: 'n1', shapeId: 's1' })
    expect(notes[0].links).toEqual(['s1'])
    notes = applyOperation(notes, { kind: 'note.unlink', target: 'n1', shapeId: 's1' })
    expect(notes[0].links).toEqual([])
  })

  it('drops the links of a removed shape and leaves other notes alone', () => {
    const notes = [note({ links: ['s1', 's2'] }), note({ id: 'n2', links: ['s2'] })]
    const after = applyOperation(notes, { kind: 'shape.remove', target: 's1' })
    expect(after[0].links).toEqual(['s2'])
    expect(after[1]).toBe(notes[1])
  })

  it('removes a note and ignores other operations', () => {
    expect(applyOperation([note()], { kind: 'note.remove', target: 'n1' })).toEqual([])
    const notes = [note()]
    expect(applyOperation(notes, { kind: 'shape.set', target: 's1', x: 1 })).toBe(notes)
  })

  it('reads a note of the view', () => {
    const read = fromView({ id: 'n1', text: 't', color: 'grey', hiddenInExport: true, x: 1, y: 2, width: 3, height: 4, z: 5, linkedShapeIds: ['s1'] } as never)
    expect(read).toEqual({ id: 'n1', text: 't', color: 'grey', hiddenInExport: true, x: 1, y: 2, width: 3, height: 4, z: 5, links: ['s1'] })
  })
})

describe('the inverses of note operations', () => {
  it('turns an addition into a removal and a link into an unlink and back', () => {
    expect(inverseOfNote({ kind: 'note.add', target: 'n1' }, {}, 7)).toEqual({ kind: 'note.remove', target: 'n1', undoOf: 7 })
    expect(inverseOfNote({ kind: 'note.link', target: 'n1', shapeId: 's1' }, {}, 8)).toEqual({ kind: 'note.unlink', target: 'n1', shapeId: 's1', undoOf: 8 })
    expect(inverseOfNote({ kind: 'note.unlink', target: 'n1', shapeId: 's1' }, {}, 9)).toEqual({ kind: 'note.link', target: 'n1', shapeId: 's1', undoOf: 9 })
  })

  it('restores the old values of a set, only for the attributes it changed', () => {
    expect(inverseOfNote({ kind: 'note.set', target: 'n1', text: 'B', x: 5 }, { text: 'A', x: 1 }, 3)).toEqual({ kind: 'note.set', target: 'n1', text: 'A', x: 1, undoOf: 3 })
  })

  it('turns a removal into the addition with the old state', () => {
    const old = { text: 'A', color: 'blue', hiddenInExport: true, x: 1, y: 2, width: 3, height: 4, z: 5, links: ['s1', 's2'] }
    expect(inverseOfNote({ kind: 'note.remove', target: 'n1' }, old, 4)).toMatchObject({ kind: 'note.add', target: 'n1', text: 'A', color: 'blue', hiddenInExport: true, z: 5, undoOf: 4 })
    expect(linkOperations('n1', old, 4, (id) => id === 's1').map((op) => (op as unknown as { shapeId: string }).shapeId)).toEqual(['s1'])
  })

  it('is reached through the undo of the session and has no inverse for other kinds', () => {
    expect(inverseOf({ kind: 'note.add', target: 'n1' }, {}, 2)).toEqual({ kind: 'note.remove', target: 'n1', undoOf: 2 })
    expect(inverseOfNote({ kind: 'shape.set', target: 's' }, {}, 1)).toBeUndefined()
  })

  it('keeps the undo of a removal as the addition followed by the links of the shapes that still exist', () => {
    const stack = createUndoStack()
    const result: Extract<SubmitResult, { ok: true }> = { ok: true, serverSeq: 10, lastServerSeq: 10, diagramVersion: 3, old: [{ text: 'A', color: 'yellow', hiddenInExport: false, x: 1, y: 2, width: 3, height: 4, z: 0, links: ['s1', 's2'] }], created: {} }
    stack.record([{ kind: 'note.remove', target: 'n1' } as unknown as WireOperation], result, undefined, (id) => id === 's2')
    const inverse = stack.peek()?.inverse as unknown as { kind: string; shapeId?: string }[]
    expect(inverse.map((op) => [op.kind, op.shapeId])).toEqual([['note.add', undefined], ['note.link', 's2']])
  })
})

describe('noteOperationsBetween (offline editing of notes)', () => {
  const exists = (id: string) => id !== 'gone'
  const kinds = (ops: WireOperation[]) => ops.map((op) => (op as unknown as { kind: string }).kind)

  it('has no operation for equal notes', () => {
    expect(noteOperationsBetween([note()], [note()], exists)).toEqual([])
  })

  it('removes, adds with the links of existing shapes, and sets only the changed attributes', () => {
    const base = [note({ id: 'a' }), note({ id: 'b', color: 'yellow', text: 'Old' })]
    const shown = [note({ id: 'b', color: 'blue', text: 'Old' }), note({ id: 'c', links: ['s1', 'gone'] })]
    const ops = noteOperationsBetween(base, shown, exists) as unknown as Record<string, unknown>[]
    expect(kinds(ops as unknown as WireOperation[])).toEqual(['note.remove', 'note.set', 'note.add', 'note.link'])
    expect(ops[0]).toEqual({ kind: 'note.remove', target: 'a' })
    expect(ops[3]).toEqual({ kind: 'note.link', target: 'c', shapeId: 's1' })
    expect(ops[1]).toEqual({ kind: 'note.set', target: 'b', color: 'blue' })
  })

  it('links and unlinks shapes, and leaves the links to removed shapes to the server', () => {
    const base = [note({ links: ['s1', 'gone'] })]
    const shown = [note({ links: ['s2'] })]
    const ops = noteOperationsBetween(base, shown, exists) as unknown as Record<string, unknown>[]
    expect(ops).toEqual([
      { kind: 'note.link', target: 'n1', shapeId: 's2' },
      { kind: 'note.unlink', target: 'n1', shapeId: 's1' },
    ])
  })

  it.each(['text', 'color', 'hiddenInExport', 'x', 'y', 'width', 'height', 'z'] as const)('names the changed attribute %s only', (attribute) => {
    const value = { text: 'New', color: 'pink', hiddenInExport: true, x: 99, y: 98, width: 97, height: 96, z: 5 }[attribute]
    expect(noteOperationsBetween([note()], [note({ [attribute]: value })], exists)).toEqual([{ kind: 'note.set', target: 'n1', [attribute]: value }])
  })
})