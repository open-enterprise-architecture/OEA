<script setup lang="ts">
import { useI18n } from 'vue-i18n'
import type { NotAppliedEntry } from '../offline/offlineContent'
import { useIds } from '../../../shared/workspace/ids'

const ids = useIds(['not-applied-title'])
// "Changes not applied" (SCR-021, US-164 AC3, AC4; design D5 of us-164-offline-diagram-editing): the changes the merge of the changes made
// offline did not apply, each with the own value, the current value and the person. "Apply" sends the own values as one gesture,
// "Discard" removes the entry without a change.
defineProps<{ entries: NotAppliedEntry[]; busy?: boolean }>()
const emit = defineEmits<{ apply: [entry: NotAppliedEntry]; discard: [entry: NotAppliedEntry] }>()
const { t, te } = useI18n()

function reason(entry: NotAppliedEntry): string {
  const person = entry.person ?? t('diagrams.collab.someone')
  switch (entry.reason) {
    case 'conflict':
      return t('diagrams.offline.reason.conflict', { person })
    case 'deleted':
      return t('diagrams.offline.reason.deleted', { person })
    case 'limit':
      return t('diagrams.offline.reason.limit')
    case 'unconfirmed':
      return t('diagrams.offline.reason.unconfirmed')
    case 'undo-superseded':
      return t('diagrams.offline.reason.undoSuperseded', { person })
    default:
      return entry.code && te(`diagrams.collab.reject.${entry.code}`) ? t(`diagrams.collab.reject.${entry.code}`, { person }) : t('diagrams.offline.reason.rejected')
  }
}

/** One line of an entry: what changed, the own and the current value. */
function changeText(change: NotAppliedEntry['changes'][number]): string {
  const own = change.own === undefined ? '' : `: ${t('diagrams.offline.own')} ${change.own}`
  const current = change.current === undefined ? '' : `${own ? ',' : ':'} ${t('diagrams.offline.current')} ${change.current || t('diagrams.offline.removed')}`
  return `${t(`diagrams.offline.what.${change.what}`)}${own}${current}`
}
</script>

<template>
  <section v-if="entries.length > 0" class="rounded-md border border-warning p-3" data-testid="not-applied-panel" :aria-labelledby="ids['not-applied-title']">
    <h2 :id="ids['not-applied-title']" class="text-sm font-semibold text-highlighted" data-testid="not-applied-title">{{ t('diagrams.offline.panelTitle', { count: entries.length }, entries.length) }}</h2>
    <p class="mt-1 text-xs text-muted">{{ t('diagrams.offline.panelHint') }}</p>
    <ul class="mt-2 flex flex-col gap-3">
      <li v-for="entry in entries" :key="entry.id" class="flex flex-col gap-1 text-sm" :data-testid="`not-applied-${entry.id}`">
        <div class="flex flex-wrap items-center gap-2">
          <span class="font-medium text-highlighted">{{ entry.element }}</span>
          <span class="text-xs text-muted" :data-testid="`not-applied-reason-${entry.id}`">{{ reason(entry) }}</span>
          <div class="ms-auto flex gap-1">
            <UButton
              size="xs"
              color="neutral"
              variant="outline"
              :disabled="busy"
              :label="t('diagrams.offline.apply')"
              :aria-label="t('diagrams.offline.applyNamed', { name: entry.element })"
              :data-testid="`not-applied-apply-${entry.id}`"
              @click="emit('apply', entry)"
            />
            <UButton
              size="xs"
              color="neutral"
              variant="ghost"
              :disabled="busy"
              :label="t('diagrams.offline.discard')"
              :aria-label="t('diagrams.offline.discardNamed', { name: entry.element })"
              :data-testid="`not-applied-discard-${entry.id}`"
              @click="emit('discard', entry)"
            />
          </div>
        </div>
        <ul v-if="entry.changes.length > 0" class="ms-4 list-disc text-xs text-toned">
          <li v-for="(change, index) in entry.changes" :key="index" :data-testid="`not-applied-change-${entry.id}-${index}`">
            {{ changeText(change) }}
          </li>
        </ul>
      </li>
    </ul>
  </section>
</template>
