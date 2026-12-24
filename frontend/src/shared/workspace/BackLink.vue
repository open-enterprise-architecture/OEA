<script setup lang="ts">
import { computed, inject } from 'vue'
import { TAB_CONTEXT } from './tabContext'

// A "Back to …" link of a page that was opened from another (US-173, design D2 of us-173-work-area-tabs): when that page is open in a
// tab, the link activates the tab as it is, with its present filter; when it was closed, the link opens the address named.
const props = defineProps<{ to: string }>()
const context = inject(TAB_CONTEXT, undefined)

const target = computed(() => {
  if (!context?.isOpen?.(props.to)) return props.to
  const at = props.to.search(/[?#]/)
  return at < 0 ? props.to : props.to.slice(0, at)
})
</script>

<template>
  <RouterLink :to="target"><slot /></RouterLink>
</template>
