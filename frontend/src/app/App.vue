<script setup lang="ts">
import AppHeader from './AppHeader.vue'
import AppSidebar from './AppSidebar.vue'
import EntityDetailsModal from '../features/entity/components/EntityDetailsModal.vue'
import LogoutOfflineDialog from '../features/diagram/offline/LogoutOfflineDialog.vue'
import { useApplicationLive } from '../shared/live/applicationLive'

useApplicationLive()
</script>

<template>
  <UApp>
    <AppHeader />
    <div class="flex min-h-[calc(100dvh-3.5rem)]">
      <AppSidebar />
      <div class="min-w-0 flex-1">
        <RouterView />
      </div>
    </div>
    <EntityDetailsModal />
    <LogoutOfflineDialog />
  </UApp>
</template>
