import { reactive } from 'vue'
import type { SolutionContext } from './entityDetails'

// The selection of the main window (US-170, design D4 of us-170-main-window): what was clicked last. The properties panel
// shows it. It lives in memory, is cleared on logout and on a change of the person, and is not part of the address:
// navigating by menu, link or "Back" leaves it as it is.

/** An entity of the repository, a connection, an entity in the state of a solution, or a proposed entity by its delta. */
export interface EntitySelection {
  kind: 'entity'
  entityId?: number
  /** the delta `new` of a proposed entity in a solution */
  deltaId?: string
  name: string
  connection?: boolean
  /** the solution whose state the panel shows; a proposed entity always has one */
  solution?: SolutionContext
}

/** A diagram, a catalog or a dashboard. */
export interface ObjectSelection {
  kind: 'diagram' | 'catalog' | 'dashboard'
  id: string
  name: string
}

/**
 * The subject of a diagram canvas (design D7): the properties panel shows the panel of that canvas in its place. `fallback`
 * is what the panel shows when the canvas is gone: the entity of the shape, or the diagram.
 */
export interface CanvasSelection {
  kind: 'canvas'
  owner: string
  fallback: EntitySelection | ObjectSelection
}

export type Selection = EntitySelection | ObjectSelection | CanvasSelection

export const selectionState = reactive<{ current?: Selection }>({})

/** The key of a subject: two selections with the same key show the same thing. */
export function selectionKey(selection: Selection | undefined): string | undefined {
  if (!selection) return undefined
  if (selection.kind === 'entity') {
    return `entity:${selection.solution?.id ?? ''}:${selection.deltaId ?? ''}:${selection.entityId ?? ''}`
  }
  if (selection.kind === 'canvas') return `canvas:${selection.owner}`
  return `${selection.kind}:${selection.id}`
}

/** Selects; the subject shown already stays as it is, so that nothing reads it again. */
export function select(next: Selection): void {
  const current = selectionState.current
  if (selectionKey(current) === selectionKey(next)) {
    // the name may have changed since: show the newest
    if (current && current.kind !== 'canvas' && next.kind !== 'canvas' && current.name !== next.name) current.name = next.name
    if (current?.kind === 'canvas' && next.kind === 'canvas') current.fallback = next.fallback
    return
  }
  selectionState.current = next
}

/** Forgets the selection, on logout and on another person. */
export function clearSelection(): void {
  selectionState.current = undefined
}

/** The canvas of `owner` is gone: the selection becomes what its fallback names. */
export function releaseCanvas(owner: string): void {
  const current = selectionState.current
  if (current?.kind === 'canvas' && current.owner === owner) selectionState.current = current.fallback
}

/** Whether the canvas of `owner` holds the selection. */
export function ownsSelection(owner: string): boolean {
  const current = selectionState.current
  return current?.kind === 'canvas' && current.owner === owner
}

/** The route of the change history of an entity; a proposed entity has the history of its delta in the solution. */
export function historyRoute(subject: Pick<EntitySelection, 'entityId' | 'deltaId' | 'solution'>): string | undefined {
  if (subject.entityId !== undefined) return `/entities/${subject.entityId}/history`
  if (subject.deltaId !== undefined && subject.solution) {
    return `/solutions/${encodeURIComponent(subject.solution.id)}/deltas/${encodeURIComponent(subject.deltaId)}/history`
  }
  return undefined
}

/** The page for "Back" without the page that one names itself: histories opened one after the other would nest without end. */
function origin(from: string): string {
  const [path, query] = from.split('?', 2)
  if (query === undefined || !path!.endsWith('/history')) return from
  const params = new URLSearchParams(query)
  const outer = params.get('from')
  // one level stays, so that "Back" of the page returned to leads on
  if (outer?.includes('from=')) params.set('from', outer.split('?', 1)[0]!)
  return `${path}?${params.toString()}`
}

/** The address of the history with the page it was opened from, for "Back". */
export function historyTarget(subject: Pick<EntitySelection, 'entityId' | 'deltaId' | 'solution'>, from: string): { path: string; query: { from: string } } | undefined {
  const path = historyRoute(subject)
  return path ? { path, query: { from: origin(from) } } : undefined
}
