import type { DiagramViewWrite } from '../api/diagramView'
import type { WireOperation } from './session'

// The operations of one gesture (design D2 and D11 of us-162-diagram-co-editing): the canvas keeps its editing model and builds the
// candidate layout of the save (`writeRequest`) after each gesture; the difference to the candidate of the state the server
// confirmed is the gesture as operations. Operations name only what changed, so concurrent edits of other attributes stay.

type Request = DiagramViewWrite
type Op = Record<string, unknown>

/** The property values larger than this are uploaded first and sent as `valueRef` (design D13; 16,384 bytes UTF-8). */
export const INLINE_VALUE_BYTES = 16_384

export function utf8Bytes(text: string): number {
  return new TextEncoder().encode(text).length
}

export interface DiffOptions {
  /** upload tokens by `<entityId>|<propertyDefId>`: a value with a token is sent as `valueRef` */
  valueRefs?: Map<string, string>
}

/** The values of an entity as the contract of the operation has them. */
function values(properties: { propertyDefId: string; value: string }[] | undefined, refs: Map<string, string> | undefined, owner: string) {
  return (properties ?? []).map((property) => {
    const token = refs?.get(`${owner}|${property.propertyDefId}`)
    return token ? { propertyDefId: property.propertyDefId, valueRef: token } : { propertyDefId: property.propertyDefId, value: property.value }
  })
}

const sameJson = (a: unknown, b: unknown) => JSON.stringify(a) === JSON.stringify(b)

/** The operations that turn the confirmed candidate `before` into `after`, parents before children, creations before their shapes. */
export function operationsBetween(before: Request, after: Request, options: DiffOptions = {}): WireOperation[] {
  const ops: Op[] = []
  const refs = options.valueRefs

  // entities and connections created by the gesture
  const knownEntities = new Set((before.newEntities ?? []).map((entity) => entity.key))
  for (const entity of after.newEntities ?? []) {
    if (knownEntities.has(entity.key)) continue
    ops.push({
      kind: 'entity.create',
      target: entity.key,
      newEntityKey: entity.key,
      metatypeId: entity.metatypeId,
      name: entity.name,
      ...(entity.description !== undefined ? { description: entity.description } : {}),
      ...(entity.properties && entity.properties.length > 0 ? { values: values(entity.properties, refs, entity.key) } : {}),
      ...(entity.parentEntityId !== undefined ? { parentEntityId: entity.parentEntityId } : {}),
      ...(entity.parentNewEntityKey !== undefined ? { parentNewEntityKey: entity.parentNewEntityKey } : {}),
    })
  }
  const knownConnections = new Set((before.newConnections ?? []).map((connection) => connection.key))
  for (const connection of after.newConnections ?? []) {
    if (knownConnections.has(connection.key)) continue
    ops.push({
      kind: 'connection.create',
      target: connection.key,
      newConnectionKey: connection.key,
      metatypeId: connection.metatypeId,
      ...(connection.name !== undefined ? { name: connection.name } : {}),
      ...(connection.description !== undefined ? { description: connection.description } : {}),
      ...(connection.properties && connection.properties.length > 0 ? { values: values(connection.properties, refs, connection.key) } : {}),
      ...(connection.sourceShapeId !== undefined ? { sourceShapeId: connection.sourceShapeId } : {}),
      ...(connection.sourceEdgeConnectionId !== undefined ? { sourceEdgeConnectionId: connection.sourceEdgeConnectionId } : {}),
      ...(connection.targetEntityId !== undefined ? { targetEntityId: connection.targetEntityId } : {}),
      ...(connection.targetNewEntityKey !== undefined ? { targetNewEntityKey: connection.targetNewEntityKey } : {}),
    })
  }

  // shapes
  const shapesBefore = new Map(before.shapes.map((shape) => [shape.id, shape]))
  const shapesAfter = new Set(after.shapes.map((shape) => shape.id))
  for (const shape of after.shapes) {
    const old = shapesBefore.get(shape.id)
    if (!old) {
      ops.push({
        kind: 'shape.add',
        target: shape.id,
        ...(shape.newEntityKey ? { newEntityKey: shape.newEntityKey } : { entityId: shape.entityId }),
        x: shape.x,
        y: shape.y,
        width: shape.width,
        height: shape.height,
        ...(shape.parentShapeId ? { parentShapeId: shape.parentShapeId } : {}),
        collapsed: shape.collapsed === true,
        orientation: shape.orientation ?? 'horizontal',
      })
      continue
    }
    const change: Op = {}
    for (const field of ['x', 'y', 'width', 'height'] as const) {
      if (old[field] !== shape[field]) change[field] = shape[field]
    }
    if ((old.parentShapeId ?? null) !== (shape.parentShapeId ?? null)) change.parentShapeId = shape.parentShapeId ?? null
    if ((old.collapsed === true) !== (shape.collapsed === true)) change.collapsed = shape.collapsed === true
    if ((old.orientation ?? 'horizontal') !== (shape.orientation ?? 'horizontal')) change.orientation = shape.orientation ?? 'horizontal'
    if (Object.keys(change).length > 0) ops.push({ kind: 'shape.set', target: shape.id, ...change })
  }

  // edges
  const edgesBefore = new Map((before.edges ?? []).map((edge) => [edge.id, edge]))
  const edgesAfter = new Set((after.edges ?? []).map((edge) => edge.id))
  for (const edge of after.edges ?? []) {
    const old = edgesBefore.get(edge.id)
    if (!old) {
      ops.push({
        kind: 'edge.add',
        target: edge.id,
        ...(edge.newConnectionKey ? { newConnectionKey: edge.newConnectionKey } : { connectionId: edge.connectionId }),
        sourceShapeId: edge.sourceShapeId,
        targetShapeId: edge.targetShapeId,
        points: edge.points,
        routing: edge.routing,
      })
    } else {
      const change: Record<string, unknown> = {}
      if (!sameJson(old.points, edge.points)) change.points = edge.points
      if (old.routing !== edge.routing) change.routing = edge.routing
      if (Object.keys(change).length > 0) ops.push({ kind: 'edge.set', target: edge.id, ...change })
    }
  }

  // hierarchy lines
  const linesBefore = new Map((before.hierarchyLines ?? []).map((line) => [line.id, line]))
  const linesAfter = new Set((after.hierarchyLines ?? []).map((line) => line.id))
  for (const line of after.hierarchyLines ?? []) {
    if (!linesBefore.has(line.id)) ops.push({ kind: 'line.add', target: line.id, parentShapeId: line.parentShapeId, childShapeId: line.childShapeId })
  }

  // changes of the entities and connections shown
  for (const update of after.entityUpdates ?? []) {
    const old = (before.entityUpdates ?? []).find((entry) => entry.entityId === update.entityId)
    if (update.name !== undefined && update.name !== old?.name) ops.push({ kind: 'entity.set', target: String(update.entityId), attribute: 'name', value: update.name })
    if (update.description !== undefined && update.description !== old?.description) {
      ops.push({ kind: 'entity.set', target: String(update.entityId), attribute: 'description', value: update.description })
    }
    for (const property of update.properties ?? []) {
      const was = old?.properties?.find((entry) => entry.propertyDefId === property.propertyDefId)
      if (was?.value === property.value) continue
      const token = refs?.get(`${update.entityId}|${property.propertyDefId}`)
      ops.push({
        kind: 'entity.set',
        target: String(update.entityId),
        attribute: `value:${property.propertyDefId}`,
        ...(token ? { valueRef: token } : { value: property.value === '' ? null : property.value }),
      })
    }
  }
  for (const change of after.parentChanges ?? []) {
    if ((before.parentChanges ?? []).some((entry) => sameJson(entry, change))) continue
    ops.push({
      kind: 'entity.parent',
      target: String(change.entityId),
      ...(change.parentEntityId !== undefined ? { parentEntityId: change.parentEntityId } : {}),
      ...(change.parentNewEntityKey !== undefined ? { parentNewEntityKey: change.parentNewEntityKey } : {}),
    })
  }
  for (const removal of after.removedConnections ?? []) {
    if (!(before.removedConnections ?? []).some((entry) => entry.connectionId === removal.connectionId)) {
      ops.push({ kind: 'entity.delete', target: String(removal.connectionId) })
    }
  }

  // removals last, nested shapes before their containers
  for (const edge of before.edges ?? []) {
    if (!edgesAfter.has(edge.id)) ops.push({ kind: 'edge.remove', target: edge.id })
  }
  for (const line of before.hierarchyLines ?? []) {
    if (!linesAfter.has(line.id)) ops.push({ kind: 'line.remove', target: line.id })
  }
  for (const shape of [...before.shapes].reverse()) {
    if (!shapesAfter.has(shape.id)) ops.push({ kind: 'shape.remove', target: shape.id })
  }
  return ops as unknown as WireOperation[]
}

/** The batches of at most `size` operations, in order (a gesture of more than 500 operations is sent as consecutive batches). */
export function inBatches<T>(ops: T[], size = 500): T[][] {
  const batches: T[][] = []
  for (let index = 0; index < ops.length; index += size) batches.push(ops.slice(index, index + size))
  return batches
}
