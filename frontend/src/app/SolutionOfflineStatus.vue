<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { currentOffline, knownSolutions } from '../features/solution/offline/host'
import { mergeStatus } from '../features/solution/offline/runner'
import { session } from '../shared/state/session'

// The status of the changes kept in solutions (US-169 AC6, design D6 of us-169-offline-solution-saving), in the main window: "Offline – N
// changes kept on this device", "Session ended – …" with "Log in again", "Merging…", "N changes saved, M not applied" with a link per
// solution. A polite live region; every state is text, never colour alone. The diagram keeps its own status.
// `region` is false inside the shared live region of `OfflineStatus.vue`; alone it announces itself.
const props = withDefaults(defineProps<{ region?: boolean }>(), { region: true })
const { t } = useI18n()

const all = computed(() => Object.entries(currentOffline()?.state.changes ?? {}))
const kept = computed(() => all.value.reduce((sum, [, list]) => sum + list.filter((change) => change.state === 'kept').length, 0))
const notApplied = computed(() => all.value.reduce((sum, [, list]) => sum + list.filter((change) => change.state === 'not-applied').length, 0))
const solutions = computed(() => all.value.filter(([, list]) => list.length > 0).map(([id]) => ({ id, name: knownSolutions[id]?.name ?? '' })))
const memoryOnly = computed(() => currentOffline()?.state.memoryOnly === true && kept.value > 0)
const unreadable = computed(() => currentOffline()?.state.unreadable ?? 0)
// a 401 of the merge, or the end of the session the stream reported; a logout leaves nothing to show
const sessionEnded = computed(() => mergeStatus.sessionEnded || !session.me)
const text = computed(() => {
  if (sessionEnded.value && kept.value > 0) return t('solutions.offline.status.sessionEnded', { count: kept.value }, kept.value)
  if (sessionEnded.value) return ''
  if (mergeStatus.merging) return t('solutions.offline.status.merging')
  if (kept.value > 0) return t('solutions.offline.status.offline', { count: kept.value }, kept.value)
  if (mergeStatus.saved > 0 || notApplied.value > 0) return t('solutions.offline.status.merged', { saved: mergeStatus.saved, notApplied: notApplied.value }, mergeStatus.saved)
  return ''
})
const withdrawn = computed(() => {
  const value = mergeStatus.withdrawn
  return value ? t(value.reason === 'permission' ? 'solutions.offline.status.withdrawnPermission' : 'solutions.offline.status.withdrawnGone', { count: value.count }, value.count) : ''
})
const shown = computed(() => text.value !== '' || (!sessionEnded.value && (withdrawn.value !== '' || unreadable.value > 0)))

function dismiss() {
  mergeStatus.saved = 0
  mergeStatus.listed = 0
  mergeStatus.withdrawn = undefined
  const offline = currentOffline()
  if (offline) offline.state.unreadable = 0
}
</script>

<template>
  <div v-if="shown" class="flex flex-wrap items-center gap-x-3 gap-y-1 border-b border-default bg-elevated px-4 py-1 text-sm" data-testid="solution-offline-status">
    <span :role="props.region ? 'status' : undefined" :aria-live="props.region ? 'polite' : undefined" class="flex flex-wrap items-center gap-2">
      <UIcon :name="mergeStatus.merging ? 'i-lucide-refresh-cw' : 'i-lucide-cloud-off'" class="size-4 shrink-0" aria-hidden="true" />
      <span v-if="text" data-testid="solution-offline-text">{{ text }}</span>
      <span v-if="withdrawn" data-testid="solution-offline-withdrawn">{{ withdrawn }}</span>
      <span v-if="memoryOnly" data-testid="solution-offline-memory">{{ t('solutions.offline.cannotKeep') }}</span>
      <span v-if="unreadable > 0" data-testid="solution-offline-unreadable">{{ t('solutions.offline.tampered') }}</span>
    </span>
    <UButton v-if="sessionEnded && kept > 0" size="xs" color="neutral" variant="outline" to="/login" :label="t('solutions.offline.status.loginAgain')" data-testid="solution-offline-login" />
    <template v-if="kept > 0 || notApplied > 0">
      <RouterLink v-for="solution in solutions" :key="solution.id" :to="`/solutions/${encodeURIComponent(solution.id)}`" class="text-primary underline" :data-testid="`solution-offline-link-${solution.id}`">
        {{ solution.name ? t('solutions.offline.status.open', { name: solution.name }) : t('solutions.offline.status.openSolution') }}
      </RouterLink>
    </template>
    <UButton v-if="!mergeStatus.merging && kept === 0" size="xs" color="neutral" variant="ghost" :label="t('common.close')" data-testid="solution-offline-dismiss" @click="dismiss" />
  </div>
</template>
