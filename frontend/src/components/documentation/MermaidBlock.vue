<script setup lang="ts">
import { ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { renderMermaid } from '../../markdown/mermaid'

// A `mermaid` block of a chapter, rendered as SVG in the client (design D7 of us-071-entity-documentation). A block
// that fails to render shows its code with an error mark and the message of the parser; the rest of the chapter still
// renders. Mermaid is loaded on the first block only.
const props = defineProps<{ source: string }>()
const { t } = useI18n()
const svg = ref<string>()
const error = ref<string>()
const loading = ref(true)
let generation = 0

async function render() {
  const current = ++generation
  loading.value = true
  const result = await renderMermaid(props.source)
  if (current !== generation) return
  svg.value = result.svg
  error.value = result.error
  loading.value = false
}
watch(() => props.source, render, { immediate: true })
</script>

<template>
  <figure class="my-3" data-testid="mermaid-block">
    <p v-if="loading" class="text-sm text-muted" data-testid="mermaid-loading">{{ t('documentation.diagram.loading') }}</p>
    <div v-else-if="svg" class="overflow-x-auto" data-testid="mermaid-svg" v-html="svg" />
    <div v-else class="rounded-md border border-error p-3" data-testid="mermaid-error">
      <p class="mb-2 flex items-center gap-1 text-sm text-error" role="alert">
        <UIcon name="i-lucide-triangle-alert" class="size-4 shrink-0" />
        {{ t('documentation.diagram.mermaidFailed') }} {{ error }}
      </p>
      <pre class="overflow-x-auto text-sm"><code>{{ source }}</code></pre>
    </div>
  </figure>
</template>
