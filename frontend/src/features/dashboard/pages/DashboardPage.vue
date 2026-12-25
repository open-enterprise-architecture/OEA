<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import {
  addWidget,
  deleteDashboard,
  fetchDashboard,
  fetchDashboardData,
  fetchWidgetData,
  LIMITS,
  nextFreeRow,
  removeWidget,
  updateDashboard,
  updateLayout,
  updateWidget,
  type DashboardConfig,
  type DashboardData,
  type DashboardScope,
  type LayoutPosition,
  type PositionProblem,
  type WidgetConfig,
  type WidgetWrite,
} from '../api/dashboards'
import { rateLimitMessage, RequestRejected, type Rejection } from '../../../shared/api/problem'
import type { Outcome } from '../../../shared/api/session'
import ChartWidget from '../components/ChartWidget.vue'
import DashboardGrid from '../components/DashboardGrid.vue'
import KpiWidget from '../components/KpiWidget.vue'
import TableWidget from '../components/TableWidget.vue'
import TextWidget from '../components/TextWidget.vue'
import WidgetDialog from '../components/WidgetDialog.vue'
import PlaceInNavigation from '../../../shared/components/PlaceInNavigation.vue'
import { refreshSession, session } from '../../../shared/state/session'
import { backgroundFetch } from '../../../shared/live/backgroundFetch'
import { changedKeys, useLiveHighlight } from '../../../shared/live/highlight'
import LiveStatus from '../../../shared/live/LiveStatus.vue'
import { usePresence } from '../../../shared/presence/usePresence'
import PresenceParticipants from '../../../shared/presence/PresenceParticipants.vue'
import { RetryLater, useLiveView } from '../../../shared/live/useLiveView'
import { detailsState } from '../../../shared/state/entityDetails'
import { onObjectSaved } from '../../../shared/editing/objectSaved'
import { usePageTitle } from '../../../shared/workspace/pageTitle'

// A dashboard (UC-07, US-055, US-058 to US-060, US-062, SCR-024): the widgets in the 12-column grid.
// Whoever may change it (canEdit) has the edit mode: add, edit and remove widgets, arrange them by
// drag and drop or buttons, rename, share and delete the dashboard. Every write sends the version
// that was read as If-Match; a 412 reloads the dashboard (design D4 of us-055-dashboards).
const props = defineProps<{ id: string; fetchFn?: typeof fetch }>()
// the others on the object (US-168); a view without a connection shows nothing
const presence = usePresence({ path: () => `/views/dashboards/${props.id}/presence` })

/** The size of a new widget by its type: width in columns and height in rows. */
const NEW_SIZES: Record<WidgetConfig['type'], { width: number; height: number }> = {
  text: { width: 12, height: 2 },
  table: { width: 12, height: 3 },
  kpi: { width: 4, height: 2 },
  chart: { width: 6, height: 3 },
}
const router = useRouter()
const { t } = useI18n()

const config = ref<DashboardConfig>()
// the properties panel renamed this dashboard: the page that holds the version the save started from takes the new one over, also in the
// edit mode (US-174, design D8)
const offSaved = onObjectSaved((saved) => {
  if (saved.kind === 'dashboard' && saved.id === props.id && config.value?.version === saved.from) {
    config.value = { ...config.value, name: saved.name, description: saved.description, version: saved.to }
  }
})
onBeforeUnmount(offSaved)
// the tab is named after the dashboard (US-173, design D3)
usePageTitle(() => config.value?.name)
const data = ref<DashboardData>()
const loaded = ref(false)
const notFound = ref(false)
const failure = ref<string>()
const notice = ref<string>()
const editing = ref(false)
const saving = ref(false)

const widgetDialog = ref<{ widget?: WidgetConfig }>()
const widgetRejection = ref<{ invalidFields: string[]; forbidden: boolean }>()
const renaming = ref(false)
const rename = reactive({ name: '', description: '', error: '' })
const confirming = ref<{ kind: 'dashboard' } | { kind: 'widget'; widget: WidgetConfig }>()

const permissions = computed(() => new Set(session.me?.permissions.map((entry) => entry.permission) ?? []))
const canEdit = computed(() => config.value?.canEdit === true)
const canShare = computed(() => canEdit.value && config.value?.scope === 'personal' && permissions.value.has('dashboard:manage'))
const foreign = computed(() => config.value?.scope === 'personal' && config.value.owner.id !== session.me?.principal.id)
// placing the dashboard in the navigation tree needs viewpoint:manage and entity:read, also outside the edit mode, and a dashboard the
// person sees in the explorer: a shared one or the own personal one, not the personal one of another person (US-176, design D3)
const canPlace = computed(() => permissions.value.has('viewpoint:manage') && permissions.value.has('entity:read') && !foreign.value)
const dataOf = computed(() => new Map((data.value?.widgets ?? []).map((widget) => [widget.widgetId, widget])))
const newPosition = computed(() => ({ col: 1, row: nextFreeRow(config.value?.widgets ?? []), width: 12, height: 2 }))

function message(error: unknown, fallback: string): string {
  return rateLimitMessage(error instanceof RequestRejected ? error.rejection : undefined) ?? fallback
}

async function loadData() {
  try {
    data.value = await fetchDashboardData(props.id, props.fetchFn)
  } catch (error) {
    failure.value = message(error, t('dashboard.loadFailed'))
  }
}

async function load() {
  failure.value = undefined
  try {
    config.value = await fetchDashboard(props.id, props.fetchFn)
    notFound.value = config.value === undefined
    if (config.value) {
      await loadData()
    }
  } catch (error) {
    failure.value = message(error, t('dashboard.loadFailed'))
  } finally {
    loaded.value = true
  }
}

onMounted(async () => {
  await refreshSession(props.fetchFn)
  if (!permissions.value.has('entity:read')) {
    loaded.value = true
    return
  }
  await load()
})

/**
 * Runs a write with the version that was read. 412 reloads the dashboard and tells why; other
 * rejections are returned to the caller, which shows them where they belong.
 */
async function write(operation: (version: number) => Promise<Outcome<DashboardConfig>>, reloadData: boolean): Promise<Rejection | undefined> {
  if (!config.value) {
    return undefined
  }
  failure.value = undefined
  notice.value = undefined
  saving.value = true
  try {
    const outcome = await operation(config.value.version)
    if (outcome.ok) {
      config.value = outcome.value
      if (reloadData) {
        await loadData()
      }
      return undefined
    }
    if (outcome.rejection.status === 412) {
      notice.value = t('dashboard.stale')
      await load()
    } else if (outcome.rejection.status === 403) {
      failure.value = t('dashboard.forbidden')
    }
    return outcome.rejection
  } catch (error) {
    failure.value = message(error, t('common.backendUnreachable'))
    return undefined
  } finally {
    saving.value = false
  }
}

// ---- live update (US-167, design D7 and D8)

// the page of every table widget that is not on its first page: a read of the data reads those pages again
const tablePages = reactive(new Map<string, number>())
const highlight = useLiveHighlight()
let definitionStale = false

function figures(value: DashboardData | undefined): Map<string, string> {
  return new Map((value?.widgets ?? []).map((widget) => [widget.widgetId, JSON.stringify(widget)]))
}

/** An arrangement, a dialog, a running save and the entity details are not interrupted. */
function busy(): boolean {
  return editing.value || saving.value || widgetDialog.value !== undefined || renaming.value || confirming.value !== undefined || detailsState.stack.length > 0
}

useLiveView({
  concerns(event) {
    if (!config.value) {
      return false
    }
    if (event.type === 'changes') {
      const own = event.dashboards.includes(props.id)
      const catalogs = config.value.widgets.some((widget) => event.catalogs.includes(widget.config.catalogId ?? ''))
      definitionStale = definitionStale || own || event.all
      // the figures of a widget may count any entity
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
        current = await fetchDashboard(id, fetchFn)
      } catch (error) {
        definitionStale = true
        throw error
      }
      requests += 1
      if (id !== props.id) {
        return requests
      }
      if (busy()) {
        // the edit mode or a dialog started meanwhile: it keeps the version it started with, so a save finds the conflict
        definitionStale = true
        throw new RetryLater(0)
      }
      if (!current) {
        // deleted, or the reader may no longer read it
        config.value = undefined
        data.value = undefined
        notFound.value = true
        return requests
      }
      config.value = current
    }
    const before = figures(data.value)
    const current = await fetchDashboardData(id, fetchFn)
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
  busy,
})

// ---- layout

async function onLayout(positions: LayoutPosition[]) {
  const rejection = await write((version) => updateLayout(props.id, positions, version, props.fetchFn), false)
  if (rejection && rejection.status !== 412 && rejection.status !== 403) {
    failure.value = t('dashboard.layoutFailed')
  }
}

function onInvalid(problem: PositionProblem) {
  notice.value = undefined
  failure.value = problem === 'exceeds-grid' ? t('dashboard.exceedsGrid') : t('dashboard.outOfRange')
}

// ---- widgets

function openAdd() {
  editing.value = true
  widgetRejection.value = undefined
  widgetDialog.value = {}
}

function openEdit(widget: WidgetConfig) {
  widgetRejection.value = undefined
  widgetDialog.value = { widget }
}

async function onWidgetSubmit(widget: WidgetWrite) {
  const existing = widgetDialog.value?.widget
  const size = NEW_SIZES[widget.type]
  const positioned = existing ? widget : { ...widget, position: { ...widget.position, ...size } }
  const rejection = await write(
    (version) =>
      existing
        ? updateWidget(props.id, existing.id, positioned, version, props.fetchFn)
        : addWidget(props.id, positioned, version, props.fetchFn),
    true,
  )
  if (!rejection) {
    widgetDialog.value = undefined
  } else if (rejection.status === 412) {
    widgetDialog.value = undefined
  } else {
    widgetRejection.value = { invalidFields: [...rejection.invalidFields], forbidden: rejection.status === 403 }
  }
}

async function confirmed() {
  const target = confirming.value
  confirming.value = undefined
  if (!target) {
    return
  }
  if (target.kind === 'widget') {
    await write((version) => removeWidget(props.id, target.widget.id, version, props.fetchFn), true)
    return
  }
  if (!config.value) {
    return
  }
  const outcome = await deleteDashboard(props.id, config.value.version, props.fetchFn).catch(() => undefined)
  if (outcome?.ok) {
    await router.replace('/dashboards')
  } else if (outcome?.rejection.status === 412) {
    notice.value = t('dashboard.stale')
    await load()
  } else {
    failure.value = outcome?.rejection.status === 403 ? t('dashboard.forbidden') : t('dashboard.failed')
  }
}

// ---- name, description and scope

function openRename() {
  rename.name = config.value?.name ?? ''
  rename.description = config.value?.description ?? ''
  rename.error = ''
  renaming.value = true
}

async function saveDashboard(scope: DashboardScope, name: string, description: string): Promise<Rejection | undefined> {
  return write((version) => updateDashboard(props.id, { name, description, scope }, version, props.fetchFn), false)
}

async function submitRename() {
  const name = rename.name.trim()
  if (name.length === 0 || name.length > LIMITS.name) {
    rename.error = t('createDashboard.field.name')
    return
  }
  if (rename.description.length > LIMITS.description) {
    rename.error = t('createDashboard.field.description')
    return
  }
  const rejection = await saveDashboard(config.value?.scope ?? 'personal', name, rename.description)
  if (!rejection) {
    renaming.value = false
  } else if (rejection.problemType === 'dashboard-name-taken') {
    rename.error = t('createDashboard.nameTaken')
  } else if (rejection.status === 422) {
    rename.error = t('createDashboard.field.name')
  } else {
    renaming.value = false
  }
}

async function share() {
  if (!config.value) {
    return
  }
  const rejection = await saveDashboard('instance', config.value.name, config.value.description)
  if (rejection?.status === 422) {
    failure.value = rejection.problemType === 'dashboard-name-taken' ? t('createDashboard.nameTaken') : t('dashboard.shareRejected')
  }
}
</script>

<template>
  <div class="flex flex-col gap-4 p-8">
    <RouterLink to="/dashboards" data-testid="back-to-dashboards" class="inline-flex items-center gap-1 text-sm text-muted hover:text-default">
      <UIcon name="i-lucide-arrow-left" class="size-4" aria-hidden="true" />
      {{ t('dashboard.back') }}
    </RouterLink>

    <UAlert
      v-if="session.loaded && !session.me"
      data-testid="not-logged-in"
      color="neutral"
      variant="subtle"
      :description="t('profile.notLoggedIn')"
      :actions="[{ label: t('login.submit'), to: '/login' }]"
    />
    <UAlert v-else-if="loaded && notFound" data-testid="dashboard-not-found" color="neutral" variant="subtle" :description="t('dashboard.notFound')" />
    <UAlert v-if="failure" data-testid="dashboard-failure" color="error" variant="subtle" :description="failure" />
    <UAlert v-if="notice" data-testid="dashboard-notice" color="warning" variant="subtle" :description="notice" />

    <template v-if="config">
      <LiveStatus :announcement="highlight.announcement.value" />
      <div class="flex flex-wrap items-start justify-between gap-4">
        <div class="flex flex-col gap-1">
          <div class="flex items-center gap-3">
            <h1 data-testid="dashboard-title" class="text-2xl font-semibold text-highlighted">{{ config.name }}</h1>
            <UBadge
              :color="config.scope === 'personal' ? 'neutral' : 'primary'"
              variant="subtle"
              :label="config.scope === 'personal' ? t('dashboard.personal') : t('dashboard.shared')"
            />
            <PresenceParticipants :people="presence.people.value" />
          </div>
          <p v-if="config.description" class="text-sm text-muted">{{ config.description }}</p>
          <p class="text-sm text-muted">{{ t('dashboard.ownerLabel') }}: {{ config.owner.displayName }}</p>
          <p v-if="foreign && !canEdit" data-testid="dashboard-foreign" class="text-sm text-muted">{{ t('dashboard.readOnlyAdmin') }}</p>
        </div>
        <div v-if="canEdit || canPlace" class="flex flex-wrap items-center gap-2">
          <PlaceInNavigation
            v-if="canPlace"
            :placement="{ itemType: 'dashboard', referenceId: config.id, name: config.name }"
            :fetch-fn="fetchFn"
          />
          <template v-if="canEdit && editing">
            <UButton data-testid="add-widget" icon="i-lucide-plus" :label="t('dashboard.addWidget')" @click="openAdd" />
            <UButton data-testid="rename-dashboard" color="neutral" variant="outline" icon="i-lucide-pencil" :label="t('dashboard.rename')" @click="openRename" />
            <UButton
              v-if="canShare"
              data-testid="share-dashboard"
              color="neutral"
              variant="outline"
              icon="i-lucide-users"
              :label="t('dashboard.makeShared')"
              :loading="saving"
              @click="share"
            />
            <UButton
              data-testid="delete-dashboard"
              color="error"
              variant="outline"
              icon="i-lucide-trash-2"
              :label="t('dashboard.delete')"
              @click="confirming = { kind: 'dashboard' }"
            />
            <UButton data-testid="done-editing" color="neutral" icon="i-lucide-check" :label="t('dashboard.done')" @click="editing = false" />
          </template>
          <UButton v-else-if="canEdit" data-testid="edit-dashboard" icon="i-lucide-pencil" :label="t('dashboard.edit')" @click="editing = true" />
        </div>
      </div>
      <p v-if="editing" class="text-sm text-muted">{{ t('dashboard.editing') }}</p>

      <UEmpty
        v-if="config.widgets.length === 0"
        data-testid="dashboard-empty"
        icon="i-lucide-layout-dashboard"
        :title="canEdit ? t('dashboard.emptyEditable') : t('dashboard.empty')"
      >
        <template v-if="canEdit" #actions>
          <UButton data-testid="empty-add-widget" icon="i-lucide-plus" :label="t('dashboard.addWidget')" @click="openAdd" />
        </template>
      </UEmpty>
      <DashboardGrid v-else :widgets="config.widgets" :editing="editing" @layout="onLayout" @invalid="onInvalid" @edit="openEdit" @remove="(widget) => (confirming = { kind: 'widget', widget })">
        <template #widget="{ widget }">
          <TextWidget v-if="widget.type === 'text'" :content="widget.config.content ?? ''" />
          <KpiWidget v-else-if="widget.type === 'kpi'" :class="{ 'oea-live-changed': highlight.isMarked(widget.id) }" :data="dataOf.get(widget.id)" :config="widget.config" />
          <ChartWidget v-else-if="widget.type === 'chart'" :class="{ 'oea-live-changed': highlight.isMarked(widget.id) }" :data="dataOf.get(widget.id)" :config="widget.config" :title="widget.title" />
          <TableWidget
            v-else-if="widget.type === 'table'"
            :class="{ 'oea-live-changed': highlight.isMarked(widget.id) }"
            :data="dataOf.get(widget.id)"
            :load-page="(page, background) => fetchWidgetData(config!.id, widget.id, page, background ? backgroundFetch(props.fetchFn) : props.fetchFn)"
            @page="(page) => tablePages.set(widget.id, page)"
          />
        </template>
      </DashboardGrid>
    </template>

    <UModal
      :open="widgetDialog !== undefined"
      :title="widgetDialog?.widget ? t('widgetDialog.editTitle') : t('widgetDialog.addTitle')"
      @update:open="(open: boolean) => { if (!open) widgetDialog = undefined }"
    >
      <template #body>
        <WidgetDialog
          v-if="config && widgetDialog"
          :key="widgetDialog.widget?.id ?? 'new'"
          :fetch-fn="props.fetchFn"
          :widget="widgetDialog.widget"
          :shared="config.scope === 'instance'"
          :position="newPosition"
          :rejection="widgetRejection"
          :submitting="saving"
          @submit="onWidgetSubmit"
          @cancel="widgetDialog = undefined"
        />
      </template>
    </UModal>

    <UModal v-model:open="renaming" :title="t('dashboard.renameTitle')">
      <template #body>
        <form class="flex flex-col gap-4" novalidate data-testid="rename-form" @submit.prevent="submitRename">
          <UFormField :label="t('createDashboard.name')" name="name" :error="rename.error || undefined" required>
            <UInput v-model="rename.name" data-testid="rename-name" class="w-full" autofocus />
          </UFormField>
          <UFormField :label="t('createDashboard.description')" name="description" :help="t('createDashboard.descriptionHelp')">
            <UTextarea v-model="rename.description" data-testid="rename-description" :rows="2" class="w-full" />
          </UFormField>
          <div class="flex justify-end gap-2">
            <UButton color="neutral" variant="ghost" :label="t('common.cancel')" @click="renaming = false" />
            <UButton type="submit" data-testid="rename-submit" :loading="saving" :label="t('dashboard.save')" />
          </div>
        </form>
      </template>
    </UModal>

    <UModal
      :open="confirming !== undefined"
      :title="confirming?.kind === 'widget' ? t('dashboard.widget.remove', { title: confirming.widget.title }) : t('dashboard.deleteTitle')"
      :description="
        confirming?.kind === 'widget'
          ? t('dashboard.widget.removeConfirm', { title: confirming.widget.title })
          : t('dashboard.deleteConfirm', { name: config?.name ?? '' })
      "
      @update:open="(open: boolean) => { if (!open) confirming = undefined }"
    >
      <template #footer>
        <div class="flex w-full justify-end gap-2">
          <UButton data-testid="confirm-cancel" color="neutral" variant="ghost" :label="t('common.cancel')" @click="confirming = undefined" />
          <UButton data-testid="confirm-submit" color="error" :label="t('dashboard.delete')" @click="confirmed" />
        </div>
      </template>
    </UModal>
  </div>
</template>
