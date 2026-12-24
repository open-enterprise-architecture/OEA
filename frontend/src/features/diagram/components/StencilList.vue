<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import PanelResizer, { type EdgeSpec } from '../../../shared/layout/PanelResizer.vue'
import {
  overStencilWidth,
  setStencilsCollapsed,
  setStencilWidth,
  STENCIL_LIMITS,
  STENCIL_STRIP,
  stencilPrefs,
  useStencilLayout,
} from '../state/stencilLayout'
import { filterStencils, type StencilGroup, type StencilType } from '../state/stencils'
import ShapeSymbol from './ShapeSymbol.vue'

// The stencil list beside the canvas (SCR-021, US-171; design D2 and D3 of us-171-stencil-list): the symbol and name of every element type the
// viewpoint allows, a search, the collapse to a strip and the width by mouse and keyboard. A type is placed by dragging it onto the canvas, by a
// click or by Enter. Below 440 px for list and canvas the strip stands beside the canvas and the list lies over it. The canvas decides what a
// choice does; this component keeps the list, its search and its layout.
const props = defineProps<{
  groups: StencilGroup[]
  /** the width of the canvas column in px, `undefined` while it is not measured */
  space?: number
  /** the type of the data a drag carries, so that only the canvas of this list takes it */
  dragType: string
  /** while editing is impossible for a moment the list stays but does nothing */
  disabled?: boolean
  /** the ID of the region the list belongs to, for `aria-controls` of the edge */
  controls: string
}>()
const emit = defineEmits<{ choose: [typeId: string] }>()
const { t } = useI18n()

const { beside, width, limit } = useStencilLayout(computed(() => props.space))
const search = ref('')
const overOpen = ref(false)
const panel = ref<HTMLElement>()
const root = ref<HTMLElement>()
/** the type that carries the tab stop of the list */
const active = ref<string>()

const groups = computed(() => filterStencils(props.groups, search.value))
const flat = computed<StencilType[]>(() => groups.value.flatMap((group) => group.types))
const count = computed(() => flat.value.length)
watch(flat, (list) => {
  if (!list.some((type) => type.id === active.value)) active.value = list[0]?.id
}, { immediate: true })

/** Whether the list is open: expanded beside the canvas, or opened over it. */
const open = computed(() => (beside.value ? !stencilPrefs.collapsed : overOpen.value))
const shownWidth = computed(() => (beside.value ? width.value : overStencilWidth(props.space, stencilPrefs.width)))
const edge = computed<EdgeSpec>(() => ({
  now: width.value,
  min: STENCIL_LIMITS.min,
  max: limit.value,
  default: STENCIL_LIMITS.default,
  set: (value: number) => setStencilWidth(value),
  valueText: (value: number) => t('mainWindow.resizer.value', { width: value }),
}))

function toggle() {
  if (beside.value) setStencilsCollapsed(!stencilPrefs.collapsed)
  else overOpen.value = !overOpen.value
  void nextTick(() => toggleButton()?.focus())
}

function toggleButton(): HTMLButtonElement | undefined {
  return root.value?.querySelector<HTMLButtonElement>('[data-testid="stencil-toggle"]') ?? undefined
}

function rowOf(typeId: string): HTMLButtonElement | undefined {
  return panel.value?.querySelector<HTMLButtonElement>(`[data-testid="stencil-${typeId}"]`) ?? undefined
}

/** Closes the list that lies over the canvas, the focus on the button of the strip; beside the canvas nothing changes. */
function closeOver(focus = true) {
  if (beside.value || !overOpen.value) return
  overOpen.value = false
  if (focus) void nextTick(() => toggleButton()?.focus())
}

function choose(type: StencilType) {
  if (props.disabled) return
  emit('choose', type.id)
}

function dragStart(event: DragEvent, type: StencilType) {
  if (props.disabled || !event.dataTransfer) {
    event.preventDefault()
    return
  }
  event.dataTransfer.setData(props.dragType, type.id)
  event.dataTransfer.effectAllowed = 'move'
}

function move(to: number) {
  const target = flat.value[Math.min(flat.value.length - 1, Math.max(0, to))]
  if (!target) return
  active.value = target.id
  void nextTick(() => rowOf(target.id)?.focus())
}

function rowKey(event: KeyboardEvent, index: number) {
  if (event.key === 'ArrowDown') move(index + 1)
  else if (event.key === 'ArrowUp') move(index - 1)
  else if (event.key === 'Home') move(0)
  else if (event.key === 'End') move(flat.value.length - 1)
  else return
  event.preventDefault()
}

function searchKey(event: KeyboardEvent) {
  if (event.key === 'ArrowDown' && flat.value.length > 0) {
    event.preventDefault()
    move(0)
  } else if (event.key === 'Escape') {
    if (search.value !== '') {
      event.preventDefault()
      search.value = ''
    } else if (!beside.value && overOpen.value) {
      event.preventDefault()
      closeOver()
    }
  }
}

function panelKey(event: KeyboardEvent) {
  if (event.key === 'Escape' && !beside.value && overOpen.value && (event.target as HTMLElement).dataset.testid !== 'stencil-search') {
    event.preventDefault()
    closeOver()
  }
}

/** Puts the focus on the stencil of a type, or on the button of the strip when the list is not open. */
function focusType(typeId: string | undefined) {
  const row = typeId !== undefined && open.value ? rowOf(typeId) : undefined
  if (row) row.focus()
  else toggleButton()?.focus()
}

defineExpose({ focusType, closeOver })

const stroke = (type: StencilType) => type.hint ?? 'var(--ui-text-muted)'
</script>

<template>
  <div ref="root" class="relative flex shrink-0" data-testid="stencil-list" :data-disabled="disabled ? 'true' : undefined" :data-mode="beside ? 'beside' : 'over'">
    <!-- the collapsed strip, and beside a canvas that is too narrow for the list -->
    <div v-if="!beside || !open" class="flex shrink-0 flex-col items-center rounded-s-md border border-e-0 border-accented bg-default py-1" :style="{ width: `${STENCIL_STRIP}px` }" data-testid="stencil-strip">
      <UButton
        color="neutral"
        variant="ghost"
        size="sm"
        :icon="open ? 'i-lucide-panel-left-close' : 'i-lucide-panel-left-open'"
        :aria-label="open ? t('diagrams.stencils.collapse') : t('diagrams.stencils.expand')"
        :aria-expanded="open"
        :aria-controls="`${controls}-stencils`"
        :title="open ? t('diagrams.stencils.collapse') : t('diagrams.stencils.expand')"
        data-testid="stencil-toggle"
        @click="toggle"
      />
    </div>
    <div v-if="open" :class="beside ? 'flex' : 'absolute inset-y-0 z-20 flex shadow-lg'" :style="beside ? undefined : { insetInlineStart: `${STENCIL_STRIP}px` }">
      <aside
        :id="`${controls}-stencils`"
        ref="panel"
        class="flex min-h-0 flex-col gap-2 border border-accented bg-default p-2"
        :class="beside ? 'rounded-s-md' : 'rounded-e-md'"
        :style="{ width: `${shownWidth}px` }"
        :aria-label="t('diagrams.stencils.title')"
        data-testid="stencil-panel"
        @keydown="panelKey"
      >
        <div class="flex items-center gap-1">
          <h2 class="min-w-0 flex-1 truncate text-sm font-semibold text-highlighted">{{ t('diagrams.stencils.title') }}</h2>
          <UButton
            v-if="beside"
            color="neutral"
            variant="ghost"
            size="xs"
            icon="i-lucide-panel-left-close"
            :aria-label="t('diagrams.stencils.collapse')"
            :aria-expanded="true"
            :aria-controls="`${controls}-stencils`"
            :title="t('diagrams.stencils.collapse')"
            data-testid="stencil-toggle"
            @click="toggle"
          />
        </div>
        <UInput
          v-model="search"
          size="xs"
          icon="i-lucide-search"
          :aria-label="t('diagrams.stencils.search')"
          :placeholder="t('diagrams.stencils.search')"
          :disabled="disabled"
          data-testid="stencil-search"
          @keydown="searchKey"
        />
        <p class="sr-only" aria-live="polite" aria-atomic="true" data-testid="stencil-count">{{ search.trim() === '' ? '' : t('diagrams.stencils.count', { count }, count) }}</p>
        <p v-if="groups.length === 0" class="px-1 text-xs text-muted" data-testid="stencil-none">{{ t('diagrams.stencils.none', { text: search.trim() }) }}</p>
        <div v-else class="flex min-h-0 flex-1 flex-col gap-2 overflow-y-auto" role="group" :aria-label="t('diagrams.stencils.types')" :aria-describedby="`${controls}-stencil-hint`">
          <div
            v-for="group in groups"
            :key="group.id ?? 'all'"
            class="flex flex-col gap-0.5"
            :role="group.id ? 'group' : undefined"
            :aria-labelledby="group.id ? `${controls}-stencil-group-${group.id}` : undefined"
            :data-testid="group.id ? `stencil-group-${group.id}` : undefined"
          >
            <h3 v-if="group.id" :id="`${controls}-stencil-group-${group.id}`" class="px-1 text-[11px] font-semibold uppercase text-toned">{{ t(`diagrams.bpmn.group.${group.id}`) }}</h3>
            <button
              v-for="type in group.types"
              :key="type.id"
              type="button"
              class="flex w-full items-center gap-2 rounded-md px-1.5 py-1 text-start text-sm text-default hover:bg-elevated focus-visible:outline-2 focus-visible:outline-primary aria-disabled:cursor-not-allowed aria-disabled:opacity-60 aria-disabled:hover:bg-transparent"
              :class="disabled ? '' : 'cursor-grab'"
              :tabindex="active === type.id ? 0 : -1"
              :draggable="disabled ? 'false' : 'true'"
              :aria-disabled="disabled ? 'true' : undefined"
              :title="type.name"
              :data-testid="`stencil-${type.id}`"
              @focus="active = type.id"
              @click="choose(type)"
              @keydown="rowKey($event, flat.indexOf(type))"
              @dragstart="dragStart($event, type)"
              @dragend="closeOver(false)"
            >
              <span class="relative flex h-5 w-8 shrink-0 items-center justify-center" aria-hidden="true" data-testid="stencil-symbol">
                <!-- an event is a circle and a gateway a diamond: they keep their shape in a square -->
                <span v-if="type.symbol" class="relative h-full" :class="type.symbol.kind === 'event' || type.symbol.kind === 'gateway' ? 'aspect-square' : 'w-full'">
                  <ShapeSymbol compact :symbol="type.symbol" :stroke="stroke(type)" />
                </span>
                <span v-else class="flex size-full items-center justify-center rounded-sm border-2 bg-default font-mono text-[9px] leading-none text-default" :style="{ borderColor: stroke(type) }">{{ type.abbreviation }}</span>
              </span>
              <span class="min-w-0 flex-1 truncate" data-testid="stencil-name">{{ type.name }}</span>
            </button>
          </div>
        </div>
        <p :id="`${controls}-stencil-hint`" class="sr-only">{{ t('diagrams.stencils.hint') }}</p>
      </aside>
      <PanelResizer v-if="beside" :controls="`${controls}-stencils`" :label="t('diagrams.stencils.resizer')" :edge="edge" test-id="resizer-stencils" />
    </div>
  </div>
</template>
