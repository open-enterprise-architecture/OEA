<script setup lang="ts">
import { computed, provide, shallowRef } from 'vue'
import { useI18n } from 'vue-i18n'
import EntityDetailsModal from '../features/entity/components/EntityDetailsModal.vue'
import LogoutOfflineDialog from '../features/diagram/offline/LogoutOfflineDialog.vue'
import PanelResizer from '../shared/layout/PanelResizer.vue'
import { closeOverlay, layout, overlay, wide } from '../shared/layout/panelLayout'
import { PROPERTIES_HOST } from '../shared/layout/propertiesHost'
import { useApplicationLive } from '../shared/live/applicationLive'
import { session } from '../shared/state/session'
import AppHeader from './AppHeader.vue'
import { useFrame } from './frame'
import PropertiesPanel from './PropertiesPanel.vue'
import SidebarPanels from './SidebarPanels.vue'
import SidePanel from './SidePanel.vue'

// The main window (US-170, design D1 and D2 of us-170-main-window): the menu bar on top, below it the explorer, the page in
// the work area and the properties panel, each area scrolling on its own. The panels show for a session with `entity:read`
// on every route except login, setup, password and second factor; the portal gets the explorer only. The work area is the
// container of the container queries of the pages. Below 1,024 px the panels lie over it. The same elements serve every
// page, so that a change of the session does not mount the page again. The default slot replaces the routed page, for the stories.
const props = defineProps<{ fetchFn?: typeof fetch }>()
const { t } = useI18n()
useApplicationLive(props.fetchFn)
const { framed, hasProperties } = useFrame()

const host = shallowRef<HTMLElement | null>(null)
provide(PROPERTIES_HOST, host)

const permissions = computed(() => new Set((session.me?.permissions ?? []).map((entry) => entry.permission)))
// every change of the tree answers with the names of its entries, so it needs entity:read too (design D7 of us-095)
const canManage = computed(() => permissions.value.has('viewpoint:manage') && permissions.value.has('entity:read'))
const docked = computed(() => wide.value)
</script>

<template>
  <div class="contents">
    <div class="flex flex-col" :class="framed ? 'h-dvh overflow-hidden' : 'min-h-dvh'" data-testid="main-window">
      <AppHeader :fetch-fn="props.fetchFn" />
      <div class="flex min-h-0 flex-1" data-testid="main-window-body">
        <SidePanel v-if="framed" panel="explorer" tag="nav" :label="t('mainWindow.explorer')">
          <div data-testid="app-sidebar">
            <SidebarPanels :can-manage="canManage" :fetch-fn="props.fetchFn" @navigate="closeOverlay" />
          </div>
        </SidePanel>
        <PanelResizer v-if="framed && docked && !layout.explorer.collapsed" panel="explorer" controls="panel-explorer" :label="t('mainWindow.resizer.explorer')" />
        <div class="@container min-w-0 flex-1" :class="framed ? 'overflow-y-auto' : ''" data-testid="work-area">
          <slot>
            <RouterView v-slot="{ Component, route }">
              <component :is="Component" :key="route.meta.remount ? route.path : undefined" />
            </RouterView>
          </slot>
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
