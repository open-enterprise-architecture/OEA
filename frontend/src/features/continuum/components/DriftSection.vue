<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { CONTINUUM_LIMITS, fetchDrift, type AnalysisScope, type ContinuumDrift, type ContinuumDriftEntry, type DriftStatus } from '../api/continuum'
import EntityLink from './EntityLink.vue'
import { useIds } from '../../../shared/workspace/ids'

const ids = useIds(['drift-title'])
// The section "Standards drift" of SCR-036 (US-119 AC1, AC3; design D4 and D9 of us-118-abb-coverage): the number of entities with
// prohibited, deprecated, TRM-deviating and classified-without-product entities as four filters, a name filter, and the table of the entities with their entity type and
// products, "Prohibited" in red and "Deprecated" in amber, each entity a link to its details. The counts cover the whole scope.
const props = defineProps<{ scope: AnalysisScope; fetchFn?: typeof fetch }>()
const emit = defineEmits<{ unavailable: [] }>()
const { t } = useI18n()
const route = useRoute()
const router = useRouter()

type Status = DriftStatus
const STATUSES: Status[] = ['prohibited', 'deprecated', 'trm-deviation', 'classified-without-product']

function text(value: unknown): string {
  const first = Array.isArray(value) ? value[0] : value
  return typeof first === 'string' ? first : ''
}

const status = ref<Status | undefined>((STATUSES as string[]).includes(text(route.query.drift)) ? (text(route.query.drift) as Status) : undefined)
const nameText = ref(text(route.query.dq).slice(0, CONTINUUM_LIMITS.nameFilter))
const nameKey = ref(0)

const drift = ref<ContinuumDrift>()
const entries = ref<ContinuumDriftEntry[]>([])
const nextCursor = ref<string | null>(null)
const loading = ref(false)
const loadingMore = ref(false)
const failed = ref(false)

const none = computed(
  () =>
    drift.value !== undefined &&
    drift.value.prohibitedEntityCount === 0 &&
    drift.value.deprecatedEntityCount === 0 &&
    drift.value.trmDeviationEntityCount === 0 &&
    drift.value.classifiedWithoutProductEntityCount === 0,
)
const filtered = computed(() => status.value !== undefined || nameText.value.length > 0)
const figures = computed(() => [
  { status: 'prohibited' as const, count: drift.value?.prohibitedEntityCount ?? 0, label: 'prohibitedFigure', color: 'error' },
  { status: 'deprecated' as const, count: drift.value?.deprecatedEntityCount ?? 0, label: 'deprecatedFigure', color: 'warning' },
  { status: 'trm-deviation' as const, count: drift.value?.trmDeviationEntityCount ?? 0, label: 'trmDeviationFigure', color: 'warning' },
  { status: 'classified-without-product' as const, count: drift.value?.classifiedWithoutProductEntityCount ?? 0, label: 'classifiedWithoutProductFigure', color: 'warning' },
])
// a request of an older query must not overwrite the answer of the newer one
let generation = 0

async function load(more: boolean) {
  const current = more ? generation : ++generation
  if (more) loadingMore.value = true
  else loading.value = true
  failed.value = false
  try {
    const outcome = await fetchDrift(
      {
        ...props.scope,
        ...(status.value ? { status: status.value } : {}),
        ...(nameText.value ? { q: nameText.value } : {}),
        ...(more && nextCursor.value ? { cursor: nextCursor.value } : {}),
      },
      props.fetchFn,
    )
    if (current !== generation) return
    if (outcome.ok) {
      drift.value = outcome.value
      entries.value = more ? [...entries.value, ...outcome.value.items] : outcome.value.items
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
  if (status.value) query.drift = status.value
  else delete query.drift
  if (nameText.value) query.dq = nameText.value
  else delete query.dq
  void router.replace({ query })
}

/** The figure of a status is a filter: choosing it again shows both statuses. */
function toggle(next: Status) {
  status.value = status.value === next ? undefined : next
  keepInUrl()
  void load(false)
}

let timer: ReturnType<typeof setTimeout> | undefined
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

function more(entry: ContinuumDriftEntry): number {
  return Math.max(entry.productCount - entry.products.length, 0)
}
</script>

<template>
  <section class="flex flex-col gap-3" data-testid="drift-section" :aria-labelledby="ids['drift-title']">
    <h2 :id="ids['drift-title']" class="text-lg font-semibold text-highlighted">{{ t('continuum.analysis.drift.title') }}</h2>

    <UAlert v-if="failed" color="error" variant="subtle" data-testid="drift-failure" :description="t('continuum.analysis.drift.failed')" />

    <template v-if="drift">
      <div class="grid gap-3 @xl:grid-cols-2 @4xl:grid-cols-4" data-testid="drift-figures">
        <button
          v-for="figure in figures"
          :key="figure.status"
          type="button"
          class="rounded-md border p-3 text-start"
          :class="status === figure.status ? (figure.color === 'error' ? 'border-error bg-error/10' : 'border-warning bg-warning/10') : 'border-default'"
          :aria-pressed="status === figure.status"
          :data-testid="`drift-${figure.status}`"
          @click="toggle(figure.status)"
        >
          <span class="block text-sm text-default">{{ t(`continuum.analysis.drift.${figure.label}`) }}</span>
          <span class="block text-2xl font-semibold" :class="figure.color === 'error' ? 'text-error' : 'text-warning'" :data-testid="`drift-${figure.status}-count`">{{ figure.count }}</span>
        </button>
      </div>

      <UAlert
        v-if="drift.missingParts.length > 0"
        color="warning"
        variant="subtle"
        data-testid="drift-incomplete"
        :title="t('continuum.analysis.incomplete.title')"
        :description="t('continuum.analysis.incomplete.description', { parts: drift.missingParts.join(', ') })"
      />

      <p v-if="none && !filtered" class="text-toned" data-testid="drift-empty">{{ t('continuum.analysis.drift.empty') }}</p>
      <template v-else>
        <UFormField :label="t('continuum.analysis.drift.filterName')">
          <UInput :key="nameKey" v-model="nameText" class="w-64" :maxlength="CONTINUUM_LIMITS.nameFilter" data-testid="drift-name" />
        </UFormField>
        <p v-if="entries.length === 0" class="text-toned" data-testid="drift-no-match">{{ t('continuum.analysis.drift.noMatch') }}</p>
        <div v-else class="overflow-x-auto rounded-lg border border-default">
          <table class="w-full text-left text-sm" data-testid="drift-table">
            <thead class="bg-elevated text-toned">
              <tr>
                <th class="px-3 py-2 font-medium">{{ t('continuum.analysis.drift.columns.entity') }}</th>
                <th class="px-3 py-2 font-medium">{{ t('continuum.analysis.drift.columns.type') }}</th>
                <th class="px-3 py-2 font-medium">{{ t('continuum.analysis.drift.columns.products') }}</th>
                <th class="px-3 py-2 font-medium">{{ t('continuum.analysis.drift.columns.categories') }}</th>
              </tr>
            </thead>
            <tbody class="divide-y divide-default">
              <tr v-for="entry in entries" :key="entry.entityId" data-testid="drift-row">
                <td class="px-3 py-2 align-top"><EntityLink :entity-id="entry.entityId" :name="entry.name" /></td>
                <td class="px-3 py-2 align-top" data-testid="drift-type">{{ entry.metatype.name }}</td>
                <td class="px-3 py-2 align-top">
                  <ul class="flex flex-wrap items-center gap-x-3 gap-y-1">
                    <li v-for="product in entry.products" :key="product.entityId" class="flex items-center gap-1" data-testid="drift-product">
                      <EntityLink :entity-id="product.entityId" :name="product.name" />
                      <UBadge
                        :color="product.status === 'prohibited' ? 'error' : 'warning'"
                        variant="subtle"
                        size="sm"
                        :label="t(`continuum.analysis.drift.${product.status}`)"
                        :data-testid="`drift-badge-${product.status}`"
                      />
                    </li>
                    <li v-if="more(entry) > 0" class="text-toned" data-testid="drift-more">{{ t('continuum.card.more', { count: more(entry) }) }}</li>
                  </ul>
                </td>
                <td class="px-3 py-2 align-top" data-testid="drift-categories">
                  <ul class="flex flex-wrap items-center gap-x-3 gap-y-1">
                    <li v-for="category in entry.trmCategories" :key="category.entityId" data-testid="drift-category">
                      <EntityLink :entity-id="category.entityId" :name="category.name" />
                    </li>
                    <li v-if="entry.trmCategoryCount > entry.trmCategories.length" class="text-toned" data-testid="drift-categories-more">
                      {{ t('continuum.analysis.drift.categoriesMore', { count: entry.trmCategoryCount - entry.trmCategories.length }) }}
                    </li>
                  </ul>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <div v-if="nextCursor">
          <UButton color="neutral" variant="outline" size="sm" :loading="loadingMore" :label="t('continuum.loadMore')" data-testid="drift-load-more" @click="load(true)" />
        </div>
      </template>
    </template>
    <p v-else-if="loading" class="text-sm text-toned">{{ t('continuum.analysis.loading') }}</p>
  </section>
</template>
