import type { DiagramViewWrite } from '../api/diagramView'
import type { AssignmentEdits } from '../state/assignments'
import type { CanvasLine, CanvasShape, EntityEdit, EntityEdits, ParentChanges } from '../state/canvasModel'
import type { CanvasEdge } from '../state/edgeModel'
import type { NConnectionEdits } from '../state/nConnections'
import type { ReplayGroupResult, WireOperation } from '../collab/session'
import type { NoteModel } from '../notes/noteModel'

// What the canvas keeps while it is offline and what the device store holds (US-164, design D1, D5 and D10 of us-164-offline-diagram-editing):
// the confirmed (base) state, the shown state with the own changes, the deletions the difference of the two cannot express, and the list
// of the changes not applied.

/** The most operations kept offline (AC8). */
export const MAX_KEPT_OPERATIONS = 5_000
/** The version of the content format. */
export const CONTENT_VERSION = 1

/** A deletion made offline that the difference of the two states does not express (D1, D9, D10). */
export interface KeptDeletion {
  /** `repository`: "Delete from repository"; `undo-creation`: the undo of an entity created before the loss (`entity.delete` with `undoOf`) */
  kind: 'repository' | 'undo-creation'
  entityId: number
  name: string
  /** the entity version of the preview (`repository` with a preview) */
  version?: number
  /** the `serverSeq` the undo undoes (`undo-creation`) */
  undoOf?: number
  /** a deletion without a preview: not sent with the replay, the dialog asks after the merge */
  toConfirm?: boolean
  /** what the deletion took from the shown state, to bring it back when the deletion ends without being applied */
  shapes: CanvasShape[]
  edges: CanvasEdge[]
  lines: CanvasLine[]
  edit?: EntityEdit
}

/** The shown state: the confirmed state plus the own changes and the pending inputs of incomplete entities. */
export interface ShownState {
  shapes: CanvasShape[]
  edges: CanvasEdge[]
  lines: CanvasLine[]
  edits: EntityEdits
  parents: ParentChanges
  assignmentEdits: AssignmentEdits
  nEdits: NConnectionEdits
  incomplete: Record<string, { missing: string[]; fields: string[] }>
  kept: KeptDeletion[]
  /** the sticky notes (US-165); absent in records made before */
  notes?: NoteModel[]
}

export interface ConfirmedState {
  shapes: CanvasShape[]
  edges: CanvasEdge[]
  lines: CanvasLine[]
  notes?: NoteModel[]
}

/** One line of an entry of the list: what changed, with the own and the current value. */
export interface EntryChange {
  /** `moved`, `resized`, `renamed`, `description`, `property`, `parent`, `added`, `removed`, `created`, `deleted`, `layout` */
  what: string
  own?: string
  current?: string
}

/** Why a group was not applied. */
export type EntryReason = 'conflict' | 'deleted' | 'limit' | 'rejected' | 'unconfirmed' | 'undo-superseded'

/** An entry of "Changes not applied" (D5). */
export interface NotAppliedEntry {
  id: string
  /** the name of the element */
  element: string
  reason: EntryReason
  /** the rejection code of a `rejected` group */
  code?: string
  person?: string
  changes: EntryChange[]
  /** the own operations of the group */
  ops: WireOperation[]
  /** the own shapes of the entity, to add them again */
  shapes: CanvasShape[]
  /** the own state of the note a group of note operations changes, to add it again when it was removed meanwhile (US-165) */
  notes?: NoteModel[]
  /** the entity the group changes (stored entities) */
  entityId?: number
  /** the deletion from the repository the entry holds (`unconfirmed`, or a rejected deletion) */
  deletion?: boolean
}

/** The plaintext of a record. `shown` is absent when only the list is kept (after a merge). */
export interface OfflineContent {
  v: number
  baseSeq: number
  base?: ConfirmedState
  shown?: ShownState
  list: NotAppliedEntry[]
}

export function serialize(content: OfflineContent): string {
  return JSON.stringify(content)
}

/** Reads the plaintext of a record; `undefined` for text that is no content of this version. */
export function parse(text: string): OfflineContent | undefined {
  try {
    const value = JSON.parse(text) as OfflineContent
    return value && value.v === CONTENT_VERSION && typeof value.baseSeq === 'number' && Array.isArray(value.list) ? value : undefined
  } catch {
    return undefined
  }
}

/** The IDs of the entities that are deletion pending: those of the kept deletions from the repository (D10). */
export function pendingIds(kept: KeptDeletion[]): number[] {
  return kept.filter((entry) => entry.kind === 'repository').map((entry) => entry.entityId)
}

/** The confirmed request without the shapes, edges and lines the kept deletions took from the shown state, so that they count once. */
export function withoutKept<T extends { id: string }>(items: T[], kept: KeptDeletion[], pick: (entry: KeptDeletion) => T[]): T[] {
  const gone = new Set(kept.flatMap((entry) => pick(entry).map((item) => item.id)))
  return gone.size === 0 ? items : items.filter((item) => !gone.has(item.id))
}

// ---- the entries of the list ----

const round = (value: unknown) => (typeof value === 'number' ? String(Math.round(value * 100) / 100) : String(value))

function formatCurrent(value: unknown): string | undefined {
  if (value === undefined) return undefined
  if (value === null) return ''
  if (typeof value === 'string') return value
  if (typeof value === 'object' && (value as { restricted?: boolean }).restricted) return ''
  return JSON.stringify(value)
}

/** The lines of an entry from the own operations and the current values of the result of the server. */
export function describeChanges(ops: WireOperation[], current: Record<string, unknown> | undefined, shapes: CanvasShape[] = []): EntryChange[] {
  const changes: EntryChange[] = []
  const seen = new Set<string>()
  const push = (change: EntryChange) => {
    const key = `${change.what}|${change.own ?? ''}`
    if (!seen.has(key)) {
      seen.add(key)
      changes.push(change)
    }
  }
  for (const op of ops as unknown as Record<string, unknown>[]) {
    const target = String(op.target)
    switch (op.kind) {
      case 'shape.set': {
        const now = current?.[`shape:${target}`] as Record<string, unknown> | null | undefined
        const gone = current !== undefined && now === null
        const own = shapes.find((entry) => entry.id === target)
        if ('x' in op || 'y' in op) {
          push({ what: 'moved', own: `${round(op.x ?? own?.x ?? '?')}, ${round(op.y ?? own?.y ?? '?')}`, current: gone ? '' : now ? `${round(now.x)}, ${round(now.y)}` : undefined })
        }
        if ('width' in op || 'height' in op) {
          push({ what: 'resized', own: `${round(op.width ?? own?.width ?? '?')} × ${round(op.height ?? own?.height ?? '?')}`, current: gone ? '' : now ? `${round(now.width)} × ${round(now.height)}` : undefined })
        }
        if ('parentShapeId' in op || 'collapsed' in op || 'orientation' in op) push({ what: 'layout' })
        break
      }
      case 'edge.set':
        push({ what: 'layout' })
        break
      case 'entity.set': {
        const now = current?.[`entity:${target}`] as Record<string, unknown> | null | undefined
        const attribute = String(op.attribute)
        const own = op.value === null || op.value === undefined ? '' : String(op.value)
        const key = attribute === 'name' ? 'name' : attribute === 'description' ? 'description' : attribute
        push({ what: attribute === 'name' ? 'renamed' : attribute === 'description' ? 'description' : 'property', own, current: now === null ? '' : formatCurrent(now?.[key]) })
        break
      }
      case 'entity.parent':
        push({ what: 'parent' })
        break
      case 'shape.add':
      case 'edge.add':
      case 'line.add':
        push({ what: 'added' })
        break
      case 'shape.remove':
      case 'edge.remove':
      case 'line.remove':
        push({ what: 'removed' })
        break
      case 'entity.create':
      case 'connection.create':
        push({ what: 'created', own: String(op.name ?? '') })
        break
      case 'entity.delete':
        push({ what: 'deleted' })
        break
      case 'note.add':
        push({ what: 'added' })
        break
      case 'note.remove':
        push({ what: 'removed' })
        break
      case 'note.link':
      case 'note.unlink':
        push({ what: 'noteLink' })
        break
      case 'note.set': {
        const now = current?.[`note:${target}`] as Record<string, unknown> | null | undefined
        const gone = current !== undefined && now === null
        if ('text' in op) push({ what: 'noteText', own: String(op.text ?? ''), current: gone ? '' : typeof now?.text === 'string' ? now.text : undefined })
        if ('color' in op) push({ what: 'noteColor', own: String(op.color), current: gone ? '' : typeof now?.color === 'string' ? now.color : undefined })
        if (['x', 'y', 'width', 'height', 'z', 'hiddenInExport'].some((key) => key in op)) push({ what: 'layout' })
        break
      }
      default:
        break
    }
  }
  return changes
}

/** The outcome of a group the server did not apply, as an entry of the list. */
export function entryOf(id: string, group: WireOperation[], result: Pick<ReplayGroupResult, 'outcome' | 'person' | 'code' | 'current'> | { outcome: 'limit' }, names: { element: string; entityId?: number; shapes: CanvasShape[]; notes?: NoteModel[] }): NotAppliedEntry {
  const current = 'current' in result ? result.current : undefined
  const entityGone = names.entityId !== undefined && current !== undefined && (current[`entity:${names.entityId}`] === null)
  const reason: EntryReason =
    result.outcome === 'limit' ? 'limit' : result.outcome === 'conflict' ? (entityGone ? 'deleted' : 'conflict') : 'code' in result && result.code === 'undo-superseded' ? 'undo-superseded' : 'rejected'
  return {
    id,
    element: names.element,
    reason,
    ...('code' in result && result.code ? { code: result.code } : {}),
    ...('person' in result && result.person ? { person: result.person } : {}),
    changes: describeChanges(group, current, names.shapes),
    ops: group,
    shapes: names.shapes,
    ...(names.notes && names.notes.length > 0 ? { notes: names.notes } : {}),
    ...(names.entityId !== undefined ? { entityId: names.entityId } : {}),
    ...((group as unknown as { kind: string }[]).some((op) => op.kind === 'entity.delete') ? { deletion: true } : {}),
  }
}

// ---- "Apply" ----

/** What the current state knows, to adapt the own operations of an entry (D5). */
export interface World {
  shapes: Set<string>
  edges: Set<string>
  lines: Set<string>
  /** stored entities that were deleted from the repository */
  gone: Set<number>
  /** the notes of the current state (US-165) */
  notes?: Set<string>
  /** the last version of a deleted entity: metatype, name, description and values (restricted values left out) */
  lastVersion?: (entityId: number) => { metatypeId: string; name: string; description?: string; values: { propertyDefId: string; value: string }[] } | undefined
  newId: () => string
}

/**
 * The operations of "Apply": the own values of the entry on the current state. A shape removed meanwhile is added again with a new
 * shape ID; an entity deleted from the repository is created anew with the values of its last version and the own changes, plus a
 * `shape.add`; operations on elements that are gone for good (edges of a deleted entity) are left out.
 */
export function applyPlan(entry: NotAppliedEntry, world: World): WireOperation[] {
  const out: Record<string, unknown>[] = []
  const ops = entry.ops as unknown as Record<string, unknown>[]
  const entityId = entry.entityId
  const entityGone = entityId !== undefined && world.gone.has(entityId)
  const ownShapes = new Map(entry.shapes.map((shape) => [shape.id, shape]))
  const readded = new Map<string, string>()
  const addedNotes = new Set<string>()
  const shapeAdd = (shape: CanvasShape, key?: string): Record<string, unknown> => {
    const id = world.newId()
    readded.set(shape.id, id)
    return {
      kind: 'shape.add',
      target: id,
      ...(key ? { newEntityKey: key } : { entityId: shape.entityId }),
      x: shape.x,
      y: shape.y,
      width: shape.width,
      height: shape.height,
      ...(shape.parentShapeId && world.shapes.has(shape.parentShapeId) ? { parentShapeId: shape.parentShapeId } : {}),
      collapsed: shape.collapsed === true,
      orientation: shape.orientation ?? 'horizontal',
    }
  }
  if (entityGone && entityId !== undefined) {
    // the entity is created anew: the values of its last version with the own changes on top
    const last = world.lastVersion?.(entityId)
    const key = `again-${world.newId()}`
    const own = new Map<string, string | null>()
    let name = last?.name ?? entry.element
    let description = last?.description
    for (const op of ops) {
      if (op.kind !== 'entity.set') continue
      const attribute = String(op.attribute)
      if (attribute === 'name') name = String(op.value ?? '')
      else if (attribute === 'description') description = op.value === null || op.value === undefined ? undefined : String(op.value)
      else if (attribute.startsWith('value:')) own.set(attribute.slice('value:'.length), op.value === null || op.value === undefined ? null : String(op.value))
    }
    const values = new Map((last?.values ?? []).map((entry) => [entry.propertyDefId, entry.value]))
    own.forEach((value, id) => (value === null ? values.delete(id) : values.set(id, value)))
    const metatypeId = last?.metatypeId ?? entry.shapes[0]?.metatypeId
    out.push({
      kind: 'entity.create',
      target: key,
      newEntityKey: key,
      ...(metatypeId ? { metatypeId } : {}),
      name,
      ...(description !== undefined ? { description } : {}),
      ...(values.size > 0 ? { values: [...values].map(([propertyDefId, value]) => ({ propertyDefId, value })) } : {}),
    })
    for (const shape of entry.shapes) out.push(shapeAdd({ ...shape, parentShapeId: undefined }, key))
    return out as unknown as WireOperation[]
  }
  for (const op of ops) {
    const target = String(op.target)
    switch (op.kind) {
      case 'shape.set': {
        if (world.shapes.has(target)) {
          out.push(op)
        } else if (ownShapes.has(target)) {
          // the shape was removed meanwhile: it is added again at the own geometry, with the own changes on top
          const base = ownShapes.get(target)!
          const merged = { ...base } as unknown as Record<string, unknown>
          for (const key of ['x', 'y', 'width', 'height', 'collapsed', 'orientation'] as const) if (key in op) merged[key] = op[key]
          if ('parentShapeId' in op) merged.parentShapeId = op.parentShapeId ?? undefined
          out.push(shapeAdd(merged as unknown as CanvasShape))
        }
        break
      }
      case 'shape.remove':
      case 'edge.remove':
      case 'edge.set':
      case 'line.remove': {
        const exists = op.kind!.toString().startsWith('shape') ? world.shapes.has(target) : op.kind!.toString().startsWith('edge') ? world.edges.has(target) : world.lines.has(target)
        if (exists) out.push(op)
        break
      }
      case 'shape.add': {
        const shape = ownShapes.get(target)
        out.push(shape && !world.shapes.has(target) ? { ...op } : shape ? shapeAdd(shape) : op)
        break
      }
      case 'note.add':
        if (!world.notes?.has(target)) out.push(op)
        break
      case 'note.set':
      case 'note.link':
      case 'note.unlink':
      case 'note.remove': {
        if (world.notes === undefined || world.notes.has(target)) {
          // a link to a shape that is gone is left out
          if ((op.kind === 'note.link') && typeof op.shapeId === 'string' && !world.shapes.has(op.shapeId) && !readded.has(op.shapeId)) break
          out.push(op)
        } else if (op.kind !== 'note.remove' && !addedNotes.has(target)) {
          // the note was removed meanwhile: it is added again with its own state
          const own = entry.notes?.find((note) => note.id === target)
          if (own) {
            addedNotes.add(target)
            out.push({ kind: 'note.add', target, text: own.text, color: own.color, hiddenInExport: own.hiddenInExport, x: own.x, y: own.y, width: own.width, height: own.height, z: own.z })
            own.links.filter((id) => world.shapes.has(id)).forEach((shapeId) => out.push({ kind: 'note.link', target, shapeId }))
          }
        }
        break
      }
      default:
        out.push(op)
    }
  }
  return out as unknown as WireOperation[]
}

/** The request of a content, as the canvas builds it (for the replay of records of other tabs). */
export type RequestOf = (state: ShownState | ConfirmedState) => DiagramViewWrite
