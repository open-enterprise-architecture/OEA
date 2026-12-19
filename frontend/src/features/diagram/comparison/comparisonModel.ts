import type { DiagramAttributeDifference, DiagramComparison, DiagramLayoutDifference } from '../api/diagramCheckpoints'

// The differences of a comparison as the canvas and the list show them (US-166, design D6 of us-166-diagram-checkpoints).

export type Box = { x: number; y: number; width: number; height: number }

/** The kind of a mark: always shown with an icon and a text, never by colour alone (REQ-130). */
export type MarkKind = 'added' | 'removed' | 'moved' | 'resized' | 'changed' | 'renamed' | 'created' | 'deleted'

export type Group = 'shapes' | 'edges' | 'hierarchyLines' | 'notes' | 'entities'

export const GROUPS: Group[] = ['shapes', 'edges', 'hierarchyLines', 'notes', 'entities']

export interface Item {
  key: string
  group: Group
  mark: MarkKind
  /** the name of the element or entity; empty for a line */
  label: string
  /** where the element is now (for an element that was removed, where it was): the box to centre and to mark */
  box?: Box
  /** the place before a move, a resize or a change: drawn dashed */
  oldBox?: Box
  /** the entity or connection the difference belongs to (the attributes list) */
  entityId?: number
  /** whether the difference was made through this diagram */
  throughDiagram: boolean
  attributes: DiagramAttributeDifference[]
}

function boxOf(value: Record<string, unknown> | null | undefined): Box | undefined {
  if (!value) return undefined
  const { x, y, width, height } = value as Record<string, unknown>
  return [x, y, width, height].every((number) => typeof number === 'number') ? { x: x as number, y: y as number, width: width as number, height: height as number } : undefined
}

function layoutItem(group: Group, difference: DiagramLayoutDifference): Item {
  const old = boxOf(difference.old)
  const current = boxOf(difference.current)
  return {
    key: `${group}-${difference.id}`,
    group,
    mark: difference.change as MarkKind,
    label: difference.label ?? '',
    box: current ?? old,
    oldBox: difference.change === 'moved' || difference.change === 'resized' || difference.change === 'changed' ? old : undefined,
    entityId: difference.entityId ?? undefined,
    throughDiagram: difference.throughDiagram,
    attributes: difference.attributes,
  }
}

/** The items of a comparison; `entityBox` gives the place of the shape that shows an entity, where the diagram shows it. */
export function itemsOf(comparison: DiagramComparison, entityBox: (entityId: number) => Box | undefined): Item[] {
  const items: Item[] = []
  comparison.shapes.forEach((difference) => items.push(layoutItem('shapes', difference)))
  comparison.edges.forEach((difference) => items.push(layoutItem('edges', difference)))
  comparison.hierarchyLines.forEach((difference) => items.push(layoutItem('hierarchyLines', difference)))
  comparison.notes.forEach((difference) => items.push(layoutItem('notes', difference)))
  for (const entity of comparison.entities) {
    const renamed = entity.change === 'changed' && entity.attributes.some((attribute) => attribute.attribute === 'name')
    items.push({
      key: `entities-${entity.id}`,
      group: 'entities',
      mark: entity.change === 'created' ? 'created' : entity.change === 'deleted' ? 'deleted' : renamed ? 'renamed' : 'changed',
      label: entity.name,
      box: entityBox(entity.id),
      entityId: entity.id,
      throughDiagram: entity.throughDiagram,
      attributes: entity.attributes,
    })
  }
  return items
}

export const MARK_ICONS: Record<MarkKind, string> = {
  added: 'i-lucide-plus',
  removed: 'i-lucide-minus',
  moved: 'i-lucide-move',
  resized: 'i-lucide-scaling',
  changed: 'i-lucide-pencil',
  renamed: 'i-lucide-type',
  created: 'i-lucide-plus',
  deleted: 'i-lucide-trash-2',
}
