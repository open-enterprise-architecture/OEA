import { limitPosition, ptToPx, pxToPt } from '../state/canvasModel'
import { visibleShapes, type CollabState } from './apply'
import type { OperationDraft } from './operations'

// The adapter between the displayed state of a participant and Vue Flow (design D4 of us-160-collaboration-spike). The canvas
// takes its nodes as a computed list, so a recomputation during a drag would set the dragged node back to the computed
// position. While the participant drags a shape (node-drag-start to node-drag-stop) the adapter therefore emits for that node
// the last position Vue Flow reported for it and updates all other nodes; at the release it creates the shape.move.

export interface FlowPosition {
  x: number
  y: number
}

/** A node of the canvas: positions and sizes in px. */
export interface CollabNode {
  id: string
  type: 'collab'
  position: FlowPosition
  style: { width: string; height: string }
  data: { name: string }
}

export class CanvasAdapter {
  private dragged: { id: string; position: FlowPosition } | undefined

  /** The ID of the shape the participant is dragging; none after the release or when a remote delete ended the drag. */
  get draggedId(): string | undefined {
    return this.dragged?.id
  }

  /** The nodes of the displayed state; the dragged one stays where Vue Flow last reported it. */
  nodes(state: CollabState): CollabNode[] {
    return visibleShapes(state).map((shape) => ({
      id: shape.id,
      type: 'collab' as const,
      position: this.dragged?.id === shape.id ? this.dragged.position : { x: ptToPx(shape.x), y: ptToPx(shape.y) },
      style: { width: `${ptToPx(shape.width)}px`, height: `${ptToPx(shape.height)}px` },
      data: { name: state.names.get(shape.entityId) ?? '' },
    }))
  }

  dragStart(id: string, position: FlowPosition): void {
    this.dragged = { id, position: { ...position } }
  }

  /** The position Vue Flow reports while the shape moves under the pointer. */
  dragMove(id: string, position: FlowPosition): void {
    if (this.dragged?.id === id) this.dragged = { id, position: { ...position } }
  }

  /** The displayed state changed: a remote delete of the dragged shape ends the drag. */
  sync(state: CollabState): void {
    if (this.dragged && !visibleShapes(state).some((shape) => shape.id === this.dragged!.id)) this.dragged = undefined
  }

  /** The release: one shape.move within the limits; none when the drag was ended by a remote delete. */
  dragStop(id: string, position: FlowPosition): OperationDraft | undefined {
    if (this.dragged?.id !== id) return undefined
    this.dragged = undefined
    return { kind: 'shape.move', shapeId: id, x: limitPosition(pxToPt(position.x)), y: limitPosition(pxToPt(position.y)) }
  }
}
