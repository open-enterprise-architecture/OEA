import type { WireOperation } from '../collab/session'
import type { UndoEntry } from '../collab/undo'
import type { CanvasLine, CanvasShape } from '../state/canvasModel'
import type { CanvasEdge } from '../state/edgeModel'
import { applyOperation as applyNoteOperation } from '../notes/noteModel'
import type { KeptDeletion, ShownState } from './offlineContent'

// Changes of the shown state that are made locally while the session is lost (US-164, design D9 and D10 of us-164-offline-diagram-editing):
// the deletion of an entity from the shown state, and the inverse of a confirmed gesture applied to it. Both leave the confirmed state as it is.

type Op = Record<string, unknown>

/** The entity and its known children: the shapes whose parent chain leads to the entity. */
function withChildren(shapes: CanvasShape[], entityId: number): Set<number> {
  const ids = new Set<number>([entityId])
  let grown = true
  while (grown) {
    grown = false
    for (const shape of shapes) {
      if (shape.entityId !== undefined && !ids.has(shape.entityId) && shape.parentEntityId != null && ids.has(shape.parentEntityId)) {
        ids.add(shape.entityId)
        grown = true
      }
    }
  }
  return ids
}

/**
 * Takes an entity out of the shown state: its shapes, those of its known children, the edges that end at those shapes or belong to their
 * connections, the lines and the unsaved changes of the entities. What was taken is returned, to bring it back (D10).
 */
export function removeEntity(state: ShownState, entityId: number): { state: ShownState; taken: Pick<KeptDeletion, 'shapes' | 'edges' | 'lines' | 'edit'> } {
  const ids = withChildren(state.shapes, entityId)
  const shapes = state.shapes.filter((shape) => shape.entityId !== undefined && ids.has(shape.entityId))
  const gone = new Set(shapes.map((shape) => shape.id))
  const edges = state.edges.filter((edge) => (edge.connectionId !== undefined && ids.has(edge.connectionId)) || gone.has(edge.sourceShapeId) || gone.has(edge.targetShapeId))
  const edgeIds = new Set(edges.map((edge) => edge.id))
  const lines = state.lines.filter((line) => gone.has(line.parentShapeId) || gone.has(line.childShapeId))
  const lineIds = new Set(lines.map((line) => line.id))
  const free = (shape: CanvasShape): CanvasShape => (shape.parentShapeId && gone.has(shape.parentShapeId) ? { ...shape, parentShapeId: undefined } : shape)
  return {
    state: {
      ...state,
      shapes: state.shapes.filter((shape) => !gone.has(shape.id)).map(free),
      edges: state.edges.filter((edge) => !edgeIds.has(edge.id)),
      lines: state.lines.filter((line) => !lineIds.has(line.id)),
      edits: Object.fromEntries(Object.entries(state.edits).filter(([id]) => !ids.has(Number(id)))),
      parents: Object.fromEntries(Object.entries(state.parents).filter(([id]) => !ids.has(Number(id)))),
    },
    taken: { shapes, edges, lines, edit: state.edits[entityId] },
  }
}

/** The inverse applied to the shown state, or `refused` when it cannot be done offline. */
export type InverseResult = { ok: true; state: ShownState; kept?: KeptDeletion } | { ok: false; reason: 'cannot-undo' }

const orientation = (value: unknown): 'vertical' | undefined => (value === 'vertical' ? 'vertical' : undefined)

/**
 * Applies the inverse operations of a confirmed gesture to the shown state (D9). A creation undone is removed locally and returned as a
 * kept `entity.delete` with `undoOf`; a gesture that cannot be undone offline is refused.
 */
export function applyInverse(state: ShownState, entry: UndoEntry): InverseResult {
  if (entry.blocked) return { ok: false, reason: 'cannot-undo' }
  let next: ShownState = state
  let kept: KeptDeletion | undefined
  for (const op of entry.inverse as unknown as Op[]) {
    const target = String(op.target)
    switch (op.kind) {
      case 'shape.set': {
        next = {
          ...next,
          shapes: next.shapes.map((shape) => {
            if (shape.id !== target) return shape
            const changed: CanvasShape = { ...shape }
            for (const key of ['x', 'y', 'width', 'height'] as const) if (key in op && typeof op[key] === 'number') changed[key] = op[key] as number
            if ('parentShapeId' in op) changed.parentShapeId = typeof op.parentShapeId === 'string' ? op.parentShapeId : undefined
            if ('collapsed' in op) changed.collapsed = op.collapsed === true ? true : undefined
            if ('orientation' in op) changed.orientation = orientation(op.orientation)
            return changed
          }),
        }
        break
      }
      case 'edge.set':
        next = {
          ...next,
          edges: next.edges.map((edge) =>
            edge.id === target ? { ...edge, ...('points' in op ? { points: (op.points as CanvasEdge['points']) ?? [] } : {}), ...('routing' in op ? { routing: op.routing as CanvasEdge['routing'] } : {}) } : edge,
          ),
        }
        break
      case 'entity.parent': {
        const id = Number(target)
        const parent = typeof op.parentEntityId === 'number' ? { entityId: op.parentEntityId } : typeof op.parent === 'number' ? { entityId: op.parent } : null
        next = { ...next, parents: { ...next.parents, [id]: { version: next.parents[id]?.version ?? next.edits[id]?.version ?? 1, parent } } }
        break
      }
      case 'entity.set': {
        const id = Number(target)
        const before = next.edits[id] ?? { version: 1, properties: {} }
        const attribute = String(op.attribute)
        const value = op.value === null || op.value === undefined ? '' : String(op.value)
        const edit = attribute === 'name' ? { ...before, name: value } : attribute === 'description' ? { ...before, description: value } : { ...before, properties: { ...before.properties, [attribute.replace(/^value:/, '')]: value } }
        next = { ...next, edits: { ...next.edits, [id]: edit } }
        break
      }
      case 'shape.remove': {
        const gone = new Set([target])
        next = {
          ...next,
          shapes: next.shapes.filter((shape) => shape.id !== target).map((shape) => (shape.parentShapeId === target ? { ...shape, parentShapeId: undefined } : shape)),
          edges: next.edges.filter((edge) => !gone.has(edge.sourceShapeId) && !gone.has(edge.targetShapeId)),
          lines: next.lines.filter((line) => !gone.has(line.parentShapeId) && !gone.has(line.childShapeId)),
        }
        break
      }
      case 'edge.remove':
        next = { ...next, edges: next.edges.filter((edge) => edge.id !== target) }
        break
      case 'line.remove':
        next = { ...next, lines: next.lines.filter((line) => line.id !== target) }
        break
      case 'shape.add': {
        const shape = entry.removed?.shapes.find((candidate) => candidate.id === target)
        if (!shape) return { ok: false, reason: 'cannot-undo' }
        if (!next.shapes.some((candidate) => candidate.id === target)) next = { ...next, shapes: [...next.shapes, shape] }
        break
      }
      case 'edge.add': {
        const edge = entry.removed?.edges.find((candidate) => candidate.id === target)
        if (!edge) return { ok: false, reason: 'cannot-undo' }
        if (!next.edges.some((candidate) => candidate.id === target)) next = { ...next, edges: [...next.edges, edge] }
        break
      }
      case 'line.add': {
        const line = entry.removed?.lines.find((candidate) => candidate.id === target)
        if (!line) return { ok: false, reason: 'cannot-undo' }
        if (!next.lines.some((candidate) => candidate.id === target)) next = { ...next, lines: [...next.lines, line] }
        break
      }
      case 'note.add':
      case 'note.set':
      case 'note.remove':
      case 'note.link':
      case 'note.unlink':
        next = { ...next, notes: applyNoteOperation(next.notes ?? [], op) }
        break
      case 'entity.delete': {
        // the undo of an own creation: removed locally, kept as `entity.delete` with `undoOf`
        const id = Number(target)
        const removed = removeEntity(next, id)
        const name = next.shapes.find((shape) => shape.entityId === id)?.name ?? next.edges.find((edge) => edge.connectionId === id)?.name ?? String(id)
        next = removed.state
        kept = { kind: 'undo-creation', entityId: id, name, undoOf: typeof op.undoOf === 'number' ? op.undoOf : undefined, ...removed.taken }
        break
      }
      default:
        return { ok: false, reason: 'cannot-undo' }
    }
  }
  return { ok: true, state: next, ...(kept ? { kept } : {}) }
}

export type { CanvasLine, WireOperation }
