<script setup lang="ts">
import { computed, provide, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter, type LocationQuery } from 'vue-router'
import type { CatalogQueryResult, CatalogSort } from '../../catalog/api/catalogs'
import { PageCursors, rejectsCursor } from '../../../shared/api/cursors'
import { exportPortalCatalog, fetchPortalCatalogs, queryPortalCatalog } from '../api/portal'
import type { ContractLocale } from '../../../shared/api/client'
import CatalogExportButton from '../../catalog/components/CatalogExportButton.vue'
import { translatedResult } from '../../catalog/state/translateResult'
import { queryTimeoutMessage, rateLimitMessage, RequestRejected } from '../../../shared/api/problem'
import CatalogTable from '../../catalog/components/CatalogTable.vue'
import { ENTITY_DETAILS_ENABLED, PORTAL_ENTITY_LINK } from '../../../shared/components/EntityName.vue'
import { label, labelKeys } from '../../../i18n/labels'
import { refreshSession } from '../../../shared/state/session'
import { fetchMetatypes } from '../../metamodel/api/metamodel'
import { backgroundFetch } from '../../../shared/live/backgroundFetch'
import { changedKeys, useLiveHighlight } from '../../../shared/live/highlight'
import LiveStatus from '../../../shared/live/LiveStatus.vue'
import { usePresence } from '../../../shared/presence/usePresence'
import PresenceParticipants from '../../../shared/presence/PresenceParticipants.vue'
import { familyOf } from '../../../shared/live/metatypes'
import { RetryLater, useLiveView } from '../../../shared/live/useLiveView'
import { usePageTitle } from '../../../shared/workspace/pageTitle'

// A shared catalog read-only in the portal (SCR-050; design D7 of s9-portal-catalogs): the
// configured columns with paging and sorting, and no action that changes the catalog. Sort and
// page are part of the URL as on the catalog page (ADR-044), so reload and back navigation keep them.
const props = defineProps<{ id: string; fetchFn?: typeof fetch }>()
// the others on the object (US-168); a view without a connection shows nothing
const presence = usePresence({ path: () => `/catalogs/${props.id}/presence` })
// the portal has no "Show details" (design D2 of us-066-lineage-view)
provide(ENTITY_DETAILS_ENABLED, false)
// its entity names link to the portal view of the entity (SCR-051, design D4 of us-071-portal-entity-view)
provide(PORTAL_ENTITY_LINK, true)
const route = useRoute()
const router = useRouter()
const { t, te } = useI18n()

const name = ref<string>()
// the tab is named after the catalog (US-173, design D3)
usePageTitle(() => name.value)
const metatype = ref<string>()
const state = ref<'loading' | 'loaded' | 'not-found' | 'failed'>('loading')
const result = ref<CatalogQueryResult>()
const failure = ref<string>()
const querying = ref(false)
// the path the page is shown at; query changes while navigating elsewhere are ignored
const path = route.path
let latestQuery = 0

const cursors = new PageCursors()

const UUID = '[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}'
const SORT = new RegExp(`^((?:${UUID}\\.|source\\.|target\\.)?[a-zA-Z][a-zA-Z0-9_]*):(asc|desc)$`)
const PAGE = /^\d+$/

interface View {
  sort?: CatalogSort
  page: number
  invalid: boolean
}

function viewOf(query: LocationQuery): View {
  let sort: CatalogSort | undefined
  let page = 0
  let invalid = false
  if (query.sort !== undefined) {
    const match = typeof query.sort === 'string' ? SORT.exec(query.sort) : null
    if (match) {
      sort = { column: match[1]!, direction: match[2] as CatalogSort['direction'] }
    } else {
      invalid = true
    }
  }
  if (query.page !== undefined) {
    if (typeof query.page === 'string' && PAGE.test(query.page) && Number.isSafeInteger(Number(query.page))) {
      page = Number(query.page)
    } else {
      invalid = true
    }
  }
  return { sort, page, invalid }
}

const view = computed(() => viewOf(route.query))

/** Writes sort and page to the URL without a history entry; defaults are omitted. */
async function showView(sort: CatalogSort | undefined, page: number) {
  const query: LocationQuery = { ...route.query }
  delete query.sort
  delete query.page
  if (sort) {
    query.sort = `${sort.column}:${sort.direction}`
  }
  if (page > 0) {
    query.page = String(page)
  }
  await router.replace({ query })
}

/** Corrects the URL; before the first rows the watcher does not load, so this does. */
async function reset(sort: CatalogSort | undefined, page: number) {
  await showView(sort, page)
  if (state.value !== 'loaded') {
    await loadRows()
  }
}

async function loadRows() {
  const { sort, page, invalid } = view.value
  if (invalid) {
    await reset(undefined, 0)
    return
  }
  const current = ++latestQuery
  querying.value = true
  try {
    const key = JSON.stringify({ sort })
    const cursor = cursors.cursorFor(key, page)
    let outcome = await queryPortalCatalog(props.id, { page: page > 0 ? page : undefined, sort, cursor }, props.fetchFn)
    if (cursor && !outcome.ok && rejectsCursor(outcome.rejection) && current === latestQuery) {
      // the cursor is no longer valid, e.g. after a restart of the backend: the page number applies
      outcome = await queryPortalCatalog(props.id, { page, sort }, props.fetchFn)
    }
    if (current !== latestQuery) {
      return
    }
    if (outcome.ok) {
      cursors.remember(key, outcome.value)
      const meta = outcome.value.page
      if (meta.page > 0 && outcome.value.rows.length === 0 && meta.totalElements > 0) {
        await reset(sort, 0)
        return
      }
      result.value = outcome.value
      state.value = 'loaded'
    } else if (outcome.rejection.status === 400 && (sort || page > 0)) {
      // e.g. a sort column the catalog no longer returns
      await reset(undefined, 0)
    } else if (outcome.rejection.status === 404) {
      state.value = 'not-found'
    } else {
      failure.value = rateLimitMessage(outcome.rejection) ?? queryTimeoutMessage(outcome.rejection)
      state.value = 'failed'
    }
  } catch {
    state.value = 'failed'
  } finally {
    if (current === latestQuery) {
      querying.value = false
    }
  }
}

// ---- live update (US-167, design D7 and D8): the page as read again by page number, with the cursors kept
let primaryMetatypeId: string | undefined
let family = new Set<string>()
const highlight = useLiveHighlight()

async function loadFamily() {
  try {
    family = familyOf(primaryMetatypeId ? [primaryMetatypeId] : [], await fetchMetatypes(props.fetchFn))
  } catch {
    // a reader without the metamodel reads again for every entity hint
    family = new Set()
  }
}

function fingerprints(rows: CatalogQueryResult['rows']): Map<string, string> {
  return new Map(rows.map((row) => [String(row.entityId), JSON.stringify([row.values, row.joinResults, row.version])]))
}

useLiveView({
  concerns(event) {
    if (state.value !== 'loaded') {
      return false
    }
    if (event.type === 'changes') {
      if (event.all || event.catalogs.includes(props.id)) {
        return true
      }
      const shown = new Set((result.value?.rows ?? []).map((row) => row.entityId))
      return event.entities.some((entity) => shown.has(entity.id) || family.size === 0 || family.has(entity.metatypeId))
    }
    return event.type === 'metamodel_updated' || event.type === 'access_changed'
  },
  async reload() {
    const id = props.id
    const { sort, page } = view.value
    const query = latestQuery
    const outcome = await queryPortalCatalog(props.id, { page: page > 0 ? page : undefined, sort }, backgroundFetch(props.fetchFn))
    if (id !== props.id || query !== latestQuery) {
      // the reader sorted or turned the page meanwhile: that read shows the newer data
      return 1
    }
    if (!outcome.ok) {
      if (outcome.rejection.status === 404) {
        state.value = 'not-found'
        return 1
      }
      if (outcome.rejection.status === 429) {
        throw new RetryLater((outcome.rejection.retryAfterSeconds ?? 30) * 1000)
      }
      throw new Error('background read failed')
    }
    const before = fingerprints(result.value?.rows ?? [])
    cursors.remember(JSON.stringify({ sort }), outcome.value)
    result.value = outcome.value
    const changed = changedKeys(before, fingerprints(outcome.value.rows))
    highlight.mark(changed)
    if (changed.length > 0) {
      highlight.announce(t('live.updated', { count: changed.length }, changed.length))
    }
    return 1
  },
})

/** The result with the headers and enumeration values in the language of the reader, as on the catalog page (US-181). */
const shown = computed(() => (result.value ? translatedResult(result.value, t, te) : undefined))

/** The export of the shared catalog in the sort of the URL, all rows (US-181). */
function exportRun(locale: ContractLocale) {
  return exportPortalCatalog(props.id, { sort: view.value.sort, locale }, props.fetchFn)
}

async function load() {
  await refreshSession(props.fetchFn)
  state.value = 'loading'
  result.value = undefined
  failure.value = undefined
  cursors.forget()
  try {
    // the name and type come from the list of shared catalogs; the query has no catalog header
    const summary = (await fetchPortalCatalogs(props.fetchFn)).find((catalog) => catalog.id === props.id)
    if (!summary) {
      state.value = 'not-found'
      return
    }
    name.value = summary.name
    primaryMetatypeId = summary.primaryMetatypeId
    metatype.value = label(labelKeys.metatype(summary.primaryMetatypeId), summary.primaryMetatypeName)
  } catch (error) {
    failure.value = rateLimitMessage(error instanceof RequestRejected ? error.rejection : undefined)
    state.value = 'failed'
    return
  }
  await loadFamily()
  await loadRows()
}

onMounted(load)
watch(() => props.id, load)
watch(
  () => [route.query.sort, route.query.page],
  () => {
    if (state.value === 'loaded' && route.path === path) {
      void loadRows()
    }
  },
)
</script>

<template>
  <div class="flex flex-col gap-6 p-8">
    <RouterLink to="/portal" data-testid="back-to-portal" class="text-sm text-muted hover:text-default">
      ← {{ t('portal.back') }}
    </RouterLink>

    <UEmpty
      v-if="state === 'not-found'"
      data-testid="portal-catalog-not-found"
      icon="i-lucide-search-x"
      :title="t('catalog.notFound')"
      :description="t('portal.notFoundHint')"
      :actions="[{ label: t('portal.back'), to: '/portal' }]"
    />
    <UAlert
      v-else-if="state === 'failed'"
      data-testid="portal-catalog-failure"
      color="error"
      variant="subtle"
      :description="failure ?? t('catalog.loadFailed')"
    />
    <template v-else-if="name">
      <LiveStatus :announcement="highlight.announcement.value" />
      <header class="flex flex-col gap-1">
        <div class="flex flex-wrap items-center gap-3">
          <h1 data-testid="portal-catalog-name" class="text-2xl font-semibold text-highlighted">{{ name }}</h1>
          <PresenceParticipants :people="presence.people.value" />
          <div class="ms-auto"><CatalogExportButton :run="exportRun" /></div>
        </div>
        <p class="text-muted">{{ metatype }}</p>
      </header>
      <CatalogTable
        v-if="shown"
        :result="shown"
        :loading="querying"
        :primary-label="metatype"
        read-only
        :highlighted="highlight.marked"
        @sort="(sort) => showView(sort, 0)"
        @page="(page) => showView(view.sort, page)"
      />
    </template>
  </div>
</template>
