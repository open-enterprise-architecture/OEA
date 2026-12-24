<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { answerPanelQuestion, panelQuestion, selectionState } from '../shared/state/selection'
import { panelInputsHandle } from '../shared/workspace/unsaved'

// The question of the properties panel before another object is shown while it holds unsaved inputs (US-174 AC6, design D7 of
// us-174-edit-in-properties-panel): "Save" shows the new object only after the save succeeded, "Discard" drops the inputs, "Stay"
// keeps both. Closing the dialog is "Stay". A further click while it is open changes the object it will show.
const { t } = useI18n()
const next = computed(() => {
  const pending = panelQuestion.pending
  if (!pending) return ''
  return pending.kind === 'canvas' ? pending.fallback.name : pending.name
})
const current = computed(() => panelInputsHandle()?.label() ?? (selectionState.current && selectionState.current.kind !== 'canvas' ? selectionState.current.name : ''))
const inSolution = computed(() => selectionState.current?.kind === 'entity' && selectionState.current.solution !== undefined)
</script>

<template>
  <UModal
    :open="panelQuestion.pending !== undefined"
    :title="t('panelQuestion.title')"
    :description="t('panelQuestion.body', { name: current, next })"
    :dismissible="false"
    @update:open="(open: boolean) => !open && void answerPanelQuestion('stay')"
  >
    <template #body>
      <div class="flex flex-wrap justify-end gap-2" data-testid="panel-question">
        <UButton data-testid="panel-question-stay" color="neutral" variant="ghost" :disabled="panelQuestion.saving" :label="t('panelQuestion.stay')" @click="answerPanelQuestion('stay')" />
        <UButton data-testid="panel-question-discard" color="error" variant="soft" :disabled="panelQuestion.saving" :label="t('panelQuestion.discard')" @click="answerPanelQuestion('discard')" />
        <UButton data-testid="panel-question-save" :loading="panelQuestion.saving" :label="inSolution ? t('panelQuestion.saveInSolution') : t('panelQuestion.save')" @click="answerPanelQuestion('save')" />
      </div>
    </template>
  </UModal>
</template>
