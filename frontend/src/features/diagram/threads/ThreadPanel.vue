<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import type { Outcome } from '../../../shared/api/client'
import type { Rejection } from '../../../shared/api/problem'
import { currentLanguage } from '../../../i18n'
import CommentComposer from './CommentComposer.vue'
import { addComment, createThread, deleteComment, editComment, setThreadStatus, type ThreadAnchor, type ThreadComment } from './threadApi'
import type { ThreadState } from './threadState'

// The panel of the comment threads (US-165, design D7 of us-165-diagram-notes-and-threads; SCR-021): the threads of the diagram with
// "Show resolved", the open thread with its comments, reply, edit and delete of the own comments, "Resolve" and "Reopen", and the
// composer of a new thread at `newAnchor`. Everybody who may read the diagram may comment. Without a connection the actions are
// disabled and say so. The refusals of the server are told in words, a refused mention names the persons.
const props = defineProps<{
  diagramId: string
  state: ThreadState
  fetchFn?: typeof fetch
  /** the session is open: comments need a connection */
  online: boolean
  /** the person ID of the reader, to offer edit and delete on the own comments only */
  selfId?: number
  /** where a new thread is opened; the composer shows while it is set */
  newAnchor?: ThreadAnchor
}>()
const emit = defineEmits<{ close: []; 'new-done': []; 'new-cancel': [] }>()
const { t } = useI18n()

const busy = ref(false)
const error = ref<string>()
const editingId = ref<string>()
const replyKey = ref(0)

const disabled = computed(() => !props.online || busy.value)
const open = computed(() => props.state.open.value)

function errorText(rejection: Rejection): string {
  switch (rejection.status) {
    case 400:
      return t('diagrams.threads.error.invalid')
    case 403:
      return t('diagrams.threads.error.forbidden')
    case 404:
      return t('diagrams.threads.error.gone')
    case 409:
      return t('diagrams.threads.error.conflict')
    case 422:
      if (rejection.problemType === 'mention-not-allowed') {
        return t('diagrams.threads.error.mention', { names: (rejection.persons ?? []).map((person) => person.displayName).join(', ') })
      }
      return t(`diagrams.threads.error.${rejection.problemType}`)
    default:
      return t('diagrams.threads.error.failed')
  }
}

/** Runs a request: the panel is busy meanwhile, a refusal is shown, a 404 reads the threads again. */
async function run<T>(request: () => Promise<Outcome<T>>): Promise<T | undefined> {
  if (disabled.value) return undefined
  busy.value = true
  error.value = undefined
  try {
    const outcome = await request()
    if (outcome.ok) return outcome.value
    error.value = errorText(outcome.rejection)
    if (outcome.rejection.status === 404) {
      props.state.close()
      void props.state.load()
    }
    return undefined
  } catch {
    error.value = t('diagrams.threads.error.failed')
    return undefined
  } finally {
    busy.value = false
  }
}

async function createFirst(text: string, mentions: number[]) {
  const anchor = props.newAnchor
  if (!anchor) return
  const thread = await run(() => createThread(props.diagramId, anchor, text, mentions, props.fetchFn))
  if (!thread) return
  const { comments, ...summary } = thread
  props.state.put(summary)
  props.state.open.value = { summary: props.state.summaries[summary.id], comments }
  emit('new-done')
}

async function reply(text: string, mentions: number[]) {
  const thread = open.value
  if (!thread) return
  const comment = await run(() => addComment(props.diagramId, thread.summary.id, text, mentions, props.fetchFn))
  if (!comment) return
  props.state.putComment(comment)
  replyKey.value++
  void props.state.openThread(thread.summary.id)
}

async function edit(comment: ThreadComment, text: string, mentions: number[]) {
  const thread = open.value
  if (!thread) return
  const changed = await run(() => editComment(props.diagramId, thread.summary.id, comment.id, text, mentions, props.fetchFn))
  if (!changed) return
  props.state.putComment(changed)
  editingId.value = undefined
}

async function remove(comment: ThreadComment) {
  const thread = open.value
  if (!thread) return
  const done = await run(async (): Promise<Outcome<true>> => {
    const outcome = await deleteComment(props.diagramId, thread.summary.id, comment.id, props.fetchFn)
    return outcome.ok ? { ok: true, value: true } : outcome
  })
  if (done) void props.state.openThread(thread.summary.id)
}

async function change(status: 'open' | 'resolved') {
  const thread = open.value
  if (!thread) return
  const summary = await run(() => setThreadStatus(props.diagramId, thread.summary.id, status, props.fetchFn))
  if (summary) props.state.put(summary)
}

watch(
  () => open.value?.summary.id,
  () => {
    editingId.value = undefined
    error.value = undefined
  },
)

function shown(at: string): string {
  return new Date(at).toLocaleString(currentLanguage(), { dateStyle: 'medium', timeStyle: 'short' })
}
</script>

<template>
  <aside class="flex w-full flex-col gap-3 rounded-md border border-accented p-3 @3xl:w-80" :aria-label="t('diagrams.threads.panel')" data-testid="thread-panel">
    <div class="flex items-center gap-2">
      <h2 class="text-base font-semibold text-highlighted">{{ t('diagrams.threads.title') }}</h2>
      <UButton class="ms-auto" size="xs" color="neutral" variant="ghost" icon="i-lucide-x" :aria-label="t('diagrams.threads.close')" data-testid="thread-panel-close" @click="emit('close')" />
    </div>
    <p v-if="!online" class="text-xs text-warning" role="status" data-testid="thread-offline">{{ t('diagrams.threads.offline') }}</p>
    <UAlert v-if="state.failed.value" color="error" variant="subtle" :description="t('diagrams.threads.loadFailed')" data-testid="thread-load-failed" />
    <p v-if="error" class="text-sm text-error" role="alert" data-testid="thread-error">{{ error }}</p>

    <CommentComposer
      v-if="newAnchor"
      :diagram-id="diagramId"
      :fetch-fn="fetchFn"
      :disabled="disabled"
      :label="t('diagrams.threads.newComment')"
      :submit-label="t('diagrams.threads.send')"
      testid="thread-new"
      @submit="createFirst"
      @cancel="emit('new-cancel')"
    />

    <template v-else-if="open">
      <div class="flex flex-wrap items-center gap-2">
        <UButton size="xs" color="neutral" variant="ghost" icon="i-lucide-arrow-left" :label="t('diagrams.threads.back')" data-testid="thread-back" @click="state.close()" />
        <UBadge v-if="open.summary.detached" color="warning" variant="subtle" :label="t('diagrams.threads.detached')" data-testid="thread-detached" />
        <UBadge v-if="open.summary.status === 'resolved'" color="success" variant="subtle" :label="t('diagrams.threads.resolved')" data-testid="thread-resolved" />
        <UButton v-if="open.summary.status === 'open'" class="ms-auto" size="xs" color="neutral" variant="outline" :disabled="disabled" :label="t('diagrams.threads.resolve')" data-testid="thread-resolve" @click="change('resolved')" />
        <UButton v-else class="ms-auto" size="xs" color="neutral" variant="outline" :disabled="disabled" :label="t('diagrams.threads.reopen')" data-testid="thread-reopen" @click="change('open')" />
      </div>
      <ol class="flex flex-col gap-3" data-testid="thread-comments">
        <li v-for="comment in open.comments" :key="comment.id" class="flex flex-col gap-1 text-sm" :data-testid="`comment-${comment.id}`">
          <div class="flex items-baseline gap-2">
            <span class="font-medium">{{ comment.author.name }}</span>
            <span class="text-xs text-muted">{{ shown(comment.createdAt) }}</span>
            <span v-if="comment.editedAt" class="text-xs text-muted">{{ t('diagrams.threads.edited') }}</span>
          </div>
          <p v-if="comment.deleted" class="italic text-muted" data-testid="comment-deleted">{{ t('diagrams.threads.deleted') }}</p>
          <CommentComposer
            v-else-if="editingId === comment.id"
            :diagram-id="diagramId"
            :fetch-fn="fetchFn"
            :disabled="disabled"
            :initial-text="comment.text ?? ''"
            :initial-mentions="comment.mentions"
            :label="t('diagrams.threads.editComment')"
            :submit-label="t('diagrams.threads.save')"
            :testid="`comment-edit-${comment.id}`"
            @submit="(text, mentions) => edit(comment, text, mentions)"
            @cancel="editingId = undefined"
          />
          <p v-else class="whitespace-pre-wrap break-words" :data-testid="`comment-text-${comment.id}`">{{ comment.text }}</p>
          <div v-if="!comment.deleted && selfId !== undefined && comment.author.id === selfId && editingId !== comment.id" class="flex gap-1">
            <UButton size="xs" color="neutral" variant="ghost" :disabled="disabled" :label="t('diagrams.threads.edit')" :data-testid="`comment-edit-start-${comment.id}`" @click="editingId = comment.id" />
            <UButton size="xs" color="error" variant="ghost" :disabled="disabled" :label="t('diagrams.threads.delete')" :data-testid="`comment-delete-${comment.id}`" @click="remove(comment)" />
          </div>
        </li>
      </ol>
      <CommentComposer
        :key="replyKey"
        :diagram-id="diagramId"
        :fetch-fn="fetchFn"
        :disabled="disabled"
        :label="t('diagrams.threads.reply')"
        :submit-label="t('diagrams.threads.send')"
        testid="thread-reply"
        @submit="reply"
        @cancel="() => undefined"
      />
    </template>

    <template v-else>
      <label class="flex items-center gap-2 text-sm">
        <input v-model="state.showResolved.value" type="checkbox" data-testid="threads-show-resolved" />
        {{ t('diagrams.threads.showResolved') }}
      </label>
      <p v-if="state.list.value.length === 0" class="text-sm text-muted" data-testid="thread-empty">{{ t('diagrams.threads.empty') }}</p>
      <ul v-else class="flex flex-col divide-y divide-default" data-testid="thread-list">
        <li v-for="summary in state.list.value" :key="summary.id">
          <button type="button" class="flex w-full flex-col items-start gap-0.5 px-1 py-2 text-start text-sm hover:bg-elevated" :data-testid="`thread-item-${summary.id}`" @click="state.openThread(summary.id)">
            <span class="font-medium">{{ summary.author.name }} · {{ t('diagrams.threads.count', { count: summary.commentCount }, summary.commentCount) }}</span>
            <span class="flex gap-1 text-xs text-muted">
              {{ shown(summary.updatedAt) }}
              <span v-if="summary.detached">· {{ t('diagrams.threads.detached') }}</span>
              <span v-if="summary.status === 'resolved'">· {{ t('diagrams.threads.resolved') }}</span>
            </span>
          </button>
        </li>
      </ul>
    </template>
  </aside>
</template>
