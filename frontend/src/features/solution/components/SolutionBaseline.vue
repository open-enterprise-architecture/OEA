<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import EntityName from '../../../shared/components/EntityName.vue'
import { backgroundFetch } from '../../../shared/live/backgroundFetch'
import { PageCursors, rejectsCursor } from '../../../shared/api/cursors'
import { fetchMetatypes } from '../../metamodel/api/metamodel'
import { rateLimitMessage } from '../../../shared/api/problem'
import { cachedFetch, currentOffline, readAhead } from '../offline/host'
import type { KeptChange } from '../offline/changes'
import {
  fetchSolutionLandscape,
  type SolutionDeltaConflict,
  type SolutionLandscapeEntry,
  type SolutionLandscapePage,
} from '../api/solutions'
import { label, labelKeys } from '../../../i18n/labels'

// The area "Baseline" of SCR-061 (US-039; design D5 of us-039-solution-baseline): the current
// landscape the solution builds on, with a search, a metatype filter and paging. The next page
// follows by the cursor of the loaded one; a jump or a changed filter uses the page number. With
// solution:write, each row offers "Modify" and "Retire" (US-041, US-042), or shows "Modified" or
// "Retiring" when it has a delta: each entry carries the type of its delta (design D0 of
// us-043-diff-view). A changed `reloadKey` loads the shown page again, after a delta was written.
// An entry whose metatype shows parallel changes names the other active solutions that change it
// (US-044; design D4 of us-044-conflict-warning). For a solution of a plateau, the baseline is
// the basis of the plateau: an entry a predecessor solution retires or proposes is marked with
// it, and a proposed entry, which has no entity yet, offers no action (US-155; design D8 of
// us-084-plateaus).
const props = defineProps<{
  solutionId: string
  /** the name of the solution, for the details in its state */
  solutionName?: string
  canWrite?: boolean
  reloadKey?: number
  /** changes on a hint of the event stream: the shown page is read again in the background (US-168) */
  liveKey?: number
  /** the basis of the target plateau, named above the baseline (US-155) */
  basis?: string
  fetchFn?: typeof fetch
}>()
// The changes kept on this device mark their entity instead of its actions (US-169, design D6): a retirement or a modification not
// transferred, and a row whose delta has a kept removal offers no action until it is discarded or transferred.
const keptChanges = computed(() => (currentOffline()?.changesOf(props.solutionId) ?? []).filter((change) => change.state === 'kept'))
function keptOf(entry: SolutionLandscapeEntry): KeptChange | undefined {
  return keptChanges.value.find((change) => change.entityId === entry.id || (change.deltaId !== undefined && change.deltaId === entry.deltaId))
}
function keptLabel(change: KeptChange): string {
  return t(change.action === 'retire' ? 'solutions.offline.retiringNotTransferred' : change.action === 'remove' ? 'solutions.offline.removalNotTransferred' : 'solutions.offline.notTransferred')
}

const emit = defineEmits<{ retire: [entry: SolutionLandscapeEntry]; modify: [entry: SolutionLandscapeEntry]; shown: [entityIds: number[]] }>()
const { t } = useI18n()

// USelect does not accept an empty value, so "all metatypes" has its own value
const ALL = 'all'
const PAGE_SIZE = 50
const SEARCH_DELAY_MS = 300

const search = ref('')
const appliedSearch = ref('')
const metatype = ref(ALL)
const page = ref(0)
const result = ref<SolutionLandscapePage>()
const failure = ref<string>()
const loading = ref(false)
const metatypes = ref<{ label: string; value: string }[]>([])
const cursors = new PageCursors()
let latestQuery = 0
let searchTimer: ReturnType<typeof setTimeout> | undefined

const filtered = computed(() => appliedSearch.value.trim().length > 0 || metatype.value !== ALL)
const metatypeItems = computed(() => [{ label: t('solutions.baseline.allMetatypes'), value: ALL }, ...metatypes.value])
const columns = computed(() => [
  { accessorKey: 'name', header: t('solutions.baseline.name') },
  { accessorKey: 'metatypeName', header: t('solutions.baseline.metatype') },
  ...(props.canWrite || (result.value?.items ?? []).some((entry) => entry.deltaType) ? [{ id: 'delta', header: t('solutions.deltas.type') }] : []),
])
const rows = computed(() =>
  (result.value?.items ?? []).map((entry) => ({ ...entry, metatypeName: label(labelKeys.metatype(entry.metatypeId), entry.metatypeName) })),
)

async function load(background = false) {
  const fetchFn = cachedFetch(background ? backgroundFetch(props.fetchFn) : props.fetchFn)
  const current = ++latestQuery
  const query = { q: appliedSearch.value, metatypeId: metatype.value === ALL ? undefined : metatype.value, pageSize: PAGE_SIZE }
  const key = JSON.stringify(query)
  const cursor = cursors.cursorFor(key, page.value)
  loading.value = !background
  try {
    let outcome = await fetchSolutionLandscape(props.solutionId, { ...query, page: page.value, cursor }, fetchFn)
    if (cursor && !outcome.ok && rejectsCursor(outcome.rejection) && current === latestQuery) {
      // the cursor is no longer valid, e.g. after a restart of the backend: the page number applies
      outcome = await fetchSolutionLandscape(props.solutionId, { ...query, page: page.value }, fetchFn)
    }
    if (current !== latestQuery) {
      return
    }
    if (outcome.ok) {
      cursors.remember(key, outcome.value)
      result.value = outcome.value
      failure.value = undefined
      // the dialogs of these rows open without a connection too (US-169, design D3)
      void readAhead([...new Set(outcome.value.items.map((entry) => entry.metatypeId))], props.fetchFn)
      emit('shown', outcome.value.items.flatMap((entry) => (entry.id == null ? [] : [entry.id])))
    } else if (!background) {
      failure.value = rateLimitMessage(outcome.rejection) ?? t('solutions.baseline.loadFailed')
    }
  } catch (error) {
    // a failed background read keeps the shown page
    if (!background) throw error
  } finally {
    if (current === latestQuery) {
      loading.value = false
    }
  }
}

function showPage(next: number) {
  page.value = next
  void load()
}

watch(search, (value) => {
  clearTimeout(searchTimer)
  searchTimer = setTimeout(() => {
    appliedSearch.value = value
  }, SEARCH_DELAY_MS)
})

watch(
  () => props.reloadKey,
  () => void load(),
)
watch(
  () => props.liveKey,
  () => void load(true),
)

watch([appliedSearch, metatype], () => {
  cursors.forget()
  showPage(0)
})

onMounted(async () => {
  void load()
  try {
    metatypes.value = (await fetchMetatypes(props.fetchFn))
      .filter((candidate) => !candidate.isConnection)
      .map((candidate) => ({ label: label(labelKeys.metatype(candidate.id), candidate.name), value: candidate.id }))
      .sort((a, b) => a.label.localeCompare(b.label))
  } catch {
    // without the metatypes, the filter offers "all metatypes" only
  }
})

onBeforeUnmount(() => clearTimeout(searchTimer))
</script>

<template>
  <section class="flex flex-col gap-3" data-testid="solution-baseline">
    <div class="flex flex-col gap-1">
      <h2 class="text-lg font-semibold text-highlighted">{{ t('solutions.baseline.title') }}</h2>
      <p class="text-sm text-muted">{{ t('solutions.baseline.intro') }}</p>
      <p v-if="props.basis" data-testid="baseline-basis" class="text-sm">
        <UBadge color="info" variant="subtle" icon="i-lucide-layers" :label="props.basis" />
      </p>
    </div>
    <div class="flex flex-wrap gap-3">
      <UInput
        v-model="search"
        data-testid="baseline-search"
        icon="i-lucide-search"
        :placeholder="t('solutions.baseline.search')"
        :aria-label="t('solutions.baseline.search')"
        maxlength="255"
        class="min-w-56 flex-1"
      />
      <USelect
        v-model="metatype"
        data-testid="baseline-metatype"
        :items="metatypeItems"
        :aria-label="t('solutions.baseline.metatype')"
        class="min-w-48"
      />
    </div>
    <UAlert v-if="failure" data-testid="baseline-failure" color="error" variant="subtle" :description="failure" />
    <template v-else-if="result">
      <UAlert
        v-if="result.page.totalElements === 0 && !filtered"
        data-testid="baseline-empty-landscape"
        color="neutral"
        variant="subtle"
        icon="i-lucide-info"
        :description="t('solutions.baseline.emptyLandscape')"
      />
      <p v-else-if="result.page.totalElements === 0" data-testid="baseline-no-match" class="text-sm text-muted">
        {{ t('solutions.baseline.noMatch') }}
      </p>
      <template v-else>
        <UTable data-testid="baseline-table" :data="rows" :columns="columns" :loading="loading" class="rounded-lg border border-default">
          <template #name-cell="{ row }">
            <div class="flex flex-col gap-1">
              <span class="flex flex-wrap items-center gap-2">
                <EntityName
                  :entity-id="row.original.id ?? undefined"
                  :delta-id="row.original.id == null ? (row.original.deltaId ?? undefined) : undefined"
                  :name="row.original.name"
                  :solution="{ id: props.solutionId, name: props.solutionName ?? '' }"
                />
                <UBadge
                  v-if="row.original.lifecycle !== 'active'"
                  :data-testid="`baseline-lifecycle-${row.original.lifecycle}`"
                  :color="row.original.lifecycle === 'retiring' ? 'warning' : 'success'"
                  variant="outline"
                  size="sm"
                  :label="t(`solutions.baseline.lifecycle.${row.original.lifecycle}`, { name: row.original.changedBy?.name ?? '' })"
                />
              </span>
              <span
                v-if="(row.original.parallelChanges ?? []).length > 0"
                data-testid="baseline-parallel"
                class="flex flex-wrap items-center gap-1 text-sm"
              >
                <UBadge
                  color="warning"
                  variant="subtle"
                  icon="i-lucide-triangle-alert"
                  :label="t('solutions.conflicts.baseline', { n: row.original.parallelChanges.length }, row.original.parallelChanges.length)"
                />
                <span data-testid="baseline-parallel-names" class="text-muted">
                  {{ row.original.parallelChanges.map((change: SolutionDeltaConflict) => change.solutionName).join(', ') }}
                </span>
              </span>
            </div>
          </template>
          <template #delta-cell="{ row }">
            <div class="flex justify-end">
              <UBadge
                v-if="keptOf(row.original)"
                :data-testid="`baseline-kept-${keptOf(row.original)!.action}`"
                color="warning"
                variant="subtle"
                icon="i-lucide-cloud-off"
                :label="keptLabel(keptOf(row.original)!)"
              />
              <UBadge
                v-else-if="row.original.deltaType"
                :data-testid="`baseline-${row.original.deltaType}`"
                :color="row.original.deltaType === 'modified' ? 'info' : 'warning'"
                variant="subtle"
                :label="t(`solutions.deltas.types.${row.original.deltaType}`)"
              />
              <UButton
                v-if="!row.original.deltaType && !keptOf(row.original) && props.canWrite && row.original.lifecycle !== 'proposed'"
                data-testid="baseline-modify"
                color="neutral"
                variant="ghost"
                size="sm"
                icon="i-lucide-pencil"
                :label="t('solutions.baseline.modify')"
                @click="emit('modify', row.original)"
              />
              <UButton
                v-if="!row.original.deltaType && !keptOf(row.original) && props.canWrite && row.original.lifecycle !== 'proposed'"
                data-testid="baseline-retire"
                color="neutral"
                variant="ghost"
                size="sm"
                icon="i-lucide-archive-x"
                :label="t('solutions.baseline.retire')"
                @click="emit('retire', row.original)"
              />
            </div>
          </template>
        </UTable>
        <div class="flex items-center justify-between gap-4">
          <p data-testid="baseline-page-info" class="text-sm text-muted">
            {{ t('solutions.baseline.pageInfo', { page: result.page.page + 1, pages: result.page.totalPages, entries: result.page.totalElements }) }}
          </p>
          <UPagination
            v-if="result.page.totalPages > 1"
            data-testid="baseline-pagination"
            :page="result.page.page + 1"
            :items-per-page="result.page.pageSize"
            :total="result.page.totalElements"
            @update:page="(next: number) => showPage(next - 1)"
          />
        </div>
      </template>
    </template>
  </section>
</template>
