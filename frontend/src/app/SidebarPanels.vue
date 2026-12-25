<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { sidebarTab, type SidebarTab } from '../shared/state/navigation'
import { isPortalSession, session } from '../shared/state/session'
import NavigationTree from '../features/navigation/components/NavigationTree.vue'
import PortalBrowser from '../features/portal/components/PortalBrowser.vue'
import PortalTree from '../features/portal/components/PortalTree.vue'
import SolutionBrowser from '../features/navigation/components/SolutionBrowser.vue'

// The two tabs of the sidebar (SCR-055; US-132 AC1, design D4 of us-132-solution-browser): "Browser" is
// active when the session starts, "Navigation tree" holds the tree unchanged. The chosen tab is kept for the
// session in `sidebarTab`, so it stays while the person moves between pages. A portal session (`portal:read` without `entity:read`) gets the
// explorer of the portal in both tabs, which reads portal operations only (US-175, design D4 of us-175-portal-frame).

const props = defineProps<{ canManage: boolean; fetchFn?: typeof fetch }>()
const emit = defineEmits<{ navigate: [] }>()
const { t } = useI18n()

const portal = computed(() => isPortalSession(session.me))
const items = computed(() => [
  { label: t('browser.tab'), value: 'browser' },
  { label: t('navigation.tabTree'), value: 'tree' },
])
const active = computed<SidebarTab>({
  get: () => sidebarTab.value,
  set: (value) => {
    sidebarTab.value = value
  },
})
</script>

<template>
  <div class="flex flex-col gap-3">
    <UTabs v-model="active" data-testid="sidebar-tabs" :items="items" :content="false" size="sm" variant="link" color="neutral" class="w-full" />
    <div role="tabpanel" :aria-label="active === 'browser' ? t('browser.tab') : t('navigation.tabTree')">
      <template v-if="portal">
        <PortalBrowser v-if="active === 'browser'" :fetch-fn="props.fetchFn" @navigate="emit('navigate')" />
        <PortalTree v-else :fetch-fn="props.fetchFn" @navigate="emit('navigate')" />
      </template>
      <SolutionBrowser v-else-if="active === 'browser'" :fetch-fn="props.fetchFn" @navigate="emit('navigate')" />
      <NavigationTree v-else :can-manage="canManage" :fetch-fn="props.fetchFn" @navigate="emit('navigate')" />
    </div>
  </div>
</template>
