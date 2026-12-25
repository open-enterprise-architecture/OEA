<script setup lang="ts">
import { computed, onMounted, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { RequestRejected } from '../../../shared/api/problem'
import { panelVisible } from '../../../shared/layout/panelLayout'
import { RetryLater, useLiveView } from '../../../shared/live/useLiveView'
import { loadLists, loadTree, ownExplorer, portalExplorer } from '../state/portalExplorer'
import PortalTreeFolder from './PortalTreeFolder.vue'

// The tab "Navigation tree" of the explorer of the portal (US-175, design D1 and D4 of us-175-portal-frame): the folders with what the
// reader may see in them, read-only. A folder without visible content is not in the answer. It reads again for changes of catalogs, of dashboards and of
// entities of a catalog it lists; a change of the tree itself shows on the next read, as the event stream has no hint for it. A collapsed
// explorer reads nothing.

const props = defineProps<{ fetchFn?: typeof fetch }>()
const emit = defineEmits<{ navigate: [] }>()
const { t } = useI18n()

const visible = computed(() => panelVisible('explorer'))
const types = computed(() => new Set((portalExplorer.catalogs ?? []).map((catalog) => catalog.primaryMetatypeId)))

function toggle(id: string) {
  if (portalExplorer.folders.has(id)) portalExplorer.folders.delete(id)
  else portalExplorer.folders.add(id)
}

onMounted(() => {
  ownExplorer()
  if (!visible.value) return
  if (portalExplorer.root === undefined) void loadTree(props.fetchFn)
  else live.touch()
})

watch(visible, (shown) => {
  if (!shown) return
  if (portalExplorer.root === undefined) void loadTree(props.fetchFn)
  else live.touch()
})

const live = useLiveView({
  concerns(event) {
    if (portalExplorer.root === undefined) return false
    if (event.type === 'changes') {
      // the catalogs are not known when this tab was the only one opened: every entity hint concerns the tree then
      return event.all || event.catalogs.length > 0 || event.dashboards.length > 0 || event.entities.some((entity) => portalExplorer.catalogs === undefined || types.value.has(entity.metatypeId))
    }
    return event.type === 'access_changed'
  },
  busy: () => !visible.value,
  async reload() {
    try {
      // the catalogs decide which hints of entities concern the tree, so they are kept current with it
      const known = portalExplorer.catalogs !== undefined
      await Promise.all([loadTree(props.fetchFn, true), known ? loadLists(props.fetchFn, true) : undefined])
      return known ? 3 : 1
    } catch (error) {
      if (error instanceof RequestRejected && error.rejection.status === 429) throw new RetryLater((error.rejection.retryAfterSeconds ?? 30) * 1000)
      throw error
    }
  },
})
</script>

<template>
  <nav data-testid="portal-tree" :aria-label="t('navigation.title')" class="flex flex-col gap-2">
    <p v-if="portalExplorer.treeFailed && portalExplorer.root === undefined" data-testid="portal-tree-failed" class="flex flex-col items-start gap-2 text-sm text-error">
      {{ t('navigation.loadFailed') }}
      <UButton size="xs" color="neutral" variant="outline" :label="t('navigation.retry')" @click="loadTree(fetchFn)" />
    </p>
    <p v-else-if="portalExplorer.treeLoading && portalExplorer.root === undefined" data-testid="portal-tree-loading" class="px-2 text-sm text-muted">{{ t('browser.loading') }}</p>
    <p v-else-if="portalExplorer.root === null" data-testid="portal-tree-empty" class="px-2 text-sm text-muted">{{ t('portal.explorer.treeEmpty') }}</p>
    <ul v-else-if="portalExplorer.root" role="tree" :aria-label="t('navigation.title')">
      <PortalTreeFolder :node="portalExplorer.root" :expanded="portalExplorer.folders" :depth="0" @toggle="toggle" @navigate="emit('navigate')" />
    </ul>
  </nav>
</template>
