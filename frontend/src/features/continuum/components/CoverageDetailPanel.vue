<script setup lang="ts">
import { ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { fetchCoverageDetail, type AnalysisScope, type ContinuumCoverageDetail } from '../api/continuum'
import EntityLink from './EntityLink.vue'

// The detail of one ABB of the coverage (SCR-036, US-118 AC2; design D3 and D9 of us-118-abb-coverage): its implementing SBBs with
// their governance status and instances, its conforming entities and its entities via SBB, each a link to the details and
// at most 200 with "+n more". Opens as a slideover and loads when an ABB is chosen.
const props = defineProps<{ abb: { entityId: number; name: string } | null; scope: AnalysisScope; fetchFn?: typeof fetch }>()
const emit = defineEmits<{ close: [] }>()
const { t } = useI18n()

const detail = ref<ContinuumCoverageDetail>()
const failed = ref(false)
const loading = ref(false)
let generation = 0

async function load() {
  detail.value = undefined
  failed.value = false
  if (!props.abb) return
  const current = ++generation
  loading.value = true
  try {
    const outcome = await fetchCoverageDetail(props.abb.entityId, props.scope, props.fetchFn)
    if (current !== generation) return
    if (outcome.ok) detail.value = outcome.value
    else failed.value = true
  } catch {
    if (current === generation) failed.value = true
  } finally {
    if (current === generation) loading.value = false
  }
}

watch(() => [props.abb?.entityId, props.scope.plateauId, props.scope.solutionId], load, { immediate: true })

function beyond(count: number, listed: number): number {
  return Math.max(count - listed, 0)
}

function viaNames(entry: { via: { name: string }[]; viaCount: number }): string {
  const names = entry.via.map((sbb) => sbb.name).join(', ')
  const rest = beyond(entry.viaCount, entry.via.length)
  return rest > 0 ? `${names} ${t('continuum.card.more', { count: rest })}` : names
}

const APPROVAL = { approved: 'success', 'not-approved': 'neutral', unknown: 'warning' } as const
</script>

<template>
  <USlideover
    :open="abb !== null"
    side="right"
    :title="t('continuum.analysis.detail.title', { name: abb?.name ?? '' })"
    :description="t('continuum.analysis.detail.description')"
    @update:open="(value: boolean) => !value && emit('close')"
  >
    <template #body>
      <div class="flex flex-col gap-4" data-testid="coverage-detail">
        <p v-if="loading" class="text-sm text-muted">{{ t('continuum.analysis.loading') }}</p>
        <UAlert v-else-if="failed" color="error" variant="subtle" data-testid="coverage-detail-failure" :description="t('continuum.analysis.detail.failed')" />
        <template v-else-if="detail">
          <p class="flex flex-wrap items-center gap-2 text-sm">
            <UBadge :color="APPROVAL[detail.approval]" variant="subtle" :label="t(`continuum.analysis.detail.approval.${detail.approval}`)" data-testid="coverage-detail-approval" />
            <UBadge :color="detail.covered ? 'success' : 'error'" variant="subtle" :label="detail.covered ? t('continuum.analysis.coverage.covered') : t('continuum.analysis.coverage.gap')" />
            <span v-if="detail.levelRestricted" class="italic text-muted">{{ t('continuum.card.level') }}: {{ t('continuum.restricted') }}</span>
            <span v-else-if="detail.level" class="text-muted">{{ t('continuum.card.level') }}: {{ detail.level.value }}</span>
          </p>

          <section data-testid="coverage-detail-sbbs" :aria-label="t('continuum.analysis.detail.sbbs')">
            <h3 class="font-medium text-highlighted">{{ t('continuum.analysis.detail.sbbs') }} ({{ detail.implementingSbbCount }})</h3>
            <p v-if="detail.implementingSbbs.length === 0" class="text-sm text-muted">{{ t('continuum.analysis.detail.none') }}</p>
            <ul class="flex flex-col gap-1 text-sm">
              <li v-for="sbb in detail.implementingSbbs" :key="sbb.entityId" class="flex flex-wrap items-center gap-2" data-testid="coverage-detail-sbb">
                <EntityLink :entity-id="sbb.entityId" :name="sbb.name" />
                <span v-if="sbb.governanceStatusRestricted" class="italic text-muted" data-testid="coverage-detail-sbb-restricted">{{ t('continuum.restricted') }}</span>
                <UBadge v-else-if="sbb.governanceStatus" color="neutral" variant="subtle" size="sm" :label="sbb.governanceStatus" data-testid="coverage-detail-sbb-status" />
                <span class="text-muted">{{ t('continuum.analysis.detail.instances', { count: sbb.instanceCount }) }}</span>
              </li>
            </ul>
            <p v-if="beyond(detail.implementingSbbCount, detail.implementingSbbs.length) > 0" class="text-sm text-muted" data-testid="coverage-detail-sbbs-more">
              {{ t('continuum.analysis.detail.more', { count: beyond(detail.implementingSbbCount, detail.implementingSbbs.length) }) }}
            </p>
          </section>

          <section data-testid="coverage-detail-conforming" :aria-label="t('continuum.analysis.detail.conforming')">
            <h3 class="font-medium text-highlighted">{{ t('continuum.analysis.detail.conforming') }} ({{ detail.conformingCount }})</h3>
            <p v-if="detail.conformingEntities.length === 0" class="text-sm text-muted">{{ t('continuum.analysis.detail.none') }}</p>
            <ul class="flex flex-col gap-1 text-sm">
              <li v-for="entity in detail.conformingEntities" :key="entity.entityId" data-testid="coverage-detail-entity">
                <EntityLink :entity-id="entity.entityId" :name="entity.name" />
                <span class="ms-2 text-muted">{{ entity.metatype.name }}</span>
              </li>
            </ul>
            <p v-if="beyond(detail.conformingCount, detail.conformingEntities.length) > 0" class="text-sm text-muted" data-testid="coverage-detail-conforming-more">
              {{ t('continuum.analysis.detail.more', { count: beyond(detail.conformingCount, detail.conformingEntities.length) }) }}
            </p>
          </section>

          <section data-testid="coverage-detail-instances" :aria-label="t('continuum.analysis.detail.viaSbb')">
            <h3 class="font-medium text-highlighted">{{ t('continuum.analysis.detail.viaSbb') }} ({{ detail.viaSbbCount }})</h3>
            <p v-if="detail.instances.length === 0" class="text-sm text-muted">{{ t('continuum.analysis.detail.none') }}</p>
            <ul class="flex flex-col gap-1 text-sm">
              <li v-for="entity in detail.instances" :key="entity.entityId" data-testid="coverage-detail-instance">
                <EntityLink :entity-id="entity.entityId" :name="entity.name" />
                <span class="ms-2 text-muted">{{ t('continuum.analysis.detail.via', { names: viaNames(entity) }) }}</span>
              </li>
            </ul>
            <p v-if="beyond(detail.viaSbbCount, detail.instances.length) > 0" class="text-sm text-muted" data-testid="coverage-detail-instances-more">
              {{ t('continuum.analysis.detail.more', { count: beyond(detail.viaSbbCount, detail.instances.length) }) }}
            </p>
          </section>
        </template>
      </div>
    </template>
  </USlideover>
</template>
