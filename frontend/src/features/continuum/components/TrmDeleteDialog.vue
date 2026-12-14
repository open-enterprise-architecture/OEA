<script setup lang="ts">
import { ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { deleteEntityFromRepository, fetchDeletionPreview, type EntityDeletionPreview } from '../../entity/api/entityDeletion'
import { rateLimitMessage } from '../../../shared/api/problem'

// "Delete category" on SCR-033 (US-115; design D6 of us-115-trm-categories): the preview of what the deletion takes along, the subcategories
// with their assignments and classifications, and the warning that the classified entities stay but lose their classification. The deletion
// cascades; the entities and solution building blocks are not deleted.
const props = defineProps<{ entityId: number; name: string; classified: number; fetchFn?: typeof fetch }>()
const open = defineModel<boolean>('open', { required: true })
const emit = defineEmits<{ deleted: []; conflict: [] }>()
const { t } = useI18n()

const preview = ref<EntityDeletionPreview>()
const failure = ref<string>()
const submitting = ref(false)

watch(
  () => open.value,
  async (isOpen) => {
    if (!isOpen) return
    preview.value = undefined
    failure.value = undefined
    try {
      const outcome = await fetchDeletionPreview(props.entityId, props.fetchFn)
      if (outcome.ok) preview.value = outcome.value
      else failure.value = t('trm.delete.failed')
    } catch {
      failure.value = t('common.backendUnreachable')
    }
  },
  { immediate: true },
)

async function confirm() {
  if (!preview.value) return
  submitting.value = true
  failure.value = undefined
  try {
    const outcome = await deleteEntityFromRepository(props.entityId, preview.value.entity.version, props.fetchFn)
    if (outcome.ok) {
      open.value = false
      emit('deleted')
      return
    }
    const { status } = outcome.rejection
    if (status === 412 || status === 404) {
      open.value = false
      emit('conflict')
    } else if (status === 409) failure.value = t('trm.delete.blocked')
    else if (status === 403) failure.value = t('trm.delete.forbidden')
    else failure.value = rateLimitMessage(outcome.rejection) ?? t('trm.delete.failed')
  } catch {
    failure.value = t('common.backendUnreachable')
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <UModal v-model:open="open" :title="t('trm.delete.title', { name })" :description="t('trm.delete.intro')">
    <template #body>
      <div class="flex flex-col gap-3" data-testid="trm-delete-dialog">
        <ul v-if="preview" class="list-disc pl-5 text-sm">
          <li v-if="preview.childCount > 0" data-testid="trm-delete-children">{{ t('trm.delete.children', { count: preview.childCount }) }}</li>
          <li v-if="preview.connectionCount > 0" data-testid="trm-delete-connections">{{ t('trm.delete.connections', { count: preview.connectionCount }) }}</li>
        </ul>
        <UAlert v-if="classified > 0" color="warning" variant="subtle" icon="i-lucide-triangle-alert" data-testid="trm-delete-classified" :description="t('trm.delete.classified', { count: classified })" />
        <UAlert v-if="failure" color="error" variant="subtle" data-testid="trm-delete-failure" :description="failure" />
        <div class="flex justify-end gap-2">
          <UButton color="neutral" variant="ghost" :label="t('trm.form.cancel')" data-testid="trm-delete-cancel" @click="open = false" />
          <UButton color="error" icon="i-lucide-trash-2" :loading="submitting" :disabled="!preview" :label="t('trm.delete.confirm')" data-testid="trm-delete-confirm" @click="confirm" />
        </div>
      </div>
    </template>
  </UModal>
</template>
