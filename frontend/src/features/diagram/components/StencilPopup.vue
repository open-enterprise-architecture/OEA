<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { rateLimitMessage } from '../../../shared/api/problem'
import { isDeletionPending } from '../../../shared/state/pendingDeletion'
import { CANVAS_LIMITS, type DiagramEntity } from '../api/diagramView'
import { entitiesNamed, knownContaining, POPUP_DEBOUNCE_MS, POPUP_MATCHES, sameName, searchOfType } from '../state/stencilSearch'

// The pop-up of a stencil (SCR-021, US-171; design D4, D5, D7 and D8 of us-171-stencil-list): it asks for the name of a new element, offers up to 8
// existing entities of the type and points out an entity of the same name before a new one is created. It is a non-modal dialog inside the canvas
// surface, so that the place of the drop stays visible. Until the person chooses, nothing exists: the canvas gets one event, `create` or `existing`.
// While the search cannot reach the server it lists the entities the page knows. The canvas places the shape; this component asks and checks.
const props = defineProps<{
  diagramId: string
  fetchFn?: typeof fetch
  type: { id: string; name: string }
  /** the place of the drop in px of the surface, and the size of the surface */
  anchor: { x: number; y: number }
  bounds: { width: number; height: number }
  /** editing is impossible for a moment (reconnecting, merge, restore): the buttons are disabled, the pop-up stays */
  disabled?: boolean
  /** the entities the page knows, for the list without a connection */
  known: DiagramEntity[]
  /** the shapes an entity has on the diagram */
  shapesOf: (entityId: number) => string[]
  /** the new shapes of this canvas that the server has not confirmed, so that they have no entity to use */
  unconfirmed: { shapeId: string; name: string; metatypeId: string }[]
}>()
const emit = defineEmits<{
  create: [name: string]
  existing: [entity: DiagramEntity]
  show: [target: { entityId: number } | { shapeId: string }]
  cancel: []
}>()
const { t } = useI18n()

const uid = Math.random().toString(36).slice(2, 8)
const titleId = `stencil-popup-title-${uid}`
const listId = `stencil-popup-list-${uid}`
const inputId = `stencil-popup-name-${uid}`

type Phase = 'type' | 'same' | 'unchecked' | 'onDiagram'
const root = ref<HTMLElement>()
const text = ref('')
const trimmed = computed(() => text.value.trim())
const matches = ref<DiagramEntity[]>([])
const total = ref(0)
const searching = ref(false)
const searched = ref(false)
const offline = ref(false)
const failure = ref<string>()
const active = ref(-1)
const phase = ref<Phase>('type')
const same = ref<DiagramEntity[]>([])
const sameShapes = ref<{ shapeId: string; name: string }[]>([])
const picked = ref<DiagramEntity>()
const checking = ref(false)
/** the results of the searches of this pop-up, for the list without a connection */
const seen = new Map<number, DiagramEntity>()
let timer: ReturnType<typeof setTimeout> | undefined
let generation = 0
let checkGeneration = 0

const more = computed(() => Math.max(0, total.value - matches.value.length))
const selectable = computed(() => matches.value.map((entity, index) => ({ entity, index })).filter((entry) => !isDeletionPending(entry.entity.id)))
const listShown = computed(() => phase.value === 'type' && matches.value.length > 0)
const announcement = computed(() => {
  if (phase.value !== 'type' || !searched.value || searching.value || failure.value) return ''
  return t('diagrams.stencils.popup.found', matches.value.length + more.value)
})

function allKnown(): DiagramEntity[] {
  const all = new Map<number, DiagramEntity>(seen)
  props.known.forEach((entity) => all.set(entity.id, entity))
  return [...all.values()]
}

async function run() {
  const current = ++generation
  const asked = trimmed.value
  searching.value = true
  const outcome = await searchOfType(props.diagramId, props.type.id, asked, props.fetchFn)
  if (current !== generation) return
  searching.value = false
  searched.value = true
  active.value = -1
  failure.value = undefined
  if (outcome.kind === 'found') {
    offline.value = false
    outcome.items.forEach((entity) => seen.set(entity.id, entity))
    matches.value = outcome.items
    total.value = outcome.total
  } else if (outcome.kind === 'offline') {
    offline.value = true
    const list = knownContaining(allKnown(), props.type.id, asked)
    matches.value = list.slice(0, POPUP_MATCHES)
    total.value = list.length
  } else {
    matches.value = []
    total.value = 0
    failure.value = rateLimitMessage(outcome.rejection) ?? t('diagrams.canvas.searchFailed')
  }
}

watch(text, () => {
  clearTimeout(timer)
  // another text starts over: the notice about the old name does not apply any more, a check in flight is dropped
  phase.value = 'type'
  picked.value = undefined
  // an entity chosen for the old text is no choice for the new one: Enter must not take it
  active.value = -1
  checkGeneration++
  checking.value = false
  if (trimmed.value === '') {
    generation++
    searching.value = false
    searched.value = false
    matches.value = []
    total.value = 0
    failure.value = undefined
    return
  }
  timer = setTimeout(() => void run(), POPUP_DEBOUNCE_MS)
})

function focusName() {
  root.value?.querySelector<HTMLInputElement>(`#${inputId}`)?.focus()
}

function focusPrimary() {
  void nextTick(() => root.value?.querySelector<HTMLElement>('[data-primary="true"]')?.focus())
}

function localSameShapes(name: string) {
  return props.unconfirmed.filter((entry) => entry.metatypeId === props.type.id && sameName(entry.name, name)).map((entry) => ({ shapeId: entry.shapeId, name: entry.name }))
}

/** "Create" and Enter without a chosen entity: asks for the name first (design D5), then creates. */
async function create() {
  const name = trimmed.value
  if (props.disabled || checking.value || name === '' || name.length > CANVAS_LIMITS.entityName) return
  clearTimeout(timer)
  const current = ++checkGeneration
  checking.value = true
  const outcome = await entitiesNamed(props.diagramId, props.type.id, name, props.fetchFn)
  if (current !== checkGeneration) return
  checking.value = false
  if (outcome.kind === 'refused') {
    phase.value = 'unchecked'
    focusPrimary()
    return
  }
  const named = outcome.kind === 'found' ? outcome.items : knownContaining(allKnown(), props.type.id, name).filter((entity) => sameName(entity.name, name))
  const local = localSameShapes(name)
  if (named.length > 0 || local.length > 0) {
    same.value = named.slice(0, POPUP_MATCHES)
    sameShapes.value = local
    phase.value = 'same'
    focusPrimary()
    return
  }
  if (outcome.kind === 'offline' && !offline.value) {
    // Enter was faster than the search: say first that the repository cannot be searched, the next "Create" creates (design D8)
    await run()
    if (offline.value) return
    return void create()
  }
  emit('create', name)
}

/** "Back" from the question about a second shape: to the name, with the focus in the field. */
function back() {
  phase.value = 'type'
  picked.value = undefined
  void nextTick(focusName)
}

function createAnyway() {
  if (props.disabled || trimmed.value === '') return
  emit('create', trimmed.value)
}

function use(entity: DiagramEntity) {
  if (props.disabled || isDeletionPending(entity.id)) return
  if (props.shapesOf(entity.id).length > 0) {
    picked.value = entity
    phase.value = 'onDiagram'
    focusPrimary()
    return
  }
  emit('existing', entity)
}

function move(step: 1 | -1) {
  const list = selectable.value
  if (list.length === 0) return
  const at = list.findIndex((entry) => entry.index === active.value)
  const next = at < 0 ? (step === 1 ? 0 : list.length - 1) : (at + step + list.length) % list.length
  active.value = list[next]!.index
}

function inputKey(event: KeyboardEvent) {
  if (event.key === 'ArrowDown' && listShown.value) {
    event.preventDefault()
    move(1)
  } else if (event.key === 'ArrowUp' && listShown.value) {
    event.preventDefault()
    move(-1)
  } else if (event.key === 'Enter') {
    event.preventDefault()
    const chosen = matches.value[active.value]
    if (chosen) use(chosen)
    else void create()
  }
}

/** Every key stays in the pop-up: the panel of the canvas, the move of the selected shape and Ctrl+Z do not see it; Escape closes only the pop-up. */
function rootKey(event: KeyboardEvent) {
  event.stopPropagation()
  if (event.key === 'Escape') {
    event.preventDefault()
    emit('cancel')
  }
}

// the place: at the drop, moved so far that the whole pop-up lies in the surface
const size = ref({ width: 0, height: 0 })
let observer: ResizeObserver | undefined
function measure() {
  const el = root.value
  if (el) size.value = { width: el.offsetWidth, height: el.offsetHeight }
}
const MARGIN = 8
const place = computed(() => {
  const width = Math.min(size.value.width || 320, Math.max(0, props.bounds.width - 2 * MARGIN))
  const left = Math.max(MARGIN, Math.min(props.anchor.x, props.bounds.width - width - MARGIN))
  const top = Math.max(MARGIN, Math.min(props.anchor.y, props.bounds.height - size.value.height - MARGIN))
  return { left: `${Math.round(left)}px`, top: `${Math.round(top)}px` }
})

onMounted(() => {
  measure()
  if (typeof ResizeObserver !== 'undefined' && root.value) {
    observer = new ResizeObserver(measure)
    observer.observe(root.value)
  }
  void nextTick(focusName)
})
onBeforeUnmount(() => {
  clearTimeout(timer)
  generation++
  checkGeneration++
  observer?.disconnect()
})

const sameTitle = computed(() => (same.value.length + sameShapes.value.length > 1 ? t('diagrams.stencils.popup.sameMany', { name: trimmed.value, count: same.value.length + sameShapes.value.length }) : t('diagrams.stencils.popup.same', { name: trimmed.value })))
const primaryIndex = computed(() => same.value.findIndex((entity) => !isDeletionPending(entity.id)))
</script>

<template>
  <div
    ref="root"
    role="dialog"
    aria-modal="false"
    :aria-labelledby="titleId"
    class="absolute z-30 flex w-80 max-w-[calc(100%-1rem)] flex-col gap-2 rounded-md border border-accented bg-default p-3 text-sm shadow-lg"
    :style="place"
    data-testid="stencil-popup"
    @keydown="rootKey"
  >
    <h2 :id="titleId" class="font-semibold text-highlighted">{{ t('diagrams.stencils.popup.title', { type: type.name }) }}</h2>
    <label :for="inputId" class="text-xs font-medium text-toned">{{ t('diagrams.stencils.popup.name') }}</label>
    <UInput
      :id="inputId"
      v-model="text"
      size="sm"
      role="combobox"
      autocomplete="off"
      :maxlength="CANVAS_LIMITS.entityName"
      aria-autocomplete="list"
      :aria-expanded="listShown"
      :aria-controls="listId"
      :aria-activedescendant="active >= 0 ? `${listId}-${active}` : undefined"
      :aria-describedby="`${listId}-hint`"
      data-testid="stencil-popup-name"
      @keydown="inputKey"
    />
    <p :id="`${listId}-hint`" class="text-xs text-muted">{{ t('diagrams.stencils.popup.hint', { type: type.name }) }}</p>

    <template v-if="phase === 'type'">
      <p v-if="offline" class="text-xs text-warning" role="status" data-testid="stencil-popup-offline">{{ t('diagrams.stencils.popup.offline') }}</p>
      <p v-if="failure" class="text-xs text-error" role="alert" data-testid="stencil-popup-failure">{{ failure }}</p>
      <p class="sr-only" role="status" data-testid="stencil-popup-count">{{ announcement }}</p>
      <ul v-show="listShown" :id="listId" role="listbox" :aria-label="t('diagrams.stencils.popup.list', { type: type.name })" class="flex max-h-60 flex-col overflow-y-auto" data-testid="stencil-popup-matches">
        <li
          v-for="(entity, index) in matches"
          :id="`${listId}-${index}`"
          :key="entity.id"
          role="option"
          :aria-selected="active === index"
          :aria-disabled="isDeletionPending(entity.id) ? 'true' : undefined"
          class="flex cursor-pointer items-center gap-2 rounded-md px-2 py-1.5 aria-disabled:cursor-not-allowed aria-disabled:text-muted aria-disabled:opacity-60"
          :class="active === index ? 'bg-elevated ring-1 ring-primary' : 'hover:bg-elevated aria-disabled:hover:bg-transparent'"
          :data-testid="`stencil-popup-match-${entity.id}`"
          @click="use(entity)"
        >
          <span class="min-w-0 flex-1 truncate">{{ entity.name }}</span>
          <span v-if="isDeletionPending(entity.id)" class="shrink-0 text-xs text-warning" :data-testid="`stencil-popup-pending-${entity.id}`">{{ t('diagrams.offline.deletionPending') }}</span>
          <span v-else class="shrink-0 rounded-sm bg-elevated px-1 text-[10px] font-medium uppercase text-toned">{{ t('diagrams.stencils.popup.existing') }}</span>
        </li>
      </ul>
      <p v-if="more > 0" class="text-xs text-muted" data-testid="stencil-popup-more">{{ t('diagrams.stencils.popup.more', { count: more }) }}</p>
      <div class="flex justify-end gap-2">
        <UButton color="neutral" variant="ghost" size="sm" :label="t('common.cancel')" data-testid="stencil-popup-cancel" @click="emit('cancel')" />
        <UButton size="sm" :label="t('diagrams.stencils.popup.create')" :disabled="disabled || trimmed === ''" :loading="checking" data-testid="stencil-popup-create" @click="create" />
      </div>
    </template>

    <template v-else-if="phase === 'same'">
      <div class="flex flex-col gap-2 rounded-md border border-warning p-2" role="alert" data-testid="stencil-popup-same">
        <p class="font-medium">{{ sameTitle }}</p>
        <p class="text-xs text-muted">{{ t('diagrams.stencils.popup.sameHint') }}</p>
        <ul class="flex flex-col gap-1">
          <li v-for="(entity, index) in same" :key="entity.id" class="flex items-center gap-2">
            <span class="min-w-0 flex-1 truncate" :class="isDeletionPending(entity.id) ? 'text-muted opacity-60' : ''">{{ entity.name }}</span>
            <span v-if="isDeletionPending(entity.id)" class="shrink-0 text-xs text-warning" :data-testid="`stencil-popup-pending-${entity.id}`">{{ t('diagrams.offline.deletionPending') }}</span>
            <UButton
              v-else
              size="xs"
              color="neutral"
              variant="outline"
              :label="t('diagrams.stencils.popup.useExisting')"
              :aria-label="t('diagrams.stencils.popup.useExistingNamed', { name: entity.name })"
              :disabled="disabled"
              :data-primary="index === primaryIndex ? 'true' : undefined"
              :data-testid="`stencil-popup-use-${entity.id}`"
              @click="use(entity)"
            />
          </li>
          <li v-for="entry in sameShapes" :key="entry.shapeId" class="flex items-center gap-2">
            <span class="min-w-0 flex-1 truncate">{{ entry.name }}</span>
            <span class="shrink-0 text-xs text-muted">{{ t('diagrams.stencils.popup.unsaved') }}</span>
            <UButton
              size="xs"
              color="neutral"
              variant="outline"
              :label="t('diagrams.stencils.popup.show')"
              :aria-label="t('diagrams.stencils.popup.showNamed', { name: entry.name })"
              :data-primary="primaryIndex < 0 && sameShapes[0] === entry ? 'true' : undefined"
              :data-testid="`stencil-popup-show-${entry.shapeId}`"
              @click="emit('show', { shapeId: entry.shapeId })"
            />
          </li>
        </ul>
        <div class="flex justify-end gap-2">
          <UButton color="neutral" variant="ghost" size="sm" :label="t('common.cancel')" data-testid="stencil-popup-cancel" @click="emit('cancel')" />
          <UButton color="neutral" variant="outline" size="sm" :label="t('diagrams.stencils.popup.createAnyway')" :disabled="disabled" data-testid="stencil-popup-create-anyway" @click="createAnyway" />
        </div>
      </div>
    </template>

    <template v-else-if="phase === 'unchecked'">
      <div class="flex flex-col gap-2 rounded-md border border-warning p-2" role="alert" data-testid="stencil-popup-unchecked">
        <p class="font-medium">{{ t('diagrams.stencils.popup.unchecked') }}</p>
        <div class="flex justify-end gap-2">
          <UButton color="neutral" variant="ghost" size="sm" :label="t('common.cancel')" data-testid="stencil-popup-cancel" @click="emit('cancel')" />
          <UButton color="neutral" variant="outline" size="sm" :label="t('diagrams.stencils.popup.createAnyway')" :disabled="disabled" data-testid="stencil-popup-create-anyway" @click="createAnyway" />
          <UButton size="sm" :label="t('diagrams.stencils.popup.checkAgain')" :disabled="disabled" data-primary="true" data-testid="stencil-popup-check-again" @click="create" />
        </div>
      </div>
    </template>

    <template v-else-if="phase === 'onDiagram' && picked">
      <div class="flex flex-col gap-2 rounded-md border border-info p-2" role="alert" data-testid="stencil-popup-on-diagram">
        <p class="font-medium">{{ t('diagrams.stencils.popup.onDiagram', { name: picked.name }) }}</p>
        <div class="flex flex-wrap justify-end gap-2">
          <UButton color="neutral" variant="ghost" size="sm" :label="t('diagrams.stencils.popup.back')" data-testid="stencil-popup-back" @click="back" />
          <UButton color="neutral" variant="outline" size="sm" :label="t('diagrams.stencils.popup.second')" :disabled="disabled" data-testid="stencil-popup-second" @click="emit('existing', picked)" />
          <UButton size="sm" :label="t('diagrams.stencils.popup.show')" data-primary="true" data-testid="stencil-popup-show" @click="emit('show', { entityId: picked.id })" />
        </div>
      </div>
    </template>
  </div>
</template>
