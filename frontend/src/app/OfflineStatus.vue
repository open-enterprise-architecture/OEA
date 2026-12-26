<script setup lang="ts">
import DocumentOfflineStatus from './DocumentOfflineStatus.vue'
import SolutionOfflineStatus from './SolutionOfflineStatus.vue'

// The status lines of what is kept on this device under the menu bar (US-169, US-179): the solutions and the chapters, one line each, in one
// polite live region, so that a screen reader announces a change once. The diagram keeps its own status.
</script>

<template>
  <div role="status" aria-live="polite" data-testid="offline-status">
    <SolutionOfflineStatus :region="false" />
    <DocumentOfflineStatus :region="false" />
  </div>
</template>
