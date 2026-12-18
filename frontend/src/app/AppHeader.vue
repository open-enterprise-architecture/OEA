<script setup lang="ts">
import { computed, onMounted } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import NotificationBell from '../features/notification/components/NotificationBell.vue'
import { sidebar } from '../shared/state/navigation'
import { endSession, refreshSession, session } from '../shared/state/session'
import { confirmLogout } from '../features/diagram/offline/logout'

const props = defineProps<{ fetchFn?: typeof fetch }>()
const router = useRouter()
const { t } = useI18n()

// SCR-030 is readable with entity:read and changeable with metamodel:write
// the sidebar with the navigation tree needs entity:read; on narrow screens this button opens it (SCR-055)
const canSeeTree = computed(() => (session.me?.permissions ?? []).some((entry) => entry.permission === 'entity:read'))

// the portal needs portal:read, the catalogs entity:read (design D7 of s9-portal-catalogs), and
// the solutions entity:read as well (design D4 of us-038-create-solution)
const canSeePortal = computed(() => (session.me?.permissions ?? []).some((entry) => entry.permission === 'portal:read'))

// SCR-032 needs visibility:configure (design D5 of us-124-property-visibility)
const canConfigureVisibility = computed(() =>
  (session.me?.permissions ?? []).some((entry) => entry.permission === 'visibility:configure'),
)

// SCR-039 needs role:assign (design D5 of us-128-override-role-list)
const canAssignRoles = computed(() => (session.me?.permissions ?? []).some((entry) => entry.permission === 'role:assign'))

// SCR-071 needs role:assign (design D8 of us-150-four-eyes-approval); the bell is shown to persons only
// SCR-041 needs service-account:manage (design D8 of us-142-service-accounts)
const canManageServiceAccounts = computed(() =>
  (session.me?.permissions ?? []).some((entry) => entry.permission === 'service-account:manage'),
)

// SCR-038 needs settings:manage (design D9 of us-078-plantuml-drawio)
const canManageSettings = computed(() => (session.me?.permissions ?? []).some((entry) => entry.permission === 'settings:manage'))

// SCR-065 is readable with plateau:write, plateau:go-live or solution:write (design D8 of us-084-plateaus)
const canSeePlateaus = computed(() =>
  (session.me?.permissions ?? []).some((entry) => ['plateau:write', 'plateau:go-live', 'solution:write'].includes(entry.permission)),
)

// SCR-068 needs entity:restore (design D3 of s17-deleted-entities)
const canRestore = computed(() => (session.me?.permissions ?? []).some((entry) => entry.permission === 'entity:restore'))

const canSeeMetamodel = computed(() =>
  (session.me?.permissions ?? []).some((entry) => entry.permission === 'entity:read' || entry.permission === 'metamodel:write'),
)

onMounted(() => {
  if (!session.loaded) {
    void refreshSession(props.fetchFn)
  }
})

async function logOut() {
  // changes made offline are lost with the logout: the person is asked first (US-164 AC7)
  const principal = session.me?.principal
  if (!(await confirmLogout(principal?.principalType === 'person' ? (principal.id ?? undefined) : undefined))) return
  await endSession(props.fetchFn)
  await router.push('/login')
}
</script>

<template>
  <header class="flex items-center justify-between border-b border-default px-6 py-3">
    <div class="flex items-center gap-2">
      <UButton
        v-if="canSeeTree"
        data-testid="header-navigation"
        class="lg:hidden"
        size="sm"
        color="neutral"
        variant="ghost"
        icon="i-lucide-menu"
        :aria-label="t('navigation.open')"
        @click="sidebar.open = true"
      />
      <RouterLink to="/" class="font-semibold">OEA</RouterLink>
    </div>
    <nav class="flex items-center gap-3">
      <template v-if="session.me">
        <RouterLink v-if="canSeePortal" to="/portal" data-testid="header-portal">{{ t('portal.title') }}</RouterLink>
        <RouterLink v-if="canSeeTree" to="/catalogs" data-testid="header-catalogs">{{ t('catalogs.title') }}</RouterLink>
        <RouterLink v-if="canSeeTree" to="/dashboards" data-testid="header-dashboards">{{ t('dashboards.title') }}</RouterLink>
        <RouterLink v-if="canSeeTree" to="/diagrams" data-testid="header-diagrams">{{ t('diagrams.title') }}</RouterLink>
        <RouterLink v-if="canSeeTree" to="/lineage" data-testid="header-lineage">{{ t('lineage.title') }}</RouterLink>
        <RouterLink v-if="canSeeTree" to="/continuum" data-testid="header-continuum">{{ t('continuum.title') }}</RouterLink>
        <RouterLink v-if="canRestore" to="/entities/deleted" data-testid="header-deleted">{{ t('deletedEntities.title') }}</RouterLink>
        <RouterLink v-if="canSeeTree" to="/solutions" data-testid="header-solutions">{{ t('solutions.title') }}</RouterLink>
        <RouterLink v-if="canSeePlateaus" to="/plateaus" data-testid="header-plateaus">{{ t('plateaus.title') }}</RouterLink>
        <RouterLink v-if="canSeeMetamodel" to="/metamodel" data-testid="header-metamodel">{{ t('metamodel.title') }}</RouterLink>
        <RouterLink v-if="canConfigureVisibility" to="/admin/property-visibility" data-testid="header-visibility">{{
          t('visibility.title')
        }}</RouterLink>
        <RouterLink v-if="canConfigureVisibility" to="/admin/override-roles" data-testid="header-override">{{
          t('override.title')
        }}</RouterLink>
        <RouterLink v-if="canAssignRoles" to="/admin/roles" data-testid="header-roles">{{ t('roles.title') }}</RouterLink>
        <RouterLink v-if="canAssignRoles" to="/admin/approval-requests" data-testid="header-approvals">{{ t('approvals.title') }}</RouterLink>
        <RouterLink v-if="canManageServiceAccounts" to="/admin/service-accounts" data-testid="header-service-accounts">{{
          t('serviceAccounts.title')
        }}</RouterLink>
        <RouterLink v-if="canManageSettings" to="/admin/settings" data-testid="header-settings">{{ t('systemSettings.title') }}</RouterLink>
        <NotificationBell :fetch-fn="fetchFn" />
        <RouterLink to="/me" data-testid="header-profile">{{ session.me.principal.displayName }}</RouterLink>
        <UButton
          data-testid="header-logout"
          size="sm"
          color="neutral"
          variant="ghost"
          :label="t('common.logOut')"
          @click="logOut"
        />
      </template>
      <UButton
        v-else-if="session.loaded"
        data-testid="header-login"
        size="sm"
        variant="ghost"
        to="/login"
        :label="t('login.submit')"
      />
    </nav>
  </header>
</template>
