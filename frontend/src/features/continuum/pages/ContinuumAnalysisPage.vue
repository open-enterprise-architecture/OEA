<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { fetchSolutions } from '../../solution/api/solutions'
import { fetchAnalysisPlateaus, type AnalysisScope, type ContinuumAnalysisPlateau } from '../api/continuum'
import { session } from '../../../shared/state/session'
import AnalysisScopeSelect from '../components/AnalysisScopeSelect.vue'
import ContinuumTabs from '../components/ContinuumTabs.vue'
import CoverageSection from '../components/CoverageSection.vue'
import DiversitySection from '../components/DiversitySection.vue'
import DriftSection from '../components/DriftSection.vue'
import ExportMenu from '../components/ExportMenu.vue'
import { useRefreshWhenShown } from '../../../shared/workspace/refresh'

// The conformance analysis of the Enterprise Continuum (SCR-036, UC-20, US-118, US-119; design D9 of us-118-abb-coverage): the scope
// (whole repository, a plateau that is not realized, an active solution, kept in the URL), the section "ABB coverage" with its
// detail and the sections "Standards drift" and "Technology diversity" (us-120-technology-diversity) and the export. Everyone with entity:read may use it; it is not part of the web portal.
const props = defineProps<{ fetchFn?: typeof fetch }>()
const { t } = useI18n()
const route = useRoute()
const router = useRouter()

function text(value: unknown): string {
  const first = Array.isArray(value) ? value[0] : value
  return typeof first === 'string' ? first : ''
}

const plateaus = ref<ContinuumAnalysisPlateau[]>([])
const solutions = ref<{ id: string; name: string }[]>([])
const unavailable = ref(false)
const loadFailed = ref(false)

const scopeValue = ref(text(route.query.plateau) ? `plateau:${text(route.query.plateau)}` : text(route.query.solution) ? `solution:${text(route.query.solution)}` : 'repository')

const scope = computed<AnalysisScope>(() => {
  const [kind, id] = scopeValue.value.split(':')
  if (kind === 'plateau' && id) return { plateauId: id }
  if (kind === 'solution' && id) return { solutionId: id }
  return {}
})
const canConfigure = computed(() => (session.me?.permissions ?? []).some((entry) => entry.permission === 'metamodel:write'))

function keepInUrl() {
  const query = { ...route.query }
  delete query.plateau
  delete query.solution
  if (scope.value.plateauId) query.plateau = scope.value.plateauId
  if (scope.value.solutionId) query.solution = scope.value.solutionId
  void router.replace({ query })
}

watch(scopeValue, keepInUrl)

/** A person chose another scope: the message about an unavailable one is gone. */
function choose(value: string) {
  unavailable.value = false
  scopeValue.value = value
}

/** The server no longer knows the plateau or solution (422): the analysis falls back to the repository. */
function fallBack() {
  unavailable.value = true
  scopeValue.value = 'repository'
}

/** The plateaus and solutions of the scope list again; the chosen scope stays (design D8 of us-173-work-area-tabs). */
async function readAgain(current: () => boolean) {
  const [offered, all] = await Promise.all([fetchAnalysisPlateaus(props.fetchFn), fetchSolutions(props.fetchFn)])
  if (!current()) return
  plateaus.value = offered
  solutions.value = all.filter((solution) => solution.status !== 'implemented' && solution.status !== 'archived').map((solution) => ({ id: solution.id, name: solution.name }))
  loadFailed.value = false
}
useRefreshWhenShown(readAgain)

onMounted(async () => {
  try {
    const [offered, all] = await Promise.all([fetchAnalysisPlateaus(props.fetchFn), fetchSolutions(props.fetchFn)])
    plateaus.value = offered
    solutions.value = all.filter((solution) => solution.status !== 'implemented' && solution.status !== 'archived').map((solution) => ({ id: solution.id, name: solution.name }))
  } catch {
    loadFailed.value = true
  }
})
</script>

<template>
  <div class="flex flex-col gap-4 p-4 @xl:p-8" data-testid="continuum-analysis">
    <div class="flex flex-wrap items-start justify-between gap-3">
      <div class="flex flex-col gap-1">
        <h1 class="text-2xl font-semibold text-highlighted">{{ t('continuum.title') }}</h1>
        <p class="text-sm text-toned">{{ t('continuum.analysis.intro') }}</p>
      </div>
      <ExportMenu :scope="scope" :fetch-fn="fetchFn" />
    </div>
    <ContinuumTabs />

    <AnalysisScopeSelect :model-value="scopeValue" :plateaus="plateaus" :solutions="solutions" @update:model-value="choose" />
    <UAlert v-if="loadFailed" color="warning" variant="subtle" data-testid="analysis-scope-failure" :description="t('continuum.analysis.scope.loadFailed')" />
    <UAlert v-if="unavailable" color="warning" variant="subtle" data-testid="analysis-scope-unavailable" :description="t('continuum.analysis.scope.unavailable')" />

    <CoverageSection :scope="scope" :can-configure="canConfigure" :fetch-fn="fetchFn" @unavailable="fallBack" />
    <DriftSection :scope="scope" :fetch-fn="fetchFn" @unavailable="fallBack" />
    <DiversitySection :scope="scope" :fetch-fn="fetchFn" @unavailable="fallBack" />
  </div>
</template>
