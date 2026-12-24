<script setup lang="ts">
import { useI18n } from 'vue-i18n'

// The notice of a field that another person changed while the form holds an own value (US-174 AC5, design D5 of
// us-174-edit-in-properties-panel; US-168 AC4 for the deltas): the other value, with "Take over" and "Keep mine". The own value stays
// until the person decides; the next save stores it. `shown` is undefined when the other person took the value out.
defineProps<{
  field: string
  label: string
  notice?: { by?: string; shown?: string }
}>()
const emit = defineEmits<{ takeOver: []; keep: [] }>()
const { t } = useI18n()
</script>

<template>
  <div v-if="notice" class="mt-2 flex flex-col gap-2 rounded border border-warning p-3 text-sm" :data-testid="`edit-notice-${field}`">
    <p :id="`edit-notice-${field}`" class="max-h-40 overflow-y-auto whitespace-pre-wrap break-words">
      <template v-if="notice.shown === undefined">{{ notice.by ? t('editing.notice.withdrawnBy', { name: notice.by }) : t('editing.notice.withdrawn') }}</template>
      <template v-else>{{
        t(notice.by ? 'editing.notice.changedBy' : 'editing.notice.changed', {
          name: notice.by,
          value: notice.shown === '' ? t('editing.notice.noValue') : notice.shown,
        })
      }}</template>
    </p>
    <div class="flex gap-2">
      <UButton size="xs" color="neutral" variant="outline" :label="t('editing.notice.takeOver')" :aria-label="`${t('editing.notice.takeOver')}: ${label}`" :data-testid="`edit-takeover-${field}`" @click="emit('takeOver')" />
      <UButton size="xs" color="neutral" variant="ghost" :label="t('editing.notice.keepMine')" :aria-label="`${t('editing.notice.keepMine')}: ${label}`" :data-testid="`edit-keep-${field}`" @click="emit('keep')" />
    </div>
  </div>
</template>
