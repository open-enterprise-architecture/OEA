<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import {
  CONTINUUM_LIMITS,
  fetchCoverage,
  type AnalysisScope,
  type ContinuumCoverage,
  type ContinuumCoverageRow,
  type CoverageFilter,
  type CoverageSort,
} from '../api/continuum'
import EntityLink from './EntityLink.vue'
import CoverageDetailPanel from './CoverageDetailPanel.vue'
import { useIds } from '../../../shared/workspace/ids'

const ids = useIds(['coverage-title'])
// The section "ABB coverage" of SCR-036 (US-118 AC1 to AC3; design D9 of us-118-abb-coverage): the approved ABBs, those without coverage
// and the gap rate of the scope, a table of the approved ABBs with their conforming entities, entities via SBB and implementing SBBs,
// the filters and the sort (kept in the URL), "Show coverage" for the detail, and "Load more". The summary ignores the filters.
const props = defineProps<{ scope: AnalysisScope; canConfigure: boolean; fetchFn?: typeof fetch }>()
const emit = defineEmits<{ unavailable: [] }>()
const { t } = useI18n()
const route = useRoute()
const router = useRouter()

const FILTERS: CoverageFilter[] = ['all', 'covered', 'uncovered']
const SORTS: CoverageSort[] = ['name', 'gaps']

function text(value: unknown): string {
  const first = Array.isArray(value) ? value[0] : value
  return typeof first === 'string' ? first : ''
}

const coverage = ref<CoverageFilter>((FILTERS as string[]).includes(text(route.query.coverage)) ? (text(route.query.coverage) as CoverageFilter) : 'all')
const sort = ref<CoverageSort>((SORTS as string[]).includes(text(route.query.sort)) ? (text(route.query.sort) as CoverageSort) : 'name')
const nameText = ref(text(route.query.q).slice(0, CONTINUUM_LIMITS.nameFilter))
const nameKey = ref(0)

const summary = ref<ContinuumCoverage>()
const rows = ref<ContinuumCoverageRow[]>([])
const nextCursor = ref<string | null>(null)
const loading = ref(false)
const loadingMore = ref(false)
const failed = ref(false)
const detail = ref<{ entityId: number; name: string } | null>(null)

const filtered = computed(() => coverage.value !== 'all' || nameText.value.length > 0)
const rate = computed(() => (summary.value?.gapRate === null || summary.value?.gapRate === undefined ? '–' : `${summary.value.gapRate}%`))
const noAbb = computed(() => summary.value !== undefined && summary.value.abbCount === 0 && summary.value.missingParts.length === 0)
const noApproved = computed(() => summary.value !== undefined && summary.value.abbCount > 0 && summary.value.approvedAbbCount === 0 && summary.value.missingParts.length === 0)
const noMatch = computed(() => summary.value !== undefined && summary.value.approvedAbbCount > 0 && rows.value.length === 0)

const filterItems = computed(() => [
  { label: t('continuum.analysis.coverage.all'), value: 'all' },
  { label: t('continuum.analysis.coverage.covered'), value: 'covered' },
  { label: t('continuum.analysis.coverage.gaps'), value: 'uncovered' },
])
const sortItems = computed(() => [
  { label: t('continuum.analysis.coverage.sortName'), value: 'name' },
  { label: t('continuum.analysis.coverage.sortGaps'), value: 'gaps' },
])

// a request of an older query must not overwrite the answer of the newer one
let generation = 0

async function load(more: boolean) {
  const current = more ? generation : ++generation
  if (more) loadingMore.value = true
  else loading.value = true
  failed.value = false
  try {
    const outcome = await fetchCoverage(
      {
        ...props.scope,
        coverage: coverage.value,
        sort: sort.value,
        ...(nameText.value ? { q: nameText.value } : {}),
        ...(more && nextCursor.value ? { cursor: nextCursor.value } : {}),
      },
      props.fetchFn,
    )
    if (current !== generation) return
    if (outcome.ok) {
      summary.value = outcome.value
      rows.value = more ? [...rows.value, ...outcome.value.items] : outcome.value.items
      nextCursor.value = outcome.value.nextCursor
    } else if (outcome.rejection.status === 422 && outcome.rejection.invalidFields.some((field) => field === 'plateauId' || field === 'solutionId')) {
      emit('unavailable')
    } else {
      failed.value = true
    }
  } catch {
    if (current === generation) failed.value = true
  } finally {
    if (current === generation) {
      loading.value = false
      loadingMore.value = false
    }
  }
}

function keepInUrl() {
  const query = { ...route.query }
  const set = (key: string, value: string, fallback: string) => (value === fallback ? delete query[key] : (query[key] = value))
  set('coverage', coverage.value, 'all')
  set('sort', sort.value, 'name')
  set('q', nameText.value, '')
  void router.replace({ query })
}

let timer: ReturnType<typeof setTimeout> | undefined
watch([coverage, sort], () => {
  keepInUrl()
  void load(false)
})
watch(nameText, (value) => {
  if (value.length > CONTINUUM_LIMITS.nameFilter) {
    nameText.value = value.slice(0, CONTINUUM_LIMITS.nameFilter)
    nameKey.value += 1
    return
  }
  keepInUrl()
  clearTimeout(timer)
  timer = setTimeout(() => void load(false), 300)
})
watch(() => [props.scope.plateauId, props.scope.solutionId], () => void load(false), { immediate: true })
onBeforeUnmount(() => clearTimeout(timer))

function implementing(row: ContinuumCoverageRow): string {
  const names = row.implementingSbbs.map((sbb) => sbb.name).join(', ')
  const rest = row.implementingSbbCount - row.implementingSbbs.length
  return rest > 0 ? `${names} ${t('continuum.card.more', { count: rest })}` : names
}
</script>

<template>
  <section class="flex flex-col gap-3" data-testid="coverage-section" :aria-labelledby="ids['coverage-title']">
    <h2 :id="ids['coverage-title']" class="text-lg font-semibold text-highlighted">{{ t('continuum.analysis.coverage.title') }}</h2>

    <UAlert v-if="failed" color="error" variant="subtle" data-testid="coverage-failure" :description="t('continuum.analysis.coverage.failed')" />

    <UAlert
      v-if="summary && summary.missingParts.length > 0"
      color="warning"
      variant="subtle"
      data-testid="coverage-incomplete"
      :title="t('continuum.analysis.incomplete.title')"
      :description="t('continuum.analysis.incomplete.description', { parts: summary.missingParts.join(', ') })"
    >
      <template v-if="canConfigure" #actions>
        <UButton to="/metamodel/continuum" color="neutral" variant="outline" size="xs" :label="t('continuum.incomplete.link')" data-testid="coverage-incomplete-link" />
      </template>
    </UAlert>

    <template v-if="summary">
      <dl class="grid gap-3 @xl:grid-cols-3" data-testid="coverage-figures">
        <div class="rounded-md border border-default p-3">
          <dt class="text-sm text-muted">{{ t('continuum.analysis.coverage.approved') }}</dt>
          <dd class="text-2xl font-semibold text-highlighted" data-testid="coverage-approved">{{ summary.approvedAbbCount }}</dd>
        </div>
        <div class="rounded-md border border-default p-3">
          <dt class="text-sm text-muted">{{ t('continuum.analysis.coverage.withoutCoverage') }}</dt>
          <dd class="text-2xl font-semibold text-highlighted" data-testid="coverage-uncovered">{{ summary.uncoveredAbbCount }}</dd>
        </div>
        <div class="rounded-md border border-default p-3">
          <dt class="text-sm text-muted">{{ t('continuum.analysis.coverage.gapRate') }}</dt>
          <dd class="text-2xl font-semibold text-highlighted" data-testid="coverage-rate">{{ rate }}</dd>
        </div>
      </dl>
      <p class="text-sm text-muted" data-testid="coverage-hint">{{ t('continuum.analysis.hint') }}</p>

      <div v-if="noAbb" class="flex flex-col items-start gap-3" data-testid="coverage-empty">
        <p class="text-muted">{{ t('continuum.analysis.coverage.empty') }}</p>
        <UButton to="/continuum" color="neutral" variant="outline" :label="t('continuum.analysis.coverage.openLibrary')" data-testid="coverage-open-library" />
      </div>
      <p v-else-if="noApproved" class="text-muted" data-testid="coverage-no-approved">{{ t('continuum.analysis.coverage.noApproved') }}</p>

      <template v-else-if="summary.approvedAbbCount > 0 || filtered">
        <div class="flex flex-wrap items-end gap-3" role="search" :aria-label="t('continuum.filters')">
          <UFormField :label="t('continuum.analysis.coverage.filterName')">
            <UInput :key="nameKey" v-model="nameText" class="w-64" :maxlength="CONTINUUM_LIMITS.nameFilter" data-testid="coverage-name" />
          </UFormField>
          <UFormField :label="t('continuum.analysis.coverage.filterCoverage')">
            <USelect v-model="coverage" :items="filterItems" class="w-36" data-testid="coverage-filter" />
          </UFormField>
          <UFormField :label="t('continuum.analysis.coverage.sort')">
            <USelect v-model="sort" :items="sortItems" class="w-40" data-testid="coverage-sort" />
          </UFormField>
        </div>

        <p v-if="noMatch" class="text-muted" data-testid="coverage-no-match">{{ t('continuum.analysis.coverage.noMatch') }}</p>
        <div v-else class="overflow-x-auto rounded-lg border border-default">
          <table class="w-full text-left text-sm" data-testid="coverage-table">
            <thead class="bg-elevated text-toned">
              <tr>
                <th class="px-3 py-2 font-medium">{{ t('continuum.analysis.coverage.columns.abb') }}</th>
                <th class="px-3 py-2 font-medium">{{ t('continuum.analysis.coverage.columns.level') }}</th>
                <th class="px-3 py-2 font-medium">{{ t('continuum.analysis.coverage.columns.conforming') }}</th>
                <th class="px-3 py-2 font-medium">{{ t('continuum.analysis.coverage.columns.viaSbb') }}</th>
                <th class="px-3 py-2 font-medium">{{ t('continuum.analysis.coverage.columns.sbbs') }}</th>
                <th class="px-3 py-2 font-medium">{{ t('continuum.analysis.coverage.columns.coverage') }}</th>
                <th class="px-3 py-2"><span class="sr-only">{{ t('continuum.analysis.coverage.columns.actions') }}</span></th>
              </tr>
            </thead>
            <tbody class="divide-y divide-default">
              <tr v-for="row in rows" :key="row.abb.entityId" data-testid="coverage-row" :data-covered="row.covered">
                <td class="px-3 py-2 align-top"><EntityLink :entity-id="row.abb.entityId" :name="row.abb.name" /></td>
                <td class="px-3 py-2 align-top" data-testid="coverage-level">
                  <span v-if="row.levelRestricted" class="italic text-muted">{{ t('continuum.restricted') }}</span>
                  <span v-else>{{ row.level?.value ?? '–' }}</span>
                </td>
                <td class="px-3 py-2 align-top" data-testid="coverage-conforming">{{ row.conformingCount }}</td>
                <td class="px-3 py-2 align-top" data-testid="coverage-via">{{ row.viaSbbCount }}</td>
                <td class="px-3 py-2 align-top" data-testid="coverage-sbbs">{{ implementing(row) }}</td>
                <td class="px-3 py-2 align-top">
                  <UBadge v-if="row.covered" color="success" variant="subtle" :label="t('continuum.analysis.coverage.covered')" data-testid="coverage-badge" />
                  <UBadge v-else color="error" variant="subtle" :label="t('continuum.analysis.coverage.gap')" data-testid="coverage-badge" />
                </td>
                <td class="px-3 py-2 align-top">
                  <UButton
                    color="neutral"
                    variant="link"
                    size="xs"
                    class="px-0"
                    :label="t('continuum.analysis.coverage.show')"
                    :aria-label="t('continuum.analysis.coverage.showFor', { name: row.abb.name })"
                    data-testid="coverage-show"
                    @click="detail = { entityId: row.abb.entityId, name: row.abb.name }"
                  />
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <div v-if="nextCursor">
          <UButton color="neutral" variant="outline" size="sm" :loading="loadingMore" :label="t('continuum.loadMore')" data-testid="coverage-more" @click="load(true)" />
        </div>
      </template>
    </template>
    <p v-else-if="loading" class="text-sm text-muted">{{ t('continuum.analysis.loading') }}</p>

    <CoverageDetailPanel :abb="detail" :scope="scope" :fetch-fn="fetchFn" @close="detail = null" />
  </section>
</template>
