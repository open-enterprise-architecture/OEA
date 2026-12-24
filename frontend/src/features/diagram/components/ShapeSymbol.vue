<script setup lang="ts">
import { computed } from 'vue'
import { eventRings, eventStroke, MARKER_PATHS, type BpmnSymbol, type MarkerPath } from '../state/bpmnSymbols'

// The outline and the marker of a BPMN symbol (design D3 of us-074-bpmn-process-diagrams), drawn into the box of its parent: used by the
// shape of the canvas and by the stencil list (US-171, design D2 of us-171-stencil-list). `compact` is the small symbol of the list: it has
// no test IDs, so that the specs of the shapes find the shapes only, and a lane or pool shows its label band as a narrow strip.
const props = defineProps<{ symbol: BpmnSymbol; stroke: string; collection?: boolean; compact?: boolean }>()
const markerPaths = computed<MarkerPath[]>(() => (props.symbol.marker ? MARKER_PATHS[props.symbol.marker] : []))
</script>

<template>
  <svg v-if="symbol.kind === 'event'" class="absolute inset-0 size-full overflow-visible" viewBox="0 0 100 100" preserveAspectRatio="none" aria-hidden="true" :data-testid="compact ? undefined : 'symbol-outline'">
    <ellipse cx="50" cy="50" rx="49" ry="49" fill="var(--ui-bg)" :stroke="stroke" :stroke-width="eventStroke(symbol.position)" vector-effect="non-scaling-stroke" />
    <ellipse v-if="eventRings(symbol.position) === 2" cx="50" cy="50" rx="41" ry="41" fill="none" :stroke="stroke" stroke-width="1.5" vector-effect="non-scaling-stroke" />
  </svg>
  <svg v-else-if="symbol.kind === 'data-object'" class="absolute inset-0 size-full overflow-visible" viewBox="0 0 100 100" preserveAspectRatio="none" aria-hidden="true" :data-collection="collection ? 'true' : undefined" :data-testid="compact ? undefined : 'symbol-outline'">
    <path d="M3 2H68L97 30V98H3Z" fill="var(--ui-bg)" :stroke="stroke" stroke-width="2" stroke-linejoin="round" vector-effect="non-scaling-stroke" />
    <path d="M68 2V30H97" fill="none" :stroke="stroke" stroke-width="1.5" stroke-linejoin="round" vector-effect="non-scaling-stroke" />
    <path v-if="collection" d="M35 72V92M50 72V92M65 72V92" fill="none" :stroke="stroke" stroke-width="2" vector-effect="non-scaling-stroke" :data-testid="compact ? undefined : 'collection-marker'" />
  </svg>
  <svg v-else-if="symbol.kind === 'data-store'" class="absolute inset-0 size-full overflow-visible" viewBox="0 0 100 100" preserveAspectRatio="none" aria-hidden="true" :data-testid="compact ? undefined : 'symbol-outline'">
    <path d="M2 14V86A48 12 0 0 0 98 86V14" fill="var(--ui-bg)" :stroke="stroke" stroke-width="2" vector-effect="non-scaling-stroke" />
    <ellipse cx="50" cy="14" rx="48" ry="12" fill="var(--ui-bg)" :stroke="stroke" stroke-width="2" vector-effect="non-scaling-stroke" />
    <path d="M2 28A48 12 0 0 0 98 28" fill="none" :stroke="stroke" stroke-width="1.5" vector-effect="non-scaling-stroke" />
  </svg>
  <svg v-else-if="symbol.kind === 'gateway'" class="absolute inset-0 size-full overflow-visible" viewBox="0 0 100 100" preserveAspectRatio="none" aria-hidden="true" :data-testid="compact ? undefined : 'symbol-outline'">
    <polygon points="50,1 99,50 50,99 1,50" fill="var(--ui-bg)" :stroke="stroke" stroke-width="2" stroke-linejoin="round" vector-effect="non-scaling-stroke" />
  </svg>
  <div
    v-else
    class="absolute inset-0 bg-default"
    :class="{
      'rounded-lg border-2': symbol.kind === 'task' || symbol.kind === 'sub-process',
      'rounded-lg border-4': symbol.kind === 'call-activity',
      'border-2': symbol.kind === 'pool' || symbol.kind === 'lane',
      'border-y-2 border-s-2 bg-transparent!': symbol.kind === 'annotation',
      'rounded-lg border-2 border-dashed bg-transparent!': symbol.kind === 'group',
    }"
    :style="{ borderColor: stroke }"
    aria-hidden="true"
    :data-testid="compact ? undefined : 'symbol-outline'"
  />
  <div v-if="compact && (symbol.kind === 'pool' || symbol.kind === 'lane')" class="absolute inset-y-0 start-0 w-1.5 border-e-2" :style="{ borderColor: stroke }" aria-hidden="true" />
  <svg
    v-if="markerPaths.length > 0"
    class="absolute overflow-visible"
    :class="symbol.kind === 'task' ? (compact ? 'start-0.5 top-0.5 size-2.5' : 'start-1.5 top-1.5 size-4') : 'inset-[22%] size-[56%]'"
    viewBox="0 0 24 24"
    stroke-width="1.6"
    stroke-linecap="round"
    stroke-linejoin="round"
    aria-hidden="true"
    :data-marker="symbol.marker"
    :data-testid="compact ? undefined : 'symbol-marker'"
  >
    <path
      v-for="(path, index) in markerPaths"
      :key="index"
      :d="path.d"
      :fill="path.fill === 'solid' ? stroke : 'none'"
      :stroke="path.fill === 'background' ? 'var(--ui-bg)' : stroke"
    />
  </svg>
</template>
