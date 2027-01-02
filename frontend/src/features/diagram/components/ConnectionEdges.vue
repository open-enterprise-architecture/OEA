<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { crossings, labelPointOf, pathOf, type Point, type Route } from '../state/routing'
import type { FlowStyle } from '../state/bpmnSymbols'
import { ptToPx } from '../state/canvasModel'

// The edges of the canvas (SCR-021, US-074 AC6; design D5 of us-074-diagram-connections): lines in their course (straight, right-angled
// or curved, US-122) through the bend points with an arrow at the target and the name of the connection, where two lines cross the upper one
// with a small arc over the lower one (design D4 of us-122-connection-routing), drawn into
// the viewport of the canvas in px. An edge is reached with Tab, selected with a click, Enter or
// Space. A click on the selected line sets a bend point, a click on a bend point removes it, dragging moves it, and a handle is reached with
// Tab and handles the arrow keys, Delete and the context menu key itself (US-123, design D2 to D4 of us-123-bend-points). The lines are
// computed from the shapes by the canvas (edgeModel.ts), in pt.
export interface EdgeDraw {
  id: string
  label: string
  hint?: string
  /** the drawn line in pt, from the source through the bend points to the target, in its course */
  route: Route
  /** the bend points of the edge in pt */
  bends: Point[]
  selected: boolean
  unsaved: boolean
  incomplete: string[]
  error?: string
  /** the viewpoint does not allow the type of the connection (design D2 of us-074-diagram-viewpoint-change) */
  conflict?: boolean
  /** a hierarchy line (design D4 of us-074-diagram-nesting): dashed, without an arrowhead and without a name */
  hierarchy?: boolean
  /** the line of a BPMN flow (design D3 of us-074-bpmn-process-diagrams): solid with a filled arrow, dashed with an open circle and arrow, dotted without an arrow; a data association (us-083-bpmn-data-objects D2) is dashed with an open arrow and no circle */
  flow?: FlowStyle
  /** the warning of a flow that breaks a pool rule (design D6): the text and a warning style; the save is not blocked */
  warning?: string
  /** the number of n-connections (ADR-010) with the unsaved changes; the indicator shows above 0 (us-066-lineage-view D4) */
  nCount?: number
  /** the n-connections of the edge have unsaved changes */
  nUnsaved?: boolean
}

const props = withDefaults(defineProps<{
  edges: EdgeDraw[]
  editable: boolean
  /** `false` draws the lines only: no hit area, focus, selection, menu or n-connection indicator (the embedded diagrams of the portal); a reader selects (US-187) */
  interactive?: boolean
  /** screen position to the position in the viewport of the canvas, in px */
  toFlow: (x: number, y: number) => Point
  /** the zoom of the canvas, so that the indicator keeps its size on the screen */
  zoom?: number
  /** the context menu of the canvas is open: a press then only closes it, so that it is not counted as on a selected line */
  menuOpen?: boolean
  /** a comment is placed or a note linked: a press on a line sets no bend point, also when its focus has ended that mode before the click */
  placing?: boolean
  /** the canvas holds a draft of a dragged bend point; when it is gone a drag in progress is over */
  dragging?: boolean
}>(), { interactive: true })
const emit = defineEmits<{
  select: [id: string]
  bendAdded: [id: string, point: Point]
  /** the pointer of a drag of a bend point, in pt and not snapped; the canvas keeps it as a draft */
  bendDrag: [id: string, index: number, point: Point]
  /** the drag ended at the draft */
  bendDrop: [id: string, index: number]
  /** the drag ended without a result (`pointercancel`) */
  bendCancel: []
  bendRemoved: [id: string, index: number]
  bendNudged: [id: string, index: number, key: 'ArrowLeft' | 'ArrowRight' | 'ArrowUp' | 'ArrowDown', major: boolean]
  /** the context menu of a handle, opened from the keyboard, at the screen position */
  bendMenu: [id: string, index: number, x: number, y: number]
  contextMenu: [id: string, event: MouseEvent]
  indicator: [id: string]
  /** a double click on the line; only the canvas of a reader opens something (US-187) */
  open: [id: string]
}>()
const { t } = useI18n()

interface Drawn extends EdgeDraw {
  d: string
  arrow: string
  /** the open arrowhead of a message flow */
  openArrow: string
  start: Point
  label_: { x: number; y: number }
  bendsPx: Point[]
}

function px(point: Point): Point {
  return { x: ptToPx(point.x), y: ptToPx(point.y) }
}

/** The two wings of the arrowhead at the end of the line, open (a message flow). */
function openArrowhead(end: Point, angle: number): string {
  const [tip, left, right] = arrowhead(end, angle).split(' ')
  return `${left} ${tip} ${right}`
}

/** The triangle at the end of the line, pointing along the direction in which the line arrives. */
function arrowhead(end: Point, angle: number): string {
  const size = 9
  const wing = (turn: number) => `${end.x - size * Math.cos(angle + turn)},${end.y - size * Math.sin(angle + turn)}`
  return `${end.x},${end.y} ${wing(Math.PI / 7)} ${wing(-Math.PI / 7)}`
}

/** The arcs of the crossings of all lines except hierarchy lines (design D4); the lines are computed anew with every change. */
const arcs = computed(() => crossings(props.edges.filter((edge) => !edge.hierarchy).map((edge) => ({ id: edge.id, route: edge.route }))))

const drawn = computed<Drawn[]>(() =>
  props.edges.map((edge) => {
    const end = px(edge.route.line.at(-1)!)
    const angle = Math.atan2(edge.route.endDirection.y, edge.route.endDirection.x)
    return {
      ...edge,
      d: pathOf(edge.route, arcs.value.get(edge.id), ptToPx(1)),
      arrow: arrowhead(end, angle),
      openArrow: openArrowhead(end, angle),
      start: px(edge.route.line[0]!),
      label_: px(labelPointOf(edge.route)),
      bendsPx: edge.bends.map(px),
    }
  }),
)

function color(edge: Drawn): string {
  return edge.error ? 'var(--ui-error)' : edge.conflict || edge.warning ? 'var(--ui-warning)' : (edge.hint ?? 'var(--ui-text-muted)')
}

function dashes(edge: Drawn): string | undefined {
  if (edge.hierarchy) return '2 4'
  if (edge.flow === 'message') return '8 4'
  if (edge.flow === 'data') return '5 3'
  if (edge.flow === 'association') return '2 3'
  return edge.unsaved || edge.conflict ? '6 4' : undefined
}

function tooltip(edge: Drawn): string | undefined {
  return edge.error ?? (edge.conflict ? t('diagrams.viewpointChange.conflictText') : undefined) ?? edge.warning ?? (edge.incomplete.length > 0 ? t('diagrams.canvas.incomplete', { properties: edge.incomplete.join(', ') }) : undefined)
}

function toPt(clientX: number, clientY: number): Point {
  const point = props.toFlow(clientX, clientY)
  return { x: point.x / ptToPx(1), y: point.y / ptToPx(1) }
}

function keydown(event: KeyboardEvent, id: string) {
  if (event.key === 'Enter' || event.key === ' ') {
    event.preventDefault()
    emit('select', id)
  }
}

/** The pointer of a press with the main button and without a modifier; Ctrl+click opens the context menu on macOS. */
function plainPrimary(event: MouseEvent): boolean {
  return event.button === 0 && !event.ctrlKey && !event.altKey && !event.metaKey
}

/** The most the pointer may move between press and release for a gesture to be a click, in px on the screen. */
const CLICK_DISTANCE = 3

const root = ref<SVGElement>()

function focusLine(id: string) {
  void nextTick(() => root.value?.querySelector<SVGElement>(`[data-testid="edge-hit-${id}"]`)?.focus())
}

/** the click before in a double click has set or removed a point: the following ones of it count for nothing */
let acted = false

// ---- the line ----
let linePress: { id: string; x: number; y: number; selected: boolean } | undefined

/** The press on a line remembers whether the edge was selected before it: pressing focuses the line, and the focus selects it. */
function pressLine(event: PointerEvent, edge: Drawn) {
  linePress = plainPrimary(event) ? { id: edge.id, x: event.clientX, y: event.clientY, selected: edge.selected && !props.menuOpen && !props.placing } : undefined
}

function clickLine(event: MouseEvent, edge: Drawn) {
  const press = linePress
  linePress = undefined
  if (event.detail <= 1) acted = false
  const sets =
    press?.id === edge.id &&
    press.selected &&
    props.editable &&
    !edge.hierarchy &&
    plainPrimary(event) &&
    Math.hypot(event.clientX - press.x, event.clientY - press.y) <= CLICK_DISTANCE &&
    !(event.detail > 1 && acted)
  if (sets) {
    acted = true
    emit('bendAdded', edge.id, toPt(event.clientX, event.clientY))
  }
  emit('select', edge.id)
}

// ---- the handles ----
let handle: { id: string; index: number; x: number; y: number; dragging: boolean } | undefined
let stop: (() => void) | undefined

function pressBend(event: PointerEvent, id: string, index: number) {
  if (!props.editable || !plainPrimary(event)) {
    return
  }
  event.preventDefault()
  stop?.()
  const press = { id, index, x: event.clientX, y: event.clientY, dragging: false }
  handle = press
  const move = (next: Event) => {
    const pointer = next as MouseEvent
    if (!press.dragging && Math.hypot(pointer.clientX - press.x, pointer.clientY - press.y) <= CLICK_DISTANCE) {
      return
    }
    press.dragging = true
    emit('bendDrag', id, index, toPt(pointer.clientX, pointer.clientY))
  }
  const end = (next?: Event) => {
    window.removeEventListener('pointermove', move)
    window.removeEventListener('pointerup', end)
    window.removeEventListener('pointercancel', end)
    stop = undefined
    if (!next) return
    if (next.type === 'pointercancel') {
      if (press.dragging) emit('bendCancel')
      handle = undefined
    } else if (press.dragging) {
      emit('bendDrop', id, index)
      // the click that follows the release removes nothing; where it does not come, the next click is a click of its own
      setTimeout(() => {
        if (handle === press) handle = undefined
      }, 100)
    }
  }
  window.addEventListener('pointermove', move)
  window.addEventListener('pointerup', end)
  window.addEventListener('pointercancel', end)
  stop = end
}

function clickBend(event: MouseEvent, id: string, index: number) {
  const press = handle
  handle = undefined
  if (event.detail <= 1) acted = false
  // the click that follows a drag removes nothing; a click without a press is the activation of the button by a person who cannot point
  if (press?.dragging || (press && (press.id !== id || press.index !== index)) || (event.detail > 1 && acted)) {
    return
  }
  acted = true
  removeBend(id, index)
  emit('select', id)
}

function removeBend(id: string, index: number) {
  emit('bendRemoved', id, index)
  focusLine(id)
}

const ARROWS = ['ArrowLeft', 'ArrowRight', 'ArrowUp', 'ArrowDown'] as const

function keydownBend(event: KeyboardEvent, id: string, index: number) {
  const key = event.key
  const arrow = ARROWS.find((entry) => entry === key)
  if (arrow && !event.ctrlKey && !event.altKey && !event.metaKey) {
    event.preventDefault()
    event.stopPropagation()
    emit('bendNudged', id, index, arrow, event.shiftKey)
  } else if ((key === 'Delete' && !event.ctrlKey && !event.altKey && !event.metaKey) || ((key === 'Enter' || key === ' ') && !event.ctrlKey && !event.altKey && !event.metaKey)) {
    // Delete must not reach the canvas: it removes the selected edge from the diagram
    event.preventDefault()
    event.stopPropagation()
    removeBend(id, index)
  } else if (key === 'ContextMenu' || (event.shiftKey && key === 'F10')) {
    event.preventDefault()
    event.stopPropagation()
    const box = (event.currentTarget as Element).getBoundingClientRect()
    emit('bendMenu', id, index, box.left, box.bottom)
  }
}

// the focus of a handle that another person removed goes to the line
let focused: { id: string; count: number } | undefined
function focusBend(id: string) {
  focused = { id, count: props.edges.find((edge) => edge.id === id)?.bends.length ?? 0 }
}
function blurBend(event: FocusEvent) {
  if (event.relatedTarget) focused = undefined
}
watch(
  () => props.edges,
  async () => {
    await nextTick()
    const entry = focused
    if (!entry) return
    const count = props.edges.find((edge) => edge.id === entry.id)?.bends.length
    if (count !== entry.count && !root.value?.contains(document.activeElement)) {
      focused = undefined
      focusLine(entry.id)
    } else if (count !== undefined) {
      entry.count = count
    }
  },
)

// a drag ends where the canvas dropped its draft (Escape, a lost window focus, a change by another person) or write access is lost
watch(
  () => props.dragging,
  (now, before) => {
    if (before && !now) stop?.()
  },
)
watch(
  () => props.editable,
  (can) => {
    if (!can) stop?.()
  },
)

onBeforeUnmount(() => stop?.())
</script>

<template>
  <svg ref="root" class="pointer-events-none absolute left-0 top-0 h-px w-px overflow-visible" data-testid="canvas-edges">
    <g v-for="edge in drawn" :key="edge.id" :data-testid="`edge-${edge.id}`" :data-unsaved="edge.unsaved ? 'true' : undefined" :data-selected="edge.selected ? 'true' : undefined" :data-error="edge.error ? 'true' : undefined" :data-conflict="edge.conflict ? 'true' : undefined" :data-flow="edge.flow" :data-warning="edge.warning ? 'true' : undefined">
      <title v-if="tooltip(edge)">{{ tooltip(edge) }}</title>
      <path
        :d="edge.d"
        fill="none"
        :stroke="color(edge)"
        :stroke-width="edge.selected ? 3 : edge.warning ? 2.5 : 1.5"
        :stroke-dasharray="dashes(edge)"
        stroke-linejoin="round"
      />
      <circle v-if="edge.flow === 'message'" :cx="edge.start.x" :cy="edge.start.y" r="4" fill="var(--ui-bg)" :stroke="color(edge)" stroke-width="1.5" data-testid="edge-source-circle" />
      <polyline v-if="edge.flow === 'message' || edge.flow === 'data'" :points="edge.openArrow" fill="none" :stroke="color(edge)" stroke-width="1.5" stroke-linejoin="round" data-testid="edge-open-arrow" />
      <polygon v-else-if="!edge.hierarchy && edge.flow !== 'association'" :points="edge.arrow" :fill="color(edge)" />
      <path
        v-if="interactive"
        :d="edge.d"
        fill="none"
        stroke="transparent"
        stroke-width="14"
        class="nopan nodrag pointer-events-auto cursor-pointer outline-none focus-visible:stroke-primary/30"
        style="pointer-events: stroke"
        tabindex="0"
        role="button"
        :aria-label="edge.hierarchy ? t('diagrams.nesting.lineLabel', { name: edge.label }) : edge.conflict ? `${t('diagrams.canvas.edgeLabel', { name: edge.label })}. ${t('diagrams.viewpointChange.conflictText')}` : edge.warning ? `${t('diagrams.canvas.edgeLabel', { name: edge.label })}. ${edge.warning}` : t('diagrams.canvas.edgeLabel', { name: edge.label })"
        :aria-pressed="edge.selected"
        :data-testid="`edge-hit-${edge.id}`"
        @pointerdown="pressLine($event, edge)"
        @click.stop="clickLine($event, edge)"
        @dblclick="emit('open', edge.id)"
        @focus="emit('select', edge.id)"
        @keydown="keydown($event, edge.id)"
        @contextmenu.prevent.stop="emit('contextMenu', edge.id, $event)"
      />
      <g
        v-if="interactive && !edge.hierarchy && (edge.nCount ?? 0) > 0"
        :transform="`translate(${edge.label_.x + 22} ${edge.label_.y - 14}) scale(${1 / (zoom ?? 1)})`"
        class="nopan nodrag pointer-events-auto cursor-pointer outline-none [&:focus-visible>circle]:stroke-primary"
        tabindex="0"
        role="button"
        :aria-label="t('diagrams.nConnections.indicator', { count: edge.nCount ?? 0 })"
        :data-testid="`edge-indicator-${edge.id}`"
        :data-unsaved="edge.nUnsaved ? 'true' : undefined"
        @click.stop="emit('select', edge.id)"
        @dblclick.stop.prevent="emit('indicator', edge.id)"
        @keydown.enter.prevent.stop="emit('indicator', edge.id)"
        @keydown.space.prevent.stop="emit('indicator', edge.id)"
      >
        <circle r="14" fill="var(--ui-bg)" stroke="var(--ui-text-muted)" stroke-width="1.5" :stroke-dasharray="edge.nUnsaved ? '3 2' : undefined" />
        <text text-anchor="middle" y="-2" fill="var(--ui-text)" class="text-[9px]" aria-hidden="true">•••</text>
        <text text-anchor="middle" y="9" fill="var(--ui-text)" class="text-[10px] font-semibold" aria-hidden="true" data-testid="edge-indicator-count">{{ edge.nCount }}</text>
      </g>
      <text
        v-if="!edge.hierarchy"
        :x="edge.label_.x"
        :y="edge.label_.y - 4"
        text-anchor="middle"
        fill="var(--ui-text)"
        class="text-[10px]"
        paint-order="stroke"
        stroke="var(--ui-bg)"
        stroke-width="3"
        aria-hidden="true"
        data-testid="edge-label"
      >
        {{ edge.conflict ? `${edge.label} – ${t('diagrams.viewpointChange.conflictShort')}` : edge.label }}
      </text>
      <text
        v-if="edge.warning && !edge.hierarchy"
        :x="edge.label_.x"
        :y="edge.label_.y + 10"
        text-anchor="middle"
        class="text-[10px] font-medium"
        fill="var(--ui-warning)"
        paint-order="stroke"
        stroke="var(--ui-bg)"
        stroke-width="3"
        aria-hidden="true"
        data-testid="edge-warning"
      >
        ⚠ {{ edge.warning }}
      </text>
      <template v-if="edge.selected && editable">
        <g
          v-for="(point, index) in edge.bendsPx"
          :key="index"
          :transform="`translate(${point.x} ${point.y}) scale(${1 / (zoom ?? 1)})`"
          class="nopan nodrag pointer-events-auto cursor-pointer outline-none [&:focus-visible>.bend-dot]:stroke-[4]"
          style="pointer-events: all"
          tabindex="0"
          role="button"
          :aria-label="t('diagrams.canvas.bendPointLabel', { index: index + 1, count: edge.bendsPx.length, name: edge.label })"
          :data-testid="`edge-bend-${edge.id}-${index}`"
          @pointerdown.stop="pressBend($event, edge.id, index)"
          @click.stop="clickBend($event, edge.id, index)"
          @keydown="keydownBend($event, edge.id, index)"
          @contextmenu.prevent.stop="emit('bendMenu', edge.id, index, $event.clientX, $event.clientY)"
          @focus="focusBend(edge.id)"
          @blur="blurBend"
        >
          <!-- the target area of 24 px (WCAG 2.5.8) around the visible point -->
          <circle r="12" fill="transparent" />
          <circle r="5" fill="var(--ui-bg)" stroke="var(--ui-primary)" stroke-width="2" class="bend-dot" />
        </g>
      </template>
    </g>
  </svg>
</template>
