<script setup lang="ts">
import { ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { deleteEntityFromRepository, fetchDeletionPreview, type EntityDeletionPreview } from '../../entity/api/entityDeletion'
import { rateLimitMessage } from '../../../shared/api/problem'
import type { SubmitResult, WireOperation } from '../collab/session'

// "Delete from repository" (SCR-021, REQ-146, US-074; design D6 of s17-entity-delete): the
// confirmation shows what the deletion takes along - children, connections and the active solutions
// whose deltas become conflicts - and deletes at once with the version of the preview. A change of
// the entity since then (412) offers to read the preview again.
// In a live collaboration session the deletion is an operation of the session (`entity.delete`, design D5 of us-163-live-shape-movement), so
// that the others see it at once; `submit` is the session's. A version conflict (`entity-version-conflict`) is the 412 of the REST call.
// Without a connection (US-164, design D10 of us-164-offline-diagram-editing) the dialog shows the last preview read on the page (`cached`),
// or says that the effects are checked at the merge, and "Delete" hands the deletion to the canvas (`keep`) instead of sending it.
const props = defineProps<{ entityId: number | undefined; fetchFn?: typeof fetch; submit?: (ops: WireOperation[]) => Promise<SubmitResult>; offline?: boolean; cached?: EntityDeletionPreview }>()
const open = defineModel<boolean>('open', { required: true })
const emit = defineEmits<{ deleted: [ids: number[]]; preview: [preview: EntityDeletionPreview]; keep: [entityId: number] }>()
const { t } = useI18n()

const preview = ref<EntityDeletionPreview>()
const loading = ref(false)
const submitting = ref(false)
/** the message of a failed preview or deletion, with whether the preview can be read again */
const failure = ref<{ text: string; again: boolean }>()

async function load() {
  if (props.entityId === undefined) {
    return
  }
  loading.value = true
  failure.value = undefined
  preview.value = undefined
  if (props.offline) {
    preview.value = props.cached
    loading.value = false
    return
  }
  try {
    const outcome = await fetchDeletionPreview(props.entityId, props.fetchFn)
    if (outcome.ok) {
      preview.value = outcome.value
      emit('preview', outcome.value)
    } else {
      const rejection = outcome.rejection
      failure.value = {
        text:
          rateLimitMessage(rejection) ??
          (rejection.status === 422
            ? t('diagrams.repositoryDelete.notDeletable')
            : rejection.status === 404
              ? t('diagrams.repositoryDelete.gone')
              : rejection.status === 403
                ? t('diagrams.repositoryDelete.forbidden')
                : t('diagrams.repositoryDelete.loadFailed')),
        again: false,
      }
    }
  } catch {
    failure.value = { text: t('common.backendUnreachable'), again: false }
  } finally {
    loading.value = false
  }
}

/** The deletion as an operation of the session: `ack` lists what was deleted, `reject` says why not. */
async function confirmThroughSession(submit: (ops: WireOperation[]) => Promise<SubmitResult>, id: number, version: number, name: string) {
  const result = await submit([{ kind: 'entity.delete', target: String(id), expectedVersion: version }])
  if (result.ok) {
    const deleted = (result.old[0] as { deleted?: unknown } | undefined)?.deleted
    open.value = false
    emit('deleted', Array.isArray(deleted) ? deleted.filter((entry): entry is number => typeof entry === 'number') : [id])
    return
  }
  switch (result.code) {
    case 'entity-version-conflict':
      failure.value = { text: t('diagrams.repositoryDelete.changed', { name }), again: true }
      break
    case 'entity-blocked':
      failure.value = { text: t('diagrams.repositoryDelete.blocked', { names: result.message }), again: false }
      break
    case 'forbidden':
      failure.value = { text: t('diagrams.repositoryDelete.forbidden'), again: false }
      break
    case 'deleted':
      failure.value = { text: t('diagrams.repositoryDelete.gone'), again: false }
      break
    case 'connection-lost':
      failure.value = { text: t('common.backendUnreachable'), again: false }
      break
    case 'rate-limited':
      failure.value = { text: t('diagrams.repositoryDelete.failed'), again: false }
      break
    default:
      failure.value = { text: /^[A-Z_]+$/.test(result.code) ? t('diagrams.repositoryDelete.notDeletable') : t('diagrams.repositoryDelete.failed'), again: false }
  }
}

watch(
  () => [open.value, props.entityId] as const,
  ([isOpen]) => {
    if (isOpen) {
      void load()
    }
  },
  { immediate: true },
)

async function confirm() {
  if (props.offline && props.entityId !== undefined) {
    open.value = false
    emit('keep', props.entityId)
    return
  }
  if (!preview.value) {
    return
  }
  submitting.value = true
  failure.value = undefined
  try {
    if (props.submit) {
      await confirmThroughSession(props.submit, preview.value.entity.id, preview.value.entity.version, preview.value.entity.name)
      return
    }
    const outcome = await deleteEntityFromRepository(preview.value.entity.id, preview.value.entity.version, props.fetchFn)
    if (outcome.ok) {
      open.value = false
      emit('deleted', outcome.value.deleted)
      return
    }
    const rejection = outcome.rejection
    if (rejection.status === 412) {
      failure.value = { text: t('diagrams.repositoryDelete.changed', { name: preview.value.entity.name }), again: true }
    } else if (rejection.status === 409 && rejection.problemType === 'entity-blocked') {
      const names = (rejection.entities ?? []).map((entry) => entry.entityName).join(', ')
      failure.value = { text: t('diagrams.repositoryDelete.blocked', { names }), again: false }
    } else if (rejection.status === 403) {
      failure.value = { text: t('diagrams.repositoryDelete.forbidden'), again: false }
    } else if (rejection.status === 404) {
      failure.value = { text: t('diagrams.repositoryDelete.gone'), again: false }
    } else if (rejection.status === 422) {
      failure.value = { text: t('diagrams.repositoryDelete.notDeletable'), again: false }
    } else {
      failure.value = { text: rateLimitMessage(rejection) ?? t('diagrams.repositoryDelete.failed'), again: false }
    }
  } catch {
    failure.value = { text: t('common.backendUnreachable'), again: false }
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <UModal
    v-model:open="open"
    :title="preview ? t('diagrams.repositoryDelete.title', { name: preview.entity.name }) : t('diagrams.repositoryDelete.action')"
    :description="t('diagrams.repositoryDelete.hint')"
  >
    <template #body>
      <div class="flex flex-col gap-4" data-testid="repository-delete-dialog">
        <UAlert v-if="offline" data-testid="repository-delete-offline" color="warning" variant="subtle" role="status" :description="preview ? t('diagrams.offline.previewOld') : t('diagrams.offline.noPreview')" />
        <p v-if="loading" data-testid="repository-delete-loading" class="text-sm text-muted" role="status">{{ t('diagrams.repositoryDelete.loading') }}</p>
        <template v-if="preview">
          <ul class="flex flex-col gap-1 text-sm" data-testid="repository-delete-counts">
            <li>{{ t('diagrams.repositoryDelete.children', { count: preview.childCount }, preview.childCount) }}</li>
            <li>{{ t('diagrams.repositoryDelete.connections', { count: preview.connectionCount }, preview.connectionCount) }}</li>
          </ul>
          <UAlert
            v-if="preview.solutions.length > 0"
            data-testid="repository-delete-solutions"
            color="warning"
            variant="subtle"
            icon="i-lucide-triangle-alert"
            :title="t('diagrams.repositoryDelete.solutionsTitle', { count: preview.solutions.length }, preview.solutions.length)"
          >
            <template #description>
              <p>{{ t('diagrams.repositoryDelete.solutionsHint') }}</p>
              <ul class="mt-1 list-disc ps-4">
                <li v-for="solution in preview.solutions" :key="solution.id">
                  {{ t('diagrams.repositoryDelete.solution', { name: solution.name, count: solution.deltaCount }, solution.deltaCount) }}
                </li>
              </ul>
            </template>
          </UAlert>
        </template>
        <UAlert v-if="failure" data-testid="repository-delete-failure" color="error" variant="subtle" :description="failure.text" />
        <div class="flex justify-end gap-2">
          <UButton v-if="failure?.again" data-testid="repository-delete-again" color="neutral" variant="outline" icon="i-lucide-refresh-cw" :label="t('diagrams.repositoryDelete.again')" @click="load" />
          <UButton data-testid="repository-delete-cancel" color="neutral" variant="ghost" :label="t('common.cancel')" @click="open = false" />
          <UButton
            data-testid="repository-delete-confirm"
            color="error"
            icon="i-lucide-trash-2"
            :disabled="(!preview && !offline) || failure?.again"
            :loading="submitting"
            :label="t('diagrams.repositoryDelete.action')"
            @click="confirm"
          />
        </div>
      </div>
    </template>
  </UModal>
</template>
