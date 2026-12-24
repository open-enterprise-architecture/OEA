<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { rateLimitMessage } from '../../../shared/api/problem'
import { previewRestore, restoreState, type DiagramRestorePreview, type DiagramRestoreResult, type StateRef } from '../api/diagramCheckpoints'
import { useIds } from '../../../shared/workspace/ids'

const ids = useIds(['restore-layout', 'restore-attributes', 'restore-deletions', 'restore-restorations', 'restore-others', 'restore-skipped'])
// The restore of a state (US-166, design D5 and D6 of us-166-diagram-checkpoints; SCR-021): the preview in sections (layout, attributes,
// deletions, restorations, other diagrams, skipped), "Restore" with the version and the digest of the preview. A stale version (412) or a
// changed plan (409) shows the new preview with a notice; 422 names the reason; the page reads the view after the `restored` message.
const props = defineProps<{ open: boolean; diagramId: string; state?: StateRef; name: string; fetchFn?: typeof fetch }>()
const emit = defineEmits<{ 'update:open': [open: boolean]; restored: [result: DiagramRestoreResult] }>()
const { t } = useI18n()

const preview = ref<DiagramRestorePreview>()
const status = ref<'loading' | 'ready' | 'failed'>('loading')
const message = ref<string>()
const notice = ref<string>()
const restoring = ref(false)

async function load() {
  if (!props.state) return
  status.value = 'loading'
  message.value = undefined
  try {
    const outcome = await previewRestore(props.diagramId, props.state, props.fetchFn)
    if (outcome.ok) {
      preview.value = outcome.value
      status.value = 'ready'
      return
    }
    preview.value = undefined
    status.value = 'failed'
    message.value = problemMessage(outcome.rejection)
  } catch {
    preview.value = undefined
    status.value = 'failed'
    message.value = t('common.backendUnreachable')
  }
}

function problemMessage(rejection: { status: number; problemType: string; retryAfterSeconds?: number }): string {
  if (rejection.problemType === 'restore-too-large') return t('diagramRestore.tooLarge')
  if (rejection.problemType === 'state-not-reconstructable') return t('diagramRestore.notReconstructable')
  if (rejection.status === 403) return t('diagramRestore.forbidden')
  if (rejection.status === 404) return t('diagramRestore.gone')
  return rateLimitMessage(rejection as never) ?? t('diagramRestore.failed')
}

watch(
  () => [props.open, props.state] as const,
  ([open]) => {
    if (open) {
      notice.value = undefined
      void load()
    }
  },
  { immediate: true },
)

const nothing = computed(() => preview.value !== undefined && preview.value.operationCount === 0)

async function submit() {
  if (!props.state || !preview.value) return
  restoring.value = true
  notice.value = undefined
  try {
    const outcome = await restoreState(props.diagramId, props.state, preview.value, props.fetchFn)
    if (outcome.ok) {
      emit('restored', outcome.value)
      emit('update:open', false)
      return
    }
    const rejection = outcome.rejection
    if (rejection.status === 412 || (rejection.status === 409 && rejection.problemType === 'restore-preview-outdated')) {
      await load()
      notice.value = t('diagramRestore.changed')
    } else if (rejection.problemType === 'restore-failed') {
      message.value = t('diagramRestore.refused')
      status.value = 'failed'
    } else {
      message.value = problemMessage(rejection)
      status.value = 'failed'
    }
  } catch {
    message.value = t('common.backendUnreachable')
    status.value = 'failed'
  } finally {
    restoring.value = false
  }
}

function valueText(value: unknown): string {
  if (value === null || value === undefined) return '–'
  if (typeof value === 'object' && (value as { restricted?: boolean }).restricted) return t('diagramHistory.restricted')
  return typeof value === 'string' ? value : JSON.stringify(value)
}
</script>

<template>
  <UModal :open="open" :title="t('diagramRestore.title', { name })" :description="t('diagramRestore.description')" :ui="{ content: 'max-w-3xl' }" @update:open="(value: boolean) => emit('update:open', value)">
    <template #body>
      <div class="flex flex-col gap-4" data-testid="restore-dialog">
        <p v-if="status === 'loading'" class="text-sm text-toned" data-testid="restore-loading">{{ t('diagramHistory.loading') }}</p>
        <UAlert v-else-if="status === 'failed'" color="error" variant="subtle" :description="message" data-testid="restore-failure" />
        <template v-else-if="preview">
          <UAlert v-if="notice" color="warning" variant="subtle" :description="notice" data-testid="restore-notice" />
          <p class="text-sm" data-testid="restore-count">{{ nothing ? t('diagramRestore.nothing') : t('diagramRestore.count', { count: preview.operationCount }, preview.operationCount) }}</p>
          <section v-if="preview.layout.length > 0" :aria-labelledby="ids['restore-layout']" data-testid="restore-section-layout">
            <h3 :id="ids['restore-layout']" class="text-sm font-semibold text-highlighted">{{ t('diagramRestore.section.layout') }}</h3>
            <ul class="text-sm">
              <li v-for="entry in preview.layout" :key="entry.kind">{{ t(`diagramRestore.kind.${entry.kind}`) }}: {{ t('diagramRestore.layoutCounts', { added: entry.added, removed: entry.removed, changed: entry.changed }) }}</li>
            </ul>
          </section>
          <section v-if="preview.attributes.length > 0" :aria-labelledby="ids['restore-attributes']" data-testid="restore-section-attributes">
            <h3 :id="ids['restore-attributes']" class="text-sm font-semibold text-highlighted">{{ t('diagramRestore.section.attributes') }}</h3>
            <ul class="text-sm">
              <li v-for="entry in preview.attributes" :key="`${entry.entityId}-${entry.attribute}`">
                {{ entry.name }} · {{ entry.attribute.startsWith('value:') ? t('diagramHistory.value') : entry.attribute }}: {{ valueText(entry.currentValue) }} → {{ valueText(entry.restoredValue) }}
              </li>
            </ul>
          </section>
          <section v-if="preview.deletions.length > 0" :aria-labelledby="ids['restore-deletions']" data-testid="restore-section-deletions">
            <h3 :id="ids['restore-deletions']" class="text-sm font-semibold text-highlighted">{{ t('diagramRestore.section.deletions') }}</h3>
            <ul class="text-sm"><li v-for="entry in preview.deletions" :key="entry.entityId">{{ entry.name }}</li></ul>
          </section>
          <section v-if="preview.restorations.length > 0" :aria-labelledby="ids['restore-restorations']" data-testid="restore-section-restorations">
            <h3 :id="ids['restore-restorations']" class="text-sm font-semibold text-highlighted">{{ t('diagramRestore.section.restorations') }}</h3>
            <ul class="text-sm"><li v-for="entry in preview.restorations" :key="entry.entityId">{{ entry.name }}</li></ul>
          </section>
          <section v-if="preview.otherDiagramCount > 0" :aria-labelledby="ids['restore-others']" data-testid="restore-section-others">
            <h3 :id="ids['restore-others']" class="text-sm font-semibold text-highlighted">{{ t('diagramRestore.section.others', { count: preview.otherDiagramCount }, preview.otherDiagramCount) }}</h3>
            <ul class="text-sm"><li v-for="entry in preview.otherDiagrams" :key="entry.id">{{ entry.name }}</li></ul>
          </section>
          <section v-if="preview.skipped.length > 0" :aria-labelledby="ids['restore-skipped']" data-testid="restore-section-skipped">
            <h3 :id="ids['restore-skipped']" class="text-sm font-semibold text-highlighted">{{ t('diagramRestore.section.skipped') }}</h3>
            <ul class="text-sm">
              <li v-for="entry in preview.skipped" :key="`${entry.reason}-${entry.entityId}-${entry.attribute}`">
                {{ entry.name ?? '' }}<span v-if="entry.attribute"> · {{ entry.attribute.startsWith('value:') ? t('diagramHistory.value') : entry.attribute }}</span>: {{ t(`diagramRestore.skip.${entry.reason}`) }}
              </li>
            </ul>
          </section>
        </template>
        <div class="flex justify-end gap-2">
          <UButton color="neutral" variant="ghost" :label="t('common.cancel')" data-testid="restore-cancel" @click="emit('update:open', false)" />
          <UButton :loading="restoring" :disabled="status !== 'ready' || nothing" icon="i-lucide-history" :label="t('diagramRestore.submit')" data-testid="restore-submit" @click="submit" />
        </div>
      </div>
    </template>
  </UModal>
</template>
