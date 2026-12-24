<script setup lang="ts">
import { useI18n } from 'vue-i18n'
import type { InputsQuestion } from './tabController'

// The question before unsaved inputs are lost (US-173 AC5, design D6 of us-173-work-area-tabs): the names of the tabs and of what is not
// saved, with "Save" only where every page can save, "Discard" and "Stay". Closing the dialog is "Stay".
const props = defineProps<{ question: InputsQuestion | undefined }>()
const { t } = useI18n()
</script>

<template>
  <UModal
    :open="props.question !== undefined"
    :title="t('tabs.dialog.title')"
    :description="t('tabs.dialog.body')"
    :dismissible="false"
    @update:open="(open: boolean) => !open && props.question?.answer('stay')"
  >
    <template #body>
      <div class="flex flex-col gap-4" data-testid="unsaved-inputs">
        <ul class="list-disc pl-5 text-sm">
          <li v-for="entry in props.question?.entries ?? []" :key="entry.tab">{{ t('tabs.dialog.entry', { tab: entry.tab, names: entry.names.join(', ') }) }}</li>
        </ul>
        <div class="flex justify-end gap-2">
          <UButton data-testid="unsaved-stay" color="neutral" variant="ghost" :label="t('tabs.dialog.stay')" @click="props.question?.answer('stay')" />
          <UButton data-testid="unsaved-discard" color="error" variant="soft" :label="t('tabs.dialog.discard')" @click="props.question?.answer('discard')" />
          <UButton v-if="props.question?.canSave" data-testid="unsaved-save" :label="t('tabs.dialog.save')" @click="props.question?.answer('save')" />
        </div>
      </div>
    </template>
  </UModal>
</template>
