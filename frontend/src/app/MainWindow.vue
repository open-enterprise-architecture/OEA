<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, provide, ref, shallowRef } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import EntityDetailsModal from '../features/entity/components/EntityDetailsModal.vue'
import LogoutOfflineDialog from '../shared/offline/LogoutOfflineDialog.vue'
import PanelResizer from '../shared/layout/PanelResizer.vue'
import { closeOverlay, layout, overlay, setBodyHeight, wide } from '../shared/layout/panelLayout'
import { PROPERTIES_HOST } from '../shared/layout/propertiesHost'
import { useApplicationLive } from '../shared/live/applicationLive'
import { session } from '../shared/state/session'
import { useDocumentOfflineHost } from '../features/documentation/offline/documentHost'
import { useSolutionOfflineHost } from '../features/solution/offline/host'
import AppHeader from './AppHeader.vue'
import OfflineStatus from './OfflineStatus.vue'
import LogPanel from './LogPanel.vue'
import { isFramelessPath, useFrame } from './frame'
import { tabsController } from './tabs/tabController'
import TabWorkArea from './tabs/TabWorkArea.vue'
import PropertiesPanel from './PropertiesPanel.vue'
import SidebarPanels from './SidebarPanels.vue'
import SidePanel from './SidePanel.vue'

// The main window (US-170, design D1 and D2 of us-170-main-window): the menu bar on top, below it the explorer, the page in
// the work area and the properties panel, each area scrolling on its own. The panels show for a session with `entity:read`
// or `portal:read` on every route except login, setup, password and second factor; the log needs `entity:read`
// (US-175). The work area is the
// container of the container queries of the pages. Below 1,024 px the panels lie over it. The same elements serve every
// page, so that a change of the session does not mount the page again. The default slot replaces the routed page, for the stories.
const props = defineProps<{ fetchFn?: typeof fetch }>()
const { t } = useI18n()
useApplicationLive(props.fetchFn)
// the kept changes of solutions are merged from here, also when no solution is open (US-169, design D4 and D7)
useSolutionOfflineHost(props.fetchFn)
useDocumentOfflineHost(props.fetchFn)
const { framed, hasProperties, hasLog } = useFrame()
const route = useRoute()
const tabs = tabsController(useRouter())

// The tabs show for a session with the frame, and stay while the session is unknown or has ended, so that a diagram keeps its
// offline editing (design D1 of us-173-work-area-tabs). A page without the frame unmounts them; the tabs are opened again from the storage.
// Until the session is known nothing shows: the page would be mounted once here and once more in its tab.
const tabsShown = computed(() => !isFramelessPath(route.path) && (framed.value || (session.me === undefined && tabs.state.value.tabs.length > 0)))

const host = shallowRef<HTMLElement | null>(null)
provide(PROPERTIES_HOST, host)

const permissions = computed(() => new Set((session.me?.permissions ?? []).map((entry) => entry.permission)))
// every change of the tree answers with the names of its entries, so it needs entity:read too (design D7 of us-095)
const canManage = computed(() => permissions.value.has('viewpoint:manage') && permissions.value.has('entity:read'))
const docked = computed(() => wide.value)

// the height of the body under the menu bar: the log keeps 240 px of it for the work area (US-172, design D5 of us-172-message-log)
const body = ref<HTMLElement>()
let observer: ResizeObserver | undefined
function measure() {
  if (body.value) setBodyHeight(body.value.clientHeight)
}
onMounted(() => {
  measure()
  if (typeof ResizeObserver !== 'undefined' && body.value) {
    observer = new ResizeObserver(measure)
    observer.observe(body.value)
  }
})
onBeforeUnmount(() => observer?.disconnect())
</script>

<template>
  <div class="contents">
    <div class="flex flex-col" :class="framed ? 'h-dvh overflow-hidden' : 'min-h-dvh'" data-testid="main-window">
      <AppHeader :fetch-fn="props.fetchFn" />
      <OfflineStatus />
      <div ref="body" class="flex min-h-0 flex-1" data-testid="main-window-body">
        <SidePanel v-if="framed" panel="explorer" tag="nav" :label="t('mainWindow.explorer')">
          <div data-testid="app-sidebar">
            <SidebarPanels :can-manage="canManage" :fetch-fn="props.fetchFn" @navigate="closeOverlay" />
          </div>
        </SidePanel>
        <PanelResizer v-if="framed && docked && !layout.explorer.collapsed" panel="explorer" controls="panel-explorer" :label="t('mainWindow.resizer.explorer')" />
        <!-- the work area with the message log under it (US-172) -->
        <div class="flex min-h-0 min-w-0 flex-1 flex-col">
          <main class="@container min-h-0 min-w-0 flex-1" :class="framed && !$slots.default ? 'overflow-hidden' : framed ? 'overflow-y-auto' : ''" data-testid="work-area">
            <slot>
              <TabWorkArea v-if="tabsShown" />
              <RouterView v-else-if="session.loaded || isFramelessPath(route.path)" />
            </slot>
          </main>
          <LogPanel v-if="hasLog" :fetch-fn="props.fetchFn" />
        </div>
        <PanelResizer v-if="hasProperties && docked && !layout.properties.collapsed" panel="properties" controls="panel-properties" :label="t('mainWindow.resizer.properties')" />
        <SidePanel v-if="hasProperties" panel="properties" tag="aside" :label="t('mainWindow.propertiesLabel')">
          <PropertiesPanel :fetch-fn="props.fetchFn" />
        </SidePanel>
      </div>
    </div>
    <div v-if="framed && !docked && overlay" class="fixed inset-0 z-30 bg-black/40" data-testid="panel-backdrop" @click="closeOverlay" />
    <EntityDetailsModal />
    <LogoutOfflineDialog />
  </div>
</template>
