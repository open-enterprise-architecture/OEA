<script setup lang="ts">
import '@vue-flow/core/dist/style.css'
import { BaseEdge, EdgeLabelRenderer, Handle, MarkerType, Position, VueFlow, useVueFlow, type NodeMouseEvent } from '@vue-flow/core'
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import EntityName from '../../../shared/components/EntityName.vue'
import { historyTarget, select } from '../../../shared/state/selection'
import type { Layout, LayoutEdge, LayoutNode } from '../state/lineageLayout'

// The graph of a lineage (SCR-023; design D3 of us-066-lineage-view): a read-only Vue Flow canvas (ADR-007) of the
// layered layout. Systems are boxes, tasks rounded boxes, data flows arrows named by their carried data objects, data
// associations dashed. Origins, sinks, the start, the impact and cycles are marked by text, not by colour alone. A node
// or an edge is selected by a click, Enter or Space; a right click, Shift+F10 or the context menu key on it offers
// "Show details" and, for a node, "Show lineage from here". Zoom and pan come with the canvas, "Fit view" with a button.
// With `portal` (the tab "Lineage" of SCR-051, design D4 of us-071-portal-entity-lineage-history) a node is no button and has
// no selection: the name in it is the link to the portal view, so that no interactive element is nested in another.

const props = defineProps<{ layout: Layout; flowId?: string; portal?: boolean }>()
const emit = defineEmits<{ select: [id: number | undefined]; from: [id: number] }>()
const { t } = useI18n()

const id = props.flowId ?? 'lineage-graph'
const { fitView, zoomIn, zoomOut } = useVueFlow(id)
const selected = ref<number>()
const router = useRouter()

/** The size of a node box and the position of the ends of an arrow, in px. */
const WIDTH = 220
const HEIGHT = 64

const nodes = computed(() =>
  props.layout.nodes.map((node) => ({
    id: String(node.id),
    type: 'lineage',
    position: { x: node.x, y: node.y },
    data: node,
    draggable: false,
    connectable: false,
    focusable: false,
  })),
)

const edges = computed(() =>
  props.layout.edges.map((edge) => {
    const source = props.layout.nodes.find((node) => node.id === edge.source)
    const target = props.layout.nodes.find((node) => node.id === edge.target)
    return {
      id: `edge-${edge.id}`,
      type: 'lineage',
      source: String(edge.source),
      target: String(edge.target),
      data: { edge, toLeft: (target?.x ?? 0) <= (source?.x ?? 0) },
      markerEnd: MarkerType.ArrowClosed,
      focusable: false,
    }
  }),
)

function pick(value: number | undefined) {
  selected.value = value
  emit('select', value)
  // the node chosen is also the selection of the main window (US-170, design D4 of us-170-main-window)
  const node = props.layout.nodes.find((entry) => entry.id === value)
  if (node && !props.portal) select({ kind: 'entity', entityId: node.id, name: node.name })
}

/** A double click on a node opens the change history of its entity, with this page for "Back". */
function open(value: number) {
  pick(value)
  const target = historyTarget({ entityId: value }, router.currentRoute.value.fullPath)
  if (target) void router.push(target)
}

function nodeClick(event: NodeMouseEvent) {
  pick(Number(event.node.id))
}

function key(event: KeyboardEvent, value: number) {
  if (event.key === 'Enter' || event.key === ' ') {
    event.preventDefault()
    pick(value)
  }
}

function marks(node: LayoutNode): string[] {
  return [
    ...(node.start ? [t('lineage.mark.start')] : []),
    ...(node.origin ? [t('lineage.mark.origin')] : []),
    ...(node.sink ? [t('lineage.mark.sink')] : []),
    ...(node.impact ? [t('lineage.mark.impact')] : []),
  ]
}

function edgeText(edge: LayoutEdge): string {
  const label = edge.label || t(edge.kind === 'data-flow' ? 'lineage.edge.flow' : 'lineage.edge.association')
  return edge.cycle ? `${label} (${t('lineage.mark.cycle')})` : label
}

/** The straight line from the right side of the source box to the left side of the target box; a cycle edge runs backwards. */
function line(edge: LayoutEdge): { path: string; x: number; y: number } {
  const source = props.layout.nodes.find((node) => node.id === edge.source)!
  const target = props.layout.nodes.find((node) => node.id === edge.target)!
  const backwards = target.x <= source.x
  const x1 = source.x + (backwards ? 0 : WIDTH)
  const y1 = source.y + HEIGHT / 2
  const x2 = target.x + (backwards ? WIDTH : 0)
  const y2 = target.y + HEIGHT / 2
  return { path: `M ${x1},${y1} L ${x2},${y2}`, x: (x1 + x2) / 2, y: (y1 + y2) / 2 }
}
</script>

<template>
  <div class="relative h-[34rem] overflow-hidden rounded-md border border-accented" role="region" :aria-label="t('lineage.graph')" data-testid="lineage-graph">
    <div class="absolute end-2 top-2 z-10 flex gap-1" data-testid="lineage-controls">
      <UButton size="xs" color="neutral" variant="outline" icon="i-lucide-zoom-in" :aria-label="t('diagrams.canvas.zoomIn')" @click="zoomIn()" />
      <UButton size="xs" color="neutral" variant="outline" icon="i-lucide-zoom-out" :aria-label="t('diagrams.canvas.zoomOut')" @click="zoomOut()" />
      <UButton size="xs" color="neutral" variant="outline" icon="i-lucide-maximize" :label="t('lineage.fitView')" data-testid="lineage-fit" @click="fitView()" />
    </div>
    <VueFlow
      :id="id"
      :nodes="nodes"
      :edges="edges"
      :nodes-draggable="false"
      :nodes-connectable="false"
      :elements-selectable="false"
      :zoom-on-double-click="false"
      :min-zoom="0.1"
      :max-zoom="2"
      fit-view-on-init
      disable-keyboard-a11y
      @node-click="props.portal ? undefined : nodeClick($event)"
      @pane-click="pick(undefined)"
    >
      <template #node-lineage="{ data }">
        <Handle type="target" :position="Position.Left" :connectable="false" class="opacity-0" />
        <div
          :class="[
            'flex h-16 w-[220px] flex-col justify-center gap-0.5 border bg-default px-3 text-sm',
            data.task ? 'rounded-full' : 'rounded-md',
            !portal && selected === data.id ? 'border-primary ring-2 ring-primary' : 'border-accented',
          ]"
          :role="portal ? undefined : 'button'"
          :tabindex="portal ? undefined : 0"
          :aria-pressed="portal ? undefined : selected === data.id"
          :data-testid="`lineage-node-${data.id}`"
          :data-shape="data.task ? 'task' : 'system'"
          @keydown="portal ? undefined : key($event, data.id)"
          @click="portal ? undefined : pick(data.id)"
          @dblclick="portal ? undefined : open(data.id)"
        >
          <EntityName
            :entity-id="data.id"
            :name="data.name"
            :focusable="portal"
            :lineage="false"
            :extra="[{ label: t('lineage.from'), icon: 'i-lucide-workflow', onSelect: () => emit('from', data.id) }]"
            class="truncate font-medium text-highlighted"
          />
          <span v-if="marks(data).length > 0" class="truncate text-xs text-muted" data-testid="lineage-marks">{{ marks(data).join(' · ') }}</span>
        </div>
        <Handle type="source" :position="Position.Right" :connectable="false" class="opacity-0" />
      </template>
      <template #edge-lineage="edgeProps">
        <BaseEdge
          :id="edgeProps.id"
          :path="line(edgeProps.data.edge).path"
          :marker-end="edgeProps.markerEnd"
          :style="{
            stroke: edgeProps.data.edge.cycle ? 'var(--ui-error)' : 'var(--ui-text-muted)',
            strokeDasharray: edgeProps.data.edge.cycle || edgeProps.data.edge.dashed ? '6 4' : undefined,
            strokeWidth: 1.5,
          }"
        />
        <EdgeLabelRenderer>
          <div
            class="nopan nodrag pointer-events-auto absolute rounded-sm border border-accented bg-default px-1.5 py-0.5 text-xs"
            :style="{ transform: `translate(-50%, -50%) translate(${line(edgeProps.data.edge).x}px, ${line(edgeProps.data.edge).y}px)` }"
            :data-testid="`lineage-edge-${edgeProps.data.edge.id}`"
            :data-cycle="edgeProps.data.edge.cycle ? 'true' : undefined"
            :data-dashed="edgeProps.data.edge.dashed ? 'true' : undefined"
          >
            <EntityName :entity-id="edgeProps.data.edge.id" :name="edgeText(edgeProps.data.edge)" connection />
          </div>
        </EdgeLabelRenderer>
      </template>
    </VueFlow>
  </div>
</template>
