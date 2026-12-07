<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { fetchDiagram, type Diagram } from '../../diagram/api/diagrams'
import { fetchDiagramView, type DiagramView } from '../../diagram/api/diagramView'
import DiagramCanvas from '../../diagram/components/DiagramCanvas.vue'

// An `oea-diagram` block of a chapter: the ID of a diagram, rendered read-only on the canvas in a frame 400 px high,
// with the name of the diagram and the link "Open diagram" (design D7 of us-071-entity-documentation). The diagram is
// loaded when the block scrolls into view; a diagram that is deleted or unknown shows "Diagram not available".
const props = defineProps<{ source: string; fetchFn?: typeof fetch }>()
const { t } = useI18n()
const root = ref<HTMLElement>()
const state = ref<'idle' | 'loading' | 'ready' | 'missing'>('idle')
const diagram = ref<Diagram>()
const view = ref<DiagramView>()
let observer: IntersectionObserver | undefined

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i

async function load() {
  const id = props.source.trim()
  if (!UUID.test(id)) {
    state.value = 'missing'
    return
  }
  state.value = 'loading'
  try {
    const [found, canvas] = await Promise.all([fetchDiagram(id, props.fetchFn), fetchDiagramView(id, props.fetchFn)])
    if (found && canvas) {
      diagram.value = found
      view.value = canvas
      state.value = 'ready'
      return
    }
  } catch {
    // a failed read shows the same as a deleted diagram
  }
  state.value = 'missing'
}

onMounted(() => {
  if (typeof IntersectionObserver === 'undefined' || !root.value) {
    void load()
    return
  }
  observer = new IntersectionObserver((entries) => {
    if (entries.some((entry) => entry.isIntersecting)) {
      observer?.disconnect()
      void load()
    }
  })
  observer.observe(root.value)
})
onBeforeUnmount(() => observer?.disconnect())
</script>

<template>
  <figure ref="root" class="my-3 rounded-md border border-default" data-testid="oea-diagram-block">
    <p v-if="state === 'idle' || state === 'loading'" class="p-3 text-sm text-muted" data-testid="oea-diagram-loading">{{ t('documentation.diagram.loading') }}</p>
    <p v-else-if="state === 'missing'" class="p-3 text-sm text-muted" data-testid="oea-diagram-missing">{{ t('documentation.diagram.unavailable') }}</p>
    <template v-else-if="diagram && view">
      <figcaption class="flex flex-wrap items-center justify-between gap-2 border-b border-default px-3 py-2 text-sm">
        <span class="font-medium" data-testid="oea-diagram-name">{{ diagram.name }}</span>
        <RouterLink :to="`/diagrams/${diagram.id}`" class="text-primary underline-offset-2 hover:underline" data-testid="oea-diagram-open">{{ t('documentation.diagram.open') }}</RouterLink>
      </figcaption>
      <div class="h-[400px]" data-testid="oea-diagram-canvas">
        <DiagramCanvas :view="view" :version="diagram.version" :editable="false" :fetch-fn="fetchFn" />
      </div>
    </template>
  </figure>
</template>
