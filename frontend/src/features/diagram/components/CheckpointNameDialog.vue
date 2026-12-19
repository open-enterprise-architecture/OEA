<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { rateLimitMessage } from '../../../shared/api/problem'
import { CHECKPOINT_NAME_MAX, createCheckpoint, renameCheckpoint, type DiagramCheckpoint } from '../api/diagramCheckpoints'

// The dialog that names the current state, or renames a checkpoint (US-166, design D6 of us-166-diagram-checkpoints; SCR-072): a name of
// 1 to 200 characters with its counter; a name in use in the diagram is answered with 409 and shown at the field, a checkpoint that
// changed meanwhile (412) makes the list read again.
const props = defineProps<{ open: boolean; diagramId: string; checkpoint?: DiagramCheckpoint; fetchFn?: typeof fetch }>()
const emit = defineEmits<{ 'update:open': [open: boolean]; saved: [checkpoint: DiagramCheckpoint]; stale: [] }>()
const { t } = useI18n()

const name = ref('')
const error = ref<string>()
const failure = ref<string>()
const submitting = ref(false)

watch(
  () => props.open,
  (open) => {
    if (open) {
      name.value = props.checkpoint?.name ?? ''
      error.value = undefined
      failure.value = undefined
    }
  },
  { immediate: true },
)

const length = computed(() => Array.from(name.value.trim()).length)
const tooLong = computed(() => length.value > CHECKPOINT_NAME_MAX)
const valid = computed(() => length.value >= 1 && !tooLong.value)

async function submit() {
  failure.value = undefined
  error.value = undefined
  if (!valid.value) {
    error.value = t('checkpoints.nameInvalid', { max: CHECKPOINT_NAME_MAX })
    return
  }
  submitting.value = true
  try {
    const outcome = props.checkpoint
      ? await renameCheckpoint(props.diagramId, props.checkpoint, name.value.trim(), props.fetchFn)
      : await createCheckpoint(props.diagramId, name.value.trim(), props.fetchFn)
    if (outcome.ok) {
      emit('saved', outcome.value)
      emit('update:open', false)
      return
    }
    const rejection = outcome.rejection
    if (rejection.status === 409) {
      error.value = t('checkpoints.nameTaken')
    } else if (rejection.status === 412) {
      failure.value = t('checkpoints.stale')
      emit('stale')
    } else if (rejection.status === 422) {
      failure.value = t('checkpoints.limitReached')
    } else if (rejection.status === 400) {
      error.value = t('checkpoints.nameInvalid', { max: CHECKPOINT_NAME_MAX })
    } else if (rejection.status === 404) {
      failure.value = t('diagrams.gone')
    } else {
      failure.value = rateLimitMessage(rejection) ?? t('checkpoints.failed')
    }
  } catch {
    failure.value = t('common.backendUnreachable')
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <UModal :open="open" :title="checkpoint ? t('checkpoints.renameTitle') : t('checkpoints.nameTitle')" :description="t('checkpoints.nameDescription')" @update:open="(value: boolean) => emit('update:open', value)">
    <template #body>
      <form class="flex flex-col gap-4" novalidate data-testid="checkpoint-form" @submit.prevent="submit">
        <UAlert v-if="failure" color="error" variant="subtle" :description="failure" data-testid="checkpoint-failure" />
        <UFormField :label="t('checkpoints.name')" name="name" :error="error" required>
          <UInput v-model="name" class="w-full" autofocus data-testid="checkpoint-name" :aria-invalid="tooLong || undefined" />
          <template #hint>
            <span :class="tooLong ? 'text-error' : 'text-muted'" data-testid="checkpoint-counter">{{ length }} / {{ CHECKPOINT_NAME_MAX }}</span>
          </template>
        </UFormField>
        <div class="flex justify-end gap-2">
          <UButton color="neutral" variant="ghost" :label="t('common.cancel')" data-testid="checkpoint-cancel" @click="emit('update:open', false)" />
          <UButton type="submit" :loading="submitting" :disabled="!valid" :label="checkpoint ? t('checkpoints.renameSubmit') : t('checkpoints.nameSubmit')" data-testid="checkpoint-submit" />
        </div>
      </form>
    </template>
  </UModal>
</template>
