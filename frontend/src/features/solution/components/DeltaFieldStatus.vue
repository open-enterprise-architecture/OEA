<script setup lang="ts">
import { useI18n } from 'vue-i18n'
import { colourVar } from '../../../shared/presence/palette'
import type { PresencePerson } from '../../../shared/presence/presenceClient'

// What others do with one field of the dialog "Modify entity" (US-168, design D7, D8 of us-168-presence-and-concurrent-editing):
// who edits it now, and the notice that another person saved another value for it, with "Take over" and "Keep mine".
defineProps<{
  field: string
  label: string
  editors: PresencePerson[]
  /** `shown` is undefined when the other person took the attribute out of the change */
  notice?: { by?: string; shown?: string }
}>()
const emit = defineEmits<{ takeOver: []; keep: [] }>()
const { t } = useI18n()
</script>

<template>
  <div v-if="editors.length > 0 || notice">
    <p v-for="person in editors" :key="person.key" class="mt-1 text-xs" data-testid="modify-editing">
      <span class="rounded px-1" :style="{ outline: `2px solid ${colourVar(person.colour)}` }">{{ t('solutions.deltas.modify.concurrent.editing', { name: person.displayName }) }}</span>
    </p>
    <div v-if="notice" class="mt-2 flex flex-col gap-2 rounded border border-warning p-3 text-sm" :data-testid="`modify-notice-${field}`">
      <p :id="`modify-notice-${field}`" class="max-h-40 overflow-y-auto whitespace-pre-wrap break-words">
        <template v-if="notice.shown === undefined">{{
          notice.by ? t('solutions.deltas.modify.concurrent.withdrawnBy', { name: notice.by }) : t('solutions.deltas.modify.concurrent.withdrawn')
        }}</template>
        <template v-else>{{
          t(notice.by ? 'solutions.deltas.modify.concurrent.changedBy' : 'solutions.deltas.modify.concurrent.changed', {
            name: notice.by,
            value: notice.shown === '' ? t('solutions.deltas.modify.noValue') : notice.shown,
          })
        }}</template>
      </p>
      <div class="flex gap-2">
        <UButton size="xs" color="neutral" variant="outline" :label="t('solutions.deltas.modify.concurrent.takeOver')" :aria-label="`${t('solutions.deltas.modify.concurrent.takeOver')}: ${label}`" :data-testid="`modify-takeover-${field}`" @click="emit('takeOver')" />
        <UButton size="xs" color="neutral" variant="ghost" :label="t('solutions.deltas.modify.concurrent.keepMine')" :aria-label="`${t('solutions.deltas.modify.concurrent.keepMine')}: ${label}`" :data-testid="`modify-keep-${field}`" @click="emit('keep')" />
      </div>
    </div>
  </div>
</template>
