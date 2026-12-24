// What the work area shows now (US-173, design D5 of us-173-work-area-tabs): whether two sides show, the width they share, and
// which tabs are in view. The work area and the frame both read it.
import { computed } from 'vue'
import { shown, wide, windowWidth } from '../../shared/layout/panelLayout'
import type { TabsController } from './tabController'
import { canSplit, hasSecondSide } from './tabs'

export function useTabLayout(controller: TabsController) {
  const state = controller.state
  /** the width of the work area, which `shownWidths` knows without measuring it; the window below 1,024 px */
  const workWidth = computed(() => (wide.value ? shown.value.workArea : windowWidth.value))
  const second = computed(() => hasSecondSide(state.value))
  const split = computed(() => second.value && canSplit(workWidth.value))
  /** the tabs in view: the active one of each side with two sides, else the one of the active side */
  const shownIds = computed(() =>
    (split.value ? [state.value.active[0], state.value.active[1]] : [state.value.active[state.value.activeSide]]).filter((id): id is string => !!id),
  )
  const shownKeys = computed(() => shownIds.value.map((id) => state.value.tabs.find((tab) => tab.id === id)?.key).filter((key): key is string => !!key))
  return { workWidth, second, split, shownIds, shownKeys }
}
