<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { currentLanguage } from '../../../i18n'
import { rateLimitMessage } from '../../../shared/api/problem'
import {
  fetchDiagramHistory,
  fetchDiagramHistoryVersion,
  type DiagramHistoryOperation,
  type DiagramHistoryVersion,
} from '../api/diagramHistory'

// SCR-072 "Diagram history" (US-162; design D7 and D8 of us-162-diagram-co-editing): the versions per author of the diagram and of
// the entities changed through it, newest first, each expandable to its operations in the order of their server numbers. A value
// the reader may not read shows as "restricted". Reads `entity:read`; changes nothing.
const props = defineProps<{ diagramId: string; fetchFn?: typeof fetch }>()
const { t } = useI18n()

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

onMounted(() => load())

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
  <section class="flex flex-col gap-4" aria-labelledby="diagram-history-title" data-testid="diagram-history">
    <h2 id="diagram-history-title" class="text-lg font-semibold">{{ t('diagramHistory.title') }}</h2>
    <p v-if="status === 'loading'" class="text-sm text-toned" data-testid="diagram-history-loading">{{ t('diagramHistory.loading') }}</p>
    <UAlert v-else-if="status === 'failed'" color="error" variant="subtle" :description="message" data-testid="diagram-history-failed" />
    <p v-else-if="versions.length === 0" class="text-sm text-toned" data-testid="diagram-history-empty">{{ t('diagramHistory.empty') }}</p>
    <ol v-else class="flex flex-col gap-3" data-testid="diagram-history-versions">
      <li v-for="version in versions" :key="version.id">
        <article class="flex flex-col gap-2 rounded-lg border border-default bg-default p-4" :data-testid="`diagram-version-${version.id}`">
          <header class="flex flex-wrap items-center gap-x-3 gap-y-1">
            <span class="font-semibold text-highlighted">{{ version.author.name }}</span>
            <span class="text-sm">{{ objectLabel(version) }}</span>
            <time class="text-sm text-muted" :datetime="version.openedAt">{{ time(version.openedAt) }}</time>
            <UBadge v-if="version.open" color="success" variant="subtle" :label="t('diagramHistory.open')" />
            <span class="text-sm text-muted" data-testid="diagram-version-count">{{ t('diagramHistory.operations', { count: version.operationCount }, version.operationCount) }}</span>
            <UButton
              class="ms-auto"
              color="neutral"
              variant="ghost"
              size="xs"
              :icon="expanded[version.id] ? 'i-lucide-chevron-up' : 'i-lucide-chevron-down'"
              :aria-expanded="expanded[version.id] === true"
              :aria-controls="`diagram-version-details-${version.id}`"
              :label="expanded[version.id] ? t('diagramHistory.hide') : t('diagramHistory.show')"
              :data-testid="`diagram-version-toggle-${version.id}`"
              @click="toggle(version)"
            />
          </header>
          <div v-if="expanded[version.id]" :id="`diagram-version-details-${version.id}`" class="border-t border-default pt-3" :data-testid="`diagram-version-details-${version.id}`">
            <UAlert v-if="failures[version.id]" color="error" variant="subtle" :description="failures[version.id]" />
            <ol v-else-if="operations[version.id]" class="flex flex-col gap-1 text-sm">
              <li v-for="operation in operations[version.id]" :key="`${operation.serverSeq}-${operation.attribute}`" :data-testid="`diagram-operation-${operation.serverSeq}`">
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
  </section>
</template>
