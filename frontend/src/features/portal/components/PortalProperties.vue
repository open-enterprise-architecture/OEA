<script setup lang="ts">
import { computed, provide, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import { label, labelKeys } from '../../../i18n/labels'
import type { CatalogSummary } from '../../catalog/api/catalogs'
import type { DashboardSummary } from '../../dashboard/api/dashboards'
import type { EntityDetails } from '../../../shared/api/entityDetails'
import { RequestRejected } from '../../../shared/api/problem'
import EntityName, { ENTITY_DETAILS_ENABLED, PORTAL_ENTITY_LINK, SELECT_ON_CLICK } from '../../../shared/components/EntityName.vue'
import PropertyValueText from '../../../shared/components/PropertyValueText.vue'
import { backgroundFetch } from '../../../shared/live/backgroundFetch'
import { RetryLater, useLiveView } from '../../../shared/live/useLiveView'
import type { EntitySelection, ObjectSelection } from '../../../shared/state/selection'
import { fetchPortalCatalogs, fetchPortalDashboards, fetchPortalDiagramView, fetchPortalEntity, type PortalDiagramSummary } from '../api/portal'

// The properties panel of the portal (US-175, design D6 of us-175-portal-frame): the selected entity, catalog or dashboard as the portal
// returns it, with "Open", and without an input or an action that changes data. A value the reader may not read shows as "Restricted";
// an object that is gone, or of a kind the portal does not know (a diagram, a delta of a solution left from before the access changed), says
// so and reads nothing. A collapsed panel reads nothing, and a late answer for a former selection is dropped.

const props = defineProps<{ subject: EntitySelection | ObjectSelection; visible: boolean; fetchFn?: typeof fetch }>()
const { t } = useI18n()
const router = useRouter()
// a click on a name in the panel keeps its content; a double click or Enter opens its portal view
provide(SELECT_ON_CLICK, false)
provide(ENTITY_DETAILS_ENABLED, false)
provide(PORTAL_ENTITY_LINK, true)

type Kind = 'entity' | 'catalog' | 'diagram' | 'dashboard' | 'unknown'
const kind = computed<Kind>(() => {
  const subject = props.subject
  if (subject.kind === 'entity') return subject.entityId !== undefined && subject.deltaId === undefined ? 'entity' : 'unknown'
  return ['catalog', 'diagram', 'dashboard'].includes(subject.kind) ? subject.kind : 'unknown'
})
const objectId = computed(() => (props.subject.kind === 'entity' ? String(props.subject.entityId) : (props.subject as ObjectSelection).id))
const route = computed(() => {
  if (kind.value === 'entity') return `/portal/entities/${objectId.value}`
  if (kind.value === 'catalog') return `/portal/catalogs/${encodeURIComponent(objectId.value)}`
  if (kind.value === 'diagram') return `/portal/diagrams/${encodeURIComponent(objectId.value)}`
  return `/portal/dashboards/${encodeURIComponent(objectId.value)}`
})

const state = ref<'idle' | 'loading' | 'ready' | 'failed' | 'gone'>('idle')
const entity = ref<EntityDetails>()
const catalog = ref<CatalogSummary>()
const diagram = ref<PortalDiagramSummary>()
const dashboard = ref<DashboardSummary>()
let generation = 0

/** Reads the subject once; `undefined` when it is gone. */
async function read(fetchFn?: typeof fetch): Promise<'found' | 'gone'> {
  const id = objectId.value
  if (kind.value === 'entity') {
    const outcome = await fetchPortalEntity(Number(id), fetchFn)
    if (!outcome.ok) {
      if (outcome.rejection.status === 404) return 'gone'
      throw new RequestRejected(outcome.rejection)
    }
    entity.value = outcome.value
    return 'found'
  }
  if (kind.value === 'catalog') {
    catalog.value = (await fetchPortalCatalogs(fetchFn)).find((entry) => entry.id === id)
    return catalog.value ? 'found' : 'gone'
  }
  if (kind.value === 'diagram') {
    const view = await fetchPortalDiagramView(id, fetchFn)
    diagram.value = view && { id: view.diagram.id, name: view.diagram.name, description: view.diagram.description, viewpointName: view.viewpoint.name }
    return diagram.value ? 'found' : 'gone'
  }
  dashboard.value = (await fetchPortalDashboards(fetchFn)).find((entry) => entry.id === id)
  return dashboard.value ? 'found' : 'gone'
}

async function load() {
  const current = ++generation
  entity.value = catalog.value = diagram.value = dashboard.value = undefined
  if (kind.value === 'unknown') {
    state.value = 'gone'
    return
  }
  state.value = 'loading'
  try {
    const found = await read(props.fetchFn)
    if (current !== generation) return
    state.value = found === 'found' ? 'ready' : 'gone'
  } catch {
    if (current === generation) state.value = 'failed'
  }
}

let loaded = false
watch(
  () => props.visible,
  (visible) => {
    // a collapsed panel reads nothing; expanding it reads what is selected
    if (!visible) {
      generation += 1
      loaded = false
      entity.value = catalog.value = diagram.value = dashboard.value = undefined
      state.value = 'idle'
      return
    }
    if (!loaded) {
      loaded = true
      void load()
    }
  },
  { immediate: true },
)

useLiveView({
  concerns(event) {
    if (state.value !== 'ready' || !props.visible) return false
    if (event.type === 'changes') {
      if (event.all) return true
      if (kind.value === 'entity') return event.entities.some((entry) => String(entry.id) === objectId.value)
      if (kind.value === 'catalog') return event.catalogs.includes(objectId.value)
      // a changed diagram names no ID here; its page reads it again
      return kind.value === 'dashboard' && event.dashboards.includes(objectId.value)
    }
    return event.type === 'metamodel_updated' || event.type === 'access_changed'
  },
  busy: () => !props.visible,
  async reload() {
    const current = generation
    try {
      const found = await read(backgroundFetch(props.fetchFn))
      if (current !== generation) return 1
      if (found === 'gone') state.value = 'gone'
    } catch (error) {
      if (error instanceof RequestRejected && error.rejection.status === 429) throw new RetryLater((error.rejection.retryAfterSeconds ?? 30) * 1000)
      throw error
    }
    return 1
  },
})

const name = computed(() => entity.value?.name ?? catalog.value?.name ?? diagram.value?.name ?? dashboard.value?.name ?? props.subject.name)
const description = computed(() => (kind.value === 'entity' ? entity.value?.description : (diagram.value ?? dashboard.value)?.description) ?? '')

function open() {
  void router.push(route.value)
}
</script>

<template>
  <section class="flex min-h-full flex-col gap-3 text-sm outline-none" data-testid="portal-properties" :aria-label="t('mainWindow.properties.title')" :aria-busy="state === 'loading'">
    <div class="flex flex-col gap-1">
      <p v-if="kind !== 'unknown'" class="text-xs font-medium text-muted" data-testid="portal-properties-kind">{{ t(`portal.properties.kind.${kind}`) }}</p>
      <h3 class="break-words text-base font-semibold text-highlighted" data-testid="portal-properties-name">{{ name }}</h3>
    </div>
    <p v-if="state === 'loading'" class="text-muted" data-testid="portal-properties-loading">{{ t('mainWindow.properties.loading') }}</p>
    <UAlert v-else-if="state === 'failed'" color="error" variant="subtle" data-testid="portal-properties-failed" :description="t('mainWindow.properties.failed')" />
    <UAlert v-else-if="state === 'gone'" color="neutral" variant="subtle" data-testid="portal-properties-gone" :description="t('mainWindow.properties.notAvailable')" />
    <template v-else-if="state === 'ready'">
      <div class="flex flex-col items-start gap-1">
        <UButton data-testid="portal-properties-open" size="xs" color="neutral" variant="outline" icon="i-lucide-external-link" :label="t('mainWindow.properties.openObject')" @click="open" />
        <p v-if="kind === 'entity'" class="text-xs text-muted" data-testid="portal-properties-hint">{{ t('portal.properties.doubleClick') }}</p>
      </div>
      <dl v-if="entity" class="grid grid-cols-[max-content_1fr] gap-x-4 gap-y-2" data-testid="portal-properties-entity">
        <dt class="text-muted">{{ t('entityDetails.metatype') }}</dt>
        <dd data-testid="portal-properties-metatype">{{ label(labelKeys.metatype(entity.metatype.id), entity.metatype.name) }}</dd>
        <dt class="text-muted">{{ t('entityDetails.version') }}</dt>
        <dd data-testid="portal-properties-version">{{ entity.version }}</dd>
        <template v-if="entity.source && entity.target">
          <dt class="text-muted">{{ t('entityDetails.source') }}</dt>
          <dd><EntityName :entity-id="entity.source.id" :name="entity.source.name" /></dd>
          <dt class="text-muted">{{ t('entityDetails.target') }}</dt>
          <dd><EntityName :entity-id="entity.target.id" :name="entity.target.name" /></dd>
        </template>
        <dt class="text-muted">{{ t('entityDetails.descriptionLabel') }}</dt>
        <dd data-testid="portal-properties-description">{{ description || t('diagrams.details.noValue') }}</dd>
        <template v-for="value in entity.properties" :key="value.propertyDefId">
          <dt class="text-muted">{{ value.label ?? value.propertyName }}</dt>
          <dd :data-testid="`portal-properties-value-${value.propertyName}`"><PropertyValueText :value="value" /></dd>
        </template>
      </dl>
      <dl v-else-if="catalog" class="grid grid-cols-[max-content_1fr] gap-x-4 gap-y-2" data-testid="portal-properties-catalog">
        <dt class="text-muted">{{ t('portal.properties.primaryType') }}</dt>
        <dd data-testid="portal-properties-primary">{{ label(labelKeys.metatype(catalog.primaryMetatypeId), catalog.primaryMetatypeName) }}</dd>
      </dl>
      <dl v-else-if="diagram" class="grid grid-cols-[max-content_1fr] gap-x-4 gap-y-2" data-testid="portal-properties-diagram">
        <dt class="text-muted">{{ t('mainWindow.properties.description') }}</dt>
        <dd data-testid="portal-properties-description">{{ description || t('mainWindow.properties.noDescription') }}</dd>
        <dt class="text-muted">{{ t('mainWindow.properties.viewpoint') }}</dt>
        <dd data-testid="portal-properties-viewpoint">{{ diagram.viewpointName }}</dd>
      </dl>
      <dl v-else-if="dashboard" class="grid grid-cols-[max-content_1fr] gap-x-4 gap-y-2" data-testid="portal-properties-dashboard">
        <dt class="text-muted">{{ t('mainWindow.properties.description') }}</dt>
        <dd data-testid="portal-properties-description">{{ description || t('mainWindow.properties.noDescription') }}</dd>
        <template v-if="dashboard.scope === 'personal'">
          <dt class="text-muted">{{ t('mainWindow.properties.scope') }}</dt>
          <dd data-testid="portal-properties-personal">{{ t('portal.explorer.personal') }}</dd>
        </template>
      </dl>
    </template>
  </section>
</template>
