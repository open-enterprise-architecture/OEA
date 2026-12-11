<script setup lang="ts">
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { fetchPlateauBlueprint, type Plateau, type PlateauBlueprint } from '../api/plateaus'
import { useEntityDetails } from '../../../shared/state/entityDetails'
import EntityName from '../../../shared/components/EntityName.vue'
import { session } from '../../../shared/state/session'

// The blueprint of a plateau on SCR-065 (US-110 AC1; design D8 of us-109-patterns-reference-architectures): "Blueprint: <name>" with
// the badge "No longer approved" or "Blueprint deleted", and the disclosure "Target building blocks" that loads the ABBs and patterns
// of the blueprint when it opens (each group at most 200, "+n more" beyond). Nothing of it is an entity of the plateau. Change
// us-118-abb-coverage (design D8) adds "ABBs (n) – m covered" with the badge "Covered" or "Gap" per ABB (none on a realized plateau)
// and, for holders of entity:read, the link "Open in conformance analysis" with the plateau as scope.
const props = defineProps<{ plateau: Plateau; fetchFn?: typeof fetch }>()
const { t } = useI18n()
const { open: openDetails } = useEntityDetails()


const opened = ref(false)
const target = ref<PlateauBlueprint>()
const failed = ref(false)
const loading = ref(false)

const blueprint = computed(() => props.plateau.blueprint)
const canAnalyse = computed(() => props.plateau.status !== 'realized' && (session.me?.permissions ?? []).some((entry) => entry.permission === 'entity:read'))
const deleted = computed(() => blueprint.value?.state === 'deleted')

async function toggle(next: boolean) {
  opened.value = next
  if (!next || target.value || loading.value) return
  loading.value = true
  failed.value = false
  try {
    const outcome = await fetchPlateauBlueprint(props.plateau.id, props.fetchFn)
    if (outcome.ok) target.value = outcome.value
    else failed.value = true
  } catch {
    failed.value = true
  } finally {
    loading.value = false
  }
}

function beyond(count: number, listed: number): number {
  return Math.max(count - listed, 0)
}

function showReference(event: Event) {
  if (!blueprint.value) return
  openDetails({ entityId: blueprint.value.entityId, name: blueprint.value.name ?? '' }, { opener: event.currentTarget as HTMLElement })
}
</script>

<template>
  <div v-if="blueprint" class="flex flex-col gap-1" data-testid="plateau-blueprint">
    <span class="flex flex-wrap items-center gap-2 text-sm">
      <template v-if="!deleted && blueprint.name">
        <span class="text-muted">{{ t('plateaus.blueprint.label') }}:</span>
        <span data-testid="plateau-blueprint-name"><EntityName :entity-id="blueprint.entityId" :name="blueprint.name" class="font-medium text-highlighted" /></span>
      </template>
      <UBadge v-if="deleted" color="error" variant="subtle" :label="t('plateaus.blueprint.deleted')" data-testid="plateau-blueprint-deleted" />
      <UBadge v-else-if="blueprint.state === 'not-approved'" color="warning" variant="subtle" :label="t('plateaus.blueprint.notApproved')" data-testid="plateau-blueprint-not-approved" />
    </span>
    <UCollapsible v-if="!deleted" :open="opened" data-testid="plateau-target" @update:open="toggle">
      <UButton
        color="neutral"
        variant="link"
        size="xs"
        class="px-0"
        data-testid="plateau-target-toggle"
        :trailing-icon="opened ? 'i-lucide-chevron-up' : 'i-lucide-chevron-down'"
        :label="t('plateaus.blueprint.target')"
      />
      <template #content>
        <UAlert v-if="failed" color="error" variant="subtle" data-testid="plateau-target-failure" :description="t('plateaus.blueprint.targetFailed')" />
        <p v-else-if="loading" class="text-sm text-muted">{{ t('plateaus.blueprint.loading') }}</p>
        <div v-else-if="target" class="flex flex-col gap-2 text-sm" data-testid="plateau-target-lists">
          <p v-if="target.abbCount === 0 && target.patternCount === 0" class="text-muted">{{ t('plateaus.blueprint.noTargets') }}</p>
          <section v-if="target.abbCount > 0" data-testid="plateau-target-abbs">
            <p class="font-medium text-highlighted" data-testid="plateau-target-abbs-heading">
              {{ target.coveredAbbCount === null ? t('plateaus.blueprint.abbs', { n: target.abbCount }) : t('plateaus.blueprint.abbsCovered', { n: target.abbCount, m: target.coveredAbbCount }) }}
            </p>
            <ul class="flex flex-wrap gap-x-3 gap-y-1">
              <li v-for="entry in target.abbs" :key="entry.entityId" class="flex items-center gap-1">
                <EntityName :entity-id="entry.entityId" :name="entry.name" />
                <UBadge v-if="entry.covered === true" color="success" variant="subtle" size="sm" :label="t('plateaus.blueprint.covered')" data-testid="plateau-target-covered" />
                <UBadge v-else-if="entry.covered === false" color="error" variant="subtle" size="sm" :label="t('plateaus.blueprint.gap')" data-testid="plateau-target-gap" />
              </li>
            </ul>
          </section>
          <section v-if="target.patternCount > 0" data-testid="plateau-target-patterns">
            <p class="font-medium text-highlighted">{{ t('plateaus.blueprint.patterns', { n: target.patternCount }) }}</p>
            <ul class="flex flex-wrap gap-x-3 gap-y-1">
              <li v-for="entry in target.patterns" :key="entry.entityId"><EntityName :entity-id="entry.entityId" :name="entry.name" /></li>
            </ul>
          </section>
          <p v-if="canAnalyse && target.abbCount > 0">
            <UButton
              :to="{ path: '/continuum/analysis', query: { plateau: plateau.id } }"
              color="neutral"
              variant="link"
              size="xs"
              class="px-0"
              :label="t('plateaus.blueprint.openAnalysis')"
              data-testid="plateau-target-analysis"
            />
          </p>
          <p v-if="beyond(target.abbCount, target.abbs.length) > 0 || beyond(target.patternCount, target.patterns.length) > 0" class="flex items-center gap-2" data-testid="plateau-target-more">
            <span>{{ t('plateaus.blueprint.more', { n: beyond(target.abbCount, target.abbs.length) + beyond(target.patternCount, target.patterns.length) }) }}</span>
            <UButton color="neutral" variant="link" size="xs" :label="t('plateaus.blueprint.showDetails')" data-testid="plateau-target-details" @click="showReference" />
          </p>
        </div>
      </template>
    </UCollapsible>
  </div>
</template>
