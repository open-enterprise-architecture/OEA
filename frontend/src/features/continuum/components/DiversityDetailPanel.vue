<script setup lang="ts">
import { ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { fetchDiversityDetail, type AnalysisScope, type ContinuumDiversityDetail } from '../api/continuum'
import EntityLink from './EntityLink.vue'

// The detail of one TRM category of the diversity (SCR-036, US-120 AC2; design D2 and D5 of us-120-technology-diversity): the SBBs in
// use in the category and its subcategories with their role, governance status and entities (at most 200 per SBB with "+n more"),
// and the classified entities without a product. Opens as a slideover and loads when a category is chosen.
const props = defineProps<{ category: { entityId: number; name: string } | null; scope: AnalysisScope; fetchFn?: typeof fetch }>()
const emit = defineEmits<{ close: [] }>()
const { t } = useI18n()

const detail = ref<ContinuumDiversityDetail>()
const failed = ref(false)
const loading = ref(false)
let generation = 0

async function load() {
  detail.value = undefined
  failed.value = false
  if (!props.category) return
  const current = ++generation
  loading.value = true
  try {
    const outcome = await fetchDiversityDetail(props.category.entityId, props.scope, props.fetchFn)
    if (current !== generation) return
    if (outcome.ok) detail.value = outcome.value
    else failed.value = true
  } catch {
    if (current === generation) failed.value = true
  } finally {
    if (current === generation) loading.value = false
  }
}

watch(() => [props.category?.entityId, props.scope.plateauId, props.scope.solutionId], load, { immediate: true })

function beyond(count: number, listed: number): number {
  return Math.max(count - listed, 0)
}
</script>

<template>
  <USlideover
    :open="category !== null"
    side="right"
    :title="t('continuum.analysis.diversity.detail.title', { name: category?.name ?? '' })"
    :description="t('continuum.analysis.diversity.detail.description')"
    @update:open="(value: boolean) => !value && emit('close')"
  >
    <template #body>
      <div class="flex flex-col gap-4" data-testid="diversity-detail">
        <p v-if="loading" class="text-sm text-toned">{{ t('continuum.analysis.loading') }}</p>
        <UAlert v-else-if="failed" color="error" variant="subtle" data-testid="diversity-detail-failure" :description="t('continuum.analysis.diversity.detail.failed')" />
        <template v-else-if="detail">
          <section :aria-label="t('continuum.analysis.diversity.detail.sbbs')">
            <p class="font-medium text-highlighted">{{ t('continuum.analysis.diversity.detail.sbbs') }} ({{ detail.sbbCount }})</p>
            <p v-if="detail.sbbs.length === 0" class="text-sm text-toned">{{ t('continuum.analysis.diversity.none') }}</p>
            <ul class="mt-2 flex flex-col gap-3 text-sm">
              <li v-for="sbb in detail.sbbs" :key="sbb.entityId" class="flex flex-col gap-1" data-testid="diversity-detail-sbb">
                <span class="flex flex-wrap items-center gap-2">
                  <EntityLink :entity-id="sbb.entityId" :name="sbb.name" />
                  <UBadge color="neutral" variant="subtle" size="sm" :label="t(`continuum.analysis.diversity.detail.roles.${sbb.role}`)" data-testid="diversity-detail-role" />
                  <span v-if="sbb.governanceStatusRestricted" class="italic text-toned">{{ t('continuum.restricted') }}</span>
                  <UBadge v-else-if="sbb.governanceStatus" color="neutral" variant="subtle" size="sm" :label="sbb.governanceStatus" />
                  <span class="text-toned">{{ t('continuum.analysis.diversity.detail.entities', { count: sbb.entityCount }) }}</span>
                </span>
                <ul class="ms-4 flex flex-wrap gap-x-3 gap-y-1">
                  <li v-for="entity in sbb.entities" :key="entity.entityId" data-testid="diversity-detail-entity">
                    <EntityLink :entity-id="entity.entityId" :name="entity.name" />
                  </li>
                  <li v-if="beyond(sbb.entityCount, sbb.entities.length) > 0" class="text-toned">
                    {{ t('continuum.analysis.diversity.detail.more', { count: beyond(sbb.entityCount, sbb.entities.length) }) }}
                  </li>
                </ul>
              </li>
            </ul>
          </section>
          <section :aria-label="t('continuum.analysis.diversity.detail.withoutProduct')" data-testid="diversity-detail-without-product">
            <p class="font-medium text-highlighted">{{ t('continuum.analysis.diversity.detail.withoutProduct') }} ({{ detail.withoutProductCount }})</p>
            <p v-if="detail.withoutProduct.length === 0" class="text-sm text-toned">{{ t('continuum.analysis.diversity.none') }}</p>
            <ul class="flex flex-wrap gap-x-3 gap-y-1 text-sm">
              <li v-for="entity in detail.withoutProduct" :key="entity.entityId">
                <EntityLink :entity-id="entity.entityId" :name="entity.name" />
              </li>
              <li v-if="beyond(detail.withoutProductCount, detail.withoutProduct.length) > 0" class="text-toned">
                {{ t('continuum.analysis.diversity.detail.more', { count: beyond(detail.withoutProductCount, detail.withoutProduct.length) }) }}
              </li>
            </ul>
          </section>
        </template>
      </div>
    </template>
  </USlideover>
</template>
