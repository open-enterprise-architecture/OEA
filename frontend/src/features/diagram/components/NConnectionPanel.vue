<script setup lang="ts">
import { computed, provide, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { CANVAS_LIMITS, fetchAllowedConnections, searchNConnectionTargets, type DiagramEntity, type DiagramNConnectionCount } from '../api/diagramView'
import { listEntityConnections, type EntityConnection } from '../../../shared/api/entityDetails'
import EntityName, { SELECT_ON_CLICK } from '../../../shared/components/EntityName.vue'
import { chipsOf, clickChip, type AddedNConnection, type NConnectionEdits, type RemovedNConnection } from '../state/nConnections'

// The panel of the n-connections of an edge (SCR-021, US-067, REQ-063; design D4 of us-066-lineage-view): the header
// "Source → Target (type)", a chip per connection type with its count, the connections of the active chips with "Load
// more", "Add" for holders of `entity:write` and "×" for holders of `entity:delete`. A new connection and a removal are
// unsaved changes of the diagram; they are marked here and saved with the layout. In the web portal (US-187) `read` is the operation of
// the portal: the panel then only reads, and a click on a name selects it for the properties panel beside.
const props = withDefaults(defineProps<{
  diagramId: string
  /** the connection of the edge; `undefined` while the edge is not saved */
  edgeConnectionId?: number
  metatypeId: string
  title: string
  metatypeName: string
  counts: DiagramNConnectionCount[]
  canAdd: boolean
  canRemove: boolean
  edits: NConnectionEdits
  fetchFn?: typeof fetch
  read?: typeof listEntityConnections
  /** `false` in the properties panel of the main window, which has no close button (US-170, design D7) */
  closable?: boolean
}>(), { closable: true })
const emit = defineEmits<{
  add: [added: Omit<AddedNConnection, 'key'>]
  remove: [removed: RemovedNConnection]
  undoAdd: [key: string]
  undoRemove: [connectionId: number]
  close: []
}>()
const { t } = useI18n()
// a click on a name here keeps the content of the panel; a double click or Enter opens the history (US-170, design D4)
provide(SELECT_ON_CLICK, props.read !== undefined)

// ── the chips ──
const all = computed(() => chipsOf(props.counts))
const active = ref<Set<string>>(new Set(all.value))
watch(all, (value) => (active.value = new Set(value)))
function chip(id: string) {
  active.value = clickChip(active.value, all.value, id)
}

// ── the entries of the active chips, per type ──
interface Listing {
  items: EntityConnection[]
  next?: string | null
  page: number
  loading: boolean
  loaded: boolean
  failed: boolean
}
const listings = reactive(new Map<string, Listing>())

function listingOf(id: string): Listing {
  if (!listings.has(id)) listings.set(id, { items: [], page: 0, loading: false, loaded: false, failed: false })
  return listings.get(id)!
}

async function load(id: string) {
  const listing = listingOf(id)
  if (props.edgeConnectionId === undefined || listing.loading) return
  listing.loading = true
  const outcome = await (props.read ?? listEntityConnections)(
    props.edgeConnectionId,
    id,
    'outgoing',
    { page: listing.loaded ? listing.page + 1 : 0, cursor: listing.next },
    props.fetchFn,
  )
  listing.loading = false
  if (outcome.ok) {
    listing.items = [...listing.items, ...outcome.value.items]
    listing.next = outcome.value.nextCursor
    listing.page = outcome.value.page.page
    listing.loaded = true
    listing.failed = false
  } else {
    listing.failed = true
  }
}

watch(
  [all, active],
  () => {
    for (const id of active.value) if (!listingOf(id).loaded && !listingOf(id).loading) void load(id)
  },
  { immediate: true },
)
watch(
  () => props.edgeConnectionId,
  () => listings.clear(),
)

const entries = computed(() => all.value.filter((id) => active.value.has(id)).flatMap((id) => listingOf(id).items))
const pendingAdded = computed(() => props.edits.added.filter((entry) => entry.edgeConnectionId === props.edgeConnectionId))
const removedIds = computed(() => new Set(props.edits.removed.map((entry) => entry.connectionId)))
const loadingAny = computed(() => [...active.value].some((id) => listingOf(id).loading))
const failedAny = computed(() => [...active.value].some((id) => listingOf(id).failed))
const nothing = computed(() => !loadingAny.value && entries.value.length === 0 && pendingAdded.value.length === 0)

// ── "Add": the connection types that may start at this connection, and the search of the targets ──
const adding = ref(false)
const types = ref<{ id: string; name: string }[]>([])
const typesLoaded = ref(false)
const typeId = ref<string>()
const term = ref('')
const found = ref<DiagramEntity[]>()
let searching = 0

async function startAdd() {
  adding.value = true
  if (!typesLoaded.value) {
    const outcome = await fetchAllowedConnections(props.metatypeId, undefined, props.fetchFn)
    types.value = outcome.ok ? outcome.value.options.map((option) => ({ id: option.connectionMetatype.id, name: option.connectionMetatype.name })) : []
    typesLoaded.value = true
  }
  typeId.value = types.value[0]?.id
}

async function search() {
  const current = ++searching
  if (!typeId.value) return
  const outcome = await searchNConnectionTargets(props.diagramId, typeId.value, term.value, props.fetchFn)
  if (current === searching) found.value = outcome.ok ? outcome.value.items : []
}
watch([term, typeId], () => {
  if (adding.value) void search()
})

function pick(entity: DiagramEntity) {
  const type = types.value.find((entry) => entry.id === typeId.value)
  if (!type || props.edgeConnectionId === undefined) return
  emit('add', { edgeConnectionId: props.edgeConnectionId, metatypeId: type.id, metatypeName: type.name, targetId: entity.id, targetName: entity.name, targetMetatypeName: entity.metatype.name })
  stopAdd()
}

function stopAdd() {
  adding.value = false
  term.value = ''
  found.value = undefined
}

function remove(entry: EntityConnection) {
  if (props.edgeConnectionId === undefined) return
  emit('remove', { connectionId: entry.id, version: entry.version, edgeConnectionId: props.edgeConnectionId, name: entry.name })
}
</script>

<template>
  <aside
    class="flex w-full flex-col gap-3 rounded-md border border-accented bg-default p-3 text-sm @3xl:w-96 @3xl:shrink-0"
    role="complementary"
    :aria-label="t('diagrams.nConnections.label')"
    data-testid="n-panel"
    @keydown.esc.stop="emit('close')"
  >
    <div class="flex items-start gap-2">
      <h2 class="min-w-0 flex-1 text-base font-semibold text-highlighted" data-testid="n-panel-title">{{ title }}<span v-if="metatypeName"> ({{ metatypeName }})</span></h2>
      <UButton v-if="closable" color="neutral" variant="ghost" size="xs" icon="i-lucide-x" :aria-label="t('diagrams.details.close')" data-testid="n-panel-close" @click="emit('close')" />
    </div>

    <div v-if="counts.length > 0" class="flex flex-wrap gap-1" role="group" :aria-label="t('diagrams.nConnections.chips')" data-testid="n-chips">
      <UButton
        v-for="count in counts"
        :key="count.metatypeId"
        size="xs"
        :color="active.has(count.metatypeId) ? 'primary' : 'neutral'"
        :variant="active.has(count.metatypeId) ? 'solid' : 'outline'"
        :aria-pressed="active.has(count.metatypeId)"
        :label="`${count.metatypeName} (${count.count})`"
        :data-testid="`n-chip-${count.metatypeId}`"
        @click="chip(count.metatypeId)"
      />
    </div>

    <p v-if="edgeConnectionId === undefined" class="text-xs text-muted" data-testid="n-panel-unsaved">{{ t('diagrams.nConnections.saveFirst') }}</p>
    <p v-if="loadingAny" class="text-muted" data-testid="n-panel-loading">{{ t('entityDetails.loading') }}</p>
    <p v-if="failedAny" class="text-error" role="alert" data-testid="n-panel-failed">{{ t('entityDetails.failed') }}</p>
    <p v-if="nothing" class="text-muted" data-testid="n-panel-none">{{ t('diagrams.nConnections.none') }}</p>

    <ul v-if="entries.length > 0 || pendingAdded.length > 0" class="flex flex-col gap-1" data-testid="n-entries">
      <li
        v-for="entry in entries"
        :key="entry.id"
        class="flex flex-wrap items-center gap-1 rounded-sm border border-default px-2 py-1"
        :class="removedIds.has(entry.id) ? 'opacity-60' : ''"
        :data-removed="removedIds.has(entry.id) ? 'true' : undefined"
        data-testid="n-entry"
      >
        <span :class="removedIds.has(entry.id) ? 'line-through' : ''" class="flex flex-wrap items-center gap-1">
          <EntityName :entity-id="entry.id" :name="`${entry.metatype.name} #${entry.id}`" connection />
          <span aria-hidden="true">{{ ' → ' }}</span>
          <EntityName :entity-id="entry.otherEnd.id" :name="entry.otherEnd.name" :connection="entry.otherEnd.connection" />
          <span class="text-xs text-muted">{{ ` (${entry.otherEnd.metatype.name}, ID ${entry.otherEnd.id})` }}</span>
        </span>
        <UButton v-if="removedIds.has(entry.id)" size="xs" color="neutral" variant="ghost" :label="t('diagrams.nConnections.keep')" data-testid="n-keep" @click="emit('undoRemove', entry.id)" />
        <UButton v-else-if="canRemove && edgeConnectionId !== undefined" size="xs" color="neutral" variant="ghost" icon="i-lucide-x" :aria-label="t('diagrams.nConnections.remove', { name: `${entry.metatype.name} #${entry.id}` })" data-testid="n-remove" @click="remove(entry)" />
      </li>
      <li v-for="entry in pendingAdded" :key="entry.key" class="flex flex-wrap items-center gap-1 rounded-sm border border-dashed border-accented px-2 py-1" data-unsaved="true" data-testid="n-entry-added">
        <span>{{ entry.metatypeName }} → {{ entry.targetName }} ({{ entry.targetMetatypeName }}, ID {{ entry.targetId }})</span>
        <UBadge size="sm" color="warning" variant="subtle" :label="t('diagrams.nConnections.unsaved')" />
        <UButton size="xs" color="neutral" variant="ghost" :label="t('diagrams.nConnections.undo')" data-testid="n-undo-add" @click="emit('undoAdd', entry.key)" />
      </li>
    </ul>

    <UButton
      v-for="id in all.filter((entry) => active.has(entry) && listingOf(entry).next)"
      :key="id"
      size="xs"
      color="neutral"
      variant="outline"
      class="self-start"
      :loading="listingOf(id).loading"
      :label="t('entityDetails.loadMore')"
      data-testid="n-more"
      @click="load(id)"
    />

    <div v-if="canAdd">
      <UButton
        v-if="!adding"
        size="xs"
        color="neutral"
        variant="outline"
        icon="i-lucide-plus"
        :disabled="edgeConnectionId === undefined"
        :label="t('diagrams.assignments.add')"
        data-testid="n-add"
        @click="startAdd"
      />
      <div v-else class="flex flex-col gap-2 rounded-md border border-accented p-2" data-testid="n-add-form">
        <p v-if="types.length === 0" class="text-muted" data-testid="n-add-no-types">{{ t('diagrams.nConnections.noTypes') }}</p>
        <template v-else>
          <UFormField :label="t('diagrams.nConnections.type')">
            <USelect v-model="typeId" :items="types.map((type) => ({ label: type.name, value: type.id }))" class="w-full" data-testid="n-add-type" />
          </UFormField>
          <UFormField :label="t('diagrams.nConnections.target')">
            <UInput v-model="term" class="w-full" :maxlength="CANVAS_LIMITS.search" data-testid="n-add-search" />
          </UFormField>
          <ul v-if="found && found.length > 0" class="max-h-40 overflow-y-auto rounded-md border border-accented" role="listbox" :aria-label="t('diagrams.nConnections.target')">
            <li v-for="entity in found" :key="entity.id" role="option" aria-selected="false">
              <button type="button" class="w-full px-2 py-1 text-start hover:bg-elevated" data-testid="n-add-option" @click="pick(entity)">{{ entity.name }} <span class="text-xs text-muted">({{ entity.metatype.name }})</span></button>
            </li>
          </ul>
          <p v-else-if="found" class="text-muted" data-testid="n-add-none">{{ t('lineage.startNone') }}</p>
        </template>
        <UButton size="xs" color="neutral" variant="ghost" :label="t('common.cancel')" data-testid="n-add-cancel" @click="stopAdd" />
      </div>
    </div>
  </aside>
</template>
