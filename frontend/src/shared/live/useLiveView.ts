// When a view reads again (design D7 of us-167-live-views): `useLiveView` turns the events of the stream into
// background reads of one view, with the delays that spare the server and the work of the reader.
import { onBeforeUnmount, watch } from 'vue'
import { usePageInView } from '../workspace/inView'
import { onLive } from './live'
import type { LiveEvent } from './sse'

/** The window of a read cycle: hints within it lead to one further read at its end. */
export const CYCLE_MS = 2000
/** The requests of one read that fit into a window; every further started 5 extend it by 2 s. */
export const CYCLE_REQUESTS = 5
/** The longest random wait before the first read after a hint. */
export const JITTER_MS = 300
/** The wait after a failed read. */
export const RETRY_MS = 30_000

/** A failed read that asks for a pause (429): the wait in milliseconds. */
export class RetryLater extends Error {
  readonly afterMs: number

  constructor(afterMs: number) {
    super('retry later')
    this.afterMs = afterMs
  }
}

export interface LiveViewOptions {
  /** whether an event concerns what the view shows; `resync` always does */
  concerns: (event: LiveEvent) => boolean
  /** reads again in the background; resolves with the number of requests it sent (1 if not given) */
  reload: () => Promise<number | void>
  /** an open dialog, a running save, an edit mode: nothing is read meanwhile, one read follows afterwards */
  busy?: () => boolean
  random?: () => number
  now?: () => number
}

/** The cycle length of a read with the given number of requests: 2 s per started 5 requests. */
export function cycleMs(requests: number): number {
  return CYCLE_MS * Math.max(1, Math.ceil(requests / CYCLE_REQUESTS))
}

export function useLiveView(options: LiveViewOptions) {
  const random = options.random ?? Math.random
  const now = options.now ?? Date.now
  let dirty = false
  let timer: ReturnType<typeof setTimeout> | undefined
  let nextAllowed = 0
  let running = false
  let stopped = false
  // a page in the background of the work area reads nothing and once when shown again (design D7 of us-173-work-area-tabs)
  const inView = usePageInView()

  function hidden(): boolean {
    return !inView.value || (typeof document !== 'undefined' && document.visibilityState !== 'visible')
  }

  function deferred(): boolean {
    return hidden() || (options.busy?.() ?? false)
  }

  function schedule() {
    if (stopped || !dirty || timer !== undefined || running || deferred()) {
      return
    }
    const wait = Math.max(0, nextAllowed - now())
    const delay = wait > 0 ? wait : Math.floor(random() * JITTER_MS)
    timer = setTimeout(read, delay)
  }

  async function read() {
    timer = undefined
    if (stopped || !dirty) {
      return
    }
    if (deferred()) {
      // read once when the view is visible and free again
      return
    }
    dirty = false
    running = true
    const start = now()
    let requests = 1
    try {
      requests = (await options.reload()) || 1
      nextAllowed = start + cycleMs(requests)
    } catch (error) {
      // the shown data stay; the next hint or the wait tries again
      dirty = true
      nextAllowed = start + (error instanceof RetryLater ? error.afterMs : RETRY_MS)
    } finally {
      running = false
    }
    schedule()
  }

  const off = onLive((event) => {
    // the view always sees the event: after a `resync` it also reads its definition again
    if (options.concerns(event) || event.type === 'resync') {
      dirty = true
      schedule()
    }
  })

  function onVisibility() {
    schedule()
  }
  if (typeof document !== 'undefined') {
    document.addEventListener('visibilitychange', onVisibility)
  }
  if (options.busy) {
    watch(() => options.busy!(), schedule)
  }
  watch(inView, schedule)

  function stop() {
    stopped = true
    off()
    clearTimeout(timer)
    timer = undefined
    if (typeof document !== 'undefined') {
      document.removeEventListener('visibilitychange', onVisibility)
    }
  }
  onBeforeUnmount(stop)

  return {
    /** Marks the view as to be read again, as after an event that concerns it. */
    touch() {
      dirty = true
      schedule()
    },
    stop,
  }
}
