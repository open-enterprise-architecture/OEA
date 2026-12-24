// The presence of the object a view shows (US-168, design D8): joins when the view has an object, switches when the object
// changes in the same component, leaves after 60 s in a hidden tab and joins again when the tab is visible, and always
// leaves with the view. A view without a connection shows no list and no error.
import { computed, onBeforeUnmount, watch } from 'vue'
import { ref, type Ref } from 'vue'
import { usePageInView } from '../workspace/inView'
import { HIDDEN_LEAVE_MS, openPresence, persons, type PresenceConnection, type PresenceOptions } from './presenceClient'

export interface UsePresenceOptions {
  /** the path of the object, or `undefined` while there is none (no presence for a proposed entity) */
  path: () => string | undefined
  createSocket?: PresenceOptions['createSocket']
  location?: PresenceOptions['location']
  /** the wait before a hidden tab leaves; tests shorten it */
  hiddenMs?: number
}

export function usePresence(options: UsePresenceOptions) {
  const connection = ref<PresenceConnection>() as Ref<PresenceConnection | undefined>
  let hiddenTimer: ReturnType<typeof setTimeout> | undefined
  let left = false
  let current: string | undefined
  let editing: string | null = null
  // a page out of view counts like a hidden browser tab: it leaves after 60 s and joins again when shown (US-173, design D7)
  const inView = usePageInView()
  const away = () => !inView.value || (typeof document !== 'undefined' && document.visibilityState === 'hidden')

  function join(path: string | undefined) {
    connection.value?.close()
    connection.value = undefined
    if (path !== current) editing = null
    current = path
    left = false
    if (path) {
      connection.value = openPresence({ path, focus: editing, createSocket: options.createSocket, location: options.location })
    }
    // opened in a hidden tab, or changed there: the same time to leave
    if (away()) leaveLater()
  }

  function leaveLater() {
    clearTimeout(hiddenTimer)
    hiddenTimer = setTimeout(() => {
      connection.value?.close()
      connection.value = undefined
      left = true
    }, options.hiddenMs ?? HIDDEN_LEAVE_MS)
  }

  function onVisibility() {
    if (typeof document === 'undefined') return
    if (away()) {
      leaveLater()
    } else {
      clearTimeout(hiddenTimer)
      hiddenTimer = undefined
      if (left && current) {
        join(current)
      }
    }
  }

  watch(options.path, join, { immediate: true })
  watch(inView, onVisibility)
  if (typeof document !== 'undefined') {
    document.addEventListener('visibilitychange', onVisibility)
  }
  function stop() {
    clearTimeout(hiddenTimer)
    if (typeof document !== 'undefined') {
      document.removeEventListener('visibilitychange', onVisibility)
    }
    connection.value?.close()
    connection.value = undefined
    current = undefined
  }
  onBeforeUnmount(stop)

  /** One entry per person; empty without a live connection. */
  const people = computed(() => {
    const state = connection.value?.state
    return state && state.status === 'live' ? persons(state.participants, state.selfId) : []
  })
  /** The others on the object: nobody else, no list. */
  const others = computed(() => people.value.filter((person) => !person.self))

  return {
    connection,
    people,
    others,
    focus(field: string | null) {
      editing = field
      connection.value?.focus(field)
    },
    stop,
  }
}
