<script setup lang="ts">
import { computed, inject, onBeforeUnmount, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { editorXml, savedXml } from '../state/drawio/labelNames'
import { EMPTY_MODEL, PLUGIN_READY_TIMEOUT_MS, editorEvent, embedUrl, originOf, pluginEvent, savedModel, searchResults } from '../state/drawio/bridge'
import { entitySearchKey } from '../state/drawio/entitySearch'
import type { MentionResolver, MentionSearch } from '../../../shared/state/entityMention'
import { capabilities } from '../state/rendering/capabilities'
import { currentLanguage } from '../../../i18n'

// The Draw.io editor in a modal frame on the configured origin (design D6 of us-078-plantuml-drawio; REQ-078 AC2 AC3 AC4,
// REQ-180 AC3). The frame is sandboxed; `allow-same-origin` is safe, because the frame has an origin of its own. The
// bridge accepts a message only from that origin and from the window of the frame, and posts only to that origin. The
// JSON protocol: `init` is answered with `load`, `save` puts the model into the block (when `accept` takes it), `exit`
// closes the modal. With the entity search on (`capabilities.drawioEntitySearch`, design D4 and D5 of
// us-077-drawio-entity-search), the editor loads the OEA plugin: it sends search texts, and the bridge answers with names
// and metatypes only, to the editor origin and the frame window only.
const props = defineProps<{
  /** the origin of the editor (`drawioEditorUrl`) */
  editorUrl: string
  /** the XML of the block; empty for a new block */
  xml: string
  /** whether the chapter can hold the XML; false keeps the modal open with the limit message */
  accept?: (xml: string) => boolean
  /** the search the plugin's queries run (the entities, or the state of a solution); defaults to the one the page provides */
  search?: MentionSearch
  /** what the names in labels show: the editor opens with the current names (design D5 of us-180-drawio-label-names) */
  mentions?: MentionResolver
}>()
const open = defineModel<boolean>('open', { required: true })
const emit = defineEmits<{ save: [xml: string] }>()
const { t } = useI18n()

const frame = ref<HTMLIFrameElement>()
const message = ref<string>()
const origin = computed(() => originOf(props.editorUrl))
const entitySearch = computed(() => capabilities.drawioEntitySearch)
const src = computed(() => (origin.value ? embedUrl(origin.value, currentLanguage(), entitySearch.value ? window.location.origin : undefined) : undefined))
const providedSearch = inject(entitySearchKey, undefined)
const pluginMissing = ref(false)
let pluginReady = false
let readyTimer: ReturnType<typeof setTimeout> | undefined
let pending: AbortController | undefined

function stopSearch() {
  clearTimeout(readyTimer)
  readyTimer = undefined
  pending?.abort()
  pending = undefined
}

/** Runs the search of a query of the plugin; a newer query drops the one still pending. */
async function answer(seq: number, query: string) {
  pending?.abort()
  const controller = (pending = new AbortController())
  let reply: object
  try {
    const search = props.search ?? providedSearch
    reply = searchResults(seq, search ? await search(query, controller.signal) : [])
  } catch {
    if (controller.signal.aborted) return
    reply = searchResults(seq, [], true)
  }
  if (controller.signal.aborted) return
  pending = undefined
  post(reply)
}

function post(payload: object) {
  if (origin.value && frame.value?.contentWindow) {
    frame.value.contentWindow.postMessage(JSON.stringify(payload), origin.value)
  }
}

function onMessage(event: MessageEvent) {
  if (!open.value || event.origin !== origin.value || !frame.value || event.source !== frame.value.contentWindow) return
  if (entitySearch.value) {
    const fromPlugin = pluginEvent(event.data)
    if (fromPlugin?.kind === 'ready') {
      pluginReady = true
      pluginMissing.value = false
      clearTimeout(readyTimer)
      return
    }
    if (fromPlugin?.kind === 'search') {
      void answer(fromPlugin.seq, fromPlugin.q)
      return
    }
  }
  const received = editorEvent(event.data)
  if (!received) return
  if (received.event === 'init') {
    post({ action: 'load', xml: props.xml.trim() === '' ? EMPTY_MODEL : props.mentions ? editorXml(props.xml, props.mentions) : props.xml, autosave: 0 })
    // the plugin announces itself before the editor says `init`; without it there is no search in labels
    if (entitySearch.value && !pluginReady) {
      clearTimeout(readyTimer)
      readyTimer = setTimeout(() => (pluginMissing.value = true), PLUGIN_READY_TIMEOUT_MS)
    }
  } else if (received.event === 'save' && received.xml !== undefined) {
    const parsed = savedModel(received.xml)
    // a name that is no longer in its label loses its reference; the limit of the chapter applies to what is stored
    const saved = parsed.ok ? { ok: true as const, xml: savedXml(parsed.xml) } : parsed
    if (!saved.ok) {
      message.value = t(saved.reason === 'compressed' ? 'documentation.drawio.compressed' : 'documentation.drawio.invalid')
    } else if (props.accept && !props.accept(saved.xml)) {
      message.value = t('documentation.drawio.limit')
    } else {
      emit('save', saved.xml)
      open.value = false
    }
  } else if (received.event === 'exit') {
    open.value = false
  }
}

watch(open, (value) => {
  message.value = undefined
  pluginMissing.value = false
  pluginReady = false
  stopSearch()
  if (value) window.addEventListener('message', onMessage)
  else window.removeEventListener('message', onMessage)
}, { immediate: true })
onBeforeUnmount(() => {
  window.removeEventListener('message', onMessage)
  stopSearch()
})
</script>

<template>
  <UModal v-model:open="open" :title="t('documentation.drawio.title')" :description="t('documentation.drawio.description')" :ui="{ content: 'max-w-6xl h-[85vh]', body: 'flex-1 min-h-0 p-0 sm:p-0' }">
    <template #body>
      <div class="flex h-full flex-col" data-testid="drawio-editor">
        <p v-if="message" class="px-4 py-2 text-sm text-error" role="alert" data-testid="drawio-editor-message">{{ message }}</p>
        <p v-if="pluginMissing" class="px-4 py-2 text-sm text-warning" role="status" data-testid="drawio-plugin-missing">{{ t('documentation.drawio.pluginMissing') }}</p>
        <iframe
          v-if="src"
          ref="frame"
          :src="src"
          :title="t('documentation.drawio.title')"
          sandbox="allow-scripts allow-same-origin allow-downloads allow-popups"
          referrerpolicy="no-referrer"
          class="min-h-0 w-full flex-1 border-0"
          data-testid="drawio-editor-frame"
        />
      </div>
    </template>
  </UModal>
</template>
