<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { usePointerSender, type PointerView } from '../collab/pointers'
import DocumentPointers from './DocumentPointers.vue'

// The surface over a chapter on which the pointers of the others are drawn and the own one is sent (design D8 of
// us-178-document-co-editing): the blocks are the children of the editor (`.ProseMirror`) or of the read view
// (`.documentation-content`). In the preview of the editor nothing is sent.
const props = withDefaults(defineProps<{ pointers?: PointerView[]; send?: boolean; revision?: number }>(), { pointers: () => [], send: true })
const emit = defineEmits<{ pointer: [block: number, x: number, y: number] }>()
const frame = ref<HTMLElement>()
const blocks = (): HTMLElement | undefined => (frame.value?.querySelector('.ProseMirror, .documentation-content') as HTMLElement | null) ?? undefined
const sender = usePointerSender({ blocks, send: (block, x, y) => props.send && emit('pointer', block, x, y) })
onMounted(() => sender.attach(frame.value))
onBeforeUnmount(() => sender.detach(frame.value))
</script>

<template>
  <div ref="frame" class="relative" data-testid="pointer-surface">
    <slot />
    <DocumentPointers :pointers="pointers" :blocks="blocks()" :root="frame" :revision="revision" />
  </div>
</template>
