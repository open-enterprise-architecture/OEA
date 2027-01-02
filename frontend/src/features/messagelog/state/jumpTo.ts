import { nextTick, watch } from 'vue'
import type { Router } from 'vue-router'
import { revealProperties } from '../../../shared/layout/panelLayout'
import { canvasShowing, requestField, requestIssue, selectedEntityId } from '../../../shared/state/jump'
import { historyTarget, panelQuestion, select, selectionState, type EntitySelection } from '../../../shared/state/selection'
import type { DataProblem, RecentChange } from '../api/messageLog'

// The jump from a row of the log to the place (US-172, design D8 of us-172-message-log): select the entity, show the properties panel,
// draw the entity on a canvas in view or open its history, and ask the panel to put the cursor in the field. Unsaved inputs of the
// panel come first: the jump waits for the answer, and "Stay" ends it.

/** Waits until the panel's question about unsaved inputs is answered; true when the subject was selected after all. */
async function selected(target: EntitySelection): Promise<boolean> {
  const matches = () => {
    const current = selectionState.current
    if (target.deltaId !== undefined) return current?.kind === 'entity' && current.deltaId === target.deltaId
    return selectedEntityId() === target.entityId && (current?.kind !== 'entity' || current.deltaId === undefined)
  }
  if (panelQuestion.pending === undefined) return matches()
  await new Promise<void>((resolve) => {
    const stop = watch(
      () => panelQuestion.pending,
      (pending) => {
        if (pending === undefined) {
          stop()
          resolve()
        }
      },
    )
  })
  return matches()
}

function entityOf(problem: Pick<DataProblem, 'entityId' | 'deltaId' | 'entityName' | 'solution'>): EntitySelection {
  return {
    kind: 'entity',
    ...(problem.entityId !== null ? { entityId: problem.entityId } : {}),
    ...(problem.deltaId !== null ? { deltaId: problem.deltaId } : {}),
    name: problem.entityName,
    ...(problem.entityId === null && problem.solution ? { solution: { id: problem.solution.id, name: problem.solution.name } } : {}),
  }
}

/** A single click: selects the entity as every click on an entity does (REQ-210). */
export function selectProblem(problem: DataProblem): void {
  select(entityOf(problem))
}

export function selectChange(change: RecentChange): void {
  select({ kind: 'entity', entityId: change.entityId, name: change.entityName })
}

/** A double click or Enter on a problem. */
export async function jumpToProblem(problem: DataProblem, router: Router): Promise<void> {
  const target = entityOf(problem)
  select(target)
  if (!(await selected(target))) return
  revealProperties()
  if (problem.issueId !== null && problem.solution) {
    // an open issue: the entity is blocked, so its field in the panel could not be saved; the solution page shows the issue
    requestIssue({ solutionId: problem.solution.id, issueId: problem.issueId })
    await router.push(`/solutions/${encodeURIComponent(problem.solution.id)}`)
    return
  }
  if (problem.entityId !== null) {
    // a missing connection has no field in the panel (US-189); the panel names it at the top
    const field = problem.kind === 'mandatory-connection-missing' ? undefined : problem.field
    const canvas = canvasShowing(problem.entityId)
    if (canvas && canvas.show(problem.entityId)) {
      await nextTick()
      if (field !== undefined) requestField({ entityId: problem.entityId, field })
      return
    }
    if (field !== undefined) requestField({ entityId: problem.entityId, field })
    const history = historyTarget(target, router.currentRoute.value.fullPath)
    if (history) await router.push(history)
    return
  }
  if (problem.deltaId !== null && problem.solution) {
    requestField({ deltaId: problem.deltaId, solutionId: problem.solution.id, field: problem.field })
    const history = historyTarget(target, router.currentRoute.value.fullPath)
    if (history) await router.push(history)
  }
}

/** A double click or Enter on a recent change: the history of the entity opens, the entity is selected. */
export async function jumpToChange(change: RecentChange, router: Router): Promise<void> {
  const target: EntitySelection = { kind: 'entity', entityId: change.entityId, name: change.entityName }
  select(target)
  if (!(await selected(target))) return
  const history = historyTarget(target, router.currentRoute.value.fullPath)
  if (history) await router.push(history)
}
