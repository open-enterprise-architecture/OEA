<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { rejectsCursor } from '../../../shared/api/cursors'
import {
  type EntityHistory,
  type EntityVersion,
  type EntityVersionChange,
  type EntityVersionDiff,
  type EntityVersionState,
  type HistoryFilter,
  type HistoryQuery,
  type HistoryReader,
} from '../api/history'
import { rateLimitMessage, RequestRejected } from '../../../shared/api/problem'
import HistoryFrame from './HistoryFrame.vue'
import VersionDiff from './VersionDiff.vue'
import VersionState from './VersionState.vue'
import { currentLanguage } from '../../../i18n'
import { label, labelKeys } from '../../../i18n/labels'

// The timeline of an entity (SCR-026 "Change history" and the tab "History" of SCR-051; design D3 of us-071-portal-entity-lineage-history):
// the versions of an entity newest first, each with its number, local time, person and the labels of the fields
// it changed, without values. A field the reader may not read carries the badge "Restricted"; the
// creation is "Created". Filters by period and person; "Load more" appends the next page.
// Values (US-099, US-100; design D5 of us-099-version-diff): a version expands to its diff
// against its predecessor and offers its complete state; "Compare" selects two versions and shows
// their net diff in a panel. Versions are immutable, so diffs and states are loaded once.
// The reads come from an injected `reader`, the work-area or the portal operations. With `actions` the versions offer the
// restore (US-101 to US-106; the page opens its dialogs on `restore` and `partialRestore`) and the open issues are named;
// without them the timeline is read-only and shows the markers of restored versions as text. The filter and the expanded
// version are `v-model`s, so that the portal keeps them in the URL.
// Layout (US-170, design D6 of us-170-main-window): `timeline` (default) is the layout of the portal tab, with "Show complete state".
// `split` is the page SCR-026: the timeline on the right and the complete state at the selected version on the left (read once per
// version, `selectedVersion` keeps the choice in the URL). Selecting a version expands its diff; a group entry selects its newest
// version; in the compare mode the left column shows the comparison; a filter that lists the version no more selects the newest listed.
const props = defineProps<{
  entityId: number
  reader: HistoryReader
  actions: boolean
  /** whether the reader may restore: the buttons exist only with `actions` and this */
  canRestore?: boolean
  layout?: 'split' | 'timeline'
}>()
const emit = defineEmits<{
  loaded: [history: EntityHistory, versions: EntityVersion[]]
  restore: [version: number]
  partialRestore: [version: number]
}>()
const filter = defineModel<HistoryFilter>('filter', { default: () => ({ actor: '-', from: '', to: '' }) })
const expandedVersion = defineModel<number | undefined>('expandedVersion')
/** the version chosen, as the URL names it; only in the layout `split` */
const selectedVersion = defineModel<number | undefined>('selectedVersion')
const { t } = useI18n()

const PAGE_SIZE = 50
const ALL = '-'

const history = ref<EntityHistory>()
const versions = ref<EntityVersion[]>([])
const page = ref(0)
const nextCursor = ref<string | null>(null)
const loaded = ref(false)
const loading = ref(false)
const loadingMore = ref(false)
const notFound = ref(false)
const failure = ref<string>()
const expanded = reactive<Record<number, boolean>>({})
const diffs = reactive<Record<number, EntityVersionDiff>>({})
const states = reactive<Record<number, EntityVersionState>>({})
const shownStates = reactive<Record<number, boolean>>({})
const detailFailures = reactive<Record<number, string>>({})
const stateFailures = reactive<Record<number, string>>({})
const comparing = ref(false)
const selected = ref<number[]>([])
const comparison = ref<EntityVersionDiff>()
const compareFailure = ref<string>()

const filtered = computed(() => filter.value.actor !== ALL || filter.value.from !== '' || filter.value.to !== '')
const periodInvalid = computed(() => filter.value.from !== '' && filter.value.to !== '' && filter.value.from > filter.value.to)
const total = computed(() => history.value?.page.totalElements ?? 0)
// only the creation exists: the empty state names it (US-098 AC3)
const unchanged = computed(() => !filtered.value && total.value === 1 && versions.value[0]?.version === 1)
const split = computed(() => props.layout === 'split')
const restorable = computed(() => props.actions && props.canRestore === true)

const actorItems = computed(() => [
  { label: t('history.allPersons'), value: ALL },
  ...(history.value?.actors ?? []).map((actor) => ({ label: actor.name, value: String(actor.id) })),
])

/** The start of the `from` day and the end of the `to` day in the local time zone, as instants. */
function query(): HistoryQuery {
  return {
    actorId: filter.value.actor !== ALL ? Number(filter.value.actor) : undefined,
    from: filter.value.from ? new Date(`${filter.value.from}T00:00:00`).toISOString() : undefined,
    to: filter.value.to ? new Date(`${filter.value.to}T23:59:59.999`).toISOString() : undefined,
    pageSize: PAGE_SIZE,
  }
}

function fail(error: unknown) {
  const rejection = error instanceof RequestRejected ? error.rejection : undefined
  if (rejection?.status === 404) {
    notFound.value = true
  } else {
    failure.value = rateLimitMessage(rejection) ?? t('history.loadFailed')
  }
}

async function load() {
  if (periodInvalid.value) return
  loading.value = true
  try {
    const first = await props.reader.history(props.entityId, query())
    history.value = first
    versions.value = first.versions
    page.value = 0
    nextCursor.value = first.nextCursor
    failure.value = undefined
    emit('loaded', first, versions.value)
  } catch (error) {
    fail(error)
  } finally {
    loading.value = false
  }
}

async function loadMore() {
  if (!nextCursor.value) return
  loadingMore.value = true
  const next = page.value + 1
  try {
    let result
    try {
      result = await props.reader.history(props.entityId, { ...query(), page: next, cursor: nextCursor.value })
    } catch (error) {
      // the cursor is no longer valid, e.g. after a restart of the backend: the page number applies
      if (!(error instanceof RequestRejected && rejectsCursor(error.rejection))) throw error
      result = await props.reader.history(props.entityId, { ...query(), page: next })
    }
    const known = new Set(versions.value.map((version) => version.version))
    versions.value = [...versions.value, ...result.versions.filter((version) => !known.has(version.version))]
    history.value = result
    page.value = next
    nextCursor.value = result.nextCursor
    failure.value = undefined
    emit('loaded', result, versions.value)
  } catch (error) {
    fail(error)
  } finally {
    loadingMore.value = false
  }
}

onMounted(async () => {
  await load()
  loaded.value = true
})

watch(filter, () => load())

function detailMessage(error: unknown): string {
  return rateLimitMessage(error instanceof RequestRejected ? error.rejection : undefined) ?? t('history.detailFailed')
}

/** Expands or collapses a version; its diff against the predecessor is loaded once. */
async function toggle(version: number) {
  expanded[version] = !expanded[version]
  if (expanded[version] && split.value) selectedVersion.value = version
  if (expanded[version]) expandedVersion.value = version
  else if (expandedVersion.value === version) expandedVersion.value = undefined
  if (!expanded[version] || version < 2 || diffs[version]) return
  delete detailFailures[version]
  try {
    diffs[version] = await props.reader.compare(props.entityId, version - 1, version)
  } catch (error) {
    detailFailures[version] = detailMessage(error)
  }
}

// a version named from outside (the URL of the portal) opens once the timeline holds it
watch([expandedVersion, versions], () => {
  const version = expandedVersion.value
  if (version !== undefined && !expanded[version] && versions.value.some((entry) => entry.version === version)) void toggle(version)
})

/** Shows or hides the complete state of a version; it is loaded once. */
async function toggleState(version: number) {
  shownStates[version] = !shownStates[version]
  if (!shownStates[version] || states[version]) return
  delete detailFailures[version]
  try {
    states[version] = await props.reader.version(props.entityId, version)
  } catch (error) {
    detailFailures[version] = detailMessage(error)
  }
}

/** Selects a version for the comparison; a third one replaces the version selected first. */
function select(version: number, checked: boolean) {
  const next = selected.value.filter((candidate) => candidate !== version)
  if (checked) next.push(version)
  if (next.length > 2) next.shift()
  selected.value = next
}

const range = computed(() => {
  if (selected.value.length < 2) return undefined
  const [from, to] = [...selected.value].sort((a, b) => a - b)
  return { from: from!, to: to! }
})

watch(range, async (current) => {
  comparison.value = undefined
  compareFailure.value = undefined
  if (!current) return
  try {
    const result = await props.reader.compare(props.entityId, current.from, current.to)
    // a later selection may have replaced this one meanwhile
    if (range.value?.from === current.from && range.value?.to === current.to) comparison.value = result
  } catch (error) {
    compareFailure.value = detailMessage(error)
  }
})

watch(comparing, (active) => {
  if (!active) selected.value = []
})

/** The version whose state shows: the chosen one when the timeline lists it, else the newest listed. */
const shownVersion = computed(() => {
  const chosen = selectedVersion.value
  if (chosen !== undefined && versions.value.some((entry) => entry.version === chosen)) return chosen
  return versions.value[0]?.version
})
const shownEntry = computed(() => versions.value.find((entry) => entry.version === shownVersion.value))
const shownState = computed(() => (shownVersion.value !== undefined ? states[shownVersion.value] : undefined))

// the chosen version is the newest listed one when the URL names none, an invalid one or one the filter hides
watch([shownVersion, loaded], ([version]) => {
  if (split.value && loaded.value && version !== selectedVersion.value) selectedVersion.value = version
})

watch(
  shownVersion,
  async (version) => {
    if (!split.value || version === undefined || states[version]) return
    delete stateFailures[version]
    try {
      const loadedState = await props.reader.version(props.entityId, version)
      states[version] = loadedState
    } catch (error) {
      stateFailures[version] = detailMessage(error)
    }
  },
  { immediate: true },
)

/** A click on a version selects it and expands its diff against the predecessor (split layout). */
function choose(version: number) {
  if (!split.value) return
  selectedVersion.value = version
  if (!expanded[version]) void toggle(version)
}

/** A click on the entry, not on a control in it. */
function chooseFromEntry(event: MouseEvent, version: number) {
  if ((event.target as HTMLElement).closest('button, a, input, [role="checkbox"], [role="button"]')) return
  choose(version)
}

/** The group entry expands its group and selects its newest version. */
function toggleGroup(version: EntityVersion) {
  const group = version.sessionGroup!
  groupOpen[group.id] = !groupOpen[group.id]
  if (groupOpen[group.id]) choose(version.version)
}

/** After a restore: the timeline is reloaded with the new version; the diffs stay valid. */
/** Reads the newest page again and then as many further pages as were loaded, so that a new version shows and the list keeps its length (design D8 of us-173-work-area-tabs). */
async function refresh() {
  const shown = versions.value.length
  await load()
  while (versions.value.length < shown && nextCursor.value) {
    const before = versions.value.length
    await loadMore()
    if (versions.value.length === before) break
  }
}

defineExpose({ reload: load, refresh })

/** The labels of the fields of a partial restore, for its marker. */
function restoredLabels(version: EntityVersion): string {
  return (version.restoredFields ?? [])
    .map((field) => fieldLabel({ ...field, isSystemField: ['name', 'description', 'isLogical'].includes(field.field) }))
    .join(', ')
}

function fieldLabel(change: EntityVersionChange): string {
  if (change.isSystemField) return t(`history.fields.${change.field}`)
  return label(labelKeys.property(change.field), change.label)
}

function time(value: string): string {
  return new Intl.DateTimeFormat(currentLanguage(), { dateStyle: 'medium', timeStyle: 'short' }).format(new Date(value))
}

/** The local date as YYYY-MM-DD. */
function day(value: string): string {
  const date = new Date(value)
  return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')}`
}

// The versions that one author wrote through one version of a diagram form one entry (US-162, design D7 of
// us-162-diagram-co-editing): the newest one shows with a group line; the others show on "Show".
const groupOpen = reactive<Record<number, boolean>>({})

function firstOfGroup(version: EntityVersion): boolean {
  return versions.value.find((entry) => entry.sessionGroup?.id === version.sessionGroup?.id) === version
}

function hiddenInGroup(version: EntityVersion): boolean {
  const group = version.sessionGroup
  return group != null && group.versionCount > 1 && !groupOpen[group.id] && !firstOfGroup(version)
}

function groupLabel(version: EntityVersion): string {
  const group = version.sessionGroup!
  return group.diagramName
    ? t('history.sessionGroup.inDiagram', { count: group.versionCount, diagram: group.diagramName })
    : t('history.sessionGroup.inSession', { count: group.versionCount })
}
</script>

<template>
  <UEmpty
    v-if="notFound"
    data-testid="history-not-found"
    icon="i-lucide-search-x"
    :title="t('history.notFound')"
    :description="t('history.notFoundHint')"
  />
  <UAlert v-if="failure && !history" data-testid="history-failure" color="error" variant="subtle" :description="failure" />

  <HistoryFrame v-if="history" :split="split" :state-label="split && shownEntry ? t('history.stateHeading', { version: shownEntry.version, time: time(shownEntry.changedAt), person: shownEntry.changedBy.name }) : undefined">
    <UAlert
      v-if="actions && history.openIssues.length > 0"
      data-testid="history-open-issues"
      color="warning"
      variant="subtle"
      icon="i-lucide-triangle-alert"
      :title="t('history.openIssues.title')"
    >
      <template #description>
        <p>{{ t('history.openIssues.intro') }}</p>
        <ul class="mt-1 flex flex-col gap-1">
          <li v-for="issue in history.openIssues" :key="issue.id" :data-testid="`history-open-issue-${issue.id}`">
            {{ issue.label }} – {{ t(`solutions.goLive.openIssues.kind.${issue.kind}`) }} –
            <RouterLink :to="`/solutions/${issue.solutionId}`" class="text-primary underline">{{ issue.solutionName }}</RouterLink>
          </li>
        </ul>
      </template>
    </UAlert>

    <div class="flex flex-wrap items-end gap-3" data-testid="history-filters">
      <UFormField :label="t('history.person')">
        <USelect :model-value="filter.actor" @update:model-value="(value: string) => (filter = { ...filter, actor: value })" data-testid="history-person" :aria-label="t('history.person')" :items="actorItems" class="w-56" />
      </UFormField>
      <UFormField :label="t('history.from')">
        <UInput :model-value="filter.from" @update:model-value="(value: string | number | undefined) => (filter = { ...filter, from: String(value ?? '') })" data-testid="history-from" type="date" />
      </UFormField>
      <UFormField :label="t('history.to')" :error="periodInvalid ? t('history.periodInvalid') : undefined">
        <UInput :model-value="filter.to" @update:model-value="(value: string | number | undefined) => (filter = { ...filter, to: String(value ?? '') })" data-testid="history-to" type="date" />
      </UFormField>
      <UButton
        v-if="!unchanged"
        data-testid="history-compare"
        class="ms-auto"
        color="neutral"
        :variant="comparing ? 'solid' : 'outline'"
        icon="i-lucide-git-compare"
        :aria-pressed="comparing"
        :label="comparing ? t('history.compareDone') : t('history.compare')"
        @click="comparing = !comparing"
      />
    </div>

    <UCard v-if="comparing && !split" data-testid="history-compare-panel">
      <template #header>
        <h2 class="font-semibold text-highlighted">
          {{ range ? t('history.compareTitle', { from: range.from, to: range.to }) : t('history.compare') }}
        </h2>
      </template>
      <p v-if="!range" data-testid="history-compare-hint" class="text-sm text-muted">{{ t('history.compareHint') }}</p>
      <UAlert v-else-if="compareFailure" data-testid="history-compare-failure" color="error" variant="subtle" :description="compareFailure" />
      <VersionDiff v-else-if="comparison" :changes="comparison.changes" />
    </UCard>

    <UAlert v-if="failure" data-testid="history-failure" color="error" variant="subtle" :description="failure" />
    <slot name="notice" />

    <UEmpty
      v-if="unchanged && history.created"
      data-testid="history-unchanged"
      icon="i-lucide-history"
      :title="t('history.unchanged', { date: day(history.created.changedAt), person: history.created.changedBy.name })"
    />
    <UEmpty
      v-else-if="loaded && total === 0"
      data-testid="history-empty"
      icon="i-lucide-filter-x"
      :title="t('history.noMatch')"
    />

    <ol v-else class="flex flex-col gap-3 border-s-2 border-default ps-4" data-testid="history-versions">
      <li v-for="version in versions" v-show="!hiddenInGroup(version)" :key="version.version">
        <div v-if="version.sessionGroup && firstOfGroup(version) && version.sessionGroup.versionCount > 1" class="mb-2 flex flex-wrap items-center gap-2" :data-testid="`history-group-${version.sessionGroup.id}`">
          <UBadge color="info" variant="subtle" icon="i-lucide-users" :label="groupLabel(version)" />
          <UButton
            color="neutral"
            variant="ghost"
            size="xs"
            :icon="groupOpen[version.sessionGroup.id] ? 'i-lucide-chevron-up' : 'i-lucide-chevron-down'"
            :aria-expanded="groupOpen[version.sessionGroup.id] === true"
            :label="groupOpen[version.sessionGroup.id] ? t('history.sessionGroup.hide') : t('history.sessionGroup.show', { count: version.sessionGroup.versionCount })"
            :data-testid="`history-group-toggle-${version.sessionGroup.id}`"
            @click="toggleGroup(version)"
          />
        </div>
        <article
          :data-testid="`history-version-${version.version}`"
          class="flex flex-col gap-2 rounded-lg border bg-default p-4"
          :class="[split && shownVersion === version.version ? 'border-primary ring-1 ring-primary' : 'border-default', split ? 'cursor-pointer' : '']"
          :aria-current="split && shownVersion === version.version ? 'true' : undefined"
          @click="split ? chooseFromEntry($event, version.version) : undefined"
        >
          <header class="flex flex-wrap items-center gap-x-3 gap-y-1">
            <UCheckbox
              v-if="comparing"
              :data-testid="`history-select-${version.version}`"
              :model-value="selected.includes(version.version)"
              :aria-label="t('history.select', { version: version.version })"
              @update:model-value="(checked: boolean | 'indeterminate') => select(version.version, checked === true)"
            />
            <h2 class="font-semibold text-highlighted">
              {{ version.version === 1 ? t('history.created') : t('history.version', { version: version.version }) }}
            </h2>
            <time data-testid="history-time" :datetime="version.changedAt" class="text-sm text-muted">{{ time(version.changedAt) }}</time>
            <span data-testid="history-actor" class="text-sm">{{ version.changedBy.name }}</span>
            <UBadge
              v-if="version.restoredFromVersion"
              :data-testid="`history-restored-from-${version.version}`"
              color="info"
              variant="subtle"
              icon="i-lucide-rotate-ccw"
              :label="
                version.restoredFields
                  ? t('partialRestore.restoredFrom', {
                      version: version.restoredFromVersion,
                      fields: restoredLabels(version),
                    })
                  : t('restore.restoredFrom', { version: version.restoredFromVersion })
              "
            />
            <UButton
              v-if="restorable && version.version !== history.currentVersion"
              :data-testid="`history-restore-${version.version}`"
              class="ms-auto"
              color="neutral"
              variant="outline"
              size="xs"
              icon="i-lucide-rotate-ccw"
              :label="t('restore.action')"
              @click="emit('restore', version.version)"
            />
            <UButton
              v-if="restorable && version.version !== history.currentVersion"
              :data-testid="`history-partial-restore-${version.version}`"
              color="neutral"
              variant="outline"
              size="xs"
              icon="i-lucide-list-checks"
              :label="t('partialRestore.action')"
              @click="emit('partialRestore', version.version)"
            />
            <UButton
              :data-testid="`history-toggle-${version.version}`"
              :class="restorable && version.version !== history.currentVersion ? '' : 'ms-auto'"
              color="neutral"
              variant="ghost"
              size="xs"
              :icon="expanded[version.version] ? 'i-lucide-chevron-up' : 'i-lucide-chevron-down'"
              :aria-expanded="expanded[version.version] === true"
              :aria-controls="`history-details-${version.version}`"
              :label="expanded[version.version] ? t('history.hideDetails') : t('history.details')"
              @click="toggle(version.version)"
            />
          </header>
          <ul v-if="version.changes.length > 0" class="flex flex-wrap gap-2" :aria-label="t('history.changedFields')">
            <li v-for="change in version.changes" :key="change.field" :data-testid="`history-change-${change.field}`">
              <UBadge
                v-if="change.restricted"
                data-testid="history-restricted"
                color="neutral"
                variant="outline"
                icon="i-lucide-lock"
                :label="`${fieldLabel(change)} · ${t('history.restricted')}`"
              />
              <UBadge v-else color="neutral" variant="subtle" :label="fieldLabel(change)" />
            </li>
          </ul>
          <p v-else-if="version.version > 1" data-testid="history-no-fields" class="text-sm text-muted italic">{{ t('history.noFields') }}</p>
          <p v-if="version.reason" :data-testid="`history-reason-${version.version}`" class="text-sm text-muted">
            {{ t('restore.reasonShown', { reason: version.reason }) }}
          </p>
          <div
            v-if="expanded[version.version]"
            :id="`history-details-${version.version}`"
            :data-testid="`history-details-${version.version}`"
            class="flex flex-col gap-3 border-t border-default pt-3"
          >
            <UAlert
              v-if="detailFailures[version.version]"
              data-testid="history-detail-failure"
              color="error"
              variant="subtle"
              :description="detailFailures[version.version]"
            />
            <VersionDiff v-if="version.version > 1 && diffs[version.version]" :changes="diffs[version.version]!.changes" />
            <div v-if="!split">
              <UButton
                :data-testid="`history-show-state-${version.version}`"
                color="neutral"
                variant="link"
                icon="i-lucide-file-text"
                :label="shownStates[version.version] ? t('history.hideState') : t('history.showState', { version: version.version })"
                @click="toggleState(version.version)"
              />
            </div>
            <VersionState v-if="!split && shownStates[version.version] && states[version.version]" :state="states[version.version]!" />
          </div>
        </article>
      </li>
    </ol>

    <div v-if="total > 0 && !unchanged" class="flex flex-wrap items-center justify-between gap-3">
      <p data-testid="history-shown" class="text-sm text-muted">{{ t('history.shown', { shown: versions.length, total }) }}</p>
      <UButton
        v-if="nextCursor"
        data-testid="history-more"
        color="neutral"
        variant="outline"
        icon="i-lucide-chevrons-down"
        :loading="loadingMore"
        :label="t('history.more')"
        @click="loadMore"
      />
    </div>

    <template #state>
      <template v-if="split">
        <UCard v-if="comparing" data-testid="history-compare-panel">
          <template #header>
            <h2 class="font-semibold text-highlighted">
              {{ range ? t('history.compareTitle', { from: range.from, to: range.to }) : t('history.compare') }}
            </h2>
          </template>
          <p v-if="!range" data-testid="history-compare-hint" class="text-sm text-muted">{{ t('history.compareHint') }}</p>
          <UAlert v-else-if="compareFailure" data-testid="history-compare-failure" color="error" variant="subtle" :description="compareFailure" />
          <VersionDiff v-else-if="comparison" :changes="comparison.changes" />
        </UCard>
        <p v-else-if="!shownEntry" data-testid="history-state-none" class="text-sm text-muted">{{ t('history.noVersion') }}</p>
        <template v-else>
          <div class="flex flex-wrap items-center gap-2">
            <h2 class="text-base font-semibold text-highlighted" data-testid="history-state-heading">
              {{ t('history.stateHeading', { version: shownEntry.version, time: time(shownEntry.changedAt), person: shownEntry.changedBy.name }) }}
            </h2>
            <UBadge
              data-testid="history-state-kind"
              :color="shownEntry.version === history.currentVersion ? 'primary' : 'neutral'"
              variant="subtle"
              :label="shownEntry.version === history.currentVersion ? t('history.currentLabel') : t('history.earlierLabel')"
            />
          </div>
          <UAlert v-if="stateFailures[shownEntry.version]" data-testid="history-state-failure" color="error" variant="subtle" :description="stateFailures[shownEntry.version]" />
          <p v-else-if="!shownState" data-testid="history-state-loading" class="text-sm text-muted">{{ t('entityDetails.loading') }}</p>
          <VersionState v-else :state="shownState" hide-title />
        </template>
      </template>
    </template>
  </HistoryFrame>
</template>
