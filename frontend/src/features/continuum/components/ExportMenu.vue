<script setup lang="ts">
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { exportAnalysis, type AnalysisScope, type ExportRequest } from '../api/continuum'
import { currentLanguage } from '../../../i18n'

// The menu "Export" of SCR-036 (US-119 AC2, US-120; design D4 and D5 of us-120-technology-diversity): the PDF report and the CSV of
// each section for the chosen scope, in the language of the interface. The file is downloaded through a temporary link; a failed or
// throttled export (429) shows a message and downloads nothing.
const props = defineProps<{ scope: AnalysisScope; fetchFn?: typeof fetch }>()
const { t } = useI18n()
const busy = ref(false)
const message = ref<{ kind: 'error' | 'success'; text: string } | null>(null)

async function run(request: Omit<ExportRequest, 'plateauId' | 'solutionId' | 'locale'>) {
  busy.value = true
  message.value = null
  try {
    const outcome = await exportAnalysis({ ...request, ...props.scope, locale: currentLanguage() }, props.fetchFn)
    if (!outcome.ok) {
      message.value = { kind: 'error', text: outcome.rejection.status === 429 ? t('continuum.analysis.export.throttled') : t('continuum.analysis.export.failed') }
      return
    }
    const url = URL.createObjectURL(outcome.value.blob)
    const link = document.createElement('a')
    link.href = url
    link.download = outcome.value.filename
    document.body.appendChild(link)
    link.click()
    link.remove()
    URL.revokeObjectURL(url)
    message.value = { kind: 'success', text: t('continuum.analysis.export.done', { name: outcome.value.filename }) }
  } catch {
    message.value = { kind: 'error', text: t('continuum.analysis.export.failed') }
  } finally {
    busy.value = false
  }
}

const items = computed(() => [
  [{ label: t('continuum.analysis.export.pdf'), icon: 'i-lucide-file-text', onSelect: () => void run({ format: 'pdf' }) }],
  [
    { label: t('continuum.analysis.export.csvCoverage'), icon: 'i-lucide-table', onSelect: () => void run({ format: 'csv', section: 'coverage' }) },
    { label: t('continuum.analysis.export.csvDrift'), icon: 'i-lucide-table', onSelect: () => void run({ format: 'csv', section: 'drift' }) },
    { label: t('continuum.analysis.export.csvDiversity'), icon: 'i-lucide-table', onSelect: () => void run({ format: 'csv', section: 'diversity' }) },
  ],
])
</script>

<template>
  <div class="flex flex-col items-end gap-1" data-testid="export-menu">
    <UDropdownMenu :items="items" :modal="false" :content="{ align: 'end' }">
      <UButton
        color="neutral"
        variant="outline"
        icon="i-lucide-download"
        trailing-icon="i-lucide-chevron-down"
        :loading="busy"
        :label="t('continuum.analysis.export.menu')"
        :aria-label="t('continuum.analysis.export.menuLabel')"
        data-testid="export-button"
      />
    </UDropdownMenu>
    <p v-if="message" class="text-sm" :class="message.kind === 'error' ? 'text-error' : 'text-toned'" role="status" data-testid="export-message">{{ message.text }}</p>
  </div>
</template>
