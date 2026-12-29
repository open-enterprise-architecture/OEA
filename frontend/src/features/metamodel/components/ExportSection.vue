<script setup lang="ts">
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { saveFile } from '../../../shared/api/download'
import { exportMetamodel, type MetamodelExportContent, type MetamodelExportFormat } from '../api/metamodel'

// The tab "Export" of SCR-030 (design D8 of us-078-metamodel-export; US-078, REQ-058): the choice of the content and the format
// and the button that downloads the file through a temporary link. Everything and YAML are preselected. The tab is shown to
// holders of metamodel:write; the lock mode does not block it, as nothing is changed. A failed or throttled export (429) shows a
// message and downloads nothing.
const props = defineProps<{ fetchFn?: typeof fetch }>()
const { t } = useI18n()

const content = ref<MetamodelExportContent>('all')
const format = ref<MetamodelExportFormat>('yaml')
const busy = ref(false)
const message = ref<{ kind: 'error' | 'success'; text: string } | null>(null)

const contentItems = computed(() => [
  { value: 'all', label: t('metamodel.export.contentAll'), description: t('metamodel.export.contentAllHint') },
  { value: 'organization', label: t('metamodel.export.contentOrganization'), description: t('metamodel.export.contentOrganizationHint') },
])
const formatItems = computed(() => [
  { value: 'yaml', label: t('metamodel.export.formatYaml'), description: t('metamodel.export.formatYamlHint') },
  { value: 'json', label: t('metamodel.export.formatJson'), description: t('metamodel.export.formatJsonHint') },
])

async function run() {
  busy.value = true
  message.value = null
  try {
    const outcome = await exportMetamodel({ format: format.value, content: content.value }, props.fetchFn)
    if (!outcome.ok) {
      message.value = { kind: 'error', text: outcome.rejection.status === 429 ? t('metamodel.export.throttled') : t('metamodel.export.failed') }
      return
    }
    saveFile(outcome.value)
    message.value = { kind: 'success', text: t('metamodel.export.done', { name: outcome.value.filename }) }
  } catch {
    message.value = { kind: 'error', text: t('common.backendUnreachable') }
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <section class="flex flex-col gap-4" data-testid="export-section">
    <div class="flex flex-col gap-1">
      <h2 class="text-lg font-semibold text-highlighted">{{ t('metamodel.export.title') }}</h2>
      <p class="text-sm text-muted">{{ t('metamodel.export.intro') }}</p>
    </div>

    <UFormField :label="t('metamodel.export.content')">
      <URadioGroup v-model="content" data-testid="export-content" :items="contentItems" />
    </UFormField>
    <UFormField :label="t('metamodel.export.format')">
      <URadioGroup v-model="format" data-testid="export-format" :items="formatItems" />
    </UFormField>

    <UButton
      class="self-start"
      icon="i-lucide-download"
      :loading="busy"
      :label="t('metamodel.export.button')"
      data-testid="export-button"
      @click="run"
    />
    <UAlert
      v-if="message"
      data-testid="export-message"
      :color="message.kind === 'error' ? 'error' : 'success'"
      variant="subtle"
      :role="message.kind === 'error' ? 'alert' : 'status'"
      :description="message.text"
    />
  </section>
</template>
