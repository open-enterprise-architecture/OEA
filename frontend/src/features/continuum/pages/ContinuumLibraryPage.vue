<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { fetchPropertyDefinitions } from '../../metamodel/api/metamodel'
import { fetchContinuumModel, partId, type ContinuumModel } from '../../metamodel/api/continuumModel'
import { listBuildingBlocks, CONTINUUM_LIMITS, type ContinuumBuildingBlock, type ContinuumKind } from '../api/continuum'
import { label, labelKeys } from '../../../i18n/labels'
import { session } from '../../../shared/state/session'
import { useEntityDetails } from '../../../shared/state/entityDetails'
import EntityName from '../../../shared/components/EntityName.vue'
import ImportedBadge from '../../../shared/components/ImportedBadge.vue'
import ContinuumTabs from '../components/ContinuumTabs.vue'
import NewBuildingBlockDialog from '../components/NewBuildingBlockDialog.vue'
import { useRefreshWhenShown } from '../../../shared/workspace/refresh'

// The library of the Enterprise Continuum (SCR-034, UC-17, US-107, US-108; design D6 of us-107-continuum-building-blocks): one
// column per value of the continuum level in its order and "No level", each with its first 50 building blocks as cards and
// "Load more". Kind and name filter are kept in the URL. The page offers "New building block" to holders of entity:write
// and no edit or delete action: building blocks are entities and are edited where every entity is.
const props = defineProps<{ fetchFn?: typeof fetch }>()
const { t } = useI18n()
const route = useRoute()
const router = useRouter()
const { open } = useEntityDetails()

interface Column {
  key: string
  /** the filter `level`: the ID of the value, or `none` */
  level: string
  label: string
  items: ContinuumBuildingBlock[]
  nextCursor: string | null
  loading: boolean
  failed: boolean
  loaded: boolean
}

const KINDS = ['abb', 'sbb', 'pattern', 'referenceArchitecture'] as const
const ALL = 'all'

function text(value: unknown): string {
  const first = Array.isArray(value) ? value[0] : value
  return typeof first === 'string' ? first : ''
}

const kind = ref<string>((KINDS as readonly string[]).includes(text(route.query.kind)) ? text(route.query.kind) : ALL)
const nameText = ref(text(route.query.q).slice(0, CONTINUUM_LIMITS.nameFilter))

const model = ref<ContinuumModel>()
const columns = ref<Column[]>([])
const failure = ref<string>()
const loadingModel = ref(true)
const creating = ref(false)
const created = ref(false)

const permissions = computed(() => new Set(session.me?.permissions.map((entry) => entry.permission) ?? []))
const canWrite = computed(() => permissions.value.has('entity:write'))
const canRead = computed(() => permissions.value.has('entity:read'))
const canConfigure = computed(() => permissions.value.has('metamodel:write'))
const complete = computed(
  () =>
    model.value !== undefined &&
    (KINDS.some((entry) => model.value![entry].metatypeId !== null)) &&
    model.value.continuumLevel.propertyDefId !== null,
)
const empty = computed(() => columns.value.length > 0 && columns.value.every((column) => column.loaded && column.items.length === 0 && !column.failed))
const filtered = computed(() => kind.value !== ALL || nameText.value.length > 0)

// only the kinds whose part of the continuum model is set (design D6 of us-109-patterns-reference-architectures)
const kindItems = computed(() => [
  { label: t('continuum.kind.all'), value: ALL },
  ...KINDS.filter((entry) => model.value?.[entry].metatypeId).map((entry) => ({ label: t(`continuum.kind.${entry}`), value: entry })),
])

// a request of an older filter must not overwrite the columns of the newer one
let generation = 0

async function loadColumn(column: Column, more: boolean, current: number) {
  column.loading = true
  column.failed = false
  try {
    const outcome = await listBuildingBlocks(
      {
        ...(kind.value !== ALL ? { kind: kind.value as ContinuumKind } : {}),
        level: column.level,
        ...(nameText.value ? { q: nameText.value } : {}),
        ...(more && column.nextCursor ? { cursor: column.nextCursor } : {}),
      },
      props.fetchFn,
    )
    if (current !== generation) return
    if (outcome.ok) {
      column.items = more ? [...column.items, ...outcome.value.items] : outcome.value.items
      column.nextCursor = outcome.value.nextCursor
    } else {
      column.failed = true
    }
  } catch {
    if (current === generation) column.failed = true
  } finally {
    if (current === generation) {
      column.loading = false
      column.loaded = true
    }
  }
}

async function loadAll() {
  const current = ++generation
  await Promise.all(
    columns.value.map((column) => {
      column.items = []
      column.nextCursor = null
      column.loaded = false
      return loadColumn(column, false, current)
    }),
  )
}

/** Every column reads as many pages as it shows, with the filters of now; a failure keeps the lists (design D8 of us-173-work-area-tabs). */
async function readAgain(isCurrent: () => boolean) {
  if (!complete.value) return
  const current = generation
  const fresh = await Promise.all(
    columns.value.map(async (column) => {
      const wanted = column.items.length
      let items: typeof column.items = []
      let cursor: string | null = null
      do {
        const outcome = await listBuildingBlocks(
          {
            ...(kind.value !== ALL ? { kind: kind.value as ContinuumKind } : {}),
            level: column.level,
            ...(nameText.value ? { q: nameText.value } : {}),
            ...(cursor ? { cursor } : {}),
          },
          props.fetchFn,
        )
        if (!outcome.ok) throw new Error('rejected')
        items = [...items, ...outcome.value.items]
        cursor = outcome.value.nextCursor
      } while (items.length < wanted && cursor)
      return { items, cursor }
    }),
  )
  // the filters changed meanwhile: the newer read of the person wins
  if (current !== generation || !isCurrent()) return
  columns.value.forEach((column, index) => {
    column.items = fresh[index]!.items
    column.nextCursor = fresh[index]!.cursor
  })
}

async function load() {
  loadingModel.value = true
  try {
    const [read, definitions] = await Promise.all([fetchContinuumModel(props.fetchFn), fetchPropertyDefinitions(props.fetchFn)])
    model.value = read
    const levelId = partId(read, 'continuumLevel')
    const levels = [...(definitions.find((definition) => definition.id === levelId)?.enumValues ?? [])].sort((a, b) => a.sortOrder - b.sortOrder)
    columns.value = [
      ...levels.map((level) => ({ key: level.id, level: level.id, label: label(labelKeys.enumValue(level.id), level.value) })),
      { key: 'none', level: 'none', label: t('continuum.noLevel') },
    ].map((column) => ({ ...column, items: [], nextCursor: null, loading: false, failed: false, loaded: false }))
    failure.value = undefined
    if (complete.value) await loadAll()
  } catch {
    failure.value = t('continuum.loadFailed')
  } finally {
    loadingModel.value = false
  }
}

// the filters are kept in the URL; the name is queried after a pause in typing
let timer: ReturnType<typeof setTimeout> | undefined
function keepInUrl() {
  const query: Record<string, string> = {}
  if (kind.value !== ALL) query.kind = kind.value
  if (nameText.value) query.q = nameText.value
  void router.replace({ query })
}
useRefreshWhenShown(readAgain, { busy: () => columns.value.some((column) => column.loading) || timer !== undefined })
watch(kind, () => {
  keepInUrl()
  if (complete.value) void loadAll()
})
// the input is rendered again when more than the limit was set, so that it shows the shortened text
const nameKey = ref(0)
watch(nameText, (value) => {
  if (value.length > CONTINUUM_LIMITS.nameFilter) {
    nameText.value = value.slice(0, CONTINUUM_LIMITS.nameFilter)
    nameKey.value += 1
    return
  }
  keepInUrl()
  clearTimeout(timer)
  timer = setTimeout(() => {
    if (complete.value) void loadAll()
  }, 300)
})
onBeforeUnmount(() => clearTimeout(timer))

function showDetails(block: ContinuumBuildingBlock, event: Event) {
  open({ entityId: block.entityId, name: block.name }, { opener: event.currentTarget as HTMLElement })
}

async function onCreated() {
  creating.value = false
  created.value = true
  await loadAll()
}

function refined(block: ContinuumBuildingBlock): string {
  const names = block.refines.map((entry) => entry.name).join(', ')
  const rest = block.refinesCount - block.refines.length
  return rest > 0 ? `${names} ${t('continuum.card.more', { count: rest })}` : names
}

function implemented(block: ContinuumBuildingBlock): string {
  return listed(block.implements, block.implementsCount)
}

function listed(entries: { name: string }[], count: number): string {
  const names = entries.map((entry) => entry.name).join(', ')
  const rest = count - entries.length
  return rest > 0 ? `${names} ${t('continuum.card.more', { count: rest })}` : names
}

/** The governance status is shown for ABBs, SBBs and reference architectures; a pattern has none. */
function hasStatus(block: ContinuumBuildingBlock): boolean {
  return block.kind !== 'pattern'
}

const BADGE: Record<ContinuumKind, 'primary' | 'success' | 'info' | 'warning'> = { abb: 'primary', sbb: 'success', pattern: 'info', referenceArchitecture: 'warning' }

onMounted(load)
</script>

<template>
  <div class="flex flex-col gap-4 p-4 @xl:p-8" data-testid="continuum-library">
    <div class="flex flex-wrap items-start justify-between gap-3">
      <div class="flex flex-col gap-1">
        <h1 class="text-2xl font-semibold text-highlighted">{{ t('continuum.title') }}</h1>
        <p class="text-sm text-muted">{{ t('continuum.intro') }}</p>
      </div>
      <div class="flex flex-wrap gap-2">
        <UButton v-if="canConfigure" to="/continuum/import" color="neutral" variant="outline" icon="i-lucide-package-plus" :label="t('packageImport.action')" data-testid="block-import" />
        <UButton v-if="canWrite && complete" icon="i-lucide-plus" :label="t('continuum.new.open')" data-testid="block-new" @click="creating = true" />
      </div>
    </div>

    <ContinuumTabs v-if="canRead" />

    <UAlert v-if="failure" data-testid="continuum-load-failure" color="error" variant="subtle" :description="failure" />
    <UAlert
      v-else-if="!loadingModel && !complete"
      data-testid="continuum-incomplete"
      color="warning"
      variant="subtle"
      :title="t('continuum.incomplete.title')"
      :description="t('continuum.incomplete.description')"
    >
      <template v-if="canConfigure" #actions>
        <UButton to="/metamodel/continuum" color="neutral" variant="outline" size="xs" :label="t('continuum.incomplete.link')" data-testid="continuum-incomplete-link" />
      </template>
    </UAlert>

    <template v-else-if="complete">
      <div class="flex flex-wrap items-end gap-3" role="search" :aria-label="t('continuum.filters')">
        <UFormField :label="t('continuum.filterKind')">
          <USelect v-model="kind" :items="kindItems" class="w-40" data-testid="continuum-kind" />
        </UFormField>
        <UFormField :label="t('continuum.filterName')">
          <UInput :key="nameKey" v-model="nameText" class="w-64" :maxlength="CONTINUUM_LIMITS.nameFilter" data-testid="continuum-name" />
        </UFormField>
      </div>

      <UAlert v-if="created" data-testid="block-created" color="success" variant="subtle" :description="t('continuum.new.created')" />

      <div v-if="empty && !filtered" class="flex flex-col items-start gap-3" data-testid="continuum-empty">
        <p class="text-muted">{{ t('continuum.empty') }}</p>
        <UButton v-if="canWrite" icon="i-lucide-plus" :label="t('continuum.new.open')" data-testid="block-new-empty" @click="creating = true" />
      </div>
      <p v-else-if="empty" class="text-muted" data-testid="continuum-no-match">{{ t('continuum.noMatch') }}</p>

      <div v-else class="grid gap-4 @3xl:grid-cols-2 @6xl:grid-cols-5" data-testid="continuum-columns">
        <section
          v-for="column in columns"
          :key="column.key"
          class="flex min-w-0 flex-col gap-2 rounded-md border border-default bg-muted/30 p-3"
          :data-testid="`continuum-column-${column.key}`"
          :aria-label="column.label"
        >
          <h2 class="font-semibold text-highlighted">{{ column.label }}</h2>
          <UAlert v-if="column.failed" color="error" variant="subtle" :description="t('continuum.columnFailed')" />
          <p v-else-if="column.loaded && column.items.length === 0" class="text-sm text-muted">{{ t('continuum.columnEmpty') }}</p>
          <ul class="flex flex-col gap-2">
            <li
              v-for="block in column.items"
              :key="block.entityId"
              class="flex flex-col gap-1 rounded-md border border-default bg-default p-3"
              :data-testid="`continuum-card-${block.entityId}`"
            >
              <div class="flex items-center justify-between gap-2">
                <EntityName :entity-id="block.entityId" :name="block.name" class="min-w-0 truncate font-medium text-highlighted" />
                <UBadge :color="BADGE[block.kind]" variant="subtle" size="sm">{{ t(`continuum.kind.${block.kind}`) }}</UBadge>
              </div>
              <div v-if="block.sourcePackage || block.withoutAbbReference || block.withoutComposition" class="flex flex-wrap items-center gap-1">
                <ImportedBadge :source-package="block.sourcePackage" />
                <span
                  v-if="block.withoutAbbReference"
                  role="img"
                  class="inline-flex items-center gap-1 text-sm text-warning"
                  data-testid="continuum-without-abb"
                  :aria-label="t('governance.withoutAbb')"
                  :title="t('governance.withoutAbb')"
                >
                  <UIcon name="i-lucide-triangle-alert" class="size-4 shrink-0" aria-hidden="true" />
                </span>
                <span
                  v-if="block.withoutComposition"
                  role="img"
                  class="inline-flex items-center gap-1 text-sm text-warning"
                  data-testid="continuum-without-composition"
                  :aria-label="t('governance.withoutComposition')"
                  :title="t('governance.withoutComposition')"
                >
                  <UIcon name="i-lucide-triangle-alert" class="size-4 shrink-0" aria-hidden="true" />
                </span>
              </div>
              <p v-if="block.kind === 'abb' && block.refinesCount > 0" class="text-sm text-muted" data-testid="continuum-refines">
                {{ t('continuum.card.refines', { names: refined(block) }) }}
              </p>
              <p v-if="block.kind === 'sbb' && block.implementsCount > 0" class="text-sm text-muted" data-testid="continuum-implements">
                {{ t('continuum.card.implements', { names: implemented(block) }) }}
              </p>
              <p v-if="block.kind === 'pattern' && block.relatedCount > 0" class="text-sm text-muted" data-testid="continuum-related">
                {{ t('continuum.card.related', { names: listed(block.related, block.relatedCount) }) }}
              </p>
              <p v-if="block.kind === 'referenceArchitecture' && block.composedOfAbbCount > 0" class="text-sm text-muted" data-testid="continuum-composed-abbs">
                {{ t('continuum.card.composedOfAbbs', { names: listed(block.composedOfAbbs, block.composedOfAbbCount) }) }}
              </p>
              <p v-if="block.kind === 'referenceArchitecture' && block.composedOfPatternCount > 0" class="text-sm text-muted" data-testid="continuum-composed-patterns">
                {{ t('continuum.card.composedOfPatterns', { names: listed(block.composedOfPatterns, block.composedOfPatternCount) }) }}
              </p>
              <p v-if="hasStatus(block)" class="text-sm" data-testid="continuum-status">
                <span class="text-muted">{{ t('continuum.card.status') }}: </span>
                <span v-if="block.governanceStatusRestricted" class="italic text-muted">{{ t('continuum.restricted') }}</span>
                <span v-else>{{ block.governanceStatus ?? t('continuum.card.noStatus') }}</span>
              </p>
              <p v-if="block.levelRestricted" class="text-sm italic text-muted" data-testid="continuum-level-restricted">
                {{ t('continuum.card.level') }}: {{ t('continuum.restricted') }}
              </p>
              <div>
                <UButton color="neutral" variant="link" size="xs" class="px-0" :label="t('entityDetails.show')" data-testid="continuum-details" @click="showDetails(block, $event)" />
              </div>
            </li>
          </ul>
          <UButton
            v-if="column.nextCursor"
            color="neutral"
            variant="outline"
            size="sm"
            :loading="column.loading"
            :label="t('continuum.loadMore')"
            :data-testid="`continuum-more-${column.key}`"
            @click="loadColumn(column, true, generation)"
          />
        </section>
      </div>
    </template>

    <UModal v-model:open="creating" :title="t('continuum.new.title')" :description="t('continuum.new.hint')">
      <template #body>
        <NewBuildingBlockDialog v-if="model" :model="model" :fetch-fn="fetchFn" @created="onCreated" @cancel="creating = false" />
      </template>
    </UModal>
  </div>
</template>
