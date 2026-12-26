<script setup lang="ts">
import { computed } from 'vue'
import { colourVar } from '../../../shared/presence/palette'
import type { PointerView } from '../collab/pointers'

// The mouse pointers of the others over a chapter (design D8 of us-178-document-co-editing), drawn in the manner of
// `CollabPresenceLayer.vue` of the diagrams: hidden from assistive technology, no pointer events, no transition. The block is
// found by its index among the children of `blocks`; a block that does not exist (yet) shows no pointer.
const props = defineProps<{ pointers: PointerView[]; blocks: HTMLElement | undefined; root: HTMLElement | undefined; revision?: number }>()

const placed = computed(() => {
  void props.revision
  const { blocks, root } = props
  if (!blocks || !root) return []
  const origin = root.getBoundingClientRect()
  return props.pointers.flatMap((pointer) => {
    const element = blocks.children[pointer.block] as HTMLElement | undefined
    if (!element) return []
    const rect = element.getBoundingClientRect()
    return [{ ...pointer, left: rect.left - origin.left + pointer.x * rect.width, top: rect.top - origin.top + pointer.y * rect.height }]
  })
})
</script>

<template>
  <div class="pointer-events-none absolute inset-0 overflow-hidden" aria-hidden="true" data-testid="document-pointers">
    <div v-for="pointer in placed" :key="pointer.participantId" class="absolute flex items-start gap-1" :style="{ left: `${pointer.left}px`, top: `${pointer.top}px` }" data-testid="document-pointer">
      <svg width="14" height="14" viewBox="0 0 14 14" :style="{ color: colourVar(pointer.colour) }"><path d="M1 1 L1 12 L4.5 9 L7 13 L9 12 L6.5 8 L11 8 Z" fill="currentColor" /></svg>
      <span class="rounded px-1 text-xs text-inverted" :style="{ backgroundColor: colourVar(pointer.colour) }">{{ pointer.name }}</span>
    </div>
  </div>
</template>
