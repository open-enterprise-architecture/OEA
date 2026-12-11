<script setup lang="ts">
import { useI18n } from 'vue-i18n'
import type { components } from '../api/generated/schema'

// The badge "Imported – <package name>" of an imported entity or connection (US-111 AC2, design D7 of
// us-108-sbb-governance-protection); the version of the package is its tooltip. Own entities show nothing.
defineProps<{ sourcePackage?: components['schemas']['EntitySourcePackage'] | null }>()
const { t } = useI18n()
</script>

<template>
  <UBadge
    v-if="sourcePackage"
    color="neutral"
    variant="outline"
    icon="i-lucide-package"
    data-testid="imported-badge"
    :title="t('governance.importedVersion', { version: sourcePackage.version })"
    :label="t('governance.importedBadge', { name: sourcePackage.name })"
  />
</template>
