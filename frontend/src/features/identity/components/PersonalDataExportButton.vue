<script setup lang="ts">
import { ref } from 'vue'
import { useI18n } from 'vue-i18n'
import type { Outcome } from '../../../shared/api/client'
import { saveFile, type Download } from '../../../shared/api/download'
import { queryTimeoutMessage, type Rejection } from '../../../shared/api/problem'

// The button "Export data" of the profile (SCR-005) and of the page "Persons" (SCR-075) (US-185, design D8 of
// us-185-export-personal-data): busy while the server builds the file; the message names the file or says why there is none.
const props = defineProps<{ run: () => Promise<Outcome<Download>>; label: string; ariaLabel?: string; size?: 'sm' | 'md' }>()
const { t } = useI18n()
const busy = ref(false)
const message = ref<{ kind: 'error' | 'success'; text: string } | null>(null)

function reason(rejection: Rejection): string {
  if (rejection.status === 429) return t('personalData.throttled', { seconds: rejection.retryAfterSeconds ?? 60 })
  if (rejection.status === 403) return t('personalData.forbidden')
  if (rejection.status === 404) return t('personalData.notFound')
  return (queryTimeoutMessage(rejection) && t('personalData.timeout')) || t('personalData.failed')
}

async function start() {
  busy.value = true
  message.value = null
  try {
    const outcome = await props.run()
    if (outcome.ok) {
      saveFile(outcome.value)
      message.value = { kind: 'success', text: t('personalData.done', { name: outcome.value.filename }) }
    } else {
      message.value = { kind: 'error', text: reason(outcome.rejection) }
    }
  } catch {
    message.value = { kind: 'error', text: t('personalData.failed') }
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <div class="flex flex-col items-start gap-1" data-testid="personal-data-export">
    <UButton
      color="neutral"
      variant="outline"
      icon="i-lucide-download"
      :size="size ?? 'md'"
      :loading="busy"
      :disabled="busy"
      :label="label"
      :aria-label="ariaLabel"
      data-testid="personal-data-export-button"
      @click="start"
    />
    <p v-if="message" class="text-sm" :class="message.kind === 'error' ? 'text-error' : 'text-toned'" role="status" data-testid="personal-data-export-message">
      {{ message.text }}
    </p>
  </div>
</template>
