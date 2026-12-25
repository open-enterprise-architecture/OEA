<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, useId, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import PanelResizer from '../../shared/layout/PanelResizer.vue'
import { session } from '../../shared/state/session'
import { principalKey } from '../../shared/live/applicationLive'
import TabBar from './TabBar.vue'
import { useTabLayout } from './tabLayout'
import TabPage from './TabPage.vue'
import UnsavedInputsDialog from './UnsavedInputsDialog.vue'
import { tabsController, type TitleResolvable } from './tabController'
import { canSplit, clampRatio, findTab, isLastStart, mergedOrder, SIDE_MIN, tabsOf, type Side, type Tab } from './tabs'

// The work area with its tabs and up to two sides (US-173, design D1, D3 and D5 of us-173-work-area-tabs). All pages are siblings in
// one flat list in the order they were first shown and keyed by the tab, so that moving a tab changes only its style and never
// mounts a page again. Only pages that were in view once are mounted. A work area below 720 px shows the tabs of both sides as one bar.
const { t } = useI18n()
const router = useRouter()
const controller = tabsController(router) as TitleResolvable
controller.setTitleResolver((key) => t(key))
const state = controller.state

const { workWidth, split, second, shownIds } = useTabLayout(controller)
const ratio = computed(() => clampRatio(state.value.ratio, workWidth.value))
const columns = computed(() => (split.value ? `minmax(0, ${ratio.value}fr) minmax(0, ${1 - ratio.value}fr)` : 'minmax(0, 1fr)'))

const titleOf = (tab: Tab): string => controller.titleOf(tab) ?? t('tabs.untitled')


// first-shown order, never changed by a move
const renderOrder = ref<string[]>([])
watch(
  shownIds,
  (ids) => {
    for (const id of ids) if (!renderOrder.value.includes(id)) renderOrder.value = [...renderOrder.value, id]
    renderOrder.value = renderOrder.value.filter((id) => findTab(state.value, id))
  },
  { immediate: true, flush: 'sync' },
)
// Menus, popovers and tooltips of Nuxt UI sit in the body, not in their page: when a page leaves the view the one that is open is
// dismissed the way Escape does it (design D7); a modal dialog keeps its page in view and is left alone.
watch(
  () => [...shownIds.value].sort().join('|'),
  (now, before) => {
    if (now === before || typeof document === 'undefined') return
    const left = (before ?? '').split('|').some((id) => id !== '' && !now.split('|').includes(id))
    if (!left) return
    if (document.querySelector('[role="dialog"][data-state="open"], dialog[open], [aria-modal="true"]')) return
    if (document.querySelector('[role="menu"][data-state="open"], [data-reka-popper-content-wrapper] [data-state="open"], [role="tooltip"], [role="listbox"][data-state="open"]') === null) return
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true }))
  },
  { flush: 'sync' },
)
const rendered = computed(() => renderOrder.value.map((id) => findTab(state.value, id)).filter((tab): tab is Tab => !!tab))

interface Bar {
  side: Side
  tabs: Tab[]
  label: string
  column: number
  active: string | undefined
}
const bars = computed<Bar[]>(() => {
  if (!split.value) {
    return [{ side: state.value.activeSide, tabs: mergedOrder(state.value), label: t('tabs.label'), column: 1, active: state.value.active[state.value.activeSide] }]
  }
  return [
    { side: 0, tabs: tabsOf(state.value, 0), label: t('tabs.labelLeft'), column: 1, active: state.value.active[0] },
    { side: 1, tabs: tabsOf(state.value, 1), label: t('tabs.labelRight'), column: 2, active: state.value.active[1] },
  ]
})

const columnOf = (tab: Tab) => (split.value ? tab.side + 1 : 1)

const total = computed(() => state.value.tabs.length)
const moveReason = computed(() => (total.value < 2 ? t('tabs.moveDisabledOne') : !canSplit(workWidth.value) ? t('tabs.moveDisabledNarrow') : undefined))
const canMoveNow = computed(() => total.value > 1 && canSplit(workWidth.value))

function moveToOtherSide(id: string) {
  const tab = findTab(state.value, id)
  if (tab) controller.move(id, tab.side === 0 ? 1 : 0)
}

// ---- the border ----
const leftWidth = computed(() => Math.round(ratio.value * workWidth.value))
const edge = computed(() => ({
  now: leftWidth.value,
  min: SIDE_MIN,
  max: Math.max(SIDE_MIN, workWidth.value - SIDE_MIN),
  default: Math.round(workWidth.value / 2),
  set: (width: number) => controller.setRatio(width / workWidth.value),
  valueText: (width: number) => t('tabs.resizer.value', { width }),
}))

// ---- dragging ----
const dragging = ref(false)
const DRAG_TYPE = 'application/x-oea-tab'
let dragTimer: ReturnType<typeof setTimeout> | undefined
/**
 * The cover that keeps the pages from the drop is inserted after the drag has started: changing the DOM inside `dragstart` ends the
 * drag in Chromium. A drag that ends before that inserts none.
 */
function setDragging(value: boolean) {
  clearTimeout(dragTimer)
  if (value) dragTimer = setTimeout(() => (dragging.value = true))
  else dragging.value = false
}
onBeforeUnmount(() => clearTimeout(dragTimer))
function dropOnSide(event: DragEvent, side: Side) {
  setDragging(false)
  const id = event.dataTransfer?.getData(DRAG_TYPE)
  if (!id) return
  event.preventDefault()
  controller.move(id, side)
}
function dropOnBar(id: string, side: Side, index: number) {
  setDragging(false)
  const tab = findTab(state.value, id)
  if (!tab) return
  // one bar of one side orders by its index; the merged bar of two sides puts the tab at the end of its own side
  controller.move(id, split.value ? side : tab.side, split.value || !second.value ? index : undefined)
}
const dropAreas = computed(() => dragging.value && total.value > 1 && canSplit(workWidth.value))

// the focus goes to the page shown when the page that held it leaves the view by "Back" or a link (design D7); a click on the bar keeps it there
const root = ref<HTMLElement>()
// the id of the grid, which the border between the sides controls
const areaId = useId()

// closing or reloading the browser tab asks while a tab holds an input that is not saved (design D6)
function beforeUnload(event: BeforeUnloadEvent) {
  if (!state.value.tabs.some((tab) => controller.isDirty(tab.id))) return
  event.preventDefault()
  event.returnValue = ''
}
onMounted(() => window.addEventListener('beforeunload', beforeUnload))
onBeforeUnmount(() => window.removeEventListener('beforeunload', beforeUnload))
watch(
  shownIds,
  (now, before) => {
    const gone = (before ?? []).filter((id) => !now.includes(id))
    const held = gone.some((id) => root.value?.querySelector(`#tabpanel-${id}`)?.contains(document.activeElement))
    if (!held) return
    void nextTick(() => {
      const next = state.value.active[state.value.activeSide]
      root.value?.querySelector<HTMLElement>(`#tabpanel-${next}`)?.focus()
    })
  },
  { flush: 'pre' },
)

// ---- person ----
watch(() => (session.me ? principalKey(session.me) : undefined), () => controller.sync(), { immediate: true })

defineExpose({ controller })
</script>

<template>
  <div ref="root" class="relative grid h-full min-h-0 min-w-0 grid-rows-[auto_minmax(0,1fr)]" :style="{ gridTemplateColumns: columns }" :id="areaId">
    <TabBar
      v-for="bar in bars"
      :key="bar.side"
      :tabs="bar.tabs"
      :active-id="bar.active"
      :label="bar.label"
      :side="bar.side"
      :merged="!split"
      :side-active="split && bar.side === state.activeSide"
      :title-of="titleOf"
      :is-dirty="controller.isDirty"
      :can-move="canMoveNow"
      :total="total"
      :move-reason="moveReason"
      :can-close="(id: string) => !isLastStart(state, id, controller.startKey.value)"
      :column="bar.column"
      @pointerdown.capture="controller.activateSide(bar.side)"
      @activate="controller.activate"
      @close="controller.close"
      @close-others="controller.closeOthers"
      @move="moveToOtherSide"
      @drop-tab="(id: string, index: number) => dropOnBar(id, bar.side, index)"
      @dragging="setDragging"
    />
    <TabPage
      v-for="tab in rendered"
      :key="tab.id"
      :tab="tab"
      :env="controller.env(tab.id)"
      :in-view="shownIds.includes(tab.id)"
      :active="controller.isActive(tab.id)"
      :labelled-by="`tab-${tab.id}`"
      :column="columnOf(tab)"
      @pointerdown.capture="controller.activateSide(tab.side)"
      @focusin="controller.activateSide(tab.side)"
    />
    <div v-if="split" class="pointer-events-none absolute inset-y-0 z-10 flex" :style="{ left: `${ratio * 100}%` }">
      <!-- the border between the pages, always visible; the handle on it only shows on hover and focus -->
      <div aria-hidden="true" class="pointer-events-none absolute inset-y-0 left-0 w-px bg-accented" data-testid="tab-side-border" />
      <PanelResizer class="pointer-events-auto" :controls="areaId" :label="t('tabs.resizer.label')" :edge="edge" />
    </div>
    <!-- while a tab is dragged a cover keeps pointer and drop from the pages (canvas, embedded frames) -->
    <div v-if="dropAreas" class="z-20 col-[1/-1] row-start-2 grid min-h-0 grid-cols-3" data-testid="tab-drop-areas" @dragover.prevent @drop.prevent="setDragging(false)">
      <div class="border-2 border-dashed border-primary bg-primary/10" data-testid="tab-drop-left" @dragover.prevent @drop="dropOnSide($event, 0)"><span class="sr-only">{{ t('tabs.drop.left') }}</span></div>
      <div />
      <div class="border-2 border-dashed border-primary bg-primary/10" data-testid="tab-drop-right" @dragover.prevent @drop="dropOnSide($event, 1)"><span class="sr-only">{{ t('tabs.drop.right') }}</span></div>
    </div>
    <UnsavedInputsDialog :question="controller.question.value" />
  </div>
</template>
