import { computed, reactive, ref } from 'vue'
import type { ThreadMessage } from '../collab/session'
import { fetchThread, fetchThreads, type ThreadComment, type ThreadSummary } from './threadApi'

// The comment threads of a diagram on the client (US-165, design D3 and D7 of us-165-diagram-notes-and-threads): the summaries by
// thread ID, kept up to date by the `thread` messages of the session, and the open thread with its comments. A message replaces a
// summary only when it is not older (`updatedAt`), and a comment by its ID, so that a message that arrives twice or late does no harm.

export interface OpenThread {
  summary: ThreadSummary
  comments: ThreadComment[]
}

/** Replaces `current` by `next` unless `current` is newer. */
export function newer(current: ThreadSummary | undefined, next: ThreadSummary): ThreadSummary {
  if (!current) return next
  return Date.parse(next.updatedAt) >= Date.parse(current.updatedAt) ? next : current
}

/** The comments with `comment` put in by its ID (replaced where it is known, appended otherwise). */
export function withComment(comments: ThreadComment[], comment: ThreadComment): ThreadComment[] {
  const index = comments.findIndex((entry) => entry.id === comment.id)
  if (index < 0) return [...comments, comment]
  const next = [...comments]
  next[index] = comment
  return next
}

export function createThreadState(diagramId: string, fetchFn: typeof fetch = fetch) {
  const summaries = reactive<Record<string, ThreadSummary>>({})
  const open = ref<OpenThread>()
  const showResolved = ref(false)
  const failed = ref(false)

  const list = computed(() =>
    Object.values(summaries)
      .filter((summary) => showResolved.value || summary.status === 'open')
      .sort((a, b) => a.createdAt.localeCompare(b.createdAt) || a.id.localeCompare(b.id)),
  )

  /** Reads all summaries; the resolved ones are kept hidden by `list` until "Show resolved". */
  async function load() {
    try {
      const items = await fetchThreads(diagramId, 'all', fetchFn)
      const known = new Set(items.map((item) => item.id))
      for (const id of Object.keys(summaries)) if (!known.has(id)) delete summaries[id]
      for (const item of items) summaries[item.id] = newer(summaries[item.id], item)
      failed.value = false
    } catch {
      failed.value = true
    }
  }

  /** The summary of a thread changed here (own REST answer) or elsewhere (message of the session). */
  function put(summary: ThreadSummary) {
    summaries[summary.id] = newer(summaries[summary.id], summary)
    if (open.value?.summary.id === summary.id) open.value = { ...open.value, summary: newer(open.value.summary, summary) }
  }

  function handle(message: ThreadMessage) {
    put(message.thread)
    if (message.comment && open.value?.summary.id === message.thread.id) {
      open.value = { ...open.value, comments: withComment(open.value.comments, message.comment) }
    }
  }

  /** Opens a thread: its comments are read; `false` when the thread is gone. */
  async function openThread(threadId: string): Promise<boolean> {
    const thread = await fetchThread(diagramId, threadId, fetchFn)
    if (!thread) {
      delete summaries[threadId]
      open.value = undefined
      return false
    }
    const { comments, ...summary } = thread
    summaries[threadId] = newer(summaries[threadId], summary)
    open.value = { summary: summaries[threadId], comments }
    return true
  }

  function close() {
    open.value = undefined
  }

  /** A comment of the open thread changed through an own REST call. */
  function putComment(comment: ThreadComment) {
    if (open.value) open.value = { ...open.value, comments: withComment(open.value.comments, comment) }
  }

  return { summaries, list, open, showResolved, failed, load, put, handle, openThread, close, putComment }
}

export type ThreadState = ReturnType<typeof createThreadState>
