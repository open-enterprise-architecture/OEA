import { computed, ref, shallowRef, type Ref } from 'vue'
import { i18n } from '../../../i18n'
import { rateLimitMessage } from '../../../shared/api/problem'
import { fetchDataProblems, LOG_PAGE, type DataProblem, type ProblemQuery } from '../api/messageLog'
import { RetryLater } from '../../../shared/live/useLiveView'

// The list "Validation" (US-172, design D6 and D7 of us-172-message-log): 50 rows are read, "Load more" adds the next 50 up to 1,000
// rows. A live read takes the rows shown again in pages of 200 and keeps what the person sees: the filters, the number of rows wanted
// and (in the component) scroll and focus.
export interface ProblemFilter {
  severity?: 'error' | 'warning'
  metatypeId?: string
  scope: Pick<ProblemQuery, 'diagramId' | 'solutionId' | 'catalogId' | 'entityId'>
}

/** The key of a row: the same problem keeps it across reads. */
export function problemKey(problem: DataProblem): string {
  return problem.issueId ?? `${problem.entityId ?? problem.deltaId}|${problem.field}|${problem.kind}|${problem.solution?.id ?? ''}`
}

/** The read; a request that fails without an answer (no network) throws, which the list shows as a failure. */
async function read(query: ProblemQuery, fetchFn: typeof fetch | undefined): Promise<Awaited<ReturnType<typeof fetchDataProblems>> | undefined> {
  try {
    return await fetchDataProblems(query, fetchFn)
  } catch {
    return undefined
  }
}

export function useProblemList(filter: () => ProblemFilter, fetchFn: () => typeof fetch | undefined) {
  const rows: Ref<DataProblem[]> = shallowRef([])
  const total = ref(0)
  const state = ref<'idle' | 'loading' | 'ready' | 'failed'>('idle')
  const failure = ref<string>()
  /** the number of rows the person asked for: a multiple of 50 */
  const wanted = ref<number>(LOG_PAGE.first)
  const loadingMore = ref(false)
  let generation = 0

  function query(page: number, pageSize: number): ProblemQuery {
    const current = filter()
    return { severity: current.severity, metatypeId: current.metatypeId, ...current.scope, page, pageSize }
  }

  function failed(rejection?: Parameters<typeof rateLimitMessage>[0]) {
    failure.value = (rejection && rateLimitMessage(rejection)) ?? i18n.global.t('messageLog.validation.failed')
  }

  /** Reads the first page for the current filters (a new filter, or "Try again"). */
  async function load(): Promise<void> {
    const mine = ++generation
    state.value = 'loading'
    failure.value = undefined
    wanted.value = LOG_PAGE.first
    const outcome = await read(query(0, LOG_PAGE.first), fetchFn())
    if (mine !== generation) return
    if (outcome?.ok) {
      rows.value = outcome.value.items
      total.value = outcome.value.page.totalElements
      state.value = 'ready'
    } else {
      failed(outcome?.rejection)
      // the rows of another filter would not belong to what was asked
      rows.value = []
      state.value = 'failed'
    }
  }

  /** The next 50 rows. */
  async function more(): Promise<void> {
    if (loadingMore.value || rows.value.length >= total.value || wanted.value >= LOG_PAGE.max) return
    const mine = generation
    loadingMore.value = true
    failure.value = undefined
    try {
      const next = Math.floor(rows.value.length / LOG_PAGE.first)
      const outcome = await read(query(next, LOG_PAGE.first), fetchFn())
      if (mine !== generation) return
      if (outcome?.ok) {
        const seen = new Set(rows.value.map(problemKey))
        rows.value = [...rows.value, ...outcome.value.items.filter((item) => !seen.has(problemKey(item)))]
        total.value = outcome.value.page.totalElements
        wanted.value = Math.min(LOG_PAGE.max, wanted.value + LOG_PAGE.first)
      } else {
        failed(outcome?.rejection)
      }
    } finally {
      loadingMore.value = false
    }
  }

  /**
   * The live read: the rows shown, again, in pages of 200 (each page is a request of the cycle). Resolves with the number of requests;
   * a failure keeps the rows shown, and 429 asks the cycle to wait.
   */
  async function refresh(): Promise<number> {
    const mine = generation
    const want = Math.max(wanted.value, LOG_PAGE.first)
    const pages = Math.ceil(want / LOG_PAGE.live)
    const collected: DataProblem[] = []
    let count = total.value
    let sent = 0
    for (let page = 0; page < pages; page += 1) {
      sent += 1
      const outcome = await fetchDataProblems(query(page, LOG_PAGE.live), fetchFn(), true)
      if (mine !== generation) return sent
      if (!outcome.ok) {
        if (outcome.rejection.status === 429) throw new RetryLater((outcome.rejection.retryAfterSeconds ?? 60) * 1000)
        throw new Error('data problems not read')
      }
      collected.push(...outcome.value.items)
      count = outcome.value.page.totalElements
      if (collected.length >= count) break
    }
    rows.value = collected.slice(0, want)
    total.value = count
    state.value = 'ready'
    failure.value = undefined
    return sent
  }

  const hasMore = computed(() => rows.value.length < total.value && wanted.value < LOG_PAGE.max)
  /** more problems than the log lists: the person is asked to filter */
  const askToFilter = computed(() => total.value > LOG_PAGE.max && rows.value.length >= LOG_PAGE.max)

  return { rows, total, state, failure, wanted, loadingMore, hasMore, askToFilter, load, more, refresh }
}
