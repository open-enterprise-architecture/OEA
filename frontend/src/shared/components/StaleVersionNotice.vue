<script setup lang="ts">
import { useI18n } from 'vue-i18n'

// The notice after a save that the server rejected with 412 `stale-version` (ADR-052, change
// api-2-if-match-shared-resources D6): someone else changed the resource since it was read. What the person entered stays
// on the screen until they choose "Reload", which loads the current version; the next save sends that version.
const emit = defineEmits<{ reload: [] }>()
const { t } = useI18n()
</script>

<template>
  <UAlert
    data-testid="stale-version-notice"
    color="warning"
    variant="subtle"
    icon="i-lucide-users"
    :title="t('common.stale.title')"
    role="alert"
  >
    <template #description>
      <div class="flex flex-col gap-2">
        <p>{{ t('common.stale.description') }}</p>
        <div>
          <UButton
            data-testid="stale-version-reload"
            size="sm"
            color="warning"
            :label="t('common.stale.reload')"
            @click="emit('reload')"
          />
        </div>
      </div>
    </template>
  </UAlert>
</template>
