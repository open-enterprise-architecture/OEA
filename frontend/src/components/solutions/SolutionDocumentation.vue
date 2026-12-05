<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { rejectsCursor } from '../../api/cursors'
import { rateLimitMessage } from '../../api/problem'
import {
  discardSolutionDocument,
  fetchSolutionDocument,
  fetchSolutionDocuments,
  type SolutionDocumentSummary,
} from '../../api/solutionDocumentation'

// The area "Documentation" of SCR-061 (US-158; design D8 of us-071-solution-documentation): the solution documents with
// the entity, the collection, the changed chapters, the conflicts and the warnings naming the other active solutions.
// "Open" opens SCR-069 in the state of the solution; with solution:write, while the solution is not completed,
// "Discard changes" deletes the document after a confirmation. The documents load page by page ("Load more").
const props = defineProps<{
  solutionId: string
  canWrite: boolean
  /** changes when the page changed the solution, so that the area loads again */
  reloadKey?: number
  fetchFn?: typeof fetch
}>()
const emit = defineEmits<{ changed: [] }>()
const { t } = useI18n()

const items = ref<SolutionDocumentSummary[]>([])
const total = ref(0)
const next = ref<string | null>(null)
const page = ref(0)
const loading = ref(false)
const failure = ref<string>()
const loaded = ref(false)
const discarding = ref<SolutionDocumentSummary>()
const submitting = ref(false)

const confirmOpen = computed({
  get: () => discarding.value !== undefined,
  set: (open: boolean) => {
    if (!open) discarding.value = undefined
  },
})

function target(document: SolutionDocumentSummary): string {
  const subject = document.subject
  const base = `/solutions/${encodeURIComponent(props.solutionId)}`
  return subject.entityId !== null
    ? `${base}/entities/${subject.entityId}/documentation/${encodeURIComponent(document.collectionId)}`
    : `${base}/deltas/${encodeURIComponent(subject.deltaId!)}/documentation/${encodeURIComponent(document.collectionId)}`
}

async function load(more = false) {
  loading.value = true
  const requested = more ? page.value + 1 : 0
  let outcome = await fetchSolutionDocuments(props.solutionId, { page: requested, cursor: more ? next.value : undefined }, props.fetchFn)
  if (!outcome.ok && more && rejectsCursor(outcome.rejection)) {
    outcome = await fetchSolutionDocuments(props.solutionId, { page: requested }, props.fetchFn)
  }
  loading.value = false
  loaded.value = true
  if (!outcome.ok) {
    failure.value = rateLimitMessage(outcome.rejection) ?? t('solutions.documentation.failed')
    return
  }
  failure.value = undefined
  const known = new Set(more ? items.value.map((item) => item.documentId) : [])
  items.value = more ? [...items.value, ...outcome.value.items.filter((item) => !known.has(item.documentId))] : outcome.value.items
  total.value = outcome.value.page.totalElements
  next.value = outcome.value.nextCursor
  page.value = outcome.value.page.page
}

async function discard() {
  if (!discarding.value) return
  submitting.value = true
  const outcome = await discardSolutionDocument(props.solutionId, discarding.value.documentId, await currentVersion(discarding.value), props.fetchFn)
  submitting.value = false
  if (outcome.ok) {
    discarding.value = undefined
    await load()
    emit('changed')
  } else {
    failure.value = rateLimitMessage(outcome.rejection) ?? t('solutions.documentation.failed')
    discarding.value = undefined
  }
}

/** The document version for `If-Match`: read just before the discard, so that the person decides on what they see. */
async function currentVersion(document: SolutionDocumentSummary): Promise<number> {
  const outcome = await fetchSolutionDocument(props.solutionId, document.documentId, undefined, props.fetchFn)
  return outcome.ok ? outcome.value.version : 0
}

onMounted(() => void load())
watch(() => props.reloadKey, () => void load())
</script>

<template>
  <section class="flex flex-col gap-2" data-testid="solution-documentation">
    <div class="flex flex-wrap items-baseline justify-between gap-2">
      <h2 class="text-lg font-semibold text-highlighted">{{ t('solutions.documentation.title') }}</h2>
      <span v-if="loaded && total > 0" class="text-sm text-muted" data-testid="solution-documentation-total">{{ items.length }} / {{ total }}</span>
    </div>
    <p class="text-sm text-muted">{{ t('solutions.documentation.intro') }}</p>
    <UAlert v-if="failure" color="error" variant="subtle" :description="failure" data-testid="solution-documentation-failure" />
    <p v-else-if="loaded && items.length === 0" class="text-sm text-muted" data-testid="solution-documentation-empty">{{ t('solutions.documentation.empty') }}</p>
    <ul v-if="items.length > 0" class="flex flex-col divide-y divide-default rounded-md border border-default">
      <li
        v-for="document in items"
        :key="document.documentId"
        class="flex flex-wrap items-center gap-2 px-3 py-2 text-sm"
        :data-testid="`solution-document-${document.documentId}`"
      >
        <span class="font-medium text-highlighted" data-testid="solution-document-subject">{{ document.subject.name }}</span>
        <UBadge v-if="document.subject.entityId === null" color="neutral" variant="outline" size="sm" :label="t('solutions.documentation.proposed')" />
        <span class="text-muted" data-testid="solution-document-collection">{{ document.collectionName }}</span>
        <UBadge color="primary" variant="subtle" size="sm" :label="t('solutions.documentation.changed', { n: document.changedChapters }, document.changedChapters)" data-testid="solution-document-changed" />
        <UBadge
          v-if="document.conflictCount > 0"
          color="error"
          variant="subtle"
          size="sm"
          icon="i-lucide-git-merge"
          :label="t('solutions.documentation.conflicts', { n: document.conflictCount }, document.conflictCount)"
          data-testid="solution-document-conflicts"
        />
        <UBadge v-if="document.readOnly" color="neutral" variant="outline" size="sm" icon="i-lucide-lock" :label="t('solutions.documentation.readOnly')" />
        <UBadge
          v-for="warning in document.warnings"
          :key="warning.solutionId"
          color="warning"
          variant="subtle"
          size="sm"
          icon="i-lucide-triangle-alert"
          :label="t('solutions.documentation.warning', { name: warning.name })"
          data-testid="solution-document-warning"
        />
        <div class="ms-auto flex gap-2">
          <UButton size="xs" color="neutral" variant="outline" :to="target(document)" :label="t('solutions.documentation.open')" data-testid="solution-document-open" />
          <UButton
            v-if="canWrite && !document.readOnly"
            size="xs"
            color="error"
            variant="outline"
            icon="i-lucide-undo-2"
            :label="t('solutions.documentation.discard')"
            data-testid="solution-document-discard"
            @click="discarding = document"
          />
        </div>
      </li>
    </ul>
    <UButton v-if="next" class="self-start" size="xs" color="neutral" variant="outline" :loading="loading" :label="t('solutions.documentation.loadMore')" data-testid="solution-documentation-more" @click="load(true)" />

    <UModal v-model:open="confirmOpen" :title="t('solutions.documentation.discardTitle')" :description="t('solutions.documentation.discardBody', { name: discarding?.subject.name ?? '', collection: discarding?.collectionName ?? '' })">
      <template #body>
        <div class="flex flex-col gap-3" data-testid="solution-document-discard-dialog">
          <p>{{ t('solutions.documentation.discardBody', { name: discarding?.subject.name ?? '', collection: discarding?.collectionName ?? '' }) }}</p>
          <div class="flex justify-end gap-2">
            <UButton color="neutral" variant="ghost" :label="t('common.cancel')" @click="discarding = undefined" />
            <UButton color="error" :loading="submitting" :label="t('solutions.documentation.discardConfirm')" data-testid="solution-document-discard-confirm" @click="discard" />
          </div>
        </div>
      </template>
    </UModal>
  </section>
</template>
