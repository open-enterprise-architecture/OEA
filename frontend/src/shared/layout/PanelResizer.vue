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

const props = defineProps<{ panel: PanelName; controls: string; label: string }>()
const { t } = useI18n()

const limits = PANEL_LIMITS[props.panel]
const now = computed(() => shown.value[props.panel])
const max = computed(() => widthLimit(props.panel, windowWidth.value, layout))
/** the explorer widens to the right, the properties panel to the left */
const direction = props.panel === 'explorer' ? 1 : -1

const drag = ref<{ pointer: number; x: number; width: number; other: number }>()

function other(): number {
  return shown.value[props.panel === 'explorer' ? 'properties' : 'explorer']
}

function down(event: PointerEvent) {
  if (event.button !== 0) return
  event.preventDefault()
  try {
    ;(event.currentTarget as HTMLElement).setPointerCapture?.(event.pointerId)
  } catch {
    // a pointer that is no longer active cannot be captured; the drag then ends with its own events
  }
  drag.value = { pointer: event.pointerId, x: event.clientX, width: now.value, other: other() }
}

function move(event: PointerEvent) {
  const current = drag.value
  if (!current || current.pointer !== event.pointerId) return
  const wanted = current.width + (event.clientX - current.x) * direction
  // the other panel keeps the width it had when the drag began
  const room = windowWidth.value - WORK_AREA_MIN - current.other
  setWidth(props.panel, Math.min(limits.max, Math.max(limits.min, Math.min(room, wanted))))
}

function end(event: PointerEvent) {
  if (drag.value?.pointer === event.pointerId) drag.value = undefined
}

function key(event: KeyboardEvent) {
  const towards = props.panel === 'explorer' ? 'ArrowRight' : 'ArrowLeft'
  const away = props.panel === 'explorer' ? 'ArrowLeft' : 'ArrowRight'
  let wanted: number
  if (event.key === towards) wanted = now.value + KEY_STEP
  else if (event.key === away) wanted = now.value - KEY_STEP
  else if (event.key === 'Home') wanted = limits.min
  else if (event.key === 'End') wanted = max.value
  else return
  event.preventDefault()
  setWidth(props.panel, limitedWidth(props.panel, wanted, windowWidth.value, layout))
}

function reset() {
  setWidth(props.panel, limits.default)
}
</script>

<template>
  <div
    role="separator"
    tabindex="0"
    aria-orientation="vertical"
    :aria-label="label"
    :aria-controls="controls"
    :aria-valuenow="now"
    :aria-valuemin="limits.min"
    :aria-valuemax="max"
    :aria-valuetext="t('mainWindow.resizer.value', { width: now })"
    :data-testid="`resizer-${panel}`"
    :data-dragging="drag ? 'true' : undefined"
    class="group relative z-10 -mx-[3px] w-1.5 shrink-0 cursor-col-resize touch-none bg-transparent hover:bg-primary/30 focus-visible:bg-primary/40 focus-visible:outline-2 focus-visible:outline-primary data-[dragging=true]:bg-primary/40"
    @pointerdown="down"
    @pointermove="move"
    @pointerup="end"
    @pointercancel="end"
    @lostpointercapture="end"
    @keydown="key"
    @dblclick="reset"
  />
</template>
