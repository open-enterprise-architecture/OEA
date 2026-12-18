import type { DiagramNote } from '../api/diagramView'
import type { WireOperation } from '../collab/session'

// The sticky notes of a diagram on the client (US-165, design D1 and D7 of us-165-diagram-notes-and-threads): the model of the notes,
// the application of the operations of the session to it (the own ones after the acknowledgement, those of the others when they
// arrive) and the operations of the editor. The server decides; the model follows what the server accepted.

export type NoteColor = DiagramNote['color']

export const NOTE_COLORS: readonly NoteColor[] = ['yellow', 'blue', 'green', 'pink', 'grey']

/** The limits of the contract: 4000 characters (code points) of text, 20 links per note, 500 notes per diagram. */
export const NOTE_LIMITS = { text: 4000, links: 20, notes: 500, z: 100_000, position: 100_000, sizeMin: 1, sizeMax: 10_000 }

/** The default size of a new note in pt. */
export const NOTE_DEFAULT_SIZE = { width: 160, height: 100 }

export interface NoteModel {
  id: string
  text: string
  color: NoteColor
  hiddenInExport: boolean
  x: number
  y: number
  width: number
  height: number
  z: number
  /** the shapes the note is linked to */
  links: string[]
}

type Op = Record<string, unknown>

export function fromView(note: DiagramNote): NoteModel {
  return {
    id: note.id,
    text: note.text,
    color: note.color,
    hiddenInExport: note.hiddenInExport,
    x: note.x,
    y: note.y,
    width: note.width,
    height: note.height,
    z: note.z,
    links: [...note.linkedShapeIds],
  }
}

/** The length of a text in code points, the unit of the contract. */
export function codePoints(text: string): number {
  return Array.from(text).length
}

/** Whether a text may be sent: 1 to 4000 code points and not only white space. */
export function validText(text: string): boolean {
  const length = codePoints(text)
  return length >= 1 && length <= NOTE_LIMITS.text && text.trim() !== ''
}

const ATTRIBUTES = ['text', 'color', 'hiddenInExport', 'x', 'y', 'width', 'height', 'z'] as const

/**
 * The notes after an operation of the session. Attributes merge one by one, so that a colour change of one person and a text change
 * of another both stay; a `shape.remove` drops the links to the shape; other kinds leave the notes as they are.
 */
export function applyOperation(notes: NoteModel[], op: Op): NoteModel[] {
  const kind = String(op.kind)
  const target = String(op.target)
  switch (kind) {
    case 'note.add':
      if (notes.some((note) => note.id === target)) return notes
      return [
        ...notes,
        {
          id: target,
          text: String(op.text ?? ''),
          color: (op.color as NoteColor | undefined) ?? 'yellow',
          hiddenInExport: op.hiddenInExport === true,
          x: Number(op.x),
          y: Number(op.y),
          width: Number(op.width),
          height: Number(op.height),
          z: typeof op.z === 'number' ? op.z : notes.reduce((top, note) => Math.max(top, note.z + 1), 0),
          links: [],
        },
      ]
    case 'note.set':
      return notes.map((note) => {
        if (note.id !== target) return note
        const next: Record<string, unknown> = { ...note }
        for (const attribute of ATTRIBUTES) {
          if (attribute in op) next[attribute] = op[attribute]
        }
        return next as unknown as NoteModel
      })
    case 'note.remove':
      return notes.filter((note) => note.id !== target)
    case 'note.link':
      return notes.map((note) => (note.id === target && !note.links.includes(String(op.shapeId)) ? { ...note, links: [...note.links, String(op.shapeId)] } : note))
    case 'note.unlink':
      return notes.map((note) => (note.id === target ? { ...note, links: note.links.filter((id) => id !== String(op.shapeId)) } : note))
    case 'shape.remove':
      return notes.some((note) => note.links.includes(target)) ? notes.map((note) => (note.links.includes(target) ? { ...note, links: note.links.filter((id) => id !== target) } : note)) : notes
    default:
      return notes
  }
}

/** Whether an operation of the session changes notes. */
export function touchesNotes(op: Op): boolean {
  const kind = String(op.kind)
  return kind.startsWith('note.') || kind === 'shape.remove'
}

/** The operation that adds a note; position and size are in pt. */
export function addOperation(id: string, text: string, box: { x: number; y: number; width: number; height: number }, color: NoteColor = 'yellow'): WireOperation {
  return { kind: 'note.add', target: id, text, color, ...box } as unknown as WireOperation
}

/**
 * The inverse of an accepted note operation, carrying `undoOf`: the old values of the acknowledgement restore a `note.set`, a
 * removal becomes the addition of the note with its old state (the links follow as further operations, see `inverseOfRemoval`).
 */
export function inverseOfNote(op: Op, old: Op, serverSeq: number): WireOperation | undefined {
  const kind = String(op.kind)
  const target = String(op.target)
  switch (kind) {
    case 'note.add':
      return { kind: 'note.remove', target, undoOf: serverSeq } as unknown as WireOperation
    case 'note.set': {
      const inverse: Op = { kind, target, undoOf: serverSeq }
      for (const attribute of ATTRIBUTES) {
        if (attribute in op) inverse[attribute] = old[attribute]
      }
      return inverse as unknown as WireOperation
    }
    case 'note.remove':
      return {
        kind: 'note.add',
        target,
        text: old.text,
        color: old.color,
        hiddenInExport: old.hiddenInExport,
        x: old.x,
        y: old.y,
        width: old.width,
        height: old.height,
        z: old.z,
        undoOf: serverSeq,
      } as unknown as WireOperation
    case 'note.link':
      return { kind: 'note.unlink', target, shapeId: op.shapeId, undoOf: serverSeq } as unknown as WireOperation
    case 'note.unlink':
      return { kind: 'note.link', target, shapeId: op.shapeId, undoOf: serverSeq } as unknown as WireOperation
    default:
      return undefined
  }
}

/** The links a removed note had, as the operations that restore them after its addition; only shapes that still exist. */
export function linkOperations(target: string, old: Op, serverSeq: number, shapeExists: (id: string) => boolean): WireOperation[] {
  const links = Array.isArray(old.links) ? (old.links as unknown[]).map(String) : []
  return links.filter(shapeExists).map((shapeId) => ({ kind: 'note.link', target, shapeId, undoOf: serverSeq }) as unknown as WireOperation)
}

/** The first characters of a text, to name a note in a list (40 characters). */
export function nameOf(text: string): string {
  const characters = Array.from(text.replace(/\s+/g, ' ').trim())
  return characters.length > 40 ? `${characters.slice(0, 40).join('')}…` : characters.join('')
}

/**
 * The operations that turn the confirmed notes into the shown ones (US-165, offline editing of notes, design D1): removals first, then
 * additions with their links, then the changed attributes and links. Links to shapes that do not exist in the shown state are left out:
 * the server drops them with the shape.
 */
export function noteOperationsBetween(base: NoteModel[], shown: NoteModel[], shapeExists: (id: string) => boolean): WireOperation[] {
  const ops: Op[] = []
  const baseById = new Map(base.map((note) => [note.id, note]))
  const shownIds = new Set(shown.map((note) => note.id))
  for (const note of base) {
    if (!shownIds.has(note.id)) ops.push({ kind: 'note.remove', target: note.id })
  }
  for (const note of shown) {
    const before = baseById.get(note.id)
    const links = note.links.filter(shapeExists)
    if (!before) {
      ops.push({ kind: 'note.add', target: note.id, text: note.text, color: note.color, hiddenInExport: note.hiddenInExport, x: note.x, y: note.y, width: note.width, height: note.height, z: note.z })
      links.forEach((shapeId) => ops.push({ kind: 'note.link', target: note.id, shapeId }))
      continue
    }
    const set: Op = {}
    for (const attribute of ATTRIBUTES) {
      if (note[attribute] !== before[attribute]) set[attribute] = note[attribute]
    }
    if (Object.keys(set).length > 0) ops.push({ kind: 'note.set', target: note.id, ...set })
    links.filter((id) => !before.links.includes(id)).forEach((shapeId) => ops.push({ kind: 'note.link', target: note.id, shapeId }))
    before.links.filter((id) => shapeExists(id) && !note.links.includes(id)).forEach((shapeId) => ops.push({ kind: 'note.unlink', target: note.id, shapeId }))
  }
  return ops as unknown as WireOperation[]
}
