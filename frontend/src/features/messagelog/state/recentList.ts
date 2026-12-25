import { ref, shallowRef, type Ref } from 'vue'
import { i18n } from '../../../i18n'
import { rateLimitMessage } from '../../../shared/api/problem'
import { RetryLater } from '../../../shared/live/useLiveView'
import { fetchRecentChanges, LOG_PAGE, type RecentChange } from '../api/messageLog'

// The list "Recent changes" (US-172, design D4 of us-172-message-log): the latest entity versions, newest first, by cursor. A live read
// takes the rows shown again from the start. Every read has the same page size, because a cursor belongs to the page size it was made for.

export function changeKey(change: RecentChange): string {
  return `${change.entityId}|${change.kind}|${change.version ?? ''}|${change.changedAt}`
}

/** The read; a request that fails without an answer (no network) throws, which the list shows as a failure. */
async function read(cursor: string | undefined, pageSize: number, fetchFn: typeof fetch | undefined): Promise<Awaited<ReturnType<typeof fetchRecentChanges>> | undefined> {
  try {
    return await fetchRecentChanges(cursor, pageSize, fetchFn)
  } catch {
    return undefined
  }
}

export function useRecentList(fetchFn: () => typeof fetch | undefined) {
  const rows: Ref<RecentChange[]> = shallowRef([])
  const next = ref<string | null>(null)
  const state = ref<'idle' | 'loading' | 'ready' | 'failed'>('idle')
  const failure = ref<string>()
  const loadingMore = ref(false)
  let generation = 0

  function failed(rejection?: Parameters<typeof rateLimitMessage>[0]) {
    failure.value = (rejection && rateLimitMessage(rejection)) ?? i18n.global.t('messageLog.recent.failed')
  }

  async function load(): Promise<void> {
    const mine = ++generation
    state.value = 'loading'
    failure.value = undefined
    const outcome = await read(undefined, LOG_PAGE.recent, fetchFn())
    if (mine !== generation) return
    if (outcome?.ok) {
      rows.value = outcome.value.items
      next.value = outcome.value.nextCursor
      state.value = 'ready'
    } else {
      failed(outcome?.rejection)
      rows.value = []
      state.value = 'failed'
    }
  }

  async function more(): Promise<void> {
    const cursor = next.value
    if (loadingMore.value || !cursor) return
    const mine = generation
    loadingMore.value = true
    failure.value = undefined
    try {
      const outcome = await read(cursor, LOG_PAGE.recent, fetchFn())
      // a live read took other rows meanwhile: this page would leave a gap behind them, so the person asks again
      if (mine !== generation || next.value !== cursor) return
      if (outcome?.ok) {
        const seen = new Set(rows.value.map(changeKey))
        rows.value = [...rows.value, ...outcome.value.items.filter((item) => !seen.has(changeKey(item)))]
        next.value = outcome.value.nextCursor
      } else {
        failed(outcome?.rejection)
      }
    } finally {
      loadingMore.value = false
    }
  }

  /** The live read: as many rows as shown (at least one page), from the start; resolves with the number of requests. */
  async function refresh(): Promise<number> {
    const mine = generation
    const want = Math.max(rows.value.length, LOG_PAGE.recent)
    const collected: RecentChange[] = []
    let cursor: string | undefined
    let sent = 0
    let last: string | null = null
    do {
      sent += 1
      const outcome = await fetchRecentChanges(cursor, LOG_PAGE.recent, fetchFn(), true)
      if (mine !== generation) return sent
      if (!outcome.ok) {
        if (outcome.rejection.status === 429) throw new RetryLater((outcome.rejection.retryAfterSeconds ?? 60) * 1000)
        throw new Error('recent changes not read')
      }
      collected.push(...outcome.value.items)
      last = outcome.value.nextCursor
      cursor = last ?? undefined
    } while (cursor && collected.length < want)
    rows.value = collected
    next.value = last
    state.value = 'ready'
    failure.value = undefined
    return sent
  }

  return { rows, next, state, failure, loadingMore, load, more, refresh }
}
