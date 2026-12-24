<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import {
  CONTINUUM_LIMITS,
  fetchDiversity,
  type AnalysisScope,
  type ContinuumDiversity,
  type DiversityView,
  type MissingStandards,
} from '../api/continuum'
import EntityLink from './EntityLink.vue'
import DiversityDetailPanel from './DiversityDetailPanel.vue'
import { useIds } from '../../../shared/workspace/ids'

const ids = useIds(['diversity-title'])
// The section "Technology diversity" of SCR-036 (US-120 AC1, AC2; design D5 of us-120-technology-diversity): the figures of the
// scope (categories, standardization potential, categories without preferred standard), the view and the filter "Missing standards"
// (in use by default, or all), a name filter, and the table of the TRM categories with the badge of a leaf category that has
// more than one SBB in use. "Show SBBs" opens the detail. The figures ignore the view and the name filter.
const props = defineProps<{ scope: AnalysisScope; fetchFn?: typeof fetch }>()
const emit = defineEmits<{ unavailable: [] }>()
const { t } = useI18n()
const route = useRoute()
const router = useRouter()

const VIEWS: DiversityView[] = ['all', 'potential', 'missing-standards']
const MISSING: MissingStandards[] = ['in-use', 'all']

function text(value: unknown): string {
  const first = Array.isArray(value) ? value[0] : value
  return typeof first === 'string' ? first : ''
}

const view = ref<DiversityView>((VIEWS as string[]).includes(text(route.query.view)) ? (text(route.query.view) as DiversityView) : 'all')
const missing = ref<MissingStandards>((MISSING as string[]).includes(text(route.query.missing)) ? (text(route.query.missing) as MissingStandards) : 'in-use')
const nameText = ref(text(route.query.tq).slice(0, CONTINUUM_LIMITS.nameFilter))
const nameKey = ref(0)

const diversity = ref<ContinuumDiversity>()
const loading = ref(false)
const failed = ref(false)
const detail = ref<{ entityId: number; name: string } | null>(null)

const filtered = computed(() => view.value !== 'all' || nameText.value.length > 0)
const empty = computed(() => diversity.value !== undefined && diversity.value.categoryCount === 0 && diversity.value.missingParts.length === 0)
const noMatch = computed(() => diversity.value !== undefined && diversity.value.categoryCount > 0 && diversity.value.categories.length === 0)

const viewItems = computed(() => VIEWS.map((value) => ({ label: t(`continuum.analysis.diversity.views.${value}`), value })))
const missingItems = computed(() => MISSING.map((value) => ({ label: t(`continuum.analysis.diversity.missingFilters.${value}`), value })))

// a request of an older query must not overwrite the answer of the newer one
let generation = 0

async function load() {
  const current = ++generation
  loading.value = true
  failed.value = false
  try {
    const outcome = await fetchDiversity(
      { ...props.scope, view: view.value, missingStandards: missing.value, ...(nameText.value ? { q: nameText.value } : {}) },
      props.fetchFn,
    )
    if (current !== generation) return
    if (outcome.ok) diversity.value = outcome.value
    else if (outcome.rejection.status === 422 && outcome.rejection.invalidFields.some((field) => field === 'plateauId' || field === 'solutionId')) emit('unavailable')
    else failed.value = true
  } catch {
    if (current === generation) failed.value = true
  } finally {
    if (current === generation) loading.value = false
  }
}

function keepInUrl() {
  const query = { ...route.query }
  if (view.value !== 'all') query.view = view.value
  else delete query.view
  if (missing.value !== 'in-use') query.missing = missing.value
  else delete query.missing
  if (nameText.value) query.tq = nameText.value
  else delete query.tq
  void router.replace({ query })
}

function choose() {
  keepInUrl()
  void load()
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
  timer = setTimeout(() => void load(), 300)
})
watch(view, choose)
watch(missing, choose)
watch(() => [props.scope.plateauId, props.scope.solutionId], () => void load(), { immediate: true })
onBeforeUnmount(() => clearTimeout(timer))
</script>

<template>
  <section class="flex flex-col gap-3" data-testid="diversity-section" :aria-labelledby="ids['diversity-title']">
    <h2 :id="ids['diversity-title']" class="text-lg font-semibold text-highlighted">{{ t('continuum.analysis.diversity.title') }}</h2>
    <p class="text-sm text-toned">{{ t('continuum.analysis.diversity.intro') }}</p>

    <UAlert v-if="failed" color="error" variant="subtle" data-testid="diversity-failure" :description="t('continuum.analysis.diversity.failed')" />

    <template v-if="diversity">
      <div class="grid gap-3 @xl:grid-cols-3" data-testid="diversity-figures">
        <div class="rounded-md border border-default p-3">
          <span class="block text-sm text-default">{{ t('continuum.analysis.diversity.categories') }}</span>
          <span class="block text-2xl font-semibold text-highlighted" data-testid="diversity-category-count">{{ diversity.categoryCount }}</span>
        </div>
        <div class="rounded-md border border-default p-3">
          <span class="block text-sm text-default">{{ t('continuum.analysis.diversity.potential') }}</span>
          <span class="block text-2xl font-semibold text-warning" data-testid="diversity-potential-count">{{ diversity.potentialCount }}</span>
        </div>
        <div class="rounded-md border border-default p-3">
          <span class="block text-sm text-default">{{ t('continuum.analysis.diversity.missingStandards') }}</span>
          <span class="block text-2xl font-semibold text-warning" data-testid="diversity-missing-count">{{ missing === 'all' ? diversity.missingStandardCount : diversity.missingStandardInUseCount }}</span>
        </div>
      </div>

      <UAlert
        v-if="diversity.missingParts.length > 0"
        color="warning"
        variant="subtle"
        data-testid="diversity-incomplete"
        :title="t('continuum.analysis.incomplete.title')"
        :description="t('continuum.analysis.incomplete.description', { parts: diversity.missingParts.join(', ') })"
      />

      <p v-if="empty" class="text-toned" data-testid="diversity-empty">{{ t('continuum.analysis.diversity.empty') }}</p>
      <template v-else>
        <div class="flex flex-wrap items-end gap-3">
          <UFormField :label="t('continuum.analysis.diversity.view')">
            <USelect v-model="view" :items="viewItems" class="w-56" data-testid="diversity-view" />
          </UFormField>
          <UFormField :label="t('continuum.analysis.diversity.missingFilter')">
            <USelect v-model="missing" :items="missingItems" class="w-40" data-testid="diversity-missing-filter" />
          </UFormField>
          <UFormField :label="t('continuum.analysis.diversity.filterName')">
            <UInput :key="nameKey" v-model="nameText" class="w-64" :maxlength="CONTINUUM_LIMITS.nameFilter" data-testid="diversity-name" />
          </UFormField>
        </div>
        <UAlert v-if="diversity.truncated" color="warning" variant="subtle" data-testid="diversity-truncated" :description="t('continuum.analysis.diversity.truncated')" />
        <p v-if="noMatch && (filtered || missing === 'in-use')" class="text-toned" data-testid="diversity-no-match">{{ t('continuum.analysis.diversity.noMatch') }}</p>
        <div v-else class="overflow-x-auto rounded-lg border border-default">
          <table class="w-full text-left text-sm" data-testid="diversity-table">
            <thead class="bg-elevated text-toned">
              <tr>
                <th class="px-3 py-2 font-medium">{{ t('continuum.analysis.diversity.columns.category') }}</th>
                <th class="px-3 py-2 font-medium">{{ t('continuum.analysis.diversity.columns.sbbs') }}</th>
                <th class="px-3 py-2 font-medium">{{ t('continuum.analysis.diversity.columns.preferred') }}</th>
                <th class="px-3 py-2 font-medium">{{ t('continuum.analysis.diversity.columns.entities') }}</th>
                <th class="px-3 py-2 font-medium">{{ t('continuum.analysis.diversity.columns.hints') }}</th>
                <th class="px-3 py-2 font-medium">{{ t('continuum.analysis.diversity.columns.actions') }}</th>
              </tr>
            </thead>
            <tbody class="divide-y divide-default">
              <tr v-for="category in diversity.categories" :key="category.entityId" data-testid="diversity-row">
                <td class="px-3 py-2 align-top" :style="{ paddingInlineStart: `${0.75 + (category.level - 1) * 1.25}rem` }">
                  <EntityLink :entity-id="category.entityId" :name="category.name" />
                </td>
                <td class="px-3 py-2 align-top" data-testid="diversity-sbbs">{{ category.sbbCount }}</td>
                <td class="px-3 py-2 align-top" data-testid="diversity-preferred">
                  <EntityLink v-if="category.preferredStandard" :entity-id="category.preferredStandard.entityId" :name="category.preferredStandard.name" />
                  <span v-else class="text-toned">{{ t('continuum.analysis.diversity.noStandard') }}</span>
                </td>
                <td class="px-3 py-2 align-top" data-testid="diversity-entities">{{ category.classifiedEntityCount }}</td>
                <td class="px-3 py-2 align-top">
                  <UBadge v-if="category.standardizationPotential" color="warning" variant="subtle" size="sm" :label="t('continuum.analysis.diversity.potential')" data-testid="diversity-badge" />
                </td>
                <td class="px-3 py-2 align-top">
                  <UButton
                    color="neutral"
                    variant="outline"
                    size="xs"
                    :label="t('continuum.analysis.diversity.show')"
                    :aria-label="t('continuum.analysis.diversity.showFor', { name: category.name })"
                    data-testid="diversity-show"
                    @click="detail = { entityId: category.entityId, name: category.name }"
                  />
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </template>
    </template>
    <p v-else-if="loading" class="text-sm text-toned">{{ t('continuum.analysis.diversity.loading') }}</p>

    <DiversityDetailPanel :category="detail" :scope="scope" :fetch-fn="fetchFn" @close="detail = null" />
  </section>
</template>
