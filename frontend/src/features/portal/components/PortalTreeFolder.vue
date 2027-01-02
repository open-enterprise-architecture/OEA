<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { selectionKey, selectionState, type EntitySelection, type ObjectSelection } from '../../../shared/state/selection'
import { useExplorerSelection } from '../../navigation/state/explorerSelection'
import type { PortalTreeFolder, PortalTreeItem } from '../api/portal'

// One folder of the tree of the portal (US-175, design D4 of us-175-portal-frame): the expand toggle, the entries and the subfolders,
// without any action. A catalog, diagram or dashboard opens and selects with one click; an entity selects with one click and opens its portal view with a
// double click or Enter. Names are shown as text only.

const props = defineProps<{ node: PortalTreeFolder; expanded: ReadonlySet<string>; depth: number }>()
const emit = defineEmits<{ toggle: [id: string]; navigate: [] }>()
const { t } = useI18n()
const { selectEntity, openEntity, selectObject } = useExplorerSelection(() => emit('navigate'))

const open = computed(() => props.expanded.has(props.node.id))

const catalogSubject = (item: PortalTreeItem): ObjectSelection => ({ kind: 'catalog', id: item.catalogId ?? '', name: item.name })
const dashboardSubject = (item: PortalTreeItem): ObjectSelection => ({ kind: 'dashboard', id: item.dashboardId ?? '', name: item.name })
const diagramSubject = (item: PortalTreeItem): ObjectSelection => ({ kind: 'diagram', id: item.diagramId ?? '', name: item.name })
const entitySubject = (item: PortalTreeItem): EntitySelection => ({ kind: 'entity', entityId: item.entityId, name: item.name })
const objectSubject = (item: PortalTreeItem): ObjectSelection => (item.type === 'dashboard' ? dashboardSubject(item) : item.type === 'diagram' ? diagramSubject(item) : catalogSubject(item))
const objectRoute = (item: PortalTreeItem): string => {
  const subject = objectSubject(item)
  return `/portal/${subject.kind}s/${encodeURIComponent(subject.id)}`
}
const ICONS = { catalog: 'i-lucide-table-2', dashboard: 'i-lucide-layout-dashboard', diagram: 'i-lucide-workflow', entity: 'i-lucide-box' } as const
const selected = (item: PortalTreeItem) => selectionKey(selectionState.current) === selectionKey(item.type === 'entity' ? entitySubject(item) : objectSubject(item))
</script>

<template>
  <li data-testid="portal-tree-folder" :data-folder-id="node.id" role="treeitem" :aria-expanded="open" :aria-level="depth + 1">
    <div class="flex items-center gap-1 rounded-md pe-1 hover:bg-elevated" :style="{ paddingInlineStart: `${depth * 0.75}rem` }">
      <UButton
        data-testid="portal-tree-toggle"
        size="xs"
        color="neutral"
        variant="ghost"
        :icon="open ? 'i-lucide-chevron-down' : 'i-lucide-chevron-right'"
        :aria-label="t(open ? 'navigation.collapse' : 'navigation.expand', { name: node.name })"
        @click="emit('toggle', node.id)"
      />
      <UIcon :name="open ? 'i-lucide-folder-open' : 'i-lucide-folder'" class="size-4 shrink-0 text-muted" aria-hidden="true" />
      <button type="button" data-testid="portal-tree-folder-name" class="min-w-0 flex-1 truncate py-1 text-start text-sm text-default" @click="emit('toggle', node.id)">
        {{ node.name }}
      </button>
    </div>
    <ul v-if="open" role="group">
      <PortalTreeFolder v-for="child in node.folders" :key="child.id" :node="child" :expanded="expanded" :depth="depth + 1" @toggle="emit('toggle', $event)" @navigate="emit('navigate')" />
      <li v-for="item in node.items" :key="item.id" data-testid="portal-tree-item" :data-item-type="item.type" :data-item-id="item.id" role="treeitem" :aria-level="depth + 2">
        <div class="flex items-center gap-1 rounded-md pe-1 hover:bg-elevated" :style="{ paddingInlineStart: `${(depth + 1) * 0.75 + 1.5}rem` }">
          <UIcon :name="ICONS[item.type]" class="size-4 shrink-0 text-muted" aria-hidden="true" />
          <RouterLink
            v-if="item.type !== 'entity'"
            data-testid="portal-tree-item-link"
            :to="objectRoute(item)"
            class="min-w-0 flex-1 truncate py-1 text-sm text-default hover:underline"
            :class="selected(item) ? 'font-semibold text-highlighted' : ''"
            :aria-current="selected(item) ? 'true' : undefined"
            @click="selectObject(objectSubject(item))"
          >
            {{ item.name }}
          </RouterLink>
          <button
            v-else
            type="button"
            data-testid="portal-tree-item-link"
            class="min-w-0 flex-1 truncate rounded-sm py-1 text-start text-sm text-default hover:underline"
            :class="selected(item) ? 'bg-primary/10 font-semibold text-highlighted' : ''"
            :aria-current="selected(item) ? 'true' : undefined"
            @click="selectEntity(entitySubject(item))"
            @dblclick="openEntity(entitySubject(item))"
            @keydown.enter.prevent="openEntity(entitySubject(item))"
          >
            {{ item.name }}
          </button>
        </div>
      </li>
    </ul>
  </li>
</template>
