<script setup lang="ts">
import { computed, onMounted, provide, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import {
  type EntityConnection,
  type EntityConnectionCount,
  type EntityDetails,
} from '../../../shared/api/entityDetails'
import { rateLimitMessage } from '../../../shared/api/problem'
import EntityName, { ENTITY_DETAILS_ENABLED, PORTAL_ENTITY_LINK } from '../../../shared/components/EntityName.vue'
import PropertyValueText from '../../../shared/components/PropertyValueText.vue'
import ContinuumNotices from '../../../shared/components/ContinuumNotices.vue'
import ImportedBadge from '../../../shared/components/ImportedBadge.vue'
import { useEntityDetails } from '../../../shared/state/entityDetails'
import { refreshSession, session } from '../../../shared/state/session'
import { label, labelKeys } from '../../../i18n/labels'
import { fetchPortalEntity, fetchPortalEntityDocuments, listPortalEntityConnections } from '../api/portal'
import { currentLanguage } from '../../../i18n'
import type { EntityDocumentSummary } from '../../documentation/api/entityDocumentation'
import PortalDocumentation from '../components/PortalDocumentation.vue'
import PortalHistory from '../components/PortalHistory.vue'
import PortalLineage from '../components/PortalLineage.vue'
import { backgroundFetch } from '../../../shared/live/backgroundFetch'
import { changedKeys, useLiveHighlight } from '../../../shared/live/highlight'
import LiveStatus from '../../../shared/live/LiveStatus.vue'
import { usePresence } from '../../../shared/presence/usePresence'
import PresenceParticipants from '../../../shared/presence/PresenceParticipants.vue'
import { readAgain } from '../../../shared/live/readAgain'
import { useLiveView } from '../../../shared/live/useLiveView'
import { usePageTitle } from '../../../shared/workspace/pageTitle'

// One entity read-only in the portal (SCR-051, design D3 of us-071-portal-entity-view): the header with name, type, version
// and last change, and the tabs "Overview" (description and the values the reader may read) and "Connections" (per
// connection type and direction), and, when the entity has documents, "Documentation" (us-071-portal-entity-documentation), and
// "History" and, for an element, "Lineage" (us-071-portal-entity-lineage-history). No action changes data. The tabs are a list that later changes add to; the selected one is kept in the URL (`tab`). Names of
// other entities are links to their portal views.
const props = defineProps<{ id: string; fetchFn?: typeof fetch }>()
// the portal has no "Show details"; its entity names are links to the portal view (design D3)
provide(ENTITY_DETAILS_ENABLED, false)
provide(PORTAL_ENTITY_LINK, true)
const route = useRoute()
const router = useRouter()
const { t, locale } = useI18n()
const { open } = useEntityDetails()

const details = ref<EntityDetails>()
// the tab is named after the entity (US-173, design D3)
usePageTitle(() => details.value?.name)
const state = ref<'loading' | 'loaded' | 'not-found' | 'failed'>('loading')
const failure = ref<string>()
/** the documents of the entity; the tab "Documentation" exists only when there is one (never for a connection) */
const documents = ref<EntityDocumentSummary[]>([])
let generation = 0

const entityId = computed(() => (/^[1-9]\d*$/.test(props.id) && Number.isSafeInteger(Number(props.id)) ? Number(props.id) : undefined))
// the others on the object (US-168); a view without a connection shows nothing
const presence = usePresence({ path: () => (entityId.value === undefined ? undefined : `/entities/${entityId.value}/presence`) })
const canOpenInApp = computed(() => session.me?.permissions.some((entry) => entry.permission === 'entity:read') ?? false)
const changedAt = computed(() =>
  details.value ? new Intl.DateTimeFormat(locale.value, { dateStyle: 'medium' }).format(new Date(details.value.changedAt)) : '',
)
/** The values the reader may read; a redacted value is not shown. */
const values = computed(() => (details.value?.properties ?? []).filter((value) => !value.redacted))

async function load() {
  const current = ++generation
  state.value = 'loading'
  failure.value = undefined
  details.value = undefined
  documents.value = []
  groups.clear()
  await refreshSession(props.fetchFn)
  if (entityId.value === undefined) {
    state.value = 'not-found'
    return
  }
  try {
    const outcome = await fetchPortalEntity(entityId.value, props.fetchFn)
    if (current !== generation) return
    if (outcome.ok) {
      details.value = outcome.value
      documents.value = outcome.value.connection ? [] : await loadDocuments(outcome.value.id)
      if (current !== generation) return
      state.value = 'loaded'
      if (tab.value === 'connections') void loadGroups()
    } else if (outcome.rejection.status === 404) {
      state.value = 'not-found'
    } else {
      failure.value = rateLimitMessage(outcome.rejection)
      state.value = 'failed'
    }
  } catch {
    if (current === generation) state.value = 'failed'
  }
}
/** The documents of the entity; a failed read leaves the tab out, as an entity without documents. */
async function loadDocuments(id: number): Promise<EntityDocumentSummary[]> {
  try {
    const outcome = await fetchPortalEntityDocuments(id, currentLanguage(), props.fetchFn)
    return outcome.ok ? outcome.value.documents : []
  } catch {
    return []
  }
}
onMounted(load)
watch(() => props.id, load)

// ── the tabs: a list the later changes add to ──
const HISTORY_PARAMETERS = ['from', 'to', 'actor', 'version']
const LINEAGE_PARAMETERS = ['direction', 'depth']
const tabs = computed(() => [
  { label: t('entityDetails.tabs.overview'), value: 'overview' },
  { label: t('entityDetails.tabs.connections'), value: 'connections' },
  ...(documents.value.length > 0 ? [{ label: t('entityDetails.tabs.documentation'), value: 'documentation' }] : []),
  { label: t('entityDetails.tabs.history'), value: 'history' },
  ...(details.value && !details.value.connection ? [{ label: t('entityDetails.tabs.lineage'), value: 'lineage' }] : []),
])
const tab = computed<string>({
  get: () => {
    const requested = route.query.tab
    return typeof requested === 'string' && tabs.value.some((item) => item.value === requested) ? requested : 'overview'
  },
  set: (value) => {
    const query = { ...route.query }
    if (value === 'overview') delete query.tab
    else query.tab = value
    // the document and the chapter belong to the tab "Documentation", the filters and the version to "History", the direction and the depth to "Lineage"
    if (value !== 'documentation') {
      delete query.document
      delete query.chapter
    }
    if (value !== 'history') {
      for (const key of HISTORY_PARAMETERS) delete query[key]
    }
    if (value !== 'lineage') {
      for (const key of LINEAGE_PARAMETERS) delete query[key]
    }
    void router.replace({ query })
  },
})
watch(tab, (value) => {
  if (value === 'connections' && state.value === 'loaded') void loadGroups()
})

// ── the connections, one group per connection type and direction ──
interface Group {
  loading: boolean
  items: EntityConnection[]
  next?: string | null
  page: number
  loaded: boolean
  failed: boolean
}
const groups = reactive(new Map<string, Group>())

function groupKey(count: EntityConnectionCount): string {
  return `${count.metatype.id}|${count.direction}`
}

function groupOf(count: EntityConnectionCount): Group {
  const key = groupKey(count)
  if (!groups.has(key)) groups.set(key, { loading: false, items: [], page: 0, loaded: false, failed: false })
  return groups.get(key)!
}

/** Loads the first page of every group that has none yet. */
async function loadGroups() {
  await Promise.all((details.value?.connectionCounts ?? []).filter((count) => !groupOf(count).loaded).map((count) => more(count)))
}

async function more(count: EntityConnectionCount) {
  const group = groupOf(count)
  const id = details.value?.id
  if (id === undefined || group.loading) return
  const current = generation
  group.loading = true
  try {
    const outcome = await listPortalEntityConnections(
      id,
      count.metatype.id,
      count.direction,
      { page: group.loaded ? group.page + 1 : 0, cursor: group.next },
      props.fetchFn,
    )
    if (current !== generation) return
    if (outcome.ok) {
      group.items = [...group.items, ...outcome.value.items]
      group.next = outcome.value.nextCursor
      group.page = outcome.value.page.page
      group.loaded = true
      group.failed = false
    } else {
      group.failed = true
    }
  } catch {
    if (current === generation) group.failed = true
  } finally {
    group.loading = false
  }
}

// ---- live update (US-167, design D3, D7 and D8): the entity, its connections and its documents
const highlight = useLiveHighlight()
// the documents the tab shows; a change of it shows the document again
const documentsKey = ref(0)

function fingerprints(value: EntityDetails | undefined): Map<string, string> {
  const map = new Map<string, string>()
  if (value) {
    map.set('name', value.name)
    map.set('description', value.description)
    map.set('version', String(value.version))
    for (const property of value.properties) {
      map.set(`property:${property.propertyName}`, JSON.stringify(property))
    }
  }
  return map
}

useLiveView({
  concerns(event) {
    const id = details.value?.id
    if (state.value !== 'loaded' || id === undefined) return false
    if (event.type === 'changes') return event.all || event.entities.some((entity) => entity.id === id)
    return event.type === 'metamodel_updated' || event.type === 'access_changed'
  },
  async reload() {
    const id = details.value?.id
    if (id === undefined) return 0
    const current = generation
    const outcome = await fetchPortalEntity(id, backgroundFetch(props.fetchFn))
    if (current !== generation) return 1
    if (!outcome.ok) {
      if (outcome.rejection.status === 404) {
        state.value = 'not-found'
        return 1
      }
      throw new Error('background read failed')
    }
    const before = fingerprints(details.value)
    details.value = outcome.value
    const changed = changedKeys(before, fingerprints(outcome.value))
    highlight.mark(changed)
    if (changed.length > 0) highlight.announce(t('live.updatedFields', { count: changed.length }, changed.length))
    let requests = 1
    if (!outcome.value.connection) {
      // the documents are read for every hint of the entity: the tab exists only when there is one
      const previous = JSON.stringify(documents.value)
      try {
        const reread = await fetchPortalEntityDocuments(id, currentLanguage(), backgroundFetch(props.fetchFn))
        requests += 1
        if (current !== generation) return requests
        if (reread.ok) {
          documents.value = reread.value.documents
          if (JSON.stringify(reread.value.documents) !== previous) documentsKey.value += 1
        }
      } catch {
        // the shown documents stay
      }
    }
    if (tab.value === 'connections') {
      const loaded = (details.value?.connectionCounts ?? []).filter((count) => groupOf(count).loaded)
      for (const count of loaded) {
        const group = groupOf(count)
        if (group.loading) continue
        const shown = group.items
        const read = await readAgain(shown.length, (page, cursor) =>
          listPortalEntityConnections(id, count.metatype.id, count.direction, { page, cursor }, backgroundFetch(props.fetchFn)),
        )
        requests += read.requests
        if (current !== generation) return requests
        // a page the reader loaded meanwhile wins; a failed read leaves the shown list
        if (read.ok && group.items === shown) Object.assign(group, { items: read.items, next: read.next, page: read.page, failed: false })
      }
    }
    return requests
  },
})

function back() {
  // the browser history, or the portal when the page was opened directly
  if (typeof window !== 'undefined' && window.history.state?.back) router.back()
  else void router.push('/portal')
}

function openInApp() {
  if (!details.value) return
  open({ entityId: details.value.id, name: details.value.name, connection: details.value.connection })
}
</script>

<template>
  <div class="flex flex-col gap-6 p-8">
    <div>
      <UButton size="xs" color="neutral" variant="ghost" icon="i-lucide-arrow-left" :label="t('portal.entity.back')" data-testid="portal-entity-back" @click="back()" />
    </div>

    <p v-if="state === 'loading'" class="text-sm text-muted" data-testid="portal-entity-loading">{{ t('entityDetails.loading') }}</p>
    <UEmpty
      v-else-if="state === 'not-found'"
      data-testid="portal-entity-not-found"
      icon="i-lucide-search-x"
      :title="t('portal.entity.notFound')"
      :actions="[{ label: t('portal.back'), to: '/portal' }]"
    />
    <UAlert v-else-if="state === 'failed'" data-testid="portal-entity-failure" color="error" variant="subtle" :description="failure ?? t('portal.entity.loadFailed')" />

    <template v-else-if="details">
      <LiveStatus :announcement="highlight.announcement.value" />
      <header class="flex flex-col gap-2">
        <div class="flex flex-wrap items-start justify-between gap-2">
          <div class="flex flex-wrap items-center gap-2">
            <h1 data-testid="portal-entity-name" class="text-2xl font-semibold text-highlighted">{{ details.name }}</h1>
            <ImportedBadge :source-package="details.sourcePackage" />
            <PresenceParticipants :people="presence.people.value" />
          </div>
          <UButton
            v-if="canOpenInApp"
            size="sm"
            color="neutral"
            variant="outline"
            icon="i-lucide-external-link"
            :label="t('portal.entity.openInApp')"
            data-testid="portal-entity-open-in-app"
            @click="openInApp()"
          />
        </div>
        <dl class="flex flex-wrap items-center gap-x-6 gap-y-1 text-sm">
          <div class="flex items-center gap-1">
            <dt class="text-muted">{{ t('entityDetails.metatype') }}</dt>
            <dd class="flex items-center gap-1" data-testid="portal-entity-metatype">
              {{ label(labelKeys.metatype(details.metatype.id), details.metatype.name) }}
              <UBadge v-if="details.metatype.abbreviation" color="neutral" variant="subtle" size="sm" :label="details.metatype.abbreviation" />
            </dd>
          </div>
          <div class="flex items-center gap-1">
            <dt class="text-muted">{{ t('entityDetails.version') }}</dt>
            <dd data-testid="portal-entity-version" :class="{ 'oea-live-changed': highlight.isMarked('version') }">{{ details.version }}</dd>
          </div>
          <div class="flex items-center gap-1">
            <dt class="text-muted">{{ t('portal.entity.lastChange') }}</dt>
            <dd data-testid="portal-entity-changed">{{ changedAt }}</dd>
          </div>
          <template v-if="details.source && details.target">
            <div class="flex items-center gap-1">
              <dt class="text-muted">{{ t('entityDetails.source') }}</dt>
              <dd data-testid="portal-entity-source"><EntityName :entity-id="details.source.id" :name="details.source.name" /></dd>
            </div>
            <div class="flex items-center gap-1">
              <dt class="text-muted">{{ t('entityDetails.target') }}</dt>
              <dd data-testid="portal-entity-target"><EntityName :entity-id="details.target.id" :name="details.target.name" /></dd>
            </div>
          </template>
        </dl>
      </header>

      <UTabs v-model="tab" :items="tabs" :content="false" size="sm" variant="link" color="neutral" data-testid="portal-entity-tabs" />

      <section v-if="tab === 'overview'" role="tabpanel" :aria-label="t('entityDetails.tabs.overview')" class="flex flex-col gap-3" data-testid="portal-entity-overview">
        <ContinuumNotices :products="details.prohibitedProducts" :count="details.prohibitedProductCount" :trm-deviation="details.trmDeviation" />
        <dl class="grid grid-cols-[max-content_1fr] gap-x-6 gap-y-2 text-sm">
          <dt class="text-muted">{{ t('entityDetails.descriptionLabel') }}</dt>
          <dd data-testid="portal-entity-description" :class="{ 'oea-live-changed': highlight.isMarked('description') }">{{ details.description || t('diagrams.details.noValue') }}</dd>
          <template v-for="value in values" :key="value.propertyDefId">
            <dt class="text-muted">{{ value.label ?? value.propertyName }}</dt>
            <dd :data-testid="`portal-entity-value-${value.propertyName}`" :class="{ 'oea-live-changed': highlight.isMarked(`property:${value.propertyName}`) }"><PropertyValueText :value="value" /></dd>
          </template>
        </dl>
      </section>

      <section v-else-if="tab === 'connections'" role="tabpanel" :aria-label="t('entityDetails.tabs.connections')" class="flex flex-col gap-3" data-testid="portal-entity-connections">
        <p v-if="details.connectionCounts.length === 0" class="text-sm text-muted" data-testid="portal-entity-no-connections">{{ t('entityDetails.noConnections') }}</p>
        <section v-for="count in details.connectionCounts" :key="groupKey(count)" class="rounded-md border border-accented" data-testid="portal-entity-group">
          <h2 class="px-3 py-2 text-sm font-medium">
            {{ t('entityDetails.group', { type: count.metatype.name, direction: t(`entityDetails.direction.${count.direction}`), count: count.count }) }}
          </h2>
          <div class="border-t border-default px-3 py-2">
            <ul class="flex flex-col gap-1 text-sm">
              <li v-for="item in groupOf(count).items" :key="item.id" class="flex flex-wrap items-center gap-2" data-testid="portal-entity-connection">
                <span class="text-muted">{{ item.name }}</span>
                <span aria-hidden="true">{{ count.direction === 'outgoing' ? '→' : '←' }}</span>
                <EntityName :entity-id="item.otherEnd.id" :name="item.otherEnd.name" />
                <span class="text-xs text-muted">({{ item.otherEnd.metatype.name }})</span>
              </li>
            </ul>
            <p v-if="groupOf(count).loading && !groupOf(count).loaded" class="text-sm text-muted">{{ t('entityDetails.loading') }}</p>
            <p v-if="groupOf(count).failed" class="text-sm text-error" role="alert">{{ t('entityDetails.failed') }}</p>
            <UButton v-if="groupOf(count).next" class="mt-2" size="xs" color="neutral" variant="outline" :loading="groupOf(count).loading" :label="t('entityDetails.loadMore')" data-testid="portal-entity-group-more" @click="more(count)" />
          </div>
        </section>
      </section>

      <PortalDocumentation v-else-if="tab === 'documentation'" :key="documentsKey" :entity-id="details.id" :documents="documents" :fetch-fn="fetchFn" />

      <PortalHistory v-else-if="tab === 'history'" :entity-id="details.id" :fetch-fn="fetchFn" />

      <PortalLineage v-else-if="tab === 'lineage'" :entity-id="details.id" :fetch-fn="fetchFn" />
    </template>
  </div>
</template>
