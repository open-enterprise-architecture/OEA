<script setup lang="ts">
import { computed, useId } from 'vue'
import { ptToPx } from '../state/canvasModel'
import { GRID, GRID_MAJOR } from '../state/grid'

// The grid of the canvas (SCR-021, US-121; design D2 of us-121-canvas-grid): thin lines every 5 pt and stronger ones every 25 pt, drawn as
// two SVG patterns that follow pan and zoom, behind the shapes and edges. The lines are decoration: aria-hidden, no pointer events.
// Lines closer than 4 px are left out.
const props = defineProps<{ viewport: { x: number; y: number; zoom: number } }>()

/** The least distance of two lines in px; the comparison allows for rounding (20/3 x 0.6 is not exactly 4). */
const LEAST_PX = 4
const EPSILON = 1e-9

const id = useId()
const thin = computed(() => ptToPx(GRID) * props.viewport.zoom)
const major = computed(() => ptToPx(GRID_MAJOR) * props.viewport.zoom)
const showThin = computed(() => thin.value >= LEAST_PX - EPSILON)
const showMajor = computed(() => major.value >= LEAST_PX - EPSILON)
</script>

<template>
  <svg class="pointer-events-none absolute inset-0 size-full" aria-hidden="true" focusable="false" data-testid="canvas-grid">
    <defs>
      <pattern :id="`${id}-thin`" :x="viewport.x" :y="viewport.y" :width="thin" :height="thin" patternUnits="userSpaceOnUse">
        <path :d="`M0 0.5H${thin}M0.5 0V${thin}`" fill="none" stroke="var(--ui-border)" stroke-width="1" />
      </pattern>
      <pattern :id="`${id}-major`" :x="viewport.x" :y="viewport.y" :width="major" :height="major" patternUnits="userSpaceOnUse">
        <path :d="`M0 0.5H${major}M0.5 0V${major}`" fill="none" stroke="var(--ui-border-accented)" stroke-opacity="0.8" stroke-width="1" />
      </pattern>
    </defs>
    <rect v-if="showThin" data-testid="canvas-grid-thin" :data-step="thin" width="100%" height="100%" :fill="`url(#${id}-thin)`" />
    <rect v-if="showMajor" data-testid="canvas-grid-major" :data-step="major" width="100%" height="100%" :fill="`url(#${id}-major)`" />
  </svg>
</template>
