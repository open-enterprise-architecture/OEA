<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import { currentLanguage } from '../../../i18n'
import { label, labelKeys } from '../../../i18n/labels'
import { useLiveView } from '../../../shared/live/useLiveView'
import type { RecentChange } from '../api/messageLog'
import { jumpToChange, selectChange } from '../state/jumpTo'
import { changeKey, useRecentList } from '../state/recentList'
import { useRowFocus } from '../state/rowFocus'

// The tab "Recent changes" of the message log (US-172 AC6, design D4 and D6 of us-172-message-log): the latest versions of entities,
// newest first, with the changed fields (names only, no values) and "Load more". A restricted field is named as restricted. A double
// click or Enter opens the history of the entity.
const props = defineProps<{ fetchFn?: typeof fetch }>()
const { t } = useI18n()
const router = useRouter()

const list = useRecentList(() => props.fetchFn)
const { rows, next, state, failure, loadingMore } = list
const body = ref<HTMLElement>()
const focus = useRowFocus(() => rows.value.map(changeKey), body)

onMounted(() => void list.load())

useLiveView({
  concerns: (event) => event.type === 'changes' || event.type === 'metamodel_updated' || event.type === 'access_changed',
  reload: () => list.refresh(),
  busy: () => state.value === 'loading',
})

const announcement = ref('')
watch(
  () => rows.value[0] && changeKey(rows.value[0]),
  (now, before) => {
    if (before !== undefined && now !== before) announcement.value = t('messageLog.recent.updated')
  },
)

function time(value: string): string {
  return new Date(value).toLocaleString(currentLanguage(), { dateStyle: 'medium', timeStyle: 'short' })
}

function fields(change: RecentChange): string {
  return change.changes.map((entry) => (entry.restricted ? t('messageLog.recent.restrictedField', { field: entry.label }) : entry.label)).join(', ')
}

const kindOf = (change: RecentChange) => {
  switch (change.kind) {
    case 'created':
      return t('messageLog.recent.created')
    case 'restored-version':
      return t('messageLog.recent.restored', { version: change.restoredFromVersion })
    case 'deleted':
      return t('messageLog.recent.deletedRow', { count: change.cascadedCount }, change.cascadedCount)
    case 'undeleted':
      return t('messageLog.recent.undeletedRow', { count: change.cascadedCount }, change.cascadedCount)
    default:
      return ''
  }
}

function onKey(event: KeyboardEvent, change: RecentChange, index: number) {
  if (focus.onKey(event, index)) return
  if (event.key === 'Enter') {
    event.preventDefault()
    void jumpToChange(change, router)
  }
}

const empty = computed(() => state.value === 'ready' && rows.value.length === 0)
</script>

<template>
  <div class="flex min-h-0 flex-1 flex-col gap-2" data-testid="recent-list">
    <p role="status" class="sr-only" data-testid="recent-announcement">{{ announcement }}</p>
    <UAlert v-if="failure" color="error" variant="subtle" data-testid="recent-failed" :description="failure">
      <template #actions>
        <UButton size="xs" color="neutral" variant="outline" data-testid="recent-retry" :label="t('messageLog.validation.retry')" @click="state === 'failed' ? list.load() : list.more()" />
      </template>
    </UAlert>
    <p v-else-if="state === 'loading' && rows.length === 0" class="text-sm text-muted" data-testid="recent-loading">{{ t('messageLog.loading') }}</p>
    <p v-else-if="empty" class="text-sm text-muted" data-testid="recent-empty">{{ t('messageLog.recent.empty') }}</p>

    <div v-if="rows.length > 0" class="min-h-0 flex-1 overflow-auto" data-testid="recent-scroll">
      <table class="w-full border-collapse text-start text-xs" role="grid" :aria-label="t('messageLog.recent.table')">
        <thead class="sticky top-0 bg-default">
          <tr class="text-muted">
            <th scope="col" class="px-2 py-1 text-start font-medium">{{ t('messageLog.recent.column.time') }}</th>
            <th scope="col" class="px-2 py-1 text-start font-medium">{{ t('messageLog.recent.column.entity') }}</th>
            <th scope="col" class="px-2 py-1 text-start font-medium">{{ t('messageLog.recent.column.type') }}</th>
            <th scope="col" class="px-2 py-1 text-start font-medium">{{ t('messageLog.recent.column.version') }}</th>
            <th scope="col" class="px-2 py-1 text-start font-medium">{{ t('messageLog.recent.column.person') }}</th>
            <th scope="col" class="px-2 py-1 text-start font-medium">{{ t('messageLog.recent.column.changes') }}</th>
          </tr>
        </thead>
        <tbody ref="body" @focusin="focus.focusIn" @focusout="focus.focusOut">
          <tr
            v-for="(change, index) in rows"
            :key="changeKey(change)"
            :data-row-index="index"
            :data-kind="change.kind"
            :data-testid="`recent-row-${index}`"
            :tabindex="focus.tabindex(changeKey(change), index)"
            class="cursor-default border-t border-default outline-none hover:bg-elevated focus-visible:bg-elevated focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-primary"
            @focus="focus.onFocus(changeKey(change), index)"
            @click="selectChange(change)"
            @dblclick="jumpToChange(change, router)"
            @keydown="onKey($event, change, index)"
          >
            <td class="whitespace-nowrap px-2 py-1">{{ time(change.changedAt) }}</td>
            <td class="px-2 py-1 font-medium text-highlighted">
              {{ change.entityName }}
              <span v-if="change.deleted" class="font-normal text-default">({{ t('messageLog.recent.deleted') }})</span>
            </td>
            <td class="px-2 py-1">{{ label(labelKeys.metatype(change.metatypeId), change.metatypeName) }}</td>
            <td class="px-2 py-1">{{ change.version ?? '-' }}</td>
            <td class="px-2 py-1">{{ change.changedBy.name }}</td>
            <td class="px-2 py-1">{{ kindOf(change) }}{{ kindOf(change) && change.changes.length > 0 ? ': ' : '' }}{{ fields(change) }}</td>
          </tr>
        </tbody>
      </table>
      <div class="py-2">
        <UButton v-if="next" size="xs" color="neutral" variant="outline" :loading="loadingMore" data-testid="recent-more" :label="t('messageLog.validation.more')" @click="list.more()" />
      </div>
    </div>
  </div>
</template>
