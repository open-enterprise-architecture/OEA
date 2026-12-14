<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import type { TrmCategoryNode } from '../api/trm'
import { dropVerdict, indexOf, reviewFilter } from '../state/trmTree'

// The tree of SCR-033 (US-115, US-117; design D7 of us-115-trm-categories): the categories with their level, the preferred standard,
// the counts and the review state, expanded and collapsed with the keyboard or the pointer. A holder of entity:write drags a category
// onto another one or onto the top level to move it; a drop that the rules forbid is marked and sends nothing (itself, a descendant,
// a subtree that would pass the fifth level, an imported category). The review filter keeps the stale categories with their ancestors.
const props = defineProps<{
  nodes: readonly TrmCategoryNode[]
  selectedId?: number
  /** the review filter is on: only the stale categories and their ancestors are shown */
  reviewOnly?: boolean
  canMove?: boolean
}>()
const emit = defineEmits<{ select: [id: number]; move: [id: number, parentId: number | null]; blocked: [reason: string] }>()
const { t } = useI18n()

const index = computed(() => indexOf(props.nodes))
const kept = computed(() => (props.reviewOnly ? reviewFilter(index.value, props.nodes) : undefined))
const collapsed = ref(new Set<number>())
const dragging = ref<number>()
const over = ref<number | 'top'>()

// a reload of the tree keeps what a person collapsed, except nodes that are gone
watch(
  () => props.nodes,
  () => {
    collapsed.value = new Set([...collapsed.value].filter((id) => index.value.byId.has(id)))
  },
)

/** The rows in order: a node is shown while none of its ancestors is collapsed and the filter keeps it. */
const rows = computed(() => {
  const shown: TrmCategoryNode[] = []
  const hidden = new Set<number>()
  for (const node of props.nodes) {
    const parent = node.parentEntityId
    const parentHidden = parent != null && (hidden.has(parent) || collapsed.value.has(parent))
    if (parentHidden || (kept.value && !kept.value.has(node.entityId))) {
      hidden.add(node.entityId)
      continue
    }
    shown.push(node)
  }
  return shown
})

function hasChildren(node: TrmCategoryNode): boolean {
  return (index.value.children.get(node.entityId) ?? []).some((id) => !kept.value || kept.value.has(id))
}

function toggle(node: TrmCategoryNode) {
  const next = new Set(collapsed.value)
  if (!next.delete(node.entityId)) next.add(node.entityId)
  collapsed.value = next
}

function reasonText(reason: string): string {
  return t(`trm.move.${reason === 'unchanged' ? 'blocked' : reason}`, { max: 5 })
}

function verdictFor(target: number | null) {
  return dragging.value === undefined ? undefined : dropVerdict(index.value, dragging.value, target)
}

function start(node: TrmCategoryNode, event: DragEvent) {
  if (!props.canMove || node.sourcePackage) {
    event.preventDefault()
    if (node.sourcePackage) emit('blocked', t('trm.move.imported'))
    return
  }
  dragging.value = node.entityId
  event.dataTransfer?.setData('text/plain', String(node.entityId))
  if (event.dataTransfer) event.dataTransfer.effectAllowed = 'move'
}

function end() {
  dragging.value = undefined
  over.value = undefined
}

function dragOver(target: number | 'top', event: DragEvent) {
  const verdict = verdictFor(target === 'top' ? null : target)
  over.value = target
  // only an allowed drop shows the "allowed" cursor; the browser refuses the others by itself
  if (verdict?.allowed) event.preventDefault()
}

function drop(target: number | 'top', event: DragEvent) {
  const dragged = dragging.value
  const verdict = verdictFor(target === 'top' ? null : target)
  end()
  if (dragged === undefined || !verdict) return
  event.preventDefault()
  if (!verdict.allowed) {
    emit('blocked', reasonText(verdict.reason))
    return
  }
  emit('move', dragged, target === 'top' ? null : target)
}

function dropState(id: number): 'allowed' | 'blocked' | undefined {
  if (dragging.value === undefined || over.value !== id) return undefined
  return verdictFor(id)?.allowed ? 'allowed' : 'blocked'
}

function blockedReason(id: number): string | undefined {
  const verdict = dropState(id) === 'blocked' ? verdictFor(id) : undefined
  return verdict && !verdict.allowed ? reasonText(verdict.reason) : undefined
}

/** The keys of a row: arrows walk the rows, left and right collapse and expand. */
function key(node: TrmCategoryNode, event: KeyboardEvent) {
  const position = rows.value.findIndex((row) => row.entityId === node.entityId)
  const focusRow = (row: TrmCategoryNode | undefined) => {
    if (!row) return
    event.preventDefault()
    document.querySelector<HTMLElement>(`[data-testid="trm-select-${row.entityId}"]`)?.focus()
  }
  if (event.key === 'ArrowDown') focusRow(rows.value[position + 1])
  else if (event.key === 'ArrowUp') focusRow(rows.value[position - 1])
  else if (event.key === 'ArrowRight' && hasChildren(node) && collapsed.value.has(node.entityId)) {
    event.preventDefault()
    toggle(node)
  } else if (event.key === 'ArrowLeft' && hasChildren(node) && !collapsed.value.has(node.entityId)) {
    event.preventDefault()
    toggle(node)
  }
}
</script>

<template>
  <div class="flex flex-col gap-2" data-testid="trm-tree">
    <p v-if="canMove" class="text-xs text-muted" data-testid="trm-move-hint">{{ t('trm.move.hint') }}</p>
    <div
      v-if="canMove && dragging !== undefined"
      class="rounded-md border border-dashed border-default px-3 py-2 text-sm text-muted"
      :class="over === 'top' ? (verdictFor(null)?.allowed ? 'border-primary bg-primary/10' : 'border-error bg-error/10') : ''"
      data-testid="trm-drop-top"
      :data-drop="over === 'top' ? (verdictFor(null)?.allowed ? 'allowed' : 'blocked') : undefined"
      @dragover="dragOver('top', $event)"
      @drop="drop('top', $event)"
    >
      {{ t('trm.move.topLevel') }}
    </div>
    <ul role="tree" class="flex flex-col" :aria-label="t('trm.treeLabel')">
      <li
        v-for="node in rows"
        :key="node.entityId"
        role="treeitem"
        :aria-level="node.level"
        :aria-selected="selectedId === node.entityId"
        :aria-expanded="hasChildren(node) ? !collapsed.has(node.entityId) : undefined"
        class="flex flex-wrap items-center gap-x-2 gap-y-1 rounded-md px-2 py-1.5 text-sm"
        :class="[
          selectedId === node.entityId ? 'bg-elevated' : 'hover:bg-elevated/60',
          dropState(node.entityId) === 'allowed' ? 'ring-2 ring-primary' : '',
          dropState(node.entityId) === 'blocked' ? 'ring-2 ring-error' : '',
          node.stale ? 'border-l-2 border-warning' : 'border-l-2 border-transparent',
        ]"
        :style="{ paddingLeft: `${(node.level - 1) * 1.25 + 0.5}rem` }"
        :draggable="canMove && !node.sourcePackage"
        :data-testid="`trm-row-${node.entityId}`"
        :data-drop="dropState(node.entityId)"
        :title="blockedReason(node.entityId)"
        @dragstart="start(node, $event)"
        @dragend="end"
        @dragover="dragOver(node.entityId, $event)"
        @drop="drop(node.entityId, $event)"
      >
        <button
          v-if="hasChildren(node)"
          type="button"
          class="inline-flex size-5 items-center justify-center rounded-sm text-muted hover:text-highlighted focus-visible:outline-2 focus-visible:outline-primary"
          :aria-label="collapsed.has(node.entityId) ? t('trm.expand', { name: node.name }) : t('trm.collapse', { name: node.name })"
          :data-testid="`trm-toggle-${node.entityId}`"
          @click="toggle(node)"
        >
          <UIcon :name="collapsed.has(node.entityId) ? 'i-lucide-chevron-right' : 'i-lucide-chevron-down'" class="size-4" aria-hidden="true" />
        </button>
        <span v-else class="inline-block size-5" aria-hidden="true" />
        <button
          type="button"
          class="font-medium text-highlighted hover:underline focus-visible:outline-2 focus-visible:outline-primary"
          :aria-current="selectedId === node.entityId ? 'true' : undefined"
          :data-testid="`trm-select-${node.entityId}`"
          @click="emit('select', node.entityId)"
          @keydown="key(node, $event)"
        >
          {{ node.name }}
        </button>
        <UBadge v-if="node.sourcePackage" size="sm" color="neutral" variant="outline" :label="t('trm.imported', { name: node.sourcePackage.name })" :data-testid="`trm-imported-${node.entityId}`" />
        <UBadge v-if="node.stale" size="sm" color="warning" variant="subtle" icon="i-lucide-clock-alert" :label="t('trm.review.due')" :data-testid="`trm-stale-${node.entityId}`" />
        <span v-if="node.preferredStandard" class="text-muted" :data-testid="`trm-preferred-${node.entityId}`">
          {{ t('trm.badge.preferred') }}: <span class="text-default">{{ node.preferredStandard.name }}</span>
        </span>
        <span v-if="node.acceptedAlternativeCount > 0" class="text-muted">{{ t('trm.badge.accepted', { count: node.acceptedAlternativeCount }) }}</span>
        <span v-if="node.deprecatedOptionCount > 0" class="text-muted">{{ t('trm.badge.deprecated', { count: node.deprecatedOptionCount }) }}</span>
        <span v-if="node.classifiedEntityCount > 0" class="text-muted" :data-testid="`trm-classified-${node.entityId}`">{{ t('trm.badge.classified', { count: node.classifiedEntityCount }) }}</span>
      </li>
    </ul>
  </div>
</template>
