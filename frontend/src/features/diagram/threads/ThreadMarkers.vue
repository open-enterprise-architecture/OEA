<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { PX_PER_PT } from '../state/canvasModel'
import type { ThreadSummary } from './threadApi'

// The markers of the open comment threads on the canvas (US-165, design D7 of us-165-diagram-notes-and-threads; SCR-021): a bubble
// with the number of comments at the top-right corner of the shape (the middle of the edge, or the position) the thread is about.
// A thread whose shape or edge is gone stays at its last position and is marked "Detached". The markers can be reached with Tab.
const props = defineProps<{
  threads: ThreadSummary[]
  viewport: { x: number; y: number; zoom: number }
  /** the place of a thread in pt: where its shape or edge is now, or `undefined` to use the position of the anchor */
  place: (thread: ThreadSummary) => { x: number; y: number } | undefined
  selected?: string
}>()
const emit = defineEmits<{ open: [threadId: string] }>()
const { t } = useI18n()

const markers = computed(() =>
  props.threads.map((thread) => {
    const at = props.place(thread) ?? thread.anchor
    return {
      thread,
      left: at.x * PX_PER_PT * props.viewport.zoom + props.viewport.x,
      top: at.y * PX_PER_PT * props.viewport.zoom + props.viewport.y,
    }
  }),
)
</script>

<template>
  <div class="pointer-events-none absolute inset-0 z-10 overflow-hidden" data-testid="thread-markers">
    <button
      v-for="marker in markers"
      :key="marker.thread.id"
      type="button"
      class="pointer-events-auto absolute flex -translate-x-1/2 -translate-y-1/2 items-center gap-0.5 rounded-full border px-1.5 py-0.5 text-xs shadow-sm focus-visible:outline-2 focus-visible:outline-offset-2"
      :class="[marker.thread.status === 'resolved' ? 'border-default bg-muted text-muted' : 'border-primary bg-primary text-inverted', marker.thread.detached ? 'border-dashed' : '', selected === marker.thread.id ? 'ring-2 ring-offset-1' : '']"
      :style="{ left: `${marker.left}px`, top: `${marker.top}px` }"
      :aria-label="`${t('diagrams.threads.marker', { count: marker.thread.commentCount }, marker.thread.commentCount)}${marker.thread.detached ? ` – ${t('diagrams.threads.detached')}` : ''}`"
      :data-testid="`thread-marker-${marker.thread.id}`"
      @click="emit('open', marker.thread.id)"
    >
      <span aria-hidden="true">💬</span>
      <span aria-hidden="true">{{ marker.thread.commentCount }}</span>
      <span v-if="marker.thread.detached" class="sr-only" aria-hidden="true">{{ t('diagrams.threads.detached') }}</span>
    </button>
  </div>
</template>
