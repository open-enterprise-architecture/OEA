import { emptyState, type CollabState } from './apply'
import type { Operation, OperationDraft } from './operations'

// Helpers of the specs of the collaboration spike (US-160).

/** A diagram of `count` shapes `s1`..`sN`, each showing the entity `i` (name `Entity i`), plus the repository entities after them. */
export function diagramOf(count: number, extraEntities = 0): CollabState {
  const names: [number, string][] = []
  for (let i = 1; i <= count + extraEntities; i++) names.push([i, `Entity ${i}`])
  const state = emptyState(names)
  for (let i = 1; i <= count; i++) {
    state.shapes.set(`s${i}`, { id: `s${i}`, entityId: i, x: i * 10, y: i * 5, width: 90, height: 30, deleted: false })
  }
  return state
}

/** An operation of a client, numbered by the caller. */
export function op(draft: OperationDraft, clientId = 'c1', clientSeq = 1): Operation {
  return { ...draft, clientId, clientSeq } as Operation
}
