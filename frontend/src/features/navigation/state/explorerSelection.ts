import { computed, type ComputedRef } from 'vue'
import { useRouter } from 'vue-router'
import type { BrowserItem } from '../../../shared/api/navigation'
import type { SolutionContext } from '../../../shared/state/entityDetails'
import { historyTarget, select, selectionKey, selectionState, type EntitySelection, type ObjectSelection, type Selection } from '../../../shared/state/selection'

// Select and open in the explorer (US-170 AC2, AC7, design D4 of us-170-main-window): one click on an entity or a delta
// selects it for the properties panel and keeps the page; a double click or Enter opens its change history. Catalogs,
// diagrams and dashboards open and select with one click, a solution opens its page. A delta is an entity of its solution: it selects in the
// state of the solution, a proposed one by its delta.

/** The selection of a browser item; `solution` is the solution of a delta. */
export function itemSelection(item: BrowserItem, solution?: SolutionContext): Selection {
  if (item.kind === 'catalog' || item.kind === 'diagram' || item.kind === 'dashboard') return { kind: item.kind, id: item.id, name: item.name } satisfies ObjectSelection
  if (item.kind === 'delta') {
    const context = solution ?? (item.solutionId ? { id: item.solutionId, name: '' } : undefined)
    return {
      kind: 'entity',
      ...(item.entityId !== null ? { entityId: item.entityId } : { deltaId: item.id }),
      name: item.name,
      ...(context ? { solution: context } : {}),
    } satisfies EntitySelection
  }
  return { kind: 'entity', entityId: Number(item.id), name: item.name } satisfies EntitySelection
}

/** Whether the selection is the shown subject, for the mark `aria-current`. */
export function isSelected(subject: Selection): ComputedRef<boolean> {
  return computed(() => selectionKey(selectionState.current) === selectionKey(subject))
}

export function useExplorerSelection(navigated: () => void) {
  const router = useRouter()

  /** One click on an entity or a delta: shows it in the properties panel. */
  function selectEntity(subject: EntitySelection): void {
    select(subject)
  }

  /** A double click or Enter: selects the entity and opens its change history, with this page for "Back". */
  function openEntity(subject: EntitySelection): void {
    select(subject)
    const target = historyTarget(subject, router.currentRoute.value.fullPath)
    if (target) void router.push(target)
    navigated()
  }

  /** A click on a catalog or diagram: selects it; the link opens it. */
  function selectObject(subject: ObjectSelection): void {
    select(subject)
    navigated()
  }

  return { selectEntity, openEntity, selectObject }
}
