// A page without a live view that is current when it is shown (design D8 of us-173-work-area-tabs): coming into view again
// it reads in the background, keeps what it shows and replaces it when the answer is there. Not while an input is unsaved,
// a dialog or form is open or a save runs (then afterwards), and not more than once in 2 s: a page shown earlier reads when the 2 s are over.
import { getCurrentInstance, inject, onBeforeUnmount, watch } from 'vue'
import { usePageInView } from './inView'
import { TAB_CONTEXT } from './tabContext'

/** The shortest time between two reads of this kind. */
export const REFRESH_MIN_MS = 2000

export interface RefreshOptions {
  /** an open dialog, form, editor, a running save or an unsaved input: nothing is read meanwhile */
  busy?: () => boolean
  now?: () => number
}

/**
 * Reads again when the page comes into view. `read` must keep the shown data when it fails; a failure here is ignored.
 * `read` gets `current()`, which a page asks after EACH await before it applies an answer: it is false once the page became busy,
 * holds an unsaved input, was unmounted or a newer read started. An answer that was dropped is read again when the page is free.
 * The read follows an input of the person, so it is no background read and counts as activity for the idle timeout.
 */
export function useRefreshWhenShown(read: (current: () => boolean) => Promise<unknown> | unknown, options: RefreshOptions = {}) {
  const inView = usePageInView()
  // an input that the person has not saved in this tab is never read over, whatever the page says (design D8)
  const tab = getCurrentInstance() ? inject(TAB_CONTEXT, undefined) : undefined
  const busy = () => options.busy?.() === true || tab?.hasUnsavedInputs?.() === true
  const now = options.now ?? Date.now
  let lastRead = now()
  let wanted = false
  let running = false
  let retry = false
  let generation = 0
  let stopped = false
  let timer: ReturnType<typeof setTimeout> | undefined

  async function run() {
    if (stopped || !wanted || running || !inView.value) return
    if (busy()) return
    // shown again within the 2 s, e.g. a list right after the dialog that created an entry: the read is late, never left out
    const wait = retry ? 0 : lastRead + REFRESH_MIN_MS - now()
    clearTimeout(timer)
    if (wait > 0) {
      timer = setTimeout(() => void run(), wait)
      return
    }
    wanted = false
    retry = false
    running = true
    lastRead = now()
    const mine = ++generation
    const current = () => !stopped && mine === generation && !busy()
    try {
      await read(current)
    } catch {
      // the shown data stay
    } finally {
      running = false
    }
    // the page was busy when the answer came: it was dropped and is read again when the page is free
    if (!stopped && mine === generation && busy()) {
      wanted = true
      retry = true
    }
    if (wanted) await run()
  }

  watch(inView, (shown) => {
    if (!shown) return
    wanted = true
    void run()
  })
  watch(busy, (isBusy) => {
    if (!isBusy) void run()
  })
  onBeforeUnmount(() => {
    stopped = true
    clearTimeout(timer)
  })

  return {
    /** The page read by itself (a save, a live read): the 2 s start from here. */
    markRead() {
      lastRead = now()
    },
  }
}
