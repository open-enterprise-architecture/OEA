<script setup lang="ts">
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { colourVar, initials } from '../../../shared/presence/palette'
import { DOCUMENTATION_LIMITS, treeOf, type DocumentChapterNode, type TreeNode } from '../api/entityDocumentation'

// The chapter tree of SCR-069 (design D8 of us-071-entity-documentation; US-130): the chapters in their order, indented
// by level, the chapters without content marked as open, the selected one highlighted. A writer reorders it by drag and
// by Alt+ArrowUp, Alt+ArrowDown, Alt+ArrowLeft (one level up) and Alt+ArrowRight (into the previous sibling); both
// answer with `move`, which the page sends to the server. A move that would exceed the depth of 5 is not offered. In a
// solution document the chapters changed against the repository text carry a marker "Changed in the solution".
/** A person in a chapter, for the markers of the tree (design D8 of us-178-document-co-editing). */
export interface ChapterMarker {
  key: string
  displayName: string
  colour: number
}
const MAX_MARKERS = 3
const props = defineProps<{ chapters: (DocumentChapterNode & { changed?: boolean })[]; selectedId?: string; writable: boolean; markers?: Record<string, ChapterMarker[]> }>()
const emit = defineEmits<{
  select: [id: string]
  move: [id: string, parentId: string | null, position: number]
}>()
const { t } = useI18n()

const nodes = computed(() => treeOf(props.chapters))
const byId = computed(() => new Map(nodes.value.map((node) => [node.id, node])))
const dragged = ref<string>()
const target = ref<{ id: string; zone: Zone }>()

type Zone = 'before' | 'into' | 'after'

function siblings(parentId: string | null | undefined, except?: string): TreeNode[] {
  return nodes.value.filter((node) => (node.parentId ?? null) === (parentId ?? null) && node.id !== except).sort((a, b) => a.position - b.position)
}

function isDescendant(id: string, ancestor: string): boolean {
  for (let current = byId.value.get(id); current; current = current.parentId ? byId.value.get(current.parentId) : undefined) {
    if (current.id === ancestor) return true
  }
  return false
}

/** Whether the chapter may lie under the parent: not under itself or a subchapter, and not deeper than 5 levels. */
function allowed(id: string, parentId: string | null): boolean {
  const moved = byId.value.get(id)
  if (!moved) return false
  if (parentId !== null && isDescendant(parentId, id)) return false
  const parentLevel = parentId === null ? 0 : (byId.value.get(parentId)?.level ?? 0)
  return parentLevel + moved.height <= DOCUMENTATION_LIMITS.depth
}

function request(id: string, parentId: string | null, position: number) {
  const moved = byId.value.get(id)
  if (!moved || !allowed(id, parentId)) return
  if ((moved.parentId ?? null) === parentId && moved.position === position) return
  emit('move', id, parentId, position)
}

function onKey(event: KeyboardEvent, node: TreeNode) {
  if (event.altKey && ['ArrowUp', 'ArrowDown', 'ArrowLeft', 'ArrowRight'].includes(event.key)) {
    event.preventDefault()
    if (!props.writable) return
    const parentId = node.parentId ?? null
    const others = siblings(parentId)
    const index = others.findIndex((other) => other.id === node.id)
    if (event.key === 'ArrowUp' && index > 0) {
      request(node.id, parentId, index - 1)
    } else if (event.key === 'ArrowDown' && index < others.length - 1) {
      request(node.id, parentId, index + 1)
    } else if (event.key === 'ArrowLeft' && parentId !== null) {
      const parent = byId.value.get(parentId)!
      request(node.id, parent.parentId ?? null, parent.position + 1)
    } else if (event.key === 'ArrowRight' && index > 0) {
      const previous = others[index - 1]!
      request(node.id, previous.id, siblings(previous.id, node.id).length)
    }
    return
  }
  const index = nodes.value.findIndex((candidate) => candidate.id === node.id)
  const next = event.key === 'ArrowDown' ? nodes.value[index + 1] : event.key === 'ArrowUp' ? nodes.value[index - 1] : undefined
  if (next && !event.altKey) {
    event.preventDefault()
    emit('select', next.id)
    ;(event.currentTarget as HTMLElement | null)?.parentElement?.querySelector<HTMLElement>(`[data-chapter="${next.id}"]`)?.focus()
  }
}

function zoneOf(event: DragEvent): Zone {
  const element = event.currentTarget as HTMLElement
  const rect = element.getBoundingClientRect()
  if (rect.height === 0) return 'into'
  const fraction = (event.clientY - rect.top) / rect.height
  return fraction < 0.25 ? 'before' : fraction > 0.75 ? 'after' : 'into'
}

function dropTarget(node: TreeNode, zone: Zone): { parentId: string | null; position: number } | undefined {
  const id = dragged.value
  if (!id || id === node.id) return undefined
  if (zone === 'into') {
    return allowed(id, node.id) ? { parentId: node.id, position: siblings(node.id, id).length } : undefined
  }
  const parentId = node.parentId ?? null
  const others = siblings(parentId, id)
  const index = others.findIndex((other) => other.id === node.id)
  return allowed(id, parentId) ? { parentId, position: zone === 'before' ? index : index + 1 } : undefined
}

function onDragStart(event: DragEvent, node: TreeNode) {
  dragged.value = node.id
  if (event.dataTransfer) {
    event.dataTransfer.effectAllowed = 'move'
    event.dataTransfer.setData('text/plain', node.id)
  }
}

function onDragOver(event: DragEvent, node: TreeNode) {
  const zone = zoneOf(event)
  if (!dropTarget(node, zone)) {
    target.value = undefined
    return
  }
  event.preventDefault()
  target.value = { id: node.id, zone }
}

function onDrop(event: DragEvent, node: TreeNode) {
  event.preventDefault()
  const place = dropTarget(node, zoneOf(event))
  const id = dragged.value
  dragged.value = undefined
  target.value = undefined
  if (id && place) request(id, place.parentId, place.position)
}

function onDragEnd() {
  dragged.value = undefined
  target.value = undefined
}
</script>

<template>
  <ul role="tree" class="flex flex-col gap-0.5" :aria-label="t('documentation.tree.label')" data-testid="chapter-tree">
    <li
      v-for="node in nodes"
      :key="node.id"
      role="treeitem"
      :aria-level="node.level"
      :aria-selected="node.id === selectedId"
      :data-testid="`chapter-${node.id}`"
      :data-level="node.level"
      :data-written="node.written"
      :class="{ 'opacity-50': dragged === node.id }"
    >
      <div
        :data-chapter="node.id"
        tabindex="0"
        class="flex cursor-pointer items-center gap-2 rounded-md px-2 py-1.5 text-sm outline-none focus-visible:ring-2 focus-visible:ring-primary"
        :class="[
          node.id === selectedId ? 'bg-elevated font-medium' : 'hover:bg-elevated/50',
          target?.id === node.id && target.zone === 'into' ? 'ring-2 ring-primary' : '',
          target?.id === node.id && target.zone === 'before' ? 'border-t-2 border-primary' : '',
          target?.id === node.id && target.zone === 'after' ? 'border-b-2 border-primary' : '',
        ]"
        :style="{ paddingInlineStart: `${0.5 + (node.level - 1) * 1.25}rem` }"
        :draggable="writable"
        @click="emit('select', node.id)"
        @keydown.enter.prevent="emit('select', node.id)"
        @keydown="onKey($event, node)"
        @dragstart="onDragStart($event, node)"
        @dragover="onDragOver($event, node)"
        @drop="onDrop($event, node)"
        @dragend="onDragEnd"
      >
        <UIcon
          :name="node.written ? 'i-lucide-circle-check' : 'i-lucide-circle'"
          class="size-4 shrink-0"
          :class="node.written ? 'text-success' : 'text-muted'"
          :data-testid="node.written ? 'chapter-written' : 'chapter-open'"
        />
        <span class="min-w-0 truncate" :title="node.title" data-testid="tree-title">{{ node.title }}</span>
        <span class="sr-only">{{ node.written ? t('documentation.tree.written') : t('documentation.tree.open') }}</span>
        <span v-if="(markers?.[node.id]?.length ?? 0) > 0" class="ms-auto flex shrink-0 items-center gap-0.5" :data-testid="`chapter-people-${node.id}`">
          <span
            v-for="person in markers![node.id]!.slice(0, MAX_MARKERS)"
            :key="person.key"
            role="img"
            :aria-label="t('documentation.collab.participants.inChapter', { name: person.displayName })"
            :title="person.displayName"
            class="flex size-5 items-center justify-center rounded-full text-[0.625rem] font-semibold text-inverted"
            :style="{ backgroundColor: colourVar(person.colour) }"
            data-testid="chapter-person"
          >{{ initials(person.displayName) }}</span>
          <span v-if="markers![node.id]!.length > MAX_MARKERS" class="text-xs text-muted" :aria-label="t('presence.moreLabel', { count: markers![node.id]!.length - MAX_MARKERS })">{{ t('presence.more', { count: markers![node.id]!.length - MAX_MARKERS }) }}</span>
        </span>
        <UBadge
          v-if="node.changed"
          class="ms-auto shrink-0"
          color="primary"
          variant="subtle"
          size="sm"
          :label="t('documentation.tree.changed')"
          :data-testid="`chapter-changed-${node.id}`"
        />
      </div>
    </li>
  </ul>
</template>
