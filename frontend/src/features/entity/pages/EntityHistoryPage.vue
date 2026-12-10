<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute } from 'vue-router'
import { workHistoryReader, type EntityHistory, type EntityVersion, type RestoreResult } from '../api/history'
import EntityHistoryView from '../components/EntityHistoryView.vue'
import PartialRestoreWizard from '../components/PartialRestoreWizard.vue'
import EntityName from '../../../shared/components/EntityName.vue'
import RestoreEntityModal from '../components/RestoreEntityModal.vue'
import { refreshSession, session } from '../../../shared/state/session'

// SCR-026 "Change history" (US-098, REQ-098; design D5 of us-098-entity-history): the page around the timeline
// (`EntityHistoryView`, shared with the tab "History" of SCR-051): the back link to the catalog the page was opened from
// (query parameter `from`), the title and the session check.
// Restore (US-101, US-102; design D5 of us-101-entity-restore): with `entity:write` and
// `entity:restore`, every version but the current one offers "Restore this version", which opens
// the modal SCR-027; a version written by a restore carries "Restored from vN" and its reason.
// Partial restore (US-104 to US-106; design D6 of us-104-partial-restore): "Partially restore"
// opens the wizard SCR-029; a partially restored version names its restored fields.
const props = defineProps<{ id: string; fetchFn?: typeof fetch }>()
const { t } = useI18n()
const route = useRoute()

const history = ref<EntityHistory>()
const versions = ref<EntityVersion[]>([])
const ready = ref(false)
const view = ref<InstanceType<typeof EntityHistoryView>>()
const restoreTarget = ref<number>()
const partialSource = ref<number>()
const restoredTo = ref<RestoreResult>()

const entityId = computed(() => Number(props.id))
const reader = computed(() => workHistoryReader(props.fetchFn))
const permissions = computed(() => new Set((session.me?.permissions ?? []).map((entry) => entry.permission)))
const canRead = computed(() => permissions.value.has('entity:read'))
const canRestore = computed(() => permissions.value.has('entity:write') && permissions.value.has('entity:restore'))

/** The catalog the page was opened from; only paths of this application. */
const back = computed(() => {
  const from = route.query.from
  return typeof from === 'string' && from.startsWith('/') && !from.startsWith('//') ? from : '/catalogs'
})

onMounted(async () => {
  await refreshSession(props.fetchFn)
  ready.value = true
})

function loaded(result: EntityHistory, all: EntityVersion[]) {
  history.value = result
  versions.value = all
}

/** After a restore: the timeline is reloaded with the new version; the diffs stay valid. */
async function restored(result: RestoreResult) {
  restoredTo.value = result
  await view.value?.reload()
}
</script>

<template>
  <main class="mx-auto flex max-w-4xl flex-col gap-6 p-4 sm:p-8">
    <RouterLink :to="back" data-testid="history-back" class="text-sm text-muted hover:text-default">
      ← {{ t('history.back') }}
    </RouterLink>

    <UAlert
      v-if="session.me && !canRead"
      data-testid="history-no-access"
      color="neutral"
      variant="subtle"
      :description="t('history.noAccess')"
    />

    <div v-if="history" class="flex flex-col gap-1">
      <h1 data-testid="history-title" class="text-2xl font-semibold text-highlighted">{{ t('history.title') }}: <EntityName :entity-id="Number(props.id)" :name="history.entityName" /></h1>
      <p class="text-sm text-muted">{{ t('history.intro') }}</p>
    </div>

    <EntityHistoryView
      v-if="ready && canRead"
      ref="view"
      :entity-id="entityId"
      :reader="reader"
      actions
      :can-restore="canRestore"
      @loaded="loaded"
      @restore="restoreTarget = $event"
      @partial-restore="partialSource = $event"
    >
      <template #notice>
        <UAlert
          v-if="restoredTo"
          data-testid="history-restored"
          color="success"
          variant="subtle"
          icon="i-lucide-circle-check"
          :description="t('restore.done', { version: restoredTo.version, target: restoredTo.restoredFromVersion })"
          close
          @update:open="restoredTo = undefined"
        />
      </template>
    </EntityHistoryView>

    <RestoreEntityModal
      v-if="restoreTarget !== undefined"
      :open="restoreTarget !== undefined"
      :entity-id="entityId"
      :target-version="restoreTarget"
      :fetch-fn="fetchFn"
      @update:open="(open: boolean) => { if (!open) restoreTarget = undefined }"
      @restored="restored"
    />
    <PartialRestoreWizard
      v-if="partialSource !== undefined && history"
      :open="partialSource !== undefined"
      :entity-id="entityId"
      :source-version="partialSource"
      :versions="versions"
      :current-version="history.currentVersion"
      :fetch-fn="fetchFn"
      @update:open="(open: boolean) => { if (!open) partialSource = undefined }"
      @restored="restored"
    />
  </main>
</template>
