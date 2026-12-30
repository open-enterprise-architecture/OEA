<script setup lang="ts">
import { ref } from 'vue'
import { useI18n } from 'vue-i18n'
import type { ContractLocale, Outcome } from '../../../shared/api/client'
import { saveFile, type CatalogFile } from '../../../shared/api/download'
import { queryTimeoutMessage } from '../../../shared/api/problem'
import { currentLanguage } from '../../../i18n'

// The button "Export as CSV" of the catalog pages SCR-020 and SCR-050 (US-181, design D7 of us-181-catalog-csv-export): the
// export of the shown view with all its rows, in the language of the interface. The button is busy while the server builds the
// file; the message says what was downloaded or why there is no file (too many exports, too long, other failure, cut file).
const props = defineProps<{ run: (locale: ContractLocale) => Promise<Outcome<CatalogFile>>}>()
const { t, n } = useI18n()
// the most rows a file holds (US-181; the server cuts there)
const MAXIMUM_ROWS = 50_000
const busy = ref(false)
const message = ref<{ kind: 'error' | 'success'; text: string } | null>(null)

async function start() {
  busy.value = true
  message.value = null
  try {
    const outcome = await props.run(currentLanguage())
    if (!outcome.ok) {
      const rejection = outcome.rejection
      message.value = {
        kind: 'error',
        text:
          rejection.status === 429
            ? t('catalog.export.throttled', { seconds: rejection.retryAfterSeconds ?? 60 })
            : (queryTimeoutMessage(rejection) && t('catalog.export.timeout')) || t('catalog.export.failed'),
      }
      return
    }
    saveFile(outcome.value)
    message.value = outcome.value.truncated
      ? { kind: 'error', text: t('catalog.export.truncated', { name: outcome.value.filename, count: n(MAXIMUM_ROWS) }) }
      : { kind: 'success', text: t('catalog.export.done', { name: outcome.value.filename }) }
  } catch {
    message.value = { kind: 'error', text: t('catalog.export.failed') }
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <div class="flex flex-col items-end gap-1" data-testid="catalog-export">
    <UButton
      color="neutral"
      variant="outline"
      icon="i-lucide-download"
      :loading="busy"
      :disabled="busy"
      :label="t('catalog.export.button')"
      data-testid="catalog-export-button"
      @click="start"
    />
    <p v-if="message" class="text-sm" :class="message.kind === 'error' ? 'text-error' : 'text-toned'" role="status" data-testid="catalog-export-message">
      {{ message.text }}
    </p>
  </div>
</template>
