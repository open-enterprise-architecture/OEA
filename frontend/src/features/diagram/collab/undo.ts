import type { SubmitResult, WireOperation } from './session'

// The undo of the own gestures (design D9 of us-162-diagram-co-editing): the last 100 accepted own gestures are kept with the old
// values of the acknowledgement; "Undo" sends the inverse as one batch whose operations carry `undoOf`, the `serverSeq` they undo.

/** The gestures kept for undo. */
export const MAX_UNDO = 100

export interface UndoEntry {
  /** the inverse operations, each already carrying `undoOf` */
  inverse: WireOperation[]
}

type Op = Record<string, unknown>

/** The attributes an operation of the kind writes, by the keys of the old values of `ack`. */
const SET_ATTRIBUTES: Record<string, string[]> = {
  'shape.set': ['x', 'y', 'width', 'height', 'parentShapeId', 'collapsed', 'orientation'],
  'edge.set': ['points'],
  'entity.parent': ['parent'],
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
      return { kind: 'edge.add', target, undoOf: serverSeq } as WireOperation
    case 'line.remove':
      return { kind: 'line.add', target, undoOf: serverSeq } as WireOperation
    default:
      return undefined
  }
}

export function createUndoStack() {
  const entries: UndoEntry[] = []

  /** Keeps an accepted gesture; `ops` and the acknowledgement are those of one message. A gesture without an inverse is not kept. */
  function record(ops: WireOperation[], result: Extract<SubmitResult, { ok: true }>) {
    const inverse: WireOperation[] = []
    for (let index = ops.length - 1; index >= 0; index--) {
      const one = inverseOf(ops[index] as unknown as Op, (result.old[index] ?? {}) as Op, result.serverSeq + index, result.created)
      if (!one) {
        return
      }
      inverse.push(one)
    }
    entries.push({ inverse })
    if (entries.length > MAX_UNDO) {
      entries.shift()
    }
  }

  function peek(): UndoEntry | undefined {
    return entries[entries.length - 1]
  }

  /** Takes the last gesture off the stack (after it was undone, or dropped because it cannot be undone any more). */
  function drop(): UndoEntry | undefined {
    return entries.pop()
  }

  return { record, peek, drop, size: () => entries.length, clear: () => (entries.length = 0) }
}

export type UndoStack = ReturnType<typeof createUndoStack>
