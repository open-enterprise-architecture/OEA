<script setup lang="ts">
import { computed, inject, nextTick, onBeforeUnmount, onMounted, ref, useId, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import {
  exportCatalog,
  fetchCatalog,
  filterOf,
  filterText,
  updateCatalog,
  type Catalog,
  type CatalogFilter,
  type CatalogFilterMode,
  type CatalogQueryResult,
  type CatalogRow,
  type CatalogSavedFilter,
  type CatalogSavedView,
} from '../api/catalogs'
import type { ContractLocale } from '../../../shared/api/client'
import { rateLimitMessage, RequestRejected } from '../../../shared/api/problem'
import { fetchMetatypes, fetchPropertyDefinitions, type PropertyDefinitionDetail } from '../../metamodel/api/metamodel'
import { backgroundFetch } from '../../../shared/live/backgroundFetch'
import { changedKeys, useLiveHighlight } from '../../../shared/live/highlight'
import { familyOf } from '../../../shared/live/metatypes'
import { RetryLater, useLiveView } from '../../../shared/live/useLiveView'
import { detailsState } from '../../../shared/state/entityDetails'
import LiveStatus from '../../../shared/live/LiveStatus.vue'
import { usePresence } from '../../../shared/presence/usePresence'
import PresenceParticipants from '../../../shared/presence/PresenceParticipants.vue'
import { summarize, type EntityUndeleteResult, type RestoreNoticeData, type RestoreTarget } from '../../entity/api/deletedEntities'
import CatalogColumnsDialog from '../components/CatalogColumnsDialog.vue'
import CatalogFilterBar, { type FilterColumn } from '../components/CatalogFilterBar.vue'
import CatalogDeleteDialog from '../components/CatalogDeleteDialog.vue'
import CatalogJoinsDialog from '../components/CatalogJoinsDialog.vue'
import PlaceInNavigation from '../../../shared/components/PlaceInNavigation.vue'
import type { Placement } from '../../../shared/api/navigation'
import CatalogTable from '../components/CatalogTable.vue'
import NewEntityPanel from '../components/NewEntityPanel.vue'
import NewEntityRow from '../components/NewEntityRow.vue'
import { useNewEntity } from '../state/newEntity'
import { useCellEdit } from '../state/cellEdit'
import CatalogViews from '../components/CatalogViews.vue'
import CatalogExportButton from '../components/CatalogExportButton.vue'
import RestoreEntityDialog from '../../entity/components/RestoreEntityDialog.vue'
import RestoreNotice from '../../entity/components/RestoreNotice.vue'
import { useCatalogQuery } from '../state/useCatalogQuery'
import { translatedResult } from '../state/translateResult'
import { label, labelKeys } from '../../../i18n/labels'
import { refreshSession, session } from '../../../shared/state/session'
import { onObjectSaved } from '../../../shared/editing/objectSaved'
import { usePageTitle } from '../../../shared/workspace/pageTitle'
import { useUnsavedInputs } from '../../../shared/workspace/unsaved'
import { PROPERTIES_HOST } from '../../../shared/layout/propertiesHost'
import { revealProperties } from '../../../shared/layout/panelLayout'
import { ownsSelection, releaseCanvas, select } from '../../../shared/state/selection'

// A single catalog with its rows (UC-06, US-049, SCR-020). Sort and page are part of the URL
// (ADR-044, design D8 of us-049-show-catalog-data), so back navigation and reload restore the view;
// so is the mode of every join that differs from its default (design D5 of us-048-catalog-joins)
// and so are the filters with their combination (design D5 of us-051-catalog-filters) and the
// saved view whose columns the table shows (design D5 of us-053-saved-views). Holders of
// entity:restore switch on "Show deleted" (`deleted=1` in the URL, not in saved views) and restore
// deleted rows (design D3 of s17-deleted-entities).
// Metatype names, column headers and enum values are shown in the language of the user (US-140).
const props = defineProps<{ id: string; fetchFn?: typeof fetch }>()
// the others on the object (US-168); a view without a connection shows nothing
const presence = usePresence({ path: () => `/catalogs/${props.id}/presence` })
const { t, te } = useI18n()
const router = useRouter()

const catalog = ref<Catalog>()
// the properties panel renamed this catalog: the page that holds the version the save started from takes the new one over (US-174, design D8)
const offSaved = onObjectSaved((saved) => {
  if (saved.kind === 'catalog' && saved.id === props.id && catalog.value?.version === saved.from) {
    catalog.value = { ...catalog.value, name: saved.name, description: saved.description, version: saved.to }
  }
})
onBeforeUnmount(offSaved)
// the tab is named after the catalog, so that two catalogs can be told apart (US-173, design D3)
usePageTitle(() => catalog.value?.name)
const state = ref<'loading' | 'loaded' | 'not-found' | 'failed'>('loading')
const definitions = ref<PropertyDefinitionDetail[]>([])
const configuring = ref(false)
const joining = ref(false)
// a saved filter was loaded without expressions on columns the result no longer has (US-052)
const filterHint = ref<string>()
// an instance catalog needs catalog:manage; a visible personal catalog is one's own (US-047)
const canConfigure = computed(
  () =>
    catalog.value?.scope === 'personal' ||
    (session.me?.permissions.some((entry) => entry.permission === 'catalog:manage') ?? false),
)
// a personal catalog becomes shared with catalog:manage (US-184, design D4 and D6 of us-184-delete-catalog)
const canShare = computed(
  () => catalog.value?.scope === 'personal' && (session.me?.permissions.some((entry) => entry.permission === 'catalog:manage') ?? false),
)
const deleting = ref(false)
const sharing = ref(false)
const shareFailure = ref<string>()
const shareWorking = ref(false)

function askShare() {
  shareFailure.value = undefined
  sharing.value = true
}

async function share() {
  const current = catalog.value
  if (!current) return
  shareFailure.value = undefined
  shareWorking.value = true
  try {
    const outcome = await updateCatalog(
      current.id,
      { name: current.name, description: current.description, scope: 'instance' },
      current.version,
      props.fetchFn,
    )
    if (outcome.ok) {
      catalog.value = outcome.value
      sharing.value = false
    } else if (outcome.rejection.status === 412) {
      await reloadCatalog()
      shareFailure.value = t('catalog.share.stale')
    } else {
      shareFailure.value =
        outcome.rejection.status === 403 ? t('catalog.share.forbidden') : (rateLimitMessage(outcome.rejection) ?? t('catalog.share.failed'))
    }
  } catch {
    shareFailure.value = t('catalog.share.failed')
  } finally {
    shareWorking.value = false
  }
}

async function catalogDeleted() {
  deleting.value = false
  await router.replace('/catalogs')
}
// placing the catalog or an entity in the navigation tree needs viewpoint:manage and entity:read, because
// every change of the tree answers with the names of its entries (US-054, US-095; design D7 of us-095)
const canPlace = computed(() => {
  const granted = session.me?.permissions.map((entry) => entry.permission) ?? []
  return granted.includes('viewpoint:manage') && granted.includes('entity:read')
})
// deleted rows are listed and restored with entity:restore (design D3 of s17-deleted-entities)
const canRestore = computed(() => (session.me?.permissions ?? []).some((entry) => entry.permission === 'entity:restore'))
// the URL state and the rows of the catalog (design D3 of fe-feature-folders)
const {
  view,
  result,
  querying,
  failure,
  failed,
  missing,
  showView,
  switchMode,
  changeFilters: writeFilters,
  switchDeleted: writeDeleted,
  applyView: writeView,
  leaveView,
  hasViewState,
  defaultMode,
  loadRows,
  reloadRows,
  reset,
} = useCatalogQuery({
  catalogId: () => props.id,
  catalog,
  canRestore,
  active: () => state.value === 'loaded',
  fetchFn: props.fetchFn,
})
watch(missing, (value) => {
  if (value) {
    state.value = 'not-found'
  }
})
watch(failed, (value) => {
  if (value) {
    state.value = 'failed'
  }
})
// the names the notice uses, kept from the rows before the restore refreshes them
watch(result, (rows) => {
  for (const row of rows?.rows ?? []) {
    if (row.values.name) {
      names.set(row.entityId, row.values.name)
    }
  }
})

const restoring = ref<RestoreTarget>()
const restoreOpen = ref(false)
const notice = ref<RestoreNoticeData>()
// the names the notice uses, kept from the rows before the restore refreshes them
const names = new Map<number, string>()

function askRestore(row: CatalogRow) {
  restoring.value = { id: row.entityId, name: row.values.name ?? `#${row.entityId}`, version: row.version ?? 1 }
  restoreOpen.value = true
}

async function restored(target: RestoreTarget, restoredResult: EntityUndeleteResult) {
  notice.value = { kind: 'done', name: target.name, summary: summarize(restoredResult, names) }
  await loadRows()
}

async function restoreConflict(target: RestoreTarget, reason: 'stale' | 'endpoint-deleted') {
  notice.value = { kind: reason, name: target.name }
  await loadRows()
}

/** The switch "Show deleted": the first page of the other mode, without a cursor. */
async function switchDeleted(on: boolean) {
  notice.value = undefined
  await writeDeleted(on)
}

// the entity row "Place in navigation" was chosen on; its dialog is the one of the catalog, without a button
const rowPlacement = ref<Placement>()
const rowPlace = ref<{ start: () => Promise<void> }>()
async function placeRow(entityId: number, name: string) {
  rowPlacement.value = { itemType: 'entity', entityId, name }
  await nextTick()
  await rowPlace.value?.start()
}
// a catalog of connections lists no elements, and a connection cannot be placed (US-095)
const placeableRows = computed(() => canPlace.value && !(shown.value?.columns ?? []).some((column) => /^(source|target)\./.test(column.key)))

/** New filters show the first page; the sort stays (design D5 of us-051-catalog-filters). */
async function changeFilters(filters: CatalogFilter[], filterMode: CatalogFilterMode) {
  filterHint.value = undefined
  await writeFilters(filters, filterMode)
}

/** A saved filter replaces the filters of the bar; expressions on columns the result lacks are left out. */
async function applySaved(saved: CatalogSavedFilter) {
  const known = new Set(filterColumns.value.map((column) => column.key))
  const filters = saved.expressions.map(filterOf)
  const kept = filters.filter((filter) => known.has(filter.key))
  filterHint.value = kept.length < filters.length ? t('catalog.filters.partlyApplied', { name: saved.name }) : undefined
  await showView(view.value.sort, 0, view.value.modes, kept, kept.length > 1 ? saved.logicalOperator : 'and')
}

/** The columns of the result a filter can name, with their translated headers (US-051). */
const filterColumns = computed<FilterColumn[]>(() => {
  if (!shown.value) {
    return []
  }
  return [
    // a column whose property the reader may not see cannot be filtered (us-126-role-restricted-enforcement D6)
    ...shown.value.columns
      .filter((column) => column.readable !== false)
      .map((column) => ({ key: column.key, label: column.label, filterType: column.filterType, enumValues: column.enumValues })),
    ...(shown.value.joins ?? []).flatMap((join) =>
      join.columns.filter((column) => column.readable !== false).map((column) => ({
        key: `${join.id}.${column.key}`,
        label: column.label,
        group: join.name,
        filterType: column.filterType,
        enumValues: column.enumValues,
      })),
    ),
  ]
})

/** An enum value in the user's language, by the storage name of its property. */
function valueLabel(key: string, value: string): string {
  const property = key.replace(/^(?:source|target|[0-9a-f-]{36})\./, '')
  const enumValue = byColumn.value.get(property)?.enumValues?.find((candidate) => candidate.value === value)
  return enumValue ? label(labelKeys.enumValue(enumValue.id), value) : value
}

/** A view replaces columns, filters, join modes and sort; overrides equal to the default are left out. */
async function applyView(saved: CatalogSavedView) {
  filterHint.value = undefined
  const modes = Object.fromEntries(
    (saved.joinModeOverrides ?? [])
      .filter((override) => override.joinMode !== defaultMode(override.joinDefinitionId))
      .map((override) => [override.joinDefinitionId, override.joinMode]),
  )
  const filters = (saved.filters ?? []).map(filterOf)
  await writeView(saved.sort ?? undefined, modes, filters, saved.filterMode, saved.id)
}

/** After a change of the views, the selection shows them. */
function viewsChanged(changed: Catalog) {
  catalog.value = changed
}

/** The export of the view in the URL with all its rows (US-181). */
function exportRun(locale: ContractLocale) {
  const { sort, modes, filters, filterMode, viewId, deleted } = view.value
  return exportCatalog(
    props.id,
    { sort, joinModes: modes, filters: filters.map(filterText), filterMode, view: viewId, includeDeleted: deleted || undefined, locale },
    props.fetchFn,
  )
}

/** The primary columns of the table, for the column selection of a new view. */
const viewColumns = computed(() => (shown.value?.columns ?? []).map((column) => ({ key: column.key, label: column.label })))

/** After saving a filter, the quick selection offers it. */
function filterSaved(saved: Catalog) {
  catalog.value = saved
}

const byColumn = computed(() => new Map(definitions.value.map((definition) => [definition.sqlColumnName, definition])))

/** The rows with translated column headers and enum values (design D7 of us-140-dynamic-labels, rules in `translateResult.ts`). */
const shown = computed<CatalogQueryResult | undefined>(() => (result.value ? translatedResult(result.value, t, te) : undefined))

const metatypeName = computed(() =>
  catalog.value ? label(labelKeys.metatype(catalog.value.primaryMetatypeId), catalog.value.primaryMetatypeName) : '',
)

async function loadDefinitions() {
  try {
    definitions.value = await fetchPropertyDefinitions(props.fetchFn)
  } catch {
    // without definitions the headers and values stay in the corporate language
    definitions.value = []
  }
}

async function loadCatalog() {
  await refreshSession(props.fetchFn)
  state.value = 'loading'
  reset()
  try {
    catalog.value = await fetchCatalog(props.id, props.fetchFn)
    const preset = catalog.value?.savedViews.find((candidate) => candidate.isDefault && candidate.available)
    if (preset && !hasViewState()) {
      // the default view applies only without view state in the URL (design D5 of us-053-saved-views)
      await applyView(preset)
    }
    state.value = catalog.value ? 'loaded' : 'not-found'
  } catch (error) {
    failure.value = rateLimitMessage(error instanceof RequestRejected ? error.rejection : undefined)
    state.value = 'failed'
  }
  if (state.value === 'loaded') {
    await loadDefinitions()
    await loadFamily()
    await loadRows()
  }
}

/**
 * After a write was rejected as stale (412): the configuration of the catalog is read again, so that the next write
 * sends the current version (ADR-052). The rows of the table stay.
 */
async function reloadCatalog() {
  try {
    const current = await fetchCatalog(props.id, props.fetchFn)
    if (current) {
      catalog.value = current
    }
  } catch {
    // the notice stays; the person can try "Reload" again
  }
}

/** After saving the columns, the table shows them in the default order (design D6). */
async function columnsSaved(saved: Catalog) {
  catalog.value = saved
  configuring.value = false
  if (view.value.sort || view.value.page > 0) {
    await showView(undefined, 0)
  } else {
    await loadRows()
  }
}

/** After changing the joins, the table shows them with their default modes (design D5). */
async function joinsChanged(changed: Catalog) {
  catalog.value = changed
  if (view.value.sort || view.value.page > 0 || Object.keys(view.value.modes).length > 0 || view.value.filters.length > 0) {
    await showView(undefined, 0, {}, [], 'and', null)
  } else {
    await loadRows()
  }
}

// ---- the new row (US-069, design D3 to D5 of us-069-capture-entity-in-catalog) ----

const draft = useNewEntity({ fetchFn: () => props.fetchFn })
const connectionCatalog = computed(() => (shown.value?.columns ?? []).some((column) => /^(source|target)\./.test(column.key)))
const canCapture = computed(() => !connectionCatalog.value && canWrite.value)
const captureLoading = ref(false)
const captureFailed = ref(false)
/** what happened to the last entity saved, for the status line */
const captured = ref<{ name: string; shown: boolean }>()
const newRow = ref<InstanceType<typeof NewEntityRow>>()
const newPanel = ref<InstanceType<typeof NewEntityPanel>>()
const newButton = ref<{ $el: HTMLElement }>()
// the panel of the new entity stands in the properties panel while the row holds the selection, as the panel of a diagram does
const panelOwner = `catalog-new-${useId()}`
const propertiesHost = inject(PROPERTIES_HOST, undefined)
const inFrame = computed(() => !!propertiesHost?.value)
const newPanelShown = computed(() => !inFrame.value || ownsSelection(panelOwner))

function selectNew() {
  const current = catalog.value
  if (draft.open.value && current && !ownsSelection(panelOwner)) {
    select({ kind: 'canvas', owner: panelOwner, fallback: { kind: 'catalog', id: current.id, name: current.name } })
  }
}

/** Puts the cursor in a field: in the row where it has a column, else in the panel. */
async function focusNew(field: string) {
  await nextTick()
  if (newRow.value?.focusField(field)) return
  selectNew()
  revealProperties()
  await nextTick()
  newPanel.value?.focusField(field)
}

async function startNew() {
  if (!catalog.value || captureLoading.value) return
  captured.value = undefined
  captureFailed.value = false
  if (!draft.open.value) {
    captureLoading.value = true
    try {
      await draft.begin(catalog.value.primaryMetatypeId)
    } catch {
      captureFailed.value = true
      return
    } finally {
      captureLoading.value = false
    }
  }
  selectNew()
  await focusNew('name')
}

async function discardNew() {
  if (draft.saving.value) return
  draft.close()
  releaseCanvas(panelOwner)
  await nextTick()
  newButton.value?.$el.focus()
}

/** Saves the new entity; with `another` the next empty row follows, else the panel shows the entity. True when it was saved. */
async function saveNew(another: boolean): Promise<boolean> {
  captured.value = undefined
  const saved = await draft.save()
  if (!saved) {
    if (draft.open.value) await focusNew(draft.firstField.value ?? 'name')
    return false
  }
  if (another) draft.reset()
  else {
    draft.close()
    releaseCanvas(panelOwner)
    select({ kind: 'entity', entityId: saved.id, name: saved.name })
  }
  await loadRows()
  const inRows = (result.value?.rows ?? []).some((row) => row.entityId === saved.id)
  if (inRows) highlight.mark([String(saved.id)])
  captured.value = { name: saved.name, shown: inRows }
  if (another) await focusNew('name')
  return true
}

async function saveAnyway() {
  draft.acceptName()
  await saveNew(false)
}

useUnsavedInputs({
  dirty: () => draft.dirty.value,
  names: () => [draft.name.value.trim() || t('catalog.newEntity.unnamed')],
  save: () => saveNew(false),
})
onBeforeUnmount(() => releaseCanvas(panelOwner))
watch(
  () => props.id,
  () => {
    draft.close()
    releaseCanvas(panelOwner)
    captured.value = undefined
    cells.forget()
  },
)

// ---- editing in the cells (US-190, design D1 to D5 of us-190-edit-rows-in-catalog) ----

const table = ref<InstanceType<typeof CatalogTable>>()
const canWrite = computed(() => session.me?.permissions.some((entry) => entry.permission === 'entity:write') ?? false)
const cells = useCellEdit({
  rows: () => result.value?.rows ?? [],
  columns: () => shown.value?.columns ?? [],
  connection: () => connectionCatalog.value,
  fetchFn: () => props.fetchFn,
  focus: (row, key) => void table.value?.focusCell(row, key),
})
/** Another view of the rows waits for the save of an open cell; a rejected input stays, and so do the rows. */
async function afterCell(change: () => unknown) {
  if (await cells.save()) await change()
}
// other rows than those the open cell belongs to: only going back in the browser gets here with an open cell
watch(
  () => result.value?.rows,
  (rows) => {
    cells.clearHint()
    const open = cells.cell.value
    if (open && rows?.[open.row]?.entityId !== open.entityId) cells.forget()
  },
)
useUnsavedInputs({
  dirty: () => cells.dirty.value,
  names: () => [cells.cell.value?.entityName ?? ''],
  save: () => cells.save(),
  settle: () => cells.save(),
})

// Live update (US-167, design D7 and D8): the entity types the catalog lists or joins, the rows shown, and the read
// again that keeps filter, sort, page and cursors. The catalog definition is read again only for a hint for the
// catalog itself (columns, joins, name) or after a change of the metamodel.
const family = ref(new Set<string>())
let definitionStale = false
const highlight = useLiveHighlight()

async function loadFamily(fetchFn = props.fetchFn) {
  const current = catalog.value
  if (!current) {
    return
  }
  try {
    const metatypes = await fetchMetatypes(fetchFn)
    const roots = [current.primaryMetatypeId]
    for (const join of current.joinDefinitions) {
      roots.push(join.targetMetatypeId, join.connectionMetatypeId)
    }
    family.value = familyOf(roots, metatypes)
  } catch {
    // without the types the catalog reads again for every entity hint
    family.value = new Set()
  }
}

function fingerprints(rows: CatalogRow[]): Map<string, string> {
  return new Map(rows.map((row) => [String(row.entityId), JSON.stringify([row.values, row.joinResults, row.deleted, row.version])]))
}

function busy(): boolean {
  return configuring.value || joining.value || deleting.value || sharing.value || restoreOpen.value || detailsState.stack.length > 0 || querying.value || cells.busy.value
}

useLiveView({
  concerns(event) {
    if (state.value !== 'loaded') {
      return false
    }
    if (event.type === 'changes') {
      if (event.all || event.catalogs.includes(props.id)) {
        definitionStale = definitionStale || event.all || event.catalogs.includes(props.id)
        return true
      }
      const shown = new Set((result.value?.rows ?? []).map((row) => row.entityId))
      return event.entities.some(
        (entity) => shown.has(entity.id) || family.value.size === 0 || family.value.has(entity.metatypeId),
      )
    }
    if (event.type === 'metamodel_updated' || event.type === 'access_changed' || event.type === 'resync') {
      definitionStale = true
      if (event.type !== 'access_changed') cells.forgetTypes()
      return true
    }
    return false
  },
  async reload() {
    let requests = 0
    if (definitionStale) {
      const id = props.id
      const fetchFn = backgroundFetch(props.fetchFn)
      definitionStale = false
      let current
      try {
        current = await fetchCatalog(id, fetchFn)
      } catch (error) {
        definitionStale = true
        throw error
      }
      requests += 1
      if (id !== props.id) {
        return requests
      }
      if (busy()) {
        // a dialog was opened meanwhile: it keeps the definition it started with
        definitionStale = true
        throw new RetryLater(0)
      }
      if (!current) {
        state.value = 'not-found'
        return requests
      }
      catalog.value = current
      await loadFamily(fetchFn)
      requests += 1
    }
    const before = fingerprints(result.value?.rows ?? [])
    requests += await reloadRows()
    const changed = changedKeys(before, fingerprints(result.value?.rows ?? []))
    // the first rows of the table are no news, and a removed row is simply gone
    highlight.mark(changed)
    if (changed.length > 0) {
      highlight.announce(t('live.updated', { count: changed.length }, changed.length))
    }
    return requests
  },
  busy,
})
onMounted(loadCatalog)
watch(() => props.id, loadCatalog)
</script>

<template>
  <div class="flex flex-col gap-6 p-8">
    <UButton
      to="/catalogs"
      data-testid="back-to-catalogs"
      icon="i-lucide-arrow-left"
      color="neutral"
      variant="ghost"
      :label="t('catalogs.title')"
      class="self-start"
    />

    <UAlert
      v-if="state === 'not-found'"
      data-testid="catalog-not-found"
      color="neutral"
      variant="subtle"
      :title="t('catalog.notFound')"
      :description="t('catalog.notFoundHint')"
    />
    <UAlert
      v-if="state === 'failed'"
      data-testid="catalog-failure"
      color="error"
      variant="subtle"
      :description="failure ?? t('catalog.loadFailed')"
    />

    <template v-if="state === 'loaded' && catalog">
      <LiveStatus :announcement="highlight.announcement.value" />
      <header class="flex flex-col gap-2">
        <div class="flex flex-wrap items-center gap-3">
          <h1 data-testid="catalog-title" class="text-2xl font-semibold text-highlighted">{{ catalog.name }}</h1>
          <UBadge
            data-testid="catalog-scope"
            :color="catalog.scope === 'personal' ? 'neutral' : 'primary'"
            variant="subtle"
            :label="catalog.scope === 'personal' ? t('catalogs.personal') : t('catalogs.shared')"
          />
          <PresenceParticipants :people="presence.people.value" />
          <div class="ms-auto flex flex-wrap items-start gap-2">
            <UButton
              v-if="canCapture"
              ref="newButton"
              data-testid="new-entity"
              icon="i-lucide-plus"
              :loading="captureLoading"
              :aria-label="t('catalog.newEntity.action', { type: metatypeName })"
              :title="t('catalog.newEntity.action', { type: metatypeName })"
              @click="startNew"
            />
            <PlaceInNavigation
              v-if="canPlace"
              :placement="{ itemType: 'catalog', referenceId: catalog.id, name: catalog.name }"
              :fetch-fn="fetchFn"
            />
            <PlaceInNavigation v-if="rowPlacement" ref="rowPlace" :placement="rowPlacement" :trigger="false" :fetch-fn="fetchFn" />
            <CatalogExportButton :run="exportRun" />
            <UButton
              v-if="canConfigure"
              data-testid="configure-columns"
              icon="i-lucide-columns-3"
              color="neutral"
              variant="outline"
              :label="t('catalog.columns.configure')"
              @click="configuring = true"
            />
            <UButton
              v-if="canConfigure"
              data-testid="configure-joins"
              icon="i-lucide-git-merge"
              color="neutral"
              variant="outline"
              :label="t('catalog.joins.title')"
              @click="joining = true"
            />
            <UButton
              v-if="canShare"
              data-testid="share-catalog"
              icon="i-lucide-users"
              color="neutral"
              variant="outline"
              :label="t('catalog.share.action')"
              @click="askShare"
            />
            <UButton
              v-if="canConfigure"
              data-testid="delete-catalog"
              icon="i-lucide-trash-2"
              color="error"
              variant="outline"
              :label="t('catalog.delete.action')"
              @click="deleting = true"
            />
          </div>
        </div>
        <p data-testid="catalog-type" class="text-muted">{{ metatypeName }}</p>
        <p v-if="catalog.description" class="text-default">{{ catalog.description }}</p>
      </header>

      <div v-if="shown" class="flex flex-col gap-2">
        <CatalogViews
          :catalog-id="catalog.id"
          :catalog-version="catalog.version"
          :views="catalog.savedViews"
          :state="{ viewId: view.viewId, filters: view.filters, filterMode: view.filterMode, modes: view.modes, sort: view.sort }"
          :columns="viewColumns"
          :can-configure="canConfigure"
          :fetch-fn="fetchFn"
          @apply="(saved) => afterCell(() => applyView(saved))"
          @leave="(...given) => afterCell(() => leaveView(...given))"
          @changed="viewsChanged"
          @reload="reloadCatalog"
        />
        <CatalogFilterBar
          :catalog-id="catalog.id"
          :catalog-version="catalog.version"
          :columns="filterColumns"
          :filters="view.filters"
          :mode="view.filterMode"
          :saved-filters="catalog.savedFilters"
          :can-save="canConfigure"
          :value-label="valueLabel"
          :fetch-fn="fetchFn"
          @change="(filters, mode) => afterCell(() => changeFilters(filters, mode))"
          @apply="(saved) => afterCell(() => applySaved(saved))"
          @saved="filterSaved"
          @reload="reloadCatalog"
        />
        <p v-if="filterHint" data-testid="filter-hint" class="text-sm text-muted">{{ filterHint }}</p>
        <USwitch
          v-if="canRestore"
          data-testid="show-deleted"
          class="self-start"
          :model-value="view.deleted"
          :label="t('catalog.showDeleted')"
          @update:model-value="(on: boolean) => afterCell(() => switchDeleted(on))"
        />
        <RestoreNotice v-if="notice" :notice="notice" />
      </div>

      <UAlert v-if="captureFailed" data-testid="new-entity-unavailable" color="error" variant="subtle" role="alert" :description="t('catalog.newEntity.typeFailed')" />
      <p role="status" class="text-sm text-muted" :class="{ 'sr-only': !captured }" data-testid="new-entity-saved">
        {{ captured ? t(captured.shown ? 'catalog.newEntity.saved' : 'catalog.newEntity.savedNotShown', { name: captured.name }) : '' }}
      </p>
      <CatalogTable
        v-if="shown"
        ref="table"
        :edit="canWrite ? cells : undefined"
        :fetch-fn="fetchFn"
        :capturing="draft.open.value"
        :empty-hint="canCapture ? t('catalog.noEntriesCapture') : undefined"
        :result="shown"
        :loading="querying"
        :primary-label="metatypeName"
        :placeable="placeableRows"
        :restorable="canRestore"
        :highlighted="highlight.marked"
        @restore="askRestore"
        @place="placeRow"
        @sort="(sort) => afterCell(() => showView(sort, 0))"
        @page="(page) => afterCell(() => showView(view.sort, page))"
        @mode="(joinId, mode) => afterCell(() => switchMode(joinId, mode))"
      >
        <template #new-row="{ columnCount }">
          <NewEntityRow
            ref="newRow"
            :draft="draft"
            :result="shown"
            :column-count="columnCount"
            :type-name="metatypeName"
            :fetch-fn="fetchFn"
            @save="saveNew"
            @anyway="saveAnyway"
            @discard="discardNew"
            @jump="focusNew"
            @focus="selectNew"
          />
        </template>
      </CatalogTable>
      <Teleport :to="propertiesHost ?? 'body'" :disabled="!inFrame">
        <NewEntityPanel v-if="draft.open.value" v-show="newPanelShown" ref="newPanel" :draft="draft" :type-name="metatypeName" :fetch-fn="fetchFn" @save="saveNew(false)" @discard="discardNew" />
      </Teleport>

      <RestoreEntityDialog v-model:open="restoreOpen" :target="restoring" :fetch-fn="fetchFn" @restored="restored" @conflict="restoreConflict" />

      <UModal v-model:open="configuring" :title="t('catalog.columns.title')" :ui="{ content: 'sm:max-w-3xl' }">
        <template #body>
          <CatalogColumnsDialog
            :key="catalog.version"
            :catalog="catalog"
            :definitions="definitions"
            :fetch-fn="fetchFn"
            @saved="columnsSaved"
            @reload="reloadCatalog"
            @cancel="configuring = false"
          />
        </template>
      </UModal>

      <UModal v-model:open="deleting" :title="t('catalog.delete.title')">
        <template #body>
          <CatalogDeleteDialog
            :key="catalog.version"
            :catalog="catalog"
            :fetch-fn="fetchFn"
            @deleted="catalogDeleted"
            @reload="reloadCatalog"
            @cancel="deleting = false"
          />
        </template>
      </UModal>

      <UModal v-model:open="sharing" :title="t('catalog.share.title')">
        <template #body>
          <div class="flex flex-col gap-4" data-testid="catalog-share-dialog">
            <p class="text-sm">{{ t('catalog.share.text', { name: catalog.name }) }}</p>
            <UAlert v-if="shareFailure" data-testid="catalog-share-failure" color="error" variant="subtle" role="alert" :description="shareFailure" />
            <div class="flex justify-end gap-2">
              <UButton data-testid="catalog-share-cancel" color="neutral" variant="ghost" :label="t('common.cancel')" @click="sharing = false" />
              <UButton data-testid="catalog-share-ok" :loading="shareWorking" :label="t('catalog.share.action')" @click="share" />
            </div>
          </div>
        </template>
      </UModal>

      <UModal v-model:open="joining" :title="t('catalog.joins.title')" :ui="{ content: 'sm:max-w-3xl' }">
        <template #body>
          <CatalogJoinsDialog
            :key="catalog.version"
            :catalog="catalog"
            :definitions="definitions"
            :fetch-fn="fetchFn"
            @changed="joinsChanged"
            @reload="reloadCatalog"
            @close="joining = false"
          />
        </template>
      </UModal>
    </template>
  </div>
</template>
