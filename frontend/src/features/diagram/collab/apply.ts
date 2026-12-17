import { CANVAS_LIMITS } from '../api/diagramView'
import type { DropReason, Operation } from './operations'

// The application of an operation in server order (design D2 of us-160-collaboration-spike): per attribute the operation with
// the higher serverSeq wins, a deleted shape stays deleted, and the result depends only on the previous state and the
// operation, the same in the Java prototype of the relay (backend test scope).

export interface CollabShape {
  id: string
  entityId: number
  x: number
  y: number
  width: number
  height: number
  /** The tombstone: a deleted shape is kept so that later operations on it are dropped as `deleted`. */
  deleted: boolean
}

export interface CollabState {
  /** All shapes the diagram ever had, deleted ones as tombstones. */
  shapes: Map<string, CollabShape>
  /** The name of every entity of the repository that shapes may show. */
  names: Map<number, string>
}

export function emptyState(names: Iterable<[number, string]> = []): CollabState {
  return { shapes: new Map(), names: new Map(names) }
}

/** A copy that shares the (never mutated) shape objects. */
export function cloneState(state: CollabState): CollabState {
  return { shapes: new Map(state.shapes), names: new Map(state.names) }
}

/** A value with at most two decimals (a float such as 12.34 is checked by its rounded hundredths). */
function twoDecimals(value: number): boolean {
  return Math.abs(value * 100 - Math.round(value * 100)) < 1e-6
}

function coordinate(value: number): boolean {
  return Number.isFinite(value) && Math.abs(value) <= CANVAS_LIMITS.position && twoDecimals(value)
}

function extent(value: number): boolean {
  return Number.isFinite(value) && value >= CANVAS_LIMITS.sizeMin && value <= CANVAS_LIMITS.sizeMax && twoDecimals(value)
}

/** Not blank and within the length of an entity name. */
function nameValid(name: string): boolean {
  return name.trim().length > 0 && name.length <= CANVAS_LIMITS.entityName
}

/** Whether a shape of the diagram, deleted or not, shows the entity. */
function shown(state: CollabState, entityId: number): boolean {
  for (const shape of state.shapes.values()) {
    if (shape.entityId === entityId) return true
  }
  return false
}

/** Applies the operation to the state in place; returns the drop reason, or `undefined` when it was applied. A dropped operation changes nothing. */
export function applyInPlace(state: CollabState, op: Operation): DropReason | undefined {
  switch (op.kind) {
    case 'shape.add': {
      if (state.shapes.has(op.shapeId)) return 'duplicate'
      if (!state.names.has(op.entityId)) return 'unknown'
      if (!coordinate(op.x) || !coordinate(op.y) || !extent(op.width) || !extent(op.height)) return 'invalid'
      state.shapes.set(op.shapeId, { id: op.shapeId, entityId: op.entityId, x: op.x, y: op.y, width: op.width, height: op.height, deleted: false })
      return undefined
    }
    case 'shape.move': {
      const shape = state.shapes.get(op.shapeId)
      if (!shape) return 'unknown'
      if (shape.deleted) return 'deleted'
      if (!coordinate(op.x) || !coordinate(op.y)) return 'invalid'
      state.shapes.set(shape.id, { ...shape, x: op.x, y: op.y })
      return undefined
    }
    case 'shape.resize': {
      const shape = state.shapes.get(op.shapeId)
      if (!shape) return 'unknown'
      if (shape.deleted) return 'deleted'
      if (!extent(op.width) || !extent(op.height)) return 'invalid'
      state.shapes.set(shape.id, { ...shape, width: op.width, height: op.height })
      return undefined
    }
    case 'shape.delete': {
      const shape = state.shapes.get(op.shapeId)
      if (!shape) return 'unknown'
      if (shape.deleted) return 'deleted'
      state.shapes.set(shape.id, { ...shape, deleted: true })
      return undefined
    }
    case 'entity.rename': {
      if (!shown(state, op.entityId)) return 'unknown'
      if (!nameValid(op.name)) return 'invalid'
      state.names.set(op.entityId, op.name)
      return undefined
    }
  }
}

export interface ApplyResult {
  state: CollabState
  dropped: DropReason | undefined
}

/** The pure form: a new state, or the unchanged one with the reason when the operation is dropped. */
export function applyOperation(state: CollabState, op: Operation): ApplyResult {
  const next = cloneState(state)
  const dropped = applyInPlace(next, op)
  return dropped ? { state, dropped } : { state: next, dropped: undefined }
}

/** The shapes that are not deleted, in the order they were added. */
export function visibleShapes(state: CollabState): CollabShape[] {
  return [...state.shapes.values()].filter((shape) => !shape.deleted)
}

/** Compares two states by value (shapes in any order). */
export function sameState(a: CollabState, b: CollabState): boolean {
  if (a.shapes.size !== b.shapes.size || a.names.size !== b.names.size) return false
  for (const [id, shape] of a.shapes) {
    const other = b.shapes.get(id)
    if (!other || other.entityId !== shape.entityId || other.x !== shape.x || other.y !== shape.y || other.width !== shape.width || other.height !== shape.height || other.deleted !== shape.deleted) return false
  }
  for (const [id, name] of a.names) {
    if (b.names.get(id) !== name) return false
  }
  return true
}
