<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { currentDocumentKeeper } from '../features/documentation/offline/documentHost'
import { documentTransfer } from '../features/documentation/offline/runner'
import { session } from '../shared/state/session'

// The status of the chapters kept on this device (US-179 AC6, design D6 of us-179-offline-document-text), in the main window under the
// status of the solutions: chapters waiting, "Session ended" with "Log in again", merging, merged, the texts not applied with the link to
// their list, deleted records with their number and reason, unreadable ones. One line each, all text and never colour alone; the live
// region is the one of `OfflineStatus.vue` (`region` is true only when the component stands alone).
const props = withDefaults(defineProps<{ region?: boolean }>(), { region: true })
const { t } = useI18n()

// a 401 of the transfer, the end of the session the stream reported, or no session; a logout resets the counts and leaves nothing to show
const sessionEnded = computed(() => documentTransfer.sessionEnded || !session.me)
const waiting = computed(() => documentTransfer.waiting)
const lines = computed(() => {
  const list: { id: string; text: string }[] = []
  if (sessionEnded.value) {
    if (waiting.value > 0) list.push({ id: 'session-ended', text: t('documentation.offlineStatus.sessionEnded', { count: waiting.value }, waiting.value) })
  } else if (documentTransfer.merging) list.push({ id: 'merging', text: t('documentation.offlineStatus.merging') })
  else if (waiting.value > 0) list.push({ id: 'waiting', text: t('documentation.offlineStatus.waiting', { count: waiting.value }, waiting.value) })
  if (!sessionEnded.value && documentTransfer.transferred > 0) list.push({ id: 'transferred', text: t('documentation.offlineStatus.transferred', { count: documentTransfer.transferred }, documentTransfer.transferred) })
  if (!sessionEnded.value && documentTransfer.notApplied > 0) list.push({ id: 'not-applied', text: t('documentation.offlineStatus.notApplied', { count: documentTransfer.notApplied }, documentTransfer.notApplied) })
  const withdrawn = documentTransfer.withdrawn
  if (!sessionEnded.value && withdrawn) list.push({ id: 'withdrawn', text: t('documentation.offlineStatus.withdrawn', { count: withdrawn.count }, withdrawn.count) })
  if (!sessionEnded.value && documentTransfer.unreadable > 0) list.push({ id: 'unreadable', text: t('documentation.offlineStatus.unreadable', { count: documentTransfer.unreadable }, documentTransfer.unreadable) })
  return list
})
const shown = computed(() => lines.value.length > 0)
// what is only news can be closed; what is still to do (waiting, not applied, session ended) stays
const dismissable = computed(() => !documentTransfer.merging && waiting.value === 0 && documentTransfer.notApplied === 0 && !sessionEnded.value)

function dismiss() {
  documentTransfer.transferred = 0
  documentTransfer.listed = 0
  documentTransfer.withdrawn = undefined
  documentTransfer.unreadable = 0
  const keeper = currentDocumentKeeper()
  if (keeper) keeper.state.unreadable = 0
}
</script>

<template>
  <div v-if="shown" class="flex flex-wrap items-center gap-x-3 gap-y-1 border-b border-default bg-elevated px-4 py-1 text-sm" data-testid="document-offline-status">
    <div :role="props.region ? 'status' : undefined" :aria-live="props.region ? 'polite' : undefined" class="flex flex-col gap-0.5">
      <p v-for="line in lines" :key="line.id" class="flex items-center gap-2" :data-testid="`document-offline-${line.id}`">
        <UIcon :name="line.id === 'merging' ? 'i-lucide-refresh-cw' : 'i-lucide-file-clock'" class="size-4 shrink-0" aria-hidden="true" />
        <span>{{ line.text }}</span>
      </p>
    </div>
    <UButton v-if="sessionEnded" size="xs" color="neutral" variant="outline" to="/login" :label="t('documentation.offlineStatus.loginAgain')" data-testid="document-offline-login" />
    <RouterLink v-if="!sessionEnded && documentTransfer.notApplied > 0" to="/documentation/kept-texts" class="text-primary underline" data-testid="document-offline-link">{{ t('documentation.offlineStatus.notAppliedOpen') }}</RouterLink>
    <UButton v-if="dismissable" size="xs" color="neutral" variant="ghost" :label="t('common.close')" data-testid="document-offline-dismiss" @click="dismiss" />
  </div>
</template>
