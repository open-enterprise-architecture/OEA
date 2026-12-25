<script setup lang="ts">
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import {
  KEY_STEP,
  layout,
  limitedWidth,
  PANEL_LIMITS,
  setWidth,
  shown,
  WORK_AREA_MIN,
  widthLimit,
  windowWidth,
  type PanelName,
} from './panelLayout'

// The inner edge of a side panel (US-170 AC4, design D2 of us-170-main-window): a separator that changes the width by
// pointer and by keyboard. The arrow key towards the work area widens the panel, the one away from it narrows it; Home and
// End set the limits and a double click restores the default. A drag uses pointer capture, so it is not lost over the
// canvas, and it ends where the work area reaches its minimum without touching the other panel. The edge lies half over each
// neighbour and takes no width of its own, so that the work area keeps the width `shownWidths` computes.

// US-173 (design D5 of us-173-work-area-tabs) generalizes the edge: with `edge` it moves any value between two limits, e.g. the
// border between the two sides of the work area, with the same pointer and keyboard behaviour.
export interface EdgeSpec {
  /** the value now, and its limits */
  now: number
  min: number
  max: number
  /** the value a double click restores */
  default: number
  set: (value: number) => void
  /** the text a screen reader gets for the value */
  valueText: (value: number) => string
}

// US-172 (design D5 of us-172-message-log): with `orientation` "horizontal" the edge is the upper edge of the log under the work area. It
// moves by the vertical movement of the pointer: up enlarges, down reduces, and ArrowUp and ArrowDown do the same by `KEY_STEP`.
const props = defineProps<{ panel?: PanelName; controls: string; label: string; edge?: EdgeSpec; testId?: string; orientation?: 'vertical' | 'horizontal' }>()
const { t } = useI18n()

const panelName = (): PanelName => props.panel ?? 'explorer'
const limits = computed(() => (props.edge ? { min: props.edge.min, max: props.edge.max, default: props.edge.default } : PANEL_LIMITS[panelName()]))
const now = computed(() => (props.edge ? props.edge.now : shown.value[panelName()]))
const max = computed(() => (props.edge ? props.edge.max : widthLimit(panelName(), windowWidth.value, layout)))
/** the explorer widens to the right, the properties panel to the left */
const direction = props.edge || props.panel === 'explorer' ? 1 : -1

const horizontal = props.orientation === 'horizontal'
const drag = ref<{ pointer: number; x: number; width: number; other: number }>()

function other(): number {
  return shown.value[panelName() === 'explorer' ? 'properties' : 'explorer']
}

function down(event: PointerEvent) {
  if (event.button !== 0) return
  event.preventDefault()
  try {
    ;(event.currentTarget as HTMLElement).setPointerCapture?.(event.pointerId)
  } catch {
    // a pointer that is no longer active cannot be captured; the drag then ends with its own events
  }
  drag.value = { pointer: event.pointerId, x: horizontal ? event.clientY : event.clientX, width: now.value, other: horizontal ? 0 : other() }
}

function move(event: PointerEvent) {
  const current = drag.value
  if (!current || current.pointer !== event.pointerId) return
  const wanted = horizontal ? current.width + (current.x - event.clientY) : current.width + (event.clientX - current.x) * direction
  if (props.edge) {
    props.edge.set(Math.min(limits.value.max, Math.max(limits.value.min, wanted)))
    return
  }
  // the other panel keeps the width it had when the drag began
  const room = windowWidth.value - WORK_AREA_MIN - current.other
  setWidth(panelName(), Math.min(limits.value.max, Math.max(limits.value.min, Math.min(room, wanted))))
}

function end(event: PointerEvent) {
  if (drag.value?.pointer === event.pointerId) drag.value = undefined
}

function key(event: KeyboardEvent) {
  const towards = horizontal ? 'ArrowUp' : direction === 1 ? 'ArrowRight' : 'ArrowLeft'
  const away = horizontal ? 'ArrowDown' : direction === 1 ? 'ArrowLeft' : 'ArrowRight'
  let wanted: number
  if (event.key === towards) wanted = now.value + KEY_STEP
  else if (event.key === away) wanted = now.value - KEY_STEP
  else if (event.key === 'Home') wanted = limits.value.min
  else if (event.key === 'End') wanted = max.value
  else return
  event.preventDefault()
  if (props.edge) props.edge.set(Math.min(limits.value.max, Math.max(limits.value.min, wanted)))
  else setWidth(panelName(), limitedWidth(panelName(), wanted, windowWidth.value, layout))
}

function reset() {
  if (props.edge) props.edge.set(props.edge.default)
  else setWidth(panelName(), limits.value.default)
}
</script>

<template>
  <div
    role="separator"
    tabindex="0"
    :aria-orientation="horizontal ? 'horizontal' : 'vertical'"
    :aria-label="label"
    :aria-controls="controls"
    :aria-valuenow="now"
    :aria-valuemin="limits.min"
    :aria-valuemax="max"
    :aria-valuetext="edge ? edge.valueText(now) : t('mainWindow.resizer.value', { width: now })"
    :data-testid="testId ?? `resizer-${edge ? 'sides' : panel}`"
    :data-dragging="drag ? 'true' : undefined"
    class="group relative z-10 shrink-0 touch-none bg-transparent hover:bg-primary/30 focus-visible:bg-primary/40 focus-visible:outline-2 focus-visible:outline-primary data-[dragging=true]:bg-primary/40"
    :class="horizontal ? '-my-[3px] h-1.5 w-full cursor-row-resize' : '-mx-[3px] w-1.5 cursor-col-resize'"
    @pointerdown="down"
    @pointermove="move"
    @pointerup="end"
    @pointercancel="end"
    @lostpointercapture="end"
    @keydown="key"
    @dblclick="reset"
  />
</template>
