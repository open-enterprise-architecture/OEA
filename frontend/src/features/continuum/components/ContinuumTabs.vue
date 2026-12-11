<script setup lang="ts">
import { useI18n } from 'vue-i18n'
import { useRoute } from 'vue-router'

// The two views of the Enterprise Continuum: "Library" (SCR-034) and "Conformance analysis" (SCR-036; design D9 of
// us-118-abb-coverage). The pages show them to holders of entity:read.
const { t } = useI18n()
const route = useRoute()

const TABS = [
  { to: '/continuum', name: 'continuum', label: 'continuum.tabs.library' },
  { to: '/continuum/analysis', name: 'continuum-analysis', label: 'continuum.tabs.analysis' },
] as const
</script>

<template>
  <nav class="flex gap-1 border-b border-default" :aria-label="t('continuum.tabs.label')" data-testid="continuum-tabs">
    <RouterLink
      v-for="tab in TABS"
      :key="tab.name"
      :to="tab.to"
      class="-mb-px border-b-2 px-3 py-2 text-sm font-medium"
      :class="route.name === tab.name ? 'border-primary text-highlighted' : 'border-transparent text-muted hover:text-highlighted'"
      :aria-current="route.name === tab.name ? 'page' : undefined"
      :data-testid="`continuum-tab-${tab.name}`"
    >
      {{ t(tab.label) }}
    </RouterLink>
  </nav>
</template>
