<script setup lang="ts">
import { computed, inject, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import type { BrowserItem } from '../../../shared/api/navigation'
import { itemSelection, useExplorerSelection } from '../state/explorerSelection'
import { selectionKey, selectionState, type EntitySelection, type ObjectSelection } from '../../../shared/state/selection'
import type { BrowserNode } from '../state/browserNodes'
import { HIERARCHY_CONTEXT } from '../state/hierarchyContext'
import { browser, canDropOn, drag } from '../../../shared/state/navigation'
import BrowserEntityRow from './BrowserEntityRow.vue'

// One node of the solution browser (SCR-055; design D4 of us-132-solution-browser): the expand toggle, the
// name with its count, the children, and for a category its objects page by page. A catalog, diagram or dashboard opens and selects with
// one click, an entity or a delta selects with one click and opens its change history with a double click or Enter
// (US-170, design D4 of us-170-main-window). Links are built from kind and ID.

const props = defineProps<{ node: BrowserNode; depth: number; fetchFn?: typeof fetch }>()
const emit = defineEmits<{ toggle: [node: BrowserNode]; more: [node: BrowserNode]; navigate: [] }>()
const { t } = useI18n()

const context = inject(HIERARCHY_CONTEXT, undefined)
const { selectEntity, openEntity, selectObject } = useExplorerSelection(() => emit('navigate'))

/** The route of a catalog, diagram or dashboard */
function objectRoute(item: BrowserItem): string {
  return `/${item.kind}s/${encodeURIComponent(item.id)}`
}

function deltaSubject(item: BrowserItem): EntitySelection {
  return itemSelection(item, props.node.query?.solutionId ? { id: props.node.query.solutionId, name: props.node.solutionName ?? '' } : undefined) as EntitySelection
}

function itemSelected(item: BrowserItem): boolean {
  return selectionKey(selectionState.current) === selectionKey(item.kind === 'delta' ? deltaSubject(item) : itemSelection(item))
}
// the components of "Current state" form the hierarchy: the root level takes drops and new structuring aids (US-135, US-136)
const hierarchy = computed(() => props.node.kind === 'components' && props.node.query?.scope === 'current-state')
const writable = computed(() => hierarchy.value && context?.canWrite === true)
const marker = ref<'valid' | 'invalid'>()

function dragOver(event: DragEvent) {
  const dragged = drag.item
  if (!writable.value || !dragged) {
    return
  }
  const valid = canDropOn(dragged, null)
  marker.value = valid ? 'valid' : 'invalid'
  if (valid) {
    event.preventDefault()
  }
}

function drop(event: DragEvent) {
  marker.value = undefined
  const dragged = drag.item
  if (!writable.value || !dragged) {
    return
  }
  drag.item = undefined
  if (canDropOn(dragged, null)) {
    event.preventDefault()
    context?.drop(dragged, null)
  }
}

const open = (): boolean => browser.expanded.has(props.node.key)
const empty = (): boolean => props.node.count === 0
const state = () => browser.categories[props.node.key]
const canExpand = (): boolean => !empty() && (props.node.children.length > 0 || props.node.query !== undefined)

const NODE_ICONS: Record<BrowserNode['kind'], string> = {
  'current-state': 'i-lucide-layers',
  plateau: 'i-lucide-flag',
  projects: 'i-lucide-folder-kanban',
  solution: 'i-lucide-milestone',
  components: 'i-lucide-box',
  connections: 'i-lucide-cable',
  catalogs: 'i-lucide-table-2',
  diagrams: 'i-lucide-workflow',
  dashboards: 'i-lucide-layout-dashboard',
}

const DELTA_COLORS = { new: 'success', modified: 'warning', retiring: 'error' } as const

function deltaLabel(item: BrowserItem): string {
  return item.deltaType ? t(`browser.delta.${item.deltaType}`) : ''
}

function itemIcon(item: BrowserItem): string {
  if (item.kind === 'diagram') return 'i-lucide-workflow'
  if (item.kind === 'dashboard') return 'i-lucide-layout-dashboard'
  return item.kind === 'catalog' ? 'i-lucide-table-2' : item.kind === 'delta' ? 'i-lucide-git-compare' : 'i-lucide-box'
}
</script>

<template>
  <li data-testid="browser-node" :data-node-key="node.key" role="treeitem" :aria-level="depth + 1" :aria-expanded="canExpand() ? open() : undefined">
    <div
      class="flex items-center gap-1 rounded-md pe-1 hover:bg-elevated"
      :class="marker === 'valid' ? 'ring-2 ring-primary' : marker === 'invalid' ? 'ring-2 ring-error cursor-not-allowed' : ''"
      :style="{ paddingInlineStart: `${depth * 0.75}rem` }"
      :data-drop="marker"
      @dragover="dragOver"
      @dragleave="marker = undefined"
      @drop="drop"
    >
      <UButton
        data-testid="browser-toggle"
        size="xs"
        color="neutral"
        variant="ghost"
        :icon="open() ? 'i-lucide-chevron-down' : 'i-lucide-chevron-right'"
        :aria-label="t(open() ? 'navigation.collapse' : 'navigation.expand', { name: node.label })"
        :class="canExpand() ? '' : 'invisible'"
        :tabindex="canExpand() ? undefined : -1"
        @click="emit('toggle', node)"
      />
      <UIcon :name="NODE_ICONS[node.kind]" class="size-4 shrink-0" :class="empty() ? 'text-dimmed' : 'text-muted'" aria-hidden="true" />
      <button
        type="button"
        data-testid="browser-label"
        class="min-w-0 flex-1 truncate py-1 text-start text-sm"
        :class="empty() ? 'text-muted' : 'text-default'"
        :data-empty="empty() ? 'true' : undefined"
        @click="canExpand() && emit('toggle', node)"
      >
        {{ node.label }}<template v-if="node.count !== undefined"> ({{ node.count }})</template>
      </button>
      <UButton
        v-if="writable"
        data-testid="browser-new-aid"
        size="xs"
        color="neutral"
        variant="ghost"
        icon="i-lucide-folder-plus"
        :aria-label="t('browser.newAid')"
        @click="context!.newAid(null)"
      />
      <RouterLink
        v-if="node.solutionId"
        data-testid="browser-solution-link"
        :to="`/solutions/${encodeURIComponent(node.solutionId)}`"
        class="shrink-0 rounded-md p-1 text-muted hover:text-default"
        :aria-label="t('browser.openSolution', { name: node.label })"
        @click="emit('navigate')"
      >
        <UIcon name="i-lucide-external-link" class="size-4" aria-hidden="true" />
      </RouterLink>
    </div>
    <ul v-if="open() && canExpand()" role="group">
      <BrowserNodeRow v-for="child in node.children" :key="child.key" :node="child" :depth="depth + 1" :fetch-fn="fetchFn" @toggle="emit('toggle', $event)" @more="emit('more', $event)" @navigate="emit('navigate')" />
      <template v-if="node.query">
        <template v-for="item in state()?.items ?? []" :key="`${item.kind}:${item.id}`">
        <BrowserEntityRow v-if="item.kind === 'entity'" :item="item" :depth="depth + 1" :hierarchy="hierarchy" :fetch-fn="fetchFn" @navigate="emit('navigate')" />
        <li
          v-else
          data-testid="browser-item"
          :data-item-kind="item.kind"
          role="treeitem"
          :aria-level="depth + 2"
        >
          <div class="flex items-center gap-1 rounded-md pe-1 hover:bg-elevated" :style="{ paddingInlineStart: `${(depth + 1) * 0.75 + 1.5}rem` }">
            <UIcon :name="itemIcon(item)" class="size-4 shrink-0 text-muted" aria-hidden="true" />
            <button
              v-if="item.kind === 'delta'"
              type="button"
              data-testid="browser-item-link"
              class="min-w-0 flex-1 truncate rounded-sm py-1 text-start text-sm text-default hover:underline"
              :class="itemSelected(item) ? 'bg-primary/10 font-semibold text-highlighted' : ''"
              :aria-current="itemSelected(item) ? 'true' : undefined"
              @click="selectEntity(deltaSubject(item))"
              @dblclick="openEntity(deltaSubject(item))"
              @keydown.enter.prevent="openEntity(deltaSubject(item))"
            >
              {{ item.name }}
            </button>
            <RouterLink
              v-else
              data-testid="browser-item-link"
              :to="objectRoute(item)"
              class="min-w-0 flex-1 truncate py-1 text-sm text-default hover:underline"
              :class="itemSelected(item) ? 'font-semibold text-highlighted' : ''"
              :aria-current="itemSelected(item) ? 'true' : undefined"
              @click="selectObject(itemSelection(item) as ObjectSelection)"
            >
              {{ item.name }}
            </RouterLink>
            <UBadge v-if="item.notation" data-testid="browser-item-notation" color="neutral" variant="outline" size="sm" :label="item.notation" />
            <UBadge v-if="item.metatypeAbbreviation" data-testid="browser-item-abbreviation" color="neutral" variant="outline" size="sm" :label="item.metatypeAbbreviation" />
            <UBadge
              v-if="item.deltaType"
              data-testid="browser-item-delta"
              :data-delta-type="item.deltaType"
              :color="DELTA_COLORS[item.deltaType]"
              variant="subtle"
              size="sm"
              :label="deltaLabel(item)"
            />
          </div>
        </li>
        </template>
        <li v-if="state()?.failed" data-testid="browser-category-failed" class="flex flex-col items-start gap-1 py-1 text-sm text-error" :style="{ paddingInlineStart: `${(depth + 1) * 0.75 + 1.5}rem` }">
          {{ t('browser.loadFailed') }}
          <UButton size="xs" color="neutral" variant="outline" :label="t('navigation.retry')" @click="emit('more', node)" />
        </li>
        <li v-else-if="state()?.loading" data-testid="browser-category-loading" class="py-1 text-sm text-muted" :style="{ paddingInlineStart: `${(depth + 1) * 0.75 + 1.5}rem` }">
          {{ t('browser.loading') }}
        </li>
        <li v-else-if="state() && state()!.items.length < state()!.total" :style="{ paddingInlineStart: `${(depth + 1) * 0.75 + 1.5}rem` }">
          <UButton data-testid="browser-load-more" size="xs" color="neutral" variant="link" :label="t('browser.loadMore')" @click="emit('more', node)" />
        </li>
      </template>
    </ul>
  </li>
</template>
