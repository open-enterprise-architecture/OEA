<script setup lang="ts">
import { computed } from 'vue'
import { PX_PER_PT } from '../state/canvasModel'
import { colourVar } from '../collab/presence'
import type { Participant, Pointer } from '../collab/session'

// The pointers and selections of the other participants on the canvas (US-161, design D8 of us-161-collaboration-presence; SCR-021):
// an arrow with the name at the pointer, an outline of 2 px with a name tag around each selected shape. Positions are in canvas
// coordinates (pt) and follow pan and zoom of the viewport. The layer is hidden from assistive technology, takes no focus and lets
// every pointer event through; the list of participants carries the information.
const props = defineProps<{
  /** the participants, the own one first; it is never drawn */
  participants: Participant[]
  pointers: Record<string, Pointer>
  selections: Record<string, string[]>
  viewport: { x: number; y: number; zoom: number }
  /** the box of a shape in pt, or undefined for a shape that is not on the canvas */
  bounds: (shapeId: string) => { x: number; y: number; width: number; height: number } | undefined
}>()

const OUTLINE = 2

const others = computed(() => props.participants.slice(1))

function screen(pt: number, offset: number): number {
  return pt * PX_PER_PT * props.viewport.zoom + offset
}

const arrows = computed(() =>
  others.value.flatMap((participant) => {
    const pointer = props.pointers[participant.participantId]
    return pointer ? [{ participant, left: screen(pointer.x, props.viewport.x), top: screen(pointer.y, props.viewport.y) }] : []
  }),
)

const outlines = computed(() => {
  // several participants on one shape stack their outlines outward by 2 px each
  const stacked = new Map<string, number>()
  return others.value.flatMap((participant) =>
    (props.selections[participant.participantId] ?? []).flatMap((shapeId) => {
      const box = props.bounds(shapeId)
      if (!box) {
        return []
      }
      const level = stacked.get(shapeId) ?? 0
      stacked.set(shapeId, level + 1)
      const grow = OUTLINE * (level + 1)
      return [
        {
          key: `${participant.participantId}-${shapeId}`,
          participant,
          left: screen(box.x, props.viewport.x) - grow,
          top: screen(box.y, props.viewport.y) - grow,
          width: box.width * PX_PER_PT * props.viewport.zoom + 2 * grow,
          height: box.height * PX_PER_PT * props.viewport.zoom + 2 * grow,
        },
      ]
    }),
  )
})
</script>

<template>
  <div aria-hidden="true" class="pointer-events-none absolute inset-0 z-10 overflow-hidden" data-testid="collab-layer">
    <div
      v-for="outline in outlines"
      :key="outline.key"
      class="pointer-events-none absolute rounded-sm border-2"
      :style="{ left: `${outline.left}px`, top: `${outline.top}px`, width: `${outline.width}px`, height: `${outline.height}px`, borderColor: colourVar(outline.participant.colour) }"
      :data-testid="`presence-outline-${outline.key}`"
    >
      <span
        class="absolute -top-5 -left-0.5 max-w-40 truncate rounded-sm px-1 text-xs leading-4 text-inverted"
        :style="{ backgroundColor: colourVar(outline.participant.colour) }"
      >
        {{ outline.participant.displayName }}
      </span>
    </div>
    <div
      v-for="arrow in arrows"
      :key="arrow.participant.participantId"
      class="pointer-events-none absolute transition-transform duration-75 motion-reduce:transition-none"
      :style="{ left: '0px', top: '0px', transform: `translate(${arrow.left}px, ${arrow.top}px)` }"
      :data-testid="`presence-pointer-${arrow.participant.participantId}`"
      :data-left="arrow.left"
      :data-top="arrow.top"
    >
      <svg width="16" height="16" viewBox="0 0 16 16" class="block" :style="{ color: colourVar(arrow.participant.colour) }">
        <path d="M1 1 L1 13 L4.5 9.5 L7.5 15 L9.5 14 L6.5 8.5 L11.5 8.5 Z" fill="currentColor" stroke="white" stroke-width="1" />
      </svg>
      <span
        class="absolute top-4 left-3 max-w-40 truncate rounded-sm px-1 text-xs leading-4 text-inverted"
        :style="{ backgroundColor: colourVar(arrow.participant.colour) }"
      >
        {{ arrow.participant.displayName }}
      </span>
    </div>
  </div>
</template>
