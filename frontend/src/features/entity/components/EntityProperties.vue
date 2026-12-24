<script setup lang="ts">
import { computed, provide, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import {
  fetchEntityDetails,
  fetchSolutionEntityDetails,
  type EntityDetails,
  type SolutionEntityDetails,
} from '../../../shared/api/entityDetails'
import EntityName, { SELECT_ON_CLICK } from '../../../shared/components/EntityName.vue'
import ImportedBadge from '../../../shared/components/ImportedBadge.vue'
import PropertyValueText from '../../../shared/components/PropertyValueText.vue'
import { backgroundFetch } from '../../../shared/live/backgroundFetch'
import { changedKeys, useLiveHighlight } from '../../../shared/live/highlight'
import LiveStatus from '../../../shared/live/LiveStatus.vue'
import { useLiveView } from '../../../shared/live/useLiveView'
import { useEntityDetails } from '../../../shared/state/entityDetails'
import { historyTarget, selectionKey, type EntitySelection } from '../../../shared/state/selection'

// The properties of the selected entity, read-only (US-170 AC2, design D5 of us-170-main-window): name, metatype, version,
// lifecycle in a solution, description, values, the missing mandatory values, and "Restricted" for a value the reader may not
// read. It reads like the details modal (`getEntityDetails`, `getSolutionEntityDetails`), so visibility and audit are the
// same; a deleted entity shows as the modal shows it. A collapsed or closed panel (`visible` false) reads nothing, and expanding
// it reads the selection. Showing an entity here is not having it open: the panel joins no presence.
const props = defineProps<{ subject: EntitySelection; visible: boolean; fetchFn?: typeof fetch }>()
const { t } = useI18n()
const router = useRouter()
const { open: showDetails } = useEntityDetails()
// a click on a name in the panel keeps its content; a double click or Enter opens the history
provide(SELECT_ON_CLICK, false)

type Loaded = EntityDetails & Partial<Pick<SolutionEntityDetails, 'lifecycle' | 'changedBy' | 'deltaId'>>

const details = ref<Loaded>()
const state = ref<'idle' | 'loading' | 'ready' | 'failed' | 'gone'>('idle')
let generation = 0
/** the subject the content belongs to; it is read again only when the subject changes or the panel becomes visible */
let loadedKey: string | undefined

const key = computed(() => selectionKey(props.subject)!)
const solution = computed(() => props.subject.solution)
const proposed = computed(() => props.subject.deltaId !== undefined && props.subject.entityId === undefined)
const highlight = useLiveHighlight()

function read(fetchFn?: typeof fetch) {
  const subject = props.subject
  if (subject.solution) return fetchSolutionEntityDetails(subject.solution.id, subject, fetchFn)
  if (subject.entityId !== undefined) return fetchEntityDetails(subject.entityId, fetchFn)
  return undefined
}

function show(value: unknown): Loaded {
  const loaded = value as Partial<SolutionEntityDetails> & EntityDetails
  return { ...loaded, deleted: loaded.deleted ?? false, deletedAt: loaded.deletedAt ?? null } as Loaded
}

async function load() {
  const current = ++generation
  loadedKey = key.value
  // a new selection replaces the old content at once
  details.value = undefined
  state.value = 'loading'
  const answer = read(props.fetchFn)
  const outcome = answer ? await answer : undefined
  // the answer of an earlier read is dropped
  if (current !== generation) return
  if (!outcome) state.value = 'gone'
  else if (outcome.ok) {
    details.value = show(outcome.value)
    state.value = 'ready'
  } else state.value = outcome.rejection.status === 404 ? 'gone' : 'failed'
}

watch(
  [key, () => props.visible],
  ([, visible]) => {
    if (!visible) return
    if (loadedKey !== key.value) void load()
  },
  { immediate: true },
)
// a selection made while the panel was hidden is not read; its old content must not show on expanding
watch(key, () => {
  if (!props.visible) {
    generation += 1
    details.value = undefined
    state.value = 'idle'
    loadedKey = undefined
  }
})

function fingerprints(value: Loaded | undefined): Map<string, string> {
  const map = new Map<string, string>()
  if (value) {
    map.set('name', value.name)
    map.set('description', value.description)
    map.set('version', String(value.version))
    for (const property of value.properties) map.set(`property:${property.propertyName}`, JSON.stringify(property))
  }
  return map
}

useLiveView({
  concerns(event) {
    const id = props.subject.entityId
    // a hidden panel remembers the hint and reads when it shows; nothing read yet means the first read is still to come
    if (loadedKey !== key.value) return false
    // a proposed entity has no ID: it changes with its solution (US-177)
    if (proposed.value) return event.type === 'changes' && solution.value !== undefined && (event.all || event.solutions.includes(solution.value.id))
    if (id === undefined) return false
    if (event.type === 'changes') {
      return event.all || event.entities.some((entity) => entity.id === id) || (solution.value !== undefined && event.solutions.includes(solution.value.id))
    }
    return event.type === 'metamodel_updated' || event.type === 'access_changed'
  },
  busy: () => !props.visible,
  async reload() {
    const current = generation
    const answer = read(backgroundFetch(props.fetchFn))
    const outcome = answer ? await answer : undefined
    if (current !== generation) return 1
    if (!outcome || (!outcome.ok && outcome.rejection.status === 404)) {
      details.value = undefined
      state.value = 'gone'
      return 1
    }
    if (!outcome.ok) throw new Error('background read failed')
    const before = fingerprints(details.value)
    details.value = show(outcome.value)
    state.value = 'ready'
    const changed = changedKeys(before, fingerprints(details.value))
    highlight.mark(changed)
    if (changed.length > 0) highlight.announce(t('live.updatedFields', { count: changed.length }, changed.length))
    return 1
  },
})

const heading = computed(() => (solution.value ? t('mainWindow.properties.stateIn', { name: solution.value.name }) : t('mainWindow.properties.currentState')))
const lifecycleLabel = computed(() => (details.value?.lifecycle ? t(`entityDetails.lifecycle.${details.value.lifecycle}`) : ''))
const canOpenHistory = computed(() => historyTarget(props.subject, '/') !== undefined)

function openHistory() {
  const target = historyTarget(props.subject, router.currentRoute.value.fullPath)
  if (target) void router.push(target)
}

function details_() {
  showDetails(
    { entityId: props.subject.entityId, deltaId: props.subject.deltaId, name: props.subject.name, connection: props.subject.connection },
    { ...(solution.value ? { solution: solution.value } : {}) },
  )
}
</script>

<template>
  <section class="flex flex-col gap-3 text-sm" data-testid="entity-properties" :aria-label="heading" :aria-busy="state === 'loading'">
    <div class="flex flex-col gap-1">
      <p class="text-xs font-medium text-muted" data-testid="properties-heading">{{ heading }}</p>
      <h3 class="break-words text-base font-semibold text-highlighted" data-testid="properties-name">
        <EntityName :entity-id="subject.entityId" :delta-id="subject.deltaId" :name="details?.name ?? subject.name" :connection="subject.connection" :solution="solution" :lineage="false" />
      </h3>
    </div>
    <div class="flex flex-wrap gap-2">
      <UButton v-if="canOpenHistory" data-testid="properties-history" size="xs" color="neutral" variant="outline" icon="i-lucide-history" :label="t('entityDetails.tabs.history')" @click="openHistory" />
      <UButton data-testid="properties-details" size="xs" color="neutral" variant="outline" icon="i-lucide-info" :label="t('entityDetails.show')" @click="details_" />
    </div>

    <LiveStatus :announcement="highlight.announcement.value" />
    <p v-if="state === 'loading'" class="text-muted" data-testid="properties-loading">{{ t('entityDetails.loading') }}</p>
    <UAlert v-else-if="state === 'failed'" color="error" variant="subtle" data-testid="properties-failed" :description="t('entityDetails.failed')" />
    <UAlert v-else-if="state === 'gone'" color="neutral" variant="subtle" data-testid="properties-gone" :description="t('entityDetails.gone')" />

    <template v-else-if="details">
      <UAlert v-if="details.deleted" color="warning" variant="subtle" icon="i-lucide-trash-2" data-testid="properties-deleted" :title="t('entityDetails.deleted', { time: details.deletedAt ? new Date(details.deletedAt).toLocaleString() : '' })" />
      <div class="flex flex-wrap items-center gap-2">
        <UBadge v-if="lifecycleLabel && details.lifecycle !== 'active'" color="neutral" variant="outline" data-testid="properties-lifecycle" :label="lifecycleLabel" />
        <ImportedBadge :source-package="details.sourcePackage" />
      </div>
      <p v-if="details.missingMandatory.length > 0" class="flex items-center gap-1 text-warning" data-testid="properties-incomplete">
        <UIcon name="i-lucide-triangle-alert" class="size-4 shrink-0" />
        {{ t('entityDetails.incomplete', { properties: details.missingMandatory.join(', ') }) }}
      </p>
      <p v-if="proposed" class="text-muted" data-testid="properties-proposed">{{ t('entityDetails.proposed', { name: details.changedBy?.name ?? solution?.name ?? '' }) }}</p>
      <dl class="grid grid-cols-[max-content_1fr] gap-x-4 gap-y-2">
        <dt class="text-muted">{{ t('entityDetails.metatype') }}</dt>
        <dd data-testid="properties-metatype">{{ details.metatype.name }}</dd>
        <dt class="text-muted">{{ t('entityDetails.version') }}</dt>
        <dd data-testid="properties-version" :class="{ 'oea-live-changed': highlight.isMarked('version') }">{{ details.version }}</dd>
        <dt class="text-muted">{{ t('entityDetails.descriptionLabel') }}</dt>
        <dd data-testid="properties-description" :class="{ 'oea-live-changed': highlight.isMarked('description') }">{{ details.description || t('diagrams.details.noValue') }}</dd>
        <template v-if="details.source && details.target">
          <dt class="text-muted">{{ t('entityDetails.source') }}</dt>
          <dd><EntityName :entity-id="details.source.id" :name="details.source.name" :solution="solution" :lineage="false" /></dd>
          <dt class="text-muted">{{ t('entityDetails.target') }}</dt>
          <dd><EntityName :entity-id="details.target.id" :name="details.target.name" :solution="solution" :lineage="false" /></dd>
        </template>
        <template v-for="value in details.properties" :key="value.propertyDefId">
          <dt class="text-muted">{{ value.label ?? value.propertyName }}</dt>
          <dd :data-testid="`properties-value-${value.propertyName}`" :class="{ 'oea-live-changed': highlight.isMarked(`property:${value.propertyName}`) }"><PropertyValueText :value="value" /></dd>
        </template>
      </dl>
    </template>
  </section>
</template>
