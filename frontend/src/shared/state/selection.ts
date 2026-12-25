import { reactive } from 'vue'
import { panelInputsHandle } from '../workspace/unsaved'
import type { SolutionContext } from './entityDetails'
import { isPortalSession } from './portalSession'
import { session } from './session'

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

/**
 * The question of the properties panel about unsaved inputs (US-174 AC6, design D7 of us-174-edit-in-properties-panel): `pending` is
 * the subject a click wants to show; it shows only after "Save" succeeded or "Discard". It is the guard's own target, not the question
 * of the tabs, so that a further click while the question is open changes the target.
 */
export const panelQuestion = reactive<{ pending?: Selection; saving: boolean }>({ saving: false })

let selectionBlocked: (() => boolean) | undefined

/** `app/tabs/` sets what blocks a change of the selection while its own question is open; undefined removes it. */
export function setSelectionBlock(block: (() => boolean) | undefined): void {
  selectionBlocked = block
}

/**
 * Selects; the subject shown already stays as it is, so that nothing reads it again. While the panel holds unsaved inputs of
 * another subject the question shows first and the new subject only after the answer.
 */
export function select(next: Selection): void {
  const current = selectionState.current
  if (selectionKey(current) === selectionKey(next)) {
    // the name may have changed since: show the newest
    if (current && current.kind !== 'canvas' && next.kind !== 'canvas' && current.name !== next.name) current.name = next.name
    if (current?.kind === 'canvas' && next.kind === 'canvas') current.fallback = next.fallback
    return
  }
  const panel = panelInputsHandle()
  if (panel?.dirty()) {
    // a question of the tabs is open: the selection stays as it is; otherwise this click is the target of the question
    if (selectionBlocked?.()) return
    panelQuestion.pending = next
    return
  }
  selectionState.current = next
}

/** The answer to the question of the panel; "Save" selects the pending subject only when the save succeeded. */
export async function answerPanelQuestion(choice: 'save' | 'discard' | 'stay'): Promise<void> {
  if (!panelQuestion.pending || panelQuestion.saving) return
  const panel = panelInputsHandle()
  if (choice === 'stay') {
    panelQuestion.pending = undefined
    return
  }
  if (choice === 'discard') {
    panel?.discard()
    const target = panelQuestion.pending
    panelQuestion.pending = undefined
    selectionState.current = target
    return
  }
  panelQuestion.saving = true
  let saved = false
  try {
    saved = panel ? await panel.save() : true
  } finally {
    panelQuestion.saving = false
  }
  // a click while the save ran changed the target
  const target = panelQuestion.pending
  panelQuestion.pending = undefined
  if (saved && target) selectionState.current = target
}

/** Forgets the selection, on logout and on another person. */
export function clearSelection(): void {
  selectionState.current = undefined
  panelQuestion.pending = undefined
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

/**
 * The address of the history with the page it was opened from, for "Back". A portal session has no history page of the work area:
 * it opens the portal view of the entity with the overview, and the page it left stays in its own tab (design D5 of us-175-portal-frame).
 */
export function historyTarget(subject: Pick<EntitySelection, 'entityId' | 'deltaId' | 'solution'>, from: string): { path: string; query: { from?: string } } | undefined {
  if (isPortalSession(session.me)) {
    return subject.entityId !== undefined && subject.deltaId === undefined ? { path: `/portal/entities/${subject.entityId}`, query: {} } : undefined
  }
  const path = historyRoute(subject)
  return path ? { path, query: { from: origin(from) } } : undefined
}
