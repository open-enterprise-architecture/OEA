<script setup lang="ts">
import { computed, onMounted } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import NotificationBell from '../features/notification/components/NotificationBell.vue'
import { overlay, toggleOverlay, wide } from '../shared/layout/panelLayout'
import { endSession, refreshSession, session } from '../shared/state/session'
import { confirmLogout } from '../features/diagram/offline/logout'
import { confirmInputsLost } from '../shared/workspace/unsaved'
import { useFrame } from './frame'
import { MENU_GROUPS, visibleGroups, type MenuGroupId } from './menu'

// The menu bar of the main window (US-170 AC8, design D3 of us-170-main-window): "OEA" on the left, the grouped menus,
// and notifications, profile and logout on the right. Below 1,024 px one button "Menu" holds all groups, and a button each
// opens the explorer and the properties panel over the work area.
const props = defineProps<{ fetchFn?: typeof fetch }>()
const router = useRouter()
const { t } = useI18n()
const { framed, hasProperties, hasLog } = useFrame()

const permissions = computed(() => new Set((session.me?.permissions ?? []).map((entry) => entry.permission)))
const groups = computed(() => visibleGroups(permissions.value))

interface Item {
  label: string
  to: string
  exact: boolean
  testId: string
  type?: 'label'
}

function items(group: MenuGroupId): Item[] {
  return (groups.value.find((entry) => entry.id === group)?.entries ?? []).map((entry) => ({
    label: t(entry.label),
    to: entry.to,
    exact: true,
    testId: entry.testId,
  }))
}

/** The entries of one menu */
const menus = computed(() => groups.value.map((group) => ({ id: group.id, label: t(`mainWindow.menu.${group.id}`), items: items(group.id) })))
/** All groups of the narrow window in one menu, each under its name */
const allItems = computed(() =>
  MENU_GROUPS.flatMap((id) => {
    const entries = items(id)
    return entries.length === 0 ? [] : [[{ type: 'label' as const, label: t(`mainWindow.menu.${id}`) }], entries]
  }),
)

onMounted(() => {
  if (!session.loaded) {
    void refreshSession(props.fetchFn)
  }
})

// the link to the login leaves the tabs like a logout does: unsaved inputs are asked about first (design D6)
async function toLogin() {
  if (!(await confirmInputsLost())) return
  await router.push('/login')
}

async function logOut() {
  // changes made offline are lost with the logout: the person is asked first (US-164 AC7)
  // unsaved inputs of the tabs first, then the changes kept offline; "Cancel" in the second keeps both (US-173, design D6)
  if (!(await confirmInputsLost())) return
  const principal = session.me?.principal
  if (!(await confirmLogout(principal?.principalType === 'person' ? (principal.id ?? undefined) : undefined))) return
  await endSession(props.fetchFn)
  await router.push('/login')
}
</script>

<template>
  <header class="flex shrink-0 items-center justify-between gap-2 border-b border-default px-3 py-2">
    <div class="flex min-w-0 items-center gap-2">
      <UButton
        v-if="framed && !wide"
        data-testid="header-navigation"
        size="sm"
        color="neutral"
        variant="ghost"
        icon="i-lucide-panel-left"
        :aria-label="t('navigation.open')"
        :aria-expanded="overlay === 'explorer'"
        aria-controls="panel-explorer"
        @click="toggleOverlay('explorer')"
      />
      <RouterLink to="/" class="font-semibold">OEA</RouterLink>
      <nav v-if="session.me" class="flex items-center gap-1" :aria-label="t('mainWindow.menu.label')">
        <template v-if="wide">
          <UDropdownMenu v-for="menu in menus" :key="menu.id" :items="menu.items" :content="{ align: 'start' }">
            <UButton :data-testid="`menu-${menu.id}`" size="sm" color="neutral" variant="ghost" trailing-icon="i-lucide-chevron-down" :label="menu.label" />
            <template #item-label="{ item }">
              <span :data-testid="(item as { testId?: string }).testId">{{ item.label }}</span>
            </template>
          </UDropdownMenu>
        </template>
        <UDropdownMenu v-else-if="allItems.length > 0" :items="allItems" :content="{ align: 'start' }">
          <UButton data-testid="menu-all" size="sm" color="neutral" variant="ghost" icon="i-lucide-menu" :label="t('mainWindow.menu.all')" />
          <template #item-label="{ item }">
            <span :data-testid="(item as { testId?: string }).testId">{{ item.label }}</span>
          </template>
        </UDropdownMenu>
      </nav>
    </div>
    <div class="flex shrink-0 items-center gap-2">
      <template v-if="session.me">
        <NotificationBell :fetch-fn="fetchFn" />
        <RouterLink to="/me" data-testid="header-profile" class="max-w-40 truncate">{{ session.me.principal.displayName }}</RouterLink>
        <UButton data-testid="header-logout" size="sm" color="neutral" variant="ghost" :label="t('common.logOut')" @click="logOut" />
        <UButton
          v-if="hasLog && !wide"
          data-testid="header-log"
          size="sm"
          color="neutral"
          variant="ghost"
          icon="i-lucide-list-checks"
          :aria-label="t('messageLog.open')"
          :aria-expanded="overlay === 'log'"
          aria-controls="panel-log"
          @click="toggleOverlay('log')"
        />
        <UButton
          v-if="hasProperties && !wide"
          data-testid="header-properties"
          size="sm"
          color="neutral"
          variant="ghost"
          icon="i-lucide-panel-right"
          :aria-label="t('mainWindow.properties.open')"
          :aria-expanded="overlay === 'properties'"
          aria-controls="panel-properties"
          @click="toggleOverlay('properties')"
        />
      </template>
      <UButton v-else-if="session.loaded" data-testid="header-login" size="sm" variant="ghost" :label="t('login.submit')" @click="toLogin" />
    </div>
  </header>
</template>
