<script setup lang="ts">
import { useI18n } from 'vue-i18n'
import { live } from './live'

// What every live view says (design D8 of us-167-live-views): a polite live region for "Updated: N changed" (set at
// most every 10 s by `useLiveHighlight`) and the notice that the stream is lost for more than 10 s. The notice goes with
// the first read after the reconnect. Without the notice the element is out of the flow, so that it adds no gap to the page.
defineProps<{ announcement?: string }>()
const { t } = useI18n()
</script>

<template>
  <div :class="{ 'sr-only': !live.interrupted }">
    <p data-testid="live-announcement" class="sr-only" role="status" aria-live="polite" aria-atomic="true">{{ announcement }}</p>
    <UAlert
      v-if="live.interrupted"
      data-testid="live-interrupted"
      color="warning"
      variant="subtle"
      icon="i-lucide-wifi-off"
      :title="t('live.interrupted')"
      :description="t('live.interruptedHint')"
    />
  </div>
</template>
