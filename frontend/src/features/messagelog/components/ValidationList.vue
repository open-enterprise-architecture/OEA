<script setup lang="ts">
import { computed, onMounted, ref, useId, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { label, labelKeys } from '../../../i18n/labels'
import { fetchMetatypes, type MetatypeDetail } from '../../metamodel/api/metamodel'
import { useLiveView } from '../../../shared/live/useLiveView'
import { LOG_PAGE, type DataProblem } from '../api/messageLog'
import { jumpToProblem, selectProblem } from '../state/jumpTo'
import { problemKey, useProblemList } from '../state/problemList'
import { useRowFocus } from '../state/rowFocus'
import { scopeOf, scopeQuery } from '../state/viewScope'

// The tab "Validation" of the message log (US-172 AC1 to AC5, design D6 and D7 of us-172-message-log): the data problems the person may
// see, as a table with the filters severity, type and "Only this view". One tab stop for the rows; a click selects the entity, a double
// click or Enter jumps to the field. The list reads again for the live hints and keeps scroll, filters and focus.
const props = defineProps<{ fetchFn?: typeof fetch }>()
const { t } = useI18n()
const router = useRouter()
const route = useRoute()

// the item value of "all" is no empty string, which the select does not accept
const ALL = 'all'
const severity = ref<'all' | 'error' | 'warning'>(ALL)
const metatypeId = ref(ALL)
const onlyThisView = ref(false)
const metatypes = ref<MetatypeDetail[]>([])

const scope = computed(() => scopeOf(route.path))
// "Only this view" follows the active page; a page without an object of its own has none, and the filter is disabled
const scopeActive = computed(() => onlyThisView.value && scope.value !== undefined)

const list = useProblemList(
  () => ({
    severity: severity.value === ALL ? undefined : severity.value,
    metatypeId: metatypeId.value === ALL ? undefined : metatypeId.value,
    scope: scopeActive.value ? scopeQuery(scope.value) : {},
  }),
  () => props.fetchFn,
)
const { rows, total, state, failure, loadingMore, hasMore, askToFilter } = list

const body = ref<HTMLElement>()
const focus = useRowFocus(() => rows.value.map(problemKey), body)

const typeItems = computed(() => [
  { label: t('messageLog.validation.allTypes'), value: ALL },
  ...metatypes.value
    .map((metatype) => ({ label: label(labelKeys.metatype(metatype.id), metatype.name), value: metatype.id }))
    .sort((a, b) => a.label.localeCompare(b.label)),
])
const severityItems = computed(() => [
  { label: t('messageLog.validation.allSeverities'), value: ALL },
  { label: t('messageLog.validation.severity.error'), value: 'error' },
  { label: t('messageLog.validation.severity.warning'), value: 'warning' },
])

onMounted(async () => {
  try {
    metatypes.value = await fetchMetatypes(props.fetchFn)
  } catch {
    // without the list the type filter offers "All types" only
  }
})

// a change of a filter, or of the page "Only this view" follows, reads the first page again
watch([severity, metatypeId, scopeActive, () => (scopeActive.value ? JSON.stringify(scopeQuery(scope.value)) : '')], () => void list.load(), { immediate: true })

// live update (design D7): the rows shown, again, in pages of 200
useLiveView({
  concerns: (event) => event.type === 'changes' || event.type === 'metamodel_updated' || event.type === 'access_changed',
  reload: () => list.refresh(),
  busy: () => state.value === 'loading',
})

// a politely announced change of the number
const announcement = ref('')
watch(total, (now, before) => {
  if (state.value === 'ready' && now !== before) announcement.value = t('messageLog.validation.count', { count: now }, now)
})

function messageOf(problem: DataProblem): string {
  return t(`messageLog.validation.kind.${problem.kind}`)
}

function solutionOf(problem: DataProblem): string {
  if (!problem.solution) return ''
  return problem.entityId === null ? t('messageLog.validation.proposedIn', { name: problem.solution.name }) : problem.solution.name
}

function activate(problem: DataProblem) {
  void jumpToProblem(problem, router)
}

function onKey(event: KeyboardEvent, problem: DataProblem, index: number) {
  if (focus.onKey(event, index)) return
  if (event.key === 'Enter') {
    event.preventDefault()
    activate(problem)
  }
}

const helpId = `log-scope-help-${useId()}`
const scopeHelp = computed(() => (scope.value ? undefined : t('messageLog.validation.noScope')))
</script>

<template>
  <div class="flex min-h-0 flex-1 flex-col gap-2" data-testid="validation-list">
    <div class="flex flex-wrap items-center gap-3" role="group" :aria-label="t('messageLog.validation.filters')">
      <label class="flex items-center gap-1 text-xs text-muted">
        {{ t('messageLog.validation.severityFilter') }}
        <USelect v-model="severity" :items="severityItems" size="xs" class="w-36" data-testid="log-filter-severity" />
      </label>
      <label class="flex items-center gap-1 text-xs text-muted">
        {{ t('messageLog.validation.typeFilter') }}
        <USelect v-model="metatypeId" :items="typeItems" size="xs" class="w-44" data-testid="log-filter-type" />
      </label>
      <UCheckbox v-model="onlyThisView" :disabled="!scope" :label="t('messageLog.validation.onlyThisView')" data-testid="log-filter-view" :aria-describedby="scopeHelp ? helpId : undefined" />
      <span v-if="scopeHelp" :id="helpId" class="text-xs text-muted" data-testid="log-scope-help">{{ scopeHelp }}</span>
      <span class="ms-auto text-xs text-muted" data-testid="log-count">{{ state === 'ready' ? t('messageLog.validation.count', { count: total }, total) : '' }}</span>
    </div>
    <p role="status" class="sr-only" data-testid="log-announcement">{{ announcement }}</p>

    <UAlert v-if="failure" color="error" variant="subtle" data-testid="log-failed" :description="failure">
      <template #actions>
        <UButton size="xs" color="neutral" variant="outline" data-testid="log-retry" :label="t('messageLog.validation.retry')" @click="state === 'failed' ? list.load() : list.more()" />
      </template>
    </UAlert>
    <p v-else-if="state === 'loading' && rows.length === 0" class="text-sm text-muted" data-testid="log-loading">{{ t('messageLog.loading') }}</p>
    <p v-else-if="state === 'ready' && rows.length === 0" class="text-sm text-muted" data-testid="log-empty">
      {{ severity !== ALL || metatypeId !== ALL || scopeActive ? t('messageLog.validation.emptyFiltered') : t('messageLog.validation.empty') }}
    </p>

    <div v-if="rows.length > 0" class="min-h-0 flex-1 overflow-auto" data-testid="log-scroll">
      <table class="w-full border-collapse text-start text-xs" role="grid" :aria-label="t('messageLog.validation.table')" :aria-rowcount="total">
        <thead class="sticky top-0 bg-default">
          <tr class="text-start text-muted">
            <th scope="col" class="px-2 py-1 text-start font-medium">{{ t('messageLog.validation.column.severity') }}</th>
            <th scope="col" class="px-2 py-1 text-start font-medium">{{ t('messageLog.validation.column.entity') }}</th>
            <th scope="col" class="px-2 py-1 text-start font-medium">{{ t('messageLog.validation.column.type') }}</th>
            <th scope="col" class="px-2 py-1 text-start font-medium">{{ t('messageLog.validation.column.field') }}</th>
            <th scope="col" class="px-2 py-1 text-start font-medium">{{ t('messageLog.validation.column.message') }}</th>
            <th scope="col" class="px-2 py-1 text-start font-medium">{{ t('messageLog.validation.column.solution') }}</th>
          </tr>
        </thead>
        <tbody ref="body" @focusin="focus.focusIn" @focusout="focus.focusOut">
          <tr
            v-for="(problem, index) in rows"
            :key="problemKey(problem)"
            :data-row-index="index"
            :data-testid="`log-row-${index}`"
            :data-severity="problem.severity"
            :tabindex="focus.tabindex(problemKey(problem), index)"
            class="cursor-default border-t border-default outline-none hover:bg-elevated focus-visible:bg-elevated focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-primary"
            @focus="focus.onFocus(problemKey(problem), index)"
            @click="selectProblem(problem)"
            @dblclick="activate(problem)"
            @keydown="onKey($event, problem, index)"
          >
            <td class="px-2 py-1">
              <span class="inline-flex items-center gap-1" :class="problem.severity === 'error' ? 'text-error' : 'text-warning'">
                <UIcon :name="problem.severity === 'error' ? 'i-lucide-circle-x' : 'i-lucide-triangle-alert'" class="size-4 shrink-0" aria-hidden="true" />
                {{ t(`messageLog.validation.severity.${problem.severity}`) }}
              </span>
            </td>
            <td class="px-2 py-1 font-medium text-highlighted">{{ problem.entityName }}</td>
            <td class="px-2 py-1">{{ label(labelKeys.metatype(problem.metatypeId), problem.metatypeName) }}</td>
            <td class="px-2 py-1">{{ problem.label }}</td>
            <td class="px-2 py-1">{{ messageOf(problem) }}</td>
            <td class="px-2 py-1">{{ solutionOf(problem) }}</td>
          </tr>
        </tbody>
      </table>
      <div class="flex items-center gap-3 py-2">
        <UButton v-if="hasMore" size="xs" color="neutral" variant="outline" :loading="loadingMore" data-testid="log-more" :label="t('messageLog.validation.more')" @click="list.more()" />
        <p v-if="askToFilter" class="text-xs text-muted" data-testid="log-filter-ask">{{ t('messageLog.validation.askToFilter', { max: LOG_PAGE.max }) }}</p>
      </div>
    </div>
  </div>
</template>
