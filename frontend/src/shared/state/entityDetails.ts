import { reactive } from 'vue'
import type { EntitySubject } from '../api/entityDetails'

// The one details modal of the application (SCR-012; design D2 of us-066-lineage-view): "Show details" on an entity
// name opens it, a name inside it pushes the next entity, "Back" pops, and closing returns the focus to the name that
// opened it. In the state of a solution (design D5) every entry carries the solution, so that the names inside open in
// the same context.

/** The solution whose state the modal shows. */
export interface SolutionContext {
  id: string
  name: string
}

/** One entry of the navigation stack. */
export interface DetailsEntry extends EntitySubject {
  solution?: SolutionContext
}

interface DetailsState {
  stack: DetailsEntry[]
  /** the element that had the focus when the modal opened */
  opener: HTMLElement | null
  /** the active tab, kept by the modal */
  tab: string
  /** the URL of the fetch function of the stories and specs */
  fetchFn?: typeof fetch
}

export const detailsState = reactive<DetailsState>({ stack: [], opener: null, tab: 'overview' })

/** Opens the modal with the entity, replacing any stack; `solution` shows the state of the solution. */
function open(subject: EntitySubject, options: { solution?: SolutionContext; opener?: HTMLElement | null } = {}): void {
  detailsState.stack = [{ ...subject, ...(options.solution ? { solution: options.solution } : {}) }]
  detailsState.opener = options.opener !== undefined ? options.opener : (document.activeElement as HTMLElement | null)
  detailsState.tab = 'overview'
}

/** Opens the next entity inside the modal, in the same solution context. */
function push(subject: EntitySubject): void {
  const current = detailsState.stack.at(-1)
  detailsState.stack = [...detailsState.stack, { ...subject, ...(current?.solution ? { solution: current.solution } : {}) }]
  detailsState.tab = 'overview'
}

/** Back to the entity before. */
function back(): void {
  if (detailsState.stack.length > 1) {
    detailsState.stack = detailsState.stack.slice(0, -1)
    detailsState.tab = 'overview'
  }
}

/** The repository state of the entity of the top entry: the solution is left. */
function showRepository(): void {
  const top = detailsState.stack.at(-1)
  if (top?.entityId !== undefined) {
    const { solution: _left, ...repository } = top
    detailsState.stack = [...detailsState.stack.slice(0, -1), repository]
    detailsState.tab = 'overview'
  }
}

/** Closes the modal; the modal returns the focus to the name that opened it when it has closed ({@link returnFocus}). */
function close(): void {
  detailsState.stack = []
}

/** Gives the focus back to the name that opened the modal, once. */
function returnFocus(): void {
  const opener = detailsState.opener
  detailsState.opener = null
  if (opener && typeof opener.focus === 'function' && document.contains(opener)) {
    opener.focus()
  }
}

/** The global handle of the modal: `open` from "Show details", the rest from the modal itself. */
export function useEntityDetails() {
  return { state: detailsState, open, push, back, close, showRepository, returnFocus }
}
