import type { SubmitResult, WireOperation } from './session'
import type { CanvasLine, CanvasShape } from '../state/canvasModel'
import type { CanvasEdge } from '../state/edgeModel'
import type { ShownState } from '../offline/offlineContent'
import { inverseOfNote, linkOperations } from '../notes/noteModel'

// The undo of the own gestures (design D9 of us-162-diagram-co-editing): the last 100 accepted own gestures are kept with the old
// values of the acknowledgement; "Undo" sends the inverse as one batch whose operations carry `undoOf`, the `serverSeq` they undo.

/** The gestures kept for undo. */
export const MAX_UNDO = 100

export interface UndoEntry {
  /** the inverse operations, each already carrying `undoOf` */
  inverse: WireOperation[]
  /** an entry made while offline (US-164, design D9): the shown state before the gesture, which the undo restores */
  offline?: ShownState
  /** a gesture that stays not undoable (a deletion from the repository): it takes its place in the history and says so when it is undone */
  blocked?: boolean
  /** what the gesture removed, to bring it back when its inverse is applied to the shown state offline */
  removed?: { shapes: CanvasShape[]; edges: CanvasEdge[]; lines: CanvasLine[] }
}

type Op = Record<string, unknown>

/** The attributes an operation of the kind writes, by the keys of the old values of `ack`. */
const SET_ATTRIBUTES: Record<string, string[]> = {
  'shape.set': ['x', 'y', 'width', 'height', 'parentShapeId', 'collapsed', 'orientation'],
  'edge.set': ['points', 'routing'],
  'entity.parent': ['parent'],
}

function picked(from: Op, keys: string[]): Op {
  return Object.fromEntries(keys.filter((key) => key in from).map((key) => [key, from[key]]))
}

/**
 * The inverse of an accepted operation, or `undefined` for one that cannot be undone ({@code entity.delete}, which is a deletion
 * from the repository, and operations of kinds without an inverse). `serverSeq` is the number the server gave the operation.
 */
export function inverseOf(op: Op, old: Op, serverSeq: number, created: Record<string, number> = {}): WireOperation | undefined {
  const kind = op.kind as string
  const target = op.target as string
  switch (kind) {
    case 'shape.set':
    case 'edge.set':
    case 'entity.parent': {
      const inverse: Op = { kind, target, undoOf: serverSeq }
      for (const attribute of SET_ATTRIBUTES[kind]) {
        if (attribute in op) {
          inverse[attribute] = old[attribute] ?? null
        }
      }
      return inverse as WireOperation
    }
    case 'entity.set':
      return { kind, target, attribute: op.attribute, value: old.value ?? old[op.attribute as string] ?? null, undoOf: serverSeq } as WireOperation
    case 'entity.create':
    case 'connection.create': {
      // the undo of an own creation deletes the entity again; the server refuses it when another person changed or referenced it
      const id = created[String(op.newEntityKey ?? op.newConnectionKey)]
      return id === undefined ? undefined : ({ kind: 'entity.delete', target: String(id), undoOf: serverSeq } as WireOperation)
    }
    case 'shape.add':
      return { kind: 'shape.remove', target, undoOf: serverSeq } as WireOperation
    case 'edge.add':
      return { kind: 'edge.remove', target, undoOf: serverSeq } as WireOperation
    case 'line.add':
      return { kind: 'line.remove', target, undoOf: serverSeq } as WireOperation
    case 'shape.remove':
      return { kind: 'shape.add', target, undoOf: serverSeq } as WireOperation
    case 'edge.remove':
      // the line comes back between the same shapes, with its bend points and its course; the server needs them all (design D1 of us-122)
      return { ...picked(old, ['connectionId', 'sourceShapeId', 'targetShapeId', 'points', 'routing']), kind: 'edge.add', target, undoOf: serverSeq } as unknown as WireOperation
    case 'line.remove':
      return { ...picked(old, ['parentShapeId', 'childShapeId']), kind: 'line.add', target, undoOf: serverSeq } as unknown as WireOperation
    default:
      return kind.startsWith('note.') ? inverseOfNote(op, old, serverSeq) : undefined
  }
}

export function createUndoStack() {
  const entries: UndoEntry[] = []

  /** Keeps an accepted gesture; `ops` and the acknowledgement are those of one message. A gesture without an inverse is not kept. */
  function record(ops: WireOperation[], result: Extract<SubmitResult, { ok: true }>, removed?: UndoEntry['removed'], shapeExists: (id: string) => boolean = () => true) {
    const inverse: WireOperation[] = []
    for (let index = ops.length - 1; index >= 0; index--) {
      const op = ops[index] as unknown as Op
      let one = inverseOf(op, (result.old[index] ?? {}) as Op, result.serverSeq + index, result.created)
      if (!one) {
        return
      }
      // the shape of a removal is added again with its place and size, which the server needs to place it (design D1 of us-165)
      if (op.kind === 'shape.remove') {
        const shape = removed?.shapes.find((candidate) => candidate.id === String(op.target))
        if (shape && shape.entityId !== undefined) {
          one = { ...(one as unknown as Op), entityId: shape.entityId, x: shape.x, y: shape.y, width: shape.width, height: shape.height, ...(shape.parentShapeId ? { parentShapeId: shape.parentShapeId } : {}), ...(shape.collapsed ? { collapsed: true } : {}), ...(shape.orientation ? { orientation: shape.orientation } : {}) } as unknown as WireOperation
        }
      }
      inverse.push(one)
      // the undo of a note removal adds the note again and links the shapes that still exist (design D1 of us-165)
      if (op.kind === 'note.remove') {
        inverse.push(...linkOperations(String(op.target), (result.old[index] ?? {}) as Op, result.serverSeq + index, shapeExists))
      }
      // the undo of a shape removal links the notes again that pointed to the shape (`noteLinks` of the cascade, design D1 of us-165)
      if (op.kind === 'shape.remove') {
        const cascade = ((result.old[index] ?? {}) as { cascade?: { noteLinks?: { noteId: string; shapeId: string }[] } }).cascade
        for (const link of cascade?.noteLinks ?? []) {
          if (link.shapeId === String(op.target)) inverse.push({ kind: 'note.link', target: link.noteId, shapeId: link.shapeId, undoOf: result.serverSeq + index } as unknown as WireOperation)
        }
      }
    }
    push({ inverse, ...(removed ? { removed } : {}) })
  }

  function push(entry: UndoEntry) {
    entries.push(entry)
    if (entries.length > MAX_UNDO) {
      entries.shift()
    }
  }

  /** Keeps a gesture made offline: the shown state before it. */
  function recordOffline(state: ShownState) {
    push({ inverse: [], offline: state })
  }

  /** Keeps a gesture that cannot be undone, so that it stands between the gestures before and after it. */
  function recordBlocked() {
    push({ inverse: [], blocked: true })
  }

  /** After the merge the offline entries are gone: the replay sends groups per element, not gestures (design D9). */
  function dropOffline() {
    const kept = entries.filter((entry) => entry.offline === undefined)
    entries.splice(0, entries.length, ...kept)
  }

  function peek(): UndoEntry | undefined {
    return entries[entries.length - 1]
  }

  /** Takes the last gesture off the stack (after it was undone, or dropped because it cannot be undone any more). */
  function drop(): UndoEntry | undefined {
    return entries.pop()
  }

  return { record, recordOffline, recordBlocked, dropOffline, peek, drop, size: () => entries.length, clear: () => (entries.length = 0) }
}

export type UndoStack = ReturnType<typeof createUndoStack>
