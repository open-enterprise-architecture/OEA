<script setup lang="ts">
import { computed, provide, onMounted, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import type { DashboardConfig, DashboardData } from '../../dashboard/api/dashboards'
import { fetchPortalDashboard, fetchPortalDashboardData, fetchPortalWidgetData } from '../api/portal'
import { rateLimitMessage, RequestRejected } from '../../../shared/api/problem'
import ChartWidget from '../../dashboard/components/ChartWidget.vue'
import DashboardGrid from '../../dashboard/components/DashboardGrid.vue'
import { ENTITY_DETAILS_ENABLED, PORTAL_ENTITY_LINK } from '../../../shared/components/EntityName.vue'
import KpiWidget from '../../dashboard/components/KpiWidget.vue'
import TableWidget from '../../dashboard/components/TableWidget.vue'
import TextWidget from '../../dashboard/components/TextWidget.vue'
import { refreshSession, session } from '../../../shared/state/session'
import { backgroundFetch } from '../../../shared/live/backgroundFetch'
import { changedKeys, useLiveHighlight } from '../../../shared/live/highlight'
import LiveStatus from '../../../shared/live/LiveStatus.vue'
import { usePresence } from '../../../shared/presence/usePresence'
import PresenceParticipants from '../../../shared/presence/PresenceParticipants.vue'
import { useLiveView } from '../../../shared/live/useLiveView'
import { usePageTitle } from '../../../shared/workspace/pageTitle'

// A dashboard read-only in the portal (SCR-053, US-061, US-060 AC5; design D4 of
// us-061-portal-dashboards): the widgets in their saved grid positions, without edit mode, drag and
// drop or resizing. The configuration and the data are read in parallel; "Refresh" reads the data
// again, there is no polling.
const props = defineProps<{ id: string; fetchFn?: typeof fetch }>()
// the others on the object (US-168); a view without a connection shows nothing
const presence = usePresence({ path: () => `/views/dashboards/${props.id}/presence` })
// the portal has no "Show details" (design D2 of us-066-lineage-view)
provide(ENTITY_DETAILS_ENABLED, false)
// its entity names link to the portal view of the entity (SCR-051, design D4 of us-071-portal-entity-view)
provide(PORTAL_ENTITY_LINK, true)
const { t, locale } = useI18n()

const config = ref<DashboardConfig>()
// the tab is named after the dashboard (US-173, design D3)
usePageTitle(() => config.value?.name)
const data = ref<DashboardData>()
const state = ref<'loading' | 'loaded' | 'not-found' | 'failed'>('loading')
const failure = ref<string>()
const refreshing = ref(false)
const refreshFailure = ref<string>()

const canRead = computed(() => session.me?.permissions.some((entry) => entry.permission === 'portal:read') ?? false)
const dataOf = computed(() => new Map((data.value?.widgets ?? []).map((widget) => [widget.widgetId, widget])))
const generatedAt = computed(() =>
  data.value ? new Intl.DateTimeFormat(locale.value, { dateStyle: 'medium', timeStyle: 'medium' }).format(new Date(data.value.generatedAt)) : undefined,
)

function message(error: unknown, fallback: string): string {
  return rateLimitMessage(error instanceof RequestRejected ? error.rejection : undefined) ?? fallback
}

async function load() {
  state.value = 'loading'
  failure.value = undefined
  refreshFailure.value = undefined
  try {
    const [loadedConfig, loadedData] = await Promise.all([
      fetchPortalDashboard(props.id, props.fetchFn),
      fetchPortalDashboardData(props.id, props.fetchFn).catch((error: unknown) => {
        // an unknown dashboard answers 404 on both reads; the configuration decides
        if (error instanceof RequestRejected && error.rejection.status === 404) {
          return undefined
        }
        throw error
      }),
    ])
    config.value = loadedConfig
    data.value = loadedData
    state.value = loadedConfig ? 'loaded' : 'not-found'
  } catch (error) {
    failure.value = message(error, t('portal.dashboardLoadFailed'))
    state.value = 'failed'
  }
}

async function refresh() {
  refreshing.value = true
  refreshFailure.value = undefined
  try {
    data.value = await fetchPortalDashboardData(props.id, props.fetchFn)
  } catch (error) {
    refreshFailure.value = message(error, t('portal.refreshFailed'))
  } finally {
    refreshing.value = false
  }
}

// ---- live update (US-167, design D7 and D8)
const tablePages = reactive(new Map<string, number>())
const highlight = useLiveHighlight()
let definitionStale = false

function figures(value: DashboardData | undefined): Map<string, string> {
  return new Map((value?.widgets ?? []).map((widget) => [widget.widgetId, JSON.stringify(widget)]))
}

useLiveView({
  concerns(event) {
    if (state.value !== 'loaded' || !config.value) {
      return false
    }
    if (event.type === 'changes') {
      const own = event.dashboards.includes(props.id)
      const catalogs = config.value.widgets.some((widget) => event.catalogs.includes(widget.config.catalogId ?? ''))
      definitionStale = definitionStale || own || event.all
      return event.all || own || catalogs || event.entities.length > 0
    }
    if (event.type === 'metamodel_updated' || event.type === 'access_changed' || event.type === 'resync') {
      definitionStale = true
      return true
    }
    return false
  },
  async reload() {
    const id = props.id
    const fetchFn = backgroundFetch(props.fetchFn)
    let requests = 1
    if (definitionStale) {
      definitionStale = false
      let current
      try {
        current = await fetchPortalDashboard(id, fetchFn)
      } catch (error) {
        definitionStale = true
        throw error
      }
      requests += 1
      if (id !== props.id) {
        return requests
      }
      if (!current) {
        state.value = 'not-found'
        return requests
      }
      config.value = current
    }
    const before = figures(data.value)
    const current = await fetchPortalDashboardData(id, fetchFn)
    if (id !== props.id) {
      return requests
    }
    data.value = current
    const changed = changedKeys(before, figures(data.value))
    highlight.mark(changed)
    if (changed.length > 0) {
      highlight.announce(t('live.updatedWidgets', { count: changed.length }, changed.length))
    }
    return requests + [...tablePages.values()].filter((page) => page > 0).length
  },
})

onMounted(async () => {
  await refreshSession(props.fetchFn)
  if (!canRead.value) {
    state.value = 'loaded'
    return
  }
  await load()
})
watch(
  () => props.id,
  () => {
    if (canRead.value) {
      void load()
    }
  },
)
</script>

<template>
  <div class="mx-auto flex max-w-7xl flex-col gap-4 p-8">
    <RouterLink to="/portal" data-testid="back-to-portal" class="inline-flex items-center gap-1 text-sm text-muted hover:text-default">
      <UIcon name="i-lucide-arrow-left" class="size-4" aria-hidden="true" />
      {{ t('portal.back') }}
    </RouterLink>

    <UAlert
      v-if="session.loaded && !session.me"
      data-testid="not-logged-in"
      color="neutral"
      variant="subtle"
      :description="t('profile.notLoggedIn')"
      :actions="[{ label: t('login.submit'), to: '/login' }]"
    />
    <UAlert
      v-else-if="session.me && !canRead"
      data-testid="no-portal-access"
      color="neutral"
      variant="subtle"
      :description="t('portal.noAccess')"
    />
    <UEmpty
      v-else-if="state === 'not-found'"
      data-testid="portal-dashboard-not-found"
      icon="i-lucide-search-x"
      :title="t('portal.dashboardNotFound')"
      :description="t('portal.dashboardNotFoundHint')"
      :actions="[{ label: t('portal.back'), to: '/portal' }]"
    />
    <UAlert v-else-if="state === 'failed'" data-testid="portal-dashboard-failure" color="error" variant="subtle" :description="failure" />

    <template v-else-if="config && state === 'loaded'">
      <LiveStatus :announcement="highlight.announcement.value" />
      <div class="flex flex-wrap items-start justify-between gap-4">
        <div class="flex flex-col gap-1">
          <div class="flex items-center gap-3">
            <h1 data-testid="portal-dashboard-title" class="text-2xl font-semibold text-highlighted">{{ config.name }}</h1>
            <UBadge
              v-if="config.scope === 'personal'"
              data-testid="portal-dashboard-personal"
              color="neutral"
              variant="subtle"
              :label="t('dashboard.personal')"
            />
            <PresenceParticipants :people="presence.people.value" />
          </div>
          <p v-if="config.description" class="text-sm text-muted">{{ config.description }}</p>
          <p v-if="generatedAt" data-testid="portal-dashboard-generated" class="text-sm text-muted">{{ t('portal.dataAsOf', { time: generatedAt }) }}</p>
        </div>
        <UButton
          data-testid="portal-dashboard-refresh"
          color="neutral"
          variant="outline"
          icon="i-lucide-refresh-cw"
          :label="t('portal.refresh')"
          :loading="refreshing"
          @click="refresh"
        />
      </div>
      <UAlert v-if="refreshFailure" data-testid="portal-dashboard-refresh-failure" color="error" variant="subtle" :description="refreshFailure" />

      <UEmpty v-if="config.widgets.length === 0" data-testid="dashboard-empty" icon="i-lucide-layout-dashboard" :title="t('dashboard.empty')" />
      <DashboardGrid v-else :widgets="config.widgets" :editing="false">
        <template #widget="{ widget }">
          <TextWidget v-if="widget.type === 'text'" :content="widget.config.content ?? ''" />
          <KpiWidget v-else-if="widget.type === 'kpi'" :class="{ 'oea-live-changed': highlight.isMarked(widget.id) }" :data="dataOf.get(widget.id)" :config="widget.config" />
          <ChartWidget v-else-if="widget.type === 'chart'" :class="{ 'oea-live-changed': highlight.isMarked(widget.id) }" :data="dataOf.get(widget.id)" :config="widget.config" :title="widget.title" />
          <TableWidget
            v-else-if="widget.type === 'table'"
            :class="{ 'oea-live-changed': highlight.isMarked(widget.id) }"
            :data="dataOf.get(widget.id)"
            :load-page="(page, background) => fetchPortalWidgetData(config!.id, widget.id, page, background ? backgroundFetch(props.fetchFn) : props.fetchFn)"
            @page="(page) => tablePages.set(widget.id, page)"
          />
        </template>
      </DashboardGrid>
    </template>
  </div>
</template>
