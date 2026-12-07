<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { queryLineage, type LineageDirection, type LineageResult } from '../api/lineage'
import { session } from '../../../shared/state/session'
import EntityName from '../../../shared/components/EntityName.vue'
import LineageGraph from './LineageGraph.vue'
import { layoutLineage, type Layout } from '../state/lineageLayout'

// The lineage of one start (SCR-023, and the tab "Lineage" of the details modal; design D3 of us-066-lineage-view): the
// query, the notices (truncated, cycle, empty, incomplete model, start gone), the graph and the table of the nodes
// beyond the 500 drawn.

const props = defineProps<{
  start: number
  direction: LineageDirection
  depth: number
  metatypeIds?: string[]
  dataObjectId?: number
  fetchFn?: typeof fetch
}>()
const emit = defineEmits<{ from: [id: number]; loaded: [result: LineageResult | undefined] }>()
const { t } = useI18n()

const state = ref<'loading' | 'ready' | 'incomplete' | 'gone' | 'failed'>('loading')
const result = ref<LineageResult>()
const layout = ref<Layout>()
let generation = 0

const canConfigure = computed(() => (session.me?.permissions ?? []).some((entry) => entry.permission === 'metamodel:write'))

const texts = computed(() => ({
  more: (count: number) => t('lineage.moreCarried', { count }),
  moreOrMore: (count: number) => t('lineage.moreCarriedOrMore', { count }),
  restricted: t('lineage.restricted'),
}))

async function load() {
  const current = ++generation
  state.value = 'loading'
  const outcome = await queryLineage(
    {
      startEntityId: props.start,
      direction: props.direction,
      maxDepth: props.depth,
      ...(props.metatypeIds && props.metatypeIds.length > 0 ? { metatypeIds: props.metatypeIds } : {}),
      ...(props.dataObjectId !== undefined ? { dataObjectId: props.dataObjectId } : {}),
    },
    props.fetchFn,
  )
  if (current !== generation) return
  if (outcome.ok) {
    result.value = outcome.value
    layout.value = layoutLineage(outcome.value, texts.value)
    state.value = 'ready'
    emit('loaded', outcome.value)
    return
  }
  result.value = undefined
  layout.value = undefined
  emit('loaded', undefined)
  const rejection = outcome.rejection
  if (rejection.status === 404) state.value = 'gone'
  else if (rejection.status === 422 && (rejection.invalidFields.includes('lineageModel') || (rejection.errors ?? []).some((error) => error.field === 'lineageModel'))) state.value = 'incomplete'
  else state.value = 'failed'
}

watch(() => [props.start, props.direction, props.depth, props.metatypeIds?.join(','), props.dataObjectId], load, { immediate: true })

const empty = computed(() => state.value === 'ready' && (layout.value?.nodes.length ?? 0) === 0 && (layout.value?.rest.length ?? 0) === 0)
</script>

<template>
  <div class="flex flex-col gap-3" data-testid="lineage-view">
    <p v-if="state === 'loading'" class="text-sm text-muted" data-testid="lineage-loading">{{ t('lineage.loading') }}</p>
    <UAlert v-else-if="state === 'incomplete'" color="warning" variant="subtle" data-testid="lineage-incomplete" :title="t('lineage.incomplete')" :description="t('lineage.incompleteHint')">
      <template v-if="canConfigure" #actions>
        <UButton size="xs" color="neutral" variant="outline" to="/metamodel/lineage-model" :label="t('lineage.configure')" data-testid="lineage-configure" />
      </template>
    </UAlert>
    <UAlert v-else-if="state === 'gone'" color="neutral" variant="subtle" data-testid="lineage-gone" :description="t('lineage.gone')" />
    <UAlert v-else-if="state === 'failed'" color="error" variant="subtle" data-testid="lineage-failed" :description="t('lineage.failed')" />

    <template v-else-if="result && layout">
      <UAlert v-if="result.cycleDetected" color="warning" variant="subtle" icon="i-lucide-refresh-cw" data-testid="lineage-cycle" :title="t('lineage.cycleDetected')" />
      <UAlert v-if="result.truncated" color="warning" variant="subtle" icon="i-lucide-triangle-alert" data-testid="lineage-truncated" :title="t('lineage.truncated')" />
      <UAlert v-if="layout.rest.length > 0" color="neutral" variant="subtle" icon="i-lucide-list" data-testid="lineage-capped" :title="t('lineage.capped', { count: layout.rest.length })" />
      <p v-if="empty" class="text-sm text-muted" data-testid="lineage-empty">{{ t('lineage.empty') }}</p>
      <LineageGraph v-else-if="layout.nodes.length > 0" :layout="layout" @from="emit('from', $event)" />

      <table v-if="layout.rest.length > 0" class="w-full text-sm" data-testid="lineage-rest">
        <caption class="sr-only">{{ t('lineage.restCaption') }}</caption>
        <thead>
          <tr class="text-start text-muted">
            <th scope="col" class="py-1 text-start">{{ t('lineage.table.name') }}</th>
            <th scope="col" class="py-1 text-start">{{ t('lineage.table.roles') }}</th>
            <th scope="col" class="py-1 text-start">{{ t('lineage.table.depth') }}</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="node in layout.rest" :key="node.id" class="border-t border-default" data-testid="lineage-rest-row">
            <td class="py-1">
              <EntityName
                :entity-id="node.id"
                :name="node.name"
                :lineage="false"
                :extra="[{ label: t('lineage.from'), icon: 'i-lucide-workflow', onSelect: () => emit('from', node.id) }]"
              />
            </td>
            <td class="py-1">{{ node.roles.map((role) => t(`lineage.role.${role}`)).join(', ') }}</td>
            <td class="py-1">{{ node.depth }}</td>
          </tr>
        </tbody>
      </table>
    </template>
  </div>
</template>
