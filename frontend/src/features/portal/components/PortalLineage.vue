<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { LINEAGE_DIRECTIONS, LINEAGE_LIMITS, type LineageDirection, type LineageLoader } from '../../lineage/api/lineage'
import LineageView from '../../lineage/components/LineageView.vue'
import { queryPortalLineage } from '../api/portal'
import { tabQueryWriter } from '../state/tabQuery'

// The tab "Lineage" of SCR-051 (design D4 of us-071-portal-entity-lineage-history): the lineage graph from the entity, read-only with pan, zoom and
// fit. The reader chooses the direction (default both) and the depth (1 to 100, default 50; a refused value is not sent); both are
// kept in the URL (`direction`, `depth`). The nodes link to their portal view; there is no type filter or data object. Only the
// portal operation is called.
const props = defineProps<{ entityId: number; fetchFn?: typeof fetch }>()
const { t } = useI18n()
const route = useRoute()
const router = useRouter()

const DEFAULT_DEPTH = LINEAGE_LIMITS.depthDefault

function directionOf(value: unknown): LineageDirection {
  return typeof value === 'string' && (LINEAGE_DIRECTIONS as readonly string[]).includes(value) ? (value as LineageDirection) : 'both'
}

function depthOf(value: unknown): number {
  const text = typeof value === 'string' ? value : ''
  const number = Number(text)
  return /^\d+$/.test(text) && number >= LINEAGE_LIMITS.depthMin && number <= LINEAGE_LIMITS.depthMax ? number : DEFAULT_DEPTH
}

// the URL gives the start; from then on the choice is held here and written to the URL
const direction = ref<LineageDirection>(directionOf(route.query.direction))
// the number input gives a number; the text of a refused value stays as typed
const depthText = ref<string>(String(depthOf(route.query.depth)))
const depth = computed(() => {
  const text = depthText.value.trim()
  const value = Number(text)
  return /^\d+$/.test(text) && value >= LINEAGE_LIMITS.depthMin && value <= LINEAGE_LIMITS.depthMax ? value : undefined
})
/** the last valid depth, queried while the input is refused */
const queriedDepth = ref(depth.value ?? DEFAULT_DEPTH)
watch(depth, (value) => {
  if (value !== undefined) queriedDepth.value = value
})

const write = tabQueryWriter(router)
watch([direction, queriedDepth], () =>
  write({
    direction: direction.value === 'both' ? undefined : direction.value,
    depth: queriedDepth.value === DEFAULT_DEPTH ? undefined : String(queriedDepth.value),
  }),
)

const loader: LineageLoader = (start, chosen, maxDepth) => queryPortalLineage(start, chosen, maxDepth, props.fetchFn)
</script>

<template>
  <section role="tabpanel" :aria-label="t('portal.entity.lineage.panel')" class="flex flex-col gap-4" data-testid="portal-entity-lineage">
    <form class="flex flex-wrap items-start gap-6" role="search" :aria-label="t('portal.entity.lineage.controls')" @submit.prevent>
      <fieldset class="flex flex-col gap-1" data-testid="lineage-direction">
        <legend class="text-sm font-medium text-highlighted">{{ t('lineage.direction') }}</legend>
        <div class="flex flex-wrap gap-3">
          <label v-for="option in LINEAGE_DIRECTIONS" :key="option" class="flex items-center gap-1 text-sm">
            <input v-model="direction" type="radio" name="lineage-direction" :value="option" :data-testid="`lineage-direction-${option}`" />
            {{ t(`lineage.directions.${option}`) }}
          </label>
        </div>
      </fieldset>
      <UFormField :label="t('lineage.depth')" :error="depth === undefined ? t('lineage.depthRefused', { min: LINEAGE_LIMITS.depthMin, max: LINEAGE_LIMITS.depthMax }) : undefined">
        <UInput
          :model-value="depthText"
          type="number"
          :min="LINEAGE_LIMITS.depthMin"
          :max="LINEAGE_LIMITS.depthMax"
          class="w-32"
          data-testid="lineage-depth"
          @update:model-value="(value: string | number | undefined) => (depthText = String(value ?? ''))"
        />
      </UFormField>
    </form>
    <LineageView :start="entityId" :direction="direction" :depth="queriedDepth" :loader="loader" portal :fetch-fn="fetchFn" />
  </section>
</template>
