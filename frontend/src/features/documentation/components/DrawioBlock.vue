<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { isGraphModel } from '../state/drawio/bridge'
import { previewModel } from '../state/drawio/labelNames'
import type { MentionResolver } from '../../../shared/state/entityMention'
import { frameHeight } from '../../../drawio-viewer/protocol'
import { capabilities, ensureCapabilities } from '../state/rendering/capabilities'
import { session } from '../../../shared/state/session'
import DrawioEditorModal from './DrawioEditorModal.vue'

// A `drawio` block of a chapter (design D5 and D6 of us-078-plantuml-drawio; REQ-078 AC1 AC2 AC6 AC8 AC9): the preview is
// drawn within the instance, in a sandboxed frame without `allow-same-origin` (an opaque origin) that loads the viewer page
// of the application. The block posts `{ xml }` to the frame and accepts only `{ height }` from that frame. Invalid XML
// shows the code with an error mark, an empty block "Add Draw.io diagram". "Open in Draw.io" needs the editor URL,
// `entity:write` and a writable document. A name chosen with `[[` in a label shows its current name in the preview, the name of
// a deleted entity red and struck through (design D4 of us-180-drawio-label-names); the stored XML does not change.
const props = defineProps<{
  source: string
  fetchFn?: typeof fetch
  /** the document is writable: the block may be edited */
  editable?: boolean
  /** whether the chapter can hold the XML */
  accept?: (xml: string) => boolean
  /** what the names in labels show; without it every name is shown as stored */
  mentions?: MentionResolver
}>()
const emit = defineEmits<{ edit: []; save: [xml: string] }>()
const { t } = useI18n()

const frame = ref<HTMLIFrameElement>()
const height = ref(120)
const editing = ref(false)

/** The window opens; the editor of a shared text then holds the block, wherever others move it. */
function open() {
  emit('edit')
  editing.value = true
}

const empty = computed(() => props.source.trim() === '')
const valid = computed(() => !empty.value && isGraphModel(props.source))
const canWrite = computed(() => (session.me?.permissions ?? []).some((entry) => entry.permission === 'entity:write'))
const canEdit = computed(() => props.editable === true && canWrite.value && capabilities.drawioEditorUrl !== null)

const pending: MentionResolver = () => ({ status: 'pending' })
/** The XML with the current names, and the deleted entities of the labels. */
const model = computed(() => (valid.value ? previewModel(props.source, props.mentions ?? pending) : { xml: props.source, deleted: [] }))

function post() {
  frame.value?.contentWindow?.postMessage({ xml: model.value.xml }, '*')
}

function onMessage(event: MessageEvent) {
  if (!frame.value || event.source !== frame.value.contentWindow) return
  const next = frameHeight(event.data)
  if (next !== undefined) height.value = next
}

onMounted(() => {
  window.addEventListener('message', onMessage)
  void ensureCapabilities(props.fetchFn)
})
onBeforeUnmount(() => window.removeEventListener('message', onMessage))
watch(() => model.value.xml, post, { flush: 'post' })
</script>

<template>
  <figure class="my-3" data-testid="drawio-block">
    <div v-if="empty" class="flex items-center gap-2 rounded-md border border-dashed border-default p-3" data-testid="drawio-empty">
      <UIcon name="i-lucide-shapes" class="size-4 shrink-0 text-muted" />
      <UButton v-if="canEdit" size="sm" color="neutral" variant="outline" :label="t('documentation.drawio.add')" data-testid="drawio-add" @click="open" />
      <span v-else class="text-sm text-muted">{{ t('documentation.drawio.add') }}</span>
    </div>
    <div v-else-if="!valid" class="rounded-md border border-error p-3" data-testid="drawio-error">
      <p class="mb-2 flex items-center gap-1 text-sm text-error" role="alert">
        <UIcon name="i-lucide-triangle-alert" class="size-4 shrink-0" />
        {{ t('documentation.drawio.invalidSource') }}
      </p>
      <pre class="overflow-x-auto text-sm"><code>{{ source }}</code></pre>
      <UButton v-if="canEdit" class="mt-2" size="xs" color="neutral" variant="outline" icon="i-lucide-square-pen" :label="t('documentation.drawio.open')" data-testid="drawio-open" @click="open" />
    </div>
    <template v-else>
      <iframe
        ref="frame"
        src="/drawio-viewer/index.html"
        sandbox="allow-scripts"
        referrerpolicy="no-referrer"
        :title="t('documentation.drawio.preview')"
        class="w-full rounded-md border border-default bg-white"
        :style="{ height: `${height}px` }"
        data-testid="drawio-preview"
        @load="post"
      />
      <p v-if="model.deleted.length > 0" class="sr-only" data-testid="drawio-deleted">{{ t('documentation.drawio.deleted', { names: model.deleted.join(', ') }) }}</p>
      <UButton v-if="canEdit" class="mt-2" size="xs" color="neutral" variant="outline" icon="i-lucide-square-pen" :label="t('documentation.drawio.open')" data-testid="drawio-open" @click="open" />
    </template>
    <DrawioEditorModal v-if="canEdit && capabilities.drawioEditorUrl" v-model:open="editing" :editor-url="capabilities.drawioEditorUrl" :xml="valid ? source : ''" :accept="accept" :mentions="mentions" @save="emit('save', $event)" />
  </figure>
</template>
