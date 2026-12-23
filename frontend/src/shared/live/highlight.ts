// What the reader sees after a background read (design D8 of us-167-live-views): changed rows are tinted for 3 s, and a
// polite live region names the number of changes at most every 10 s.
import { onBeforeUnmount, reactive, ref } from 'vue'

export const HIGHLIGHT_MS = 3000
export const ANNOUNCE_INTERVAL_MS = 10_000

/** The keys of `after` that are new or whose fingerprint differs from `before`. */
export function changedKeys(before: Map<string, string>, after: Map<string, string>): string[] {
  const changed: string[] = []
  for (const [key, fingerprint] of after) {
    if (before.get(key) !== fingerprint) {
      changed.push(key)
    }
  }
  return changed
}

export function useLiveHighlight(now: () => number = Date.now) {
  const marked = reactive(new Set<string>())
  const announcement = ref('')
  let timer: ReturnType<typeof setTimeout> | undefined
  let announced = Number.NEGATIVE_INFINITY

  /** Tints the keys for 3 s. */
  function mark(keys: string[]) {
    if (keys.length === 0) {
      return
    }
    keys.forEach((key) => marked.add(key))
    clearTimeout(timer)
    timer = setTimeout(() => marked.clear(), HIGHLIGHT_MS)
  }

  /** Sets the text of the live region unless one was set less than 10 s ago. */
  function announce(text: string): boolean {
    if (now() - announced < ANNOUNCE_INTERVAL_MS) {
      return false
    }
    announced = now()
    announcement.value = text
    return true
  }

  onBeforeUnmount(() => clearTimeout(timer))

  return { marked, announcement, mark, announce, isMarked: (key: string) => marked.has(key) }
}
