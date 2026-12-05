<script setup lang="ts">
import { onBeforeUnmount, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { renderPlantuml } from '../../api/diagramRendering'
import { looksLikeSvg, sanitizePlantumlSvg } from '../../markdown/plantuml'
import { capabilities, ensureCapabilities } from '../../rendering/capabilities'

// A `plantuml` block of a chapter (design D4 of us-078-plantuml-drawio; REQ-068, REQ-180 AC5): the backend forwards the
// source to the configured PlantUML server and returns the SVG, which the client sanitizes. Without a server no request
// is sent; without a server and on an error the block shows its code with a warning icon and the reason. In the editor
// preview the request is debounced and the previous one aborted.
const props = withDefaults(defineProps<{ source: string; fetchFn?: typeof fetch; debounce?: number }>(), { debounce: 0 })
const { t } = useI18n()
const svg = ref<string>()
const reason = ref<string>()
const loading = ref(true)
let controller: AbortController | undefined
let timer: ReturnType<typeof setTimeout> | undefined

async function render() {
  controller?.abort()
  const own = (controller = new AbortController())
  loading.value = true
  await ensureCapabilities(props.fetchFn)
  if (own.signal.aborted) return
  if (!capabilities.plantuml) {
    svg.value = undefined
    reason.value = 'not-configured'
    loading.value = false
    return
  }
  try {
    const result = await renderPlantuml(props.source, props.fetchFn, own.signal)
    if (own.signal.aborted) return
    if (result.ok && looksLikeSvg(result.svg)) {
      svg.value = sanitizePlantumlSvg(result.svg)
      reason.value = undefined
    } else {
      svg.value = undefined
      reason.value = result.ok ? 'invalid-response' : result.reason
    }
  } catch {
    if (own.signal.aborted) return
    svg.value = undefined
    reason.value = 'failed'
  }
  loading.value = false
}

function schedule() {
  clearTimeout(timer)
  controller?.abort()
  if (props.debounce > 0) {
    loading.value = true
    timer = setTimeout(() => void render(), props.debounce)
  } else {
    void render()
  }
}

watch(() => props.source, schedule, { immediate: true })
onBeforeUnmount(() => {
  clearTimeout(timer)
  controller?.abort()
})
</script>

<template>
  <figure class="my-3" data-testid="plantuml-block">
    <p v-if="loading" class="text-sm text-muted" data-testid="plantuml-loading">{{ t('documentation.diagram.loading') }}</p>
    <div v-else-if="svg" class="overflow-x-auto" data-testid="plantuml-svg" v-html="svg" />
    <div v-else class="rounded-md border border-warning p-3" data-testid="plantuml-fallback">
      <p class="mb-2 flex items-center gap-1 text-sm text-warning" role="alert" data-testid="plantuml-reason">
        <UIcon name="i-lucide-triangle-alert" class="size-4 shrink-0" />
        {{ t(`documentation.plantuml.${reason}`) }}
      </p>
      <pre class="overflow-x-auto text-sm"><code>{{ source }}</code></pre>
    </div>
  </figure>
</template>
