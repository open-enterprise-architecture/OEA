<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { queryLineage, type LineageDirection, type LineageLoader, type LineageResult } from '../api/lineage'
import { session } from '../../../shared/state/session'
import EntityName from '../../../shared/components/EntityName.vue'
import LineageGraph from './LineageGraph.vue'
import { layoutLineage, type Layout } from '../state/lineageLayout'

// The lineage of one start (SCR-023, and the tab "Lineage" of the details modal; design D3 of us-066-lineage-view): the
// query, the notices (truncated, cycle, empty, incomplete model, start gone), the graph and the table of the nodes
// beyond the 500 drawn. The tab "Lineage" of the portal view (SCR-051; design D4 of us-071-portal-entity-lineage-history)
// passes a `loader` over the portal operation and `portal`: a node is then no button but its name is the link to the portal
// view, and the "Configure" link of the incomplete-model notice is left out.

const props = defineProps<{
  start: number
  direction: LineageDirection
  depth: number
  metatypeIds?: string[]
  dataObjectId?: number
  loader?: LineageLoader
  portal?: boolean
  fetchFn?: typeof fetch
}>()
const emit = defineEmits<{ from: [id: number]; loaded: [result: LineageResult | undefined] }>()
const { t } = useI18n()

const state = ref<'loading' | 'ready' | 'incomplete' | 'gone' | 'failed'>('loading')
const result = ref<LineageResult>()
const layout = ref<Layout>()
let generation = 0

const canConfigure = computed(() => !props.portal && (session.me?.permissions ?? []).some((entry) => entry.permission === 'metamodel:write'))

const texts = computed(() => ({
  more: (count: number) => t('lineage.moreCarried', { count }),
  moreOrMore: (count: number) => t('lineage.moreCarriedOrMore', { count }),
  restricted: t('lineage.restricted'),
}))

async function load() {
  const current = ++generation
  state.value = 'loading'
  const outcome = props.loader
    ? await props.loader(props.start, props.direction, props.depth)
    : await queryLineage(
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

/**
 * Asks the same question again and replaces the graph only when the answer differs, so that pan and zoom of an unchanged
 * graph stay (design D8 of us-173-work-area-tabs). A failure keeps what is shown.
 */
async function refresh(current: () => boolean = () => true, fetchFn?: typeof fetch) {
  if (state.value !== 'ready' || props.loader) return
  // an answer for another start, direction or depth than the one shown now is dropped
  const asked = JSON.stringify([props.start, props.direction, props.depth, props.metatypeIds, props.dataObjectId])
  const same = () => current() && asked === JSON.stringify([props.start, props.direction, props.depth, props.metatypeIds, props.dataObjectId])
  const outcome = await queryLineage(
    {
      startEntityId: props.start,
      direction: props.direction,
      maxDepth: props.depth,
      ...(props.metatypeIds && props.metatypeIds.length > 0 ? { metatypeIds: props.metatypeIds } : {}),
      ...(props.dataObjectId !== undefined ? { dataObjectId: props.dataObjectId } : {}),
    },
    fetchFn ?? props.fetchFn,
  )
  if (!same()) return
  if (outcome.ok) {
    if (JSON.stringify(outcome.value) === JSON.stringify(result.value)) return
    result.value = outcome.value
    layout.value = layoutLineage(outcome.value, texts.value)
    emit('loaded', outcome.value)
  } else if (outcome.rejection.status === 404) {
    result.value = undefined
    layout.value = undefined
    state.value = 'gone'
    emit('loaded', undefined)
  }
}
defineExpose({ refresh })

watch(() => [props.start, props.direction, props.depth, props.metatypeIds?.join(','), props.dataObjectId], load, { immediate: true })

const empty = computed(() => state.value === 'ready' && (layout.value?.nodes.length ?? 0) === 0 && (layout.value?.rest.length ?? 0) === 0)
</script>

<template>
  <div class="flex flex-col gap-3" data-testid="lineage-view">
    <p v-if="state === 'loading'" class="text-sm text-muted" data-testid="lineage-loading">{{ t('lineage.loading') }}</p>
    <UAlert v-else-if="state === 'incomplete'" color="warning" variant="subtle" data-testid="lineage-incomplete" :title="portal ? t('lineage.notConfigured') : t('lineage.incomplete')" :description="portal ? undefined : t('lineage.incompleteHint')">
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
      <LineageGraph v-else-if="layout.nodes.length > 0" :layout="layout" :portal="portal" @from="emit('from', $event)" />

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
