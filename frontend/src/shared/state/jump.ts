import { reactive, watch } from 'vue'
import { selectionState } from './selection'

// What the jump from the log to a place needs (US-172, design D8 of us-172-message-log). `shared/` only declares the requests and the
// registry of the canvases in view; the panels, the canvases and the solution page fulfil them, so that the log imports no feature.

/** The wish to put the cursor in a field of an entity, held until a panel has done it or the selection leaves the entity. */
export interface FieldRequest {
  /** a counter, so that a late answer for an older request is ignored */
  token: number
  entityId?: number
  /** the delta `new` of a proposed entity */
  deltaId?: string
  solutionId?: string
  /** `name`, `description` or the ID of a property definition */
  field: string
}

/** The wish to show one open issue of a solution: the page of the solution opens its dialog or its list. One-time, held in memory only. */
export interface IssueRequest {
  token: number
  solutionId: string
  issueId: string
}

export const jumpState = reactive<{ field?: FieldRequest; issue?: IssueRequest; announcement: string }>({ announcement: '' })

let counter = 0

export function requestField(request: Omit<FieldRequest, 'token'>): FieldRequest {
  counter += 1
  jumpState.field = { ...request, token: counter }
  return jumpState.field
}

export function requestIssue(request: Omit<IssueRequest, 'token'>): IssueRequest {
  counter += 1
  jumpState.issue = { ...request, token: counter }
  return jumpState.issue
}

/** Ends the request if it is still the one given (a later request stays). */
export function endField(token: number): void {
  if (jumpState.field?.token === token) jumpState.field = undefined
}

export function endIssue(token: number): void {
  if (jumpState.issue?.token === token) jumpState.issue = undefined
}

/** Tells the person what the jump could not do, politely, in the live region of the panel. */
export function announceJump(text: string): void {
  jumpState.announcement = text
}

/** The entity the selection shows: the entity itself, or the entity of the shape or edge of a canvas. */
export function selectedEntityId(): number | undefined {
  const current = selectionState.current
  if (current?.kind === 'entity') return current.entityId
  if (current?.kind === 'canvas' && current.fallback.kind === 'entity') return current.fallback.entityId
  return undefined
}

/** Whether a request belongs to what the selection shows now; a request of another entity ends with the selection. */
export function holdsSelection(request: Pick<FieldRequest, 'entityId' | 'deltaId'>): boolean {
  const current = selectionState.current
  if (current?.kind === 'entity') {
    return request.deltaId !== undefined ? current.deltaId === request.deltaId : current.entityId === request.entityId
  }
  if (current?.kind === 'canvas' && current.fallback.kind === 'entity') return current.fallback.entityId === request.entityId
  return false
}

// ---- the canvases in view ----

/** A diagram canvas that can draw an entity visibly (design D8, step 3). */
export interface CanvasHandle {
  id: string
  /** whether the canvas is interactive (a comparing canvas is not) and in view on a side */
  inView: () => boolean
  /** whether the canvas is the one of the active side */
  active: () => boolean
  /** whether a shape of the entity is drawn visibly: not hidden in a collapsed sub-process; or an edge of the connection is */
  draws: (entityId: number) => boolean
  /** selects the first shape or the edge of the entity and moves it into view; false when none is drawn */
  show: (entityId: number) => boolean
}

const canvases = new Map<string, CanvasHandle>()

/** Registers a canvas; returns the function that removes it. */
export function registerCanvas(handle: CanvasHandle): () => void {
  canvases.set(handle.id, handle)
  return () => {
    if (canvases.get(handle.id) === handle) canvases.delete(handle.id)
  }
}

/** The canvas that draws the entity visibly: the one of the active side first, else the one of the other side. */
export function canvasShowing(entityId: number): CanvasHandle | undefined {
  const drawing = [...canvases.values()].filter((handle) => handle.inView() && handle.draws(entityId))
  return drawing.find((handle) => handle.active()) ?? drawing[0]
}

// a request of an entity the selection has left ends: a late answer of a panel must not take the focus
watch(
  () => selectionState.current,
  () => {
    if (jumpState.field && !holdsSelection(jumpState.field)) jumpState.field = undefined
  },
)

const FOCUSABLE =
  'input:not([disabled]):not([type="hidden"]), textarea:not([disabled]), select:not([disabled]), button:not([disabled]), [role="combobox"]:not([aria-disabled="true"]), [contenteditable="true"]'

/**
 * Puts the cursor in the field of a panel: in its first input, else (no write access, or a value shown as text) on the group of the
 * field itself, which the panel marks with `data-field` and `tabindex="-1"`. `missing` when the panel has no such field.
 */
export function focusField(root: HTMLElement, field: string): 'focused' | 'read-only' | 'missing' {
  const group = root.querySelector<HTMLElement>(`[data-field="${CSS.escape(field)}"]`)
  if (!group) return 'missing'
  const input = group.querySelector<HTMLElement>(FOCUSABLE)
  if (input && !input.closest('fieldset:disabled')) {
    input.focus()
    return 'focused'
  }
  group.focus()
  return 'read-only'
}
