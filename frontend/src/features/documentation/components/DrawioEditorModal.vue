<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { EMPTY_MODEL, editorEvent, embedUrl, originOf, savedModel } from '../state/drawio/bridge'
import { currentLanguage } from '../../../i18n'

// The Draw.io editor in a modal frame on the configured origin (design D6 of us-078-plantuml-drawio; REQ-078 AC2 AC3 AC4,
// REQ-180 AC3). The frame is sandboxed; `allow-same-origin` is safe, because the frame has an origin of its own. The
// bridge accepts a message only from that origin and from the window of the frame, and posts only to that origin. The
// JSON protocol: `init` is answered with `load`, `save` puts the model into the block (when `accept` takes it), `exit`
// closes the modal.
const props = defineProps<{
  /** the origin of the editor (`drawioEditorUrl`) */
  editorUrl: string
  /** the XML of the block; empty for a new block */
  xml: string
  /** whether the chapter can hold the XML; false keeps the modal open with the limit message */
  accept?: (xml: string) => boolean
}>()
const open = defineModel<boolean>('open', { required: true })
const emit = defineEmits<{ save: [xml: string] }>()
const { t } = useI18n()

const frame = ref<HTMLIFrameElement>()
const message = ref<string>()
const origin = computed(() => originOf(props.editorUrl))
const src = computed(() => (origin.value ? embedUrl(origin.value, currentLanguage()) : undefined))

function post(payload: object) {
  if (origin.value && frame.value?.contentWindow) {
    frame.value.contentWindow.postMessage(JSON.stringify(payload), origin.value)
  }
}

function onMessage(event: MessageEvent) {
  if (!open.value || event.origin !== origin.value || !frame.value || event.source !== frame.value.contentWindow) return
  const received = editorEvent(event.data)
  if (!received) return
  if (received.event === 'init') {
    post({ action: 'load', xml: props.xml.trim() === '' ? EMPTY_MODEL : props.xml, autosave: 0 })
  } else if (received.event === 'save' && received.xml !== undefined) {
    const saved = savedModel(received.xml)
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
  if (value) window.addEventListener('message', onMessage)
  else window.removeEventListener('message', onMessage)
}, { immediate: true })
onBeforeUnmount(() => window.removeEventListener('message', onMessage))
</script>

<template>
  <UModal v-model:open="open" :title="t('documentation.drawio.title')" :description="t('documentation.drawio.description')" :ui="{ content: 'max-w-6xl h-[85vh]', body: 'flex-1 min-h-0 p-0 sm:p-0' }">
    <template #body>
      <div class="flex h-full flex-col" data-testid="drawio-editor">
        <p v-if="message" class="px-4 py-2 text-sm text-error" role="alert" data-testid="drawio-editor-message">{{ message }}</p>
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
