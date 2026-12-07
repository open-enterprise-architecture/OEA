<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { renderDocument } from '../../../shared/state/markdown'
import { PLANTUML_DEBOUNCE_MS } from '../state/plantuml'
import DrawioBlock from './DrawioBlock.vue'
import MermaidBlock from './MermaidBlock.vue'
import OeaDiagramBlock from './OeaDiagramBlock.vue'
import PlantumlBlock from './PlantumlBlock.vue'

// The read view and the preview of a chapter (design D7 of us-071-entity-documentation, D4 to D6 of
// us-078-plantuml-drawio): the sanitized HTML of the Markdown, with a component mounted into the placeholder of every
// `mermaid`, `oea-diagram`, `plantuml` and `drawio` block. The source of a block stays in the renderer; only its index is
// in the DOM. In the editor preview (`editable`) a `drawio` block can be edited: it reports the new XML as `replace` with
// the index of the block.
const props = defineProps<{
  source: string
  fetchFn?: typeof fetch
  /** the preview of a writable chapter: the PlantUML request is debounced and a Draw.io block can be edited */
  editable?: boolean
  /** whether the chapter can hold the XML a block would get; by the index of the block */
  accept?: (index: number, xml: string) => boolean
}>()
const emit = defineEmits<{ replace: [index: number, xml: string] }>()
const root = ref<HTMLElement>()
const targets = ref<(HTMLElement | undefined)[]>([])
const rendered = computed(() => renderDocument(props.source))

async function collect() {
  await nextTick()
  const elements: (HTMLElement | undefined)[] = []
  root.value?.querySelectorAll<HTMLElement>('[data-oea-block]').forEach((element) => {
    elements[Number(element.dataset.oeaBlock)] = element
  })
  targets.value = elements
}

// the placeholders are replaced by the new HTML: let go of them before, find the new ones after
watch(() => rendered.value.html, () => (targets.value = []), { flush: 'pre' })
watch(() => rendered.value.html, collect, { flush: 'post' })
onMounted(collect)
</script>

<template>
  <div data-testid="markdown-view">
    <div ref="root" class="documentation-content" v-html="rendered.html" />
    <template v-for="(block, index) in rendered.blocks" :key="`${index}-${block.kind}`">
      <Teleport v-if="targets[index]" :to="targets[index]!">
        <MermaidBlock v-if="block.kind === 'mermaid'" :source="block.source" />
        <PlantumlBlock v-else-if="block.kind === 'plantuml'" :source="block.source" :fetch-fn="fetchFn" :debounce="editable ? PLANTUML_DEBOUNCE_MS : 0" />
        <DrawioBlock v-else-if="block.kind === 'drawio'" :source="block.source" :fetch-fn="fetchFn" :editable="editable" :accept="accept ? (xml: string) => accept!(index, xml) : undefined" @save="emit('replace', index, $event)" />
        <OeaDiagramBlock v-else :source="block.source" :fetch-fn="fetchFn" />
      </Teleport>
    </template>
  </div>
</template>

<style scoped>
.documentation-content :deep(h1) { font-size: 1.5rem; font-weight: 700; margin: 1rem 0 0.5rem; }
.documentation-content :deep(h2) { font-size: 1.25rem; font-weight: 700; margin: 1rem 0 0.5rem; }
.documentation-content :deep(h3) { font-size: 1.125rem; font-weight: 600; margin: 0.75rem 0 0.5rem; }
.documentation-content :deep(h4) { font-size: 1rem; font-weight: 600; margin: 0.75rem 0 0.5rem; }
.documentation-content :deep(p) { margin: 0.5rem 0; }
.documentation-content :deep(ul) { list-style: disc; padding-inline-start: 1.5rem; margin: 0.5rem 0; }
.documentation-content :deep(ol) { list-style: decimal; padding-inline-start: 1.5rem; margin: 0.5rem 0; }
.documentation-content :deep(pre) { overflow-x: auto; padding: 0.75rem; border-radius: 0.375rem; background: var(--ui-bg-elevated); margin: 0.5rem 0; }
.documentation-content :deep(code) { font-family: ui-monospace, monospace; font-size: 0.875em; }
.documentation-content :deep(a) { color: var(--ui-primary); text-decoration: underline; }
.documentation-content :deep(blockquote) { border-inline-start: 3px solid var(--ui-border-accented); padding-inline-start: 0.75rem; color: var(--ui-text-muted); margin: 0.5rem 0; }
.documentation-content :deep(table) { border-collapse: collapse; margin: 0.5rem 0; }
.documentation-content :deep(th), .documentation-content :deep(td) { border: 1px solid var(--ui-border); padding: 0.25rem 0.5rem; text-align: start; }
.documentation-content :deep(th) { background: var(--ui-bg-elevated); }
</style>
