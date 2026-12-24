<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { currentLanguage } from '../../../i18n'
import { rateLimitMessage } from '../../../shared/api/problem'
import CheckpointNameDialog from './CheckpointNameDialog.vue'
import { fetchCheckpoints, type DiagramCheckpoint, type StateRef } from '../api/diagramCheckpoints'
import { useIds } from '../../../shared/workspace/ids'
import {
  fetchDiagramHistory,
  fetchDiagramHistoryVersion,
  type DiagramHistoryOperation,
  type DiagramHistoryVersion,
} from '../api/diagramHistory'

const ids = useIds(['diagram-history-title'])
// SCR-072 "Diagram history" (US-162; design D7 and D8 of us-162-diagram-co-editing): the versions per author of the diagram and of
// the entities changed through it, newest first, each expandable to its operations in the order of their server numbers. A value
// the reader may not read shows as "restricted". Reads `entity:read`; changes nothing.
// US-166 (design D6 of us-166-diagram-checkpoints): the checkpoints stand between the versions by position, with "Compare", "Restore…"
// (`entity:write`) and "Rename"; "Name current state" opens the dialog. A state below `reconstructableFromSeq` offers neither.
const props = defineProps<{ diagramId: string; canWrite?: boolean; fetchFn?: typeof fetch }>()
const emit = defineEmits<{ compare: [state: StateRef, name: string]; restore: [state: StateRef, name: string] }>()
const { t } = useI18n()

const checkpoints = ref<DiagramCheckpoint[]>([])
/** the position from which the log of the diagram is complete; `Infinity` while it is not known */
const reconstructableFrom = ref(Number.POSITIVE_INFINITY)
const checkpointsFailed = ref(false)
const naming = ref(false)
const renaming = ref<DiagramCheckpoint>()

async function loadCheckpoints() {
  const outcome = await fetchCheckpoints(props.diagramId, props.fetchFn)
  checkpointsFailed.value = !outcome.ok
  if (outcome.ok) {
    checkpoints.value = outcome.value.items
    reconstructableFrom.value = outcome.value.reconstructableFromSeq
  }
}

type Entry = { kind: 'checkpoint'; checkpoint: DiagramCheckpoint; position: number } | { kind: 'version'; version: DiagramHistoryVersion; position: number }

/** versions and checkpoints, the newest position first; at one position the checkpoint (the state after it) stands above the version */
const entries = computed<Entry[]>(() => {
  const list: Entry[] = [
    ...checkpoints.value.map((checkpoint): Entry => ({ kind: 'checkpoint', checkpoint, position: checkpoint.operationSeq })),
    ...versions.value.map((version): Entry => ({ kind: 'version', version, position: version.lastSeq })),
  ]
  return list.sort((a, b) => b.position - a.position || (a.kind === 'checkpoint' ? -1 : 1) - (b.kind === 'checkpoint' ? -1 : 1))
})

function comparable(position: number): boolean {
  return position >= reconstructableFrom.value
}

function restoreMark(version: DiagramHistoryVersion): string | undefined {
  if (!version.restore) return undefined
  return version.restore.checkpointName ? t('checkpoints.restoreTo', { name: version.restore.checkpointName }) : t('checkpoints.restoreToVersion', { id: version.restore.versionId })
}

const versions = ref<DiagramHistoryVersion[]>([])
const nextCursor = ref<string | null>(null)
const status = ref<'loading' | 'ready' | 'failed'>('loading')
const message = ref<string>()
const expanded = reactive<Record<number, boolean>>({})
const operations = reactive<Record<number, DiagramHistoryOperation[]>>({})
const failures = reactive<Record<number, string>>({})

function time(value: string): string {
  return new Intl.DateTimeFormat(currentLanguage(), { dateStyle: 'medium', timeStyle: 'short' }).format(new Date(value))
}

async function load(cursor?: string) {
  const outcome = await fetchDiagramHistory(props.diagramId, { limit: 50, cursor }, props.fetchFn)
  if (!outcome.ok) {
    message.value = rateLimitMessage(outcome.rejection) ?? t('diagramHistory.loadFailed')
    status.value = 'failed'
    return
  }
  versions.value = cursor ? [...versions.value, ...outcome.value.versions] : outcome.value.versions
  nextCursor.value = outcome.value.nextCursor
  status.value = 'ready'
}

onMounted(() => {
  void load()
  void loadCheckpoints()
})

async function toggle(version: DiagramHistoryVersion) {
  expanded[version.id] = !expanded[version.id]
  if (!expanded[version.id] || operations[version.id]) return
  let cursor: string | undefined
  const all: DiagramHistoryOperation[] = []
  do {
    const outcome = await fetchDiagramHistoryVersion(props.diagramId, version.id, cursor, props.fetchFn)
    if (!outcome.ok) {
      failures[version.id] = t('diagramHistory.operationsFailed')
      return
    }
    all.push(...outcome.value.operations)
    cursor = outcome.value.nextCursor ?? undefined
  } while (cursor)
  operations[version.id] = all
}

function objectLabel(version: DiagramHistoryVersion): string {
  return version.objectType === 'layout' ? t('diagramHistory.layout') : (version.objectName ?? t('diagramHistory.entity', { id: version.objectId }))
}

/** What the operation wrote: the attribute and the values; a restricted value is named, not shown. */
function valueText(value: unknown): string {
  if (value === null || value === undefined) return '–'
  if (typeof value === 'object' && (value as { restricted?: boolean }).restricted) return t('diagramHistory.restricted')
  return typeof value === 'string' ? value : JSON.stringify(value)
}
</script>

<template>
  <section class="flex flex-col gap-4" :aria-labelledby="ids['diagram-history-title']" data-testid="diagram-history">
    <div class="flex flex-wrap items-center gap-3">
      <h2 :id="ids['diagram-history-title']" class="text-lg font-semibold">{{ t('diagramHistory.title') }}</h2>
      <UButton v-if="canWrite" class="ms-auto" color="neutral" variant="outline" size="sm" icon="i-lucide-flag" :label="t('checkpoints.nameCurrent')" data-testid="checkpoint-name-current" @click="naming = true" />
    </div>
    <UAlert v-if="checkpointsFailed" color="warning" variant="subtle" :description="t('checkpoints.listFailed')" data-testid="checkpoints-failed" />
    <p v-if="status === 'loading'" class="text-sm text-toned" data-testid="diagram-history-loading">{{ t('diagramHistory.loading') }}</p>
    <UAlert v-else-if="status === 'failed'" color="error" variant="subtle" :description="message" data-testid="diagram-history-failed" />
    <p v-else-if="entries.length === 0" class="text-sm text-toned" data-testid="diagram-history-empty">{{ t('diagramHistory.empty') }}</p>
    <ol v-else class="flex flex-col gap-3" data-testid="diagram-history-versions">
      <li v-for="entry in entries" :key="entry.kind === 'checkpoint' ? `c-${entry.checkpoint.id}` : `v-${entry.version.id}`">
        <article
          v-if="entry.kind === 'checkpoint'"
          class="flex flex-wrap items-center gap-x-3 gap-y-1 rounded-lg border border-primary bg-primary/5 p-4"
          :data-testid="`diagram-checkpoint-${entry.checkpoint.id}`"
        >
          <UIcon name="i-lucide-flag" class="size-4 text-primary" aria-hidden="true" />
          <span class="font-semibold text-highlighted" data-testid="checkpoint-title">{{ entry.checkpoint.name }}</span>
          <span class="text-sm">{{ entry.checkpoint.createdBy.name }}</span>
          <time class="text-sm text-toned" :datetime="entry.checkpoint.createdAt">{{ time(entry.checkpoint.createdAt) }}</time>
          <span class="ms-auto flex flex-wrap gap-2">
            <UButton v-if="comparable(entry.position)" color="neutral" variant="outline" size="xs" icon="i-lucide-git-compare" :label="t('checkpoints.compare')" :data-testid="`checkpoint-compare-${entry.checkpoint.id}`" @click="emit('compare', { checkpointId: entry.checkpoint.id }, entry.checkpoint.name)" />
            <UButton v-if="canWrite && comparable(entry.position)" color="neutral" variant="outline" size="xs" icon="i-lucide-history" :label="t('checkpoints.restore')" :data-testid="`checkpoint-restore-${entry.checkpoint.id}`" @click="emit('restore', { checkpointId: entry.checkpoint.id }, entry.checkpoint.name)" />
            <UButton v-if="canWrite" color="neutral" variant="ghost" size="xs" icon="i-lucide-pencil" :label="t('checkpoints.rename')" :data-testid="`checkpoint-rename-${entry.checkpoint.id}`" @click="renaming = entry.checkpoint" />
          </span>
        </article>
        <article v-else class="flex flex-col gap-2 rounded-lg border border-default bg-default p-4" :data-testid="`diagram-version-${entry.version.id}`">
          <header class="flex flex-wrap items-center gap-x-3 gap-y-1">
            <span class="font-semibold text-highlighted">{{ entry.version.author.name }}</span>
            <span class="text-sm">{{ objectLabel(entry.version) }}</span>
            <time class="text-sm text-muted" :datetime="entry.version.openedAt">{{ time(entry.version.openedAt) }}</time>
            <UBadge v-if="entry.version.open" color="success" variant="subtle" :label="t('diagramHistory.open')" />
            <UBadge v-if="restoreMark(entry.version)" color="primary" variant="subtle" icon="i-lucide-history" :label="restoreMark(entry.version)" data-testid="diagram-version-restore" />
            <span class="text-sm text-muted" data-testid="diagram-version-count">{{ t('diagramHistory.operations', { count: entry.version.operationCount }, entry.version.operationCount) }}</span>
            <span class="ms-auto flex flex-wrap gap-2">
              <UButton v-if="comparable(entry.position)" color="neutral" variant="outline" size="xs" icon="i-lucide-git-compare" :label="t('checkpoints.compare')" :data-testid="`version-compare-${entry.version.id}`" @click="emit('compare', { versionId: entry.version.id }, t('comparison.version', { id: entry.version.id }))" />
              <UButton v-if="canWrite && comparable(entry.position)" color="neutral" variant="outline" size="xs" icon="i-lucide-history" :label="t('checkpoints.restore')" :data-testid="`version-restore-${entry.version.id}`" @click="emit('restore', { versionId: entry.version.id }, t('comparison.version', { id: entry.version.id }))" />
              <UButton
                color="neutral"
                variant="ghost"
                size="xs"
                :icon="expanded[entry.version.id] ? 'i-lucide-chevron-up' : 'i-lucide-chevron-down'"
                :aria-expanded="expanded[entry.version.id] === true"
                :aria-controls="`diagram-version-details-${entry.version.id}`"
                :label="expanded[entry.version.id] ? t('diagramHistory.hide') : t('diagramHistory.show')"
                :data-testid="`diagram-version-toggle-${entry.version.id}`"
                @click="toggle(entry.version)"
              />
            </span>
          </header>
          <div v-if="expanded[entry.version.id]" :id="`diagram-version-details-${entry.version.id}`" class="border-t border-default pt-3" :data-testid="`diagram-version-details-${entry.version.id}`">
            <UAlert v-if="failures[entry.version.id]" color="error" variant="subtle" :description="failures[entry.version.id]" />
            <ol v-else-if="operations[entry.version.id]" class="flex flex-col gap-1 text-sm">
              <li v-for="operation in operations[entry.version.id]" :key="`${operation.serverSeq}-${operation.attribute}`" :data-testid="`diagram-operation-${operation.serverSeq}`">
                <span class="font-mono text-muted">#{{ operation.serverSeq }}</span>
                {{ operation.kind }}
                <span v-if="operation.attribute">· {{ operation.attribute.startsWith('value:') ? t('diagramHistory.value') : operation.attribute }}</span>
                <span v-if="operation.oldValue !== undefined || operation.newValue !== undefined">: {{ valueText(operation.oldValue) }} → {{ valueText(operation.newValue) }}</span>
                <UBadge v-if="operation.undoOf" color="neutral" variant="subtle" :label="t('diagramHistory.undo', { seq: operation.undoOf })" />
              </li>
            </ol>
            <p v-else class="text-sm text-toned">{{ t('diagramHistory.loading') }}</p>
          </div>
        </article>
      </li>
    </ol>
    <UButton v-if="nextCursor" color="neutral" variant="outline" :label="t('diagramHistory.more')" data-testid="diagram-history-more" @click="load(nextCursor ?? undefined)" />
    <CheckpointNameDialog v-model:open="naming" :diagram-id="diagramId" :fetch-fn="fetchFn" @saved="loadCheckpoints" />
    <CheckpointNameDialog :open="renaming !== undefined" :diagram-id="diagramId" :checkpoint="renaming" :fetch-fn="fetchFn" @update:open="(open: boolean) => !open && (renaming = undefined)" @saved="loadCheckpoints" @stale="loadCheckpoints" />
  </section>
</template>
