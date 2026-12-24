<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { ENTITY_VIEW_LIMITS, fetchEntityDetails, searchEntities, type EntitySearchPage } from '../../../shared/api/entityDetails'
import { LINEAGE_DIRECTIONS, LINEAGE_LIMITS, type LineageDirection, type LineageResult } from '../api/lineage'
import { fetchLineageModel, type LineageModel } from '../../metamodel/api/lineageModel'
import { fetchMetatypes, type MetatypeDetail } from '../../metamodel/api/metamodel'
import LineageView from '../components/LineageView.vue'
import { backgroundFetch } from '../../../shared/live/backgroundFetch'
import { useLiveView } from '../../../shared/live/useLiveView'
import { useRefreshWhenShown } from '../../../shared/workspace/refresh'

// The data lineage page (SCR-023, UC-08, US-065; design D3 of us-066-lineage-view): the start entity is searched by
// name, the direction, the depth (1 to 100), a filter of at most 50 metatypes and, for a system start, a data object are
// chosen; the choice is kept in the URL, so that the details modal and the canvas menu open the page with a start.

const props = defineProps<{ fetchFn?: typeof fetch }>()
const { t } = useI18n()
const route = useRoute()
const router = useRouter()

const DIRECTIONS = LINEAGE_DIRECTIONS

function intOf(value: unknown): number | undefined {
  const text = Array.isArray(value) ? value[0] : value
  const parsed = typeof text === 'string' && /^\d+$/.test(text) ? Number(text) : undefined
  return parsed
}

const start = ref<number | undefined>(intOf(route.query.start))
const startName = ref('')
const direction = ref<LineageDirection>(DIRECTIONS.includes(route.query.direction as LineageDirection) ? (route.query.direction as LineageDirection) : 'both')
// the number input gives a number; the text of a refused value stays as typed
const depthText = ref<string | number>(String(intOf(route.query.depth) ?? LINEAGE_LIMITS.depthDefault))
const metatypeIds = ref<string[]>(typeof route.query.metatypes === 'string' && route.query.metatypes ? route.query.metatypes.split(',').slice(0, LINEAGE_LIMITS.metatypes) : [])
const dataObjectId = ref<number | undefined>(intOf(route.query.dataObject))
const dataObjectName = ref('')

const metatypes = ref<MetatypeDetail[]>([])
const model = ref<LineageModel>()
const result = ref<LineageResult>()

// the depth: only 1 to 100 is queried, 0 and 101 are refused with a message
const depth = computed(() => {
  const text = String(depthText.value).trim()
  const value = Number(text)
  return /^\d+$/.test(text) && value >= LINEAGE_LIMITS.depthMin && value <= LINEAGE_LIMITS.depthMax ? value : undefined
})
/** the last valid depth, queried while the input is refused */
const queriedDepth = ref(depth.value ?? LINEAGE_LIMITS.depthDefault)
watch(depth, (value) => {
  if (value !== undefined) queriedDepth.value = value
})

// the search of the start
const term = ref('')
const found = ref<EntitySearchPage>()
let searching = 0
async function search(value: string) {
  const current = ++searching
  const outcome = await searchEntities(value, {}, props.fetchFn)
  if (current === searching) found.value = outcome.ok ? outcome.value : undefined
}
watch(term, (value) => {
  if (value.length > ENTITY_VIEW_LIMITS.search) term.value = value.slice(0, ENTITY_VIEW_LIMITS.search)
  else if (value.trim().length > 0) void search(value)
  else found.value = undefined
})

// the data object of a system start
const objectTerm = ref('')
const objects = ref<EntitySearchPage>()
async function searchObjects(value: string) {
  const metatypeId = model.value?.dataObject.metatypeId
  if (!metatypeId) return
  const outcome = await searchEntities(value, { metatypeId }, props.fetchFn)
  objects.value = outcome.ok ? outcome.value : undefined
}
watch(objectTerm, (value) => {
  if (value.length > ENTITY_VIEW_LIMITS.search) objectTerm.value = value.slice(0, ENTITY_VIEW_LIMITS.search)
  else if (value.trim().length > 0) void searchObjects(value)
  else objects.value = undefined
})

const filterRefused = ref(false)
function toggleMetatype(id: string) {
  if (metatypeIds.value.includes(id)) {
    metatypeIds.value = metatypeIds.value.filter((entry) => entry !== id)
    filterRefused.value = false
  } else if (metatypeIds.value.length >= LINEAGE_LIMITS.metatypes) {
    filterRefused.value = true
  } else {
    metatypeIds.value = [...metatypeIds.value, id]
    filterRefused.value = false
  }
}

function chooseStart(id: number, name: string) {
  start.value = id
  startName.value = name
  dataObjectId.value = undefined
  term.value = ''
  found.value = undefined
}

function chooseObject(id: number, name: string) {
  dataObjectId.value = id
  dataObjectName.value = name
  objectTerm.value = ''
  objects.value = undefined
}

function lineageFrom(id: number) {
  const name = result.value?.nodes.find((node) => node.id === id)?.name ?? ''
  chooseStart(id, name)
}

// the URL follows the choice
watch([start, direction, queriedDepth, metatypeIds, dataObjectId], () => {
  const query: Record<string, string> = {}
  if (start.value !== undefined) query.start = String(start.value)
  query.direction = direction.value
  query.depth = String(queriedDepth.value)
  if (metatypeIds.value.length > 0) query.metatypes = metatypeIds.value.join(',')
  if (dataObjectId.value !== undefined) query.dataObject = String(dataObjectId.value)
  void router.replace({ path: '/lineage', query })
})

// a start that the URL names and the menu or the modal changed
watch(
  () => route.query.start,
  (value) => {
    const id = intOf(value)
    if (id !== undefined && id !== start.value) {
      start.value = id
      startName.value = ''
      dataObjectId.value = undefined
    }
  },
)

const dataObjectControl = computed(
  () => start.value !== undefined && result.value !== undefined && model.value?.dataObject.metatypeId != null && result.value.start.metatypeId !== model.value.dataObject.metatypeId,
)
const startLabel = computed(() => startName.value || result.value?.start.name || (start.value !== undefined ? `#${start.value}` : ''))

function loaded(value: LineageResult | undefined) {
  result.value = value
  if (value && start.value === value.start.id) startName.value = value.start.name
}

const view = ref<{ refresh: (current?: () => boolean, fetchFn?: typeof fetch) => Promise<void> }>()
/** The graph, the types and the model again; the choice of start, direction and depth stays (design D8 of us-173-work-area-tabs). */
async function readAgain(current: () => boolean) {
  // the graph first: a start that is gone must show "gone" even when the lists of types and the model fail too
  const graph = view.value?.refresh(current)
  const [types, read] = await Promise.all([fetchMetatypes(props.fetchFn), fetchLineageModel(props.fetchFn)]).catch(() => [undefined, undefined] as const)
  if (current() && types && read) {
    metatypes.value = types.filter((entry) => !entry.isConnection)
    model.value = read
  }
  await graph
}
useRefreshWhenShown(readAgain)

// The graph follows the changes of the entities it shows (US-174, design D9 of us-174-edit-in-properties-panel), also those the person made
// in the properties panel: the position and the expanded levels stay, as after "Refresh". The page of the web portal has no live view.
useLiveView({
  concerns(event) {
    if (result.value === undefined) return false
    if (event.type === 'changes') {
      const shown = new Set([...result.value.nodes.map((node) => node.id), ...result.value.edges.map((edge) => edge.id)])
      return event.all || event.entities.some((entity) => shown.has(entity.id))
    }
    return event.type === 'metamodel_updated' || event.type === 'access_changed'
  },
  async reload() {
    await view.value?.refresh(() => true, backgroundFetch(props.fetchFn))
  },
})

onMounted(async () => {
  try {
    metatypes.value = (await fetchMetatypes(props.fetchFn)).filter((entry) => !entry.isConnection)
  } catch {
    metatypes.value = []
  }
  try {
    model.value = await fetchLineageModel(props.fetchFn)
  } catch {
    model.value = undefined
  }
  if (start.value !== undefined && !startName.value) {
    const details = await fetchEntityDetails(start.value, props.fetchFn)
    if (details.ok) startName.value = details.value.name
  }
})
</script>

<template>
  <div class="flex flex-col gap-4 p-6" data-testid="lineage-page">
    <h1 class="text-xl font-semibold text-highlighted">{{ t('lineage.title') }}</h1>
    <p class="max-w-prose text-sm text-muted">{{ t('lineage.intro') }}</p>

    <form class="grid gap-4 @2xl:grid-cols-2" role="search" :aria-label="t('lineage.controls')" @submit.prevent>
      <UFormField :label="t('lineage.start')" :help="startLabel ? t('lineage.startChosen', { name: startLabel }) : t('lineage.startHelp')">
        <UInput v-model="term" class="w-full" :maxlength="ENTITY_VIEW_LIMITS.search" :placeholder="t('lineage.startPlaceholder')" data-testid="lineage-start-search" />
        <ul v-if="found && found.items.length > 0" class="mt-1 max-h-48 overflow-y-auto rounded-md border border-accented" role="listbox" :aria-label="t('lineage.startResults')" data-testid="lineage-start-results">
          <li v-for="entry in found.items" :key="entry.id" role="option" :aria-selected="entry.id === start">
            <button type="button" class="w-full px-2 py-1 text-start text-sm hover:bg-elevated" data-testid="lineage-start-option" @click="chooseStart(entry.id, entry.name)">
              {{ entry.name }} <span class="text-xs text-muted">({{ entry.metatype.name }})</span>
            </button>
          </li>
        </ul>
        <p v-else-if="found" class="mt-1 text-sm text-muted" data-testid="lineage-start-none">{{ t('lineage.startNone') }}</p>
      </UFormField>

      <fieldset class="flex flex-col gap-1" data-testid="lineage-direction">
        <legend class="text-sm font-medium text-highlighted">{{ t('lineage.direction') }}</legend>
        <div class="flex flex-wrap gap-3">
          <label v-for="option in DIRECTIONS" :key="option" class="flex items-center gap-1 text-sm">
            <input v-model="direction" type="radio" name="lineage-direction" :value="option" :data-testid="`lineage-direction-${option}`" />
            {{ t(`lineage.directions.${option}`) }}
          </label>
        </div>
      </fieldset>

      <UFormField :label="t('lineage.depth')" :error="depth === undefined ? t('lineage.depthRefused', { min: LINEAGE_LIMITS.depthMin, max: LINEAGE_LIMITS.depthMax }) : undefined">
        <UInput :model-value="String(depthText)" type="number" :min="LINEAGE_LIMITS.depthMin" :max="LINEAGE_LIMITS.depthMax" class="w-32" data-testid="lineage-depth" @update:model-value="(value: string | number | undefined) => (depthText = String(value ?? ''))" />
      </UFormField>

      <fieldset v-if="metatypes.length > 0" class="flex flex-col gap-1" data-testid="lineage-filter">
        <legend class="text-sm font-medium text-highlighted">{{ t('lineage.filter') }}</legend>
        <div class="flex max-h-32 flex-wrap gap-x-4 gap-y-1 overflow-y-auto">
          <label v-for="entry in metatypes" :key="entry.id" class="flex items-center gap-1 text-sm">
            <input type="checkbox" :checked="metatypeIds.includes(entry.id)" :data-testid="`lineage-filter-${entry.id}`" @change="toggleMetatype(entry.id)" />
            {{ entry.name }}
          </label>
        </div>
        <p v-if="filterRefused" class="text-xs text-error" role="alert" data-testid="lineage-filter-refused">{{ t('lineage.filterRefused', { max: LINEAGE_LIMITS.metatypes }) }}</p>
      </fieldset>

      <UFormField v-if="dataObjectControl" :label="t('lineage.dataObject')" :help="dataObjectId !== undefined ? t('lineage.startChosen', { name: dataObjectName || `#${dataObjectId}` }) : t('lineage.dataObjectHelp')">
        <UInput v-model="objectTerm" class="w-full" :maxlength="ENTITY_VIEW_LIMITS.search" data-testid="lineage-object-search" />
        <ul v-if="objects && objects.items.length > 0" class="mt-1 max-h-40 overflow-y-auto rounded-md border border-accented" role="listbox" :aria-label="t('lineage.dataObject')">
          <li v-for="entry in objects.items" :key="entry.id" role="option" :aria-selected="entry.id === dataObjectId">
            <button type="button" class="w-full px-2 py-1 text-start text-sm hover:bg-elevated" data-testid="lineage-object-option" @click="chooseObject(entry.id, entry.name)">{{ entry.name }}</button>
          </li>
        </ul>
        <UButton v-if="dataObjectId !== undefined" size="xs" color="neutral" variant="ghost" :label="t('lineage.dataObjectClear')" data-testid="lineage-object-clear" @click="dataObjectId = undefined" />
      </UFormField>
    </form>

    <p v-if="start === undefined" class="text-sm text-muted" data-testid="lineage-pick">{{ t('lineage.pick') }}</p>
    <LineageView
      v-else
      ref="view"
      :start="start"
      :direction="direction"
      :depth="queriedDepth"
      :metatype-ids="metatypeIds"
      :data-object-id="dataObjectControl ? dataObjectId : undefined"
      :fetch-fn="props.fetchFn"
      @loaded="loaded"
      @from="lineageFrom"
    />
  </div>
</template>
