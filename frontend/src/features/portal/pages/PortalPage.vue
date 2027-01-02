<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import type { CatalogSummary } from '../../catalog/api/catalogs'
import type { DashboardSummary } from '../../dashboard/api/dashboards'
import { fetchPortalCatalogs, fetchPortalDashboards } from '../api/portal'
import { appendDiagrams, DIAGRAM_PAGE_SIZE, readDiagrams, type DiagramList } from '../state/portalExplorer'
import { rateLimitMessage, RequestRejected } from '../../../shared/api/problem'
import { label, labelKeys } from '../../../i18n/labels'
import { refreshSession, session } from '../../../shared/state/session'
import { useIds } from '../../../shared/workspace/ids'
import { useRefreshWhenShown } from '../../../shared/workspace/refresh'
import { RetryLater, useLiveView } from '../../../shared/live/useLiveView'

const ids = useIds(['portal-catalogs', 'portal-diagrams', 'portal-dashboards'])
// The portal home page (SCR-050; design D7 of s9-portal-catalogs): the shared catalogs for every
// reader with portal:read. Personal catalogs never appear here. The section "Dashboards" lists the
// shared dashboards and the reader's own personal ones (design D4 of us-061-portal-dashboards);
// the section "Diagrams" lists the diagrams in pages of 50 (US-187). The lists load independently, so a failure of one does not
// hide the others.
const props = defineProps<{ fetchFn?: typeof fetch }>()
const { t } = useI18n()

const catalogs = ref<CatalogSummary[]>([])
const loaded = ref(false)
const failure = ref<string>()
const dashboards = ref<DashboardSummary[]>([])
const dashboardsLoaded = ref(false)
const dashboardsFailure = ref<string>()

const diagrams = ref<DiagramList>()
const diagramsLoaded = ref(false)
const diagramsFailure = ref<string>()
const diagramsMore = ref(false)

const canRead = computed(() => session.me?.permissions.some((entry) => entry.permission === 'portal:read') ?? false)

async function loadCatalogs() {
  try {
    catalogs.value = await fetchPortalCatalogs(props.fetchFn)
  } catch (error) {
    failure.value =
      rateLimitMessage(error instanceof RequestRejected ? error.rejection : undefined) ?? t('portal.loadFailed')
  } finally {
    loaded.value = true
  }
}

const diagramsMessage = (error: unknown) => rateLimitMessage(error instanceof RequestRejected ? error.rejection : undefined) ?? t('portal.diagramsLoadFailed')

async function loadDiagrams() {
  try {
    diagrams.value = await readDiagrams(1, props.fetchFn)
  } catch (error) {
    diagramsFailure.value = diagramsMessage(error)
  } finally {
    diagramsLoaded.value = true
  }
}

/** "Load more": a failure keeps what is shown and shows the message below it. */
async function moreDiagrams() {
  const list = diagrams.value
  if (!list || diagramsMore.value) return
  diagramsMore.value = true
  diagramsFailure.value = undefined
  try {
    await appendDiagrams(list, props.fetchFn)
  } catch (error) {
    diagramsFailure.value = diagramsMessage(error)
  } finally {
    diagramsMore.value = false
  }
}

async function loadDashboards() {
  try {
    dashboards.value = await fetchPortalDashboards(props.fetchFn)
  } catch (error) {
    dashboardsFailure.value =
      rateLimitMessage(error instanceof RequestRejected ? error.rejection : undefined) ?? t('portal.dashboardsLoadFailed')
  } finally {
    dashboardsLoaded.value = true
  }
}

/** The refresh: a failure keeps what is shown and shows no message (design D8). */
async function readAgain(current: () => boolean) {
  const [nextCatalogs, nextDiagrams, nextDashboards] = await Promise.all([fetchPortalCatalogs(props.fetchFn), readDiagrams(diagrams.value?.page ?? 1, props.fetchFn), fetchPortalDashboards(props.fetchFn)])
  if (!current()) return
  catalogs.value = nextCatalogs
  diagrams.value = nextDiagrams
  dashboards.value = nextDashboards
}
useRefreshWhenShown(readAgain)
// the release of the repository for the portal changes what the lists show (us-186-portal-release)
useLiveView({
  concerns: (event) => event.type === 'access_changed',
  busy: () => !loaded.value || !diagramsLoaded.value || diagramsMore.value || !dashboardsLoaded.value,
  async reload() {
    if (!canRead.value) return 0
    try {
      await readAgain(() => true)
      return 2 + (diagrams.value?.page ?? 1)
    } catch (error) {
      if (error instanceof RequestRejected && error.rejection.status === 429) throw new RetryLater((error.rejection.retryAfterSeconds ?? 30) * 1000)
      throw error
    }
  },
})

onMounted(async () => {
  await refreshSession(props.fetchFn)
  if (!canRead.value) {
    loaded.value = true
    diagramsLoaded.value = true
    dashboardsLoaded.value = true
    return
  }
  await Promise.all([loadCatalogs(), loadDiagrams(), loadDashboards()])
})
</script>

<template>
  <div class="mx-auto flex max-w-3xl flex-col gap-6 p-8">
    <div class="flex flex-col gap-1">
      <h1 class="text-2xl font-semibold text-highlighted">{{ t('portal.title') }}</h1>
      <p class="text-muted">{{ t('portal.intro') }}</p>
    </div>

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
    <section v-if="canRead && loaded" class="flex flex-col gap-3" :aria-labelledby="ids['portal-catalogs']">
      <h2 :id="ids['portal-catalogs']" class="text-lg font-semibold text-highlighted">{{ t('portal.catalogs') }}</h2>
      <UAlert v-if="failure" data-testid="portal-failure" color="error" variant="subtle" :description="failure" />
      <template v-else>
        <ul v-if="catalogs.length > 0" data-testid="portal-catalog-list" class="divide-y divide-default rounded-lg border border-default">
          <li v-for="catalog in catalogs" :key="catalog.id">
            <RouterLink
              :to="`/portal/catalogs/${catalog.id}`"
              data-testid="portal-catalog-item"
              class="flex flex-col px-4 py-3 hover:bg-elevated"
            >
              <span class="font-medium text-highlighted">{{ catalog.name }}</span>
              <span class="text-sm text-muted">{{
                label(labelKeys.metatype(catalog.primaryMetatypeId), catalog.primaryMetatypeName)
              }}</span>
            </RouterLink>
          </li>
        </ul>
        <UEmpty
          v-else
          data-testid="portal-empty"
          icon="i-lucide-table-2"
          :title="t('portal.empty')"
          :description="t('portal.emptyHint')"
        />
      </template>
    </section>

    <section v-if="canRead && diagramsLoaded" class="flex flex-col gap-3" :aria-labelledby="ids['portal-diagrams']">
      <h2 :id="ids['portal-diagrams']" class="text-lg font-semibold text-highlighted">{{ t('portal.diagrams') }}</h2>
      <ul v-if="diagrams && diagrams.items.length > 0" data-testid="portal-diagram-list" class="divide-y divide-default rounded-lg border border-default">
        <li v-for="diagram in diagrams.items" :key="diagram.id">
          <RouterLink :to="`/portal/diagrams/${diagram.id}`" data-testid="portal-diagram-item" class="flex flex-col px-4 py-3 hover:bg-elevated">
            <span class="font-medium text-highlighted">{{ diagram.name }}</span>
            <span v-if="diagram.description" class="text-sm text-muted">{{ diagram.description }}</span>
            <span class="text-sm text-muted">{{ diagram.viewpointName }}</span>
          </RouterLink>
        </li>
      </ul>
      <UEmpty v-else-if="!diagramsFailure" data-testid="portal-diagrams-empty" icon="i-lucide-workflow" :title="t('portal.diagramsEmpty')" :description="t('portal.diagramsEmptyHint')" />
      <UAlert v-if="diagramsFailure" data-testid="portal-diagrams-failure" color="error" variant="subtle" :description="diagramsFailure" />
      <UButton
        v-if="diagrams && diagrams.page * DIAGRAM_PAGE_SIZE < diagrams.total"
        data-testid="portal-diagrams-load-more"
        class="self-start"
        size="sm"
        color="neutral"
        variant="outline"
        :loading="diagramsMore"
        :label="t('browser.loadMore')"
        @click="moreDiagrams"
      />
    </section>

    <section v-if="canRead && dashboardsLoaded" class="flex flex-col gap-3" :aria-labelledby="ids['portal-dashboards']">
      <h2 :id="ids['portal-dashboards']" class="text-lg font-semibold text-highlighted">{{ t('portal.dashboards') }}</h2>
      <UAlert v-if="dashboardsFailure" data-testid="portal-dashboards-failure" color="error" variant="subtle" :description="dashboardsFailure" />
      <template v-else>
        <ul v-if="dashboards.length > 0" data-testid="portal-dashboard-list" class="divide-y divide-default rounded-lg border border-default">
          <li v-for="dashboard in dashboards" :key="dashboard.id">
            <RouterLink
              :to="`/portal/dashboards/${dashboard.id}`"
              data-testid="portal-dashboard-item"
              class="flex items-center justify-between gap-4 px-4 py-3 hover:bg-elevated"
            >
              <span class="flex flex-col">
                <span class="font-medium text-highlighted">{{ dashboard.name }}</span>
                <span v-if="dashboard.description" class="text-sm text-muted">{{ dashboard.description }}</span>
                <span class="text-sm text-muted" data-testid="portal-dashboard-widget-count">{{ t('dashboards.widgetCount', dashboard.widgetCount) }}</span>
              </span>
              <UBadge
                v-if="dashboard.scope === 'personal'"
                data-testid="portal-dashboard-badge"
                color="neutral"
                variant="subtle"
                :label="t('dashboard.personal')"
              />
            </RouterLink>
          </li>
        </ul>
        <UEmpty
          v-else
          data-testid="portal-dashboards-empty"
          icon="i-lucide-layout-dashboard"
          :title="t('portal.dashboardsEmpty')"
          :description="t('portal.dashboardsEmptyHint')"
        />
      </template>
    </section>
  </div>
</template>
