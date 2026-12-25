import { nextTick, ref, watch, type Ref } from 'vue'

// One tab stop for the rows of a list (US-172, design D6 and D7 of us-172-message-log): the row last focused is the stop, the arrow
// keys, Home and End move between the rows and Enter acts. After a live read the focus stays on its row; when the row is gone the next
// one gets it, or the previous one at the end.
export function useRowFocus(keys: () => string[], container: Ref<HTMLElement | undefined>) {
  const focusedKey = ref<string>()
  let lastIndex = 0
  // the focus is inside while a row has it; a row removed from the page takes no `focusout` with it, so the flag stays
  let within = false

  function focusIn() {
    within = true
  }

  function focusOut(event: FocusEvent) {
    const next = event.relatedTarget as Node | null
    if (next && !container.value?.contains(next)) within = false
  }

  function rowElement(index: number): HTMLElement | null {
    return container.value?.querySelector<HTMLElement>(`[data-row-index="${index}"]`) ?? null
  }

  function focusIndex(index: number) {
    const list = keys()
    if (list.length === 0) return
    const clamped = Math.min(list.length - 1, Math.max(0, index))
    focusedKey.value = list[clamped]
    lastIndex = clamped
    void nextTick(() => rowElement(clamped)?.focus())
  }

  function tabindex(key: string, index: number): 0 | -1 {
    const current = focusedKey.value
    if (current !== undefined && keys().includes(current)) return current === key ? 0 : -1
    return index === 0 ? 0 : -1
  }

  function onFocus(key: string, index: number) {
    focusedKey.value = key
    lastIndex = index
  }

  /** Arrow keys, Home and End; returns true when the key moved the focus. */
  function onKey(event: KeyboardEvent, index: number): boolean {
    const last = keys().length - 1
    let target: number
    if (event.key === 'ArrowDown') target = Math.min(last, index + 1)
    else if (event.key === 'ArrowUp') target = Math.max(0, index - 1)
    else if (event.key === 'Home') target = 0
    else if (event.key === 'End') target = last
    else return false
    event.preventDefault()
    focusIndex(target)
    return true
  }

  // after a read: the focused row is gone, so the next one takes the focus
  watch(
    keys,
    (list) => {
      const key = focusedKey.value
      if (key === undefined || list.includes(key)) return
      const inside = within && (container.value?.contains(document.activeElement) || document.activeElement === document.body)
      focusedKey.value = list[Math.min(lastIndex, list.length - 1)]
      if (inside && list.length > 0) focusIndex(lastIndex)
    },
    { flush: 'post' },
  )

  return { focusedKey, tabindex, onFocus, onKey, focusIndex, focusIn, focusOut }
}
