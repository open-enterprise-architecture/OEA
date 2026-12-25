<script setup lang="ts">
import { computed, onMounted, provide, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import type { BrowserItem } from '../../../shared/api/navigation'
import { rateLimitMessage, type Rejection } from '../../../shared/api/problem'
import { panelVisible } from '../../../shared/layout/panelLayout'
import { useLiveView } from '../../../shared/live/useLiveView'
import { browserNodes, type BrowserNode } from '../state/browserNodes'
import { HIERARCHY_CONTEXT, type HierarchyContext } from '../state/hierarchyContext'
import { addStructuringAid, browser, DASHBOARDS_KEY, drag, loadBrowser, loadCategory, moveComponent, refreshDashboards, removeStructuringAid } from '../../../shared/state/navigation'
import { session } from '../../../shared/state/session'
import BrowserNodeRow from './BrowserNodeRow.vue'
import DeleteAidDialog from './DeleteAidDialog.vue'
import MoveToDialog from './MoveToDialog.vue'
import NewAidDialog from './NewAidDialog.vue'

// The browser tab of the sidebar (SCR-055; US-132, US-133, REQ-138 to REQ-140; design D4 of us-132-solution-browser):
// "Current state" first, then the plateaus and the group "Projects" with their active solutions, each with its
// categories and the number of their objects. A category loads its objects when it is expanded first. It follows the dashboards of others
// (US-176, design D4 of us-176-dashboards-in-explorer): a hint with a dashboard reads the top level and the loaded pages of the category
// Dashboards again, keeping what is expanded; an open dialog, a drag, a write and a "Load more" of Dashboards defer the read, and a
// collapsed explorer reads nothing.

const props = defineProps<{ fetchFn?: typeof fetch }>()
const emit = defineEmits<{ navigate: [] }>()
const { t } = useI18n()

const permissions = computed(() => new Set((session.me?.permissions ?? []).map((entry) => entry.permission)))

// the dialogs of the hierarchy (US-135, US-136): "Move to…", "New structuring aid" and the warning before deleting an aid
const moving = ref<BrowserItem | null>(null)
const moveOpen = ref(false)
const aidParent = ref<BrowserItem | null>(null)
const aidOpen = ref(false)
const deleting = ref<BrowserItem | null>(null)
const deleteOpen = ref(false)
// the message of a refused drop or move, shown until the next change; the tree stays as it was
const changeError = ref<string>()

function describe(rejection: Rejection): string {
  if (rejection.status === 422) {
    return t('browser.moveInvalid')
  }
  if (rejection.status === 409) {
    return t('browser.moveBlocked')
  }
  if (rejection.status === 412) {
    return t('browser.stale')
  }
  return rateLimitMessage(rejection) ?? t('browser.changeFailed')
}

// writes of the explorer that run; a read after a hint waits for them
const writes = ref(0)

async function move(item: BrowserItem, parentId: number | null) {
  changeError.value = undefined
  writes.value += 1
  try {
    const rejection = await moveComponent(item, parentId, props.fetchFn)
    if (rejection) {
      changeError.value = describe(rejection)
    }
  } finally {
    writes.value -= 1
  }
}

/** Runs a write of the structuring aids; the read after a hint waits for it. */
async function track<T>(write: Promise<T>): Promise<T> {
  writes.value += 1
  try {
    return await write
  } finally {
    writes.value -= 1
  }
}

const context = reactive<HierarchyContext>({
  canWrite: computed(() => permissions.value.has('entity:write')) as unknown as boolean,
  canDelete: computed(() => permissions.value.has('entity:write') && permissions.value.has('entity:delete')) as unknown as boolean,
  moveTo(item) {
    moving.value = item
    moveOpen.value = true
  },
  newAid(parent) {
    aidParent.value = parent
    aidOpen.value = true
  },
  deleteAid(item) {
    deleting.value = item
    deleteOpen.value = true
  },
  drop(dragged, target) {
    void move(dragged, target === null ? null : Number(target.id))
  },
  fetchFn: props.fetchFn,
})
provide(HIERARCHY_CONTEXT, context)

const nodes = computed(() => (browser.view ? browserNodes(browser.view, (key) => t(key)) : []))

const visible = computed(() => panelVisible('explorer'))

onMounted(() => {
  // what is there from a former visit is read once more, as the tab was not mounted and heard no hint
  if (browser.view) live.touch()
  else void loadBrowser(props.fetchFn)
})

watch(visible, (shown) => {
  if (shown && browser.view) live.touch()
})

const live = useLiveView({
  concerns(event) {
    if (!browser.view) return false
    if (event.type === 'changes') return event.all || event.dashboards.length > 0
    return event.type === 'access_changed'
  },
  busy: () =>
    !visible.value ||
    moveOpen.value ||
    aidOpen.value ||
    deleteOpen.value ||
    drag.item !== undefined ||
    writes.value > 0 ||
    browser.categories[DASHBOARDS_KEY]?.loading === true,
  async reload() {
    const result = await refreshDashboards(props.fetchFn)
    // an answer that a "Load more" or a newer read overtook leaves the view as it was: read once more
    if (result.dropped) live.touch()
    return result.requests
  },
})

function toggle(node: BrowserNode) {
  // an empty node has nothing to show
  if (node.count === 0) {
    return
  }
  if (browser.expanded.has(node.key)) {
    browser.expanded.delete(node.key)
    return
  }
  browser.expanded.add(node.key)
  if (node.query) {
    void loadCategory(node.key, node.query, props.fetchFn)
  }
}

function more(node: BrowserNode) {
  if (node.query) {
    void loadCategory(node.key, node.query, props.fetchFn, true)
  }
}
</script>

<template>
  <nav data-testid="solution-browser" :aria-label="t('browser.title')" class="flex flex-col gap-2">
    <p v-if="browser.failed && !browser.view" data-testid="browser-load-failed" class="flex flex-col items-start gap-2 text-sm text-error">
      {{ t('browser.loadFailed') }}
      <UButton size="xs" color="neutral" variant="outline" :label="t('navigation.retry')" @click="loadBrowser(fetchFn, true)" />
    </p>
    <ul v-else-if="browser.view" role="tree" :aria-label="t('browser.title')">
      <BrowserNodeRow v-for="node in nodes" :key="node.key" :node="node" :depth="0" :fetch-fn="fetchFn" @toggle="toggle" @more="more" @navigate="emit('navigate')" />
    </ul>
    <p v-if="changeError" data-testid="browser-change-error" role="alert" class="flex items-start justify-between gap-2 rounded-md bg-error/10 p-2 text-sm text-error">
      {{ changeError }}
      <UButton size="xs" color="neutral" variant="ghost" icon="i-lucide-x" :aria-label="t('browser.dismiss')" @click="changeError = undefined" />
    </p>
    <MoveToDialog v-model:open="moveOpen" :item="moving" :fetch-fn="fetchFn" @choose="moving && move(moving, $event)" />
    <NewAidDialog
      v-model:open="aidOpen"
      :parent-name="aidParent?.name ?? null"
      :create="(name, description) => track(addStructuringAid({ name, description, parentEntityId: aidParent ? Number(aidParent.id) : null }, fetchFn))"
    />
    <DeleteAidDialog v-model:open="deleteOpen" :item="deleting" :remove="(item) => track(removeStructuringAid(item, fetchFn))" />
  </nav>
</template>
