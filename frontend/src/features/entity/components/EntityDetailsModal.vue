<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import {
  fetchEntityDetails,
  fetchSolutionEntityDetails,
  listEntityConnections,
  listEntityDiagramUsages,
  type EntityConnection,
  type EntityConnectionCount,
  type EntityDetails,
  type EntityDiagramUsage,
  type EntityEnd,
  type SolutionEntityDetails,
} from '../../../shared/api/entityDetails'
import {
  fetchEntityDocuments,
  startEntityDocument,
  type EntityDocumentList,
} from '../../documentation/api/entityDocumentation'
import type { EntityDocumentSummary } from '../../documentation/api/entityDocumentation'
import { fetchSolutionEntityDocuments } from '../../documentation/api/solutionDocumentation'
import { detailsState, useEntityDetails } from '../../../shared/state/entityDetails'
import { currentLanguage } from '../../../i18n'
import { session } from '../../../shared/state/session'
import ContinuumNotices from '../../../shared/components/ContinuumNotices.vue'
import EntityName from '../../../shared/components/EntityName.vue'
import ImportedBadge from '../../../shared/components/ImportedBadge.vue'
import LineageView from '../../lineage/components/LineageView.vue'
import PropertyValueText from '../../../shared/components/PropertyValueText.vue'
import { backgroundFetch } from '../../../shared/live/backgroundFetch'
import { changedKeys, useLiveHighlight } from '../../../shared/live/highlight'
import LiveStatus from '../../../shared/live/LiveStatus.vue'
import { usePresence } from '../../../shared/presence/usePresence'
import PresenceParticipants from '../../../shared/presence/PresenceParticipants.vue'
import { readAgain } from '../../../shared/live/readAgain'
import { useLiveView } from '../../../shared/live/useLiveView'

// The details of an entity in a large modal over the current view (SCR-012, owner decision 2026-11-28; design D2 and D5
// of us-066-lineage-view): the tabs "Overview", "Connections" (grouped by connection type and direction), "Diagrams",
// "Lineage" (not for a connection), "Documentation" and "History". A name inside opens its details in the modal, with
// "Back". The modal is read-only, except for "Start" of a document (design D8 of us-071-entity-documentation). Opened
// from a solution, it shows the entity in the state of the solution.
const props = defineProps<{ fetchFn?: typeof fetch }>()
const { t } = useI18n()
// the stories and the specs set the fetch function of the one modal in the store
const fetcher = (): typeof fetch | undefined => props.fetchFn ?? detailsState.fetchFn
const router = useRouter()
const { back, close, push, returnFocus: giveFocusBack, showRepository } = useEntityDetails()

type Loaded = EntityDetails & Partial<Pick<SolutionEntityDetails, 'lifecycle' | 'changedBy' | 'deltaId'>>

const top = computed(() => detailsState.stack.at(-1))
const open = computed({
  get: () => detailsState.stack.length > 0,
  set: (value: boolean) => {
    if (!value) close()
  },
})
const details = ref<Loaded>()
const state = ref<'loading' | 'ready' | 'failed' | 'gone'>('loading')
let generation = 0

const solution = computed(() => top.value?.solution)
const proposed = computed(() => top.value?.deltaId !== undefined && top.value?.entityId === undefined)
const isConnection = computed(() => details.value?.connection === true || top.value?.connection === true)
const entityId = computed(() => top.value?.entityId)
// the others on the entity (US-168): in the repository or in the state of a solution; none for a proposed entity
const presence = usePresence({
  path: () =>
    entityId.value === undefined
      ? undefined
      : solution.value
        ? `/solutions/${solution.value.id}/entities/${entityId.value}/presence`
        : `/entities/${entityId.value}/presence`,
})

async function load() {
  const entry = top.value
  if (!entry) return
  const current = ++generation
  state.value = 'loading'
  details.value = undefined
  groups.clear()
  usages.items = []
  usages.next = undefined
  usages.loaded = false
  documentation.value = undefined
  documentationFailed.value = false
  const outcome = entry.solution
    ? await fetchSolutionEntityDetails(entry.solution.id, entry, fetcher())
    : entry.entityId !== undefined
      ? await fetchEntityDetails(entry.entityId, fetcher())
      : undefined
  if (current !== generation) return
  if (!outcome) {
    state.value = 'gone'
  } else if (outcome.ok) {
    const value = outcome.value as Partial<SolutionEntityDetails> & EntityDetails
    details.value = { ...value, deleted: value.deleted ?? false, deletedAt: value.deletedAt ?? null } as Loaded
    state.value = 'ready'
    void loadDocumentation(current)
  } else {
    state.value = outcome.rejection.status === 404 ? 'gone' : 'failed'
  }
}
watch(
  () => (top.value ? `${top.value.solution?.id ?? ''}|${top.value.entityId ?? ''}|${top.value.deltaId ?? ''}` : ''),
  (key) => {
    if (key) void load()
  },
  { immediate: true },
)

// ── the documentation of the entity: its documents and the collections offered for it (design D8 of us-071-entity-documentation) ──
const documentation = ref<EntityDocumentList>()
const documentationFailed = ref(false)
const starting = ref<string>()
const canStart = computed(() => (session.me?.permissions ?? []).some((entry) => entry.permission === 'entity:write'))

async function loadDocumentation(current: number, background = false) {
  const value = details.value
  // a connection and a deleted entity have no documentation
  if (!value || isConnection.value || value.deleted) return
  if (solution.value) {
    // in the state of a solution: the solution documents, the repository documents and the offered collections; a proposed
    // entity is documented by its delta (design D8 of us-071-solution-documentation)
    const subject = proposed.value ? { deltaId: top.value!.deltaId! } : value.id !== undefined && value.id !== null ? { entityId: value.id } : undefined
    if (!subject) return
    const outcome = await fetchSolutionEntityDocuments(solution.value.id, subject, currentLanguage(), fetcher())
    if (current !== generation) return
    if (outcome.ok) {
      documentation.value = {
        entityId: value.id ?? 0,
        documents: outcome.value.documents.map((document) => ({
          collectionId: document.collectionId,
          collectionName: document.collectionName,
          progress: document.progress,
          readOnly: document.readOnly,
          // a solution document adds the reason `not-in-baseline`, which the tab names like the others
          readOnlyReason: document.readOnlyReason as EntityDocumentSummary['readOnlyReason'],
        })),
        offered: outcome.value.offered,
      }
    }
    return
  }
  if (proposed.value || value.id === undefined || value.id === null) return
  const outcome = await fetchEntityDocuments(value.id, currentLanguage(), background ? backgroundFetch(fetcher()) : fetcher())
  if (current !== generation) return
  if (outcome.ok) {
    documentation.value = outcome.value
  }
}

const hasDocumentation = computed(() => (documentation.value?.documents?.length ?? 0) + (documentation.value?.offered?.length ?? 0) > 0)

async function openDocument(collectionId: string) {
  const id = details.value?.id
  const collection = encodeURIComponent(collectionId)
  if (solution.value) {
    // the page of the solution marked "Solution: <name>", for the entity or the proposed entity
    const base = `/solutions/${encodeURIComponent(solution.value.id)}`
    if (proposed.value && top.value?.deltaId) {
      await router.push({ path: `${base}/deltas/${encodeURIComponent(top.value.deltaId)}/documentation/${collection}` })
    } else if (id !== undefined && id !== null) {
      await router.push({ path: `${base}/entities/${id}/documentation/${collection}` })
    } else {
      return
    }
    close()
    return
  }
  if (id === undefined || id === null) return
  await router.push({ path: `/entities/${id}/documentation/${collection}` })
  close()
}

async function startDocument(collectionId: string) {
  const id = details.value?.id
  if (id === undefined || id === null || starting.value) return
  starting.value = collectionId
  documentationFailed.value = false
  const outcome = await startEntityDocument(id, collectionId, currentLanguage(), fetcher())
  starting.value = undefined
  if (outcome.ok) {
    await openDocument(collectionId)
  } else {
    documentationFailed.value = true
  }
}

// ── the tabs ──
const tabs = computed(() => {
  const items = [
    { label: t('entityDetails.tabs.overview'), value: 'overview' },
    ...(proposed.value ? [] : [{ label: t('entityDetails.tabs.connections'), value: 'connections' }]),
    ...(proposed.value ? [] : [{ label: t('entityDetails.tabs.diagrams'), value: 'diagrams' }]),
    ...(proposed.value || isConnection.value ? [] : [{ label: t('entityDetails.tabs.lineage'), value: 'lineage' }]),
    ...(hasDocumentation.value ? [{ label: t('entityDetails.tabs.documentation'), value: 'documentation' }] : []),
    ...(proposed.value ? [] : [{ label: t('entityDetails.tabs.history'), value: 'history' }]),
  ]
  return items
})
const tab = computed({
  get: () => (tabs.value.some((item) => item.value === detailsState.tab) ? detailsState.tab : 'overview'),
  set: (value) => {
    detailsState.tab = value
  },
})
watch(tab, (value) => {
  if (value === 'diagrams') void loadUsages()
  // a tab that was not open when the entity changed reads when it is opened (US-167)
  if (value === 'documentation' && stale.documentation) void refreshDocumentation(false)
  if (value === 'connections' && stale.connections) void refreshConnections(false)
})

// ── the connections, per type and direction, loaded when a group is opened ──
interface Group {
  open: boolean
  loading: boolean
  items: EntityConnection[]
  next?: string | null
  page: number
  failed: boolean
}
const groups = reactive(new Map<string, Group>())

function groupKey(count: EntityConnectionCount): string {
  return `${count.metatype.id}|${count.direction}`
}

function groupOf(count: EntityConnectionCount): Group {
  const key = groupKey(count)
  if (!groups.has(key)) groups.set(key, { open: false, loading: false, items: [], page: 0, failed: false })
  return groups.get(key)!
}

async function toggle(count: EntityConnectionCount) {
  const group = groupOf(count)
  group.open = !group.open
  if (group.open && group.items.length === 0 && !group.loading) await more(count)
}

async function more(count: EntityConnectionCount) {
  const group = groupOf(count)
  const id = details.value?.id
  if (id === undefined || id === null || group.loading) return
  const current = generation
  group.loading = true
  const outcome = await listEntityConnections(
    id,
    count.metatype.id,
    count.direction,
    { page: group.items.length === 0 ? 0 : group.page + 1, cursor: group.next, ...(solution.value ? { solutionId: solution.value.id } : {}) },
    fetcher(),
  )
  group.loading = false
  if (current !== generation) return
  if (outcome.ok) {
    group.items = [...group.items, ...outcome.value.items]
    group.next = outcome.value.nextCursor
    group.page = outcome.value.page.page
    group.failed = false
  } else {
    group.failed = true
  }
}

// ── the diagrams ──
const usages = reactive<{ items: EntityDiagramUsage[]; next?: string | null; page: number; loading: boolean; loaded: boolean; failed: boolean }>({
  items: [],
  page: 0,
  loading: false,
  loaded: false,
  failed: false,
})

async function loadUsages() {
  const id = details.value?.id
  if (id === undefined || id === null || usages.loading || (usages.loaded && !usages.next && !stale.diagrams)) return
  // the entity changed: the list starts again with its first page and replaces the shown one
  const restart = stale.diagrams
  stale.diagrams = false
  const current = generation
  usages.loading = true
  const outcome = await listEntityDiagramUsages(
    id,
    restart ? { page: 0 } : { page: usages.items.length === 0 ? 0 : usages.page + 1, cursor: usages.next },
    fetcher(),
  )
  usages.loading = false
  if (current !== generation) return
  if (outcome.ok) {
    usages.items = restart ? outcome.value.items : [...usages.items, ...outcome.value.items]
    usages.next = outcome.value.nextCursor
    usages.page = outcome.value.page.page
    usages.loaded = true
    usages.failed = false
  } else {
    usages.failed = true
  }
}

async function openDiagram(id: string) {
  await router.push({ path: `/diagrams/${encodeURIComponent(id)}` })
  close()
}

async function goTo(path: string, query?: Record<string, string>) {
  await router.push({ path, ...(query ? { query } : {}) })
  close()
}

function openEnd(end: EntityEnd | { id: number; name: string; connection?: boolean }) {
  push({ entityId: end.id, name: end.name, connection: 'connection' in end ? end.connection : undefined })
}

// ── live update (US-167, design D7 and D8): the entity in the repository, not in the state of a solution ──
const highlight = useLiveHighlight()
const stale = reactive({ connections: false, diagrams: false, documentation: false })

function fingerprints(value: Loaded | undefined): Map<string, string> {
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

/** Reads the lists of the open groups again, each as far as the reader had loaded it. */
async function refreshConnections(background: boolean): Promise<number> {
  const id = details.value?.id
  if (id === undefined || id === null) return 0
  stale.connections = false
  const current = generation
  const fetchFn = background ? backgroundFetch(fetcher()) : fetcher()
  let requests = 0
  for (const count of (details.value?.connectionCounts ?? []).filter((candidate) => groupOf(candidate).open)) {
    const group = groupOf(count)
    if (group.loading) continue
    const shown = group.items
    const read = await readAgain(shown.length, (page, cursor) => listEntityConnections(id, count.metatype.id, count.direction, { page, cursor }, fetchFn))
    requests += read.requests
    if (current !== generation) return requests
    // a page the reader loaded meanwhile wins; a failed read leaves the shown list
    if (read.ok && group.items === shown) Object.assign(group, { items: read.items, next: read.next, page: read.page, failed: false })
    else stale.connections = true
  }
  return requests
}

/** Reads the shown list of diagrams again, as far as the reader had loaded it. */
async function refreshUsages(): Promise<number> {
  const id = details.value?.id
  if (id === undefined || id === null || usages.loading) return 0
  const current = generation
  const shown = usages.items
  const read = await readAgain(shown.length, (page, cursor) => listEntityDiagramUsages(id, { page, cursor }, backgroundFetch(fetcher())))
  if (current !== generation) return read.requests
  if (read.ok && usages.items === shown) {
    Object.assign(usages, { items: read.items, next: read.next, page: read.page, loaded: true, failed: false })
    stale.diagrams = false
  }
  return read.requests
}

async function refreshDocumentation(background: boolean): Promise<number> {
  stale.documentation = false
  await loadDocumentation(generation, background)
  return 1
}

useLiveView({
  concerns(event) {
    const id = details.value?.id
    if (!open.value) return false
    // a proposed entity has no ID: it changes with its solution (US-177)
    if (proposed.value) return event.type === 'changes' && solution.value !== undefined && (event.all || event.solutions.includes(solution.value.id))
    if (id === undefined || id === null) return false
    // in the state of a solution also a change of the solution (US-168, design D5); the entity itself after a go-live
    if (event.type === 'changes') {
      return event.all || event.entities.some((entity) => entity.id === id) || (solution.value !== undefined && event.solutions.includes(solution.value.id))
    }
    return event.type === 'metamodel_updated' || event.type === 'access_changed'
  },
  async reload() {
    const id = details.value?.id
    if (!top.value || (!proposed.value && (id === undefined || id === null))) return 0
    const current = generation
    const outcome = top.value.solution
      ? await fetchSolutionEntityDetails(top.value.solution.id, top.value, backgroundFetch(fetcher()))
      : await fetchEntityDetails(id!, backgroundFetch(fetcher()))
    if (current !== generation) return 1
    if (!outcome) {
      state.value = 'gone'
      return 1
    }
    if (!outcome.ok) {
      if (outcome.rejection.status === 404) {
        state.value = 'gone'
        return 1
      }
      throw new Error('background read failed')
    }
    const before = fingerprints(details.value)
    const value = outcome.value as EntityDetails
    details.value = { ...value, deleted: value.deleted ?? false, deletedAt: value.deletedAt ?? null } as Loaded
    const changed = changedKeys(before, fingerprints(details.value))
    highlight.mark(changed)
    if (changed.length > 0) highlight.announce(t('live.updatedFields', { count: changed.length }, changed.length))
    // only the open tab reads; the others read when they are opened
    stale.connections = stale.diagrams = stale.documentation = true
    let requests = 1
    if (tab.value === 'connections') requests += await refreshConnections(true)
    else if (tab.value === 'diagrams') {
      requests += await refreshUsages()
    } else if (tab.value === 'documentation') requests += await refreshDocumentation(true)
    return requests
  },
})

const heading = computed(() => details.value?.name ?? top.value?.name ?? '')
const lifecycleLabel = computed(() => (details.value?.lifecycle ? t(`entityDetails.lifecycle.${details.value.lifecycle}`) : ''))
const small = ref(typeof window !== 'undefined' && window.matchMedia?.('(max-width: 1023px)').matches === true)
const returnFocus = (event: Event) => {
  event.preventDefault()
  giveFocusBack()
}
</script>

<template>
  <UModal
    v-model:open="open"
    :title="heading"
    :description="solution ? t('entityDetails.solutionState') : t('entityDetails.description')"
    :fullscreen="small"
    :ui="{ content: 'sm:max-w-5xl w-full' }"
    :content="{ onCloseAutoFocus: returnFocus }"
  >
    <template #body>
      <div class="flex flex-col gap-4" data-testid="entity-details-modal">
        <div class="flex min-h-7 flex-wrap items-center gap-2">
          <UButton v-if="detailsState.stack.length > 1" size="xs" color="neutral" variant="outline" icon="i-lucide-arrow-left" :label="t('entityDetails.back')" data-testid="details-back" @click="back()" />
          <UBadge v-if="solution" color="info" variant="subtle" data-testid="details-solution-badge" :label="t('entityDetails.solutionBadge', { name: solution.name })" />
          <span v-if="solution" class="text-sm text-muted" data-testid="details-solution-state">{{ t('entityDetails.solutionStateLabel') }}</span>
          <UBadge v-if="lifecycleLabel && details?.lifecycle !== 'active'" color="neutral" variant="outline" data-testid="details-lifecycle" :label="lifecycleLabel" />
          <ImportedBadge :source-package="details?.sourcePackage" />
          <UButton
            v-if="solution && entityId !== undefined"
            size="xs"
            color="neutral"
            variant="ghost"
            icon="i-lucide-database"
            :label="t('entityDetails.showRepository')"
            data-testid="details-repository"
            @click="showRepository()"
          />
          <PresenceParticipants :people="presence.people.value" class="ms-auto" />
        </div>

        <LiveStatus :announcement="highlight.announcement.value" />
        <p v-if="state === 'loading'" class="text-sm text-muted" data-testid="details-modal-loading">{{ t('entityDetails.loading') }}</p>
        <UAlert v-else-if="state === 'failed'" color="error" variant="subtle" data-testid="details-modal-failed" :description="t('entityDetails.failed')" />
        <UAlert v-else-if="state === 'gone'" color="neutral" variant="subtle" data-testid="details-modal-gone" :description="t('entityDetails.gone')" />

        <template v-else-if="details">
          <UTabs v-model="tab" :items="tabs" :content="false" size="sm" variant="link" color="neutral" data-testid="details-tabs" />

          <section v-if="tab === 'overview'" role="tabpanel" :aria-label="t('entityDetails.tabs.overview')" class="flex flex-col gap-3" data-testid="details-overview">
            <UAlert v-if="details.deleted" color="warning" variant="subtle" icon="i-lucide-trash-2" data-testid="details-deleted" :title="t('entityDetails.deleted', { time: details.deletedAt ? new Date(details.deletedAt).toLocaleString() : '' })" />
            <ContinuumNotices :products="details.prohibitedProducts" :count="details.prohibitedProductCount" :without-abb="details.withoutAbbReference" :without-composition="details.withoutComposition" :trm-deviation="details.trmDeviation" />
            <p v-if="details.missingMandatory.length > 0" class="flex items-center gap-1 text-sm text-warning" data-testid="details-incomplete">
              <UIcon name="i-lucide-triangle-alert" class="size-4 shrink-0" />
              {{ t('entityDetails.incomplete', { properties: details.missingMandatory.join(', ') }) }}
            </p>
            <p v-if="proposed" class="text-sm text-muted" data-testid="details-proposed">{{ t('entityDetails.proposed', { name: details.changedBy?.name ?? solution?.name ?? '' }) }}</p>
            <dl class="grid grid-cols-[max-content_1fr] gap-x-6 gap-y-2 text-sm">
              <dt class="text-muted">{{ t('entityDetails.metatype') }}</dt>
              <dd data-testid="details-metatype">{{ details.metatype.name }}</dd>
              <dt class="text-muted">{{ t('entityDetails.version') }}</dt>
              <dd data-testid="details-version" :class="{ 'oea-live-changed': highlight.isMarked('version') }">{{ details.version }}</dd>
              <dt class="text-muted">{{ t('entityDetails.descriptionLabel') }}</dt>
              <dd data-testid="details-description" :class="{ 'oea-live-changed': highlight.isMarked('description') }">{{ details.description || t('diagrams.details.noValue') }}</dd>
              <template v-if="details.source && details.target">
                <dt class="text-muted">{{ t('entityDetails.source') }}</dt>
                <dd>
                  <EntityName :entity-id="details.source.id" :name="details.source.name" :solution="solution" :focusable="false">
                    <button type="button" class="underline-offset-2 hover:underline" data-testid="details-source" @click="openEnd(details.source)">{{ details.source.name }}</button>
                  </EntityName>
                </dd>
                <dt class="text-muted">{{ t('entityDetails.target') }}</dt>
                <dd>
                  <EntityName :entity-id="details.target.id" :name="details.target.name" :solution="solution" :focusable="false">
                    <button type="button" class="underline-offset-2 hover:underline" data-testid="details-target" @click="openEnd(details.target)">{{ details.target.name }}</button>
                  </EntityName>
                </dd>
              </template>
              <template v-for="value in details.properties" :key="value.propertyDefId">
                <dt class="text-muted">{{ value.label ?? value.propertyName }}</dt>
                <dd :data-testid="`details-value-${value.propertyName}`" :class="{ 'oea-live-changed': highlight.isMarked(`property:${value.propertyName}`) }"><PropertyValueText :value="value" /></dd>
              </template>
            </dl>
          </section>

          <section v-else-if="tab === 'connections'" role="tabpanel" :aria-label="t('entityDetails.tabs.connections')" class="flex flex-col gap-2" data-testid="details-connections">
            <p v-if="details.connectionCounts.length === 0" class="text-sm text-muted" data-testid="details-no-connections">{{ t('entityDetails.noConnections') }}</p>
            <div v-for="count in details.connectionCounts" :key="groupKey(count)" class="rounded-md border border-accented" data-testid="details-group">
              <button
                type="button"
                class="flex w-full items-center gap-2 px-3 py-2 text-start text-sm font-medium"
                :aria-expanded="groupOf(count).open"
                data-testid="details-group-toggle"
                @click="toggle(count)"
              >
                <UIcon :name="groupOf(count).open ? 'i-lucide-chevron-down' : 'i-lucide-chevron-right'" class="size-4" />
                {{ t('entityDetails.group', { type: count.metatype.name, direction: t(`entityDetails.direction.${count.direction}`), count: count.count }) }}
              </button>
              <div v-if="groupOf(count).open" class="border-t border-default px-3 py-2">
                <ul class="flex flex-col gap-1 text-sm">
                  <li v-for="item in groupOf(count).items" :key="item.id" class="flex flex-wrap items-center gap-2" data-testid="details-connection">
                    <span class="text-muted">{{ item.name }}</span>
                    <span aria-hidden="true">{{ count.direction === 'outgoing' ? '→' : '←' }}</span>
                    <EntityName :entity-id="item.otherEnd.id" :name="item.otherEnd.name" :connection="item.otherEnd.connection" :solution="solution" :focusable="false">
                      <button type="button" class="underline-offset-2 hover:underline" data-testid="details-connection-end" @click="openEnd(item.otherEnd)">{{ item.otherEnd.name }}</button>
                    </EntityName>
                    <span class="text-xs text-muted">({{ item.otherEnd.metatype.name }})</span>
                    <UBadge v-if="item.lifecycle === 'retiring' || item.otherEnd.lifecycle === 'retiring'" color="warning" variant="subtle" size="sm" :label="t('entityDetails.lifecycle.retiring')" />
                  </li>
                </ul>
                <p v-if="groupOf(count).failed" class="text-sm text-error" role="alert">{{ t('entityDetails.failed') }}</p>
                <UButton v-if="groupOf(count).next" class="mt-2" size="xs" color="neutral" variant="outline" :loading="groupOf(count).loading" :label="t('entityDetails.loadMore')" data-testid="details-group-more" @click="more(count)" />
              </div>
            </div>
          </section>

          <section v-else-if="tab === 'diagrams'" role="tabpanel" :aria-label="t('entityDetails.tabs.diagrams')" class="flex flex-col gap-2" data-testid="details-diagrams">
            <p v-if="solution" class="text-sm text-muted" data-testid="details-diagrams-notice">{{ t('entityDetails.notice.diagrams') }}</p>
            <p v-if="usages.loaded && usages.items.length === 0" class="text-sm text-muted" data-testid="details-no-diagrams">{{ t('entityDetails.noDiagrams') }}</p>
            <ul class="flex flex-col gap-1 text-sm">
              <li v-for="usage in usages.items" :key="usage.diagramId" class="flex flex-wrap items-center gap-2" data-testid="details-diagram">
                <button type="button" class="font-medium underline-offset-2 hover:underline" data-testid="details-diagram-open" @click="openDiagram(usage.diagramId)">{{ usage.name }}</button>
                <span class="text-xs text-muted">{{ usage.viewpoint.name }} · {{ t('entityDetails.shapes', { count: usage.count }) }}</span>
              </li>
            </ul>
            <p v-if="usages.failed" class="text-sm text-error" role="alert">{{ t('entityDetails.failed') }}</p>
            <UButton v-if="usages.next" class="self-start" size="xs" color="neutral" variant="outline" :loading="usages.loading" :label="t('entityDetails.loadMore')" data-testid="details-diagrams-more" @click="loadUsages()" />
          </section>

          <section v-else-if="tab === 'lineage' && entityId !== undefined" role="tabpanel" :aria-label="t('entityDetails.tabs.lineage')" class="flex flex-col gap-2" data-testid="details-lineage">
            <p v-if="solution" class="text-sm text-muted" data-testid="details-lineage-notice">{{ t('entityDetails.notice.lineage') }}</p>
            <div>
              <UButton size="xs" color="neutral" variant="outline" icon="i-lucide-external-link" :label="t('entityDetails.openLineage')" data-testid="details-lineage-open" @click="goTo('/lineage', { start: String(entityId) })" />
            </div>
            <LineageView :start="entityId" direction="both" :depth="50" :fetch-fn="fetcher()" @from="(id) => goTo('/lineage', { start: String(id) })" />
          </section>

          <section v-else-if="tab === 'documentation' && documentation" role="tabpanel" :aria-label="t('entityDetails.tabs.documentation')" class="flex flex-col gap-3" data-testid="details-documentation">
            <div v-if="documentation.documents.length > 0" class="flex flex-col gap-1">
              <h3 class="text-sm font-medium">{{ t('documentation.tab.documents') }}</h3>
              <ul class="flex flex-col gap-1">
                <li v-for="document in documentation.documents" :key="document.collectionId" class="flex flex-wrap items-center gap-2 text-sm" data-testid="details-document">
                  <span class="font-medium">{{ document.collectionName }}</span>
                  <UBadge color="neutral" variant="subtle" size="sm" :label="t('documentation.progress', { written: document.progress.written, total: document.progress.total })" data-testid="details-document-progress" />
                  <UBadge v-if="document.readOnlyReason" color="warning" variant="subtle" size="sm" icon="i-lucide-lock" :label="t(`documentation.readOnly.${document.readOnlyReason}`)" data-testid="details-document-readonly" />
                  <UButton size="xs" color="neutral" variant="outline" :label="t('documentation.tab.open')" data-testid="details-document-open" @click="openDocument(document.collectionId)" />
                </li>
              </ul>
            </div>
            <div v-if="documentation.offered.length > 0" class="flex flex-col gap-1">
              <h3 class="text-sm font-medium">{{ t('documentation.tab.offered') }}</h3>
              <ul class="flex flex-col gap-1">
                <li v-for="offered in documentation.offered" :key="offered.collectionId" class="flex flex-wrap items-center gap-2 text-sm" data-testid="details-offered">
                  <span class="font-medium">{{ offered.name }}</span>
                  <span class="text-xs text-muted">{{ t('documentation.tab.chapters', { count: offered.templateCount }) }}</span>
                  <UButton v-if="canStart && !solution" size="xs" :loading="starting === offered.collectionId" :label="t('documentation.tab.start')" data-testid="details-offered-start" @click="startDocument(offered.collectionId)" />
                  <UButton v-else-if="solution" size="xs" color="neutral" variant="outline" :label="t('documentation.tab.open')" data-testid="details-offered-open" @click="openDocument(offered.collectionId)" />
                </li>
              </ul>
            </div>
            <p v-if="documentationFailed" class="text-sm text-error" role="alert" data-testid="details-documentation-failed">{{ t('documentation.tab.startFailed') }}</p>
          </section>

          <section v-else-if="tab === 'history' && entityId !== undefined" role="tabpanel" :aria-label="t('entityDetails.tabs.history')" class="flex flex-col gap-2" data-testid="details-history">
            <p v-if="solution" class="text-sm text-muted" data-testid="details-history-notice">{{ t('entityDetails.notice.history') }}</p>
            <div>
              <UButton size="sm" color="neutral" variant="outline" icon="i-lucide-history" :label="t('entityDetails.openHistory')" data-testid="details-history-open" @click="goTo(`/entities/${entityId}/history`)" />
            </div>
          </section>
        </template>
      </div>
    </template>
  </UModal>
</template>
