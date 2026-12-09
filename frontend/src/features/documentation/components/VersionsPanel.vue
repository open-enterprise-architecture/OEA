<script setup lang="ts">
import { ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { rejectsCursor } from '../../../shared/api/cursors'
import type { DocumentationAdapter, PageChapter } from '../api/documentationAdapter'
import type { DocumentChapterVersion, DocumentChapterVersionSummary } from '../api/entityDocumentation'
import { currentLanguage } from '../../../i18n'
import type { ChapterReferenceTarget } from '../../../shared/state/chapterReference'
import type { MentionResolver } from '../../../shared/state/entityMention'
import type { SolutionContext } from '../../../shared/state/entityDetails'
import MarkdownView from './MarkdownView.vue'

// "Versions" of a chapter, a side panel of SCR-069 (design D8 of us-071-entity-documentation; owner decision 2026-12-05):
// the versions newest first with time and author, one version shown rendered, and "Restore this version", which writes
// a new version with the old text. The current version cannot be restored.
const props = defineProps<{
  adapter: DocumentationAdapter
  chapterId: string
  chapterTitle: string
  /** the version of the chapter as loaded, for `If-Match` of a restore */
  chapterVersion: number
  writable: boolean
  fetchFn?: typeof fetch
  /** the chapters of the shown document, to resolve the chapter references of a version */
  chapters?: ChapterReferenceTarget[]
  /** what the entity mentions of a version show, and the solution whose state that is */
  mentions?: MentionResolver
  mentionContext?: SolutionContext
  /** asks for the names of the mentions of the version shown */
  requestMentions?: (texts: string[]) => Promise<void>
}>()
const open = defineModel<boolean>('open', { required: true })
const emit = defineEmits<{ restored: [chapter: PageChapter]; stale: []; navigate: [chapterId: string] }>()
const { t } = useI18n()

const items = ref<DocumentChapterVersionSummary[]>([])
const next = ref<string | null>(null)
const page = ref(0)
const shown = ref<DocumentChapterVersion>()
const state = ref<'idle' | 'loading' | 'failed'>('idle')
const message = ref<string>()
const restoring = ref(false)

async function load(more = false) {
  state.value = 'loading'
  const requested = more ? page.value + 1 : 0
  let outcome = await props.adapter.fetchVersions(props.chapterId, { page: requested, cursor: more ? next.value : undefined })
  if (!outcome.ok && more && rejectsCursor(outcome.rejection)) {
    outcome = await props.adapter.fetchVersions(props.chapterId, { page: requested })
  }
  if (!outcome.ok) {
    state.value = 'failed'
    return
  }
  items.value = more ? [...items.value, ...outcome.value.items] : outcome.value.items
  next.value = outcome.value.nextCursor
  page.value = outcome.value.page.page
  state.value = 'idle'
}

async function show(version: number) {
  const outcome = await props.adapter.fetchVersion(props.chapterId, version)
  shown.value = outcome.ok ? outcome.value : undefined
  if (outcome.ok) void props.requestMentions?.([outcome.value.content])
  message.value = outcome.ok ? undefined : t('documentation.versions.failed')
}

async function restore() {
  if (!shown.value) return
  restoring.value = true
  message.value = undefined
  const outcome = await props.adapter.restoreChapter(props.chapterId, shown.value.version, props.chapterVersion, currentLanguage())
  restoring.value = false
  if (outcome.ok) {
    shown.value = undefined
    emit('restored', outcome.value)
    await load()
  } else if (outcome.rejection.status === 412) {
    emit('stale')
  } else {
    message.value = outcome.rejection.invalidFields.includes('alias') ? t('documentation.errors.aliasTaken') : t('documentation.versions.restoreFailed')
  }
}

watch(
  () => [open.value, props.chapterId, props.chapterVersion] as const,
  ([isOpen]) => {
    if (isOpen) void load()
  },
  { immediate: true },
)
watch(() => props.chapterId, () => (shown.value = undefined))
</script>

<template>
  <USlideover v-model:open="open" side="right" :title="t('documentation.versions.title', { title: chapterTitle })" :description="t('documentation.chapter.versions')">
    <template #body>
      <div class="flex flex-col gap-3" data-testid="versions-panel">
        <p v-if="state === 'failed'" class="text-sm text-error" role="alert">{{ t('documentation.versions.failed') }}</p>
        <p v-else-if="state === 'idle' && items.length === 0" class="text-sm text-muted">{{ t('documentation.versions.empty') }}</p>
        <ul class="flex flex-col gap-1">
          <li v-for="item in items" :key="item.version">
            <button
              type="button"
              class="flex w-full flex-col items-start gap-0.5 rounded-md px-2 py-1.5 text-start text-sm hover:bg-elevated"
              :class="shown?.version === item.version ? 'bg-elevated' : ''"
              :data-testid="`version-${item.version}`"
              @click="show(item.version)"
            >
              <span class="flex items-center gap-2 font-medium">
                {{ t('documentation.versions.version', { version: item.version }) }}
                <UBadge v-if="item.version === chapterVersion" color="primary" variant="subtle" size="sm" :label="t('documentation.versions.current')" />
              </span>
              <span class="text-xs text-muted">{{ new Date(item.savedAt).toLocaleString() }} · {{ t('documentation.versions.by', { name: item.savedBy.name }) }} · {{ item.written ? t('documentation.versions.written') : t('documentation.versions.open') }}</span>
            </button>
          </li>
        </ul>
        <UButton v-if="next" class="self-start" size="xs" color="neutral" variant="outline" :loading="state === 'loading'" :label="t('documentation.versions.loadMore')" data-testid="versions-more" @click="load(true)" />

        <section v-if="shown" class="flex flex-col gap-2 border-t border-default pt-3" data-testid="version-shown">
          <h3 class="font-medium" data-testid="version-shown-title">{{ shown.title }}</h3>
          <p v-if="shown.alias" class="text-xs text-muted">{{ t('documentation.chapter.alias') }}: {{ shown.alias }}</p>
          <MarkdownView :source="shown.content" :chapters="chapters" :mentions="mentions" :mention-context="mentionContext" :fetch-fn="fetchFn" @navigate="(id) => { open = false; emit('navigate', id) }" />
          <UButton
            v-if="writable && shown.version !== chapterVersion"
            class="self-start"
            icon="i-lucide-history"
            :loading="restoring"
            :label="t('documentation.versions.restore')"
            data-testid="version-restore"
            @click="restore"
          />
        </section>
        <p v-if="message" class="text-sm text-error" role="alert" data-testid="versions-message">{{ message }}</p>
      </div>
    </template>
  </USlideover>
</template>
