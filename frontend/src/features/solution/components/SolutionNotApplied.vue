<script setup lang="ts">
import { computed, nextTick, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { session } from '../../../shared/state/session'
import { useIds } from '../../../shared/workspace/ids'
import { currentOffline, notifySaved } from '../offline/host'
import type { KeptChange } from '../offline/changes'
import { actionsOf, applyEntry } from '../offline/notApplied'

// "Changes not applied" of SCR-061 (US-169 AC3, AC4; design D5 of us-169-offline-solution-saving): the changes of the merge of kept changes
// that could not be applied, each with the entity, the reason, the person and, per attribute, the own and the current value. The
// current value is the one of the last read of the server, so a value the person may not read is not shown. "Apply" sends the change again
// over the current state, "Edit" opens the dialog with the own values, "Discard" deletes the entry.
const props = defineProps<{ solutionId: string; fetchFn?: typeof fetch }>()
const emit = defineEmits<{ edit: [entry: KeptChange]; changed: [] }>()
const { t } = useI18n()
const ids = useIds(['not-applied-title'])
const heading = ref<HTMLElement>()
const busy = ref(false)
const announcement = ref('')

const entries = computed(() => (currentOffline()?.changesOf(props.solutionId) ?? []).filter((change) => change.state === 'not-applied'))

function reason(entry: KeptChange): string {
  const person = entry.person ?? t('solutions.offline.someone')
  switch (entry.reason) {
    case 'conflict':
      return t(entry.action === 'remove' ? 'solutions.offline.reason.conflictRemoval' : 'solutions.offline.reason.conflict', { person })
    case 'removed':
      return t('solutions.offline.reason.removed')
    case 'exists':
      return t(entry.action === 'retire' ? 'solutions.offline.reason.existsRetire' : 'solutions.offline.reason.exists', { person })
    case 'completed':
      return t('solutions.offline.reason.completed')
    default:
      return entry.message ?? t('solutions.offline.reason.rejected')
  }
}

const quoted = (value: string) => (value ? t('solutions.offline.quoted', { value }) : t('solutions.offline.noValue'))

/** One line per attribute: own and current value; a current value that is unknown (not readable, or no read) is left out. */
function lines(entry: KeptChange): string[] {
  const keys = entry.conflicts?.map((conflict) => conflict.key) ?? Object.keys(entry.own)
  return keys.map((key) => {
    const label = entry.labels[key] ?? (key === 'name' || key === 'description' ? t(`solutions.deltas.${key}`) : key)
    const conflict = entry.conflicts?.find((candidate) => candidate.key === key)
    const mine = entry.own[key]
    const own = mine === undefined ? '' : `${t('solutions.offline.own')} ${quoted(mine)}`
    const current = conflict && conflict.theirs !== undefined ? `, ${t('solutions.offline.current')} ${quoted(conflict.theirs)}` : ''
    return `${label}: ${own}${current}`
  })
}

async function afterAction(message: string) {
  announcement.value = message
  emit('changed')
  await nextTick()
  // the entry is gone: the focus stays in the list, on its heading
  heading.value?.focus()
}

async function apply(entry: KeptChange) {
  const offline = currentOffline()
  if (!offline || busy.value) return
  busy.value = true
  try {
    const result = await applyEntry(offline, props.solutionId, entry, props.fetchFn, offline.personId)
    if (result === 'kept') notifySaved()
    await afterAction(t(`solutions.offline.applied.${result}`, { name: entry.name }))
  } finally {
    busy.value = false
  }
}

async function discard(entry: KeptChange) {
  await currentOffline()?.discard(props.solutionId, entry.id)
  await afterAction(t('solutions.offline.discarded', { name: entry.name }))
}
</script>

<template>
  <section v-if="entries.length > 0 && session.me" class="rounded-md border border-warning p-3" data-testid="solution-not-applied" :aria-labelledby="ids['not-applied-title']">
    <h2 :id="ids['not-applied-title']" ref="heading" tabindex="-1" class="text-lg font-semibold text-highlighted outline-none" data-testid="solution-not-applied-title">
      {{ t('solutions.offline.notApplied.title', { count: entries.length }, entries.length) }}
    </h2>
    <p class="mt-1 text-sm text-muted">{{ t('solutions.offline.notApplied.hint') }}</p>
    <p role="status" class="sr-only" data-testid="solution-not-applied-announcement">{{ announcement }}</p>
    <ul class="mt-2 flex flex-col gap-3">
      <li v-for="entry in entries" :key="entry.id" class="flex flex-col gap-1 text-sm" :data-testid="`not-applied-${entry.id}`">
        <div class="flex flex-wrap items-center gap-2">
          <span class="font-medium text-highlighted" data-testid="not-applied-name">{{ entry.name }}</span>
          <span class="text-muted" :data-testid="`not-applied-reason-${entry.id}`">{{ reason(entry) }}</span>
          <div class="ms-auto flex gap-1">
            <UButton
              v-if="actionsOf(entry).includes('apply')"
              size="xs"
              color="neutral"
              variant="outline"
              :disabled="busy"
              :label="t('solutions.offline.apply')"
              :aria-label="t('solutions.offline.applyNamed', { name: entry.name })"
              :data-testid="`not-applied-apply-${entry.id}`"
              @click="apply(entry)"
            />
            <UButton
              v-if="actionsOf(entry).includes('edit')"
              size="xs"
              color="neutral"
              variant="outline"
              :disabled="busy"
              :label="t('solutions.offline.edit')"
              :aria-label="t('solutions.offline.editNamed', { name: entry.name })"
              :data-testid="`not-applied-edit-${entry.id}`"
              @click="emit('edit', entry)"
            />
            <UButton
              size="xs"
              color="neutral"
              variant="ghost"
              :disabled="busy"
              :label="t('solutions.offline.discard')"
              :aria-label="t('solutions.offline.discardNamed', { name: entry.name })"
              :data-testid="`not-applied-discard-${entry.id}`"
              @click="discard(entry)"
            />
          </div>
        </div>
        <ul v-if="lines(entry).length > 0" class="ms-4 list-disc text-xs text-toned">
          <li v-for="(line, index) in lines(entry)" :key="index" :data-testid="`not-applied-line-${entry.id}-${index}`">{{ line }}</li>
        </ul>
      </li>
    </ul>
  </section>
</template>
